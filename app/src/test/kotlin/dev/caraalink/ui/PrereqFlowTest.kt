package dev.caraalink.ui

import dev.caraalink.connection.WirelessPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrereqFlowTest {

    @Test
    fun firstMissingPrereqFollowsServerNetworkBluetoothOrder() {
        assertNull(firstMissingPrereq(serverRunning = true, modeReady = true, bluetoothEnabled = true))
        assertEquals(
            PrereqStep.SERVER,
            firstMissingPrereq(serverRunning = false, modeReady = false, bluetoothEnabled = false),
        )
        assertEquals(
            PrereqStep.NETWORK,
            firstMissingPrereq(serverRunning = true, modeReady = false, bluetoothEnabled = false),
        )
        assertEquals(
            PrereqStep.BLUETOOTH,
            firstMissingPrereq(serverRunning = true, modeReady = true, bluetoothEnabled = false),
        )
    }

    @Test
    fun startingTheFlowOpensTheFirstMissingStep() {
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.SERVER),
            prereqFlowDecision(
                awaitedStep = null,
                serverRunning = false,
                modeReady = false,
                bluetoothEnabled = false,
            ),
        )
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.BLUETOOTH),
            prereqFlowDecision(
                awaitedStep = null,
                serverRunning = true,
                modeReady = true,
                bluetoothEnabled = false,
            ),
        )
    }

    /**
     * Regression: the user taps the ring with the AA server off, starts the
     * server in Gearhead, and presses Back. The fresh check on return must
     * see the running server and finish on Home — never reopen Gearhead.
     */
    @Test
    fun returningFromAaSettingsWithServerStartedFinishesOnHome() {
        assertEquals(
            PrereqFlowDecision.Finish,
            prereqFlowDecision(
                awaitedStep = PrereqStep.SERVER,
                serverRunning = true,
                modeReady = true,
                bluetoothEnabled = true,
            ),
        )
    }

    @Test
    fun returningFromAaSettingsWithServerStartedAdvancesToNextMissingStep() {
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.NETWORK),
            prereqFlowDecision(
                awaitedStep = PrereqStep.SERVER,
                serverRunning = true,
                modeReady = false,
                bluetoothEnabled = false,
            ),
        )
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.BLUETOOTH),
            prereqFlowDecision(
                awaitedStep = PrereqStep.SERVER,
                serverRunning = true,
                modeReady = true,
                bluetoothEnabled = false,
            ),
        )
    }

    @Test
    fun backingOutOfAaSettingsWithoutStartingTheServerCancelsInsteadOfLooping() {
        assertEquals(
            PrereqFlowDecision.Cancel,
            prereqFlowDecision(
                awaitedStep = PrereqStep.SERVER,
                serverRunning = false,
                modeReady = false,
                bluetoothEnabled = false,
            ),
        )
    }

    @Test
    fun backingOutOfBluetoothSettingsWithoutEnablingItCancelsInsteadOfLooping() {
        assertEquals(
            PrereqFlowDecision.Cancel,
            prereqFlowDecision(
                awaitedStep = PrereqStep.BLUETOOTH,
                serverRunning = true,
                modeReady = true,
                bluetoothEnabled = false,
            ),
        )
    }

    @Test
    fun serverGoingDownWhileAwaitingAnotherStepReopensServerStep() {
        // Network step still unsatisfied and the server died meanwhile:
        // fall back to the (now first missing) server step.
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.SERVER),
            prereqFlowDecision(
                awaitedStep = PrereqStep.NETWORK,
                serverRunning = false,
                modeReady = false,
                bluetoothEnabled = true,
            ),
        )
        // Network satisfied on return, but the server is gone.
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.SERVER),
            prereqFlowDecision(
                awaitedStep = PrereqStep.NETWORK,
                serverRunning = false,
                modeReady = true,
                bluetoothEnabled = true,
            ),
        )
    }

    @Test
    fun returningFromBluetoothSettingsWithItEnabledFinishes() {
        assertEquals(
            PrereqFlowDecision.Finish,
            prereqFlowDecision(
                awaitedStep = PrereqStep.BLUETOOTH,
                serverRunning = true,
                modeReady = true,
                bluetoothEnabled = true,
            ),
        )
    }

    @Test
    fun returningFromHotspotSettingsAdvancesOrFinishesWithHint() {
        // Network now ready, Bluetooth still off: continue to Bluetooth.
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.BLUETOOTH),
            prereqFlowDecision(
                awaitedStep = PrereqStep.NETWORK,
                serverRunning = true,
                modeReady = true,
                bluetoothEnabled = false,
            ),
        )
        // Detection still says no network: unreliable, so fall through
        // instead of trapping the user in hotspot settings.
        assertEquals(
            PrereqFlowDecision.Open(PrereqStep.BLUETOOTH),
            prereqFlowDecision(
                awaitedStep = PrereqStep.NETWORK,
                serverRunning = true,
                modeReady = false,
                bluetoothEnabled = false,
            ),
        )
        assertEquals(
            PrereqFlowDecision.FinishWithHotspotHint,
            prereqFlowDecision(
                awaitedStep = PrereqStep.NETWORK,
                serverRunning = true,
                modeReady = false,
                bluetoothEnabled = true,
            ),
        )
    }

    @Test
    fun connectCommandHonorsFreshAgesOnly() {
        assertEquals(true, shouldHonorConnectCommand(0L))
        assertEquals(true, shouldHonorConnectCommand(CONNECT_COMMAND_TTL_MS))
        assertEquals(false, shouldHonorConnectCommand(CONNECT_COMMAND_TTL_MS + 1))
        assertEquals(false, shouldHonorConnectCommand(-1L))
    }

    @Test
    fun connectCommandHonorsExplicitTtlArgument() {
        assertTrue(shouldHonorConnectCommand(ageMs = 5, ttlMs = 10))
        assertTrue(shouldHonorConnectCommand(ageMs = 0, ttlMs = 0))
        assertFalse(shouldHonorConnectCommand(ageMs = 11, ttlMs = 10))
        assertFalse(shouldHonorConnectCommand(ageMs = 1, ttlMs = 0))
    }

    @Test
    fun connectBusyPhasesAreExactlyTheInProgressWirelessPhases() {
        assertEquals(
            setOf(WirelessPhase.SEARCHING, WirelessPhase.CONNECTING, WirelessPhase.RECONNECTING),
            CONNECT_BUSY_PHASES,
        )
        // Idle/terminal phases must not swallow a fresh CONNECT command.
        for (phase in listOf(
            WirelessPhase.IDLE,
            WirelessPhase.NOT_FOUND,
            WirelessPhase.FAILED,
            WirelessPhase.WIFI_OFF,
        )) {
            assertFalse("$phase should not be busy", phase in CONNECT_BUSY_PHASES)
        }
    }
}
