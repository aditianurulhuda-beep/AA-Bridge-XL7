package dev.caraalink.ui

import androidx.compose.runtime.Composable
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * How the UI reads the outside world: the head-unit server and the link state.
 *
 * Compose screens read this instead of calling the singletons directly, so a
 * Robolectric flow test can supply a fake without opening port 5277 or waiting
 * for a real connection. Production always resolves to [RealLinkEnvironment].
 */
interface LinkEnvironment {
    suspend fun serverRunning(dispatcher: CoroutineDispatcher = Dispatchers.IO): Boolean
    fun snapshot(): ConnectionSnapshot
    val connectionState: StateFlow<ConnectionSnapshot>
}

object RealLinkEnvironment : LinkEnvironment {
    // Kept off the main thread because isRunning() binds a probe socket.
    override suspend fun serverRunning(dispatcher: CoroutineDispatcher): Boolean = withContext(dispatcher) {
        AndroidAutoServer.isRunning()
    }

    override fun snapshot(): ConnectionSnapshot = ConnectionStateHolder.snapshot

    override val connectionState: StateFlow<ConnectionSnapshot> = ConnectionStateHolder.state
}

/**
 * Test-only seam: a flow test sets this before launching `MainActivity`.
 * Null in production, so the UI keeps using the real singletons.
 */
object LinkEnvironmentTestOverride {
    @Volatile
    var current: LinkEnvironment? = null
}

/**
 * The environment for this composition. A plain function rather than a
 * CompositionLocal: a static local caches its default for the whole JVM, which
 * would pin the first test's fake into every later flow test.
 */
@Composable
fun linkEnvironment(): LinkEnvironment =
    LinkEnvironmentTestOverride.current ?: RealLinkEnvironment
