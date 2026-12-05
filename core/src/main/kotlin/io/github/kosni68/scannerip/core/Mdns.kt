package io.github.kosni68.scannerip.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/*
 * mDNS (Bonjour, Avahi) : les appareils Apple, Google Cast, imprimantes, NAS,
 * ordinateurs Linux, modules ESPHome ou HomeKit annoncent leur nom en `.local`, leurs
 * services et souvent leur modèle. Les questions sont posées directement à chaque
 * appareil (port 5353) depuis un port quelconque : il répond au téléphone seul
 * (« legacy unicast », RFC 6762 § 6.7), sans abonnement au groupe de multidiffusion.
 */

private const val MDNS_PORT = 5353
private const val SERVICES = "_services._dns-sd._udp.local"

/** Types de services et instances interrogés par appareil, au plus. */
private const val MAX_NAMES = 16

/** Longueur maximale d'une valeur lue dans une annonce. */
private const val VALUE_MAX_CHARS = 100

/** Service annoncé en mDNS. */
data class MdnsService(
    /** Type, par exemple `_googlecast._tcp`. */
    val type: String,
    /** Nom de l'instance (« Salon »). */
    val instance: String? = null,
    val port: Int? = null,
    /** Propriétés TXT, clés en minuscules. */
    val txt: Map<String, String> = emptyMap(),
) {
    /** Nom du service en clair (« Google Cast »). */
    val label: String get() = MDNS_LABELS[type.lowercase()] ?: type
}

/** Ce qu'un appareil annonce en mDNS. */
data class MdnsInfo(
    /** Nom en `.local`. */
    val hostname: String? = null,
    val services: List<MdnsService> = emptyList(),
) {
    /** Types de services, en minuscules. */
    val types: Set<String> get() = services.mapTo(HashSet()) { it.type.lowercase() }

    private fun txt(key: String): String? = services.firstNotNullOfOrNull { it.txt[key]?.takeIf { v -> v.isNotBlank() } }

    private fun instance(type: String): String? =
        services.firstOrNull { it.type.equals(type, ignoreCase = true) }?.instance?.takeIf { it.isNotBlank() }

    /** Nom donné à l'appareil (« Salon », « iPhone de Nico »). */
    val friendlyName: String?
        get() = txt("fn") ?: txt("friendly_name") ?: NAMED_SERVICES.firstNotNullOfOrNull { type ->
            instance(type)?.let { name ->
                when (type) {
                    // « 8CAAB5000001@Cuisine » : adresse MAC puis nom.
                    "_raop._tcp" -> name.substringAfter('@')
                    // « portable [aa:bb:cc:dd:ee:ff] » : nom puis adresse MAC.
                    "_workstation._tcp" -> name.substringBefore(" [")
                    else -> name
                }
            }?.takeIf { it.isNotBlank() }
        }

    /** Serveur Samba qui se présente comme un Mac (`model=MacSamba`) : NAS ou serveur de fichiers. */
    val samba: Boolean get() = services.any { it.txt["model"].equals("MacSamba", ignoreCase = true) }

    /** Identifiant de modèle Apple (« MacBookPro18,3 »), s'il est annoncé. */
    val appleModel: String?
        get() = listOfNotNull(txt("model"), txt("rpmd"), txt("am")).firstOrNull { appleModelName(it) != null }

    /** Modèle annoncé (imprimante, Google Cast, HomeKit, Apple…). */
    val model: String?
        get() {
            appleModel?.let { return "${appleModelName(it)} ($it)" }
            val usb = listOfNotNull(txt("usb_mfg"), txt("usb_mdl")).joinToString(" ").ifEmpty { null }
            return txt("ty") ?: usb ?: txt("product")?.removeSurrounding("(", ")") ?: txt("md")
                ?: txt("model")?.takeUnless { it.equals("MacSamba", ignoreCase = true) }
                ?: txt("rpmd") ?: txt("am") ?: txt("modelid") ?: txt("board")
        }

    val manufacturer: String?
        get() = when {
            appleModel != null -> "Apple"
            "_sonos._tcp" in types -> "Sonos"
            "_hue._tcp" in types -> "Philips Hue"
            else -> txt("usb_mfg") ?: txt("manufacturer") ?: txt("mfg")
        }

    /** Adresse MAC annoncée (ESPHome, AirPlay, Avahi). */
    val mac: String?
        get() = listOfNotNull(
            txt("mac"),
            txt("deviceid"),
            instance("_raop._tcp")?.substringBefore('@', missingDelimiterValue = ""),
            instance("_workstation._tcp")?.substringAfter(" [", missingDelimiterValue = "")?.removeSuffix("]"),
        ).firstNotNullOfOrNull(::formatMac)
}

/** Services dont le nom d'instance est le nom de l'appareil, par ordre de préférence. */
private val NAMED_SERVICES = listOf(
    "_companion-link._tcp", "_device-info._tcp", "_airplay._tcp", "_raop._tcp", "_hap._tcp", "_ipp._tcp",
    "_ipps._tcp", "_printer._tcp", "_pdl-datastream._tcp", "_smb._tcp", "_afpovertcp._tcp", "_workstation._tcp",
    "_esphomelib._tcp", "_home-assistant._tcp", "_http._tcp", "_ssh._tcp", "_sftp-ssh._tcp", "_rfb._tcp",
)

/** Nom commercial d'un identifiant de modèle Apple (« MacBookPro18,3 » → « MacBook Pro »). */
internal fun appleModelName(id: String): String? {
    if (!Regex("[A-Za-z]+\\d+,\\d+").matches(id)) return null
    val family = id.takeWhile { it.isLetter() }
    return when (family) {
        "MacBookPro" -> "MacBook Pro"
        "MacBookAir" -> "MacBook Air"
        "MacBook" -> "MacBook"
        "iMac", "iMacPro" -> "iMac"
        "Macmini" -> "Mac mini"
        "MacPro" -> "Mac Pro"
        "Mac" -> "Mac"
        "iPhone" -> "iPhone"
        "iPad" -> "iPad"
        "iPod" -> "iPod touch"
        "AppleTV" -> "Apple TV"
        "AudioAccessory" -> "HomePod"
        "Watch" -> "Apple Watch"
        "RealityDevice" -> "Apple Vision Pro"
        else -> null
    }
}

/** Nom en clair des services mDNS courants. */
internal val MDNS_LABELS: Map<String, String> = mapOf(
    "_airplay._tcp" to "AirPlay",
    "_raop._tcp" to "AirPlay audio",
    "_googlecast._tcp" to "Google Cast",
    "_googlezone._tcp" to "Groupe Google Cast",
    "_spotify-connect._tcp" to "Spotify Connect",
    "_sonos._tcp" to "Sonos",
    "_ipp._tcp" to "Impression (IPP)",
    "_ipps._tcp" to "Impression (IPPS)",
    "_printer._tcp" to "Impression (LPD)",
    "_pdl-datastream._tcp" to "Impression directe",
    "_uscan._tcp" to "Numérisation",
    "_uscans._tcp" to "Numérisation",
    "_scanner._tcp" to "Numérisation",
    "_smb._tcp" to "Partage de fichiers (SMB)",
    "_afpovertcp._tcp" to "Partage de fichiers (AFP)",
    "_adisk._tcp" to "Time Machine",
    "_nfs._tcp" to "Partage NFS",
    "_ssh._tcp" to "SSH",
    "_sftp-ssh._tcp" to "SFTP",
    "_rfb._tcp" to "Partage d’écran (VNC)",
    "_http._tcp" to "Site web",
    "_https._tcp" to "Site web sécurisé",
    "_workstation._tcp" to "Poste de travail",
    "_device-info._tcp" to "Informations de l’appareil",
    "_companion-link._tcp" to "Continuité Apple",
    "_rdlink._tcp" to "Continuité Apple",
    "_hap._tcp" to "HomeKit",
    "_hap._udp" to "HomeKit (Thread)",
    "_homekit._tcp" to "HomeKit",
    "_matter._tcp" to "Matter",
    "_matterc._udp" to "Matter (appairage)",
    "_meshcop._udp" to "Routeur Thread",
    "_hue._tcp" to "Philips Hue",
    "_esphomelib._tcp" to "ESPHome",
    "_home-assistant._tcp" to "Home Assistant",
    "_shelly._tcp" to "Shelly",
    "_mqtt._tcp" to "MQTT",
    "_androidtvremote._tcp" to "Télécommande Android TV",
    "_androidtvremote2._tcp" to "Télécommande Android TV",
    "_amzn-wplay._tcp" to "Fire TV",
    "_airport._tcp" to "Borne AirPort",
    "_daap._tcp" to "Partage de musique",
    "_dacp._tcp" to "Télécommande Apple",
    "_touch-able._tcp" to "Télécommande Apple",
    "_sleep-proxy._udp" to "Proxy de veille Bonjour",
    "_nvstream._tcp" to "NVIDIA GameStream",
    "_plexmediasvr._tcp" to "Plex",
    "_xbmc-jsonrpc._tcp" to "Kodi",
    "_xbmc-jsonrpc-h._tcp" to "Kodi",
    "_ewelink._tcp" to "eWeLink (Sonoff)",
    "_miio._udp" to "Xiaomi Mi Home",
    "_elg._tcp" to "Elgato",
    "_nut._tcp" to "Onduleur (NUT)",
    "_fbx-api._tcp" to "API Freebox",
    "_amzn-alexa._tcp" to "Alexa",
    "_googlerpc._tcp" to "Google",
    "_ftp._tcp" to "FTP",
    "_webdav._tcp" to "WebDAV",
    "_webdavs._tcp" to "WebDAV sécurisé",
)

/** Types interrogés en multidiffusion en plus de la liste complète des services. */
internal val MULTICAST_TYPES = listOf(
    "_googlecast._tcp", "_airplay._tcp", "_raop._tcp", "_companion-link._tcp", "_device-info._tcp",
    "_ipp._tcp", "_printer._tcp", "_hap._tcp", "_smb._tcp", "_workstation._tcp", "_http._tcp",
    "_esphomelib._tcp", "_sonos._tcp", "_spotify-connect._tcp",
)

/** Ce que l'appareil [ip] annonce en mDNS ; `null` s'il ne répond pas. */
internal suspend fun mdnsQuery(
    ip: Ipv4,
    timeoutMs: Int,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    port: Int = MDNS_PORT,
): MdnsInfo? = runInterruptible(dispatcher) {
    try {
        DatagramSocket().use { socket ->
            socket.connect(InetSocketAddress(ip.toInetAddress(), port))
            val exchange = MdnsExchange(socket, timeoutMs)
            val records = exchange.ask(listOf(DnsQuestion(reverseName(ip), DnsType.PTR), DnsQuestion(SERVICES, DnsType.PTR)))
                ?.toMutableList() ?: return@use null
            val types = records.ptrTargets(SERVICES).take(MAX_NAMES)
            if (types.isNotEmpty()) exchange.ask(types.map { DnsQuestion(it, DnsType.PTR) })?.let(records::addAll)
            val instances = types.flatMap { records.ptrTargets(it) }.distinctBy { it.lowercase() }.take(MAX_NAMES)
            val missing = instances.flatMap { name ->
                listOfNotNull(
                    DnsQuestion(name, DnsType.TXT).takeIf { records.none { it.type == DnsType.TXT && sameName(it.name, name) } },
                    DnsQuestion(name, DnsType.SRV).takeIf { records.none { it.type == DnsType.SRV && sameName(it.name, name) } },
                )
            }
            if (missing.isNotEmpty()) exchange.ask(missing)?.let(records::addAll)
            mdnsInfo(ip, types, records)
        }
    } catch (e: IOException) {
        null
    }
}

/** Questions posées à un appareil, une par paquet, et réponses réunies. */
private class MdnsExchange(private val socket: DatagramSocket, private val timeoutMs: Int) {
    private val buffer = ByteArray(9000)

    /** Enregistrements reçus ; `null` si l'appareil n'a rien répondu. */
    fun ask(questions: List<DnsQuestion>): List<DnsRecord>? {
        val pending = HashSet<Int>()
        for (question in questions) {
            var id: Int
            do {
                id = udpRandom.nextInt(0x10000)
            } while (!pending.add(id))
            val packet = dnsQuery(id, listOf(question))
            socket.send(DatagramPacket(packet, packet.size))
        }
        val records = mutableListOf<DnsRecord>()
        var answered = false
        socket.receiveUntil(buffer, timeoutMs) { packet ->
            val message = parseDnsMessage(buffer, packet.length)
            if (message != null && message.response && pending.remove(message.id)) {
                answered = true
                records += message.records
            }
            pending.isEmpty()
        }
        return if (answered) records else null
    }
}

private fun List<DnsRecord>.ptrTargets(name: String): List<String> =
    filter { it.type == DnsType.PTR && sameName(it.name, name) }.mapNotNull { (it.data as? DnsData.Ptr)?.target }.distinct()

/** Nom `.local`, services et propriétés d'un appareil, d'après les enregistrements reçus. */
internal fun mdnsInfo(ip: Ipv4, types: List<String>, records: List<DnsRecord>): MdnsInfo {
    val reverse = records.firstOrNull { it.type == DnsType.PTR && sameName(it.name, reverseName(ip)) }
    val address = records.firstOrNull { (it.data as? DnsData.A)?.address == ip }
    val services = types.flatMap { fullType ->
        val type = fullType.removeSuffix(".local").removeSuffix(".LOCAL")
        val instances = records.ptrTargets(fullType)
        if (instances.isEmpty()) {
            listOf(MdnsService(type))
        } else {
            instances.map { name ->
                val srv = records.firstNotNullOfOrNull { r -> (r.data as? DnsData.Srv)?.takeIf { sameName(r.name, name) } }
                val txt = records.filter { it.type == DnsType.TXT && sameName(it.name, name) }
                    .flatMap { (it.data as DnsData.Txt).entries }
                MdnsService(type, firstLabel(name)?.let(::cleanValue), srv?.port, parseTxt(txt))
            }
        }
    }
    val srvTarget = records.firstNotNullOfOrNull { (it.data as? DnsData.Srv)?.target }
    val hostname = (reverse?.data as? DnsData.Ptr)?.target ?: address?.name ?: srvTarget
    return MdnsInfo(hostname = hostname?.trimEnd('.')?.let(::cleanValue), services = services.distinct())
}

/** Propriétés TXT « clé=valeur », clés en minuscules ; les valeurs illisibles sont ignorées. */
internal fun parseTxt(entries: List<String>): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    for (entry in entries) {
        val key = entry.substringBefore('=').trim().lowercase()
        if (key.isEmpty() || key.length > 40 || key in map) continue
        val value = entry.substringAfter('=', missingDelimiterValue = "")
        if (value.any { it.isISOControl() || it == '�' }) continue
        map[key] = cleanValue(value) ?: ""
    }
    return map
}

/** Texte lisible : espaces normalisés, longueur bornée. */
internal fun cleanValue(text: String): String? =
    text.map { if (it.isISOControl()) ' ' else it }.joinToString("")
        .split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        .takeIf { it.isNotEmpty() }?.take(VALUE_MAX_CHARS)

/**
 * Appareils qui répondent en mDNS à une question envoyée en multidiffusion : trouve
 * ceux qui ignorent le ping et les ports sondés (téléphones en veille, objets connectés).
 */
internal fun mdnsSweep(local: Ipv4?, timeoutMs: Int): Set<Ipv4> {
    val found = HashSet<Ipv4>()
    try {
        openMulticastSocket(local, ttl = 255).use { socket ->
            val group = InetSocketAddress(InetAddress.getByName("224.0.0.251"), MDNS_PORT)
            val questions = (listOf(SERVICES) + MULTICAST_TYPES.map { "$it.local" }).map { DnsQuestion(it, DnsType.PTR) }
            val query = dnsQuery(0, questions)
            val buffer = ByteArray(9000)
            // Deux envois : un appareil peut manquer le premier (Wi-Fi en économie d'énergie).
            repeat(2) {
                socket.send(DatagramPacket(query, query.size, group))
                socket.receiveUntil(buffer, timeoutMs / 2) { packet ->
                    val source = Ipv4.of(packet.address)
                    if (source != null && source.isLocal && parseDnsMessage(buffer, packet.length)?.response == true) {
                        found += source
                    }
                    false
                }
            }
        }
    } catch (e: IOException) {
        // Multidiffusion indisponible : les appareils trouvés jusque-là sont gardés.
    }
    return found
}
