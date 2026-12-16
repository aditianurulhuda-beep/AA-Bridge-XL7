package dev.caraalink.ui.theme

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.PreferenceKeys
import dev.caraalink.settings.prefs

private val LightScheme = lightColorScheme(
    primary = Dash.Teal, onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Dash.GlowTeal, onPrimaryContainer = Color(0xFF3A2F1F),
    secondary = Dash.Cyan, onSecondary = Color(0xFFFFFFFF),
    tertiary = Dash.Amber, onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Dash.GlowAmber, onTertiaryContainer = Color(0xFF3A2408),
    error = Dash.Amber, onError = Color(0xFFFFFFFF),
    background = Dash.Background, onBackground = Dash.Text,
    surface = Dash.Background, onSurface = Dash.Text,
    surfaceVariant = Dash.Track, onSurfaceVariant = Dash.Muted,
    surfaceContainerLowest = Color(0xFFF8F2E4), surfaceContainerLow = Color(0xFFF5EDD8),
    surfaceContainer = Dash.Tile, surfaceContainerHigh = Color(0xFFE8DFC8), surfaceContainerHighest = Color(0xFFE0D6BC),
    outline = Dash.TileBorder, outlineVariant = Dash.Track,
)

@Suppress("MagicNumber")
private val DarkScheme = darkColorScheme(
    primary = NightDash.Teal, onPrimary = Color(0xFF001F1E),
    primaryContainer = NightDash.GlowTeal, onPrimaryContainer = Color(0xFFA7F3EE),
    secondary = NightDash.Cyan, onSecondary = Color(0xFF001F24),
    tertiary = NightDash.Amber, onTertiary = Color(0xFF2E1A00),
    tertiaryContainer = NightDash.GlowAmber, onTertiaryContainer = Color(0xFFFFDFAA),
    error = NightDash.Amber, onError = Color(0xFF690005),
    background = NightDash.Background, onBackground = NightDash.Text,
    surface = NightDash.Background, onSurface = NightDash.Text,
    surfaceVariant = NightDash.Track, onSurfaceVariant = NightDash.Muted,
    surfaceContainerLowest = Color(0xFF121518),
    surfaceContainerLow = Color(0xFF1A1D21),
    surfaceContainer = NightDash.Tile,
    surfaceContainerHigh = Color(0xFF2C3038),
    surfaceContainerHighest = Color(0xFF3A3F47),
    outline = NightDash.TileBorder, outlineVariant = NightDash.Track,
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

@Composable
fun AaBridgeTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val themeMode = rememberSharedPreference(
        context = context,
        key = PreferenceKeys.THEME_MODE,
        read = { prefs ->
            when (prefs.getString(PreferenceKeys.THEME_MODE, "system")) {
                "light" -> AppSettings.ThemeMode.LIGHT
                "dark" -> AppSettings.ThemeMode.DARK
                else -> AppSettings.ThemeMode.SYSTEM
            }
        }
    )
    val isSystemDark =
        context.resources.configuration.uiMode.and(Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val useDark = when (themeMode) {
        AppSettings.ThemeMode.DARK -> true
        AppSettings.ThemeMode.LIGHT -> false
        AppSettings.ThemeMode.SYSTEM -> isSystemDark
    }
    val scheme = if (useDark) DarkScheme else LightScheme
    MaterialTheme(colorScheme = scheme, typography = Type, content = content)
}
