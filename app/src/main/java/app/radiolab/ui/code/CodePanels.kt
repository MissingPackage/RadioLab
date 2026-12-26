package app.radiolab.ui.code

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.I18n
import app.radiolab.core.code.ConsoleKind
import app.radiolab.core.code.ConsoleLine
import app.radiolab.core.code.ProjectFile
import app.radiolab.core.code.ProjectInfo
import app.radiolab.core.plot.PlotSvg
import app.radiolab.core.python.PlotDraw
import app.radiolab.core.python.PlotSpec
import app.radiolab.core.python.PythonPhase
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Guide
import app.radiolab.ui.plot.HeatData
import app.radiolab.ui.plot.Heatmap
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import app.radiolab.ui.theme.LocalMono
import java.text.DateFormat
import java.util.Date

internal fun moment(millis: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, I18n.locale).format(Date(millis))

internal fun size(bytes: Long): String = when {
    bytes < 1000 -> "$bytes B"
    bytes < 1_000_000 -> String.format(I18n.locale, "%.1f kB", bytes / 1e3)
    bytes < 1_000_000_000 -> String.format(I18n.locale, "%.1f MB", bytes / 1e6)
    else -> String.format(I18n.locale, "%.1f GB", bytes / 1e9)
}

/** Menu opened by three dots. */
@Composable
internal fun DotsMenu(label: String, vararg entries: Pair<String, () -> Unit>, icon: ImageVector = LabIcons.More) {
    var open by remember { mutableStateOf(false) }
    Box {
        BarIcon(icon, label) { open = true }
        DropdownMenu(open, { open = false }) {
            for ((text, action) in entries) DropdownMenuItem({ Text(text, style = MaterialTheme.typography.bodyMedium) }, { open = false; action() })
        }
    }
}

// Projects

@Composable
internal fun ProjectList(state: CodeState) {
    val all = LocalServices.current
    val services = all.code
    val projects = remember(state.filesVersion) { services.workspace.projects() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Body(tr("Scrivi ed esegui programmi Python su questo telefono, anche senza rete. NumPy e la libreria radiolab sono già dentro. Oppure scrivi script JavaScript che girano sul Flipper.", "Write and run Python programs on this phone, even offline. NumPy and the radiolab library are built in. Or write JavaScript scripts that run on the Flipper."), dim = true)
                WrapRow {
                    PrimaryButton(tr("Nuovo progetto", "New project")) { state.dialog = CodeDialog.NewProject }
                    SecondaryButton(tr("Importa uno ZIP", "Import a ZIP")) {
                        services.transfer.pick { name, content ->
                            services.workspace.importZip(content, name)
                            state.filesVersion++
                        }
                    }
                }
            }
        }
        if (projects.isEmpty()) item { Note(tr("Non ci sono ancora progetti. Il modo più rapido per cominciare è un nuovo progetto a partire da un esempio.", "There are no projects yet. The quickest way to start is a new project from an example.")) }
        items(projects, key = { it.name }) { ProjectRow(state, it) }
    }
}

@Composable
private fun ProjectRow(state: CodeState, p: ProjectInfo) {
    val all = LocalServices.current
    val services = all.code
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel).clickable(role = Role.Button) { state.open(services, all.preferences, p.name) }.padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LabIcons.Folder, null, Modifier.size(22.dp), tint = Lab.AmberText)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Small((if (p.fileCount == 1) tr("1 file", "1 file") else tr("${p.fileCount} file", "${p.fileCount} files")) + ", " + moment(p.modifiedMillis))
        }
        DotsMenu(
            tr("Azioni su ${p.name}", "Actions on ${p.name}"),
            tr("Rinomina", "Rename") to { state.dialog = CodeDialog.RenameProject(p.name) },
            tr("Duplica", "Duplicate") to { state.attempt(services) { services.workspace.duplicate(p.name) }; state.filesVersion++ },
            tr("Esporta ZIP", "Export ZIP") to { exportProject(state, services, p.name) },
            tr("Elimina", "Delete") to { state.dialog = CodeDialog.DeleteProject(p.name) },
        )
    }
}

// Files

@Composable
internal fun FilePanel(state: CodeState) {
    val services = LocalServices.current.code
    val project = state.project ?: return
    val files = remember(project, state.filesVersion) { state.attempt(services) { services.workspace.files(project) }.orEmpty() }
    LazyColumn(Modifier.fillMaxSize().background(Lab.Background)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("File", "Files"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                DotsMenu(
                    tr("Nuovo", "New"),
                    tr("Nuovo notebook", "New notebook") to { state.newNotebook(services) },
                    tr("Nuovo script per il Flipper", "New script for the Flipper") to { state.dialog = CodeDialog.NewScript },
                    tr("Nuovo file", "New file") to { state.dialog = CodeDialog.NewFile("") },
                    icon = LabIcons.Add,
                )
                DotsMenu(
                    tr("Altre azioni sui file", "More file actions"),
                    tr("Importa un file", "Import a file") to {
                        services.transfer.pick { name, content ->
                            services.workspace.importFile(project, name, content)
                            state.filesVersion++
                        }
                    },
                    tr("Aggiorna l'elenco", "Refresh the list") to { state.filesVersion++ },
                )
            }
        }
        items(files, key = { it.path }) { FileRow(state, project, it) }
    }
}

@Composable
private fun FileRow(state: CodeState, project: String, f: ProjectFile) {
    val services = LocalServices.current.code
    val open = state.active?.path == f.path
    Row(
        Modifier.fillMaxWidth().background(if (open) Lab.PanelHigh else Lab.Background)
            .clickable(enabled = !f.directory, role = Role.Button) { state.openFile(services, f.path) }.padding(start = 12.dp + 14.dp * f.depth),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (f.directory) LabIcons.Folder else LabIcons.File, null, Modifier.size(17.dp), tint = if (f.directory) Lab.AmberText else Lab.TextDim)
        Column(Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 5.dp)) {
            Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!f.directory) Text(size(f.size), style = MaterialTheme.typography.labelSmall, color = Lab.TextDim)
        }
        val rename = tr("Rinomina", "Rename") to { state.dialog = CodeDialog.RenameFile(f.path) }
        val delete = tr("Elimina", "Delete") to { state.dialog = CodeDialog.DeleteFile(f.path, f.directory) }
        val actions = tr("Azioni su ${f.name}", "Actions on ${f.name}")
        if (f.directory) DotsMenu(actions, tr("Nuovo file qui", "New file here") to { state.dialog = CodeDialog.NewFile(f.path) }, rename, delete)
        else DotsMenu(
            actions,
            tr("Esporta", "Export") to {
                state.saveAll(services)
                services.transfer.save(f.name, "application/octet-stream") { out -> services.workspace.file(project, f.path).inputStream().use { it.copyTo(out) } }
            },
            tr("Duplica", "Duplicate") to {
                state.saveAll(services)
                state.attempt(services) { services.workspace.duplicateFile(project, f.path) }
                state.filesVersion++
            },
            rename, delete,
        )
    }
}

// Console

@Composable
internal fun ConsolePane(state: CodeState) {
    val services = LocalServices.current.code
    val lab = services.python
    val console by lab.console.collectAsState()
    val prompt by lab.prompt.collectAsState()
    val status by lab.status.collectAsState()
    val last by lab.last.collectAsState()
    val list = rememberLazyListState()
    // Follows the output, unless the user has scrolled up to read.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list.isScrollInProgress) { if (!list.isScrollInProgress) follow = !list.canScrollForward }
    LaunchedEffect(console) { if (follow && console.lines.isNotEmpty()) list.scrollToItem(console.lines.size) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                last?.takeIf { status.phase != PythonPhase.RUNNING }?.let { r ->
                    listOfNotNull(r.title, String.format(I18n.locale, "%.2f s", r.seconds), r.memoryBytes?.let { tr("memoria ", "memory ") + size(it) }).joinToString(", ")
                } ?: if (status.phase == PythonPhase.RUNNING) tr("In esecuzione…", "Running…") else tr("Uscita dei programmi", "Program output"),
                Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Lab.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            TextKey(tr("Pulisci", "Clear"), tr("Pulisci l'uscita", "Clear the output")) { lab.clearConsole() }
        }
        SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize().background(Lab.Screen), list, contentPadding = PaddingValues(12.dp)) {
                if (console.dropped > 0) item { Small(tr("Le prime ${console.dropped} righe non vengono conservate.", "The first ${console.dropped} lines are not kept.")) }
                items(console.lines, key = { it.number }) { Line(state, it) }
                item { Box(Modifier.height(1.dp)) }
            }
        }
        val waiting = prompt != null
        val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current, color = Lab.Text)
        Row(Modifier.fillMaxWidth().background(Lab.Panel).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Mono(if (waiting) "?" else ">>>", color = if (waiting) Lab.AmberText else Lab.CyanText)
            val hint = if (waiting) tr("Il programma aspetta una risposta", "The program is waiting for an answer") else tr("Una riga di Python", "A line of Python")
            BasicTextField(
                state.consoleLine, { state.consoleLine = it }, Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 13.dp).semantics { contentDescription = hint },
                textStyle = style, singleLine = true, cursorBrush = SolidColor(Lab.AmberText),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { state.runLine(services) }),
                decorationBox = { inner -> Box { if (state.consoleLine.isEmpty()) Text(hint, style = style, color = Lab.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } },
            )
            TextKey(if (waiting) tr("Invia", "Send") else tr("Esegui", "Run"), if (waiting) tr("Invia la risposta", "Send the answer") else tr("Esegui la riga", "Run the line")) { state.runLine(services) }
        }
    }
}

@Composable
private fun Line(state: CodeState, l: ConsoleLine) {
    val services = LocalServices.current.code
    val color = when (l.kind) {
        ConsoleKind.OUTPUT -> Lab.Text
        ConsoleKind.ERROR -> Lab.Critical
        ConsoleKind.VALUE -> Lab.CyanText
        ConsoleKind.COMMAND -> Lab.AmberText
        ConsoleKind.INPUT -> Lab.Good
        ConsoleKind.NOTE -> Lab.TextDim
    }
    val file = l.file
    val base = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current)
    if (file != null) Text(l.text, Modifier.clickable(onClickLabel = tr("Vai alla riga", "Go to the line")) { state.openFile(services, file, l.row) }.padding(vertical = 5.dp), style = base.copy(textDecoration = TextDecoration.Underline), color = color)
    else Text(l.text.ifEmpty { " " }, style = base, color = color)
}

// Plots

private val COLORS = mapOf("amber" to Lab.Amber, "cyan" to Lab.Cyan, "rose" to Lab.Rose, "violet" to Lab.Violet)

private fun series(spec: PlotSpec): List<Series> {
    val order = COLORS.values.toList()
    var next = 0
    return spec.series.map { s ->
        val given = COLORS[s.color]
        val position = if (given == null) next++ else 0
        val draw = when (s.draw) {
            PlotDraw.LINE -> Draw.LINE
            PlotDraw.PATH -> Draw.PATH
            PlotDraw.STEP -> Draw.STEP
            PlotDraw.STEM -> Draw.STEM
            PlotDraw.POINTS -> Draw.POINTS
            PlotDraw.BARS -> Draw.BARS
            PlotDraw.BAND -> Draw.BAND
        }
        // From the fifth series the colours start again, told apart by the dashes.
        Series(s.label, s.x, s.y, given ?: order[position % order.size], draw, s.upper, s.width ?: 1.0, s.dashed || position >= order.size, pointRadius = s.size?.toFloat() ?: 3f, inLegend = s.label.isNotEmpty())
    }
}

@Composable
internal fun Drawing(spec: PlotSpec, height: Dp) {
    val series = remember(spec) { series(spec) }
    val guides = remember(spec) { spec.guides.map { Guide(it.value, it.label, Lab.TextDim, it.vertical) } }
    val x = Axis(spec.x.label, spec.x.unit, spec.x.min, spec.x.max)
    val y = Axis(spec.y.label, spec.y.unit, spec.y.min, spec.y.max, spec.y.log)
    val heat = spec.heat
    if (heat != null) Heatmap(remember(spec) { HeatData(heat.x, heat.y, heat.z) }, x, y, heat.label, heat.low, heat.high, height = height, points = series)
    else Plot(series, x, y, height = height, guides = guides, equalAspect = spec.equal)
}

/** The numbers of a plot, one row per point. */
private fun table(spec: PlotSpec): String {
    spec.heat?.let { h -> return Export.csv(listOf(spec.x.label.ifEmpty { "x" }, spec.y.label.ifEmpty { "y" }, h.label.ifEmpty { "value" }), h.x.indices.flatMap { c -> h.y.indices.map { r -> listOf(h.x[c], h.y[r], h.z[c][r]) } }) }
    val rows = spec.series.flatMapIndexed { i, s -> s.x.indices.map { k -> listOf(s.label.ifEmpty { "${i + 1}" }, s.x[k], s.y[k], s.upper?.get(k)) } }
    return Export.csv(listOf("series", "x", "y", "upper"), rows)
}

@Composable
internal fun OutputCard(o: RunOutput, height: Dp, trailing: @Composable () -> Unit) {
    val services = LocalServices.current.code
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(o.title.ifEmpty { tr("Senza titolo", "Untitled") }, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val name = o.title.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").take(40).ifEmpty { "plot" }
            DotsMenu(
                tr("Azioni sul grafico", "Plot actions"),
                *if (o.plot != null) arrayOf(
                    tr("Esporta il disegno (SVG)", "Export the drawing (SVG)") to { val svg = PlotSvg.draw(o.plot); services.transfer.save("$name.svg", "image/svg+xml") { it.write(svg.toByteArray()) } },
                    tr("Esporta i dati (CSV)", "Export the data (CSV)") to { val csv = table(o.plot); services.transfer.save("$name.csv", "text/csv") { it.write(csv.toByteArray()) } },
                ) else arrayOf(tr("Esporta l'immagine (PNG)", "Export the picture (PNG)") to { services.transfer.save("$name.png", "image/png") { it.write(o.png ?: ByteArray(0)) } }),
            )
            trailing()
        }
        if (o.plot != null) {
            Drawing(o.plot, height)
            if (o.plot.series.any { it.reduced }) Small(tr("I punti sono troppi per disegnarli tutti: si vedono gli estremi di ogni intervallo, o un campione.", "There are too many points to draw them all: the extremes of each interval, or a sample, are shown."), Modifier.padding(top = 6.dp))
        } else {
            val image = remember(o) { o.png?.let(services.decodeImage) }
            if (image != null) Image(image, o.title, Modifier.fillMaxWidth().heightIn(max = height * 1.6f).aspectRatio(o.aspect.toFloat().coerceIn(0.2f, 5f), matchHeightConstraintsFirst = false), contentScale = ContentScale.Fit)
            else Note(tr("L'immagine non si può mostrare.", "The picture cannot be shown."))
        }
    }
}

@Composable
internal fun PlotsPane(state: CodeState) {
    val lab = LocalServices.current.code.python
    val outputs by lab.outputs.collectAsState()
    if (outputs.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Body(tr("I grafici compaiono qui quando un programma chiama radiolab.plot o plt.show().", "Plots appear here when a program calls radiolab.plot or plt.show()."), dim = true)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = (maxHeight * 0.42f).coerceIn(190.dp, 340.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(outputs, key = { it.number }) { o -> OutputCard(o, height) { BarIcon(LabIcons.Enlarge, tr("Ingrandisci", "Enlarge")) { state.enlarged = o } } }
        }
    }
}

/** One plot over the whole section. */
@Composable
internal fun EnlargedOutput(state: CodeState, o: RunOutput) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Lab.Background).clickable(enabled = false) {}.padding(8.dp)) {
        val height = (maxHeight - 170.dp).coerceAtLeast(160.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { OutputCard(o, height) { BarIcon(LabIcons.Close, tr("Riduci", "Reduce")) { state.enlarged = null } } }
    }
}

// Variables

@Composable
internal fun VariablesPane(state: CodeState) {
    val lab = LocalServices.current.code.python
    val variables by lab.variables.collectAsState()
    val notebook = state.active?.notebook
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (variables.isEmpty()) item { Body(if (notebook != null) tr("Dopo l'esecuzione di una cella qui trovi le variabili in memoria.", "After running a cell, the variables in memory are listed here.") else tr("Dopo un'esecuzione qui trovi le variabili rimaste in memoria. Le righe scritte nell'uscita possono usarle.", "After a run, the variables left in memory are listed here. Lines typed in the output view can use them."), dim = true) }
        else item { SecondaryButton(tr("Dimentica le variabili", "Forget the variables")) { if (!lab.busy) notebook?.restart() ?: lab.resetVariables() } }
        items(variables, key = { it.name }) { v ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.Panel)
                    .clickable(notebook == null, tr("Scrivi il nome nella console", "Type the name in the console")) { state.consoleLine += v.name; state.view = CodeView.OUTPUT; state.side = CodeView.OUTPUT }.padding(10.dp),
            ) {
                Row {
                    Mono(v.name, Modifier.weight(1f), Lab.AmberText)
                    Mono(v.type, color = Lab.TextDim)
                }
                Text(v.summary, style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current, fontWeight = FontWeight.Normal), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
