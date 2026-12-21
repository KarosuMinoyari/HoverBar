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
