package app.radiolab.ui.code

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.radiolab.core.code.Cells
import app.radiolab.core.notebook.PercentFile
import app.radiolab.core.python.PythonPhase
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.ToolTabs
import app.radiolab.ui.notebook.NotebookPane
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import app.radiolab.ui.theme.LocalMono
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Programming section. On a phone one view at a time, chosen from the tabs; on a wide screen the
 * files, the editor and a second view side by side. The state does not depend on the layout: opening
 * or closing a foldable moves the panes and touches neither the text nor the running program.
 */
@Composable
fun CodeScreen(state: CodeState) {
    val all = LocalServices.current
    val services = all.code
    val python by services.python.status.collectAsState()
    LaunchedEffect(Unit) { state.restore(services, all.preferences) }
    LaunchedEffect(python.phase) { if (python.phase == PythonPhase.READY || python.phase == PythonPhase.OFF) state.reload(services) }
    for (d in state.tabs) key(d) { AutoSave(state, d, services) }
    LaunchedEffect(state.active, state.tabs.size, state.explorer, state.split) {
        delay(300)
        state.remember(all.preferences)
    }

    Box(Modifier.fillMaxSize()) {
        if (state.project == null) { if (state.learning) LearningList(state) else ProjectList(state) } else Laboratory(state)
        state.enlarged?.let { EnlargedOutput(state, it) }
        state.dialog?.let { CodeDialogs(state, it) }
    }
}

@Composable
private fun AutoSave(state: CodeState, d: Document, services: CodeServices) = LaunchedEffect(d.revision) {
    if (d.unsaved) {
        delay(1200)
        state.save(services, d, snapshot = false)
    }
}

@Composable
private fun Laboratory(state: CodeState) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth >= 660.dp
    val total = maxWidth
    val typing = LocalKeyboardVisible.current
    val plots = LocalServices.current.code.python.outputs.collectAsState().value.size
    // The number tells that a program has drawn something while another view was open.
    val label = { v: CodeView -> if (v == CodeView.PLOTS && plots > 0) "${v.label} $plots" else v.label }
    val views = CodeView.of(state.active)
    val view = state.view.takeIf { it in views } ?: CodeView.EDITOR
    val side = state.side.takeIf { it in views } ?: if (CodeView.FLIPPER in views) CodeView.FLIPPER else CodeView.VARIABLES
    Column(Modifier.fillMaxSize()) {
        CodeBar(state, wide)
        if (!wide) {
            if (!typing) ToolTabs(views, view, label) { state.view = it }
            Box(Modifier.weight(1f).fillMaxWidth()) { View(state, view) }
            return@Column
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            if (state.explorer) {
                Box(Modifier.width(200.dp).fillMaxHeight()) { FilePanel(state) }
                Box(Modifier.width(1.dp).fillMaxHeight().background(Lab.Line))
            }
            Row(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.weight(state.split).fillMaxHeight()) { EditorPane(state) }
                Divider(state, (total - if (state.explorer) 200.dp else 0.dp).value)
                Column(Modifier.weight(1 - state.split).fillMaxHeight()) {
                    ToolTabs(views.filter { it != CodeView.FILES && it != CodeView.EDITOR }, side, label) { state.side = it }
                    Box(Modifier.weight(1f)) { View(state, side) }
                }
            }
        }
    }
}

@Composable
private fun View(state: CodeState, view: CodeView) {
    when (view) {
        CodeView.FILES -> FilePanel(state)
        CodeView.EDITOR -> EditorPane(state)
        CodeView.OUTPUT -> ConsolePane(state)
        CodeView.PLOTS -> PlotsPane(state)
        CodeView.VARIABLES -> VariablesPane(state)
        CodeView.FLIPPER -> ScriptPane(state)
        CodeView.GUIDE -> if (state.active?.isScript == true) ScriptGuide(state) else GuidePane(state)
    }
}

/** Border between the two panes: drag it to give room to one or the other. */
@Composable
private fun Divider(state: CodeState, widthDp: Float) {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val drag = rememberDraggableState { state.split = (state.split + it / density / widthDp).coerceIn(CodeState.MIN_SPLIT, CodeState.MAX_SPLIT) }
    Box(
        Modifier.width(14.dp).fillMaxHeight().draggable(drag, Orientation.Horizontal).semantics { contentDescription = tr("Trascina per ridimensionare", "Drag to resize") },
        Alignment.Center,
    ) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(Lab.Line))
        Box(Modifier.size(5.dp, 44.dp).clip(RoundedCornerShape(3.dp)).background(Lab.TextDim.copy(alpha = 0.6f)))
    }
}

@Composable
internal fun BarIcon(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Lab.TextDim, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (enabled) tint else tint.copy(alpha = 0.35f))
    }

@Composable
private fun CodeBar(state: CodeState, wide: Boolean) {
    val all = LocalServices.current
    val services = all.code
    val phase = services.python.status.collectAsState().value.phase
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BarIcon(LabIcons.Back, tr("Tutti i progetti", "All projects")) { state.closeProject(services, all.preferences) }
        if (wide) BarIcon(LabIcons.Sidebar, if (state.explorer) tr("Nascondi i file", "Hide the files") else tr("Mostra i file", "Show the files")) { state.explorer = !state.explorer }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(state.project.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(targetLine(state, services, phase), style = MaterialTheme.typography.labelSmall, color = Lab.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BarMenu(state, editing = state.active != null && (wide || state.view == CodeView.EDITOR))
        if (state.active?.isScript == true && phase != PythonPhase.RUNNING && phase != PythonPhase.STOPPING) { if (!wide) FlipperButton(state) } else RunButton(state, phase)
    }
}

private fun targetLine(state: CodeState, services: CodeServices, phase: PythonPhase): String {
    val where = tr("su questo telefono", "on this phone")
    return when (phase) {
        PythonPhase.STARTING -> tr("Python si avvia $where…", "Python is starting $where…")
        PythonPhase.RUNNING -> tr("In esecuzione: ", "Running: ") + services.python.current.value
        PythonPhase.STOPPING -> tr("Arresto in corso…", "Stopping…")
        else -> if (state.active?.isScript == true) tr("${state.active?.name}: gira sul Flipper", "${state.active?.name}: runs on the Flipper") else if (state.active?.notebook != null) tr("Esegui: la cella scelta, Python $where", "Run: the selected cell, Python $where") else state.target(services)?.let { tr("Esegui: $it, Python $where", "Run: $it, Python $where") } ?: tr("Nessun programma da eseguire", "No program to run")
    }
}

/** Opens the pane of the actions on the Flipper: it does not run anything by itself. */
@Composable
private fun FlipperButton(state: CodeState) {
    val services = LocalServices.current.code
    if (state.view != CodeView.FLIPPER) TextKey(tr("Al Flipper", "To the Flipper"), tr("Carica ed esegui sul Flipper", "Upload and run on the Flipper")) {
        state.active?.handle?.hideKeyboard()
        state.run(services)
    }
}

@Composable
private fun RunButton(state: CodeState, phase: PythonPhase) {
    val services = LocalServices.current.code
    val running = phase == PythonPhase.RUNNING || phase == PythonPhase.STOPPING || phase == PythonPhase.STARTING
    val label = if (running) tr("Ferma", "Stop") else tr("Esegui", "Run")
    val enabled = phase != PythonPhase.STOPPING && phase != PythonPhase.STARTING
    Row(
        Modifier.padding(start = 4.dp, end = 6.dp).height(44.dp).clip(RoundedCornerShape(8.dp)).background((if (running) Lab.Critical else Lab.AmberText).copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled, role = Role.Button) { if (running) state.active?.notebook?.takeIf { it.running }?.stop() ?: services.python.stop() else state.run(services) }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(if (running) LabIcons.Stop else LabIcons.Run, null, Modifier.size(18.dp), tint = Color(0xFF2A1800))
        Text(label, style = MaterialTheme.typography.labelLarge, color = Color(0xFF2A1800))
    }
}

@Composable
private fun BarMenu(state: CodeState, editing: Boolean) {
    val services = LocalServices.current.code
    var open by remember { mutableStateOf(false) }
    val doc = state.active
    Box {
        BarIcon(LabIcons.More, tr("Altri comandi", "More commands")) { open = true }
        DropdownMenu(open, { open = false }) {
            @Composable fun entry(label: String, enabled: Boolean = true, action: () -> Unit) =
                DropdownMenuItem({ Text(label, style = MaterialTheme.typography.bodyMedium) }, { open = false; action() }, enabled = enabled)
            val notebook = doc?.notebook
            if (notebook != null) {
                val idle = !notebook.running
                entry(tr("Esegui tutte le celle", "Run all cells"), idle) { notebook.runAll() }
                entry(tr("Dimentica le variabili", "Forget the variables"), idle) { notebook.restart() }
                entry(tr("Ricomincia ed esegui tutto", "Start afresh and run all"), idle) { notebook.restartAndRunAll() }
                entry(tr("Cancella tutti i risultati", "Clear all results"), idle) { notebook.clearResults() }
                entry(tr("Esporta il notebook (.ipynb)", "Export the notebook (.ipynb)")) {
                    state.save(services, doc, snapshot = true)
                    val text = notebook.write()
                    services.transfer.save(doc.name, "application/x-ipynb+json") { it.write(text.toByteArray()) }
                }
                entry(tr("Esporta come programma (.py)", "Export as a program (.py)")) {
                    val text = PercentFile.write(notebook.contents())
                    services.transfer.save(doc.name.removeSuffix(".ipynb") + ".py", "text/x-python") { it.write(text.toByteArray()) }
                }
                entry(tr("Versioni precedenti", "Earlier versions")) { state.dialog = CodeDialog.History(doc) }
            } else if (doc != null) {
                if (editing) entry(tr("Cerca e sostituisci", "Find and replace")) { state.searching = true }
                if (editing && doc.isPython) {
                    entry(tr("Esegui la selezione", "Run the selection"), doc.hasSelection) { state.run(services, CodeState.Part.SELECTION) }
                    // Looked at only while the menu is open: the text can be long.
                    if (open && Cells.present(doc.text)) entry(tr("Esegui la cella del cursore (# %%)", "Run the cell at the cursor (# %%)")) { state.run(services, CodeState.Part.CELL) }
                }
                entry(tr("Versioni precedenti", "Earlier versions")) { state.dialog = CodeDialog.History(doc) }
            }
            entry(tr("Esporta il progetto (ZIP)", "Export the project (ZIP)")) { exportProject(state, services, state.project!!) }
            entry(tr("Esporta per riprodurre (ZIP con versioni)", "Export to reproduce (ZIP with versions)")) { exportBundle(state, services, state.project!!) }
            entry(tr("Riavvia Python", "Restart Python")) { services.python.restart() }
            entry(tr("Impostazioni dell'editor", "Editor settings")) { state.dialog = CodeDialog.Settings }
        }
    }
}

internal fun exportProject(state: CodeState, services: CodeServices, project: String) {
    state.saveAll(services)
    services.transfer.save("$project.zip", "application/zip") { services.workspace.exportZip(project, it) }
}

/** The project with its results, the versions of what computed them and the digest of every file. */
private fun exportBundle(state: CodeState, services: CodeServices, project: String) {
    state.saveAll(services)
    val python = services.python
    python.scope.launch {
        if (python.packages.value == null) python.loadPackages()
        // The interpreter may be busy, or not start at all on this phone: the rest is still worth keeping.
        val packages = withTimeoutOrNull(20_000) { python.packages.first { it != null } }
        val environment = python.about + mapOf(
            "exported" to Instant.now().toString(),
            "python" to python.status.value.info?.version,
            "packages" to packages?.associate { it.name to it.version },
        )
        services.transfer.save("$project-reproducible.zip", "application/zip") { services.workspace.exportBundle(project, it, environment) }
    }
}

// Editor

@Composable
private fun EditorPane(state: CodeState) {
    val services = LocalServices.current.code
    val doc = state.active
    Column(Modifier.fillMaxSize()) {
        if (state.tabs.isNotEmpty()) FileTabs(state)
        if (doc == null) {
            Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(tr("Nessun file aperto. Scegline uno dall'elenco dei file.", "No file is open. Choose one from the list of files."), style = MaterialTheme.typography.bodyMedium, color = Lab.TextDim)
            }
            return@Column
        }
        doc.notebook?.let {
            key(doc) { NotebookPane(state, it) }
            return@Column
        }
        if (state.searching) SearchBar(state, doc)
        val options = remember(state.fontSize, state.wrap, state) {
            EditorOptions(
                state.fontSize, state.wrap,
                localModules = { state.project?.let { p -> services.workspace.files(p).filter { !it.directory && it.extension == "py" }.map { it.path.removeSuffix(".py").replace('/', '.') } }.orEmpty() },
                onShortcut = {
                    when (it) {
                        Shortcut.RUN -> if (!services.python.busy) state.run(services)
                        Shortcut.STOP -> services.python.stop()
                        Shortcut.SAVE -> state.active?.let { d -> state.save(services, d, snapshot = true) }
                        Shortcut.FIND -> state.searching = true
                    }
                },
            )
        }
        key(doc) { services.editor.Editor(doc, options, Modifier.weight(1f).fillMaxWidth()) }
        if (doc.isScript) ScriptStrip(state, doc)
        if (LocalKeyboardVisible.current) SymbolBar(doc)
    }
}

@Composable
private fun FileTabs(state: CodeState) {
    Row(Modifier.fillMaxWidth().background(Lab.Panel), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) { for (d in state.tabs) FileTab(state, d) }
        state.active?.takeIf { it.notebook == null }?.let { d ->
            BarIcon(LabIcons.Undo, tr("Annulla", "Undo"), d.canUndo) { d.handle?.undo() }
            BarIcon(LabIcons.Redo, tr("Ripeti", "Redo"), d.canRedo) { d.handle?.redo() }
        }
    }
}

@Composable
private fun FileTab(state: CodeState, d: Document) {
    val services = LocalServices.current.code
    val selected = d === state.active
    Row(
        Modifier.background(if (selected) Lab.Screen else Color.Transparent).selectable(selected, role = Role.Tab) { if (!selected) { state.endSearch(); state.active = d } }.padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(d.name, Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.labelLarge, color = if (selected) Lab.Text else Lab.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // A dot instead of the cross marks changes not written yet; the button closes the file in both cases.
        Box(
            Modifier.size(40.dp).clickable(role = Role.Button) { state.close(services, d) }
                .semantics { contentDescription = (if (d.unsaved) tr("Non ancora salvato. ", "Not saved yet. ") else "") + tr("Chiudi ${d.name}", "Close ${d.name}") },
            Alignment.Center,
        ) {
            if (d.unsaved) Box(Modifier.size(9.dp).clip(CircleShape).background(Lab.AmberText)) else Icon(LabIcons.Close, null, Modifier.size(14.dp), tint = Lab.TextDim)
        }
    }
}

@Composable
private fun RowScope.InlineField(value: String, hint: String, onDone: () -> Unit, onChange: (String) -> Unit) {
    val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current, color = Lab.Text)
    BasicTextField(
        value, onChange, Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(Lab.PanelHigh).padding(horizontal = 10.dp, vertical = 9.dp).semantics { contentDescription = hint },
        textStyle = style, singleLine = true, cursorBrush = SolidColor(Lab.AmberText),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onAny = { onDone() }),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, style = style, color = Lab.TextDim, maxLines = 1); inner() } },
    )
}

@Composable
private fun SearchBar(state: CodeState, doc: Document) {
    var query by remember(doc) { mutableStateOf(doc.handle?.selection()?.takeIf { it.isNotEmpty() && '\n' !in it }.orEmpty()) }
    var with by remember(doc) { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    LaunchedEffect(query, matchCase, doc.handle) { doc.handle?.find(query, matchCase) }
    Column(Modifier.fillMaxWidth().background(Lab.Panel).padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InlineField(query, tr("Cerca", "Find"), { doc.handle?.findNext() }) { query = it }
            TextKey("Aa", tr("Distingui maiuscole e minuscole", "Match case"), matchCase) { matchCase = !matchCase }
            TextKey("↑", tr("Precedente", "Previous")) { doc.handle?.findPrevious() }
            TextKey("↓", tr("Successivo", "Next")) { doc.handle?.findNext() }
            BarIcon(LabIcons.Close, tr("Chiudi la ricerca", "Close the search")) { state.endSearch() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            InlineField(with, tr("Sostituisci con", "Replace with"), { doc.handle?.replaceMatch(with) }) { with = it }
            TextKey(tr("Questo", "This"), tr("Sostituisci questo", "Replace this")) { if (query.isNotEmpty()) doc.handle?.replaceMatch(with) }
            TextKey(tr("Tutti", "All"), tr("Sostituisci tutti", "Replace all")) { if (query.isNotEmpty()) doc.handle?.replaceMatches(with) }
        }
    }
}

@Composable
internal fun TextKey(text: String, description: String, selected: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 44.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(6.dp)).background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp).semantics { contentDescription = description },
    Alignment.Center,
) { Text(text, style = MaterialTheme.typography.labelLarge.copy(fontFamily = LocalMono.current), color = Lab.CyanText, maxLines = 1) }

private val PAIRS = listOf("()", "[]", "{}", "\"\"", "''")
private val SYMBOLS = listOf(":", "_", "=", ".", ",", "+", "-", "*", "/", "#", "%", "<", ">", "&", "|", "^", "~", "@", "\\", ";", "!")

/** Characters that take two or three taps on a phone keyboard. Brackets and quotes wrap the selected text. */
@Composable
internal fun SymbolBar(doc: Document) = Column {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Lab.Line))
    Row(Modifier.fillMaxWidth().background(Lab.Panel).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        TextKey("Tab", tr("Aumenta il rientro", "Indent")) { doc.handle?.indent() }
        TextKey("⇤", tr("Riduci il rientro", "Unindent")) { doc.handle?.unindent() }
        TextKey("←", tr("Cursore a sinistra", "Cursor left")) { doc.handle?.moveCursor(-1) }
        TextKey("→", tr("Cursore a destra", "Cursor right")) { doc.handle?.moveCursor(1) }
        for (p in PAIRS) TextKey(p, tr("Coppia $p", "Pair $p")) { doc.handle?.surround(p.take(1), p.drop(1)) }
        for (s in SYMBOLS) TextKey(s, tr("Simbolo $s", "Symbol $s")) { doc.handle?.insert(s) }
        TextKey("Esc", tr("Chiudi la tastiera", "Hide the keyboard")) { doc.handle?.hideKeyboard() }
    }
}
