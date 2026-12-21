package app.hovermusic

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Songtext von lrclib.net, wie HoverBar am PC: erst genaue Abfrage (Titel + Künstler + Länge), dann freie Suche.
 * Übertragen werden nur Titel, Künstler und Länge.
 */
object LrcLib {
    /** YouTube-Titel bereinigen: Klammern, "| …", "feat. …" weg (wie CleanTitle am PC). */
    fun cleanTitle(t: String): String {
        var s = t
        for ((o, c) in listOf('(' to ')', '[' to ']')) {
            while (true) {
                val p = s.indexOf(o)
                if (p < 0) break
                val q = s.indexOf(c, p)
                s = if (q < 0) s.substring(0, p) else s.removeRange(p, q + 1)
            }
        }
        for (cut in listOf(" | ", " ft. ", " feat. ", " ft ", " feat ")) {
            val p = s.indexOf(cut)
            if (p >= 0) s = s.substring(0, p)
        }
        return s.trimEnd(' ', '-').trimStart(' ')
    }

    /** Titel und Künstler für die Suche: "Künstler - Titel" aufteilen, von mehreren Künstlern nur den ersten. */
    fun query(title: String, artist: String): Pair<String, String> {
        var t = cleanTitle(title)
        var a = artist
        val dash = t.indexOf(" - ")
        if (dash >= 0) {
            a = t.substring(0, dash)
            t = cleanTitle(t.substring(dash + 3))
        }
        for (sep in listOf(", ", " & ", " x ", " X ", " feat", " ft.", " und ", " and ")) {
            val q = a.indexOf(sep)
            if (q > 0) a = a.substring(0, q)
        }
        return t to a
    }

    private class Hit(val synced: String, val plain: String, val instrumental: Boolean, val duration: Double)

    private fun hit(o: JSONObject) = Hit(
        o.optString("syncedLyrics").takeIf { o.has("syncedLyrics") && !o.isNull("syncedLyrics") } ?: "",
        o.optString("plainLyrics").takeIf { o.has("plainLyrics") && !o.isNull("plainLyrics") } ?: "",
        o.optBoolean("instrumental"),
        if (o.has("duration") && !o.isNull("duration")) o.optDouble("duration", -1.0) else -1.0,
    )

    /**
     * Wählt aus den Antworten den Text: [exact] = Antwort von /api/get (oder null), [searches] = Antworten der freien Suche
     * (erst Titel + Künstler, dann nur Titel). Synchronisierter Text geht vor; bei der Suche zuerst Treffer mit passender Länge (±4 s).
     */
    internal fun choose(exact: String?, searches: List<String>, duration: Int): String {
        var synced = ""
        var plain = ""
        var instrumental = false
        fun take(h: Hit) {
            if (h.synced.isNotEmpty() && synced.isEmpty()) synced = h.synced
            if (h.plain.isNotEmpty() && plain.isEmpty()) plain = h.plain
            if (h.instrumental) instrumental = true
        }
        exact?.let { runCatching { JSONObject(it) }.getOrNull()?.takeIf { o -> o.has("id") }?.let { o -> take(hit(o)) } }
        searches.forEachIndexed { attempt, json ->
            if (synced.isNotEmpty() || plain.isNotEmpty()) return@forEachIndexed
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return@forEachIndexed
            val hits = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { hit(it) }
            for (pass in 0 until if (attempt == 0) 2 else 1) {  // nur beim ersten Versuch notfalls auch mit anderer Länge
                if (synced.isNotEmpty()) break
                for (h in hits) {
                    if (pass == 0 && duration > 0 && (h.duration < 0 || abs(h.duration - duration) > 4)) continue
                    take(h)
                    if (synced.isNotEmpty()) break
                }
            }
        }
        return synced.ifEmpty { plain }.ifEmpty { if (instrumental) "♪ Instrumental" else "" }
    }

    private fun get(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "HoverMusic (https://github.com/KarosuMinoyari/HoverBar)")
        try {
            if (c.responseCode != 200) null else c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Text im LRC-Format oder "" (nichts gefunden). Blockiert: nur im Hintergrund aufrufen. */
    fun find(title: String, artist: String, durationSec: Int): String {
        val (t, a) = query(title, artist)
        if (t.isEmpty()) return ""
        val exact = if (a.isNotEmpty()) get(
            "https://lrclib.net/api/get?track_name=${enc(t)}&artist_name=${enc(a)}" + if (durationSec > 0) "&duration=$durationSec" else "",
        ) else null
        val exactText = exact?.let { choose(it, emptyList(), durationSec) }.orEmpty()
        if (exactText.isNotEmpty() && !exactText.startsWith("♪")) return exactText
        val searches = ArrayList<String>()
        searches.add(get("https://lrclib.net/api/search?q=" + enc(if (a.isNotEmpty()) "$t $a" else t)) ?: "[]")
        val first = choose(exact, searches, durationSec)
        if (first.isNotEmpty() || a.isEmpty() || durationSec <= 0) return first
        searches.add(get("https://lrclib.net/api/search?q=" + enc(t)) ?: "[]")
        return choose(exact, searches, durationSec)
    }
}
