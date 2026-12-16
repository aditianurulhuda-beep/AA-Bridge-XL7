package dev.caraalink.diagnostics

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * Live view of [ConnectionStateHolder] — phase, accessory identity, byte
 * counters, last error, reconnect attempts. Meant to be glanced at while
 * actually plugged into the car, instead of pulling adb logcat.
 */
class ConnectionDiagnosticsActivity : Activity() {

    private companion object {
        private const val BODY_TEXT_SP = 16f
        private const val TITLE_TEXT_SP = 26f
        private const val LINE_SPACING_DP = 6
        private const val SCREEN_PADDING_DP = 24
        private const val TITLE_BOTTOM_PADDING_DP = 20
    }

    private lateinit var statusView: TextView
    private val mainScope = MainScope()
    private var collectJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#F2F5F7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, BODY_TEXT_SP)
            setLineSpacing(dp(LINE_SPACING_DP).toFloat(), 1f)
        }
        val pad = dp(SCREEN_PADDING_DP)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.parseColor("#0E1116"))
            addView(TextView(this@ConnectionDiagnosticsActivity).apply {
                text = "Connection diagnostics"
                setTextColor(Color.parseColor("#F2F5F7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, TITLE_TEXT_SP)
                setPadding(0, 0, 0, dp(TITLE_BOTTOM_PADDING_DP))
            })
            addView(statusView)
        })
        // Initial render; the collector below will emit the current value immediately,
        // then changes, so no gap and no lost updates.
        render(ConnectionStateHolder.snapshot)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    override fun onResume() {
        super.onResume()
        // Collect from the current snapshot (no drop(1)), so no gap between
        // initial render and first collected emission. drop(1) would lose any
        // change between the two lines. Error handling keeps the collector alive.
        collectJob = mainScope.launch {
            ConnectionStateHolder.state
                .catch { e ->
                    DiagnosticLogger(this@ConnectionDiagnosticsActivity, "ConnDiag")
                        .log("collect error: ${e.message}")
                }
                .collect { render(it) }
        }
    }

    override fun onPause() {
        collectJob?.cancel()
        collectJob = null
        super.onPause()
    }

    override fun onDestroy() {
        mainScope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    private fun render(snapshot: ConnectionSnapshot) {
        statusView.text = buildString {
            appendLine("Phase: ${snapshot.phase}")
            appendLine("Accessory: ${snapshot.accessoryManufacturer ?: "-"} / ${snapshot.accessoryModel ?: "-"}")
            appendLine("Bytes read: ${snapshot.bytesRead}")
            appendLine("Bytes written: ${snapshot.bytesWritten}")
            appendLine("Reconnect attempts: ${snapshot.reconnectAttempts}")
            appendLine("Last error: ${snapshot.lastError ?: "-"}")
        }
    }
}
