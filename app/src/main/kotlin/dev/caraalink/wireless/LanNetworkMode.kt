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
        return resolve(wlanAddress() != null, wifiActive)
    }

    /**
     * Stable identity of the current LAN: mode plus the gateway (Wi-Fi) or
     * the phone's own AP address (hotspot). Standby compares this against
     * the signature of the last successful connection so it only fires on
     * the network that actually carried the car before.
     */
    fun signature(context: Context): String {
        val mode = detect(context)
        return resolveSignature(mode, gatewayAddress(context, mode))
    }

    internal fun resolveSignature(mode: LanNetworkMode, gateway: String?): String =
        "${mode.name}|${gateway.orEmpty()}"

    /** The gateway for Wi-Fi mode, or the phone's AP address in hotspot mode. */
    fun gatewayAddress(context: Context, mode: LanNetworkMode = detect(context)): String? = when (mode) {
        LanNetworkMode.HOTSPOT -> wlanAddress()
        LanNetworkMode.WIFI -> wifiGateway(context)
        LanNetworkMode.NONE -> null
    }

    /**
     * The Wi-Fi gateway, from the default route first and `dhcpInfo` second
     * (the same sources `LanLink` uses). The phone's own DHCP address is
     * deliberately not a fallback: it changes per lease, so a signature
     * built on it could never match the next drive. Networks where no
     * gateway can be determined simply never match a saved signature —
     * standby stays conservative there.
     */
    @Suppress("DEPRECATION")
    private fun wifiGateway(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val fromDefaultRoute = runCatching {
            val props = cm?.activeNetwork?.let { cm.getLinkProperties(it) }
            val gateway = props?.routes?.firstOrNull { it.isDefaultRoute }?.gateway
            (gateway as? Inet4Address)?.hostAddress
        }.getOrNull()
        validGateway(fromDefaultRoute)?.let { return it }
        val dhcpGateway = runCatching {
            val gateway = context.getSystemService(android.net.wifi.WifiManager::class.java)
                ?.dhcpInfo?.gateway
            if (gateway == null || gateway == 0) null else gatewayIntToIpv4(gateway)
        }.getOrNull()
        return validGateway(dhcpGateway)
    }

    internal fun validGateway(ip: String?): String? =
        ip?.trim()?.takeIf { it.isNotBlank() && it != UNSPECIFIED_IPV4 }

    private fun gatewayIntToIpv4(gateway: Int): String =
        "${gateway and IPV4_BYTE_MASK}." +
            "${(gateway shr IPV4_SHIFT_SECOND) and IPV4_BYTE_MASK}." +
            "${(gateway shr IPV4_SHIFT_THIRD) and IPV4_BYTE_MASK}." +
            "${(gateway shr IPV4_SHIFT_FOURTH) and IPV4_BYTE_MASK}"

    private const val UNSPECIFIED_IPV4 = "0.0.0.0"
    private const val IPV4_BYTE_MASK = 0xFF
    private const val IPV4_SHIFT_SECOND = 8
    private const val IPV4_SHIFT_THIRD = 16
    private const val IPV4_SHIFT_FOURTH = 24

    internal fun resolve(wlanAddressPresent: Boolean, wifiActive: Boolean): LanNetworkMode = when {
        wifiActive -> LanNetworkMode.WIFI
        wlanAddressPresent -> LanNetworkMode.HOTSPOT
        else -> LanNetworkMode.NONE
    }

    private fun wlanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.name.startsWith("wlan") || it.name.startsWith("ap") }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }.getOrNull()
}
