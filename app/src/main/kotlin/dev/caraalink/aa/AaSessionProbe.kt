package dev.caraalink.aa

import android.content.Context
import android.os.Process
import android.util.Log
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.ProtocolSniffer
import dev.caraalink.settings.AppSettings
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLException
import dev.caraalink.diagnostics.closeQuietly

/**
 * Rungs 1-2 of the Android Auto receiver: plaintext version exchange, then the
 * TLS handshake carried *inside* PLAIN control messages.
 *
 * Rung 1 is confirmed on hardware (S25 Ultra, AA 18.0.664244):
 *
 * ```
 * TX 00 03 00 06 00 01 00 01 00 06
 * RX 00 02 00 01 00 07 00 00   -> VERSION_RESPONSE 1.7, status 0
 * ```
 *
 * Rung 2 follows `ControlServiceChannel::sendHandshake()` /
 * `receive()` in aasdk: the head unit is the TLS *client*, and each TLS
 * record is shipped as a PLAIN control message with id
 * `MESSAGE_ENCAPSULATED_SSL` (3). That is why raw TLS on the socket never
 * worked — the socket only ever carries AA frames.
 *
 * Java has no socket to hand to JSSE here, so this uses [SSLEngine], which
 * does the same job over memory buffers: wrap -> send as an encapsulated-SSL
 * message, receive -> unwrap. Nothing above TLS is interpreted.
 */
class AaSessionProbe(
    private val context: Context,
    private val config: Config = Config(),
) {

    data class Config(
        val host: String = "127.0.0.1",
        val port: Int = AndroidAutoServer.PORT,
        val connectTimeoutMs: Int = 5_000,
        val readTimeoutMs: Int = 15_000,
        // Discovery + audio focus + one CHANNEL_OPEN_REQUEST per registered
        // service already uses ~10 messages before any media setup happens;
        // the old default of 10 made the probe hang up on itself (closing the
        // socket in its own `finally`) right as the real session began --
        // gearhead's reader thread logged "end of stream received" at that
        // exact point, which looked like a protocol rejection but wasn't one.
        val maxMessages: Int = 2_000,
        /** Overrides the version we advertise; null uses AaFraming.PROTOCOL_MAJOR/MINOR. */
        val versionMajor: Int? = null,
        val versionMinor: Int? = null,
        // The server can refuse connections for ~20s after Start, so retry well past that.
        val maxAttempts: Int = 8,
        val retryDelayMs: Long = 2_000,
        /** True only for the on-phone Car Preview session -- see AaServiceDiscovery.configFromSettings(). */
        val preview: Boolean = false,
    )

    companion object {
        private const val TAG = "AaSessionProbe"
        private const val SHUTDOWN_ACK_TIMEOUT_MS = 1_000L
        private const val MAX_UNACKED_VIDEO = 10
        private const val MAX_UNACKED_DEFAULT = 16
        private const val VERSION_MINOR_OFFSET = 4
        private const val VERSION_STATUS_OFFSET = 6
        private const val VERSION_STATUS_MIN_BYTES = 8
        private const val PING_INTERVAL_MS = 5_000L

        /** `{status=0}` (STATUS_SUCCESS) body shared by the auth/channel-open/binding/sensor replies. */
        internal fun statusOk(): ByteArray = AaProtobuf.Writer().int(1, 0).build()

        /** MEDIA_SETUP max_unacked grant per channel: video pipelines, mic is lockstep, audio is generous. */
        internal fun maxUnackedForChannel(channelId: Int): Int = when (channelId) {
            AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO -> MAX_UNACKED_VIDEO
            AaServiceDiscovery.CHANNEL_MEDIA_SOURCE_MICROPHONE -> 1
            else -> MAX_UNACKED_DEFAULT
        }

        @Volatile
        var active: AaSessionProbe? = null
            private set

        /** In-flight stop teardown thread. Survives [active] being cleared to null so that
         * [stopActiveAndAwait] can still await an in-flight teardown started by another probe,
         * preventing the "Already connected" race where a fresh probe connects before the
         * previous socket has been closed. */
        @Volatile
        var inFlightStop: Thread? = null
            private set

        /** Stops the active probe (if any) and awaits teardown before a fresh handshake. */
        fun stopActiveAndAwait(timeoutMs: Long): Boolean {
            active?.let { return it.stopAndAwait(timeoutMs) }
            // active already cleared to null but a teardown may still be in flight;
            // await it so a fresh probe doesn't connect over a stale socket.
            return inFlightStop?.let { awaitThread(it, timeoutMs) } ?: true
        }

        /**
         * Pure wait helper: joins [thread] up to [timeoutMs] and reports whether it
         * finished. `internal` so pure-JVM tests can drive it with fake threads
         * (fast teardown vs. timed-out teardown) without an Android context.
         */
        internal fun awaitThread(thread: Thread, timeoutMs: Long): Boolean {
            runCatching { thread.join(timeoutMs) }
            return !thread.isAlive
        }
    }

    private val logger = DiagnosticLogger(context, "aa-session")
    private val running = AtomicBoolean(false)
    /** Called each time the phone reaches service discovery, i.e. a session is up. */
    @Volatile
    var onEstablished: (() -> Unit)? = null
    /** Called when the initial retries ran out without a session (not after stop()). */
    @Volatile
    var onGaveUp: (() -> Unit)? = null

    /**
     * Called on the probe thread when [isConnectionActive] flips, before any
     * media channel of the new connection can open: the foreground service
     * uses it to declare its microphone type only while a session is up
     * (OPTIMIZATION_ANALYSIS §2.1), so standby/search phases never do.
     */
    @Volatile
    var onConnectionActiveChanged: ((Boolean) -> Unit)? = null
    private var socket: Socket? = null
    private var worker: Thread? = null
    /** The stop() teardown thread, so stopAndAwait() can join it before a fresh probe connects.
     * Cleared once joined; accessed only from the probe's own threads so volatile is sufficient. */
    @Volatile
    private var stopThread: Thread? = null

    /**
     * Called for each `MEDIA_MESSAGE_DATA` (id 0) frame on the video channel,
     * with the raw H.264 Annex-B NAL bytes (the 8-byte big-endian timestamp
     * aasdk's `Timestamp`/`handleMediaWithTimestampIndication()` prefixes
     * each frame with is already stripped). Set before [start]; null means
     * frames are just logged and discarded.
     */
    /** Video sink + cached codec config / keyframe (extracted to AaVideoSink). */
    val videoSinkState = AaVideoSink()

    /** Wall-clock time of the last video DATA frame actually received. */
    @Volatile
    var lastVideoFrameAt: Long = 0L
        private set

    /** Wall-clock time of the last message of any kind: a still screen sends no video but still answers pings. */
    @Volatile
    var lastMessageAt: Long = 0L
        private set

    /** True only while a session is up, not during reconnect waits. */
    @Volatile
    var isConnectionActive: Boolean = false
        private set

    private fun setConnectionActive(active: Boolean) {
        if (isConnectionActive == active) return
        isConnectionActive = active
        // A listener failure must never take the session loop down with it.
        runCatching { onConnectionActiveChanged?.invoke(active) }
    }

    /** Set on the first real video frame; separates "still starting" from "stalled". */
    @Volatile
    var hasReceivedVideo: Boolean = false
        private set

    /** Like [hasReceivedVideo] but for the current connection only; the watchdog keeps using the session-wide flag. */
    @Volatile private var videoThisConnection = false

    /** Like setting [videoSink] directly, but also replays cached SPS/PPS + last keyframe if we have them. */
    fun attachVideoSink(sink: (timestampUs: Long, nal: ByteArray) -> Unit) {
        videoSinkState.attachSink(sink)
    }

    @Volatile
    private var activeChannel: AaTlsChannel? = null

    // Set by stop() before `running` clears, so the read loop keeps going until the phone answers the ShutdownRequest.
    @Volatile
    private var draining = false

    // Set from service discovery; when true the audio channel only carries system sounds.
    private var phoneMediaAudio = false
    private val shutdownAcked = java.util.concurrent.CountDownLatch(1)

    // AVMediaAckIndication (0x8004) flow control, confirmed from
    // mrmees/open-android-auto's protocol docs (GPL-3.0, paraphrased facts
    // only -- field numbers/names, not their prose): every MEDIA_SETUP
    // response here grants max_unacked=1, but nothing ever sent this ack
    // back -- the phone tracks unacked AV frames against that limit and
    // simply stops sending more once it's hit, with no timeout recovery.
    // That's exactly the observed symptom: one audio MEDIA_CODEC_CONFIG,
    // then silence forever. `session` comes from each channel's own
    // MEDIA_START (AVChannelStartIndication) and must be echoed back.
    /** AV media ack manager (extracted to AaAvAckManager). */
    val avAckManager = AaAvAckManager(logger) { activeChannel }

    /** Touch/ping sender (extracted to AaTouchSender). */
    val touchSender = AaTouchSender(logger, { activeChannel })

    /** Night-mode sensor sender (extracted to NightModeSender); reads the live channel. */
    val nightModeSender = NightModeSender(logger, { activeChannel }) { NightMode.current(context) }

    // Video/audio decode used to run inline on this probe's single message-
    // receive thread (the same thread doing TLS unwrap and replying to every
    // other control message) -- any decode/render stall there delayed ping
    // replies and every other channel too, which is a real, confirmed-live
    // "choppy video + delayed touch feedback" cause: the backlog isn't on
    // the touch SEND path (already its own thread), it's that frames render
    // behind real-time, so the screen's response to a touch lags along with
    // the video itself. A dedicated thread keeps the protocol loop free to
    // keep up with pings/control traffic regardless of how decode is doing.
    private val mediaExecutor = Executors.newSingleThreadExecutor { r -> urgentThread(r, "AaSessionProbe-media") }

    // Confirmed live: video "struggling" (heavy frames, thermal throttling)
    // and choppy audio were reported happening at the same time -- audio
    // feed() calls were queued on the SAME single mediaExecutor thread as
    // video decode, so a video backlog delayed audio right along with it.
    // A separate thread means one falling behind can't stall the other.
    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "AaSessionProbe-audio").apply { isDaemon = true }
    }

    /** Service-channel messages: open/setup/start, media frames, mic, input, sensor. */
    private val channelHandler by lazy {
        AaChannelHandler(
            AaChannelHandler.Deps(
                context = context,
                preview = config.preview,
                logger = logger,
                videoSinkState = videoSinkState,
                avAckManager = avAckManager,
                nightModeSender = nightModeSender,
                mediaExecutor = mediaExecutor,
                audioExecutor = audioExecutor,
                isPhoneMediaAudio = { phoneMediaAudio },
                onVideoFrame = {
                    lastVideoFrameAt = System.currentTimeMillis()
                    hasReceivedVideo = true
                    videoThisConnection = true
                },
                hasVideoThisConnection = { videoThisConnection },
                onVideoFocusExit = { stop() },
            ),
        )
    }

    /** Control-channel messages: discovery, ping, shutdown, audio/nav focus. */
    private val controlHandler by lazy {
        AaControlMessageHandler(
            context = context,
            preview = config.preview,
            logger = logger,
            callbacks = AaControlMessageHandler.Callbacks(
                onEstablished = {
                    everEstablished = true
                    runCatching { this@AaSessionProbe.onEstablished?.invoke() }
                },
                onPhoneMediaAudio = { phoneMediaAudio = it },
                onShutdownRequested = { running.set(false) },
                onShutdownAcked = {
                    draining = false
                    shutdownAcked.countDown()
                },
            ),
        )
    }

    /**
     * Sends one touch event on the INPUT_SOURCE channel: `InputReport{
     * timestamp=1, touch_event=3 {touch_location=1 (repeated) [{x,y,
     * pointer_id}], action_index=2, action=3}}`, `INPUT_MESSAGE_INPUT_REPORT`
     * (32769), ENCRYPTED/SPECIFIC -- cited from aasdk's
     * `InputSourceService::sendInputReport()`, field numbers/repetition
     * cross-checked against mrmees/open-android-auto's
     * `docs/protocol-reference.md` (TouchEvent `wcj` / TouchLocation `wci`,
     * GPL-3.0, paraphrased facts only). No-op if no channel is established
     * (e.g. still mid-handshake, or no session running).
     *
     * [pointers] lists every currently-down finger (x, y, pointerId) -- for
     * a single-finger tap/drag that's one entry; for pinch/rotate it's two.
     * [actionIndex] is which entry in [pointers] triggered this particular
     * event (which finger went down/up/moved); [action] is a `PointerAction`:
     * DOWN=0, UP=1, MOVED=2.
     */
    fun sendTouch(pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) {
        touchSender.sendTouch(pointers, actionIndex, action)
    }

    /** Single-finger convenience overload -- same as `sendTouch(listOf(Triple(x,y,pointerId)), 0, action)`. */
    fun sendTouch(x: Int, y: Int, action: Int, pointerId: Int = 0) {
        touchSender.sendTouch(x, y, action, pointerId)
    }

    /** Makes a live phone send something, so the watchdog can tell a still screen from a dead session. */
    fun ping() {
        touchSender.ping()
    }

    fun start() {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "start: already running")
            return
        }
        logger.log("=== AA session probe ${config.host}:${config.port}")
        Log.i(TAG, "start")
        // CarSession's watchdog starts polling this within milliseconds of
        // start() returning, but lastVideoFrameAt otherwise stays at its 0L
        // default until deep into attemptOnce() (after the TLS handshake).
        // Its first tick then reads `now - 0` -- the current epoch time,
        // always "stale" -- and force-restarts a session that was simply
        // still negotiating. Confirmed from a real log: a restart fired
        // exactly on the watchdog's first 5s tick, logging a "stale" value
        // in the trillions of ms. Seeding this at start() closes that gap;
        // the later resets (post-handshake, per real frame) still apply.
        lastVideoFrameAt = System.currentTimeMillis()
        val thread = urgentThread({ run() }, "AaSessionProbe")
        worker = thread
        active = this
        thread.start()
    }

    fun stop() {
        val ch = activeChannel
        draining = ch != null
        if (!running.compareAndSet(true, false)) {
            draining = false
            return
        }
        logger.log("=== session probe stopped")
        if (active === this) active = null
        // Confirmed from mrmees/open-android-auto's own protocol docs
        // (docs/interactions/05-session-maintenance-teardown.md, GPL-3.0,
        // facts only): a session end is supposed to be announced with
        // ShutdownRequest BEFORE the transport closes, so the other side
        // can clean up its own session state -- we previously just
        // abruptly closed the raw socket every time WE decided to end a
        // session (settings change, watchdog restart, leaving AA), with
        // no graceful signal at all. Plausible real-world consequence,
        // caught live via gearhead's own logcat: gearhead's developer
        // head-unit networking component crashed with "Already connected"
        // on a subsequent reconnect attempt -- consistent with its session
        // tracking never having been told the previous one actually ended
        // on purpose, only ever seeing the pipe die. Best-effort: this
        // must not block or throw if the channel's already unusable.
        // stop() is usually called on the main thread, where this socket write threw
        // NetworkOnMainThreadException, so the request never went out. Tear down on a worker.
        // Guard against starting a second teardown thread for *this* probe while one is
        // already in flight (running.compareAndSet above handles the running->stopped case;
        // this also covers stop() again after a restart). A different probe's in-flight
        // teardown must NOT skip this one: each probe owns its own socket to port 5277.
        val existing = stopThread
        if (existing != null && existing.isAlive) {
            return
        }
        val thread = Thread({
            if (ch != null) {
                val sent = runCatching {
                    val reason = AaProtobuf.Writer().int(1, 1).build() // ShutdownReason.USER_SELECTION
                    ch.sendControlEncrypted(AaFraming.MSG_SHUTDOWN_REQUEST, reason)
                }.onFailure { logger.log("graceful ShutdownRequest send failed (continuing teardown): $it") }.isSuccess
                if (sent && !shutdownAcked.await(SHUTDOWN_ACK_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    logger.log("no SHUTDOWN_RESPONSE within ${SHUTDOWN_ACK_TIMEOUT_MS}ms -- closing anyway")
                }
                draining = false
            }
            socket?.closeQuietly()
            socket = null
            worker?.interrupt()
            worker = null
            // Each reconnect builds a brand-new AaSessionProbe (openAndroidAuto()),
            // each with its own executors -- without this they'd leak one idle
            // daemon thread pool per reconnect, which during the ~every-minute
            // drop/reconnect cycle this session is still seeing adds up fast.
            touchSender.shutdown()
            mediaExecutor.shutdownNow()
            audioExecutor.shutdownNow()
        }, "AaSessionProbe-stop").apply { isDaemon = true }
        stopThread = thread
        inFlightStop = thread
        thread.start()
    }

    /**
     * Stops the probe (if running) and awaits teardown completion within [timeoutMs],
     * so a fresh `AaSessionProbe` can connect to the AA server without a stale socket
     * still occupying port 5277. Returns true when teardown finished within the timeout.
     */
    fun stopAndAwait(timeoutMs: Long): Boolean {
        stop()
        val thread = stopThread
        if (thread == null) {
            // stop() returned early because another teardown is in flight; await that one.
            return inFlightStop?.let { AaSessionProbe.awaitThread(it, timeoutMs) } ?: true
        }
        val stopped = AaSessionProbe.awaitThread(thread, timeoutMs)
        stopThread = null
        inFlightStop = null
        return stopped
    }

    /**
     * Set once a real session establishes (service discovery accepted). After
     * that point `run()` keeps reconnecting indefinitely rather than giving
     * up after [Config.maxAttempts] -- a dropped link (car power cycle, phone
     * screen lock, etc.) should auto-recover, not need a manual retrigger.
     * Bounded retries still apply before the *first* successful session, so a
     * genuinely absent/dead head-unit-server doesn't get hammered forever.
     */
    @Volatile
    private var everEstablished = false

    private fun run() {
        // The gearhead's head unit server appears to service one connection at
        // a time and goes deaf to the next one after a session dies uncleanly
        // (observed: attempt at 16:54:18 answered instantly, the one at
        // 16:55:17 got no reply at all). Retry on a fresh socket rather than
        // reporting a protocol failure that is really a stale-session artefact.
        var attempt = 0
        try {
            while (running.get() && (everEstablished || attempt < config.maxAttempts)) {
                attempt++
                logger.log(
                    if (everEstablished) "--- reconnecting (auto-reconnect, session was live before)"
                    else "--- attempt $attempt/${config.maxAttempts}",
                )
                attemptOnce()
                if (!running.get()) return
                if (everEstablished) attempt = 0
                // stop() interrupts this worker thread -- if that lands
                // while it's sleeping here between retries, Thread.sleep()
                // throws InterruptedException, which was uncaught anywhere
                // in run() and crashed the ENTIRE APP. Confirmed from a real
                // crash log: toggling "Start Head Unit Server" while a probe
                // was mid-retry did exactly this. A stop mid-sleep is just
                // stop() doing its job, not a real error -- treat it as one.
                try {
                    Thread.sleep(config.retryDelayMs)
                } catch (e: InterruptedException) {
                    logger.log("sleep interrupted (stop() requested) -- ending retry loop")
                    return
                }
            }
            logger.log("gave up after $attempt attempt(s)")
            if (running.get()) runCatching { onGaveUp?.invoke() }
        } finally {
            running.set(false)
            socket?.closeQuietly()
            socket = null
            if (active === this) active = null
        }
    }

    private fun handleChannelMessage(channel: AaTlsChannel, message: AaTlsChannel.Message) =
        channelHandler.handleMessage(channel, message)

    private fun handleControlMessage(channel: AaTlsChannel, message: AaTlsChannel.Message) =
        controlHandler.handle(channel, message)

    /** @return true if a full session ran (handshake + observation) rather than failing. */
    private fun attemptOnce(): Boolean {
        return try {
            val identity = AaIdentity.load(context)
            val s = connectSocket()
            socket = s
            val input = DataInputStream(s.getInputStream())
            val output = s.getOutputStream()
            logger.log("tcp connected ${s.localSocketAddress} -> ${s.remoteSocketAddress}")

            // --- rung 1: version exchange ---
            if (exchangeVersion(input, output)) {
                // --- rung 2: TLS inside encapsulated-SSL control messages ---
                val engine = createEngine(identity, config)
                logger.log("TLS engine: client mode, ${engine.session.protocol} max=${engine.session.packetBufferSize}")
                AaTlsHandshake(engine, input, output, logger, { running.get() }).handshake()
                if (running.get()) {
                    val session = engine.session
                    logger.log("TLS ESTABLISHED ${session.protocol} ${session.cipherSuite}")
                    Log.i(TAG, "TLS established ${session.protocol} ${session.cipherSuite}")
                    logPeer(engine)

                    // --- rung 3: control channel is live, wait for the phone ---
                    val channel = AaTlsChannel(engine, input, output, logger)
                    activeChannel = channel
                    nightModeSender.reset()

                    val authResponse = statusOk() // AuthResponse.status = MessageStatus::STATUS_SUCCESS
                    logger.log("TX AUTH_COMPLETE status=0")
                    channel.sendControlPlain(AaFraming.MSG_AUTH_COMPLETE, authResponse)
                    // grace period before the watchdog can call this stale
                    lastVideoFrameAt = System.currentTimeMillis()
                    lastMessageAt = lastVideoFrameAt
                    videoThisConnection = false
                    setConnectionActive(true)

                    observeSession(channel)
                } else {
                    true
                }
            } else {
                false
            }
        } catch (ignored: Exception) {
            logger.log("failed: ${ignored.javaClass.simpleName}: ${ignored.message}")
            Log.w(TAG, "session failed", ignored)
            false
        } finally {
            setConnectionActive(false)
            activeChannel = null
            videoSinkState.cachedCodecConfig = null
            videoSinkState.cachedKeyframe = null
            channelHandler.stop()
            socket?.closeQuietly()
            socket = null
        }
    }

    private fun connectSocket(): Socket =
        Socket().apply {
            // Nagle held our small acks and touch writes about 30 ms each.
            tcpNoDelay = true
            connect(InetSocketAddress(config.host, config.port), config.connectTimeoutMs)
            soTimeout = config.readTimeoutMs
        }

    private fun exchangeVersion(input: DataInputStream, output: OutputStream): Boolean {
        val request = AaFraming.versionRequest(
            major = config.versionMajor ?: AaFraming.PROTOCOL_MAJOR,
            minor = config.versionMinor ?: AaFraming.PROTOCOL_MINOR,
        )
        logger.logBytes("TX", request, request.size)
        output.write(request); output.flush()

        val response = AaFraming.readFrame(input)
        AaFraming.logFrame(logger, 1, response)
        val versionId = AaFraming.controlMessageId(response.payload)
        if (versionId != AaFraming.MSG_VERSION_RESPONSE) {
            logger.log("unexpected first reply ${AaFraming.controlMessageName(versionId ?: -1)}")
            return false
        }
        val major = AaFraming.u16(response.payload, 2)
        val minor = AaFraming.u16(response.payload, VERSION_MINOR_OFFSET)
        val status = if (response.payload.size >= VERSION_STATUS_MIN_BYTES) {
            AaFraming.u16(response.payload, VERSION_STATUS_OFFSET)
        } else {
            -1
        }
        logger.log("VERSION_RESPONSE $major.$minor status=$status")
        return true
    }

    private fun createEngine(identity: AaIdentity.Loaded, config: Config): SSLEngine =
        identity.sslContextLeafOnly.createSSLEngine(config.host, config.port).apply {
            useClientMode = true
            // Reference app pins TLSv1.2 only (`enabled=[TLSv1.2]`); offering
            // 1.3 as well made our ClientHello 233B vs their 138B. Match it.
            enabledProtocols = arrayOf("TLSv1.2")
            beginHandshake()
        }

    private fun observeSession(channel: AaTlsChannel): Boolean {
        var index = 0
        // Confirmed from mrmees/open-android-auto's own protocol docs
        // (docs/interactions/05-session-maintenance-teardown.md,
        // GPL-3.0 -- paraphrased field layout only): "Either side may
        // initiate a ping", with sample head-unit code sending periodic
        // PingRequests proactively, not just replying to the phone's
        // own. We previously only ever replied -- never initiated.
        // Plausible, doc-supported explanation for the long-standing,
        // never-fully-explained ~30s periodic AA disconnect: gearhead
        // may expect to hear from the head unit periodically to confirm
        // it's alive, same as the sample code's own timeout-detection
        // pattern implies. Not confirmed to be the actual cause -- worth
        // specifically watching whether that disconnect cadence changes on
        // the next live test.
        var lastPingSentAt = System.currentTimeMillis()
        val keepGoing: () -> Boolean = {
            (running.get() || draining) && (everEstablished || index < config.maxMessages)
        }
        while (keepGoing()) {
            index++
            if (System.currentTimeMillis() - lastPingSentAt > PING_INTERVAL_MS) {
                lastPingSentAt = System.currentTimeMillis()
                touchSender.sendPing(channel)
                nightModeSender.sendIfChanged()
            }
            val message = channel.receiveMessage()
            lastMessageAt = System.currentTimeMillis()
            if (message.channelId != AaFraming.CHANNEL_CONTROL) {
                handleChannelMessage(channel, message)
                continue
            }
            handleControlMessage(channel, message)
        }
        return true
    }

    /**
     * Drives [SSLEngine] over AA frames. Each `wrap()` output becomes the body
     * of a PLAIN `MESSAGE_ENCAPSULATED_SSL` message; each such message we
     * receive is fed back into `unwrap()`.
     *
     * Important detail: one AA message can carry several TLS records, and
     * `unwrap` may stop mid-buffer. Leftover bytes are kept in [pending] and
     * fed back in before reading another frame — discarding them deadlocks
     * the handshake (first hardware run did exactly that: ServerHello
     * arrived, unwrap said NEED_UNWRAP, and we blocked waiting for data we
     * had already been given).
     */
    private fun logPeer(engine: SSLEngine) {
        val session = engine.session
        val peer = runCatching { session.peerCertificates }.getOrNull()
        if (peer.isNullOrEmpty()) {
            logger.log("  peer: no certificate (phone does not authenticate us at TLS layer)")
        } else {
            peer.forEachIndexed { i, cert ->
                (cert as? X509Certificate)?.let {
                    logger.log("  peer[$i] '${it.subjectX500Principal.name}' sha256=${AaIdentity.fingerprint(it)}")
                }
            }
        }
        runCatching { session.localCertificates }.getOrNull()?.forEachIndexed { i, cert ->
            (cert as? X509Certificate)?.let {
                logger.log("  local[$i] '${it.subjectX500Principal.name}'")
            }
        }
    }

}

/** Daemon thread at display priority, for the video and touch path. */
private fun urgentThread(r: Runnable, name: String) = Thread({
    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
    r.run()
}, name).apply { isDaemon = true }
