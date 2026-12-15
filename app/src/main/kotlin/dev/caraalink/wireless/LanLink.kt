package dev.caraalink.wireless

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.logSwallowedFailure
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import dev.caraalink.diagnostics.closeQuietly

/**
 * Finds a CarbitLink head unit that is on the SAME Wi-Fi network as the phone
 * (home router, phone hotspot, MiFi, ...). Unlike [WirelessLink] this uses no
 * Wi-Fi Direct: many head units expose a Wi-Fi Direct menu that is read-only,
 * but still answer on the CarbitLink "hello" port when they share a network.
 *
 * Discovery is best-effort and ordered:
 *  1. mDNS `_EasyConn._tcp.` (the service name CarbitLink uses on its Wi-Fi transport),
 *  2. a short parallel probe of port 10930 on the phone's own /24 subnet.
 * The first candidate is handed to the caller, which sends the actual hello
 * and waits for the car to connect back to the three mirror ports.
 */
@SuppressLint("MissingPermission")
class LanLink(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private val listener: Listener,
    /** Network whose cached car address may be compared against a new one. */
    private val networkSignature: String = "",
    private val cache: CarAddressCache? = null,
) {
    interface Listener {
        /** [port] is the port the car advertised over mDNS, or the hello port for a subnet probe. */
        fun onCarReachable(host: String, local: InetAddress?, port: Int)
        fun onWifiOff()
        /**
         * The car now answers at [host] although the cached address for this
         * network was different: a DHCP move, not a fresh search. The owner
         * reconnects straight to it instead of waiting for the user to tap.
         */
        fun onCarMoved(host: String, local: InetAddress?, port: Int) = Unit
    }

    private val main = Handler(Looper.getMainLooper())
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val found = AtomicBoolean(false)
    private var nsdListener: NsdManager.DiscoveryListener? = null
    private var scanThread: Thread? = null
    private var closed = false

    /** Starts mDNS plus a small subnet probe; reports at most one car. */
    fun scan() {
        val local = localAddress()
        if (local == null) {
            logger.log("LAN: phone has no Wi-Fi address")
            listener.onWifiOff()
            return
        }
        val gw = gateway(local)
        logger.log("LAN: phone=$local, gateway=$gw${if (isHotspot()) " (phone is hotspot)" else ""}")
        startMdns(local)
        // Give mDNS a short head start so a candidate advertised over
        // _EasyConn._tcp. wins before the (noisier) subnet probe floods the
        // network. Probe still runs as a fallback for head units that don't
        // advertise mDNS.
        scanThread = Thread({
            try { Thread.sleep(MDNS_HEAD_START_MS) } catch (_: InterruptedException) { return@Thread }
            probeSubnet(local, gw)
        }, "LanLink-probe").also { it.isDaemon = true; it.start() }
    }

    fun close() {
        if (closed) return
        closed = true
        stopMdns()
        scanThread?.interrupt()
        scanThread = null
    }

    private fun report(host: String, local: InetAddress, port: Int) {
        if (!found.compareAndSet(false, true) || closed) return
        // A cached address that differs means the car moved (DHCP renewal),
        // not that we found a new one -- the owner can reconnect silently.
        val moved = cache?.hasMoved(host, networkSignature) == true
        logger.log(
            if (moved) "LAN: car moved to $host:$port" else "LAN: candidate car at $host:$port",
        )
        stopMdns()
        main.post {
            if (closed) return@post
            if (moved) listener.onCarMoved(host, local, port) else listener.onCarReachable(host, local, port)
        }
    }

    /** CarbitLink's own wireless transport advertises this service type. */
    private fun startMdns(local: Inet4Address) {
        val manager = nsd ?: return
        var reported = false
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = logger.log("LAN mDNS: looking for $type")
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) = logger.log("LAN mDNS: start failed $code")
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onServiceLost(s: NsdServiceInfo) = Unit
            override fun onServiceFound(s: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                manager.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(s: NsdServiceInfo, code: Int) =
                        logger.log("LAN mDNS: resolve failed $code")
                    override fun onServiceResolved(s: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val host = s.host?.hostAddress ?: return
                        logger.log("LAN mDNS: '${s.serviceName}' at $host:${s.port}")
                        if (!reported) {
                            reported = true
                            report(host, local, s.port)
                        }
                    }
                })
            }
        }
        runCatching { manager.discoverServices("_EasyConn._tcp.", NsdManager.PROTOCOL_DNS_SD, l) }
            .onFailure { logger.log("LAN mDNS: discover failed ${it.message}") }
        nsdListener = l
    }

    private fun stopMdns() {
        nsdListener?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) }.logSwallowedFailure(context, "lan-link") }
        nsdListener = null
    }

    /**
     * A head unit that isn't advertising mDNS can still be found by the open
     * hello port. 254 addresses with a short timeout, in parallel, so a normal
     * home/mifi network finishes in a couple of seconds.
     */
    private fun probeSubnet(local: Inet4Address, gateway: Inet4Address?) {
        val hosts = subnetHosts(local, gateway)
        val pool = Executors.newFixedThreadPool(8)
        val done = CountDownLatch(hosts.size)
        logger.log("LAN: probing ${hosts.size} addresses on port ${CarHello.PORT}")
        hosts.forEach { host ->
            pool.execute {
                try {
                    if (!found.get() && portOpen(host, CarHello.PORT)) report(host, local, CarHello.PORT)
                } finally {
                    done.countDown()
                }
            }
        }
        runCatching { done.await(20, TimeUnit.SECONDS) }.logSwallowedFailure(context, "lan-link")
        pool.shutdownNow()
    }

    private fun portOpen(host: String, port: Int): Boolean {
        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(host, port), 400)
            true
        } catch (_: Exception) {
            false
        } finally {
            socket.closeQuietly()
        }
    }

    /**
     * Phone's IPv4 address on the Wi-Fi interface. The wlan/ap interface is
     * preferred over the active network: when the phone itself is the hotspot
     * the active network is cellular, but the car is on the wlan/ap address.
     */
    @Suppress("DEPRECATION")
    private fun localAddress(): Inet4Address? {
        val fromWlan = firstUsableIpv4(networkInterfaceSnapshot(), listOf("wlan", "ap"))
        val fromLink = if (fromWlan != null) {
            null
        } else {
            runCatching {
                val cm = context.getSystemService(ConnectivityManager::class.java)
                val props: LinkProperties? = cm?.activeNetwork?.let { cm.getLinkProperties(it) }
                props?.linkAddresses?.mapNotNull { it.address as? Inet4Address }
                    ?.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            }.getOrNull()
        }
        return fromWlan ?: fromLink ?: runCatching {
            val ip = context.getSystemService(WifiManager::class.java)?.connectionInfo?.ipAddress
            ip?.let { fromInt(it) }
        }.getOrNull()
    }

    /** True when the phone hosts the network, per the shared [LanNetworkModeDetector]. */
    private fun isHotspot(): Boolean =
        LanNetworkModeDetector.detect(context) == LanNetworkMode.HOTSPOT

    /** Router / MiFi address, used as the subnet base. In hotspot mode the phone IS the gateway. */
    @Suppress("DEPRECATION")
    private fun gateway(local: Inet4Address): Inet4Address? {
        val hotspot = isHotspot()
        val fromLink = if (hotspot) {
            null
        } else {
            runCatching {
                val cm = context.getSystemService(ConnectivityManager::class.java)
                val props: LinkProperties? = cm?.activeNetwork?.let { cm.getLinkProperties(it) }
                props?.routes?.mapNotNull { it.gateway as? Inet4Address }?.firstOrNull()
            }.getOrNull()
        }
        return when {
            hotspot -> local
            fromLink != null -> fromLink
            else -> runCatching {
                val gw = context.getSystemService(WifiManager::class.java)?.dhcpInfo?.gateway
                gw?.let { fromInt(it) }
            }.getOrNull()
        }
    }

    companion object {
        private const val MDNS_HEAD_START_MS = 1500L

        /** All /24 hosts except the phone itself and the gateway. */
        internal fun subnetHosts(local: Inet4Address, gateway: Inet4Address?): List<String> {
            val base = (gateway ?: local).address.copyOf()
            val prefix = base.copyOfRange(0, 3)
            val skip = setOf(local.hostAddress, gateway?.hostAddress)
            return (1..254).mapNotNull { last ->
                InetAddress.getByAddress(byteArrayOf(prefix[0], prefix[1], prefix[2], last.toByte())).hostAddress
            }.filter { it !in skip }
        }

        /** Android's Wi-Fi IP/gateway ints are little-endian (see [WifiGateway.format]). */
        private fun fromInt(value: Int): Inet4Address? {
            if (value == 0) return null
            val bytes = WifiGateway.format(value).split('.').map { it.toInt().toByte() }.toByteArray()
            return InetAddress.getByAddress(bytes) as? Inet4Address
        }
    }
}
