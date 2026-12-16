package dev.caraalink.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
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

    /** Dibuka saat tombol kiri (AA Server) ditekan: buka pengaturan Android Auto agar user dapat nyalakan/matikan server. */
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

    /** Dibuka saat tombol kanan (Connect/Disconnect) ditekan: mulai atau hentikan LAN link ke head unit. */
    private fun handleClickConnect(context: Context) {
        val snapshot = ConnectionStateHolder.snapshot
        val isConnected = snapshot.phase == ConnectionPhase.STREAMING
        val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(
            if (isConnected) UsbLinkForegroundService.ACTION_STOP
            else UsbLinkForegroundService.ACTION_START_LAN,
        )
        context.startForegroundService(intent)
        WidgetUpdater.refreshAll(context)
    }

    /** Membangun RemoteViews sesuai state terkini dan mempush ke semua instance widget. */
    fun updateAppWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_aa_bridge)

        val serverRunning = AndroidAutoServer.isRunning()
        val snapshot = ConnectionStateHolder.snapshot

        // --- Kiri: AA Server ---
        val serverBg = if (serverRunning) R.color.caraalink_primary else R.color.caraalink_text_secondary
        views.setInt(R.id.btn_aa_server, "setBackgroundColor",
            ContextCompat.getColor(context, serverBg))
        views.setTextViewText(R.id.text_aa_server,
            if (serverRunning) context.getString(R.string.widget_aa_server_on)
            else context.getString(R.string.widget_aa_server_off))

        // --- Kanan: Connect / Disconnect ---
        val connectBg = when {
            snapshot.phase == ConnectionPhase.STREAMING -> R.color.caraalink_primary
            snapshot.wireless in
                listOf(WirelessPhase.SEARCHING, WirelessPhase.CONNECTING,
                    WirelessPhase.RECONNECTING) -> R.color.caraalink_text_secondary
            else -> R.color.caraalink_text_secondary
        }
        views.setInt(R.id.btn_connect, "setBackgroundColor",
            ContextCompat.getColor(context, connectBg))
        views.setTextViewText(R.id.text_connect, when {
            snapshot.phase == ConnectionPhase.STREAMING ->
                context.getString(R.string.widget_disconnect)
            snapshot.wireless in
                listOf(WirelessPhase.SEARCHING, WirelessPhase.CONNECTING,
                    WirelessPhase.RECONNECTING) ->
                context.getString(R.string.widget_searching)
            else -> context.getString(R.string.widget_connect)
        })

        // --- PendingIntents ---
        val serverIntent = Intent(context, AaWidgetProvider::class.java).setAction(ACTION_CLICK_SERVER)
        views.setOnClickPendingIntent(R.id.btn_aa_server,
            PendingIntent.getBroadcast(context, REQUEST_SERVER, serverIntent, PendingIntent.FLAG_IMMUTABLE))

        val connectIntent = Intent(context, AaWidgetProvider::class.java).setAction(ACTION_CLICK_CONNECT)
        views.setOnClickPendingIntent(R.id.btn_connect,
            PendingIntent.getBroadcast(context, REQUEST_CONNECT, connectIntent, PendingIntent.FLAG_IMMUTABLE))

        appWidgetManager.updateAppWidget(appWidgetId, views)
    }

    companion object {
        /** Memperbarui semua instance widget (dipanggil WidgetUpdater dan UsbLinkForegroundService). */
        fun refreshAll(context: Context) {
            WidgetUpdater.refreshAll(context)
        }
    }
}

private const val ACTION_CLICK_SERVER = "dev.caraalink.widget.action.CLICK_SERVER"
private const val ACTION_CLICK_CONNECT = "dev.caraalink.widget.action.CLICK_CONNECT"
private const val REQUEST_SERVER = 101
private const val REQUEST_CONNECT = 102
