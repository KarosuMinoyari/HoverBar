package app.hovermusic

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat

/**
 * Songs, die schon auf dem Handy liegen (Downloads, andere Musik-Apps …), ohne den Cloud-Ordner.
 * Sie kommen aus der Mediathek von Android; "Auf dem Handy" spielt sie ab, "In die Bibliothek übernehmen" legt eine Kopie in den Cloud-Ordner,
 * wo HoverBar am PC sie wie jede Datei "<Künstler> - <Titel>.mp3/.m4a" einliest.
 */
object DeviceMusic {
    const val PREFIX = "dev:"

    val permission: String get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    /** Name der Zieldatei im Cloud-Ordner: "<Künstler> - <Titel>.<Endung>" ohne Zeichen, die Windows nicht mag. */
    fun targetName(artist: String, title: String, ext: String): String {
        val name = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ").ifEmpty { "Song" }
        return name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ").trim().take(120).trim() + "." + ext.lowercase()
    }

    /** MediaStore meldet "<unknown>" für fehlende Künstler. */
    internal fun clean(artist: String?) = artist?.takeUnless { it.isBlank() || it == "<unknown>" }.orEmpty()

    fun load(ctx: Context): List<Song> {
        val out = ArrayList<Song>()
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cols = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DISPLAY_NAME,
        )
        ctx.contentResolver.query(
            uri, cols, "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 30000", null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val file = c.getString(5) ?: continue
                if (!file.endsWith(".mp3", true) && !file.endsWith(".m4a", true)) continue  // nur, was HoverBar am PC einliest
                out.add(
                    Song(
                        id = PREFIX + id, file = file, title = c.getString(1)?.ifBlank { null } ?: file.substringBeforeLast('.'),
                        artist = clean(c.getString(2)), durationSec = (c.getLong(3) / 1000).toInt(),
                        uri = ContentUris.withAppendedId(uri, id),
                        coverUri = Uri.parse("content://media/external/audio/albumart/${c.getLong(4)}"), lyricsUri = null,
                    ),
                )
            }
        }
        return out
    }
}
