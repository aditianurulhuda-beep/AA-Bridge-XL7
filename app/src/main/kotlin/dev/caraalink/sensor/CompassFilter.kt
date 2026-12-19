package dev.caraalink.sensor

import kotlin.math.abs

/**
 * Stabilises compass headings: circular low-pass smoothing plus a deadband so
 * small noisy changes do not move the needle. All differences use the shortest
 * arc so wrap-around at 0/360 works.
 */
internal class CompassFilter(
    private val smoothingFactor: Float = DEFAULT_SMOOTHING_FACTOR,
    private val deadbandDegrees: Float = DEFAULT_DEADBAND_DEGREES,
) {
    private var smoothedHeading: Float? = null
    private var displayedHeading: Float? = null

    fun update(rawHeadingDegrees: Float): Float {
        if (rawHeadingDegrees.isFinite()) {
            val normalized = normalize(rawHeadingDegrees)
            val previousSmoothed = smoothedHeading
            if (previousSmoothed == null) {
                smoothedHeading = normalized
                displayedHeading = normalized
            } else {
                val delta = shortestDelta(from = previousSmoothed, to = normalized)
                val newSmoothed = normalize(previousSmoothed + delta * smoothingFactor)
                smoothedHeading = newSmoothed

                val previousDisplayed = displayedHeading ?: newSmoothed
                val displayDelta = shortestDelta(from = previousDisplayed, to = newSmoothed)
                if (abs(displayDelta) >= deadbandDegrees) {
                    displayedHeading = newSmoothed
                }
            }
        }
        return displayedHeading ?: 0f
    }

    fun reset() {
        smoothedHeading = null
        displayedHeading = null
    }

    companion object {
        const val DEFAULT_SMOOTHING_FACTOR = 0.15f
        const val DEFAULT_DEADBAND_DEGREES = 10f

        private const val FULL_CIRCLE_DEGREES = 360f
        private const val HALF_CIRCLE_DEGREES = 180f

        fun normalize(degrees: Float): Float {
            val wrapped = degrees % FULL_CIRCLE_DEGREES
            return if (wrapped < 0f) wrapped + FULL_CIRCLE_DEGREES else wrapped
        }

        /** Signed shortest turn from [from] to [to], in (-180, 180]. */
        fun shortestDelta(from: Float, to: Float): Float {
            val delta = normalize(to - from)
            return if (delta > HALF_CIRCLE_DEGREES) delta - FULL_CIRCLE_DEGREES else delta
        }
    }
}
