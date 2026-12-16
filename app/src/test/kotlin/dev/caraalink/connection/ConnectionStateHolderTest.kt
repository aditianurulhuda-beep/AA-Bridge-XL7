package dev.caraalink.connection

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionStateHolderTest {

    @Test
    fun newCollectorReceivesCurrentValueImmediately() = runBlocking {
        // Reset to known state
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED) }

        // First collector gets current value
        val firstValue = ConnectionStateHolder.state.first()
        assertEquals(ConnectionPhase.DISCONNECTED, firstValue.phase)

        // Update to a new phase
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ATTACHED) }

        // New collector ALSO gets current value immediately (no drop(1) gap)
        val secondValue = ConnectionStateHolder.state.first()
        assertEquals(ConnectionPhase.ATTACHED, secondValue.phase)
    }

    @Test
    fun equalSnapshotUpdateDoesNotEmit() = runBlocking {
        val dispatcher = StandardTestDispatcher()
        runBlocking {
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ATTACHED) }

            // Collect the flow - StateFlow emits synchronously to new collectors
            val emissions = mutableListOf<ConnectionSnapshot>()
            val job = launch {
                ConnectionStateHolder.state.collect { emissions.add(it) }
            }

            // Yield to let the collector receive the initial value
            yield()

            // First emission should be ATTACHED
            assertEquals(1, emissions.size)
            assertEquals(ConnectionPhase.ATTACHED, emissions[0].phase)

            // Update with an equal snapshot (same phase, same everything)
            ConnectionStateHolder.update { it.copy() }

            // Yield to process any potential emissions
            yield()

            // StateFlow conflation: equal values don't emit
            assertEquals(1, emissions.size)

            job.cancel()
        }
    }

    @Test
    fun updateComposesFromLatestValue() = runBlocking {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED, reconnectAttempts = 0) }

        // Simulate concurrent updates by chaining them
        // Each update reads the latest value via CAS loop
        ConnectionStateHolder.update { it.copy(reconnectAttempts = it.reconnectAttempts + 1) }
        ConnectionStateHolder.update { it.copy(reconnectAttempts = it.reconnectAttempts + 1) }
        ConnectionStateHolder.update { it.copy(reconnectAttempts = it.reconnectAttempts + 1) }

        val snapshot = ConnectionStateHolder.snapshot
        assertEquals(3, snapshot.reconnectAttempts)
    }

    @Test
    fun updateIsAtomicAndOrderIndependent() = runBlocking {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED, bytesRead = 0, bytesWritten = 0) }

        // Two sequential updates modifying different fields
        ConnectionStateHolder.update { it.copy(bytesRead = 100) }
        ConnectionStateHolder.update { it.copy(bytesWritten = 200) }

        val snapshot = ConnectionStateHolder.snapshot
        assertEquals(100, snapshot.bytesRead)
        assertEquals(200, snapshot.bytesWritten)
        assertEquals(ConnectionPhase.DISCONNECTED, snapshot.phase)
    }

    @Test
    fun snapshotGetterReturnsLatestValue() = runBlocking {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.SNIFFING) }

        // snapshot getter should reflect the latest update
        assertEquals(ConnectionPhase.SNIFFING, ConnectionStateHolder.snapshot.phase)

        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
        assertEquals(ConnectionPhase.STREAMING, ConnectionStateHolder.snapshot.phase)
    }

    @Test
    fun distinctChangesAreEmitted() = runBlocking {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED) }

        val emissions = mutableListOf<ConnectionSnapshot>()
        val job = launch {
            ConnectionStateHolder.state.collect { emissions.add(it) }
        }

        // Yield to let the collector receive the initial value
        yield()

        // First emission should be DISCONNECTED
        assertEquals(1, emissions.size)
        assertEquals(ConnectionPhase.DISCONNECTED, emissions[0].phase)

        // Change to ATTACHED
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ATTACHED) }
        yield()
        assertEquals(2, emissions.size)
        assertEquals(ConnectionPhase.ATTACHED, emissions[1].phase)

        // Change to STREAMING
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
        yield()
        assertEquals(3, emissions.size)
        assertEquals(ConnectionPhase.STREAMING, emissions[2].phase)

        job.cancel()
    }
}