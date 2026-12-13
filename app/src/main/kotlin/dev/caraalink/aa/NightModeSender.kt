package dev.caraalink.aa

import dev.caraalink.diagnostics.DiagnosticLogger

/**
 * Sends SENSOR_EVENT night-mode updates on the sensor channel, only when
 * the day/night value actually changed. Extracted from AaSessionProbe,
 * following the AaAvAckManager/AaTouchSender pattern: the channel comes
 * through the [AaChannelSender] seam and the value through [nightMode],
 * so tests can drive it with a fake.
 */
class NightModeSender(
    private val logger: DiagnosticLogger,
    private val getChannel: () -> AaChannelSender?,
    private val nightMode: () -> Boolean?,
) {
    /** True once the phone's night-mode sensor request arrived; nothing is sent before that. */
    var started = false

    /** Clears per-session state; called when a new attempt's channel goes live. */
    fun reset() {
        started = false
        lastSent = null
    }

    private var lastSent: Boolean? = null

    fun sendIfChanged() {
        if (started) {
            val night = nightMode()
            if (night != null && night != lastSent) {
                // Marked before the send, as the original inline version did: a
                // failed send logs and is not retried until the value flips.
                lastSent = night
                logger.log("TX SENSOR_EVENT night=$night")
                val nightModePayload = AaProtobuf.Writer().bool(1, night).build()
                val batch = AaProtobuf.Writer().message(FIELD_NIGHT_MODE, nightModePayload).build()
                runCatching {
                    getChannel()?.sendChannelSpecific(
                        AaServiceDiscovery.CHANNEL_SENSOR,
                        AaFraming.MSG_SENSOR_EVENT,
                        batch,
                    )
                }.onFailure { logger.log("SENSOR_EVENT send failed: $it") }
            }
        }
    }

    private companion object {
        const val FIELD_NIGHT_MODE = 10
    }
}
