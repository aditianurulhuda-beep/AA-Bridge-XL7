package dev.caraalink.wireless

import org.junit.Assert.assertEquals
import org.junit.Test

class LanNetworkModeTest {

    @Test
    fun wifiActiveWinsOverWlanAddress() {
        // A station connection also gives the wlan interface an address.
        assertEquals(LanNetworkMode.WIFI, LanNetworkModeDetector.resolve(wlanAddressPresent = true, wifiActive = true))
    }

    @Test
    fun wlanAddressWithoutWifiTransportMeansHotspot() {
        assertEquals(
            LanNetworkMode.HOTSPOT,
            LanNetworkModeDetector.resolve(wlanAddressPresent = true, wifiActive = false),
        )
    }

    @Test
    fun wifiActiveWithoutWlanAddressIsWifi() {
        assertEquals(LanNetworkMode.WIFI, LanNetworkModeDetector.resolve(wlanAddressPresent = false, wifiActive = true))
    }

    @Test
    fun neitherMeansNone() {
        assertEquals(
            LanNetworkMode.NONE,
            LanNetworkModeDetector.resolve(wlanAddressPresent = false, wifiActive = false),
        )
    }

    @Test
    fun signatureJoinsModeAndGateway() {
        assertEquals(
            "HOTSPOT|192.168.43.1",
            LanNetworkModeDetector.resolveSignature(LanNetworkMode.HOTSPOT, "192.168.43.1"),
        )
        assertEquals(
            "WIFI|192.168.1.1",
            LanNetworkModeDetector.resolveSignature(LanNetworkMode.WIFI, "192.168.1.1"),
        )
    }

    @Test
    fun validGatewayRejectsBlankAndUnspecified() {
        assertEquals("192.168.1.1", LanNetworkModeDetector.validGateway("192.168.1.1"))
        assertEquals(null, LanNetworkModeDetector.validGateway(null))
        assertEquals(null, LanNetworkModeDetector.validGateway(""))
        assertEquals(null, LanNetworkModeDetector.validGateway("  "))
        assertEquals(null, LanNetworkModeDetector.validGateway("0.0.0.0"))
    }

    @Test
    fun signatureWithoutGatewayIsStillModeScoped() {
        assertEquals("NONE|", LanNetworkModeDetector.resolveSignature(LanNetworkMode.NONE, null))
        assertEquals("WIFI|", LanNetworkModeDetector.resolveSignature(LanNetworkMode.WIFI, null))
    }
}
