package dev.caraalink.link

import android.os.Process
import dev.caraalink.diagnostics.DiagnosticLogger
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** What [CarSession] needs from a link to the car, USB or WiFi. */
interface CarTransport {
    fun stop(reason: String = "stopped")
}

/**
 * The car connects to plain TCP ports on the phone, with the same framing as
 * the ADB streams. By default only Wi-Fi Direct is accepted; [allowLan] also
 * allows the ordinary Wi-Fi interface for head units that share a network with
 * the phone instead of using Wi-Fi Direct.
 *
 * Callbacks run under one lock so the channels see the single-threaded order AdbTransport gives them.
 */
class SocketTransport(
    private val logger: DiagnosticLogger,
    private val handlerFor: (service: String) -> AdbTransport.StreamHandler?,
    private val onClosed: (reason: String) -> Unit,
    private val allowLan: Boolean = false,
) : CarTransport {

    private val running = AtomicBoolean(false)
    private val servers = CopyOnWriteArrayList<ServerSocket>()
    private val streams = CopyOnWriteArrayList<SocketStream>()
    private val nextId = AtomicInteger(1)
    private val dispatch = Any()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        for (port in PORTS) {
            val server = bindWithRetry(port) ?: continue
            servers += server
            thread(name = "SocketTransport-accept-$port", isDaemon = true) { acceptLoop(server, port) }
        }
        listening = servers.isNotEmpty()
        logger.log("listening on ${servers.joinToString { it.localPort.toString() }}")
    }

    /** A just-closed ServerSocket can briefly refuse a rebind on some ROMs (seen as EADDRINUSE on MIUI). */
    private fun bindWithRetry(port: Int): ServerSocket? {
        repeat(12) { attempt ->
            val server = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
            } catch (e: IOException) {
                // MIUI can hold a just-closed port for a few seconds; give it
                // up to ~5 s before giving up on this port.
                if (attempt == 11) logger.log("listen on $port failed: ${e.message}")
                try { Thread.sleep(400) } catch (_: InterruptedException) { return null }
                return@repeat
            }
            return server
        }
        return null
    }

    override fun stop(reason: String) {
        if (!running.compareAndSet(true, false)) return
        listening = false
        logger.log("stopping: $reason")
        servers.forEach { runCatching { it.close() } }
        streams.forEach { it.close() }
        onClosed(reason)
    }

    private fun acceptLoop(server: ServerSocket, port: Int) {
        while (running.get()) {
            val socket = try { server.accept() } catch (e: IOException) { break }
            val iface = runCatching { java.net.NetworkInterface.getByInetAddress(socket.localAddress)?.name }
                .onFailure { logger.log("SocketTransport: interface lookup failed: $it") }
                .getOrNull()
            if (!accepts(iface)) {
                logger.log("refused tcp:$port from ${socket.remoteSocketAddress} on $iface")
                runCatching { socket.close() }
                continue
            }
            socket.tcpNoDelay = true
            val handler = handlerFor("tcp:$port")
            logger.log("car connected to tcp:$port from ${socket.remoteSocketAddress}")
            // Remember who connected so a LAN session that succeeded purely
            // by connect-back can still re-open the hello after a drop.
            lastCarAddress = (socket.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress
            accepted++
            startStream(socket, handler, port)
        }
    }

    /**
     * Fallback when a phone hotspot blocks the car from connecting back to us:
     * open the three mirror streams towards the car ourselves. Same framing and
     * handlers — only the TCP direction flips.
     */
    fun connectOut(host: String): Boolean {
        if (!running.get()) return false
        var connected = 0
        for (port in PORTS) {
            val socket = try {
                Socket().apply {
                    connect(InetSocketAddress(host, port), 3000)
                    tcpNoDelay = true
                }
            } catch (e: IOException) {
                logger.log("outbound tcp:$port failed: ${e.message}")
                continue
            }
            val handler = handlerFor("tcp:$port")
            if (handler == null) {
                runCatching { socket.close() }
                continue
            }
            logger.log("outbound connected to tcp:$port -> $host")
            accepted++ // let the hello loop treat this as a successful link
            startStream(socket, handler, port)
            connected++
        }
        return connected > 0
    }

    /** Shared by inbound acceptLoop and outbound connectOut. */
    private fun startStream(socket: Socket, handler: AdbTransport.StreamHandler?, port: Int) {
        if (handler == null) {
            runCatching { socket.close() }
            return
        }
        val stream = SocketStream(nextId.getAndIncrement(), socket)
        streams += stream
        thread(name = "SocketTransport-read-$port", isDaemon = true) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            readLoop(stream, handler, port)
        }
    }

    private fun readLoop(stream: SocketStream, handler: AdbTransport.StreamHandler, port: Int) {
        synchronized(dispatch) { handler.onOpen(stream) }
        val buf = ByteArray(64 * 1024)
        var reads = 0
        var reason = "car closed tcp:$port"
        try {
            val input = stream.socket.getInputStream()
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (reads++ < 2) logger.logBytes("RX tcp:$port", buf, n)
                synchronized(dispatch) { handler.onData(stream, buf.copyOf(n)) }
            }
        } catch (e: IOException) {
            reason = "read failed on tcp:$port: ${e.message}"
        }
        logger.log(reason)
        stream.close()
        streams -= stream
        synchronized(dispatch) { handler.onClose(stream) }
        if (port == PXC_PORT) stop(reason)
    }

    inner class SocketStream(override val localId: Int, val socket: Socket) : MirrorStream {
        private val queue = LinkedBlockingQueue<Queued>()
        @Volatile override var closed = false
            private set

        private val writer = thread(name = "SocketTransport-write-$localId", isDaemon = true) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            try {
                val out = socket.getOutputStream()
                while (!closed) {
                    out.write(queue.take().bytes)
                }
            } catch (_: InterruptedException) {
            } catch (e: IOException) {
                logger.log("write failed on stream $localId: ${e.message}")
                close()
            }
        }

        override fun write(data: ByteArray) {
            if (closed) return
            queue.offer(Queued(data))
        }

        override fun backlogAgeMs() = queue.peek()?.ageMs() ?: 0L

        override fun clearBacklog() = queue.clear()

        fun close() {
            if (closed) return
            closed = true
            writer.interrupt()
            runCatching { socket.close() }
        }
    }

    /** LAN mode deliberately widens the allowlist to the phone's Wi-Fi/AP interfaces. */
    private fun accepts(name: String?): Boolean =
        acceptsInterface(name) || (allowLan && name?.let {
            it.startsWith("wlan") || it.startsWith("ap") || it.startsWith("eth")
        } == true)

    companion object {
        /** The car only reaches us over Wi-Fi Direct; anyone on the phone's other networks is refused. */
        internal fun acceptsInterface(name: String?): Boolean = name?.startsWith("p2p") == true

        const val PXC_PORT = 10922
        val PORTS = listOf(PXC_PORT, 10921, 10920)

        @Volatile
        var listening = false
            private set

        /** Connections the car opened; the hello fallback waits on it. */
        @Volatile
        var accepted = 0

        /** Address of the last car that connected in, even if no discovery saw it. */
        @Volatile
        var lastCarAddress: String? = null
    }
}
