package dev.caraalink.settings

/**
 * All SharedPreferences keys used by the app, in one place so they can be
 * kept in sync with res/xml/root_preferences.xml.
 *
 * Keys are grouped by concern; the comment above each group describes what it
 * controls. Add new keys here, never inline in AppSettings.
 */
object PreferenceKeys {
    // ---- Setup / first-run ----
    const val SETUP_COMPLETE = "setup_complete"
    const val DEV_MODE_CONFIRMED = "dev_mode_confirmed"
    const val CAR_CONNECTED_ONCE = "car_connected_once"

    // ---- Support popup state ----
    const val SUPPORT_HELPED = "support_helped"
    const val SUPPORT_SUPPORTED = "support_supported"
    const val SUPPORT_POPUP_SHOWN_AT = "support_popup_shown_at"
    const val SUPPORT_CAR_PAGE_SHOWN_AT = "support_car_page_shown_at"

    // ---- Wireless ----
    const val WIRELESS_CAR_ADDRESS = "wireless_car_address"
    const val WIRELESS_CAR_NAME = "wireless_car_name"
    const val WIRELESS_LAN_MODE = "wireless_lan_mode"
    const val AUTO_START_ON_HEAD_UNIT = "auto_start_on_head_unit"
    const val CAR_DISPLAY_NAME = "car_display_name"
    const val LAST_CONNECTED_SSID = "last_connected_ssid"
    const val LAST_CONNECTED_GATEWAY = "last_connected_gateway"

    // ---- Video ----
    const val VIDEO_RESOLUTION_MODE = "video_resolution_mode"
    const val VIDEO_RESOLUTION_CUSTOM_WIDTH = "video_resolution_custom_width"
    const val VIDEO_RESOLUTION_CUSTOM_HEIGHT = "video_resolution_custom_height"
    const val VIDEO_FRAME_RATE = "video_frame_rate"
    const val VIDEO_BITRATE_KBPS = "video_bitrate_kbps"
    const val VIDEO_DPI_AUTO = "video_dpi_auto"
    const val VIDEO_DPI_MANUAL = "video_dpi_manual"
    const val VIDEO_DOWNSCALE_720P = "video_downscale_720p"
    const val FAST_VIDEO_DEFAULTS = "fast_video_defaults"
    const val XL7_VIDEO_DEFAULTS = "xl7_video_defaults"

    // ---- Car orientation (head unit) ----
    const val CAR_ORIENTATION = "car_orientation"

    // ---- UI orientation (phone app screen) ----
    const val UI_ORIENTATION = "ui_orientation"

    // ---- Audio ----
    const val AUDIO_SAMPLE_RATE = "audio_sample_rate"
    const val AUDIO_STEREO = "audio_stereo"

    // ---- USB ----
    const val AUTO_RECONNECT_USB = "auto_reconnect_usb"
    const val USB_ROLE_OVERRIDE = "usb_role_override"

    // ---- Debug ----
    const val DEBUG_VERBOSE_LOGGING = "debug_verbose_logging"
    const val DEBUG_OVERLAY = "debug_overlay"
    const val MOCK_MODE = "mock_mode"

    // ---- Android Auto tuning ----
    const val AUTO_SAVE_CRASH_LOG = "auto_save_crash_log"
    const val AA_AUTO_CROP = "aa_auto_crop"
    const val AA_FILL_MODE = "aa_fill_mode"
    const val AA_AUDIO_ROUTE = "aa_audio_route"
    const val AA_PHONE_MUSIC_CONTROL = "aa_phone_music_control"

    // ---- Updates / changelog ----
    const val UPDATE_AUTO_CHECK = "update_auto_check"
    const val CHANGELOG_LAST_SEEN_VERSION = "changelog_last_seen_version"

    // ---- Language / locale ----
    const val APP_LANGUAGE = "app_language"
}
