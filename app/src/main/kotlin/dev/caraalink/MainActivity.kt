package dev.caraalink

import android.content.Intent
import android.content.SharedPreferences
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
import androidx.compose.runtime.Composable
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
import dev.caraalink.settings.PreferenceKeys
import dev.caraalink.settings.activityInfoOrientation
import dev.caraalink.settings.prefs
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
import dev.caraalink.ui.theme.isDarkTheme
import dev.caraalink.ui.SettingsDestination
import dev.caraalink.ui.WhatsNewDialog
import dev.caraalink.ui.isRepeatedAttach
import dev.caraalink.ui.permissionsGranted
import dev.caraalink.update.ChangelogRepository
import dev.caraalink.update.UpdateChecker
import dev.caraalink.diagnostics.CrashMarker
import dev.caraalink.connection.ConnectionStateHolder
import dev.aditixl7.BuildConfig
import dev.aditixl7.R
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.SystemClock
import androidx.activity.SystemBarStyle

enum class Screen { SETUP, HOME, SETTINGS, HELP, ABOUT, CHANGELOG, DEV_TOOLS }

private val SETTINGS_BACK_SCREENS = setOf(Screen.HELP, Screen.ABOUT, Screen.DEV_TOOLS)

/**
 * Where Back from [screen] lands and whether the "came from Settings"
 * flag survives it: the Settings sub-pages return to Settings keeping
 * the flag; everything else (Changelog included -- it is reached via
 * About but was never a Settings sub-page in this model) goes Home
 * and clears it. Pure so navigation can be characterized without an
 * Activity.
 */
internal fun backDestination(fromSettings: Boolean, screen: Screen): Pair<Screen, Boolean> =
    if (fromSettings && screen in SETTINGS_BACK_SCREENS) {
        Screen.SETTINGS to true
    } else {
        Screen.HOME to false
    }

/** The phone app: one Compose activity; also where Android sends the car's USB attach. */
@Suppress("TooManyFunctions")
class MainActivity : AppCompatActivity() {
    companion object {
        private const val TAG = "MainActivity"
    }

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
            connectCommandRequestedAtMs.value = SystemClock.elapsedRealtime()
        }
    }

    // True when the next recreate() is triggered by a language switch; skips
    // the automatic GitHub update check so changing language doesn't hit the
    // network on every tap.
    private var skipUpdateCheckOnRecreate = false

    override fun attachBaseContext(newBase: Context) {
        // Localize the activity context from the persisted preference before
        // creation. Applying the locale at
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

    @Suppress("TooGenericExceptionCaught")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Skip automatic update check when this recreate was triggered by a
        // language switch (flag persisted via onSaveInstanceState below).
        skipUpdateCheckOnRecreate = savedInstanceState?.getBoolean("skip_update_check_on_recreate") ?: false
        applyUiOrientationFromPrefs()
        applySystemBarStyle()
        Log.i(TAG, "onCreate: launch intent action=${intent?.action} extras=${intent?.extras}")
        CrashMarker.consumeLastCrash(this)?.let { summary ->
            Toast.makeText(this, getString(R.string.crash_restart, summary), Toast.LENGTH_LONG).show()
        }
        if (!skipUpdateCheckOnRecreate) {
            UpdateChecker.checkIfDue(this)
        }
        LaunchSourceHolder.capture(intent, isRecreate = savedInstanceState != null)
        captureConnectCommand()
        ConnectionMetrics.recordAppOpened(this)
        maybeAutoStartOnAttach(intent, recreated = savedInstanceState != null)
        maybeStartAaTls(intent)
        val firstScreen = if (
            AppSettings.setupComplete(this) &&
            permissionsGranted(this)
        ) Screen.HOME else Screen.SETUP
        try {
            setContent {
                MainContent(activity = this@MainActivity, firstScreen = firstScreen)
            }
        } catch (e: Throwable) {
            Log.e(TAG, "setContent crashed", e)
            // Fall back to a blank screen rather than crashing the app outright.
        }
    }

    @Composable
    private fun MainContent(activity: MainActivity, firstScreen: Screen) {
        AaBridgeTheme {
            AutoCloseOnConnect(activity)
            var screen by rememberSaveable { mutableStateOf(firstScreen) }
            var fromSettings by rememberSaveable { mutableStateOf(false) }
            val whatsNewNote = remember {
                val launchedByCarFlag = launchedByCar(activity.intent)
                val seenVersion = AppSettings.changelogLastSeenVersion(activity)
                if (!launchedByCarFlag && seenVersion != BuildConfig.VERSION_NAME) {
                    ChangelogRepository.current(activity)
                } else {
                    null
                }
            }
            var showWhatsNew by rememberSaveable { mutableStateOf(whatsNewNote != null) }
            val markChangelogSeen = {
                AppSettings.setChangelogLastSeenVersion(activity, BuildConfig.VERSION_NAME)
            }
            val back = {
                val (destination, staysFromSettings) = backDestination(fromSettings, screen)
                screen = destination
                fromSettings = staysFromSettings
            }
            BackHandler(enabled = screen != Screen.HOME && screen != Screen.SETUP) { back() }
            MainNavigation(
                activity = activity,
                screen = screen,
                fromSettings = fromSettings,
                onScreenChange = { screen = it },
                onFromSettingsChange = { fromSettings = it },
            )
            if (showWhatsNew && whatsNewNote != null) {
                WhatsNewDialog(
                    notes = whatsNewNote.notes,
                    onSeen = {
                        markChangelogSeen()
                        showWhatsNew = false
                    },
                    onViewAll = {
                        fromSettings = true
                        screen = Screen.CHANGELOG
                        markChangelogSeen()
                        showWhatsNew = false
                    },
                )
            }
        }
    }

    @Composable
    private fun MainNavigation(
        activity: MainActivity,
        screen: Screen,
        fromSettings: Boolean,
        onScreenChange: (Screen) -> Unit,
        onFromSettingsChange: (Boolean) -> Unit,
    ) {
        when (screen) {
            Screen.SETUP -> SetupScreen(onDone = { onScreenChange(Screen.HOME) }, activity = activity)
            Screen.HOME -> HomeScreen(
                onOpenSettings = { onScreenChange(Screen.SETTINGS) },
                onPermissionsRevoked = { onScreenChange(Screen.SETUP) },
                connectRequested = activity.connectCommandRequested.value,
                connectRequestedAtMs = activity.connectCommandRequestedAtMs.value,
                onConnectConsumed = { activity.connectCommandRequested.value = false },
            )
            Screen.SETTINGS -> SettingsScreen(
                activity = activity,
                onBack = {
                    val (destination, staysFromSettings) = backDestination(fromSettings, screen)
onScreenChange(destination); onFromSettingsChange(staysFromSettings)
                },
                onNavigateDestination = { destination ->
                    onFromSettingsChange(true)
                    onScreenChange(
                        when (destination) {
                            SettingsDestination.HELP -> Screen.HELP
                            SettingsDestination.ABOUT -> Screen.ABOUT
                            SettingsDestination.DEV_TOOLS -> Screen.DEV_TOOLS
                        },
                    )
                },
                onLanguageChange = { lang ->
                    activity.skipUpdateCheckOnRecreate = true
                    AppSettings.setAppLanguage(activity, lang)
                    activity.recreate()
                },
            )
            Screen.HELP -> HelpScreen(
                onBack = {
                    val (destination, staysFromSettings) = backDestination(fromSettings, screen)
onScreenChange(destination); onFromSettingsChange(staysFromSettings)
                },
                onRunSetup = { onFromSettingsChange(false); onScreenChange(Screen.SETUP) },
            )
            Screen.ABOUT -> AboutScreen(
                onBack = {
                    val (destination, staysFromSettings) = backDestination(fromSettings, screen)
onScreenChange(destination); onFromSettingsChange(staysFromSettings)
                },
                onChangelog = { onFromSettingsChange(true); onScreenChange(Screen.CHANGELOG) },
            )
            Screen.CHANGELOG -> ChangelogScreen(onBack = {
                val (destination, staysFromSettings) = backDestination(fromSettings, screen)
onScreenChange(destination); onFromSettingsChange(staysFromSettings)
            })
            Screen.DEV_TOOLS -> DeveloperToolsScreen(onBack = {
                val (destination, staysFromSettings) = backDestination(fromSettings, screen)
onScreenChange(destination); onFromSettingsChange(staysFromSettings)
            })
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
            handleAaProbe(probe, intent)
            return
        }
        val op = intent?.getStringExtra("aa_tls") ?: return
        handleAaTls(op, intent)
    }

    private fun handleAaProbe(probe: String, intent: Intent) {
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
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

    private fun handleAaTls(op: String, intent: Intent) {
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) {
            if (op == "stop") {
                Log.i(TAG, "aa_tls: stopping receiver")
                AaTlsReceiver.active?.stop()
                Toast.makeText(this, getString(R.string.aa_tls_stopped), Toast.LENGTH_SHORT).show()
            } else if (AaTlsReceiver.active != null) {
                Log.w(TAG, "aa_tls: receiver already running, ignoring '$op'")
                Toast.makeText(this, getString(R.string.aa_tls_already_running), Toast.LENGTH_SHORT).show()
            } else {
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
                    getString(R.string.aa_tls_started, mode.name, role.name),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        } else {
            Log.w(TAG, "aa_tls='$op' ignored: not a debuggable build")
        }
    }

    private fun maybeAutoStartOnAttach(intent: Intent?, recreated: Boolean = false) {
        if (intent?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
            val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            if (!isRepeatedAttach(recreated || fromRecents, ConnectionStateHolder.snapshot)) {
                @Suppress("DEPRECATION")
                val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY)
                if (accessory != null) {
                    Log.i(TAG, "maybeAutoStartOnAttach: launched via attach intent, starting car session")
                    val serviceIntent = Intent(this, UsbLinkForegroundService::class.java)
                        .setAction(UsbLinkForegroundService.ACTION_START_SESSION)
                        .putExtra(UsbManager.EXTRA_ACCESSORY, accessory)
                    startForegroundService(serviceIntent)
                }
            }
        }
    }

    // When the app is already running, picking it in the USB chooser delivers
    // the attach intent here instead of onCreate.
    override fun onResume() {
        super.onResume()
        applyUiOrientationFromPrefs()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-apply orientation preference after any configuration change
        // (rotation, dark/light mode, font scale, etc.) so the activity is
        // not recreated and the UI stays in place.
        applyUiOrientationFromPrefs()
        applySystemBarStyle()
    }

    /**
     * Status/navigation bar icon contrast follows the resolved theme mode (not
     * only the system one), so the bars stay readable when Theme is forced to
     * Light or Dark in Settings.
     */
    private fun applySystemBarStyle() {
        val style = SystemBarStyle.auto(
            Color.TRANSPARENT,
            Color.TRANSPARENT,
            detectDarkMode = { resources -> isDarkTheme(this, resources.configuration) },
        )
        // Edge-to-edge may not be supported on all OEM skins / API levels -- don't let it crash launch.
        runCatching { enableEdgeToEdge(style, style) }
            .onFailure { Log.w(TAG, "enableEdgeToEdge failed", it) }
    }

    /** A Theme change made in Settings must repaint the system bars too. */
    private val themeModeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PreferenceKeys.THEME_MODE) applySystemBarStyle()
        }

    private fun applyUiOrientationFromPrefs() {
        requestedOrientation = AppSettings.uiOrientation(this).activityInfoOrientation()
    }

    override fun onStart() {
        super.onStart()
        prefs(this).registerOnSharedPreferenceChangeListener(themeModeListener)
        // No auto-connect: LAN/hotspot is started explicitly with "Connect without a cable".
        // Auto-starting caused repeated session churn that broke the car's connect-back.
    }

    override fun onStop() {
        prefs(this).unregisterOnSharedPreferenceChangeListener(themeModeListener)
        super.onStop()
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
        maybeAutoStartOnAttach(intent)
        maybeStartAaTls(intent)
    }

}
