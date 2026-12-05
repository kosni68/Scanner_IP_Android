package io.github.kosni68.scannerip.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Renseignement affiché : libellé et valeur. */
data class Fact(val label: String, val value: String, val monospace: Boolean = false)

/** Rubrique de la fiche d'un appareil. */
enum class FactGroup {
    IDENTITY,
    NETWORK,
    SERVICES,
    WEB,
    MDNS,
    UPNP,
}

data class FactSection(val group: FactGroup, val title: String, val facts: List<Fact>)

private fun fact(label: String, value: String?, monospace: Boolean = false): Fact? =
    value?.takeIf { it.isNotBlank() }?.let { Fact(label, it, monospace) }

private fun date(millis: Long): String = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(Date(millis))

/** Temps de réponse lisible (« < 1 ms », « 12 ms »). */
fun formatLatency(ms: Double): String = if (ms < 1) "< 1 ms" else "${Math.round(ms)} ms"

/** Fiche complète de l'appareil, par rubrique ; les rubriques vides sont omises. */
fun Host.factSections(): List<FactSection> {
    val sections = mutableListOf<FactSection>()
    fun section(group: FactGroup, title: String, facts: List<Fact?>) {
        val shown = facts.filterNotNull()
        if (shown.isNotEmpty()) sections += FactSection(group, title, shown)
    }
    val os = os
    section(
        FactGroup.IDENTITY,
        "Identité",
        listOf(
            fact("Nom", displayName),
            fact("Type", hint?.label),
            fact("Système", os?.let { "${it.name} (d’après : ${it.evidence})" }),
            fact("Fabricant", manufacturer),
            fact("Modèle", model),
            fact("Description", upnp?.modelDescription?.takeIf { it != model }),
            fact("N° de série", upnp?.serialNumber, monospace = true),
            fact("Adresse MAC", mac?.let { if (isRandomMac(it)) "$it (aléatoire)" else it }, monospace = true),
            fact("Identifiant", identity.deviceId, monospace = true),
            fact("Préfixe MQTT", identity.mqttPrefix, monospace = true),
        ),
    )
    section(
        FactGroup.NETWORK,
        "Réseau",
        listOf(
            fact("Adresse IP", ip.toString(), monospace = true),
            fact("Nom (box)", hostname, monospace = true),
            fact("Nom Bonjour", mdns?.hostname, monospace = true),
            fact("Nom NetBIOS", netbios?.name, monospace = true),
            fact("Groupe de travail", netbios?.workgroup),
            fact("Temps de réponse", latencyMs?.let(::formatLatency)),
            fact("TTL", ttl?.let { "$it (valeur de départ ${initialTtl(it)})" }),
            fact("Trouvé par", foundBy.sortedBy { it.ordinal }.joinToString(", ") { it.label }),
        ),
    )
    section(
        FactGroup.SERVICES,
        "Ports ouverts",
        openPorts.map { port -> Fact("${port.port}", listOfNotNull(port.service, port.banner).joinToString(" — ")) },
    )
    for (page in web) {
        val tls = page.tls
        section(
            FactGroup.WEB,
            "Web · ${page.url ?: ""}",
            listOf(
                fact("Titre", page.title),
                fact("Réponse", page.status?.let { if (it == 401) "$it (identifiants exigés)" else "$it" }),
                fact("Serveur", page.server),
                fact("Technologie", page.poweredBy),
                fact("Authentification", page.authRealm),
                fact("Certificat", tls?.subject),
                fact("Émetteur", tls?.let { if (it.selfSigned) "Auto-signé" else it.issuer }),
                fact("Valide jusqu’au", tls?.notAfterMillis?.let { millis ->
                    date(millis) + if (millis < System.currentTimeMillis()) " (expiré)" else ""
                }),
                fact("Autres noms", tls?.altNames?.joinToString(", ")?.ifEmpty { null }, monospace = true),
            ),
        )
    }
    mdns?.let { info ->
        section(
            FactGroup.MDNS,
            "Bonjour (mDNS)",
            info.services.map { service ->
                val details = listOfNotNull(
                    service.instance,
                    service.port?.let { "port $it" },
                    service.txt.entries.filter { it.key in INTERESTING_TXT && it.value.isNotEmpty() }
                        .take(3).joinToString(", ") { "${it.key}=${it.value}" }.ifEmpty { null },
                )
                Fact(service.label, details.joinToString(" · ").ifEmpty { service.type })
            },
        )
    }
    upnp?.let { info ->
        section(
            FactGroup.UPNP,
            "UPnP",
            listOf(
                fact("Nom", info.friendlyName),
                fact("Type", info.deviceTypeName),
                fact("Fabricant", info.manufacturer),
                fact("Modèle", info.model),
                fact("Interface", info.presentationUrl, monospace = true),
                fact("Système annoncé", info.server),
                fact("Services", info.services.filter { it != info.deviceTypeName }.take(10).joinToString(", ").ifEmpty { null }),
            ),
        )
    }
    return sections
}

/** Propriétés TXT mDNS montrées dans la fiche. */
private val INTERESTING_TXT = setOf("md", "model", "ty", "fn", "am", "rpmd", "ver", "version", "vers", "fv", "srcvers", "board", "platform")

/** Fiche de l'appareil en texte, pour la partager. */
fun Host.report(): String = buildString {
    append(ip.toString())
    displayName?.let { append(" — ").append(it) }
    hint?.let { append(" [").append(it.label).append(']') }
    appendLine()
    for (section in factSections()) {
        appendLine("  ${section.title}")
        for (fact in section.facts) appendLine("    ${fact.label} : ${fact.value}")
    }
}

/** Résultats du scan en texte, pour les partager. */
fun ScanSnapshot.report(): String = buildString {
    val finished = finishedAtMillis ?: System.currentTimeMillis()
    val started = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(startedAtMillis))
    appendLine("Scanner IP — $target — $started")
    appendLine("${hosts.size} appareil(s) trouvé(s) sur $total adresse(s) en ${(finished - startedAtMillis) / 1000} s")
    for (host in hosts) {
        appendLine()
        append(host.report())
    }
}
