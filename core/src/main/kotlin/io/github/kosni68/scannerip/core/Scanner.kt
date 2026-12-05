package io.github.kosni68.scannerip.core

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Appareil actif trouvé par un scan. */
data class Host(
    val ip: Ipv4,
    /** Temps de réponse au ping, à défaut de la réponse TCP la plus rapide (ms). */
    val latencyMs: Double,
    val openPorts: List<OpenPort> = emptyList(),
    /** Nom DNS, souvent fourni par la box. */
    val hostname: String? = null,
    /** Titre de la page web de l'appareil. */
    val httpTitle: String? = null,
    /** Logiciel du serveur web (en-tête `Server`). */
    val httpServer: String? = null,
    /** Type d'appareil probable d'après les ports ouverts et la page web. */
    val hint: String? = null,
    /** Identité annoncée par l'appareil lui-même (modules Shelly). */
    val identity: Identity = Identity(),
) {
    val ports: List<Int> get() = openPorts.map { it.port }

    /** Nom affiché : celui donné à l'appareil, à défaut son nom DNS ou le titre de sa page web. */
    val displayName: String? get() = identity.deviceName ?: hostname ?: httpTitle

    /** Interface web à ouvrir dans le navigateur. */
    val webUrl: String? get() = webUrl(ip, ports)

    /**
     * Détails sous le nom : modèle, nom DNS, adresse MAC, préfixe MQTT ; la page web
     * n'est citée que si l'appareil n'a pas annoncé son modèle.
     */
    fun details(): String {
        val name = displayName
        val model = identity.model
        return listOfNotNull(
            model,
            hostname?.takeIf { it != name },
            identity.mac?.let { "MAC $it" },
            identity.mqttPrefix?.let { "MQTT : $it" },
            httpTitle?.takeIf { model == null && it != name },
            httpServer?.takeIf { model == null }?.let { "Serveur web : $it" },
        ).joinToString(" · ")
    }

    /** L'appareil correspond-il au filtre (adresse, nom, modèle, MAC, service…) ? */
    fun matches(filter: String): Boolean {
        val needle = filter.trim().lowercase()
        if (needle.isEmpty()) return true
        val fields = listOf(
            ip.toString(), hostname, httpTitle, httpServer, hint,
            identity.deviceName, identity.model, identity.mac, identity.deviceId, identity.mqttPrefix,
        ) + openPorts.map { "${it.service} ${it.port}" }
        return fields.any { it?.lowercase()?.contains(needle) == true }
    }
}

enum class ScanState { RUNNING, DONE, CANCELLED }

enum class ScanPhase {
    /** Ping de toutes les adresses. */
    PING,

    /** Ports TCP des appareils qui ont répondu, puis des autres adresses. */
    PORTS,

    /** Nom DNS, page web et identité des appareils trouvés. */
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
    /** Appareils identifiés simultanément (nom, page web). */
    val detailConcurrency: Int = 16,
    val dnsTimeoutMs: Int = 1500,
    /** Serveurs DNS du réseau local interrogés, au plus. */
    val maxResolvers: Int = 2,
    val httpTimeoutMs: Int = 3000,
    val userAgent: String = "ScannerIP",
)

/**
 * Scanner d'adresses IP. Déroulement : ping de toutes les adresses, ports TCP des
 * appareils qui ont répondu, puis des autres adresses (appareils qui ignorent le
 * ping), enfin nom DNS, page web et identité. Un appareil qui ignore le ping et tous
 * les ports sondés (téléphone en veille, pare-feu) reste invisible.
 */
class NetworkScanner(private val options: ScanOptions = ScanOptions()) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val pingDispatcher = Dispatchers.IO.limitedParallelism(options.pingParallelism)

    /**
     * Scanne [addresses] ; [dnsServers] : serveurs DNS du réseau (la box), complétés
     * par les appareils trouvés dont le port 53 est ouvert. [onUpdate] reçoit l'état
     * après chaque changement (depuis plusieurs fils d'exécution, un appel à la fois).
     * L'annulation du coroutine appelant interrompt le scan.
     */
    suspend fun scan(
        target: String,
        addresses: List<Ipv4>,
        dnsServers: List<Ipv4> = emptyList(),
        onUpdate: (ScanSnapshot) -> Unit = {},
    ): ScanSnapshot {
        val progress = Progress(target, addresses.size, onUpdate)
        progress.edit { }
        val pinged = pingSweep(addresses, progress)
        val (alive, silent) = addresses.partition { it in pinged }
        val connections = Semaphore(options.maxConnections)
        progress.edit { phase = ScanPhase.PORTS }
        probePhase(alive, options.aliveConnectTimeoutMs, connections, progress)
        probePhase(silent, options.silentConnectTimeoutMs, connections, progress)
        progress.edit { phase = ScanPhase.DETAILS }
        describePhase(dnsServers, progress)
        return progress.finish()
    }

    private suspend fun pingSweep(addresses: List<Ipv4>, progress: Progress): Set<Ipv4> = coroutineScope {
        val alive = ConcurrentHashMap.newKeySet<Ipv4>()
        repeat(options.pingRounds) {
            val pending = addresses.filter { it !in alive }
            pending.map { ip ->
                launch {
                    val rtt = ping(ip, options.pingTimeoutMs, pingDispatcher) ?: return@launch
                    if (alive.add(ip)) progress.edit { hosts[ip] = Host(ip, rtt.toMillis()) }
                }
            }.joinAll()
        }
        alive
    }

    /** Ports TCP de chaque adresse : une adresse qui accepte ou refuse une connexion est active. */
    private suspend fun probePhase(ips: List<Ipv4>, timeoutMs: Long, connections: Semaphore, progress: Progress) =
        coroutineScope {
            val slots = Semaphore(options.hostConcurrency)
            ips.map { ip ->
                launch {
                    slots.withPermit {
                        val probes = PORTS.map { service ->
                            async { connections.withPermit { probePort(ip, service.port, timeoutMs) } }
                        }.awaitAll()
                        val latency = probes.filter { it.state != PortState.SILENT }.minOfOrNull { it.elapsedNanos }
                        val open = PORTS.zip(probes).filter { it.second.state == PortState.OPEN }.map { it.first }
                        val hint = deviceHint(open.map { it.port }, "")
                        progress.edit {
                            scanned++
                            val existing = hosts[ip]
                            if (existing != null) {
                                hosts[ip] = existing.copy(openPorts = open, hint = hint)
                            } else if (latency != null) {
                                hosts[ip] = Host(ip, latency.toMillis(), open, hint = hint)
                            }
                        }
                    }
                }
            }.joinAll()
        }

    /** Nom DNS, page web et identité des appareils trouvés. */
    private suspend fun describePhase(dnsServers: List<Ipv4>, progress: Progress) = coroutineScope {
        val found = progress.read { hosts.values.map { it.ip to it.ports } }
        val resolvers = (dnsServers + found.filter { 53 in it.second }.map { it.first }.sorted())
            .distinct()
            .take(options.maxResolvers)
        val web = WebClient(options.httpTimeoutMs, options.userAgent)
        val slots = Semaphore(options.detailConcurrency)
        found.map { (ip, ports) ->
            launch {
                slots.withPermit {
                    val hostname = async { reverseDns(ip, resolvers, options.dnsTimeoutMs) }
                    val page = WEB_PORTS.firstOrNull { it.first in ports }?.let { (port, scheme) ->
                        val base = "$scheme://$ip:$port"
                        web.webInfo(base)?.let { info ->
                            info to if (isShelly(info.text)) shellyIdentity(web, base) else null
                        }
                    }
                    val name = hostname.await()
                    val info = page?.first ?: WebInfo()
                    progress.edit {
                        hosts[ip]?.let { host ->
                            hosts[ip] = host.copy(
                                hostname = name,
                                httpTitle = info.title,
                                httpServer = info.server,
                                hint = deviceHint(ports, info.text),
                                identity = page?.second ?: Identity(),
                            )
                        }
                    }
                }
            }
        }.joinAll()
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
