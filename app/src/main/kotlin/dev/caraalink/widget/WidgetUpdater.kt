package dev.caraalink.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

/**
 * Memperbarui semua instance widget [AaServerWidgetProvider] dan
 * [AaConnectWidgetProvider] agar refleksi state terbaru (AA server ON/OFF,
 * connect/disconnect).
 *
 * Dipanggil dari:
 * - [AaServerWidgetProvider] / [AaConnectWidgetProvider] setelah tombol widget ditekan
 * - `UsbLinkForegroundService.onConnectionSnapshot` saat fase atau fase wireless koneksi berubah
 */
object WidgetUpdater {
    fun refreshAll(context: Context) {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        refresh(context, appWidgetManager, AaServerWidgetProvider::class.java) { id ->
            AaServerWidgetProvider.updateAppWidget(context, appWidgetManager, id)
        }
        refresh(context, appWidgetManager, AaConnectWidgetProvider::class.java) { id ->
            AaConnectWidgetProvider.updateAppWidget(context, appWidgetManager, id)
        }
    }

    private fun refresh(
        context: Context,
        appWidgetManager: AppWidgetManager,
        provider: Class<*>,
        update: (Int) -> Unit,
    ) {
        val ids = appWidgetManager.getAppWidgetIds(ComponentName(context, provider))
        for (id in ids) update(id)
    }
}
