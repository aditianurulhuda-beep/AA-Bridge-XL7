package dev.caraalink.ui

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.WifiGateway


@Composable
internal fun HomeScreenSideEffects(args: HomeScreenSideEffectsArgs) {
    val context = args.context
    val env = args.env
    val displayState = args.displayState
    val hotspotEnabled = args.hotspotEnabled
    val hotspotHint = args.hotspotHint
    val setHotspotHint = args.setHotspotHint
    val allPrereqsReady = args.allPrereqsReady
    val currentStartConnect = args.currentStartConnect
    val onPermissionsRevoked = args.onPermissionsRevoked
    val connectRequested = args.connectRequested
    val connectRequestedAtMs = args.connectRequestedAtMs
    val prereqFlow = args.prereqFlow
    val onConnectConsumed = args.onConnectConsumed

    rememberAutoStartOnNetwork(
        enabled = AppSettings.autoStartOnHeadUnit(context),
        ready = allPrereqsReady,
        displayState = displayState,
    ) { currentStartConnect() }
    rememberAutoStartOnHotspotTurnedOn(
        enabled = AppSettings.autoStartOnHeadUnit(context),
        displayState = displayState,
    ) { currentStartConnect() }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!permissionsGranted(context)) {
                onPermissionsRevoked()
            }
        }
    }

    LaunchedEffect(displayState, hotspotEnabled, hotspotHint) {
        if (hotspotHint && (displayState == HomeState.CONNECTED || hotspotEnabled)) {
            setHotspotHint(false)
        }
    }

    // Deep-link CONNECT (QS tile fallback / retry notification): validate
    // prerequisites fresh, connect at once when ready, otherwise arm the
    // guided flow to connect when it finishes. Never starts blindly.
    HomeDeepLinkHandler(
        connectRequested = connectRequested,
        connectRequestedAtMs = connectRequestedAtMs,
        args = HomeDeepLinkArgs(
            env = env,
            context = context,
            currentStartConnect = currentStartConnect,
            prereqFlow = prereqFlow,
            onConnectConsumed = onConnectConsumed,
        ),
    )

    LaunchedEffect(displayState) {
        if (displayState == HomeState.CONNECTED && MockLinkSessionHolder.state == null) {
            val wm = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val g = wm?.dhcpInfo?.gateway ?: 0
            if (g != 0) {
                AppSettings.setLastConnectedGateway(context, WifiGateway.format(g))
            }
        }
    }
}
