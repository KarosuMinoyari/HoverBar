package app.hovermusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val HZ = listOf("100", "200", "400", "800", "1,6k", "3,2k", "6,4k", "12,8k")

/** Equalizer wie am PC: Voreinstellungen oben, darunter acht Regler (±12 dB). Wirkt sofort. */
@Composable
fun EqDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Eq.load(ctx) }
    var db by remember { mutableStateOf(Eq.db) }
    fun change(v: List<Int>) {
        db = v
        Eq.save(ctx, v)
    }
    val preset = Eq.presetOf(db)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Equalizer") },
        text = {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Eq.PRESETS.forEachIndexed { i, p ->
                        val on = i == preset
                        Text(
                            p.name, fontSize = 13.sp,
                            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { change(p.db.toList()) }.padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
                Text(
                    if (preset >= 0) Eq.PRESETS[preset].name else "Eigene Einstellung",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                )
                Row(Modifier.fillMaxWidth().height(240.dp)) {
                    Column(Modifier.fillMaxHeight().padding(bottom = 22.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        for (t in listOf("+12", "0", "−12")) Text(t, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(4.dp))
                    for (i in 0 until Eq.BANDS) {
                        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Band(db[i], Modifier.weight(1f)) { v -> change(db.toMutableList().also { it[i] = v }) }
                            Text(HZ[i], fontSize = 9.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fertig") } },
        dismissButton = { TextButton(onClick = { change(List(Eq.BANDS) { 0 }) }) { Text("Zurücksetzen") } },
    )
}

/** Ein senkrechter Regler: ziehen oder tippen setzt den Wert (ganze dB). */
@Composable
private fun Band(value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    val knob = 18.dp
    val set by rememberUpdatedState(onChange)  // die Gesten bleiben, der Rückruf kennt die neuesten Werte
    val knobPx = with(LocalDensity.current) { knob.toPx() }
    BoxWithConstraints(modifier.width(36.dp), contentAlignment = Alignment.TopCenter) {
        val h = constraints.maxHeight.toFloat()
        fun at(y: Float): Int {
            val t = ((y - knobPx / 2) / (h - knobPx)).coerceIn(0f, 1f)
            return (Eq.MAX_DB - t * 2 * Eq.MAX_DB).roundToInt()
        }
        Box(
            Modifier.fillMaxHeight().width(36.dp)
                .pointerInput(h) { detectTapGestures { set(at(it.y)) } }
                .pointerInput(h) { detectVerticalDragGestures { change, _ -> set(at(change.position.y)) } },
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.padding(vertical = knob / 2).fillMaxHeight().width(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
            val y = (Eq.MAX_DB - value) / (2f * Eq.MAX_DB) * (h - knobPx)
            Box(
                Modifier.offset { androidx.compose.ui.unit.IntOffset(0, y.roundToInt()) }.size(knob).clip(CircleShape)
                    .background(if (value != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant),
            )
        }
    }
}
