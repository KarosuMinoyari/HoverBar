package app.hovermusic

import android.content.Context

/** Kleine Einstellungen auf dem Handy: gewählter Ordner, Favoriten und zuletzt gespielt (lokal), Zwischenspeicher der Bibliothek. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hovermusic", Context.MODE_PRIVATE)

    var treeUri: String?
        get() = sp.getString("tree", null)
        set(v) { sp.edit().putString("tree", v).apply() }

    var jsonCache: String?
        get() = sp.getString("json", null)
        set(v) { sp.edit().putString("json", v).apply() }

    /** Einrichtung aus dem QR-Code (JSON), bis der Ordner gewählt ist. */
    var setupJson: String?
        get() = sp.getString("setup", null)
        set(v) { sp.edit().putString("setup", v).apply() }

    private fun list(key: String): List<String> = (sp.getString(key, "") ?: "").split('|').filter { it.isNotEmpty() }
    private fun setList(key: String, l: List<String>) { sp.edit().putString(key, l.joinToString("|")).apply() }

    fun favorites(): List<String> = list("favs")
    fun setFavorites(l: List<String>) = setList("favs", l)
    fun recent(): List<String> = list("recent")
    fun setRecent(l: List<String>) = setList("recent", l)

    var ytdlpUpdated: Boolean
        get() = sp.getBoolean("ytdlp_updated", false)
        set(v) { sp.edit().putBoolean("ytdlp_updated", v).apply() }

    /** Aus Playlist-Vorschlägen geladene Songs gleich in diese Playlist legen. */
    var suggestToPlaylist: Boolean
        get() = sp.getBoolean("suggest_to_playlist", true)
        set(v) { sp.edit().putBoolean("suggest_to_playlist", v).apply() }

    /** Schallplatte über dem Sperrbildschirm zeigen, solange Musik läuft. */
    var lockView: Boolean
        get() = sp.getBoolean("lock_view", false)
        set(v) { sp.edit().putBoolean("lock_view", v).apply() }

    /** "Alle Songs": 0 Titel, 1 meistgespielt, 2 neueste zuerst. */
    var sortMode: Int
        get() = sp.getInt("sort_mode", if (sp.getBoolean("sort_plays", false)) 1 else 0)
        set(v) { sp.edit().putInt("sort_mode", v).apply() }

    /** Wiedergaben auf diesem Handy (zählt der Wiedergabedienst). */
    fun plays(id: String): Int = sp.getInt("plays_$id", 0)
    fun addPlay(id: String) { sp.edit().putInt("plays_$id", plays(id) + 1).apply() }
    /** Songs vom Handy, die schon in den Cloud-Ordner kopiert wurden. */
    fun importedDevice(): Set<String> = (sp.getString("imported_dev", "") ?: "").split('|').filter { it.isNotEmpty() }.toSet()
    fun setImportedDevice(v: Set<String>) { sp.edit().putString("imported_dev", v.joinToString("|")).apply() }

    fun setPlays(id: String, n: Int) { sp.edit().putInt("plays_$id", n).apply() }

    /** Auf dem Handy geänderter Titel/Künstler, solange der PC ihn noch nicht übernommen hat; null = nichts offen. */
    fun name(id: String): SongData? = sp.getString("name_$id", null)?.let { SongData.parse(it) }
    fun setName(id: String, d: SongData?) { sp.edit().putString("name_$id", d?.toJson()).apply() }

    /** Song schon mit den Wiedergaben aus einer früheren Installation abgeglichen? null = noch nicht. */
    fun written(id: String): String? = sp.getString("written_$id", null)
    fun setWritten(id: String, v: String) { sp.edit().putString("written_$id", v).apply() }

    /** Ordner, in dem schon eine .nomedia liegt. */
    var hiddenFolder: String?
        get() = sp.getString("hidden_folder", null)
        set(v) { sp.edit().putString("hidden_folder", v).apply() }

    /** Zuletzt geschickter Stand (SongData.list), damit nur Neues in die Cloud geht. */
    var sentPlays: String?
        get() = sp.getString("sent_plays", null)
        set(v) { sp.edit().putString("sent_plays", v).apply() }

    /** Beim ersten Mal die Favoriten vom PC übernehmen. */
    var favoritesSeeded: Boolean
        get() = sp.getBoolean("favs_seeded", false)
        set(v) { sp.edit().putBoolean("favs_seeded", v).apply() }
}
