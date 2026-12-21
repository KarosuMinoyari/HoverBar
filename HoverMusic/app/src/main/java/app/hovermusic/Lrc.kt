package app.hovermusic

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** Index der aktuell gesungenen Zeile (-1 vor der ersten oder ohne Zeitstempel). */
    fun indexAt(posMs: Long): Int {
        if (!synced) return -1
        var k = -1
        for (i in lines.indices) if (lines[i].timeMs <= posMs + 150) k = i else break
        return k
    }

    companion object {
        val EMPTY = Lyrics(emptyList(), false)

        /** LRC-Text zerlegen: "[mm:ss.xx] Text"; Zeilen ohne Zeitstempel bleiben als einfacher Text. */
        fun parse(text: String): Lyrics {
            val timed = ArrayList<LyricLine>()
            val plain = ArrayList<LyricLine>()
            val stamp = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
            for (raw in text.lineSequence()) {
                val line = raw.trimEnd()
                val stamps = stamp.findAll(line).toList()
                if (stamps.isNotEmpty()) {
                    val body = line.substring(stamps.last().range.last + 1).trim()
                    for (m in stamps) {
                        val ms = (m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].toDouble() * 1000).toLong())
                        timed.add(LyricLine(ms, body))
                    }
                } else if (line.isNotEmpty() && !line.startsWith("[")) {
                    plain.add(LyricLine(-1, line))
                }
            }
            return if (timed.isNotEmpty()) Lyrics(timed.sortedBy { it.timeMs }, true) else Lyrics(plain, false)
        }

        private val FIRST = Regex("""^\s*\[(\d+):(\d+(?:\.\d+)?)]""")
        private val STAMPS = Regex("""^\s*(?:\[\d+:\d+(?:\.\d+)?])+""")

        /** Für den LRC-Editor: je Zeile die erste Zeit (oder null) und der Text; Kopfzeilen wie [ar:…] fallen weg. */
        fun forEdit(text: String): List<Pair<Long?, String>> = text.lineSequence().map { it.trimEnd('\r') }.mapNotNull { line ->
            val m = FIRST.find(line)
            when {
                m != null -> (m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].toDouble() * 1000).toLong()) to
                    line.substring(STAMPS.find(line)!!.range.last + 1).trim()
                line.trimStart().startsWith("[") && line.trimEnd().endsWith("]") -> null
                else -> null to line.trim()
            }
        }.toList().dropLastWhile { it.first == null && it.second.isEmpty() }

        /** "[mm:ss.xx]Text" je Zeile; Zeilen ohne Zeit bleiben einfacher Text. */
        fun toLrc(lines: List<Pair<Long?, String>>): String = lines.joinToString("\n") { (t, text) ->
            if (t == null) text else "[%02d:%02d.%02d]%s".format(java.util.Locale.ROOT, t / 60_000, t / 1000 % 60, t % 1000 / 10, text)
        } + "\n"
    }
}
