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
    fun readsPcStateFromLibrary() {
        val lib = """{"songs":[{"id":"a","file":"A/A.mp3","title":"T","artist":"K","plays":3,"phonePlays":4,"changed":1798147298123}]}"""
        assertEquals(SongData("a", "T", "K", 1798147298123, 3), SongData.fromLibrary(lib)["a"])
        assertEquals(4, LibraryLoader.parseCached(lib).songs[0].phonePlays)
    }

    @Test
    fun phoneNameStaysUntilPcHasIt() {
        fun song(title: String) = Song("a", "A - Alt/A - Alt.mp3", title, "A", 1, null, null, null)
        val mine = SongData("a", "Neu", "A", 200, 0)
        val shown = SongData.withNames(listOf(song("Alt"), song("Alt").copy(id = "b"))) { if (it == "a") mine else null }
        assertEquals(listOf("Neu", "Alt"), shown.map { it.title })
        val pc = mine.copy(title = "Alt", changed = 100)
        assertEquals(false, SongData.settled(mine, pc, false))                             // PC kennt sie noch nicht
        assertEquals(false, SongData.settled(mine, pc.copy(title = "Neu"), true))          // hat nur das Handy eingetragen
        assertEquals(true, SongData.settled(mine, pc.copy(title = "Neu"), false))          // übernommen
        assertEquals(true, SongData.settled(mine, pc.copy(title = "PC", changed = 300), false))  // am PC neuer
    }

    @Test
    fun renameGoesIntoLibraryFile() {
        val pc = """{"version":1,"songs":[{"id":"a","file":"A/A.mp3","title":"Alt","artist":"X","plays":3},{"id":"b","file":"b.mp3","title":"B","artist":""}],"playlists":[{"name":"P","songs":["a"]}]}"""
        val name = { id: String -> if (id == "a") SongData("a", "Neu", "Y", 200, 0) else null }
        val out = SongData.renameInLibrary(pc, name)!!
        val lib = LibraryLoader.parseCached(out)
        assertEquals(listOf("Neu", "B"), lib.songs.map { it.title })
        assertEquals(listOf("Y", 3, "A/A.mp3"), lib.byId["a"]!!.let { listOf(it.artist, it.pcPlays, it.file) })
        assertEquals(listOf("a"), lib.playlists[0].songIds)
        assertEquals(setOf("a"), SongData.renamedInLibrary(out))  // vom Handy, vom PC noch nicht bestätigt
        assertEquals(emptySet<String>(), SongData.renamedInLibrary(pc))
        assertNull(SongData.renameInLibrary(out, name))           // nichts mehr zu tun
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
