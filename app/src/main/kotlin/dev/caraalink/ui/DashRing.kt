package dev.caraalink.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.flow.StateFlow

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
    val pulse by motion.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(RING_PULSE_HALF_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    val searchingColor = lerp(Dash.Alert, Dash.RingPulse, pulse)
    val connectingColor = lerp(Dash.RingPulse, Dash.Success, pulse)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) RING_PRESS_SCALE else RING_REST_SCALE,
        animationSpec = tween(RING_PRESS_MS),
        label = "press",
    )
    val haptic = LocalHapticFeedback.current
    val arcColor = ringArcColor(mode, searchingColor, connectingColor)
    val labelColor = ringLabelColor(mode)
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
        StatusRingCanvas(arcColor)
        StatusRingLabel(icon, label, labelColor)
    }
}

@Composable
private fun StatusRingCanvas(arcColor: Color) {
    val trackColor = Dash.Track
    val disc1 = Dash.RingDisc1
    val disc2 = Dash.RingDisc2
    val colors = listOf(arcColor, arcColor)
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
}

@Composable
private fun StatusRingLabel(icon: Painter, label: String, labelColor: Color) {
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

@Composable
private fun ringArcColor(
    mode: RingMode,
    searchingColor: Color,
    connectingColor: Color,
): Color = when (mode) {
    RingMode.IDLE -> Dash.Alert
    RingMode.ALERT -> Dash.Alert
    RingMode.SEARCHING -> searchingColor
    RingMode.CONNECTING -> connectingColor
    RingMode.FULL -> Dash.Success
}

@Composable
private fun ringLabelColor(mode: RingMode): Color = when (mode) {
    RingMode.IDLE -> Dash.Success
    RingMode.ALERT -> Dash.Alert
    RingMode.SEARCHING -> Dash.Alert
    RingMode.CONNECTING -> Dash.Success
    RingMode.FULL -> Dash.Alert
}


// ==================== Speedometer Ring ====================

private const val SPEEDOMETER_MAX_KMH = 180f
// Classic speedometer layout: arc starts at 7 o'clock (120°) and sweeps
// clockwise through 9 (180°), 12 (270°) and 3 (0°) to end at 5 o'clock (60°),
// leaving the bottom (between 5 and 7) open. 120° + 300° = 420° = 60°.
private const val SPEEDOMETER_SWEEP_DEGREES = 300f
private const val SPEEDOMETER_START_ANGLE = 120f // 7 o'clock (bottom-left)
private val SPEEDOMETER_STROKE_WIDTH = 14.dp
private val SPEEDOMETER_TRACK_STROKE_WIDTH = 8.dp
private val SPEEDOMETER_INSET = 20.dp
private const val SPEEDOMETER_GREEN_THRESHOLD = 60f
private const val SPEEDOMETER_AMBER_THRESHOLD = 100f
private const val SPEEDOMETER_MIN_SWEEP_DEGREES = 0.5f
private const val SPEEDOMETER_TICK_START_KMH = 30
private const val SPEEDOMETER_TICK_END_KMH = 180
private const val SPEEDOMETER_TICK_STEP_KMH = 30
private const val SPEEDOMETER_TICK_LENGTH = 12f
private const val SPEEDOMETER_TICK_STROKE_WIDTH = 1.5f

/** Speedometer ring shown when connected: large digital speed in center + colored arc around. */
@Composable
fun SpeedometerRing(
    speedKmhFlow: StateFlow<Float>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val speedKmh by speedKmhFlow.collectAsStateWithLifecycle(0f)
    val displaySpeed = speedKmh.coerceIn(0f, SPEEDOMETER_MAX_KMH)

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) RING_PRESS_SCALE else RING_REST_SCALE,
        animationSpec = tween(RING_PRESS_MS),
        label = "press",
    )
    val haptic = LocalHapticFeedback.current

    // Arc color based on speed: green < 60, amber 60-100, red > 100
    val arcColor = when {
        displaySpeed < SPEEDOMETER_GREEN_THRESHOLD -> Dash.Success
        displaySpeed < SPEEDOMETER_AMBER_THRESHOLD -> Dash.Amber
        else -> Dash.Alert
    }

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
        SpeedometerCanvas(displaySpeed, arcColor)
        SpeedometerLabel(displaySpeed)
    }
}

@Composable
private fun SpeedometerCanvas(speedKmh: Float, arcColor: Color) {
    val trackColor = Dash.Track.copy(alpha = 0.3f)
    val disc1 = Dash.RingDisc1
    val disc2 = Dash.RingDisc2
    val tickColor = Dash.RingReadout.copy(alpha = 0.5f)

    Canvas(Modifier.fillMaxSize()) {
        val strokeWidth = SPEEDOMETER_STROKE_WIDTH.toPx()
        val trackWidth = SPEEDOMETER_TRACK_STROKE_WIDTH.toPx()
        val inset = SPEEDOMETER_INSET.toPx()
        val diameter = size.minDimension - inset * 2
        val arcSize = Size(diameter, diameter)
        val topLeft = Offset((size.width - diameter) / 2, inset)
        val center = Offset(size.width / 2f, size.height / 2f)

        // Background disc
        drawCircle(
            Brush.radialGradient(listOf(disc1, disc2)),
            center = center,
            radius = diameter / 2f + strokeWidth / 2f
        )

        // Full track (dimmed)
        drawArc(
            trackColor,
            SPEEDOMETER_START_ANGLE,
            SPEEDOMETER_SWEEP_DEGREES,
            false,
            topLeft,
            arcSize,
            style = Stroke(trackWidth, cap = StrokeCap.Round)
        )

        // Progress arc based on speed
        val sweepAngle = (speedKmh / SPEEDOMETER_MAX_KMH) * SPEEDOMETER_SWEEP_DEGREES
        if (sweepAngle > SPEEDOMETER_MIN_SWEEP_DEGREES) {
            drawArc(
                arcColor,
                SPEEDOMETER_START_ANGLE,
                sweepAngle,
                false,
                topLeft,
                arcSize,
                style = Stroke(strokeWidth, cap = StrokeCap.Round)
            )
        }

        // Speed tick marks at 30, 60, 90, 120, 150, 180
        val tickRadius = diameter / 2f - trackWidth / 2f
        for (tickKmh in SPEEDOMETER_TICK_START_KMH..SPEEDOMETER_TICK_END_KMH step SPEEDOMETER_TICK_STEP_KMH) {
            val tickAngle = SPEEDOMETER_START_ANGLE + (tickKmh / SPEEDOMETER_MAX_KMH) * SPEEDOMETER_SWEEP_DEGREES
            val radians = Math.toRadians(tickAngle.toDouble())
            val innerX = center.x + (tickRadius - SPEEDOMETER_TICK_LENGTH) * Math.cos(radians)
            val innerY = center.y + (tickRadius - SPEEDOMETER_TICK_LENGTH) * Math.sin(radians)
            val outerX = center.x + tickRadius * Math.cos(radians)
            val outerY = center.y + tickRadius * Math.sin(radians)
            drawLine(
                tickColor,
                Offset(innerX.toFloat(), innerY.toFloat()),
                Offset(outerX.toFloat(), outerY.toFloat()),
                strokeWidth = SPEEDOMETER_TICK_STROKE_WIDTH
            )
        }
    }
}

@Composable
private fun SpeedometerLabel(speedKmh: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = speedKmh.toInt().toString(),
            fontSize = 56.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Dash.RingReadout,
            letterSpacing = (-1.5).sp,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "km/h",
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = Dash.RingReadout.copy(alpha = 0.7f),
            letterSpacing = 1.sp,
        )
    }
}
