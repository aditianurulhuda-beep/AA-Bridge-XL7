package dev.caraalink.link

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import dev.caraalink.diagnostics.DiagnosticLogger

/**
 * Head-unit hardware keys (steering-wheel next/prev, etc.) arrive as Mirror
 * SCREEN_EVENT type=4 with a protocol-specific key code. Android Auto itself
 * has no hardware-key channel, so media keys are delivered to the phone's
 * media session instead — that is what actually skips/re winds the music app.
 *
 * The custom CarbitLink codes are not fully documented. Unknown codes are
 * logged on every press so a real capture can pin them down; the candidates
 * below are a best-effort starting point.
 */
object CarKeyDispatcher {

    private val CUSTOM_MEDIA_KEYS = mapOf(
        // Candidate EasyConnection codes seen in this family of head units.
        1045 to KeyEvent.KEYCODE_MEDIA_NEXT,
        1046 to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        1047 to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        1048 to KeyEvent.KEYCODE_MEDIA_NEXT,
        1049 to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        1050 to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        // Some units use plain Android keycodes instead.
        KeyEvent.KEYCODE_MEDIA_NEXT to KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
    )

    /** Exposed for unit testing the candidate-code mapping. */
    fun mapKey(rawKey: Int): Int? = CUSTOM_MEDIA_KEYS[rawKey]

    fun dispatch(context: Context, logger: DiagnosticLogger, rawKey: Int) {
        val androidKey = mapKey(rawKey)
        if (androidKey == null) {
            logger.log("car key $rawKey: unmapped (press again after enabling verbose logging)")
            return
        }
        val name = when (androidKey) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> "MEDIA_NEXT"
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "MEDIA_PREVIOUS"
            else -> "MEDIA_PLAY_PAUSE"
        }
        logger.log("car key $rawKey -> $name")
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val down = KeyEvent(KeyEvent.ACTION_DOWN, androidKey)
        val up = KeyEvent(KeyEvent.ACTION_UP, androidKey)
        audio.dispatchMediaKeyEvent(down)
        audio.dispatchMediaKeyEvent(up)
    }
}
