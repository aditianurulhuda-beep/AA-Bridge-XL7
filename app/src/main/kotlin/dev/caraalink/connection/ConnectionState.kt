package dev.caraalink.connection

import dev.caraalink.wireless.NearbyDevice
import dev.caraalink.wireless.RememberedCar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Lifecycle state of the USB link to the head unit. Shared between the
 * foreground service, the connection-diagnostics screen, and the USB
 * sniffer — all three read/update this instead of keeping their own copy.
 */
enum class ConnectionPhase {
    DISCONNECTED,
    ATTACHED,
    SNIFFING,
    STREAMING,
    RECONNECTING,
    ERROR,
}

enum class CarLink { NONE, CABLE, WIRELESS }

/** Wireless progress for Home; IDLE once connected or when nothing is happening. */
enum class WirelessPhase { IDLE, SEARCHING, CONNECTING, NOT_FOUND, FAILED, RECONNECTING, WIFI_OFF }

data class ConnectionSnapshot(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val accessoryManufacturer: String? = null,
    val accessoryModel: String? = null,
    val bytesRead: Long = 0,
    val bytesWritten: Long = 0,
    val lastError: String? = null,
    val reconnectAttempts: Int = 0,
    val carName: String? = null,
    val link: CarLink = CarLink.NONE,
    val wireless: WirelessPhase = WirelessPhase.IDLE,
    /** A device with the remembered car's name but another address, offered as a one-tap choice. */
    val suggestion: NearbyDevice? = null,
    /** The car the wireless search is for; kept after NOT_FOUND or FAILED so Try again retries it. */
    val target: RememberedCar? = null,
)

/**
 * Process-wide holder for [ConnectionSnapshot]. No persistence, no
 * cross-process IPC — just a shared in-memory spot so the service and the UI
 * agree on current state without wiring a bound-service interface for what's
 * still an early scaffold.
 */
object ConnectionStateHolder {
    private val mutableState = MutableStateFlow(ConnectionSnapshot())

    /** Hot state stream: collectors immediately receive the current snapshot, then every change. */
    val state: StateFlow<ConnectionSnapshot> = mutableState

    /** Latest snapshot for one-shot reads; prefer collecting [state] for ongoing observation. */
    val snapshot: ConnectionSnapshot
        get() = mutableState.value

    /**
     * Atomically updates the snapshot by applying [transform] to the current value.
     *
     * The transform MUST be a pure function: no side effects (logging, I/O, counting,
     * mutation of external state), no blocking, and must return a new
     * [ConnectionSnapshot] derived only from its input. Internally
     * [MutableStateFlow.update] uses a CAS loop, so the lambda may be invoked
     * multiple times under contention — side effects would be duplicated.
     */
    fun update(transform: (ConnectionSnapshot) -> ConnectionSnapshot) {
        mutableState.update { transform(it) }
    }
}
