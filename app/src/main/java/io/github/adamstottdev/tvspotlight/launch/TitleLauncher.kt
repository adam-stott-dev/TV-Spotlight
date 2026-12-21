package io.github.adamstottdev.tvspotlight.launch

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.adamstottdev.tvspotlight.apps.InstalledApp
import io.github.adamstottdev.tvspotlight.tmdb.MediaType
import io.github.adamstottdev.tvspotlight.tmdb.Title

/**
 * Opens a film or show in a streaming app, as close to the title as the app allows:
 * 1. the app's link for the title, where the user's settings have one (Nuvio: TMDB links),
 * 2. the app's own search page for the title, through a web link it handles,
 * 3. Android's standard search intent, which some TV apps accept,
 * 4. the app's home screen.
 */
object TitleLauncher {

    enum class Result { TITLE_LINK, SEARCH_LINK, SEARCH_INTENT, APP_HOME, FAILED }

    /** Search pages per app. Untested on every device: each falls through if the app ignores it. */
    private val searchLinks = mapOf(
        "com.netflix.ninja" to "https://www.netflix.com/search?q=%s",
        "com.google.android.youtube.tv" to "https://www.youtube.com/results?search_query=%s",
    )

    /** Opens [title] in [app], through [link] (see WatchApp.link) when there is one. */
    fun open(context: Context, app: InstalledApp, title: Title, link: String): Result {
        if (link.isNotBlank()) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(expand(link, title)))
                .setPackage(app.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (start(context, intent)) return Result.TITLE_LINK
        }
        return open(context, app, title.name)
    }

    fun expand(link: String, title: Title): String = link
        .replace("{tmdb_id}", title.id.toString())
        .replace("{tmdb_type}", title.type.path)
        .replace("{type}", if (title.type == MediaType.MOVIE) "movie" else "series")
        .replace("{title}", Uri.encode(title.name))
        .replace("{year}", title.year.orEmpty())

    fun open(context: Context, app: InstalledApp, title: String): Result {
        val pm = context.packageManager
        searchLinks[app.packageName]?.let { template ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(template.format(Uri.encode(title))))
                .setPackage(app.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(pm) != null && start(context, intent)) return Result.SEARCH_LINK
        }
        val search = Intent(Intent.ACTION_SEARCH)
            .setPackage(app.packageName)
            .putExtra(SearchManager.QUERY, title)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (search.resolveActivity(pm) != null && start(context, search)) return Result.SEARCH_INTENT
        return if (start(context, app.launchIntent)) Result.APP_HOME else Result.FAILED
    }

    fun openApp(context: Context, app: InstalledApp): Boolean = start(context, app.launchIntent)

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
