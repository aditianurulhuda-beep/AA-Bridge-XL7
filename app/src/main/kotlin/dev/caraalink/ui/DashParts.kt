package dev.caraalink.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aditixl7.R
import dev.caraalink.ui.theme.Dash
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.CarLink
import androidx.compose.ui.geometry.Size
import dev.aditixl7.BuildConfig

enum class RingMode { IDLE, SEARCHING, CONNECTING, FULL, ALERT }

// Status ring styling constants (keep detekt MagicNumber happy).
private val RING_BEZEL_DIAMETER = 216.dp
private val RING_INSET = 28.dp
private val RING_STROKE_WIDTH = 11.dp
private val RING_BEZEL_BORDER_WIDTH = 2.dp
private const val RING_GLOW_ALPHA = 0.35f
private const val RING_PULSE_HALF_MS = 600
private const val RING_PRESS_MS = 90
private const val RING_PRESS_SCALE = 0.96f
private const val RING_REST_SCALE = 1f
private const val RING_FULL_SWEEP_DEGREES = 360f
private const val RING_GLOW_OUTER_STROKE_SCALE = 3.2f
private const val RING_GLOW_INNER_STROKE_SCALE = 1.9f
private const val GLOW_CENTER_Y_FRACTION = 0.3f
private const val TELLTALE_PULSE_SCALE = 1.12f
private const val TELLTALE_PULSE_HALF_MS = 900
private const val TELLTALE_GLOW_ALPHA = 0.3f

/** The dashboard's soft light behind the ring; a neutral glow that never
 *  tints the background (same on Home and Settings, connected or not). */
@Composable
fun Modifier.dashGlow(): Modifier {
    val bg = Dash.Background
    val glow = Dash.GlowIdle
    return background(bg).drawBehind {
        drawRect(
            Brush.radialGradient(
                listOf(glow, bg),
                center = Offset(size.width / 2, size.height * GLOW_CENTER_Y_FRACTION),
                radius = size.width * 1.1f,
            ),
        )
    }
}

/** The engine start/stop style status ring: pulses while searching/connecting, steady when connected or alert. */
@Composable
fun StatusRing(
    mode: RingMode,
    icon: Painter,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val motion = rememberInfiniteTransition(label = "ring")
    // The ring colour pulses smoothly (searching/connecting): ±1.2 s full
    // period, colours interpolated instead of blinked between two states.
    val pulse by motion.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(RING_PULSE_HALF_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    // Searching: red <-> gray; connecting: gray <-> green.
    val searchingColor = lerp(Dash.Alert, Dash.RingPulse, pulse)
    val connectingColor = lerp(Dash.RingPulse, Dash.Success, pulse)
    // Push-button feel: the whole ring dips briefly while pressed.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) RING_PRESS_SCALE else RING_REST_SCALE,
        animationSpec = tween(RING_PRESS_MS),
        label = "press",
    )
    val haptic = LocalHapticFeedback.current
    // Ring (arc) color.
    val arcColor = when (mode) {
        RingMode.IDLE -> Dash.Alert
        RingMode.ALERT -> Dash.Alert
        RingMode.SEARCHING -> searchingColor
        RingMode.CONNECTING -> connectingColor
        RingMode.FULL -> Dash.Success
    }
    // Label & icon color.
    val labelColor = when (mode) {
        RingMode.IDLE -> Dash.Success
        RingMode.ALERT -> Dash.Alert
        RingMode.SEARCHING -> Dash.Alert
        RingMode.CONNECTING -> Dash.Success
        RingMode.FULL -> Dash.Alert
    }
    // Solid arc color; shading comes from the layered glow strokes below.
    // Two identical stops keep sweepGradient valid (it needs >= 2 colors).
    val colors = listOf(arcColor, arcColor)
    Box(
        modifier = modifier
            .size(RING_BEZEL_DIAMETER)
            .background(
                Brush.radialGradient(listOf(Dash.RingBezel1, Dash.RingBezel2)),
                CircleShape
            )
            .border(
                BorderStroke(
                    RING_BEZEL_BORDER_WIDTH,
                    Brush.linearGradient(listOf(Dash.RingBorder1, Dash.RingBorder2, Dash.RingBorder1))
                ),
                CircleShape
            )
            .clip(CircleShape)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onClick.invoke()
                        },
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center
    ) {
        val trackColor = Dash.Track
        val disc1 = Dash.RingDisc1
        val disc2 = Dash.RingDisc2
        Canvas(Modifier.fillMaxSize()) {
            val width = RING_STROKE_WIDTH.toPx()
            val inset = RING_INSET.toPx()
            val diameter = size.minDimension - inset * 2
            val arcSize = Size(diameter, diameter)
            val topLeft = Offset((size.width - diameter) / 2, inset)
            drawCircle(
                Brush.radialGradient(listOf(disc1, disc2)),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = (size.minDimension - inset * 2) / 2f + width / 2f
            )
            drawArc(trackColor, 0f, RING_FULL_SWEEP_DEGREES, false, topLeft, arcSize, style = Stroke(width))
            val brush = Brush.sweepGradient(colors)
            // No rotation: color alternates instead of a spinning arc.
            // Wide faint strokes under the ring read as glow without a blur pass.
            drawArc(
                brush, 0f, RING_FULL_SWEEP_DEGREES, false, topLeft, arcSize,
                alpha = RING_GLOW_ALPHA * 0.5f,
                style = Stroke(width * RING_GLOW_OUTER_STROKE_SCALE, cap = StrokeCap.Round)
            )
            drawArc(
                brush, 0f, RING_FULL_SWEEP_DEGREES, false, topLeft, arcSize,
                alpha = RING_GLOW_ALPHA,
                style = Stroke(width * RING_GLOW_INNER_STROKE_SCALE, cap = StrokeCap.Round)
            )
            drawArc(
                brush, 0f, RING_FULL_SWEEP_DEGREES, false, topLeft, arcSize,
                style = Stroke(width, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = label, tint = labelColor, modifier = Modifier.size(46.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                label.uppercase(),
                color = labelColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp,
            )
        }
    }
}

enum class Lamp { ON, OFF, ALERT }

/**
 * One indicator light, like a car's instrument cluster: teal when fine, amber when it needs the
 * driver, dim when off.
 */
@Composable
fun Telltale(icon: Painter, label: String, lamp: Lamp) {
    val color = when (lamp) {
        Lamp.ON -> Dash.Teal
        Lamp.ALERT -> Dash.Amber
        Lamp.OFF -> Dash.LampOffIcon
    }
    val pulse = if (lamp == Lamp.ON) {
        val t = rememberInfiniteTransition(label = "telltale")
        t.animateFloat(
            1f,
            TELLTALE_PULSE_SCALE,
            infiniteRepeatable(tween(TELLTALE_PULSE_HALF_MS), RepeatMode.Reverse),
            label = "pulse",
        ).value
    } else 1f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(48.dp).drawBehind {
                if (lamp != Lamp.OFF) {
                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = TELLTALE_GLOW_ALPHA), Color.Transparent)))
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(24.dp).scale(pulse))
        }
        Text(
            label.uppercase(),
            color = if (lamp == Lamp.OFF) Dash.LampOffLabel else Dash.Muted,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** The main action when things are fine: a teal outline that glows. */
@Composable
fun GlowButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Dash.Teal.copy(alpha = 0.07f))
            .border(BorderStroke(1.5.dp, Dash.Teal.copy(alpha = 0.85f)), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Dash.Teal, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
    }
}

/** The main action when something needs the driver. */
@Composable
fun AmberButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Dash.Amber, Dash.Orange)))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = Dash.AmberButtonText,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
    }
}

/** The quiet secondary action under the main one. */
@Composable
fun DashLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = Dash.Teal,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** The author's name, under the wordmark and at the foot of Settings. */
@Composable
fun Byline(modifier: Modifier = Modifier) {
    // The build in every screenshot a user sends.
    Text(
        "${stringResource(R.string.made_by)} · v${BuildConfig.VERSION_NAME} " +
            "(${BuildConfig.GIT_SHA})",
        modifier, color = Dash.Muted, fontSize = 11.sp,
    )
}

/** "AA BRIDGE" wordmark with the settings gear. */
@Composable
fun DashTopBar(onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Wordmark()
        }
        OutlinedIconButton(
            onClick = onOpenSettings,
            modifier = Modifier.padding(8.dp).testTag(UiTags.HOME_SETTINGS),
        ) {
            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings), tint = Dash.Teal)
        }
    }
}

/** The app-name wordmark with byline, shared by the top bar and [BrandBar]. */
@Composable
fun Wordmark() {
    Text(
        stringResource(R.string.app_name).uppercase(),
        color = Dash.Teal,
        fontSize = 13.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.5.sp,
    )
    Byline()
}

/** Rounded dashboard-card surface shared by [DashGroup] and the setup/help cards. */
@Composable
fun Modifier.dashCard(
    containerColor: Color = Dash.Tile,
    border: BorderStroke? = BorderStroke(1.dp, Dash.TileBorder),
): Modifier {
    val shape = RoundedCornerShape(18.dp)
    return clip(shape)
        .background(containerColor)
        .then(if (border != null) Modifier.border(border, shape) else Modifier)
}

/** Page with a back arrow and a title; Settings, Help, About and Changelog share it. */
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    tag: String? = null,
    showBack: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize().dashGlow(), color = Color.Transparent, contentColor = Dash.Text) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .let { if (tag != null) it.testTag(tag) else it },
        ) {
            if (showBack) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag(UiTags.BACK)) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                            tint = Dash.Teal,
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                    Text(
                        title.uppercase(),
                        color = Dash.Teal,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp,
                    )
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = content)
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        color = Dash.Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** A dashboard tile holding a few rows. */
@Composable
fun DashGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .dashCard(),
        content = content,
    )
}
