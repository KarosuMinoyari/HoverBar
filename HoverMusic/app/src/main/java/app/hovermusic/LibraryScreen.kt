package app.hovermusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun Cover(song: Song?, size: androidx.compose.ui.unit.Dp?, modifier: Modifier = Modifier, radius: Int = 10) {
    val m = (if (size != null) modifier.size(size) else modifier).clip(RoundedCornerShape(radius.dp))
    if (song?.coverUri != null) {
        AsyncImage(model = song.coverUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
    } else {
        Box(m.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(HmIcons.Note, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
fun LibraryScreen(vm: MusicViewModel, onOpenNow: () -> Unit, onSettings: () -> Unit, onPickFolder: () -> Unit, onSuggest: (String?) -> Unit) {
    val library by vm.library.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val recent by vm.recent.collectAsState()
    val currentId by vm.currentId.collectAsState()
    val sort by vm.sortMode.collectAsState()
    val byPlays = sort == 1
    val playsTick by vm.playsTick.collectAsState()
    val download by Downloader.status.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }  // 0 Alle Songs, 1 Favoriten, 2 Playlists, 3 Zuletzt, 4 Auf dem Handy
    var openPlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var ytMode by rememberSaveable { mutableStateOf(false) }  // Suchfeld sucht auf YouTube statt in der Bibliothek
    val results by Downloader.results.collectAsState()
    val searching by Downloader.searching.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    BackHandler(enabled = results != null) { Downloader.results.value = null }

    BackHandler(enabled = tab != 0) { if (openPlaylist != null) openPlaylist = null else tab = 0 }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Bibliothek", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                // Stand der Bibliotheksdatei vom PC: zeigt, ob die Cloud-App die neueste Fassung geliefert hat
                val stand = library?.updated?.let { u -> Regex("""^\d{4}-(\d\d)-(\d\d)T(\d\d:\d\d)""").find(u)?.destructured?.let { (m, d, t) -> " · Stand PC $d.$m. $t" } }.orEmpty()
                Text("${library?.songs?.size ?: 0} Songs$stand", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { onSuggest(null) }) { Icon(HmIcons.Star, "Vorschläge", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = { showHelp = true }) { Icon(HmIcons.Download, "Von YouTube laden", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = { vm.refresh() }) { Icon(HmIcons.Refresh, "Aktualisieren", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = onSettings) { Icon(HmIcons.Gear, "Einstellungen", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        // Suchfeld: normal sucht es nur in der Bibliothek; die Lupe daneben schaltet auf YouTube (Treffer antippen lädt den Song)
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(if (ytMode) "Auf YouTube suchen oder Link einfügen" else "In der Bibliothek suchen") },
                shape = RoundedCornerShape(26.dp),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                    focus.clearFocus()
                    // wie am PC: ein eingefügter YouTube-Link lädt den Song gleich
                    if (Downloader.youtubeUrl(query) != null) { Downloader.download(context, query, toast = true); query = "" }
                    else if (ytMode) Downloader.search(context, query)
                }),
                trailingIcon = { if (results != null || query.isNotEmpty()) TextButton(onClick = { Downloader.results.value = null; query = "" }) { Text("✕") } },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { ytMode = !ytMode; query = ""; Downloader.results.value = null },
                modifier = Modifier.size(52.dp).clip(CircleShape)
                    .background(if (ytMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Icon(
                    HmIcons.Search, if (ytMode) "Zurück zur Suche in der Bibliothek" else "Auf YouTube suchen",
                    tint = if (ytMode) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            fun toggle(t: Int) { tab = if (tab == t) 0 else t; openPlaylist = null }
            // blass dahinter: zuletzt hinzugefügter Favorit / neueste Playlist / zuletzt gehört
            val show = vm.look.value.tileCovers
            fun cover(id: String?) = if (show) library?.byId?.get(id)?.coverUri else null
            Tile("Favoriten", HmIcons.Heart, Color(0xFFFF6482), tab == 1, cover(favorites.firstOrNull()), Modifier.weight(1f)) { toggle(1) }
            Tile("Playlists", HmIcons.Note, Color(0xFFB48CFF), tab == 2, cover(library?.playlists?.lastOrNull()?.songIds?.lastOrNull()), Modifier.weight(1f)) { toggle(2) }
            Tile("Zuletzt", HmIcons.Refresh, Color(0xFF5ED6B0), tab == 3, cover(recent.firstOrNull()), Modifier.weight(1f)) { toggle(3) }
            Tile("Auf dem Handy", HmIcons.Folder, Color(0xFFFFB454), tab == 4, null, Modifier.weight(1f)) { toggle(4) }
        }
        Spacer(Modifier.height(10.dp))
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp))
        download?.let {
            Text(
                it, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).clickable { Downloader.status.value = null }.padding(14.dp),
            )
        }
        error?.let {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(it, color = Color(0xFFFF9696))
                Spacer(Modifier.height(8.dp))
                Button(onClick = onPickFolder) { Text("Anderen Ordner wählen") }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val lib = library
            val hits = results
            if (hits != null) {
                SearchResults(vm, hits, searching) { Downloader.download(context, "https://youtu.be/${it.id}", toast = true) }
            } else if (lib == null) {
                if (!loading && error == null) Text("Keine Bibliothek geladen.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else when {
                !ytMode && query.isNotBlank() && Downloader.youtubeUrl(query) == null -> {
                    // Suche in der eigenen Bibliothek (die Lupe neben dem Feld schaltet auf YouTube)
                    val found = remember(lib, query) { searchSongs(lib.songs, query) }
                    SongList(vm, "${found.size} Treffer in der Bibliothek", found, currentId, favorites, emptyText = "Nichts in der Bibliothek gefunden.")
                }
                tab == 4 -> DeviceTab(vm, currentId, favorites)
                tab == 2 && openPlaylist == null -> PlaylistList(vm, lib, onOpen = { openPlaylist = it })
                tab == 2 -> {
                    val pl = lib.playlists.firstOrNull { it.name == openPlaylist }
                    val songs = pl?.let { vm.songs(it.songIds) } ?: emptyList()
                    var adding by remember { mutableStateOf(false) }
                    SongList(vm, pl?.name ?: "", songs, currentId, favorites, emptyText = "Diese Playlist ist leer.", onAdd = { adding = true }, onSimilar = pl?.takeIf { songs.isNotEmpty() }?.let { p -> { onSuggest(p.name) } })
                    if (adding && pl != null) AddSongsDialog(lib.songs.filter { it.id !in pl.songIds }, onClose = { adding = false }) {
                        vm.addToPlaylist(pl.name, it)
                        adding = false
                    }
                }
                else -> {
                    // Reihenfolge nur beim Umschalten oder neuer Bibliothek neu, nicht bei jedem Songwechsel
                    val all = remember(lib, sort) {
                        val byTitle = lib.songs.sortedBy { it.title.lowercase() }
                        // HoverBar hängt neu importierte Songs hinten an: die Reihenfolge der Bibliothek ist das Importdatum
                        when (sort) { 1 -> byTitle.sortedByDescending { vm.plays(it) }; 2 -> lib.songs.asReversed(); else -> byTitle }
                    }
                    val songs = when (tab) {
                        1 -> vm.songs(favorites)
                        3 -> vm.songs(recent)
                        else -> all
                    }
                    SongList(
                        vm, when (tab) { 1 -> "Favoriten"; 3 -> "Zuletzt gespielt"; else -> "Alle Songs" }, songs, currentId, favorites,
                        emptyText = when (tab) { 1 -> "Noch keine Favoriten – tippe aufs Herz."; 3 -> "Noch nichts gespielt."; else -> "Keine Songs." },
                        sortable = tab == 0, playsTick = playsTick,
                    )
                }
            }
        }
        MiniPlayer(vm, onOpenNow)
    }

    if (showHelp) {
        val tool by Downloader.toolVersion.collectAsState()
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("Von YouTube laden") },
            text = { Text("Öffne das Video in YouTube, tippe auf „Teilen“ und wähle HoverMusic. Der Song landet auf diesem Handy.\n\nyt-dlp: ${tool ?: "noch nicht geladen"}") },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("OK") } },
        )
    }
}

@Composable
internal fun SearchResults(vm: MusicViewModel, hits: List<Found>, searching: Boolean, onPick: (Found) -> Unit) {
    if (hits.isEmpty()) {
        Text(if (searching) "Suche …" else "Nichts gefunden.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val progress by Downloader.progress.collectAsState()
    // Hörprobe: Antippen spielt die Tonspur direkt von YouTube; geladen wird über den Pfeil rechts
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val player = remember { android.media.MediaPlayer() }
    var playing by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { player.release() } }
    fun stop() {
        player.reset()
        playing = null
        loading = false
    }
    val own by vm.isPlaying.collectAsState()
    androidx.compose.runtime.LaunchedEffect(own) { if (own && playing != null) stop() }
    androidx.compose.runtime.LaunchedEffect(playing) {
        val id = playing ?: return@LaunchedEffect
        val url = Downloader.streamUrl(ctx, id)
        if (playing != id) return@LaunchedEffect
        runCatching {
            player.reset()
            player.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
            player.setDataSource(url ?: error("keine Adresse"))
            player.setOnPreparedListener { loading = false; it.start() }
            player.setOnCompletionListener { stop() }
            player.setOnErrorListener { _, _, _ -> stop(); true }
            player.prepareAsync()
        }.onFailure {
            stop()
            Downloader.status.value = "Hörprobe nicht möglich (Internet?)."
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(hits) { _, f ->
            val p = progress[f.id]
            Column(Modifier.fillMaxWidth().clickable {
                if (playing == f.id) stop() else {
                    stop()
                    vm.pause()
                    playing = f.id
                    loading = true
                }
            }.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (vm.look.value.suggestCovers) {
                    coil.compose.AsyncImage(
                        "https://i.ytimg.com/vi/${f.id}/mqdefault.jpg", null, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Icon(if (playing == f.id) HmIcons.Pause else HmIcons.Play, "Hörprobe", Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (playing == f.id && loading) "Hörprobe lädt …" else "${f.channel} · ${fmtTime(f.seconds * 1000L)}", maxLines = 1, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (p == 1f) Text("✓", fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                else androidx.compose.material3.IconButton(onClick = { onPick(f) }, enabled = p == null) {
                    Icon(HmIcons.Download, "Laden", tint = if (p == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (p != null && p < 1f) {  // wartet oder lädt: Balken direkt unter dem Song
                val bar = Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).clip(CircleShape)
                if (p <= 0f) LinearProgressIndicator(bar) else LinearProgressIndicator(progress = { p }, modifier = bar)
                Text(if (p < 0f) "Wartet …" else "${(p * 100).toInt()} %", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            }
        }
    }
}

@Composable
private fun AddSongsDialog(candidates: List<Song>, onClose: () -> Unit, onAdd: (List<String>) -> Unit) {
    var chosen by remember { mutableStateOf(setOf<String>()) }
    val sorted = remember(candidates) { candidates.sortedBy { it.title.lowercase() } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Songs hinzufügen") },
        text = {
            if (sorted.isEmpty()) Text("Alle Songs sind schon in dieser Playlist.")
            else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                itemsIndexed(sorted, key = { _, s -> s.id }) { _, s ->
                    val on = s.id in chosen
                    Row(Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - s.id else chosen + s.id }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null)
                        Spacer(Modifier.width(10.dp))
                        Cover(s, 40.dp, radius = 10)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                            Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(chosen.toList()) }, enabled = chosen.isNotEmpty()) { Text("Hinzufügen (${chosen.size})") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Abbrechen") } },
    )
}

/** Name für eine neue Playlist. */
@Composable
private fun NameDialog(taken: List<String>, onClose: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val clean = name.replace(Regex("[\\t\\r\\n]"), " ").trim()
    val exists = taken.any { it.equals(clean, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Neue Playlist") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text("Name") })
                if (exists) Text("Diese Playlist gibt es schon.", fontSize = 12.sp, color = Color(0xFFFF9696), modifier = Modifier.padding(top = 6.dp))
                Text("Danach wählst du die ersten Songs. HoverBar am PC übernimmt die Playlist beim nächsten Öffnen.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onOk(clean) }, enabled = clean.isNotEmpty() && !exists) { Text("Weiter") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Abbrechen") } },
    )
}

/** „Zu Playlist hinzufügen …“ für einen Song, wie das Menü am PC (mit „Neue Playlist …“). */
@Composable
internal fun ChoosePlaylistDialog(vm: MusicViewModel, song: Song, onClose: () -> Unit) {
    val library by vm.library.collectAsState()
    val pls = library?.playlists.orEmpty()
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        NameDialog(pls.map { it.name }, onClose = { naming = false }) { vm.addToPlaylist(it, listOf(song.id)); onClose() }
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Zu Playlist hinzufügen") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                itemsIndexed(pls) { _, p ->
                    val inside = song.id in p.songIds
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !inside) { vm.addToPlaylist(p.name, listOf(song.id)); onClose() }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(p.name, fontSize = 16.sp, modifier = Modifier.weight(1f), color = if (inside) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        if (inside) Text("✓", color = MaterialTheme.colorScheme.primary)
                    }
                }
                item {
                    Text("+ Neue Playlist …", fontSize = 16.sp, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { naming = true }.padding(vertical = 12.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Schließen") } },
    )
}

/** Songs, die schon auf dem Handy liegen: abspielen, lange drücken → in die Bibliothek (Cloud-Ordner) kopieren. */
@Composable
private fun DeviceTab(vm: MusicViewModel, currentId: String?, favorites: List<String>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var allowed by remember { mutableStateOf(DeviceMusic.allowed(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> allowed = ok; if (ok) vm.loadDeviceSongs() }
    LaunchedEffect(allowed) { if (allowed) vm.loadDeviceSongs() }
    val songs by vm.deviceSongs.collectAsState()
    val imported by vm.imported.collectAsState()
    val busy by vm.deviceBusy.collectAsState()
    if (!allowed) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text("Hier erscheinen die Songs, die schon auf deinem Handy liegen (Downloads, andere Musik-Apps).", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { ask.launch(DeviceMusic.permission) }) { Text("Zugriff auf Musik erlauben") }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        busy?.let {
            Text(
                it, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).clickable { vm.deviceBusy.value = null }.padding(14.dp),
            )
        }
        Box(Modifier.weight(1f)) {
            SongList(
                vm, "Auf dem Handy", songs, currentId, favorites,
                emptyText = "Keine MP3- oder M4A-Songs gefunden. Lange drücken auf einen Song: in die Bibliothek übernehmen.",
                onImport = { vm.importDevice(it) }, imported = imported,
            )
        }
    }
}

@Composable
private fun Tile(name: String, icon: ImageVector, tint: Color, selected: Boolean, cover: android.net.Uri?, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(if (selected) tint.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface)
            .clickable { onClick() },
    ) {
        if (cover != null) AsyncImage(model = cover, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.35f, modifier = Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(10.dp))
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun PlaylistList(vm: MusicViewModel, lib: Library, onOpen: (String) -> Unit) {
    var naming by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf<String?>(null) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importSpotify(it) } }
    if (naming) NameDialog(lib.playlists.map { it.name }, onClose = { naming = false }) { naming = false; newName = it }
    // eine neue Playlist entsteht mit ihren ersten Songs (wie am PC über „Neue Playlist …“)
    newName?.let { name ->
        AddSongsDialog(lib.songs, onClose = { newName = null }) {
            vm.addToPlaylist(name, it)
            newName = null
            onOpen(name)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { naming = true }) { Text("+ Neue Playlist") }
                androidx.compose.material3.OutlinedButton(onClick = { csv.launch(arrayOf("text/*", "application/octet-stream", "application/vnd.ms-excel")) }) { Text("Spotify-Playlist (CSV)") }
            }
        }
        if (lib.playlists.isEmpty()) item {
            Text("Noch keine Playlists.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(lib.playlists) { _, p ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(p.name) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(vm.songs(p.songIds).firstOrNull(), 72.dp, radius = 16)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(p.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("${p.songIds.size} Songs", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongList(
    vm: MusicViewModel, title: String, songs: List<Song>, currentId: String?, favorites: List<String>,
    emptyText: String, sortable: Boolean = false, playsTick: Int = 0, onAdd: (() -> Unit)? = null, onSimilar: (() -> Unit)? = null,
    onImport: ((Song) -> Unit)? = null, imported: Set<String> = emptySet(),
) {
    val sort by vm.sortMode.collectAsState()
    val byPlays = sort == 1
    var editing by remember { mutableStateOf<Song?>(null) }
    var menu by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<Song?>(null) }
    editing?.let { EditDialog(vm, it) { editing = null } }
    var cutting by remember { mutableStateOf<Song?>(null) }
    cutting?.let { EditDialog(vm, it, cutOnly = true) { cutting = null } }
    choosing?.let { ChoosePlaylistDialog(vm, it) { choosing = null } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sortable) {
                    Text(
                        when (sort) { 1 -> "Meistgespielt"; 2 -> "Neueste zuerst"; else -> "Nach Titel" }, fontSize = 13.sp,
                        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { vm.toggleSort() }.heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 11.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                }
                if (onAdd != null) {  // runder Plus-Knopf: Songs in die Playlist holen
                    IconButton(onClick = onAdd, modifier = Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Text("+", fontSize = 26.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                if (songs.isNotEmpty()) {
                    IconButton(onClick = { vm.play(songs, 0) }, modifier = Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)) {
                        Icon(HmIcons.Play, "Alle abspielen", tint = Color.White)
                    }
                }
            }
        }
        if (onSimilar != null) item { TextButton(onClick = onSimilar, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Ähnliche Songs finden ›") } }
        if (songs.isEmpty()) item { Text(emptyText, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
            val playing = s.id == currentId
            val count = if (byPlays && sortable) remember(s.id, playsTick) { vm.plays(s) } else null
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (playing) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
                    .combinedClickable(onLongClick = { menu = s.id }) { vm.play(songs, i) }  // lange drücken: Menü wie Rechtsklick am PC
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    Cover(s, 56.dp, radius = 14)
                    DropdownMenu(expanded = menu == s.id, onDismissRequest = { menu = null }) {
                        if (onImport != null) {  // Song vom Handy: nur in die Bibliothek kopieren
                            DropdownMenuItem(
                                text = { Text(if (s.id in imported) "Schon in der Bibliothek" else "In die Bibliothek übernehmen") },
                                enabled = s.id !in imported, onClick = { menu = null; onImport(s) },
                            )
                        } else {
                            DropdownMenuItem(text = { Text("Bearbeiten …") }, onClick = { menu = null; editing = s })
                            if (s.canCut) DropdownMenuItem(text = { Text("Schneiden …") }, onClick = { menu = null; vm.pause(); cutting = s })
                            DropdownMenuItem(text = { Text("Zu Playlist hinzufügen …") }, onClick = { menu = null; choosing = s })
                        }
                        DropdownMenuItem(
                            text = { Text(if (s.id in favorites) "Aus Favoriten entfernen" else "Zu Favoriten ♥") },
                            onClick = { menu = null; vm.toggleFavorite(s.id) },
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        listOfNotNull(s.artist.ifEmpty { null }, count?.let { "$it× gespielt" }, if (s.uri == null) "Datei fehlt" else null).joinToString(" · "),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { vm.toggleFavorite(s.id) }) {
                    val fav = s.id in favorites
                    Icon(
                        if (fav) HmIcons.Heart else HmIcons.HeartOutline, "Favorit", Modifier.size(20.dp),
                        tint = if (fav) Color(0xFFFF6482) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (vm.look.value.lines && i < songs.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = Color.White.copy(alpha = 0.07f))
        }
    }
}

@Composable
private fun MiniPlayer(vm: MusicViewModel, onOpen: () -> Unit) {
    val library by vm.library.collectAsState()
    val id by vm.currentId.collectAsState()
    val playing by vm.isPlaying.collectAsState()
    val pos by vm.positionMs.collectAsState()
    val dur by vm.durationMs.collectAsState()
    val song = (if (library != null || id != null) vm.songById(id) else null) ?: return
    Column(Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { onOpen() }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song, 48.dp, radius = 14)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { vm.previous() }) { Icon(HmIcons.Previous, "Zurück") }
            IconButton(onClick = { vm.togglePlay() }) { Icon(if (playing) HmIcons.Pause else HmIcons.Play, if (playing) "Pause" else "Play") }
            IconButton(onClick = { vm.next() }) { Icon(HmIcons.Next, "Weiter") }
        }
        LinearProgressIndicator(progress = { if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 6.dp).height(2.dp))
    }
}
