package io.github.kosni68.scannerip.core

/** Nombre maximal d'adresses par scan (un /22). */
const val MAX_HOSTS = 1024

/** Cible refusée, avec un message destiné à l'utilisateur. */
class TargetException(message: String) : IllegalArgumentException(message)

/**
 * Adresses désignées par une cible : adresse seule (`192.168.1.20`), réseau CIDR
 * (`192.168.1.0/24`, sans adresses de réseau ni de diffusion) ou intervalle
 * (`192.168.1.10-192.168.1.50` ou `192.168.1.10-50`). Seules les adresses du réseau
 * local (privées ou locales au lien) sont acceptées.
 */
fun parseTarget(input: String): List<Ipv4> {
    val text = input.trim()
    if (text.isEmpty()) throw TargetException("indiquez une adresse, un réseau ou un intervalle")
    if (':' in text) throw TargetException("seules les adresses IPv4 sont prises en charge")
    val addresses = when {
        '/' in text -> {
            val net = Ipv4Net.parse(text)
                ?: throw TargetException("réseau invalide : « $text » (ex. : 192.168.1.0/24)")
            if (net.prefix < 22) throw tooMany()
            net.hosts()
        }
        '-' in text -> {
            val (first, last) = text.split('-', limit = 2).map { it.trim() }
            val start = Ipv4.parse(first) ?: throw TargetException("adresse de début invalide : « $first »")
            val end = Ipv4.parse(last) ?: run {
                val octet = last.takeIf { o -> o.isNotEmpty() && o.length <= 3 && o.all { it in '0'..'9' } }
                    ?.toInt()?.takeIf { it <= 255 }
                    ?: throw TargetException("adresse de fin invalide : « $last »")
                Ipv4((start.bits and 0xffffff00.toInt()) or octet)
            }
            if (end < start) throw TargetException("l'adresse de fin précède l'adresse de début")
            val first64 = start.bits.toUInt().toLong()
            val last64 = end.bits.toUInt().toLong()
            if (last64 - first64 >= MAX_HOSTS) throw tooMany()
            (first64..last64).map { Ipv4(it.toInt()) }
        }
        else -> listOf(Ipv4.parse(text) ?: throw TargetException("adresse invalide : « $text »"))
    }
    addresses.firstOrNull { !it.isLocal }?.let {
        throw TargetException(
            "$it n'est pas une adresse du réseau local (10.x.x.x, 172.16 à 172.31.x.x, 192.168.x.x)",
        )
    }
    return addresses
}

private fun tooMany() = TargetException("$MAX_HOSTS adresses au plus par scan (un /22)")

/**
 * Cible proposée pour le réseau d'une adresse : son réseau s'il compte au plus
 * [MAX_HOSTS] adresses, sinon le /24 qui la contient.
 */
fun suggestedTarget(address: Ipv4, prefix: Int): String {
    val length = if (prefix in 22..32) prefix else 24
    return Ipv4Net(Ipv4Net(address, length).network, length).toString()
}
