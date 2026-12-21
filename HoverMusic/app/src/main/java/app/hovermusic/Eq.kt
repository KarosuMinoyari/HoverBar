package app.hovermusic

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Equalizer wie in HoverBar am PC (src/eq.h): 8 Bänder, dieselben Voreinstellungen und dieselben Filter.
 * Die Reglerstellungen gelten sofort für die laufende Wiedergabe (der Wiedergabedienst läuft im selben Prozess).
 */
object Eq {
    const val BANDS = 8
    val FREQ = doubleArrayOf(100.0, 200.0, 400.0, 800.0, 1600.0, 3200.0, 6400.0, 12800.0)
    const val MAX_DB = 12

    class Preset(val name: String, vararg val db: Int)

    val PRESETS = listOf(
        Preset("Flat", 0, 0, 0, 0, 0, 0, 0, 0),
        Preset("Soundcore Signature", 2, 1, -1, -1, 0, 1, 3, 2),
        Preset("Acoustic", 3, 1, 1, 2, 2, 2, 3, 2),
        Preset("Bass Booster", 6, 4, 2, 0, 0, 0, 0, 0),
        Preset("Bass Reducer", -6, -4, -2, 0, 0, 0, 0, 0),
        Preset("Classical", 3, 2, -1, -1, 0, 1, 3, 3),
        Preset("Podcast", -3, 0, 2, 3, 3, 2, 0, -2),
        Preset("Dance", 5, 3, 0, -2, -1, 1, 3, 3),
        Preset("Deep", 5, 3, 1, 1, 0, -2, -3, -4),
        Preset("Electronic", 4, 3, 0, -2, 1, 1, 3, 4),
        Preset("Hip-Hop", 5, 4, 1, -1, -1, 1, 2, 3),
        Preset("Jazz", 3, 2, 1, -1, -1, 0, 2, 3),
        Preset("Latin", 3, 2, 0, -1, -1, 0, 3, 4),
        Preset("Lounge", -2, 0, 2, 3, 1, 0, 1, 1),
        Preset("Piano", 1, 0, 1, 3, 2, 2, 3, 2),
        Preset("Pop", -1, 1, 3, 3, 2, 0, -1, -1),
        Preset("R&B", 4, 5, 3, -1, -1, 1, 2, 3),
        Preset("Rock", 4, 3, 1, -1, -1, 1, 3, 4),
        Preset("Small Speakers", 5, 4, 2, 1, 0, -2, -3, -3),
        Preset("Spoken Word", -4, -2, 1, 3, 3, 2, 0, -3),
        Preset("Treble Booster", 0, 0, 0, 0, 1, 3, 5, 6),
        Preset("Treble Reducer", 0, 0, 0, 0, -1, -3, -5, -6),
    )

    /** Aktuelle Reglerstellungen in dB. */
    @Volatile var db: List<Int> = List(BANDS) { 0 }
        private set
    @Volatile var version = 0
        private set
    private var loaded = false

    fun set(values: List<Int>) {
        db = List(BANDS) { (values.getOrNull(it) ?: 0).coerceIn(-MAX_DB, MAX_DB) }
        version++
    }

    /** Index der Voreinstellung, die genau passt, sonst -1 (eigene Einstellung). */
    fun presetOf(values: List<Int>): Int = PRESETS.indexOfFirst { it.db.toList() == values }

    val isFlat get() = db.all { it == 0 }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("hovermusic", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        set(parse(sp(ctx).getString("eq", "") ?: ""))
    }

    fun save(ctx: Context, values: List<Int>) {
        set(values)
        sp(ctx).edit().putString("eq", db.joinToString(",")).apply()
    }

    internal fun parse(text: String): List<Int> = text.split(',').map { it.trim().toIntOrNull() ?: 0 }.let { l -> List(BANDS) { l.getOrElse(it) { 0 } } }
}

/** Die Filter selbst, ohne Android: Glockenfilter (RBJ) eine Oktave breit, wie am PC. */
class EqFilter(private val rate: Int, private val channels: Int) {
    private val b0 = DoubleArray(Eq.BANDS)
    private val b1 = DoubleArray(Eq.BANDS)
    private val b2 = DoubleArray(Eq.BANDS)
    private val a2 = DoubleArray(Eq.BANDS)
    private val z1 = DoubleArray(Eq.BANDS * channels)
    private val z2 = DoubleArray(Eq.BANDS * channels)
    private var gain = 1.0
    private var flat = true
    private var version = -1

    private fun update() {
        val v = Eq.version
        if (v == version) return
        version = v
        val db = Eq.db
        var top = 0.0
        for (i in 0 until Eq.BANDS) {
            val f = Eq.FREQ[i].coerceAtMost(rate * 0.45)  // über der halben Abtastrate gibt es keinen Ton mehr
            val a = 10.0.pow(db[i] / 40.0)
            val w = 2 * Math.PI * f / rate
            val alpha = sin(w) / (2 * 1.41)
            val a0 = 1 + alpha / a
            b0[i] = (1 + alpha * a) / a0
            b1[i] = -2 * cos(w) / a0
            b2[i] = (1 - alpha * a) / a0
            a2[i] = (1 - alpha / a) / a0
            top = max(top, db[i].toDouble())
        }
        flat = db.all { it == 0 }
        gain = 10.0.pow(-0.6 * top / 20.0)  // etwas leiser, damit Anhebungen nicht übersteuern
    }

    fun reset() {
        z1.fill(0.0)
        z2.fill(0.0)
    }

    /** Ein Wert (-1..1) auf Kanal [ch]. */
    fun run(sample: Double, ch: Int): Double {
        update()
        var x = sample * gain
        if (!flat) for (i in 0 until Eq.BANDS) {
            val k = i * channels + ch
            val y = b0[i] * x + z1[k]
            z1[k] = b1[i] * x - b1[i] * y + z2[k]  // a1 = b1 beim Glockenfilter
            z2[k] = b2[i] * x - a2[i] * y
            x = y
        }
        return x.coerceIn(-1.0, 1.0)
    }

    /** Werte abwechselnd je Kanal, ab einem Bildanfang. */
    fun process(samples: ShortArray) {
        update()
        if (flat) return
        for (i in samples.indices) samples[i] = (run(samples[i] / 32768.0, i % channels) * 32767.0).roundToInt().toShort()
    }
}

/** Hängt in der Ausgabe von ExoPlayer (siehe PlaybackService). Nur 16-Bit-PCM; ohne Einstellung reicht er den Ton unverändert durch. */
@OptIn(UnstableApi::class)
class EqProcessor : BaseAudioProcessor() {
    private var filter: EqFilter? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val n = inputBuffer.remaining()
        if (n == 0) return
        val fmt = inputAudioFormat
        val f = filter ?: EqFilter(fmt.sampleRate, fmt.channelCount).also { filter = it }
        val samples = ShortArray(n / 2)
        inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples)
        inputBuffer.position(inputBuffer.position() + samples.size * 2)
        f.process(samples)
        val out = replaceOutputBuffer(samples.size * 2)
        out.asShortBuffer().put(samples)
        out.position(samples.size * 2)
        out.flip()
    }

    override fun onFlush() {
        filter = if (inputAudioFormat.sampleRate > 0) EqFilter(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else null
    }

    override fun onReset() {
        filter = null
    }
}
