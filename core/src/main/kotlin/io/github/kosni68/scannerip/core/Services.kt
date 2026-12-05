package io.github.kosni68.scannerip.core

/** Port TCP ouvert et service habituel ; [banner] : présentation du service, si lue. */
data class OpenPort(val port: Int, val service: String, val banner: String? = null)

/** Ports sondés sur les appareils qui répondent, et service habituel. */
val PORTS: List<OpenPort> = listOf(
    OpenPort(21, "FTP"),
    OpenPort(22, "SSH"),
    OpenPort(23, "Telnet"),
    OpenPort(25, "SMTP"),
    OpenPort(53, "DNS"),
    OpenPort(80, "HTTP"),
    OpenPort(81, "HTTP"),
    OpenPort(88, "Kerberos"),
    OpenPort(110, "POP3"),
    OpenPort(111, "RPC"),
    OpenPort(135, "RPC Windows"),
    OpenPort(139, "NetBIOS"),
    OpenPort(143, "IMAP"),
    OpenPort(389, "LDAP"),
    OpenPort(443, "HTTPS"),
    OpenPort(445, "SMB"),
    OpenPort(502, "Modbus"),
    OpenPort(515, "Impression LPD"),
    OpenPort(548, "AFP"),
    OpenPort(554, "RTSP"),
    OpenPort(587, "SMTP"),
    OpenPort(631, "IPP"),
    OpenPort(873, "rsync"),
    OpenPort(993, "IMAPS"),
    OpenPort(1400, "Sonos"),
    OpenPort(1433, "SQL Server"),
    OpenPort(1880, "Node-RED"),
    OpenPort(1883, "MQTT"),
    OpenPort(2049, "NFS"),
    OpenPort(2222, "SSH"),
    OpenPort(2375, "Docker"),
    OpenPort(3000, "HTTP"),
    OpenPort(3306, "MySQL"),
    OpenPort(3389, "Bureau à distance"),
    OpenPort(5000, "UPnP / DSM"),
    OpenPort(5001, "DSM HTTPS"),
    OpenPort(5060, "SIP"),
    OpenPort(5357, "WSD"),
    OpenPort(5432, "PostgreSQL"),
    OpenPort(5555, "ADB"),
    OpenPort(5900, "VNC"),
    OpenPort(6053, "ESPHome"),
    OpenPort(6379, "Redis"),
    OpenPort(6466, "Android TV"),
    OpenPort(6668, "Tuya"),
    OpenPort(7000, "AirPlay"),
    OpenPort(8000, "HTTP"),
    OpenPort(8008, "Google Cast"),
    OpenPort(8009, "Google Cast"),
    OpenPort(8060, "Roku"),
    OpenPort(8080, "HTTP"),
    OpenPort(8081, "HTTP"),
    OpenPort(8096, "Jellyfin"),
    OpenPort(8123, "Home Assistant"),
    OpenPort(8200, "DLNA"),
    OpenPort(8291, "MikroTik Winbox"),
    OpenPort(8443, "HTTPS"),
    OpenPort(8554, "RTSP"),
    OpenPort(8883, "MQTT TLS"),
    OpenPort(8888, "HTTP"),
    OpenPort(9000, "HTTP"),
    OpenPort(9090, "HTTP"),
    OpenPort(9100, "Impression"),
    OpenPort(9443, "HTTPS"),
    OpenPort(9999, "TP-Link Kasa"),
    OpenPort(10000, "Webmin"),
    OpenPort(32400, "Plex"),
    OpenPort(34567, "Enregistreur vidéo"),
    OpenPort(37777, "Dahua"),
    OpenPort(49152, "UPnP"),
    OpenPort(55443, "Yeelight"),
    OpenPort(62078, "Apple iOS"),
)

/**
 * Ports sondés sur les adresses restées muettes au ping, pour savoir si un appareil
 * s'y trouve ; s'il répond, les autres ports de [PORTS] sont sondés ensuite.
 */
val DISCOVERY_PORTS: List<OpenPort> = listOf(
    21, 22, 23, 53, 80, 139, 443, 445, 554, 631, 1400, 1883, 3389, 5000, 5900, 6053, 6668, 7000, 8008, 8080, 8123,
    8443, 8883, 9100, 62078,
).map { port -> PORTS.first { it.port == port } }

/** Ports d'où lire la page d'accueil, par ordre de préférence. */
internal val WEB_PORTS: List<Pair<Int, String>> = listOf(
    80 to "http", 443 to "https", 8080 to "http", 8443 to "https", 8123 to "http", 81 to "http", 8000 to "http",
    8081 to "http", 8888 to "http", 5000 to "http", 5001 to "https", 9443 to "https", 3000 to "http", 9000 to "http",
    9090 to "http", 10000 to "https", 8096 to "http", 32400 to "http", 1880 to "http", 8200 to "http",
)

/** Interface web à ouvrir dans le navigateur, par ordre de préférence. */
private val BROWSER_PORTS: List<Pair<Int, String>> = listOf(
    80 to "http", 443 to "https", 8123 to "http", 8080 to "http", 8443 to "https", 5000 to "http", 5001 to "https",
    8000 to "http", 8081 to "http", 8888 to "http", 81 to "http", 9443 to "https", 3000 to "http", 9000 to "http",
    9090 to "http", 10000 to "https", 8096 to "http", 32400 to "http", 1880 to "http",
)

/** Adresse de l'interface web d'un appareil, d'après ses ports ouverts. */
fun webUrl(ip: Ipv4, ports: Collection<Int>): String? {
    val (port, scheme) = BROWSER_PORTS.firstOrNull { it.first in ports } ?: return null
    return if (port == 80 || port == 443) "$scheme://$ip/" else "$scheme://$ip:$port/"
}

internal fun isShelly(web: String): Boolean = web.lowercase().contains("shelly")

/** Type d'appareil probable d'après les ports ouverts et la page web (titre, logiciel du serveur). */
fun deviceHint(ports: Collection<Int>, web: String): DeviceHint? {
    fun has(vararg candidates: Int) = candidates.any { it in ports }
    return when {
        isShelly(web) -> DeviceHint(DeviceKind.IOT, "Module Shelly")
        has(8123) -> DeviceHint(DeviceKind.SMART_HOME, "Home Assistant")
        has(1883, 8883) -> DeviceHint(DeviceKind.SMART_HOME, "Broker MQTT")
        // Avant le RTSP : les box diffusent aussi la télévision.
        has(53) -> DeviceHint(DeviceKind.ROUTER, "Box ou routeur")
        has(8291) -> DeviceHint(DeviceKind.ROUTER, "Routeur MikroTik")
        has(6053) -> DeviceHint(DeviceKind.IOT, "Module ESPHome")
        has(6668) -> DeviceHint(DeviceKind.IOT, "Module Tuya")
        // Port 9999 : seul port des prises Kasa, mais aussi port libre courant ailleurs.
        has(9999) && ports.size <= 2 -> DeviceHint(DeviceKind.IOT, "Prise TP-Link Kasa")
        has(55443) -> DeviceHint(DeviceKind.IOT, "Ampoule Yeelight")
        // Avant le RTSP : un PC peut aussi relayer des flux vidéo.
        has(3389) -> DeviceHint(DeviceKind.COMPUTER, "PC Windows")
        has(554, 8554, 37777, 34567) -> DeviceHint(DeviceKind.CAMERA, "Caméra ou enregistreur")
        has(62078) -> DeviceHint(DeviceKind.PHONE, "iPhone ou iPad")
        has(9100, 631, 515) -> DeviceHint(DeviceKind.PRINTER, "Imprimante")
        has(8008, 8009) -> DeviceHint(DeviceKind.TV, "Appareil Google Cast")
        has(6466) -> DeviceHint(DeviceKind.TV, "Android TV")
        has(8060) -> DeviceHint(DeviceKind.TV, "Lecteur Roku")
        has(1400) -> DeviceHint(DeviceKind.SPEAKER, "Enceinte Sonos")
        has(445) && has(5000, 5001) -> DeviceHint(DeviceKind.NAS, "NAS")
        has(7000) -> DeviceHint(DeviceKind.OTHER, "Appareil Apple")
        has(32400, 8096) -> DeviceHint(DeviceKind.SERVER, "Serveur multimédia")
        has(5555) -> DeviceHint(DeviceKind.TV, "Appareil Android (ADB)")
        has(502) -> DeviceHint(DeviceKind.IOT, "Automate (Modbus)")
        has(445, 139) -> DeviceHint(DeviceKind.COMPUTER, "Ordinateur ou NAS")
        has(22, 2222) -> DeviceHint(DeviceKind.SERVER, "Serveur ou nano-ordinateur")
        else -> null
    }
}

/** Titre d'une page HTML, espaces normalisés, 120 caractères au plus. */
fun htmlTitle(html: String): String? {
    // Seules les lettres ASCII changent de casse : les positions restent identiques.
    val lower = String(CharArray(html.length) { i -> html[i].let { if (it in 'A'..'Z') it + 32 else it } })
    val tag = lower.indexOf("<title").takeIf { it >= 0 } ?: return null
    val open = lower.indexOf('>', tag).takeIf { it >= 0 } ?: return null
    val start = open + 1
    val end = lower.indexOf("</title", start).takeIf { it >= 0 } ?: return null
    val text = html.substring(start, end)
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
    val normalized = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    return normalized.takeIf { it.isNotEmpty() }?.take(120)
}
