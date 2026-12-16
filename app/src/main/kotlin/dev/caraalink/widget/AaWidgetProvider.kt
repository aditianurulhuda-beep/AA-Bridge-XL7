package dev.caraalink.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.service.UsbLinkForegroundService
import dev.aditixl7.R

/** Widget 2×1 layar utama: kiri nyalakan/matikan AA Server, kanan sambungkan/putuskan link ke head unit. */
class AaWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_CLICK_SERVER -> handleClickServer(context)
            ACTION_CLICK_CONNECT -> handleClickConnect(context)
        }
    }

    /** Tombol kiri (AA Server): buka pengaturan Android Auto agar user dapat nyalakan/matikan server. */
    private fun handleClickServer(context: Context) {
        val opened = AndroidAutoServer.openSettings(context)
        if (!opened) {
            context.startActivity(
                Intent(context, dev.caraalink.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        WidgetUpdater.refreshAll(context)
    }

    /**
     * Tombol kanan (Connect/Disconnect): mulai atau hentikan LAN link ke head unit.
     *
     * Saat link aktif (STREAMING) atau upaya koneksi sedang berjalan
     * (SEARCHING/CONNECTING/RECONNECTING), tap menghentikan upaya tersebut
     * (ACTION_STOP). Selain itu, tap memulai LAN (ACTION_START_LAN).
     */
    private fun handleClickConnect(context: Context) {
        val snapshot = ConnectionStateHolder.snapshot
        val isActiveOrPending =
            snapshot.phase == ConnectionPhase.STREAMING ||
                snapshot.wireless in
                    listOf(
                        WirelessPhase.SEARCHING,
                        WirelessPhase.CONNECTING,
                        WirelessPhase.RECONNECTING,
                    )
        val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(
            if (isActiveOrPending) UsbLinkForegroundService.ACTION_STOP
            else UsbLinkForegroundService.ACTION_START_LAN,
        )
        context.startForegroundService(intent)
        WidgetUpdater.refreshAll(context)
    }

    companion object {
        private const val ACTION_CLICK_SERVER = "dev.caraalink.widget.action.CLICK_SERVER"
        private const val ACTION_CLICK_CONNECT = "dev.caraalink.widget.action.CLICK_CONNECT"

        private const val REQUEST_SERVER = 101
        private const val REQUEST_CONNECT = 102

        /** Membangun RemoteViews sesuai state terkini dan mempush ke satu instance widget. */
        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_aa_bridge)

            val serverRunning = AndroidAutoServer.isRunning()
            val snapshot = ConnectionStateHolder.snapshot

            // --- Kiri: AA Server ---
            views.setInt(
                R.id.btn_aa_server,
                "setBackgroundResource",
                if (serverRunning) R.drawable.widget_button_bg_primary
                else R.drawable.widget_button_bg_secondary,
            )
            views.setTextViewText(
                R.id.text_aa_server,
                if (serverRunning) context.getString(R.string.widget_aa_server_on)
                else context.getString(R.string.widget_aa_server_off),
            )

            // --- Kanan: Connect / Disconnect ---
            val isStreaming = snapshot.phase == ConnectionPhase.STREAMING
            val isSearching =
                snapshot.wireless in
                    listOf(WirelessPhase.SEARCHING, WirelessPhase.CONNECTING, WirelessPhase.RECONNECTING)

            val connectBgRes = when {
                isStreaming -> R.drawable.widget_button_bg_primary
                isSearching -> R.drawable.widget_button_bg_searching
                else -> R.drawable.widget_button_bg_secondary
            }
            views.setInt(R.id.btn_connect, "setBackgroundResource", connectBgRes)
            views.setTextViewText(
                R.id.text_connect,
                when {
                    isStreaming -> context.getString(R.string.widget_disconnect)
                    isSearching -> context.getString(R.string.widget_searching)
                    else -> context.getString(R.string.widget_connect)
                },
            )

            // --- PendingIntents ---
            val serverIntent = Intent(context, AaWidgetProvider::class.java).setAction(ACTION_CLICK_SERVER)
            views.setOnClickPendingIntent(
                R.id.btn_aa_server,
                PendingIntent.getBroadcast(context, REQUEST_SERVER, serverIntent, PendingIntent.FLAG_IMMUTABLE),
            )

            val connectIntent = Intent(context, AaWidgetProvider::class.java).setAction(ACTION_CLICK_CONNECT)
            views.setOnClickPendingIntent(
                R.id.btn_connect,
                PendingIntent.getBroadcast(context, REQUEST_CONNECT, connectIntent, PendingIntent.FLAG_IMMUTABLE),
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
