package dev.caraalink.aa

import android.content.Context
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.ProtocolSniffer
import dev.caraalink.settings.AppSettings
import java.util.concurrent.Executor

/**
 * Routes and answers service-channel messages of the Android Auto session:
 * channel open, media setup/start, video/audio frames and codec configs,
 * video focus, microphone open, input binding, and the night-mode sensor.
 *
 * Extracted from [AaSessionProbe] so the probe keeps only the connection loop
 * and control channel. The handler owns the media players it starts
 * ([AaMicCapture], [AaAudioPlayer]) and stops them via [stop].
 */
@Suppress("TooManyFunctions")
internal class AaChannelHandler(deps: Deps) {
    private val context: Context = deps.context
    private val preview: Boolean = deps.preview
    private val logger: DiagnosticLogger = deps.logger
    private val videoSinkState: AaVideoSink = deps.videoSinkState
    private val avAckManager: AaAvAckManager = deps.avAckManager
    private val nightModeSender: NightModeSender = deps.nightModeSender
    private val mediaExecutor: Executor = deps.mediaExecutor
    private val audioExecutor: Executor = deps.audioExecutor
    private val isPhoneMediaAudio: () -> Boolean = deps.isPhoneMediaAudio
    /** Called for each video DATA frame after its timestamp prefix is stripped. */
    private val onVideoFrame: () -> Unit = deps.onVideoFrame
    /** True once video has arrived on this connection (see the focus-request comment). */
    private val hasVideoThisConnection: () -> Boolean = deps.hasVideoThisConnection
    /** Called when the phone sends a NATIVE video focus request (driver exit). */
    private val onVideoFocusExit: () -> Unit = deps.onVideoFocusExit

    /** Dependencies for [AaChannelHandler], grouped to keep the constructor readable. */
    data class Deps(
        val context: Context,
        val preview: Boolean,
        val logger: DiagnosticLogger,
        val videoSinkState: AaVideoSink,
        val avAckManager: AaAvAckManager,
        val nightModeSender: NightModeSender,
        val mediaExecutor: Executor,
        val audioExecutor: Executor,
        val isPhoneMediaAudio: () -> Boolean,
        val onVideoFrame: () -> Unit,
        val hasVideoThisConnection: () -> Boolean,
        val onVideoFocusExit: () -> Unit,
    )
    private var micCapture: AaMicCapture? = null
    private var audioPlayer: AaAudioPlayer? = null

    /** Stops the microphone capture and audio player started for the current connection. */
    fun stop() {
        micCapture?.stop()
        micCapture = null
        audioPlayer?.stop()
        audioPlayer = null
    }

    fun handleMessage(channel: AaTlsChannel, message: AaTlsChannel.Message) {
        val channelId = message.channelId
        val chId = AaFraming.controlMessageId(message.payload)
        val chBody = if (message.payload.size >= 2) {
            message.payload.copyOfRange(2, message.payload.size)
        } else {
            ByteArray(0)
        }
        logChannelMessage(channelId, chId, chBody)
        when (chId) {
            AaFraming.MSG_CHANNEL_OPEN_REQUEST -> handleChannelOpen(channel, channelId, chBody)
            AaFraming.MSG_MEDIA_SETUP -> handleMediaSetup(channel, channelId)
            AaFraming.MSG_MEDIA_START -> if (
                channelId == AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO ||
                channelId == AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO
            ) {
                handleMediaStart(channelId, chBody)
            }
            AaFraming.MSG_MEDIA_DATA -> handleMediaData(channelId, chBody)
            AaFraming.MSG_MEDIA_CODEC_CONFIG -> handleMediaCodecConfig(channelId, chBody)
            AaFraming.MSG_MEDIA_VIDEO_FOCUS_REQUEST -> handleVideoFocusRequest(channel, channelId, chBody)
            else -> handleChannelRequest(channel, channelId, chId, chBody)
        }
    }

    private fun logChannelMessage(channelId: Int, chId: Int?, chBody: ByteArray) {
        // MEDIA_DATA fires once per video/audio frame -- DiagnosticLogger
        // does a synchronous file write per call, so logging every one of
        // those unconditionally was quietly throttling the decode loop.
        // Only log those when the sniffer toggle is on; everything else
        // (open/setup/focus messages) is rare enough to always log.
        val sniffing = AppSettings.verboseLogging(context)
        if (chId != AaFraming.MSG_MEDIA_DATA || sniffing) {
            val hex = if (sniffing) {
                " " + ProtocolSniffer.hexPreview(chBody)
            } else {
                ""
            }
            logger.log(
                "MESSAGE on ${AaFraming.channelName(channelId)} " +
                    "${AaFraming.controlMessageName(chId ?: -1)} (${chBody.size}B)$hex",
            )
        }
    }

    private fun handleMediaData(channelId: Int, chBody: ByteArray) {
        when (channelId) {
            AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO -> handleVideoData(channelId, chBody)
            AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO ->
                handleAudioMessage(channelId, AaFraming.MSG_MEDIA_DATA, chBody)
            else -> Unit
        }
    }

    private fun handleMediaCodecConfig(channelId: Int, chBody: ByteArray) {
        when (channelId) {
            AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO -> handleVideoCodecConfig(channelId, chBody)
            AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO ->
                handleAudioMessage(channelId, AaFraming.MSG_MEDIA_CODEC_CONFIG, chBody)
            else -> Unit
        }
    }

    private fun handleChannelRequest(channel: AaTlsChannel, channelId: Int, chId: Int?, chBody: ByteArray) {
        when (chId) {
            AaFraming.MSG_MEDIA_MICROPHONE_REQUEST ->
                if (channelId == AaServiceDiscovery.CHANNEL_MEDIA_SOURCE_MICROPHONE) {
                    handleMicrophoneRequest(channel, channelId, chBody)
                }
            AaFraming.MSG_INPUT_BINDING_REQUEST ->
                if (channelId == AaServiceDiscovery.CHANNEL_INPUT_SOURCE) {
                    handleInputBinding(channel, channelId)
                }
            AaFraming.MSG_SENSOR_REQUEST ->
                if (channelId == AaServiceDiscovery.CHANNEL_SENSOR) {
                    handleSensorRequest(channel, channelId, chBody)
                }
            else -> Unit
        }
    }

    private fun handleChannelOpen(channel: AaTlsChannel, channelId: Int, chBody: ByteArray) {
        // ChannelOpenRequest{priority=1 sint32, service_id=2 int32}. We
        // accept every channel the phone asks for -- aasdk's per-service
        // handlers (e.g. SensorSourceService::sendChannelOpenResponse())
        // always reply ENCRYPTED, MessageType::CONTROL, msg id 8,
        // ChannelOpenResponse{status=0 (STATUS_SUCCESS)}, on the
        // service's own channel, not CONTROL.
        val fields = AaProtobuf.parse(chBody)
        val priority = fields.firstOrNull { it.number == 1 }?.varint
        val serviceId = fields.firstOrNull { it.number == 2 }?.varint
        logger.log(
            "RX CHANNEL_OPEN_REQUEST on ${AaFraming.channelName(channelId)} " +
                "priority=$priority service_id=$serviceId",
        )
        channel.sendChannelControl(channelId, AaFraming.MSG_CHANNEL_OPEN_RESPONSE, AaSessionProbe.statusOk())
    }

    private fun handleMediaSetup(channel: AaTlsChannel, channelId: Int) {
        // Setup{type=1}. Video/audio sinks answer with
        // Config{status=READY(2), max_unacked,
        // configuration_indices=[0]} on MEDIA_MESSAGE_CONFIG
        // (32771); the microphone source quirkily reuses
        // MEDIA_MESSAGE_SETUP (32768) as its own response id
        // (aasdk's MediaSourceService::sendChannelSetupResponse()).
        //
        // max_unacked was hardcoded to 1 for EVERY channel,
        // video included -- confirmed wrong from
        // mrmees/open-android-auto's own docs
        // (docs/interactions/04-channel-lifecycle.md,
        // GPL-3.0, facts only): video's documented typical
        // value is 10 (a sliding window, pipelined), audio's
        // is 1 (strict lockstep). Forcing video to 1 made
        // every single frame wait a full ack round-trip
        // before the phone would send the next one, instead
        // of streaming several ahead -- a real, self-
        // inflicted throughput cap, not just decode speed or
        // thermal throttling.
        // Audio at 1 starved AA's media queue (its log: "out of permits", 25 s queued).
        // open-headunit grants audio 16 over USB.
        val config = AaProtobuf.Writer()
            .int(1, 2) // status = STATUS_READY
            .int(2, AaSessionProbe.maxUnackedForChannel(channelId))
            .int(FIELD_CONFIGURATION_INDICES, 0) // configuration_indices[0]
            .build()
        val responseId = if (channelId == AaServiceDiscovery.CHANNEL_MEDIA_SOURCE_MICROPHONE) {
            AaFraming.MSG_MEDIA_SETUP
        } else {
            AaFraming.MSG_MEDIA_CONFIG
        }
        channel.sendChannelSpecific(channelId, responseId, config)
        if (channelId == AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO) {
            // VideoFocusNotification{focus=PROJECTED(1), unsolicited=false}:
            // openauto's VideoMediaSinkService::sendVideoFocusIndication(),
            // sent right after the setup response grants the phone focus
            // to start encoding video.
            val focus = AaProtobuf.Writer().int(1, 1).bool(2, false).build()
            channel.sendChannelSpecific(
                channelId,
                AaFraming.MSG_MEDIA_VIDEO_FOCUS_NOTIFICATION,
                focus,
            )
        }
    }

    private fun handleMediaStart(channelId: Int, chBody: ByteArray) {
        // AVChannelStartIndication{session=1, config=2}: the
        // `session` value must be echoed back in every
        // AVMediaAckIndication on this channel (see sendAvAck).
        val session = AaProtobuf.parse(chBody).firstOrNull { it.number == 1 }?.varint?.toInt() ?: 0
        avAckManager.recordSession(channelId, session)
        logger.log("RX MEDIA_START on ${AaFraming.channelName(channelId)} session=$session")
    }

    private fun handleVideoData(channelId: Int, chBody: ByteArray) {
        // handleMediaWithTimestampIndication(): payload is an
        // 8-byte big-endian Timestamp (microseconds) followed
        // by the raw H.264 Annex-B bytes.
        if (chBody.size > TIMESTAMP_BYTES) {
            var ts = 0L
            for (i in 0 until TIMESTAMP_BYTES) ts = (ts shl BYTE_BITS) or (chBody[i].toLong() and BYTE_MASK)
            val frame = chBody.copyOfRange(TIMESTAMP_BYTES, chBody.size)
            if (AaFraming.containsIdr(frame)) videoSinkState.cachedKeyframe = frame
            onVideoFrame()
            mediaExecutor.execute { videoSinkState.videoSink?.invoke(ts, frame) }
        }
        // Flow control (AVMediaAckIndication, 0x8004): our own
        // MEDIA_SETUP response above grants max_unacked=1, so
        // without acking every single frame the phone stalls
        // after exactly one -- confirmed from a real exported
        // log. Ack immediately on receipt rather than waiting
        // for decode, so a slow/dropped decode doesn't also
        // stall the phone's own send side.
        avAckManager.sendAvAck(channelId)
    }

    private fun handleVideoCodecConfig(channelId: Int, chBody: ByteArray) {
        // SPS/PPS, no timestamp prefix (unlike MEDIA_MESSAGE_DATA) --
        // feed as-is, timestamp 0, ahead of the IDR frame that follows it.
        logger.log("RX MEDIA_CODEC_CONFIG on MEDIA_SINK_VIDEO (${chBody.size}B)")
        if (chBody.isNotEmpty()) {
            videoSinkState.cachedCodecConfig = chBody
            mediaExecutor.execute { videoSinkState.videoSink?.invoke(0L, chBody) }
        }
        avAckManager.sendAvAck(channelId)
    }

    private fun handleAudioMessage(channelId: Int, chId: Int?, chBody: ByteArray) {
        // Symmetric to video: AAC-LC codec config (csd-0) once,
        // then timestamped frames. Without this the audio channel
        // negotiates and streams fine but is silently discarded --
        // which is the actual reason AA audio wasn't playing, not
        // Bluetooth routing.
        if (isPhoneMediaAudio()) {
            // Only PCM system sounds arrive here (music plays on the phone). Ack and drop.
        } else if (chId == AaFraming.MSG_MEDIA_CODEC_CONFIG) {
            logger.log("RX MEDIA_CODEC_CONFIG on MEDIA_SINK_MEDIA_AUDIO (${chBody.size}B)")
            if (chBody.isNotEmpty()) {
                // Reuse the existing player (setCodecConfig() no-ops if
                // the bytes are unchanged) instead of always tearing down
                // and recreating -- a codec-config message mid-stream
                // (e.g. a voice prompt's own short-lived config arriving
                // while music was already playing) was silently killing
                // whatever was already playing and never resuming it,
                // since music doesn't resend its own config afterward.
                val player = audioPlayer
                    ?: AaAudioPlayer(
                        context,
                        sampleRate = 48_000,
                        channelCount = 2,
                        preview = preview,
                    ).also { audioPlayer = it }
                audioExecutor.execute { player.setCodecConfig(chBody) }
            }
        } else if (chBody.size > TIMESTAMP_BYTES) {
            val pcm = chBody.copyOfRange(TIMESTAMP_BYTES, chBody.size)
            audioExecutor.execute { audioPlayer?.feed(pcm) }
        }
        // Audio's own MEDIA_SETUP grants max_unacked=1 same as
        // video -- the phone sends exactly one buffer then
        // waits forever for this ack, which is the confirmed
        // root cause of "no music, ever" (not a routing or
        // AudioTrack-timing bug after all).
        avAckManager.sendAvAck(channelId)
    }

    private fun handleVideoFocusRequest(channel: AaTlsChannel, channelId: Int, chBody: ByteArray) {
        // NATIVE(2) is the driver's Exit (as openauto reads it) unless the reason
        // is PHONE_SCREEN_OFF(1). Phones
        // also send one at startup, so it only counts once video has arrived on this connection.
        val fields = AaProtobuf.parse(chBody)
        val mode = fields.firstOrNull { it.number == 2 }?.varint
        val reason = fields.firstOrNull { it.number == FIELD_VIDEO_FOCUS_REASON }?.varint
        logger.log("RX VIDEO_FOCUS_REQUEST mode=$mode reason=$reason")
        if (mode == 2L && reason != 1L && hasVideoThisConnection()) {
            onVideoFocusExit()
        } else {
            val focus = AaProtobuf.Writer().int(1, 1).bool(2, false).build() // PROJECTED
            channel.sendChannelSpecific(
                channelId,
                AaFraming.MSG_MEDIA_VIDEO_FOCUS_NOTIFICATION,
                focus,
            )
        }
    }

    private fun handleMicrophoneRequest(channel: AaTlsChannel, channelId: Int, chBody: ByteArray) {
        // MicrophoneRequest{open=1 bool}. Reply MicrophoneResponse{status=1,
        // session_id=2} on the SAME id (aasdk quirk, see AaFraming), then
        // start/stop capture -- openauto's onMediaSourceOpenRequest()/
        // onMediaSourceOpenSuccess() flow.
        val open = AaProtobuf.parse(chBody).firstOrNull { it.number == 1 }?.varint == 1L
        logger.log("RX MICROPHONE_REQUEST open=$open")
        val response = AaProtobuf.Writer().int(1, 0).int(2, 0).build() // status=SUCCESS, session_id=0
        channel.sendChannelSpecific(channelId, AaFraming.MSG_MEDIA_MICROPHONE_REQUEST, response)
        if (open) {
            micCapture?.stop()
            micCapture = AaMicCapture(
                context,
                onChunk = { pcm ->
                    val payload = ByteArray(TIMESTAMP_BYTES + pcm.size)
                    var ts = System.nanoTime() / NANOS_PER_MICRO
                    for (i in TIMESTAMP_BYTES - 1 downTo 0) {
                        payload[i] = (ts and BYTE_MASK).toByte()
                        ts = ts shr BYTE_BITS
                    }
                    pcm.copyInto(payload, TIMESTAMP_BYTES)
                    runCatching {
                        channel.sendChannelSpecific(channelId, AaFraming.MSG_MEDIA_DATA, payload)
                    }
                },
            ).also { it.start() }
        } else {
            micCapture?.stop()
            micCapture = null
        }
    }

    private fun handleInputBinding(channel: AaTlsChannel, channelId: Int) {
        // Key binding for steering-wheel buttons; openauto answers BindingResponse{status=OK(0)}.
        logger.log("RX INPUT_BINDING_REQUEST -> OK")
        channel.sendChannelSpecific(
            channelId,
            AaFraming.MSG_INPUT_BINDING_RESPONSE,
            AaSessionProbe.statusOk(),
        )
    }

    private fun handleSensorRequest(channel: AaTlsChannel, channelId: Int, chBody: ByteArray) {
        // SensorRequest{type=1, min_update_period=2}. Reply
        // SensorStartResponseMessage{status=0} on
        // SENSOR_MESSAGE_RESPONSE (32770).
        val fields = AaProtobuf.parse(chBody)
        val sensorType = fields.firstOrNull { it.number == 1 }?.varint
        logger.log("RX SENSOR_MESSAGE_REQUEST on SENSOR type=$sensorType")
        channel.sendChannelSpecific(channelId, AaFraming.MSG_SENSOR_RESPONSE, AaSessionProbe.statusOk())
        if (sensorType == SENSOR_NIGHT_MODE) {
            nightModeSender.started = true
            nightModeSender.sendIfChanged()
        }
    }

    private companion object {
        const val SENSOR_NIGHT_MODE = 10L
        private const val TIMESTAMP_BYTES = 8
        private const val BYTE_BITS = 8
        private const val BYTE_MASK = 0xFFL
        private const val NANOS_PER_MICRO = 1000L
        private const val FIELD_CONFIGURATION_INDICES = 3
        private const val FIELD_VIDEO_FOCUS_REASON = 3
    }
}
