package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
