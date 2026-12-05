package io.github.kosni68.scannerip.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/*
 * Identification des modules Shelly, en lecture seule et sans identifiants :
 * `/shelly` (toujours public) donne le modèle, l'adresse MAC et, depuis la 2e
 * génération, le nom ; `/settings` (1re génération) ou `/rpc/Shelly.GetConfig`
 * (génération 2 et suivantes) donnent le nom donné à l'appareil, ou à défaut à ses
 * sorties, et le préfixe MQTT, sauf si l'appareil exige des identifiants.
 */

/** Longueur maximale d'un nom ou d'un modèle lu sur un appareil. */
private const val LABEL_MAX_CHARS = 80

/** Composants de sortie dont le nom désigne le module quand l'appareil lui-même n'en a pas. */
private val NAMED_COMPONENTS = setOf("cover", "switch", "light", "rgb", "rgbw", "cct")

/** Identité annoncée par l'appareil lui-même (modules Shelly). */
data class Identity(
    /** Nom donné à l'appareil (« Volet du salon »). */
    val deviceName: String? = null,
    /** Modèle (« Shelly 2.5 (SHSW-25) »). */
    val model: String? = null,
    /** Adresse MAC (« 8C:AA:B5:00:00:01 »). */
    val mac: String? = null,
    /** Identifiant de l'appareil (« shellyswitch25-8CAAB5000001 »). */
    val deviceId: String? = null,
    /** Préfixe de ses topics, quand MQTT est activé sur l'appareil. */
    val mqttPrefix: String? = null,
)

/** Accès aux réglages d'un module Shelly. */
internal sealed interface ShellyApi {
    /** 1re génération : `/settings`. */
    data class Gen1(val auth: Boolean) : ShellyApi

    /** Génération 2 et suivantes : appels RPC. */
    data class Rpc(val auth: Boolean) : ShellyApi
}

/** Identité d'un module Shelly dont l'interface web est à [baseUrl] (`http://ip:port`). */
internal suspend fun shellyIdentity(web: WebClient, baseUrl: String): Identity? {
    val info = web.json("$baseUrl/shelly") ?: return null
    val (identity, api) = parseShellyInfo(info) ?: return null
    return when (api) {
        ShellyApi.Gen1(auth = false) -> web.json("$baseUrl/settings")?.let { applyGen1Settings(identity, it) }
        ShellyApi.Rpc(auth = false) -> web.json("$baseUrl/rpc/Shelly.GetConfig")?.let { applyRpcConfig(identity, it) }
        else -> null
    } ?: identity
}

/** Élément d'un document JSON désigné par un chemin de clés. */
private fun JsonElement?.at(vararg path: String): JsonElement? =
    path.fold(this) { element, key -> (element as? JsonObject)?.get(key) }

private fun JsonElement?.flag(): Boolean = (this as? JsonPrimitive)?.booleanOrNull == true

/** Texte lisible d'un champ : caractères de contrôle changés en espaces, espaces normalisés, longueur bornée. */
internal fun label(value: JsonElement?): String? {
    val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    val cleaned = text.map { if (it.isISOControl()) ' ' else it }.joinToString("")
        .split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    return cleaned.takeIf { it.isNotEmpty() }?.take(LABEL_MAX_CHARS)
}

/** Noms distincts réunis (« Lampe / Prise »), à défaut du nom de l'appareil. */
internal fun joinNames(names: Iterable<String?>): String? =
    names.filterNotNull().distinct().joinToString(" / ").takeIf { it.isNotEmpty() }?.take(LABEL_MAX_CHARS)

/** Adresse MAC lisible (`8CAAB5000001` → `8C:AA:B5:00:00:01`). */
fun formatMac(raw: String): String? {
    val hex = raw.filter { it != ':' && it != '-' }
    if (hex.length != 12 || !hex.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
    return hex.uppercase().chunked(2).joinToString(":")
}

/** Réponse de `/shelly` : modèle, adresse MAC et, depuis la 2e génération, nom et identifiant. */
internal fun parseShellyInfo(info: JsonObject): Pair<Identity, ShellyApi>? {
    val mac = (info["mac"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(::formatMac)
    val generation = (info["gen"] as? JsonPrimitive)?.longOrNull
    if (generation != null && generation >= 2) {
        val app = label(info["app"])?.let { if (it.lowercase().startsWith("shelly")) it else "Shelly $it" }
        val code = label(info["model"])
        val model = if (app != null && code != null) "$app ($code)" else app ?: code
        val identity = Identity(
            deviceName = label(info["name"]),
            model = model,
            mac = mac,
            deviceId = label(info["id"]),
        )
        return identity to ShellyApi.Rpc(auth = info["auth_en"].flag())
    }
    val code = label(info["type"]) ?: return null
    val model = gen1Model(code)?.let { "$it ($code)" } ?: code
    return Identity(model = model, mac = mac) to ShellyApi.Gen1(auth = info["auth"].flag())
}

/**
 * `/settings` d'un module de 1re génération : nom (sinon ceux de ses relais ou
 * éclairages), identifiant et préfixe MQTT (`shellies/<identifiant MQTT>`).
 */
internal fun applyGen1Settings(identity: Identity, settings: JsonObject): Identity {
    val outputs = listOf("relays", "lights")
        .flatMap { key -> (settings[key] as? JsonArray).orEmpty() }
        .map { label(it.at("name")) }
    val deviceId = label(settings.at("device", "hostname"))
    val mqtt = settings["mqtt"]
    val mqttPrefix = if (mqtt.at("enable").flag()) {
        (label(mqtt.at("id")) ?: deviceId)?.let { "shellies/$it" }
    } else {
        null
    }
    return identity.copy(
        deviceName = label(settings["name"]) ?: joinNames(outputs),
        deviceId = deviceId,
        mqttPrefix = mqttPrefix,
    )
}

/**
 * `Shelly.GetConfig` d'un module de 2e génération ou suivante : nom (sinon ceux de
 * ses sorties) et préfixe des topics MQTT (par défaut, l'identifiant de l'appareil).
 */
internal fun applyRpcConfig(identity: Identity, config: JsonObject): Identity {
    val deviceName = identity.deviceName ?: label(config.at("sys", "device", "name")) ?: joinNames(
        config.entries
            .filter { (key, _) -> key.substringBefore(':', missingDelimiterValue = "") in NAMED_COMPONENTS }
            .sortedBy { it.key }
            .map { (_, component) -> label(component.at("name")) },
    )
    val mqtt = config["mqtt"]
    val mqttPrefix = if (mqtt.at("enable").flag()) label(mqtt.at("topic_prefix")) ?: identity.deviceId else identity.mqttPrefix
    return identity.copy(deviceName = deviceName, mqttPrefix = mqttPrefix)
}

/** Nom commercial d'un module Shelly de 1re génération. */
internal fun gen1Model(code: String): String? = when (code) {
    "SHSW-1" -> "Shelly 1"
    "SHSW-PM" -> "Shelly 1PM"
    "SHSW-L" -> "Shelly 1L"
    "SHSW-21" -> "Shelly 2"
    "SHSW-25" -> "Shelly 2.5"
    "SHSW-44" -> "Shelly 4Pro"
    "SHPLG-1", "SHPLG2-1" -> "Shelly Plug"
    "SHPLG-S" -> "Shelly Plug S"
    "SHPLG-U1" -> "Shelly Plug US"
    "SHEM" -> "Shelly EM"
    "SHEM-3" -> "Shelly 3EM"
    "SHDM-1" -> "Shelly Dimmer"
    "SHDM-2" -> "Shelly Dimmer 2"
    "SHRGBW2" -> "Shelly RGBW2"
    "SHBLB-1" -> "Shelly Bulb"
    "SHCB-1" -> "Shelly Color Bulb"
    "SHVIN-1" -> "Shelly Vintage"
    "SHBDUO-1" -> "Shelly Duo"
    "SHHT-1" -> "Shelly H&T"
    "SHWT-1" -> "Shelly Flood"
    "SHDW-1", "SHDW-2" -> "Shelly Door/Window"
    "SHGS-1" -> "Shelly Gas"
    "SHSM-01" -> "Shelly Smoke"
    "SHMOS-01", "SHMOS-02" -> "Shelly Motion"
    "SHUNI-1" -> "Shelly UNI"
    "SHIX3-1" -> "Shelly i3"
    "SHBTN-1", "SHBTN-2" -> "Shelly Button1"
    "SHTRV-01" -> "Shelly TRV"
    else -> null
}
