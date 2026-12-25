package app.hovermusic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Spielt im Hintergrund weiter und zeigt die Steuerung in der Benachrichtigung und auf dem Sperrbildschirm. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        Eq.load(this)
        // Equalizer wie am PC: filtert den Ton, bevor er ausgegeben wird
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(EqProcessor()))
                    .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)  // Kopfhörer raus -> Pause
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        val prefs = Prefs(this)
        // eine Wiedergabe zählt erst nach mehr als 10 s gehörter Zeit (wie am PC)
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                heard.start(mediaItem?.mediaId)
            }
        })
        session = MediaSession.Builder(this, player).build()
        // Widget bei jedem Wechsel neu zeichnen
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAYBACK_STATE_CHANGED)) publishWidget(p)
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) LastQueue.save(applicationContext, p) { Widgets.redraw(applicationContext) }
            }
        })
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        publishWidget(player)  // frisch gestartet: ein altes „läuft“ im Widget zurücksetzen
        // Schnitte: entfernte Bereiche beim Abspielen überspringen (die Datei bleibt unverändert)
        handler.post(object : Runnable {
            private var tick = 0
            override fun run() {
                heard.tick(player.isPlaying)?.let { prefs.addPlay(it) }
                skipCuts(player)
                // Fortschritt im Widget: einmal pro Sekunde, nur beim Spielen, bei Bildschirm an und wenn ein Widget ihn zeigt
                if (++tick % 10 == 0 && player.isPlaying && getSystemService(PowerManager::class.java).isInteractive &&
                    Widgets.wantsProgress(this@PlaybackService)
                ) Widgets.progress(this@PlaybackService, permille(player))
                handler.postDelayed(this, 100)
            }
        })
    }

    /** Schon beim Ausschalten starten, damit die Schallplatte beim Einschalten bereits da ist. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!Prefs(context).lockView || session?.player?.let { Widgets.now(it) }?.playing != true) return
            // fehlt die Berechtigung, verwirft Android den Start ohne Fehler
            startActivity(Intent(context, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val heard = PlayCounter()

    private fun skipCuts(p: Player) {
        if (!p.isPlaying) return
        val cuts = p.currentMediaItem?.mediaMetadata?.extras?.getString("cuts").orEmpty()
        if (cuts.isEmpty()) return
        val pos = p.currentPosition
        val r = Cuts.removed(cuts).firstOrNull { pos >= it.first && pos < it.last - 50 } ?: return
        if (p.duration <= 0 || r.last < p.duration - 300) p.seekTo(r.last)
        else if (p.repeatMode == Player.REPEAT_MODE_ONE) p.seekTo(0)
        else if (p.hasNextMediaItem()) p.seekToNextMediaItem()
        else {
            p.pause()
            p.seekTo(0)
        }
    }

    /** Fortschritt 0..1000 ohne die herausgeschnittenen Stellen. */
    private fun permille(p: Player): Int {
        val cuts = p.currentMediaItem?.mediaMetadata?.extras?.getString("cuts").orEmpty()
        val total = if (p.duration > 0) Cuts.kept(cuts, p.duration) else 0
        return if (total > 0) (Cuts.visible(cuts, p.currentPosition) * 1000 / total).toInt().coerceIn(0, 1000) else 0
    }

    private fun publishWidget(p: Player) {
        val now = Widgets.now(p, permille(p))
        if (now == null) {  // nichts geladen: letzten Titel stehen lassen
            Widgets.idle(this)
            return
        }
        LastQueue.savePosition(this, p)
        Widgets.publish(this, now)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(screenOff)
        Widgets.idle(this)
        session?.run {
            if (player.mediaItemCount > 0) LastQueue.savePosition(this@PlaybackService, player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/** Zählt eine Wiedergabe, sobald der laufende Song insgesamt mehr als 10 s gespielt hat; je Start höchstens einmal. */
class PlayCounter(private val needMs: Long = 10_000, private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    private var id: String? = null
    private var heardMs = 0L
    private var last = -1L
    private var counted = false

    fun start(songId: String?) {
        id = songId
        heardMs = 0
        last = -1
        counted = false
    }

    /** Regelmäßig aufrufen; liefert die Song-ID in dem Moment, in dem sie zählt. */
    fun tick(playing: Boolean): String? {
        val now = clock()
        if (playing && last >= 0) heardMs += (now - last).coerceIn(0, 1000)
        last = if (playing) now else -1
        if (counted || heardMs <= needMs) return null
        counted = true
        return id
    }
}
