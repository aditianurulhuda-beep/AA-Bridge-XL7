package dev.caraalink.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import dev.caraalink.link.CarSession
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.service.quicksettings.TileService
import android.view.KeyEvent
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.caraalink.MainActivity
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.aditixl7.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.QsLinkTileService
import dev.caraalink.diagnostics.AdbHandshakeProbe
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.TransportKind
import dev.caraalink.link.QdTransport
import dev.caraalink.link.SocketTransport
import dev.caraalink.wireless.CarHello
import dev.caraalink.wireless.CarMatch
import dev.caraalink.wireless.LanLink
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import dev.caraalink.wireless.NearbyDevice
import dev.caraalink.wireless.RememberedCar
import dev.caraalink.wireless.WirelessLink
import dev.caraalink.wireless.findCar
import java.net.InetAddress
import dev.caraalink.diagnostics.UsbSnifferDiagnostic
import dev.caraalink.ui.LaunchSourceHolder
import dev.caraalink.ui.isCarConnected

/**
 * Keeps the USB link alive while the app is backgrounded (screen off is
 * expected and fine — see claude/roadmap.md; this does NOT force the screen
 * on, only holds a partial wake lock so the CPU doesn't doze mid-read).
 * Currently only drives [UsbSnifferDiagnostic]; swap in the real protocol
 * once Phase 3 lands.
 */
class UsbLinkForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var sniffer: UsbSnifferDiagnostic? = null
    private var adbProbe: AdbHandshakeProbe? = null
    private var session: CarSession? = null
    private var pendingAccessory: UsbAccessory? = null
    private var resumeActiveMode: ((UsbAccessory) -> Unit)? = null
    private var detachStopRunnable: Runnable? = null
    // Confirmed from real logs (chatgpt-status.md "EIO" findings): the
    // Mirror transport dies with "read failed: EIO" after sustained use,
    // at a different request count every time -- not a fixed timeout or
    // counter, looks like CarbitLink itself dropping the link. Previously
    // this always fell straight to stopSelfCleanly(), which is the actual
    // mechanism behind the long-standing "have to manually toggle head
    // unit server" complaint. The accessory is usually still physically
    // attached when this happens (unlike a real unplug, which the
    // detachReceiver below already handles separately with its own grace
    // period) -- reusing the already-granted [pendingAccessory] avoids
    // re-triggering Android's accessory chooser (see maybeScheduleReconnect's
    // comment for why a *fresh* openAccessory() retry loop was avoided
    // before). Capped and backed off so a permanently-dead link still gives
    // up instead of retrying forever.
    private var transportReconnectAttempts = 0
    private var transportReconnectRunnable: Runnable? = null
    // Auto-reconnect for wireless LAN: when the car drops the link (Connection reset),
    // retry a few times before giving up and letting the user tap Reconnect.
    private var wirelessReconnectAttempts = 0
    private var wirelessReconnectRunnable: Runnable? = null
    private var stopping = false
    // Background standby (QS toggle): stay alive watching for the network
    // that last carried a successful connection, then start one LAN search.
    private var standbyMode = false
    /** True while the in-flight attempt was started by the standby watcher (for metrics). */
    private var standbyTriggeredAttempt = false
    private val standbyWatcher by lazy {
        StandbyWatcher(
            this,
            handler,
            onTrigger = {
                standbyTriggeredAttempt = true
                beginLan()
            },
            onServerDead = { notifyRetryConnect(getString(R.string.notif_standby_server_dead)) },
        )
    }
    /** Last tile-relevant snapshot combo already sent to the QS tile listener. */
    private var lastTileVisualKey: String? = null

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
    private var wirelessLink: WirelessLink? = null
    private var lanLink: LanLink? = null
    private var lanMode = false
    private var wirelessTarget: RememberedCar? = null
    private var connectingTo: String? = null
    private var carHost: Pair<String, InetAddress?>? = null
    /** The port the car advertised over mDNS; the Wi-Fi Direct path uses CarHello.PORT. */
    private var carPort: Int = CarHello.PORT
    private var wirelessStreamed = false
    private var tieredCachedAttempt = false
    private var wirelessTimeout: Runnable? = null

    private val stateListener: (ConnectionSnapshot) -> Unit = {
        updateNotification(it)
        requestQsTileSync(it)
        // A reconnect that streams again refills the budget; a dead link never streams, so it still gives up.
        if (it.phase == ConnectionPhase.STREAMING && it.link == CarLink.WIRELESS && it.wireless != WirelessPhase.IDLE) {
            handler.post { onWirelessStreaming() }
        }
        if (it.link == CarLink.CABLE && it.phase != ConnectionPhase.STREAMING) {
            usbMetricsArmed = true
        }
        if (it.phase == ConnectionPhase.STREAMING) {
            handler.post { transportReconnectAttempts = 0 }
            AppSettings.setCarConnectedOnce(this)
            if (it.link == CarLink.CABLE && usbMetricsArmed) {
                // No-ops unless a USB attempt is pending, so repeated
                // streaming snapshots still count exactly one success.
                ConnectionMetrics.recordStreaming(this)
                usbMetricsArmed = false
            }
        }
    }

    /**
     * Keep the Quick Settings tile in step with the link: ask the system to
     * re-listen (which re-renders via `QsLinkTileService.onStartListening`)
     * whenever a tile-visible part of the snapshot changes.
     */
    private fun requestQsTileSync(snapshot: ConnectionSnapshot) {
        val key = "${snapshot.phase}|${snapshot.link}|${snapshot.wireless}|$standbyMode"
        if (key == lastTileVisualKey) return
        lastTileVisualKey = key
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, QsLinkTileService::class.java),
            )
        }
    }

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
            handler.postDelayed(runnable, 30_000L)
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
        createNotificationChannel()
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
        ConnectionStateHolder.addListener(stateListener)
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
                beginWireless(target)
            }
            ACTION_START_LAN -> beginLan()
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
        closeWireless(disconnect = true)
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        // A fresh connect request from outside (user action, accessory
        // attach) -- not an internal transport-failure retry -- so the
        // backoff/stop state from any earlier reconnect attempt no longer
        // applies.
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        transportReconnectAttempts = 0
        stopping = false
        // CRASH SEEN ON REAL HARDWARE (claude/roadmap.md): starting a
        // connectedDevice-typed foreground service throws SecurityException
        // once the accessory's permission grant has lapsed (e.g. it was
        // unplugged between the intent being sent and this running). Don't
        // let that take the whole app down.
        val started = try {
            startForegroundWithMic()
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
        lateinit var s: CarSession
        s = CarSession(this, accessory) { reason ->
            handler.post {
                Log.i(TAG, "session ended: $reason")
                // A replaced session's end must not stop the service under the new one.
                if (session !== s) return@post
                session = null
                if (!stopping && isTransportIoFailure(reason) && pendingAccessory != null) {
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
        ConnectionMetrics.recordAttemptEnded(this)
        // Abnormal destroys skip cleanUp(): never leak the standby watcher,
        // its receivers, or its recheck loop past the service's life.
        unregisterStandbyCallback()
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        ConnectionStateHolder.removeListener(stateListener)
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        runCatching { unregisterReceiver(detachReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(mediaButtonReceiver) }
        sniffer?.stop()
        adbProbe?.stop()
        releaseWakeLock()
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

    private fun maybeScheduleReconnect(snapshot: ConnectionSnapshot) {
        val previous = lastPhase
        lastPhase = snapshot.phase
        // Wireless runs its own reconnect window; see onWirelessSessionEnded.
        if (!shouldStopOnError(previous, snapshot)) return
        // A cable session's end callback reopens or stops; stopping here left its reopen running unprotected.
        if (session != null) return
        stopSelfCleanly()
    }

    /**
     * Android 14 refuses a microphone-typed start from the background (transport reconnects run there),
     * so fall back to connectedDevice alone rather than failing the session.
     */
    private fun startForegroundWithMic(wireless: Boolean = false) {
        val notification = buildNotification(ConnectionStateHolder.snapshot)
        val micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        // Wi-Fi Direct scans count as location access up to Android 12, so a reconnect mid-drive needs this type.
        val location = if (wireless && needsLocationForWifiDirect() && hasFineLocation()) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        // The microphone type only exists from Android 11; on 10 it's an undeclared type and throws.
        if (micGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or location,
                )
                phoneLog.log("service started with microphone")
                return
            } catch (e: SecurityException) {
                Log.w(TAG, "startForeground with microphone refused -- retrying connectedDevice only", e)
            }
        }
        phoneLog.log("service started without microphone (permission=$micGranted)")
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or location)
    }

    private fun needsLocationForWifiDirect() = Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2

    private fun hasFineLocation() =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    // --- wireless ---

    /** LAN mode: find the car on the current Wi-Fi network, not over Wi-Fi Direct. */
    private fun beginLan() {
        // A tap while a search/connect/reconnect is already running: tear down
        // the in-flight attempt first so a single tap stops the search, then
        // start a fresh scan. Previously this was ignored entirely, which made
        // the user tap twice to stop searching.
        val w = ConnectionStateHolder.snapshot.wireless
        if (w == WirelessPhase.SEARCHING || w == WirelessPhase.CONNECTING || w == WirelessPhase.RECONNECTING) {
            wirelessLog.log("beginLan: stopping in-flight $w before restarting scan")
            stopping = true
            ConnectionMetrics.recordAttemptEnded(this)
            closeWireless(disconnect = true)
            wirelessReconnectAttempts = 0
        }
        beginWireless(RememberedCar("CarbitLink", ""), lan = true)
    }

    private fun beginWireless(target: RememberedCar?, lan: Boolean = false) {
        // startForegroundService needs startForeground even when there turns out to be nothing to do.
        startForegroundWithMic(wireless = true)
        if (ConnectionStateHolder.snapshot.link == CarLink.CABLE || (!lan && target == null)) {
            val why = if (ConnectionStateHolder.snapshot.link == CarLink.CABLE) {
                "cable session active"
            } else {
                "no car"
            }
            wirelessLog.log("start wireless ignored: $why")
            standbyTriggeredAttempt = false
            if (session == null) stopSelfCleanly()
            return
        }
        val targetCar = target ?: RememberedCar("CarbitLink", "")
        wirelessLog.log(
            "start wireless${if (lan) " (LAN)" else ""}: " +
                "looking for '${targetCar.name}' ${targetCar.address}",
        )
        stopping = false
        acquireWakeLock()
        closeWireless(disconnect = false)
        wirelessReconnectAttempts = 0
        lanMode = lan
        wirelessTarget = targetCar
        wirelessStreamed = false
        ConnectionStateHolder.update {
            it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING, suggestion = null,
                phase = ConnectionPhase.DISCONNECTED, target = targetCar)
        }
        ConnectionMetrics.recordAttemptStarted(
            this,
            if (lan) lanTransportKind() else TransportKind.WIFI,
            viaStandby = standbyTriggeredAttempt,
        )
        startWirelessSession()
        if (lan) {
            lanLink = LanLink(this, wirelessLog, lanListener).also { it.scan() }
        } else {
            wirelessLink = WirelessLink(this, wirelessLog, wirelessListener).also { it.scan() }
        }
        // scan() can fail synchronously (e.g. Wi-Fi off -> endWireless already
        // ran): only arm the search deadline when still searching, never on
        // top of a connect timeout a synchronous find already armed.
        if (ConnectionStateHolder.snapshot.wireless == WirelessPhase.SEARCHING) {
            armWirelessTimeout(SEARCH_TIMEOUT_MS) { endWireless(WirelessPhase.NOT_FOUND) }
        }
    }

    /** Hotspot vs shared Wi-Fi for metrics, from the same detector the transport uses. */
    private fun lanTransportKind(): TransportKind =
        if (LanNetworkModeDetector.detect(this) == LanNetworkMode.HOTSPOT) {
            TransportKind.HOTSPOT
        } else {
            TransportKind.WIFI
        }

    private fun startWirelessSession() {
        session?.stop()
        session = null
        lateinit var s: CarSession
        s = CarSession(this, null, keepAndroidAuto = true) { reason ->
            handler.post { if (session === s) onWirelessSessionEnded(reason) }
        }
        session = s
        s.startWireless(allowLan = lanMode)
    }

    private val wirelessListener = object : WirelessLink.Listener {
        override fun onPeers(peers: List<NearbyDevice>) {
            val target = wirelessTarget ?: return
            if (connectingTo != null || carHost != null) return
            when (val match = findCar(peers, target)) {
                is CarMatch.Found -> {
                    connectingTo = match.device.address
                    val found = target.copy(name = match.device.name)
                    wirelessTarget = found
                    ConnectionStateHolder.update {
                        it.copy(wireless = WirelessPhase.CONNECTING, suggestion = null, target = found)
                    }
                    wirelessLink?.connect(match.device.address)
                    armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
                }
                is CarMatch.SameName -> ConnectionStateHolder.update { it.copy(suggestion = match.device) }
                CarMatch.None -> {}
            }
        }

        override fun onCarReachable(host: String, local: InetAddress?) = onCarFound(host, local, CarHello.PORT)

        override fun onGroupLost() {
            carHost = null
            connectingTo = null
            if (stopping || wirelessTarget == null) return
            if (!wirelessStreamed) {
                wirelessLink?.scan()
                return
            }
            if (needsLocationForWifiDirect() && !hasFineLocation()) {
                notifyOpenToReconnect()
                endWireless(WirelessPhase.IDLE)
                return
            }
            wirelessLog.log("wireless group lost; end session, user can tap Connect again")
            notifyRetryConnect(getString(R.string.notif_retry_failed))
            endWireless(WirelessPhase.IDLE)
        }

        override fun onWifiOff() = endWireless(WirelessPhase.WIFI_OFF)
    }

    /** LAN variant of the same listener: no P2P group, just a car found on the shared network. */
    private val lanListener = object : LanLink.Listener {
        override fun onCarReachable(host: String, local: InetAddress?, port: Int) = onCarFound(host, local, port)
        override fun onWifiOff() = endWireless(WirelessPhase.WIFI_OFF)
    }

    /** A car address is now known; say hello and wait for it to connect back to the mirror ports. */
    private fun onCarFound(host: String, local: InetAddress?, port: Int, legacyFallback: Boolean = true) {
        carHost = host to local
        carPort = port
        if (ConnectionStateHolder.snapshot.wireless == WirelessPhase.SEARCHING) {
            ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.CONNECTING) }
            armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
        }
        // On a shared network the car advertises its own discovery port over
        // mDNS (seen as 10931 in the wild), which may replace the fixed hello
        // port. Fresh discoveries keep the legacy 10930 fallback; the tier-1
        // cached-IP path passes legacyFallback=false (see there).
        sendHello(host, local, helloPorts(port, legacyFallback))
    }

    /** Our own name first; CarbitLink's only if the car hasn't connected back within 3 s. */
    private fun sendHello(
        host: String,
        local: InetAddress?,
        ports: List<Int> = listOf(CarHello.PORT),
    ) {
        Thread({
            val before = SocketTransport.accepted
            for (port in ports) {
                for (
                    (label, pkg) in listOf(
                        "own" to CarHello.APP_PACKAGE,
                        "carbitlink" to CarHello.CARBITLINK_PACKAGE,
                    )
                ) {
                    val answered = CarHello.send(host, local, pkg, port) { e ->
                        wirelessLog.log("hello to $host:$port failed: ${e.message}")
                    }
                    val until = android.os.SystemClock.elapsedRealtime() + HELLO_WAIT_MS
                    while (
                        SocketTransport.accepted == before &&
                        android.os.SystemClock.elapsedRealtime() < until
                    ) Thread.sleep(100)
                    if (SocketTransport.accepted > before) {
                        wirelessLog.log("hello answered: $label on $port (reply=$answered)")
                        return@Thread
                    }
                    wirelessLog.log("hello as $label on $port: no connect-back (reply=$answered)")
                }
            }
            // NOTE: an outbound fallback was tried here, but the head unit only
            // accepts the first session and drops outbound streams after ~3 s.
            // That produced a false "connected / AA on screen" state, so we do
            // NOT open outbound streams: only a real connect-back counts.
            handler.post {
                if (carHost?.first != host) return@post
                onAttemptFailed()
            }
        }, "car-hello").start()
    }

    /** Connect or hello timed out — give up and let the user tap Connect again. */
    private fun onAttemptFailed() {
        wirelessLog.log("attempt failed")
        // Tiered reconnect: cached IP missed -> fall back to a full LAN scan.
        if (tieredCachedAttempt) {
            tieredCachedAttempt = false
            ConnectionMetrics.recordRetryAttempt(this)
            wirelessLog.log("tier2: full LAN scan")
            if (lanMode) {
                lanLink?.close()
                lanLink = LanLink(this, wirelessLog, lanListener).also { it.scan() }
            } else {
                wirelessLink?.scan()
            }
            armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
            return
        }
        endWireless(phaseAfterFailedAttempt())
    }

    private fun onWirelessStreaming() {
        val target = wirelessTarget ?: return
        cancelWirelessTimeout()
        cancelWirelessReconnect()
        wirelessReconnectAttempts = 0
        wirelessStreamed = true
        // Metrics + the standby network signature ride the same pending
        // attempt the search started with; recordStreaming consumes it once.
        ConnectionMetrics.recordStreaming(this)
        standbyTriggeredAttempt = false
        if (lanMode) {
            val signature = LanNetworkModeDetector.signature(this)
            if (!signature.endsWith("|")) {
                AppSettings.setLastSuccessNetworkSignature(this, signature)
            }
            // A success refills the standby attempt budget for this network.
            AppSettings.setStandbyFailures(this, 0)
        }
        // A LAN address is only valid for the current network; remembering it
        // would make the next drive scan Wi-Fi Direct for a stale IP.
        if (!lanMode) AppSettings.setWirelessCar(this, target)
        ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.IDLE, suggestion = null) }
        wirelessLog.log("streaming to '${target.name}' -- ${if (lanMode) "LAN" else "remembered"}")
    }

    /**
     * A wireless transport died. If it was a sudden transport error (Connection reset etc.)
     * and we were already streaming, auto-reconnect a few times before giving up — this
     * matches tester feedback that the link drops tiba-tiba and needs a restart.
     */
    private fun onWirelessSessionEnded(reason: String) {
        session = null
        if (stopping || (wirelessLink == null && lanLink == null)) return
        wirelessLog.log("wireless session ended: $reason")

        if (!wirelessStreamed) {
            ConnectionMetrics.recordRetryAttempt(this)
            startWirelessSession()
            if (lanMode) {
                lanLink?.close()
                lanLink = LanLink(this, wirelessLog, lanListener).also { it.scan() }
            } else {
                wirelessLink?.scan()
            }
            return
        }

        // Sudden drop while streaming: try auto-reconnect a few times — but only if
        // Wi-Fi or the phone hotspot is still up. If the hotspot itself went down,
        // scanning LAN will never find the car, so skip straight to FAILED and let
        // the user turn the hotspot back on via the reconnect dialog.
        if (isTransportIoFailure(reason) && wirelessReconnectAttempts < MAX_WIRELESS_RECONNECT_ATTEMPTS &&
            AppSettings.isLanReady(this)) {
            wirelessReconnectAttempts++
            wirelessLog.log(
                "wireless auto-reconnect attempt $wirelessReconnectAttempts/" +
                    "$MAX_WIRELESS_RECONNECT_ATTEMPTS after: $reason",
            )
            scheduleWirelessReconnect()
            return
        }

        wirelessReconnectAttempts = 0
        endWireless(WirelessPhase.FAILED)
    }

    private fun scheduleWirelessReconnect() {
        cancelWirelessReconnect()
        val r = Runnable {
            wirelessReconnectRunnable = null
            // Post-success reconnects are not new tap-to-connected journeys:
            // metrics intentionally does not count them as attempts.
            // Save the attempt count because closeWireless resets it; we want to
            // keep tracking how many reconnect attempts we've made across this
            // whole reconnect window.
            val attempts = wirelessReconnectAttempts
            // Capture the cached car IP BEFORE closeWireless: it clears
            // SocketTransport.lastCarAddress, so reading it afterwards (the old
            // order) always missed tier-1 and fell back to a full scan.
            val cachedCarIp = if (lanMode) SocketTransport.lastCarAddress else null
            // The car's last advertised hello port, for the tier-1 fast path below.
            val cachedCarPort = carPort
            // Same for the target: closeWireless nulls it, but onWirelessStreaming
            // needs it when the reconnected car streams -- without restoring it
            // that callback returns early and the connect timeout kills the
            // recovered stream 30s later.
            val target = wirelessTarget
            // Fully tear down the old transport — including an explicit
            // disconnect() so the head unit releases its mirror ports / mDNS
            // announcement. Without this disconnect phase, a fresh connect-back
            // handshake fails because the head unit still thinks the old session
            // is alive. This is the same teardown the user triggers manually by
            // tapping the status ring to disconnect.
            closeWireless(disconnect = true)
            wirelessReconnectAttempts = attempts
            wirelessTarget = target
            wirelessStreamed = false
            ConnectionStateHolder.update {
                it.copy(wireless = WirelessPhase.SEARCHING, phase = ConnectionPhase.DISCONNECTED)
            }
            startWirelessSession()
            if (lanMode) {
                // Tiered reconnect: try the last known car IP first (fast path),
                // fall back to a full LAN scan only if that misses.
                val cached = cachedCarIp
                if (cached != null) {
                    wirelessLog.log("tier1: trying cached car IP $cached")
                    tieredCachedAttempt = true
                    // One fast guess only: the car's last advertised port. The HU
                    // port varies per boot (both 10930 and 10931 seen answering in
                    // real logs), so also guessing legacy 10930 here would burn
                    // ~10-30s in CarHello connect retries when the guess is wrong
                    // -- measured on device 2026-12-11, tier-1 to 10930 took
                    // 16-30s and the 30s timeout fired first. If this port is
                    // stale, tier2's mDNS scan finds the current port in ~1s.
                    onCarFound(cached, null, cachedCarPort, legacyFallback = false)
                } else {
                    lanLink = LanLink(this, wirelessLog, lanListener).also { it.scan() }
                }
            } else {
                wirelessLink = WirelessLink(this, wirelessLog, wirelessListener).also { it.scan() }
            }
            armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
        }
        wirelessReconnectRunnable = r
        // Show RECONNECTING for the whole backoff window (ring spins, notification
        // says reconnecting); the runnable switches to SEARCHING once the scan
        // actually starts. WirelessPhase.RECONNECTING was previously never set.
        ConnectionStateHolder.update {
            it.copy(wireless = WirelessPhase.RECONNECTING, phase = ConnectionPhase.DISCONNECTED)
        }
        // Back off a bit longer each attempt so the head unit has time to release
        // the old ports and be ready to accept a new connect-back.
        val delayMs = wirelessReconnectDelayMs(wirelessReconnectAttempts)
        handler.postDelayed(r, delayMs)
    }

    private fun cancelWirelessReconnect() {
        wirelessReconnectRunnable?.let { handler.removeCallbacks(it) }
        wirelessReconnectRunnable = null
    }

    private fun endWireless(phase: WirelessPhase) {
        cancelWirelessReconnect()
        wirelessLog.log("wireless ended: $phase")
        ConnectionStateHolder.update { it.copy(wireless = phase) }
        // Terminal failure: close the metrics attempt and leave a retry
        // notification behind (the service itself stops via stopSelfCleanly).
        // WIFI_OFF keeps Home's own guidance; IDLE already notified or stopped by the user.
        ConnectionMetrics.recordAttemptEnded(this)
        standbyTriggeredAttempt = false
        when (phase) {
            WirelessPhase.NOT_FOUND -> notifyRetryConnect(getString(R.string.notif_retry_not_found))
            WirelessPhase.FAILED -> notifyRetryConnect(getString(R.string.notif_retry_failed))
            else -> Unit
        }
        if (standbyMode && phase in STANDBY_SURVIVAL_PHASES) {
            // A failed standby-triggered search must not kill standby itself:
            // tear the attempt down but stay armed for the next network event.
            wirelessLog.log("standby survives failed attempt; staying armed")
            session?.stop()
            session = null
            closeWireless(disconnect = true)
            ConnectionStateHolder.update { it.copy(link = CarLink.NONE, wireless = WirelessPhase.IDLE) }
            stopping = false
            releaseWakeLock()
            updateNotification(ConnectionStateHolder.snapshot)
            return
        }
        stopping = true
        stopSelfCleanly()
    }

    private fun closeWireless(disconnect: Boolean) {
        cancelWirelessReconnect()
        cancelWirelessTimeout()
        wirelessLink?.let {
            if (disconnect) it.disconnect()
            it.close()
        }
        wirelessLink = null
        lanLink?.close()
        lanLink = null
        wirelessTarget = null
        connectingTo = null
        carHost = null
        wirelessStreamed = false
        wirelessReconnectAttempts = 0
        tieredCachedAttempt = false
        SocketTransport.accepted = 0
        SocketTransport.lastCarAddress = null
    }

    private fun armWirelessTimeout(ms: Long, onTimeout: () -> Unit) {
        cancelWirelessTimeout()
        val r = Runnable { wirelessTimeout = null; onTimeout() }
        wirelessTimeout = r
        handler.postDelayed(r, ms)
    }

    private fun cancelWirelessTimeout() {
        wirelessTimeout?.let { handler.removeCallbacks(it) }
        wirelessTimeout = null
    }

    private fun notifyOpenToReconnect() {
        val name = wirelessTarget?.name ?: return
        notifyRetryConnect(getString(R.string.wireless_open_to_reconnect, name))
    }

    /**
     * The one retry notification: posted only after a failure/disconnect or
     * a standby blocker, never persistently. Its action deep-links into the
     * app with `COMMAND_CONNECT`; Home validates prerequisites (and walks
     * the guided flow) before anything is started.
     */
    private fun notifyRetryConnect(text: String) {
        val open = retryConnectPendingIntent(this)
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(getString(R.string.app_name))
            .setSubText(getString(R.string.made_by))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_connect_again), open)
            .setAutoCancel(true)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(OPEN_TO_RECONNECT_ID, n) }
    }

    /** Transport-level read/write failure, as opposed to a clean close or a real unplug. */
    private fun isTransportIoFailure(reason: String): Boolean =
        reason.contains("read failed", ignoreCase = true) || reason.contains("write failed", ignoreCase = true) ||
            reason.startsWith("watchdog")

    private fun scheduleTransportReconnect() {
        val accessory = pendingAccessory ?: return
        val qd = accessory.manufacturer == QdTransport.MANUFACTURER
        // QDLink keeps trying while plugged in; an unplug still stops the service through detachReceiver.
        if (!qd && transportReconnectAttempts >= MAX_TRANSPORT_RECONNECT_ATTEMPTS) {
            Log.w(TAG, "scheduleTransportReconnect: giving up after $transportReconnectAttempts attempts")
            stopSelfCleanly()
            return
        }
        transportReconnectAttempts++
        val delayMs = if (qd) QD_RECONNECT_DELAYS_MS[minOf(transportReconnectAttempts, QD_RECONNECT_DELAYS_MS.size) - 1]
            else TRANSPORT_RECONNECT_BASE_DELAY_MS * (1L shl (transportReconnectAttempts - 1))
        Log.i(TAG, "scheduleTransportReconnect: attempt $transportReconnectAttempts in ${delayMs}ms")
        val runnable = Runnable {
            transportReconnectRunnable = null
            if (!stopping) {
                ConnectionMetrics.recordRetryAttempt(this)
                beginSession(accessory)
            }
        }
        transportReconnectRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private var cleaningUp = false

    private fun stopSelfCleanly() {
        // A session stopped in here reports ERROR, which reaches maybeScheduleReconnect and calls back in.
        if (cleaningUp) return
        cleaningUp = true
        try {
            cleanUp()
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
        startForegroundWithMic(wireless = true)
        registerStandbyCallback()
        maybeTriggerStandbyConnect()
        // No snapshot change may follow (trigger waits), so sync the tile explicitly.
        lastTileVisualKey = null
        requestQsTileSync(ConnectionStateHolder.snapshot)
    }

    private fun disableStandby() {
        standbyMode = false
        AppSettings.setStandbyEnabled(this, false)
        // Explicitly leaving standby resets the per-network attempt budget:
        // re-arming is a fresh user decision.
        AppSettings.setStandbyFailures(this, 0)
        unregisterStandbyCallback()
        lastTileVisualKey = null
        requestQsTileSync(ConnectionStateHolder.snapshot)
    }

    private fun registerStandbyCallback() = standbyWatcher.register()

    private fun unregisterStandbyCallback() = standbyWatcher.unregister()

    private fun maybeTriggerStandbyConnect() {
        if (standbyMode) standbyWatcher.maybeTrigger()
    }

    private fun cleanUp() {
        unregisterStandbyCallback()
        standbyMode = false
        AppSettings.setStandbyEnabled(this, false)
        // The service is gone: any pending metrics attempt is over.
        ConnectionMetrics.recordAttemptEnded(this)
        standbyTriggeredAttempt = false
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        // Wireless sessions leave Android Auto running for a handover; the service ending is the last owner.
        dev.caraalink.aa.AaSessionProbe.active?.stop()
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
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "caraalink:usb-link").apply {
            setReferenceCounted(false)
            acquire(/* no timeout — released explicitly on stop/destroy */)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.fgs_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification(snapshot: ConnectionSnapshot) {
        maybeScheduleReconnect(snapshot)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    private fun buildNotification(snapshot: ConnectionSnapshot): Notification {
        val openAppIntent = openAppPendingIntent(this)
        val stopIntent = stopServicePendingIntent(this)

        // Drivers see this on every drive, so plain words; the raw error stays in the logs.
        val carName = wirelessTarget?.name ?: snapshot.carName ?: ""
        val statusText = when {
            standbyMode && snapshot.link == CarLink.NONE -> getString(R.string.fgs_standby)
            snapshot.link == CarLink.WIRELESS && snapshot.wireless == WirelessPhase.RECONNECTING ->
                getString(R.string.fgs_reconnecting_wireless, carName)
            snapshot.link == CarLink.WIRELESS && snapshot.phase == ConnectionPhase.STREAMING ->
                getString(R.string.fgs_connected_wireless, carName)
            else -> cableStatus(snapshot)
        }

        val isStreaming = snapshot.phase.isCarConnected()
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(getString(R.string.app_name))
            .setSubText(getString(R.string.made_by))
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
        if (isStreaming) {
            // Connected: only Stop makes sense.
            builder.addAction(0, getString(R.string.fgs_stop), stopIntent)
        } else {
            // Not connected: Connect (open app to resume the flow) plus Stop.
            builder.addAction(0, getString(R.string.fgs_connect), openAppIntent)
            builder.addAction(1, getString(R.string.fgs_stop), stopIntent)
        }
        return builder.build()
    }

    private fun cableStatus(snapshot: ConnectionSnapshot): String = when (snapshot.phase) {
        ConnectionPhase.STREAMING -> getString(R.string.fgs_connected)
        ConnectionPhase.ERROR -> getString(R.string.fgs_problem)
        ConnectionPhase.SNIFFING -> "Diagnostic sniffer running (${snapshot.bytesRead} bytes)"
        else -> getString(R.string.fgs_connecting)
    }

    companion object {
        private const val TAG = "UsbLinkForegroundService"
        private const val CHANNEL_ID = "usb_link"
        private const val NOTIFICATION_ID = 1
        private const val MAX_TRANSPORT_RECONNECT_ATTEMPTS = 4
        private const val TRANSPORT_RECONNECT_BASE_DELAY_MS = 2_000L
        private const val MAX_WIRELESS_RECONNECT_ATTEMPTS = 3
        private const val WIRELESS_RECONNECT_DELAY_MS = 5_000L
        /**
         * QDLink ignores a cable session within 6 s of the last one (Shams-eldin's Emgrand Auto,
         * from QDLink's code).
         */
        private val QD_RECONNECT_DELAYS_MS = longArrayOf(6_000, 6_000, 10_000, 30_000, 60_000)
        private const val OPEN_TO_RECONNECT_ID = 4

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
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val HELLO_WAIT_MS = 3_000L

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
         * XL7 head units close their mirror ports after a drop and never reopen them,
         * so a failed attempt always gives up instead of retrying with backoff.
         */
        internal fun phaseAfterFailedAttempt(): WirelessPhase = WirelessPhase.FAILED

        /** Backoff before wireless reconnect attempt [attempt] (1-based): 5s, 10s, 15s. */
        internal fun wirelessReconnectDelayMs(attempt: Int): Long =
            WIRELESS_RECONNECT_DELAY_MS * attempt.coerceAtLeast(1)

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

        /** Terminal phases a standby-armed service survives (stays armed for the next trigger). */
        internal val STANDBY_SURVIVAL_PHASES = setOf(
            WirelessPhase.NOT_FOUND,
            WirelessPhase.FAILED,
            WirelessPhase.WIFI_OFF,
        )
        private const val STANDBY_COOLDOWN_MS = 30_000L
        const val EXTRA_CAR_ADDRESS = "car_address"
        const val EXTRA_CAR_NAME = "car_name"
    }
}

/** What a standby evaluation decided. */
internal enum class StandbyDecision { TRIGGER, WAIT, SERVER_DEAD }

/**
 * Pure standby gate: trigger a search only when idle, off cooldown, the AA
 * server and Bluetooth are ready, a LAN exists, and the current network
 * matches the last successful one. A ready network with a dead server is
 * reported separately so the service can post its retry reminder instead
 * of silently searching (or silently doing nothing).
 */
/** Everything [standbyDecision] needs to know about this evaluation round. */
internal data class StandbyInputs(
    val linkNone: Boolean,
    val wirelessIdle: Boolean,
    val cooldownElapsed: Boolean,
    val serverRunning: Boolean,
    val bluetoothEnabled: Boolean,
    val lanReady: Boolean,
    val gatewayMatches: Boolean,
    val withinAttemptBudget: Boolean,
)

internal fun standbyDecision(inputs: StandbyInputs): StandbyDecision = when {
    !inputs.linkNone || !inputs.wirelessIdle -> StandbyDecision.WAIT
    !inputs.lanReady -> StandbyDecision.WAIT
    // The server-dead reminder promises standby will connect once the server
    // is started, so it is gated on the same network/Bluetooth readiness and
    // attempt budget as the trigger itself. The connect cooldown below is
    // separate: reminder repeats are throttled by their own persisted timestamp.
    !inputs.gatewayMatches || !inputs.bluetoothEnabled -> StandbyDecision.WAIT
    !inputs.withinAttemptBudget -> StandbyDecision.WAIT
    !inputs.serverRunning -> StandbyDecision.SERVER_DEAD
    !inputs.cooldownElapsed -> StandbyDecision.WAIT
    else -> StandbyDecision.TRIGGER
}

/**
 * Watches for the Wi-Fi network returning while standby is on, and starts
 * one LAN search ([onTrigger]) when the prerequisites line up. Kept out of
 * the service class so the standby logic stays in one small place. The
 * cooldown is persisted in preferences so a service restart cannot burst
 * searches; [onServerDead] fires (throttled) when the network is right but
 * the Android Auto server is not running.
 */
private class StandbyWatcher(
    private val context: Context,
    private val handler: Handler,
    private val onTrigger: () -> Unit,
    private val onServerDead: () -> Unit,
) {
    private var callback: ConnectivityManager.NetworkCallback? = null

    /**
     * Periodic re-evaluation while armed: `onAvailable` only fires on
     * network changes, so server/Bluetooth becoming ready later (with the
     * network already up) would otherwise never be noticed.
     */
    private val recheckRunnable = object : Runnable {
        override fun run() {
            if (callback == null) return
            maybeTrigger()
            handler.postDelayed(this, RECHECK_MS)
        }
    }

    /** Hotspot AP state changes do not reliably deliver a Wi-Fi `onAvailable`. */
    private val apStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handler.post { maybeTrigger() }
        }
    }

    /** Bluetooth becoming ready likewise has no network callback. */
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (state == BluetoothAdapter.STATE_ON) {
                handler.post { maybeTrigger() }
            }
        }
    }

    fun register() {
        if (callback != null) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                handler.post { maybeTrigger() }
            }
        }
        callback = networkCallback
        val request = android.net.NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching { cm.registerNetworkCallback(request, networkCallback) }
        registerCompat(apStateReceiver, IntentFilter(WIFI_AP_STATE_CHANGED))
        registerCompat(
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
        )
        handler.postDelayed(recheckRunnable, RECHECK_MS)
    }

    fun unregister() {
        val networkCallback = callback ?: return
        callback = null
        handler.removeCallbacks(recheckRunnable)
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback)
        }
        runCatching { context.unregisterReceiver(apStateReceiver) }
        runCatching { context.unregisterReceiver(bluetoothStateReceiver) }
    }

    private fun registerCompat(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }

    fun maybeTrigger() {
        // A stale watcher (queued post after unregister, abnormal destroy)
        // must never start a search once standby is off or unregistered.
        if (callback == null || !AppSettings.standbyEnabled(context)) return
        val snap = ConnectionStateHolder.snapshot
        val now = System.currentTimeMillis()
        val mode = dev.caraalink.wireless.LanNetworkModeDetector.detect(context)
        val currentSignature =
            dev.caraalink.wireless.LanNetworkModeDetector.signature(context)
        val lastSignature = AppSettings.lastSuccessNetworkSignature(context)
        val gatewayMatches = lastSignature.isEmpty() || currentSignature == lastSignature
        // Attempt budget for the most recent network signature: failures
        // count only against the signature they happened on, so switching
        // networks (or a success, which resets the counter) restores the
        // budget. This bounds the recheck loop instead of searching every
        // ~2 minutes forever.
        val failuresOnCurrentNetwork =
            if (AppSettings.standbyFailureSignature(context) == currentSignature) {
                AppSettings.standbyFailures(context)
            } else {
                0
            }
        val withinAttemptBudget = failuresOnCurrentNetwork < MAX_STANDBY_ATTEMPTS_PER_NETWORK
        val decision = standbyDecision(
            StandbyInputs(
                linkNone = snap.link == CarLink.NONE,
                wirelessIdle = snap.wireless == WirelessPhase.IDLE,
                cooldownElapsed = now - AppSettings.standbyLastAttemptMs(context) >= STANDBY_COOLDOWN_MS,
                serverRunning = dev.caraalink.aa.AndroidAutoServer.isRunning(),
                bluetoothEnabled = AppSettings.isBluetoothEnabled(context),
                lanReady = mode != dev.caraalink.wireless.LanNetworkMode.NONE,
                gatewayMatches = gatewayMatches,
                withinAttemptBudget = withinAttemptBudget,
            ),
        )
        when (decision) {
            StandbyDecision.TRIGGER -> {
                AppSettings.setStandbyLastAttemptMs(context, now)
                AppSettings.setStandbyFailures(context, failuresOnCurrentNetwork + 1)
                AppSettings.setStandbyFailureSignature(context, currentSignature)
                onTrigger()
            }
            StandbyDecision.SERVER_DEAD -> {
                val lastNotified = AppSettings.standbyLastServerDeadNotifMs(context)
                if (now - lastNotified >= SERVER_DEAD_NOTIF_COOLDOWN_MS) {
                    AppSettings.setStandbyLastServerDeadNotifMs(context, now)
                    onServerDead()
                }
            }
            StandbyDecision.WAIT -> Unit
        }
    }

    private companion object {
        const val STANDBY_COOLDOWN_MS = 30_000L
        const val SERVER_DEAD_NOTIF_COOLDOWN_MS = 5 * 60_000L
        const val RECHECK_MS = 30_000L
        const val MAX_STANDBY_ATTEMPTS_PER_NETWORK = 3
        const val WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
    }
}
