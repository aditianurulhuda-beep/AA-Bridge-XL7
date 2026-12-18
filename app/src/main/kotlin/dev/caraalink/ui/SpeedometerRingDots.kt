package dev.caraalink.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aditixl7.R
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.flow.StateFlow

/** Speedometer direvamp: tick setiap [TICK_STEP_KMH] km/h + titik menyala alih-alih garis zona. */
@Composable
fun SpeedometerRingDots(
    speedKmhFlow: StateFlow<Float>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val speedKmh by speedKmhFlow.collectAsStateWithLifecycle(0f)
    val displaySpeed = speedKmh.coerceAtLeast(0f)

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) PRESSED_SCALE else REST_SCALE,
        animationSpec = tween(PRESS_DURATION_MS),
        label = "press",
    )
    val haptic = LocalHapticFeedback.current
    val speedDescription = stringResource(R.string.speedometer_content_description, displaySpeed.toInt())

    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .size(RING_BEZEL_DIAMETER)
            .semantics { contentDescription = speedDescription }
            .background(
                Brush.radialGradient(listOf(Dash.ringBezel1, Dash.ringBezel2)),
                CircleShape,
            )
            .border(
                BorderStroke(
                    RING_BEZEL_BORDER_WIDTH,
                    Brush.linearGradient(listOf(Dash.ringBorder1, Dash.ringBorder2, Dash.ringBorder1)),
                ),
                CircleShape,
            )
            .clip(CircleShape)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onClick()
                        },
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        SpeedometerDotsCanvas(displaySpeed = displaySpeed)
        SpeedometerDotsLabel(displaySpeed)
    }
}

@Composable
private fun SpeedometerDotsCanvas(displaySpeed: Float) {
    val palette = SpeedometerPalette()
    Canvas(modifier = Modifier.fillMaxSize()) {
        val geometry = speedometerGeometry()
        drawCircle(palette.discBrush, center = geometry.center, radius = geometry.discRadius)
        drawTrack(geometry, palette, displaySpeed)
        drawTickDots(geometry, palette, displaySpeed)
    }
}

@Composable
private fun SpeedometerPalette(): SpeedometerColors = SpeedometerColors(
    discBrush = Brush.radialGradient(listOf(Dash.ringDisc1, Dash.ringDisc2)),
    trackColor = Dash.track.copy(alpha = TRACK_ALPHA),
    green = Dash.success,
    amber = Dash.amber,
    red = Dash.alert,
)

private data class SpeedometerColors(
    val discBrush: Brush,
    val trackColor: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
)

private data class SpeedometerGeometry(
    val center: Offset,
    val topLeft: Offset,
    val arcSize: Size,
    val diameter: Float,
    val trackWidth: Float,
    val strokeWidth: Float,
    val discRadius: Float,
)

private fun DrawScope.speedometerGeometry(): SpeedometerGeometry {
    val inset = SPEEDOMETER_INSET
    val diameter = size.minDimension - inset * 2f
    return SpeedometerGeometry(
        center = Offset(size.width / 2f, size.height / 2f),
        topLeft = Offset((size.width - diameter) / 2f, inset),
        arcSize = Size(diameter, diameter),
        diameter = diameter,
        trackWidth = TRACK_WIDTH,
        strokeWidth = ARC_STROKE_WIDTH,
        discRadius = diameter / 2f + ARC_STROKE_WIDTH / 2f,
    )
}

/** Draw dimmed track + progress arc. */
private fun DrawScope.drawTrack(g: SpeedometerGeometry, p: SpeedometerColors, speed: Float) {
    drawArc(
        p.trackColor,
        SPEEDOMETER_START_ANGLE,
        SPEEDOMETER_SWEEP_DEGREES,
        false,
        g.topLeft,
        g.arcSize,
        style = Stroke(g.trackWidth, cap = StrokeCap.Round),
    )
    val sweep = speedArcFraction(speed) * SPEEDOMETER_SWEEP_DEGREES
    val color = when (speedBand(speed)) {
        SpeedBand.GREEN -> p.green
        SpeedBand.AMBER -> p.amber
        SpeedBand.RED -> p.red
    }
    if (sweep > MIN_SWEEP_ANGLE) {
        drawArc(
            color,
            SPEEDOMETER_START_ANGLE,
            sweep,
            false,
            g.topLeft,
            g.arcSize,
            style = Stroke(g.strokeWidth, cap = StrokeCap.Round),
        )
    }
}

/** Draw one lit/dim thin tick line per step (0..180 km/h). */
private fun DrawScope.drawTickDots(g: SpeedometerGeometry, p: SpeedometerColors, speed: Float) {
    val radius = g.diameter / 2f - g.trackWidth / 2f - DOT_OFFSET_PX
    for (i in 0..DOT_COUNT) {
        val tickKmh = (i * TICK_STEP_KMH).coerceAtMost(SPEEDOMETER_MAX_KMH)
        val angle = SPEEDOMETER_START_ANGLE + (tickKmh / SPEEDOMETER_MAX_KMH) * SPEEDOMETER_SWEEP_DEGREES
        val radians = Math.toRadians(angle.toDouble())
        val cosR = Math.cos(radians).toFloat()
        val sinR = Math.sin(radians).toFloat()
        val lineLength = if (tickKmh % MAJOR_TICK_STEP_KMH == 0f) TICK_LINE_LENGTH_LONG_PX else TICK_LINE_LENGTH_PX
        val outerX = g.center.x + radius * cosR
        val outerY = g.center.y + radius * sinR
        val innerX = g.center.x + (radius - lineLength) * cosR
        val innerY = g.center.y + (radius - lineLength) * sinR
        val color = when (speedBand(tickKmh)) {
            SpeedBand.GREEN -> p.green
            SpeedBand.AMBER -> p.amber
            SpeedBand.RED -> p.red
        }
        val alpha = if (speed >= tickKmh) LIT_ALPHA else DIM_ALPHA
        drawLine(
            color = color.copy(alpha = alpha),
            start = Offset(innerX, innerY),
            end = Offset(outerX, outerY),
            strokeWidth = TICK_LINE_STROKE_PX,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun SpeedometerDotsLabel(speedKmh: Float) {
    val readoutColor = Dash.ringReadout
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = speedKmh.toInt().toString(),
            fontSize = 56.sp,
            fontWeight = FontWeight.ExtraBold,
            color = readoutColor,
            letterSpacing = (-1.5).sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.speedometer_unit),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = readoutColor.copy(alpha = 0.7f),
            letterSpacing = 1.sp,
            textAlign = TextAlign.Center,
        )
    }
}

private const val PRESSED_SCALE = 0.96f
private const val REST_SCALE = 1f
private const val PRESS_DURATION_MS = 90
private const val TRACK_ALPHA = 0.3f
private const val MIN_SWEEP_ANGLE = 0.5f
private const val LIT_ALPHA = 1f
private const val DIM_ALPHA = 0.15f
private const val MAJOR_TICK_STEP_KMH = 10f
private const val DOT_COUNT = 36
private const val TICK_STEP_KMH = 5f
private const val SPEEDOMETER_INSET = 20f
private const val TRACK_WIDTH = 8f
private const val ARC_STROKE_WIDTH = 14f
private const val DOT_OFFSET_PX = 4f
private const val TICK_LINE_LENGTH_PX = 16f
private const val TICK_LINE_LENGTH_LONG_PX = 24f
private const val TICK_LINE_STROKE_PX = 3.5f
private val RING_BEZEL_DIAMETER = 216.dp
private val RING_BEZEL_BORDER_WIDTH: Dp = 2.dp
