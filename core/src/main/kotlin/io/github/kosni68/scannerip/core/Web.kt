package io.github.kosni68.scannerip.core

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.zip.GZIPInputStream
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private const val TITLE_MAX_BYTES = 32 * 1024

/** Taille maximale d'un document JSON lu sur un appareil (configuration d'un module Shelly Pro comprise). */
private const val JSON_MAX_BYTES = 128 * 1024

/** Page d'accueil d'un appareil : titre et logiciel du serveur web. */
data class WebInfo(val title: String? = null, val server: String? = null) {
    /** Titre et logiciel du serveur, pour reconnaître l'appareil. */
    val text: String get() = listOfNotNull(title, server).joinToString(" ")
}

/**
 * Client HTTP en lecture seule pour les appareils du réseau local. Les certificats
 * auto-signés de ces appareils sont acceptés : seules des pages publiques sont lues,
 * aucun identifiant n'est envoyé. Les redirections ne sont suivies que vers le même
 * appareil.
 */
internal class WebClient(private val timeoutMs: Int, private val userAgent: String) {
    class Response(val status: Int, val server: String?, val body: ByteArray, val complete: Boolean)

    suspend fun get(url: String, maxBytes: Int, stopAt: ((ByteArray) -> Boolean)? = null): Response? =
        runInterruptible(Dispatchers.IO) { fetch(url, maxBytes, stopAt) }

    private fun fetch(url: String, maxBytes: Int, stopAt: ((ByteArray) -> Boolean)?): Response? {
        // URI : rejette les adresses mal formées que URL accepte.
        var current = runCatching { URI(url).toURL() }.getOrNull() ?: return null
        for (attempt in 0..3) {
            val connection = try {
                current.openConnection() as HttpURLConnection
            } catch (e: IOException) {
                return null
            }
            try {
                if (connection is HttpsURLConnection) {
                    connection.sslSocketFactory = trustAllSockets
                    connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
                }
                connection.instanceFollowRedirects = false
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                connection.setRequestProperty("User-Agent", userAgent)
                // Pages compressées décodées ici, y compris celles que certains modules
                // (Shelly) envoient compressées sans qu'on le demande.
                connection.setRequestProperty("Accept-Encoding", "identity")
                val status = connection.responseCode
                val location = connection.getHeaderField("Location")
                if (status in 300..399 && location != null && attempt < 3) {
                    val next = runCatching { current.toURI().resolve(location.trim()).toURL() }.getOrNull()
                    if (next != null && next.host.equals(current.host, ignoreCase = true)) {
                        current = next
                        continue
                    }
                }
                val server = connection.getHeaderField("Server")?.trim()?.take(80)?.takeIf { it.isNotEmpty() }
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                val (body, complete) = stream?.use { readBody(it, maxBytes, stopAt) } ?: (ByteArray(0) to true)
                return Response(status, server, body, complete)
            } catch (e: IOException) {
                return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    /** Titre de la page d'accueil et logiciel du serveur web. */
    suspend fun webInfo(baseUrl: String): WebInfo? {
        val response = get("$baseUrl/", TITLE_MAX_BYTES) { body ->
            String(body, Charsets.ISO_8859_1).lowercase().contains("</title>")
        } ?: return null
        return WebInfo(title = htmlTitle(response.body.decodeToString()), server = response.server)
    }

    /** Document JSON ; `null` si la requête échoue, si l'appareil exige des identifiants ou si le document est trop grand. */
    suspend fun json(url: String): JsonObject? {
        val response = get(url, JSON_MAX_BYTES) ?: return null
        if (response.status !in 200..299 || !response.complete) return null
        return try {
            Json.parseToJsonElement(response.body.decodeToString()) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

/**
 * Corps d'une réponse, décompressé s'il commence par la signature gzip, limité à
 * [maxBytes] ; `complete` est faux si la limite ou [stopAt] a interrompu la lecture.
 */
internal fun readBody(raw: InputStream, maxBytes: Int, stopAt: ((ByteArray) -> Boolean)? = null): Pair<ByteArray, Boolean> {
    val buffered = BufferedInputStream(raw)
    buffered.mark(2)
    val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
    buffered.reset()
    val out = ByteArrayOutputStream()
    var complete = false
    try {
        val stream = if (gzip) GZIPInputStream(buffered) else buffered
        val chunk = ByteArray(4096)
        while (true) {
            val n = stream.read(chunk)
            if (n < 0) {
                complete = true
                break
            }
            out.write(chunk, 0, n)
            if (out.size() > maxBytes) break
            if (stopAt?.invoke(out.toByteArray()) == true) break
        }
    } catch (e: IOException) {
        // Corps tronqué ou mal compressé : ce qui a été lu est gardé.
    }
    val bytes = out.toByteArray()
    return (if (bytes.size > maxBytes) bytes.copyOf(maxBytes) else bytes) to (complete && bytes.size <= maxBytes)
}

/** Connexions TLS sans vérification du certificat, réservées aux pages des appareils locaux. */
private val trustAllSockets: SSLSocketFactory by lazy {
    val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }.socketFactory
}
