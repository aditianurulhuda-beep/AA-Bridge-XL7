package dev.caraalink.settings

import android.content.Context
import android.content.SharedPreferences

/** The default SharedPreferences file the app writes user settings into.
 *
 *  Uses the same file name that [androidx.preference.PreferenceManager.getDefaultSharedPreferences]
 *  historically used (`<package>_preferences`) so existing user settings migrate transparently.
 *  [androidx.preference.PreferenceManager.getDefaultSharedPreferences] is deprecated since API 33.
 */
fun prefs(context: Context): SharedPreferences =
    context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)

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
