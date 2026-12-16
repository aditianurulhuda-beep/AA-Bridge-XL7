package dev.caraalink.widget

import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.service.UsbLinkForegroundService

/**
 * Hasil pemetaan logis [ConnectionSnapshot] ke tampilan widget 2×1.
 * Tanpa dependensi Android/resource sehingga dapat diuji secara terisolasi.
 */
data class WidgetState(
    /** Fase koneksi yang ditombol kanan. */
    val connectPhase: ConnectPhase,
    /** Aksi yang akan dikirim saat tombol kanan ditekan. */
    val connectAction: String,
)

/** Fase tombol kanan widget. */
enum class ConnectPhase {
    /** Link aktif (STREAMING) — tampilkan "Disconnect", bg primary. */
    CONNECTED,
    /** Upaya koneksi sedang berjalan (SEARCHING/CONNECTING/RECONNECTING) — tampilkan "Searching…", bg searching. */
    SEARCHING,
    /** Tidak ada link aktif — tampilkan "Connect", bg secondary. */
    DISCONNECTED,
}

/**
 * Memetakan [ConnectionSnapshot] ke [WidgetState].
 *
 * Aturan tombol kanan:
 * - Jika AA server belum aktif → DISCONNECTED (aksi START_LAN), jangan pernah
 *   menunjukkan SEARCHING/CONNECTED meski wireless phase sedang mencari.
 * - Jika AA server aktif:
 *   - phase == STREAMING → CONNECTED (aksi STOP)
 *   - wireless ∈ {SEARCHING, CONNECTING, RECONNECTING} → SEARCHING (aksi STOP)
 *   - Selain itu → DISCONNECTED (aksi START_LAN)
 *
 * Tombol kiri (AA Server) selalu sama: teks "AA Server", bg primary, redirect ke pengaturan Android Auto.
 */
object WidgetStateMapper {
    fun from(snapshot: ConnectionSnapshot, serverRunning: Boolean): WidgetState {
        // Jika AA server belum aktif, tidak bisa connect ke head unit.
        // Jangan pernah menunjukkan SEARCHING/CONNECTED agar tidak menyesatkan user.
        if (!serverRunning) {
            return WidgetState(
                connectPhase = ConnectPhase.DISCONNECTED,
                connectAction = UsbLinkForegroundService.ACTION_START_LAN,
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
        }

        return WidgetState(connectPhase = connectPhase, connectAction = connectAction)
    }
}
