package io.github.kosni68.scannerip.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/*
 * TTL des réponses au ping : chaque système part d'une valeur qui lui est propre (64
 * pour Linux, Android, macOS et iOS ; 128 pour Windows ; 255 pour beaucoup
 * d'équipements réseau). Java ne la donne pas : la commande `ping` du système est
 * lancée pour chaque appareil trouvé.
 */

private val TTL_PATTERN = Regex("ttl[=:]\\s*(\\d{1,3})", RegexOption.IGNORE_CASE)

/** TTL lu dans la sortie de la commande `ping` (Linux, Android, macOS, Windows en toute langue). */
internal fun parseTtl(output: String): Int? =
    TTL_PATTERN.find(output)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..255 }

/** Valeur de départ probable d'un TTL reçu : 32, 64, 128 ou 255. */
fun initialTtl(ttl: Int): Int = listOf(32, 64, 128, 255).first { ttl <= it }

private fun pingCommand(ip: Ipv4, timeoutMs: Int): List<String> {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val seconds = ((timeoutMs + 999) / 1000).coerceAtLeast(1).toString()
    return when {
        "windows" in os -> listOf("ping", "-n", "1", "-w", timeoutMs.toString(), ip.toString())
        "mac" in os -> listOf("ping", "-c", "1", "-t", seconds, ip.toString())
        else -> listOf("ping", "-c", "1", "-W", seconds, ip.toString())
    }
}

/** TTL de la réponse de [ip] au ping du système ; `null` sans réponse ou sans commande `ping`. */
internal suspend fun pingTtl(ip: Ipv4, timeoutMs: Int, dispatcher: CoroutineDispatcher = Dispatchers.IO): Int? =
    runInterruptible(dispatcher) {
        val process = try {
            ProcessBuilder(pingCommand(ip, timeoutMs)).redirectErrorStream(true).start()
        } catch (e: IOException) {
            return@runInterruptible null
        } catch (e: SecurityException) {
            return@runInterruptible null
        }
        try {
            process.outputStream.close()
            if (!process.waitFor(timeoutMs + 2000L, TimeUnit.MILLISECONDS)) return@runInterruptible null
            val output = process.inputStream.use { it.readBytes() }.toString(Charsets.ISO_8859_1)
            parseTtl(output)
        } catch (e: IOException) {
            null
        } finally {
            process.destroy()
        }
    }
