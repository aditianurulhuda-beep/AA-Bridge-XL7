package dev.caraalink.wireless

/**
 * Formats Android's little-endian Wi-Fi IP/gateway ints ("192.168.1.1").
 * The single implementation shared by Home's gateway memory/auto-start
 * gating, [LanLink]'s int fallback, and [LanNetworkModeDetector]'s
 * signature gateway -- all three spelled the shifts out inline before.
 */
object WifiGateway {
    private const val BYTE_MASK = 0xFF
    private const val SHIFT_SECOND = 8
    private const val SHIFT_THIRD = 16
    private const val SHIFT_FOURTH = 24

    fun format(gateway: Int): String =
        "${gateway and BYTE_MASK}." +
            "${(gateway shr SHIFT_SECOND) and BYTE_MASK}." +
            "${(gateway shr SHIFT_THIRD) and BYTE_MASK}." +
            "${(gateway shr SHIFT_FOURTH) and BYTE_MASK}"
}
