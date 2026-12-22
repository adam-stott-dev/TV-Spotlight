package io.github.adamstottdev.tvspotlight.justwatch

import io.github.adamstottdev.tvspotlight.tmdb.MediaType
import io.github.adamstottdev.tvspotlight.tmdb.Title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Looks up the Android TV link for a title in each streaming app, from JustWatch.
 *
 * JustWatch has no public API: this uses the one its own website uses, which is tolerated for
 * personal, low-volume use. So it's only called when a title is opened, one lookup per title,
 * and the answer is kept for the rest of the session.
 */
class JustWatchClient(private val country: String) {

    /** Provider id (the same numbers TMDB uses) to the app link for that provider. */
    suspend fun links(title: Title): Map<Int, String> = withContext(Dispatchers.IO) {
        val key = "$country/${title.type}/${title.id}"
        cache[key]?.let { return@withContext it }
        val found = fetch(title)
        cache[key] = found
        found
    }

    private fun fetch(title: Title): Map<Int, String> {
        val body = JSONObject()
            .put("operationName", "TitleLinks")
            .put("variables", JSONObject().put("q", title.name).put("c", country).put("l", "en"))
            .put("query", QUERY)
        val json = post(body) ?: return emptyMap()
        val edges = json.optJSONObject("data")?.optJSONObject("popularTitles")?.optJSONArray("edges")
            ?: return emptyMap()
        val wantType = if (title.type == MediaType.MOVIE) "MOVIE" else "SHOW"
        for (i in 0 until edges.length()) {
            val node = edges.getJSONObject(i).optJSONObject("node") ?: continue
            if (node.optString("objectType") != wantType) continue
            val tmdb = node.optJSONObject("content")?.optJSONObject("externalIds")?.optString("tmdbId")
            if (tmdb != title.id.toString()) continue
            return parseOffers(node)
        }
        return emptyMap()
    }

    private fun parseOffers(node: JSONObject): Map<Int, String> {
        val offers = node.optJSONArray("offers") ?: return emptyMap()
        val links = LinkedHashMap<Int, String>()
        // Included-with-subscription and free offers first, so a rental link never wins over them.
        val order = listOf("FLATRATE", "FREE", "ADS", "RENT", "BUY")
        val sorted = (0 until offers.length()).map { offers.getJSONObject(it) }
            .sortedBy { order.indexOf(it.optString("monetizationType")).let { i -> if (i < 0) order.size else i } }
        for (o in sorted) {
            val id = o.optJSONObject("package")?.optInt("packageId") ?: continue
            val link = o.optString("deeplinkURL").takeIf { it.isNotBlank() && it != "null" } ?: continue
            links.putIfAbsent(id, link)
        }
        return links
    }

    private fun post(body: JSONObject): JSONObject? {
        val conn = URL("https://apis.justwatch.com/graphql").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode != 200) return null
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val cache = HashMap<String, Map<Int, String>>()

        private const val QUERY = """query TitleLinks(${'$'}q: String!, ${'$'}c: Country!, ${'$'}l: Language!) {
  popularTitles(country: ${'$'}c, first: 5, filter: {searchQuery: ${'$'}q}) {
    edges { node {
      objectType
      content(country: ${'$'}c, language: ${'$'}l) { externalIds { tmdbId } }
      offers(country: ${'$'}c, platform: WEB) {
        monetizationType
        package { packageId }
        deeplinkURL(platform: ANDROID_TV)
      }
    } }
  }
}"""
    }
}
