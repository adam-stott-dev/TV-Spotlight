package io.github.adamstottdev.tvspotlight

import android.content.Context
import androidx.preference.PreferenceManager

/** Settings the user changes in the settings screen. */
class Prefs(context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    val tmdbKey: String
        get() {
            val saved = prefs.getString(KEY_TMDB, null)
            if (saved == null && BuildConfig.TMDB_KEY.isNotEmpty()) {
                // First run with a built-in key: keep it in settings so updates without one keep working.
                prefs.edit().putString(KEY_TMDB, BuildConfig.TMDB_KEY).apply()
                return BuildConfig.TMDB_KEY
            }
            return saved.orEmpty().trim()
        }
    val region: String get() = prefs.getString(KEY_REGION, "GB").orEmpty().trim().uppercase().ifEmpty { "GB" }
    val listenOnOpen: Boolean get() = prefs.getBoolean(KEY_LISTEN, true)
    /** Open titles on their own page in each app, using links from JustWatch. */
    val directLinks: Boolean get() = prefs.getBoolean(KEY_DIRECT_LINKS, true)

    var hideAssistantTip: Boolean
        get() = prefs.getBoolean(KEY_HIDE_ASSISTANT_TIP, false)
        set(value) = prefs.edit().putBoolean(KEY_HIDE_ASSISTANT_TIP, value).apply()

    companion object {
        const val KEY_TMDB = "tmdb_key"
        const val KEY_REGION = "region"
        const val KEY_LISTEN = "listen_on_open"
        const val KEY_DIRECT_LINKS = "direct_links"
        const val KEY_HIDE_ASSISTANT_TIP = "hide_assistant_tip"
    }
}
