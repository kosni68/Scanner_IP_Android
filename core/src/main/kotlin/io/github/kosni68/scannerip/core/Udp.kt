package io.github.kosni68.scannerip.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.security.SecureRandom

internal val udpRandom = SecureRandom()

/**
 * Reçoit des paquets jusqu'à l'échéance ou jusqu'à ce que [handle] réponde `true`.
 * L'attente est découpée en tranches courtes pour qu'une interruption du fil
 * d'exécution (scan arrêté) soit prise en compte rapidement.
 */
internal inline fun DatagramSocket.receiveUntil(buffer: ByteArray, timeoutMs: Int, handle: (DatagramPacket) -> Boolean) {
    val deadline = System.nanoTime() + timeoutMs * 1_000_000L
    while (true) {
        if (Thread.interrupted()) throw InterruptedException()
        val remaining = (deadline - System.nanoTime()) / 1_000_000L
        if (remaining <= 0) return
        soTimeout = remaining.coerceIn(1, 250).toInt()
        val packet = DatagramPacket(buffer, buffer.size)
        try {
            receive(packet)
        } catch (e: SocketTimeoutException) {
            continue
        }
        if (handle(packet)) return
    }
}

/**
 * Prise UDP pour envoyer en multidiffusion et recevoir les réponses individuelles,
 * sur l'interface de [local] (le Wi-Fi) si elle est connue. Aucun groupe n'est
 * rejoint : seules les réponses adressées au téléphone sont reçues.
 */
internal fun openMulticastSocket(local: Ipv4?, ttl: Int): MulticastSocket {
    val socket = MulticastSocket(0)
    try {
        socket.timeToLive = ttl
        if (local != null) {
            NetworkInterface.getByInetAddress(local.toInetAddress())?.let { socket.networkInterface = it }
        }
    } catch (e: IOException) {
        // Interface par défaut du système.
    }
    return socket
}
