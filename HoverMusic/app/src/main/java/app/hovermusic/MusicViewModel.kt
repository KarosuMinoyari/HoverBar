package app.hovermusic

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Songtext: wird gesucht, gefunden, keiner da. */
enum class LyricsState { Loading, Found, None }

/** Wie im HoverBar-Player: jeder Klick schaltet weiter. */
enum class PlayMode { Off, Shuffle, RepeatAll, RepeatOne }

class MusicViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)

    val library = MutableStateFlow<Library?>(null)
    val look = mutableStateOf(Look.load(app))
    val showNow = MutableStateFlow(false)
    private var folderId: String? = null
    private var cloud: Library? = null  // nur die Songs vom PC; library = cloud + Downloads auf dem Handy
    val sortMode = MutableStateFlow(prefs.sortMode)
    val playsTick = MutableStateFlow(0)
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val hasFolder = MutableStateFlow(prefs.treeUri != null)
    val favorites = MutableStateFlow(prefs.favorites())
    val recent = MutableStateFlow(prefs.recent())

    val currentId = MutableStateFlow<String?>(null)
    val isPlaying = MutableStateFlow(false)
    val positionMs = MutableStateFlow(0L)
    val durationMs = MutableStateFlow(0L)
    val mode = MutableStateFlow(PlayMode.Off)
    val lyrics = MutableStateFlow(Lyrics.EMPTY)
    val lyricsState = MutableStateFlow(LyricsState.None)
    /** Der Songtext als LRC-Text (für den LRC-Editor). */
    val lyricsText = MutableStateFlow("")

    /** Einrichtung aus dem QR-Code von HoverBar (Cloud-Dienst, Ordner); bleibt gespeichert, bis der Ordner gewählt ist. */
    val setup = MutableStateFlow(prefs.setupJson?.let { SetupInfo.fromJson(it) })

    private var controller: MediaController? = null

    // beide müssen vor init stehen: init ruft publish() -> bakeCuts() auf, sonst sind sie dort noch null
    /** Schnitte der laufenden Wiedergabe: leer, wenn schon die geschnittene Datei läuft. */
    val playingCuts = MutableStateFlow("")
    private val cutLock = Mutex()

    init {
        prefs.jsonCache?.let { runCatching { cloud = LibraryLoader.parseCached(it) } }
        publish()
        viewModelScope.launch { Downloader.finished.collect { publish(); if (it > 0) refresh() } }  // refresh lädt den neuen Song in die Cloud
        Downloader.prepare(app)  // beim ersten Start gleich die neueste yt-dlp-Version holen
        connect()
        if (prefs.treeUri != null) refresh()
        viewModelScope.launch {
            while (true) {
                delay(300)
                controller?.let {
                    positionMs.value = it.currentPosition.coerceAtLeast(0)
                    val d = it.duration
                    if (d > 0) durationMs.value = d
                }
            }
        }
    }

    // ------------------------------------------------------------ Ordner und Bibliothek

    /** Text aus dem QR-Code oder einem eingefügten Link übernehmen. False, wenn es kein HoverBar-Code ist. */
    fun applySetup(text: String): Boolean {
        val s = SetupInfo.parse(text.trim()) ?: return false
        prefs.setupJson = s.toJson()
        setup.value = s
        return true
    }

    fun clearSetup() {
        prefs.setupJson = null
        setup.value = null
    }

    fun setFolder(uri: Uri) {
        val cr = getApplication<Application>().contentResolver
        // Schreibrecht fürs Bearbeiten; gibt der Anbieter keins, reicht Lesen zum Abspielen
        runCatching { cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .onFailure { runCatching { cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        prefs.treeUri = uri.toString()
        hasFolder.value = true
        refresh()
    }

    fun refresh() {
        val tree = prefs.treeUri ?: return
        viewModelScope.launch {
            loading.value = true
            error.value = null
            try {
                val loaded = withContext(Dispatchers.IO) { LibraryLoader.load(getApplication(), Uri.parse(tree)) }
                prefs.jsonCache = loaded.rawJson
                folderId = loaded.folderId
                cloud = loaded.library
                publish()
                uploadDownloads(Uri.parse(tree), loaded)
                writeSongData(Uri.parse(tree), loaded)
                publish()  // nachgereichte oder am PC neuere Namen
                if (!prefs.favoritesSeeded) {  // einmalig: Favoriten vom PC übernehmen
                    prefs.setFavorites((prefs.favorites() + loaded.library.pcFavorites).distinct())
                    favorites.value = prefs.favorites()
                    prefs.favoritesSeeded = true
                }
                currentId.value?.let { loadLyrics(it) }
            } catch (e: Exception) {
                error.value = e.message ?: "Die Bibliothek konnte nicht geladen werden."
            }
            loading.value = false
        }
    }

    /** Neue Handy-Downloads in den Cloud-Ordner legen, damit der PC sie einlesen kann. */
    private suspend fun uploadDownloads(tree: Uri, loaded: LibraryLoader.Loaded) {
        val ctx = getApplication<Application>()
        try {
            withContext(Dispatchers.IO) {
                uploadLock.withLock {
                    for (s in Upload.pending(ctx, Downloader.localSongs(ctx), loaded.library)) Upload.upload(ctx, tree, loaded.folderId, s)
                    Edits.forwardDownloadEdits(ctx, tree, loaded.folderId, Downloader.localSongs(ctx), loaded.library).forEach { rename(it.id, it.title, it.artist) }
                    // sobald der PC einen vorgemerkten Download eingelesen hat: in seine Playlist eintragen lassen
                    for (s in Downloader.localSongs(ctx)) {
                        val playlist = Downloader.playlistOf(ctx, s.id) ?: continue
                        val onPc = loaded.library.songs.firstOrNull { Upload.marker(s.id) in it.file } ?: continue
                        Edits.addToPlaylist(ctx, tree, loaded.folderId, playlist, listOf(onPc.id))
                        Downloader.setPlaylist(ctx, s.id, null)
                    }
                }
            }
        } catch (e: Exception) {
            error.value = "Download nicht in die Cloud gelegt (${e.message}). Wähle den Musikordner in den Einstellungen neu, damit die App schreiben darf."
        }
    }

    private val uploadLock = Mutex()

    /** Namen vom Handy merken: er gilt hier sofort und bleibt, bis der PC ihn übernommen hat (siehe writeSongData). */
    private fun rename(id: String, title: String, artist: String) =
        prefs.setName(id, SongData(id, Edits.clean(title), Edits.clean(artist), System.currentTimeMillis(), 0))

    /**
     * Wiedergaben und Namensänderungen vom Handy in die HoverMusic.json des jeweiligen Song-Ordners legen (nur was sich
     * geändert hat). HoverBar am PC liest sie und zählt die Wiedergaben dazu.
     */
    private suspend fun writeSongData(tree: Uri, loaded: LibraryLoader.Loaded) {
        val ctx = getApplication<Application>()
        try {
            withContext(Dispatchers.IO) {
                // Namen, die das Handy selbst in die Bibliotheksdatei geschrieben hat, hat der PC noch nicht übernommen
                val own = SongData.renamedInLibrary(loaded.rawJson)
                val listed = LibraryLoader.parseCached(loaded.rawJson).byId - own
                for (s in loaded.library.songs) {
                    prefs.name(s.id)?.let { mine ->
                        val pc = Edits.readInSongFolder(ctx, tree, loaded.folderId, s.file, SongData.PC_FILE)?.let { SongData.parse(it) }
                        if (SongData.settled(mine, listed[s.id], pc)) prefs.setName(s.id, null)
                    }
                }
                pushNames(ctx, tree, loaded.folderId)
                for (s in loaded.library.songs) writePhoneFile(ctx, tree, loaded.folderId, s)
            }
        } catch (e: Exception) {
            error.value = "Namen und Wiedergaben nicht in die Cloud gelegt (${e.message}). Wähle den Musikordner in den Einstellungen neu, damit die App schreiben darf."
        }
    }

    private val nameLock = Mutex()

    /** Noch offene Namen vom Handy auch in die Bibliotheksdatei schreiben, damit die Cloud überall denselben Stand zeigt. */
    private suspend fun pushNames(ctx: Application, tree: Uri, folderId: String) = nameLock.withLock {
        Edits.updateInFolder(ctx, tree, folderId, LibraryLoader.FILE_NAME) { SongData.renameInLibrary(it, prefs::name) }
    }

    /** HoverMusic.json eines Songs schreiben, wenn sich Name oder Wiedergaben geändert haben. */
    private suspend fun writePhoneFile(ctx: Application, tree: Uri, folderId: String, s: Song): Unit = nameLock.withLock {
        if ('/' !in s.file || s.id.startsWith("yt:")) return@withLock
        var plays = prefs.plays(s.id)
        // nur eine noch offene Änderung bekommt einen Zeitstempel, sonst setzt der PC neuere Namen auf alte zurück
        val mine = prefs.name(s.id)
        val changed = mine?.changed ?: 0L
        val before = prefs.written(s.id)
        if (before == null) {
            // erste Runde mit dieser Installation: Wiedergaben aus einer früheren Installation übernehmen
            val old = Edits.readInSongFolder(ctx, tree, folderId, s.file, SongData.PHONE_FILE)?.let { SongData.parse(it) }
            if (old != null && old.plays > 0) { plays += old.plays; prefs.setPlays(s.id, plays) }
            if (old == null && plays == 0 && changed == 0L) { prefs.setWritten(s.id, "0|0"); return@withLock }
        }
        val now = "$plays|$changed"
        if (now == before) return@withLock
        Edits.writeInSongFolder(ctx, tree, folderId, s.file, SongData.PHONE_FILE, SongData(s.id, mine?.title ?: s.title, mine?.artist ?: s.artist, changed, plays).toJson())
        prefs.setWritten(s.id, now)
    }

    private fun publish() {
        val base = cloud?.let { l -> l.copy(songs = SongData.withNames(l.songs, prefs::name)) }
        // was der PC schon eingelesen hat, nicht doppelt zeigen
        val local = Downloader.localSongs(getApplication()).filter { s -> base?.songs?.none { Upload.marker(s.id) in it.file } != false }
        // vorgemerkte Downloads schon jetzt in ihrer Playlist zeigen
        val pending = local.mapNotNull { s -> Downloader.playlistOf(getApplication(), s.id)?.let { it to s.id } }.groupBy({ it.first }, { it.second })
        library.value = when {
            local.isEmpty() -> base
            base == null -> Library(local, emptyList(), emptyList(), "")
            else -> base.copy(songs = base.songs + local, playlists = Edits.withAdded(base.playlists, pending))
        }
        bakeCuts()
    }


    private val cutDir get() = File(getApplication<Application>().filesDir, "cuts")

    /** Für Songs mit Schnitten eine geschnittene Kopie anlegen und nicht mehr gebrauchte löschen. */
    private fun bakeCuts() {
        val songs = library.value?.songs ?: return
        val dir = cutDir
        val cr = getApplication<Application>().contentResolver
        viewModelScope.launch(Dispatchers.IO) {
            cutLock.withLock {
                val cut = songs.filter { it.cuts.isNotEmpty() }
                val wanted = cut.map { Cuts.file(dir, it.id, it.cuts).name }
                // ohne Dateizugriff (Zwischenspeicher beim Start) nichts löschen
                if (songs.any { it.uri != null }) dir.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
                for (s in cut) {
                    val out = Cuts.file(dir, s.id, s.cuts)
                    val uri = s.uri ?: continue
                    if (out.exists() || !s.file.endsWith(".mp3", true)) continue
                    runCatching {
                        val data = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching
                        val bytes = Cuts.mp3(data, s.cuts) ?: return@runCatching
                        dir.mkdirs()
                        val tmp = File(dir, out.name + ".tmp")
                        tmp.writeBytes(bytes)
                        tmp.renameTo(out)
                    }
                }
            }
        }
    }

    /** Wiedergaben vom PC plus die auf diesem Handy. */
    fun plays(s: Song): Int = s.pcPlays + prefs.plays(s.id)

    fun setLook(l: Look) {
        look.value = l
        l.save(getApplication())
    }

    fun editSong(s: Song, title: String, artist: String, cover: Uri?, cuts: String?) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val local = s.id.startsWith("yt:")
                val renamed = Edits.clean(title) != s.title || Edits.clean(artist) != s.artist
                withContext(Dispatchers.IO) {
                    if (local) Edits.saveLocal(ctx, s.id, title.trim(), artist.trim(), cover, cuts)
                    else Edits.saveToCloud(ctx, Uri.parse(prefs.treeUri), folderId ?: error("Bibliothek zuerst aktualisieren"), s.id, title, artist, cover, cuts)
                }
                if (!local && renamed) rename(s.id, title, artist)
                publish()
                if (renamed && cuts == null) updateQueue(s.id)
                if (!local && renamed) withContext(Dispatchers.IO) {  // gleich in die Cloud; klappt es nicht, holt refresh() es nach und meldet Fehler
                    runCatching {
                        val tree = Uri.parse(prefs.treeUri)
                        val root = folderId ?: return@runCatching
                        pushNames(ctx, tree, root)
                        writePhoneFile(ctx, tree, root, s)
                    }
                }
                if (!local) refresh()
            } catch (e: Exception) {
                error.value = "Nicht gespeichert (${e.message}). Wähle den Musikordner in den Einstellungen neu, damit die App schreiben darf."
            }
        }
    }

    /** Neuer Name auch in Benachrichtigung und Widget; die Wiedergabe läuft weiter. */
    private fun updateQueue(id: String) {
        val c = controller ?: return
        val item = songById(id)?.takeIf { it.uri != null }?.let { mediaItem(it) } ?: return
        fun cuts(m: MediaItem) = m.mediaMetadata.extras?.getString("cuts").orEmpty()
        // andere Datei (Schnitt inzwischen fertig) würde den laufenden Song neu starten: dann bleibt der alte Eintrag
        for (i in 0 until c.mediaItemCount) c.getMediaItemAt(i).let { if (it.mediaId == id && cuts(it) == cuts(item)) c.replaceMediaItem(i, item) }
    }

    /** Songs in eine Playlist legen; gibt es sie noch nicht, entsteht sie (am PC beim nächsten Öffnen, wie dort). */
    fun addToPlaylist(name: String, ids: List<String>) {
        val ctx = getApplication<Application>()
        val pl = name.replace(Regex("[\\t\\r\\n]"), " ").trim()
        if (ids.isEmpty() || pl.isEmpty()) return
        // Handy-Downloads kennt der PC noch nicht: vormerken, eingetragen wird nach dem Einlesen (siehe uploadDownloads)
        val (local, pc) = ids.partition { it.startsWith("yt:") }
        for (id in local) Downloader.setPlaylist(ctx, id, pl)
        if (pc.isEmpty()) {
            publish()
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Edits.addToPlaylist(ctx, Uri.parse(prefs.treeUri), folderId ?: error("Bibliothek zuerst aktualisieren"), pl, pc)
                }
                cloud = cloud?.let { l -> l.copy(playlists = Edits.withAdded(l.playlists, mapOf(pl to pc))) }
                publish()
            } catch (e: Exception) {
                error.value = "Nicht hinzugefügt (${e.message}). Wähle den Musikordner in den Einstellungen neu, damit die App schreiben darf."
            }
        }
    }

    /**
     * Spotify-Playlist (CSV) übernehmen: vorhandene Songs kommen gleich in die gleichnamige Playlist,
     * die übrigen sucht yt-dlp mit passender Länge und lädt sie in diese Playlist.
     */
    fun importSpotify(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = ctx.contentResolver
                    val name = cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: "Spotify.csv"
                    val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: error("nicht lesbar")
                    if (bytes.size > 8 * 1024 * 1024) error("zu groß")
                    SpotifyCsv.listName(name) to SpotifyCsv.parse(bytes.toString(Charsets.UTF_8))
                }.getOrNull()
            }
            val tracks = read?.second
            if (read == null || tracks == null) {
                Downloader.status.value = "Die Datei ließ sich nicht lesen. Erwartet wird ein CSV mit den Spalten „Track Name“ und „Artist Name(s)“ (z. B. von Exportify)."
                return@launch
            }
            val list = read.first
            val songs = library.value?.songs.orEmpty()
            val have = ArrayList<String>()
            var downloads = 0
            for (t in tracks) {
                val s = SpotifyCsv.match(t, songs)
                if (s != null) have.add(s.id)
                else {
                    Downloader.downloadMatch(ctx, Idea(t.name, t.artist.substringBefore(',').trim(), t.seconds, "spotify:$list:${t.artist}:${t.name}", ""), list)
                    downloads++
                }
            }
            if (have.isNotEmpty()) addToPlaylist(list, have.distinct())
            Downloader.status.value = "Spotify-Playlist „$list“: ${tracks.size} Titel, ${have.size} schon da" +
                if (downloads > 0) ", $downloads werden auf YouTube gesucht und geladen (nur mit passender Länge)." else "."
        }
    }

    fun deleteSong(s: Song) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val tree = prefs.treeUri?.let { Uri.parse(it) }
                val local = s.id.startsWith("yt:")
                // ein eingelesener Handy-Download hat die Marke im Dateinamen: dann auch die Kopie in der App löschen
                val marker = if (local) Upload.marker(s.id) else Regex("""\[yt [^\]]+]""").find(s.file.substringAfterLast('/'))?.value
                withContext(Dispatchers.IO) {
                    if (!local) Edits.deleteInCloud(ctx, tree ?: error("Kein Ordner"), folderId ?: error("Bibliothek zuerst aktualisieren"), s.id, s.title, s.artist)
                    if (marker != null) Edits.deleteDownload(ctx, marker, if (local) tree else null, folderId)
                }
                controller?.let { c ->
                    for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId == s.id) c.removeMediaItem(i)
                }
                if (s.id in favorites.value) toggleFavorite(s.id)
                cloud = cloud?.let { l -> l.copy(songs = l.songs.filter { it.id != s.id }) }
                publish()
            } catch (e: Exception) {
                error.value = "Nicht gelöscht (${e.message}). Wähle den Musikordner in den Einstellungen neu, damit die App schreiben darf."
            }
        }
    }

    fun toggleSort() {
        sortMode.value = (sortMode.value + 1) % 3
        prefs.sortMode = sortMode.value
    }

    fun songs(ids: List<String>): List<Song> = ids.mapNotNull { songById(it) }

    // ------------------------------------------------------------ Songs auf dem Handy (nicht im Cloud-Ordner)

    val deviceSongs = MutableStateFlow<List<Song>>(emptyList())
    private var deviceById: Map<String, Song> = emptyMap()
    val imported = MutableStateFlow(prefs.importedDevice())
    val deviceBusy = MutableStateFlow<String?>(null)

    /** Ein Song aus der Bibliothek oder von dem Handy. */
    fun songById(id: String?): Song? = id?.let { library.value?.byId?.get(it) ?: deviceById[it] }

    fun loadDeviceSongs() {
        val ctx = getApplication<Application>()
        if (!DeviceMusic.allowed(ctx)) return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { DeviceMusic.load(ctx) }.getOrDefault(emptyList()) }
            deviceSongs.value = list
            deviceById = list.associateBy { it.id }
        }
    }

    /** Kopie in den Cloud-Ordner legen; HoverBar am PC liest sie beim nächsten Öffnen ein. */
    fun importDevice(s: Song) {
        val ctx = getApplication<Application>()
        val tree = prefs.treeUri?.let { Uri.parse(it) } ?: return
        val src = s.uri ?: return
        viewModelScope.launch {
            deviceBusy.value = "„${s.title}“ wird in die Bibliothek kopiert …"
            try {
                withContext(Dispatchers.IO) {
                    val rootId = folderId ?: error("Bibliothek zuerst aktualisieren")
                    Edits.copyIntoFolder(ctx, tree, rootId, DeviceMusic.targetName(s.artist, s.title, s.file.substringAfterLast('.', "mp3")), src)
                }
                prefs.setImportedDevice(prefs.importedDevice() + s.id)
                imported.value = prefs.importedDevice()
                deviceBusy.value = "„${s.title}“ liegt jetzt im Cloud-Ordner. HoverBar am PC liest ihn beim nächsten Öffnen ein."
            } catch (e: Exception) {
                deviceBusy.value = "Nicht kopiert (${e.message}). Wähle den Musikordner in den Einstellungen neu, damit die App schreiben darf."
            }
        }
    }

    // ------------------------------------------------------------ Favoriten / zuletzt gespielt

    fun toggleFavorite(id: String) {
        val l = favorites.value
        val n = if (id in l) l - id else listOf(id) + l
        favorites.value = n
        prefs.setFavorites(n)
    }

    private fun addRecent(id: String) {
        val n = (listOf(id) + recent.value.filter { it != id }).take(40)
        recent.value = n
        prefs.setRecent(n)
    }

    // ------------------------------------------------------------ Wiedergabe

    private fun connect() {
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { this@MusicViewModel.isPlaying.value = isPlaying }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { onItem(mediaItem?.mediaId) }
                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { updateMode() }
                override fun onRepeatModeChanged(repeatMode: Int) { updateMode() }
            })
            isPlaying.value = c.isPlaying
            onItem(c.currentMediaItem?.mediaId)
            updateMode()
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun onItem(id: String?) {
        currentId.value = id
        playingCuts.value = controller?.currentMediaItem?.mediaMetadata?.extras?.getString("cuts").orEmpty()
        positionMs.value = 0
        durationMs.value = (songById(id)?.durationSec ?: 0) * 1000L
        lyrics.value = Lyrics.EMPTY
        lyricsText.value = ""
        lyricsState.value = if (id != null) LyricsState.Loading else LyricsState.None
        if (id != null) {
            addRecent(id)
            playsTick.value++
            loadLyrics(id)
        }
    }

    private val lyricsDir get() = File(getApplication<Application>().filesDir, "lyrics")
    private fun lyricsCache(id: String) = File(lyricsDir, id.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".lrc")
    private var lyricsJob: kotlinx.coroutines.Job? = null

    /** Wie am PC: erst die .lrc im Cloud-Ordner, dann der Zwischenspeicher auf dem Handy, sonst lrclib.net (das Ergebnis wird gespeichert). */
    private fun loadLyrics(id: String) {
        lyricsJob?.cancel()
        val song = songById(id) ?: run { lyricsState.value = LyricsState.None; return }
        if (lyrics.value.lines.isEmpty()) lyricsState.value = LyricsState.Loading
        lyricsJob = viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                val cr = getApplication<Application>().contentResolver
                song.lyricsUri?.let { u -> runCatching { cr.openInputStream(u)?.use { it.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF") } }.getOrNull() }
                    ?.takeIf { it.isNotBlank() }
                    ?: lyricsCache(id).takeIf { it.exists() }?.readText()
                    ?: LrcLib.find(song.title, song.artist, song.durationSec).also { t ->
                        if (t.isNotEmpty()) runCatching { lyricsDir.mkdirs(); lyricsCache(id).writeText(t) }
                    }
            }
            if (currentId.value != id) return@launch
            lyricsText.value = text
            lyrics.value = if (text.isBlank()) Lyrics.EMPTY else Lyrics.parse(text)
            lyricsState.value = if (lyrics.value.lines.isEmpty()) LyricsState.None else LyricsState.Found
        }
    }

    /** Songtext aus dem LRC-Editor speichern: auf dem Handy sofort, bei PC-Songs auch als .lrc neben dem Song im Cloud-Ordner. */
    fun saveLyrics(s: Song, text: String) {
        val ctx = getApplication<Application>()
        runCatching { lyricsDir.mkdirs(); lyricsCache(s.id).writeText(text) }
        if (currentId.value == s.id) {
            lyricsText.value = text
            lyrics.value = if (text.isBlank()) Lyrics.EMPTY else Lyrics.parse(text)
            lyricsState.value = if (lyrics.value.lines.isEmpty()) LyricsState.None else LyricsState.Found
        }
        if (s.id.startsWith("yt:")) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Edits.saveLyrics(ctx, Uri.parse(prefs.treeUri ?: error("Kein Ordner")), folderId ?: error("Bibliothek zuerst aktualisieren"), s.file, text)
                }
            } catch (e: Exception) {
                error.value = "Songtext nur auf dem Handy gespeichert (${e.message}). Wähle den Musikordner in den Einstellungen neu, damit die App schreiben darf."
            }
        }
    }

    private fun mediaItem(s: Song): MediaItem {
        // geschnittene Kopie, falls fertig; sonst die Quelle und beim Abspielen überspringen
        val baked = s.cuts.takeIf { it.isNotEmpty() }?.let { Cuts.file(cutDir, s.id, it) }?.takeIf { it.exists() }
        return MediaItem.Builder()
            .setMediaId(s.id)
            .setUri(baked?.let { Uri.fromFile(it) } ?: s.uri)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setArtworkUri(s.coverUri)
                    .setExtras(Bundle().apply { putString("cuts", if (baked != null) "" else s.cuts) }).build(),
            )
            .build()
    }

    /** Liste ab Position [index] abspielen (nur Songs, deren Datei im Ordner gefunden wurde). */
    fun play(list: List<Song>, index: Int) {
        val c = controller ?: return
        val playable = list.filter { it.uri != null }
        if (playable.isEmpty()) return
        val start = playable.indexOfFirst { it.id == list.getOrNull(index)?.id }.coerceAtLeast(0)
        c.setMediaItems(playable.map { mediaItem(it) }, start, 0L)
        c.prepare()
        c.play()
        showNow.value = true
    }

    fun pause() { controller?.pause() }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }
    fun seekTo(ms: Long) {
        controller?.seekTo(ms.coerceAtLeast(0))
        positionMs.value = ms
    }

    /** Aus → Zufall → Playlist wiederholen → Song wiederholen → Aus */
    fun cycleMode() {
        val c = controller ?: return
        val next = when (mode.value) {
            PlayMode.Off -> PlayMode.Shuffle
            PlayMode.Shuffle -> PlayMode.RepeatAll
            PlayMode.RepeatAll -> PlayMode.RepeatOne
            PlayMode.RepeatOne -> PlayMode.Off
        }
        c.shuffleModeEnabled = next == PlayMode.Shuffle
        c.repeatMode = when (next) {
            PlayMode.RepeatAll -> Player.REPEAT_MODE_ALL
            PlayMode.RepeatOne -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        mode.value = next
    }

    private fun updateMode() {
        val c = controller ?: return
        mode.value = when {
            c.repeatMode == Player.REPEAT_MODE_ONE -> PlayMode.RepeatOne
            c.repeatMode == Player.REPEAT_MODE_ALL -> PlayMode.RepeatAll
            c.shuffleModeEnabled -> PlayMode.Shuffle
            else -> PlayMode.Off
        }
    }

    override fun onCleared() {
        controller?.release()
        controller = null
    }
}
