package dev.caraalink.update

import android.content.Context
import dev.aditixl7.BuildConfig
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.logSwallowedFailure
import org.json.JSONArray
import org.json.JSONObject

data class ReleaseNote(val version: String, val date: String?, val notes: String)

object ChangelogRepository {
    private const val ASSET = "changelog.json"

    fun loadAll(context: Context): List<ReleaseNote> = runCatching {
        context.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
    }.logSwallowedFailure(context, "changelog")
    .getOrNull()?.let { parse(it) } ?: emptyList()

    fun forVersion(context: Context, version: String): ReleaseNote? =
        loadAll(context).firstOrNull { it.version == version }

    fun current(context: Context): ReleaseNote? = forVersion(context, BuildConfig.VERSION_NAME)

    private fun parse(raw: String): List<ReleaseNote> {
        val arr = JSONArray(raw)
        val out = mutableListOf<ReleaseNote>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                ReleaseNote(
                    version = o.optString("version"),
                    date = o.optString("date").ifBlank { null },
                    notes = o.optString("notes"),
                )
            )
        }
        return out
    }

    @Suppress("unused")
    private fun toJson(n: ReleaseNote) = JSONObject().apply {
        put("version", n.version); put("date", n.date); put("notes", n.notes)
    }
}