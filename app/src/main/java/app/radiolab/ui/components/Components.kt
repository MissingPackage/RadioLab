package app.radiolab.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.radiolab.core.ble.Origin
import app.radiolab.core.tr
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import kotlin.math.max
import kotlin.math.roundToInt

/** Row that wraps by itself. */
@Composable
fun WrapRow(modifier: Modifier = Modifier, horizontal: Dp = 8.dp, vertical: Dp = 8.dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val gapX = horizontal.roundToPx()
        val gapY = vertical.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val items = measurables.map { it.measure(loose) }
        val xs = IntArray(items.size)
        val ys = IntArray(items.size)
        var x = 0
        var y = 0
        var row = 0
        var widest = 0
        for ((i, p) in items.withIndex()) {
            if (x > 0 && x + p.width > constraints.maxWidth) { x = 0; y += row + gapY; row = 0 }
            xs[i] = x
            ys[i] = y
            x += p.width + gapX
            widest = max(widest, x - gapX)
            row = max(row, p.height)
        }
        layout(widest.coerceIn(constraints.minWidth, constraints.maxWidth), (y + row).coerceAtLeast(constraints.minHeight)) {
            items.forEachIndexed { i, p -> p.placeRelative(xs[i], ys[i]) }
        }
    }
}

/** Choice button: the touch area is at least 40 dp even if the mark is smaller. */
@Composable
fun LabChip(label: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier.heightIn(min = 40.dp).clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Lab.PanelHigh)
            .border(1.dp, if (selected) Lab.Amber else Lab.Line, shape)
            .selectable(selected, enabled, Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.typography.labelLarge,
            color = when { !enabled -> Lab.TextDim.copy(alpha = 0.5f); selected -> MaterialTheme.colorScheme.onPrimaryContainer; else -> Lab.Text },
        )
    }
}

@Composable
fun <T> ChipChoice(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    WrapRow(modifier, 6.dp, 6.dp) { for (o in options) LabChip(label(o), o == selected) { onSelect(o) } }
}

/** Top-level tabs of a lab, scrolling horizontally: the selected one is brought into view. */
@Composable
fun <T> ToolTabs(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) =
    ScrollingChoice(options, selected, label, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), onSelect)

@Composable
fun <T> ScrollingChoice(options: List<T>, selected: T, label: (T) -> String, padding: Modifier = Modifier, onSelect: (T) -> Unit) {
    val scroll = rememberScrollState()
    val positions = remember { mutableStateMapOf<T, Int>() }
    val at = positions[selected]
    val margin = with(LocalDensity.current) { 48.dp.roundToPx() }
    LaunchedEffect(selected, at) { if (at != null) scroll.animateScrollTo((at - margin).coerceAtLeast(0)) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).then(padding), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (o in options) LabChip(label(o), o == selected, Modifier.onGloballyPositioned { positions[o] = it.positionInParent().x.roundToInt() }) { onSelect(o) }
    }
}

@Composable
fun Panel(title: String? = null, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            trailing?.invoke()
        }
        content()
    }
}

/**
 * Layout of a lab. On a phone the plots stay fixed at the top while the sliders are
 * adjusted; with enough width (unfolded device) plots and controls sit side by side.
 */
@Composable
fun LabPane(plots: @Composable ColumnScope.(wide: Boolean) -> Unit, controls: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 660.dp
        if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1.35f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { plots(true) }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { controls() }
        } else {
            val limit = maxHeight * 0.56f
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().heightIn(max = limit).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { plots(false) }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { controls() }
            }
        }
    }
}

/** Slider with a name, a numeric value and, if needed, an explanation. */
@Composable
fun LabSlider(label: String, value: Double, range: ClosedFloatingPointRange<Double>, text: String, modifier: Modifier = Modifier, steps: Int = 0, onChange: (Double) -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current), color = Lab.AmberText)
        }
        Slider(
            value.toFloat().coerceIn(range.start.toFloat(), range.endInclusive.toFloat()), { onChange(it.toDouble()) },
            Modifier.height(36.dp).semantics { contentDescription = label; stateDescription = text },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat(), steps = steps,
            colors = SliderDefaults.colors(thumbColor = Lab.AmberText, activeTrackColor = Lab.Amber, inactiveTrackColor = Lab.PanelHigh, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
        )
    }
}

@Composable
fun IntSlider(label: String, value: Int, range: IntRange, text: String = "$value", onChange: (Int) -> Unit) =
    LabSlider(label, value.toDouble(), range.first.toDouble()..range.last.toDouble(), text) { onChange(it.roundToInt()) }

@Composable
fun LabSwitch(label: String, checked: Boolean, enabled: Boolean = true, detail: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled, Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (enabled) Lab.Text else Lab.TextDim)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Lab.TextDim)
        }
        Switch(checked, null, enabled = enabled)
    }
}

@Composable
fun LabField(label: String, value: String, modifier: Modifier = Modifier, error: String? = null, mono: Boolean = true, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, onChange: (String) -> Unit) {
    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine, isError = error != null,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = if (mono) LocalMono.current else null),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        )
        if (error != null) Text(error, Modifier.padding(start = 4.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall, color = Lab.Critical)
    }
}

/** Random seed field with the button to change it. */
@Composable
fun SeedRow(seed: Long, onChange: (Long) -> Unit) {
    var text by remember(seed) { mutableStateOf(seed.toString()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LabField(tr("Seme casuale", "Random seed"), text, Modifier.weight(1f), error = if (text.toLongOrNull() == null) tr("Serve un numero intero", "A whole number is needed") else null, keyboard = KeyboardType.Number) {
            text = it
            it.toLongOrNull()?.let(onChange)
        }
        SecondaryButton(tr("Nuovo", "New")) { onChange(seed + 1) }
    }
}

@Composable
fun PrimaryButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 44.dp), enabled = enabled, shape = RoundedCornerShape(8.dp)) { Text(label) }

@Composable
fun SecondaryButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(
        onClick, modifier.heightIn(min = 44.dp), enabled = enabled, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Lab.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (enabled) Lab.CyanText else Lab.TextDim), contentPadding = PaddingValues(horizontal = 14.dp),
    ) { Text(label) }

/** Name–value row with the number in a monospaced font. */
@Composable
fun Reading(name: String, value: String, modifier: Modifier = Modifier, color: Color = Lab.Text, origin: Origin? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Lab.TextDim)
        if (origin != null) OriginTag(origin, Modifier.padding(end = 8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current, fontWeight = FontWeight.Bold), color = color)
    }
}

/** Always tells measured from made-up values, in words and not only by colour. */
@Composable
fun OriginTag(origin: Origin, modifier: Modifier = Modifier) {
    val c = when (origin) { Origin.MEASURED -> Lab.Good; Origin.SIMULATED -> Lab.Warning; Origin.DECLARED -> Lab.TextDim }
    Text(
        origin.label, modifier.border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall, color = c,
    )
}

enum class NoteKind { INFO, WARNING, ERROR, GOOD }

@Composable
fun Note(text: String, kind: NoteKind = NoteKind.INFO, modifier: Modifier = Modifier) {
    val (c, title) = when (kind) {
        NoteKind.INFO -> Lab.CyanText to null
        NoteKind.WARNING -> Lab.Warning to tr("Attenzione", "Warning")
        NoteKind.ERROR -> Lab.Critical to tr("Errore", "Error")
        NoteKind.GOOD -> Lab.Good to null
    }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.09f)).padding(12.dp)) {
        if (title != null) Text(title, style = MaterialTheme.typography.labelMedium, color = c)
        Text(text, style = MaterialTheme.typography.bodySmall, color = Lab.Text)
    }
}

@Composable
fun Body(text: String, modifier: Modifier = Modifier, dim: Boolean = false) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = if (dim) Lab.TextDim else Lab.Text)

@Composable
fun Small(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = Lab.TextDim)

@Composable
fun Mono(text: String, modifier: Modifier = Modifier, color: Color = Lab.Text) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current), color = color)

/** Expandable section, closed at first unless stated otherwise. */
@Composable
fun Expandable(title: String, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(initiallyOpen) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (open) tr("Chiudi", "Close") else tr("Apri", "Open")) { open = !open }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(if (open) "−" else "+", style = MaterialTheme.typography.titleMedium.copy(fontFamily = LocalMono.current), color = Lab.AmberText)
        }
        if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Lab.PanelHigh)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Lab.Cyan))
    }
}

@Composable
fun Gap(size: Dp = 8.dp) = Spacer(Modifier.height(size).width(size))

@Composable
fun MinTouch(content: @Composable () -> Unit) = Box(Modifier.defaultMinSize(48.dp, 48.dp), Alignment.Center) { content() }
