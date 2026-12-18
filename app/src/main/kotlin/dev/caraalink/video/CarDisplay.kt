package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.VideoConstants
import android.view.MotionEvent
import android.view.Surface

/**
 * Owns what the car sees. One private presentation virtual display renders into
 * the encoder's surface and shows Android Auto or a status screen. It is private
 * so the system lock screen (KeyguardDisplayManager) does not cover the car
 * display when the phone locks.
 * Widget-only connect works through dev.caraalink.widget.WidgetStarterActivity:
 * the widget tap is routed through a short-lived Activity so the Android 12+
 * foreground-service start is allowed, then the service shows its Presentation
 * on this private display. The Activity does not need to stay alive, so the
 * phone is not blocked.
 * All work happens on the main thread.
 * See PR #89 and PR #92.
 */
class CarDisplay(
    private val context: Context,
    private val onOpenAa: () -> Unit,
) {
    enum class Mode { STATUS, AA }

    private val main = Handler(Looper.getMainLooper())
    private val logger = DiagnosticLogger(context, "car-display")
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    @Volatile var mode = Mode.STATUS
        private set
    /** Last status screen shown; stays put while Android Auto is on screen. */
    @Volatile var screen = CarScreen.STARTING
        private set
    private var touchDownAt = 0L

    /** Point the car display at a (new) encoder surface of [w]x[h]. */
    fun attach(surface: Surface, w: Int, h: Int) = main.post {
        val dpi = (minOf(w, h) / VideoConstants.BASE_WIDTH * VideoConstants.REFERENCE_DPI)
            .toInt().coerceIn(VideoConstants.DPI_MIN, VideoConstants.DPI_MAX)
        val existing = virtualDisplay
        if (existing == null) {
            val dm = context.getSystemService(DisplayManager::class.java)
            virtualDisplay = dm.createVirtualDisplay(
                "CarAALink",
                w,
                h,
                dpi,
                surface,
                VIRTUAL_DISPLAY_FLAGS,
            )
            if (virtualDisplay == null) logger.log("createVirtualDisplay returned null -- the car gets no picture")
        } else {
            existing.resize(w, h, dpi)
            existing.surface = surface
        }
        showCurrent()
    }

    fun showStatus(screen: CarScreen) = main.post {
        this.screen = screen
        mode = Mode.STATUS
        showCurrent()
    }

    /**
     * Shows a live Android Auto session at [videoWidth]x[videoHeight] (the
     * resolution actually negotiated with the phone -- see
     * AaServiceDiscovery.configFromSettings()). [onSurface]/[onTouch] wire
     * the decoder and touch forwarding; the caller (CarSession) owns the
     * actual AaSessionProbe/AaVideoDecoder/AaAudioPlayer.
     */
    fun showAa(
        videoSize: Pair<Int, Int>,
        margin: Pair<Int, Int> = 0 to 0,
        onSurface: (Surface?) -> Unit,
        onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    ) = main.post {
        aaVideoSize = videoSize
        aaMargin = margin
        aaOnSurface = onSurface
        aaOnTouch = onTouch
        mode = Mode.AA
        showCurrent()
    }

    private var aaVideoSize: Pair<Int, Int>? = null
    private var aaMargin: Pair<Int, Int> = 0 to 0
    private var aaOnSurface: ((Surface?) -> Unit)? = null
    private var aaOnTouch: ((pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit)? = null

    private fun showCurrent() {
        val display = virtualDisplay?.display ?: return
        presentation?.dismiss()
        presentation = try {
            when {
                mode == Mode.AA && aaVideoSize != null -> aaPresentation(display)
                else -> {
                    mode = Mode.STATUS
                    CarStatusPresentation(context, display, screen, onOpenAa)
                }
            }?.also { it.show() }
        } catch (e: WindowManager.InvalidDisplayException) {
            logger.log("presentation failed: $e")
            null
        }
    }

    private fun aaPresentation(display: Display): Presentation? {
        val (w, h) = aaVideoSize ?: return null
        val (wm, hm) = aaMargin
        return AaCarPresentation(
            context, display,
            videoSize = w to h,
            margin = wm to hm,
            callbacks = AaCarPresentation.Callbacks(
                onSurface = { s -> aaOnSurface?.invoke(s) },
                onTouch = { pointers, actionIndex, action -> aaOnTouch?.invoke(pointers, actionIndex, action) },
            ),
        )
    }

    /** Car touch in car-display pixels, delivered to whatever is on screen. */
    fun touch(action: Int, x: Float, y: Float) = main.post {
        val view = presentation?.window?.decorView ?: return@post
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) touchDownAt = now
        val ev = MotionEvent.obtain(touchDownAt, now, action, x, y, 0)
        view.dispatchTouchEvent(ev)
        ev.recycle()
    }

    /** Draws the current screen again, so a still picture still gives the encoder a fresh frame. */
    fun redraw() = main.post { presentation?.window?.decorView?.invalidate() }

    fun release() = main.post {
        presentation?.dismiss()
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
    }

    internal companion object {
        /**
         * Private presentation display: no PUBLIC flag so the system lock screen
         * (KeyguardDisplayManager) skips this display when the phone locks.
         * The foreground service owns the display and its Presentation; a
         * widget-only connect only needs WidgetStarterActivity to start the
         * service, not to keep a task in the foreground. Device-verified on
         * Xiaomi Android 14 / MIUI + AAISL7 head unit (see PR #92).
         */
        const val VIRTUAL_DISPLAY_FLAGS: Int =
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
    }
}
