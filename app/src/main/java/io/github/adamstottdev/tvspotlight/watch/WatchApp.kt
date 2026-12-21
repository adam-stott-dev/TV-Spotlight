package io.github.adamstottdev.tvspotlight.watch

import org.json.JSONArray
import org.json.JSONObject

/**
 * An installed app that films and TV can open in, with the user's choices for it.
 * The list order is the priority: the first enabled app that has a title opens it.
 */
data class WatchApp(
    val packageName: String,
    val enabled: Boolean = true,
    /** Can play any title (Nuvio, Stremio and similar), so it's offered for everything. */
    val hasEverything: Boolean = false,
    /**
     * A link that opens a title, with placeholders: {tmdb_id}, {tmdb_type} (movie or tv),
     * {type} (movie or series), {title}, {year}. Empty: open the app's own search.
     */
    val link: String = "",
) {
    fun toJson() = JSONObject()
        .put("package", packageName)
        .put("enabled", enabled)
        .put("everything", hasEverything)
        .put("link", link)

    companion object {
        fun fromJson(o: JSONObject) = WatchApp(
            packageName = o.getString("package"),
            enabled = o.optBoolean("enabled", true),
            hasEverything = o.optBoolean("everything", false),
            link = o.optString("link", ""),
        )

        fun listToJson(apps: List<WatchApp>): String = JSONArray(apps.map { it.toJson() }).toString()

        fun listFromJson(json: String): List<WatchApp> = runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }
}
