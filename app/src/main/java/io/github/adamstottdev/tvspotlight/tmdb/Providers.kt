package io.github.adamstottdev.tvspotlight.tmdb

import io.github.adamstottdev.tvspotlight.apps.InstalledApp
import io.github.adamstottdev.tvspotlight.search.Matcher

/**
 * Links TMDB's streaming services to the Android TV apps that play them.
 * Package names are the TV builds where known. Anything not listed is matched by name.
 */
object Providers {

    private val packagesById: Map<Int, List<String>> = mapOf(
        8 to listOf("com.netflix.ninja"),                                          // Netflix
        1796 to listOf("com.netflix.ninja"),                                       // Netflix basic with ads
        9 to listOf("com.amazon.amazonvideo.livingroom", "com.amazon.amazonvideo.livingroom.nvidia"), // Prime Video
        119 to listOf("com.amazon.amazonvideo.livingroom", "com.amazon.amazonvideo.livingroom.nvidia"), // Amazon Prime Video
        2100 to listOf("com.amazon.amazonvideo.livingroom"),                       // Prime Video with ads
        337 to listOf("com.disney.disneyplus"),                                    // Disney+
        350 to listOf("com.apple.atve.androidtv.appletv"),                         // Apple TV+
        2 to listOf("com.apple.atve.androidtv.appletv"),                           // Apple TV store
        38 to listOf("uk.co.bbc.iplayer", "com.nvidia.bbciplayer"),                // BBC iPlayer
        39 to listOf("com.nowtv.androidtv", "com.bskyb.nowtv"),                    // NOW
        591 to listOf("com.nowtv.androidtv", "com.bskyb.nowtv"),                   // NOW cinema
        531 to listOf("com.cbs.ca", "com.cbs.ott"),                                // Paramount+
        192 to listOf("com.google.android.youtube.tv"),                            // YouTube
        188 to listOf("com.google.android.youtube.tv"),                            // YouTube Premium
        3 to listOf("com.google.android.videos"),                                  // Google Play Movies
    )

    /** Names TMDB uses that differ from the app's own label. */
    private val aliases: Map<String, List<String>> = mapOf(
        "amazon prime video" to listOf("prime video"),
        "channel 4" to listOf("channel 4", "4"),
        "itvx" to listOf("itvx", "itv"),
        "my5" to listOf("my5", "5"),
        "now" to listOf("now", "now tv"),
        "apple tv plus" to listOf("apple tv"),
        "netflix basic with ads" to listOf("netflix"),
    )

    /** The installed app that plays this provider, or null. */
    fun installedApp(provider: WatchProvider, installed: List<InstalledApp>): InstalledApp? {
        packagesById[provider.id]?.forEach { pkg ->
            installed.firstOrNull { it.packageName == pkg }?.let { return it }
        }
        val name = Matcher.normalise(provider.name)
        val candidates = (aliases[name] ?: emptyList()) + name
        for (candidate in candidates) {
            installed.firstOrNull { Matcher.normalise(it.label) == candidate }?.let { return it }
        }
        return installed.firstOrNull { Matcher.score(provider.name, it.label) >= 80 }
    }
}
