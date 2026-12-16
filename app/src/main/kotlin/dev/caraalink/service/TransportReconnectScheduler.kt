package dev.caraalink.service

import android.hardware.usb.UsbAccessory
import android.os.Handler
import android.util.Log
import dev.caraalink.link.QdTransport

/**
 * Retries a cable session after a transport read/write failure.
 *
 * Confirmed from real logs (chatgpt-status.md "EIO" findings): the Mirror
 * transport dies with "read failed: EIO" after sustained use, at a different
 * request count every time -- not a fixed timeout or counter, looks like
 * CarbitLink itself dropping the link. Reusing the already-granted
 * [UsbAccessory] avoids re-triggering Android's accessory chooser. Capped and
 * backed off so a permanently-dead link still gives up instead of retrying
 * forever.
 */
internal class TransportReconnectScheduler(
    private val handler: Handler,
    private val isStopping: () -> Boolean,
    private val onRetry: (UsbAccessory) -> Unit,
    private val onGiveUp: () -> Unit,
) {
    private var attempts = 0
    private var runnable: Runnable? = null

    /** Cancels any pending retry and clears the backoff/attempt state. */
    fun reset() {
        cancel()
        attempts = 0
    }

    /** Cancels any pending retry without clearing the attempt count. */
    fun cancel() {
        runnable?.let { handler.removeCallbacks(it) }
        runnable = null
    }

    fun schedule(accessory: UsbAccessory) {
        val qd = accessory.manufacturer == QdTransport.MANUFACTURER
        // QDLink keeps trying while plugged in; an unplug still stops the service through detachReceiver.
        if (!qd && attempts >= MAX_ATTEMPTS) {
            Log.w(TAG, "scheduleTransportReconnect: giving up after $attempts attempts")
            onGiveUp()
            return
        }
        attempts++
        val delayMs = delayMsFor(qd, attempts)
        Log.i(TAG, "scheduleTransportReconnect: attempt $attempts in ${delayMs}ms")
        val r = Runnable {
            runnable = null
            if (!isStopping()) onRetry(accessory)
        }
        runnable = r
        handler.postDelayed(r, delayMs)
    }

    internal companion object {
        private const val TAG = "TransportReconnect"
        private const val MAX_ATTEMPTS = 4
        private const val BASE_DELAY_MS = 2_000L

        /**
         * QDLink ignores a cable session within 6 s of the last one (Shams-eldin's Emgrand Auto,
         * from QDLink's code).
         */
        private val QD_DELAYS_MS = longArrayOf(6_000, 6_000, 10_000, 30_000, 60_000)

        /** Delay before reconnect attempt [attempt] (1-based). */
        internal fun delayMsFor(qd: Boolean, attempt: Int): Long =
            if (qd) QD_DELAYS_MS[minOf(attempt, QD_DELAYS_MS.size) - 1]
            else BASE_DELAY_MS * (1L shl (attempt - 1))
    }
}
