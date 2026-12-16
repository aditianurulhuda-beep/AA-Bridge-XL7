package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings

/** How long a deep-link CONNECT stays actionable after it arrives. */
internal const val CONNECT_COMMAND_TTL_MS = 120_000L

/** True when a deep-link command aged [ageMs] is still fresh enough to honor. */
internal fun shouldHonorConnectCommand(ageMs: Long, ttlMs: Long = CONNECT_COMMAND_TTL_MS): Boolean =
    ageMs in 0..ttlMs

/** Wireless phases during which a deep-link CONNECT must be dropped, not queued. */
internal val CONNECT_BUSY_PHASES = setOf(
    WirelessPhase.SEARCHING,
    WirelessPhase.CONNECTING,
    WirelessPhase.RECONNECTING,
)

/** The override wins; AUTO follows the live link (cable wins only when actually on cable). */
internal fun resolveConnectionMode(
    override: AppSettings.ConnectionMode,
    link: CarLink,
): AppSettings.ConnectionMode = when (override) {
    AppSettings.ConnectionMode.AUTO ->
        if (link == CarLink.CABLE) AppSettings.ConnectionMode.USB else AppSettings.ConnectionMode.WIRELESS
    else -> override
}

/**
 * LAN mode: phone and head unit on the same Wi-Fi network (home router,
 * hotspot, MiFi). The car's IP changes per network, so it is discovered each
 * time instead of remembered.
 */
fun startLan(context: Context) {
    context.startForegroundService(
        Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_LAN),
    )
}

internal fun stopLink(context: Context) {
    val intent = Intent(context, UsbLinkForegroundService::class.java)
        .setAction(UsbLinkForegroundService.ACTION_STOP)
    context.startService(intent)
}

/** Opens the system settings for one guided-flow step; false when nothing could be opened. */
internal fun openPrereqSettings(step: PrereqStep, context: Context): Boolean = when (step) {
    PrereqStep.SERVER -> AndroidAutoServer.openSettings(context)
    PrereqStep.NETWORK -> {
        AppSettings.openHotspotSettings(context)
        true
    }
    PrereqStep.BLUETOOTH -> {
        AppSettings.openBluetoothSettings(context)
        true
    }
}
