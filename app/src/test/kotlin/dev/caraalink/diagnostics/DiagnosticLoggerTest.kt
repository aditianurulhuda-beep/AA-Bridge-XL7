package dev.caraalink.diagnostics

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class DiagnosticLoggerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `lines from concurrent writers all reach the exported file in per-writer order`() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(tmp.root)
        DiagnosticLogger.clearAll(context)

        val writers = (0 until 4).map { t ->
            Thread { DiagnosticLogger(context, "t$t").let { log -> repeat(500) { log.log("line $it") } } }
        }
        writers.forEach { it.start() }
        writers.forEach { it.join() }

        val lines = DiagnosticLogger(context, "export").latestLogFile().readLines()
        for (t in 0 until 4) {
            val mine = lines.filter { "[t$t] " in it }.map { it.substringAfter("line ").toInt() }
            assertEquals((0 until 500).toList(), mine)
        }
    }

    @Test
    fun `recent lines keep the last 500 in file order and clear with the log`() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(tmp.root)
        DiagnosticLogger.clearAll(context)
        assertTrue(DiagnosticLogger.recentLines().isEmpty())

        val logger = DiagnosticLogger(context, "ring")
        repeat(600) { logger.log("line $it") }
        // latestLogFile drains the writer queue, so the ring has seen every line.
        logger.latestLogFile()

        val recent = DiagnosticLogger.recentLines()
        assertEquals(DiagnosticLogger.RECENT_LINE_LIMIT, recent.size)
        assertEquals((100 until 600).map { "line $it" }, recent.map { it.substringAfter("] ") })
        assertTrue(recent.none { it.endsWith("\n") })

        DiagnosticLogger.clearAll(context)
        assertTrue(DiagnosticLogger.recentLines().isEmpty())
    }
}
