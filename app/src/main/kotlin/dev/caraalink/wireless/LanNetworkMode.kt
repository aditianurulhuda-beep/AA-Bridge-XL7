package dev.caraalink.wireless

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

/** Which network the phone is currently offering to / sharing with the head unit. */
enum class LanNetworkMode { HOTSPOT, WIFI, NONE }

/**
 * Single source of truth for LAN mode detection, shared by [LanLink]
 * (which needs it to pick the subnet base) and the UI (which needs it for
 * gating and guidance). Mirrors the rule `LanLink` always used: the phone
 * hosts the network when a wlan/ap interface has an address but Wi-Fi is
 * not the active transport.
 */
object LanNetworkModeDetector {

    fun detect(context: Context): LanNetworkMode {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val wifiActive = cm?.activeNetwork?.let {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } == true
        return resolve(hasWlanAddress(), wifiActive)
    }

    internal fun resolve(wlanAddressPresent: Boolean, wifiActive: Boolean): LanNetworkMode = when {
        wifiActive -> LanNetworkMode.WIFI
        wlanAddressPresent -> LanNetworkMode.HOTSPOT
        else -> LanNetworkMode.NONE
    }

    private fun hasWlanAddress(): Boolean = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.name.startsWith("wlan") || it.name.startsWith("ap") }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .any { !it.isLoopbackAddress && !it.isLinkLocalAddress }
    }.getOrDefault(false)
}
