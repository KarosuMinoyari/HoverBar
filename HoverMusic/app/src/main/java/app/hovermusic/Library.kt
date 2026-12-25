package app.hovermusic

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONObject

/** Ein Song aus HoverBar-Bibliothek.json. Die Uris zeigen auf die Dateien im gewählten Cloud-Ordner. */
data class Song(
    val id: String,
    val file: String,
    val title: String,
    val artist: String,
    val durationSec: Int,
    val uri: Uri?,
    val coverUri: Uri?,
    val lyricsUri: Uri?,
    val pcPlays: Int = 0,
    val phonePlays: Int = 0,  // Wiedergaben am Handy, wie der PC sie kennt (nach einer Neuinstallation)
    val cuts: String = "",  // Schnitte vom Handy (siehe Cuts), die der PC noch nicht übernommen hat
) {
    /** PC-Songs schneidet HoverBar, und das geht nur bei MP3. */
    val canCut get() = uri != null && (id.startsWith("yt:") || file.endsWith(".mp3", ignoreCase = true))
}

data class Playlist(val name: String, val songIds: List<String>)

data class Library(
    val songs: List<Song>,
    val playlists: List<Playlist>,
    val pcFavorites: List<String>,
    val updated: String,
) {
    val byId: Map<String, Song> = songs.associateBy { it.id }
}

/** Suche in der eigenen Bibliothek: jedes Wort muss in Titel oder Künstler vorkommen (Groß-/Kleinschreibung egal). */
fun searchSongs(songs: List<Song>, query: String): List<Song> {
    val words = query.lowercase().split(' ', '-').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return songs.filter { s ->
        val hay = (s.title + " " + s.artist).lowercase()
        words.all { it in hay }
    }
}

/** Liest die Bibliotheksdatei, die HoverBar (PC) in den Cloud-Ordner schreibt, und ordnet die Dateien den Songs zu. */
object LibraryLoader {
    const val FILE_NAME = "HoverBar-Bibliothek.json"

    /** [partial]: noch am Hochladen; Öffnen würde bei MEGA einen zweiten Upload auslösen. */
    class Child(val name: String, val docId: String, val isDir: Boolean, val partial: Boolean)

    internal fun children(cr: ContentResolver, tree: Uri, parentDocId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        // Cloud-Anbieter liefern einen noch nicht geladenen Ordner erst leer oder halb (EXTRA_LOADING): bis zu 10 s nachfragen.
        // MEGA meldet einen schon bekannten Ordner beim ersten Mal leer und ohne EXTRA_LOADING: leere Ordner 1 s lang nachfragen.
        var out = ArrayList<Child>()
        for (attempt in 0 until 28) {
            out = ArrayList()
            var loading = false
            cr.query(
                uri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_FLAGS,
                ),
                null, null, null,
            )?.use { c ->
                loading = c.extras?.getBoolean(DocumentsContract.EXTRA_LOADING) == true
                while (c.moveToNext()) {
                    out.add(Child(c.getString(1) ?: "", c.getString(0), c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, c.getInt(3) and DocumentsContract.Document.FLAG_PARTIAL != 0))
                }
            }
            if (!loading && (out.isNotEmpty() || attempt >= 10)) break
            Thread.sleep(if (attempt < 10) 100 else 500)
        }
        return out
    }

    /** [stamp]: Zeitstempel der gelesenen Bibliotheksdatei, 0 = die ohne Zeitstempel (HoverBar vor 1.9.1). */
    class Loaded(val library: Library, val rawJson: String, val folderId: String, val stamp: Long)

    /** Neueste Bibliotheksdatei im Ordner; ohne Zeitstempel im Namen nur, wenn es keine andere gibt. */
    private fun libraryFile(kids: List<Child>): Child? {
        val files = kids.filter { !it.isDir && (!it.partial || Edits.sent.containsKey(it.name)) }
        return files.filter { Edits.stamp(it.name, Edits.LIBRARY, "json") > 0 }.maxByOrNull { it.name } ?: files.firstOrNull { it.name == FILE_NAME }
    }

    /** Lädt die Bibliothek aus dem gewählten Ordner. Wirft eine Exception mit verständlicher Meldung. */
    fun load(ctx: Context, tree: Uri): Loaded {
        val cr = ctx.contentResolver
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        var baseId = rootId
        var kids = children(cr, tree, rootId)
        var json = libraryFile(kids)
        if (json == null) {  // der Nutzer hat vielleicht den Elternordner gewählt
            val sub = kids.firstOrNull { it.isDir && it.name == "HoverBar-Musik" }
            if (sub != null) {
                baseId = sub.docId
                kids = children(cr, tree, baseId)
                json = libraryFile(kids)
            }
        }
        if (json == null) {
            throw IllegalStateException("In diesem Ordner liegt keine $FILE_NAME. Wähle den Ordner „HoverBar-Musik“ aus deinem Cloud-Ordner (Musik-Sync in HoverBar am PC einrichten).")
        }
        fun read(c: Child): String? = Edits.sent[c.name] ?: if (c.partial) null
            else cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, c.docId))?.use { it.readBytes().toString(Charsets.UTF_8) }
        // Dateien vom Handy, die der PC noch nicht übernommen hat, älteste zuerst; holt er eine gerade ab, fehlt sie eben
        fun pending(base: String): String = kids.filter { !it.isDir && Edits.stamp(it.name, base, "txt") > 0 }.sortedBy { it.name }
            .mapNotNull { runCatching { read(it) }.getOrNull() }.joinToString("")
        hideFromOtherApps(ctx, tree, baseId, kids)
        val text = read(json)
            ?: throw IllegalStateException("Die Bibliotheksdatei konnte nicht gelesen werden.")
        val files = kids.filter { !it.isDir && !it.partial }.associate { it.name to DocumentsContract.buildDocumentUriUsingTree(tree, it.docId) }
        val coverDir = kids.firstOrNull { it.isDir && it.name == "Cover" }
        val covers = if (coverDir != null) {
            children(cr, tree, coverDir.docId).filter { !it.isDir && !it.partial }
                .associate { "Cover/" + it.name to DocumentsContract.buildDocumentUriUsingTree(tree, it.docId) }
        } else emptyMap()
        val lyricsDir = kids.firstOrNull { it.isDir && it.name == "Songtexte" }
        val lyrics = if (lyricsDir != null) {
            children(cr, tree, lyricsDir.docId).filter { !it.isDir && !it.partial }
                .associate { "Songtexte/" + it.name to DocumentsContract.buildDocumentUriUsingTree(tree, it.docId) }
        } else emptyMap()
        // seit HoverBar 1.7 hat jeder Song einen eigenen Ordner; nur die in der Bibliothek genannten öffnen
        val wanted = songFolders(text)
        val inFolders = kids.filter { it.isDir && it.name in wanted }.flatMap { dir ->
            children(cr, tree, dir.docId).filter { !it.isDir && !it.partial }.map { "${dir.name}/${it.name}" to DocumentsContract.buildDocumentUriUsingTree(tree, it.docId) }
        }.toMap()
        var library = parse(text, files + lyrics + inFolders, covers + inFolders)
        // Änderungen vom Handy, die der PC noch nicht übernommen hat
        val edits = Edits.parse(pending(Edits.EDITS))
        library = library.copy(
            songs = library.songs.filter { edits[it.id]?.cover != Edits.DELETE }.map { s ->
                val e = edits[s.id] ?: return@map s
                s.copy(title = e.title.ifEmpty { s.title }, artist = e.artist, coverUri = covers[e.cover] ?: s.coverUri, cuts = e.cuts)
            },
            playlists = Edits.withAdded(library.playlists, Edits.parsePlaylists(pending(Edits.PLAYLISTS))),
        )
        return Loaded(library, text, baseId, Edits.stamp(json.name, Edits.LIBRARY, "json"))
    }

    /** Liegt der Ordner auf dem Handy selbst, zeigen sonst alle Medien-Apps die Songs. MEGA überträgt Dateien mit Punkt am Anfang nicht. */
    private fun hideFromOtherApps(ctx: Context, tree: Uri, folderId: String, kids: List<Child>) {
        val prefs = Prefs(ctx)
        if (tree.authority != "com.android.externalstorage.documents" || prefs.hiddenFolder == folderId) return
        if (kids.none { it.name == ".nomedia" }) runCatching { Edits.create(ctx, tree, folderId, "application/octet-stream", ".nomedia") }.onFailure { return }
        prefs.hiddenFolder = folderId  // nur einmal, falls der Anbieter die Datei nicht auflistet
    }

    /** Unterordner, in denen laut Bibliothek Songs, Cover oder Songtexte liegen. */
    internal fun songFolders(text: String): Set<String> {
        val arr = JSONObject(text).optJSONArray("songs") ?: return emptySet()
        return (0 until arr.length()).flatMap { i ->
            val o = arr.getJSONObject(i)
            listOf("file", "cover", "lyrics").map { o.optString(it) }.filter { '/' in it }.map { it.substringBefore('/') }
        }.toSet() - setOf("Cover", "Songtexte")
    }

    /** Aus dem Zwischenspeicher (ohne Dateizugriff): Titel und Listen sofort, Dateien erst nach dem Aktualisieren. */
    fun parseCached(text: String): Library = parse(text, emptyMap(), emptyMap())

    internal fun parse(text: String, files: Map<String, Uri>, covers: Map<String, Uri>): Library {
        val root = JSONObject(text)
        val songs = ArrayList<Song>()
        val arr = root.optJSONArray("songs")
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val file = o.optString("file")
            val cover = o.optString("cover")
            val lyrics = o.optString("lyrics")
            songs.add(
                Song(
                    id = o.getString("id"),
                    file = file,
                    title = o.optString("title").ifEmpty { file.substringAfterLast('/').removeSuffix(".mp3") },
                    artist = o.optString("artist"),
                    durationSec = o.optInt("duration"),
                    uri = files[file],
                    coverUri = if (cover.isNotEmpty()) covers[cover] else null,
                    lyricsUri = if (lyrics.isNotEmpty()) files[lyrics] else null,
                    pcPlays = o.optInt("plays"),
                    phonePlays = o.optInt("phonePlays"),
                ),
            )
        }
        val pls = ArrayList<Playlist>()
        root.optJSONArray("playlists")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val ids = ArrayList<String>()
                o.optJSONArray("songs")?.let { s -> for (k in 0 until s.length()) ids.add(s.getString(k)) }
                pls.add(Playlist(o.optString("name"), ids))
            }
        }
        val favs = ArrayList<String>()
        root.optJSONArray("favorites")?.let { a -> for (i in 0 until a.length()) favs.add(a.getString(i)) }
        return Library(songs, pls, favs, root.optString("updated"))
    }
}
