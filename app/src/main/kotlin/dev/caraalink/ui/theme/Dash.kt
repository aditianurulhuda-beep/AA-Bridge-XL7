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
 * Property names are PascalCase on purpose: they preserve the `Dash.Background`
 * call-site style the whole UI already uses.
 */
@Suppress("VariableNaming")
internal interface DashColors {
    val Background: Color
    val Tile: Color
    val TileBorder: Color
    val Track: Color
    val Teal: Color
    val Cyan: Color
    val Amber: Color
    val Orange: Color
    val Success: Color
    val Text: Color
    val Muted: Color
    val Alert: Color
    val TileOff: Color
    val LampOffIcon: Color
    val LampOffLabel: Color
    val AmberButtonText: Color
    val GlowTeal: Color
    val GlowAmber: Color
    val GlowIdle: Color
    // Status ring: the dashboard's metal bezel/disc plus the pulsing grey stop.
    val RingPulse: Color
    val RingBezel1: Color
    val RingBezel2: Color
    val RingBorder1: Color
    val RingBorder2: Color
    val RingDisc1: Color
    val RingDisc2: Color
    /**
     * Text drawn *on* the ring disc. The disc is dark metal in every palette,
     * so this must stay light regardless of the palette's overall light/dark
     * mode -- [Text] (near-black on the light palette) would vanish on it.
     */
    val RingReadout: Color
}

/** "Savanna Ivory" palette: warm ivory background, khaki accent, charcoal text. */
@Suppress("MagicNumber")
internal object SavannaIvory : DashColors {
    override val Background = Color(0xFFF5EDD8)
    override val Tile = Color(0xFFEDE3CC)
    override val TileBorder = Color(0xFFD9CFB5)
    override val Track = Color(0xFFE5D9B8)
    override val Teal = Color(0xFF8B7355)
    override val Cyan = Color(0xFFA89060)
    override val Amber = Color(0xFFC97A1A)
    override val Orange = Color(0xFFD96A10)
    override val Success = Color(0xFF22C55E)
    override val Text = Color(0xFF2B2B2B)
    override val Muted = Color(0xFF6B6558)
    override val Alert = Color(0xFFEF4444)
    override val TileOff = Color(0xFF9A9388)
    override val LampOffIcon = Color(0xFF34444A)
    override val LampOffLabel = Color(0xFF56656B)
    override val AmberButtonText = Color(0xFF1A0F02)
    override val GlowTeal = Tile
    override val GlowAmber = Color(0xFFF5E6D0)
    override val GlowIdle = Color(0xFFF0E8D5)
    override val RingPulse = Color(0xFF9CA3AF)
    override val RingBezel1 = Color(0xFF6E6A60)
    override val RingBezel2 = Color(0xFF4A463C)
    override val RingBorder1 = Color(0xFF8D887C)
    override val RingBorder2 = Color(0xFF33302A)
    override val RingDisc1 = Color(0xFF4A4A4A)
    override val RingDisc2 = Color(0xFF1F1F1F)
    // Near-white on the dark disc, matching the night palette's readout so the
    // speedometer looks the same in both themes.
    override val RingReadout = Color(0xFFE8EAED)
}

/** "Google Maps Night" palette: deep blue-grey backgrounds, teal accents, warm highlights. */
@Suppress("MagicNumber")
internal object GoogleMapsNight : DashColors {
    override val Background = Color(0xFF1A1D21)
    override val Tile = Color(0xFF23272E)
    override val TileBorder = Color(0xFF3A3F47)
    override val Track = Color(0xFF2C3038)
    override val Teal = Color(0xFF4DB6AC)
    override val Cyan = Color(0xFF80DEEA)
    override val Amber = Color(0xFFFFB74D)
    override val Orange = Color(0xFFFF8A65)
    override val Success = Color(0xFF66BB6A)
    override val Text = Color(0xFFE8EAED)
    override val Muted = Color(0xFF9AA0A6)
    override val Alert = Color(0xFFEF5350)
    override val TileOff = Color(0xFF5F6368)
    override val LampOffIcon = Color(0xFF8AB4F8)
    override val LampOffLabel = Color(0xFF9AA0A6)
    override val AmberButtonText = Color(0xFF1A1A1A)
    override val GlowTeal = Color(0xFF00695C)
    override val GlowAmber = Color(0xFF5D4037)
    override val GlowIdle = Color(0xFF2C3038)
    // Cooler metal so the ring does not read as warm brass on the night palette.
    override val RingPulse = Color(0xFF9AA0A6)
    override val RingBezel1 = Color(0xFF3A3F47)
    override val RingBezel2 = Color(0xFF22262C)
    override val RingBorder1 = Color(0xFF565C66)
    override val RingBorder2 = Color(0xFF14171A)
    override val RingDisc1 = Color(0xFF2C3038)
    override val RingDisc2 = Color(0xFF121518)
    override val RingReadout = Color(0xFFE8EAED)
}

/** The palette [AaBridgeTheme] installs for the current theme mode. */
internal val LocalDashColors = staticCompositionLocalOf<DashColors> { SavannaIvory }

/**
 * The active dashboard palette.
 *
 * Readable only from composables because the palette follows the theme mode
 * (see [AaBridgeTheme]); use it as `Dash.Background`, `Dash.Teal`, ...
 */
internal val Dash: DashColors
    @Composable get() = LocalDashColors.current
