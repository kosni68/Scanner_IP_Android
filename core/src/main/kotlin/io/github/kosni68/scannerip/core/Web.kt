package io.github.kosni68.scannerip.core

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.security.auth.x500.X500Principal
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

/** Page d'accueil d'un appareil. */
data class WebInfo(
    /** Adresse lue (`http://192.168.1.20/`). */
    val url: String? = null,
    /** Code de réponse HTTP. */
    val status: Int? = null,
    val title: String? = null,
    /** Logiciel du serveur web (en-tête `Server`). */
    val server: String? = null,
    /** Technologie de la page (en-tête `X-Powered-By`). */
    val poweredBy: String? = null,
    /** Domaine d'authentification (en-tête `WWW-Authenticate`), qui nomme souvent le modèle. */
    val authRealm: String? = null,
    /** Certificat présenté en HTTPS. */
    val tls: TlsInfo? = null,
) {
    /** Titre, logiciel du serveur et domaine d'authentification, pour reconnaître l'appareil. */
    val text: String get() = listOfNotNull(title, server, poweredBy, authRealm, tls?.subject).joinToString(" ")

    /** Adresse de base, sans barre oblique finale (`http://192.168.1.20:80`). */
    internal val base: String? get() = url?.removeSuffix("/")
}

/** Certificat TLS d'un appareil. */
data class TlsInfo(
    /** Titulaire (« CN=fritz.box, O=AVM »). */
    val subject: String?,
    /** Émetteur. */
    val issuer: String?,
    /** Fin de validité (millisecondes depuis 1970). */
    val notAfterMillis: Long?,
    /** Autres noms du certificat (DNS, adresses). */
    val altNames: List<String>,
    /** Certificat émis par l'appareil lui-même. */
    val selfSigned: Boolean,
)

/** Titre générique d'une page d'erreur (« 404 Not Found », « Unauthorized »). */
private val ERROR_TITLE = Regex("\\b(\\d{3}|not found|unauthori[sz]ed|forbidden|error|erreur)\\b", RegexOption.IGNORE_CASE)

/**
 * Client HTTP en lecture seule pour les appareils du réseau local. Les certificats
 * auto-signés de ces appareils sont acceptés : seules des pages publiques sont lues,
 * aucun identifiant n'est envoyé. Les redirections ne sont suivies que vers le même
 * appareil.
 */
internal class WebClient(private val timeoutMs: Int, private val userAgent: String) {
    class Response(
        val status: Int,
        val server: String?,
        val body: ByteArray,
        val complete: Boolean,
        val poweredBy: String? = null,
        val authenticate: String? = null,
        val certificate: X509Certificate? = null,
    )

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
                fun header(name: String) = connection.getHeaderField(name)?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
                val certificate = (connection as? HttpsURLConnection)?.let { https ->
                    runCatching { https.serverCertificates.firstOrNull() as? X509Certificate }.getOrNull()
                }
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                val (body, complete) = stream?.use { readBody(it, maxBytes, stopAt) } ?: (ByteArray(0) to true)
                return Response(
                    status = status,
                    server = header("Server")?.take(80),
                    body = body,
                    complete = complete,
                    poweredBy = header("X-Powered-By"),
                    authenticate = header("WWW-Authenticate"),
                    certificate = certificate,
                )
            } catch (e: IOException) {
                return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    /** Page d'accueil : titre, en-têtes et certificat. */
    suspend fun webInfo(baseUrl: String): WebInfo? {
        val url = "$baseUrl/"
        val response = get(url, TITLE_MAX_BYTES) { body ->
            String(body, Charsets.ISO_8859_1).lowercase().contains("</title>")
        } ?: return null
        val title = htmlTitle(response.body.decodeToString())
            ?.takeUnless { response.status >= 400 && ERROR_TITLE.containsMatchIn(it) }
        return WebInfo(
            url = url,
            status = response.status,
            title = title,
            server = response.server,
            poweredBy = response.poweredBy?.let(::cleanValue),
            authRealm = response.authenticate?.let(::authRealm),
            tls = response.certificate?.let(::tlsInfo),
        )
    }

    /** Texte d'un document (fiche UPnP…) ; `null` si la requête échoue. */
    suspend fun text(url: String, maxBytes: Int): String? =
        get(url, maxBytes)?.takeIf { it.status in 200..299 }?.body?.decodeToString()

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

/** Domaine d'un en-tête `WWW-Authenticate` (`Basic realm="NETGEAR R7000"` → `NETGEAR R7000`). */
internal fun authRealm(header: String): String? =
    Regex("realm=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)?.let(::cleanValue)

/** Titulaire, émetteur, validité et autres noms d'un certificat. */
internal fun tlsInfo(certificate: X509Certificate): TlsInfo {
    val altNames = runCatching {
        certificate.subjectAlternativeNames.orEmpty()
            // 2 : nom DNS ; 7 : adresse IP.
            .filter { (it.getOrNull(0) as? Int).let { type -> type == 2 || type == 7 } }
            .mapNotNull { it.getOrNull(1) as? String }
    }.getOrDefault(emptyList())
    return TlsInfo(
        subject = distinguishedName(certificate.subjectX500Principal),
        issuer = distinguishedName(certificate.issuerX500Principal),
        notAfterMillis = runCatching { certificate.notAfter.time }.getOrNull(),
        altNames = altNames.distinct().take(8),
        selfSigned = certificate.subjectX500Principal == certificate.issuerX500Principal,
    )
}

/** Nom distinctif réduit au nom commun, à l'organisation et à son service (« CN=…, O=… »). */
internal fun distinguishedName(principal: X500Principal): String? {
    val parts = splitDn(principal.getName(X500Principal.RFC2253))
        .mapNotNull { part ->
            val key = part.substringBefore('=').trim().uppercase()
            val value = part.substringAfter('=', "").trim()
            if (key in setOf("CN", "O", "OU") && value.isNotEmpty() && !value.startsWith("#")) "$key=$value" else null
        }
    return parts.joinToString(", ").ifEmpty { null }?.let(::cleanValue)
}

/** Éléments d'un nom distinctif RFC 2253, virgules échappées comprises. */
private fun splitDn(name: String): List<String> {
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var escaped = false
    for (c in name) {
        when {
            escaped -> {
                current.append(c)
                escaped = false
            }
            c == '\\' -> escaped = true
            c == ',' -> {
                parts += current.toString()
                current.clear()
            }
            else -> current.append(c)
        }
    }
    parts += current.toString()
    return parts
}
