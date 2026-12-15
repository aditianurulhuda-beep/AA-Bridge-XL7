package dev.caraalink.wireless

/**
 * Remembers the address a LAN session actually streamed from, scoped to the
 * network it was seen on, so a reconnect can try that address first instead
 * of running a full scan.
 *
 * Scoping matters: an address learned on the home router means nothing on the
 * office one, and reusing it would burn the whole connect timeout on a dead
 * IP. Plain Kotlin on purpose -- the scoping rule is the part worth testing.
 */
class CarAddressCache {

    data class Entry(val host: String, val port: Int, val networkSignature: String)

    private var entry: Entry? = null

    /** Records the address a session actually streamed from. */
    @Synchronized
    fun remember(host: String, port: Int, networkSignature: String) {
        entry = Entry(host, port, networkSignature)
    }

    /** The cached address, only when it belongs to [networkSignature]. */
    @Synchronized
    fun recall(networkSignature: String): Entry? =
        entry?.takeIf { it.networkSignature == networkSignature }

    @Synchronized
    fun clear() {
        entry = null
    }
}
