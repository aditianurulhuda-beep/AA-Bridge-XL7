package dev.caraalink.settings

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

class SettingsActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(
            AppSettings.contextWithLanguage(newBase, AppSettings.effectiveLanguage(newBase))
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
                .commit()
        }
    }

    class RootPreferenceFragment : PreferenceFragmentCompat() {

        // AA has no mid-session resolution/DPI renegotiation (confirmed --
        // see claude/roadmap.md): the only way a changed setting here takes
        // effect on an already-running AA session is a full reconnect,
        // which CarSession arms dev.caraalink.aa.AaReconnectBus to do.
        private val videoSettingKeys = setOf(
            "car_orientation", "video_resolution_mode", "video_resolution_custom_width",
            "video_resolution_custom_height", "video_frame_rate", "video_dpi_auto", "video_dpi_manual",
            "aa_auto_crop", "video_downscale_720p",
        )
        private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in videoSettingKeys) {
                updateDpiSummary()
            updateVideoSummary()
                val reconnect = dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged
                if (reconnect != null) {
                    Toast.makeText(
                        requireContext(),
                        requireContext().getString(dev.aditixl7.R.string.reconnecting_aa),
                        Toast.LENGTH_SHORT,
                    ).show()
                    reconnect()
                }
            }
        }

        override fun onResume() {
            super.onResume()
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(prefsListener)
        }

        override fun onPause() {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            super.onPause()
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(dev.aditixl7.R.xml.root_preferences, rootKey)
            updateDpiSummary()
            updateVideoSummary()

            findPreference<Preference>("developer_tools")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), dev.caraalink.diagnostics.DeveloperToolsActivity::class.java))
                true
            }
            findPreference<Preference>("car_profiles")?.setOnPreferenceClickListener {
                showCarProfilesDialog()
                true
            }
            findPreference<Preference>("check_for_updates_now")?.setOnPreferenceClickListener {
                dev.caraalink.update.UpdateChecker.checkNow(requireContext(), manual = true)
                true
            }
        }

        private fun showCarProfilesDialog() {
            val context = requireContext()
            val profiles = CarProfiles.listProfiles(context)
            val saveEntry = context.getString(
                dev.aditixl7.R.string.pref_save_current_entry,
                context.getString(dev.aditixl7.R.string.save_profile_title),
            )
            val items = (profiles + saveEntry).toTypedArray()
            android.app.AlertDialog.Builder(context)
                .setTitle(dev.aditixl7.R.string.car_profiles_title)
                .setItems(items) { _, index ->
                    if (index == profiles.size) {
                        promptSaveProfile()
                    } else {
                        showProfileActionsDialog(profiles[index])
                    }
                }
                .setNegativeButton(dev.aditixl7.R.string.settings_close, null)
                .show()
        }

        private fun promptSaveProfile() {
            val context = requireContext()
            val input = android.widget.EditText(context).apply {
                hint = context.getString(dev.aditixl7.R.string.profile_name_hint)
            }
            android.app.AlertDialog.Builder(context)
                .setTitle(dev.aditixl7.R.string.save_profile_title)
                .setView(input)
                .setPositiveButton(dev.aditixl7.R.string.action_save) { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        CarProfiles.saveProfile(context, name)
                        Toast.makeText(
                            context,
                            context.getString(dev.aditixl7.R.string.profile_saved, name),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                .setNegativeButton(dev.aditixl7.R.string.action_cancel, null)
                .show()
        }

        private fun showProfileActionsDialog(name: String) {
            val context = requireContext()
            android.app.AlertDialog.Builder(context)
                .setTitle(name)
                .setItems(
                    arrayOf(
                        context.getString(dev.aditixl7.R.string.profile_load),
                        context.getString(dev.aditixl7.R.string.profile_delete),
                    ),
                ) { _, which ->
                    if (which == 0) {
                        CarProfiles.loadProfile(context, name)
                        Toast.makeText(
                            context,
                            context.getString(dev.aditixl7.R.string.profile_loaded, name),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        CarProfiles.deleteProfile(context, name)
                        Toast.makeText(
                            context,
                            context.getString(dev.aditixl7.R.string.profile_deleted, name),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                .setNegativeButton(dev.aditixl7.R.string.action_cancel, null)
                .show()
        }

        /**
         * Shows the actual computed density value so the owner can see what's
         * really being sent while calibrating manually -- empirically (not
         * the simple dp=px*density/160 model originally assumed), a HIGHER
         * declared density makes AA's UI look SMALLER on a real car screen,
         * confirmed from live testing. No confirmed correct target value
         * yet, so this doesn't change the formula, just makes the current
         * number visible instead of hidden.
         */
        private fun updateVideoSummary() {
            val context = requireContext()
            val prefs = preferenceManager.sharedPreferences
            findPreference<androidx.preference.ListPreference>("video_resolution_mode")?.summary =
                context.getString(
                    dev.aditixl7.R.string.pref_summary_mode,
                    prefs?.getString("video_resolution_mode", "auto") ?: "auto",
                )
            findPreference<androidx.preference.ListPreference>("video_frame_rate")?.summary =
                context.getString(
                    dev.aditixl7.R.string.pref_summary_frame_rate,
                    prefs?.getString("video_frame_rate", "30") ?: "30",
                )
            findPreference<androidx.preference.ListPreference>("car_orientation")?.summary =
                context.getString(
                    dev.aditixl7.R.string.pref_summary_shape,
                    prefs?.getString("car_orientation", "auto") ?: "auto",
                )
        }

        private fun updateDpiSummary() {
            val context = requireContext()
            val config = dev.caraalink.aa.AaServiceDiscovery.configFromSettings(context)
            findPreference<androidx.preference.SwitchPreferenceCompat>("video_dpi_auto")?.summary =
                context.getString(dev.aditixl7.R.string.pref_summary_dpi_auto, config.density.toString())
            findPreference<Preference>("video_dpi_manual")?.summary =
                context.getString(dev.aditixl7.R.string.pref_summary_dpi_manual, config.density.toString())
        }
    }
}
