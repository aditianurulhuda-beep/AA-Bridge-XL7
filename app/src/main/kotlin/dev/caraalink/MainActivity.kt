package dev.caraalink

import android.content.Intent
import android.content.res.Configuration
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.caraalink.aa.AaSessionProbe
import dev.caraalink.aa.AaTlsReceiver
import dev.caraalink.aa.AaVersionProbe
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.AboutScreen
import dev.caraalink.ui.ChangelogScreen
import dev.caraalink.ui.DeveloperToolsScreen
import dev.caraalink.ui.HelpScreen
import dev.caraalink.ui.HomeScreen
import dev.caraalink.ui.LaunchSourceHolder
import dev.caraalink.ui.SettingsScreen
import dev.caraalink.ui.AutoCloseOnConnect
import dev.caraalink.ui.SetupScreen
import dev.caraalink.ui.theme.AaBridgeTheme

enum class Screen { SETUP, HOME, SETTINGS, HELP, ABOUT, CHANGELOG, DEV_TOOLS }

/** The phone app: one Compose activity; also where Android sends the car's USB attach. */
class MainActivity : AppCompatActivity() {
    companion object {
        private const val TAG = "MainActivity"
    }

    // Set where the intent arrives (onCreate/onNewIntent), read in onResume: onStart runs before onNewIntent.
    private var carLaunchPending = false

    /**
     * A `COMMAND_CONNECT` deep-link (QS tile fallback, retry notification)
     * arrived and awaits Home's prerequisite validation. Compose state so
     * `onNewIntent` on the running activity reaches the composed Home.
     */
    private val connectCommandRequested = mutableStateOf(false)

    /**
     * When the pending connect command arrived (elapsed realtime), for
     * Home's TTL check. Snapshot state so a second command arriving while
     * Home's validation effect is suspended still re-keys that effect.
     */
    private val connectCommandRequestedAtMs = mutableStateOf(0L)

    private fun captureConnectCommand() {
        if (LaunchSourceHolder.consumeCommand(LaunchSourceHolder.COMMAND_CONNECT)) {
            connectCommandRequested.value = true
            connectCommandRequestedAtMs.value = android.os.SystemClock.elapsedRealtime()
        }
    }

    // True when the next recreate() is triggered by a language switch; skips
    // the automatic GitHub update check so changing language doesn't hit the
    // network on every tap.
    private var skipUpdateCheckOnRecreate = false

    override fun attachBaseContext(newBase: android.content.Context) {
        // Localize the activity context from the persisted preference before
        // creation (same pattern as SettingsActivity). Applying the locale at
        // attach time loads correctly-configured resources from the start;
        // swapping LocalContext mid-composition left string resources stale
        // on some OEM skins.
        super.attachBaseContext(
            AppSettings.contextWithLanguage(newBase, AppSettings.effectiveLanguage(newBase))
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("skip_update_check_on_recreate", skipUpdateCheckOnRecreate)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Skip automatic update check when this recreate was triggered by a
        // language switch (flag persisted via onSaveInstanceState below).
        skipUpdateCheckOnRecreate = savedInstanceState?.getBoolean("skip_update_check_on_recreate") ?: false
        applyUiOrientationFromPrefs()
        // Edge-to-edge may not be supported on all OEM skins / API levels -- don't let it crash launch.
        runCatching {
            enableEdgeToEdge(
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            )
        }.onFailure { Log.w(TAG, "enableEdgeToEdge failed", it) }
        Log.i(TAG, "onCreate: launch intent action=${intent?.action} extras=${intent?.extras}")
        dev.caraalink.diagnostics.CrashMarker.consumeLastCrash(this)?.let { summary ->
            Toast.makeText(this, getString(dev.aditixl7.R.string.crash_restart, summary), Toast.LENGTH_LONG).show()
        }
        if (!skipUpdateCheckOnRecreate) {
            dev.caraalink.update.UpdateChecker.checkIfDue(this)
        }
        LaunchSourceHolder.capture(intent, isRecreate = savedInstanceState != null)
        captureConnectCommand()
        ConnectionMetrics.recordAppOpened(this)
        maybeAutoStartOnAttach(intent, recreated = savedInstanceState != null)
        maybeStartAaTls(intent)
        carLaunchPending = launchedByCar(intent)
        val firstScreen = if (
            AppSettings.setupComplete(this) &&
            dev.caraalink.ui.permissionsGranted(this)
        ) Screen.HOME else Screen.SETUP
        try {
            setContent {
                // Language is applied in attachBaseContext from the persisted
                // preference; the activity context is already localized, so no
                // Compose-level context swap is needed here.
                AaBridgeTheme {
                    AutoCloseOnConnect(this@MainActivity)
                    var screen by rememberSaveable { mutableStateOf(firstScreen) }
                    var fromSettings by rememberSaveable { mutableStateOf(false) }
                    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
                    // Auto-popup changelog once per version, except when launched by car.
                    val launchedByCarFlag = launchedByCar(intent)
                    val seenVersion = AppSettings.changelogLastSeenVersion(this@MainActivity)
                    if (!launchedByCarFlag && seenVersion != dev.aditixl7.BuildConfig.VERSION_NAME) {
                        val note = dev.caraalink.update.ChangelogRepository.current(this@MainActivity)
                        if (note != null) showWhatsNew = true
                    }
                    val back = {
                        screen = when {
                            fromSettings && (
                                screen == Screen.HELP || screen == Screen.ABOUT || screen == Screen.DEV_TOOLS
                                ) -> Screen.SETTINGS
                            else -> Screen.HOME
                        }
                        if (screen == Screen.HOME) fromSettings = false
                    }
                    BackHandler(enabled = screen != Screen.HOME && screen != Screen.SETUP) { back() }
                    when (screen) {
                        Screen.SETUP -> SetupScreen(onDone = { screen = Screen.HOME }, activity = this@MainActivity)
                        Screen.HOME -> HomeScreen(
                            onOpenSettings = { screen = Screen.SETTINGS },
                            onPermissionsRevoked = { screen = Screen.SETUP },
                            connectRequested = connectCommandRequested.value,
                            connectRequestedAtMs = connectCommandRequestedAtMs.value,
                            onConnectConsumed = { connectCommandRequested.value = false },
                        )
                        Screen.SETTINGS -> SettingsScreen(
                            activity = this@MainActivity,
                            onBack = back,
                            onNavigateDestination = { destination ->
                                fromSettings = true
                                screen = when (destination) {
                                    dev.caraalink.ui.SettingsDestination.HELP -> Screen.HELP
                                    dev.caraalink.ui.SettingsDestination.ABOUT -> Screen.ABOUT
                                    dev.caraalink.ui.SettingsDestination.DEV_TOOLS -> Screen.DEV_TOOLS
                                }
                            },
                            onLanguageChange = { lang ->
                                skipUpdateCheckOnRecreate = true
                                AppSettings.setAppLanguage(this@MainActivity, lang)
                                // Recreate so attachBaseContext applies the new locale
                                // and resources reload; navigation state is preserved
                                // via rememberSaveable.
                                recreate()
                            },
                        )
                        Screen.HELP -> HelpScreen(
                            onBack = back,
                            onRunSetup = { fromSettings = false; screen = Screen.SETUP },
                        )
                        Screen.ABOUT -> AboutScreen(
                            onBack = back,
                            onChangelog = { fromSettings = true; screen = Screen.CHANGELOG },
                        )
                        Screen.CHANGELOG -> ChangelogScreen(onBack = back)
                        Screen.DEV_TOOLS -> DeveloperToolsScreen(onBack = back)
                    }
                    if (showWhatsNew) {
                        val note = dev.caraalink.update.ChangelogRepository.current(this@MainActivity)
                        if (note != null) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { },
                                title = {
                                    androidx.compose.material3.Text(
                                        androidx.compose.ui.res.stringResource(
                                            dev.aditixl7.R.string.changelog_whats_new_title,
                                        ),
                                    )
                                },
                                text = { androidx.compose.material3.Text(note.notes) },
                                confirmButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        AppSettings.setChangelogLastSeenVersion(
                                            this@MainActivity,
                                            dev.aditixl7.BuildConfig.VERSION_NAME,
                                        )
                                        showWhatsNew = false
                                    }) {
                                        androidx.compose.material3.Text(
                                            androidx.compose.ui.res.stringResource(
                                                dev.aditixl7.R.string.changelog_ok,
                                            ),
                                        )
                                    }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        fromSettings = true; screen = Screen.CHANGELOG
                                        AppSettings.setChangelogLastSeenVersion(
                                            this@MainActivity,
                                            dev.aditixl7.BuildConfig.VERSION_NAME,
                                        )
                                        showWhatsNew = false
                                    }) {
                                        androidx.compose.material3.Text(
                                            androidx.compose.ui.res.stringResource(
                                                dev.aditixl7.R.string.changelog_view_all,
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "setContent crashed", e)
            // Fall back to a blank screen rather than crashing the app outright.
        }
    }

    /**
     * Debug-build-only headless entry point for the AA TLS receiver, so it can
     * be driven over adb rather than by tapping Developer Tools:
     *
     *   adb shell am start -n com.aditianurulhuda.aaxl7/dev.caraalink.MainActivity --es aa_tls start \
     *       [--es aa_mode dial|listen] [--es aa_role server|client|auto] \
     *       [--ei aa_port 5277] [--es aa_host 127.0.0.1]
     *
     *   adb shell am start -n com.aditianurulhuda.aaxl7/dev.caraalink.MainActivity --es aa_tls stop
     *
     * Refuses to do anything outside a debuggable build, so a release APK
     * can't be poked into opening a listener from the shell.
     */
    private fun maybeStartAaTls(intent: Intent?) {
        val probe = intent?.getStringExtra("aa_probe")
        if (probe != null) {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                when (probe) {
                    "stop" -> { AaVersionProbe.active?.stop(); AaSessionProbe.active?.stop() }
                    "session" -> if (AaSessionProbe.active == null) {
                        val cfg = AaSessionProbe.Config(
                            versionMajor = intent.getIntExtra("aa_vmajor", -1).takeIf { it >= 0 },
                            versionMinor = intent.getIntExtra("aa_vminor", -1).takeIf { it >= 0 },
                        )
                        AaSessionProbe(this, cfg).start()
                    }
                    else -> if (AaVersionProbe.active == null) AaVersionProbe(this).start()
                }
            }
            return
        }

        val op = intent?.getStringExtra("aa_tls") ?: return
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) {
            Log.w(TAG, "aa_tls='$op' ignored: not a debuggable build")
            return
        }

        if (op == "stop") {
            Log.i(TAG, "aa_tls: stopping receiver")
            AaTlsReceiver.active?.stop()
            Toast.makeText(this, getString(dev.aditixl7.R.string.aa_tls_stopped), Toast.LENGTH_SHORT).show()
            return
        }

        if (AaTlsReceiver.active != null) {
            Log.w(TAG, "aa_tls: receiver already running, ignoring '$op'")
            Toast.makeText(this, getString(dev.aditixl7.R.string.aa_tls_already_running), Toast.LENGTH_SHORT).show()
            return
        }

        val mode = when (intent.getStringExtra("aa_mode")?.lowercase()) {
            "listen" -> AaTlsReceiver.Mode.LISTEN
            else -> AaTlsReceiver.Mode.DIAL
        }
        val role = when (intent.getStringExtra("aa_role")?.lowercase()) {
            "server" -> AaTlsReceiver.TlsRole.SERVER
            "client" -> AaTlsReceiver.TlsRole.CLIENT
            else -> AaTlsReceiver.TlsRole.AUTO
        }
        val config = AaTlsReceiver.Config(
            mode = mode,
            host = intent.getStringExtra("aa_host") ?: "127.0.0.1",
            port = intent.getIntExtra("aa_port", AndroidAutoServer.PORT),
            tlsRole = role,
        )
        Log.i(TAG, "aa_tls: starting receiver $config")
        AaTlsReceiver(this, config).start()
        Toast.makeText(
            this,
            getString(dev.aditixl7.R.string.aa_tls_started, mode.name, role.name),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun maybeAutoStartOnAttach(intent: Intent?, recreated: Boolean = false) {
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (
            dev.caraalink.ui.isRepeatedAttach(
                recreated || fromRecents,
                dev.caraalink.connection.ConnectionStateHolder.snapshot,
            )
        ) return
        @Suppress("DEPRECATION")
        val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY) ?: return
        Log.i(TAG, "maybeAutoStartOnAttach: launched via attach intent, starting car session")
        val serviceIntent = Intent(this, UsbLinkForegroundService::class.java)
            .setAction(UsbLinkForegroundService.ACTION_START_SESSION)
            .putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
        startForegroundService(serviceIntent)
    }

    // When the app is already running, picking it in the USB chooser delivers
    // the attach intent here instead of onCreate.
    override fun onResume() {
        super.onResume()
        applyUiOrientationFromPrefs()
        carLaunchPending = false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-apply orientation preference after any configuration change
        // (rotation, dark/light mode, font scale, etc.) so the activity is
        // not recreated and the UI stays in place.
        applyUiOrientationFromPrefs()
    }

    private fun applyUiOrientationFromPrefs() {
        requestedOrientation = when (AppSettings.uiOrientation(this)) {
            "landscape" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun onStart() {
        super.onStart()
        // No auto-connect: LAN/hotspot is started explicitly with "Connect without a cable".
        // Auto-starting caused repeated session churn that broke the car's connect-back.
    }

    /** The car's USB attach opens the app right as the driver sets off; no pop-up then. */
    private fun launchedByCar(intent: Intent?): Boolean =
        intent?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Log.i(TAG, "onNewIntent: action=${intent.action}")
        LaunchSourceHolder.capture(intent)
        captureConnectCommand()
        ConnectionMetrics.recordAppOpened(this)
        carLaunchPending = launchedByCar(intent)
        maybeAutoStartOnAttach(intent)
        maybeStartAaTls(intent)
    }

}
