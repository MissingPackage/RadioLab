package app.radiolab.ui.notebook

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.radiolab.core.I18n
import app.radiolab.core.notebook.CellKind
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.code.BarIcon
import app.radiolab.ui.code.CodeState
import app.radiolab.ui.code.EditorOptions
import app.radiolab.ui.code.LocalKeyboardVisible
import app.radiolab.ui.code.RunOutput
import app.radiolab.ui.code.Shortcut
import app.radiolab.ui.code.SymbolBar
import app.radiolab.ui.code.TextKey
import app.radiolab.ui.components.Mono
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import app.radiolab.ui.theme.LocalMono
import kotlinx.coroutines.delay

/** A notebook: cells of text and of code, each with what it has shown. */
@Composable
internal fun NotebookPane(state: CodeState, notebook: NotebookState) {
    val list = rememberLazyListState()
    val services = LocalServices.current.code
    LaunchedEffect(notebook, state) { notebook.timeLimit = { state.timeLimit.takeIf { it > 0 } } }
    // A cell added or chosen from elsewhere comes into sight.
    LaunchedEffect(notebook, notebook.selected, notebook.cells.size) {
        val i = notebook.cells.indexOfFirst { it.id == notebook.selected }
        if (i >= 0 && list.layoutInfo.visibleItemsInfo.isNotEmpty() && list.layoutInfo.visibleItemsInfo.none { it.index == i }) list.animateScrollToItem(i)
    }
    Column(Modifier.fillMaxSize()) {
        if (!LocalKeyboardVisible.current) Tools(notebook)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val height = (maxHeight * 0.45f).coerceIn(190.dp, 320.dp)
            LazyColumn(Modifier.fillMaxSize().testTag("cells"), list, contentPadding = PaddingValues(top = 6.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(notebook.cells, key = { it.id }) { c ->
                    CellView(state, notebook, c, height, { state.enlarged = it }) { name, line ->
                        // The name comes from the number of the execution, as in "cell 4".
                        val n = name.substringAfterLast(' ').toIntOrNull()
                        notebook.cells.firstOrNull { it.count == n }?.let { target ->
                            notebook.select(target)
                            target.document.line = (line - 1).coerceAtLeast(0)
                            target.document.column = 0
                            target.document.handle?.goTo(line - 1)
                        }
                    }
                }
            }
        }
        val prompt by services.python.prompt.collectAsState()
        if (prompt != null && notebook.running) Answer(prompt.orEmpty()) { services.python.answer(it) }
        val editing = notebook.current?.takeIf { notebook.editing }
        if (LocalKeyboardVisible.current && editing != null) SymbolBar(editing.document)
    }
}

@Composable
private fun Tools(notebook: NotebookState) = Row(Modifier.fillMaxWidth().background(Lab.Panel).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
    TextKey(tr("+ Codice", "+ Code"), tr("Aggiungi una cella di codice", "Add a code cell")) { notebook.add(CellKind.CODE) }
    TextKey(tr("+ Testo", "+ Text"), tr("Aggiungi una cella di testo", "Add a text cell")) { notebook.add(CellKind.MARKDOWN) }
    TextKey(tr("+ Formula", "+ Formula"), tr("Aggiungi una formula", "Add a formula")) { notebook.add(CellKind.MARKDOWN, "\$\$\n\\frac{1}{2}\n\$\$") }
    TextKey(tr("Esegui tutto", "Run all"), tr("Esegui tutte le celle", "Run all cells")) { notebook.runAll() }
    if (notebook.canRestore) TextKey(tr("Ripristina", "Restore"), tr("Ripristina la cella eliminata", "Restore the deleted cell")) { notebook.restore() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CellView(state: CodeState, notebook: NotebookState, cell: CellState, height: Dp, onEnlarge: (RunOutput) -> Unit, onLine: (String, Int) -> Unit) {
    val services = LocalServices.current.code
    val selected = notebook.selected == cell.id
    val editing = selected && notebook.editing
    val code = cell.kind == CellKind.CODE
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.padding(vertical = 2.dp).width(3.dp).fillMaxHeight().background(if (selected) Lab.Amber else Color.Transparent))
        Column(Modifier.weight(1f).padding(start = 5.dp, end = 8.dp)) {
            if (code || selected) CellBar(notebook, cell, selected, editing)
            when {
                cell.collapsed -> Text(
                    cell.document.text.lineSequence().firstOrNull { it.isNotBlank() } ?: tr("(vuota)", "(empty)"),
                    Modifier.fillMaxWidth().clickable { notebook.collapse(cell) }.padding(10.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current), color = Lab.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                editing -> {
                    val requester = remember { BringIntoViewRequester() }
                    val document = cell.document
                    val options = remember(state.fontSize, state.wrap, cell.kind) {
                        EditorOptions(
                            state.fontSize, state.wrap || !code, fit = true,
                            localModules = { services.workspace.files(notebook.project).filter { !it.directory && it.extension == "py" }.map { it.path.removeSuffix(".py").replace('/', '.') } },
                            before = { notebook.cells.takeWhile { it !== cell }.filter { it.kind == CellKind.CODE }.joinToString("\n") { it.document.text } },
                            onShortcut = {
                                when (it) {
                                    Shortcut.RUN -> notebook.runSelected()
                                    Shortcut.STOP -> notebook.stop()
                                    Shortcut.SAVE -> state.active?.let { d -> state.save(services, d, snapshot = true) }
                                    Shortcut.FIND -> Unit
                                }
                            },
                        )
                    }
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.Screen).bringIntoViewRequester(requester)) {
                        key(document) { services.editor.Editor(document, options, Modifier.fillMaxWidth().heightIn(min = 44.dp)) }
                    }
                    // The page follows the cursor, above the keyboard.
                    val keyboard = LocalKeyboardVisible.current
                    LaunchedEffect(document.line, keyboard, document.handle) {
                        delay(60)
                        if (notebook.wantsKeyboard) {
                            notebook.wantsKeyboard = false
                            document.handle?.focus()
                        }
                        document.handle?.caret()?.let { (top, bottom) -> requester.bringIntoView(Rect(0f, top, 1f, bottom + (bottom - top))) }
                    }
                }
                code -> Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.Screen).clickable(onClickLabel = tr("Modifica", "Edit")) { notebook.select(cell) }) {
                    CodeText(cell.document.text.ifEmpty { " " }, fontSize = state.fontSize)
                }
                else -> Box(Modifier.fillMaxWidth().clickable(onClickLabel = tr("Scegli la cella", "Select the cell")) { if (selected) notebook.select(cell, edit = true) else notebook.select(cell, edit = false) }.padding(horizontal = 6.dp, vertical = 4.dp)) {
                    if (cell.blank) Text(tr("Cella di testo vuota: toccala due volte per scrivere.", "Empty text cell: tap it twice to write."), style = MaterialTheme.typography.bodyMedium, color = Lab.TextDim)
                    else if (cell.kind == CellKind.RAW) CodeText(cell.document.text, null)
                    else MarkdownView(cell.document.text) { path ->
                        try {
                            services.workspace.file(notebook.project, path).takeIf { it.isFile && it.length() < 32 shl 20 }?.readBytes()?.let(services.decodeImage)
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
            }
            if (code && cell.outputs.isNotEmpty() && !cell.collapsed) Box(Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) { CellOutputs(cell, height, onEnlarge, onLine) }
        }
    }
}

@Composable
private fun CellBar(notebook: NotebookState, cell: CellState, selected: Boolean, editing: Boolean) = Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
    val code = cell.kind == CellKind.CODE
    val n = notebook.cells.indexOf(cell) + 1
    if (code) {
        if (cell.phase == CellPhase.RUNNING) BarIcon(LabIcons.Stop, tr("Ferma la cella $n", "Stop cell $n"), tint = Lab.Critical) { notebook.stop() }
        else BarIcon(LabIcons.Run, tr("Esegui la cella $n", "Run cell $n"), cell.phase == CellPhase.IDLE, tint = Lab.AmberText) { notebook.select(cell, edit = editing); notebook.run(listOf(cell)) }
        Mono("[${if (cell.phase == CellPhase.IDLE) cell.count?.toString() ?: " " else "*"}]", color = Lab.TextDim)
        when (cell.phase) {
            CellPhase.RUNNING -> CircularProgressIndicator(Modifier.padding(start = 10.dp).size(16.dp), color = Lab.AmberText, strokeWidth = 2.dp)
            CellPhase.QUEUED -> Text(tr("in coda", "queued"), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelSmall, color = Lab.TextDim)
            CellPhase.IDLE -> cell.seconds?.let { Text(String.format(I18n.locale, if (it < 10) "%.2f s" else "%.1f s", it), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelSmall, color = Lab.TextDim) }
        }
    } else if (selected) {
        if (editing) BarIcon(LabIcons.Check, tr("Mostra il testo", "Show the text"), tint = Lab.AmberText) { notebook.stopEditing() }
        else TextKey(tr("Modifica", "Edit"), tr("Modifica il testo", "Edit the text")) { notebook.select(cell, edit = true) }
    }
    Box(Modifier.weight(1f))
    if (selected) {
        cell.document.takeIf { editing }?.let { d ->
            BarIcon(LabIcons.Undo, tr("Annulla", "Undo"), d.canUndo) { d.handle?.undo() }
            BarIcon(LabIcons.Redo, tr("Ripeti", "Redo"), d.canRedo) { d.handle?.redo() }
        }
        CellMenu(notebook, cell, editing)
    }
}

@Composable
private fun CellMenu(notebook: NotebookState, cell: CellState, editing: Boolean) {
    var open by remember { mutableStateOf(false) }
    val i = notebook.cells.indexOf(cell)
    val idle = cell.phase == CellPhase.IDLE
    Box {
        BarIcon(LabIcons.More, tr("Azioni sulla cella", "Cell actions")) { open = true }
        DropdownMenu(open, { open = false }) {
            @Composable fun entry(label: String, enabled: Boolean = true, action: () -> Unit) =
                DropdownMenuItem({ Text(label, style = MaterialTheme.typography.bodyMedium) }, { open = false; action() }, enabled = enabled)
            if (cell.kind == CellKind.CODE) entry(tr("Esegui da qui in poi", "Run from here on")) { notebook.runFrom(cell) }
            entry(tr("Sposta su", "Move up"), i > 0) { notebook.move(cell, -1) }
            entry(tr("Sposta giù", "Move down"), i < notebook.cells.size - 1) { notebook.move(cell, 1) }
            entry(tr("Duplica", "Duplicate")) { notebook.duplicate(cell) }
            if (editing) entry(tr("Dividi al cursore", "Split at the cursor"), idle) { notebook.split(cell) }
            entry(tr("Unisci con la successiva", "Merge with the next"), idle && notebook.cells.getOrNull(i + 1)?.kind == cell.kind) { notebook.mergeBelow(cell) }
            if (cell.kind == CellKind.CODE) entry(tr("Trasforma in testo", "Turn into text"), idle) { notebook.change(cell, CellKind.MARKDOWN) }
            else entry(tr("Trasforma in codice", "Turn into code"), idle) { notebook.change(cell, CellKind.CODE) }
            entry(if (cell.collapsed) tr("Espandi", "Expand") else tr("Comprimi", "Collapse")) { notebook.collapse(cell) }
            if (cell.outputs.isNotEmpty()) entry(tr("Cancella i risultati", "Clear the results"), idle) { notebook.clearResults(cell) }
            entry(tr("Elimina", "Delete"), idle) { notebook.delete(cell) }
        }
    }
}

/** The answer to `input()`. */
@Composable
private fun Answer(prompt: String, onAnswer: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current, color = Lab.Text)
    val hint = prompt.trim().ifEmpty { tr("Il programma aspetta una risposta", "The program is waiting for an answer") }
    Row(Modifier.fillMaxWidth().background(Lab.PanelHigh).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Mono("?", color = Lab.AmberText)
        BasicTextField(
            text, { text = it }, Modifier.weight(1f).widthIn(min = 80.dp).padding(horizontal = 8.dp, vertical = 13.dp).semantics { contentDescription = hint }, textStyle = style, singleLine = true, cursorBrush = SolidColor(Lab.AmberText),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { onAnswer(text); text = "" }),
            decorationBox = { inner -> Box { if (text.isEmpty()) Text(hint, style = style, color = Lab.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } },
        )
        TextKey(tr("Invia", "Send"), tr("Invia la risposta", "Send the answer")) { onAnswer(text); text = "" }
    }
}
