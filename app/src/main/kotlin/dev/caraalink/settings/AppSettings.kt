package dev.caraalink.settings

import dev.aditixl7.BuildConfig
import dev.caraalink.diagnostics.logSwallowedFailure
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import dev.caraalink.wireless.RememberedCar
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.wifi.WifiManager
import android.provider.Settings
import android.util.Log

/**
 * Typed reads over the app SharedPreferences (written by the Compose settings screens).
 *
 * All key strings live in [PreferenceKeys] so they're declared once.
 * All video/DPI literals live in [VideoConstants].
 * Writes use the `edit { }` helper from [PreferenceExtensions] instead of
 * repeating `prefs(context).edit().putXxx(...).apply()`.
 */
object AppSettings {

    private const val TAG = "AppSettings"

    enum class ResolutionMode { AUTO, CUSTOM }
    enum class AaAudioRoute { BT_PREFERRED, DEVICE_ONLY, PHONE_DIRECT }
    enum class CarOrientation { AUTO, LANDSCAPE, PORTRAIT }
    enum class AaFillMode { FIT, FILL }
    enum class ConnectionMode { AUTO, USB, WIRELESS }
    enum class UiOrientation { AUTO, LANDSCAPE, PORTRAIT }
    enum class ThemeMode { SYSTEM, LIGHT, DARK }

    fun setupComplete(context: Context): Boolean = prefs(context).getBoolean(PreferenceKeys.SETUP_COMPLETE, false)
    fun setSetupComplete(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.SETUP_COMPLETE, value) }
    fun devModeConfirmed(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.DEV_MODE_CONFIRMED, false)
    fun setDevModeConfirmed(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.DEV_MODE_CONFIRMED, value) }
    fun carConnectedOnce(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.CAR_CONNECTED_ONCE, false)
    fun carDisplayName(context: Context): String =
        prefs(context).getString(PreferenceKeys.CAR_DISPLAY_NAME, "Suzuki XL7") ?: "Suzuki XL7"
    fun setCarDisplayName(context: Context, name: String) =
        prefs(context).edit { putString(PreferenceKeys.CAR_DISPLAY_NAME, name) }
    fun autoStartOnHeadUnit(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.AUTO_START_ON_HEAD_UNIT, false)
    fun setAutoStartOnHeadUnit(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.AUTO_START_ON_HEAD_UNIT, value) }

    fun standbyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.STANDBY_ENABLED, false)

    fun setStandbyEnabled(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.STANDBY_ENABLED, value) }

    /**
     * Synchronous-write variant for the QS tile -> trampoline hand-off: the
     * tile writes `true` and immediately launches the trampoline activity,
     * whose entry guard reads the pref back. With async `apply()`, a process
     * death in between could restart the trampoline against the stale `false`
     * on disk and silently skip the user's tap; `commit()` makes the write
     * durable before the launch. Disk writes here are a single boolean, so
     * the synchronous cost is negligible; other callers keep `apply()`.
     */
    fun setStandbyEnabledCommitted(context: Context, value: Boolean) {
        // Platform Editor.commit() (the local edit{} helper only applies).
        // The return value is the whole point of this variant: a failed write
        // silently reopens the hand-off race, so make it diagnosable.
        val committed = prefs(context).edit()
            .putBoolean(PreferenceKeys.STANDBY_ENABLED, value)
            .commit()
        if (!committed) Log.w(TAG, "standby_enabled=$value write did not reach disk")
    }

    /** Last standby-triggered connect attempt; persisted so the cooldown survives service restarts. */
    fun standbyLastAttemptMs(context: Context): Long =
        prefs(context).getLong(PreferenceKeys.STANDBY_LAST_ATTEMPT_MS, 0L)

    fun setStandbyLastAttemptMs(context: Context, value: Long) =
        prefs(context).edit { putLong(PreferenceKeys.STANDBY_LAST_ATTEMPT_MS, value) }

    /** Last "AA server is off" standby reminder, to throttle repeats. */
    fun standbyLastServerDeadNotifMs(context: Context): Long =
        prefs(context).getLong(PreferenceKeys.STANDBY_LAST_SERVER_DEAD_NOTIF_MS, 0L)

    fun setStandbyLastServerDeadNotifMs(context: Context, value: Long) =
        prefs(context).edit { putLong(PreferenceKeys.STANDBY_LAST_SERVER_DEAD_NOTIF_MS, value) }

    /** Consecutive standby-triggered attempts that did not stream, for [standbyFailureSignature]. */
    fun standbyFailures(context: Context): Int =
        prefs(context).getInt(PreferenceKeys.STANDBY_FAILURES, 0)

    fun setStandbyFailures(context: Context, value: Int) =
        prefs(context).edit { putInt(PreferenceKeys.STANDBY_FAILURES, value) }

    /** Network signature the standby failure count belongs to; a different network resets the budget. */
    fun standbyFailureSignature(context: Context): String =
        prefs(context).getString(PreferenceKeys.STANDBY_FAILURE_SIGNATURE, null).orEmpty()

    fun setStandbyFailureSignature(context: Context, value: String) =
        prefs(context).edit { putString(PreferenceKeys.STANDBY_FAILURE_SIGNATURE, value) }

    /** Signature (mode + gateway/subnet) of the network that last carried a successful LAN connection. */
    fun lastSuccessNetworkSignature(context: Context): String =
        prefs(context).getString(PreferenceKeys.LAST_SUCCESS_NETWORK_SIGNATURE, null).orEmpty()

    fun setLastSuccessNetworkSignature(context: Context, value: String) =
        prefs(context).edit { putString(PreferenceKeys.LAST_SUCCESS_NETWORK_SIGNATURE, value) }

    fun lastConnectedGateway(context: Context): String =
        prefs(context).getString(PreferenceKeys.LAST_CONNECTED_GATEWAY, "") ?: ""
    fun setLastConnectedGateway(context: Context, gw: String) =
        prefs(context).edit { putString(PreferenceKeys.LAST_CONNECTED_GATEWAY, gw) }
    fun setCarConnectedOnce(context: Context) =
        prefs(context).edit { putBoolean(PreferenceKeys.CAR_CONNECTED_ONCE, true) }

    fun wirelessCar(context: Context): RememberedCar? {
        val p = prefs(context)
        val address = p.getString(PreferenceKeys.WIRELESS_CAR_ADDRESS, null) ?: return null
        return RememberedCar(p.getString(PreferenceKeys.WIRELESS_CAR_NAME, null) ?: address, address)
    }

    fun setWirelessCar(context: Context, car: RememberedCar?) = prefs(context).edit {
        putString(PreferenceKeys.WIRELESS_CAR_NAME, car?.name)
        putString(PreferenceKeys.WIRELESS_CAR_ADDRESS, car?.address)
    }

    fun resolutionMode(context: Context): ResolutionMode =
        when (prefs(context).getString(PreferenceKeys.VIDEO_RESOLUTION_MODE, "auto")) {
            "custom" -> ResolutionMode.CUSTOM
            else -> ResolutionMode.AUTO
        }

    /** Only meaningful when [resolutionMode] is CUSTOM; null falls back to AUTO behavior. */
    fun customResolution(context: Context): Pair<Int, Int>? {
        val w = prefs(context).getString(PreferenceKeys.VIDEO_RESOLUTION_CUSTOM_WIDTH, null)?.toIntOrNull()
        val h = prefs(context).getString(PreferenceKeys.VIDEO_RESOLUTION_CUSTOM_HEIGHT, null)?.toIntOrNull()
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
        when (prefs(context).getString(PreferenceKeys.CAR_ORIENTATION, "auto")) {
            "landscape" -> CarOrientation.LANDSCAPE
            "portrait" -> CarOrientation.PORTRAIT
            else -> CarOrientation.AUTO
        }
    fun setCarOrientation(context: Context, value: CarOrientation) =
        prefs(context).edit {
            putString(PreferenceKeys.CAR_ORIENTATION, when (value) {
                CarOrientation.AUTO -> "auto"
                CarOrientation.LANDSCAPE -> "landscape"
                CarOrientation.PORTRAIT -> "portrait"
            })
        }

    fun frameRate(context: Context): Int =
        prefs(context).getString(PreferenceKeys.VIDEO_FRAME_RATE, VideoConstants.DEFAULT_FRAME_RATE.toString())
            ?.toIntOrNull() ?: VideoConstants.DEFAULT_FRAME_RATE

    fun videoBitrateKbps(context: Context): Int =
        prefs(context).getString(PreferenceKeys.VIDEO_BITRATE_KBPS, VideoConstants.DEFAULT_BITRATE_KBPS.toString())
            ?.toIntOrNull() ?: VideoConstants.DEFAULT_BITRATE_KBPS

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
            return autoDpi(width, height)
        }
        return manualVideoDpi(context)
    }

    /** Pure auto-DPI formula; see [videoDpi]. Kept Android-free so config resolution can be unit tested. */
    fun autoDpi(width: Int, height: Int): Int =
        (minOf(width, height) / VideoConstants.BASE_WIDTH * VideoConstants.REFERENCE_DPI)
            .toInt().coerceIn(VideoConstants.DPI_MIN, VideoConstants.DPI_MAX)

    /** True if the auto-DPI formula is in use; false means a manual value was set. */
    fun videoDpiAuto(context: Context): Boolean = prefs(context).getBoolean(PreferenceKeys.VIDEO_DPI_AUTO, true)

    fun manualVideoDpi(context: Context): Int =
        prefs(context).getString(PreferenceKeys.VIDEO_DPI_MANUAL, VideoConstants.DEFAULT_MANUAL_DPI.toString())
            ?.toIntOrNull() ?: VideoConstants.DEFAULT_MANUAL_DPI

    fun verboseLogging(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.DEBUG_VERBOSE_LOGGING, false)

    fun debugOverlay(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.DEBUG_OVERLAY, false)

    fun autoSaveCrashLog(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.AUTO_SAVE_CRASH_LOG, true)

    // ---- Setters for the (migrated) advanced/video settings ----
    fun setResolutionMode(context: Context, value: ResolutionMode) =
        prefs(context).edit {
            putString(PreferenceKeys.VIDEO_RESOLUTION_MODE, when (value) {
                ResolutionMode.AUTO -> "auto"
                ResolutionMode.CUSTOM -> "custom"
            })
        }

    fun setCustomResolution(context: Context, width: Int, height: Int) =
        prefs(context).edit {
            putString(PreferenceKeys.VIDEO_RESOLUTION_CUSTOM_WIDTH, width.toString())
            putString(PreferenceKeys.VIDEO_RESOLUTION_CUSTOM_HEIGHT, height.toString())
        }

    fun setFrameRate(context: Context, value: Int) =
        prefs(context).edit { putString(PreferenceKeys.VIDEO_FRAME_RATE, value.toString()) }

    fun setVideoBitrateKbps(context: Context, value: Int) =
        prefs(context).edit { putString(PreferenceKeys.VIDEO_BITRATE_KBPS, value.toString()) }

    fun setVideoDpiAuto(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.VIDEO_DPI_AUTO, value) }

    fun setManualVideoDpi(context: Context, value: Int) =
        prefs(context).edit { putString(PreferenceKeys.VIDEO_DPI_MANUAL, value.toString()) }

    fun setVerboseLogging(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.DEBUG_VERBOSE_LOGGING, value) }

    fun setDebugOverlay(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.DEBUG_OVERLAY, value) }

    fun setAutoSaveCrashLog(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.AUTO_SAVE_CRASH_LOG, value) }

    fun setAaAutoCrop(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.AA_AUTO_CROP, value) }

    fun setVideoDownscale720p(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.VIDEO_DOWNSCALE_720P, value) }

    fun setAaFillMode(context: Context, value: AaFillMode) =
        prefs(context).edit {
            putString(PreferenceKeys.AA_FILL_MODE, when (value) {
                AaFillMode.FIT -> "fit"
                AaFillMode.FILL -> "fill"
            })
        }

    fun setUpdateAutoCheck(context: Context, value: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.UPDATE_AUTO_CHECK, value) }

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
        prefs(context).getBoolean(PreferenceKeys.AA_AUTO_CROP, true)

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
        prefs(context).getBoolean(PreferenceKeys.VIDEO_DOWNSCALE_720P, true)

    /** Moves every install once onto 720p at 30 fps, which tested much faster than 1080p at 60. */
    fun applyFastVideoDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(PreferenceKeys.FAST_VIDEO_DEFAULTS, false)) return
        p.edit {
            putBoolean(PreferenceKeys.VIDEO_DOWNSCALE_720P, true)
            putString(PreferenceKeys.VIDEO_FRAME_RATE, VideoConstants.DEFAULT_FRAME_RATE.toString())
            putBoolean(PreferenceKeys.FAST_VIDEO_DEFAULTS, true)
        }
    }

    /** XL7 head unit is 800x480 (WVGA); prefer native 800x480 at 30 fps over 720p. */
    fun applyXl7VideoDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(PreferenceKeys.XL7_VIDEO_DEFAULTS, false)) return
        p.edit {
            putBoolean(PreferenceKeys.VIDEO_DOWNSCALE_720P, false)
            putString(PreferenceKeys.VIDEO_FRAME_RATE, VideoConstants.DEFAULT_FRAME_RATE.toString())
            putBoolean(PreferenceKeys.XL7_VIDEO_DEFAULTS, true)
        }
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
        when (prefs(context).getString(PreferenceKeys.AA_FILL_MODE, "fit")) {
            "fill" -> AaFillMode.FILL
            else -> AaFillMode.FIT
        }

    fun uiOrientation(context: Context): UiOrientation =
        when (prefs(context).getString(PreferenceKeys.UI_ORIENTATION, "auto")) {
            "landscape" -> UiOrientation.LANDSCAPE
            "portrait" -> UiOrientation.PORTRAIT
            else -> UiOrientation.AUTO
        }
    fun setUiOrientation(context: Context, value: UiOrientation) =
        prefs(context).edit {
            putString(PreferenceKeys.UI_ORIENTATION, when (value) {
                UiOrientation.AUTO -> "auto"
                UiOrientation.LANDSCAPE -> "landscape"
                UiOrientation.PORTRAIT -> "portrait"
            })
        }

    fun aaAudioRoute(context: Context): AaAudioRoute =
        when (prefs(context).getString(PreferenceKeys.AA_AUDIO_ROUTE, "phone_direct")) {
            "device_only" -> AaAudioRoute.DEVICE_ONLY
            "bt_preferred" -> AaAudioRoute.BT_PREFERRED
            else -> AaAudioRoute.PHONE_DIRECT
        }
    fun setAaAudioRoute(context: Context, value: AaAudioRoute) = prefs(context).edit {
        putString(PreferenceKeys.AA_AUDIO_ROUTE, when (value) {
            AaAudioRoute.DEVICE_ONLY -> "device_only"
            AaAudioRoute.BT_PREFERRED -> "bt_preferred"
            AaAudioRoute.PHONE_DIRECT -> "phone_direct"
        })
    }


    fun updateAutoCheck(context: Context): Boolean =
        prefs(context).getBoolean(PreferenceKeys.UPDATE_AUTO_CHECK, true)

    fun changelogLastSeenVersion(context: Context): String =
        prefs(context).getString(PreferenceKeys.CHANGELOG_LAST_SEEN_VERSION, "") ?: ""

    fun setChangelogLastSeenVersion(context: Context, value: String) =
        prefs(context).edit { putString(PreferenceKeys.CHANGELOG_LAST_SEEN_VERSION, value) }
    fun connectionModeOverride(context: Context): ConnectionMode =
        when (prefs(context).getString(PreferenceKeys.CONNECTION_MODE_OVERRIDE, "auto")) {
            "usb" -> ConnectionMode.USB
            "wireless" -> ConnectionMode.WIRELESS
            else -> ConnectionMode.AUTO
        }

    fun setConnectionModeOverride(context: Context, mode: ConnectionMode) =
        prefs(context).edit {
            putString(PreferenceKeys.CONNECTION_MODE_OVERRIDE, when (mode) {
                ConnectionMode.AUTO -> "auto"
                ConnectionMode.USB -> "usb"
                ConnectionMode.WIRELESS -> "wireless"
            })
        }

    /** True when Wi-Fi is turned on (regardless of whether connected to a network). */
    fun isWifiEnabled(context: Context): Boolean {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        return runCatching { wifi.isWifiEnabled }
            .logSwallowedFailure(context, "app-settings")
            .getOrDefault(false)
    }

    /**
     * True when a LAN path exists: joined to Wi-Fi or hosting a hotspot.
     * Delegates to [LanNetworkModeDetector] so the UI and the transport
     * always agree on what "ready" means (single source of truth).
     */
    fun isLanReady(context: Context): Boolean =
        LanNetworkModeDetector.detect(context) != LanNetworkMode.NONE

    /**
     * Debug-only mock mode: simulate the head-unit link so Home's connect
     * flow can be exercised without a real head unit. Only the link itself
     * is faked; prerequisites, tiles, hints and gating stay real.
     */
    fun mockMode(context: Context): Boolean =
        BuildConfig.DEBUG && prefs(context).getBoolean(PreferenceKeys.MOCK_MODE, false)

    fun setMockMode(context: Context, on: Boolean) =
        prefs(context).edit { putBoolean(PreferenceKeys.MOCK_MODE, on) }

    /** True when Bluetooth is turned on. */
    fun isBluetoothEnabled(context: Context): Boolean {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
        return bm?.adapter?.isEnabled == true
    }

    /**
     * Opens system Bluetooth settings. There is no public Settings Panel for
     * Bluetooth, so this is the full settings activity; the caller relies on
     * resuming afterwards to continue any setup flow.
     */
    fun openBluetoothSettings(context: Context) {
        val intent = Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * Opens the Wi-Fi panel (an overlay the user dismisses back into this
     * app) when the device exposes it, else the full Wi-Fi settings screen.
     */
    fun openWifiSettings(context: Context) {
        val panel = Intent(Settings.Panel.ACTION_WIFI).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val intent = if (panel.resolveActivity(context.packageManager) != null) {
            panel
        } else {
            Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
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
        normalizeLanguage(prefs(context).getString(PreferenceKeys.APP_LANGUAGE, ""))

    fun setAppLanguage(context: Context, lang: String) =
        prefs(context).edit { putString(PreferenceKeys.APP_LANGUAGE, normalizeLanguage(lang)) }

    /**
     * Map a stored/raw value onto one of the two supported language tags.
     * Older builds persisted the legacy Indonesian code "in"; since `values-in`
     * was removed those preferences must be migrated to the modern "id" tag.
     */
    internal fun normalizeLanguage(raw: String?): String = when (raw?.lowercase()) {
        "en" -> "en"
        "id", "in" -> "id"
        else -> ""
    }

    /** The language the UI should show as selected: stored choice, else system. */
    fun effectiveLanguage(context: Context): String {
        val stored = appLanguage(context)
        if (stored.isNotBlank()) return stored
        // On API < 35 Locale.getDefault() reports Indonesian as the legacy
        // "in" code; both spellings mean the same thing here.
        val system = java.util.Locale.getDefault().language
        return if (system.equals("id", ignoreCase = true) || system.equals("in", ignoreCase = true)) "id" else "en"
    }

    fun themeMode(context: Context): ThemeMode = themeMode(prefs(context))

    /** Same mapping as [themeMode], for callers that already hold the preferences. */
    fun themeMode(preferences: SharedPreferences): ThemeMode =
        when (preferences.getString(PreferenceKeys.THEME_MODE, "system")) {
            "light" -> ThemeMode.LIGHT
            "dark" -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }

    fun setThemeMode(context: Context, value: ThemeMode) =
        prefs(context).edit {
            putString(PreferenceKeys.THEME_MODE, when (value) {
                ThemeMode.SYSTEM -> "system"
                ThemeMode.LIGHT -> "light"
                ThemeMode.DARK -> "dark"
            })
        }

    /**
     * A context whose resources use [lang] (a BCP-47 tag: "en" or "id").
     *
     * Applied to the Compose content context rather than through
     * AppCompatDelegate.setApplicationLocales(): that API recreates the whole
     * activity (visible black flash) and on some OEM skins never swaps the
     * resources at all. Passing the tag through LocaleList avoids the legacy
     * `java.util.Locale("id")` -> "in" rewrite, which no longer matches
     * values-id/ now that values-in/ is gone.
     */
    fun contextWithLanguage(context: Context, lang: String): Context {
        if (lang.isBlank()) return context
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocales(android.os.LocaleList.forLanguageTags(lang))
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

/** The [android.content.pm.ActivityInfo] orientation this mode locks the app to. */
fun AppSettings.UiOrientation.activityInfoOrientation(): Int = when (this) {
    AppSettings.UiOrientation.AUTO -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    AppSettings.UiOrientation.LANDSCAPE -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    AppSettings.UiOrientation.PORTRAIT -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
}
