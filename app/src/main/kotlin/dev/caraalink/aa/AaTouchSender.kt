package dev.caraalink.aa

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Serializes touch (and ping) sends onto a single background thread so the
 * UI thread never does socket I/O. Extracted from [AaSessionProbe].
 */
private const val MICROS_PER_MILLI = 1000L
private const val FIELD_POINTER_ID = 3
private const val FIELD_ACTION = 3
private const val FIELD_TOUCH_EVENT = 3

class AaTouchSender(
    private val logger: dev.caraalink.diagnostics.DiagnosticLogger,
    private val getChannel: () -> AaChannelSender?,
    val executor: ExecutorService = defaultTouchExecutor(),
) {

    fun sendTouch(pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) {
        val channel = getChannel() ?: return
        if (pointers.isEmpty()) return
        executor.execute {
            val touchEventWriter = AaProtobuf.Writer()
            for ((x, y, pointerId) in pointers) {
                val pointer = AaProtobuf.Writer().int(1, x).int(2, y).int(FIELD_POINTER_ID, pointerId).build()
                touchEventWriter.message(1, pointer)
            }

            val touchEvent = touchEventWriter
                .int(2, actionIndex)
                .int(FIELD_ACTION, action)
                .build()
            val report = AaProtobuf.Writer()
                .varint(1, System.nanoTime() / MICROS_PER_MILLI) // timestamp (us)
                .message(FIELD_TOUCH_EVENT, touchEvent)
                .build()
            runCatching {
                channel.sendChannelSpecific(AaServiceDiscovery.CHANNEL_INPUT_SOURCE, AaFraming.MSG_INPUT_REPORT, report)
            }.onFailure { android.util.Log.w("AaSessionProbe", "sendTouch failed", it) }
        }
    }

    fun sendTouch(x: Int, y: Int, action: Int, pointerId: Int = 0) {
        sendTouch(listOf(Triple(x, y, pointerId)), 0, action)
    }

    fun ping() {
        val channel = getChannel() ?: return
        runCatching { executor.execute { sendPing(channel) } }
    }

    fun sendPing(channel: AaChannelSender) {
        val ping = AaProtobuf.Writer().varint(1, System.currentTimeMillis() * MICROS_PER_MILLI).int(2, 0).build()
        runCatching { channel.sendControlEncrypted(AaFraming.MSG_PING_REQUEST, ping) }
            .onFailure { logger.log("proactive PING_REQUEST send failed: $it") }
    }

    fun shutdown() {
        executor.shutdownNow()
    }
}

private fun defaultTouchExecutor(): ExecutorService =
    Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
            r.run()
        }, "AaSessionProbe-touch").apply { isDaemon = true }
    }
