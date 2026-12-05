package io.github.kosni68.scannerip.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TargetsTest {
    private fun ip(text: String) = Ipv4.parse(text)!!

    @Test
    fun parsesSingleAddressNetworkAndRanges() {
        assertEquals(listOf(ip("192.168.1.20")), parseTarget(" 192.168.1.20 "))

        val net = parseTarget("192.168.1.0/24")
        assertEquals(254, net.size)
        assertEquals(ip("192.168.1.1"), net.first())
        assertEquals(ip("192.168.1.254"), net.last())
        assertEquals(254, parseTarget("192.168.1.77/24").size)
        assertEquals(1022, parseTarget("10.0.0.0/22").size)
        assertEquals(listOf(ip("192.168.1.9")), parseTarget("192.168.1.9/32"))

        val short = parseTarget("192.168.1.10-12")
        assertEquals(3, short.size)
        assertEquals(ip("192.168.1.12"), short[2])
        assertEquals(12, parseTarget("192.168.1.250 - 192.168.2.5").size)
    }

    @Test
    fun rejectsInvalidOversizedOrPublicTargets() {
        for (bad in listOf(
            "", "routeur", "192.168.1.300", "192.168.1.0/33", "192.168.0.0/16", "192.168.1.50-10",
            "192.168.1.10-abc", "10.0.0.0-10.0.4.0", "fe80::1", "8.8.8.8", "1.1.1.0/24", "192.168.1.1.1",
        )) {
            assertFailsWith<TargetException>("$bad aurait dû être refusée") { parseTarget(bad) }
        }
        assertEquals(1024, parseTarget("10.0.0.0-10.0.3.255").size)
    }

    @Test
    fun recognizesLocalAddresses() {
        assertTrue(ip("10.1.2.3").isLocal)
        assertTrue(ip("172.31.255.1").isLocal)
        assertTrue(ip("169.254.10.10").isLocal)
        assertFalse(ip("172.32.0.1").isLocal)
        assertFalse(ip("8.8.8.8").isLocal)
        assertTrue(ip("192.168.1.2") < ip("192.168.1.10"))
        assertTrue(ip("10.0.0.1") < ip("192.168.0.1"), "comparaison non signée")
    }

    @Test
    fun suggestsTheNetworkOfThePhone() {
        assertEquals("192.168.1.0/24", suggestedTarget(ip("192.168.1.42"), 24))
        assertEquals("10.0.4.0/22", suggestedTarget(ip("10.0.5.9"), 22))
        // Réseau trop grand pour un scan : le /24 de l'adresse.
        assertEquals("10.20.30.0/24", suggestedTarget(ip("10.20.30.40"), 8))
    }
}
