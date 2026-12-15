package dev.caraalink.link

import android.content.Context

import android.hardware.usb.UsbAccessory
import android.util.Log
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder

import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.usb.UsbAccessoryConnection
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarScreen
import dev.caraalink.video.CarVideoEncoder
import org.json.JSONObject
import android.os.Handler
import android.os.Looper
import dev.caraalink.diagnostics.ConnectionHistory
import dev.caraalink.aa.AaSessionProbe
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.settings.AppSettings

/**
 * One connection to the head unit: ADB transport, PXC control, mirror
 * control/data, H.264 encoder and what's on the car screen.
 */
class CarSession(
    private val context: Context,
    private val accessory: UsbAccessory?,
    /** Wireless sessions hand the running Android Auto session to the next car link instead of closing it. */
    private val keepAndroidAuto: Boolean = false,
    /** AA session up/down, forwarded to the service's foreground-type policy. */
    private val onAaSessionActiveChanged: (Boolean) -> Unit = {},
    private val onEnded: (String, TransportEnd) -> Unit,
) : MirrorHost {

    private val logger = DiagnosticLogger(context, "car-session")
    private val main = Handler(Looper.getMainLooper())
    private var transport: CarTransport? = null
    private var config: CaptureConfig? = null
    private var lastBitRate: Int = -1
    private var encoder: CarVideoEncoder? = null
    private var pxc: PxcChannel? = null
    private val features = CarFeatures(context)
    private val display = CarDisplay(context, onOpenAa = { aaController.openAndroidAuto() })

    @Volatile private var released = false
    private var sessionStartMs = 0L
    private var sessionMode = CarLink.CABLE

    /**
     * Internal (cable-only) reconnect budget. Deliberately NOT reset in
     * [start]/[startWireless] — the reconnect runnable calls those, so resetting
     * there made every failure "attempt 1" and the budget never ran out. Reset
     * in [onDataStreamOpen] once frames flow again. Wireless never uses this:
     * the service owns its discovery/hello reconnect (see [onTransportClosed]).
     */
    private var retryCount = 0

    /** Identity of the head unit we last completed a handshake with, used to detect a head unit restart. */
    private var lastSeenHuid: String? = null
    private var lastSeenUuid: String? = null

    /** When true, the next transport open should treat the AA session as stale and restart it from scratch. */
    private var aaSessionInvalidated = false

    /**
     * The mirror frame pipeline; the encoder, bitrate and redraw reach it
     * through these callbacks into the fields above.
     */
    private val framePump = MirrorFramePump(
        logger,
        MirrorFramePump.Callbacks(
            scheduleDelayed = { runnable, delayMs -> main.postDelayed(runnable, delayMs) },
            requestKeyFrame = { encoder?.requestKeyFrame() },
            setBitRate = { encoder?.setBitRate(it) },
            currentBitRate = { lastBitRate },
            isPullMode = { (config?.wantFps ?: 0) == 0 },
            redraw = { display.redraw() },
        ),
    )

    /** AA session lifecycle (open/poll/watchdog); assigned below once the pump exists for its stats. */
    private lateinit var aaController: AaSessionController

    init {
        aaController = AaSessionController(
            context,
            logger,
            display,
            main,
            isReleased = { released },
            frameStats = { framePump.stats() },
        ).also { it.onAaSessionActiveChanged = onAaSessionActiveChanged }
    }


    fun start(): Boolean {
        sessionMode = CarLink.CABLE
        sessionStartMs = System.currentTimeMillis()
        val accessory = accessory ?: return false
        val conn = UsbAccessoryConnection.open(context, accessory) ?: run {
            logger.log("openAccessory() returned null")
            return false
        }
        logger.log("Opened accessory ${accessory.manufacturer}/${accessory.model}")
        ConnectionStateHolder.update {
            it.copy(phase = ConnectionPhase.ATTACHED, accessoryManufacturer = accessory.manufacturer,
                accessoryModel = accessory.model, lastError = null)
        }
        features.start()
        transport = if (accessory.manufacturer == QdTransport.MANUFACTURER) {
            QdTransport(conn, logger, this, ::onTransportClosed).also { it.start() }
        } else {
            AdbTransport(conn, logger, channels(), ::onTransportClosed).also { it.start() }
        }
        return true
    }

    /**
     * The same channels over the car's TCP connections; the car shows up on
     * its first CLIENT_INFO. [allowLan] widens the socket allowlist from
     * Wi-Fi Direct to the ordinary Wi-Fi interface.
     */
    fun startWireless(allowLan: Boolean = false) {
        sessionMode = CarLink.WIRELESS
        sessionStartMs = System.currentTimeMillis()
        features.start()
        transport = SocketTransport(logger, channels(), ::onTransportClosed, allowLan).also { it.start() }
    }

    private fun channels(): (String) -> AdbTransport.StreamHandler? {
        val pxc = PxcChannel(logger, { info -> onClientInfo(info) }, features::replyBody).also { this.pxc = it }
        val ctrl = MirrorControlChannel(logger, this, context)
        val data = MirrorDataChannel(logger, this)
        return { service ->
            when (service) {
                "tcp:10922" -> pxc
                "tcp:10921" -> ctrl
                "tcp:10920" -> data
                else -> null
            }
        }
    }

    private fun onTransportClosed(reason: String, end: TransportEnd) {
        Log.i(TAG, "transport closed: $reason")
        if (sessionStartMs > 0) {
            val dur = System.currentTimeMillis() - sessionStartMs
            ConnectionHistory.record(context, historyMode(sessionMode), dur)
            sessionStartMs = 0L
        }
        // A car power cycle (engine off then on) drops the TCP link but the phone
        // may still think its AA session is valid. Mark the session stale so the
        // next transport open invalidates the old AA session and starts a fresh
        // handshake instead of resurrecting a dead one.
        val isLikelyCarPowerCycle = isCarPowerCycleDrop(end)
        if (isLikelyCarPowerCycle) {
            aaSessionInvalidated = true
            logger.log("Transport closed by car power cycle -- AA session marked stale for restart")
        }
        val wireless = sessionMode == CarLink.WIRELESS
        if (wireless && isLikelyCarPowerCycle && !released) {
            // The service owns wireless reconnect (closeWireless + LAN discovery/hello
            // + timeout) and builds a NEW CarSession for the retry, which would not
            // see aaSessionInvalidated -- and with keepAndroidAuto, release() below
            // would hand the stale AA probe over to the reconnected car. Tear it
            // down now; ordinary wireless ends still keep it for the handover.
            invalidateAaSessionForHeadUnitRestart()
            aaSessionInvalidated = false
            logger.log("Wireless drop delegated to service auto-reconnect: $reason")
        }
        // Auto-reconnect with exponential backoff (max 3 retries), unless user stopped.
        // Cable only: reopening the accessory IS the whole retry. A wireless retry
        // here would only re-listen on the mirror ports while nothing re-runs LAN
        // discovery/hello, so the car never connects back and the state sticks at
        // RECONNECTING forever (user log 2026-12-10 19:23). Wireless falls through
        // to onEnded so UsbLinkForegroundService.scheduleWirelessReconnect runs.
        if (shouldInternalReconnect(sessionMode, released, end, retryCount)) {
            retryCount++
            val delay = internalReconnectDelayMs(retryCount)  // 2s, 4s, 8s
            Log.i(TAG, "auto-reconnect attempt $retryCount in ${delay}ms")
            ConnectionStateHolder.update {
                it.copy(phase = ConnectionPhase.RECONNECTING, lastError = "reconnecting...")
            }
            main.postDelayed({
                if (released) return@postDelayed
                // Invalidate any stale AA session before opening a new transport,
                // so the new handshake starts from scratch.
                if (aaSessionInvalidated) {
                    invalidateAaSessionForHeadUnitRestart()
                    aaSessionInvalidated = false
                }
                if (!start()) {
                    ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = reason) }
                    onEnded(reason, end)
                }
            }, delay)
            return
        }
        release()
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = reason) }
        onEnded(reason, end)
    }

    /**
     * Tears down a stale Android Auto session so the next transport open
     * performs a fresh handshake with the (possibly restarted) head unit.
     * Called before a reconnect after a likely car power cycle.
     */
    private fun invalidateAaSessionForHeadUnitRestart() {
        logger.log("Invalidating stale AA session due to head unit restart")
        AaSessionProbe.active?.stop()
        // Reset the flag so openAndroidAuto() is allowed to run again on the
        // next CONFIG_CAPTURE / transport open, and the watchdog backoff so
        // the new session isn't immediately killed.
        aaController.resetAfterHeadUnitRestart()
    }

    fun stop() {
        transport?.stop("stopped by user", TransportEnd.USER_STOP) ?: release()
    }

    private fun release() {
        released = true
        aaController.release()
        AndroidAutoServer.cancelNeedsTap(context)
        AaReconnectBus.onVideoSettingsChanged = null
        // Closing an Android Auto connection mid-handshake wedges its server ("Already connected" later).
        if (!keepAndroidAuto) AaSessionProbe.active?.stop()
        main.post { features.stop() }
        encoder?.release()
        encoder = null
        display.release()
        framePump.clear()
    }

    private fun onClientInfo(info: JSONObject) {
        val huid = info.optString("HUID").ifBlank { null }
        val uuid = info.optString("uuid").ifBlank { null }

        // Detect a head unit restart: HUID or UUID changed since last handshake.
        // When the head unit loses power, it generates a fresh session identity;
        // if we still carry the old AA session state, the head unit will reject
        // it and the screen stays black. Mark the AA session stale so it gets
        // torn down and rebuilt on the next transport open.
        val isNewHeadUnit = (lastSeenHuid != null && lastSeenHuid != huid)
            || (lastSeenUuid != null && lastSeenUuid != uuid)
        if (isNewHeadUnit && transport != null) {
            logger.log("Head unit identity changed (HUID: $lastSeenHuid -> $huid, UUID: $lastSeenUuid -> $uuid) " +
                "-- marking AA session stale for restart")
            aaSessionInvalidated = true
        }

        lastSeenHuid = huid
        lastSeenUuid = uuid

        logger.log("Head unit: ${info.optString("HUName")} screenType=${info.optInt("screenType")} " +
            "mirror=${info.optBoolean("supportScreenMirroring")} touch=${info.optBoolean("supportScreenTouch")}")
        ConnectionStateHolder.update {
            val attached = if (
                it.phase == ConnectionPhase.DISCONNECTED ||
                it.phase == ConnectionPhase.ERROR
            ) ConnectionPhase.ATTACHED else it.phase
            it.copy(carName = info.optString("carBrand").ifBlank { null }, phase = attached, lastError = null)
        }
    }







    // --- MirrorHost ---

    override fun onCaptureConfig(config: CaptureConfig) {
        val previous = this.config
        this.config = config
        CarScreenInfo.update(config.width, config.height)
        val fps = if (config.wantFps > 0) config.wantFps else 30
        // The car's own request, as CarbitLink sends it; the setting only covers a car that asks for none.
        val bitRate = if (config.bitRate > 0) {
            config.bitRate
        } else {
            AppSettings.videoBitrateKbps(context) * 1000
        }
        // The dongle re-sends this CONFIG_CAPTURE control message on its own
        // periodically -- not just on an actual resolution/orientation change
        // -- confirmed from a real log: it showed up twice (~9s apart) during
        // a single unbroken AA session with nothing touched on either end.
        // Tearing down and reallocating the encoder/display on every one of
        // those stomped the surface AA's own video was actively streaming
        // into (BufferQueue abandoned, frames dropped), which is the visible
        // glitch/artifacting the owner reported -- and happened right before
        // that AA session died outright. Skip the rebuild when nothing the
        // encoder actually cares about changed.
        if (encoder != null && previous == config && bitRate == lastBitRate) {
            logger.log("CONFIG_CAPTURE repeated with no change -- not rebuilding encoder")
            return
        }
        lastBitRate = bitRate
        encoder?.release()
        val enc = CarVideoEncoder(config.encodeWidth, config.encodeHeight, fps, bitRate, ::onEncodedFrame, logger::log)
        try {
            enc.start()
        } catch (e: Exception) {
            logger.log("encoder start failed: $e")
            return
        }
        framePump.resetForNewConfig()
        encoder = enc
        display.attach(enc.inputSurface, config.encodeWidth, config.encodeHeight)
        // First point the car display exists; once per session, since every CONFIG_CAPTURE lands here.
        aaController.autoLaunchOnce()
    }

    override fun onStartVideo(): Boolean {
        encoder?.requestKeyFrame()
        return encoder != null
    }

    override fun onTouch(action: Int, x: Int, y: Int) {
        val c = config ?: return
        val enc = encoder ?: return
        // Car coordinates are in its own screen size; the encoder may be a few pixels smaller.
        val fx = x * enc.width.toFloat() / c.width
        val fy = y * enc.height.toFloat() / c.height
        display.touch(action, fx, fy)
    }

    override fun onKey(key: Int) {
        logger.log("car key $key")
        if (key == MirrorControlChannel.KEY_HOME || key == MirrorControlChannel.KEY_BACK) {
            aaController.closeAa()
        }
    }

    override fun onDataStreamOpen(stream: MirrorStream) {
        framePump.onDataStreamOpen(stream)
        // Frames flowing again proves the link: refill the internal reconnect budget.
        retryCount = 0
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
        encoder?.requestKeyFrame()
        display.redraw()
    }

    override fun onDataStreamClosed(stream: MirrorStream) {
        framePump.onDataStreamClosed(stream)
    }

    override fun onFrameRequested(stream: MirrorStream) {
        framePump.onFrameRequested(stream)
    }


    private fun onEncodedFrame(buf: java.nio.ByteBuffer, offset: Int, size: Int, isConfig: Boolean, isKey: Boolean) {
        framePump.onEncodedFrame(buf, offset, size, isConfig, isKey)
    }


    companion object {
        private const val TAG = "CarSession"
        private const val AA_VIDEO_STALL_MS = 90_000L
        internal const val SERVER_POLL_MS = 2_000L

        private const val LOST_SERVER_MS = 30_000L

        private const val MAX_INTERNAL_RECONNECT_ATTEMPTS = 3
        private const val INTERNAL_RECONNECT_BASE_DELAY_MS = 2_000L

        /** Persisted history label for [link]; kept byte-identical ("usb"/"wireless") for existing installs. */
        internal fun historyMode(link: CarLink): String = when (link) {
            CarLink.CABLE -> "usb"
            CarLink.WIRELESS -> "wireless"
            CarLink.NONE -> "none"
        }

        /** A drop that looks like the car lost power / its TCP link, not a user stop. */
        internal fun isCarPowerCycleDrop(end: TransportEnd): Boolean =
            end == TransportEnd.CAR_CLOSED || end == TransportEnd.IO_FAILURE

        /**
         * Whether this session may retry its own transport in place. Cable only:
         * wireless reconnect needs LAN discovery + hello from the service, so a
         * wireless session must end via `onEnded` instead (see onTransportClosed).
         */
        internal fun shouldInternalReconnect(
            sessionMode: CarLink,
            released: Boolean,
            end: TransportEnd,
            retryCount: Int,
        ): Boolean =
            !released && sessionMode != CarLink.WIRELESS &&
                end != TransportEnd.USER_STOP &&
                retryCount < MAX_INTERNAL_RECONNECT_ATTEMPTS

        /** Exponential backoff for internal attempt [retryCount] (1-based): 2s, 4s, 8s. */
        internal fun internalReconnectDelayMs(retryCount: Int): Long =
            (1L shl (retryCount - 1).coerceAtLeast(0)) * INTERNAL_RECONNECT_BASE_DELAY_MS

        /** Automatic reopens (restarts, retries, polls) must not undo an unplug or a deliberate exit. */
        internal fun mayAutoOpenAa(released: Boolean, screen: CarScreen): Boolean =
            !released && screen != CarScreen.CLOSED

        /** A still screen is fine while Android Auto answers pings; its clock still redraws every minute. */
        internal fun aaStalled(silentMs: Long, videoStaleMs: Long, silentLimitMs: Long): Boolean =
            silentMs > silentLimitMs || videoStaleMs > AA_VIDEO_STALL_MS

        /** Reconnect backoff that long means Android Auto's server is gone, not just restarting. */
        internal fun lostServer(connectionActive: Boolean, inactiveForMs: Long): Boolean =
            !connectionActive && inactiveForMs >= LOST_SERVER_MS

        // AA's head unit server never answers again after a connection we close, so probe by bind, not connect.
        internal fun isListening(port: Int): Boolean = runCatching {
            // Java enables SO_REUSEADDR by default on macOS/BSD, which lets a
            // second bind to a live port succeed and makes this check miss the
            // listener. Opt out before binding so a busy port always fails.
            java.net.ServerSocket().use { probe ->
                probe.reuseAddress = false
                probe.bind(java.net.InetSocketAddress("127.0.0.1", port), 1)
            }
            false
        }.getOrElse { it is java.net.BindException }
    }
}
