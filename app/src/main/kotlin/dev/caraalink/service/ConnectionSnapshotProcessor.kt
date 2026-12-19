package dev.caraalink.service

import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase


/**
 * Hasil evaluasi satu [ConnectionSnapshot]: efek sampingan yang harus dieksekusi
 * oleh pemanggil (service), plus nilai baru untuk flag usb-metrics armed.
 *
 * Kelas ini sengaja tidak tahu tentang Android Context, Handler, atau Service —
 * hanya mengembalikan data. Dengan demikian state-machine fase koneksi dapat
 * diuji secara terisolasi tanpa Robolectric.
 */
data class ConnectionSnapshotEffects(
    /** Post WirelessSessionController.onWirelessStreaming on the main handler. */
    var notifyWirelessStreaming: Boolean = false,
    /** Reset the transport reconnect scheduler (any link reached STREAMING). */
    var resetReconnectScheduler: Boolean = false,
    /** Record that a car has been connected once (any link reached STREAMING). */
    var setCarConnectedOnce: Boolean = false,
    /** Record a USB streaming success (cable STREAMING while armed). */
    var recordUsbStreaming: Boolean = false,
    /** Refresh the home-screen widget (phase or wireless phase changed). */
    var refreshWidget: Boolean = false,
)

/**
 * Proses satu [ConnectionSnapshot] terhadap fase sebelumnya dan mengembalikan
 * efek sampingan yang harus dieksekusi oleh layanan pemanggil.
 *
 * State usb-metrics armed dipertahankan oleh pemanggil (service) dan diteruskan
 * ke sini; nilai baru dikembalikan bersama [ConnectionSnapshotEffects].
 */
class ConnectionSnapshotProcessor {
    fun process(
        snapshot: ConnectionSnapshot,
        previousPhase: ConnectionPhase?,
        previousWireless: WirelessPhase?,
        usbMetricsArmed: Boolean,
    ): Pair<ConnectionSnapshotEffects, Boolean> {
        val effects = ConnectionSnapshotEffects()
        var newArmed = usbMetricsArmed

        // Edge-triggered: wireless budget refill fires only on the transition
        // into STREAMING with WIRELESS link (not on every STREAMING snapshot).
        val isWirelessStreamingTransition =
            previousPhase != ConnectionPhase.STREAMING &&
            snapshot.phase == ConnectionPhase.STREAMING &&
            snapshot.link == CarLink.WIRELESS &&
            snapshot.wireless != WirelessPhase.IDLE
        if (isWirelessStreamingTransition) {
            effects.notifyWirelessStreaming = true
        }

        // Edge-triggered: arm USB metrics when transitioning from a non-STREAMING
        // cable snapshot to a STREAMING cable snapshot.
        val wasCableNonStreaming = snapshot.link == CarLink.CABLE &&
            previousPhase != ConnectionPhase.STREAMING
        val isCableStreaming = snapshot.link == CarLink.CABLE &&
            snapshot.phase == ConnectionPhase.STREAMING

        if (wasCableNonStreaming) {
            newArmed = true
        }

        // Phase-only effects: run for ANY link that reaches STREAMING (cable or wireless).
        if (snapshot.phase == ConnectionPhase.STREAMING) {
            effects.resetReconnectScheduler = true
            effects.setCarConnectedOnce = true
        }

        // Cable-only metrics bookkeeping.
        if (isCableStreaming && newArmed) {
            effects.recordUsbStreaming = true
            newArmed = false
        }

        // Refresh home-screen widget when connection phase or wireless phase changes.
        if (previousPhase != snapshot.phase || previousWireless != snapshot.wireless) {
            effects.refreshWidget = true
        }

        return effects to newArmed
    }
}
