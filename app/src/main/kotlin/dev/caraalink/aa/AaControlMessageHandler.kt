package dev.caraalink.aa

import android.content.Context
import dev.caraalink.diagnostics.DiagnosticLogger

private const val LOG_BODY_BYTES = 256
private const val AUDIO_FOCUS_RELEASE = 4L
private const val AUDIO_FOCUS_LOSS = 3

/**
 * Answers control-channel messages of the Android Auto session: service
 * discovery, ping, shutdown, audio focus and navigation focus. State stays in
 * [AaSessionProbe]; transitions are reported through the callbacks.
 */
internal class AaControlMessageHandler(
    private val context: Context,
    private val preview: Boolean,
    private val logger: DiagnosticLogger,
    private val callbacks: Callbacks,
) {
    /** Callbacks reporting session transitions to the probe. */
    data class Callbacks(
        /** Service discovery was answered: the session is established. */
        val onEstablished: () -> Unit,
        val onPhoneMediaAudio: (Boolean) -> Unit,
        /** The phone asked to end the session (no auto-reconnect). */
        val onShutdownRequested: () -> Unit,
        /** The phone acknowledged our graceful ShutdownRequest. */
        val onShutdownAcked: () -> Unit,
    )
    fun handle(channel: AaTlsChannel, message: AaTlsChannel.Message) {
        val id = AaFraming.controlMessageId(message.payload)
        val body = message.payload.copyOfRange(2, message.payload.size)
        logger.log(
            "MESSAGE ${AaFraming.controlMessageName(id ?: -1)} " +
                "(${body.size}B, ${message.frames} frame(s))",
        )
        logger.logBytes("RXBODY", body, minOf(body.size, LOG_BODY_BYTES))
        when (id) {
            AaFraming.MSG_SERVICE_DISCOVERY_REQUEST -> {
                AaServiceDiscovery.decodeDiscoveryRequest(body, logger)
                logger.log("rung 3 reached -- phone asked for service discovery")
                callbacks.onEstablished()
                val discoveryConfig = AaServiceDiscovery.configFromSettings(context, preview = preview)
                callbacks.onPhoneMediaAudio(discoveryConfig.phoneMediaAudio)
                val response = AaServiceDiscovery.build(discoveryConfig)
                logger.log(
                    "TX SERVICE_DISCOVERY_RESPONSE ${response.size}B " +
                        "(${AaServiceDiscovery.describe(discoveryConfig)})",
                )
                logger.logBytes("TXBODY", response, response.size)
                channel.sendControlEncrypted(AaFraming.MSG_SERVICE_DISCOVERY_RESPONSE, response)
            }
            AaFraming.MSG_PING_REQUEST -> channel.sendControlEncrypted(AaFraming.MSG_PING_RESPONSE, body)
            AaFraming.MSG_SHUTDOWN_REQUEST -> {
                // Confirmed from mrmees/open-android-auto's own protocol
                // docs (interactions/05-session-maintenance-teardown.md,
                // GPL-3.0 -- paraphrased, not copied): a dedicated
                // shutdown handshake exists separate from a plain
                // connection drop, with a reason field distinguishing
                // "user tapped Exit" from other causes. We previously
                // didn't handle this message at all, so every exit --
                // including a deliberate one via AA's own exit control --
                // looked identical to a dropped link to run()'s
                // auto-reconnect loop, which just reconnected right back
                // (the actual reason "AA's exit button doesn't work").
                // Acknowledge, then stop for real instead of reconnecting.
                val reason = AaProtobuf.parse(body).firstOrNull { it.number == 1 }?.varint
                logger.log(
                    "RX SHUTDOWN_REQUEST reason=$reason -- acking and ending session " +
                        "(no auto-reconnect)",
                )
                channel.sendControlEncrypted(AaFraming.MSG_SHUTDOWN_RESPONSE, ByteArray(0))
                callbacks.onShutdownRequested()
            }
            AaFraming.MSG_SHUTDOWN_RESPONSE -> {
                logger.log("RX SHUTDOWN_RESPONSE -- phone closed the session cleanly")
                callbacks.onShutdownAcked()
            }
            AaFraming.MSG_AUDIO_FOCUS_REQUEST -> {
                // AudioFocusRequest.audio_focus_type = 1 (AUDIO_FOCUS_RELEASE = 4).
                // openauto's AndroidAutoEntity::onAudioFocusRequest(): release -> LOSS(3),
                // anything else -> GAIN(1). AudioFocusNotification.focus_state = 1.
                val requestType = AaProtobuf.parse(body).firstOrNull { it.number == 1 }?.varint
                val focusState = if (requestType == AUDIO_FOCUS_RELEASE) AUDIO_FOCUS_LOSS else 1
                logger.log("RX AUDIO_FOCUS_REQUEST type=$requestType -> focus_state=$focusState")
                val notification = AaProtobuf.Writer().int(1, focusState).build()
                channel.sendControlEncrypted(AaFraming.MSG_AUDIO_FOCUS_NOTIFICATION, notification)
            }
            AaFraming.MSG_NAV_FOCUS_REQUEST -> {
                // Unanswered, AA gives nav focus back to the car after 15 s and Maps ends the trip.
                // openauto and libheadunit always grant PROJECTED (2).
                val requestType = AaProtobuf.parse(body).firstOrNull { it.number == 1 }?.varint
                logger.log("RX NAV_FOCUS_REQUEST type=$requestType -> granting projected")
                channel.sendControlEncrypted(
                    AaFraming.MSG_NAV_FOCUS_NOTIFICATION,
                    AaProtobuf.Writer().int(1, 2).build(),
                )
            }
        }
    }
}
