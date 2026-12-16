package dev.caraalink.wireless

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import dev.caraalink.diagnostics.closeQuietly

/** CarbitLink's ECP_PXC_MDNS_RESPOND on port 10930: tells the car to connect back to the phone. */
object CarHello {
    const val PORT = 10930
    const val REQUEST = 0x70000010
    const val ANSWER = 0x70000011
    const val CARBITLINK_PACKAGE = "net.easyconn.carman.wws"
    // Canonical app package name reported to the head unit. Kept stable across
    // debug/release even though the debug build has an applicationIdSuffix
    // (".debug") so the two variants can coexist on one device.
    const val APP_PACKAGE = "com.aditianurulhuda.aaxl7"

    private const val HEADER_BYTES = 16
    private const val SEND_ATTEMPTS = 10
    private const val CONNECT_TIMEOUT_MS = 3000
    private const val RETRY_DELAY_MS = 1000L
    private const val READ_TIMEOUT_MS = 5000
    private const val REPLY_BUFFER_BYTES = 4096

    fun packet(packageName: String): ByteArray {
        // Package names are [A-Za-z0-9._] only, so no JSON escaping is needed.
        val body = """{"phoneType":"Android","packageName":"$packageName"}""".toByteArray()
        val total = HEADER_BYTES + body.size
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(REQUEST).putInt(total).putInt(REQUEST xor total).putInt(0).put(body).array()
    }

    /** The command of a reply, or null when fewer than the 16 header bytes arrived. */
    fun answerCommand(reply: ByteArray, length: Int): Int? =
        if (length < HEADER_BYTES) null
        else ByteBuffer.wrap(reply, 0, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).getInt(0)

    /**
     * True when the car answered with [ANSWER]. Retries only a failed connect, 10 times 1 s apart,
     * so a silent car fails fast.
     */
    fun send(
        host: String,
        local: InetAddress?,
        packageName: String,
        port: Int = PORT,
        onFailure: (IOException) -> Unit = {},
    ): Boolean {
        val packet = packet(packageName)
        var lastError: IOException? = null
        repeat(SEND_ATTEMPTS) {
            val s = Socket()
            try {
                if (local != null) s.bind(InetSocketAddress(local, 0))
                s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            } catch (e: IOException) {
                lastError = e
                s.closeQuietly()
                Thread.sleep(RETRY_DELAY_MS)
                return@repeat
            }
            return s.use {
                runCatching {
                    it.soTimeout = READ_TIMEOUT_MS
                    it.getOutputStream().write(packet)
                    val reply = ByteArray(REPLY_BUFFER_BYTES)
                    answerCommand(reply, it.getInputStream().read(reply)) == ANSWER
                }.getOrDefault(false)
            }
        }
        lastError?.let(onFailure)
        return false
    }
}
