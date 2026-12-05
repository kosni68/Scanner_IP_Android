package io.github.kosni68.scannerip.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class ScannerTest {
    private val loopback = Ipv4.parse("127.0.0.1")!!

    @Test
    fun readsCompressedPageTitleAndServer() = runBlocking {
        TestHttpServer(
            mapOf("/" to "<html><head><title>Shelly Switch</title></head><body></body></html>"),
            headers = mapOf("Server" to "Mongoose/6.18"),
            gzip = true,
        ).use { server ->
            val info = WebClient(3000, "test").webInfo(server.baseUrl)
            assertEquals(
                WebInfo(url = "${server.baseUrl}/", status = 200, title = "Shelly Switch", server = "Mongoose/6.18"),
                info,
            )
        }
    }

    @Test
    fun limitsTheBodyLength() {
        val (body, complete) = readBody(ByteArrayInputStream(ByteArray(10_000)), 4096)
        assertEquals(4096, body.size)
        assertFalse(complete)
        val (small, done) = readBody(ByteArrayInputStream("{}".encodeToByteArray()), 4096)
        assertEquals("{}", small.decodeToString())
        assertTrue(done)
    }

    @Test
    fun probesOpenAndClosedPorts() = runBlocking {
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { listener ->
            assertEquals(PortState.OPEN, probePort(loopback, listener.localPort, 3000).state)
        }
        // Port libéré : la connexion est refusée (sous Windows, après environ une seconde).
        val closed = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { it.localPort }
        assertEquals(PortState.REFUSED, probePort(loopback, closed, 5000).state)
        // Adresse de documentation : aucune réponse.
        assertEquals(PortState.SILENT, probePort(Ipv4.parse("192.0.2.1")!!, 80, 300).state)
    }

    @Test
    fun recognisesRefusedConnections() {
        // Android et Linux.
        assertTrue(isRefusal(ConnectException("Connection refused")))
        // Windows en français.
        assertTrue(isRefusal(IOException("Le système distant a refusé la connexion réseau")))
        assertFalse(isRefusal(NoRouteToHostException("No route to host")))
        assertFalse(isRefusal(ConnectException("Connection timed out")))
    }

    @Test
    fun scansTheLoopbackAndPublishesProgress() = runBlocking {
        ServerSocket().use { listener ->
            // Port 8080 de la boucle locale s'il est libre, sinon le scan trouve tout de même l'adresse.
            runCatching { listener.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 8080)) }
            val snapshots = mutableListOf<ScanSnapshot>()
            // Sans recherche en multidiffusion : le test n'envoie rien sur le réseau local.
            val options = ScanOptions(aliveConnectTimeoutMs = 5000, silentConnectTimeoutMs = 5000, multicastDiscovery = false)
            val result = NetworkScanner(options).scan("127.0.0.1", listOf(loopback)) { snapshots += it }
            assertEquals(ScanState.DONE, result.state)
            assertEquals(1, result.scanned)
            val host = assertNotNull(result.hosts.singleOrNull())
            assertEquals(loopback, host.ip)
            if (listener.isBound) assertTrue(8080 in host.ports, "${host.openPorts}")
            assertEquals(listOf(ScanPhase.PING, ScanPhase.PORTS, ScanPhase.DETAILS), snapshots.map { it.phase }.distinct())
            assertTrue(snapshots.dropLast(1).all { it.state == ScanState.RUNNING })
        }
    }
}
