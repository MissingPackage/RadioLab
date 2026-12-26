package app.radiolab.ui.code

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.radiolab.core.code.ApiEntry
import app.radiolab.core.code.ApiGuide
import app.radiolab.core.code.ApiKind
import app.radiolab.core.code.ApiModule
import app.radiolab.core.python.PythonPhase
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.theme.Lab

private const val ENVIRONMENT = "environment"

/** Documentation of the libraries, readable next to the editor and without a network. */
@Composable
internal fun GuidePane(state: CodeState) {
    val module = state.guideModule
    val query = state.guideQuery.trim()
    val found = remember(query) { if (query.length < 2) emptyList() else ApiGuide.modules.flatMap { m -> m.entries.filter { query.lowercase() in it.name.lowercase() || (m.own && query.lowercase() in it.doc.lowercase()) }.map { m to it } }.sortedBy { !it.first.own }.take(80) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (module == null) item { LabField(tr("Cerca una funzione", "Find a function"), state.guideQuery) { state.guideQuery = it } }
        else item { SecondaryButton(tr("Tutte le librerie", "All libraries")) { state.guideModule = null } }
        when {
            module == ENVIRONMENT -> item { EnvironmentPanel() }
            module != null -> ApiGuide.module(module)?.let { page(state, it) }
            query.length >= 2 -> {
                if (found.isEmpty()) item { Body(tr("Nessuna funzione con questo nome.", "No function with this name."), dim = true) }
                items(found) { (m, e) -> Entry(state, m, e) }
            }
            else -> {
                items(ApiGuide.modules.filter { it.own }) { m -> ModuleRow(m.shortName, m.doc.substringBefore('\n')) { state.guideModule = m.name } }
                item { ModuleRow(tr("Ambiente Python", "Python environment"), tr("Versione, pacchetti installati e come vengono eseguiti i programmi.", "Version, installed packages and how programs are run."), mono = false) { state.guideModule = ENVIRONMENT } }
                item { Text(tr("Altre librerie (descrizioni in inglese)", "Other libraries"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall) }
                items(ApiGuide.modules.filter { !it.own }) { m -> ModuleRow(m.name, m.doc) { state.guideModule = m.name } }
            }
        }
    }
}

@Composable
internal fun ModuleRow(name: String, text: String, mono: Boolean = true, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.Panel).clickable(role = Role.Button, onClick = onClick).padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(3.dp),
) {
    if (mono) Mono(name, color = Lab.AmberText) else Text(name, style = MaterialTheme.typography.titleSmall, color = Lab.AmberText)
    if (text.isNotEmpty()) Small(text)
}

private fun LazyListScope.page(state: CodeState, m: ApiModule) {
    item {
        Panel(m.name) {
            Documentation(m.doc)
            if (m.own) Mono("from radiolab import ${m.shortName}", color = Lab.CyanText)
        }
    }
    items(m.entries) { Entry(state, m, it) }
}

/** Paragraphs, with the indented ones shown as code. */
@Composable
private fun Documentation(text: String) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    for (p in text.split("\n\n")) if (p.isNotBlank()) {
        if (p.startsWith("    ")) Mono(p.trimIndent(), Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Lab.Screen).padding(8.dp)) else Small(p.replace("\n* ", "\n• ").replace(Regex("^\\* "), "• "))
    }
}

@Composable
private fun Entry(state: CodeState, m: ApiModule, e: ApiEntry) {
    val d = state.active
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.Panel)
            .clickable(enabled = d?.handle != null, onClickLabel = tr("Inserisci nel programma", "Insert into the program")) { d?.handle?.insert("${m.shortName}.${e.name}" + if (e.kind == ApiKind.FUNCTION) "(" else "") }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Mono("${m.shortName}.${e.name}", color = Lab.AmberText)
        if (e.signature.isNotEmpty()) Mono(e.signature, color = Lab.TextDim)
        if (e.doc.isNotEmpty()) Documentation(e.doc)
        for (x in e.members) Column(Modifier.padding(start = 12.dp)) {
            Mono(".${x.name}${x.signature}", color = Lab.CyanText)
            if (x.doc.isNotEmpty()) Small(x.doc)
        }
    }
}

@Composable
private fun EnvironmentPanel() {
    val lab = LocalServices.current.code.python
    val status by lab.status.collectAsState()
    val packages by lab.packages.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(tr("Ambiente Python", "Python environment")) {
            val info = status.info
            if (info == null) Body(tr("Python è spento: parte da solo alla prima esecuzione.", "Python is off: it starts by itself at the first run."), dim = true)
            else {
                Reading("CPython", info.version)
                Reading(tr("Processore", "Processor"), info.machine)
                Reading(tr("Pagine di memoria", "Memory pages"), "${info.pageSize / 1024} kB")
                if (info.pageSize > 4096) Small(tr("Questo telefono usa pagine di memoria grandi e alcune librerie sono compilate per quelle da 4 kB: se un import fallisce, il motivo può essere questo.", "This phone uses large memory pages and some libraries are built for 4 kB ones: if an import fails, this may be the reason."))
            }
            if (packages == null) SecondaryButton(tr("Mostra i pacchetti installati", "Show the installed packages"), enabled = status.phase == PythonPhase.OFF || status.phase == PythonPhase.READY) { lab.loadPackages() }
            packages?.forEach { Reading(it.name, it.version) }
        }
        Panel(tr("Come vengono eseguiti i programmi", "How programs are run")) {
            Small(tr("I programmi girano in un processo separato: se uno si blocca o esaurisce la memoria, l'app e i tuoi file restano al sicuro e Python riparte.", "Programs run in a separate process: if one hangs or runs out of memory, the app and your files are safe and Python starts again."))
            Small(tr("Il processo separato non è però una protezione contro programmi malevoli: un programma può leggere e cancellare i progetti e i dati dell'app. Esegui solo codice di cui ti fidi. I file importati non vengono mai eseguiti da soli.", "The separate process is not, however, a protection against malicious programs: a program can read and delete the projects and data of the app. Run only code you trust. Imported files are never executed by themselves."))
            Small(tr("Ferma interrompe un programma fra un'istruzione e l'altra. Se un calcolo lungo non risponde entro qualche secondo, viene chiuso il processo e le variabili si perdono.", "Stop interrupts a program between one instruction and the next. If a long computation does not react within a few seconds, the process is ended and the variables are lost."))
            Small(tr("Non si possono installare altri pacchetti: l'app non ha accesso a Internet.", "Other packages cannot be installed: the app has no Internet access."))
        }
    }
}
