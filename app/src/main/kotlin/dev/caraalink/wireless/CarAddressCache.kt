package dev.caraalink.wireless

/**
 * The address the car was last reached at on a LAN, so a reconnect can go
 * straight back to it and a DHCP move can be told apart from a plain drop.
 *
 * Deliberately plain Kotlin (no Android types): the reconnect decisions it
 * feeds are the part worth unit-testing. The entry is scoped to the network
 * it was seen on -- an address from the home router means nothing on the
 * office one, and reusing it would burn the connect timeout on a dead IP.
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

    /** True when the car now answers at a different address than the cached one. */
    @Synchronized
    fun hasMoved(host: String, networkSignature: String): Boolean {
        val cached = entry?.takeIf { it.networkSignature == networkSignature } ?: return false
        return !cached.host.equals(host, ignoreCase = true)
    }

    @Synchronized
    fun clear() {
        entry = null
    }
}
