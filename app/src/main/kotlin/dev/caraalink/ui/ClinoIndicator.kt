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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import dev.caraalink.ui.UiTags
import kotlin.math.cos
import kotlin.math.sin

private const val MAX_TILT_DEGREES = 45f
private const val PITCH_SCALE_FACTOR = 0.018f

@Suppress("MagicNumber", "LongMethod", "MaxLineLength")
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
        val rollForHorizon = if (kotlin.math.abs(safeTiltLr) < 10f) 0f else safeTiltLr

        val skyColor = Color(0xFF3891E0)
        val groundColor = Color(0xFF8C5F36)
        val white = Color.White
        val yellow = Color(0xFFFFD54F)
        val black = Color.Black
        val bezel = Color(0xFF2A2A2A)

        // Bezel ring
        drawCircle(color = bezel, style = Stroke(width = w * 0.06f))

        val pitchOffset = (safeTiltFb / MAX_TILT_DEGREES) * (h * 0.25f)

        // Sky / ground + pitch ladder, rotated by roll
        rotate(degrees = -rollForHorizon, pivot = Offset(cx, cy)) {
            val horizonY = (cy + pitchOffset).coerceIn(0f, h)
            // Sky
            drawRect(color = skyColor, topLeft = Offset(0f, 0f), size = Size(w, horizonY))
            // Ground
            drawRect(color = groundColor, topLeft = Offset(0f, horizonY), size = Size(w, h - horizonY))
            // Horizon line
            drawLine(color = white, start = Offset(0f, horizonY), end = Offset(w, horizonY), strokeWidth = 2f)

            for (deg in listOf(5, 10, 15, 20)) {
                val len = if (deg % 10 == 0) w * 0.18f else w * 0.09f
                val yUp = horizonY - deg * scale
                val yDown = horizonY + deg * scale
                drawLine(color = white, start = Offset(cx - len, yUp), end = Offset(cx + len, yUp), strokeWidth = 2f, cap = StrokeCap.Round)
                drawLine(color = white, start = Offset(cx - len, yDown), end = Offset(cx + len, yDown), strokeWidth = 2f, cap = StrokeCap.Round)
                // No text labels to keep drawing light.
            }
        }

        // Aircraft symbol (fixed, thin and elongated, yellow)
        val wingHalf = w * 0.42f
        drawLine(color = yellow, start = Offset(cx - wingHalf, cy), end = Offset(cx + wingHalf, cy), strokeWidth = 2f, cap = StrokeCap.Round)
        drawLine(color = yellow, start = Offset(cx, cy - w * 0.07f), end = Offset(cx, cy), strokeWidth = 2f, cap = StrokeCap.Round)
        drawCircle(color = yellow, radius = w * 0.02f, center = Offset(cx, cy))
        drawCircle(color = black, radius = w * 0.02f, center = Offset(cx, cy), style = Stroke(width = 1.5f))

        // Slip-skid indicator
        val pillW = w * 0.35f
        val pillH = w * 0.06f
        val pillLeft = cx - pillW / 2f
        val pillTop = h * 0.82f
        drawRoundRect(color = black, topLeft = Offset(pillLeft, pillTop), size = Size(pillW, pillH), cornerRadius = CornerRadius(pillH / 2f, pillH / 2f))
        drawRoundRect(color = white, topLeft = Offset(pillLeft, pillTop), size = Size(pillW, pillH), cornerRadius = CornerRadius(pillH / 2f, pillH / 2f), style = Stroke(width = 2f))
        val ballX = cx + (safeTiltLr / MAX_TILT_DEGREES) * (pillW * 0.25f)
        drawCircle(color = white, radius = pillH * 0.35f, center = Offset(ballX, pillTop + pillH / 2f))
        }
    }
}
