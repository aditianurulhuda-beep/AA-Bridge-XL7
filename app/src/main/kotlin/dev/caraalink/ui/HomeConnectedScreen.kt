package dev.caraalink.ui

import android.content.res.Configuration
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aditixl7.R
import dev.caraalink.connection.CarDisplayNames
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.sensor.CompassSensor
import dev.caraalink.sensor.GyroSensor
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.flow.StateFlow

/**
 * Halaman home saat connected: 4 indikator lingkaran (tilt LR, tilt FB, kompas, speedometer)
 * + nama mobil di bawah speedometer. Portrait = atas ke bawah, landscape = kiri ke kanan.
 */
@Composable
fun HomeConnectedScreen(
    connection: ConnectionSnapshot,
    speedKmhFlow: StateFlow<Float>,
) {
    val context = LocalContext.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val gyroSensor = remember(context) { GyroSensor(context) }
    val compassSensor = remember(context) { CompassSensor(context) }
    StartSensors(gyroSensor, compassSensor)

    val carName = CarDisplayNames.resolve(AppSettings.carDisplayName(context), connection.carName)
    val circleSize: Dp = if (isLandscape) LANDSCAPE_CIRCLE_SIZE else PORTRAIT_CIRCLE_SIZE

    val tiltLr by gyroSensor.tiltLr.collectAsStateWithLifecycle(0f)
    val tiltFb by gyroSensor.tiltFb.collectAsStateWithLifecycle(0f)
    val heading by compassSensor.heading.collectAsStateWithLifecycle(0f)

    val indicators = ConnectedIndicators(tiltLr, tiltFb, heading, speedKmhFlow, carName, circleSize)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag(UiTags.HOME_CONNECTED_SCREEN)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isLandscape) {
            LandscapeIndicators(indicators)
        } else {
            PortraitIndicators(indicators)
        }
        // Zeroing tombol clinometer, ditempatkan di bawah tombol disconnect (kanan atas).
        OutlinedIconButton(
            onClick = { gyroSensor.zero() },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .testTag(UiTags.HOME_CLINO_ZERO),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_zero_wheel),
                contentDescription = stringResource(R.string.clino_zero),
                tint = Dash.teal,
            )
        }

        Text(
            text = indicators.carName,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(8.dp)
                .testTag(UiTags.HOME_CONNECTED_CAR_NAME),
            style = MaterialTheme.typography.titleMedium,
            color = Dash.text,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StartSensors(gyroSensor: GyroSensor, compassSensor: CompassSensor) {
    LaunchedEffect(Unit) {
        gyroSensor.start()
        compassSensor.start()
    }
    DisposableEffect(Unit) {
        onDispose {
            gyroSensor.stop()
            compassSensor.stop()
        }
    }
}

private data class ConnectedIndicators(
    val tiltLr: Float,
    val tiltFb: Float,
    val heading: Float,
    val speedKmhFlow: StateFlow<Float>,
    val carName: String,
    val circleSize: Dp,
)

@Composable
private fun LandscapeIndicators(
    i: ConnectedIndicators,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ClinoIndicator(
            tiltLr = i.tiltLr,
            tiltFb = i.tiltFb,
            size = i.circleSize,
        )
        CompassIndicator(i.heading, size = i.circleSize)
        ConnectedSpeedometerColumn(i.speedKmhFlow, i.circleSize)
    }
}

@Composable
private fun PortraitIndicators(
    i: ConnectedIndicators,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ClinoIndicator(
            tiltLr = i.tiltLr,
            tiltFb = i.tiltFb,
            size = i.circleSize,
        )
        Spacer(Modifier.height(INDICATOR_GAP))
        CompassIndicator(i.heading, size = i.circleSize)
        Spacer(Modifier.height(INDICATOR_GAP))
        ConnectedSpeedometerColumn(i.speedKmhFlow, i.circleSize)
    }
}

/** Speedometer saja agar tinggi indikator sejajar. */
@Composable
private fun ConnectedSpeedometerColumn(
    speedKmhFlow: StateFlow<Float>,
    circleSize: Dp,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        SpeedometerRingDots(speedKmhFlow = speedKmhFlow, modifier = Modifier.size(circleSize))
    }
}

private val PORTRAIT_CIRCLE_SIZE = 200.dp
private val LANDSCAPE_CIRCLE_SIZE = 200.dp
private val INDICATOR_GAP = 24.dp
