package io.github.kosni68.scannerip.core

import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.nio.channels.AsynchronousSocketChannel
import java.nio.channels.CompletionHandler
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Résultat de la sonde d'un port TCP. */
internal enum class PortState {
    /** Connexion acceptée. */
    OPEN,

    /** Connexion refusée (RST) : l'appareil est présent, le port fermé. */
    REFUSED,

    /** Aucune réponse dans le délai (adresse inoccupée, pare-feu). */
    SILENT,
}

internal data class PortProbe(val state: PortState, val elapsedNanos: Long)

/**
 * Sonde un port TCP sans bloquer de fil d'exécution : des centaines de connexions
 * peuvent être en attente simultanément.
 */
internal suspend fun probePort(ip: Ipv4, port: Int, timeoutMs: Long): PortProbe {
    val start = System.nanoTime()
    val channel = try {
        AsynchronousSocketChannel.open()
    } catch (e: IOException) {
        return PortProbe(PortState.SILENT, 0)
    }
    try {
        val state = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                // Délai dépassé : la fermeture interrompt la connexion en attente.
                continuation.invokeOnCancellation { runCatching { channel.close() } }
                channel.connect(
                    InetSocketAddress(ip.toInetAddress(), port),
                    Unit,
                    object : CompletionHandler<Void?, Unit> {
                        override fun completed(result: Void?, attachment: Unit) {
                            continuation.resume(PortState.OPEN)
                        }

                        override fun failed(exc: Throwable, attachment: Unit) {
                            continuation.resume(if (isRefusal(exc)) PortState.REFUSED else PortState.SILENT)
                        }
                    },
                )
            }
        } ?: PortState.SILENT
        return PortProbe(state, System.nanoTime() - start)
    } finally {
        runCatching { channel.close() }
    }
}

/**
 * Refus de connexion (RST), à distinguer d'une adresse injoignable : `ConnectException:
 * Connection refused` sous Android et Linux ; sous Windows, `IOException` au message
 * traduit (« Le système distant a refusé la connexion réseau »).
 */
internal fun isRefusal(error: Throwable): Boolean {
    val message = error.message ?: return error is ConnectException
    return message.contains("refus", ignoreCase = true)
}

/**
 * Ping ICMP (`InetAddress.isReachable` : écho ICMP sous Android et sous Windows) ;
 * délai de réponse en nanosecondes, `null` sans réponse.
 */
internal suspend fun ping(ip: Ipv4, timeoutMs: Int, dispatcher: CoroutineDispatcher): Long? =
    runInterruptible(dispatcher) {
        val start = System.nanoTime()
        val reachable = try {
            ip.toInetAddress().isReachable(timeoutMs)
        } catch (e: IOException) {
            false
        }
        if (reachable) System.nanoTime() - start else null
    }
