package dev.caraalink.ui

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import dev.caraalink.ui.theme.AaBridgeTheme
import dev.aditixl7.BuildConfig
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.PreferenceKeys
import dev.caraalink.settings.edit
import dev.caraalink.settings.prefs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * Shared setup for Robolectric flow tests: permissions granted, update check
 * disabled (no network), changelog popup already seen, and known prefs.
 */
internal object FlowTestSeed {
    fun apply(
        app: Application,
        env: LinkEnvironment,
        setupComplete: Boolean,
        carConnectedOnce: Boolean,
    ) {
        prefs(app).edit {
            putBoolean(PreferenceKeys.UPDATE_AUTO_CHECK, false)
            putBoolean(PreferenceKeys.SETUP_COMPLETE, setupComplete)
            putBoolean(PreferenceKeys.DEV_MODE_CONFIRMED, setupComplete)
            putBoolean(PreferenceKeys.CAR_CONNECTED_ONCE, carConnectedOnce)
        }
        AppSettings.setChangelogLastSeenVersion(app, BuildConfig.VERSION_NAME)
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        // permissionsGranted() also requires notifications to be enabled.
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        LinkEnvironmentTestOverride.current = env
    }
}

/**
 * Fake link state the flow tests drive explicitly. No socket is opened and no
 * head unit is involved; [emit] behaves like ConnectionStateHolder.update().
 */
class FakeLinkEnvironment(
    var running: Boolean = true,
    initialSnapshot: ConnectionSnapshot = ConnectionSnapshot(),
    private val serverGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
) : LinkEnvironment {
    private val mutableState = MutableStateFlow(initialSnapshot)

    override val connectionState: StateFlow<ConnectionSnapshot> = mutableState

    fun emit(next: ConnectionSnapshot) {
        mutableState.value = next
    }

    override suspend fun serverRunning(dispatcher: kotlinx.coroutines.CoroutineDispatcher): Boolean {
        serverGate?.await()
        return running
    }
    override fun snapshot(): ConnectionSnapshot = mutableState.value
}

/**
 * Shared base for `createComposeRule` flow tests: one compose rule, a
 * [FakeLinkEnvironment] seeded before every test (and cleared after, so a
 * fake never leaks into a later class), themed content, and a fake
 * activity. Classes driving the real MainActivity via
 * `createAndroidComposeRule` keep using [FlowTestSeed] directly with
 * their own environment.
 */
abstract class ComposeFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    protected val fakeEnv = FakeLinkEnvironment()

    @Before
    fun seedFakeLinkEnvironment() {
        LinkEnvironmentTestOverride.current = fakeEnv
    }

    @After
    fun clearFakeLinkEnvironment() {
        LinkEnvironmentTestOverride.current = null
    }

    protected fun setThemedContent(content: @Composable () -> Unit) {
        composeRule.setContent {
            AaBridgeTheme { content() }
        }
    }

    protected fun fakeActivity(): Activity =
        Robolectric.buildActivity(Activity::class.java).create().get()
}
