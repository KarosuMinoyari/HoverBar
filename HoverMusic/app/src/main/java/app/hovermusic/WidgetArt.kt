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

/** Wo im Widget was liegt, in Pixeln. [dp] = Pixel pro dp. */
class WidgetGeo(val w: Float, val h: Float, val dp: Float, val vinyl: Boolean) {
    private val pad = min(8 * dp, h * 0.07f)
    val text = Box(pad, h - pad - max(min(24 * dp, h * 0.28f), h * 0.2f), w - pad, h - pad)
    private val top = Box(pad, pad, w - pad, text.t - pad * 0.75f)
    // Das Cover gibt in schmalen Widgets nach: neben dem Kreis bleiben je 36 dp, Boxen sind ab 250 dp Breite mindestens 44 dp breit
    private val d = minOf(top.h, top.w * 0.46f, if (vinyl) (top.w - 74 * dp) / 1.7f else top.w - 3 * 8 * dp - 3.4f * min(44 * dp, top.w * 0.188f))
    val cover = Box(pad, top.cy - d / 2, pad + d, top.cy + d / 2)
    val play: Box
    val prev: Box
    val next: Box

    /** Halbe Lücke zwischen den beiden Notensystemen; darin liegen Vor und Zurück. */
    val gap = d * 0.35f * 0.38f
    /** Abstand zweier Notenlinien; beide Systeme zusammen reichen fast so hoch wie der Kreis. */
    val line = (d * 0.35f * 0.9f - gap) / 4
    val staffEnd = w - pad - 2 * dp
    /** Hier wandern die Noten: ab der Plattenmitte bis zum Schlussstrich, mit Platz für die Hälse. */
    val notes = Box(cover.cx, top.cy - gap - 6 * line, staffEnd - 5 * dp, top.cy + gap + 6 * line)

    init {
        if (vinyl) {
            val r = d * 0.35f
            val cx = (cover.r + staffEnd) / 2
            play = Box(cx - r, top.cy - r, cx + r, top.cy + r)
            next = Box(play.r, cover.t, w - pad, cover.b)
            prev = Box(cover.r, cover.t, play.l, cover.b)
        } else {
            val gap = 8 * dp
            val unit = (w - pad - cover.r - 3 * gap) / 3.4f
            val half = max(d * 0.72f, min(48 * dp, top.h)) / 2
            fun box(l: Float, width: Float) = Box(l, top.cy - half, l + width, top.cy + half)
            prev = box(cover.r + gap, unit)
            play = box(prev.r + gap, unit * 1.4f)
            next = box(play.r + gap, unit)
        }
    }
}

/** Zeichnet die Bilder der beiden großen Widgets (Schallplatte und Boxen). */
class WidgetArt(private val g: WidgetGeo, private val style: WidgetStyle) {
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

    /** Alles unter Platte und Noten. [still]: Noten stehen fest im Bild (pausiert). */
    fun base(cover: Bitmap?, still: Boolean): Bitmap {
        val out = bitmap(g.w, g.h)
        val c = Canvas(out)
        if (style.filled) c.round(Box(0f, 0f, g.w, g.h), 22 * g.dp, fill(style.hex[WidgetStyle.BACK]))
        if (g.vinyl) {
            val cy = g.play.cy
            val s = g.line
            val lines = stroke(alpha(ink, 170), max(1f, 1.1f * g.dp))
            for (i in 0..4) for (y in listOf(cy - g.gap - i * s, cy + g.gap + i * s)) c.drawLine(g.cover.cx, y, g.staffEnd, y, lines)
            val half = g.gap + 4 * s
            // Schlussstrich: dünn, dann dick
            c.drawRect(g.staffEnd - 6 * g.dp, cy - half, g.staffEnd - 4.8f * g.dp, cy + half, fill(ink))
            c.drawRect(g.staffEnd - 3 * g.dp, cy - half, g.staffEnd, cy + half, fill(ink))
            if (still) {
                c.save()
                c.translate(g.notes.l, g.notes.t)
                notes(c)
                c.restore()
            }
        } else picture(c, g.cover, cover, g.cover.w * 0.16f)
        c.round(g.text, 10 * g.dp, fill(alpha(ink, 34)))
        c.round(g.text, 10 * g.dp, stroke(alpha(ink, 90), g.dp))
        return out
    }

    /** Zwei gleiche Abschnitte nebeneinander: um einen verschoben sieht es wieder gleich aus. */
    fun strip(): Bitmap {
        val out = bitmap(2 * g.notes.w, g.notes.h)
        val c = Canvas(out)
        notes(c)
        c.translate(g.notes.w, 0f)
        notes(c)
        return out
    }

    private fun notes(c: Canvas) {
        val s = g.line
        val mid = g.notes.h / 2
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
            val x = n.at * g.notes.w
            val y = mid + (if (n.upper) -1 else 1) * (g.gap + 2 * s) - n.step * s / 2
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
        val d = g.cover.w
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

    /** Alles über der Platte: Glanz, Knöpfe und Symbole. */
    fun front(playing: Boolean): Bitmap {
        val out = bitmap(g.w, g.h)
        val c = Canvas(out)
        val dp = g.dp
        val play = style.hex[WidgetStyle.PLAY]
        if (g.vinyl) {
            val b = g.cover
            for (dir in listOf(1f, -1f)) c.drawCircle(b.cx, b.cy, b.w / 2, fill(-1).apply {  // steht still, während sich die Platte dreht
                shader = LinearGradient(b.cx, b.cy, b.cx + dir * b.w * 0.36f, b.cy - dir * b.w * 0.36f, 0, 0x38FFFFFF, Shader.TileMode.CLAMP)
            })
            val r = g.play.w / 2
            // Vor und Zurück: vom Kreis aus ins Durchsichtige, etwas dünner als die Lücke zwischen den Systemen
            val thin = g.gap * 0.84f
            for ((i, end) in listOf(WidgetStyle.PREV to g.cover.r, WidgetStyle.NEXT to g.staffEnd - 6 * dp)) {
                val color = style.hex[i]
                val p = fill(color).apply { shader = LinearGradient(if (end < g.play.cx) g.play.l else g.play.r, 0f, end, 0f, color, alpha(color, 0), Shader.TileMode.CLAMP) }
                c.drawRect(min(g.play.cx, end), g.play.cy - thin, max(g.play.cx, end), g.play.cy + thin, p)
            }
            for (i in 1..3) c.drawCircle(g.play.cx, g.play.cy + dp, r + i * dp, fill(0x22000000))
            c.drawCircle(g.play.cx, g.play.cy, r, glossy(play, g.play))
            c.drawCircle(g.play.cx, g.play.cy, r - dp, stroke(0x55FFFFFF, 1.5f * dp))
            for ((dir, x) in listOf(1 to (g.play.r + g.staffEnd - 6 * dp) / 2, -1 to (g.cover.r + g.play.l) / 2)) {
                skip(c, x + dp, g.play.cy + dp, 1.25f * thin, dir, 0x88000000.toInt())
                skip(c, x, g.play.cy, 1.25f * thin, dir, WidgetStyle.contentColor(style.hex[if (dir > 0) WidgetStyle.NEXT else WidgetStyle.PREV]))
            }
        } else for ((b, i) in listOf(g.prev to WidgetStyle.PREV, g.play to WidgetStyle.PLAY, g.next to WidgetStyle.NEXT)) {
            val color = style.hex[i]
            val r = min(20 * dp, b.w * 0.35f)
            c.round(b, r, glossy(color, b))
            c.round(b, r, stroke(0x40FFFFFF, dp))
            if (i != WidgetStyle.PLAY) skip(c, b.cx, b.cy, min(b.w, b.h) * 0.5f, if (i == WidgetStyle.NEXT) 1 else -1, WidgetStyle.contentColor(color))
        }
        playIcon(c, g.play, playing, WidgetStyle.contentColor(play))
        return out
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
