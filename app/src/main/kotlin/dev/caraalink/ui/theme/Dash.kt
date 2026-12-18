package dev.caraalink.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The colour set one dashboard palette provides.
 *
 * Screens never reference a palette directly: they read [Dash], which resolves
 * to whichever palette [AaBridgeTheme] currently installs. That keeps the two
 * palettes below the only place that knows about concrete colours, and makes a
 * theme switch repaint the whole UI without touching individual screens.
 *
 * Property names are PascalCase on purpose: they preserve the `Dash.background`
 * call-site style the whole UI already uses.
 */
internal interface DashColors {
    val background: Color
    val tile: Color
    val tileBorder: Color
    val track: Color
    val teal: Color
    val cyan: Color
    val amber: Color
    val orange: Color
    val success: Color
    val text: Color
    val muted: Color
    val alert: Color
    val tileOff: Color
    val lampOffIcon: Color
    val lampOffLabel: Color
    val amberButtonText: Color
    val glowTeal: Color
    val glowAmber: Color
    val glowIdle: Color
    // Status ring: the dashboard's metal bezel/disc plus the pulsing grey stop.
    val ringPulse: Color
    val ringBezel1: Color
    val ringBezel2: Color
    val ringBorder1: Color
    val ringBorder2: Color
    val ringDisc1: Color
    val ringDisc2: Color
    /**
     * Text drawn *on* the ring disc. The disc is dark metal in every palette,
     * so this must stay light regardless of the palette's overall light/dark
     * mode -- [Text] (near-black on the light palette) would vanish on it.
     */
    val ringReadout: Color
}

/** "Savanna Ivory" palette: warm ivory background, khaki accent, charcoal text. */
@Suppress("MagicNumber")
internal object SavannaIvory : DashColors {
    override val background = Color(0xFFF5EDD8)
    override val tile = Color(0xFFEDE3CC)
    override val tileBorder = Color(0xFFD9CFB5)
    override val track = Color(0xFFE5D9B8)
    override val teal = Color(0xFF8B7355)
    override val cyan = Color(0xFFA89060)
    override val amber = Color(0xFFC97A1A)
    override val orange = Color(0xFFD96A10)
    override val success = Color(0xFF22C55E)
    override val text = Color(0xFF2B2B2B)
    override val muted = Color(0xFF6B6558)
    override val alert = Color(0xFFEF4444)
    override val tileOff = Color(0xFF9A9388)
    override val lampOffIcon = Color(0xFF34444A)
    override val lampOffLabel = Color(0xFF56656B)
    override val amberButtonText = Color(0xFF1A0F02)
    override val glowTeal = tile
    override val glowAmber = Color(0xFFF5E6D0)
    override val glowIdle = Color(0xFFF0E8D5)
    override val ringPulse = Color(0xFF9CA3AF)
    override val ringBezel1 = Color(0xFF6E6A60)
    override val ringBezel2 = Color(0xFF4A463C)
    override val ringBorder1 = Color(0xFF8D887C)
    override val ringBorder2 = Color(0xFF33302A)
    override val ringDisc1 = Color(0xFF4A4A4A)
    override val ringDisc2 = Color(0xFF1F1F1F)
    // Near-white on the dark disc, matching the night palette's readout so the
    // speedometer looks the same in both themes.
    override val ringReadout = Color(0xFFE8EAED)
}

/** "Google Maps Night" palette: deep blue-grey backgrounds, teal accents, warm highlights. */
@Suppress("MagicNumber")
internal object GoogleMapsNight : DashColors {
    override val background = Color(0xFF1A1D21)
    override val tile = Color(0xFF23272E)
    override val tileBorder = Color(0xFF3A3F47)
    override val track = Color(0xFF2C3038)
    override val teal = Color(0xFF4DB6AC)
    override val cyan = Color(0xFF80DEEA)
    override val amber = Color(0xFFFFB74D)
    override val orange = Color(0xFFFF8A65)
    override val success = Color(0xFF66BB6A)
    override val text = Color(0xFFE8EAED)
    override val muted = Color(0xFF9AA0A6)
    override val alert = Color(0xFFEF5350)
    override val tileOff = Color(0xFF5F6368)
    override val lampOffIcon = Color(0xFF8AB4F8)
    override val lampOffLabel = Color(0xFF9AA0A6)
    override val amberButtonText = Color(0xFF1A1A1A)
    override val glowTeal = Color(0xFF00695C)
    override val glowAmber = Color(0xFF5D4037)
    override val glowIdle = Color(0xFF2C3038)
    // Cooler metal so the ring does not read as warm brass on the night palette.
    override val ringPulse = Color(0xFF9AA0A6)
    override val ringBezel1 = Color(0xFF3A3F47)
    override val ringBezel2 = Color(0xFF22262C)
    override val ringBorder1 = Color(0xFF565C66)
    override val ringBorder2 = Color(0xFF14171A)
    override val ringDisc1 = Color(0xFF2C3038)
    override val ringDisc2 = Color(0xFF121518)
    override val ringReadout = Color(0xFFE8EAED)
}

/** The palette [AaBridgeTheme] installs for the current theme mode. */
internal val LocalDashColors = staticCompositionLocalOf<DashColors> { SavannaIvory }

/**
 * The active dashboard palette.
 *
 * Readable only from composables because the palette follows the theme mode
 * (see [AaBridgeTheme]); use it as `Dash.background`, `Dash.teal`, ...
 */
internal val Dash: DashColors
    @Composable get() = LocalDashColors.current
