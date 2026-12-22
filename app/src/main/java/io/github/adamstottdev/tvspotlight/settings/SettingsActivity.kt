package io.github.adamstottdev.tvspotlight.settings

import android.os.Bundle
import android.text.format.DateUtils
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import io.github.adamstottdev.tvspotlight.BuildConfig
import io.github.adamstottdev.tvspotlight.Prefs
import io.github.adamstottdev.tvspotlight.R
import io.github.adamstottdev.updater.AppUpdater

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, SettingsFragment())
                .commit()
        }
    }

    override fun onResume() {
        super.onResume()
        AppUpdater.showIfAvailable(this)
    }

    class SettingsFragment : PreferenceFragmentCompat() {

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.settings, rootKey)
            if (!BuildConfig.FILMS_AND_TV) {
                findPreference<Preference>(Prefs.KEY_TMDB)?.isVisible = false
                findPreference<Preference>(Prefs.KEY_REGION)?.isVisible = false
                findPreference<Preference>("watch_apps")?.isVisible = false
                findPreference<Preference>("direct_links")?.isVisible = false
            }
            findPreference<Preference>("watch_apps")?.setOnPreferenceClickListener {
                startActivity(android.content.Intent(requireContext(), WatchAppsActivity::class.java))
                true
            }

            findPreference<EditTextPreference>(Prefs.KEY_TMDB)?.summaryProvider =
                Preference.SummaryProvider<EditTextPreference> { pref ->
                    if (pref.text.isNullOrBlank()) getString(R.string.tmdb_key_missing)
                    else getString(R.string.tmdb_key_set)
                }
            findPreference<EditTextPreference>(Prefs.KEY_REGION)?.summaryProvider =
                EditTextPreference.SimpleSummaryProvider.getInstance()

            val ctx = requireContext()
            findPreference<SwitchPreferenceCompat>("auto_update")?.apply {
                isChecked = AppUpdater.isAutoCheckEnabled(ctx)
                setOnPreferenceChangeListener { _, value ->
                    AppUpdater.setAutoCheckEnabled(ctx, value as Boolean)
                    true
                }
            }
            findPreference<Preference>("check_updates")?.setOnPreferenceClickListener {
                AppUpdater.checkNow(ctx)
                true
            }
            findPreference<Preference>("version")?.summary = versionSummary()
        }

        override fun onResume() {
            super.onResume()
            findPreference<Preference>("version")?.summary = versionSummary()
        }

        private fun versionSummary(): String {
            val ctx = requireContext()
            val last = AppUpdater.lastCheckTime(ctx)
            val checked = if (last == 0L) getString(R.string.never_checked)
            else getString(R.string.last_checked, DateUtils.getRelativeTimeSpanString(last))
            val install = if (AppUpdater.canInstall(ctx)) "" else "\n" + getString(R.string.allow_installs, AppUpdater.adbGrantCommand(ctx))
            return "${BuildConfig.VERSION_NAME} · $checked$install"
        }
    }
}
