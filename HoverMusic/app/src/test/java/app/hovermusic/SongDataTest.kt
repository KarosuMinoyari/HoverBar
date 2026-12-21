package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongDataTest {
    @Test
    fun roundTrip() {
        val d = SongData("abc", "Titel \"x\"", "Künstler", 1234L, 7)
        assertEquals(d, SongData.parse(d.toJson()))
        assertNull(SongData.parse("kaputt"))
    }

    @Test
    fun newerNameWinsAndPlaysAddUp() {
        val pc = SongData("a", "PC-Titel", "A", 100, 10)
        val phone = SongData("a", "Handy-Titel", "B", 200, 3)
        assertEquals(SongData("a", "Handy-Titel", "B", 200, 13), SongData.merge(pc, phone))
        assertEquals(SongData("a", "PC-Titel", "A", 100, 13), SongData.merge(pc, phone.copy(changed = 50)))
        assertEquals(pc, SongData.merge(pc, null))
    }

    @Test
    fun phoneNameStaysUntilPcHasIt() {
        fun song(title: String) = Song("a", "A - Alt/A - Alt.mp3", title, "A", 1, null, null, null)
        val mine = SongData("a", "Neu", "A", 200, 0)
        val shown = SongData.withNames(listOf(song("Alt"), song("Alt").copy(id = "b"))) { if (it == "a") mine else null }
        assertEquals(listOf("Neu", "Alt"), shown.map { it.title })
        assertEquals(false, SongData.settled(mine, song("Alt"), null))                        // PC kennt sie noch nicht
        assertEquals(false, SongData.settled(mine, song("Alt"), mine.copy(title = "Alt", changed = 100)))
        assertEquals(true, SongData.settled(mine, song("Neu"), null))                         // übernommen
        assertEquals(true, SongData.settled(mine, song("PC"), mine.copy(title = "PC", changed = 300)))  // am PC neuer
    }

    @Test
    fun playCountsOnlyAfterTenSeconds() {
        var t = 0L
        val c = PlayCounter(clock = { t })
        c.start("x")
        assertNull(c.tick(true))
        repeat(99) { t += 100; assertNull(c.tick(true)) }  // 9,9 s
        t += 5000; assertNull(c.tick(false))             // Pause zählt nicht
        t += 100; assertNull(c.tick(true))
        t += 100; assertNull(c.tick(true))               // 10,0 s
        t += 100; assertEquals("x", c.tick(true))        // 10,1 s
        t += 100; assertNull(c.tick(true))               // nur einmal
        c.start("y")
        t += 100; assertNull(c.tick(true))
    }
}
