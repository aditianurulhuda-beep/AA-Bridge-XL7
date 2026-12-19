package dev.caraalink.connection

/**
 * Resolves the car name shown in the connected UI and notifications.
 *
 * Some head units report a placeholder brand in CLIENT_INFO; it must never win
 * over the user's configured display name.
 */
object CarDisplayNames {
    const val DEFAULT_NAME = "Suzuki XL7"

    private val HEAD_UNIT_PLACEHOLDERS = setOf("test-car-brand")

    /** Returns a usable head-unit name, or null when it is blank or a known placeholder. */
    fun sanitizeHeadUnitName(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.takeIf { it.isNotEmpty() && it.lowercase() !in HEAD_UNIT_PLACEHOLDERS }
    }

    /** Configured name first; otherwise a usable head-unit name; otherwise the default. */
    fun resolve(configuredName: String?, headUnitName: String?): String =
        configuredName?.trim()?.takeIf { it.isNotEmpty() }
            ?: sanitizeHeadUnitName(headUnitName)
            ?: DEFAULT_NAME
}
