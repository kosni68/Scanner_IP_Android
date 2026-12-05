package io.github.kosni68.scannerip.core

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class NetbiosTest {
    private val loopback = Ipv4.parse("127.0.0.1")!!

    /** Réponse NBSTAT : noms (nom, suffixe, groupe) puis adresse MAC. */
    private fun nbstatResponse(id: Int, names: List<Triple<String, Int, Boolean>>, mac: ByteArray): ByteArray {
        val rdata = ByteArrayOutputStream()
        rdata.write(names.size)
        for ((name, suffix, group) in names) {
            rdata.write(name.padEnd(15).encodeToByteArray())
            rdata.write(suffix)
            rdata.write(if (group) 0x84 else 0x04)
            rdata.write(0)
        }
        rdata.write(mac)
        rdata.write(ByteArray(40)) // Statistiques.
        val body = rdata.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf((id ushr 8).toByte(), id.toByte(), 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 0))
        out.write(byteArrayOf(32) + ("CK" + "A".repeat(30)).encodeToByteArray() + byteArrayOf(0))
        out.write(byteArrayOf(0, 0x21, 0, 1, 0, 0, 0, 0, (body.size ushr 8).toByte(), body.size.toByte()))
        out.write(body)
        return out.toByteArray()
    }

    private val windowsNames = listOf(
        Triple("PC-SALON", 0x00, false),
        Triple("WORKGROUP", 0x00, true),
        Triple("PC-SALON", 0x20, false),
        Triple("\u0001\u0002__MSBROWSE__\u0002", 0x01, true),
    )

    @Test
    fun buildsTheStatusQuery() {
        val query = nbstatQuery(0x4242)
        assertEquals(50, query.size)
        assertEquals("CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", String(query, 13, 32, Charsets.US_ASCII))
        assertEquals(listOf(0, 0x21, 0, 1), query.takeLast(4).map { it.toInt() })
    }

    @Test
    fun readsNamesAndMacAddress() {
        val mac = byteArrayOf(0x00, 0x15, 0x5d, 0x01, 0x02, 0x03)
        val packet = nbstatResponse(7, windowsNames, mac)
        assertEquals(NetbiosInfo("PC-SALON", "WORKGROUP", "00:15:5D:01:02:03"), parseNbstat(packet, packet.size, 7))
        assertNull(parseNbstat(packet, packet.size, 8), "autre identifiant")
        // Samba : adresse MAC nulle.
        val samba = nbstatResponse(9, windowsNames.take(2), ByteArray(6))
        assertEquals(NetbiosInfo("PC-SALON", "WORKGROUP", null), parseNbstat(samba, samba.size, 9))
        assertNull(parseNbstat(samba, 40, 9), "paquet tronqué")
    }

    @Test
    fun queriesADevice() = runBlocking {
        FakeUdpServer { query ->
            val id = ((query[0].toInt() and 0xff) shl 8) or (query[1].toInt() and 0xff)
            listOf(nbstatResponse(id, windowsNames, byteArrayOf(0x00, 0x15, 0x5d, 0x0a, 0x0b, 0x0c)))
        }.use { server ->
            assertEquals(
                NetbiosInfo("PC-SALON", "WORKGROUP", "00:15:5D:0A:0B:0C"),
                netbiosQuery(loopback, 1000, port = server.port),
            )
        }
    }
}
