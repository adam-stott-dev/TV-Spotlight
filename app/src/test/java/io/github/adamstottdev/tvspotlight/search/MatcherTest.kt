package io.github.adamstottdev.tvspotlight.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {

    @Test
    fun exactNameScoresHighest() {
        assertEquals(100, Matcher.score("netflix", "Netflix"))
        assertEquals(100, Matcher.score("i player", "iPlayer"))
    }

    @Test
    fun prefixBeatsWordStartBeatsContains() {
        val prefix = Matcher.score("net", "Netflix")
        val wordStart = Matcher.score("player", "BBC iPlayer")
        val wordStart2 = Matcher.score("video", "Prime Video")
        val contains = Matcher.score("flix", "Netflix")
        assertTrue(prefix > wordStart2)
        assertTrue(wordStart2 > contains)
        assertTrue(wordStart > 0)
    }

    @Test
    fun spokenExtraWordsStillMatch() {
        assertTrue(Matcher.score("open netflix", "Netflix") >= 65)
    }

    @Test
    fun initialsMatch() {
        assertTrue(Matcher.score("pv", "Prime Video") > 0)
    }

    @Test
    fun accentsAndSymbolsAreIgnored() {
        assertEquals(100, Matcher.score("disney plus", "Disney+"))
        assertEquals(100, Matcher.score("pokemon", "Pokémon"))
    }

    @Test
    fun unrelatedDoesNotMatch() {
        assertEquals(0, Matcher.score("weather", "Netflix"))
        assertEquals(0, Matcher.score("", "Netflix"))
    }
}
