package io.github.adamstottdev.tvspotlight.watch

import io.github.adamstottdev.tvspotlight.apps.InstalledApp
import io.github.adamstottdev.tvspotlight.search.Matcher

/** Streaming apps TV Spotlight knows about, used to build the starting list. */
object KnownApps {

    /** Apps that can play anything, with a link that opens a title directly where known. */
    private val everything = mapOf(
        // Tested on the Shield: opens the title's page.
        "com.nuvio.app" to "nuvio://tmdb/{tmdb_type}/{tmdb_id}",
        "com.arvio.tv" to "",
        "com.syncler" to "",
        "com.debridstream.tv" to "",
        "com.stremio.one" to "",
    )

    /** Services TMDB lists, by package (TV builds and the Shield's own builds). */
    private val services = listOf(
        "com.netflix.ninja",
        "com.amazon.amazonvideo.livingroom",
        "com.amazon.amazonvideo.livingroom.nvidia",
        "com.disney.disneyplus",
        "com.apple.atve.androidtv.appletv",
        "uk.co.bbc.iplayer",
        "com.nvidia.bbciplayer",
        "air.ITVMobilePlayer",
        "com.channel5.my5",
        "com.channel4.ondemand",
        "com.nowtv.androidtv",
        "com.bskyb.nowtv",
        "tv.wuaki.apptv",
        "uk.co.uktv.dave",
        "com.cbs.ott",
        "com.cbs.ca",
        "com.google.android.youtube.tv",
        "com.google.android.videos",
        "com.mubi",
        "com.britbox.uk",
    )

    /** Labels of other services, matched against app names. */
    private val serviceNames = listOf(
        "netflix", "prime video", "disney", "apple tv", "iplayer", "itvx", "my5", "channel 4",
        "now", "rakuten", "paramount", "youtube", "mubi", "britbox",
    )

    /**
     * The starting list: apps with every title that open the title directly (Nuvio), then the
     * streaming services, then other every-title apps, which start off as they can only open
     * their home screen.
     */
    fun defaults(installed: List<InstalledApp>): List<WatchApp> {
        val anything = installed.filter { it.packageName in everything }
            .map { WatchApp(it.packageName, hasEverything = true, link = everything[it.packageName].orEmpty()) }
        val direct = anything.filter { it.link.isNotEmpty() }
        val others = anything.filter { it.link.isEmpty() }.map { it.copy(enabled = false) }
        val streaming = installed.filter { isService(it) && it.packageName !in everything }
            .map { WatchApp(it.packageName, link = defaultLink(it.packageName)) }
        return (direct + streaming + others).distinctBy { it.packageName }
    }

    fun isService(app: InstalledApp): Boolean {
        if (app.packageName in services) return true
        val label = Matcher.normalise(app.label)
        return serviceNames.any { name -> label == name || label.startsWith("$name ") }
    }

    /** A sensible link for a newly added app. */
    fun defaultLink(packageName: String): String = everything[packageName].orEmpty()
}
