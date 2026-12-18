package dev.caraalink.ui

/**
 * Speedometer scales, thresholds and the debug mock speed curve.
 *
 * Kept free of Android/Compose types so the mapping from a speed reading to
 * what the ring draws can be unit-tested on the JVM; [SpeedProvider] and
 * `SpeedometerRing` only feed values in and paint the results.
 */

/**
 * Upper bound of the arc scale, km/h. Speeds above this still show their real
 * number in the readout; only the arc saturates.
 */
internal const val SPEEDOMETER_MAX_KMH = 180f

/**
 * Arc geometry: starts at 7 o'clock (120°) and sweeps clockwise through
 * 9, 12 and 3 o'clock to 5 o'clock (60°), leaving the bottom open.
 * 120° + 300° = 420° = 60°.
 */
internal const val SPEEDOMETER_SWEEP_DEGREES = 300f
internal const val SPEEDOMETER_START_ANGLE = 120f

/** Arc colours change at these boundaries: green below 60, amber 60–100, red above. */
internal const val SPEEDOMETER_GREEN_THRESHOLD_KMH = 60f
internal const val SPEEDOMETER_AMBER_THRESHOLD_KMH = 100f

/** Debug mock cycle: 0 → 120 → 0 km/h over [MOCK_CYCLE_DURATION_MS]. */
internal const val MOCK_MAX_SPEED_KMH = 120f
internal const val MOCK_CYCLE_DURATION_MS = 20_000L

/** Colour band of the arc for a speed reading. */
internal enum class SpeedBand { GREEN, AMBER, RED }

/** Band for [speedKmh]; negative readings are treated as stopped. */
internal fun speedBand(speedKmh: Float): SpeedBand = when {
    speedKmh < SPEEDOMETER_GREEN_THRESHOLD_KMH -> SpeedBand.GREEN
    speedKmh < SPEEDOMETER_AMBER_THRESHOLD_KMH -> SpeedBand.AMBER
    else -> SpeedBand.RED
}

/**
 * Fraction (0..1) of the arc to fill for [speedKmh], clamped at both ends so a
 * stationary or out-of-range reading cannot draw outside the track.
 */
internal fun speedArcFraction(speedKmh: Float): Float =
    (speedKmh / SPEEDOMETER_MAX_KMH).coerceIn(0f, 1f)

/**
 * Mock speed [elapsedMs] into the cycle: triangle wave 0 → [MOCK_MAX_SPEED_KMH]
 * → 0 over [MOCK_CYCLE_DURATION_MS], repeating.
 */
internal fun mockSpeedAt(elapsedMs: Long): Float {
    val cyclePos = (elapsedMs % MOCK_CYCLE_DURATION_MS).toFloat() / MOCK_CYCLE_DURATION_MS
    val triangle = 1f - kotlin.math.abs(cyclePos * 2f - 1f)
    return (triangle * MOCK_MAX_SPEED_KMH).coerceIn(0f, MOCK_MAX_SPEED_KMH)
}
