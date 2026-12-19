package dev.caraalink.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarDisplayNamesTest {

    @Test
    fun headUnitPlaceholderIsFilteredOut() {
        assertNull(CarDisplayNames.sanitizeHeadUnitName("test-car-brand"))
        assertNull(CarDisplayNames.sanitizeHeadUnitName("  Test-Car-Brand  "))
        assertNull(CarDisplayNames.sanitizeHeadUnitName(""))
        assertNull(CarDisplayNames.sanitizeHeadUnitName("   "))
        assertNull(CarDisplayNames.sanitizeHeadUnitName(null))
    }

    @Test
    fun realHeadUnitNameIsKept() {
        assertEquals("Suzuki XL7", CarDisplayNames.sanitizeHeadUnitName(" Suzuki XL7 "))
        assertEquals("Head Unit", CarDisplayNames.sanitizeHeadUnitName("Head Unit"))
    }

    @Test
    fun configuredNameWinsOverHeadUnitPlaceholder() {
        assertEquals("My XL7", CarDisplayNames.resolve("My XL7", "test-car-brand"))
        assertEquals("My XL7", CarDisplayNames.resolve(" My XL7 ", "Head Unit"))
    }

    @Test
    fun placeholderFallsBackToDefaultWhenConfiguredNameIsBlank() {
        assertEquals(CarDisplayNames.DEFAULT_NAME, CarDisplayNames.resolve("", "test-car-brand"))
        assertEquals(CarDisplayNames.DEFAULT_NAME, CarDisplayNames.resolve("   ", null))
        assertEquals("Suzuki XL7", CarDisplayNames.resolve(null, "test-car-brand"))
    }

    @Test
    fun usableHeadUnitNameIsFallbackWhenConfiguredNameIsBlank() {
        assertEquals("Head Unit", CarDisplayNames.resolve("", "Head Unit"))
        assertEquals("Head Unit", CarDisplayNames.resolve(null, "Head Unit"))
    }
}
