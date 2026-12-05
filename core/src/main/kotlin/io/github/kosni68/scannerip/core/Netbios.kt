package io.github.kosni68.scannerip.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/*
 * NetBIOS (port UDP 137) : les PC Windows et les serveurs Samba (NAS, box) donnent,
 * à une demande d'état (NBSTAT), leur nom, leur groupe de travail et, pour Windows,
 * l'adresse MAC de leur carte réseau.
 */

private const val NETBIOS_PORT = 137

/** Identité NetBIOS d'un appareil. */
data class NetbiosInfo(
    /** Nom de l'ordinateur (« PC-SALON »). */
    val name: String? = null,
    /** Groupe de travail ou domaine (« WORKGROUP »). */
    val workgroup: String? = null,
    val mac: String? = null,
)

/** Demande d'état NetBIOS du nom générique `*`. */
internal fun nbstatQuery(id: Int): ByteArray {
    val header = byteArrayOf((id ushr 8).toByte(), id.toByte(), 0, 0, 0, 1, 0, 0, 0, 0, 0, 0)
    // Nom « * » complété de zéros, codé en demi-octets (« CK » puis « AA » × 15).
    val name = byteArrayOf(32) + ("CK" + "A".repeat(30)).encodeToByteArray() + byteArrayOf(0)
    return header + name + byteArrayOf(0, 0x21, 0, 1)
}

/** Réponse à une demande d'état ; `null` si ce n'est pas la réponse attendue. */
internal fun parseNbstat(packet: ByteArray, length: Int, id: Int): NetbiosInfo? {
    fun u8(i: Int): Int? = if (i in 0 until minOf(length, packet.size)) packet[i].toInt() and 0xff else null
    fun u16(i: Int): Int? {
        val hi = u8(i) ?: return null
        val lo = u8(i + 1) ?: return null
        return (hi shl 8) or lo
    }
    if (u16(0) != id) return null
    val flags = u16(2) ?: return null
    if (flags and 0x8000 == 0 || flags and 0x000f != 0) return null
    val questions = u16(4) ?: return null
    if ((u16(6) ?: 0) < 1) return null
    var pos = 12
    repeat(questions) { pos = (skipName(packet, length, pos) ?: return null) + 4 }
    pos = skipName(packet, length, pos) ?: return null
    if (u16(pos) != 0x21) return null
    pos += 10
    val count = u8(pos++) ?: return null
    var name: String? = null
    var workgroup: String? = null
    repeat(count) {
        if (pos + 18 > length) return null
        val label = String(packet, pos, 15, Charsets.ISO_8859_1).trimEnd(' ', '\u0000')
            .takeIf { text -> text.isNotEmpty() && text.all { it in ' '..'~' } }
        val suffix = u8(pos + 15)
        val group = (u16(pos + 16) ?: 0) and 0x8000 != 0
        if (label != null && suffix == 0x00) {
            if (group) workgroup = workgroup ?: label else name = name ?: label
        }
        pos += 18
    }
    val mac = if (pos + 6 <= length) {
        packet.copyOfRange(pos, pos + 6).takeIf { bytes -> bytes.any { it != 0.toByte() } }
            ?.joinToString("") { "%02x".format(it) }?.let(::formatMac)
    } else {
        null
    }
    return NetbiosInfo(name, workgroup, mac).takeIf { name != null || workgroup != null || mac != null }
}

/** Identité NetBIOS de [ip] ; `null` sans réponse. */
internal suspend fun netbiosQuery(
    ip: Ipv4,
    timeoutMs: Int,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    port: Int = NETBIOS_PORT,
): NetbiosInfo? = runInterruptible(dispatcher) {
    try {
        DatagramSocket().use { socket ->
            socket.connect(InetSocketAddress(ip.toInetAddress(), port))
            val id = udpRandom.nextInt(0x10000)
            val query = nbstatQuery(id)
            socket.send(DatagramPacket(query, query.size))
            var info: NetbiosInfo? = null
            val buffer = ByteArray(2048)
            socket.receiveUntil(buffer, timeoutMs) { packet ->
                info = parseNbstat(buffer, packet.length, id)
                info != null
            }
            info
        }
    } catch (e: IOException) {
        null
    }
}
