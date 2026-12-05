package io.github.kosni68.scannerip.core

/** Port TCP sondé et service habituel. */
data class OpenPort(val port: Int, val service: String)

/** Ports sondés et service habituel. */
val PORTS: List<OpenPort> = listOf(
    OpenPort(21, "FTP"),
    OpenPort(22, "SSH"),
    OpenPort(23, "Telnet"),
    OpenPort(53, "DNS"),
    OpenPort(80, "HTTP"),
    OpenPort(139, "NetBIOS"),
    OpenPort(443, "HTTPS"),
    OpenPort(445, "SMB"),
    OpenPort(554, "RTSP"),
    OpenPort(631, "IPP"),
    OpenPort(1400, "Sonos"),
    OpenPort(1883, "MQTT"),
    OpenPort(3389, "Bureau à distance"),
    OpenPort(5000, "UPnP / DSM"),
    OpenPort(5900, "VNC"),
    OpenPort(6053, "ESPHome"),
    OpenPort(6668, "Tuya"),
    OpenPort(7000, "AirPlay"),
    OpenPort(8008, "Google Cast"),
    OpenPort(8080, "HTTP"),
    OpenPort(8123, "Home Assistant"),
    OpenPort(8443, "HTTPS"),
    OpenPort(8883, "MQTT TLS"),
    OpenPort(9100, "Impression"),
    OpenPort(62078, "Apple iOS"),
)

/** Ports d'où lire le titre de la page web, par ordre de préférence. */
internal val WEB_PORTS: List<Pair<Int, String>> = listOf(80 to "http", 8080 to "http", 443 to "https", 8443 to "https")

/** Interface web à ouvrir dans le navigateur, par ordre de préférence. */
private val BROWSER_PORTS: List<Pair<Int, String>> =
    listOf(80 to "http", 443 to "https", 8123 to "http", 8080 to "http", 8443 to "https")

/** Adresse de l'interface web d'un appareil, d'après ses ports ouverts. */
fun webUrl(ip: Ipv4, ports: Collection<Int>): String? {
    val (port, scheme) = BROWSER_PORTS.firstOrNull { it.first in ports } ?: return null
    return if (port == 80 || port == 443) "$scheme://$ip/" else "$scheme://$ip:$port/"
}

internal fun isShelly(web: String): Boolean = web.lowercase().contains("shelly")

/** Type d'appareil probable d'après les ports ouverts et la page web (titre, logiciel du serveur). */
fun deviceHint(ports: Collection<Int>, web: String): String? {
    fun has(port: Int) = port in ports
    return when {
        isShelly(web) -> "Module Shelly"
        has(8123) -> "Home Assistant"
        has(1883) || has(8883) -> "Broker MQTT"
        // Avant le RTSP : les box diffusent aussi la télévision.
        has(53) -> "Box ou routeur"
        has(6053) -> "Module ESPHome"
        has(6668) -> "Module Tuya"
        // Avant le RTSP : un PC peut aussi relayer des flux vidéo.
        has(3389) -> "PC Windows"
        has(554) -> "Caméra ou enregistreur"
        has(62078) -> "iPhone ou iPad"
        has(9100) || has(631) -> "Imprimante"
        has(8008) -> "Appareil Google Cast"
        has(1400) -> "Enceinte Sonos"
        has(445) && has(5000) -> "NAS"
        has(7000) -> "Appareil Apple"
        has(445) || has(139) -> "Ordinateur ou NAS"
        has(22) -> "Serveur ou nano-ordinateur"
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
