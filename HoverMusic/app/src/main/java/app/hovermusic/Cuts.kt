package app.hovermusic

/**
 * Schnitte eines Songs als Text: Arbeitsschritte mit ";" getrennt, je Schritt entfernte Bereiche "von-bis" (ms, bezogen auf die
 * ungeschnittene Datei) mit "," getrennt. Rückgängig = letzten Schritt weglassen. Die Datei selbst bleibt auf dem Handy unverändert.
 */
object Cuts {
    /** Alle entfernten Bereiche, sortiert und ohne Überschneidungen. */
    fun removed(cuts: String): List<LongRange> {
        val all = cuts.split(';', ',').mapNotNull {
            val p = it.split('-')
            val a = p.getOrNull(0)?.toLongOrNull()
            val b = p.getOrNull(1)?.toLongOrNull()
            if (p.size == 2 && a != null && b != null && b > a) a..b else null
        }.sortedBy { it.first }
        val out = ArrayList<LongRange>()
        for (r in all) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last) out[out.lastIndex] = last.first..maxOf(last.last, r.last) else out.add(r)
        }
        return out
    }

    private fun step(cuts: String, ranges: List<LongRange>): String {
        val text = ranges.filter { it.last > it.first }.joinToString(",") { "${it.first}-${it.last}" }
        return if (text.isEmpty()) cuts else if (cuts.isEmpty()) text else "$cuts;$text"
    }

    fun removeSelection(cuts: String, from: Long, to: Long) = step(cuts, listOf(from..to))
    fun keepSelection(cuts: String, from: Long, to: Long, length: Long) = step(cuts, listOf(0L..from, to..length))
    /** Schnitt [old] durch [new] ersetzen; null = löschen. Jeder Schnitt wird dabei ein eigener Schritt. */
    fun change(cuts: String, old: LongRange, new: LongRange?): String =
        (removed(cuts).filter { it != old } + listOfNotNull(new)).filter { it.last > it.first }.sortedBy { it.first }.joinToString(";") { "${it.first}-${it.last}" }

    /** Stelle in der Datei, wenn die Stücke [parts] nacheinander laufen und davon [ms] gespielt sind. */
    fun at(parts: List<LongRange>, ms: Long): Long {
        var rest = ms
        for (p in parts) {
            if (rest <= p.last - p.first) return p.first + rest
            rest -= p.last - p.first
        }
        return parts.lastOrNull()?.last ?: 0
    }

    fun undo(cuts: String) = cuts.substringBeforeLast(';', "")

    /** Was zwischen [from] und [to] übrig bleibt: die Stücke, die nacheinander zu hören sind. */
    fun segments(cuts: String, from: Long, to: Long): List<LongRange> {
        val out = ArrayList<LongRange>()
        var at = from
        for (r in removed(cuts)) {
            if (r.last <= at || r.first >= to) continue
            if (r.first > at) out.add(at..r.first)
            at = r.last
        }
        if (to > at) out.add(at..to)
        return out
    }

    /**
     * MP3 verlustfrei schneiden (ganze Frames, gleich gerundet wie HoverBar). Der ID3-Tag bleibt.
     * null = keine MP3 oder es bliebe fast nichts übrig.
     */
    fun mp3(d: ByteArray, cuts: String): ByteArray? {
        fun b(i: Int) = d[i].toInt() and 0xFF
        var audio = 0
        if (d.size > 10 && String(d, 0, 3, Charsets.ISO_8859_1) == "ID3") {
            val t = ((b(6) and 0x7f) shl 21) or ((b(7) and 0x7f) shl 14) or ((b(8) and 0x7f) shl 7) or (b(9) and 0x7f)
            audio = 10 + t + if (b(5) and 0x10 != 0) 10 else 0
            if (audio > d.size) audio = 0
        }
        val end = if (d.size >= 128 && String(d, d.size - 128, 3, Charsets.ISO_8859_1) == "TAG") d.size - 128 else d.size
        val br1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
        val br2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
        val rates = intArrayOf(44100, 48000, 32000)
        val start = ArrayList<Int>()
        val length = ArrayList<Int>()
        var msPerFrame = 0.0
        var p = audio
        while (p + 4 <= end) {
            val ver = (b(p + 1) shr 3) and 3
            val layer = (b(p + 1) shr 1) and 3
            val bi = b(p + 2) shr 4
            val si = (b(p + 2) shr 2) and 3
            if (b(p) != 0xFF || b(p + 1) and 0xE0 != 0xE0 || ver == 1 || layer != 1 || bi == 0 || bi == 15 || si == 3) {
                p++
                continue
            }
            val m1 = ver == 3
            val sr = rates[si] / if (m1) 1 else if (ver == 2) 2 else 4
            val len = (if (m1) 144 else 72) * (if (m1) br1 else br2)[bi] * 1000 / sr + ((b(p + 2) shr 1) and 1)
            if (len < 24 || p + len > end) break
            // Xing/Info-Kopf (stimmt nach dem Schneiden nicht mehr) weglassen
            val info = start.isEmpty() && String(d, p, minOf(len, 48), Charsets.ISO_8859_1).let { "Xing" in it || "Info" in it }
            if (!info) {
                start.add(p)
                length.add(len)
            }
            msPerFrame = (if (m1) 1152 else 576) * 1000.0 / sr
            p += len
        }
        if (start.isEmpty()) return null
        val drop = BooleanArray(start.size)
        for (r in removed(cuts)) {
            val from = (r.first / msPerFrame + 0.5).toInt().coerceIn(0, start.size)
            val to = (r.last / msPerFrame + 0.5).toInt().coerceIn(0, start.size)
            for (k in from until to) drop[k] = true
        }
        if (drop.count { !it } < 10) return null
        val out = java.io.ByteArrayOutputStream(d.size)
        out.write(d, 0, audio)
        for (k in start.indices) if (!drop[k]) out.write(d, start[k], length[k])
        return out.toByteArray()
    }

    /** Geschnittene Kopie eines Songs; die Quelle bleibt als Original unberührt. */
    fun file(dir: java.io.File, id: String, cuts: String) = java.io.File(dir, "${"$id|$cuts".hashCode().toUInt()}.mp3")

    /** Länge, die noch gespielt wird. */
    fun kept(cuts: String, length: Long) = visible(cuts, length)

    /** Position in der Datei -> Position im geschnittenen Song. */
    fun visible(cuts: String, pos: Long): Long = pos - removed(cuts).sumOf { (minOf(pos, it.last) - it.first).coerceAtLeast(0) }

    /** Position im geschnittenen Song -> Position in der Datei. */
    fun original(cuts: String, pos: Long): Long {
        var p = pos
        for (r in removed(cuts)) if (p >= r.first) p += r.last - r.first
        return p
    }
}
