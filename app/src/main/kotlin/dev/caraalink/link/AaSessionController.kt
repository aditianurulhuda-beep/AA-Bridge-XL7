package dev.caraalink.link

import android.content.Context
import android.os.Handler
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.aa.AaServiceDiscovery
import dev.caraalink.aa.AaSessionProbe
import dev.caraalink.aa.AaVideoDecoder
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.settings.AppSettings
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarScreen

/**
 * Owns the Android Auto session lifecycle inside a [CarSession]: opening
 * it once the AA server is up, polling for it while the car waits, and
 * the watchdog that restarts a frozen session. Extracted from CarSession
 * so the transport lifecycle there stays one concern; the pure decision
 * functions (mayAutoOpenAa/aaStalled/lostServer) remain on CarSession's
 * companion. [main] is CarSession's shared main handler -- watchdog
 * cancellation therefore removes only [aaWatchdogTick] by identity,
 * never removeCallbacksAndMessages(null), which would cancel unrelated
 * posts sharing the handler.
 */
@Suppress("TooManyFunctions")
class AaSessionController(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private val display: CarDisplay,
    private val main: Handler,
    private val isReleased: () -> Boolean,
    private val frameStats: () -> MirrorFramePump.Stats,
) {
    /**
     * AA session up/down, forwarded to the service's foreground-type policy
     * (null: ignore). A settable property rather than a constructor parameter
     * so the constructor stays under detekt's parameter-count threshold.
     */
    @Volatile
    var onAaSessionActiveChanged: ((Boolean) -> Unit)? = null

    private var aaDecoder: AaVideoDecoder? = null

    // `active` is null between an old probe stopping and the new one starting on the thread
    // below, so two calls could race through; this flag closes that gap.
    @Volatile private var openingAa = false

    @Volatile private var pollThread: Thread? = null

    // Confirmed from a real log: when gearhead's own head-unit-server is
    // wedged/recovering, a fixed 10s stall timeout fires faster than it can
    // actually come back -- every restarted probe's FIRST attempt alone (TLS
    // handshake against an unresponsive peer) was eating most of that 10s,
    // so the watchdog kept killing and replacing the probe (always logging
    // "attempt 1/8", never getting to attempt 2) every ~10-15s for 42
    // straight seconds before one attempt happened to land. That's a worse,
    // self-inflicted version of "have to restart head unit server" -- back
    // off the stall threshold on each consecutive watchdog-triggered restart
    // instead of hammering it at the same fixed interval forever.
    private var watchdogRestartStreak = 0
    private var inactiveSince = 0L
    private var statsAt = Triple(0L, 0L, 0L)

    @Volatile private var autoLaunchedAa = false

    private var pendingRestart: Runnable? = null

    /** The driver left Android Auto on purpose; stay on Closed until they tap to reopen. */
    fun closeAa() {
        cancelPendingRestart()
        main.removeCallbacks(aaWatchdogTick)
        AaSessionProbe.active?.stop()
        display.showStatus(CarScreen.CLOSED)
    }

    fun release() {
        cancelPendingRestart()
        main.removeCallbacks(aaWatchdogTick)
        pollThread?.interrupt()
        pollThread = null
        aaDecoder?.stop()
        aaDecoder = null
    }

    /** A restarted head unit invalidated the AA session: allow a fresh open and reset watchdog backoff. */
    fun resetAfterHeadUnitRestart() {
        autoLaunchedAa = false
        watchdogRestartStreak = 0
    }

    /** First CONFIG_CAPTURE of a session launches AA; later repeats must not re-open it. */
    fun autoLaunchOnce() {
        if (!autoLaunchedAa) {
            autoLaunchedAa = true
            openAndroidAuto()
        }
    }

    /**
     * Starts the real AA receiver (AaSessionProbe) and shows its decoded
     * video + live touch on the car's own screen, at whatever resolution
     * Settings > Video actually negotiates. Audio plays on the *phone's*
     * speaker -- CarbitLink's own wire protocol doesn't carry audio to
     * the car at all yet (not implemented anywhere, mirroring included),
     * so that's a separate, later piece of work.
     */
    fun openAndroidAuto() {
        if (!isReleased()) {
            if (AaSessionProbe.active != null) {
                showAaSurface()
                return
            }
            val claimed = synchronized(this) {
                if (openingAa) {
                    logger.log("openAndroidAuto: already opening -- ignoring concurrent call")
                    false
                } else {
                    openingAa = true
                    true
                }
            }
            if (claimed) {
                startOpeningAa()
            }
        }
    }

    private fun startOpeningAa() {
        display.showStatus(CarScreen.STARTING)
        logger.log("openAndroidAuto: checking 127.0.0.1:5277 before starting")
        Thread({
            if (!AndroidAutoServer.isRunning()) {
                logger.log("openAndroidAuto: server not listening -- waiting for the driver to start it")
                openingAa = false
                main.post {
                    if (isReleased()) return@post
                    display.showStatus(CarScreen.WAITING)
                    AndroidAutoServer.notifyNeedsTap(context)
                    startServerPoll(CarSession.SERVER_POLL_MS)
                }
                return@Thread
            }
            // Gearhead tears down the previous session for ~2s after an exit; don't race it.
            Thread.sleep(AA_REOPEN_SETTLE_MS)
            if (!CarSession.mayAutoOpenAa(isReleased(), display.screen)) {
                logger.log("openAndroidAuto: unplugged or closed while starting -- not opening")
                openingAa = false
                return@Thread
            }
            logger.log("openAndroidAuto: starting AA session probe")
            val probe = AaSessionProbe(context)
            probe.onEstablished = { AndroidAutoServer.cancelNeedsTap(context) }
            probe.onGaveUp = { main.post { onAaNotResponding() } }
            probe.onConnectionActiveChanged = { active -> onAaSessionActiveChanged?.invoke(active) }
            probe.start()
            openingAa = false
            main.post { if (!isReleased()) showAaSurface() }
        }, "AA-server-check").start()
    }

    /** Server listening but every handshake failed: tell the driver, keep retrying. */
    private fun onAaNotResponding() {
        if (!CarSession.mayAutoOpenAa(isReleased(), display.screen)) return
        logger.log("AA handshake retries used up -- server not responding")
        display.showStatus(CarScreen.NOT_RESPONDING)
        AndroidAutoServer.notifyNeedsTap(context, notResponding = true)
        startServerPoll(NOT_RESPONDING_RETRY_MS)
    }

    /** While the car waits on the server, check it off the main thread and reopen Android Auto once it's up. */
    private fun startServerPoll(intervalMs: Long) {
        if (isReleased() || pollThread?.isAlive == true) return
        pollThread = Thread({
            try {
                while (true) {
                    Thread.sleep(intervalMs)
                    val screen = display.screen
                    val waiting = screen == CarScreen.WAITING || screen == CarScreen.NOT_RESPONDING
                    if (display.mode != CarDisplay.Mode.STATUS || !waiting) return@Thread
                    if (AndroidAutoServer.shouldAutoOpen(screen, AndroidAutoServer.isRunning())) {
                        main.post {
                            if (!isReleased() && display.mode == CarDisplay.Mode.STATUS &&
                                AndroidAutoServer.shouldAutoOpen(display.screen, true)
                            ) openAndroidAuto()
                        }
                        return@Thread
                    }
                }
            } catch (_: InterruptedException) {
            }
        }, "AA-server-poll").also { it.isDaemon = true; it.start() }
    }

    /**
     * Auto-recovery for a frozen (not disconnected) AA session: the TCP
     * socket can stay open with no data ever arriving again (head unit
     * reboot on the AA side, a wedged gearhead service, etc.) without
     * throwing anything AaSessionProbe's own reconnect logic would catch --
     * that logic only fires on an actual socket/TLS error. This pings a
     * session whose video went quiet and, if `aaStalled` says it's dead while
     * the car is actually showing the AA screen, tears down and restarts the
     * whole session instead of leaving a dead picture up indefinitely.
     */
    private val aaWatchdogTick = Runnable { watchdogTick() }

    private fun watchdogTick() {
        // One stats line per tick so a drive log shows the rate at every stage.
        val stats = frameStats()
        logger.log(
            "stats 5s: requests=${stats.requests - statsAt.first} sent=${stats.sent - statsAt.second} " +
                "encoded=${stats.encoded - statsAt.third} queued=${stats.queued} pending=${stats.pending} " +
                "| ${PerfStats.summary()}",
        )
        statsAt = Triple(stats.requests, stats.sent, stats.encoded)
        val probe = AaSessionProbe.active
        if (display.mode == CarDisplay.Mode.AA) {
            if (probe == null) {
                // Session ended on its own (AA's Exit sends SHUTDOWN_REQUEST); don't leave a frozen frame up.
                logger.log("AA watchdog: session ended on its own -- showing Closed")
                watchdogRestartStreak = 0
                display.showStatus(CarScreen.CLOSED)
            } else if (!handleActiveProbe(probe)) {
                return
            }
        }
        main.postDelayed(aaWatchdogTick, AA_WATCHDOG_CHECK_MS)
    }


    /** @return true when the tick should fall through and reschedule itself. */
    private fun handleActiveProbe(probe: AaSessionProbe): Boolean {
        var reschedule = true
        val staleMs = System.currentTimeMillis() - probe.lastVideoFrameAt
        if (probe.isConnectionActive) inactiveSince = 0L
        if (probe.hasReceivedVideo && !probe.isConnectionActive) {
            // The probe owns reconnect backoff, but if it lasts this long the server is gone:
            // fall back to the Waiting flow instead of leaving the last frame frozen.
            val now = System.currentTimeMillis()
            if (inactiveSince == 0L) inactiveSince = now
            if (CarSession.lostServer(connectionActive = false, inactiveForMs = now - inactiveSince)) {
                logger.log("AA watchdog: no connection for ${now - inactiveSince}ms -- server lost")
                inactiveSince = 0L
                probe.stop()
                if (CarSession.mayAutoOpenAa(isReleased(), display.screen)) openAndroidAuto()
            } else {
                main.postDelayed(aaWatchdogTick, AA_WATCHDOG_CHECK_MS)
            }
            reschedule = false
        } else if (!probe.hasReceivedVideo) {
            val startupMs = staleMs
            if (startupMs > AA_WATCHDOG_STARTUP_MS) {
                // The server accepts but never answers ("goes deaf"); say so instead of a black screen.
                logger.log("AA watchdog: no video after ${startupMs}ms startup grace -- not responding")
                PerfStats.aaReconnects++
                probe.stop()
                onAaNotResponding()
            } else {
                main.postDelayed(aaWatchdogTick, AA_WATCHDOG_CHECK_MS)
            }
            reschedule = false
        } else {
            val stallThreshold =
                (AA_WATCHDOG_STALL_MS * (1 shl watchdogRestartStreak.coerceAtMost(MAX_RESTART_STREAK_SHIFT)))
                .coerceAtMost(AA_WATCHDOG_STALL_MAX_MS)
            // Read before the ping goes out: its answer counts on the next tick.
            val silentMs = System.currentTimeMillis() - probe.lastMessageAt
            if (staleMs >= AA_WATCHDOG_CHECK_MS) probe.ping()
            if (CarSession.aaStalled(silentMs, staleMs, stallThreshold)) {
                logger.log(
                    "AA watchdog: no video frame in ${staleMs}ms, " +
                        "silent for ${silentMs}ms (threshold ${stallThreshold}ms, " +
                        "streak $watchdogRestartStreak) -- restarting session",
                )
                PerfStats.aaReconnects++
                watchdogRestartStreak++
                probe.stop()
                if (CarSession.mayAutoOpenAa(isReleased(), display.screen)) openAndroidAuto()
            } else if (staleMs < AA_WATCHDOG_CHECK_MS) {
                // A frame actually arrived since the last tick -- the
                // session is genuinely healthy again, not just early
                // in its grace window. Reset the backoff.
                watchdogRestartStreak = 0
            }
        }
        return reschedule
    }


    /**
     * Tear the AA session down and reopen it (the mirror transport to the car
     * stays up) so the AA service discovery re-runs with the latest settings --
     * used for video settings changes. Signalled through AaReconnectBus.
     */
    private fun cancelPendingRestart() {
        pendingRestart?.let { main.removeCallbacks(it) }
        pendingRestart = null
    }

    private fun restartAaSession(reason: String) {
        logger.log("AA restart requested ($reason) -- reconnecting session")
        // A tick before the reopen would take the stopped session for an exit and stay on Closed.
        main.removeCallbacks(aaWatchdogTick)
        AaSessionProbe.active?.stop()
        // A warm restart needs a moment for gearhead to tear down the old session.
        cancelPendingRestart()
        val restart = Runnable {
            if (CarSession.mayAutoOpenAa(isReleased(), display.screen)) openAndroidAuto()
        }
        pendingRestart = restart
        main.postDelayed(restart, AA_RESTART_DELAY_MS)
    }

    private fun showAaSurface() {
        main.removeCallbacks(aaWatchdogTick)
        main.postDelayed(aaWatchdogTick, AA_WATCHDOG_CHECK_MS)
        // No mid-session resolution/DPI renegotiation exists in AA (confirmed,
        // see roadmap.md) -- the only way to apply a changed video setting is
        // a full reconnect, so arm the bus Settings signals through.
        AaReconnectBus.onVideoSettingsChanged = { restartAaSession("video settings changed") }
        val config = AaServiceDiscovery.configFromSettings(context)
        val fillMode = AppSettings.aaFillMode(context)
        logger.log(
            "AA config: resolution=${config.resolution.width}x${config.resolution.height} " +
                "fps=${config.frameRate} density=${config.density} " +
                "widthMargin=${config.widthMargin} heightMargin=${config.heightMargin} " +
                "autoCrop=${AppSettings.aaAutoCrop(context)} fillMode=$fillMode " +
                "carScreen=${CarScreenInfo.width}x${CarScreenInfo.height}",
        )
        // A restart dismisses the old presentation while staying in AA; only a real exit
        // (showStatus sets mode away from AA first) should stop the probe in onSurface(null).
        val myProbe = AaSessionProbe.active
        display.showAa(
            videoWidth = config.resolution.width,
            videoHeight = config.resolution.height,
            widthMargin = config.widthMargin,
            heightMargin = config.heightMargin,
            onSurface = { surface ->
                if (surface != null) {
                    val dec = AaVideoDecoder(config.resolution.width, config.resolution.height)
                    dec.start(surface)
                    aaDecoder = dec
                    myProbe?.attachVideoSink { ts, nal -> aaDecoder?.feed(ts, nal) }
                } else {
                    // End the session for real when leaving AA, not on a restart's teardown.
                    if (display.mode != CarDisplay.Mode.AA && AaSessionProbe.active === myProbe) {
                        myProbe?.stop()
                    }
                    aaDecoder?.stop()
                    aaDecoder = null
                }
            },
            onTouch = { pointers, actionIndex, action ->
                AaSessionProbe.active?.sendTouch(pointers, actionIndex, action)
            },
        )
    }

    private companion object {
        private const val AA_WATCHDOG_CHECK_MS = 5_000L
        private const val AA_WATCHDOG_STALL_MS = 10_000L
        private const val AA_WATCHDOG_STARTUP_MS = 60_000L
        private const val AA_WATCHDOG_STALL_MAX_MS = 60_000L
        private const val NOT_RESPONDING_RETRY_MS = 5_000L
        private const val AA_REOPEN_SETTLE_MS = 2_000L
        private const val AA_RESTART_DELAY_MS = 1_500L
        private const val MAX_RESTART_STREAK_SHIFT = 3
    }
}
