package app.radiolab.ui.devices

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.radiolab.core.ble.FlipperFirmware
import app.radiolab.core.devices.AccessKind
import app.radiolab.core.devices.AccessRequest
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Small
import app.radiolab.ui.theme.Lab

/** Shown over any section: a program goes on while the user looks at something else. */
@Composable
fun ProgramQuestions(gate: ProgramGate) {
    val question by gate.question.collectAsState()
    when (val q = question) {
        null -> Unit
        is ProgramGate.Allow -> AllowDialog(q)
        is ProgramGate.Choose -> ChooseDialog(q)
    }
}

private fun title(r: AccessRequest) = when (r.kind) {
    AccessKind.CONNECT -> tr("Il programma vuole collegarsi a ${r.device}", "The program wants to connect to ${r.device}")
    AccessKind.WRITE -> tr("Il programma vuole scrivere su ${r.device}", "The program wants to write to ${r.device}")
    AccessKind.CREATE -> tr("Il programma vuole creare file su ${r.device}", "The program wants to create files on ${r.device}")
    AccessKind.REPLACE -> tr("Il programma vuole modificare un file di ${r.device}", "The program wants to change a file on ${r.device}")
    AccessKind.DELETE -> tr("Il programma vuole eliminare da ${r.device}", "The program wants to delete from ${r.device}")
    AccessKind.START -> tr("Il programma vuole avviare un'app su ${r.device}", "The program wants to start an app on ${r.device}")
}

private fun explanation(r: AccessRequest) = when (r.kind) {
    AccessKind.CONNECT -> tr("Non è fra i dispositivi che hai registrato come tuoi. Consenti solo se è tuo.", "It is not among the devices you registered as yours. Allow it only if it is yours.")
    AccessKind.WRITE -> tr("Un valore scritto può cambiare come funziona il dispositivo.", "A value written can change how the device works.")
    AccessKind.CREATE -> tr("Vale per tutti i file nuovi del programma. Quelli che ci sono già non vengono toccati.", "It holds for all the new files of the program. The files already there are not touched.")
    AccessKind.REPLACE -> tr("Il contenuto o il nome di prima va perso.", "The previous content or name is lost.")
    AccessKind.DELETE -> tr("Non si può annullare.", "It cannot be undone.")
    AccessKind.START -> tr("Il Flipper esegue l'app come se la aprissi dal suo menu.", "The Flipper runs the app as if you opened it from its menu.")
}

@Composable
private fun AllowDialog(q: ProgramGate.Allow) {
    val r = q.request
    val dangerous = r.kind == AccessKind.DELETE || r.kind == AccessKind.REPLACE
    AlertDialog(
        onDismissRequest = { q.answer(false) },
        // A touch beside the dialog, easy to make while the program shows it, is not an answer.
        properties = DialogProperties(dismissOnClickOutside = false),
        confirmButton = { TextButton({ q.answer(true) }) { Text(tr("Consenti", "Allow"), color = if (dangerous) Lab.Critical else Lab.AmberText) } },
        dismissButton = { TextButton({ q.answer(false) }) { Text(tr("Non consentire", "Do not allow"), color = Lab.TextDim) } },
        title = { Text(title(r), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.detail.isNotEmpty()) Mono(r.detail, color = Lab.CyanText)
                Body(explanation(r))
                Small(if (dangerous) tr("Verrà chiesto ogni volta.", "It will be asked every time.") else tr("Vale fino alla fine del programma.", "It lasts until the program ends."))
                if (r.kind == AccessKind.CONNECT) Small(r.address)
            }
        },
        containerColor = Lab.Panel,
    )
}

private class Candidate(val address: String, val name: String?, val rssi: Int?, val own: Boolean)

@Composable
private fun ChooseDialog(q: ProgramGate.Choose) {
    val services = LocalServices.current
    val seen by services.scanner.devices.collectAsState()
    val own by services.registry.devices.collectAsState()
    val candidates = seen.mapNotNull { d ->
        val mine = own.firstOrNull { d.address in it.addresses }
        if (q.flippersOnly && mine?.flipper != true && !d.fromFlipper && !FlipperFirmware.advertisedBy(d.packet)) null
        else Candidate(d.address, mine?.alias ?: d.name, d.rssi, mine != null)
    // The order must not change under the finger, so the power does not count.
    }.sortedWith(compareBy({ !it.own }, { it.name == null }, { it.name?.lowercase() }, { it.address }))
    AlertDialog(
        onDismissRequest = { q.answer(null) },
        properties = DialogProperties(dismissOnClickOutside = false),
        confirmButton = {},
        dismissButton = { TextButton({ q.answer(null) }) { Text(tr("Annulla", "Cancel"), color = Lab.TextDim) } },
        title = { Text(if (q.flippersOnly) tr("Scegli il Flipper", "Choose the Flipper") else tr("Scegli il dispositivo", "Choose the device"), style = MaterialTheme.typography.titleMedium) },
        text = {
            if (candidates.isEmpty()) Body(
                if (q.flippersOnly) tr("In ascolto… Il Flipper deve essere acceso, con il Bluetooth attivo e non collegato ad altre app.", "Listening… The Flipper must be on, with Bluetooth enabled and not connected to other apps.")
                else tr("In ascolto…", "Listening…"),
            ) else LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(candidates, key = { it.address }) { c ->
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { q.answer(c.address) }.heightIn(min = 56.dp).padding(vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name ?: tr("Senza nome", "Without a name"), color = if (c.own) Lab.AmberText else Lab.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Small(c.address + if (c.own) tr(" · tuo", " · yours") else "")
                        }
                        Mono(c.rssi?.let { "$it dBm" } ?: "")
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Lab.Line))
                }
            }
        },
        containerColor = Lab.Panel,
    )
}
