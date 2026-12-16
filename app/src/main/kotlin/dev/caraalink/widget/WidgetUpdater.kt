package dev.caraalink.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

/**
 * Memperbarui semua instance widget [AaWidgetProvider] agar refleksi state
 * terbaru (AA server ON/OFF, connect/disconnect).
 *
 * Dipanggil dari:
 * - [AaWidgetProvider] setelah tombol widget ditekan
 * - [dev.caraalink.service.UsbLinkForegroundService.onConnectionSnapshot] saat
 *   fase koneksi berubah
 */
object WidgetUpdater {
    fun refreshAll(context: Context) {
        AaWidgetProvider.refreshAll(context)
    }
}
