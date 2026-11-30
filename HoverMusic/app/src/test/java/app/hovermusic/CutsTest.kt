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
}
