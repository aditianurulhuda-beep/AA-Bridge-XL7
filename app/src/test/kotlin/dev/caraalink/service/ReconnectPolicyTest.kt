package dev.caraalink.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReconnectPolicyTest {

    @Test
    fun wirelessCapsAtThreeAttemptsWithLinearBackoff() {
        val policy = ReconnectPolicy(ReconnectKind.WIRELESS)
        assertEquals(1, policy.nextAttempt())
        assertEquals(5_000L, policy.delayFor(1))
        assertEquals(2, policy.nextAttempt())
        assertEquals(10_000L, policy.delayFor(2))
        assertEquals(3, policy.nextAttempt())
        assertEquals(15_000L, policy.delayFor(3))
        assertNull("wireless must give up after 3 attempts", policy.nextAttempt())
        assertEquals(3, policy.attempts)
    }

    @Test
    fun cableNonQdCapsAtFourAttemptsWithExponentialBackoff() {
        val policy = ReconnectPolicy(ReconnectKind.CABLE)
        val expected = longArrayOf(2_000, 4_000, 8_000, 16_000)
        expected.forEachIndexed { index, delay ->
            val attempt = policy.nextAttempt()!!
            assertEquals("attempt number", index + 1, attempt)
            assertEquals(delay, policy.delayFor(attempt))
        }
        assertNull("cable must give up after 4 attempts", policy.nextAttempt())
        assertEquals(4, policy.attempts)
    }

    @Test
    fun cableQdIsUnlimitedWithMeasuredDelays() {
        val policy = ReconnectPolicy(ReconnectKind.CABLE_QD)
        val expected = longArrayOf(6_000, 6_000, 10_000, 30_000, 60_000, 60_000)
        expected.forEach { delay ->
            val attempt = policy.nextAttempt()!!
            assertEquals(delay, policy.delayFor(attempt))
        }
        // Past the measured table QDLink stays at the last delay instead of stopping.
        assertEquals(7, policy.nextAttempt())
        assertEquals(60_000L, policy.delayFor(7))
        assertNull(policy.maxAttempts())
    }

    @Test
    fun resetClearsTheBudget() {
        val policy = ReconnectPolicy(ReconnectKind.WIRELESS)
        repeat(3) { policy.nextAttempt() }
        assertNull(policy.nextAttempt())
        policy.reset()
        assertEquals(0, policy.attempts)
        assertEquals(1, policy.nextAttempt())
    }

    @Test
    fun delayForTreatsNonPositiveAttemptAsFirst() {
        val policy = ReconnectPolicy(ReconnectKind.WIRELESS)
        assertEquals(5_000L, policy.delayFor(0))
        assertEquals(5_000L, policy.delayFor(-3))
    }
}