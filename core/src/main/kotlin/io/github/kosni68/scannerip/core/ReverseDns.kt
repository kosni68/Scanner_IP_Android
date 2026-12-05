package io.github.kosni68.scannerip.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Nom DNS d'une adresse (requête inverse PTR). La box connaît le nom de chaque
 * appareil qui lui a demandé une adresse (DHCP) et le publie dans son serveur DNS :
 * la question lui est posée directement, puis au résolveur du système.
 */

private val random = SecureRandom()

/** Nom DNS d'une adresse : serveurs DNS du réseau local, puis résolveur du système. */
internal suspend fun reverseDns(ip: Ipv4, resolvers: List<Ipv4>, timeoutMs: Int): String? {
    for (server in resolvers) {
        ptrLookup(InetSocketAddress(server.toInetAddress(), 53), ip, timeoutMs)?.let { return it }
    }
    return withTimeoutOrNull(timeoutMs.toLong()) {
        runInterruptible(Dispatchers.IO) {
            val name = try {
                InetAddress.getByAddress(ip.toInetAddress().address).canonicalHostName
            } catch (e: SecurityException) {
                null
            }
            name?.trimEnd('.')?.let(::validHostname)
        }
    }
}

/** Nom acceptable : non vide, 253 caractères au plus, pas une adresse IP. */
internal fun validHostname(name: String): String? =
    name.takeIf { it.isNotEmpty() && it.length <= 253 && Ipv4.parse(it) == null && ':' !in it }

/** Requête inverse (PTR) adressée directement à un serveur DNS. */
internal suspend fun ptrLookup(server: InetSocketAddress, ip: Ipv4, timeoutMs: Int): String? =
    runInterruptible(Dispatchers.IO) {
        try {
            DatagramSocket().use { socket ->
                socket.connect(server)
                val id = random.nextInt(0x10000)
                val query = ptrQuery(id, ip)
                socket.send(DatagramPacket(query, query.size))
                val buffer = ByteArray(1500)
                val deadline = System.nanoTime() + timeoutMs * 1_000_000L
                var name: String? = null
                // Paquets étrangers ignorés jusqu'à la réponse attendue ou l'échéance.
                while (true) {
                    val remaining = (deadline - System.nanoTime()) / 1_000_000L
                    if (remaining <= 0) break
                    socket.soTimeout = remaining.toInt().coerceAtLeast(1)
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val answer = ptrResponse(buffer, packet.length, id) ?: continue
                    name = (answer as? PtrAnswer.Name)?.name
                    break
                }
                name
            }
        } catch (e: SocketTimeoutException) {
            null
        } catch (e: IOException) {
            null
        }
    }

/** Réponse à une question PTR. */
internal sealed interface PtrAnswer {
    data class Name(val name: String) : PtrAnswer

    /** Le serveur ne connaît aucun nom pour cette adresse. */
    data object Unknown : PtrAnswer
}

/** Question PTR `d.c.b.a.in-addr.arpa`, récursion demandée. */
internal fun ptrQuery(id: Int, ip: Ipv4): ByteArray {
    val out = ArrayList<Byte>(48)
    out += (id ushr 8).toByte()
    out += id.toByte()
    out += listOf(0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0).map { it.toByte() }
    val (a, b, c, d) = ip.octets
    for (label in listOf(d.toString(), c.toString(), b.toString(), a.toString(), "in-addr", "arpa")) {
        out += label.length.toByte()
        out += label.encodeToByteArray().toList()
    }
    out += listOf(0, 0, 12, 0, 1).map { it.toByte() }
    return out.toByteArray()
}

private fun ByteArray.u8(index: Int, length: Int): Int? = if (index in 0 until length) this[index].toInt() and 0xff else null

private fun ByteArray.u16(index: Int, length: Int): Int? {
    val hi = u8(index, length) ?: return null
    val lo = u8(index + 1, length) ?: return null
    return (hi shl 8) or lo
}

/**
 * Lecture d'une réponse PTR : `null` si le paquet n'est pas la réponse attendue,
 * [PtrAnswer.Unknown] si le serveur ne connaît aucun nom.
 */
internal fun ptrResponse(packet: ByteArray, length: Int, id: Int): PtrAnswer? {
    if (length < 12 || packet.u16(0, length) != id) return null
    val flags = packet.u16(2, length) ?: return null
    if (flags and 0x8000 == 0) return null
    if (flags and 0x000f != 0) return PtrAnswer.Unknown
    val questions = packet.u16(4, length) ?: return null
    val answers = packet.u16(6, length) ?: return null
    var pos = 12
    repeat(questions) {
        pos = (skipName(packet, length, pos) ?: return null) + 4
    }
    repeat(answers) {
        pos = skipName(packet, length, pos) ?: return null
        if (pos + 10 > length) return null
        val type = packet.u16(pos, length) ?: return null
        val rdLength = packet.u16(pos + 8, length) ?: return null
        val rdata = pos + 10
        if (type == 12) {
            val name = readName(packet, length, rdata)?.let(::validHostname)
            return name?.let { PtrAnswer.Name(it) } ?: PtrAnswer.Unknown
        }
        pos = rdata + rdLength
    }
    return PtrAnswer.Unknown
}

/** Position qui suit un nom de domaine, éventuellement compressé. */
internal fun skipName(packet: ByteArray, length: Int, start: Int): Int? {
    var pos = start
    while (true) {
        val len = packet.u8(pos, length) ?: return null
        when {
            len == 0 -> return pos + 1
            len and 0xc0 == 0xc0 -> return pos + 2
            len and 0xc0 == 0 -> pos += 1 + len
            else -> return null
        }
    }
}

/** Nom de domaine lu à une position, pointeurs de compression suivis ; ASCII visible uniquement. */
internal fun readName(packet: ByteArray, length: Int, start: Int): String? {
    val labels = mutableListOf<String>()
    var pos = start
    var jumps = 0
    while (true) {
        val len = packet.u8(pos, length) ?: return null
        if (len == 0) break
        if (len and 0xc0 == 0xc0) {
            if (++jumps > 16) return null
            pos = ((len and 0x3f) shl 8) or (packet.u8(pos + 1, length) ?: return null)
            continue
        }
        if (len and 0xc0 != 0) return null
        if (pos + 1 + len > length) return null
        val label = packet.copyOfRange(pos + 1, pos + 1 + len)
        if (!label.all { it in 0x21..0x7e }) return null
        labels += label.decodeToString()
        pos += 1 + len
    }
    return labels.joinToString(".")
}
