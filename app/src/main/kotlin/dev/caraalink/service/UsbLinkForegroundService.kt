package dev.caraalink.service

import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import dev.caraalink.link.CarSession
import dev.caraalink.link.TransportEnd
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.KeyEvent
import android.util.Log
import dev.caraalink.MainActivity
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.aditixl7.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.AdbHandshakeProbe
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.TransportKind
import dev.caraalink.link.SocketTransport
import dev.caraalink.wireless.CarHello
import dev.caraalink.wireless.CarMatch
import dev.caraalink.wireless.LanLink
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import dev.caraalink.wireless.NearbyDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import dev.caraalink.wireless.RememberedCar
import dev.caraalink.wireless.WirelessLink
import dev.caraalink.wireless.findCar
import java.net.InetAddress
import dev.caraalink.diagnostics.UsbSnifferDiagnostic
import dev.caraalink.ui.LaunchSourceHolder
import dev.caraalink.ui.isCarConnected
import dev.caraalink.aa.AaSessionProbe
import dev.caraalink.widget.WidgetUpdater

/**
 * Keeps the USB link alive while the app is backgrounded (screen off is
 * expected and fine — see claude/roadmap.md; this does NOT force the screen
 * on, only holds a partial wake lock so the CPU doesn't doze mid-read).
 * Currently only drives [UsbSnifferDiagnostic]; swap in the real protocol
 * once Phase 3 lands.
 */
private const val DETACH_STOP_DELAY_MS = 30_000L

@Suppress("TooManyFunctions")
class UsbLinkForegroundService : Service(), WirelessSessionController.Host {

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var sniffer: UsbSnifferDiagnostic? = null
    private var adbProbe: AdbHandshakeProbe? = null
    private var session: CarSession? = null
    private var pendingAccessory: UsbAccessory? = null
    private var resumeActiveMode: ((UsbAccessory) -> Unit)? = null
    private var detachStopRunnable: Runnable? = null
    private var stopping = false
    // Background standby (QS toggle): stay alive watching for the network
    // that last carried a successful connection, then start one LAN search.
    private var standbyMode = false
    private val standbyWatcher by lazy {
        StandbyWatcher(
            this,
            handler,
            onTrigger = {
                wirelessController.standbyTriggeredAttempt = true
                wirelessController.beginLan()
            },
            onServerDead = { notifyRetryConnect(getString(R.string.notif_standby_server_dead)) },
        )
    }
    /**
     * USB metrics may only consume a pending attempt after the phase has
     * been seen non-streaming for this attempt — a cable session replacing
     * a streaming wireless one briefly retains STREAMING, which must not
     * be credited to the just-started USB attempt at ~0 ms. Written from
     * snapshot listeners on arbitrary caller threads.
     */
    @Volatile
    private var usbMetricsArmed = false

    private val wirelessLog by lazy { DiagnosticLogger(this, "wireless") }
    private val phoneLog by lazy { DiagnosticLogger(this, "phone") }
    private val mediaLog by lazy { DiagnosticLogger(this, "media") }

    /** Foreground-type policy; the microphone type is declared only while an AA session is up. */
    private val foregroundPolicy by lazy {
        ForegroundTypePolicy(
            this,
            isStandby = { standbyMode },
            targetName = { wirelessController.targetName },
            log = { phoneLog.log(it) },
        )
    }

    /** Foreground notification + Quick Settings tile sync. */
    private val statusNotifier by lazy {
        FgsStatusNotifier(
            this,
            isStandby = { standbyMode },
            targetName = { wirelessController.targetName },
        )
    }

    /** Backoff/cap scheduler for cable reconnects after a transport I/O failure. */
    private val reconnectScheduler by lazy {
        TransportReconnectScheduler(
            handler,
            isStopping = { stopping },
            onRetry = { accessory ->
                ConnectionMetrics.recordRetryAttempt(this)
                beginSession(accessory)
            },
            onGiveUp = { stopSelfCleanly() },
        )
    }

    /** Wireless discovery/hello/reconnect lifecycle; this service stays its Host. */
    private val wirelessController: WirelessSessionController by lazy {
        WirelessSessionController(this, handler, wirelessLog, this)
    }

    // WirelessSessionController.Host: the service-side state the controller drives.
    override var currentSession: CarSession?
        get() = session
        set(value) {
            session = value
        }

    override var isStopping: Boolean
        get() = stopping
        set(value) {
            stopping = value
        }

    override val isStandbyMode: Boolean
        get() = standbyMode

    override fun createSession(onEnded: (String, TransportEnd) -> Unit): CarSession =
        newSession(null, keepAndroidAuto = true) { endedSession, reason, end ->
            handler.post { if (session === endedSession) onEnded(reason, end) }
        }

    override fun startForegroundWireless() = foregroundPolicy.startSession(wireless = true)

    override fun needsLocationForWireless(): Boolean = needsLocationForWifiDirect()

    override fun hasWirelessFineLocation(): Boolean = hasFineLocation()

    override fun refreshNotification() = updateNotification(ConnectionStateHolder.snapshot)


    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateCollectJob: Job? = null

    /**
     * Handles a new connection snapshot with previous-phase awareness so that
     * short-lived transitions are not lost due to StateFlow conflation.
     */
    private fun onConnectionSnapshot(
        snapshot: ConnectionSnapshot,
        previousPhase: ConnectionPhase?,
        previousWireless: WirelessPhase?,
    ) {
        updateNotification(snapshot)
        requestQsTileSync(snapshot)

        // Edge-triggered: wireless budget refill fires only on the transition
        // into STREAMING with WIRELESS link (not on every STREAMING snapshot).
        val isWirelessStreamingTransition =
            previousPhase != ConnectionPhase.STREAMING &&
            snapshot.phase == ConnectionPhase.STREAMING &&
            snapshot.link == CarLink.WIRELESS &&
            snapshot.wireless != WirelessPhase.IDLE
        if (isWirelessStreamingTransition) {
            handler.post { wirelessController.onWirelessStreaming() }
        }

        // Edge-triggered: arm USB metrics when transitioning from a non-STREAMING
        // cable snapshot to a STREAMING cable snapshot.
        val wasCableNonStreaming = snapshot.link == CarLink.CABLE &&
            previousPhase != ConnectionPhase.STREAMING
        val isCableStreaming = snapshot.link == CarLink.CABLE &&
            snapshot.phase == ConnectionPhase.STREAMING

        if (wasCableNonStreaming) {
            usbMetricsArmed = true
        }

        // Phase-only effects: run for ANY link that reaches STREAMING (cable or wireless).
        if (snapshot.phase == ConnectionPhase.STREAMING) {
            handler.post { reconnectScheduler.reset() }
            AppSettings.setCarConnectedOnce(this)
        }

        // Cable-only metrics bookkeeping.
        if (isCableStreaming && usbMetricsArmed) {
            // No-ops unless a USB attempt is pending, so repeated
            // streaming snapshots still count exactly one success.
            ConnectionMetrics.recordStreaming(this)
            usbMetricsArmed = false
        }

        // Refresh home-screen widget when connection phase or wireless phase
        // changes so the Connect/Disconnect button stays in sync with the
        // live link state (e.g. IDLE -> SEARCHING while phase stays DISCONNECTED).
        if (previousPhase != snapshot.phase || previousWireless != snapshot.wireless) {
            WidgetUpdater.refreshAll(this)
        }
    }

    /**
     * Keep the Quick Settings tile in step with the link: ask the system to
     * re-listen (which re-renders via `QsLinkTileService.onStartListening`)
     * whenever a tile-visible part of the snapshot changes.
     */
    private fun requestQsTileSync(snapshot: ConnectionSnapshot) = statusNotifier.syncQsTile(snapshot)

    // Shouldn't keep running (and showing a notification) indefinitely once
    // actually unplugged from the car -- 30s grace in case it's a brief
    // reseat, then quietly stop: no lingering service, no lingering AA
    // reconnect loop, notification gone.
    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.i(TAG, "USB_ACCESSORY_DETACHED -- stopping in 30s unless reattached")
            detachStopRunnable?.let { handler.removeCallbacks(it) }
            val runnable = Runnable {
                Log.i(TAG, "detachStopRunnable: still unplugged after 30s, stopping")
                stopping = true
                stopSelfCleanly()
            }
            detachStopRunnable = runnable
            handler.postDelayed(runnable, DETACH_STOP_DELAY_MS)
        }
    }

    // Testers report car blackouts on screen lock; this puts the lock next to them in the log.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) =
            phoneLog.log(intent.action.orEmpty().substringAfterLast('.'))
    }

    // Passive research capture: log Bluetooth AVRCP / media-button key events so
    // steering-wheel next/prev behaviour can be analysed from tester logs.
    private val mediaButtonReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_MEDIA_BUTTON) return
            val event = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return
            val codeName = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> "MEDIA_NEXT"
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "MEDIA_PREVIOUS"
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE -> "MEDIA_PLAY_PAUSE"
                KeyEvent.KEYCODE_MEDIA_STOP -> "MEDIA_STOP"
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "MEDIA_FF"
                KeyEvent.KEYCODE_MEDIA_REWIND -> "MEDIA_REWIND"
                else -> "KEY_${event.keyCode}"
            }
            mediaLog.log(
                "avrcp ${codeName} action=${event.action} repeat=${event.repeatCount} " +
                    "downTime=${event.downTime}",
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        statusNotifier.createChannel()
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        // Passive capture for research; priority 0 so we don't steal keys from the active media session.
        val mediaFilter = IntentFilter(Intent.ACTION_MEDIA_BUTTON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mediaButtonReceiver, mediaFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(mediaButtonReceiver, mediaFilter)
        }
        // drop(1): act on changes only, matching the former listener semantics
        // (registration never fired for the then-current snapshot).
        // Exception handling + previous-phase tracking so one bad snapshot cannot mute
        // the service and short-lived phase transitions are not conflated away.
        var previousPhase: ConnectionPhase? = ConnectionStateHolder.snapshot.phase
        var previousWireless: WirelessPhase? = ConnectionStateHolder.snapshot.wireless
        val thisService = this
        stateCollectJob = serviceScope.launch {
            ConnectionStateHolder.state.drop(1).collect { snapshot ->
                runCatching {
                    onConnectionSnapshot(snapshot, previousPhase, previousWireless)
                }.onFailure { e ->
                    DiagnosticLogger(thisService, "UsbLinkForegroundService")
                        .log("onConnectionSnapshot failed: ${e.message}")
                }
                previousPhase = snapshot.phase
                previousWireless = snapshot.wireless
            }
        }
        val filter = IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(detachReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(detachReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand: action=${intent?.action}")
        when (intent?.action) {
            ACTION_START_SNIFFER -> handleStart(intent) { accessory -> beginSniffing(accessory) }
            ACTION_START_ADB_PROBE -> handleStart(intent) { accessory -> beginAdbProbe(accessory) }
            ACTION_START_SESSION -> handleStart(intent, recordUsbAttempt = true) { accessory ->
                beginSession(accessory)
            }
            ACTION_START_WIRELESS -> {
                val address = intent.getStringExtra(EXTRA_CAR_ADDRESS)
                val target = address?.let { RememberedCar(intent.getStringExtra(EXTRA_CAR_NAME) ?: it, it) }
                    ?: AppSettings.wirelessCar(this)
                wirelessController.beginWireless(target)
            }
            ACTION_START_LAN -> wirelessController.beginLan()
            ACTION_STANDBY_ON -> enableStandby()
            ACTION_STANDBY_OFF -> {
                disableStandby()
                stopSelfCleanly()
            }
            ACTION_STOP -> {
                Log.i(TAG, "onStartCommand: ACTION_STOP")
                stopping = true
                stopSelfCleanly()
            }
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent, recordUsbAttempt: Boolean = false, begin: (UsbAccessory) -> Unit) {
        val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY)
        if (accessory == null) {
            Log.w(TAG, "handleStart: ${intent.action} with no EXTRA_ACCESSORY")
            return
        }
        Log.i(TAG, "handleStart: ${intent.action} with accessory=${accessory.manufacturer}/${accessory.model}")
        pendingAccessory = accessory
        // The cable wins: drop any wireless search before the cable session starts.
        wirelessController.closeWireless(disconnect = true)
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        // A fresh connect request from outside (user action, accessory
        // attach) -- not an internal transport-failure retry -- so the
        // backoff/stop state from any earlier reconnect attempt no longer
        // applies.
        reconnectScheduler.reset()
        stopping = false
        // CRASH SEEN ON REAL HARDWARE (claude/roadmap.md): starting a
        // connectedDevice-typed foreground service throws SecurityException
        // once the accessory's permission grant has lapsed (e.g. it was
        // unplugged between the intent being sent and this running). Don't
        // let that take the whole app down.
        val started = try {
            foregroundPolicy.startSession()
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "startForeground(connectedDevice) refused -- accessory permission likely lapsed", e)
            ConnectionStateHolder.update {
                it.copy(phase = ConnectionPhase.ERROR, lastError = "No USB accessory permission")
            }
            stopSelf()
            false
        }
        if (started) {
            acquireWakeLock()
            if (recordUsbAttempt) {
                usbMetricsArmed =
                    ConnectionStateHolder.snapshot.phase != ConnectionPhase.STREAMING
                ConnectionMetrics.recordAttemptStarted(this, TransportKind.USB, viaStandby = false)
            }
            begin(accessory)
        }
    }

    private fun beginSniffing(accessory: UsbAccessory) {
        Log.i(TAG, "beginSniffing: ${accessory.manufacturer}/${accessory.model}")
        adbProbe?.stop()
        sniffer?.stop()
        val s = UsbSnifferDiagnostic(this)
        sniffer = s
        resumeActiveMode = ::beginSniffing
        s.start(accessory)
    }

    private fun beginAdbProbe(accessory: UsbAccessory) {
        Log.i(TAG, "beginAdbProbe: ${accessory.manufacturer}/${accessory.model}")
        sniffer?.stop()
        adbProbe?.stop()
        val p = AdbHandshakeProbe(this)
        adbProbe = p
        resumeActiveMode = ::beginAdbProbe
        p.start(accessory)
    }

    /** Builds a session and hands it its own end callback (which needs the session identity). */
    private fun newSession(
        accessory: UsbAccessory?,
        keepAndroidAuto: Boolean,
        onEnded: (CarSession, String, TransportEnd) -> Unit,
    ): CarSession {
        lateinit var s: CarSession
        s = CarSession(
            this,
            accessory,
            keepAndroidAuto,
            onAaSessionActiveChanged = { active ->
                foregroundPolicy.setAaSessionActive(active)
                handler.post { foregroundPolicy.reconcileMic() }
            },
        ) { reason, end -> onEnded(s, reason, end) }
        return s
    }

    private fun beginSession(accessory: UsbAccessory) {
        // Stop a wireless session while link is still WIRELESS, so its ERROR can't stop the service.
        // It keeps Android Auto running, and the cable session attaches to it (openAndroidAuto).
        if (ConnectionStateHolder.snapshot.link == CarLink.WIRELESS) {
            session?.stop()
            session = null
        }
        ConnectionStateHolder.update { it.copy(link = CarLink.CABLE, wireless = WirelessPhase.IDLE, suggestion = null) }
        Log.i(TAG, "beginSession: ${accessory.manufacturer}/${accessory.model}")
        sniffer?.stop()
        adbProbe?.stop()
        session?.stop()
        val s = newSession(accessory, keepAndroidAuto = false) { endedSession, reason, end ->
            handler.post {
                Log.i(TAG, "session ended: $reason")
                // A replaced session's end must not stop the service under the new one.
                if (session !== endedSession) return@post
                session = null
                if (!stopping && isTransportIoFailure(end) && pendingAccessory != null) {
                    scheduleTransportReconnect()
                } else {
                    stopSelfCleanly()
                }
            }
        }
        session = s
        if (!s.start()) {
            ConnectionStateHolder.update {
                it.copy(phase = ConnectionPhase.ERROR, lastError = "openAccessory() returned null")
            }
            session = null
            // openAccessory() can fail this way for a beat right after a
            // physical USB-C reconnect (uevent port0-partner "add" lands a
            // few hundred ms before the accessory is actually openable) --
            // confirmed live: a reconnect attempt landed here mid-retry
            // sequence and this unconditionally called stopSelfCleanly(),
            // throwing away the remaining retry budget even though the
            // accessory physically came back ~4s later. Route through the
            // same retry path as a transport read/write failure instead of
            // giving up on the first miss.
            if (!stopping && pendingAccessory != null) {
                scheduleTransportReconnect()
            } else {
                stopSelfCleanly()
            }
            return
        }
    }

    override fun onDestroy() {
        // Shared teardown: stopSelfCleanly() and onDestroy() used to duplicate this
        // and drift (onDestroy used to skip AaSessionProbe.stop(), the standby flag
        // reset and the reconnect scheduler cancel). tornDown makes the second
        // caller a no-op when teardown already ran before stopSelf().
        teardown(stopForegroundAndSelf = false)
        // Service-lifetime-only cleanup; not part of a normal cleanUp().
        stateCollectJob?.cancel()
        stateCollectJob = null
        serviceScope.coroutineContext[Job]?.cancel()
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        runCatching { unregisterReceiver(detachReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(mediaButtonReceiver) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Called by the sniffer/transport layer (via ConnectionStateHolder) on
     * link loss. No auto-retry here (holding/retrying the accessory blocked
     * Android's app chooser on the next plug-in) -- just release everything;
     * [detachReceiver] handles the real "give it 30s in case it's a brief
     * reseat" grace period off the actual USB detach event instead.
     */
    // An ERROR left by the last service instance isn't news. Treating it as new stopped a replugged cable's session.
    private var lastPhase: ConnectionPhase? = ConnectionStateHolder.snapshot.phase

    /**
     * Pure terminal rule: a fresh non-wireless ERROR stops the service only
     * when no live session can reopen it. Split out so the snapshot callback
     * stays a thin state-machine wrapper and the rule is unit-testable.
     */
    internal fun shouldStopService(
        previous: ConnectionPhase?,
        snapshot: ConnectionSnapshot,
        hasSession: Boolean,
    ): Boolean = shouldStopOnError(previous, snapshot) && !hasSession

    private fun maybeScheduleReconnect(snapshot: ConnectionSnapshot) {
        val previous = lastPhase
        lastPhase = snapshot.phase
        // Wireless runs its own reconnect window; see onWirelessSessionEnded.
        // A cable session's end callback reopens or stops; stopping here left
        // its reopen running unprotected.
        if (!shouldStopService(previous, snapshot, session != null)) return
        stopSelfCleanly()
    }

    private fun needsLocationForWifiDirect() = Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2

    private fun hasFineLocation() =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    // --- wireless lifecycle lives in WirelessSessionController (this service is its Host) ---

    override fun notifyRetryConnect(text: String) {
        FgsNotifications.notifyRetry(this, text)
    }

    /** Transport-level read/write failure, as opposed to a clean close or a real unplug. */
    private fun isTransportIoFailure(end: TransportEnd): Boolean = end.isIoFailure


    private fun scheduleTransportReconnect() {
        pendingAccessory?.let { reconnectScheduler.schedule(it) }
    }

    private var cleaningUp = false
    private var tornDown = false

    override fun stopSelfCleanly() {
        // A session stopped in here reports ERROR, which reaches maybeScheduleReconnect and calls back in.
        if (cleaningUp || tornDown) return
        cleaningUp = true
        try {
            teardown(stopForegroundAndSelf = true)
        } finally {
            cleaningUp = false
        }
    }

    private fun enableStandby() {
        standbyMode = true
        AppSettings.setStandbyEnabled(this, true)
        // Arming standby is an explicit user decision (tile tap): refill the
        // per-network attempt budget for every entry path, including the
        // ACTION_STOP exit which never passes through disableStandby().
        AppSettings.setStandbyFailures(this, 0)
        foregroundPolicy.startSession(wireless = true)
        standbyWatcher.register()
        if (standbyMode) standbyWatcher.maybeTrigger()
        // No snapshot change may follow (trigger waits), so sync the tile explicitly.
        statusNotifier.resetQsTileKey()
        requestQsTileSync(ConnectionStateHolder.snapshot)
    }

    private fun disableStandby() {
        standbyMode = false
        AppSettings.setStandbyEnabled(this, false)
        // Explicitly leaving standby resets the per-network attempt budget:
        // re-arming is a fresh user decision.
        AppSettings.setStandbyFailures(this, 0)
        standbyWatcher.unregister()
        statusNotifier.resetQsTileKey()
        requestQsTileSync(ConnectionStateHolder.snapshot)
    }

    /**
     * One body for every exit path (user stop, retry give-up, service destroy).
     * [stopForegroundAndSelf] is false from onDestroy, where stopForeground/stopSelf
     * are implied by the lifecycle and would be redundant.
     */
    private fun teardown(stopForegroundAndSelf: Boolean) {
        if (tornDown) return
        tornDown = true
        foregroundPolicy.markEnded()
        standbyWatcher.unregister()
        standbyMode = false
        AppSettings.setStandbyEnabled(this, false)
        // The service is gone: any pending metrics attempt is over.
        ConnectionMetrics.recordAttemptEnded(this)
        wirelessController.standbyTriggeredAttempt = false
        reconnectScheduler.cancel()
        wirelessController.closeWireless(disconnect = true)
        session?.stop()
        session = null
        // Wireless sessions leave Android Auto running for a handover; the service ending is the last owner.
        AaSessionProbe.active?.stop()
        // Searching phases end with the service; NOT_FOUND, FAILED and WIFI_OFF stay for Home.
        ConnectionStateHolder.update {
            val active = it.wireless == WirelessPhase.SEARCHING ||
                it.wireless == WirelessPhase.CONNECTING ||
                it.wireless == WirelessPhase.RECONNECTING
            it.copy(link = CarLink.NONE, wireless = if (active) WirelessPhase.IDLE else it.wireless)
        }
        sniffer?.stop()
        adbProbe?.stop()
        adbProbe = null
        releaseWakeLock()
        if (stopForegroundAndSelf) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "caraalink:usb-link").apply {
            setReferenceCounted(false)
            acquire(/* no timeout — released explicitly on stop/destroy */)
        }
    }

    override fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun updateNotification(snapshot: ConnectionSnapshot) {
        maybeScheduleReconnect(snapshot)
        statusNotifier.updateNotification(snapshot)
    }




    companion object {
        private const val TAG = "UsbLinkForegroundService"
        internal const val CHANNEL_ID = "usb_link"
        internal const val NOTIFICATION_ID = 1
        internal const val OPEN_TO_RECONNECT_ID = 4

        // Distinct PendingIntent identities (request code + action) per
        // purpose: PendingIntent equality ignores extras, so sharing
        // requestCode 0/component with the FGS or boot intents would make
        // the system hand back a created-earlier PendingIntent without
        // this one's deep-link extras.
        internal const val REQUEST_OPEN_APP = 41
        internal const val REQUEST_RETRY_CONNECT = 42
        internal const val REQUEST_STOP = 43
        internal const val ACTION_OPEN_APP = "dev.caraalink.action.OPEN_APP"
        internal const val ACTION_RETRY_CONNECT = "dev.caraalink.action.RETRY_CONNECT"

        /** "Connect again" deep-link: MainActivity + source/command extras. */
        internal fun retryConnectPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction(ACTION_RETRY_CONNECT)
                .apply {
                    putExtra(LaunchSourceHolder.EXTRA_SOURCE, LaunchSourceHolder.SOURCE_NOTIFICATION_RETRY)
                    putExtra(LaunchSourceHolder.EXTRA_COMMAND, LaunchSourceHolder.COMMAND_CONNECT)
                }
            return PendingIntent.getActivity(
                context, REQUEST_RETRY_CONNECT, intent, PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** Stop-service intent for the foreground-service notification. */
        internal fun stopServicePendingIntent(context: Context): PendingIntent =
            PendingIntent.getService(
                context,
                REQUEST_STOP,
                Intent(context, UsbLinkForegroundService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )

        /** Plain "open the app" intent for the foreground-service notification. */
        internal fun openAppPendingIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                REQUEST_OPEN_APP,
                Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_APP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        internal const val SEARCH_TIMEOUT_MS = 90_000L

        /**
         * Foreground types for the service: connectedDevice always; location
         * only for a Wi-Fi Direct wireless start on API ≤ 32 (scans counted
         * as location access up to Android 12) with the permission granted,
         * so a reconnect mid-drive keeps working; microphone only when
         * [withMic] and on API ≥ 30 (the type does not exist below, and
         * passing it throws).
         */
        internal fun foregroundTypes(
            wireless: Boolean,
            sdkInt: Int,
            hasFineLocation: Boolean,
            withMic: Boolean,
        ): Int {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (wireless && sdkInt <= Build.VERSION_CODES.S_V2 && hasFineLocation) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            if (withMic && sdkInt >= Build.VERSION_CODES.R) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            return types
        }

        /**
         * Whether the microphone type may be declared on the very call that
         * starts the service: from API 33 the C2D (microphone) type is
         * exempt from the already-running requirement, so a background
         * session start may include it; below that every type must have been
         * granted to an FGS that is already running, so it must wait for the
         * first session-driven redeclare.
         */
        internal fun sdkAllowsStartWithMic(sdkInt: Int): Boolean =
            sdkInt >= Build.VERSION_CODES.TIRAMISU

        const val ACTION_START_SNIFFER = "dev.caraalink.service.action.START_SNIFFER"
        const val ACTION_START_ADB_PROBE = "dev.caraalink.service.action.START_ADB_PROBE"
        const val ACTION_STOP = "dev.caraalink.service.action.STOP"
        const val ACTION_START_SESSION = "dev.caraalink.service.action.START_SESSION"
        /** A session that just failed stops the service; a leftover ERROR seen by a later update must not. */
        internal fun shouldStopOnError(previous: ConnectionPhase?, snapshot: ConnectionSnapshot): Boolean =
            snapshot.phase == ConnectionPhase.ERROR &&
                previous != ConnectionPhase.ERROR &&
                snapshot.link != CarLink.WIRELESS

        /**
         * Pure terminal rule: a fresh non-wireless ERROR stops the service only
         * when no live session can reopen it. Split out so the snapshot callback
         * stays a thin state-machine wrapper and the rule is unit-testable.
         */
        internal fun shouldStopService(
            previous: ConnectionPhase?,
            snapshot: ConnectionSnapshot,
            hasSession: Boolean,
        ): Boolean = shouldStopOnError(previous, snapshot) && !hasSession

        /**
         * Hello ports to try for [primaryPort]: the advertised/last port first,
         * then legacy 10930 -- unless [legacyFallback] is off (tier-1 cached-IP
         * fast path: one guess, then let tier-2 mDNS discover the current port).
         */
        internal fun helloPorts(primaryPort: Int, legacyFallback: Boolean): List<Int> =
            if (legacyFallback) listOf(primaryPort, CarHello.PORT).distinct() else listOf(primaryPort)

        const val ACTION_START_WIRELESS = "dev.caraalink.service.action.START_WIRELESS"
        const val ACTION_START_LAN = "dev.caraalink.service.action.START_LAN"
        const val ACTION_STANDBY_ON = "dev.caraalink.service.action.STANDBY_ON"
        const val ACTION_STANDBY_OFF = "dev.caraalink.service.action.STANDBY_OFF"

        const val EXTRA_CAR_ADDRESS = "car_address"
        const val EXTRA_CAR_NAME = "car_name"
    }
}
