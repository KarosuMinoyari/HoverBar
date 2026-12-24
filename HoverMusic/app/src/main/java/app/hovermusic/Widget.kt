package app.hovermusic

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.io.File
import java.util.concurrent.Executors

/** Einstellungen eines einzelnen Widgets. */
data class WidgetStyle(
    val color: Int = 0, val size: Int = 1, val progress: Boolean = false, val filled: Boolean = true,
    val hex: List<Int> = defaultHex, val notes: Boolean = true,
) {
    fun save(ctx: Context, id: Int) {
        ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).edit()
            .putInt("color$id", color).putInt("size$id", size).putBoolean("progress$id", progress).putBoolean("filled$id", filled)
            .putString("hex$id", hex.joinToString(",")).putBoolean("notes$id", notes).apply()
    }

    companion object {
        // Stellen in [hex], den frei wählbaren Farben von Schallplatte und Boxen
        const val PLAY = 0
        const val NEXT = 1
        const val PREV = 2
        const val INK = 3
        const val BACK = 4  // nur zu sehen, wenn [filled]
        val defaultHex = listOf(0xFF8E6CFF, 0xFFE0558F, 0xFF4C8DFF, 0xFFF5F5F8, 0xFF14141C).map { it.toInt() }

        /** „#4C8DFF“ oder „4c8dff“; null, wenn es keine Farbe ist. */
        fun parseHex(s: String): Int? =
            s.trim().removePrefix("#").takeIf { Regex("[0-9a-fA-F]{6}").matches(it) }?.let { it.toInt(16) or 0xFF000000.toInt() }

        val colors = listOf(0xFF191922, 0xFF4C8DFF, 0xFF8E6CFF, 0xFFE0558F, 0xFFE0654C, 0xFF2FA77A, 0xFFF5F5F8, 0xFF000000).map { it.toInt() }

        fun load(ctx: Context, id: Int): WidgetStyle {
            val p = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)
            return WidgetStyle(p.getInt("color$id", 0), p.getInt("size$id", 1), p.getBoolean("progress$id", false), p.getBoolean("filled$id", true),
                p.getString("hex$id", null)?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == defaultHex.size } ?: defaultHex,
                p.getBoolean("notes$id", true))
        }

        /** Schrift/Symbole auf einer gefüllten Fläche: dunkel auf hell, sonst weiß. */
        fun contentColor(background: Int): Int {
            val light = ((background shr 16 and 255) * 299 + (background shr 8 and 255) * 587 + (background and 255) * 114) / 1000
            return if (light > 160) 0xFF14141A.toInt() else 0xFFFFFFFF.toInt()
        }
    }
}

/** Was gerade läuft; zuletzt Bekanntes bleibt gespeichert, damit das Widget auch ohne laufenden Dienst etwas zeigt. */
data class NowState(
    val title: String = "", val artist: String = "", val cover: String = "",
    val playing: Boolean = false, val active: Boolean = false, val progress: Int = 0,
)

object Widgets {
    private val io = Executors.newSingleThreadExecutor()  // Cover aus der Cloud können dauern
    private var coverKey = ""
    private var coverBitmap: Bitmap? = null

    private fun ids(ctx: Context): List<Int> = listOf(WidgetProvider::class.java, VinylWidget::class.java, BoxWidget::class.java)
        .flatMap { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, it)).toList() }

    /** Schallplatte (true), Boxen (false) oder das schlichte Widget (null). */
    fun vinyl(ctx: Context, id: Int): Boolean? = when (AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)?.provider?.className) {
        VinylWidget::class.java.name -> true
        BoxWidget::class.java.name -> false
        else -> null
    }

    fun wantsProgress(ctx: Context) = ids(ctx).any { WidgetStyle.load(ctx, it).progress }

    fun load(ctx: Context): NowState {
        val p = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)
        return NowState(
            p.getString("title", "") ?: "", p.getString("artist", "") ?: "", p.getString("cover", "") ?: "",
            p.getBoolean("playing", false), p.getBoolean("active", false), p.getInt("pos", 0),
        )
    }

    /** Vom Wiedergabedienst bei jedem Wechsel (Song, Play/Pause, Dienst beendet). */
    fun publish(ctx: Context, s: NowState) {
        ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).edit()
            .putString("title", s.title).putString("artist", s.artist).putString("cover", s.cover)
            .putBoolean("playing", s.playing).putBoolean("active", s.active).putInt("pos", s.progress).apply()
        redraw(ctx)
    }

    fun idle(ctx: Context) = publish(ctx, load(ctx).copy(playing = false, active = false))

    fun redraw(ctx: Context, done: () -> Unit = {}) {
        val app = ctx.applicationContext
        if (ids(app).isEmpty()) return done()
        io.execute {
            val s = load(app)
            val cover = cover(app, s.cover)
            val manager = AppWidgetManager.getInstance(app)
            for (id in ids(app)) {
                val style = WidgetStyle.load(app, id)
                val vinyl = vinyl(app, id)
                manager.updateAppWidget(id, if (vinyl == null) views(app, style, s, cover, layoutFor(manager, id)) else {
                    val o = manager.getAppWidgetOptions(id)
                    // Ab Android 12 nennt der Startbildschirm alle Größen (hoch und quer) und nimmt selbst die passende
                    @Suppress("DEPRECATION")
                    val sizes = if (Build.VERSION.SDK_INT < 31) null else o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                        ?.filter { it.width >= 1 && it.height >= 1 }?.distinct()?.take(16)
                    if (!sizes.isNullOrEmpty()) {
                        manager.updateAppWidget(id, RemoteViews(sizes.associateWith {
                            artViews(app, style, s, cover, vinyl, it.width.toInt(), it.height.toInt(), sizes.size)
                        }))
                        continue
                    }
                    // shortcut: vor Android 12 nur die aktuelle Ausrichtung; nach dem Drehen passt es erst nach dem nächsten Neuzeichnen
                    val land = app.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    val w = o.getInt(if (land) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val h = o.getInt(if (land) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                    artViews(app, style, s, cover, vinyl, if (w > 0) w else 320, if (h > 0) h else 170)
                })
            }
            done()
        }
    }

    /** Nur den Fortschritt nachziehen (jede Sekunde, solange gespielt wird und der Bildschirm an ist). */
    fun progress(ctx: Context, permille: Int) {
        val manager = AppWidgetManager.getInstance(ctx)
        for (id in ids(ctx)) {
            if (!WidgetStyle.load(ctx, id).progress) continue
            val v = RemoteViews(ctx.packageName, layoutFor(manager, id))
            v.setProgressBar(R.id.w_progress, 1000, permille, false)
            manager.partiallyUpdateAppWidget(id, v)
        }
    }

    @Synchronized
    fun cover(ctx: Context, uri: String): Bitmap? {
        if (uri == coverKey) return coverBitmap
        // Das letzte Cover liegt auch als Datei: ohne laufende App soll das Widget beim Skalieren nicht auf die Cloud warten
        val prefs = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)
        val file = File(ctx.cacheDir, "widget_cover.png")
        val saved = if (prefs.getString("coverFile", null) == uri) runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() else null
        val bmp = saved ?: runCatching {
            val u = Uri.parse(uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val o = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 240) }
            val src = ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) } ?: return@runCatching null
            val side = minOf(src.width, src.height)
            val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
            val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            Canvas(out).drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), side * 0.16f, side * 0.16f, paint)
            out
        }.getOrNull()
        if (saved == null && bmp != null) runCatching {
            prefs.edit().remove("coverFile").commit()  // bricht das Schreiben ab, gilt die Datei nicht
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            prefs.edit().putString("coverFile", uri).apply()
        }
        coverKey = uri
        coverBitmap = bmp
        return bmp
    }

    /** Hoch genug, dass Titel und Knöpfe als Gruppe zusammenbleiben können? */
    private fun layoutFor(manager: AppWidgetManager, id: Int) =
        if (manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) >= 120) R.layout.widget_tall else R.layout.widget

    /** Schwebend: Symbol in einem ausgefüllten Kreis. */
    private fun circle(ctx: Context, icon: Int, fill: Int): Bitmap {
        val size = 144
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        val d = ContextCompat.getDrawable(ctx, icon)!!.mutate()
        d.setTint(WidgetStyle.contentColor(fill))
        d.setBounds(size / 5, size / 5, size - size / 5, size - size / 5)
        d.draw(canvas)
        return bmp
    }

    private fun open(ctx: Context) = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun command(ctx: Context, name: String) = PendingIntent.getBroadcast(
        ctx, name.hashCode(), Intent(ctx, WidgetProvider::class.java).setAction("app.hovermusic.widget.$name"), PendingIntent.FLAG_IMMUTABLE,
    )

    /** Schallplatte oder Boxen in der Größe [wDp] x [hDp]; auch für die Vorschau beim Anpassen. [sizes]: so viele Größen gehen zusammen ans System. */
    fun artViews(ctx: Context, style: WidgetStyle, s: NowState, cover: Bitmap?, vinyl: Boolean, wDp: Int, hDp: Int, sizes: Int = 1): RemoteViews {
        val screen = ctx.resources.displayMetrics
        val real = WidgetGeo(wDp * screen.density, hDp * screen.density, screen.density, vinyl)
        // Android lehnt Widgets ab, deren Bilder zusammen mehr als 1,5 Bildschirme groß sind: sehr große gröber zeichnen
        val used = 2 * real.w * real.h + if (vinyl) 2 * real.notes.w * real.notes.h + real.cover.w * real.cover.h else 0f
        val scale = minOf(1f, kotlin.math.sqrt(1.2f * screen.widthPixels * screen.heightPixels / sizes / used))
        val art = WidgetArt(WidgetGeo(real.w * scale, real.h * scale, real.dp * scale, vinyl), style)
        val travel = vinyl && style.notes && s.playing

        val v = RemoteViews(ctx.packageName, if (s.playing) R.layout.widget_art_playing else R.layout.widget_art)
        v.setImageViewBitmap(R.id.w_base, art.base(cover, still = vinyl && style.notes && !s.playing))
        v.setImageViewBitmap(R.id.w_front, art.front(s.playing))
        fun place(view: Int, b: Box) = v.setViewPadding(view, b.l.toInt(), b.t.toInt(), (real.w - b.r).toInt(), (real.h - b.b).toInt())
        v.setViewVisibility(R.id.w_notes_area, if (travel) View.VISIBLE else View.GONE)
        if (travel) {
            place(R.id.w_notes_area, real.notes)
            val strip = art.strip()
            for (view in listOf(R.id.w_notes_a, R.id.w_notes_b)) v.setImageViewBitmap(view, strip)
        }
        v.setViewVisibility(R.id.w_disc_area, if (vinyl) View.VISIBLE else View.GONE)
        if (vinyl) {
            place(R.id.w_disc_area, real.cover)
            val disc = art.disc(cover)
            v.setViewVisibility(R.id.w_disc_run, if (s.playing) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.w_disc_still, if (s.playing) View.GONE else View.VISIBLE)
            for (view in listOf(R.id.w_disc_a, R.id.w_disc_b, R.id.w_disc_still)) v.setImageViewBitmap(view, disc)
        }

        val ink = style.hex[WidgetStyle.INK]
        place(R.id.w_text_area, real.text)
        v.setTextViewText(R.id.w_title, s.title.ifEmpty { "HoverMusic" })
        v.setTextViewText(R.id.w_artist, s.artist)
        for (view in listOf(R.id.w_title, R.id.w_artist)) {
            v.setTextColor(view, ink)
            v.setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_PX, minOf(real.text.h * 0.5f, real.text.w * 0.07f, 18 * real.dp))
        }
        v.setInt(R.id.w_divider, "setBackgroundColor", ink)
        val shown = if (s.artist.isEmpty()) View.GONE else View.VISIBLE
        v.setViewVisibility(R.id.w_divider, shown)
        v.setViewVisibility(R.id.w_artist, shown)

        v.setOnClickPendingIntent(R.id.w_root, open(ctx))
        for ((area, view, box) in listOf(
            Triple(R.id.w_prev_area, R.id.w_prev to "prev", real.prev),
            Triple(R.id.w_play_area, R.id.w_play to "toggle", real.play),
            Triple(R.id.w_next_area, R.id.w_next to "next", real.next),
        )) {
            place(area, box)
            v.setOnClickPendingIntent(view.first, if (s.active) command(ctx, view.second) else open(ctx))
        }
        return v
    }

    private fun views(ctx: Context, style: WidgetStyle, s: NowState, cover: Bitmap?, layout: Int): RemoteViews {
        val v = RemoteViews(ctx.packageName, layout)
        val chosen = WidgetStyle.colors[style.color.coerceIn(0, WidgetStyle.colors.lastIndex)]
        val text = if (style.filled) WidgetStyle.contentColor(chosen) else 0xFFFFFFFF.toInt()
        val symbols = if (style.filled) text else chosen
        v.setViewVisibility(R.id.w_background, if (style.filled) View.VISIBLE else View.GONE)
        v.setInt(R.id.w_background, "setColorFilter", chosen)

        if (cover != null) v.setImageViewBitmap(R.id.w_cover, cover) else v.setImageViewResource(R.id.w_cover, R.mipmap.ic_launcher)
        v.setTextViewText(R.id.w_title, s.title.ifEmpty { "HoverMusic" })
        v.setTextViewText(R.id.w_artist, s.artist)
        v.setTextColor(R.id.w_title, text)
        v.setTextColor(R.id.w_artist, text)
        val sp = listOf(12f, 14f, 17f)[style.size.coerceIn(0, 2)]
        v.setTextViewTextSize(R.id.w_title, TypedValue.COMPLEX_UNIT_SP, sp)
        v.setTextViewTextSize(R.id.w_artist, TypedValue.COMPLEX_UNIT_SP, sp - 2)

        val pad = (listOf(11, 7, 2)[style.size.coerceIn(0, 2)] * ctx.resources.displayMetrics.density).toInt()
        val open = open(ctx)
        for ((view, command) in listOf(R.id.w_prev to "prev", R.id.w_play to "toggle", R.id.w_next to "next")) {
            val icon = when (command) {
                "prev" -> R.drawable.ic_w_prev
                "next" -> R.drawable.ic_w_next
                else -> if (s.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play
            }
            if (style.filled) {
                v.setImageViewResource(view, icon)
                v.setInt(view, "setColorFilter", symbols)
            } else {
                v.setImageViewBitmap(view, circle(ctx, icon, chosen))
                v.setInt(view, "setColorFilter", 0)
            }
            v.setViewPadding(view, pad, pad, pad, pad)
            // ohne laufende Wiedergabe gibt es nichts zu steuern: dann öffnet der Knopf die App
            v.setOnClickPendingIntent(view, if (!s.active) open else command(ctx, command))
        }
        v.setOnClickPendingIntent(R.id.w_cover, open)
        v.setViewVisibility(R.id.w_progress, if (style.progress) View.VISIBLE else View.GONE)
        v.setProgressBar(R.id.w_progress, 1000, s.progress, false)
        return v
    }
}

/** Eigene Klassen, damit jedes Aussehen einzeln in der Widget-Auswahl steht. */
class VinylWidget : WidgetProvider()
class BoxWidget : WidgetProvider()

open class WidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = redraw(context)

    // Größe geändert: passendes Layout wählen
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) =
        redraw(context)

    /** Hält die App wach, bis fertig gezeichnet ist; sonst kann Android sie vorher anhalten und das Widget bleibt in der alten Größe. */
    private fun redraw(context: Context) {
        val pending = goAsync()
        Widgets.redraw(context) { pending?.finish() }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val command = intent.action?.removePrefix("app.hovermusic.widget.")
        if (command == intent.action || command == null) return super.onReceive(context, intent)
        val app = context.applicationContext
        val pending = goAsync()
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull()
            if (c != null) when (command) {
                "prev" -> c.seekToPrevious()
                "next" -> c.seekToNext()
                "toggle" -> if (c.playWhenReady && c.playbackState != Player.STATE_ENDED) c.pause() else c.play()
            }
            Handler(Looper.getMainLooper()).postDelayed({  // dem Befehl Zeit geben, beim Dienst anzukommen
                c?.release()
                pending.finish()
            }, 500)
        }, ContextCompat.getMainExecutor(app))
    }
}
