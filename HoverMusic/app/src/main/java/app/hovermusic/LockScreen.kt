package app.hovermusic

import android.app.KeyguardManager
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun staysOpen(action: String?, playing: Boolean, locked: Boolean) = when (action) {
    Intent.ACTION_SCREEN_OFF -> playing  // pausiert: beim nächsten Mal wieder der normale Sperrbildschirm
    Intent.ACTION_SCREEN_ON -> locked  // die Sperre kommt evtl. erst verzögert, dann stört die Ansicht nur
    else -> false  // entsperrt
}

/** Die Schallplatte groß über dem Sperrbildschirm. Der Wiedergabedienst startet sie, sobald der Bildschirm ausgeht und Musik läuft. */
class LockActivity : ComponentActivity() {
    private var now by mutableStateOf(NowState())
    private var connection: ListenableFuture<MediaController>? = null
    private var player: Player? = null

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!staysOpen(intent.action, now.playing, getSystemService(KeyguardManager::class.java).isKeyguardLocked)) finish()
        }
    }

    private val swipe by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (-velocityY > 2 * kotlin.math.abs(velocityX)) unlock()  // nach oben wischen wie gewohnt
                return false
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        now = Widgets.load(this)
        ContextCompat.registerReceiver(this, screen, IntentFilter(Intent.ACTION_USER_PRESENT).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        val style = WidgetStyle.load(this, Widgets.LOCK)
        setContent { LockScreen(style, now, ::command, ::unlock) }
    }

    override fun onStart() {
        super.onStart()
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        connection = future
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            player = c
            fun show() { now = Widgets.now(c) ?: Widgets.load(this).copy(playing = false) }
            show()
            c.addListener(object : Player.Listener {
                override fun onEvents(p: Player, events: Player.Events) = show()
            })
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        connection?.let(MediaController::releaseFuture)
        player = null
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(screen)
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        swipe.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    private fun command(name: String) { player?.let { LastQueue.command(applicationContext, it, name) } }

    /** Code oder Fingerabdruck fragt Android ab; danach kommt ACTION_USER_PRESENT. */
    private fun unlock() {
        val guard = getSystemService(KeyguardManager::class.java)
        if (guard.isKeyguardLocked) guard.requestDismissKeyguard(this, null) else finish()
    }
}

@Composable
fun LockScreen(style: WidgetStyle, now: NowState, command: (String) -> Unit, unlock: () -> Unit) {
    val ctx = LocalContext.current
    val ink = style.hex[WidgetStyle.INK]
    val back = if (style.filled) Color(style.hex[WidgetStyle.BACK]) else Color.Black
    Column(Modifier.fillMaxSize().background(back).safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView({ clock(it, "HH:mm", "h:mm", 56f, ink) })
        AndroidView({ clock(it, "EEEE, d. MMMM", "EEEE, d. MMMM", 18f, ink) })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val disc = maxWidth * 0.43f  // wie w_side in widget_vinyl.xml
            val pixels = with(androidx.compose.ui.platform.LocalDensity.current) { min(disc, maxHeight).toPx() }.coerceIn(200f, 1400f)
            val cover by produceState<Bitmap?>(null, now.cover) {
                value = withContext(Dispatchers.IO) { Widgets.square(ctx, now.cover, 720) }
            }
            val views = remember(style, now, cover, pixels) {
                Widgets.artViews(ctx, style.copy(filled = false), now, cover, true, pixels)
            }
            // so hoch wie Platte, Textzeile und Abstände, damit die Zeile auch im Hochformat direkt darunter steht
            AndroidView({ FrameLayout(it) }, Modifier.size(maxWidth, min(maxHeight, disc + (TEXT_DP + 22).dp))) { box ->
                box.removeAllViews()
                box.addView(views.apply(ctx, box))
                forLock(box, command)
            }
        }
        TextButton(onClick = unlock) { Text("Entsperren", color = Color(ink), fontSize = 18.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) }
    }
}

private const val TEXT_DP = 48

/** Aus dem Widget wird die große Ansicht: Knöpfe steuern direkt, Textzeile höher und mit größerer Schrift. */
private fun forLock(box: View, command: (String) -> Unit) {
    for ((id, name) in listOf(R.id.w_prev to "prev", R.id.w_play to "toggle", R.id.w_next to "next"))
        box.findViewById<View>(id).setOnClickListener { command(name) }
    box.findViewById<View>(R.id.w_root).apply { setOnClickListener(null); isClickable = false }  // im Widget öffnet das die App
    val line = box.findViewById<View>(R.id.w_text_back).parent as View
    line.layoutParams = line.layoutParams.apply { height = (TEXT_DP * box.resources.displayMetrics.density).toInt() }
    for (id in listOf(R.id.w_title, R.id.w_artist))
        box.findViewById<TextView>(id).setAutoSizeTextTypeUniformWithConfiguration(13, 20, 1, TypedValue.COMPLEX_UNIT_SP)
}

private fun clock(ctx: Context, format24: String, format12: String, sp: Float, color: Int) = TextClock(ctx).apply {
    format24Hour = format24
    format12Hour = format12
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    setTextColor(color)
    gravity = Gravity.CENTER
}

/** Ein-/Ausschalten und die Wege zu den Berechtigungen. */
object LockSetup {
    val xiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

    /** Ohne „Über anderen Apps einblenden“ lässt Android ab Version 10 keine Ansicht aus dem Hintergrund starten. */
    fun allowed(ctx: Context) = Settings.canDrawOverlays(ctx)

    private fun app(ctx: Context) = Uri.fromParts("package", ctx.packageName, null)
    private fun details(ctx: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app(ctx))

    fun openOverlay(ctx: Context) = open(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app(ctx)))

    /** Xiaomis eigene Seite „Andere Berechtigungen“; nicht dokumentiert, deshalb mit Ausweg auf die App-Info. */
    fun openXiaomi(ctx: Context) = open(ctx, Intent("miui.intent.action.APP_PERM_EDITOR")
        .setPackage("com.miui.securitycenter").putExtra("extra_pkgname", ctx.packageName))

    fun openStyle(ctx: Context) = ctx.startActivity(
        Intent(ctx, WidgetConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, Widgets.LOCK))

    private fun open(ctx: Context, i: Intent) {
        runCatching { ctx.startActivity(i) }.onFailure { runCatching { ctx.startActivity(details(ctx)) } }
    }
}
