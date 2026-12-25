package app.hovermusic

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

private const val BUCKET_MS = 5L

/** Eine Spitze je [BUCKET_MS]. */
private class Wave(val peaks: FloatArray, val lengthMs: Long)

/** Lautstärke-Spitzen der Datei (dekodiert sie einmal ganz). */
private suspend fun loadWave(ctx: Context, uri: Uri): Wave? {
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
        val peaks = FloatArray((us / 1000 / BUCKET_MS).toInt() + 1)
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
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
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
            if (o >= 0) {
                val samples = c.getOutputBuffer(o)!!.asShortBuffer()
                var k = 0
                while (k < samples.limit()) {  // jede 32. Probe genügt für das Bild
                    val b = ((info.presentationTimeUs + k / channels * 1_000_000L / rate) / 1000 / BUCKET_MS).toInt().coerceIn(0, peaks.size - 1)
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

/** Spielt die Stücke [parts] lückenlos nacheinander, an jeder Naht 2 ms Blende gegen Knacken. [at] meldet laufend die gehörte Stelle. */
private suspend fun playParts(ctx: Context, uri: Uri, parts: List<LongRange>, at: (Long) -> Unit) {
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    var out: AudioTrack? = null
    try {
        ex.setDataSource(ctx, uri, null)
        val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        val format = ex.getTrackFormat(track)
        ex.selectTrack(track)
        val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec = c
        c.configure(format, null, null, 0)
        c.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var written = 0L
        fun tell(t: AudioTrack) = at(Cuts.at(parts, minOf(t.playbackHeadPosition.toLong(), written) * 1000 / rate))
        suspend fun write(t: AudioTrack, data: ShortArray) {
            var k = 0
            while (k < data.size) {
                coroutineContext.ensureActive()
                val n = t.write(data, k, data.size - k, AudioTrack.WRITE_NON_BLOCKING)
                check(n >= 0) { "AudioTrack $n" }
                k += n
                tell(t)
                if (k < data.size) delay(10)
            }
        }
        val info = MediaCodec.BufferInfo()
        for ((index, part) in parts.withIndex()) {
            ex.seekTo((part.first - 500).coerceAtLeast(0) * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            if (index > 0) c.flush()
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
                val data = ShortArray((b - a).coerceAtLeast(0) * channels)
                samples.position(a * channels)
                samples.get(data)
                c.releaseOutputBuffer(o, false)
                val fade = rate / 500L
                for (k in data.indices) {
                    val f = first + a + k / channels
                    val gain = minOf(if (index > 0) f - wantFrom else fade, if (index < parts.lastIndex) wantTo - f else fade)
                    if (gain < fade) data[k] = (data[k] * gain / fade).toShort()
                }
                if (data.isNotEmpty()) {
                    val t = out ?: newTrack(rate, channels).also { out = it; it.play() }
                    written += data.size / channels
                    write(t, data)
                }
                if (first + frames >= wantTo || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        out?.let { t ->  // Stille nachschieben, damit auch der Rest im Puffer noch zu hören ist
            write(t, ShortArray(t.bufferSizeInFrames * channels))
            var wait = 100
            while (t.playbackHeadPosition < written && wait-- > 0) {
                tell(t)
                delay(20)
            }
        }
    } finally {
        runCatching { out?.pause(); out?.flush() }
        out?.release()
        runCatching { codec?.release() }
        ex.release()
    }
}

private fun newTrack(rate: Int, channels: Int): AudioTrack {
    val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
    return AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(mask).build())
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT), rate * channels * 2 / 5))  // 0,2 s
        .build()
}

private val CutRed = Color(0xFFEB6464)
private val HearYellow = Color(0xFFFFD25A)

/** Welle, Schnitte (rot), Probe (blass rot), Linien und Hörstelle im Ausschnitt ab [start]. */
private fun DrawScope.drawWave(m: CutModel, peaks: FloatArray?, start: Double, span: Double, accent: Color, dim: Color, text: Color) {
    if (m.length <= 0 || span <= 0) return
    fun x(t: Long) = ((t - start) / span * size.width).toFloat()
    fun area(r: LongRange, c: Color) {
        val a = x(r.first).coerceIn(0f, size.width)
        val b = x(minOf(r.last, m.length)).coerceIn(0f, size.width)
        if (b > a) drawRect(c, Offset(a, 0f), Size(b - a, size.height))
    }
    if (m.trial != CutModel.Trial.None) for (r in Cuts.removed(m.planned)) area(r, CutRed.copy(alpha = 0.22f))
    for (r in Cuts.removed(m.cuts)) area(if (r == m.cut) m.from..m.to else r, CutRed.copy(alpha = 0.35f))
    if (peaks != null) {
        val step = 3.dp.toPx()
        var px = 0f
        while (px < size.width) {
            val t0 = start + span * px / size.width
            val i0 = (t0 / BUCKET_MS).toInt()
            if (t0 >= 0 && i0 < peaks.size) {
                val i1 = ((t0 + span * step / size.width) / BUCKET_MS).toInt().coerceIn(i0 + 1, maxOf(peaks.size, i0 + 1))
                var v = 0f
                for (i in i0 until i1) v = maxOf(v, peaks[i])
                val h = maxOf(2f, v * size.height * 0.86f)
                drawRect(if (t0 >= m.from && t0 <= m.to) accent else dim, Offset(px, (size.height - h) / 2), Size(step * 0.65f, h))
            }
            px += step
        }
    }
    fun mark(t: Long, c: Color, top: Boolean, thick: Float, grip: Float) {
        val at = x(t)
        if (at < -1 || at > size.width + 1) return
        drawRect(c, Offset((at - thick / 2).coerceIn(0f, size.width - thick), 0f), Size(thick, size.height))
        if (grip > 0) drawRoundRect(c, Offset((at - grip / 2).coerceIn(0f, size.width - grip), if (top) 0f else size.height - grip * 1.3f), Size(grip, grip * 1.3f), CornerRadius(grip / 3))
    }
    for (r in Cuts.removed(m.cuts)) if (r != m.cut) {
        mark(r.first, CutRed, true, 2.dp.toPx(), 0f)
        mark(minOf(r.last, m.length), CutRed, false, 2.dp.toPx(), 0f)
    }
    mark(m.from, if (m.right) text else accent, true, 3.dp.toPx(), 18.dp.toPx())
    mark(m.to, if (m.right) accent else text, false, 3.dp.toPx(), 18.dp.toPx())
    if (m.cursor > 0) mark(m.cursor, HearYellow, true, 2.dp.toPx(), 0f)
}

/** Welche Linie bei [t] liegt (höchstens [reach] ms daneben): der Schnitt, zu dem sie gehört, und ob es das Ende ist. */
private fun lineAt(m: CutModel, t: Double, reach: Double): Pair<LongRange?, Boolean>? {
    val a = abs(t - m.from)
    val b = abs(t - m.to)
    if (minOf(a, b) <= reach) return m.cut to (b < a)
    val r = Cuts.removed(m.cuts).minByOrNull { minOf(abs(t - it.first), abs(t - it.last)) } ?: return null
    return if (minOf(abs(t - r.first), abs(t - r.last)) <= reach) r to (abs(t - r.last) < abs(t - r.first)) else null
}

@Composable
private fun Btn(text: String, modifier: Modifier = Modifier, main: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val pad = PaddingValues(horizontal = 4.dp)
    val label: @Composable () -> Unit = { Text(text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    if (main) Button(onClick, modifier.heightIn(min = 46.dp), enabled, contentPadding = pad) { label() }
    else FilledTonalButton(onClick, modifier.heightIn(min = 44.dp), enabled, contentPadding = pad) { label() }
}

@Composable
private fun Line(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)

/** Schneiden wie in HoverBar: zoombare Welle mit Hörstelle, Lupe und Feinschritte für die gewählte Linie, Schnitte erst zur Probe, auch nachträglich änderbar. */
@Composable
fun CutScreen(song: Song, initial: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val m = remember { CutModel(initial, song.durationSec * 1000L) }
    var wave by remember { mutableStateOf<Wave?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(song.uri) {
        wave = withContext(Dispatchers.Default) { song.uri?.let { loadWave(ctx, it) } }
        wave?.let { m.resize(it.lengthMs) }
        loading = false
    }
    val scope = rememberCoroutineScope()  // endet mit dem Fenster, dann verstummt auch die Hörprobe
    var job by remember { mutableStateOf<Job?>(null) }
    var listening by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun stop() {
        job?.cancel()
        job = null
        listening = false
    }
    fun play(parts: List<LongRange>, listen: Boolean = false) {
        stop()
        val uri = song.uri ?: return
        if (parts.isEmpty()) return
        listening = listen
        failed = false
        job = scope.launch {
            val mine = coroutineContext[Job]
            try {
                withContext(Dispatchers.Default) { playParts(ctx, uri, parts) { t -> scope.launch { if (mine?.isActive == true) m.played(t) } } }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
            job = null
            listening = false
        }
    }
    fun tryOut(t: CutModel.Trial) {
        stop()
        if (m.tryOut(t)) play(m.trialParts())
    }
    fun done(action: () -> Unit) {
        stop()
        action()
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    var discard by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val cancel = { if (m.changed) discard = true else onCancel() }

    Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val accent = MaterialTheme.colorScheme.primary
        val text = MaterialTheme.colorScheme.onBackground
        val dim = MaterialTheme.colorScheme.onSurfaceVariant
        val bar = dim.copy(alpha = 0.45f)
        val panel = MaterialTheme.colorScheme.surfaceVariant
        if (discard) AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Schnitte verwerfen?") },
            text = { Text("Deine Änderungen sind noch nicht gespeichert.") },
            confirmButton = { TextButton(onClick = { discard = false; onCancel() }) { Text("Verwerfen") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Weiter schneiden") } },
        )
        if (clear) AlertDialog(
            onDismissRequest = { clear = false },
            title = { Text("Alle Schnitte entfernen?") },
            text = { Text("Der Song ist danach wieder ungeschnitten.") },
            confirmButton = { TextButton(onClick = { clear = false; done(m::clear) }) { Text("Entfernen") } },
            dismissButton = { TextButton(onClick = { clear = false }) { Text("Abbrechen") } },
        )
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(song.title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("  " + ms(Cuts.kept(m.cuts, m.length)), fontSize = 18.sp, color = if (m.changed) accent else dim)
            }
            Text(
                if (failed) "Abspielen hat nicht geklappt. ${m.note}" else if (loading) "Wellenform wird geladen …" else if (wave == null) "Keine Wellenform, Schneiden geht trotzdem. ${m.note}" else m.note,
                Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(panel).padding(horizontal = 10.dp, vertical = 7.dp),
                fontSize = 13.sp, color = if (m.trial != CutModel.Trial.None) HearYellow else text, minLines = 2, maxLines = 2,
            )
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Linie ziehen, daneben wischen verschiebt den Ausschnitt, zwei Finger zoomen, Antippen setzt die Hörstelle
                Canvas(
                    Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface).systemGestureExclusion()
                        .semantics { contentDescription = "Wellenform" }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                fun time(x: Float) = m.start + m.span * x / size.width
                                val hit = lineAt(m, time(down.position.x), m.span * 26.dp.toPx() / size.width)
                                var moved = false
                                var zooming = false
                                var last = down.position.x
                                var origin = 0f
                                var value = 0L
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val fingers = e.changes.filter { it.pressed }
                                    if (fingers.isEmpty()) break
                                    if (zooming || (fingers.size > 1 && !(moved && hit != null))) {
                                        zooming = true
                                        if (fingers.size > 1) {
                                            m.zoom(e.calculateZoom(), e.calculateCentroid().x / size.width)
                                            m.show(m.start - m.span * e.calculatePan().x / size.width)
                                        }
                                    } else {
                                        val x = fingers[0].position.x
                                        if (!moved && abs(x - down.position.x) > viewConfiguration.touchSlop) {
                                            moved = true
                                            origin = x
                                            last = x
                                            if (hit != null) {
                                                m.select(hit.first)
                                                m.grab(hit.second)
                                                value = m.line
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                        if (moved && hit != null) m.move(value + (m.span * (x - origin) / size.width).toLong())
                                        else if (moved) m.show(m.start - m.span * (x - last) / size.width)
                                        last = x
                                    }
                                    e.changes.forEach { it.consume() }
                                }
                                if (!moved && !zooming) {
                                    m.tap(time(down.position.x).toLong())
                                    if (listening) play(m.listen(), listen = true)
                                }
                            }
                        },
                ) { drawWave(m, wave?.peaks, m.start, m.span, accent, bar, text) }
                // Übersicht: wo im Song der sichtbare Ausschnitt liegt
                Canvas(
                    Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(6.dp)).background(panel).pointerInput(Unit) {
                        awaitEachGesture {
                            var x = awaitFirstDown().position.x
                            while (true) {
                                m.show(m.length * x.toDouble() / size.width - m.span / 2)
                                val c = awaitPointerEvent().changes.first()
                                c.consume()
                                if (!c.pressed) break
                                x = c.position.x
                            }
                        }
                    },
                ) {
                    if (m.length <= 0) return@Canvas
                    fun strip(a: Double, b: Double, top: Float, h: Float, c: Color) =
                        drawRect(c, Offset((a / m.length * size.width).toFloat(), top), Size(((b - a) / m.length * size.width).toFloat().coerceAtLeast(3f), h))
                    strip(m.start, m.start + m.span, 0f, size.height, bar)
                    strip(m.from.toDouble(), m.to.toDouble(), size.height * 0.4f, size.height * 0.25f, accent)
                    for (r in Cuts.removed(m.cuts)) strip(r.first.toDouble(), minOf(r.last, m.length).toDouble(), 0f, size.height * 0.3f, CutRed)
                }
                if (m.zoomed) Btn("Ganzen Song zeigen", Modifier.fillMaxWidth()) { m.showAll() }

                Line {
                    for (right in listOf(false, true)) Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(panel)
                            .border(2.dp, if (m.right == right) accent else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { m.pick(right) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(if (right) "Ende" else "Anfang", fontSize = 12.sp, color = if (m.right == right) accent else dim)
                        Text(ms(if (right) m.to else m.from), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = text)
                    }
                }
                // Lupe: 1,5 s um die gewählte Linie; die Welle unter der Linie schieben
                Canvas(
                    Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface)
                        .semantics { contentDescription = "Lupe" }
                        .pointerInput(Unit) {
                            var value = 0.0
                            detectHorizontalDragGestures(onDragStart = { m.grab(m.right); value = m.line.toDouble() }) { change, dx ->
                                change.consume()
                                value = (value - LOUPE_MS * dx / size.width).coerceIn(0.0, m.length.toDouble())
                                m.move(value.toLong())
                            }
                        },
                ) { drawWave(m, wave?.peaks, m.line - LOUPE_MS / 2, LOUPE_MS, accent, bar, text) }
                for (sign in listOf(-1, 1)) Line {
                    for ((label, d) in listOf("1 s" to 1000L, "0,1 s" to 100L, "10 ms" to 10L, "1 ms" to 1L))
                        Btn((if (sign < 0) "−" else "+") + label, Modifier.weight(1f)) { m.nudge(sign * d) }
                }

                Line {
                    Btn(if (listening) "❚❚  ${ms(m.cursor)}" else "▶  ${ms(m.cursor)}", Modifier.weight(1.3f), main = true) { if (listening) stop() else play(m.listen(), listen = true) }
                    Btn("Anfang hier", Modifier.weight(1f)) { m.setHere(false) }
                    Btn("Ende hier", Modifier.weight(1f)) { m.setHere(true) }
                }
                Line {
                    Btn("▶ Anfang", Modifier.weight(1f)) { play(m.first()) }
                    Btn("▶ Auswahl", Modifier.weight(1f)) { play(m.selection()) }
                    Btn("▶ Ende", Modifier.weight(1f)) { play(m.last()) }
                    Btn("▶ Danach", Modifier.weight(1f)) { play(m.after()) }
                }
                if (m.trial != CutModel.Trial.None) Line {
                    Btn("✓ Übernehmen", Modifier.weight(1.3f), main = true) { done(m::apply) }
                    Btn("▶ Nochmal", Modifier.weight(1f)) { play(m.trialParts()) }
                    Btn("Abbrechen", Modifier.weight(1f)) { stop(); m.cancelTrial() }
                } else Line {
                    Btn(if (m.cut != null) "Schnitt ändern" else "Auswahl wegschneiden", Modifier.weight(1f), main = true) { tryOut(CutModel.Trial.Remove) }
                    if (m.cut != null) Btn("Schnitt löschen", Modifier.weight(1f), main = true) { done(m::deleteCut) }
                    else Btn("Nur Auswahl behalten", Modifier.weight(1f), main = true) { tryOut(CutModel.Trial.Keep) }
                }
                Line {
                    Btn("↶ Rückgängig", Modifier.weight(1f), enabled = m.canUndo) { stop(); m.undo() }
                    Btn("Alle Schnitte entfernen", Modifier.weight(1f), enabled = m.cuts.isNotEmpty()) { clear = true }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = cancel, modifier = Modifier.weight(1f)) { Text("Abbrechen") }
                Button(onClick = { onDone(m.cuts) }, enabled = m.changed && m.trial == CutModel.Trial.None, modifier = Modifier.weight(1f)) { Text("Speichern") }
            }
        }
    }
}

private const val LOUPE_MS = 1500.0
