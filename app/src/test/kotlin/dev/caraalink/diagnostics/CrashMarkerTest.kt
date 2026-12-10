package dev.caraalink.diagnostics

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class CrashMarkerTest {
    @Test
    fun consumeReturnsSummaryAndClears() {
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.getString("last_crash_summary", null)).thenReturn("Boom: x (on main)")
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.remove("last_crash_summary")).thenReturn(editor)
        `when`(editor.remove("last_crash_trace")).thenReturn(editor)

        val ctx = mock(Context::class.java)
        `when`(ctx.getSharedPreferences("crash_marker", Context.MODE_PRIVATE)).thenReturn(prefs)

        assertEquals("Boom: x (on main)", CrashMarker.consumeLastCrash(ctx))
    }

    @Test
    fun consumeReturnsNullWhenNoCrash() {
        val prefs = mock(SharedPreferences::class.java)
        `when`(prefs.getString("last_crash_summary", null)).thenReturn(null)
        val ctx = mock(Context::class.java)
        `when`(ctx.getSharedPreferences("crash_marker", Context.MODE_PRIVATE)).thenReturn(prefs)

        assertNull(CrashMarker.consumeLastCrash(ctx))
    }
}
