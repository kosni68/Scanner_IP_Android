package io.github.kosni68.scannerip.core

import io.github.kosni68.scannerip.core.DnsBuilder.Rr
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class MdnsTest {
    private val loopback = Ipv4.parse("127.0.0.1")!!

    @Test
    fun encodesAndParsesNames() {
        assertEquals(listOf("Salon.TV", "_airplay", "_tcp", "local"), splitLabels("Salon\\.TV._airplay._tcp.local"))
        assertEquals("Salon\\.TV._airplay._tcp.local", joinLabels(listOf("Salon.TV", "_airplay", "_tcp", "local")))
        assertEquals("1.0.0.127.in-addr.arpa", reverseName(loopback))
        val query = dnsQuery(0x1234, listOf(DnsQuestion("_services._dns-sd._udp.local", DnsType.PTR)))
        val parsed = assertNotNull(parseDnsMessage(query))
        assertEquals(0x1234, parsed.id)
        assertEquals(false, parsed.response)
        assertEquals(listOf(DnsQuestion("_services._dns-sd._udp.local", DnsType.PTR)), parsed.questions)
    }

    @Test
    fun followsCompressionPointers() {
        // Réponse : PTR « _http._tcp.local » → « Box._http._tcp.local », le suffixe désigné par un pointeur.
        val header = byteArrayOf(0, 1, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 0)
        val owner = DnsBuilder.name("_http._tcp.local") // Position 12.
        val target = byteArrayOf(3) + "Box".encodeToByteArray() + byteArrayOf(0xc0.toByte(), 12)
        val rr = byteArrayOf(0, 12, 0, 1, 0, 0, 0, 120, 0, target.size.toByte()) + target
        val message = assertNotNull(parseDnsMessage(header + owner + rr))
        assertEquals(DnsData.Ptr("Box._http._tcp.local"), message.records.single().data)
        // Boucle de pointeurs : message refusé.
        val loop = header + byteArrayOf(0xc0.toByte(), 12) + byteArrayOf(0, 12, 0, 1, 0, 0, 0, 0, 0, 0)
        assertNull(parseDnsMessage(loop))
    }

    @Test
    fun readsTxtProperties() {
        assertEquals(
            mapOf("fn" to "Salon", "md" to "Chromecast Ultra", "flag" to ""),
            parseTxt(listOf("fn=Salon", "md=Chromecast  Ultra", "flag", "FN=autre", "bin=\u0001\u0002")),
        )
    }

    @Test
    fun describesWhatADeviceAnnounces() {
        val info = MdnsInfo(
            hostname = "Mac-de-Nico.local",
            services = listOf(
                MdnsService("_device-info._tcp", "MacBook de Nico", txt = mapOf("model" to "MacBookPro18,3")),
                MdnsService("_raop._tcp", "8CAAB5000001@MacBook de Nico", 7000),
                MdnsService("_smb._tcp", "MacBook de Nico", 445),
            ),
        )
        assertEquals("MacBook de Nico", info.friendlyName)
        assertEquals("MacBook Pro (MacBookPro18,3)", info.model)
        assertEquals("Apple", info.manufacturer)
        assertEquals("8C:AA:B5:00:00:01", info.mac)
        val host = Host(loopback, mdns = info)
        assertEquals(DeviceHint(DeviceKind.COMPUTER, "MacBook Pro"), host.hint)
        assertEquals(OsGuess("macOS", "Bonjour"), host.os)

        val printer = MdnsInfo(services = listOf(MdnsService("_ipp._tcp", "HP LaserJet [A1B2C3]", 631, mapOf("ty" to "HP LaserJet Pro M404dn"))))
        assertEquals("HP LaserJet Pro M404dn", printer.model)
        assertEquals(DeviceKind.PRINTER, Host(loopback, mdns = printer).hint?.kind)

        val linux = MdnsInfo(services = listOf(MdnsService("_workstation._tcp", "raspberrypi [dc:a6:32:01:02:03]", 9)))
        assertEquals("raspberrypi", linux.friendlyName)
        assertEquals("DC:A6:32:01:02:03", linux.mac)
    }

    @Test
    fun queriesADeviceDirectly() = runBlocking {
        val castInstance = "Chromecast-0123._googlecast._tcp.local"
        val airplayInstance = "Salon\\.TV._airplay._tcp.local"
        val asked = mutableListOf<String>()
        FakeUdpServer { query ->
            val message = parseDnsMessage(query) ?: return@FakeUdpServer emptyList()
            val question = message.questions.single()
            synchronized(asked) { asked += "${question.name}/${question.type}" }
            val answers = when (question.name to question.type) {
                reverseName(loopback) to DnsType.PTR -> listOf(Rr(question.name, DnsType.PTR, DnsBuilder.ptr("Salon-TV.local")))
                "_services._dns-sd._udp.local" to DnsType.PTR -> listOf(
                    Rr(question.name, DnsType.PTR, DnsBuilder.ptr("_googlecast._tcp.local")),
                    Rr(question.name, DnsType.PTR, DnsBuilder.ptr("_airplay._tcp.local")),
                )
                "_googlecast._tcp.local" to DnsType.PTR -> listOf(Rr(question.name, DnsType.PTR, DnsBuilder.ptr(castInstance)))
                "_airplay._tcp.local" to DnsType.PTR -> listOf(Rr(question.name, DnsType.PTR, DnsBuilder.ptr(airplayInstance)))
                airplayInstance to DnsType.TXT ->
                    listOf(Rr(question.name, DnsType.TXT, DnsBuilder.txt("deviceid=AA:BB:CC:DD:EE:FF", "model=AppleTV11,1")))
                airplayInstance to DnsType.SRV -> listOf(Rr(question.name, DnsType.SRV, DnsBuilder.srv(7000, "Salon-TV.local")))
                else -> return@FakeUdpServer emptyList()
            }
            // Le module Cast joint TXT et SRV à la liste des instances, comme le font les répondeurs mDNS.
            val extra = if (question.name == "_googlecast._tcp.local") {
                listOf(
                    Rr(castInstance, DnsType.TXT, DnsBuilder.txt("fn=Salon", "md=Chromecast Ultra")),
                    Rr(castInstance, DnsType.SRV, DnsBuilder.srv(8009, "Salon-TV.local")),
                )
            } else {
                emptyList()
            }
            listOf(DnsBuilder.response(message.id, answers, extra))
        }.use { server ->
            val info = assertNotNull(mdnsQuery(loopback, 1500, port = server.port))
            assertEquals("Salon-TV.local", info.hostname)
            assertEquals(
                listOf(
                    MdnsService("_googlecast._tcp", "Chromecast-0123", 8009, mapOf("fn" to "Salon", "md" to "Chromecast Ultra")),
                    MdnsService("_airplay._tcp", "Salon.TV", 7000, mapOf("deviceid" to "AA:BB:CC:DD:EE:FF", "model" to "AppleTV11,1")),
                ),
                info.services,
            )
            assertEquals("Salon", info.friendlyName)
            assertEquals("AA:BB:CC:DD:EE:FF", info.mac)
            assertEquals(DeviceHint(DeviceKind.TV, "Apple TV"), Host(loopback, mdns = info).hint)
            // TXT et SRV déjà reçus pour l'instance Cast : pas redemandés.
            assertTrue("$castInstance/${DnsType.TXT}" !in asked, "$asked")
        }
    }

    @Test
    fun silentDeviceGivesNothing() = runBlocking {
        FakeUdpServer { emptyList() }.use { server ->
            assertNull(mdnsQuery(loopback, 300, port = server.port))
        }
    }
}
