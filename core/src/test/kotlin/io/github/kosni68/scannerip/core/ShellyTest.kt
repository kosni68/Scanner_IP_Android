package io.github.kosni68.scannerip.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class ShellyTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun readsGen1Identity() {
        val info = json("""{"type":"SHSW-25","mac":"8CAAB5000001","auth":false,"fw":"20230913-112234/v1.14.0","num_outputs":2,"mode":"roller"}""")
        val (identity, api) = parseShellyInfo(info)!!
        assertEquals(ShellyApi.Gen1(auth = false), api)
        assertEquals("Shelly 2.5 (SHSW-25)", identity.model)
        assertEquals("8C:AA:B5:00:00:01", identity.mac)

        val settings = json(
            """{"device":{"type":"SHSW-25","hostname":"shellyswitch25-8CAAB5000001"},
               "mqtt":{"enable":false,"id":"shellyswitch25-8CAAB5000001"},
               "name":"  Volet du\tsalon "}""",
        )
        val named = applyGen1Settings(identity, settings)
        assertEquals("Volet du salon", named.deviceName)
        assertEquals("shellyswitch25-8CAAB5000001", named.deviceId)
        assertNull(named.mqttPrefix, "MQTT désactivé")

        val withMqtt = applyGen1Settings(
            identity,
            json("""{"name":null,"mqtt":{"enable":true,"id":"volet-salon"},"relays":[{"name":"Lampe"},{"name":null},{"name":"Prise"}]}"""),
        )
        assertEquals("shellies/volet-salon", withMqtt.mqttPrefix)
        assertEquals("Lampe / Prise", withMqtt.deviceName, "noms des relais à défaut de nom d'appareil")

        val (unknown, locked) = parseShellyInfo(json("""{"type":"SHXX-9","auth":true}"""))!!
        assertEquals(ShellyApi.Gen1(auth = true), locked)
        assertEquals("SHXX-9", unknown.model)
        assertNull(unknown.mac)
        assertNull(parseShellyInfo(json("""{"mac":"8CAAB5000001"}""")))
    }

    @Test
    fun readsRpcIdentity() {
        val info = json(
            """{"name":"Portail","id":"shellyplus1-a8032a000001","mac":"A8032A000001","model":"SNSW-001X16EU",
               "gen":2,"app":"Plus1","auth_en":false}""",
        )
        val (identity, api) = parseShellyInfo(info)!!
        assertEquals(ShellyApi.Rpc(auth = false), api)
        assertEquals("Portail", identity.deviceName)
        assertEquals("Shelly Plus1 (SNSW-001X16EU)", identity.model)
        assertEquals("A8:03:2A:00:00:01", identity.mac)
        assertEquals("shellyplus1-a8032a000001", identity.deviceId)

        val defaultPrefix = applyRpcConfig(
            identity,
            json("""{"mqtt":{"enable":true,"topic_prefix":null},"switch:0":{"name":"Relais"}}"""),
        )
        assertEquals("shellyplus1-a8032a000001", defaultPrefix.mqttPrefix)
        assertEquals("Portail", defaultPrefix.deviceName, "nom de l'appareil prioritaire")
        assertEquals(
            "maison/portail",
            applyRpcConfig(identity, json("""{"mqtt":{"enable":true,"topic_prefix":"maison/portail"}}""")).mqttPrefix,
        )

        // Volet sans nom d'appareil : nom de sa sortie, pas de ses entrées.
        val shutter = applyRpcConfig(
            Identity(),
            json(
                """{"sys":{"device":{"name":null}},"cover:0":{"name":"Volet cuisine"},"input:0":{"name":"Bouton"},
                   "mqtt":{"enable":false,"topic_prefix":"volets/cuisine"}}""",
            ),
        )
        assertEquals("Volet cuisine", shutter.deviceName)
        assertNull(shutter.mqttPrefix, "MQTT désactivé")

        val (gen3, locked) = parseShellyInfo(json("""{"gen":3,"app":"ShellyMini1G3","name":null,"auth_en":true}"""))!!
        assertEquals(ShellyApi.Rpc(auth = true), locked)
        assertEquals("ShellyMini1G3", gen3.model)
        assertNull(gen3.deviceName)
    }

    @Test
    fun formatsMacAddresses() {
        assertEquals("8C:AA:B5:00:00:01", formatMac("8caab5000001"))
        assertEquals("8C:AA:B5:00:00:01", formatMac("8C:AA:B5:00:00:01"))
        assertNull(formatMac("8CAAB50000"))
        assertNull(formatMac("8CAAB500000G"))
    }

    @Test
    fun identifiesAShellyModuleOverHttp() = runBlocking {
        TestHttpServer(
            mapOf(
                "/shelly" to """{"type":"SHSW-25","mac":"8CAAB5000001","auth":false}""",
                "/settings" to
                    """{"device":{"hostname":"shellyswitch25-8CAAB5000001"},"name":"Volet du salon","mqtt":{"enable":true,"id":"shellyswitch25-8CAAB5000001"}}""",
            ),
        ).use { server ->
            val identity = shellyIdentity(WebClient(3000, "test"), server.baseUrl)
            assertEquals(
                Identity(
                    deviceName = "Volet du salon",
                    model = "Shelly 2.5 (SHSW-25)",
                    mac = "8C:AA:B5:00:00:01",
                    deviceId = "shellyswitch25-8CAAB5000001",
                    mqttPrefix = "shellies/shellyswitch25-8CAAB5000001",
                ),
                identity,
            )
        }
    }

    @Test
    fun protectedModuleOnlyGivesItsModel() = runBlocking {
        TestHttpServer(mapOf("/shelly" to """{"gen":2,"app":"Plus1","mac":"A8032A000001","auth_en":true}""")).use { server ->
            val identity = shellyIdentity(WebClient(3000, "test"), server.baseUrl)!!
            assertEquals("Shelly Plus1", identity.model)
            assertNull(identity.deviceName)
            assertEquals(listOf("/shelly"), server.requests, "aucune lecture des réglages protégés")
        }
    }
}
