package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Test

class EditsTest {
    @Test fun playlists() {
        assertEquals(mapOf("Gym" to listOf("a", "b")), Edits.parsePlaylists("Gym\ta\r\nkaputt\nGym\tb\n"))
    }

    @Test fun zusammenfuehren() {
        val t = Edits.line(Edit("a", "Alt", "X", "Cover/1.jpg", "1-2")) + Edits.line(Edit("b", "Zwei\tmit Tab", "", "")) +
            Edits.line(Edit("a", "Neu", "Y", "", "1000-5000"))
        assertEquals("b\tZwei mit Tab\t\t\t", t.lines()[1])
        assertEquals(listOf(Edit("a", "Neu", "Y", "Cover/1.jpg", "1000-5000"), Edit("b", "Zwei mit Tab", "", "")), Edits.parse(t).values.toList())
    }

    @Test fun zeitstempelImNamen() {
        assertEquals(1798147298123L, Edits.stamp("HoverMusic-Stand.1798147298123.json", Edits.PLAYS, "json"))
        for (n in listOf("HoverMusic-Stand.json", "HoverMusic-Stand.179814729812x.json", "HoverMusic-Stand.1798147298123.json.tmp", "X.1798147298123.json"))
            assertEquals(0L, Edits.stamp(n, Edits.PLAYS, "json"))
    }

    @Test fun addedPlaylistsAreCreated() {
        val pls = listOf(Playlist("Gym", listOf("a")))
        val out = Edits.withAdded(pls, mapOf("Gym" to listOf("a", "b"), "Neu" to listOf("c", "c")))
        assertEquals(listOf(Playlist("Gym", listOf("a", "b")), Playlist("Neu", listOf("c"))), out)
    }

    @Test fun lyricsGoWhereThePcLooks() {
        assertEquals("A - B" to "A - B.lrc", Edits.lyricsTarget("A - B/A - B.mp3"))
        assertEquals("Songtexte" to "Alt.lrc", Edits.lyricsTarget("Alt.m4a"))
    }
}
