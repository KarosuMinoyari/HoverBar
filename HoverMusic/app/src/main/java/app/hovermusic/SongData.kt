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

        /** Titel/Künstler aus der neueren Änderung; Wiedergaben beider Geräte zusammen. */
        fun merge(pc: SongData?, phone: SongData?): SongData? = when {
            pc == null -> phone
            phone == null -> pc
            else -> (if (phone.changed > pc.changed) phone else pc).copy(plays = pc.plays + phone.plays)
        }
    }
}
