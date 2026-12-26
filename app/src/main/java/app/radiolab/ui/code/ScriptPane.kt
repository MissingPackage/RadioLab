package app.radiolab.ui.code

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.radiolab.core.I18n
import app.radiolab.core.Tr
import app.radiolab.core.code.WorkspaceException
import app.radiolab.core.flipper.Delivery
import app.radiolab.core.flipper.FlipperScripts
import app.radiolab.core.flipper.Launch
import app.radiolab.core.mjs.ScriptLibrary
import app.radiolab.core.mjs.JsEntry
import app.radiolab.core.mjs.MjsCheck
import app.radiolab.core.mjs.MjsCompletion
import app.radiolab.core.mjs.MjsSeverity
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.ToolTabs
import app.radiolab.ui.flipper.FlipperFiles
import app.radiolab.ui.flipper.LinkPanel
import app.radiolab.ui.flipper.OutgoingFile
import app.radiolab.ui.flipper.ScreenPanel
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class ScriptView(label: Tr) {
    SCRIPT(Tr("Script")), FILES(Tr("File del Flipper", "Files of the Flipper"));

    val label: String by label
}

/** The script and the files of the project it loads, with the place each has on the Flipper. A file that is missing is left out. */
internal fun outgoing(services: CodeServices, state: CodeState, d: Document): List<OutgoingFile> {
    val text = d.text
    val folder = d.path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
    val others = FlipperScripts.loads(text).mapNotNull { name ->
        val path = folder + name
        val content = state.tabs.firstOrNull { it.path == path }?.text ?: try { services.workspace.readText(d.project, path) } catch (_: WorkspaceException) { null } ?: ScriptLibrary.of(name)?.program
        content?.let { OutgoingFile(FlipperScripts.path(d.project, path), it.toByteArray()) }
    }
    return listOf(OutgoingFile(FlipperScripts.path(d.project, d.path), text.toByteArray())) + others
}

/** Everything that brings a script to the Flipper: three separate actions, each saying what is known about its result. */
@Composable
internal fun ScriptPane(state: CodeState) {
    val d = state.active?.takeIf { it.isScript }
    Column(Modifier.fillMaxSize()) {
        LinkPanel(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp))
        ToolTabs(ScriptView.entries, state.scriptView, { it.label }) { state.scriptView = it }
        when (state.scriptView) {
            ScriptView.SCRIPT -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (d == null) Body(tr("Apri uno script .js per caricarlo sul Flipper.", "Open a .js script to upload it to the Flipper."), dim = true) else Steps(state, d)
                ScreenPanel()
            }
            ScriptView.FILES -> {
                val services = LocalServices.current.code
                FlipperFiles(Modifier.weight(1f)) { name, content ->
                    state.attempt(services) { services.workspace.importFile(state.project ?: return@attempt, name, content.inputStream()) }?.let {
                        state.filesVersion++
                        services.transfer.say(tr("$name è nel progetto", "$name is in the project"))
                    }
                }
            }
        }
    }
}

@Composable
private fun Steps(state: CodeState, d: Document) {
    val all = LocalServices.current
    val services = all.code
    val desk = all.flipper
    val link by desk.link.collectAsState()
    val task by desk.task.collectAsState()
    val copies by desk.copies.collectAsState()
    val launch by desk.launch.collectAsState()
    val idle = task == null
    // The text is read again at every change and whenever the pane is shown.
    val files = remember(d, d.revision, d.path) { outgoing(services, state, d) }
    val main = files.first()
    val report = remember(d, d.revision) { MjsCheck.check(d.text) }
    LaunchedEffect(link.open, idle, files.map { it.path }) {
        if (link.open && idle && desk.error.value == null) files.map { it.path }.filter { it !in desk.copies.value }.takeIf { it.isNotEmpty() }?.let(desk::check)
    }
    val states = files.map { desk.delivery(copies, it) }
    val delivery = if (states.any { it == null }) null else states.firstOrNull { it != Delivery.SAME } ?: Delivery.SAME

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Step(tr("Salva sul telefono", "Save on the phone"), if (d.unsaved) tr("Ci sono modifiche non ancora salvate.", "There are changes not saved yet.") else tr("${d.path} è salvato. La versione di adesso si può conservare con questo tasto.", "${d.path} is saved. This button keeps the current version in its history."), if (d.unsaved) Lab.Warning else Lab.TextDim, main = d.unsaved) {
            if (state.save(services, d, snapshot = true)) services.transfer.say(tr("Salvato, versione conservata", "Saved, version kept"))
        }
        Step(
            tr("Carica sul Flipper", "Upload to the Flipper"),
            when (delivery) {
                null -> tr("Destinazione: ${main.path}", "Destination: ${main.path}")
                Delivery.ABSENT -> tr("Non è ancora sul Flipper. Destinazione: ${main.path}", "It is not on the Flipper yet. Destination: ${main.path}")
                Delivery.SAME -> tr("Sul Flipper c'è questa stessa versione, controllata: ${main.path}", "The Flipper has this same version, checked: ${main.path}")
                Delivery.DIFFERENT -> tr("Sul Flipper c'è una versione diversa da questa: ${main.path}", "The Flipper has a version different from this one: ${main.path}")
            },
            when (delivery) { Delivery.SAME -> Lab.Good; Delivery.DIFFERENT -> Lab.Warning; else -> Lab.TextDim },
            idle, main = delivery != Delivery.SAME,
        ) {
            state.save(services, d, snapshot = true)
            desk.upload(outgoing(services, state, d))
        }
        if (files.size > 1) Small(tr("Con lo script si caricano anche: ", "Uploaded together with the script: ") + files.drop(1).joinToString { it.path.substringAfterLast('/') })
        if (report.errors > 0) Note(tr("Errori trovati dal controllo: ${report.errors}. Sul Flipper lo script si fermerebbe.", "Errors found by the check: ${report.errors}. On the Flipper the script would stop."), NoteKind.WARNING)
        val l = launch?.takeIf { it.path == main.path }
        Step(
            tr("Esegui sul Flipper", "Run on the Flipper"),
            when {
                l == null && delivery == Delivery.SAME -> tr("Pronto. Gira sul Flipper, non su questo telefono.", "Ready. It runs on the Flipper, not on this phone.")
                l == null -> tr("Prima va caricato. Gira sul Flipper, non su questo telefono.", "It has to be uploaded first. It runs on the Flipper, not on this phone.")
                l.outcome == Launch.BY_HAND -> tr("Non avviato: vedi qui sotto.", "Not started: see below.")
                l.open -> tr("Aperto alle ${time(l.timeMillis)}. Il Flipper non dice come sta andando: guarda il suo schermo qui sotto.", "Opened at ${time(l.timeMillis)}. The Flipper does not say how it is going: look at its screen below.")
                else -> tr("Aperto alle ${time(l.timeMillis)} e poi chiuso. Il Flipper non dice se è finito bene: guarda i file che ha scritto.", "Opened at ${time(l.timeMillis)} and then closed. The Flipper does not say whether it ended well: look at the files it wrote.")
            },
            if (l?.open == true) Lab.CyanText else Lab.TextDim,
            idle && (delivery == null || delivery == Delivery.SAME),
        ) { desk.run(outgoing(services, state, d)) }
        if (l?.outcome == Launch.BY_HAND) Note(
            tr("Questo firmware non permette di avviare gli script dal telefono. Sul Flipper apri Apps, Scripts (o JS Runner), poi le cartelle ", "This firmware does not let the phone start scripts. On the Flipper open Apps, Scripts (or JS Runner), then the folders ") +
                main.path.removePrefix("/ext/apps/Scripts/").split('/').let { it.dropLast(1).joinToString(", ") + tr(" e scegli ", " and choose ") + it.last() } + ".",
        )
        if (l?.open == true) SecondaryButton(tr("Chiudi lo script", "Close the script"), enabled = idle) { desk.closeApp() }
        if (l != null) SecondaryButton(tr("Apri la cartella dei risultati", "Open the folder of the results"), enabled = idle) {
            state.scriptView = ScriptView.FILES
            desk.open(FlipperScripts.DATA)
        }
    }
}

private fun time(millis: Long) = DateFormat.getTimeInstance(DateFormat.SHORT, I18n.locale).format(Date(millis))

@Composable
private fun Step(label: String, status: String, color: Color, enabled: Boolean = true, main: Boolean = true, onClick: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (main) PrimaryButton(label, Modifier.fillMaxWidth(), enabled, onClick) else SecondaryButton(label, Modifier.fillMaxWidth(), enabled, onClick)
    Text(status, style = MaterialTheme.typography.bodySmall, color = color)
}

// Under the editor

/**
 * One line under a script: the parameters of the function being written, otherwise what the check
 * has found. Touching it opens the list of problems, and touching one goes to its line.
 */
@Composable
internal fun ScriptStrip(state: CodeState, d: Document) {
    var open by remember(d) { mutableStateOf(false) }
    var hint by remember(d) { mutableStateOf<Pair<JsEntry, Int>?>(null) }
    LaunchedEffect(d.revision, d.handle) {
        delay(if (d.report == null) 0 else 400)
        val text = d.text
        d.report = withContext(Dispatchers.Default) { MjsCheck.check(text) }
    }
    LaunchedEffect(d.revision, d.line, d.column) {
        delay(120)
        val text = d.text
        val (line, column) = d.line to d.column
        hint = withContext(Dispatchers.Default) {
            val start = generateSequence(0) { text.indexOf('\n', it).let { n -> if (n < 0) null else n + 1 } }.elementAtOrNull(line) ?: 0
            MjsCompletion.signature(text, text.take(start + column))
        }
    }
    val report = d.report ?: return
    Column(Modifier.fillMaxWidth().background(Lab.Panel)) {
        if (open && report.problems.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
            for (p in report.problems) Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) {
                    d.line = p.line - 1
                    d.handle?.goTo(p.line - 1)
                    open = false
                }.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                Arrangement.spacedBy(10.dp),
            ) {
                Mono("${p.line}", color = if (p.severity == MjsSeverity.ERROR) Lab.Critical else Lab.Warning)
                Column(Modifier.weight(1f)) {
                    Text(if (p.severity == MjsSeverity.ERROR) tr("Errore", "Error") else tr("Avviso", "Warning"), style = MaterialTheme.typography.labelSmall, color = Lab.TextDim)
                    Text(p.message, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        val h = hint
        if (h != null && !open) Hint(h.first, h.second)
        else {
            val first = report.problems.firstOrNull { it.severity == MjsSeverity.ERROR } ?: report.problems.firstOrNull()
            val counts = listOfNotNull(
                report.errors.takeIf { it > 0 }?.let { if (it == 1) tr("1 errore", "1 error") else tr("$it errori", "$it errors") },
                report.warnings.takeIf { it > 0 }?.let { if (it == 1) tr("1 avviso", "1 warning") else tr("$it avvisi", "$it warnings") },
            ).joinToString(", ")
            Text(
                if (first == null) tr("Controllo mJS: nessun problema trovato", "mJS check: no problems found") else if (open) counts else "$counts. " + tr("Riga ${first.line}: ", "Line ${first.line}: ") + first.message,
                Modifier.fillMaxWidth().clickable(first != null, onClickLabel = if (open) tr("Chiudi l'elenco", "Close the list") else tr("Mostra i problemi", "Show the problems"), role = Role.Button) { open = !open }.padding(horizontal = 12.dp, vertical = 9.dp),
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = when { first == null -> Lab.TextDim; report.errors > 0 -> Lab.Critical; else -> Lab.Warning },
            )
        }
    }
}

@Composable
private fun Hint(e: JsEntry, position: Int) = Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)) {
    val now = e.parameter(position)
    if (now == null) Mono(e.signature, color = Lab.TextDim) else Text(
        buildAnnotatedString {
            append(e.name + "(")
            e.parameters.forEachIndexed { i, p ->
                if (i > 0) append(", ")
                val name = (if (p.repeated) "..." else "") + p.name + if (p.optional) "?" else ""
                if (p === now) withStyle(SpanStyle(color = Lab.AmberText, fontWeight = FontWeight.Bold)) { append(name) } else append(name)
            }
            append(")")
        },
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono.current), color = Lab.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    val about = now?.let { p -> listOf(p.choices.joinToString(tr(" o ", " or ")) { "\"$it\"" }.ifEmpty { p.type.takeIf { t -> t != "any" }.orEmpty() }, p.doc).filter { it.isNotEmpty() }.joinToString(": ") }.orEmpty()
    Text(about.ifEmpty { e.doc }, style = MaterialTheme.typography.labelSmall, color = Lab.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
