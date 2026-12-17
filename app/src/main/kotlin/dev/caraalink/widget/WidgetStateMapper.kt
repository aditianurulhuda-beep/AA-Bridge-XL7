package dev.caraalink.widget

import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.service.UsbLinkForegroundService

/**
 * Hasil pemetaan logis [ConnectionSnapshot] ke tampilan widget Connect.
 * Tanpa dependensi Android/resource sehingga dapat diuji secara terisolasi.
 */
data class WidgetState(
    /** Fase tombol kanan widget. */
    val connectPhase: ConnectPhase,
    /** Apakah tombol kanan dapat ditekan (false = AA server belum aktif). */
    val connectEnabled: Boolean,
    /** Aksi yang akan dikirim saat tombol kanan ditekan (null jika disabled). */
    val connectAction: String?,
)

/** Fase tombol kanan widget. */
enum class ConnectPhase {
    /** Link aktif (STREAMING) — tampilkan "Disconnect", bg primary. */
    CONNECTED,
    /** Upaya koneksi sedang berjalan (SEARCHING/CONNECTING/RECONNECTING) — tampilkan "Searching…", bg searching. */
    SEARCHING,
    /** Tidak ada link aktif — tampilkan "Connect", bg secondary. */
    DISCONNECTED,
    /** AA server belum aktif — tombol tidak dapat ditekan, bg disabled. */
    DISABLED,
}

/**
 * Memetakan [ConnectionSnapshot] ke [WidgetState].
 *
 * Aturan tombol kanan:
 * - Jika AA server belum aktif → DISABLED (aksi null, bg disabled). Tombol
 *   tidak dapat memicu koneksi karena server belum siap.
 * - Jika AA server aktif:
 *   - phase == STREAMING → CONNECTED (aksi STOP)
 *   - wireless ∈ {SEARCHING, CONNECTING, RECONNECTING} → SEARCHING (aksi STOP)
 *   - Selain itu → DISCONNECTED (aksi START_LAN)
 *
 * Tombol kiri (AA Server) selalu sama: teks "AA Server", bg primary, redirect ke pengaturan Android Auto.
 */
object WidgetStateMapper {
    fun from(snapshot: ConnectionSnapshot, serverRunning: Boolean): WidgetState {
        // Jika AA server belum aktif, tombol connect tidak dapat ditekan.
        if (!serverRunning) {
            return WidgetState(
                connectPhase = ConnectPhase.DISABLED,
                connectEnabled = false,
                connectAction = null,
            )
        }

        val isStreaming = snapshot.phase == ConnectionPhase.STREAMING
        val isSearching =
            snapshot.wireless in
                listOf(WirelessPhase.SEARCHING, WirelessPhase.CONNECTING, WirelessPhase.RECONNECTING)

        val connectPhase = when {
            isStreaming -> ConnectPhase.CONNECTED
            isSearching -> ConnectPhase.SEARCHING
            else -> ConnectPhase.DISCONNECTED
        }

        val connectAction = when (connectPhase) {
            ConnectPhase.CONNECTED, ConnectPhase.SEARCHING -> UsbLinkForegroundService.ACTION_STOP
            ConnectPhase.DISCONNECTED -> UsbLinkForegroundService.ACTION_START_LAN
            ConnectPhase.DISABLED -> null
        }

        return WidgetState(
            connectPhase = connectPhase,
            connectEnabled = true,
            connectAction = connectAction,
        )
    }
}
