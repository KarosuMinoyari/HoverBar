package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcLibTest {
    @Test
    fun cleansYoutubeTitles() {
        assertEquals("Song", LrcLib.cleanTitle("Song (Official Video) [4K]"))
        assertEquals("Künstler - Song", LrcLib.cleanTitle("Künstler - Song | NCS Release"))
        assertEquals("Song", LrcLib.cleanTitle("Song feat. Jemand"))
    }

    @Test
    fun splitsArtistFromTitleAndTakesFirstArtist() {
        assertEquals("Song" to "A", LrcLib.query("A - Song (Lyrics)", "Kanal"))
        assertEquals("Song" to "A", LrcLib.query("Song", "A, B & C"))
        assertEquals("Song" to "A", LrcLib.query("Song", "A feat. B"))
    }

    @Test
    fun prefersSyncedTextWithMatchingLength() {
        val search = """[
            {"id":1,"duration":300,"syncedLyrics":"[00:01.00]falsch","plainLyrics":"falsch"},
            {"id":2,"duration":181,"syncedLyrics":"[00:01.00]richtig","plainLyrics":"richtig"}
        ]"""
        assertEquals("[00:01.00]richtig", LrcLib.choose(null, listOf(search), 180))
    }

    @Test
    fun exactHitWinsAndInstrumentalIsMarked() {
        assertEquals("[00:02.00]x", LrcLib.choose("""{"id":5,"syncedLyrics":"[00:02.00]x","plainLyrics":null}""", emptyList(), 0))
        assertEquals("♪ Instrumental", LrcLib.choose("""{"id":5,"instrumental":true,"syncedLyrics":null,"plainLyrics":null}""", listOf("[]"), 100))
        assertEquals("", LrcLib.choose(null, listOf("kaputt"), 100))
    }

    @Test
    fun titleOnlySearchNeedsMatchingLength() {
        val wrong = """[{"id":1,"duration":50,"syncedLyrics":"[00:01.00]a"}]"""
        assertEquals("", LrcLib.choose(null, listOf("[]", wrong), 200))
    }
}
