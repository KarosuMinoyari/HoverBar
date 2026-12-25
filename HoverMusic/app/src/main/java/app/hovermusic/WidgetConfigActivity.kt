package app.hovermusic

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Erscheint beim Ablegen des Widgets und beim „Widget bearbeiten“ des Startbildschirms. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)  // Zurück-Taste: Widget nicht ablegen
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()

        setContent {
            var style by remember { mutableStateOf(WidgetStyle.load(this, id)) }
            var ok by remember { mutableStateOf(true) }
            val vinyl = remember { Widgets.vinyl(this, id) }
            MaterialTheme(colorScheme = Look.load(this).colors()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(if (id == Widgets.LOCK) "Sperrbildschirm anpassen" else "Widget anpassen", fontSize = 24.sp)
                        if (vinyl == null) Classic(style) { style = it } else Art(style, vinyl, { ok = it }) { style = it }
                        if (id != Widgets.LOCK) Text("Breite und Höhe änderst du auf dem Startbildschirm: Widget lange drücken und an den Rändern ziehen. Geht das bei dir nicht, nimm in der Widget-Auswahl „klein“ oder „groß“.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(
                            onClick = {
                                style.save(this@WidgetConfigActivity, id)
                                Widgets.redraw(this@WidgetConfigActivity)
                                setResult(RESULT_OK, result)
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth(), enabled = ok,
                        ) { Text("Fertig") }
                    }
                }
            }
        }
    }
}

/** Einstellungen des schlichten Widgets. */
@Composable
private fun Classic(style: WidgetStyle, change: (WidgetStyle) -> Unit) {
    Text(if (style.filled) "Farbe der Fläche" else "Farbe der Knöpfe")
    for (row in WidgetStyle.colors.indices.chunked(4)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (i in row) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(Color(WidgetStyle.colors[i]))
                        .border(if (style.color == i) 4.dp else 1.dp, if (style.color == i) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                        .clickable { change(style.copy(color = i)) },
                )
            }
        }
    }
    Text("Größe von Schrift und Knöpfen")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Klein", "Mittel", "Groß").forEachIndexed { i, n -> FilterChip(style.size == i, { change(style.copy(size = i)) }, { Text(n) }) }
    }
    Text("Aussehen")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(style.filled, { change(style.copy(filled = true)) }, { Text("Gefüllt") })
        FilterChip(!style.filled, { change(style.copy(filled = false)) }, { Text("Schwebend") })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Fortschrittsleiste")
            Text("Wird jede Sekunde aktualisiert und braucht etwas mehr Akku.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(style.progress, { change(style.copy(progress = it)) })
    }
}

/** Einstellungen von Schallplatte und Boxen, mit laufender Vorschau. [valid] meldet, ob alle Farbcodes stimmen. */
@Composable
private fun Art(style: WidgetStyle, vinyl: Boolean, valid: (Boolean) -> Unit, change: (WidgetStyle) -> Unit) {
    val ctx = LocalContext.current
    val now = remember { Widgets.load(ctx) }
    val cover by produceState<Bitmap?>(null) { value = withContext(Dispatchers.IO) { Widgets.cover(ctx, now.cover) } }
    Box(Modifier.fillMaxWidth().height(180.dp)) {
        val views = remember(style, cover) {
            Widgets.artViews(ctx, style, now.copy(title = now.title.ifEmpty { "Songname" }, artist = now.artist.ifEmpty { "Artist" }, playing = true), cover, vinyl)
        }
        AndroidView({ FrameLayout(it) }, Modifier.fillMaxSize()) { it.removeAllViews(); it.addView(views.apply(ctx, it)) }
    }
    val texts = remember { style.hex.map { "#%06X".format(it and 0xFFFFFF) }.toMutableStateList() }
    fun color(i: Int) = WidgetStyle.parseHex(texts[i])
    Text("Farben als Hexcode, zum Beispiel #4C8DFF")
    listOf("Start/Stopp", "Vor", "Zurück", if (vinyl) "Linien, Noten und Schrift" else "Schrift", "Hintergrund").forEachIndexed { i, name ->
        OutlinedTextField(
            value = texts[i],
            onValueChange = { t ->
                texts[i] = t.take(7)
                valid(texts.indices.all { color(it) != null })
                color(i)?.let { c -> change(style.copy(hex = style.hex.mapIndexed { j, old -> if (j == i) c else old })) }
            },
            modifier = Modifier.fillMaxWidth(), label = { Text(name) }, singleLine = true, isError = color(i) == null,
            trailingIcon = { Box(Modifier.size(28.dp).clip(CircleShape).background(Color(color(i) ?: 0)).border(1.dp, Color.Gray, CircleShape)) },
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Hintergrund anzeigen", Modifier.weight(1f))
        Switch(style.filled, { change(style.copy(filled = it)) })
    }
    if (vinyl) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Noten wandern durch die Linien")
            Text("Bewegt sich nur, solange Musik läuft und die Schallplatte zu sehen ist.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(style.notes, { change(style.copy(notes = it)) })
    }
}
