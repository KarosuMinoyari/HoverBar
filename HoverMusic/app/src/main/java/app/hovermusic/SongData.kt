package app.hovermusic

import org.json.JSONObject

/**
 * Name und Wiedergaben eines Songs von einem Gerät. Das Handy schickt seine als HoverMusic-Stand.<Zeit>.json in den Cloud-Ordner,
 * HoverBar am PC übernimmt sie in die HoverBar.json der Song-Ordner und nennt den eigenen Stand in der Bibliotheksdatei.
 * Bei Titel und Künstler gewinnt die neuere Änderung ([changed], ms seit 1970, 0 = nie geändert).
 */
data class SongData(val id: String, val title: String, val artist: String, val changed: Long, val plays: Int) {
    fun toJson(): String = JSONObject()
        .put("v", 1).put("id", id).put("title", title).put("artist", artist).put("changed", changed).put("plays", plays)
        .toString()

    companion object {
        fun parse(text: String): SongData? = runCatching {
            val o = JSONObject(text.removePrefix("\uFEFF"))
            SongData(o.getString("id"), o.optString("title"), o.optString("artist"), o.optLong("changed"), o.optInt("plays").coerceAtLeast(0))
        }.getOrNull()

        /** Am Handy geänderte Namen ([name] je Song-ID) über die Bibliothek legen. */
        fun withNames(songs: List<Song>, name: (String) -> SongData?): List<Song> =
            songs.map { s -> name(s.id)?.let { s.copy(title = it.title, artist = it.artist) } ?: s }

        private const val BY_PHONE = "renamedByPhone"  // HoverBar am PC schreibt die Datei ohne diese Marke neu

        /** Namen vom Handy in die Bibliotheksdatei ([text]) eintragen; null, wenn schon alles stimmt. */
        fun renameInLibrary(text: String, name: (String) -> SongData?): String? {
            val root = JSONObject(text)
            val songs = root.optJSONArray("songs") ?: return null
            var changed = false
            for (i in 0 until songs.length()) {
                val o = songs.getJSONObject(i)
                val n = name(o.getString("id")) ?: continue
                if (o.optString("title") == n.title && o.optString("artist") == n.artist) continue
                o.put("title", n.title).put("artist", n.artist).put(BY_PHONE, true)
                changed = true
            }
            return if (changed) root.toString(1) + "\n" else null
        }

        /** Songs, deren Namen das Handy eingetragen und der PC noch nicht bestätigt hat. */
        fun renamedInLibrary(text: String): Set<String> {
            val songs = JSONObject(text).optJSONArray("songs") ?: return emptySet()
            return (0 until songs.length()).map { songs.getJSONObject(it) }.filter { it.optBoolean(BY_PHONE) }.map { it.getString("id") }.toSet()
        }

        /** Stand laut Bibliotheksdatei je Song-ID. */
        fun fromLibrary(text: String): Map<String, SongData> {
            val songs = JSONObject(text).optJSONArray("songs") ?: return emptyMap()
            return (0 until songs.length()).mapNotNull { parse(songs.getJSONObject(it).toString()) }.associateBy { it.id }
        }

        /** Inhalt von HoverMusic-Stand: PC liest "data" (src/music.cpp, ImportPhonePlays). */
        fun list(all: List<SongData>): String = all.joinToString(",\n", "{\"data\":[\n", "\n]}\n") { it.toJson() }

        /**
         * Ist die Änderung vom Handy ([mine]) erledigt? Der PC ([pc] = Stand laut Bibliotheksdatei) hat sie übernommen oder danach selbst
         * umbenannt. [byPhone]: den Namen dort hat das Handy selbst eingetragen.
         */
        fun settled(mine: SongData, pc: SongData, byPhone: Boolean): Boolean =
            (!byPhone && pc.title == mine.title && pc.artist == mine.artist) || pc.changed > mine.changed
    }
}
