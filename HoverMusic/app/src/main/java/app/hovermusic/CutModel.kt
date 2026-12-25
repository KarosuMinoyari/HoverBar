package app.hovermusic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

fun ms(v: Long) = "%d:%02d.%03d".format(v / 60000, v / 1000 % 60, v % 1000)

/** Stand des Schnittfensters, Bedienung wie im Schnittfenster von HoverBar. Alle Zeiten in ms der ungeschnittenen Datei. */
class CutModel(private val initial: String, length: Long) {
    enum class Trial { None, Remove, Keep }
    private data class Step(val cuts: String, val from: Long, val to: Long, val cut: LongRange?)

    var length by mutableLongStateOf(length); private set
    var cuts by mutableStateOf(initial); private set
    var from by mutableLongStateOf(0L); private set
    var to by mutableLongStateOf(length); private set
    /** Ausgewählter Schnitt (from..to sind dann seine Grenzen), null = neue Auswahl. */
    var cut by mutableStateOf<LongRange?>(null); private set
    /** Schnitt erst zur Probe: noch nichts übernommen. */
    var trial by mutableStateOf(Trial.None); private set
    /** Linie, die Lupe und Feinschritte bewegen: false = Anfang, true = Ende. */
    var right by mutableStateOf(false); private set
    var cursor by mutableLongStateOf(0L)
    /** Was zuletzt passiert ist. */
    var note by mutableStateOf("Hören, dann „Anfang hier“ und „Ende hier“ antippen, oder die Linien ziehen."); private set
    /** Sichtbarer Ausschnitt. */
    var start by mutableDoubleStateOf(0.0); private set
    var span by mutableDoubleStateOf(length.toDouble()); private set
    private var history by mutableStateOf(listOf<Step>())
    private var base = 0L  // Stand der Linie, bevor sie bewegt wurde

    val changed get() = cuts != initial
    val canUndo get() = history.isNotEmpty() || cuts.isNotEmpty()
    val zoomed get() = span < length - 1
    val line get() = if (right) to else from
    private val whole get() = from < GAP && to > length - GAP
    val planned get() = plan(trial)

    /** Die genaue Länge steht erst nach dem Laden der Wellenform fest. */
    fun resize(l: Long) {
        if (to == length || to > l) to = l
        from = from.coerceIn(0, (to - GAP).coerceAtLeast(0))
        if (!zoomed) span = l.toDouble()
        length = l
        show(start)
    }

    private fun remember() {
        val now = Step(cuts, from, to, cut)
        if (history.lastOrNull() != now) history = history + now
    }

    private fun plan(t: Trial): String = when (t) {
        Trial.None -> cuts
        Trial.Keep -> Cuts.keepSelection(cuts, from, to, length)
        Trial.Remove -> cut?.let { Cuts.change(cuts, it, from..to) } ?: Cuts.removeSelection(cuts, from, to)
    }

    /** Warum [t] gerade nicht geht; null = geht. */
    private fun obstacle(t: Trial): String? = when {
        cut == null && whole -> "Erst Anfang oder Ende setzen, noch ist der ganze Song ausgewählt."
        cut == from..to -> "Erst eine Linie des Schnitts verschieben."
        Cuts.kept(plan(t), length) < 1000 -> "So bliebe fast nichts vom Song übrig."
        else -> null
    }

    /** Linie anfassen, bevor sie bewegt wird. */
    fun grab(right: Boolean) {
        remember()
        this.right = right
        base = line
    }

    fun move(t: Long) {
        trial = Trial.None
        if (right) to = t.coerceIn(minOf(from + GAP, length), length) else from = t.coerceIn(0, (to - GAP).coerceAtLeast(0))
        val d = line - base
        note = "${if (right) "Ende" else "Anfang"} ${if (d < 0) "−" else "+"}${ms(abs(d))} verschoben"
    }

    /** Feinschritt; mehrere hintereinander zählt die Anzeige zusammen. */
    fun nudge(d: Long) {
        remember()
        move(line + d)
        if (line < start || line > start + span) show(line - span / 2)
    }

    fun pick(right: Boolean) {
        this.right = right
        base = line
        if (line < start || line > start + span) show(line - span / 2)
    }

    /** Gehörte Stelle als Anfang oder Ende nehmen. */
    fun setHere(right: Boolean) {
        grab(right)
        if (right && cursor <= from + GAP) from = 0
        if (!right && cursor >= to - GAP) to = length
        move(cursor)
        base = line
        note = "${if (right) "Ende" else "Anfang"} auf ${ms(line)} gesetzt"
    }

    fun select(c: LongRange?) {
        if (c == cut) return
        remember()
        trial = Trial.None
        reset(c)
        note = if (c == null) "Neue Auswahl" else "Schnitt ${ms(c.first)} bis ${ms(c.last)} ausgewählt: Linien verschieben oder Schnitt löschen."
    }

    private fun reset(c: LongRange?) {
        cut = c
        from = c?.first ?: 0
        to = c?.last?.coerceAtMost(length) ?: length
        base = line
    }

    /** Antippen: Hörstelle setzen; in einem roten Bereich auch den Schnitt auswählen (verschobene Linien bleiben). */
    fun tap(t: Long) {
        cursor = t.coerceIn(0, length)
        val hit = Cuts.removed(cuts).firstOrNull { cursor in it }
        val moved = cut?.let { it.first != from || it.last.coerceAtMost(length) != to } ?: false
        if (!moved && (hit != null || cut != null)) select(hit)
    }

    /** Schnitt zur Probe zeigen; false = geht nicht, der Grund steht in [note]. */
    fun tryOut(t: Trial): Boolean {
        obstacle(t)?.let { note = it; return false }
        trial = t
        note = "Probe: Song wäre ${ms(Cuts.kept(planned, length))} lang. Noch nichts geschnitten."
        return true
    }

    fun cancelTrial() {
        trial = Trial.None
        note = "Probe abgebrochen, nichts geschnitten."
    }

    fun apply() = commit(planned, "Geschnitten")
    fun deleteCut() { cut?.let { commit(Cuts.change(cuts, it, null), "Schnitt gelöscht") } }
    fun clear() = commit("", "Alle Schnitte entfernt")

    private fun commit(next: String, what: String) {
        val before = Cuts.kept(cuts, length)
        remember()
        cuts = next
        trial = Trial.None
        reset(null)
        note = "✓ $what: Song jetzt ${ms(Cuts.kept(cuts, length))}, vorher ${ms(before)}"
    }

    /** Letzte Aktion zurück; ist hier nichts mehr, den letzten schon gespeicherten Schnitt. */
    fun undo() {
        trial = Trial.None
        val s = history.lastOrNull()
        if (s != null) {
            history = history.dropLast(1)
            cuts = s.cuts
            cut = s.cut
            from = s.from
            to = s.to.coerceAtMost(length)
            base = line
        } else {
            cuts = Cuts.undo(cuts)
            reset(null)
        }
        note = "Zurückgenommen: Song jetzt ${ms(Cuts.kept(cuts, length))}"
    }

    fun show(at: Double) { start = at.coerceIn(0.0, (length - span).coerceAtLeast(0.0)) }
    fun showAll() { span = length.toDouble(); start = 0.0 }

    /** [factor] > 1 vergrößert; die Stelle bei [rel] (0..1 der Breite) bleibt unter dem Finger. */
    fun zoom(factor: Float, rel: Float) {
        val around = start + span * rel
        span = (span / factor).coerceIn(minOf(500.0, length.toDouble()), length.toDouble())
        show(around - span * rel)
    }

    /** Hörstelle beim Abspielen; läuft sie rechts hinaus, blättert die Welle weiter. */
    fun played(t: Long) {
        val end = start + span
        if (cursor <= end && t > end) show(t.toDouble())
        cursor = t.coerceIn(0, length)
    }

    // --- was zu hören ist ---
    fun first() = Cuts.segments(audible(), from, minOf(from + 5000, to))
    fun selection() = Cuts.segments(audible(), from, to)
    fun last() = Cuts.segments(audible(), maxOf(from, to - 5000), to)
    fun after() = Cuts.segments(cuts, to, minOf(to + 3000, length))
    /** Ab der Hörstelle; steht sie in einem Schnitt, ist auch das Weggeschnittene zu hören. */
    fun listen(): List<LongRange> {
        val at = if (cursor < length - 500) cursor else from
        val inside = Cuts.removed(cuts).firstOrNull { at >= it.first && at < it.last }
        return Cuts.segments(inside?.let { Cuts.change(cuts, it, null) } ?: cuts, at, length)
    }
    /** So klänge es nach dem Schnitt: ab 5 s vor der Naht bis 5 s danach, beim Behalten die ganze Auswahl. */
    fun trialParts(): List<LongRange> =
        if (trial == Trial.Keep) Cuts.segments(cuts, from, to)
        else Cuts.segments(planned, Cuts.original(planned, (Cuts.visible(planned, from) - 5000).coerceAtLeast(0)), minOf(to + 5000, length))

    private fun audible() = cut?.let { Cuts.change(cuts, it, null) } ?: cuts

    private companion object { const val GAP = 50L }
}
