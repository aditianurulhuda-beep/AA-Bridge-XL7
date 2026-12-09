package dev.caraalink.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {

    @Test
    fun `supported tags stay canonical`() {
        assertEquals("en", AppSettings.normalizeLanguage("en"))
        assertEquals("id", AppSettings.normalizeLanguage("id"))
    }

    @Test
    fun `legacy in preference migrates to id`() {
        // Older builds persisted "in" for Indonesian; values-in was removed.
        assertEquals("id", AppSettings.normalizeLanguage("in"))
        assertEquals("id", AppSettings.normalizeLanguage("ID"))
    }

    @Test
    fun `unset or unknown values mean follow system`() {
        assertEquals("", AppSettings.normalizeLanguage(null))
        assertEquals("", AppSettings.normalizeLanguage(""))
        assertEquals("", AppSettings.normalizeLanguage("ar"))
    }
}
