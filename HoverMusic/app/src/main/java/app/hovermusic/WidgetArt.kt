package app.hovermusic

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min

data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
}

/**
 * Zeichnet die einzelnen Bilder der beiden großen Widgets (Schallplatte und Boxen); angeordnet werden sie in widget_vinyl.xml und widget_boxes.xml.
 * [d] = Kantenlänge der Platte in Pixeln: nur die Schärfe, gezeigt wird in der Größe, die das Widget gerade hat.
 */
class WidgetArt(private val d: Float, private val style: WidgetStyle) {
    private companion object {  // Maße als Anteil der Plattenhöhe
        const val GAP = 0.133f  // halbe Lücke zwischen den beiden Notensystemen; darin liegen Vor und Zurück
        const val LINE = 0.0455f  // Abstand zweier Notenlinien
        const val PERIOD = 2.5f  // so breit, dann wiederholen sich die Noten
        const val PERIODS = 6  // wie in anim/widget_travel.xml
    }

    private val ink = style.hex[WidgetStyle.INK]

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun stroke(color: Int, width: Float) = fill(color).apply { this.style = Paint.Style.STROKE; strokeWidth = width }
    private fun alpha(color: Int, a: Int) = (color and 0xFFFFFF) or (a shl 24)
    private fun bitmap(w: Float, h: Float) = Bitmap.createBitmap(max(1, w.toInt()), max(1, h.toInt()), Bitmap.Config.ARGB_8888)
    private fun Canvas.round(b: Box, r: Float, p: Paint) = drawRoundRect(b.l, b.t, b.r, b.b, r, r, p)

    /** Leichter Glanz: oben heller als unten. */
    private fun glossy(color: Int, b: Box): Paint {
        fun mix(to: Int, part: Float): Int {
            fun ch(s: Int) = ((color shr s and 255) * (1 - part) + to * part).toInt() shl s
            return 0xFF000000.toInt() or ch(16) or ch(8) or ch(0)
        }
        return fill(color).apply { shader = LinearGradient(b.l, b.t, b.r, b.b, mix(255, 0.22f), mix(0, 0.22f), Shader.TileMode.CLAMP) }
    }

    /** Die beiden Notensysteme; überall gleich, darf also in die Breite gezogen werden. */
    fun staff(): Bitmap = bitmap(8f, d).also {
        val c = Canvas(it)
        val lines = stroke(alpha(ink, 170), max(1f, d * 0.0085f))
        for (i in 0..4) for (y in listOf(-1, 1).map { s -> d / 2 + s * d * (GAP + i * LINE) }) c.drawLine(0f, y, 8f, y, lines)
    }

    /** Schlussstrich: dünn, dann dick. */
    fun bar(): Bitmap = bitmap(32f, d).also {
        val half = d * (GAP + 4 * LINE + 0.004f)
        Canvas(it).drawRect(8f, d / 2 - half, 13f, d / 2 + half, fill(ink))
        Canvas(it).drawRect(20f, d / 2 - half, 32f, d / 2 + half, fill(ink))
    }

    /** Gleiche Abschnitte nebeneinander: um einen verschoben sieht es wieder gleich aus. Gröber gezeichnet, weil sehr breit. */
    fun strip(): Bitmap {
        val h = min(220f, d / 2)
        val out = bitmap(h * PERIOD * PERIODS, h)
        val c = Canvas(out)
        repeat(PERIODS) {
            notes(c, h)
            c.translate(h * PERIOD, 0f)
        }
        return out
    }

    private fun notes(c: Canvas, h: Float) {
        val s = h * LINE
        val mid = h / 2
        val soft = alpha(ink, 165)  // zurückhaltend, damit die Symbole darüber lesbar bleiben
        val p = fill(soft)
        val stem = stroke(soft, max(1f, s * 0.16f))
        fun head(x: Float, y: Float) {
            c.save()
            c.rotate(-20f, x, y)
            c.drawOval(x - s * 0.66f, y - s * 0.46f, x + s * 0.66f, y + s * 0.46f, p)
            c.restore()
        }
        // Stelle (Anteil der Breite), Höhe in halben Linienabständen über der Mittellinie des Systems, oberes System?, Art
        for (n in listOf(
            Note(0.05f, -1, true, 1), Note(0.12f, 0, false, 0), Note(0.24f, -2, true, 2), Note(0.34f, 1, false, 1),
            Note(0.46f, 1, true, 0), Note(0.55f, -2, false, 2), Note(0.68f, 2, true, 1), Note(0.78f, -1, false, 0), Note(0.86f, -3, true, 2),
        )) {
            val x = n.at * h * PERIOD
            val y = mid + (if (n.upper) -1 else 1) * (h * GAP + 2 * s) - n.step * s / 2
            val up = if (n.step > 0) -1 else 1  // hohe Noten: Hals nach unten
            val sx = x + up * s * 0.58f
            val ey = y - up * 3 * s
            head(x, y)
            c.drawLine(sx, y, sx, ey, stem)
            if (n.kind == 1) c.drawPath(Path().apply {  // Achtel: Fähnchen
                moveTo(sx, ey); lineTo(sx + s * 0.9f, ey + up * s * 1.1f); lineTo(sx + s * 0.75f, ey + up * s * 1.6f); lineTo(sx, ey + up * s * 0.7f); close()
            }, p)
            if (n.kind == 2) {  // zwei Achtel mit Balken
                val x2 = x + s * 2.4f
                head(x2, y - s / 2)
                c.drawLine(sx + s * 2.4f, y - s / 2, sx + s * 2.4f, ey - s / 2, stem)
                c.drawPath(Path().apply {
                    moveTo(sx, ey); lineTo(sx + s * 2.4f, ey - s / 2); lineTo(sx + s * 2.4f, ey - s / 2 + up * s * 0.5f); lineTo(sx, ey + up * s * 0.5f); close()
                }, p)
            }
        }
    }

    private class Note(val at: Float, val step: Int, val upper: Boolean, val kind: Int)

    /** Schallplatte mit dem Cover in der Mitte. */
    fun disc(cover: Bitmap?): Bitmap {
        val out = bitmap(d, d)
        val c = Canvas(out)
        val m = d / 2
        c.drawCircle(m, m, m, fill(0xFF0D0D11.toInt()))
        for (i in 0..8) c.drawCircle(m, m, m * (0.68f + i * 0.035f), stroke(if (i % 3 == 0) 0x40FFFFFF else 0x1CFFFFFF, max(1f, d * 0.004f)))
        val label = m * 0.64f
        picture(c, Box(m - label, m - label, m + label, m + label), cover, label)
        c.drawCircle(m, m, label, stroke(0x66FFFFFF, max(1f, d * 0.008f)))
        c.drawCircle(m, m, d * 0.035f, fill(0xFF0D0D11.toInt()))
        c.drawCircle(m, m, d * 0.035f, stroke(0x99FFFFFF.toInt(), max(1f, d * 0.006f)))
        return out
    }

    private fun picture(c: Canvas, b: Box, cover: Bitmap?, radius: Float) {
        val p = if (cover == null) glossy(style.hex[WidgetStyle.PLAY], b) else Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(b.w / cover.width, b.h / cover.height); postTranslate(b.l, b.t) })
            }
        }
        c.round(b, radius, p)
        if (cover != null) return
        // ohne Cover: eine Note
        val u = b.w * 0.1f
        val white = fill(0xCCFFFFFF.toInt())
        for (x in listOf(b.cx - 1.6f * u, b.cx + 1.2f * u)) {
            c.drawOval(x - u, b.cy + u, x + u, b.cy + 2.5f * u, white)
            c.drawRect(x + 0.6f * u, b.cy - 2.2f * u, x + u, b.cy + 1.75f * u, white)
        }
        c.drawRect(b.cx - u, b.cy - 2.6f * u, b.cx + 2.2f * u, b.cy - 1.7f * u, white)
    }

    /** Abgerundetes Cover für die Boxen. */
    fun square(cover: Bitmap?): Bitmap = bitmap(d, d).also { picture(Canvas(it), Box(0f, 0f, d, d), cover, d * 0.16f) }

    /** Glanz über der Platte: steht still, während sie sich dreht. */
    fun shine(): Bitmap = bitmap(d, d).also {
        val m = d / 2
        for (dir in listOf(1f, -1f)) Canvas(it).drawCircle(m, m, m, fill(-1).apply {
            shader = LinearGradient(m, m, m + dir * d * 0.36f, m - dir * d * 0.36f, 0, 0x38FFFFFF, Shader.TileMode.CLAMP)
        })
    }

    /** Vor (1) und Zurück (-1): unter dem Kreis voll, nach außen ins Durchsichtige, etwas dünner als die Lücke zwischen den Systemen. */
    fun fade(dir: Int): Bitmap = bitmap(160f, d).also {
        val color = style.hex[if (dir > 0) WidgetStyle.NEXT else WidgetStyle.PREV]
        val from = if (dir > 0) 0f else 160f
        val thin = d * GAP * 0.84f
        Canvas(it).drawRect(0f, d / 2 - thin, 160f, d / 2 + thin, fill(color).apply {
            shader = LinearGradient(from + dir * 64f, 0f, from + dir * 160f, 0f, color, alpha(color, 0), Shader.TileMode.CLAMP)
        })
    }

    /** Runder Start/Stopp-Knopf, 70 % der Platte; das Bild ist so hoch wie sie. */
    fun play(playing: Boolean): Bitmap = bitmap(d * 0.7f, d).also {
        val c = Canvas(it)
        c.translate(0f, d * 0.15f)
        val m = d * 0.35f
        val u = d * 0.008f
        val r = m - 3 * u
        val color = style.hex[WidgetStyle.PLAY]
        val b = Box(m - r, m - r, m + r, m + r)
        for (i in 1..3) c.drawCircle(m, m, r + i * u, fill(0x22000000))
        c.drawCircle(m, m, r, glossy(color, b))
        c.drawCircle(m, m, r - u, stroke(0x55FFFFFF, 1.5f * u))
        playIcon(c, b, playing, WidgetStyle.contentColor(color))
    }

    /** Symbol für Vor (1) und Zurück (-1) auf dem Farbverlauf. */
    fun skipOnFade(dir: Int): Bitmap = bitmap(d * 0.26f, d).also {
        val c = Canvas(it)
        val size = d * GAP * 1.05f
        skip(c, d * 0.13f + d * 0.008f, d / 2 + d * 0.008f, size, dir, 0x88000000.toInt())
        skip(c, d * 0.13f, d / 2, size, dir, WidgetStyle.contentColor(style.hex[if (dir > 0) WidgetStyle.NEXT else WidgetStyle.PREV]))
    }

    /** Symbol in einer Box: Vor (1), Zurück (-1) oder Start/Stopp (0). */
    fun boxIcon(dir: Int, playing: Boolean): Bitmap = bitmap(d / 2, d / 2).also {
        val b = Box(0f, 0f, d / 2, d / 2)
        val color = WidgetStyle.contentColor(style.hex[if (dir > 0) WidgetStyle.NEXT else if (dir < 0) WidgetStyle.PREV else WidgetStyle.PLAY])
        if (dir == 0) playIcon(Canvas(it), b, playing, color) else skip(Canvas(it), b.cx, b.cy, b.w * 0.5f, dir, color)
    }

    private fun playIcon(c: Canvas, b: Box, playing: Boolean, color: Int) {
        val u = min(b.w, b.h) * 0.22f
        val p = fill(color)
        if (playing) for (x in listOf(b.cx - u * 0.55f, b.cx + u * 0.55f)) c.drawRoundRect(x - u * 0.3f, b.cy - u, x + u * 0.3f, b.cy + u, u * 0.2f, u * 0.2f, p)
        else c.drawPath(Path().apply { moveTo(b.cx - u * 0.65f, b.cy - u); lineTo(b.cx + u, b.cy); lineTo(b.cx - u * 0.65f, b.cy + u); close() }, p)
    }

    /** Dreieck mit Strich; dir 1 = vor, -1 = zurück. */
    private fun skip(c: Canvas, x: Float, y: Float, size: Float, dir: Int, color: Int) {
        val h = size / 2
        val p = fill(color)
        c.drawPath(Path().apply { moveTo(x - dir * h, y - h); lineTo(x + dir * h * 0.6f, y); lineTo(x - dir * h, y + h); close() }, p)
        c.drawRect(min(x + dir * h * 0.65f, x + dir * h), y - h, max(x + dir * h * 0.65f, x + dir * h), y + h, p)
    }
}
