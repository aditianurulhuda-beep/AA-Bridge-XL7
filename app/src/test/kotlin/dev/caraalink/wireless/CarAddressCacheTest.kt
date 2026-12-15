package dev.caraalink.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarAddressCacheTest {

    @Test
    fun recallReturnsTheAddressForTheSameNetwork() {
        val cache = CarAddressCache()
        cache.remember("192.168.1.42", 10931, "WIFI|192.168.1.1")

        val entry = cache.recall("WIFI|192.168.1.1")

        assertEquals("192.168.1.42", entry?.host)
        assertEquals(10931, entry?.port)
    }

    @Test
    fun recallIgnoresAnAddressFromADifferentNetwork() {
        val cache = CarAddressCache()
        cache.remember("192.168.1.42", 10931, "WIFI|192.168.1.1")

        // A home-router address must never be reused on the office network:
        // the connect would burn its whole timeout on a dead IP.
        assertNull(cache.recall("WIFI|10.0.0.1"))
        assertNull(cache.recall("HOTSPOT|192.168.43.1"))
    }

    @Test
    fun clearForgetsTheCachedAddress() {
        val cache = CarAddressCache()
        cache.remember("192.168.1.42", 10931, "WIFI|192.168.1.1")

        cache.clear()

        assertNull(cache.recall("WIFI|192.168.1.1"))
    }

    @Test
    fun rememberReplacesThePreviousEntry() {
        val cache = CarAddressCache()
        cache.remember("192.168.1.42", 10931, "WIFI|192.168.1.1")
        cache.remember("192.168.1.57", 10930, "WIFI|192.168.1.1")

        val entry = cache.recall("WIFI|192.168.1.1")

        assertEquals("192.168.1.57", entry?.host)
        assertEquals(10930, entry?.port)
    }

    @Test
    fun recallIsNullBeforeAnythingWasRemembered() {
        assertNull(CarAddressCache().recall("WIFI|192.168.1.1"))
    }
}
