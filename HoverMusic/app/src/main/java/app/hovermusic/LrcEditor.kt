package app.hovermusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * LRC-Editor wie am PC: oben Text eingeben (eine Zeile je Liedzeile), dann beim Mithören „Jetzt“ tippen,
 * sobald die markierte Zeile beginnt (am PC F8). Speichern legt die .lrc neben den Song, HoverBar liest sie mit.
 */
@Composable
fun LrcEditor(vm: MusicViewModel, song: Song, onClose: () -> Unit) {
    val current by vm.currentId.collectAsState()
    val pos by vm.positionMs.collectAsState()
    val playing by vm.isPlaying.collectAsState()
    val start = remember(song.id) { if (vm.currentId.value == song.id) Lyrics.forEdit(vm.lyricsText.value) else emptyList() }
    var timing by remember { mutableStateOf(start.any { it.first != null }) }
    var text by remember { mutableStateOf(start.joinToString("\n") { it.second }) }
    var times by remember { mutableStateOf(start.map { it.first }) }
    var cursor by remember { mutableIntStateOf(start.indexOfFirst { it.first == null }.let { if (it < 0) 0 else it }) }
    val lines = text.lines().let { l -> if (l.lastOrNull()?.isBlank() == true) l.dropLast(1) else l }
    // Text geändert: Zeiten bleiben bei den Zeilen mit gleichem Index
    fun timesFor(n: Int) = List(n) { times.getOrNull(it) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Songtext-Editor", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(song.title, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = onClose) { Text("Abbrechen") }
                    Button(onClick = {
                        vm.saveLyrics(song, if (lines.all { it.isBlank() }) "" else Lyrics.toLrc(lines.zip(timesFor(lines.size)) { l, t -> t to l.trim() }))
                        onClose()
                    }) { Text("Speichern") }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((i, name) in listOf("Text", "Zeiten setzen").withIndex()) {
                        val on = timing == (i == 1)
                        Text(
                            name, fontSize = 14.sp,
                            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { timing = i == 1; times = timesFor(lines.size); cursor = cursor.coerceIn(0, (lines.size - 1).coerceAtLeast(0)) }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (!timing) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it },
                        placeholder = { Text("Songtext einfügen oder tippen, eine Zeile pro Liedzeile.") },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                } else {
                    val isThis = current == song.id
                    if (!isThis) {
                        OutlinedButton(onClick = { vm.play(listOf(song), 0) }, modifier = Modifier.fillMaxWidth()) { Text("Song abspielen, um die Zeiten zu setzen") }
                        Spacer(Modifier.height(8.dp))
                    }
                    val list = rememberLazyListState()
                    LaunchedEffect(cursor) { if (lines.isNotEmpty()) list.animateScrollToItem((cursor - 2).coerceAtLeast(0)) }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
                        itemsIndexed(lines) { i, l ->
                            val t = times.getOrNull(i)
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (i == cursor) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent)
                                    .clickable { cursor = i; t?.let { vm.seekTo((it - 2000).coerceAtLeast(0)) } }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(t?.let { fmtTime(it) } ?: "–:––", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
                                Text(l.ifBlank { "♪" }, fontSize = 16.sp, fontWeight = if (i == cursor) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(fmtTime(pos), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // eine Zeile zurück: deren Zeit löschen und kurz davor weiterhören
                        OutlinedButton(onClick = {
                            if (cursor > 0) cursor--
                            val back = times.getOrNull(cursor)
                            times = timesFor(lines.size).toMutableList().also { if (cursor < it.size) it[cursor] = null }
                            if (back != null && isThis) vm.seekTo((back - 3000).coerceAtLeast(0))
                        }) { Text("Zurück") }
                        IconButton(onClick = { if (isThis) vm.togglePlay() else vm.play(listOf(song), 0) }) {
                            Icon(if (playing && isThis) HmIcons.Pause else HmIcons.Play, if (playing) "Pause" else "Play")
                        }
                        Button(
                            onClick = {
                                if (cursor < lines.size) {
                                    times = timesFor(lines.size).toMutableList().also { it[cursor] = pos }
                                    cursor++
                                }
                            },
                            enabled = isThis && cursor < lines.size,
                            modifier = Modifier.weight(1f).height(64.dp),
                        ) { Text(if (cursor < lines.size) "Jetzt" else "Fertig", fontSize = 20.sp) }
                    }
                }
            }
        }
    }
}
