package app.hovermusic

/**
 * Spotify-Playlist übernehmen wie am PC (Music_ImportCsv): CSV-Export z. B. von Exportify. Je Titel wird ein vorhandener Song
 * genommen, sonst auf YouTube ein Video mit passender Länge (±5 s) gesucht und geladen. Die Tonspur kommt nicht von Spotify.
 */
object SpotifyCsv {
    data class Track(val name: String, val artist: String, val seconds: Int)

    /** CSV mit Anführungszeichen ("" = ein "), Zeilenumbrüche in Feldern erlaubt. */
    fun rows(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        val s = text.removePrefix("\uFEFF")
        while (i < s.length) {
            val c = s[i]
            if (quoted) {
                if (c == '"' && i + 1 < s.length && s[i + 1] == '"') { cell.append('"'); i++ }
                else if (c == '"') quoted = false
                else cell.append(c)
            } else when (c) {
                '"' -> quoted = true
                ',' -> { row.add(cell.toString()); cell.clear() }
                '\r' -> {}
                '\n' -> { row.add(cell.toString()); cell.clear(); rows.add(row); row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    /** Titel der Playlist aus dem Dateinamen ("Mein_Mix.csv" -> "Mein Mix"). */
    fun listName(fileName: String): String =
        fileName.substringAfterLast('/').substringBeforeLast('.').map { if (it == '_' || it < ' ') ' ' else it }.joinToString("").trim().ifEmpty { "Spotify" }

    /** null, wenn die Spalten für Titel und Künstler fehlen. Höchstens 1000 Titel, wie am PC. */
    fun parse(text: String): List<Track>? {
        val r = rows(text)
        if (r.size < 2) return null
        fun column(vararg names: String): Int {
            for (n in names) r[0].indexOfFirst { it.trim().equals(n, ignoreCase = true) }.let { if (it >= 0) return it }
            return -1
        }
        val cName = column("Track Name", "Title", "Song", "Name")
        val cArtist = column("Artist Name(s)", "Artist Name", "Artist")
        val cMs = column("Duration (ms)", "Track Duration (ms)")
        if (cName < 0 || cArtist < 0) return null
        return r.drop(1).mapNotNull { row ->
            fun cell(c: Int) = if (c >= 0) row.getOrNull(c)?.trim().orEmpty() else ""
            val name = cell(cName)
            if (name.isEmpty()) null
            else Track(name, cell(cArtist).replace(';', ','), (cell(cMs).toLongOrNull() ?: 0L).div(1000).toInt())
        }.take(1000)
    }

    /** Schon in der Bibliothek? Gleicher Titel und der erste Künstler steckt im Künstler des Songs. */
    fun match(t: Track, songs: List<Song>): Song? {
        val first = t.artist.substringBefore(',').trim()
        return songs.firstOrNull { it.title.equals(t.name, ignoreCase = true) && it.artist.contains(first, ignoreCase = true) }
    }
}
