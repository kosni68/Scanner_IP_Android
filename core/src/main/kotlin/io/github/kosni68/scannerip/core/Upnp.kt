package io.github.kosni68.scannerip.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/*
 * UPnP : box, téléviseurs, enceintes, NAS, imprimantes et consoles répondent à une
 * recherche SSDP (port UDP 1900) par l'adresse de leur fiche descriptive (XML), qui
 * donne leur nom, leur fabricant, leur modèle et souvent leur numéro de série. Seules
 * les fiches servies par l'appareil qui a répondu sont lues.
 */

private const val SSDP_PORT = 1900
private const val SSDP_GROUP = "239.255.255.250"
private const val DESCRIPTION_MAX_BYTES = 64 * 1024

/** Fiches descriptives retenues par appareil, au plus. */
private const val MAX_LOCATIONS = 4

/** Réponses SSDP d'un appareil. */
internal data class SsdpResponse(
    /** Adresses des fiches descriptives, celle de l'appareil racine en premier. */
    val locations: List<String> = emptyList(),
    /** Système et pile UPnP (« Linux/4.9 UPnP/1.0 Sonos/80.1 »). */
    val server: String? = null,
    /** Types d'appareils et de services annoncés (`urn:…`). */
    val types: Set<String> = emptySet(),
) {
    fun merge(headers: Map<String, String>): SsdpResponse {
        val st = headers["st"] ?: headers["nt"]
        val location = headers["location"]?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        val locations = when {
            location == null || location in locations -> locations
            st == "upnp:rootdevice" -> listOf(location) + locations
            else -> locations + location
        }.take(MAX_LOCATIONS)
        return copy(
            locations = locations,
            server = server ?: headers["server"]?.let(::cleanValue),
            types = if (st != null && st.startsWith("urn:", ignoreCase = true) && types.size < 32) types + st else types,
        )
    }
}

/** Fiche UPnP d'un appareil. */
data class UpnpInfo(
    val friendlyName: String? = null,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val modelNumber: String? = null,
    val modelDescription: String? = null,
    val serialNumber: String? = null,
    /** Type d'appareil (`urn:schemas-upnp-org:device:MediaRenderer:1`). */
    val deviceType: String? = null,
    /** Interface web indiquée par la fiche. */
    val presentationUrl: String? = null,
    /** Système et pile UPnP (en-tête `SERVER`). */
    val server: String? = null,
    /** Types d'appareils et de services annoncés, en clair (« MediaRenderer », « AVTransport »). */
    val services: List<String> = emptyList(),
) {
    /** Modèle : nom et numéro, sans répétition. */
    val model: String?
        get() = listOfNotNull(modelName, modelNumber?.takeIf { n -> modelName?.contains(n, ignoreCase = true) != true })
            .joinToString(" ").ifEmpty { null }

    /** Type d'appareil abrégé (« MediaRenderer »). */
    val deviceTypeName: String? get() = deviceType?.let(::upnpTypeName)
}

/** Nom court d'un type UPnP (`urn:schemas-upnp-org:device:MediaRenderer:1` → `MediaRenderer`). */
internal fun upnpTypeName(urn: String): String {
    val parts = urn.split(':')
    return if (parts.size >= 5) parts[parts.size - 2] else urn
}

/** Requête de recherche SSDP. */
internal fun mSearch(host: String, st: String, userAgent: String): ByteArray = (
    "M-SEARCH * HTTP/1.1\r\n" +
        "HOST: $host\r\n" +
        "MAN: \"ssdp:discover\"\r\n" +
        "MX: 2\r\n" +
        "ST: $st\r\n" +
        "USER-AGENT: $userAgent UPnP/1.1\r\n" +
        "\r\n"
    ).encodeToByteArray()

/** En-têtes d'une réponse SSDP (noms en minuscules) ; `null` si ce n'est pas une réponse positive. */
internal fun parseSsdpResponse(text: String): Map<String, String>? {
    val lines = text.split("\r\n", "\n")
    val status = lines.firstOrNull()?.trim() ?: return null
    if (!status.startsWith("HTTP/", ignoreCase = true) || !status.contains(" 200")) return null
    return lines.drop(1).mapNotNull { line ->
        val colon = line.indexOf(':').takeIf { it > 0 } ?: return@mapNotNull null
        line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
    }.toMap()
}

/** Recherche SSDP en multidiffusion : réponses par appareil. */
internal fun ssdpSweep(local: Ipv4?, timeoutMs: Int, userAgent: String): Map<Ipv4, SsdpResponse> {
    val found = HashMap<Ipv4, SsdpResponse>()
    try {
        openMulticastSocket(local, ttl = 2).use { socket ->
            val group = InetSocketAddress(InetAddress.getByName(SSDP_GROUP), SSDP_PORT)
            val queries = listOf("ssdp:all", "upnp:rootdevice").map { mSearch("$SSDP_GROUP:$SSDP_PORT", it, userAgent) }
            val buffer = ByteArray(4096)
            repeat(2) {
                queries.forEach { socket.send(DatagramPacket(it, it.size, group)) }
                socket.receiveUntil(buffer, timeoutMs / 2) { packet ->
                    val source = Ipv4.of(packet.address)
                    val headers = parseSsdpResponse(String(buffer, 0, packet.length, Charsets.ISO_8859_1))
                    if (source != null && source.isLocal && headers != null) {
                        found[source] = (found[source] ?: SsdpResponse()).merge(headers)
                    }
                    false
                }
            }
        }
    } catch (e: IOException) {
        // Multidiffusion indisponible : les réponses reçues jusque-là sont gardées.
    }
    return found
}

/** Recherche SSDP adressée à un seul appareil ; `null` s'il ne répond pas. */
internal suspend fun ssdpQuery(
    ip: Ipv4,
    timeoutMs: Int,
    userAgent: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    port: Int = SSDP_PORT,
): SsdpResponse? = runInterruptible(dispatcher) {
    try {
        DatagramSocket().use { socket ->
            socket.connect(InetSocketAddress(ip.toInetAddress(), port))
            val query = mSearch("$ip:$port", "ssdp:all", userAgent)
            socket.send(DatagramPacket(query, query.size))
            var response: SsdpResponse? = null
            val buffer = ByteArray(4096)
            socket.receiveUntil(buffer, timeoutMs) { packet ->
                parseSsdpResponse(String(buffer, 0, packet.length, Charsets.ISO_8859_1))?.let {
                    response = (response ?: SsdpResponse()).merge(it)
                }
                false
            }
            response
        }
    } catch (e: IOException) {
        null
    }
}

/** L'adresse désigne-t-elle bien l'appareil [ip], en HTTP ou HTTPS ? */
internal fun isOnHost(url: String, ip: Ipv4): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    return (scheme == "http" || scheme == "https") && uri.host == ip.toString()
}

/** Fiche UPnP de l'appareil [ip], d'après ses réponses SSDP. */
internal suspend fun upnpInfo(web: WebClient, ip: Ipv4, ssdp: SsdpResponse): UpnpInfo {
    val announced = UpnpInfo(server = ssdp.server, services = ssdp.types.map(::upnpTypeName).distinct())
    for (location in ssdp.locations.filter { isOnHost(it, ip) }) {
        val response = web.get(location, DESCRIPTION_MAX_BYTES) ?: continue
        if (response.status !in 200..299) continue
        val description = parseUpnpDescription(response.body.decodeToString(), location, ip) ?: continue
        return description.copy(server = announced.server, services = announced.services)
    }
    return announced
}

/** Fiche descriptive UPnP (XML) : champs de l'appareil racine ; `null` si ce n'en est pas une. */
internal fun parseUpnpDescription(xml: String, location: String, ip: Ipv4): UpnpInfo? {
    fun field(tag: String): String? =
        Regex("<$tag(?:\\s[^>]*)?>(.*?)</$tag\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(xml)?.groupValues?.get(1)?.let(::xmlText)

    val deviceType = field("deviceType") ?: return null
    val presentation = field("presentationURL")?.let { url ->
        runCatching { URI(location).resolve(url.trim()).toString() }.getOrNull()
    }?.takeIf { isOnHost(it, ip) }
    return UpnpInfo(
        friendlyName = field("friendlyName"),
        manufacturer = field("manufacturer"),
        modelName = field("modelName"),
        modelNumber = field("modelNumber"),
        modelDescription = field("modelDescription"),
        serialNumber = field("serialNumber"),
        deviceType = deviceType,
        presentationUrl = presentation,
    )
}

/** Texte d'un élément XML : section CDATA, entités, espaces normalisés. */
internal fun xmlText(raw: String): String? {
    val text = raw.trim().removePrefix("<![CDATA[").removeSuffix("]]>")
    val decoded = Regex("&(#x?[0-9a-fA-F]+|lt|gt|quot|apos|amp);").replace(text) { match ->
        when (val entity = match.groupValues[1]) {
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "amp" -> "&"
            else -> {
                val code = if (entity.startsWith("#x", ignoreCase = true)) {
                    entity.substring(2).toIntOrNull(16)
                } else {
                    entity.substring(1).toIntOrNull()
                }
                code?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: ""
            }
        }
    }
    return cleanValue(decoded)
}
