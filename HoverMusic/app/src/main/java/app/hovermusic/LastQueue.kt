package app.hovermusic

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** Die letzte Warteschlange, damit die Knöpfe im Widget auch weiterspielen, nachdem Android die App beendet hat. */
object LastQueue {
    private val io = Executors.newSingleThreadExecutor()
    private fun file(ctx: Context) = File(ctx.filesDir, "queue.json")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("queue", Context.MODE_PRIVATE)

    fun exists(ctx: Context) = file(ctx).exists()

    /** Nach jeder Änderung der Liste; [done] läuft, sobald sie gespeichert ist. */
    fun save(ctx: Context, p: Player, done: () -> Unit) {
        val items = List(p.mediaItemCount) { p.getMediaItemAt(it) }
        if (items.isEmpty()) return
        io.execute {
            val saved = runCatching {
                val tmp = File(ctx.filesDir, "queue.tmp")
                tmp.writeText(encode(items))
                tmp.renameTo(file(ctx))
            }.getOrDefault(false)
            if (saved) done()
        }
    }

    /** Stelle in der Liste; bei jedem Wechsel und beim Pausieren. */
    fun savePosition(ctx: Context, p: Player) {
        prefs(ctx).edit().putInt("index", p.currentMediaItemIndex)
            .putLong("pos", if (p.playbackState == Player.STATE_ENDED) 0 else p.currentPosition)
            .putBoolean("shuffle", p.shuffleModeEnabled).putInt("repeat", p.repeatMode).apply()
    }

    /** false, wenn es nichts zum Weiterspielen gibt. */
    fun restore(ctx: Context, p: Player): Boolean {
        val items = runCatching { decode(file(ctx).readText()) }.getOrDefault(emptyList())
        if (items.isEmpty()) return false
        val s = prefs(ctx)
        val index = s.getInt("index", 0)
        p.shuffleModeEnabled = s.getBoolean("shuffle", false)
        p.repeatMode = s.getInt("repeat", Player.REPEAT_MODE_OFF)
        if (index in items.indices) p.setMediaItems(items, index, s.getLong("pos", 0)) else p.setMediaItems(items)
        return true
    }

    /** Ein Knopf im Widget: "prev", "next" oder "toggle". */
    fun command(ctx: Context, p: Player, name: String) {
        val restored = p.mediaItemCount == 0
        if (restored && !restore(ctx, p)) return
        when (name) {
            "prev" -> p.seekToPrevious()
            "next" -> p.seekToNext()
            "toggle" -> if (!restored && p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE) return p.pause()
        }
        // nach einem Fehler steht der Player auf IDLE, am Ende der Liste auf ENDED: play() allein täte dann nichts
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        if (name == "toggle" && p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition()
        if (restored || name == "toggle") p.play()
    }

    private fun encode(items: List<MediaItem>) = JSONArray().apply {
        for (i in items) put(JSONObject().put("id", i.mediaId).put("uri", i.localConfiguration?.uri?.toString().orEmpty())
            .put("title", i.mediaMetadata.title?.toString().orEmpty()).put("artist", i.mediaMetadata.artist?.toString().orEmpty())
            .put("cover", i.mediaMetadata.artworkUri?.toString().orEmpty()).put("cuts", i.mediaMetadata.extras?.getString("cuts").orEmpty()))
    }.toString()

    private fun decode(text: String): List<MediaItem> {
        val a = JSONArray(text)
        return List(a.length()) {
            val o = a.getJSONObject(it)
            MediaItem.Builder().setMediaId(o.getString("id")).setUri(o.getString("uri")).setMediaMetadata(
                MediaMetadata.Builder().setTitle(o.getString("title")).setArtist(o.getString("artist"))
                    .setArtworkUri(o.getString("cover").takeIf { c -> c.isNotEmpty() }?.let(Uri::parse))
                    .setExtras(Bundle().apply { putString("cuts", o.getString("cuts")) }).build(),
            ).build()
        }
    }
}
