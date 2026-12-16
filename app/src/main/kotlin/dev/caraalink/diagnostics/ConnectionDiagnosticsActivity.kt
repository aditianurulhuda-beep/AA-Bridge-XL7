package dev.caraalink.diagnostics

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel

/**
 * Live view of [ConnectionStateHolder] — phase, accessory identity, byte
 * counters, last error, reconnect attempts. Meant to be glanced at while
 * actually plugged into the car, instead of pulling adb logcat.
 */
class ConnectionDiagnosticsActivity : Activity() {

    private lateinit var statusView: TextView
    private val mainScope = MainScope()
    private var collectJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#F2F5F7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setLineSpacing(dp(6).toFloat(), 1f)
        }
        val pad = dp(24)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.parseColor("#0E1116"))
            addView(TextView(this@ConnectionDiagnosticsActivity).apply {
                text = "Connection diagnostics"
                setTextColor(Color.parseColor("#F2F5F7"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                setPadding(0, 0, 0, dp(20))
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
