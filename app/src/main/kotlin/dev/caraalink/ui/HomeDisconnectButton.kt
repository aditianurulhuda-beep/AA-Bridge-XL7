package dev.caraalink.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.aditixl7.R
import dev.caraalink.ui.theme.Dash

/** Small green circle in the top bar that disconnects when tapped. */
@Composable
internal fun DisconnectRing(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) PRESSED_SCALE else REST_SCALE,
        animationSpec = tween(PRESS_DURATION_MS),
        label = "press",
    )
    val haptic = LocalHapticFeedback.current
    OutlinedIconButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        interactionSource = interaction,
        modifier = Modifier.padding(8.dp).testTag(UiTags.HOME_DISCONNECT),
    ) {
        Box(
            modifier = Modifier
                .size(RING_SIZE)
                .clip(CircleShape)
                .background(Dash.success)
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_power),
                contentDescription = stringResource(R.string.ring_connected),
                tint = Color.White,
                modifier = Modifier.size(ICON_SIZE),
            )
        }
    }
}

private const val PRESSED_SCALE = 0.96f
private const val REST_SCALE = 1f
private const val PRESS_DURATION_MS = 90
private val RING_SIZE = 32.dp
private val ICON_SIZE = 20.dp
