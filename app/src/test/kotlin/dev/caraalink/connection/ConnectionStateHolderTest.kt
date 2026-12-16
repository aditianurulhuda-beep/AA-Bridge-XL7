package dev.caraalink.connection

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ConnectionStateHolderTest {

    @Before
    fun reset() {
        ConnectionStateHolder.update { ConnectionSnapshot() }
    }

    @Test
    fun newCollectorReceivesCurrentValueImmediately() = runTest {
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
    fun equalSnapshotUpdateDoesNotEmit() = runTest {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ATTACHED) }

        // Collect the flow - StateFlow emits synchronously to new collectors
        val emissions = mutableListOf<ConnectionSnapshot>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            ConnectionStateHolder.state.collect { emissions.add(it) }
        }

        // First emission should be ATTACHED
        assertEquals(1, emissions.size)
        assertEquals(ConnectionPhase.ATTACHED, emissions[0].phase)

        // Update with an equal snapshot (same phase, same everything)
        ConnectionStateHolder.update { it.copy() }

        // StateFlow conflation: equal values don't emit
        assertEquals(1, emissions.size)

        job.cancel()
    }

    @Test
    fun updateComposesFromLatestValue() = runTest {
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
    fun updateCasRetriesUnderContention() = runBlocking {
        // Two transforms that interleave on real threads: both read, both compute, both write.
        // MutableStateFlow.update uses CAS; the losing writer retries on collision.
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED, reconnectAttempts = 0) }

        val job1 = launch(Dispatchers.Default) {
            repeat(1000) { ConnectionStateHolder.update { it.copy(reconnectAttempts = it.reconnectAttempts + 1) } }
        }
        val job2 = launch(Dispatchers.Default) {
            repeat(1000) { ConnectionStateHolder.update { it.copy(reconnectAttempts = it.reconnectAttempts + 1) } }
        }
        job1.join()
        job2.join()

        // 2000 increments composed atomically via CAS retries
        assertEquals(2000, ConnectionStateHolder.snapshot.reconnectAttempts)
    }

    @Test
    fun updateIsAtomicAndOrderIndependent() = runTest {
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
    fun snapshotGetterReturnsLatestValue() = runTest {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.SNIFFING) }

        // snapshot getter should reflect the latest update
        assertEquals(ConnectionPhase.SNIFFING, ConnectionStateHolder.snapshot.phase)

        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
        assertEquals(ConnectionPhase.STREAMING, ConnectionStateHolder.snapshot.phase)
    }

    @Test
    fun distinctChangesAreEmitted() = runTest {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED) }

        val emissions = mutableListOf<ConnectionSnapshot>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            ConnectionStateHolder.state.collect { emissions.add(it) }
        }

        // First emission should be DISCONNECTED
        assertEquals(1, emissions.size)
        assertEquals(ConnectionPhase.DISCONNECTED, emissions[0].phase)

        // Change to ATTACHED
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ATTACHED) }
        assertEquals(2, emissions.size)
        assertEquals(ConnectionPhase.ATTACHED, emissions[1].phase)

        // Change to STREAMING
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
        assertEquals(3, emissions.size)
        assertEquals(ConnectionPhase.STREAMING, emissions[2].phase)

        job.cancel()
    }

    @Test
    fun lateCollectorSeesOnlyLatestValue() = runTest {
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED) }

        // Fast updates before collector starts
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ATTACHED) }
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.SNIFFING) }
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }

        // Late collector starts after all updates
        val emissions = mutableListOf<ConnectionSnapshot>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            ConnectionStateHolder.state.collect { emissions.add(it) }
        }

        // StateFlow conflation: collector sees only the latest value (STREAMING)
        assertEquals(1, emissions.size)
        assertEquals(ConnectionPhase.STREAMING, emissions[0].phase)

        job.cancel()
    }
}
