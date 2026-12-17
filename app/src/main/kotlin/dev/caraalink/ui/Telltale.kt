package dev.caraalink.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.ui.theme.Dash

private const val TELLTALE_PULSE_SCALE = 1.12f
private const val TELLTALE_PULSE_HALF_MS = 900
private const val TELLTALE_GLOW_ALPHA = 0.3f

/** One indicator light, like a car's instrument cluster: teal when fine,
 *  amber when it needs the driver, dim when off. */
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
