package io.github.kosni68.scannerip.core

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class ReverseDnsTest {
    /** Réponse PTR à une question, avec les données (nom) fournies. */
    private fun ptrReply(query: ByteArray, rdata: ByteArray): ByteArray {
        val reply = query.copyOf()
        reply[2] = 0x81.toByte()
        reply[3] = 0x80.toByte()
        reply[7] = 1
        val record = byteArrayOf(0xc0.toByte(), 0x0c, 0, 12, 0, 1, 0, 0, 0, 60, (rdata.size shr 8).toByte(), rdata.size.toByte())
        return reply + record + rdata
    }

    private fun encoded(name: String): ByteArray =
        name.split('.').flatMap { listOf(it.length.toByte()) + it.encodeToByteArray().toList() }.toByteArray() + 0.toByte()

    private val ip = Ipv4.parse("192.168.1.165")!!

    @Test
    fun buildsPtrQueriesAndReadsAnswers() {
        val query = ptrQuery(0x1234, ip)
        assertEquals(0x12, query[0].toInt())
        assertEquals(0x34, query[1].toInt())
        assertEquals("165.1.168.192.in-addr.arpa", readName(query, query.size, 12))
        assertEquals(listOf<Byte>(0, 12, 0, 1), query.takeLast(4), "type PTR, classe IN")

        val reply = ptrReply(query, encoded("shellyswitch25-8caab5000001.home"))
        assertEquals(PtrAnswer.Name("shellyswitch25-8caab5000001.home"), ptrResponse(reply, reply.size, 0x1234))
        assertNull(ptrResponse(reply, reply.size, 0x4321), "autre requête")
        assertNull(ptrResponse(query, query.size, 0x1234), "question, pas réponse")
        assertNull(ptrResponse(reply, 20, 0x1234), "paquet tronqué")

        // Nom compressé : « box » suivi d'un pointeur vers « arpa » (octet 34).
        val compressed = ptrReply(query, byteArrayOf(3, 'b'.code.toByte(), 'o'.code.toByte(), 'x'.code.toByte(), 0xc0.toByte(), 34))
        assertEquals(PtrAnswer.Name("box.arpa"), ptrResponse(compressed, compressed.size, 0x1234))

        // Nom inconnu du serveur (NXDOMAIN) et boucle de pointeurs (réponse à l'octet 56).
        val unknown = query.copyOf().also {
            it[2] = 0x81.toByte()
            it[3] = 0x83.toByte()
        }
        assertEquals(PtrAnswer.Unknown, ptrResponse(unknown, unknown.size, 0x1234))
        val looping = ptrReply(query, byteArrayOf(0xc0.toByte(), 56))
        assertEquals(PtrAnswer.Unknown, ptrResponse(looping, looping.size, 0x1234))
    }

    @Test
    fun reverseLookupAsksTheLocalDnsServer() = runBlocking {
        val server = DatagramSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
        thread {
            server.use {
                val buffer = ByteArray(512)
                val request = DatagramPacket(buffer, buffer.size)
                it.receive(request)
                // Paquet étranger d'abord : ignoré par le client.
                it.send(DatagramPacket(ByteArray(4), 4, request.socketAddress))
                val reply = ptrReply(buffer.copyOf(request.length), encoded("camera-entree.home"))
                it.send(DatagramPacket(reply, reply.size, request.socketAddress))
            }
        }
        val name = ptrLookup(InetSocketAddress(InetAddress.getLoopbackAddress(), server.localPort), ip, 2000)
        assertEquals("camera-entree.home", name)
    }

    @Test
    fun silentDnsServerTimesOut() = runBlocking {
        DatagramSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).use { server ->
            val started = System.nanoTime()
            assertNull(ptrLookup(InetSocketAddress(InetAddress.getLoopbackAddress(), server.localPort), ip, 300))
            assert((System.nanoTime() - started) / 1_000_000 < 2000)
        }
    }
}
