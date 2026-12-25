package app.hovermusic

import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.widget.EditText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/** Eine Zeile in HoverMusic-Aenderungen.<Zeit>.txt; HoverBar am PC übernimmt sie und löscht die Datei. */
data class Edit(val id: String, val title: String, val artist: String, val cover: String, val cuts: String = "")

object Edits {
    // Dateien im Cloud-Ordner heißen "<Name>.<Zeit in ms>.<Endung>": Die MEGA-App lädt eine Datei gleichen Namens nie neu
    // (auch nicht aus einem anderen Ordner) und kann vorhandene nicht überschreiben. Also immer eine neue; der PC räumt auf.
    const val EDITS = "HoverMusic-Aenderungen"
    const val PLAYLISTS = "HoverMusic-Playlists"
    const val PLAYS = "HoverMusic-Stand"
    const val LIBRARY = "HoverBar-Bibliothek"

    /** Zeitstempel aus dem Dateinamen, 0 = passt nicht. */
    fun stamp(name: String, base: String, ext: String): Long =
        if (name.length == base.length + ext.length + 15 && name.startsWith("$base.") && name.endsWith(".$ext")) name.substring(base.length + 1, base.length + 14).toLongOrNull() ?: 0 else 0

    /** Von dieser App geschriebene Dateien (Name -> Inhalt): solange sie hochladen, dürfen sie nicht geöffnet werden. */
    val sent = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Neue Datei im Ordner [folderId] anlegen, neuer als [after]; liefert ihren Zeitstempel. */
    fun send(ctx: Context, tree: Uri, folderId: String, base: String, ext: String, text: String, after: Long = 0): Long {
        val time = maxOf(System.currentTimeMillis(), after + 1)
        val name = "$base.$time.$ext"
        // octet-stream: sonst hängen manche Anbieter eine zweite Endung an
        write(ctx, create(ctx, tree, folderId, "application/octet-stream", name), text.toByteArray(Charsets.UTF_8))
        sent[name] = text
        return time
    }

    /** Zeilen "Playlist<Tab>Song-ID" -> Songs je Playlist. */
    fun parsePlaylists(text: String): Map<String, List<String>> =
        text.lineSequence().map { it.trimEnd('\r').split('\t') }.filter { it.size == 2 && it[0].isNotEmpty() }
            .groupBy({ it[0] }, { it[1] })

    /** Hinzugefügte Songs eintragen; eine Playlist, die es noch nicht gibt, kommt hinten dazu (wie Music_AddToPlaylist am PC). */
    fun withAdded(playlists: List<Playlist>, added: Map<String, List<String>>): List<Playlist> {
        val known = playlists.map { it.name }.toSet()
        return playlists.map { p -> Playlist(p.name, (p.songIds + added[p.name].orEmpty()).distinct()) } +
            added.filterKeys { it !in known && it.isNotEmpty() }.map { (n, ids) -> Playlist(n, ids.distinct()) }
    }

    /**
     * Songtext als .lrc dorthin legen, wo HoverBar am PC ihn sucht (LrcPath): im eigenen Ordner des Songs neben der Datei,
     * bei älteren Songs direkt im Musikordner unter "Songtexte". [file] ist der Pfad aus der Bibliothek ("Ordner/Name.mp3").
     */
    fun saveLyrics(ctx: Context, tree: Uri, folderId: String, file: String, text: String) {
        val (dirId, name) = lyricsTarget(file).let { (dir, name) ->
            val d = child(ctx, tree, folderId, dir) ?: if (dir == "Songtexte") create(ctx, tree, folderId, DocumentsContract.Document.MIME_TYPE_DIR, dir) else error("Ordner $dir fehlt")
            DocumentsContract.getDocumentId(d) to name
        }
        val target = child(ctx, tree, dirId, name) ?: create(ctx, tree, dirId, "application/octet-stream", name)
        write(ctx, target, text.toByteArray(Charsets.UTF_8))
    }

    /** Datei [source] unter [name] in den Ordner [folderId] kopieren (nichts überschreiben: gibt es sie schon, bleibt sie). */
    fun copyIntoFolder(ctx: Context, tree: Uri, folderId: String, name: String, source: Uri) {
        if (child(ctx, tree, folderId, name) != null) return
        val doc = create(ctx, tree, folderId, "application/octet-stream", name)
        try {
            ctx.contentResolver.openOutputStream(doc, "w")?.use { out ->
                ctx.contentResolver.openInputStream(source)?.use { it.copyTo(out) } ?: error("Quelle nicht lesbar")
            } ?: error("Nicht beschreibbar")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, doc) }  // keine halbe Datei liegen lassen
            throw e
        }
    }

    /** Ordner und Dateiname der .lrc zu einem Song. */
    internal fun lyricsTarget(file: String): Pair<String, String> {
        val base = file.substringAfterLast('/').substringBeforeLast('.') + ".lrc"
        return (if ('/' in file) file.substringBefore('/') else "Songtexte") to base
    }

    fun addToPlaylist(ctx: Context, tree: Uri, folderId: String, playlist: String, ids: List<String>) {
        send(ctx, tree, folderId, PLAYLISTS, "txt", ids.joinToString("") { "$playlist\t$it\n" })
    }

    const val DELETE = "DELETE"  // steht in der Cover-Spalte: der PC soll den Song löschen

    /** Je Song gilt die letzte Zeile; ein früheres Cover bleibt, wenn kein neues kommt (wie LatestEdits in src/parse.h). */
    fun parse(text: String): Map<String, Edit> {
        val out = LinkedHashMap<String, Edit>()
        text.lineSequence().map { it.trimEnd('\r').split('\t') }.filter { it.size >= 4 }
            .forEach { out[it[0]] = Edit(it[0], it[1], it[2], it[3].ifEmpty { out[it[0]]?.cover ?: "" }, it.getOrNull(4) ?: "") }
        return out
    }

    /** Keine Tabs und Zeilenumbrüche, wie es die Datei und der PC brauchen. */
    fun clean(s: String) = s.replace(Regex("[\\t\\r\\n]"), " ").trim()

    fun line(e: Edit): String = "${e.id}\t${clean(e.title)}\t${clean(e.artist)}\t${e.cover}\t${e.cuts}\n"

    internal fun child(ctx: Context, tree: Uri, parent: String, name: String): Uri? =
        LibraryLoader.children(ctx.contentResolver, tree, parent).firstOrNull { it.name == name }
            ?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.docId) }

    internal fun create(ctx: Context, tree: Uri, parent: String, mime: String, name: String): Uri =
        DocumentsContract.createDocument(ctx.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), mime, name)
            ?: error("Konnte $name nicht anlegen")

    private fun write(ctx: Context, uri: Uri, bytes: ByteArray) {
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Nicht beschreibbar")
    }

    /** Änderung eines PC-Songs in den Cloud-Ordner schreiben. [folderId] = Ordner mit der Bibliotheksdatei. */
    fun saveToCloud(ctx: Context, tree: Uri, folderId: String, id: String, title: String, artist: String, newCover: Uri?, cuts: String) {
        var cover = ""
        if (newCover != null) {
            val bytes = ctx.contentResolver.openInputStream(newCover)?.use { it.readBytes() } ?: error("Bild nicht lesbar")
            val dir = child(ctx, tree, folderId, "Cover") ?: create(ctx, tree, folderId, DocumentsContract.Document.MIME_TYPE_DIR, "Cover")
            val name = "hm_${System.currentTimeMillis()}.jpg"
            write(ctx, create(ctx, tree, DocumentsContract.getDocumentId(dir), "image/jpeg", name), bytes)
            cover = "Cover/$name"
        }
        send(ctx, tree, folderId, EDITS, "txt", line(Edit(id, title, artist, cover, cuts)))
    }

    /** PC-Song zum Löschen vormerken; HoverBar entfernt Datei und Eintrag. */
    fun deleteInCloud(ctx: Context, tree: Uri, folderId: String, id: String, title: String, artist: String) {
        send(ctx, tree, folderId, EDITS, "txt", line(Edit(id, title, artist, DELETE)))
    }

    /** Handy-Download entfernen: Dateien in der App und, falls schon hochgeladen und noch nicht eingelesen, die Kopie in der Cloud. */
    fun deleteDownload(ctx: Context, marker: String, tree: Uri?, folderId: String?) {
        val key = marker.removePrefix("[yt ").removeSuffix("]")
        Downloader.dir(ctx).listFiles()?.filter { it.name.startsWith("$key.") }?.forEach { it.delete() }
        if (tree == null || folderId == null) return
        ctx.contentResolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId),
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
        )?.use { c ->
            while (c.moveToNext()) if (c.getString(1)?.contains(marker) == true) {
                DocumentsContract.deleteDocument(ctx.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))
            }
        }
    }

    /**
     * Wurde ein Handy-Download bearbeitet, bevor der PC ihn eingelesen hatte, steht die Änderung nur auf dem Handy.
     * Sobald der Song in der Bibliothek vom PC auftaucht, wird sie nachgereicht. Liefert die Songs vom PC mit den Namen vom Handy.
     */
    fun forwardDownloadEdits(ctx: Context, tree: Uri, folderId: String, local: List<Song>, cloud: Library): List<Song> {
        val out = ArrayList<Song>()
        for (s in local) {
            val info = File(Downloader.dir(ctx), s.id.removePrefix("yt:") + ".info.json")
            val o = runCatching { JSONObject(info.readText()) }.getOrNull() ?: continue
            if (!o.optBoolean("hm_edited")) continue
            val onPc = cloud.songs.firstOrNull { Upload.marker(s.id) in it.file } ?: continue
            saveToCloud(ctx, tree, folderId, onPc.id, s.title, s.artist, if (o.optBoolean("hm_cover")) s.coverUri else null, s.cuts.ifEmpty { onPc.cuts })
            o.remove("hm_edited")
            o.remove("hm_cover")
            info.writeText(o.toString())
            out.add(onPc.copy(title = s.title, artist = s.artist))
        }
        return out
    }

    /** Änderung eines auf dem Handy geladenen Songs. */
    fun saveLocal(ctx: Context, id: String, title: String, artist: String, newCover: Uri?, cuts: String?) {
        val dir = Downloader.dir(ctx)
        val key = id.removePrefix("yt:")
        val info = File(dir, "$key.info.json")
        val o = JSONObject(info.readText())
        o.put("track", title).put("artist", artist)
        o.put("hm_edited", true)  // noch an den PC weiterzugeben, sobald er den Song eingelesen hat
        if (newCover != null) o.put("hm_cover", true)
        if (cuts != null) o.put("hm_cuts", cuts)
        info.writeText(o.toString())
        if (newCover != null) {
            val bytes = ctx.contentResolver.openInputStream(newCover)?.use { it.readBytes() } ?: error("Bild nicht lesbar")
            for (ext in listOf("jpg", "webp", "png")) File(dir, "$key.$ext").delete()
            File(dir, "$key.jpg").writeBytes(bytes)
        }
    }
}

/**
 * Eingabefeld von Android selbst: Wörter und beliebige Zeichenfolgen lassen sich wie gewohnt markieren, kopieren und ersetzen
 * (im Compose-Feld ging das in diesem Fenster nicht).
 */
@Composable
private fun NativeField(label: String, value: String, onChange: (String) -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val change by rememberUpdatedState(onChange)
    Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { ctx ->
            EditText(ctx).apply {
                setText(value)
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
                setTextColor(color)
                backgroundTintList = ColorStateList.valueOf(accent)
                highlightColor = (accent and 0x00FFFFFF) or 0x66000000
                doAfterTextChanged { change(it?.toString().orEmpty()) }
            }
        },
    )
}

@Composable
fun EditDialog(vm: MusicViewModel, song: Song, cutOnly: Boolean = false, onClose: () -> Unit) {
    var title by remember(song.id) { mutableStateOf(song.title) }
    var artist by remember(song.id) { mutableStateOf(song.artist) }
    var cover by remember(song.id) { mutableStateOf<Uri?>(null) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember(song.id) { mutableStateOf<List<String>>(emptyList()) }
    var searchText by remember(song.id) { mutableStateOf<String?>(null) }
    var cuts by remember(song.id) { mutableStateOf(song.cuts) }
    var cutting by remember(song.id) { mutableStateOf(cutOnly) }
    if (cutting) {
        CutScreen(song, cuts, onDone = {
            cutting = false
            if (it != song.cuts && title.isNotBlank()) {  // gleich sichern, ohne zweites „Speichern“
                vm.editSong(song, title, artist, cover, it)
                onClose()
            } else {
                cuts = it
                if (cutOnly) onClose()
            }
        }, onCancel = { cutting = false; if (cutOnly) onClose() })
        return
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { cover = it }
    var confirmDelete by remember(song.id) { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Song löschen?") },
            text = {
                Text(
                    if (song.id.startsWith("yt:")) "„${song.title}“ wird vom Handy gelöscht."
                    else "„${song.title}“ verschwindet hier. HoverBar löscht die Datei beim nächsten Öffnen auch am PC. Das lässt sich nicht rückgängig machen.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.deleteSong(song); confirmDelete = false; onClose() }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Song bearbeiten") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                NativeField("Titel", title) { title = it }
                NativeField("Künstler", artist) { artist = it }
                TextButton(onClick = { picker.launch("image/*") }) { Text(if (cover == null) "Cover vom Handy" else "Neues Cover gewählt ✓") }
                TextButton(onClick = {
                    searchText = "Suche …"
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { CoverSearch.search(title, artist) } }
                        found = r.getOrDefault(emptyList())
                        searchText = if (r.isFailure) "Keine Verbindung." else if (found.isEmpty()) "Nichts gefunden." else "Antippen zum Wählen:"
                    }
                }) { Text("Cover im Web suchen") }
                searchText?.let { Text(it, fontSize = 13.sp) }
                for (row in found.chunked(3)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (url in row) AsyncImage(
                        model = url, contentDescription = "Cover-Vorschlag", contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).aspectRatio(1f).padding(bottom = 6.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { runCatching { CoverSearch.download(ctx, url) } }
                                r.onSuccess { cover = it; found = emptyList(); searchText = null }
                                r.onFailure { searchText = "Bild konnte nicht geladen werden." }
                            }
                        },
                    )
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                TextButton(onClick = { confirmDelete = true }) { Text("Song löschen", color = Color(0xFFFF8080)) }
                if (song.canCut) {
                    Button(onClick = { vm.pause(); cutting = true }, modifier = Modifier.fillMaxWidth()) { Text("Audio schneiden") }
                    if (cuts != song.cuts) Text("Schnitt wird mit „Speichern“ übernommen (Titel fehlt noch).", fontSize = 12.sp)
                    if (!song.id.startsWith("yt:")) Text("Am PC schneidet HoverBar die Datei beim nächsten Öffnen (dort rückgängig machbar).", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (title.isBlank()) return@TextButton
                vm.editSong(song, title, artist, cover, cuts.takeIf { it != song.cuts })
                onClose()
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Abbrechen") } },
    )
}
