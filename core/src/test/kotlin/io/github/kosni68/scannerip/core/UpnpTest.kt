package io.github.kosni68.scannerip.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class UpnpTest {
    private val loopback = Ipv4.parse("127.0.0.1")!!

    private val description = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <specVersion><major>1</major><minor>0</minor></specVersion>
          <device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>[TV] Salon &amp; cuisine</friendlyName>
            <manufacturer>Samsung Electronics</manufacturer>
            <modelName>QE55Q60B</modelName>
            <modelNumber>AllShare1.0</modelNumber>
            <modelDescription><![CDATA[Samsung TV DMR]]></modelDescription>
            <serialNumber>0AB1CDEF</serialNumber>
            <presentationURL>/index.html</presentationURL>
            <deviceList>
              <device><deviceType>urn:schemas-upnp-org:device:Other:1</deviceType><friendlyName>Sous-appareil</friendlyName></device>
            </deviceList>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun readsSearchResponses() {
        val headers = assertNotNull(
            parseSsdpResponse(
                "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLOCATION: http://192.168.1.30:9197/dmr\r\n" +
                    "SERVER: Linux/4.1 UPnP/1.0 Samsung/1.0\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n",
            ),
        )
        assertEquals("http://192.168.1.30:9197/dmr", headers["location"])
        assertNull(parseSsdpResponse("NOTIFY * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n\r\n"))

        val merged = SsdpResponse()
            .merge(mapOf("location" to "http://192.168.1.30:9197/dmr", "st" to "urn:schemas-upnp-org:device:MediaRenderer:1"))
            .merge(mapOf("location" to "http://192.168.1.30:7676/root", "st" to "upnp:rootdevice", "server" to "Linux/4.1"))
            .merge(mapOf("location" to "http://192.168.1.30:9197/dmr", "st" to "urn:dial-multiscreen-org:service:dial:1"))
        assertEquals(listOf("http://192.168.1.30:7676/root", "http://192.168.1.30:9197/dmr"), merged.locations)
        assertEquals("Linux/4.1", merged.server)
        assertEquals(listOf("MediaRenderer", "dial"), merged.types.map(::upnpTypeName))
    }

    @Test
    fun readsTheRootDeviceDescription() {
        val ip = Ipv4.parse("192.168.1.30")!!
        val info = assertNotNull(parseUpnpDescription(description, "http://192.168.1.30:9197/dmr", ip))
        assertEquals("[TV] Salon & cuisine", info.friendlyName)
        assertEquals("Samsung Electronics", info.manufacturer)
        assertEquals("QE55Q60B AllShare1.0", info.model)
        assertEquals("Samsung TV DMR", info.modelDescription)
        assertEquals("0AB1CDEF", info.serialNumber)
        assertEquals("MediaRenderer", info.deviceTypeName)
        assertEquals("http://192.168.1.30:9197/index.html", info.presentationUrl)
        assertEquals(DeviceHint(DeviceKind.TV, "Téléviseur ou lecteur multimédia"), Host(ip, upnp = info).hint)
        assertEquals("[TV] Salon & cuisine", Host(ip, upnp = info).displayName)
        assertNull(parseUpnpDescription("<html><title>Pas UPnP</title></html>", "http://192.168.1.30/", ip))
    }

    @Test
    fun onlyReadsDescriptionsServedByTheDevice() {
        val ip = Ipv4.parse("192.168.1.30")!!
        assertTrue(isOnHost("http://192.168.1.30:49152/desc.xml", ip))
        assertFalse(isOnHost("http://192.168.1.31:49152/desc.xml", ip))
        assertFalse(isOnHost("http://example.com/desc.xml", ip))
        assertFalse(isOnHost("file:///etc/passwd", ip))
        val elsewhere = parseUpnpDescription(
            description.replace("/index.html", "http://example.com/"),
            "http://192.168.1.30:9197/dmr",
            ip,
        )
        assertNull(elsewhere?.presentationUrl)
    }

    @Test
    fun decodesXmlText() {
        assertEquals("A < B & \"C\" é", xmlText("  A &lt; B &amp; &quot;C&quot; &#233;  "))
        assertEquals("Texte", xmlText("<![CDATA[Texte]]>"))
        assertNull(xmlText("   "))
    }

    @Test
    fun searchesAndDescribesADevice() = runBlocking {
        TestHttpServer(mapOf("/desc.xml" to description)).use { http ->
            FakeUdpServer { query ->
                assertTrue(String(query).startsWith("M-SEARCH * HTTP/1.1"))
                listOf(
                    "HTTP/1.1 200 OK\r\nLOCATION: ${http.baseUrl}/desc.xml\r\nSERVER: Linux/5.4 UPnP/1.0\r\n" +
                        "ST: upnp:rootdevice\r\n\r\n",
                ).map { it.encodeToByteArray() }
            }.use { ssdp ->
                val response = assertNotNull(ssdpQuery(loopback, 1000, "test", port = ssdp.port))
                val info = upnpInfo(WebClient(3000, "test"), loopback, response)
                assertEquals("[TV] Salon & cuisine", info.friendlyName)
                assertEquals("Linux/5.4 UPnP/1.0", info.server)
                assertEquals("Linux", osFromUpnpServer(info.server!!))
            }
        }
    }
}
