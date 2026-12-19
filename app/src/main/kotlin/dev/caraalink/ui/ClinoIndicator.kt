package dev.caraalink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import dev.caraalink.ui.UiTags
import kotlin.math.cos
import kotlin.math.sin

private const val MAX_TILT_DEGREES = 45f
private const val PITCH_SCALE_FACTOR = 0.018f

// Warna indikator clino
private const val SKY_COLOR = 0xFF3891E0
private const val GROUND_COLOR = 0xFF8C5F36
private const val AIRCRAFT_YELLOW = 0xFFFFD54F
private const val BEZEL_COLOR = 0xFF2A2A2A

// Ambang batas deadband roll (derajat)
private const val ROLL_DEADBAND_DEGREES = 10f

// Rasio geometri (nilai dipertahankan agar tidak ada regresi tampilan)
private const val BEZEL_STROKE_RATIO = 0.06f

// Derajat garis tangga pitch
private const val LADDER_DEG_5 = 5
private const val LADDER_DEG_10 = 10
private const val LADDER_DEG_15 = 15
private const val LADDER_DEG_20 = 20
private const val PITCH_OFFSET_RATIO = 0.25f
private const val LADDER_LONG_LEN_RATIO = 0.18f
private const val LADDER_SHORT_LEN_RATIO = 0.09f
private const val LINE_STROKE_WIDTH = 2f
private const val AIRCRAFT_WING_HALF_RATIO = 0.42f
private const val AIRCRAFT_VERTICAL_LEN_RATIO = 0.07f
private const val AIRCRAFT_CENTER_RADIUS_RATIO = 0.02f
private const val AIRCRAFT_CENTER_STROKE_WIDTH = 1.5f
private const val SLIP_SKID_WIDTH_RATIO = 0.35f
private const val SLIP_SKID_HEIGHT_RATIO = 0.06f
private const val SLIP_SKID_TOP_RATIO = 0.82f
private const val SLIP_SKID_BALL_RADIUS_RATIO = 0.35f
private const val SLIP_SKID_BALL_TRAVEL_RATIO = 0.25f

@Composable
fun ClinoIndicator(
    tiltLr: Float = 0f,
    tiltFb: Float = 0f,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .testTag(UiTags.HOME_CLINO),
    ) {
        Canvas(
            modifier = Modifier
                .size(size)
                .clip(CircleShape),
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val scale = w * PITCH_SCALE_FACTOR
            val safeTiltLr = if (tiltLr.isFinite()) tiltLr.coerceIn(-MAX_TILT_DEGREES, MAX_TILT_DEGREES) else 0f
            val safeTiltFb = if (tiltFb.isFinite()) tiltFb.coerceIn(-MAX_TILT_DEGREES, MAX_TILT_DEGREES) else 0f
            // Deadband kecil agar residual roll saat pitch tidak memiringkan horizon.
            val rollForHorizon = if (kotlin.math.abs(safeTiltLr) < ROLL_DEADBAND_DEGREES) 0f else safeTiltLr

            val skyColor = Color(SKY_COLOR)
            val groundColor = Color(GROUND_COLOR)
            val white = Color.White
            val yellow = Color(AIRCRAFT_YELLOW)
            val black = Color.Black
            val bezel = Color(BEZEL_COLOR)

            // Bezel ring
            drawCircle(color = bezel, style = Stroke(width = w * BEZEL_STROKE_RATIO))

            val pitchOffset = (safeTiltFb / MAX_TILT_DEGREES) * (h * PITCH_OFFSET_RATIO)

            // Sky / ground + pitch ladder, rotated by roll
            rotate(degrees = -rollForHorizon, pivot = Offset(cx, cy)) {
                val horizonY = (cy + pitchOffset).coerceIn(0f, h)
                // Sky
                drawRect(color = skyColor, topLeft = Offset(0f, 0f), size = Size(w, horizonY))
                // Ground
                drawRect(color = groundColor, topLeft = Offset(0f, horizonY), size = Size(w, h - horizonY))
                // Horizon line
                drawLine(
                    color = white,
                    start = Offset(0f, horizonY),
                    end = Offset(w, horizonY),
                    strokeWidth = LINE_STROKE_WIDTH,
                    cap = StrokeCap.Round,
                )

                for (deg in listOf(LADDER_DEG_5, LADDER_DEG_10, LADDER_DEG_15, LADDER_DEG_20)) {
                    val len = if (deg % LADDER_DEG_10 == 0) w * LADDER_LONG_LEN_RATIO else w * LADDER_SHORT_LEN_RATIO
                    val yUp = horizonY - deg * scale
                    val yDown = horizonY + deg * scale
                    drawLine(
                        color = white,
                        start = Offset(cx - len, yUp),
                        end = Offset(cx + len, yUp),
                        strokeWidth = LINE_STROKE_WIDTH,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = white,
                        start = Offset(cx - len, yDown),
                        end = Offset(cx + len, yDown),
                        strokeWidth = LINE_STROKE_WIDTH,
                        cap = StrokeCap.Round,
                    )
                    // No text labels to keep drawing light.
                }
            }

            // Aircraft symbol (fixed, thin and elongated, yellow)
            val wingHalf = w * AIRCRAFT_WING_HALF_RATIO
            drawLine(
                color = yellow,
                start = Offset(cx - wingHalf, cy),
                end = Offset(cx + wingHalf, cy),
                strokeWidth = LINE_STROKE_WIDTH,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = yellow,
                start = Offset(cx, cy - w * AIRCRAFT_VERTICAL_LEN_RATIO),
                end = Offset(cx, cy),
                strokeWidth = LINE_STROKE_WIDTH,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = yellow,
                radius = w * AIRCRAFT_CENTER_RADIUS_RATIO,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = black,
                radius = w * AIRCRAFT_CENTER_RADIUS_RATIO,
                center = Offset(cx, cy),
                style = Stroke(width = AIRCRAFT_CENTER_STROKE_WIDTH),
            )

            // Slip-skid indicator
            val pillW = w * SLIP_SKID_WIDTH_RATIO
            val pillH = w * SLIP_SKID_HEIGHT_RATIO
            val pillLeft = cx - pillW / 2f
            val pillTop = h * SLIP_SKID_TOP_RATIO
            drawRoundRect(
                color = black,
                topLeft = Offset(pillLeft, pillTop),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
            )
            drawRoundRect(
                color = white,
                topLeft = Offset(pillLeft, pillTop),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
                style = Stroke(width = LINE_STROKE_WIDTH),
            )
            val ballX = cx + (safeTiltLr / MAX_TILT_DEGREES) * (pillW * SLIP_SKID_BALL_TRAVEL_RATIO)
            drawCircle(
                color = white,
                radius = pillH * SLIP_SKID_BALL_RADIUS_RATIO,
                center = Offset(ballX, pillTop + pillH / 2f),
            )
        }
    }
}
