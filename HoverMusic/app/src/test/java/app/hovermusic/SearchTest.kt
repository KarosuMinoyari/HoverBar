package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {
    private fun song(id: String, title: String, artist: String) = Song(id, "$id.mp3", title, artist, 0, null, null, null)
    private val songs = listOf(song("1", "Crazy", "Creo"), song("2", "Flow", "Creo"), song("3", "Hypnotize", "The Notorious B.I.G."), song("4", "Mann über Bord", "MzudemK"))

    @Test
    fun findsByTitleOrArtistIgnoringCase() {
        assertEquals(listOf("1", "2"), searchSongs(songs, "creo").map { it.id })
        assertEquals(listOf("3"), searchSongs(songs, "HYPNO").map { it.id })
    }

    @Test
    fun allWordsMustMatchAcrossTitleAndArtist() {
        assertEquals(listOf("2"), searchSongs(songs, "creo flow").map { it.id })
        assertEquals(listOf("4"), searchSongs(songs, "mzudemk - bord").map { it.id })
        assertEquals(emptyList<String>(), searchSongs(songs, "creo hypnotize"))
    }

    @Test
    fun blankQueryFindsNothing() {
        assertEquals(emptyList<String>(), searchSongs(songs, "  "))
    }
}
