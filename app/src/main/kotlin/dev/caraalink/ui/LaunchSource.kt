package dev.caraalink.ui

import android.content.Intent
import android.hardware.usb.UsbManager

/** How the current [MainActivity] instance was opened. */
enum class LaunchSource {
    /** User opened the app themselves (launcher icon, Recents). */
    MANUAL,

    /** The car opened the app: USB accessory attach fired by plugging in. */
    CAR_USB,

    /** Quick Settings tile tap (direct service start, or activity fallback). */
    QS_TILE,

    /** Notification action tap (retry). */
    NOTIFICATION_RETRY,
}

/**
 * Process-wide record of the latest launch source, so the UI can tell
 * "the driver opened me to look around" from "something opened me to
 * connect". Set by [MainActivity] on create/new intent, mirroring the
 * shared in-memory pattern of `ConnectionStateHolder`.
 */
object LaunchSourceHolder {

    const val EXTRA_SOURCE = "aa_launch_source"
    const val EXTRA_COMMAND = "aa_command"
    const val SOURCE_QS_TILE = "qs_tile"
    const val SOURCE_NOTIFICATION_RETRY = "notification_retry"
    const val COMMAND_CONNECT = "connect_lan"

    @Volatile
    var current: LaunchSource = LaunchSource.MANUAL
        internal set

    /** One-shot deep-link command from the launching intent (e.g. [COMMAND_CONNECT]). */
    @Volatile
    var pendingCommand: String? = null
        internal set

    fun capture(intent: Intent?, isRecreate: Boolean = false) {
        val fromHistory = intent?.flags?.and(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        current = resolve(intent?.action, fromHistory, intent?.getStringExtra(EXTRA_SOURCE))
        // A relaunch from Recents (or an activity recreate, e.g. the language
        // switch) replays the original intent; its command was already
        // handled (or deliberately abandoned), so never replay it.
        pendingCommand = if (fromHistory || isRecreate) null else intent?.getStringExtra(EXTRA_COMMAND)
    }

    /** Returns true exactly once when the pending command is [expected], clearing it either way. */
    fun consumeCommand(expected: String): Boolean {
        val pending = pendingCommand
        pendingCommand = null
        return pending == expected
    }

    internal fun resolve(action: String?, fromHistory: Boolean, sourceExtra: String?): LaunchSource = when {
        // Back from Recents is the user coming to look around: manual, even
        // when the original quick-launch extras are still on the intent.
        fromHistory -> LaunchSource.MANUAL
        action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> LaunchSource.CAR_USB
        sourceExtra == SOURCE_QS_TILE -> LaunchSource.QS_TILE
        sourceExtra == SOURCE_NOTIFICATION_RETRY -> LaunchSource.NOTIFICATION_RETRY
        else -> LaunchSource.MANUAL
    }

    /** Mobil + aksi cepat: app was opened to connect, so it may close itself once connected. */
    fun isAutoCloseEligible(): Boolean = current != LaunchSource.MANUAL
}
