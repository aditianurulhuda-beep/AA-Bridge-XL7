package dev.caraalink.ui

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import kotlinx.coroutines.CancellationException
import dev.caraalink.diagnostics.logSwallowedFailure

/**
 * Guided prerequisite-flow state. Starting only arms it: the RESUMED
 * effect in [rememberPrereqFlow] is the single place that opens a
 * prereq's settings, so a tap can never open one twice (tap handler +
 * effect) or leave the flow awaiting a step nobody opened.
 */
internal class PrereqFlowState {
    var inProgress by mutableStateOf(false)
    var awaitedStep by mutableStateOf<PrereqStep?>(null)
    var connectAfterPrereqs by mutableStateOf(false)
    var attempt by mutableIntStateOf(0)

    /**
     * Arms the flow. Ring taps count toward tap-to-connected; deep-link
     * arrivals do not (their tap happened outside the app, by definition
     * of the metric).
     */
    fun start(recordTap: Boolean, context: Context) {
        if (recordTap) ConnectionMetrics.recordConnectTap(context)
        inProgress = true
        awaitedStep = null
        attempt++
    }

    /** One RESUMED evaluation of the flow, from fresh prereq reads. */
    suspend fun evaluateOnce(
        context: Context,
        env: LinkEnvironment,
        onConnect: () -> Unit,
        onFinishWithHotspotHint: () -> Unit,
    ) {
        if (!inProgress) return
        val fresh = readFreshPrereqs(context, env)
        val decision = prereqFlowDecision(
            awaitedStep = awaitedStep,
            serverRunning = fresh.serverRunning,
            modeReady = fresh.modeReady,
            bluetoothEnabled = fresh.bluetoothEnabled,
        )
        applyDecision(decision, context, env, onConnect, onFinishWithHotspotHint)
    }

    private data class FreshPrereqs(
        val serverRunning: Boolean,
        val modeReady: Boolean,
        val bluetoothEnabled: Boolean,
    )

    // Catching Throwable here is deliberate (as in the original inline
    // read): a failed fresh probe must degrade to "not ready", never crash.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun readFreshPrereqs(context: Context, env: LinkEnvironment): FreshPrereqs {
        // Re-check every prereq fresh instead of trusting the polled
        // `serverRunning`/`modeReady` states: those freeze while a
        // settings screen is in front, and the 2 s IO poll races this
        // block on return. Reading the stale `false` here reopened the
        // AA settings the user had just started the server in and come
        // back from, so Back could never land on Home. The decision
        // also ends the flow when the awaited step is still missing,
        // instead of reopening the same screen on every resume.
        val freshServerRunning = try {
            env.serverRunning()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w("HomeScreen", "server check failed", e)
            false
        }
        val freshModeReady = runCatching {
            LanNetworkModeDetector.detect(context) != LanNetworkMode.NONE
        }.logSwallowedFailure(context, "home").getOrDefault(false)
        val freshBluetooth = runCatching {
            AppSettings.isBluetoothEnabled(context)
        }.logSwallowedFailure(context, "home").getOrDefault(false)
        return FreshPrereqs(freshServerRunning, freshModeReady, freshBluetooth)
    }

    private fun applyDecision(
        decision: PrereqFlowDecision,
        context: Context,
        env: LinkEnvironment,
        onConnect: () -> Unit,
        onFinishWithHotspotHint: () -> Unit,
    ) {
        when (decision) {
            is PrereqFlowDecision.Open -> {
                val opened = runCatching { openPrereqSettings(decision.step, context) }
                    .logSwallowedFailure(context, "home")
                    .getOrDefault(false)
                if (opened) {
                    awaitedStep = decision.step
                } else {
                    inProgress = false
                    awaitedStep = null
                    connectAfterPrereqs = false
                }
            }
            PrereqFlowDecision.Finish -> {
                inProgress = false
                awaitedStep = null
                if (connectAfterPrereqs) {
                    connectAfterPrereqs = false
                    // Re-read the live snapshot: a search auto-started
                    // meanwhile must not be torn down by a second start.
                    val live = env.snapshot()
                    // A mock session counts as busy for the same reason.
                    val busy = MockLinkSessionHolder.state != null ||
                        live.wireless == WirelessPhase.SEARCHING ||
                        live.wireless == WirelessPhase.CONNECTING ||
                        live.wireless == WirelessPhase.RECONNECTING ||
                        live.phase.isCarConnected()
                    if (!busy) onConnect()
                }
            }
            PrereqFlowDecision.Cancel -> {
                inProgress = false
                awaitedStep = null
                connectAfterPrereqs = false
            }
            PrereqFlowDecision.FinishWithHotspotHint -> {
                inProgress = false
                awaitedStep = null
                connectAfterPrereqs = false
                onFinishWithHotspotHint()
            }
        }
    }


}

/** Runs [PrereqFlowState.evaluateOnce] on every RESUMED entry while the flow is armed. */
@Composable
internal fun rememberPrereqFlow(
    startConnect: () -> Unit,
    onFinishWithHotspotHint: () -> Unit,
): PrereqFlowState {
    val context = LocalContext.current
    val env = linkEnvironment()
    val flow = remember { PrereqFlowState() }
    val currentStartConnect by rememberUpdatedState(startConnect)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, flow.inProgress, flow.attempt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            flow.evaluateOnce(context, env, { currentStartConnect() }, onFinishWithHotspotHint)
        }
    }
    return flow
}
