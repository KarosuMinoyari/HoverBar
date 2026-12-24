package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTest {
    @Test fun lesbareSchrift() {
        assertEquals(0xFF14141A.toInt(), WidgetStyle.contentColor(0xFFF5F5F8.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), WidgetStyle.contentColor(0xFF191922.toInt()))
    }

    @Test fun hexcode() {
        assertEquals(0xFF4C8DFF.toInt(), WidgetStyle.parseHex("#4C8DFF"))
        assertEquals(0xFF4C8DFF.toInt(), WidgetStyle.parseHex(" 4c8dff "))
        for (s in listOf("", "#", "#FFF", "-00001", "#GG0000", "#4C8DFF0")) assertNull(s, WidgetStyle.parseHex(s))
    }

    @Test fun aufteilung() {
        for (vinyl in listOf(true, false)) for (w in listOf(180f, 215f, 250f, 320f, 360f, 700f)) for (h in listOf(70f, 100f, 110f, 180f, 260f, 500f)) {
            val g = WidgetGeo(w, h, 1f, vinyl)
            val name = "$vinyl $w x $h"
            for (b in listOf(g.cover, g.play, g.prev, g.next, g.text)) {
                assertTrue(name, b.l >= 0 && b.t >= 0 && b.r <= w && b.b <= h)
                assertTrue(name, b.w > 0 && b.h > 0)
            }
            for (b in listOf(g.prev, g.next)) assertTrue(name, b.w > 29.9f && b.h > 29.9f)
            if (!vinyl && w >= 250 && h >= 100) for (b in listOf(g.play, g.prev, g.next)) assertTrue(name, b.w > 43.9f && b.h > 43.9f)
            for (b in listOf(g.play, g.prev, g.next)) assertTrue(name, b.l >= g.cover.r && b.b <= g.text.t)
            if (vinyl) {
                assertTrue(name, g.prev.r <= g.play.l && g.next.l >= g.play.r)
                assertEquals(name, 0.7f, g.play.w / g.cover.w, 0.01f)
                assertTrue(name, g.play.h > 2 * (g.gap + 4 * g.line) && g.play.h < g.cover.h)  // über die Linien hinaus, kleiner als die Platte
            }
        }
    }
}
