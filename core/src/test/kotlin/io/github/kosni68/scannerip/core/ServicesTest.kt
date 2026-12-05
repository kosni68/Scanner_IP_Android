package io.github.kosni68.scannerip.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServicesTest {
    @Test
    fun extractsHtmlTitles() {
        assertEquals("Box & Wi-Fi", htmlTitle("<html><head><TITLE lang=\"fr\">\n  Box &amp; Wi-Fi\n</TITLE>"))
        assertEquals("Caméra", htmlTitle("<title>Caméra</title>"))
        assertEquals("İstanbul", htmlTitle("<p>İ</p><title>İstanbul</title>"), "positions conservées")
        assertNull(htmlTitle("<title>   </title>"))
        assertNull(htmlTitle("<title>sans fin"))
        assertNull(htmlTitle("pas de html"))
        assertEquals(120, htmlTitle("<title>${"a".repeat(300)}</title>")!!.length)
    }

    @Test
    fun guessesDeviceTypeFromPortsAndWebPage() {
        assertEquals("Caméra ou enregistreur", deviceHint(listOf(80, 554), "")?.label)
        assertEquals("Home Assistant", deviceHint(listOf(1883, 8123), "")?.label)
        assertEquals("NAS", deviceHint(listOf(80, 445, 5000), "")?.label)
        assertEquals("Box ou routeur", deviceHint(listOf(53, 80, 443, 445, 554), "Freebox OS")?.label)
        assertEquals("Module Shelly", deviceHint(listOf(80), "Shelly Switch Mongoose/6.18")?.label)
        assertEquals("Module Shelly", deviceHint(listOf(80), "ShellyHTTP/1.0.0")?.label)
        assertNull(deviceHint(listOf(80), "GoAhead-http")?.label)
        assertEquals("Module ESPHome", deviceHint(listOf(80, 6053), "")?.label)
        assertEquals("Module Tuya", deviceHint(listOf(6668), "")?.label)
        assertEquals("PC Windows", deviceHint(listOf(139, 443, 445, 554, 3389), "")?.label)
    }

    @Test
    fun choosesTheWebInterfaceToOpen() {
        val ip = Ipv4.parse("192.168.1.20")!!
        assertEquals("http://192.168.1.20/", webUrl(ip, listOf(443, 80)))
        assertEquals("https://192.168.1.20/", webUrl(ip, listOf(443)))
        assertEquals("http://192.168.1.20:8123/", webUrl(ip, listOf(8123, 8080)))
        assertNull(webUrl(ip, listOf(22)))
    }

    @Test
    fun describesAndFiltersHosts() {
        val shelly = Host(
            ip = Ipv4.parse("192.168.1.30")!!,
            latencyMs = 3.2,
            openPorts = listOf(OpenPort(80, "HTTP")),
            hostname = "shellyswitch25-8caab5000001.home",
            web = listOf(WebInfo(title = "Shelly Switch", server = "Mongoose/6.18")),
            identity = Identity(
                deviceName = "Volet du salon",
                model = "Shelly 2.5 (SHSW-25)",
                mac = "8C:AA:B5:00:00:01",
                deviceId = "shellyswitch25-8CAAB5000001",
            ),
        )
        assertEquals("Volet du salon", shelly.displayName)
        assertEquals(
            "Shelly 2.5 (SHSW-25) · shellyswitch25-8caab5000001.home · MAC 8C:AA:B5:00:00:01",
            shelly.details(),
        )
        assertEquals("Module Shelly", shelly.hint?.label)
        assertEquals(true, shelly.matches("8c:aa:b5"))
        assertEquals(true, shelly.matches(" volet "))
        assertEquals(true, shelly.matches("http 80"))
        assertEquals(false, shelly.matches("caméra"))

        val box = Host(
            ip = Ipv4.parse("192.168.1.254")!!,
            latencyMs = 1.0,
            web = listOf(WebInfo(title = "Freebox OS", server = "nginx")),
        )
        assertEquals("Freebox OS", box.displayName)
        assertEquals("Serveur web : nginx", box.details())
        val camera = box.copy(hostname = "camera-entree.home", web = listOf(WebInfo(title = "IPC Web")))
        assertEquals("camera-entree.home", camera.displayName)
        assertEquals("IPC Web", camera.details())
    }
}
