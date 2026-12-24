package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Test

class CutsTest {
    @Test fun stueckeZumProbehoeren() {
        org.junit.Assert.assertEquals(listOf(6000L..10000L, 20000L..24000L), Cuts.segments("10000-20000", 6000, 24000))
        org.junit.Assert.assertEquals(listOf(2000L..3000L), Cuts.segments("0-2000;3000-9000", 0, 8000))
        org.junit.Assert.assertEquals(listOf(1000L..2000L), Cuts.segments("", 1000, 2000))
    }

    @Test fun schritteUndPositionen() {
        var c = Cuts.removeSelection("", 2000, 3000)
        c = Cuts.keepSelection(c, 1000, 8000, 10000)
        assertEquals(listOf(0L..1000L, 2000L..3000L, 8000L..10000L), Cuts.removed(c))
        assertEquals(6000L, Cuts.kept(c, 10000))
        assertEquals(1000L, Cuts.visible(c, 2500))
        assertEquals(3500L, Cuts.original(c, 1500))
        assertEquals("2000-3000", Cuts.undo(c))
        assertEquals("", Cuts.undo(Cuts.undo(c)))
    }

    @org.junit.Test fun mp3Schneiden() {
        // 100 Frames MPEG1 Layer 3, 128 kbit/s, 44100 Hz: je 417 Byte und 26,12 ms
        val frame = ByteArray(417).also { it[0] = -1; it[1] = -5; it[2] = -112 }
        val data = ByteArray(417 * 100).also { for (k in 0 until 100) frame.copyInto(it, k * 417) }
        org.junit.Assert.assertEquals(417 * 62, Cuts.mp3(data, "0-1000")!!.size)  // 38 Frames weg
        org.junit.Assert.assertNull(Cuts.mp3(data, "0-99999"))
        org.junit.Assert.assertNull(Cuts.mp3(ByteArray(500), "0-10"))
    }

    @Test fun schnittAendern() {
        assertEquals("1000-2500;8000-9000", Cuts.change("8000-9000;1000-2000", 1000L..2000L, 1000L..2500L))
        assertEquals("8000-9000", Cuts.change("8000-9000;1000-2000", 1000L..2000L, null))
        assertEquals("", Cuts.change("1000-2000", 1000L..2000L, null))
        val parts = listOf(1000L..2000L, 5000L..6000L)
        assertEquals(1500L, Cuts.at(parts, 500))
        assertEquals(5500L, Cuts.at(parts, 1500))
        assertEquals(6000L, Cuts.at(parts, 9999))
    }

    @Test fun schnittfenster() {
        val m = CutModel("", 60000)
        m.resize(60400)
        assertEquals(60400L, m.to)
        assertEquals(false, m.tryOut(CutModel.Trial.Remove))  // ganzer Song ausgewählt
        m.cursor = 10000; m.setHere(false)
        m.cursor = 20000; m.setHere(true)
        m.nudge(-10); m.nudge(-10)
        assertEquals(19980L, m.to)
        assertEquals("Ende −0:00.020 verschoben", m.note)
        assertEquals(true, m.tryOut(CutModel.Trial.Remove))
        assertEquals("", m.cuts)  // erst zur Probe
        assertEquals(listOf(5000L..10000L, 19980L..24980L), m.trialParts())
        m.apply()
        assertEquals("10000-19980", m.cuts)
        assertEquals(0L..60400L, m.from..m.to)
        m.tap(15000)
        assertEquals(10000L..19980L, m.cut)
        assertEquals(listOf(15000L..60400L), m.listen())  // im Schnitt: das Weggeschnittene ist zu hören
        m.pick(true); m.nudge(1000)
        m.tryOut(CutModel.Trial.Remove); m.apply()
        assertEquals("10000-20980", m.cuts)
        m.undo()
        assertEquals("10000-19980", m.cuts)
        assertEquals(20980L, m.to)
        m.deleteCut()
        assertEquals("", m.cuts)
        while (m.canUndo) m.undo()
        assertEquals("", m.cuts)
        assertEquals(false, m.changed)
    }

    @Test fun zoomBleibtImSong() {
        val m = CutModel("", 60000)
        m.zoom(4f, 0.5f)
        assertEquals(15000.0, m.span, 0.01)
        assertEquals(22500.0, m.start, 0.01)
        m.show(99999.0)
        assertEquals(45000.0, m.start, 0.01)
        m.zoom(0.01f, 0f)
        assertEquals(0.0, m.start, 0.01)
        assertEquals(false, m.zoomed)
        CutModel("", 0).apply { nudge(10); zoom(2f, 0.5f); setHere(true) }  // Länge noch unbekannt
    }
}
