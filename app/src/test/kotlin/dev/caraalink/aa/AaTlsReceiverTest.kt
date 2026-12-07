package dev.caraalink.aa

import android.content.Context
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

/**
 * Pure-JVM tests for [AaTlsReceiver]'s helper functions. No Android needed --
 * a mocked Context is enough to construct the receiver.
 */
class AaTlsReceiverTest {

    private val receiver: AaTlsReceiver = AaTlsReceiver(mock(Context::class.java))

    @Test
    fun `describe formats exception with message only`() {
        val e = IllegalStateException("boom")
        val out = receiver.describe(e)
        assertEquals("IllegalStateException: boom", out)
    }

    @Test
    fun `describe formats exception with cause`() {
        val cause = IOException("cable unplugged")
        val e = IllegalStateException("session dead", cause)
        val out = receiver.describe(e)
        assertTrue(out.startsWith("IllegalStateException: session dead"))
        assertTrue(out.contains(" <- IOException: cable unplugged"))
    }

    @Test
    fun `describe handles exception with no message`() {
        val e = NullPointerException()
        val out = receiver.describe(e)
        assertEquals("NullPointerException: null", out)
    }

    @Test
    fun `describe handles cause with no message`() {
        val cause = NullPointerException()
        val e = IllegalStateException("top", cause)
        val out = receiver.describe(e)
        assertTrue(out.startsWith("IllegalStateException: top"))
        assertTrue(out.contains(" <- NullPointerException: null"))
    }
}
