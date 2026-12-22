package app.hovermusic

import org.json.JSONObject

/**
 * Song-Daten im Ordner des Songs, damit sie zwischen PC und Handy wandern. Jedes Gerät schreibt nur seine eigene Datei
 * (PC: HoverBar.json, Handy: HoverMusic.json), so entstehen in der Cloud keine Konflikt-Kopien. Gelesen wird beides:
 * Wiedergaben werden zusammengezählt, bei Titel und Künstler gewinnt die neuere Änderung ([changed], ms seit 1970, 0 = nie geändert).
 * HoverBar am PC liest dieselbe Form (src/music.cpp, SongDataFile).
 */
data class SongData(val id: String, val title: String, val artist: String, val changed: Long, val plays: Int) {
    fun toJson(): String = JSONObject()
        .put("v", 1).put("id", id).put("title", title).put("artist", artist).put("changed", changed).put("plays", plays)
        .toString(1) + "\n"

    companion object {
        const val PHONE_FILE = "HoverMusic.json"
        const val PC_FILE = "HoverBar.json"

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

        /** Ist die Änderung vom Handy ([mine]) erledigt? Der PC hat sie übernommen ([listed] = Song laut Bibliotheksdatei) oder danach selbst umbenannt ([pc]). */
        fun settled(mine: SongData, listed: Song?, pc: SongData?): Boolean =
            (listed != null && listed.title == mine.title && listed.artist == mine.artist) || (pc != null && pc.changed > mine.changed)

        /** Titel/Künstler aus der neueren Änderung; Wiedergaben beider Geräte zusammen. */
        fun merge(pc: SongData?, phone: SongData?): SongData? = when {
            pc == null -> phone
            phone == null -> pc
            else -> (if (phone.changed > pc.changed) phone else pc).copy(plays = pc.plays + phone.plays)
        }
    }
}
