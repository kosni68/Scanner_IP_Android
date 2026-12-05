package io.github.kosni68.scannerip.core

import java.io.ByteArrayOutputStream

/*
 * Messages DNS : questions et enregistrements utiles à l'identification des appareils
 * (PTR, SRV, TXT, A), noms compressés compris. Sert aux requêtes mDNS (Bonjour).
 *
 * Les noms sont écrits sous forme lisible : étiquettes séparées par des points, un
 * point ou une barre oblique inverse à l'intérieur d'une étiquette précédés d'une
 * barre oblique inverse (« Salon\.TV._airplay._tcp.local »).
 */

internal object DnsType {
    const val A = 1
    const val PTR = 12
    const val TXT = 16
    const val SRV = 33
}

/** Données d'un enregistrement. */
internal sealed interface DnsData {
    data class Ptr(val target: String) : DnsData

    data class Srv(val port: Int, val target: String) : DnsData

    data class Txt(val entries: List<String>) : DnsData

    data class A(val address: Ipv4) : DnsData

    data object Other : DnsData
}

internal data class DnsRecord(val name: String, val type: Int, val data: DnsData)

internal data class DnsQuestion(val name: String, val type: Int)

internal data class DnsMessage(
    val id: Int,
    val response: Boolean,
    val rcode: Int,
    val questions: List<DnsQuestion>,
    /** Réponses, autorité et informations additionnelles. */
    val records: List<DnsRecord>,
)

/** Les noms DNS ne distinguent pas majuscules et minuscules. */
internal fun sameName(a: String, b: String): Boolean = a.equals(b, ignoreCase = true)

/** Étiquettes d'un nom écrit sous forme lisible. */
internal fun splitLabels(name: String): List<String> {
    val labels = mutableListOf<String>()
    val current = StringBuilder()
    var i = 0
    while (i < name.length) {
        val c = name[i]
        if (c == '\\' && i + 1 < name.length) {
            current.append(name[i + 1])
            i += 2
            continue
        }
        if (c == '.') {
            if (current.isNotEmpty()) labels += current.toString()
            current.clear()
        } else {
            current.append(c)
        }
        i++
    }
    if (current.isNotEmpty()) labels += current.toString()
    return labels
}

internal fun joinLabels(labels: List<String>): String =
    labels.joinToString(".") { it.replace("\\", "\\\\").replace(".", "\\.") }

/** Première étiquette d'un nom (nom d'une instance de service), sans échappement. */
internal fun firstLabel(name: String): String? = splitLabels(name).firstOrNull()

/** Nom de la requête inverse : `d.c.b.a.in-addr.arpa`. */
internal fun reverseName(ip: Ipv4): String {
    val (a, b, c, d) = ip.octets
    return "$d.$c.$b.$a.in-addr.arpa"
}

/** Message de questions (classe IN). */
internal fun dnsQuery(id: Int, questions: List<DnsQuestion>, recursionDesired: Boolean = false): ByteArray {
    val out = ByteArrayOutputStream()
    out.write16(id)
    out.write16(if (recursionDesired) 0x0100 else 0)
    out.write16(questions.size)
    repeat(3) { out.write16(0) }
    for (question in questions) {
        out.writeName(question.name)
        out.write16(question.type)
        out.write16(1)
    }
    return out.toByteArray()
}

private fun ByteArrayOutputStream.write16(value: Int) {
    write(value ushr 8 and 0xff)
    write(value and 0xff)
}

private fun ByteArrayOutputStream.writeName(name: String) {
    for (label in splitLabels(name)) {
        val bytes = label.encodeToByteArray().let { if (it.size > 63) it.copyOf(63) else it }
        write(bytes.size)
        write(bytes)
    }
    write(0)
}

/** Message DNS reçu ; `null` s'il est mal formé. */
internal fun parseDnsMessage(packet: ByteArray, length: Int = packet.size): DnsMessage? = try {
    DnsReader(packet, minOf(length, packet.size)).message()
} catch (e: MalformedDns) {
    null
}

private class MalformedDns : Exception() {
    override fun fillInStackTrace(): Throwable = this
}

private class DnsReader(private val bytes: ByteArray, private val length: Int) {
    private var pos = 0

    private fun u8(): Int {
        if (pos >= length) throw MalformedDns()
        return bytes[pos++].toInt() and 0xff
    }

    private fun u16(): Int = (u8() shl 8) or u8()

    private fun skip(count: Int) {
        if (pos + count > length) throw MalformedDns()
        pos += count
    }

    fun message(): DnsMessage {
        val id = u16()
        val flags = u16()
        val questionCount = u16()
        val recordCount = u16() + u16() + u16()
        val questions = List(questionCount) {
            val name = name()
            val type = u16()
            skip(2)
            DnsQuestion(name, type)
        }
        val records = ArrayList<DnsRecord>()
        repeat(recordCount) {
            // Enregistrements tronqués : ceux déjà lus sont gardés.
            if (pos >= length) return@repeat
            records += record()
        }
        return DnsMessage(id, flags and 0x8000 != 0, flags and 0x000f, questions, records)
    }

    private fun record(): DnsRecord {
        val name = name()
        val type = u16()
        skip(6) // Classe et durée de vie.
        val rdLength = u16()
        val start = pos
        val end = start + rdLength
        if (end > length) throw MalformedDns()
        val data = when (type) {
            DnsType.PTR -> DnsData.Ptr(name())
            DnsType.SRV -> {
                skip(4) // Priorité et poids.
                val port = u16()
                DnsData.Srv(port, name())
            }
            DnsType.TXT -> {
                val entries = mutableListOf<String>()
                while (pos < end) {
                    val n = u8()
                    if (pos + n > end) throw MalformedDns()
                    if (n > 0) entries += String(bytes, pos, n, Charsets.UTF_8)
                    pos += n
                }
                DnsData.Txt(entries)
            }
            DnsType.A -> if (rdLength == 4) {
                DnsData.A(Ipv4((u8() shl 24) or (u8() shl 16) or (u8() shl 8) or u8()))
            } else {
                DnsData.Other
            }
            else -> DnsData.Other
        }
        pos = end
        return DnsRecord(name, type, data)
    }

    /** Nom à la position courante, pointeurs de compression suivis. */
    private fun name(): String {
        val labels = mutableListOf<String>()
        var p = pos
        var end = -1
        var jumps = 0
        while (true) {
            if (p >= length) throw MalformedDns()
            val len = bytes[p].toInt() and 0xff
            when {
                len == 0 -> {
                    if (end < 0) end = p + 1
                    break
                }
                len and 0xc0 == 0xc0 -> {
                    if (p + 1 >= length || ++jumps > 32) throw MalformedDns()
                    if (end < 0) end = p + 2
                    p = ((len and 0x3f) shl 8) or (bytes[p + 1].toInt() and 0xff)
                }
                len and 0xc0 != 0 -> throw MalformedDns()
                else -> {
                    if (p + 1 + len > length || labels.size >= 128) throw MalformedDns()
                    labels += String(bytes, p + 1, len, Charsets.UTF_8)
                    p += 1 + len
                }
            }
        }
        pos = end
        return joinLabels(labels)
    }
}
