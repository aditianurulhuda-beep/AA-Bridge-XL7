package dev.caraalink.settings

import dev.aditixl7.BuildConfig
import dev.caraalink.diagnostics.logSwallowedFailure
import dev.caraalink.wireless.RememberedCar
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.provider.Settings
import android.util.Log
import androidx.preference.PreferenceManager

/**
 * Typed reads over the preferences declared in res/xml/root_preferences.xml.
 * Nothing in the capture/protocol pipeline consumes these yet — they're wired
 * up as that code lands (see claude/roadmap.md Phase 2/3). Keys here must
 * stay in sync with root_preferences.xml.
 */
object AppSettings {

    enum class ResolutionMode { AUTO, CUSTOM }
    enum class UsbRoleOverride { AUTO, FORCE_ACCESSORY, FORCE_HOST }
    enum class AaAudioRoute { BT_PREFERRED, DEVICE_ONLY, PHONE_DIRECT }
    enum class CarOrientation { AUTO, LANDSCAPE, PORTRAIT }
    enum class AaFillMode { FIT, FILL }

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun setupComplete(context: Context): Boolean = prefs(context).getBoolean("setup_complete", false)
    fun setSetupComplete(context: Context, value: Boolean) = prefs(context).edit().putBoolean("setup_complete", value).apply()
    fun devModeConfirmed(context: Context): Boolean = prefs(context).getBoolean("dev_mode_confirmed", false)
    fun setDevModeConfirmed(context: Context, value: Boolean) = prefs(context).edit().putBoolean("dev_mode_confirmed", value).apply()
    fun carConnectedOnce(context: Context): Boolean = prefs(context).getBoolean("car_connected_once", false)
    fun setCarConnectedOnce(context: Context) = prefs(context).edit().putBoolean("car_connected_once", true).apply()

    fun supportHelped(context: Context): Boolean = prefs(context).getBoolean("support_helped", false)
    fun setSupportHelped(context: Context) = prefs(context).edit().putBoolean("support_helped", true).apply()
    fun supported(context: Context): Boolean = prefs(context).getBoolean("support_supported", false)
    fun setSupported(context: Context) = prefs(context).edit().putBoolean("support_supported", true).apply()
    fun supportPopupShownAt(context: Context): Long = prefs(context).getLong("support_popup_shown_at", 0L)
    fun setSupportPopupShownAt(context: Context, at: Long) = prefs(context).edit().putLong("support_popup_shown_at", at).apply()
    fun supportCarPageShownAt(context: Context): Long = prefs(context).getLong("support_car_page_shown_at", 0L)
    fun setSupportCarPageShownAt(context: Context, at: Long) = prefs(context).edit().putLong("support_car_page_shown_at", at).apply()

    /** Developer tools: as if Android Auto just worked and no ask was ever shown. */
    fun resetSupportAsks(context: Context) = prefs(context).edit()
        .putBoolean("support_helped", true).putBoolean("support_supported", false)
        .putLong("support_popup_shown_at", 0L).putLong("support_car_page_shown_at", 0L).apply()

    fun wirelessCar(context: Context): RememberedCar? {
        val p = prefs(context)
        val address = p.getString("wireless_car_address", null) ?: return null
        return RememberedCar(p.getString("wireless_car_name", null) ?: address, address)
    }

    fun setWirelessCar(context: Context, car: RememberedCar?) = prefs(context).edit()
        .putString("wireless_car_name", car?.name).putString("wireless_car_address", car?.address).apply()

    /**
     * LAN mode: the head unit and the phone share an ordinary Wi-Fi network
     * (home router, hotspot, MiFi) instead of using Wi-Fi Direct. The car's IP
     * changes per network, so every start discovers it again rather than
     * remembering an address.
     */
    /** LAN mode is chosen explicitly via the LAN button. Auto-connect on app open
     * stays with Wi-Fi Direct's remembered car to avoid session churn while the
     * driver is still setting up a hotspot. */
    fun lanMode(context: Context): Boolean = prefs(context).getBoolean("wireless_lan_mode", false)
    fun setLanMode(context: Context, value: Boolean) = prefs(context).edit().putBoolean("wireless_lan_mode", value).apply()

    fun resolutionMode(context: Context): ResolutionMode =
        when (prefs(context).getString("video_resolution_mode", "auto")) {
            "custom" -> ResolutionMode.CUSTOM
            else -> ResolutionMode.AUTO
        }

    /** Only meaningful when [resolutionMode] is CUSTOM; null falls back to AUTO behavior. */
    fun customResolution(context: Context): Pair<Int, Int>? {
        val w = prefs(context).getString("video_resolution_custom_width", null)?.toIntOrNull()
        val h = prefs(context).getString("video_resolution_custom_height", null)?.toIntOrNull()
        return if (w != null && h != null) w to h else null
    }

    /**
     * Shape of the actual head unit panel -- picks which AA resolution set
     * is valid. Defaults to AUTO, which goes by what the car itself reported
     * in its `CONFIG_CAPTURE` ([dev.caraalink.link.CarScreenInfo]); the
     * manual landscape/portrait options stay for when that hasn't happened
     * yet (e.g. the on-phone preview before ever connecting to a car) or the
     * car is wrong/unavailable.
     */
    fun carOrientation(context: Context): CarOrientation =
        when (prefs(context).getString("car_orientation", "auto")) {
            "landscape" -> CarOrientation.LANDSCAPE
            "portrait" -> CarOrientation.PORTRAIT
            else -> CarOrientation.AUTO
        }

    fun frameRate(context: Context): Int =
        prefs(context).getString("video_frame_rate", "30")?.toIntOrNull() ?: 30

    fun videoBitrateKbps(context: Context): Int =
        prefs(context).getString("video_bitrate_kbps", "6000")?.toIntOrNull() ?: 6000

    /**
     * Auto-detect replicates the exact formula CarDisplay.attach() already
     * uses for the car's own virtual display -- scaled off the video's own
     * [width]x[height], not the phone's screen density (that sized the car
     * home screen correctly; the phone's own density has nothing to do with
     * how big things render on the car's panel). Manual is a straight AA
     * `density` value.
     */
    fun videoDpi(context: Context, width: Int, height: Int): Int {
        if (videoDpiAuto(context)) {
            return (minOf(width, height) / 720f * 213).toInt().coerceIn(120, 320)
        }
        return manualVideoDpi(context)
    }

    /** True if the auto-DPI formula is in use; false means a manual value was set. */
    fun videoDpiAuto(context: Context): Boolean = prefs(context).getBoolean("video_dpi_auto", true)

    fun manualVideoDpi(context: Context): Int =
        prefs(context).getString("video_dpi_manual", "160")?.toIntOrNull() ?: 160

    fun audioSampleRateHz(context: Context): Int =
        prefs(context).getString("audio_sample_rate", "48000")?.toIntOrNull() ?: 48000

    fun audioStereo(context: Context): Boolean =
        prefs(context).getBoolean("audio_stereo", true)

    fun autoReconnectUsb(context: Context): Boolean =
        prefs(context).getBoolean("auto_reconnect_usb", true)

    /** Debug-only. USB role is CONFIRMED (phone = accessory) — see claude/roadmap.md. */
    fun usbRoleOverride(context: Context): UsbRoleOverride =
        when (prefs(context).getString("usb_role_override", "auto")) {
            "accessory" -> UsbRoleOverride.FORCE_ACCESSORY
            "host" -> UsbRoleOverride.FORCE_HOST
            else -> UsbRoleOverride.AUTO
        }

    fun verboseLogging(context: Context): Boolean =
        prefs(context).getBoolean("debug_verbose_logging", false)

    fun debugOverlay(context: Context): Boolean =
        prefs(context).getBoolean("debug_overlay", false)

    fun autoSaveCrashLog(context: Context): Boolean =
        prefs(context).getBoolean("auto_save_crash_log", true)

    /**
     * When on (default), `AaServiceDiscovery.configFromSettings()` computes
     * `width_margin`/`height_margin` automatically from the car's real
     * reported screen size (CarScreenInfo) vs. the chosen AA resolution's
     * aspect ratio, instead of leaving it at 0 (plain letterbox/pillarbox)
     * or requiring a manually-typed debug value. The per-side-vs-total
     * semantics of the wire field are still unconfirmed (claude/roadmap.md)
     * -- turn this off if a live test shows the crop going the wrong way.
     */
    fun aaAutoCrop(context: Context): Boolean =
        prefs(context).getBoolean("aa_auto_crop", true)

    /**
     * Separate from Custom resolution (which is an exact owner-typed WxH):
     * a one-tap "send AA a smaller frame" toggle. AA's own adaptive bitrate
     * is out of our control (confirmed: no bitrate field in its
     * VideoConfiguration proto at all -- see AaServiceDiscovery docs), so
     * the one lever left for blockiness is fewer pixels per frame at the
     * same bitrate. Only applies to the plain auto-resolution path --
     * Custom resolution still wins outright when it's set.
     */
    fun videoDownscale720p(context: Context): Boolean =
        prefs(context).getBoolean("video_downscale_720p", true)

    /** Moves every install once onto 720p at 30 fps, which tested much faster than 1080p at 60. */
    fun applyFastVideoDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("fast_video_defaults", false)) return
        p.edit().putBoolean("video_downscale_720p", true).putString("video_frame_rate", "30")
            .putBoolean("fast_video_defaults", true).apply()
    }

    /** XL7 head unit is 800x480 (WVGA); prefer native 800x480 at 30 fps over 720p. */
    fun applyXl7VideoDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("xl7_video_defaults", false)) return
        p.edit().putBoolean("video_downscale_720p", false).putString("video_frame_rate", "30")
            .putBoolean("xl7_video_defaults", true).apply()
    }

    /**
     * AA only offers 9 fixed resolutions (see AaServiceDiscovery), none of
     * which matches CarbitLink's own 2.67:1 panel (confirmed: 1920x720) --
     * so AA's video can never exactly fill that screen no matter which of
     * the 9 is picked. FIT (default) letterboxes/pillarboxes so nothing is
     * ever cropped; FILL scales up to cover the whole panel at the cost of
     * clipping some of AA's UI off the top/bottom or sides.
     */
    fun aaFillMode(context: Context): AaFillMode =
        when (prefs(context).getString("aa_fill_mode", "fit")) {
            "fill" -> AaFillMode.FILL
            else -> AaFillMode.FIT
        }

    fun aaAudioRoute(context: Context): AaAudioRoute =
        when (prefs(context).getString("aa_audio_route", "phone_direct")) {
            "device_only" -> AaAudioRoute.DEVICE_ONLY
            "bt_preferred" -> AaAudioRoute.BT_PREFERRED
            else -> AaAudioRoute.PHONE_DIRECT
        }

    /**
     * Keep the phone's music app in charge of media keys. When AA advertises
     * media playback/browser services it can take over Android's active media
     * session, which makes steering-wheel AVRCP next/previous go to AA instead
     * of the music app. Turning this on omits those two services.
     */
    fun keepPhoneMusicControl(context: Context): Boolean =
        prefs(context).getBoolean("aa_phone_music_control", false)

    fun updateAutoCheck(context: Context): Boolean =
        prefs(context).getBoolean("update_auto_check", true)

    fun changelogLastSeenVersion(context: Context): String =
        prefs(context).getString("changelog_last_seen_version", "") ?: ""

    fun setChangelogLastSeenVersion(context: Context, value: String) =
        prefs(context).edit().putString("changelog_last_seen_version", value).apply()
    /** True when the phone is acting as a Wi-Fi hotspot / access point. */
    @Suppress("DEPRECATION")
    fun isHotspotEnabled(context: Context): Boolean {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        // Try the known hidden APIs first; OEMs rename/remove them, so fall
        // through to interface-based detection instead of returning false.
        if (wifi != null) {
            val reflected = tryReflectionHotspot(wifi)
            if (reflected != null) return reflected
            Log.w("AppSettings", "isHotspotEnabled: no usable reflection method")
        }
        // Fallback: a phone hotspot exposes an ap*/wlan interface with an IP
        // even when the WifiManager hidden API is unavailable (MIUI/Android 14+).
        return detectHotspotViaInterfaces(context)
    }

    /** Attempts hidden WifiManager reflection; returns null if no usable method. */
    private fun tryReflectionHotspot(wifi: WifiManager): Boolean? {
        for (name in listOf("isSoftApEnabled", "isWifiApEnabled", "getWifiApState")) {
            runCatching {
                val method = wifi.javaClass.getMethod(name)
                method.isAccessible = true
                val result = method.invoke(wifi)
                val enabled = when (result) {
                    is Boolean -> result
                    is Int -> result != 0   // WIFI_AP_STATE_DISABLED == 11? treat non-disabled as on
                    else -> null
                }
                if (enabled != null) return enabled
            }
        }
        return null
    }

    /** Interface-based hotspot detection (MIUI/Android 14+ fallback). */
    private fun detectHotspotViaInterfaces(context: Context): Boolean =
        runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().toList()
                .any { iface ->
                    (iface.name.startsWith("ap") || iface.name.startsWith("wlan")) &&
                        iface.inetAddresses.toList().any { !it.isLoopbackAddress && it is java.net.Inet4Address }
                } && runCatching {
                    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                    val active = cm?.activeNetwork
                    val wifiTransport = active?.let { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) } ?: false
                    // hotspot mode: Wi-Fi interface present but Wi-Fi is not the active transport
                    !wifiTransport
                }.getOrDefault(true)
        }.logSwallowedFailure(context, "app-settings")
        .getOrDefault(false)

    /** True when Wi-Fi is turned on (regardless of whether connected to a network). */
    fun isWifiEnabled(context: Context): Boolean {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        return runCatching { wifi.isWifiEnabled }
            .logSwallowedFailure(context, "app-settings")
            .getOrDefault(false)
    }

    /** True when either Wi-Fi is on or the phone is acting as a hotspot. Either is enough for LAN mode. */
    fun isLanReady(context: Context): Boolean = isWifiEnabled(context) || isHotspotEnabled(context)

    /** Debug-only mock mode: simulate connection without a head unit. */
    fun mockMode(context: Context): Boolean =
        BuildConfig.DEBUG && prefs(context).getBoolean("mock_mode", false)

    fun setMockMode(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean("mock_mode", on).apply()

    /** True when Bluetooth is turned on. */
    fun isBluetoothEnabled(context: Context): Boolean {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
        return bm?.adapter?.isEnabled == true
    }

    /** Opens system Bluetooth settings. */
    fun openBluetoothSettings(context: Context) {
        val intent = Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Opens system Wi-Fi settings. */
    fun openWifiSettings(context: Context) {
        val intent = Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Heuristic: low-end device (<=4GB RAM or <=4 cores). */
    fun isLowEndDevice(context: Context): Boolean {
        val cores = Runtime.getRuntime().availableProcessors()
        val ramGb = readTotalRamGb(context)
        return ramGb < 4.0 || cores <= 4
    }

    /** Reads total device RAM in GB, defaulting to 4.0 on failure. */
    private fun readTotalRamGb(context: Context): Double =
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val info = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            info.totalMem / (1024.0 * 1024 * 1024)
        }.logSwallowedFailure(context, "app-settings")
        .getOrNull() ?: 4.0

    /** Persisted app language: "en", "id", or "" (follow system). */
    fun appLanguage(context: Context): String =
        prefs(context).getString("app_language", "") ?: ""

    fun setAppLanguage(context: Context, lang: String) =
        prefs(context).edit().putString("app_language", lang).apply()

    /** Apply persisted language to a base context (for Application.attachBaseContext). */
    fun applyLocale(context: Context): Context {
        val lang = appLanguage(context)
        if (lang.isBlank()) return context
        val locale = java.util.Locale(lang)
        java.util.Locale.setDefault(locale)
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    /** Opens the system hotspot / tethering settings so the user can turn the phone hotspot on manually. */
    fun openHotspotSettings(context: Context) {
        // Settings.Panel has no dedicated hotspot action, so use the tethering
        // settings intent; fall back to the Internet connectivity panel (API 29+)
        // on devices where the OEM doesn't expose that activity.
        val intent = Intent("android.settings.TETHER_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            intent.action = Settings.Panel.ACTION_INTERNET_CONNECTIVITY
        }
        context.startActivity(intent)
    }
}
