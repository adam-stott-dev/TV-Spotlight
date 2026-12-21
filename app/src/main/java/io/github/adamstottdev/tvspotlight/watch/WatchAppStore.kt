package io.github.adamstottdev.tvspotlight.watch

import android.content.Context
import androidx.preference.PreferenceManager
import io.github.adamstottdev.tvspotlight.apps.InstalledApp

/** The user's streaming apps, in priority order. */
class WatchAppStore(context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    /** Saved list, or the starting list if nothing is saved. Uninstalled apps are skipped. */
    fun load(installed: List<InstalledApp>): List<WatchApp> {
        val saved = prefs.getString(KEY, null) ?: return KnownApps.defaults(installed)
        val packages = installed.map { it.packageName }.toSet()
        return WatchApp.listFromJson(saved).filter { it.packageName in packages }
    }

    fun save(apps: List<WatchApp>) {
        prefs.edit().putString(KEY, WatchApp.listToJson(apps)).apply()
    }

    fun reset() {
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        private const val KEY = "watch_apps"
    }
}
