package dev.caraalink.ui.theme

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.PreferenceKeys
import dev.caraalink.settings.prefs

@Suppress("MagicNumber")
private val LightScheme = lightColorScheme(
    primary = SavannaIvory.Teal, onPrimary = Color(0xFFFFFFFF),
    primaryContainer = SavannaIvory.GlowTeal, onPrimaryContainer = Color(0xFF3A2F1F),
    secondary = SavannaIvory.Cyan, onSecondary = Color(0xFFFFFFFF),
    tertiary = SavannaIvory.Amber, onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = SavannaIvory.GlowAmber, onTertiaryContainer = Color(0xFF3A2408),
    error = SavannaIvory.Amber, onError = Color(0xFFFFFFFF),
    background = SavannaIvory.Background, onBackground = SavannaIvory.Text,
    surface = SavannaIvory.Background, onSurface = SavannaIvory.Text,
    surfaceVariant = SavannaIvory.Track, onSurfaceVariant = SavannaIvory.Muted,
    surfaceContainerLowest = Color(0xFFF8F2E4), surfaceContainerLow = Color(0xFFF5EDD8),
    surfaceContainer = SavannaIvory.Tile,
    surfaceContainerHigh = Color(0xFFE8DFC8), surfaceContainerHighest = Color(0xFFE0D6BC),
    outline = SavannaIvory.TileBorder, outlineVariant = SavannaIvory.Track,
)

@Suppress("MagicNumber")
private val DarkScheme = darkColorScheme(
    primary = GoogleMapsNight.Teal, onPrimary = Color(0xFF001F1E),
    primaryContainer = GoogleMapsNight.GlowTeal, onPrimaryContainer = Color(0xFFA7F3EE),
    secondary = GoogleMapsNight.Cyan, onSecondary = Color(0xFF001F24),
    tertiary = GoogleMapsNight.Amber, onTertiary = Color(0xFF2E1A00),
    tertiaryContainer = GoogleMapsNight.GlowAmber, onTertiaryContainer = Color(0xFFFFDFAA),
    error = GoogleMapsNight.Amber, onError = Color(0xFF690005),
    background = GoogleMapsNight.Background, onBackground = GoogleMapsNight.Text,
    surface = GoogleMapsNight.Background, onSurface = GoogleMapsNight.Text,
    surfaceVariant = GoogleMapsNight.Track, onSurfaceVariant = GoogleMapsNight.Muted,
    surfaceContainerLowest = Color(0xFF121518),
    surfaceContainerLow = Color(0xFF1A1D21),
    surfaceContainer = GoogleMapsNight.Tile,
    surfaceContainerHigh = Color(0xFF2C3038),
    surfaceContainerHighest = Color(0xFF3A3F47),
    outline = GoogleMapsNight.TileBorder, outlineVariant = GoogleMapsNight.Track,
)

private val Base = Typography()
private val Type = Base.copy(
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.Bold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Bold),
)

/** Observes a SharedPreferences key and exposes its value as Compose state. */
@Composable
private fun <T> rememberSharedPreference(
    context: Context,
    key: String,
    read: (SharedPreferences) -> T
): T {
    val prefs = prefs(context)
    val state = remember { mutableStateOf(read(prefs)) }
    val readRef = rememberUpdatedState(read)

    // Observe preference changes via lifecycle-aware listener
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val observer = remember {
        LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Re-read on resume in case prefs changed while backgrounded
                state.value = readRef.value(prefs)
            }
        }
    }
    // Also listen for direct preference changes while in foreground
    val listener = remember {
        SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == key) {
                state.value = readRef.value(prefs)
            }
        }
    }

    androidx.compose.runtime.DisposableEffect(lifecycle) {
        lifecycle.addObserver(observer)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            lifecycle.removeObserver(observer)
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    return state.value
}

/** Whether [this] mode resolves to the dark palette under [configuration]. */
fun AppSettings.ThemeMode.isDarkTheme(configuration: Configuration): Boolean = when (this) {
    AppSettings.ThemeMode.DARK -> true
    AppSettings.ThemeMode.LIGHT -> false
    AppSettings.ThemeMode.SYSTEM ->
        configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}

/**
 * The dark/light choice currently in effect, for callers outside composition
 * (for example the activity's system bar style).
 */
fun isDarkTheme(context: Context, configuration: Configuration): Boolean =
    AppSettings.themeMode(context).isDarkTheme(configuration)

@Composable
fun AaBridgeTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    // LocalConfiguration updates on onConfigurationChanged (the activity is not
    // recreated for uiMode), so SYSTEM mode follows a live day/night switch.
    val configuration = LocalConfiguration.current
    val themeMode = rememberSharedPreference(
        context = context,
        key = PreferenceKeys.THEME_MODE,
        read = { prefs -> AppSettings.themeMode(prefs) }
    )
    val useDark = themeMode.isDarkTheme(configuration)
    val scheme = if (useDark) DarkScheme else LightScheme
    // Screens read colours through the composable `Dash` accessor, so which
    // palette we install here decides the whole dashboard's look.
    val dash = if (useDark) GoogleMapsNight else SavannaIvory
    CompositionLocalProvider(LocalDashColors provides dash) {
        MaterialTheme(colorScheme = scheme, typography = Type, content = content)
    }
}
