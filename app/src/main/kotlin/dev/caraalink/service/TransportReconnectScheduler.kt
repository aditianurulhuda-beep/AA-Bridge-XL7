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
    private var policy: ReconnectPolicy? = null
    private var runnable: Runnable? = null

    /** Cancels any pending retry and clears the backoff/attempt state. */
    fun reset() {
        cancel()
        policy?.reset()
    }

    /** Cancels any pending retry without clearing the attempt count. */
    fun cancel() {
        runnable?.let { handler.removeCallbacks(it) }
        runnable = null
    }

    fun schedule(accessory: UsbAccessory) {
        val qd = accessory.manufacturer == QdTransport.MANUFACTURER
        val desired = if (qd) ReconnectKind.CABLE_QD else ReconnectKind.CABLE
        // The cable link type is stable for a service lifetime; recreate the
        // policy (and its budget) only if that invariant ever breaks.
        if (policy?.kind != desired) {
            cancel()
            policy = ReconnectPolicy(desired)
        }
        val current = policy ?: return
        val attempt = current.nextAttempt() ?: run {
            Log.w(TAG, "scheduleTransportReconnect: giving up after ${current.attempts} attempts")
            onGiveUp()
            return
        }
        val delayMs = current.delayFor(attempt)
        Log.i(TAG, "scheduleTransportReconnect: attempt $attempt in ${delayMs}ms")
        val r = Runnable {
            runnable = null
            if (!isStopping()) onRetry(accessory)
        }
        runnable = r
        handler.postDelayed(r, delayMs)
    }

    internal companion object {
        private const val TAG = "TransportReconnect"
    }
}
