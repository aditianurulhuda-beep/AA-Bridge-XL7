package dev.caraalink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

/** "Savanna Ivory" palette: warm ivory background, khaki accent, charcoal text. */
object Dash {
    val Background = Color(0xFFF5EDD8)
    val Tile = Color(0xFFEDE3CC)
    val TileBorder = Color(0xFFD9CFB5)
    val Track = Color(0xFFE5D9B8)
    val Teal = Color(0xFF8B7355)
    val Cyan = Color(0xFFA89060)
    val Amber = Color(0xFFC97A1A)
    val Orange = Color(0xFFD96A10)
    val Text = Color(0xFF2B2B2B)
    val Muted = Color(0xFF6B6558)
    val GlowTeal = Color(0xFFEDE3CC)
    val GlowAmber = Color(0xFFF5E6D0)
    val GlowIdle = Color(0xFFF0E8D5)
}

private val Scheme = lightColorScheme(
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

private val Base = Typography()
private val Type = Base.copy(
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.Bold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Bold),
)

@Composable
fun AaBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
}
