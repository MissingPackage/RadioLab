package app.radiolab.ui.code

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.radiolab.core.code.Example
import app.radiolab.core.mjs.ScriptTemplate
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.IntSlider
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Small
import app.radiolab.ui.notebook.NotebookState
import app.radiolab.ui.theme.Lab

@Composable
private fun Ask(title: String, confirm: String, onDismiss: () -> Unit, enabled: Boolean = true, dangerous: Boolean = false, onConfirm: () -> Unit, content: @Composable () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = { TextButton(onConfirm, enabled = enabled) { Text(confirm, color = if (dangerous) Lab.Critical else if (enabled) Lab.AmberText else Lab.TextDim) } },
    dismissButton = { TextButton(onDismiss) { Text(tr("Annulla", "Cancel"), color = Lab.TextDim) } },
    title = { Text(title, style = MaterialTheme.typography.titleMedium) },
    text = content,
    containerColor = Lab.Panel,
)

@Composable
private fun AskName(title: String, label: String, initial: String, confirm: String, onDismiss: () -> Unit, hint: String? = null, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    Ask(title, confirm, onDismiss, name.isNotBlank(), onConfirm = { onConfirm(name.trim()) }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LabField(label, name, mono = false) { name = it }
            if (hint != null) Small(hint)
        }
    }
}

@Composable
internal fun CodeDialogs(state: CodeState, dialog: CodeDialog) {
    val all = LocalServices.current
    val services = all.code
    val project = state.project.orEmpty()
    fun close() { state.dialog = null }
    when (dialog) {
        CodeDialog.NewProject -> NewProject(state)

        is CodeDialog.RenameProject -> AskName(tr("Rinomina il progetto", "Rename the project"), tr("Nome", "Name"), dialog.project, tr("Rinomina", "Rename"), ::close) { name ->
            if (state.attempt(services) { services.workspace.rename(dialog.project, name) } != null) close()
            state.filesVersion++
        }

        is CodeDialog.DeleteProject -> Ask(tr("Eliminare ${dialog.project}?", "Delete ${dialog.project}?"), tr("Elimina", "Delete"), ::close, dangerous = true, onConfirm = {
            state.attempt(services) { services.workspace.delete(dialog.project) }
            state.filesVersion++
            close()
        }) { Text(tr("Vengono eliminati i file, i risultati e le versioni precedenti. Non si può annullare. Se vuoi conservarlo, prima esportalo in ZIP.", "Files, results and earlier versions are deleted. This cannot be undone. To keep it, export it as a ZIP first.")) }

        is CodeDialog.NewFile -> AskName(
            if (dialog.folder.isEmpty()) tr("Nuovo file", "New file") else tr("Nuovo file in ${dialog.folder}", "New file in ${dialog.folder}"), tr("Nome", "Name"), "", tr("Crea", "Create"), ::close,
            tr("Per esempio analisi.py. Con una barra crei anche la cartella: lib/filtri.py.", "For example analysis.py. A slash also creates the folder: lib/filters.py."),
        ) { name ->
            val path = (if (dialog.folder.isEmpty()) "" else dialog.folder + "/") + name + if ('.' in name.substringAfterLast('/')) "" else ".py"
            state.attempt(services) { services.workspace.createFile(project, path, if (path.endsWith(".ipynb")) NotebookState.empty(path.substringAfterLast('/').removeSuffix(".ipynb")).toByteArray() else ByteArray(0)) }?.let {
                state.filesVersion++
                state.openFile(services, it)
                close()
            }
        }

        CodeDialog.NewScript -> NewScript(state)

        is CodeDialog.RenameFile -> AskName(tr("Rinomina", "Rename"), tr("Nome", "Name"), dialog.path.substringAfterLast('/'), tr("Rinomina", "Rename"), ::close) { name ->
            state.saveAll(services)
            state.attempt(services) { services.workspace.renameFile(project, dialog.path, name) }?.let {
                state.renamed(dialog.path, it)
                state.filesVersion++
                close()
            }
        }

        is CodeDialog.DeleteFile -> Ask(tr("Eliminare ${dialog.path}?", "Delete ${dialog.path}?"), tr("Elimina", "Delete"), ::close, dangerous = true, onConfirm = {
            state.forget(dialog.path)
            state.attempt(services) { services.workspace.deleteFile(project, dialog.path) }
            state.filesVersion++
            close()
        }) { Text(if (dialog.directory) tr("La cartella viene eliminata con tutto quello che contiene. Non si può annullare.", "The folder is deleted with everything in it. This cannot be undone.") else tr("Non si può annullare.", "This cannot be undone.")) }

        is CodeDialog.History -> History(state, dialog.document)
        CodeDialog.Settings -> Settings(state)
    }
}

@Composable
private fun NewProject(state: CodeState) {
    val all = LocalServices.current
    val services = all.code
    var example by remember { mutableStateOf(Example.NEW) }
    // Until the user writes a name, it follows the chosen example.
    var written by remember { mutableStateOf<String?>(null) }
    val name = written ?: services.workspace.freeName(if (example == Example.NEW) tr("Esperimento", "Experiment") else example.title)
    Ask(tr("Nuovo progetto", "New project"), tr("Crea", "Create"), { state.dialog = null }, name.isNotBlank(), onConfirm = { if (state.create(services, all.preferences, name, example)) state.dialog = null }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            LabField(tr("Nome", "Name"), name, mono = false) { written = it }
            Text(tr("Punto di partenza", "Starting point"), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
            for (e in Example.entries) Option(e == example, e.title, e.description) { example = e }
        }
    }
}

@Composable
private fun NewScript(state: CodeState) {
    val services = LocalServices.current.code
    var template by remember { mutableStateOf(ScriptTemplate.HELLO) }
    var written by remember { mutableStateOf<String?>(null) }
    val name = written ?: "${template.name.lowercase()}.js"
    Ask(tr("Nuovo script per il Flipper", "New script for the Flipper"), tr("Crea", "Create"), { state.dialog = null }, name.isNotBlank(), onConfirm = { if (state.newScript(services, name.trim(), template)) state.dialog = null }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            LabField(tr("Nome", "Name"), name, mono = false) { written = it }
            Text(tr("Punto di partenza", "Starting point"), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
            for (t in ScriptTemplate.entries) Option(t == template, t.title, t.description) { template = t }
        }
    }
}

@Composable
private fun Option(selected: Boolean, title: String, description: String, onSelect: () -> Unit) =
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null, Modifier.padding(horizontal = 6.dp))
        Column(Modifier.padding(start = 6.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Small(description)
        }
    }

@Composable
private fun History(state: CodeState, d: Document) {
    val services = LocalServices.current.code
    val versions = remember(d) { services.workspace.history(d.project, d.path) }
    AlertDialog(
        onDismissRequest = { state.dialog = null },
        confirmButton = { TextButton({ state.dialog = null }) { Text(tr("Chiudi", "Close"), color = Lab.AmberText) } },
        title = { Text(tr("Versioni di ${d.name}", "Versions of ${d.name}"), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Small(
                    if (versions.isEmpty()) tr("Non c'è ancora nessuna versione. Se ne conserva una a ogni esecuzione e quando chiudi il file.", "There are no versions yet. One is kept at every run and when you close the file.")
                    else tr("Tocca una versione per rimetterla nell'editor. Il testo di adesso viene prima conservato qui.", "Tap a version to put it back in the editor. The current text is kept here first."),
                )
                for (v in versions) Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) {
                        state.attempt(services) {
                            val text = services.workspace.version(d.project, d.path, v.savedMillis)
                            services.workspace.snapshot(d.project, d.path, d.text)
                            d.replace(text)
                        }
                        state.dialog = null
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(moment(v.savedMillis), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Small(size(v.size))
                }
            }
        },
        containerColor = Lab.Panel,
    )
}

@Composable
private fun Settings(state: CodeState) {
    val preferences = LocalServices.current.preferences
    AlertDialog(
        onDismissRequest = { state.dialog = null },
        confirmButton = { TextButton({ state.dialog = null }) { Text(tr("Chiudi", "Close"), color = Lab.AmberText) } },
        title = { Text(tr("Impostazioni dell'editor", "Editor settings"), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IntSlider(tr("Dimensione del testo", "Text size"), state.fontSize, CodeState.FONT_SIZES) { state.fontSize = it; preferences.set(CodeState.FONT, "$it") }
                LabSwitch(tr("Manda a capo le righe lunghe", "Wrap long lines"), state.wrap) { state.wrap = it; preferences.set(CodeState.WRAP, "$it") }
                Text(tr("Ferma i programmi dopo", "Stop programs after"), style = MaterialTheme.typography.bodyMedium)
                ChipChoice(listOf(0, 10, 60, 600), state.timeLimit, {
                    when (it) { 0 -> tr("Mai", "Never"); 10 -> "10 s"; 60 -> "1 min"; else -> "10 min" }
                }) { state.timeLimit = it; preferences.set(CodeState.TIME_LIMIT, "$it") }
                Small(tr("Non conta il tempo in cui un programma aspetta una tua risposta. I file si salvano da soli poco dopo ogni modifica.", "Time spent waiting for your answer does not count. Files are saved automatically shortly after every change."))
                Small(tr("Con una tastiera fisica: Ctrl+Invio esegue, Ctrl+S salva, Ctrl+F cerca, Ctrl+Z annulla.", "With a physical keyboard: Ctrl+Enter runs, Ctrl+S saves, Ctrl+F finds, Ctrl+Z undoes."))
            }
        },
        containerColor = Lab.Panel,
    )
}
