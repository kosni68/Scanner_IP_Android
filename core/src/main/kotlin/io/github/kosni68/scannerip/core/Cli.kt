package io.github.kosni68.scannerip.core

import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking

/**
 * Scan depuis un PC, pour essayer le moteur sur un vrai réseau :
 * `./gradlew :core:scan --args="192.168.1.0/24 --dns 192.168.1.254"`.
 */
fun main(args: Array<String>) {
    val target = args.firstOrNull { !it.startsWith("--") && args.getOrNull(args.indexOf(it) - 1) != "--dns" }
    if (target == null) {
        System.err.println("Usage : scan <adresse | réseau CIDR | intervalle> [--dns <serveur>[,<serveur>…]]")
        exitProcess(2)
    }
    val addresses = try {
        parseTarget(target)
    } catch (e: TargetException) {
        System.err.println(e.message)
        exitProcess(2)
    }
    val dns = args.indexOf("--dns").takeIf { it >= 0 }
        ?.let { args.getOrNull(it + 1) }
        ?.split(',')
        ?.mapNotNull { Ipv4.parse(it) }
        .orEmpty()
    // Sous Windows, un refus de connexion n'arrive qu'après environ une seconde.
    val options = ScanOptions(aliveConnectTimeoutMs = 3000, userAgent = "ScannerIP-CLI")
    val started = System.nanoTime()
    var lastLine = ""
    val result = runBlocking {
        NetworkScanner(options).scan(target, addresses, dns) { s ->
            val step = when (s.phase) {
                ScanPhase.PING -> "ping"
                ScanPhase.PORTS -> "ports ${s.scanned}/${s.total}"
                ScanPhase.DETAILS -> "identification"
            }
            val line = "$step · ${s.hosts.size} appareil(s)"
            if (line != lastLine) {
                System.err.print("\r$line          ")
                lastLine = line
            }
        }
    }
    System.err.println()
    val seconds = (System.nanoTime() - started) / 1e9
    println("${result.hosts.size} appareil(s) actif(s) sur $target en ${"%.1f".format(seconds)} s")
    for (host in result.hosts) {
        val columns = listOfNotNull(
            host.hint?.let { "[$it]" },
            host.displayName,
            host.details().ifEmpty { null },
            host.openPorts.joinToString(" ") { "${it.service} ${it.port}" }.ifEmpty { null },
            "${host.latencyMs} ms",
        )
        println(host.ip.toString().padEnd(16) + columns.joinToString(" · "))
    }
    exitProcess(0)
}
