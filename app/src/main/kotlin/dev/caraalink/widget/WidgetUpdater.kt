package dev.caraalink.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import dev.caraalink.service.UsbLinkForegroundService

/**
 * Memperbarui semua instance widget [AaWidgetProvider] agar refleksi state
 * terbaru (AA server ON/OFF, connect/disconnect).
 *
 * Dipanggil dari:
 * - [AaWidgetProvider] setelah tombol widget ditekan
 * - [UsbLinkForegroundService.onConnectionSnapshot] saat
 *   fase atau fase wireless koneksi berubah
 */
object WidgetUpdater {
    fun refreshAll(context: Context) {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, AaWidgetProvider::class.java)
        val ids = appWidgetManager.getAppWidgetIds(component)
        for (id in ids) {
            AaWidgetProvider.updateAppWidget(context, appWidgetManager, id)
        }
    }
}
