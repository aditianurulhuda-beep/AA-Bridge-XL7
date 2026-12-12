package dev.caraalink.link

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PxcChannelTest {

    @Test
    fun headIsLittleEndianCmdTotalChecksumExtraFollowedByBody() {
        val body = byteArrayOf(1, 2, 3)
        val head = PxcChannel.head(0x10010, body, extra = 0xAB)
        assertEquals(19, head.size)
        val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x10010, bb.getInt(0))
        assertEquals(19, bb.getInt(4))
        assertEquals(0x10010 xor 19, bb.getInt(8))
        assertEquals(0xAB, bb.getInt(12))
        assertArrayEquals(body, head.copyOfRange(16, head.size))
    }

    @Test
    fun emptyBodyHeadIsJustTheHeader() {
        val head = PxcChannel.head(0x70000000, ByteArray(0), extra = 0)
        assertEquals(16, head.size)
        val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16, bb.getInt(4))
        assertEquals(0x70000000 xor 16, bb.getInt(8))
    }

    @Test
    fun noReplyCommandsAndThe60GroupAreSilent() {
        listOf(0x40010, 0x30030, 0x30020, 0x30040, 0x102B0, 0x60000000, 0x60123456).forEach { cmd ->
            assertFalse("cmd 0x${cmd.toString(16)} must not be answered", PxcChannel.needsReply(cmd))
        }
    }

    @Test
    fun otherCommandsAreAnswered() {
        assertTrue(PxcChannel.needsReply(PxcChannel.CLIENT_INFO))
        assertTrue(PxcChannel.needsReply(PxcChannel.HEARTBEAT))
        assertTrue(PxcChannel.needsReply(0x12345))
    }

    @Test
    fun plainPreviewTextIsBlankOrPrintableAscii() {
        assertTrue(PxcChannel.isPlainPreviewText(""))
        assertTrue(PxcChannel.isPlainPreviewText("abc XYZ 123"))
        assertTrue(PxcChannel.isPlainPreviewText("a\nb\tc\rd"))
        assertFalse(PxcChannel.isPlainPreviewText("café"))
        assertFalse(PxcChannel.isPlainPreviewText(String(byteArrayOf(7))))
        assertFalse(PxcChannel.isPlainPreviewText(String(byteArrayOf(127))))
    }
}
