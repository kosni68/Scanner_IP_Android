package io.github.kosni68.scannerip.core

import java.net.Inet4Address
import java.net.InetAddress

/** Adresse IPv4, ordonnée numériquement. */
@JvmInline
value class Ipv4(val bits: Int) : Comparable<Ipv4> {
    val octets: IntArray
        get() = intArrayOf(bits ushr 24 and 0xff, bits ushr 16 and 0xff, bits ushr 8 and 0xff, bits and 0xff)

    /** Adresse du réseau local : privée (10/8, 172.16/12, 192.168/16) ou locale au lien (169.254/16). */
    val isLocal: Boolean
        get() = LOCAL_NETWORKS.any { it.contains(this) }

    override fun compareTo(other: Ipv4): Int = Integer.compareUnsigned(bits, other.bits)

    override fun toString(): String = octets.joinToString(".")

    fun toInetAddress(): Inet4Address =
        InetAddress.getByAddress(ByteArray(4) { (bits ushr (24 - 8 * it)).toByte() }) as Inet4Address

    companion object {
        /** Adresse écrite en notation décimale pointée ; `null` si invalide. */
        fun parse(text: String): Ipv4? {
            val parts = text.trim().split('.')
            if (parts.size != 4) return null
            var bits = 0
            for (part in parts) {
                if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
                val value = part.toInt()
                if (value > 255) return null
                bits = (bits shl 8) or value
            }
            return Ipv4(bits)
        }

        /** Adresse IPv4 d'une [InetAddress] ; `null` pour une adresse IPv6. */
        fun of(address: InetAddress): Ipv4? {
            val bytes = (address as? Inet4Address)?.address ?: return null
            return Ipv4(bytes.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) })
        }
    }
}

/** Réseau IPv4 : adresse et longueur de préfixe. */
data class Ipv4Net(val address: Ipv4, val prefix: Int) {
    init {
        require(prefix in 0..32) { "préfixe invalide : $prefix" }
    }

    private val mask: Int get() = if (prefix == 0) 0 else -1 shl (32 - prefix)

    val network: Ipv4 get() = Ipv4(address.bits and mask)

    val broadcast: Ipv4 get() = Ipv4(network.bits or mask.inv())

    fun contains(ip: Ipv4): Boolean = (ip.bits and mask) == network.bits

    /** Nombre d'adresses du réseau. */
    val size: Long get() = 1L shl (32 - prefix)

    /** Adresses des hôtes, sans adresses de réseau ni de diffusion (sauf /31 et /32). */
    fun hosts(): List<Ipv4> {
        val first = network.bits.toUInt().toLong()
        val last = broadcast.bits.toUInt().toLong()
        val range = if (prefix >= 31) first..last else (first + 1)..(last - 1)
        return range.map { Ipv4(it.toInt()) }
    }

    override fun toString(): String = "$network/$prefix"

    companion object {
        fun parse(text: String): Ipv4Net? {
            val (ip, prefix) = text.trim().split('/').takeIf { it.size == 2 } ?: return null
            val address = Ipv4.parse(ip) ?: return null
            val length = prefix.trim().takeIf { p -> p.isNotEmpty() && p.all { it in '0'..'9' } }?.toIntOrNull()
            return length?.takeIf { it in 0..32 }?.let { Ipv4Net(address, it) }
        }
    }
}

/** Réseaux autorisés : réseaux privés et locaux au lien. */
val LOCAL_NETWORKS: List<Ipv4Net> = listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16")
    .map { Ipv4Net.parse(it)!! }
