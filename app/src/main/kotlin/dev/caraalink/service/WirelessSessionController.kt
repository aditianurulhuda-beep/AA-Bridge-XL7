package dev.caraalink.service

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import dev.aditixl7.R
import dev.caraalink.aa.AaSessionProbe
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.TransportKind
import dev.caraalink.link.CarSession
import dev.caraalink.link.SocketTransport
import dev.caraalink.link.TransportEnd
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.CarAddressCache
import dev.caraalink.wireless.CarHello
import dev.caraalink.wireless.CarMatch
import dev.caraalink.wireless.LanLink
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import dev.caraalink.wireless.NearbyDevice
import dev.caraalink.wireless.NetworkWatcher
import dev.caraalink.wireless.RememberedCar
import dev.caraalink.wireless.WirelessLink
import dev.caraalink.wireless.findCar
import java.net.InetAddress

/**
 * Owns the wireless (Wi-Fi Direct + LAN/hotspot) session lifecycle:
 * discovery, hello handshake, search/connect timeouts, and reconnect
 * windows. Extracted from [UsbLinkForegroundService], which keeps the
 * foreground-service/wakelock/cable lifecycle and reaches this controller
 * through [Host]. Metrics and settings keep being called with [context]
 * (the service) exactly as before.
 */
internal class WirelessSessionController(
    private val context: Context,
    private val handler: Handler,
    private val wirelessLog: DiagnosticLogger,
    private val host: Host,
) {
    /** What the controller needs from the owning foreground service. */
    interface Host {
        /** The service's current CarSession slot (shared with the cable path). */
        var currentSession: CarSession?

        /** Whether the service is stopping (set by beginLan's in-flight teardown). */
        var isStopping: Boolean

        /** Whether standby mode is armed in the service. */
        val isStandbyMode: Boolean

        /** Builds a wireless CarSession wired to its end callback (service-owned construction). */
        fun createSession(onEnded: (String, TransportEnd) -> Unit): CarSession

        fun startForegroundWireless()
        fun acquireWakeLock()
        fun releaseWakeLock()
        fun stopSelfCleanly()
        fun refreshNotification()
        fun notifyRetryConnect(text: String)
        fun needsLocationForWireless(): Boolean
        fun hasWirelessFineLocation(): Boolean
    }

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
    /** Auto-reconnect budget for wireless: retry a few times after a sudden drop, then give up. */
    private val reconnectPolicy = ReconnectPolicy(ReconnectKind.WIRELESS)
    private var wirelessTimeout: Runnable? = null
    private var wirelessReconnectRunnable: Runnable? = null
    /** Last known car address per network, so a DHCP move reconnects instead of re-searching. */
    private val addressCache = CarAddressCache()
    /**
     * Watches the phone's own Wi-Fi address while a LAN session streams. Runs
     * only in that window: mDNS stays stopped in between, so a long drive
     * costs no discovery wake-ups but an address change is still caught.
     */
    private var networkWatcher: NetworkWatcher? = null

    /**
     * Dedicated background thread for the AA probe teardown wait. startWirelessSession()
     * is reached from onStartCommand (main thread), so blocking up to 3s there stalls the
     * UI; the wait runs here instead and posts the fresh session creation back to [handler].
     */
    private val teardownThread = HandlerThread("WirelessAaTeardown").apply { isDaemon = true; start() }
    private val teardownHandler = Handler(teardownThread.looper)
    private var pendingStart: Runnable? = null

    /** True while the in-flight attempt was started by the standby watcher (for metrics). */
    var standbyTriggeredAttempt = false

    /** Remembered car name for the foreground notification, if any. */
    val targetName: String?
        get() = wirelessTarget?.name

    /** LAN mode: find the car on the current Wi-Fi network, not over Wi-Fi Direct. */
    fun beginLan() {
        // A tap while a search/connect/reconnect is already running: tear down
        // the in-flight attempt first so a single tap stops the search, then
        // start a fresh scan. Previously this was ignored entirely, which made
        // the user tap twice to stop searching.
        val w = ConnectionStateHolder.snapshot.wireless
        if (w == WirelessPhase.SEARCHING || w == WirelessPhase.CONNECTING || w == WirelessPhase.RECONNECTING) {
            wirelessLog.log("beginLan: stopping in-flight $w before restarting scan")
            host.isStopping = true
            ConnectionMetrics.recordAttemptEnded(context)
            closeWireless(disconnect = true)
            reconnectPolicy.reset()
        }
        beginWireless(RememberedCar("CarbitLink", ""), lan = true)
    }

    fun beginWireless(target: RememberedCar?, lan: Boolean = false) {
        // startForegroundService needs startForeground even when there turns out to be nothing to do.
        host.startForegroundWireless()
        if (ConnectionStateHolder.snapshot.link == CarLink.CABLE || (!lan && target == null)) {
            val why = if (ConnectionStateHolder.snapshot.link == CarLink.CABLE) {
                "cable session active"
            } else {
                "no car"
            }
            wirelessLog.log("start wireless ignored: $why")
            standbyTriggeredAttempt = false
            if (host.currentSession == null) host.stopSelfCleanly()
            return
        }
        val targetCar = target ?: RememberedCar("CarbitLink", "")
        wirelessLog.log(
            "start wireless${if (lan) " (LAN)" else ""}: " +
                "looking for '${targetCar.name}' ${targetCar.address}",
        )
        host.isStopping = false
        host.acquireWakeLock()
        closeWireless(disconnect = false)
        reconnectPolicy.reset()
        lanMode = lan
        wirelessTarget = targetCar
        wirelessStreamed = false
        ConnectionStateHolder.update {
            it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING, suggestion = null,
                phase = ConnectionPhase.DISCONNECTED, target = targetCar)
        }
        ConnectionMetrics.recordAttemptStarted(
            context,
            if (lan) lanTransportKind() else TransportKind.WIFI,
            viaStandby = standbyTriggeredAttempt,
        )
        startWirelessSession {
            if (lan) {
                restartLanScan()
            } else {
                restartWirelessScan()
            }
            // scan() can fail synchronously (e.g. Wi-Fi off -> endWireless already
            // ran): only arm the search deadline when still searching, never on
            // top of a connect timeout a synchronous find already armed.
            if (ConnectionStateHolder.snapshot.wireless == WirelessPhase.SEARCHING) {
                armWirelessTimeout(UsbLinkForegroundService.SEARCH_TIMEOUT_MS) { endWireless(WirelessPhase.NOT_FOUND) }
            }
        }
    }

    /** Hotspot vs shared Wi-Fi for metrics, from the same detector the transport uses. */
    private fun lanTransportKind(): TransportKind =
        if (LanNetworkModeDetector.detect(context) == LanNetworkMode.HOTSPOT) {
            TransportKind.HOTSPOT
        } else {
            TransportKind.WIFI
        }

    private fun startWirelessSession(onReady: () -> Unit) {
        host.currentSession?.stop()
        host.currentSession = null
        // Cancel a still-pending start so rapid connect taps don't create two sessions.
        pendingStart?.let { teardownHandler.removeCallbacks(it) }
        // Fresh AA handshake for wireless: stop the previous AA probe and await teardown
        // before the new CarSession connects, so a stale socket on port 5277 can't leave
        // the head unit thinking the old session is alive ("Already connected"/STUCK STARTING).
        // The wait runs on a background thread: startWirelessSession() is reached from
        // onStartCommand on the main thread, where a 3s join would stall the UI.
        // USB handoff reuse (keepAndroidAuto) is unchanged -- wireless always starts fresh.
        val start = Runnable {
            val stopped = AaSessionProbe.stopActiveAndAwait(AA_PROBE_TEARDOWN_TIMEOUT_MS)
            wirelessLog.log("AA probe teardown ${if (stopped) "confirmed" else "timed out"} before fresh handshake")
            pendingStart = null
            // Session creation touches CarSession's main-thread Handler, so post it back.
            handler.post {
                if (host.isStopping) return@post
                if (!stopped) {
                    // A timed-out teardown would connect over a stale socket and reproduce
                    // the stuck-at-STARTING state. Fail fast with a clear error instead.
                    wirelessLog.log("AA probe teardown timed out -- aborting wireless handshake")
                    ConnectionStateHolder.update {
                        it.copy(
                            phase = ConnectionPhase.ERROR,
                            lastError = "Android Auto session did not shut down in time",
                        )
                    }
                    host.notifyRetryConnect(context.getString(R.string.notif_retry_failed))
                    endWireless(WirelessPhase.FAILED)
                    return@post
                }
                val s = host.createSession { reason, end -> onWirelessSessionEnded(reason, end) }
                host.currentSession = s
                s.startWireless(allowLan = lanMode)
                // Scan/hello must only go out once the mirror ports are listening.
                onReady()
            }
        }
        pendingStart = start
        teardownHandler.post(start)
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
            if (!host.isStopping && wirelessTarget != null) {
                if (!wirelessStreamed) {
                    wirelessLink?.scan()
                } else if (host.needsLocationForWireless() && !host.hasWirelessFineLocation()) {
                    notifyOpenToReconnect()
                    endWireless(WirelessPhase.IDLE)
                } else {
                    wirelessLog.log("wireless group lost; end session, user can tap Connect again")
                    host.notifyRetryConnect(context.getString(R.string.notif_retry_failed))
                    endWireless(WirelessPhase.IDLE)
                }
            }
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
        sendHello(host, local, UsbLinkForegroundService.helloPorts(port, legacyFallback))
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
                    val until = SystemClock.elapsedRealtime() + HELLO_WAIT_MS
                    while (
                        SocketTransport.accepted == before &&
                        SystemClock.elapsedRealtime() < until
                    ) Thread.sleep(HELLO_POLL_MS)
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
            ConnectionMetrics.recordRetryAttempt(context)
            wirelessLog.log("tier2: full LAN scan")
            if (lanMode) {
                restartLanScan()
            } else {
                wirelessLink?.scan()
            }
            armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
            return
        }
        endWireless(WirelessPhase.FAILED)
    }

    fun onWirelessStreaming() {
        val target = wirelessTarget ?: return
        cancelWirelessTimeout()
        cancelWirelessReconnect()
        reconnectPolicy.reset()
        wirelessStreamed = true
        // Metrics + the standby network signature ride the same pending
        // attempt the search started with; recordStreaming consumes it once.
        ConnectionMetrics.recordStreaming(context)
        standbyTriggeredAttempt = false
        if (lanMode) {
            val signature = LanNetworkModeDetector.signature(context)
            if (!signature.endsWith("|")) {
                AppSettings.setLastSuccessNetworkSignature(context, signature)
            }
            // A success refills the standby attempt budget for this network.
            AppSettings.setStandbyFailures(context, 0)
        }
        // A LAN address is only valid for the current network; remembering it
        // would make the next drive scan Wi-Fi Direct for a stale IP.
        if (!lanMode) AppSettings.setWirelessCar(context, target)
        if (lanMode) {
            // Cache the address that actually worked, scoped to this network,
            // and watch for it changing while we stream.
            carHost?.first?.let { addressCache.remember(it, carPort, currentLanSignature()) }
            startNetworkWatcher()
        }
        ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.IDLE, suggestion = null) }
        wirelessLog.log("streaming to '${target.name}' -- ${if (lanMode) "LAN" else "remembered"}")
    }

    /**
     * A wireless transport died. If it was a sudden transport error (Connection reset etc.)
     * and we were already streaming, auto-reconnect a few times before giving up — this
     * matches tester feedback that the link drops tiba-tiba and needs a restart.
     */
    private fun onWirelessSessionEnded(reason: String, end: TransportEnd) {
        host.currentSession = null
        if (!host.isStopping && (wirelessLink != null || lanLink != null)) {
            wirelessLog.log("wireless session ended: $reason")

            if (!wirelessStreamed) {
                ConnectionMetrics.recordRetryAttempt(context)
                startWirelessSession {
                    if (lanMode) {
                        restartLanScan()
                    } else {
                        wirelessLink?.scan()
                    }
                }
            } else {
                // Sudden drop while streaming: try auto-reconnect a few times — but only if
                // Wi-Fi or the phone hotspot is still up. If the hotspot itself went down,
                // scanning LAN will never find the car, so skip straight to FAILED and let
                // the user turn the hotspot back on via the reconnect dialog.
                val attempt = if (end.isIoFailure && AppSettings.isLanReady(context)) {
                    reconnectPolicy.nextAttempt()
                } else {
                    null
                }
                if (attempt != null) {
                    wirelessLog.log(
                        "wireless auto-reconnect attempt $attempt/" +
                            "${reconnectPolicy.maxAttempts() ?: "unlimited"} after: $reason",
                    )
                    scheduleWirelessReconnect()
                } else {
                    reconnectPolicy.reset()
                    endWireless(WirelessPhase.FAILED)
                }
            }
        }
    }

    private fun scheduleWirelessReconnect() {
        cancelWirelessReconnect()
        val r = Runnable {
            wirelessReconnectRunnable = null
            // Post-success reconnects are not new tap-to-connected journeys:
            // metrics intentionally does not count them as attempts.
            // closeWireless deliberately does not reset the budget: this runnable
            // is part of the same reconnect window, and the attempt was already
            // consumed before the backoff started.
            // Capture the cached car IP BEFORE closeWireless: it clears
            // SocketTransport.lastCarAddress, so reading it afterwards (the old
            // order) always missed tier-1 and fell back to a full scan.
            // The cache is preferred: it is scoped to this network, so an
            // address from a different network never gets tried here.
            val signature = currentLanSignature()
            val remembered = if (lanMode) addressCache.recall(signature) else null
            val cachedCarIp = remembered?.host ?: if (lanMode) SocketTransport.lastCarAddress else null
            // The car's last advertised hello port, for the tier-1 fast path below.
            val cachedCarPort = remembered?.port ?: carPort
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
            wirelessTarget = target
            wirelessStreamed = false
            ConnectionStateHolder.update {
                it.copy(wireless = WirelessPhase.SEARCHING, phase = ConnectionPhase.DISCONNECTED)
            }
            startWirelessSession {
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
                        restartLanScan()
                    }
                } else {
                    restartWirelessScan()
                }
                armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
            }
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
        val delayMs = reconnectPolicy.delayFor(reconnectPolicy.attempts)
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
        ConnectionMetrics.recordAttemptEnded(context)
        standbyTriggeredAttempt = false
        when (phase) {
            WirelessPhase.NOT_FOUND -> host.notifyRetryConnect(context.getString(R.string.notif_retry_not_found))
            WirelessPhase.FAILED -> host.notifyRetryConnect(context.getString(R.string.notif_retry_failed))
            else -> Unit
        }
        if (host.isStandbyMode && phase in STANDBY_SURVIVAL_PHASES) {
            // A failed standby-triggered search must not kill standby itself:
            // tear the attempt down but stay armed for the next network event.
            wirelessLog.log("standby survives failed attempt; staying armed")
            host.currentSession?.stop()
            host.currentSession = null
            closeWireless(disconnect = true)
            ConnectionStateHolder.update { it.copy(link = CarLink.NONE, wireless = WirelessPhase.IDLE) }
            host.isStopping = false
            host.releaseWakeLock()
            host.refreshNotification()
            return
        }
        host.isStopping = true
        host.stopSelfCleanly()
    }

    fun closeWireless(disconnect: Boolean) {
        cancelWirelessReconnect()
        cancelWirelessTimeout()
        // Cancel any AA-teardown wait that hasn't produced a session yet; otherwise a
        // stop/tap could still create a session after teardown completes.
        pendingStart?.let { teardownHandler.removeCallbacks(it) }
        pendingStart = null
        stopNetworkWatcher()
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
        tieredCachedAttempt = false
        SocketTransport.accepted = 0
        SocketTransport.lastCarAddress = null
    }

    /** Fresh LAN scan, replacing (and closing) any previous one. */
    private fun restartLanScan() {
        lanLink?.close()
        lanLink = LanLink(context, wirelessLog, lanListener).also { it.scan() }
    }

    /** Fresh Wi-Fi Direct scan, replacing (and closing) any previous one. */
    private fun restartWirelessScan() {
        wirelessLink?.close()
        wirelessLink = WirelessLink(context, wirelessLog, wirelessListener).also { it.scan() }
    }

    /** Identity of the LAN the current attempt runs on; scopes the cached car address. */
    private fun currentLanSignature(): String = LanNetworkModeDetector.signature(context)

    /**
     * Starts watching the phone's own LAN address for the duration of a LAN
     * stream. When it changes the car's old address is stale even though the
     * transport still looks alive, so we tear down and reconnect through the
     * normal path -- which arms the connect timeout and falls back to a full
     * scan. Discovery itself stays stopped between changes, so a long drive
     * costs no wake-ups.
     */
    private fun startNetworkWatcher() {
        if (!lanMode || networkWatcher != null) return
        networkWatcher = NetworkWatcher(context) { newLocal ->
            // Only a live, still-streaming LAN session cares; and only once per
            // reconnect window -- a second address change during the backoff
            // must not queue a second teardown.
            if (!wirelessStreamed || host.isStopping || wirelessReconnectRunnable != null) {
                return@NetworkWatcher
            }
            wirelessLog.log("LAN: phone address changed to $newLocal; reconnecting")
            // The car's address on the old lease is meaningless now.
            addressCache.clear()
            reconnectPolicy.reset()
            scheduleWirelessReconnect()
        }.also { it.start() }
    }

    private fun stopNetworkWatcher() {
        networkWatcher?.stop()
        networkWatcher = null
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
        host.notifyRetryConnect(context.getString(R.string.wireless_open_to_reconnect, name))
    }

    private companion object {
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val HELLO_WAIT_MS = 3_000L
        private const val HELLO_POLL_MS = 100L
        /** Teardown timeout for the AA probe before a fresh wireless handshake. */
        private const val AA_PROBE_TEARDOWN_TIMEOUT_MS = 3_000L

        /** Terminal phases a standby-armed service survives (stays armed for the next trigger). */
        internal val STANDBY_SURVIVAL_PHASES = setOf(
            WirelessPhase.NOT_FOUND,
            WirelessPhase.FAILED,
            WirelessPhase.WIFI_OFF,
        )
    }
}
