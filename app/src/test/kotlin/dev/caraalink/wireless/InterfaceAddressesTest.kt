package dev.caraalink.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** Pure snapshot filtering shared by LanNetworkModeDetector and LanLink.localAddress. */
class InterfaceAddressesTest {

    private fun addr(vararg bytes: Int): InetAddress =
        InetAddress.getByAddress(bytes.map { it.toByte() }.toByteArray())

    private val snapshot = listOf(
        "eth0" to listOf(addr(192, 168, 1, 5)),
        "wlan0" to listOf(addr(127, 0, 0, 1), addr(169, 254, 1, 2), addr(192, 168, 43, 7)),
        "ap0" to listOf(addr(192, 168, 43, 9)),
    )

    @Test
    fun firstUsableIpv4FiltersByPrefixAndSkipsLoopbackLinkLocal() {
        assertEquals("192.168.43.7", firstUsableIpv4(snapshot, listOf("wlan", "ap"))?.hostAddress)
        assertEquals("192.168.1.5", firstUsableIpv4(snapshot, listOf("eth"))?.hostAddress)
        assertEquals(null, firstUsableIpv4(snapshot, listOf("p2p")))
        assertEquals(null, firstUsableIpv4(emptyList(), listOf("wlan")))
    }

    @Test
    fun interfaceNameAcceptedMatchesPrefixes() {
        assertTrue(interfaceNameAccepted("p2p0", listOf("p2p")))
        assertFalse(interfaceNameAccepted("wlan0", listOf("p2p")))
        assertFalse(interfaceNameAccepted(null, listOf("p2p")))
        assertTrue(interfaceNameAccepted("ap0", listOf("wlan", "ap", "eth")))
    }
}
