package io.github.kosni68.scannerip.core

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class ScanState { RUNNING, DONE, CANCELLED }

enum class ScanPhase {
    /** Ping de toutes les adresses. */
    PING,

    /** Ports TCP des appareils qui ont répondu, puis des autres adresses. */
    PORTS,

    /** Nom, pages web, services annoncés (mDNS, UPnP, NetBIOS), bannières et système des appareils trouvés. */
    DETAILS,
}

/** État d'un scan, publié au fil de l'eau. */
data class ScanSnapshot(
    val target: String,
    val state: ScanState,
    val phase: ScanPhase,
    val total: Int,
    /** Adresses dont les ports ont été sondés. */
    val scanned: Int,
    /** Appareils actifs, triés par adresse. */
    val hosts: List<Host>,
    val startedAtMillis: Long,
    val finishedAtMillis: Long?,
) {
    companion object {
        fun starting(target: String, total: Int): ScanSnapshot =
            ScanSnapshot(target, ScanState.RUNNING, ScanPhase.PING, total, 0, emptyList(), System.currentTimeMillis(), null)
    }
}

/** Réglages d'un scan ; les valeurs par défaut conviennent à un téléphone en Wi-Fi. */
data class ScanOptions(
    val pingTimeoutMs: Int = 1000,
    /** Envois de ping, au plus, aux adresses restées muettes. */
    val pingRounds: Int = 2,
    /** Pings simultanés (chacun occupe un fil d'exécution). */
    val pingParallelism: Int = 128,
    /** Délai des sondes TCP vers un appareil qui a répondu au ping. */
    val aliveConnectTimeoutMs: Long = 2000,
    /** Délai des sondes TCP vers une adresse qui n'a pas répondu au ping. */
    val silentConnectTimeoutMs: Long = 800,
    /** Connexions TCP simultanées, tous appareils confondus. */
    val maxConnections: Int = 256,
    val hostConcurrency: Int = 64,
    /** Appareils identifiés simultanément (nom, pages web, services annoncés). */
    val detailConcurrency: Int = 16,
    val dnsTimeoutMs: Int = 1500,
    /** Serveurs DNS du réseau local interrogés, au plus. */
    val maxResolvers: Int = 2,
    val httpTimeoutMs: Int = 3000,
    /** Pages web lues par appareil, au plus. */
    val maxWebPages: Int = 3,
    /** Délai des questions mDNS, NetBIOS et SSDP posées à un appareil. */
    val udpTimeoutMs: Int = 900,
    /** Délai de lecture des bannières (SSH, FTP, RTSP…). */
    val bannerTimeoutMs: Int = 1500,
    /** Recherche mDNS et SSDP en multidiffusion : trouve les appareils qui ignorent ping et ports. */
    val multicastDiscovery: Boolean = true,
    val multicastTimeoutMs: Int = 3000,
    /** TTL des réponses au ping (commande `ping` du système), pour deviner le système d'exploitation. */
    val systemPing: Boolean = true,
    val userAgent: String = "ScannerIP",
)

/** Appareils qui ont répondu aux recherches en multidiffusion. */
internal data class MulticastResult(
    val mdns: Set<Ipv4> = emptySet(),
    val ssdp: Map<Ipv4, SsdpResponse> = emptyMap(),
)

/**
 * Scanner d'adresses IP. Déroulement : recherche mDNS et SSDP en multidiffusion (en
 * parallèle), ping de toutes les adresses, ports TCP des appareils qui ont répondu,
 * puis des autres adresses (appareils qui ignorent le ping), enfin, pour chaque
 * appareil : nom DNS, pages web et certificat, services mDNS, fiche UPnP, NetBIOS,
 * bannières et TTL. Un appareil qui ignore tout cela (pare-feu strict) reste invisible.
 */
class NetworkScanner(private val options: ScanOptions = ScanOptions()) {
    /** Fils d'exécution des opérations bloquantes (ping, UDP, bannières). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val blocking: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(options.pingParallelism)

    /**
     * Scanne [addresses] ; [dnsServers] : serveurs DNS du réseau (la box), complétés
     * par les appareils trouvés dont le port 53 est ouvert ; [localAddress] : adresse du
     * téléphone, dont l'interface sert aux recherches en multidiffusion. [onUpdate]
     * reçoit l'état après chaque changement (depuis plusieurs fils d'exécution, un appel
     * à la fois). L'annulation du coroutine appelant interrompt le scan.
     */
    suspend fun scan(
        target: String,
        addresses: List<Ipv4>,
        dnsServers: List<Ipv4> = emptyList(),
        localAddress: Ipv4? = null,
        onUpdate: (ScanSnapshot) -> Unit = {},
    ): ScanSnapshot = coroutineScope {
        val progress = Progress(target, addresses.size, onUpdate)
        progress.edit { }
        val multicast = if (options.multicastDiscovery) {
            async { multicastDiscovery(localAddress) }
        } else {
            null
        }
        val pinged = pingSweep(addresses, progress)
        val (alive, silent) = addresses.partition { it in pinged }
        val connections = Semaphore(options.maxConnections)
        progress.edit { phase = ScanPhase.PORTS }
        probePhase(alive, pinged = true, connections, progress)
        probePhase(silent, pinged = false, connections, progress)
        progress.edit { phase = ScanPhase.DETAILS }
        val announced = multicast?.await() ?: MulticastResult()
        addAnnouncedHosts(announced, addresses, progress)
        describePhase(dnsServers, announced.ssdp, progress)
        progress.finish()
    }

    private suspend fun multicastDiscovery(local: Ipv4?): MulticastResult = coroutineScope {
        val mdns = async { runInterruptible(blocking) { mdnsSweep(local, options.multicastTimeoutMs) } }
        val ssdp = async { runInterruptible(blocking) { ssdpSweep(local, options.multicastTimeoutMs, options.userAgent) } }
        MulticastResult(mdns.await(), ssdp.await())
    }

    /** Appareils du scan qui n'ont répondu qu'en multidiffusion. */
    private fun addAnnouncedHosts(announced: MulticastResult, addresses: List<Ipv4>, progress: Progress) {
        val wanted = addresses.toHashSet()
        val sources = announced.mdns.map { it to Discovery.MDNS } + announced.ssdp.keys.map { it to Discovery.SSDP }
        progress.edit {
            for ((ip, source) in sources) {
                if (ip !in wanted) continue
                val existing = hosts[ip]
                hosts[ip] = existing?.copy(foundBy = existing.foundBy + source) ?: Host(ip, foundBy = setOf(source))
            }
        }
    }

    private suspend fun pingSweep(addresses: List<Ipv4>, progress: Progress): Set<Ipv4> = coroutineScope {
        val alive = ConcurrentHashMap.newKeySet<Ipv4>()
        repeat(options.pingRounds) {
            val pending = addresses.filter { it !in alive }
            pending.map { ip ->
                launch {
                    val rtt = ping(ip, options.pingTimeoutMs, blocking) ?: return@launch
                    if (alive.add(ip)) progress.edit { hosts[ip] = Host(ip, rtt.toMillis(), foundBy = setOf(Discovery.PING)) }
                }
            }.joinAll()
        }
        alive
    }

    /**
     * Ports TCP de chaque adresse : une adresse qui accepte ou refuse une connexion est
     * active. Une adresse restée muette au ping n'est sondée sur tous les ports que si
     * elle répond sur l'un des ports de découverte.
     */
    private suspend fun probePhase(ips: List<Ipv4>, pinged: Boolean, connections: Semaphore, progress: Progress) =
        coroutineScope {
            val slots = Semaphore(options.hostConcurrency)
            val timeout = if (pinged) options.aliveConnectTimeoutMs else options.silentConnectTimeoutMs
            ips.map { ip ->
                launch {
                    slots.withPermit {
                        val first = if (pinged) PORTS else DISCOVERY_PORTS
                        var probes = probeAll(ip, first, timeout, connections)
                        if (!pinged && probes.any { it.second.state != PortState.SILENT }) {
                            probes = probes + probeAll(ip, PORTS - first.toSet(), options.aliveConnectTimeoutMs, connections)
                        }
                        val latency = probes.filter { it.second.state != PortState.SILENT }.minOfOrNull { it.second.elapsedNanos }
                        val open = probes.filter { it.second.state == PortState.OPEN }.map { it.first }.sortedBy { it.port }
                        progress.edit {
                            scanned++
                            val existing = hosts[ip]
                            if (existing != null) {
                                hosts[ip] = existing.copy(
                                    openPorts = open,
                                    foundBy = if (open.isEmpty()) existing.foundBy else existing.foundBy + Discovery.TCP,
                                )
                            } else if (latency != null) {
                                hosts[ip] = Host(ip, latency.toMillis(), open, foundBy = setOf(Discovery.TCP))
                            }
                        }
                    }
                }
            }.joinAll()
        }

    private suspend fun probeAll(ip: Ipv4, ports: List<OpenPort>, timeoutMs: Long, connections: Semaphore) =
        coroutineScope {
            ports.map { service ->
                async { service to connections.withPermit { probePort(ip, service.port, timeoutMs) } }
            }.awaitAll()
        }

    /** Nom, pages web, services annoncés, bannières et système des appareils trouvés. */
    private suspend fun describePhase(dnsServers: List<Ipv4>, ssdp: Map<Ipv4, SsdpResponse>, progress: Progress) =
        coroutineScope {
            val found = progress.read { hosts.values.map { it.ip to it.ports } }
            val resolvers = (dnsServers + found.filter { 53 in it.second }.map { it.first }.sorted())
                .distinct()
                .take(options.maxResolvers)
            val web = WebClient(options.httpTimeoutMs, options.userAgent)
            val slots = Semaphore(options.detailConcurrency)
            found.map { (ip, ports) ->
                launch { slots.withPermit { describe(ip, ports, resolvers, web, ssdp[ip], progress) } }
            }.joinAll()
        }

    /** Chaque renseignement est publié dès qu'il arrive. */
    private suspend fun describe(
        ip: Ipv4,
        ports: List<Int>,
        resolvers: List<Ipv4>,
        web: WebClient,
        ssdp: SsdpResponse?,
        progress: Progress,
    ) = coroutineScope {
        fun update(change: Host.() -> Host) = progress.edit { hosts[ip]?.let { hosts[ip] = it.change() } }
        launch {
            reverseDns(ip, resolvers, options.dnsTimeoutMs)?.let { name -> update { copy(hostname = name) } }
        }
        launch {
            val pages = WEB_PORTS.filter { it.first in ports }.take(options.maxWebPages).map { (port, scheme) ->
                async { web.webInfo("$scheme://$ip:$port") }
            }.awaitAll().filterNotNull()
            if (pages.isEmpty()) return@launch
            update { copy(web = pages) }
            val shelly = pages.firstOrNull { isShelly(it.text) }?.base?.let { shellyIdentity(web, it) }
            if (shelly != null) update { copy(identity = shelly) }
        }
        launch {
            mdnsQuery(ip, options.udpTimeoutMs, blocking)?.let { info -> update { copy(mdns = info) } }
        }
        launch {
            netbiosQuery(ip, options.udpTimeoutMs, blocking)?.let { info -> update { copy(netbios = info) } }
        }
        launch {
            val banners = ports.filter { it in BANNER_PORTS }.map { port ->
                async { port to grabBanner(ip, port, options.bannerTimeoutMs, blocking) }
            }.awaitAll().mapNotNull { (port, banner) -> banner?.let { port to it } }.toMap()
            if (banners.isNotEmpty()) {
                update { copy(openPorts = openPorts.map { p -> banners[p.port]?.let { p.copy(banner = it) } ?: p }) }
            }
        }
        if (options.systemPing) {
            launch {
                pingTtl(ip, options.pingTimeoutMs, blocking)?.let { ttl -> update { copy(ttl = ttl) } }
            }
        }
        launch {
            val response = ssdp ?: ssdpQuery(ip, options.udpTimeoutMs, options.userAgent, blocking) ?: return@launch
            val info = upnpInfo(web, ip, response)
            update { copy(upnp = info, foundBy = if (ssdp != null) foundBy + Discovery.SSDP else foundBy) }
        }
    }
}

private fun Long.toMillis(): Double = Math.round(this / 100_000.0) / 10.0

/** Appareils trouvés et avancement, modifiés sous verrou ; chaque modification publie l'état. */
private class Progress(
    private val target: String,
    private val total: Int,
    private val onUpdate: (ScanSnapshot) -> Unit,
) {
    private val lock = Any()
    private val startedAt = System.currentTimeMillis()
    val hosts = HashMap<Ipv4, Host>()
    var scanned = 0
    var phase = ScanPhase.PING

    fun edit(block: Progress.() -> Unit) = synchronized(lock) {
        block()
        onUpdate(snapshot(ScanState.RUNNING, null))
    }

    fun <T> read(block: Progress.() -> T): T = synchronized(lock) { block() }

    fun finish(): ScanSnapshot = synchronized(lock) {
        snapshot(ScanState.DONE, System.currentTimeMillis()).also(onUpdate)
    }

    private fun snapshot(state: ScanState, finishedAt: Long?) =
        ScanSnapshot(target, state, phase, total, scanned, hosts.values.sortedBy { it.ip }, startedAt, finishedAt)
}
