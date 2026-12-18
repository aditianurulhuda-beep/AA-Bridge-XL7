package dev.caraalink.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.ui.theme.Dash
import kotlin.math.cos
import kotlin.math.sin

/** 8 mata angin; derajat dihitung dari indeks (45° per penjuru). */
private val COMPASS_POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    .mapIndexed { index, name -> CompassPoint(name, index * POINT_STEP_DEGREES) }

private data class CompassPoint(val label: String, val degrees: Float)

/** Kompas: bezel lingkaran, lingkaran (tick + label) berputar sesuai heading, logo app statis di tengah. */
@Composable
fun CompassIndicator(
    headingDegrees: Float,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
    label: String = "",
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (label.isNotEmpty()) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = Dash.text,
                textAlign = TextAlign.Center,
            )
        }

        Box(
            modifier = Modifier
                .size(size)
                .background(Brush.radialGradient(listOf(COMPASS_BLUE_LIGHT, COMPASS_BLUE_DARK)), CircleShape)
                .border(
                    BorderStroke(
                        2.dp,
                        Brush.linearGradient(listOf(COMPASS_BLUE_BORDER, COMPASS_BLUE_DARK)),
                    ),
                    CircleShape,
                )
                .clip(CircleShape)
                .testTag(UiTags.HOME_COMPASS),
            contentAlignment = Alignment.Center,
        ) {
            CompassLabels(size = size, headingDegrees = headingDegrees)
            Image(
                painter = painterResource(R.drawable.ic_qs_logo),
                contentDescription = null,
                modifier = Modifier.size((size.value * LOGO_SIZE_RATIO).dp),
            )
            Text(
                text = "${headingDegrees.toInt()}°",
                modifier = Modifier.align(Alignment.Center).offset(y = (size.value * LOGO_SIZE_RATIO / 2).dp + 8.dp),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
        }

        if (label.isNotEmpty()) {
            Text(
                text = stringResource(R.string.compass_unit),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Label 8 mata angin berputar mengikuti lingkaran. */
@Composable
private fun CompassLabels(size: Dp, headingDegrees: Float) {
    val radius = size / 2
    val labelRadius = radius * LABEL_RADIUS_RATIO
    for (point in COMPASS_POINTS) {
        val radians = Math.toRadians((point.degrees - NORTH_OFFSET_DEGREES - headingDegrees).toDouble())
        val x = labelRadius * cos(radians).toFloat() + LABEL_SHIFT_X
        val y = labelRadius * sin(radians).toFloat() + LABEL_SHIFT_Y
        Text(
            text = point.label,
            modifier = Modifier
                .width(LABEL_BOX_WIDTH)
                .height(LABEL_BOX_HEIGHT)
                .offset(x = x - LABEL_BOX_WIDTH / 2, y = y - LABEL_BOX_HEIGHT / 2),
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

private const val POINT_STEP_DEGREES = 45f
private const val NORTH_OFFSET_DEGREES = 90f
private const val LABEL_RADIUS_RATIO = 0.82f
private val LABEL_BOX_WIDTH = 24.dp
private val LABEL_BOX_HEIGHT = 14.dp
private val LABEL_SHIFT_X = 12.dp
private val LABEL_SHIFT_Y = 4.dp

private const val LOGO_SIZE_RATIO = 0.38f

@Suppress("MagicNumber")
private val COMPASS_BLUE_LIGHT = Color(0xFF42A5F5)
@Suppress("MagicNumber")
private val COMPASS_BLUE_DARK = Color(0xFF1565C0)
@Suppress("MagicNumber")
private val COMPASS_BLUE_BORDER = Color(0xFF90CAF9)
