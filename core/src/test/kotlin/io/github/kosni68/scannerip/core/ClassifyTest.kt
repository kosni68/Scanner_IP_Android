package io.github.kosni68.scannerip.core

import javax.security.auth.x500.X500Principal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClassifyTest {
    private val ip = Ipv4.parse("192.168.1.40")!!

    @Test
    fun readsTtlFromPingOutput() {
        assertEquals(64, parseTtl("64 bytes from 192.168.1.1: icmp_seq=1 ttl=64 time=1.23 ms"))
        assertEquals(128, parseTtl("Réponse de 192.168.1.20 : octets=32 temps<1ms TTL=128"))
        assertNull(parseTtl("Request timed out."))
        assertEquals(64, initialTtl(61))
        assertEquals(128, initialTtl(127))
        assertEquals(255, initialTtl(250))
    }

    @Test
    fun guessesTheOperatingSystem() {
        val ssh = Host(ip, openPorts = listOf(OpenPort(22, "SSH", "SSH-2.0-OpenSSH_9.2p1 Debian-2+deb12u3")), ttl = 64)
        assertEquals(OsGuess("Linux (Debian)", "bannière SSH"), ssh.os)
        val iis = Host(ip, web = listOf(WebInfo(server = "Microsoft-IIS/10.0")))
        assertEquals("Windows", iis.os?.name)
        val windows = Host(ip, netbios = NetbiosInfo("PC-SALON", "WORKGROUP", "00:15:5D:01:02:03"))
        assertEquals(OsGuess("Windows", "NetBIOS"), windows.os)
        assertEquals(DeviceHint(DeviceKind.COMPUTER, "PC Windows"), windows.hint)
        assertEquals(OsGuess("Windows", "TTL 127"), Host(ip, ttl = 127).os)
        assertEquals(OsGuess("Linux", "TTL 64"), Host(ip, openPorts = listOf(OpenPort(554, "RTSP")), ttl = 64).os)
        assertEquals(OsGuess("Linux, Android, macOS ou iOS", "TTL 63"), Host(ip, ttl = 63).os)
        assertNull(Host(ip).os)
    }

    @Test
    fun classifiesFromTheStrongestClue() {
        val box = Host(
            ip,
            openPorts = listOf(OpenPort(53, "DNS"), OpenPort(80, "HTTP"), OpenPort(554, "RTSP")),
            upnp = UpnpInfo(deviceType = "urn:schemas-upnp-org:device:InternetGatewayDevice:1", manufacturer = "Freebox SAS"),
        )
        assertEquals(DeviceHint(DeviceKind.ROUTER, "Box ou routeur"), box.hint)
        val cast = Host(ip, mdns = MdnsInfo(services = listOf(MdnsService("_googlecast._tcp", txt = mapOf("md" to "Google Nest Mini")))))
        assertEquals(DeviceHint(DeviceKind.SPEAKER, "Enceinte Google"), cast.hint)
        val nas = Host(ip, openPorts = listOf(OpenPort(445, "SMB")), upnp = UpnpInfo(deviceType = "urn:schemas-upnp-org:device:Basic:1", manufacturer = "Synology"))
        assertEquals(DeviceKind.NAS, nas.hint?.kind)
        assertNull(Host(ip).hint)
    }

    @Test
    fun readsTheNameDevicesGiveThemselves() {
        assertEquals(DeviceKind.PHONE, hostnameHint("pixel-9a.home")?.kind)
        assertEquals(DeviceKind.CAMERA, hostnameHint("camera-portail-ext.home")?.kind)
        assertEquals(DeviceKind.COMPUTER, hostnameHint("pc-gaming.home")?.kind)
        assertEquals(DeviceKind.SPEAKER, hostnameHint("alexa.home")?.kind)
        assertEquals(DeviceKind.ROUTER, hostnameHint("repeteur-wifi-freebox1.home")?.kind)
        assertEquals(DeviceKind.ROUTER, hostnameHint("ap-portail.home")?.kind)
        assertEquals(DeviceKind.SERVER, hostnameHint("raspberrypi")?.kind)
        assertNull(hostnameHint("dxp2800-3c75.home"))
    }

    @Test
    fun avoidsMisleadingClues() {
        // Module Shelly 2.5 (ESP8266) : TTL de départ 128, pas un PC Windows.
        val shelly = Host(ip, identity = Identity(model = "Shelly 2.5 (SHSW-25)"), ttl = 128)
        assertEquals(OsGuess("Système embarqué", "TTL 128"), shelly.os)
        // NAS dont le port 9999 est ouvert : pas une prise Kasa.
        val nas = Host(
            ip,
            openPorts = listOf(80, 139, 443, 445, 8080, 9999).map { OpenPort(it, "") },
            mdns = MdnsInfo(services = listOf(MdnsService("_device-info._tcp", "DXP2800", txt = mapOf("model" to "MacSamba")))),
        )
        assertEquals(DeviceHint(DeviceKind.NAS, "NAS ou serveur de fichiers"), nas.hint)
        assertNull(nas.model)
        assertEquals("Prise TP-Link Kasa", deviceHint(listOf(9999), "")?.label)
        // PC Windows qui héberge aussi un broker MQTT.
        val pc = Host(ip, openPorts = listOf(135, 139, 445, 1883, 3389).map { OpenPort(it, "") }, hostname = "pc-gaming.home")
        assertEquals(DeviceHint(DeviceKind.COMPUTER, "PC Windows"), pc.hint)
        val camera = Host(ip, identity = Identity(model = "Shelly Camera (S1CM-0DXW00)"))
        assertEquals(DeviceHint(DeviceKind.CAMERA, "Caméra Shelly"), camera.hint)
        val ugreen = Host(ip, upnp = UpnpInfo(deviceType = "urn:x", manufacturer = "Ugreen Group Limited", modelName = "UGREEN DXP2800"))
        assertEquals("UGREEN DXP2800", ugreen.model)
        val sonos = Host(ip, upnp = UpnpInfo(deviceType = "urn:x", manufacturer = "Sonos, Inc.", modelName = "Play:1"))
        assertEquals("Sonos, Inc. Play:1", sonos.model)
        // Téléphone reconnu à son nom : système d'après le TTL.
        assertEquals("Android ou iOS", Host(ip, hostname = "pixel-9a.home", ttl = 64).os?.name)
    }

    @Test
    fun recognisesRandomMacAddresses() {
        assertTrue(isRandomMac("DA:A1:19:00:00:01"))
        assertTrue(isRandomMac("06:00:00:00:00:00"))
        assertFalse(isRandomMac("8C:AA:B5:00:00:01"))
    }

    @Test
    fun readsCertificateNamesAndRealms() {
        assertEquals(
            "CN=fritz.box, O=AVM GmbH, Berlin",
            distinguishedName(X500Principal("CN=fritz.box, O=AVM GmbH\\, Berlin, C=DE")),
        )
        assertEquals("NETGEAR R7000", authRealm("Basic realm=\"NETGEAR R7000\""))
        assertNull(authRealm("Bearer"))
    }

    @Test
    fun describesAHostBySection() {
        val host = Host(
            ip,
            latencyMs = 0.4,
            openPorts = listOf(OpenPort(22, "SSH", "SSH-2.0-OpenSSH_9.2p1 Debian-2")),
            hostname = "nas.home",
            netbios = NetbiosInfo("NAS", "WORKGROUP", null),
            foundBy = setOf(Discovery.TCP, Discovery.PING),
        )
        val sections = host.factSections()
        assertEquals(listOf(FactGroup.IDENTITY, FactGroup.NETWORK, FactGroup.SERVICES), sections.map { it.group })
        val network = sections.first { it.group == FactGroup.NETWORK }.facts.associate { it.label to it.value }
        assertEquals("< 1 ms", network["Temps de réponse"])
        assertEquals("ping, ports TCP", network["Trouvé par"])
        assertEquals("SSH — SSH-2.0-OpenSSH_9.2p1 Debian-2", sections.last().facts.single().value)
        assertTrue(host.report().startsWith("192.168.1.40 — nas.home"))
        assertTrue(host.matches("openssh"))
        assertTrue(host.matches("workgroup"))
    }
}
