package dev.caraalink.update

import dev.aditixl7.BuildConfig
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChangelogRepositoryTest {

    @Test
    fun parseKeepsOrderAndTurnsBlankDatesIntoNull() {
        val notes = ChangelogRepository.parse(
            """
            [
              {"version":"1.4.6","date":"2026-12-12","notes":"First"},
              {"version":"1.4.5","notes":"Second"},
              {"version":"1.4.4","date":"","notes":"Third"},
              42
            ]
            """.trimIndent(),
        )

        assertEquals(3, notes.size)
        assertEquals("1.4.6", notes[0].version)
        assertEquals("2026-12-12", notes[0].date)
        assertEquals("First", notes[0].notes)
        assertEquals("1.4.5", notes[1].version)
        assertNull(notes[1].date)
        assertEquals("1.4.4", notes[2].version)
        assertNull(notes[2].date)
    }

    @Test
    fun parseEmptyArrayIsEmpty() {
        assertTrue(ChangelogRepository.parse("[]").isEmpty())
    }

    @Test
    fun parseInvalidJsonThrows() {
        assertThrows(JSONException::class.java) { ChangelogRepository.parse("[") }
    }

    @Test
    fun bundledChangelogLoadsFromAssets() {
        val notes = ChangelogRepository.loadAll(RuntimeEnvironment.getApplication())
        assertTrue(notes.isNotEmpty())
        // The bundled asset's first entry is the current release (debug
        // builds carry a "-debug" versionNameSuffix; strip it so this
        // also catches a version bump without a changelog entry).
        assertEquals(BuildConfig.VERSION_NAME.removeSuffix("-debug"), notes.first().version)
        assertTrue(notes.first().notes.isNotBlank())
    }
}
