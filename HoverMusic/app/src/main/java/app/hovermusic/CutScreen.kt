package app.hovermusic

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.coroutines.coroutineContext

private class Wave(val peaks: FloatArray, val lengthMs: Long)

/** Lautstärke-Spitzen der Datei (dekodiert sie einmal ganz). */
private suspend fun loadWave(ctx: Context, uri: Uri, buckets: Int = 240): Wave? {
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        ex.setDataSource(ctx, uri, null)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
        val format = ex.getTrackFormat(track)
        val us = format.getLong(MediaFormat.KEY_DURATION)
        if (us <= 0) return null
        ex.selectTrack(track)
        val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec = c
        c.configure(format, null, null, 0)
        c.start()
        val peaks = FloatArray(buckets)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        while (true) {
            coroutineContext.ensureActive()
            if (!inputDone) {
                val i = c.dequeueInputBuffer(5000)
                if (i >= 0) {
                    val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
            }
            val o = c.dequeueOutputBuffer(info, 5000)
            if (o >= 0) {
                val samples = c.getOutputBuffer(o)!!.asShortBuffer()
                val b = (info.presentationTimeUs * buckets / us).toInt().coerceIn(0, buckets - 1)
                var k = 0
                while (k < samples.limit()) {  // jede 32. Probe genügt für das Bild
                    peaks[b] = maxOf(peaks[b], abs(samples.get(k).toInt()) / 32768f)
                    k += 32
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        return Wave(peaks, us / 1000)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        return null  // ohne Wellenform geht Schneiden trotzdem
    } finally {
        runCatching { codec?.release() }
        ex.release()
    }
}

private class Pcm(val data: ShortArray, val rate: Int, val channels: Int)

/** Dekodiert genau die Stücke [parts] (in ms) und hängt sie lückenlos aneinander; an jeder Naht 2 ms Überblendung gegen Knacken. */
private suspend fun splice(ctx: Context, uri: Uri, parts: List<LongRange>): Pcm? {
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        ex.setDataSource(ctx, uri, null)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
        val format = ex.getTrackFormat(track)
        ex.selectTrack(track)
        val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec = c
        c.configure(format, null, null, 0)
        c.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var out = ShortArray(1 shl 20)
        var size = 0
        val info = MediaCodec.BufferInfo()
        for (part in parts) {
            ex.seekTo((part.first - 500).coerceAtLeast(0) * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            c.flush()
            val begin = size
            var inputDone = false
            while (true) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                if (o < 0) continue
                val samples = c.getOutputBuffer(o)!!.asShortBuffer()
                val frames = samples.limit() / channels
                val first = Math.round(info.presentationTimeUs * rate / 1e6)  // Nummer der ersten Probe in diesem Block
                val wantFrom = part.first * rate / 1000
                val wantTo = part.last * rate / 1000
                val a = (wantFrom - first).coerceIn(0, frames.toLong()).toInt()
                val b = (wantTo - first).coerceIn(0, frames.toLong()).toInt()
                if (b > a) {
                    val n = (b - a) * channels
                    if (size + n > out.size) out = out.copyOf(maxOf(out.size * 2, size + n))
                    samples.position(a * channels)
                    samples.get(out, size, n)
                    size += n
                }
                c.releaseOutputBuffer(o, false)
                if (first + frames >= wantTo || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            if (begin > 0) {  // Naht
                val fade = minOf(rate / 500, (size - begin) / channels, begin / channels)
                for (f in 0 until fade) for (ch in 0 until channels) {
                    val before = begin - (f + 1) * channels + ch
                    val after = begin + f * channels + ch
                    out[before] = (out[before] * f / fade).toShort()
                    out[after] = (out[after] * f / fade).toShort()
                }
            }
        }
        return if (size == 0) null else Pcm(out.copyOf(size), rate, channels)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        return null
    } finally {
        runCatching { codec?.release() }
        ex.release()
    }
}

private fun track(p: Pcm): AudioTrack {
    val t = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(
            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(p.rate)
                .setChannelMask(if (p.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO).build(),
        )
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(p.data.size * 2)
        .build()
    t.write(p.data, 0, p.data.size)
    return t
}

/** Ein Rad: drei Zeilen, die mittlere gilt. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Wheel(value: Int, count: Int, digits: Int, width: Dp, onPick: (Int) -> Unit) {
    val state = rememberLazyListState(value.coerceIn(0, count - 1))
    val row = 34.dp
    val pick by rememberUpdatedState(onPick)
    val current by rememberUpdatedState(value)
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        state.interactionSource.interactions.collect { if (it is DragInteraction.Start) touched = true }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving && touched) {
                touched = false
                val i = state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > state.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.div(2) ?: 0) 1 else 0
                if (i != current) pick(i)
                state.scrollToItem(current.coerceIn(0, count - 1))  // auch wenn der Wert begrenzt wurde
            }
        }
    }
    LaunchedEffect(value, count) { if (!state.isScrollInProgress) state.scrollToItem(value.coerceIn(0, count - 1)) }
    Box(Modifier.width(width).height(row * 3)) {
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height(row).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)))
        LazyColumn(Modifier.fillMaxSize(), state = state, flingBehavior = rememberSnapFlingBehavior(state), contentPadding = PaddingValues(vertical = row)) {
            items(count) { i ->
                Box(Modifier.fillMaxWidth().height(row), contentAlignment = Alignment.Center) {
                    Text(
                        "%0${digits}d".format(i), fontSize = if (i == value) 19.sp else 15.sp,
                        color = if (i == value) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Drei Räder für eine Zeit: Minuten, Sekunden, Millisekunden. */
@Composable
private fun TimeWheels(label: String, value: Long, max: Long, onPick: (Long) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        val min = (value / 60000).toInt()
        val sec = (value / 1000 % 60).toInt()
        val milli = (value % 1000).toInt()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Wheel(min, (max / 60000).toInt() + 1, 1, 34.dp) { onPick(it * 60000L + sec * 1000L + milli) }
            Text(":", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Wheel(sec, 60, 2, 40.dp) { onPick(min * 60000L + it * 1000L + milli) }
            Text(".", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Wheel(milli, 1000, 3, 52.dp) { onPick(min * 60000L + sec * 1000L + it) }
        }
    }
}

private fun ms(v: Long) = "%d:%02d.%03d".format(v / 60000, v / 1000 % 60, v % 1000)

/** Wellenform, Zeiträder für Anfang und Ende (millisekundengenau), Probehören des Ergebnisses, Schneiden, Rückgängig. */
@Composable
fun CutScreen(song: Song, initial: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val wave by produceState<Wave?>(null, song.uri) { value = withContext(Dispatchers.Default) { song.uri?.let { loadWave(ctx, it) } } }
    val length = wave?.lengthMs ?: (song.durationSec * 1000L)
    var cuts by remember { mutableStateOf(initial) }
    var from by remember { mutableLongStateOf(0L) }
    var to by remember { mutableLongStateOf(song.durationSec * 1000L) }
    val len by rememberUpdatedState(length)
    var keep by remember { mutableStateOf(false) }  // Auswahl behalten statt wegschneiden
    var playing by remember { mutableStateOf<AudioTrack?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { playing?.release() } }
    fun setFrom(v: Long) { from = v.coerceIn(0, (to - 100).coerceAtLeast(0)) }
    fun setTo(v: Long) { to = v.coerceIn(from + 100, maxOf(len, from + 100)) }
    fun stop() {
        job?.cancel()
        job = null
        busy = false
        playing?.release()
        playing = null
    }
    // genau das, was nach dem Schnitt zu hören wäre: beim Wegschneiden 5 s vor der Naht und 5 s danach
    fun preview() {
        val uri = song.uri ?: return
        stop()
        val parts = if (keep) Cuts.segments(cuts, from, to)
        else Cuts.segments(Cuts.removeSelection(cuts, from, to), Cuts.original(cuts, (Cuts.visible(cuts, from) - 5000).coerceAtLeast(0)), minOf(to + 5000, len))
        busy = true
        job = scope.launch {
            val pcm = withContext(Dispatchers.Default) { splice(ctx, uri, parts) }
            busy = false
            if (pcm != null) playing = runCatching { track(pcm).also { it.play() } }.getOrNull()
        }
    }
    fun apply(next: String) {
        if (Cuts.kept(next, len) >= 1000) cuts = next  // mindestens 1 s muss bleiben
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Audio schneiden", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Text("${song.title} · neue Länge ${ms(Cuts.kept(cuts, length))}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            if (wave == null) Text("Wellenform wird geladen …", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)

            val accent = MaterialTheme.colorScheme.primary
            Canvas(
                Modifier.fillMaxWidth().height(140.dp).background(MaterialTheme.colorScheme.surface).pointerInput(Unit) {
                    var left = true
                    fun at(x: Float) = (x / size.width * len).toLong()
                    detectHorizontalDragGestures(
                        onDragStart = { p -> left = abs(at(p.x) - from) <= abs(at(p.x) - to) },
                    ) { change, _ -> if (left) setFrom(at(change.position.x)) else setTo(at(change.position.x)) }
                },
            ) {
                if (length <= 0) return@Canvas
                fun x(t: Long) = size.width * t / length
                val peaks = wave?.peaks
                if (peaks != null) {
                    val w = size.width / peaks.size
                    for (i in peaks.indices) {
                        val t = length * i / peaks.size
                        val h = maxOf(2f, peaks[i] * size.height * 0.9f)
                        drawRect(if (t in from..to) accent else Color(0xFF55596A), Offset(i * w, (size.height - h) / 2), Size(w * 0.7f, h))
                    }
                }
                for (r in Cuts.removed(cuts)) drawRect(Color(0x99C0303C), Offset(x(r.first), 0f), Size(x(minOf(r.last, length)) - x(r.first), size.height))
                for (t in listOf(from, to)) drawRect(Color.White, Offset(x(t) - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TimeWheels("Anfang", from, len, ::setFrom)
                TimeWheels("Ende", to, len, ::setTo)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((text, value) in listOf("Wegschneiden" to false, "Behalten" to true)) {
                    val choose = { stop(); keep = value }
                    if (keep == value) Button(onClick = choose, modifier = Modifier.weight(1f)) { Text(text) }
                    else OutlinedButton(onClick = choose, modifier = Modifier.weight(1f)) { Text(text) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { preview() }, modifier = Modifier.weight(1f)) { Text(if (busy) "Lädt …" else "▶  Probehören") }
                FilledTonalButton(onClick = { stop() }, modifier = Modifier.weight(1f)) { Text("■  Stopp") }
            }
            Button(
                onClick = { stop(); apply(if (keep) Cuts.keepSelection(cuts, from, to, len) else Cuts.removeSelection(cuts, from, to)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("✂  Schneiden") }
            FilledTonalButton(onClick = { cuts = Cuts.undo(cuts) }, enabled = cuts.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("↶  Rückgängig") }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = { onDone(cuts) }, modifier = Modifier.fillMaxWidth()) { Text("Fertig") }
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Abbrechen") }
        }
    }
}
