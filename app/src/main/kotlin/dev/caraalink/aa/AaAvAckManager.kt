package dev.caraalink.aa

/**
 * Tracks the AV media ack session per channel and sends AVMediaAckIndication
 * (0x8004) frames. Extracted from [AaSessionProbe].
 */
class AaAvAckManager(
    private val logger: dev.caraalink.diagnostics.DiagnosticLogger,
    private val getChannel: () -> AaChannelSender?,
) {
    private val sessions = java.util.concurrent.ConcurrentHashMap<Int, Int>()

    fun recordSession(channelId: Int, session: Int) {
        sessions[channelId] = session
    }

    fun sendAvAck(channelId: Int) {
        val channel = getChannel() ?: return
        val session = sessions[channelId] ?: 0
        // Field 2 is how many frames this ack covers, not a running total. AA drops the session above 4096.
        val ack = AaProtobuf.Writer().int(1, session).int(2, 1).build()
        runCatching { channel.sendChannelSpecific(channelId, AaFraming.MSG_AV_MEDIA_ACK, ack) }
            .onFailure { logger.log("AV_MEDIA_ACK send failed on ch$channelId: $it") }
    }
}
