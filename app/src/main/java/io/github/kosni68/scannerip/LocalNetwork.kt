package io.github.kosni68.scannerip

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.github.kosni68.scannerip.core.Ipv4

/** Réseau local du téléphone : son adresse, la passerelle (la box) et les serveurs DNS annoncés. */
data class LocalNetwork(
    val address: Ipv4,
    val prefix: Int,
    val gateway: Ipv4?,
    val dnsServers: List<Ipv4>,
    /** Wi-Fi ou Ethernet (sinon : VPN ou réseau mobile). */
    val lan: Boolean,
)

/**
 * Réseau local actuel : de préférence le Wi-Fi ou l'Ethernet, même si une connexion
 * VPN ou mobile est active ; `null` sans réseau local.
 */
fun Context.localNetwork(): LocalNetwork? {
    val connectivity = getSystemService(ConnectivityManager::class.java) ?: return null
    @Suppress("DEPRECATION") // Seul moyen de lister les réseaux sans s'abonner à leurs changements.
    val networks = listOfNotNull(connectivity.activeNetwork) + connectivity.allNetworks
    fun Network.isLan(): Boolean {
        val caps = connectivity.getNetworkCapabilities(this) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
    return networks.sortedByDescending { it.isLan() }.firstNotNullOfOrNull { network ->
        val links = connectivity.getLinkProperties(network) ?: return@firstNotNullOfOrNull null
        val link = links.linkAddresses.firstOrNull { Ipv4.of(it.address)?.isLocal == true } ?: return@firstNotNullOfOrNull null
        LocalNetwork(
            address = Ipv4.of(link.address)!!,
            prefix = link.prefixLength,
            gateway = links.routes.firstOrNull { it.isDefaultRoute }?.gateway?.let(Ipv4::of)?.takeIf { it.isLocal },
            dnsServers = links.dnsServers.mapNotNull(Ipv4::of).filter { it.isLocal },
            lan = network.isLan(),
        )
    }
}
