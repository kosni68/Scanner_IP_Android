package io.github.kosni68.scannerip.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/*
 * Bannières : SSH, FTP, SMTP, POP3, IMAP, Telnet, MySQL et VNC se présentent dès la
 * connexion, souvent avec leur logiciel, sa version et le système (« OpenSSH_9.2p1
 * Debian-2 »). Les caméras donnent leur serveur RTSP en réponse à une requête OPTIONS.
 * Rien d'autre n'est envoyé : aucune tentative de connexion.
 */

/** Ports dont le service se présente à la connexion ou à une requête RTSP OPTIONS. */
internal val BANNER_PORTS: Set<Int> = setOf(21, 22, 23, 25, 110, 143, 554, 587, 2222, 3306, 5900, 8554)

private val RTSP_PORTS = setOf(554, 8554)
private const val BANNER_MAX_BYTES = 1024
private const val BANNER_MAX_CHARS = 120

/** Bannière du service [port] de [ip] ; `null` s'il ne se présente pas. */
internal suspend fun grabBanner(
    ip: Ipv4,
    port: Int,
    timeoutMs: Int,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    kind: Int = port,
): String? = runInterruptible(dispatcher) {
    try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip.toInetAddress(), port), timeoutMs)
            socket.soTimeout = timeoutMs
            val rtsp = kind in RTSP_PORTS
            if (rtsp) {
                val request = "OPTIONS rtsp://$ip:$port/ RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: ScannerIP\r\n\r\n"
                socket.getOutputStream().apply {
                    write(request.encodeToByteArray())
                    flush()
                }
            }
            parseBanner(kind, readBanner(socket.getInputStream(), rtsp, singlePacket = kind == 3306))
        }
    } catch (e: IOException) {
        null
    }
}

/** Début de la réponse : jusqu'à la fin de la première ligne (des en-têtes pour RTSP) ou au délai. */
private fun readBanner(input: InputStream, rtsp: Boolean, singlePacket: Boolean): ByteArray {
    val out = ByteArrayOutputStream()
    val chunk = ByteArray(512)
    try {
        while (out.size() < BANNER_MAX_BYTES) {
            val n = input.read(chunk)
            if (n < 0) break
            out.write(chunk, 0, n)
            if (singlePacket) break
            val text = out.toString(Charsets.ISO_8859_1.name())
            if (if (rtsp) "\r\n\r\n" in text else '\n' in text) break
        }
    } catch (e: SocketTimeoutException) {
        // Ce qui a été reçu est gardé.
    }
    return out.toByteArray()
}

/** Bannière lisible d'après les octets reçus sur [port]. */
internal fun parseBanner(port: Int, bytes: ByteArray): String? = when (port) {
    3306 -> mysqlVersion(bytes)
    in RTSP_PORTS -> rtspServer(bytes)
    23 -> firstLine(stripTelnet(bytes))
    5900 -> firstLine(bytes)?.let { line ->
        Regex("RFB (\\d{3})\\.(\\d{3})").find(line)
            ?.let { "Protocole RFB ${it.groupValues[1].toInt()}.${it.groupValues[2].toInt()}" } ?: line
    }
    else -> firstLine(bytes)?.let { line ->
        // Codes de réponse FTP, SMTP, POP3 et IMAP retirés : « 220 », « +OK », « * OK ».
        line.replace(Regex("^(\\d{3}[ -]+|\\+OK\\s+|\\* OK\\s+)"), "").trim().ifEmpty { null }
    }
}

/** Première ligne non vide, caractères de contrôle retirés. */
internal fun firstLine(bytes: ByteArray): String? {
    val text = String(bytes, Charsets.UTF_8).takeIf { '�' !in it } ?: String(bytes, Charsets.ISO_8859_1)
    return text.lineSequence()
        .map { line -> line.filter { !it.isISOControl() }.trim() }
        .firstOrNull { line -> line.isNotEmpty() && line.count { it.isLetterOrDigit() } * 2 >= line.length }
        ?.take(BANNER_MAX_CHARS)
}

/** Octets reçus sans les négociations Telnet (IAC). */
internal fun stripTelnet(bytes: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    var i = 0
    while (i < bytes.size) {
        val b = bytes[i].toInt() and 0xff
        if (b != 0xff) {
            out.write(b)
            i++
            continue
        }
        val command = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xff else break
        i += when (command) {
            in 0xfb..0xfe -> 3
            0xfa -> {
                var end = i + 2
                while (end + 1 < bytes.size && !(bytes[end] == 0xff.toByte() && bytes[end + 1] == 0xf0.toByte())) end++
                end + 2 - i
            }
            else -> 2
        }
    }
    return out.toByteArray()
}

/** Version annoncée par un serveur MySQL ou MariaDB (paquet d'accueil). */
internal fun mysqlVersion(bytes: ByteArray): String? {
    if (bytes.size < 6) return null
    return when (bytes[4].toInt() and 0xff) {
        0x0a -> {
            val end = (5 until bytes.size).firstOrNull { bytes[it] == 0.toByte() } ?: return null
            val version = String(bytes, 5, end - 5, Charsets.ISO_8859_1).takeIf { v -> v.all { it in ' '..'~' } } ?: return null
            if (version.contains("MariaDB", ignoreCase = true)) {
                "MariaDB " + version.removePrefix("5.5.5-").substringBefore("-MariaDB")
            } else {
                "MySQL $version"
            }
        }
        0xff -> "MySQL (connexion refusée à ce téléphone)"
        else -> null
    }
}

/** Logiciel d'un serveur RTSP (en-tête `Server`). */
internal fun rtspServer(bytes: ByteArray): String? {
    val lines = String(bytes, Charsets.ISO_8859_1).lines()
    if (lines.firstOrNull()?.startsWith("RTSP/", ignoreCase = true) != true) return null
    return lines.firstOrNull { it.startsWith("Server:", ignoreCase = true) }
        ?.substringAfter(':')?.trim()?.take(BANNER_MAX_CHARS)?.ifEmpty { null }
        ?: "Serveur RTSP"
}
