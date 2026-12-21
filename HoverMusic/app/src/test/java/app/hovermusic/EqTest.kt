package app.hovermusic

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class EqTest {
    private fun rms(rate: Int, freq: Double): Double {
        val f = EqFilter(rate, 1)
        val n = rate / 2
        val s = ShortArray(n) { (sin(2 * PI * freq * it / rate) * 8000).toInt().toShort() }
        f.process(s)
        return sqrt(s.drop(n / 2).sumOf { it.toDouble() * it } / (n / 2))
    }

    @Test
    fun flatLeavesSoundUnchanged() {
        Eq.set(List(Eq.BANDS) { 0 })
        val s = ShortArray(100) { (it * 300 - 15000).toShort() }
        val before = s.copyOf()
        EqFilter(44100, 2).process(s)
        assertArrayEquals(before, s)
    }

    @Test
    fun bassBoostRaisesLowAndKeepsHigh() {
        Eq.set(Eq.PRESETS.first { it.name == "Flat" }.db.toList())
        val lowFlat = rms(48000, 100.0)
        Eq.set(Eq.PRESETS.first { it.name == "Bass Booster" }.db.toList())
        val low = rms(48000, 100.0)
        val high = rms(48000, 10000.0)
        assertTrue("Bass lauter: $low vs $lowFlat", low > lowFlat * 1.3)
        // oben nur die Vorabsenkung gegen Übersteuern (-0,6 × 6 dB)
        assertTrue("Höhen etwa gleich: $high", abs(high - 8000 / sqrt(2.0) * 0.661) < 300)
        Eq.set(List(Eq.BANDS) { 0 })
    }

    @Test
    fun presetsMatchThePc() {
        assertEquals(22, Eq.PRESETS.size)
        assertTrue(Eq.PRESETS.all { it.db.size == Eq.BANDS })
        assertEquals(3, Eq.presetOf(listOf(6, 4, 2, 0, 0, 0, 0, 0)))
        assertEquals(-1, Eq.presetOf(listOf(1, 0, 0, 0, 0, 0, 0, 0)))
    }

    @Test
    fun parseToleratesBrokenText() {
        assertEquals(listOf(1, -2, 0, 0, 0, 0, 0, 0), Eq.parse("1,-2,x"))
        assertEquals(List(8) { 0 }, Eq.parse(""))
    }
}
