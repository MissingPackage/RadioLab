package app.radiolab.ui.archive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.radiolab.core.ble.Origin
import app.radiolab.ui.ExperimentRecord
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.OriginTag
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ArchiveScreen() {
    val experiments = LocalServices.current.experiments
    val all by experiments.all.collectAsState()
    if (all.isEmpty()) Column(Modifier.padding(12.dp)) {
        Note("L'archivio è vuoto. In ogni laboratorio il pulsante \"Salva in archivio\" conserva qui parametri e dati dell'esperimento, solo su questo telefono.")
    } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(all, key = { it.id }) { ExperimentCard(it) }
    }
}

@Composable
private fun ExperimentCard(e: ExperimentRecord) {
    val services = LocalServices.current
    var open by remember(e.id) { mutableStateOf(false) }
    var confirm by remember(e.id) { mutableStateOf(false) }
    val date = remember(e.id) { SimpleDateFormat("d MMM yyyy, HH:mm:ss", Locale.ITALIAN).format(Date(e.createdMillis)) }
    Panel(e.title, trailing = { OriginTag(if (e.measured) Origin.MEASURED else Origin.SIMULATED) }) {
        Small("${e.kind}, $date")
        Body(e.summary)
        if (open) {
            Mono(e.parameters)
            Reading("Righe di dati", "${(e.csv.count { it == '\n' } - 1).coerceAtLeast(0)}")
            Mono(e.csv.lineSequence().take(6).joinToString("\n"))
        }
        WrapRow {
            SecondaryButton(if (open) "Chiudi" else "Dettagli") { open = !open }
            SecondaryButton("Esporta CSV") { services.files.export("radiolab-${e.id}.csv", "text/csv", e.csv) }
            SecondaryButton("Parametri JSON") { services.files.export("radiolab-${e.id}.json", "application/json", e.parameters) }
            SecondaryButton(if (confirm) "Conferma: elimina" else "Elimina") { if (confirm) experimentsDelete(services, e.id) else confirm = true }
        }
    }
}

private fun experimentsDelete(services: app.radiolab.ui.Services, id: Long) = services.experiments.delete(id)

@Composable
fun InfoScreen(version: String) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Panel("Cosa è vero e cosa è calcolato") {
        Body("Ogni dato porta un'etichetta: misurato, dichiarato o simulato.")
        Body("Il laboratorio BLE usa davvero la radio Bluetooth del telefono. Segnali, Sub-GHz virtuale e statistica sono calcoli numerici: nessuno di quei segnali viene trasmesso.")
    }
    Panel("Limiti della radio del telefono") {
        Body("Android dà accesso ai pacchetti BLE già decodificati, non all'onda: niente campioni IQ, spettro o fase del segnale reale.")
        Body("Il telefono non ha un trasmettitore né un ricevitore a 433 o 868 MHz. Per quelle frequenze c'è il Flipper, e qui si studiano le sue registrazioni.")
        Body("L'RSSI è arrotondato a 1 dBm e non calibrato. Il valore 127 significa \"non disponibile\" e viene trattato come dato mancante.")
    }
    Panel("Limiti del Flipper Zero") {
        Body("Un file RAW contiene le durate degli impulsi demodulati dal chip CC1101, non il segnale radio.")
        Body("Nell'app BLE Beacon tensione, corrente e temperature della batteria sono misurate; umidità, indirizzi e contatori di alcuni formati sono inventati. RadioLab lo segnala campo per campo.")
        Body("Il Flipper non è un central BLE generico: per la periferica virtuale serve un altro dispositivo.")
    }
    Panel("Dati e riservatezza") {
        Body("L'app non usa Internet, non ha account e non legge la posizione. Android chiede il permesso di posizione perché i beacon BLE possono rivelarla.")
        Body("Lo Scanner tiene in memoria ciò che riceve e lo dimentica quando chiudi l'app. Restano sul telefono solo i dispositivi che registri, le sessioni di confronto e gli esperimenti che salvi, finché non li elimini.")
        Body("RadioLab non collega da solo indirizzi diversi allo stesso dispositivo: molti telefoni e accessori li cambiano apposta per non essere seguiti. Lo fai tu, per i tuoi.")
    }
    Panel("Uso corretto") {
        Body("Studia solo dispositivi tuoi o di laboratorio, protocolli documentati e dati sintetici. RadioLab non decifra, non clona e non ritrasmette segnali altrui.")
    }
    Panel("Riferimenti") {
        Body("I formati dei beacon sono verificati sul codice di BLE Beacon per Flipper Zero, github.com/steanlab/BLE-Beacon, e sulle specifiche pubbliche di BTHome, Eddystone e iBeacon.")
        Body("Codici dei produttori e dei servizi Bluetooth: tabelle dei progetti bluetooth-numbers e bleak, licenza MIT. I codici più recenti possono mancare.")
        Body("Carattere dei numeri: JetBrains Mono, licenza SIL Open Font License 1.1.")
        Reading("Versione", version)
    }
}
