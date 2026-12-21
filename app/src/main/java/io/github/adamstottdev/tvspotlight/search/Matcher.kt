package io.github.adamstottdev.tvspotlight.search

import java.text.Normalizer

/** Scores how well a name matches what was typed or said. 0 means no match. */
object Matcher {

    fun normalise(text: String): String {
        val plain = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace("&", " and ")
            .replace("+", " plus ")
        return plain.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    fun score(query: String, name: String): Int {
        val q = normalise(query)
        val n = normalise(name)
        if (q.isEmpty() || n.isEmpty()) return 0
        val qJoined = q.replace(" ", "")
        val nJoined = n.replace(" ", "")
        val words = n.split(' ')
        return when {
            q == n || qJoined == nJoined -> 100
            n.startsWith(q) || nJoined.startsWith(qJoined) -> 80
            words.any { it.startsWith(q) } -> 65
            // "bbc i player" or "i player" for "BBC iPlayer"
            nJoined.contains(qJoined) && qJoined.length >= 3 -> 50
            initials(words).startsWith(qJoined) && qJoined.length >= 2 -> 45
            // Spoken queries often add words: "open netflix", "netflix app"
            q.split(' ').any { it.length >= 3 && (it == n || it == nJoined) } -> 70
            isSubsequence(qJoined, nJoined) && qJoined.length >= 3 -> 15
            else -> 0
        }
    }

    private fun initials(words: List<String>) = words.mapNotNull { it.firstOrNull() }.joinToString("")

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var i = 0
        for (c in haystack) {
            if (i < needle.length && needle[i] == c) i++
        }
        return i == needle.length
    }
}
