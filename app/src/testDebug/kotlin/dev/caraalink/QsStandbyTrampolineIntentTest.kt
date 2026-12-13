package dev.caraalink

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The tile's standby-trampoline intent. The tile is a Service, so starting
 * the trampoline activity without FLAG_ACTIVITY_NEW_TASK would crash exactly
 * like the OPEN_APP intent once did; and the trampoline must open the
 * trampoline activity, never MainActivity (that is the fallback's job).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QsStandbyTrampolineIntentTest {

    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun trampolineIntentCarriesTheNewTaskFlag() {
        assertTrue(qsStandbyTrampolineIntent(app).flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun trampolineIntentOpensTheTrampolineActivity() {
        val intent = qsStandbyTrampolineIntent(app)
        assertEquals(StandbyTrampolineActivity::class.java.name, intent.component?.className)
        assertEquals(QS_TILE_ACTION_STANDBY_TRAMPOLINE, intent.action)
    }

    @Test
    fun trampolinePendingIntentHasItsOwnIdentity() {
        // Sharing the OPEN_APP PendingIntent identity (request code 45) would
        // hand back an earlier record opening MainActivity instead.
        val shadow = Shadows.shadowOf(qsStandbyTrampolinePendingIntent(app))
        assertEquals(QS_TILE_REQUEST_STANDBY_TRAMPOLINE, shadow.requestCode)
        assertEquals(QS_TILE_ACTION_STANDBY_TRAMPOLINE, shadow.savedIntent.action)
        assertEquals(
            StandbyTrampolineActivity::class.java.name,
            shadow.savedIntent.component?.className,
        )
        assertTrue(shadow.savedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
