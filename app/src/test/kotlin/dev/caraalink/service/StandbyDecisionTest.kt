package dev.caraalink.service

import org.junit.Assert.assertEquals
import org.junit.Test

class StandbyDecisionTest {

    private fun decide(
        linkNone: Boolean = true,
        wirelessIdle: Boolean = true,
        cooldownElapsed: Boolean = true,
        serverRunning: Boolean = true,
        bluetoothEnabled: Boolean = true,
        lanReady: Boolean = true,
        gatewayMatches: Boolean = true,
        withinAttemptBudget: Boolean = true,
    ): StandbyDecision = standbyDecision(
        StandbyInputs(
            linkNone = linkNone,
            wirelessIdle = wirelessIdle,
            cooldownElapsed = cooldownElapsed,
            serverRunning = serverRunning,
            bluetoothEnabled = bluetoothEnabled,
            lanReady = lanReady,
            gatewayMatches = gatewayMatches,
            withinAttemptBudget = withinAttemptBudget,
        ),
    )

    @Test
    fun allGatesPassTriggers() {
        assertEquals(StandbyDecision.TRIGGER, decide())
    }

    @Test
    fun deadServerOnReadyNetworkIsReported() {
        assertEquals(StandbyDecision.SERVER_DEAD, decide(serverRunning = false))
    }

    @Test
    fun busyLinkOrNoLanWaits() {
        assertEquals(StandbyDecision.WAIT, decide(linkNone = false))
        assertEquals(StandbyDecision.WAIT, decide(wirelessIdle = false))
        assertEquals(StandbyDecision.WAIT, decide(lanReady = false))
    }

    @Test
    fun cooldownBluetoothAndGatewayGateTheTrigger() {
        assertEquals(StandbyDecision.WAIT, decide(cooldownElapsed = false))
        assertEquals(StandbyDecision.WAIT, decide(bluetoothEnabled = false))
        assertEquals(StandbyDecision.WAIT, decide(gatewayMatches = false))
    }

    @Test
    fun exhaustedAttemptBudgetWaits() {
        assertEquals(StandbyDecision.WAIT, decide(withinAttemptBudget = false))
    }

    @Test
    fun deadServerReminderIsGatedOnGatewayAndBluetooth() {
        assertEquals(StandbyDecision.WAIT, decide(serverRunning = false, gatewayMatches = false))
        assertEquals(StandbyDecision.WAIT, decide(serverRunning = false, bluetoothEnabled = false))
        assertEquals(StandbyDecision.WAIT, decide(serverRunning = false, lanReady = false))
    }

    @Test
    fun deadServerReminderIsGatedOnAttemptBudget() {
        assertEquals(
            StandbyDecision.WAIT,
            decide(serverRunning = false, withinAttemptBudget = false),
        )
    }

    @Test
    fun deadServerIsReportedEvenDuringCooldown() {
        // The reminder is throttled by its own persisted timestamp, so the
        // connect cooldown must not swallow it.
        assertEquals(
            StandbyDecision.SERVER_DEAD,
            decide(serverRunning = false, cooldownElapsed = false),
        )
    }
}
