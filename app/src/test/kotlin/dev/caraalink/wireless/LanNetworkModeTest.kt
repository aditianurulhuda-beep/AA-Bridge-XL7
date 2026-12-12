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
        assertEquals(LanNetworkMode.HOTSPOT, LanNetworkModeDetector.resolve(wlanAddressPresent = true, wifiActive = false))
    }

    @Test
    fun wifiActiveWithoutWlanAddressIsWifi() {
        assertEquals(LanNetworkMode.WIFI, LanNetworkModeDetector.resolve(wlanAddressPresent = false, wifiActive = true))
    }

    @Test
    fun neitherMeansNone() {
        assertEquals(LanNetworkMode.NONE, LanNetworkModeDetector.resolve(wlanAddressPresent = false, wifiActive = false))
    }
}
