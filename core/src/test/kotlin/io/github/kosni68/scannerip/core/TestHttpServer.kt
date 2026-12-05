package io.github.kosni68.scannerip.core

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import java.util.zip.GZIPOutputStream

/** Serveur HTTP local pour les tests : corps fixes par chemin, 404 sinon. */
internal class TestHttpServer(
    private val pages: Map<String, String>,
    private val headers: Map<String, String> = emptyMap(),
    private val gzip: Boolean = false,
) : AutoCloseable {
    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            val path = exchange.requestURI.path
            requests += path
            val page = pages[path]
            headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
            if (page == null) {
                exchange.sendResponseHeaders(404, -1)
            } else {
                val body = if (gzip) {
                    // Envoyée compressée même sans « Accept-Encoding », comme certains modules.
                    exchange.responseHeaders.add("Content-Encoding", "gzip")
                    ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(page.encodeToByteArray()) } }.toByteArray()
                } else {
                    page.encodeToByteArray()
                }
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            exchange.close()
        }
        start()
    }

    val port: Int get() = server.address.port

    val baseUrl: String get() = "http://127.0.0.1:$port"

    override fun close() = server.stop(0)
}
