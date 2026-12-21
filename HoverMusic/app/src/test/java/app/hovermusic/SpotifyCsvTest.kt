package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyCsvTest {
    @Test
    fun readsExportifyColumns() {
        val csv = "\uFEFF\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Duration (ms)\"\r\n" +
            "\"spotify:track:1\",\"Ein \"\"Lied\"\", mit Komma\",\"A;B\",\"215000\"\r\n" +
            "\"spotify:track:2\",\"\",\"C\",\"1000\"\r\n" +
            "\"spotify:track:3\",\"Zwei\",\"D\",\"\"\r\n"
        val t = SpotifyCsv.parse(csv)!!
        assertEquals(2, t.size)
        assertEquals(SpotifyCsv.Track("Ein \"Lied\", mit Komma", "A,B", 215), t[0])
        assertEquals(SpotifyCsv.Track("Zwei", "D", 0), t[1])
    }

    @Test
    fun rejectsFilesWithoutTitleOrArtist() {
        assertNull(SpotifyCsv.parse("a,b\n1,2\n"))
        assertNull(SpotifyCsv.parse("Track Name,Artist\n"))
    }

    @Test
    fun listNameFromFile() {
        assertEquals("Mein Mix", SpotifyCsv.listName("Mein_Mix.csv"))
        assertEquals("Spotify", SpotifyCsv.listName(".csv"))
    }

    @Test
    fun matchesExistingSongByTitleAndFirstArtist() {
        val songs = listOf(Song("1", "a.mp3", "Lied", "A & B", 0, null, null, null), Song("2", "b.mp3", "Lied", "X", 0, null, null, null))
        assertEquals("1", SpotifyCsv.match(SpotifyCsv.Track("lied", "A, Z", 0), songs)?.id)
        assertNull(SpotifyCsv.match(SpotifyCsv.Track("Anders", "A", 0), songs))
    }
}
