package io.github.adamstottdev.tvspotlight.tmdb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class MediaType(val path: String) { MOVIE("movie"), TV("tv") }

data class WatchProvider(val id: Int, val name: String, val kind: Kind) {
    /** Order matters: included with a subscription is the most useful. */
    enum class Kind { STREAM, FREE, ADS, RENT, BUY }
}

data class Title(
    val id: Int,
    val type: MediaType,
    val name: String,
    val year: String?,
    val posterUrl: String?,
    val popularity: Double,
    /** Where it's available, or null until that has been looked up. */
    val providers: List<WatchProvider>? = null,
) {
    fun isSameAs(other: Title) = id == other.id && type == other.type
}

class TmdbException(message: String) : Exception(message)

/**
 * Searches films and TV on TMDB (themoviedb.org) and asks where each is available in [region].
 * [key] is either a v3 API key or a v4 read access token, from the user's TMDB account settings.
 */
class TmdbClient(private val key: String, private val region: String = "GB") {

    /** Matching titles, without where to watch them: that takes a request each, see [providers]. */
    suspend fun search(query: String, limit: Int = 8): List<Title> = withContext(Dispatchers.IO) {
        val json = get(
            "search/multi",
            mapOf("query" to query, "include_adult" to "false", "language" to "en-GB", "region" to region),
        )
        val results = json.optJSONArray("results") ?: return@withContext emptyList()
        (0 until results.length()).mapNotNull { parseTitle(results.getJSONObject(it)) }.take(limit)
    }

    /** Where a title is available. */
    suspend fun providers(title: Title): List<WatchProvider> = withContext(Dispatchers.IO) {
        val json = get("${title.type.path}/${title.id}/watch/providers", emptyMap())
        val local = json.optJSONObject("results")?.optJSONObject(region) ?: return@withContext emptyList()
        val kinds = listOf(
            "flatrate" to WatchProvider.Kind.STREAM,
            "free" to WatchProvider.Kind.FREE,
            "ads" to WatchProvider.Kind.ADS,
            "rent" to WatchProvider.Kind.RENT,
            "buy" to WatchProvider.Kind.BUY,
        )
        val seen = HashSet<Int>()
        val out = ArrayList<WatchProvider>()
        for ((field, kind) in kinds) {
            val arr = local.optJSONArray(field) ?: continue
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val id = p.optInt("provider_id")
                if (seen.add(id)) out += WatchProvider(id, p.optString("provider_name"), kind)
            }
        }
        out
    }

    private fun parseTitle(o: JSONObject): Title? {
        val type = when (o.optString("media_type")) {
            "movie" -> MediaType.MOVIE
            "tv" -> MediaType.TV
            else -> return null
        }
        val name = o.optString(if (type == MediaType.MOVIE) "title" else "name").ifBlank { return null }
        val date = o.optString(if (type == MediaType.MOVIE) "release_date" else "first_air_date")
        val poster = o.optString("poster_path").takeIf { it.startsWith("/") }
        return Title(
            id = o.optInt("id"),
            type = type,
            name = name,
            year = date.take(4).takeIf { it.length == 4 },
            posterUrl = poster?.let { "https://image.tmdb.org/t/p/w185$it" },
            popularity = o.optDouble("popularity", 0.0),
        )
    }

    private fun get(path: String, params: Map<String, String>): JSONObject {
        val isToken = key.contains('.')
        val all = if (isToken) params else params + ("api_key" to key)
        val qs = all.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val conn = URL("https://api.themoviedb.org/3/$path?$qs").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("Accept", "application/json")
            if (isToken) conn.setRequestProperty("Authorization", "Bearer $key")
            val code = conn.responseCode
            if (code == 401) throw TmdbException("TMDB didn't accept the key. Check it in settings.")
            if (code !in 200..299) throw TmdbException("TMDB returned an error ($code).")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
