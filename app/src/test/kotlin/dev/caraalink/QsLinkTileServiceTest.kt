package dev.caraalink

import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QsLinkTileServiceTest {

    @Test
    fun runningLinkStopsEverythingFirst() {
        assertEquals(
            QsTileAction.STOP_ALL,
            qsTileAction(running = true, standbyEnabled = true, prereqsReady = true),
        )
        assertEquals(
            QsTileAction.STOP_ALL,
            qsTileAction(running = true, standbyEnabled = false, prereqsReady = false),
        )
    }

    @Test
    fun standbyLeavesStandbyBeforeEnteringItAgain() {
        assertEquals(
            QsTileAction.STANDBY_OFF,
            qsTileAction(running = false, standbyEnabled = true, prereqsReady = true),
        )
    }

    @Test
    fun readyPrereqsEnterStandby() {
        assertEquals(
            QsTileAction.STANDBY_ON,
            qsTileAction(running = false, standbyEnabled = false, prereqsReady = true),
        )
    }

    @Test
    fun missingPrereqsOpenTheApp() {
        assertEquals(
            QsTileAction.OPEN_APP,
            qsTileAction(running = false, standbyEnabled = false, prereqsReady = false),
        )
    }

    @Test
    fun tileVisualFollowsSnapshotAndStandby() {
        assertEquals(
            QsTileVisual.CONNECTED,
            qsTileVisual(ConnectionPhase.STREAMING, CarLink.WIRELESS, standbyEnabled = false),
        )
        assertEquals(
            QsTileVisual.CONNECTED,
            qsTileVisual(ConnectionPhase.STREAMING, CarLink.CABLE, standbyEnabled = true),
        )
        assertEquals(
            QsTileVisual.SEARCHING,
            qsTileVisual(ConnectionPhase.DISCONNECTED, CarLink.WIRELESS, standbyEnabled = false),
        )
        assertEquals(
            QsTileVisual.SEARCHING,
            qsTileVisual(ConnectionPhase.ATTACHED, CarLink.CABLE, standbyEnabled = false),
        )
        assertEquals(
            QsTileVisual.STANDBY,
            qsTileVisual(ConnectionPhase.DISCONNECTED, CarLink.NONE, standbyEnabled = true),
        )
        assertEquals(
            QsTileVisual.INACTIVE,
            qsTileVisual(ConnectionPhase.DISCONNECTED, CarLink.NONE, standbyEnabled = false),
        )
        assertEquals(
            QsTileVisual.INACTIVE,
            qsTileVisual(ConnectionPhase.STREAMING, CarLink.NONE, standbyEnabled = false),
        )
    }

    @Test
    fun tileIsActiveWhileRunningOrOnStandby() {
        assertTrue(qsTileIsActive(running = true, standbyEnabled = false))
        assertTrue(qsTileIsActive(running = false, standbyEnabled = true))
        assertTrue(qsTileIsActive(running = true, standbyEnabled = true))
        assertFalse(qsTileIsActive(running = false, standbyEnabled = false))
    }
}
