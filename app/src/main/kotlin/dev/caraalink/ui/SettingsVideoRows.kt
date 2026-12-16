package dev.caraalink.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.aditixl7.BuildConfig
import dev.aditixl7.R
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.settings.AppSettings

@Composable
internal fun CarOrientationRow() {
    val context = LocalContext.current
    var mode by rememberPrefState { AppSettings.carOrientation(context) }
    EnumSettingRow(
        titleRes = R.string.settings_car_screen_shape,
        value = mode,
        options = listOf(
            EnumOption(AppSettings.CarOrientation.AUTO, R.string.settings_car_screen_shape_auto),
            EnumOption(AppSettings.CarOrientation.LANDSCAPE, R.string.settings_car_screen_shape_landscape),
            EnumOption(AppSettings.CarOrientation.PORTRAIT, R.string.settings_car_screen_shape_portrait),
        ),
        summary = { v ->
            stringResource(
                when (v) {
                    AppSettings.CarOrientation.AUTO -> R.string.settings_car_screen_shape_auto_desc
                    AppSettings.CarOrientation.LANDSCAPE -> R.string.settings_car_screen_shape_landscape_desc
                    AppSettings.CarOrientation.PORTRAIT -> R.string.settings_car_screen_shape_portrait_desc
                },
            )
        },
        onSelect = { v ->
            mode = v
            AppSettings.setCarOrientation(context, v)
            notifyVideoChanged(context)
        },
    )
}

/** Reconnects a running AA session after a video change, like the legacy screen did. */
private fun notifyVideoChanged(context: Context) {
    val reconnect = AaReconnectBus.onVideoSettingsChanged
    if (reconnect != null) {
        Toast.makeText(context, context.getString(R.string.reconnecting_aa), Toast.LENGTH_SHORT).show()
        reconnect()
    }
}

/** Video/advanced settings migrated from the legacy preference screen. */
@Composable
internal fun VideoAdvancedSection() {
    ResolutionSection()
    DpiSection()
    AdvancedTogglesSection()
}

/** Resolution mode plus the custom inputs it gates; owns their pref state. */
@Composable
private fun ResolutionSection() {
    val context = LocalContext.current
    var resolutionMode by rememberPrefState { AppSettings.resolutionMode(context) }
    var customWidth by rememberPrefState { AppSettings.customResolution(context)?.first ?: 0 }
    var customHeight by rememberPrefState { AppSettings.customResolution(context)?.second ?: 0 }
    var frameRate by rememberPrefState { AppSettings.frameRate(context) }
    var bitrate by rememberPrefState { AppSettings.videoBitrateKbps(context) }

    EnumSettingRow(
        titleRes = R.string.pref_video_resolution_title,
        value = resolutionMode,
        options = listOf(
            EnumOption(AppSettings.ResolutionMode.AUTO, R.string.pref_resolution_auto),
            EnumOption(AppSettings.ResolutionMode.CUSTOM, R.string.pref_resolution_custom),
        ),
        summary = { v -> stringResource(R.string.pref_summary_mode, v.name.lowercase()) },
        onSelect = { v ->
            if (v != resolutionMode) {
                resolutionMode = v
                AppSettings.setResolutionMode(context, v)
                notifyVideoChanged(context)
            }
        },
    )
    // In Auto mode the custom inputs are hidden instead of showing controls
    // that don't belong to the selected mode. Every value stays stored in
    // prefs and reappears unchanged when Custom is selected again. Frame
    // rate and bitrate are read regardless of mode (see AaServiceDiscovery
    // and CarSession's fallback) -- grouped here per product request.
    if (resolutionMode == AppSettings.ResolutionMode.CUSTOM) {
        AdvancedNumberRow(R.string.pref_custom_width_title, customWidth) { w ->
            customWidth = w
            AppSettings.setCustomResolution(context, w, customHeight)
            notifyVideoChanged(context)
        }
        AdvancedNumberRow(R.string.pref_custom_height_title, customHeight) { h ->
            customHeight = h
            AppSettings.setCustomResolution(context, customWidth, h)
            notifyVideoChanged(context)
        }
        AdvancedNumberRow(R.string.pref_frame_rate_title, frameRate) { v ->
            frameRate = v
            AppSettings.setFrameRate(context, v)
            notifyVideoChanged(context)
        }
        AdvancedNumberRow(R.string.pref_bitrate_title, bitrate) { v ->
            bitrate = v
            AppSettings.setVideoBitrateKbps(context, v)
            notifyVideoChanged(context)
        }
    }
}

/** Auto-detect DPI toggle; fully controlled so the parent can hide Manual DPI. */
@Composable
private fun DpiAutoRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    AdvancedSwitchRow(R.string.pref_dpi_auto_title, checked, onCheckedChange)
}

/** Auto/manual DPI; owns their pref state so Manual DPI can hide while auto is on. */
@Composable
private fun DpiSection() {
    val context = LocalContext.current
    var dpiAuto by rememberPrefState { AppSettings.videoDpiAuto(context) }
    var manualDpi by rememberPrefState { AppSettings.manualVideoDpi(context) }

    DpiAutoRow(checked = dpiAuto, onCheckedChange = { v ->
        dpiAuto = v
        AppSettings.setVideoDpiAuto(context, v)
        notifyVideoChanged(context)
    })
    // Manual DPI is only used when auto-detect is off; hide it while auto is on.
    if (!dpiAuto) {
        AdvancedNumberRow(R.string.pref_dpi_manual_title, manualDpi) { v ->
            manualDpi = v
            AppSettings.setManualVideoDpi(context, v)
            notifyVideoChanged(context)
        }
    }
}

/** Fill mode plus the advanced on/off toggles; owns their pref state. */
@Composable
private fun AdvancedTogglesSection() {
    val context = LocalContext.current
    var autoCrop by rememberPrefState { AppSettings.aaAutoCrop(context) }
    var downscale by rememberPrefState { AppSettings.videoDownscale720p(context) }
    var fillMode by rememberPrefState { AppSettings.aaFillMode(context) }
    var updateAutoCheck by rememberPrefState { AppSettings.updateAutoCheck(context) }
    var debugOverlay by rememberPrefState { AppSettings.debugOverlay(context) }
    var autoSaveCrashLog by rememberPrefState { AppSettings.autoSaveCrashLog(context) }

    AdvancedSwitchRow(R.string.pref_auto_crop_title, autoCrop) { v ->
        autoCrop = v
        AppSettings.setAaAutoCrop(context, v)
        notifyVideoChanged(context)
    }
    AdvancedSwitchRow(R.string.pref_downscale_title, downscale) { v ->
        downscale = v
        AppSettings.setVideoDownscale720p(context, v)
        notifyVideoChanged(context)
    }
    EnumSettingRow(
        titleRes = R.string.pref_fill_mode_title,
        value = fillMode,
        options = listOf(
            EnumOption(AppSettings.AaFillMode.FIT, R.string.pref_fill_fit),
            EnumOption(AppSettings.AaFillMode.FILL, R.string.pref_fill_fill),
        ),
        summary = { v -> v.name.lowercase() },
        onSelect = { v ->
            if (v != fillMode) {
                fillMode = v
                AppSettings.setAaFillMode(context, v)
                notifyVideoChanged(context)
            }
        },
    )
    AdvancedSwitchRow(R.string.pref_update_auto_title, updateAutoCheck) { v ->
        updateAutoCheck = v
        AppSettings.setUpdateAutoCheck(context, v)
    }
    if (BuildConfig.DEBUG) {
        AdvancedSwitchRow(R.string.pref_debug_overlay_title, debugOverlay) { v ->
            debugOverlay = v
            AppSettings.setDebugOverlay(context, v)
        }
    }
    AdvancedSwitchRow(R.string.pref_crash_log_title, autoSaveCrashLog) { v ->
        autoSaveCrashLog = v
        AppSettings.setAutoSaveCrashLog(context, v)
    }
}
