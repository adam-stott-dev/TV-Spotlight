package io.github.adamstottdev.tvspotlight.search

import io.github.adamstottdev.tvspotlight.apps.InstalledApp
import io.github.adamstottdev.tvspotlight.tmdb.Title
import io.github.adamstottdev.tvspotlight.tmdb.WatchProvider

/** One of the user's apps that can play a title. */
data class WatchOption(
    val app: InstalledApp,
    val settings: io.github.adamstottdev.tvspotlight.watch.WatchApp,
    /** The service TMDB lists, or null for an app that has every title. */
    val provider: WatchProvider?,
)

/** A film or show, with the user's apps that have it. */
data class TitleResult(
    val title: Title,
    /** The user's enabled apps that have it, in their priority order. */
    val onYourApps: List<WatchOption>,
    /** Services that have it but aren't installed. */
    val elsewhere: List<WatchProvider>,
) {
    /** Where to watch it is still being looked up. */
    val checking: Boolean get() = title.providers == null
}

sealed class Row {
    data class Header(val text: String) : Row()
    data class App(val app: InstalledApp, val top: Boolean = false) : Row()
    data class Media(val result: TitleResult, val top: Boolean = false) : Row()
    data class Note(val text: String, val action: NoteAction? = null) : Row()
    /** Films and TV are still being looked up. */
    object Loading : Row()

    /** The same thing in the list, even if its details have changed. */
    fun isSameAs(other: Row): Boolean = when {
        this is App && other is App -> app.packageName == other.app.packageName
        this is Media && other is Media -> result.title.isSameAs(other.result.title)
        else -> this == other
    }
}

enum class NoteAction { OPEN_SETTINGS, INSTALL_UPDATE, SET_ASSISTANT, HIDE_ASSISTANT_TIP }

/** Builds the results page in the order from the design: top result, apps, films and TV. */
object ResultsBuilder {

    /** An app wins the top spot when its name matches this well ("netflix", "iplayer"). */
    private const val STRONG_APP_MATCH = 65

    fun build(
        apps: List<Pair<InstalledApp, Int>>,
        titles: List<TitleResult>?,
        notes: List<Row.Note>,
    ): List<Row> {
        val rows = ArrayList<Row>()
        val bestApp = apps.firstOrNull()
        val bestTitle = titles?.firstOrNull()
        val topIsApp = bestApp != null && (bestApp.second >= STRONG_APP_MATCH || bestTitle == null)
        val topIsTitle = !topIsApp && bestTitle != null

        if (topIsApp || topIsTitle) {
            rows += Row.Header("Top result")
            rows += if (topIsApp) Row.App(bestApp!!.first, top = true) else Row.Media(bestTitle!!, top = true)
        }

        val otherApps = apps.drop(if (topIsApp) 1 else 0)
        if (otherApps.isNotEmpty()) {
            rows += Row.Header("Apps")
            otherApps.forEach { rows += Row.App(it.first) }
        }

        val otherTitles = titles.orEmpty().drop(if (topIsTitle) 1 else 0)
        if (otherTitles.isNotEmpty()) {
            rows += Row.Header("Films and TV")
            otherTitles.forEach { rows += Row.Media(it) }
        }

        rows += notes
        return rows
    }
}
