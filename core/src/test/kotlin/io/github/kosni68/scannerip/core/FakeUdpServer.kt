package io.github.kosni68.scannerip.core

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import kotlin.concurrent.thread

/** Serveur UDP local pour les tests : [answer] reçoit chaque requête et renvoie les réponses à envoyer. */
internal class FakeUdpServer(private val answer: (ByteArray) -> List<ByteArray>) : AutoCloseable {
    private val socket = DatagramSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))

    val port: Int get() = socket.localPort

    private val worker = thread(isDaemon = true) {
        val buffer = ByteArray(9000)
        while (true) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (e: SocketException) {
                break
            }
            for (reply in answer(buffer.copyOf(packet.length))) {
                socket.send(DatagramPacket(reply, reply.size, packet.socketAddress))
            }
        }
    }

    override fun close() {
        socket.close()
        worker.join(1000)
    }
}

/** Construction de réponses DNS pour les tests (noms non compressés). */
internal object DnsBuilder {
    fun name(name: String): ByteArray {
        val out = ByteArrayOutputStream()
        for (label in splitLabels(name)) {
            val bytes = label.encodeToByteArray()
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        return out.toByteArray()
    }

    fun ptr(target: String): ByteArray = name(target)

    fun srv(port: Int, target: String): ByteArray = byteArrayOf(0, 0, 0, 0, (port ushr 8).toByte(), port.toByte()) + name(target)

    fun txt(vararg entries: String): ByteArray {
        val out = ByteArrayOutputStream()
        for (entry in entries) {
            val bytes = entry.encodeToByteArray()
            out.write(bytes.size)
            out.write(bytes)
        }
        return out.toByteArray()
    }

    data class Rr(val name: String, val type: Int, val data: ByteArray)

    fun response(id: Int, answers: List<Rr>, additionals: List<Rr> = emptyList()): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) {
            out.write(v ushr 8 and 0xff)
            out.write(v and 0xff)
        }
        u16(id)
        u16(0x8400)
        u16(0)
        u16(answers.size)
        u16(0)
        u16(additionals.size)
        for (rr in answers + additionals) {
            out.write(name(rr.name))
            u16(rr.type)
            u16(0x8001) // Classe IN, bit « cache-flush » de mDNS.
            u16(0)
            u16(120)
            u16(rr.data.size)
            out.write(rr.data)
        }
        return out.toByteArray()
    }
}
