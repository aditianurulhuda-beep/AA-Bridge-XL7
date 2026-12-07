package dev.caraalink.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

/** The default SharedPreferences file the app writes user settings into. */
fun prefs(context: Context): SharedPreferences =
    PreferenceManager.getDefaultSharedPreferences(context)

/**
 * Edits [prefs] with [block] and applies in one call, replacing the common
 * `prefs(context).edit().putXxx(...).apply()` boilerplate.
 *
 * Example:
 *     prefs(context).edit { putBoolean("setup_complete", true) }
 */
inline fun SharedPreferences.edit(block: SharedPreferences.Editor.() -> Unit) {
    edit().apply { block(); apply() }
}
