package app.radiolab.ui.notebook

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.I18n
import app.radiolab.core.notebook.CellOutput
import app.radiolab.core.plot.compact
import app.radiolab.core.python.Control
import app.radiolab.core.python.ControlKind
import app.radiolab.core.python.TableData
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.code.BarIcon
import app.radiolab.ui.code.OutputCard
import app.radiolab.ui.code.RunOutput
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import app.radiolab.ui.theme.LocalMono
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt

/** Everything a cell has shown. [onLine] opens the editor at a line of the cell with that execution name. */
@Composable
internal fun CellOutputs(cell: CellState, height: Dp, onEnlarge: (RunOutput) -> Unit, onLine: (String, Int) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (o in cell.outputs) OutputView(cell, o, height, onEnlarge, onLine)
}

@Composable
private fun OutputView(cell: CellState, o: CellOutput, height: Dp, onEnlarge: (RunOutput) -> Unit, onLine: (String, Int) -> Unit) {
    when (o) {
        is CellOutput.Stream -> LongText(o.text, if (o.error) Lab.Critical else Lab.Text)
        is CellOutput.Value -> when {
            o.table != null -> TableView(o.table!!)
            o.latex != null -> TexView(o.latex!!, Modifier.padding(vertical = 4.dp))
            else -> LongText(o.text, Lab.CyanText)
        }
        is CellOutput.Failure -> FailureView(o, onLine)
        is CellOutput.Plot -> Card(remember(o) { RunOutput(0, o.spec.title, o.spec, null, 1.0) }, height, onEnlarge)
        is CellOutput.Picture -> Card(remember(o) { RunOutput(0, o.title, null, o.png, o.aspect) }, height, onEnlarge)
        is CellOutput.Controls -> ControlsView(cell, o, height, onEnlarge, onLine)
        is CellOutput.Other -> LongText(o.text, Lab.TextDim)
    }
}

@Composable
private fun Card(o: RunOutput, height: Dp, onEnlarge: (RunOutput) -> Unit) = OutputCard(o, height) { BarIcon(LabIcons.Enlarge, tr("Ingrandisci", "Enlarge")) { onEnlarge(o) } }

/** Short texts are shown whole; long ones scroll in their own window, so that the next cell stays close. */
@Composable
private fun LongText(text: String, color: Color) {
    val lines = remember(text) { text.trimEnd('\n').split('\n') }
    val style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current, color = color)
    SelectionContainer {
        if (lines.size <= 24) Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { Text(lines.joinToString("\n") { if (it.length > 2000) it.take(2000) + " …" else it }, style = style, softWrap = false) }
        else Column {
            LazyColumn(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(8.dp)).background(Lab.Screen).padding(horizontal = 8.dp)) { items(lines) { Text(it.take(2000).ifEmpty { " " }, style = style) } }
            Small(tr("${lines.size} righe", "${lines.size} lines"), Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun FailureView(o: CellOutput.Failure, onLine: (String, Int) -> Unit) {
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current)
    var open by remember(o) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.Critical.copy(alpha = 0.10f)).padding(10.dp)) {
        SelectionContainer { Text(if (o.message.isEmpty()) o.kind else "${o.kind}: ${o.message}", style = mono.copy(fontWeight = FontWeight.Bold), color = Lab.Critical) }
        Row {
            o.place?.let { (name, line) ->
                Text(tr("Riga $line", "Line $line"), Modifier.clickable(onClickLabel = tr("Vai alla riga", "Go to the line")) { onLine(name, line) }.padding(vertical = 10.dp).padding(end = 20.dp), style = mono.copy(textDecoration = TextDecoration.Underline), color = Lab.CyanText)
            }
            if (o.trace.size > 1) Text(if (open) tr("Nascondi il percorso", "Hide the traceback") else tr("Mostra il percorso", "Show the traceback"), Modifier.clickable { open = !open }.padding(vertical = 10.dp), style = mono.copy(textDecoration = TextDecoration.Underline), color = Lab.CyanText)
        }
        if (open) LongText(o.trace.joinToString("\n"), Lab.Text)
    }
}

@Composable
private fun TableView(t: TableData) = Column {
    val services = LocalServices.current.code
    val style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current)
    val cell = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 5.dp)

    @Composable fun column(name: String, values: List<Any?>, index: Boolean) = Column(Modifier.width(IntrinsicSize.Max).widthIn(max = 260.dp)) {
        val numbers = values.any { it is Number }
        Text(name.ifEmpty { " " }, Modifier.background(Lab.PanelHigh).then(cell), style = style.copy(fontWeight = FontWeight.Bold), textAlign = if (numbers) TextAlign.End else TextAlign.Start, maxLines = 1)
        for (v in values) Text(show(v), cell, style = style, color = if (index) Lab.TextDim else Lab.Text, textAlign = if (numbers) TextAlign.End else TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    var rows by remember(t) { mutableStateOf(12) }
    val shown = t.rows.take(rows)
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Lab.Panel).horizontalScroll(rememberScrollState())) {
        column("", t.index.take(rows), true)
        for (c in t.columns.indices) column(t.columns[c], shown.map { it[c] }, false)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Small(tr("${t.totalRows} righe × ${t.totalColumns} colonne", "${t.totalRows} rows × ${t.totalColumns} columns"))
        val link = MaterialTheme.typography.bodySmall
        if (t.rows.size > rows) Text(tr("Altre righe", "More rows"), Modifier.clickable { rows += 40 }.padding(vertical = 10.dp), style = link, color = Lab.CyanText)
        // Only a whole table is worth exporting from here: the rest is better saved by the program.
        if (t.whole) Text(tr("Esporta CSV", "Export CSV"), Modifier.clickable {
            val csv = Export.csv(listOf("index") + t.columns, t.rows.mapIndexed { i, r -> listOf(t.index[i]) + r })
            services.transfer.save("table.csv", "text/csv") { it.write(csv.toByteArray()) }
        }.padding(vertical = 10.dp), style = link, color = Lab.CyanText)
    }
}

private fun show(v: Any?): String = when (v) {
    is Double -> if (v == 0.0 || abs(v) in 1e-4..1e7) String.format(I18n.locale, "%.${(5 - floor(log10(max(abs(v), 1e-9))).toInt()).coerceIn(0, 6)}f", v).let { s -> if (s.any { it == '.' || it == ',' }) s.trimEnd('0').trimEnd('.', ',') else s } else compact(v)
    null -> ""
    else -> v.toString()
}

// Controls

@Composable
private fun ControlsView(cell: CellState, o: CellOutput.Controls, height: Dp, onEnlarge: (RunOutput) -> Unit, onLine: (String, Int) -> Unit) {
    val live by LocalServices.current.code.python.live.collectAsState()
    val group = o.group?.takeIf { it in live }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (c in o.controls) ControlView(c, group != null) { v -> if (group != null) cell.move(group, c.name, v) }
            if (group == null) Small(tr("Esegui la cella per usare i controlli.", "Run the cell to use the controls."))
        }
        for (r in o.outputs) OutputView(cell, r, height, onEnlarge, onLine)
    }
}

private fun number(v: Double, step: Double?, whole: Boolean): String {
    if (whole) return v.roundToInt().toString()
    val digits = if (step == null || step <= 0) 3 else (-floor(log10(step) + 1e-9)).toInt().coerceIn(0, 9).let { d -> if (abs(step * Math.pow(10.0, d.toDouble()) - Math.rint(step * Math.pow(10.0, d.toDouble()))) > 1e-6) d + 1 else d }
    return String.format(I18n.locale, "%.${digits}f", v)
}

private fun unit(c: Control) = if (c.unit.isEmpty()) "" else " ${c.unit}"

@Composable
private fun ControlView(c: Control, enabled: Boolean, onChange: (Any?) -> Unit) {
    val colours = SliderDefaults.colors(thumbColor = Lab.AmberText, activeTrackColor = Lab.Amber, inactiveTrackColor = Lab.PanelHigh)
    when (c.kind) {
        ControlKind.SLIDER -> {
            val low = c.min ?: 0.0
            val high = c.max ?: 1.0
            val value = c.value as? Double ?: low
            val shown = number(value, c.step, c.whole) + unit(c)
            Heading(c.label, shown)
            Slider(
                ((value - low) / (high - low)).toFloat().coerceIn(0f, 1f), { f -> snap(c, low, high, f).let { if (it != value) onChange(it) } }, enabled = enabled, colors = colours,
                modifier = Modifier.semantics { contentDescription = c.label; stateDescription = shown },
            )
        }
        ControlKind.RANGE -> {
            val low = c.min ?: 0.0
            val high = c.max ?: 1.0
            val pair = (c.value as? List<*>).orEmpty().filterIsInstance<Double>()
            val a = pair.getOrElse(0) { low }
            val b = pair.getOrElse(1) { high }
            val shown = number(a, c.step, c.whole) + " … " + number(b, c.step, c.whole) + unit(c)
            Heading(c.label, shown)
            RangeSlider(
                ((a - low) / (high - low)).toFloat().coerceIn(0f, 1f)..((b - low) / (high - low)).toFloat().coerceIn(0f, 1f),
                { r -> listOf(snap(c, low, high, r.start), snap(c, low, high, r.endInclusive)).let { if (it != pair) onChange(it) } }, enabled = enabled, colors = colours,
                modifier = Modifier.semantics { contentDescription = c.label; stateDescription = shown },
            )
        }
        ControlKind.MENU, ControlKind.FILE -> {
            Heading(c.label, "")
            if (c.options.isEmpty()) Small(tr("Nessun file adatto nel progetto.", "No suitable file in the project."))
            else ChipChoice(c.options.indices.toList(), c.value as? Int ?: -1, { c.options[it] }) { if (enabled) onChange(it) }
        }
        ControlKind.CHECK -> LabSwitch(c.label, c.value == true, enabled) { onChange(it) }
        ControlKind.BUTTON -> SecondaryButton(c.label, enabled = enabled) { onChange(true) }
        ControlKind.NUMBER -> {
            val value = c.value as? Double ?: 0.0
            Typed(c, value.let { if (it == Math.rint(it) && abs(it) < 1e15) it.toLong().toString() else it.toString() }, enabled, KeyboardType.Decimal) { s -> s.replace(',', '.').toDoubleOrNull()?.let(onChange) != null }
        }
        ControlKind.TEXT -> Typed(c, c.value as? String ?: "", enabled, KeyboardType.Text) { onChange(it); true }
    }
}

@Composable
private fun Heading(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current), color = Lab.AmberText)
}

/** What is being typed stays in the field; the program receives it only when it makes sense. */
@Composable
private fun Typed(c: Control, value: String, enabled: Boolean, keyboard: KeyboardType, onChange: (String) -> Boolean) {
    var text by remember(c.name) { mutableStateOf(value) }
    var wrong by remember(c.name) { mutableStateOf(false) }
    // The cell ran again and the control went back to its initial value.
    LaunchedEffect(value) { if (text.replace(',', '.').toDoubleOrNull() != value.toDoubleOrNull() || c.kind == ControlKind.TEXT) text = value }
    LabField(c.label + if (c.unit.isEmpty()) "" else " (${c.unit})", text, error = if (wrong) tr("Scrivi un numero", "Type a number") else null, keyboard = keyboard) {
        if (enabled) {
            text = it
            wrong = !onChange(it)
        }
    }
}

private fun snap(c: Control, low: Double, high: Double, f: Float): Double {
    val v = low + f * (high - low)
    val step = c.step?.takeIf { it > 0 } ?: return v
    val near = low + Math.rint((v - low) / step) * step
    return near.coerceIn(low, high).let { if (c.whole) Math.rint(it) else String.format(java.util.Locale.ROOT, "%.12g", it).toDouble() }
}
