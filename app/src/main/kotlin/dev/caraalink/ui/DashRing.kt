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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aditixl7.R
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
    val searchingColor = lerp(Dash.alert, Dash.ringPulse, pulse)
    val connectingColor = lerp(Dash.ringPulse, Dash.success, pulse)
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
                Brush.radialGradient(listOf(Dash.ringBezel1, Dash.ringBezel2)),
                CircleShape
            )
            .border(
                BorderStroke(
                    RING_BEZEL_BORDER_WIDTH,
                    Brush.linearGradient(listOf(Dash.ringBorder1, Dash.ringBorder2, Dash.ringBorder1))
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
    val trackColor = Dash.track
    val disc1 = Dash.ringDisc1
    val disc2 = Dash.ringDisc2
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
    RingMode.IDLE -> Dash.alert
    RingMode.ALERT -> Dash.alert
    RingMode.SEARCHING -> searchingColor
    RingMode.CONNECTING -> connectingColor
    RingMode.FULL -> Dash.success
}

@Composable
private fun ringLabelColor(mode: RingMode): Color = when (mode) {
    RingMode.IDLE -> Dash.success
    RingMode.ALERT -> Dash.alert
    RingMode.SEARCHING -> Dash.alert
    RingMode.CONNECTING -> Dash.success
    RingMode.FULL -> Dash.alert
}


// ==================== Speedometer Ring ====================

// Scale, thresholds and mock curve live in SpeedometerMath.kt so they can be
// unit-tested; only paint dimensions stay here.
private val SPEEDOMETER_STROKE_WIDTH = 14.dp
private val SPEEDOMETER_TRACK_STROKE_WIDTH = 8.dp
private val SPEEDOMETER_INSET = 20.dp
private val SPEEDOMETER_TICK_LENGTH = 12.dp
private val SPEEDOMETER_TICK_STROKE_WIDTH = 1.5.dp
private const val SPEEDOMETER_MIN_SWEEP_DEGREES = 0.5f
private const val SPEEDOMETER_TICK_START_KMH = 30
private const val SPEEDOMETER_TICK_END_KMH = 180
private const val SPEEDOMETER_TICK_STEP_KMH = 30

/** Speedometer ring shown when connected: large digital speed in center + colored arc around. */
@Composable
fun SpeedometerRing(
    speedKmhFlow: StateFlow<Float>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val speedKmh by speedKmhFlow.collectAsStateWithLifecycle(0f)
    // The readout always shows the real reading; only the arc saturates.
    val displaySpeed = speedKmh.coerceAtLeast(0f)
    val speedDescription = stringResource(R.string.speedometer_content_description, displaySpeed.toInt())

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) RING_PRESS_SCALE else RING_REST_SCALE,
        animationSpec = tween(RING_PRESS_MS),
        label = "press",
    )
    val haptic = LocalHapticFeedback.current

    // Arc color based on speed: green < 60, amber 60-100, red > 100
    val arcColor = when (speedBand(displaySpeed)) {
        SpeedBand.GREEN -> Dash.success
        SpeedBand.AMBER -> Dash.amber
        SpeedBand.RED -> Dash.alert
    }

    Box(
        modifier = modifier
            .size(RING_BEZEL_DIAMETER)
            .semantics { this.contentDescription = speedDescription }
            .background(
                Brush.radialGradient(listOf(Dash.ringBezel1, Dash.ringBezel2)),
                CircleShape
            )
            .border(
                BorderStroke(
                    RING_BEZEL_BORDER_WIDTH,
                    Brush.linearGradient(listOf(Dash.ringBorder1, Dash.ringBorder2, Dash.ringBorder1))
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
    val trackColor = Dash.track.copy(alpha = 0.3f)
    val disc1 = Dash.ringDisc1
    val disc2 = Dash.ringDisc2
    val tickColor = Dash.ringReadout.copy(alpha = 0.5f)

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
        val sweepAngle = speedArcFraction(speedKmh) * SPEEDOMETER_SWEEP_DEGREES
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
        val tickLength = SPEEDOMETER_TICK_LENGTH.toPx()
        val tickStroke = SPEEDOMETER_TICK_STROKE_WIDTH.toPx()
        for (tickKmh in SPEEDOMETER_TICK_START_KMH..SPEEDOMETER_TICK_END_KMH step SPEEDOMETER_TICK_STEP_KMH) {
            val tickAngle = SPEEDOMETER_START_ANGLE + (tickKmh / SPEEDOMETER_MAX_KMH) * SPEEDOMETER_SWEEP_DEGREES
            val radians = Math.toRadians(tickAngle.toDouble())
            val innerX = center.x + (tickRadius - tickLength) * Math.cos(radians)
            val innerY = center.y + (tickRadius - tickLength) * Math.sin(radians)
            val outerX = center.x + tickRadius * Math.cos(radians)
            val outerY = center.y + tickRadius * Math.sin(radians)
            drawLine(
                tickColor,
                Offset(innerX.toFloat(), innerY.toFloat()),
                Offset(outerX.toFloat(), outerY.toFloat()),
                strokeWidth = tickStroke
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
            color = Dash.ringReadout,
            letterSpacing = (-1.5).sp,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.speedometer_unit),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = Dash.ringReadout.copy(alpha = 0.7f),
            letterSpacing = 1.sp,
        )
    }
}
