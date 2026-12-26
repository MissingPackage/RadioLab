package app.radiolab.ui.flipper

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.radiolab.core.ble.LinkException
import app.radiolab.core.flipper.FlipperFile
import app.radiolab.core.flipper.FlipperKey
import app.radiolab.core.flipper.FlipperScripts
import app.radiolab.core.flipper.ScreenFrame
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.code.DotsMenu
import app.radiolab.ui.code.size
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.ProgressBar
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.ToolTabs
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import kotlinx.coroutines.launch

/** Which Flipper is connected, what is being done with it and what went wrong. */
@Composable
fun LinkPanel(modifier: Modifier = Modifier) {
    val services = LocalServices.current
    val desk = services.flipper
    val link by desk.link.collectAsState()
    val task by desk.task.collectAsState()
    val error by desk.error.collectAsState()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel).heightIn(min = 60.dp).padding(start = 14.dp, end = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val t = task
                if (t != null) {
                    Body(t.label)
                    if (t.total > 0) {
                        ProgressBar(t.done.toFloat() / t.total, Modifier.semantics { contentDescription = tr("Avanzamento", "Progress") })
                        Small(tr("${size(t.done)} di ${size(t.total)}", "${size(t.done)} of ${size(t.total)}"))
                    }
                } else if (link.open) {
                    Text(link.name, style = MaterialTheme.typography.titleSmall, color = Lab.AmberText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Small(tr("Collegato", "Connected") + if (link.about.isEmpty()) "" else ", " + link.about)
                } else {
                    Text(tr("Nessun Flipper collegato", "No Flipper connected"), style = MaterialTheme.typography.titleSmall)
                    Small(tr("Accendi il Bluetooth sul Flipper e chiudi le altre app che lo usano.", "Turn on Bluetooth on the Flipper and close the other apps that use it."))
                }
            }
            when {
                task != null -> TextButton({ desk.cancel() }) { Text(tr("Annulla", "Cancel"), color = Lab.TextDim) }
                link.open -> DotsMenu(
                    tr("Azioni sul collegamento", "Connection actions"),
                    tr("Scollega", "Disconnect") to { desk.disconnect() },
                    tr("Usa un altro Flipper", "Use another Flipper") to { desk.change() },
                )
                else -> PrimaryButton(tr("Collega", "Connect"), Modifier.padding(end = 6.dp)) { desk.connect() }
            }
        }
        error?.let {
            Note(it.text, NoteKind.ERROR)
            WrapRow {
                if (it.code == LinkException.NOT_READY) SecondaryButton(tr("Attiva il Bluetooth e i permessi", "Turn on Bluetooth and permissions")) {
                    desk.error.value = null
                    services.scanner.resolve()
                }
                if (it.code == LinkException.NOT_FOUND && !link.open) SecondaryButton(tr("Scegli un altro Flipper", "Choose another Flipper")) { desk.change() }
            }
        }
    }
    DeskQuestions(desk)
}

@Composable
private fun DeskQuestions(desk: FlipperDesk) {
    val q = desk.question.collectAsState().value ?: return
    AlertDialog(
        onDismissRequest = { desk.answer(false) },
        confirmButton = { TextButton({ desk.answer(true) }) { Text(tr("Sostituisci", "Replace"), color = Lab.Critical) } },
        dismissButton = { TextButton({ desk.answer(false) }) { Text(tr("Annulla", "Cancel"), color = Lab.TextDim) } },
        title = { Text(tr("Sostituire il file sul Flipper?", "Replace the file on the Flipper?"), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Mono(q.path, color = Lab.CyanText)
                Body(tr("Quello che c'è adesso non è l'ultima versione caricata da qui e andrebbe perso.", "What is there now is not the last version uploaded from here and would be lost."))
            }
        },
        containerColor = Lab.Panel,
    )
}

// Display

private val LIT = Color(0xFFFF8A1F)
private val INK = Color(0xFF1B0E00)

/** The display of the connected Flipper, as it sends it, with its keys. */
@Composable
fun ScreenPanel(modifier: Modifier = Modifier) {
    val desk = LocalServices.current.flipper
    val link by desk.link.collectAsState()
    val frame by desk.frame.collectAsState()
    DisposableEffect(desk) {
        desk.watch(true)
        onDispose { desk.watch(false) }
    }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lab.Panel).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text(tr("Schermo del Flipper, dal vivo", "Screen of the Flipper, live"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall)
        val f = frame
        if (f != null) Display(f)
        else Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(8.dp)).background(Lab.Screen).padding(16.dp), Alignment.Center) {
            Small(if (link.open) tr("In attesa della prima immagine…", "Waiting for the first picture…") else tr("Si vede quando il Flipper è collegato.", "It appears when the Flipper is connected."))
        }
        Keys(link.open) { key, long -> desk.press(key, long) }
        Small(tr("Tieni premuto un tasto per la pressione lunga.", "Hold a key for a long press."))
    }
}

@Composable
private fun Display(f: ScreenFrame) {
    val shape = RoundedCornerShape(8.dp)
    Canvas(
        Modifier.widthIn(max = if (f.upright) 200.dp else 420.dp).fillMaxWidth().clip(shape).background(LIT).border(1.dp, Lab.Line, shape).padding(8.dp)
            .aspectRatio(f.width.toFloat() / f.height).semantics { contentDescription = tr("Immagine dello schermo del Flipper", "Picture of the screen of the Flipper") },
    ) {
        val w = size.width / f.width
        val h = size.height / f.height
        for (y in 0 until f.height) {
            var x = 0
            while (x < f.width) {
                if (!f.dark(x, y)) { x++; continue }
                val from = x
                while (x < f.width && f.dark(x, y)) x++
                // Slightly larger than the point, so that no light line shows between two of them.
                drawRect(INK, Offset(from * w, y * h), Size((x - from) * w + 0.5f, h + 0.5f))
            }
        }
    }
}

@Composable
private fun Keys(enabled: Boolean, onPress: (FlipperKey, Boolean) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Bottom) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Key("▲", tr("Su", "Up"), FlipperKey.UP, enabled, onPress)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Key("◀", tr("Sinistra", "Left"), FlipperKey.LEFT, enabled, onPress)
            Key("OK", "OK", FlipperKey.OK, enabled, onPress)
            Key("▶", tr("Destra", "Right"), FlipperKey.RIGHT, enabled, onPress)
        }
        Key("▼", tr("Giù", "Down"), FlipperKey.DOWN, enabled, onPress)
    }
    Key("↩", tr("Indietro sul Flipper", "Back on the Flipper"), FlipperKey.BACK, enabled, onPress)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Key(label: String, description: String, key: FlipperKey, enabled: Boolean, onPress: (FlipperKey, Boolean) -> Unit) = Box(
    Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Lab.PanelHigh).border(1.dp, Lab.Line, RoundedCornerShape(10.dp))
        .combinedClickable(enabled, role = Role.Button, onLongClickLabel = tr("Pressione lunga", "Long press"), onLongClick = { onPress(key, true) }) { onPress(key, false) }
        .semantics { contentDescription = description },
    Alignment.Center,
) { Text(label, style = MaterialTheme.typography.titleMedium, color = if (enabled) (if (key == FlipperKey.OK) Lab.AmberText else Lab.Text) else Lab.TextDim.copy(alpha = 0.4f)) }

// Files

private sealed interface FileDialog {
    object Folder : FileDialog
    class Rename(val file: FlipperFile) : FileDialog
    class Delete(val file: FlipperFile) : FileDialog
}

/** Files on the memory card of the Flipper. [toProject] copies one into the open project. */
@Composable
fun FlipperFiles(modifier: Modifier = Modifier, toProject: ((name: String, content: ByteArray) -> Unit)? = null) {
    val services = LocalServices.current
    val transfer = services.code.transfer
    val desk = services.flipper
    val link by desk.link.collectAsState()
    val folder by desk.folder.collectAsState()
    val task by desk.task.collectAsState()
    val idle = task == null
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<FileDialog?>(null) }
    // The first reading follows the connection, which the user has asked for.
    LaunchedEffect(link.open, idle) { if (link.open && idle && folder.entries == null && desk.error.value == null) desk.open(folder.path) }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Mono(folder.path, color = Lab.CyanText)
                folder.space?.let { Small(tr("Liberi ${size(it.free)} di ${size(it.total)}", "${size(it.free)} free of ${size(it.total)}")) }
            }
            if (link.open) {
                DotsMenu(
                    tr("Nuovo", "New"),
                    tr("Copia qui un file del telefono", "Copy a file of the phone here") to {
                        transfer.pick { name, content ->
                            val bytes = content.readNBytesUpTo(MAX_UPLOAD + 1)
                            if (bytes.size > MAX_UPLOAD) scope.launch { transfer.say(tr("Il file supera ${MAX_UPLOAD shr 20} MB: con il Bluetooth ci vorrebbe troppo.", "The file is larger than ${MAX_UPLOAD shr 20} MB: over Bluetooth it would take too long.")) }
                            else desk.write(name.substringAfterLast('/'), bytes)
                        }
                    },
                    tr("Nuova cartella", "New folder") to { dialog = FileDialog.Folder },
                    icon = LabIcons.Add,
                )
                DotsMenu(
                    tr("Altre azioni sui file", "More file actions"),
                    tr("Aggiorna l'elenco", "Refresh the list") to { desk.open(folder.path) },
                    tr("Vai agli script di RadioLab", "Go to the scripts of RadioLab") to { desk.open(FlipperScripts.FOLDER) },
                    tr("Vai ai risultati degli script", "Go to the results of the scripts") to { desk.open(FlipperScripts.DATA) },
                )
            }
        }
        val entries = folder.entries
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp)) {
            folder.parent?.let { parent ->
                if (link.open) item { EntryRow("..", null, true, idle, { desk.open(parent) }) }
            }
            when {
                !link.open -> item { Body(tr("I file si vedono quando il Flipper è collegato.", "The files appear when the Flipper is connected."), Modifier.padding(12.dp), dim = true) }
                entries == null -> Unit
                entries.isEmpty() -> item { Body(tr("La cartella è vuota.", "The folder is empty."), Modifier.padding(12.dp), dim = true) }
                else -> items(entries, key = { it.name }) { f ->
                    val rename = tr("Rinomina", "Rename") to { dialog = FileDialog.Rename(f) }
                    val delete = tr("Elimina", "Delete") to { dialog = FileDialog.Delete(f) }
                    val save = tr("Copia sul telefono", "Copy to the phone") to {
                        desk.read(f) { bytes -> scope.launch { transfer.save(f.name, "application/octet-stream") { it.write(bytes) } } }
                    }
                    EntryRow(f.name, if (f.folder) null else size(f.size), f.folder, idle, { if (f.folder) desk.open(folder.path + "/" + f.name) }) {
                        val label = tr("Azioni su ${f.name}", "Actions on ${f.name}")
                        when {
                            f.folder -> DotsMenu(label, rename, delete)
                            toProject == null -> DotsMenu(label, save, rename, delete)
                            else -> DotsMenu(label, tr("Copia nel progetto", "Copy into the project") to { desk.read(f) { bytes -> scope.launch { toProject(f.name, bytes) } } }, save, rename, delete)
                        }
                    }
                }
            }
        }
    }

    fun close() { dialog = null }
    when (val d = dialog) {
        null -> Unit
        FileDialog.Folder -> NameDialog(tr("Nuova cartella", "New folder"), "", tr("Crea", "Create"), ::close) { desk.makeFolder(it); close() }
        is FileDialog.Rename -> NameDialog(tr("Rinomina ${d.file.name}", "Rename ${d.file.name}"), d.file.name, tr("Rinomina", "Rename"), ::close) { desk.rename(d.file.name, it); close() }
        is FileDialog.Delete -> AlertDialog(
            onDismissRequest = ::close,
            confirmButton = { TextButton({ desk.delete(d.file); close() }) { Text(tr("Elimina", "Delete"), color = Lab.Critical) } },
            dismissButton = { TextButton(::close) { Text(tr("Annulla", "Cancel"), color = Lab.TextDim) } },
            title = { Text(tr("Eliminare ${d.file.name} dal Flipper?", "Delete ${d.file.name} from the Flipper?"), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Mono(folder.path + "/" + d.file.name, color = Lab.CyanText)
                    Body(if (d.file.folder) tr("La cartella viene eliminata con tutto quello che contiene. Non si può annullare.", "The folder is deleted with everything in it. This cannot be undone.") else tr("Non si può annullare.", "This cannot be undone."))
                }
            },
            containerColor = Lab.Panel,
        )
    }
}

private const val MAX_UPLOAD = 16 shl 20

private fun java.io.InputStream.readNBytesUpTo(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val piece = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(piece, 0, minOf(piece.size, limit - out.size()))
        if (n < 0) break
        out.write(piece, 0, n)
    }
    return out.toByteArray()
}

@Composable
private fun EntryRow(name: String, detail: String?, folder: Boolean, enabled: Boolean, onOpen: () -> Unit, menu: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = folder && enabled, role = Role.Button, onClick = onOpen).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(if (folder) LabIcons.Folder else LabIcons.File, null, Modifier.size(18.dp), tint = if (folder) Lab.AmberText else Lab.TextDim)
    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(detail, style = MaterialTheme.typography.labelSmall, color = Lab.TextDim)
    }
    if (enabled) menu()
}

@Composable
private fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val good = name.isNotBlank() && '/' !in name && name.trim() != initial
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ onConfirm(name.trim()) }, enabled = good) { Text(confirm, color = if (good) Lab.AmberText else Lab.TextDim) } },
        dismissButton = { TextButton(onDismiss) { Text(tr("Annulla", "Cancel"), color = Lab.TextDim) } },
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabField(tr("Nome", "Name"), name, mono = false) { name = it }
                Small(tr("Il Flipper accetta solo lettere senza accenti, cifre e segni comuni.", "The Flipper accepts only plain letters, digits and common signs."))
            }
        },
        containerColor = Lab.Panel,
    )
}

// The whole tool, outside the projects

private enum class DeskView { SCREEN, FILES }

@Composable
fun FlipperTool() = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth >= 660.dp
    var view by remember { mutableStateOf(DeskView.SCREEN) }
    Column(Modifier.fillMaxSize()) {
        LinkPanel(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp))
        if (wide) Row(Modifier.weight(1f)) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 12.dp, bottom = 12.dp)) { ScreenPanel() }
            Box(Modifier.width(12.dp))
            FlipperFiles(Modifier.weight(1f))
        } else {
            ToolTabs(DeskView.entries, view, { if (it == DeskView.SCREEN) tr("Schermo", "Screen") else tr("File", "Files") }) { view = it }
            if (view == DeskView.SCREEN) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) { ScreenPanel() }
            else FlipperFiles(Modifier.weight(1f))
        }
    }
}
