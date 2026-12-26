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
import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.ble.Origin
import app.radiolab.core.tr
import app.radiolab.ui.ExperimentRecord
import app.radiolab.ui.LocalLanguage
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.ChipChoice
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

@Composable
fun ArchiveScreen() {
    val experiments = LocalServices.current.experiments
    val all by experiments.all.collectAsState()
    if (all.isEmpty()) Column(Modifier.padding(12.dp)) {
        Note(tr("L'archivio è vuoto. In ogni laboratorio il pulsante \"Salva in archivio\" conserva qui parametri e dati dell'esperimento, solo su questo telefono.", "The archive is empty. In every lab the \"Save to archive\" button stores the experiment's parameters and data here, on this phone only."))
    } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(all, key = { it.id }) { ExperimentCard(it) }
    }
}

@Composable
private fun ExperimentCard(e: ExperimentRecord) {
    val services = LocalServices.current
    var open by remember(e.id) { mutableStateOf(false) }
    var confirm by remember(e.id) { mutableStateOf(false) }
    val date = remember(e.id) { SimpleDateFormat("d MMM yyyy, HH:mm:ss", I18n.locale).format(Date(e.createdMillis)) }
    Panel(e.title, trailing = { OriginTag(if (e.measured) Origin.MEASURED else Origin.SIMULATED) }) {
        Small("${e.kind}, $date")
        Body(e.summary)
        if (open) {
            Mono(e.parameters)
            Reading(tr("Righe di dati", "Data rows"), "${(e.csv.count { it == '\n' } - 1).coerceAtLeast(0)}")
            Mono(e.csv.lineSequence().take(6).joinToString("\n"))
        }
        WrapRow {
            SecondaryButton(if (open) tr("Chiudi", "Close") else tr("Dettagli", "Details")) { open = !open }
            SecondaryButton(tr("Esporta CSV", "Export CSV")) { services.files.export("radiolab-${e.id}.csv", "text/csv", e.csv) }
            SecondaryButton(tr("Parametri JSON", "Parameters as JSON")) { services.files.export("radiolab-${e.id}.json", "application/json", e.parameters) }
            SecondaryButton(if (confirm) tr("Conferma: elimina", "Confirm: delete") else tr("Elimina", "Delete")) { if (confirm) experimentsDelete(services, e.id) else confirm = true }
        }
    }
}

private fun experimentsDelete(services: app.radiolab.ui.Services, id: Long) = services.experiments.delete(id)

@Composable
fun InfoScreen(version: String) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val language = LocalLanguage.current
    Panel("Lingua / Language") {
        ChipChoice(Language.entries, language.current, { it.title }) { if (it != language.current) language.choose(it) }
    }
    Panel(tr("Cosa è vero e cosa è calcolato", "What is real and what is computed")) {
        Body(tr("Ogni dato porta un'etichetta: misurato, dichiarato o simulato.", "Every value carries a label: measured, declared or simulated."))
        Body(tr("Il laboratorio BLE usa davvero la radio Bluetooth del telefono. Segnali, Sub-GHz virtuale e statistica sono calcoli numerici: nessuno di quei segnali viene trasmesso.", "The BLE lab really uses the phone's Bluetooth radio. Signals, virtual Sub-GHz and statistics are numerical computations: none of those signals is transmitted."))
    }
    Panel(tr("Limiti della radio del telefono", "Limits of the phone's radio")) {
        Body(tr("Android dà accesso ai pacchetti BLE già decodificati, non all'onda: niente campioni IQ, spettro o fase del segnale reale.", "Android gives access to BLE packets that are already decoded, not to the wave: no IQ samples, spectrum or phase of the real signal."))
        Body(tr("Il telefono non ha un trasmettitore né un ricevitore a 433 o 868 MHz. Per quelle frequenze c'è il Flipper, e qui si studiano le sue registrazioni.", "The phone has no transmitter or receiver at 433 or 868 MHz. The Flipper covers those frequencies, and its recordings are studied here."))
        Body(tr("L'RSSI è arrotondato a 1 dBm e non calibrato. Il valore 127 significa \"non disponibile\" e viene trattato come dato mancante.", "RSSI is rounded to 1 dBm and not calibrated. The value 127 means \"not available\" and is treated as missing data."))
    }
    Panel(tr("Limiti del Flipper Zero", "Limits of the Flipper Zero")) {
        Body(tr("Un file RAW contiene le durate degli impulsi demodulati dal chip CC1101, non il segnale radio.", "A RAW file contains the durations of the pulses demodulated by the CC1101 chip, not the radio signal."))
        Body(tr("Nell'app BLE Beacon tensione, corrente e temperature della batteria sono misurate; umidità, indirizzi e contatori di alcuni formati sono inventati. RadioLab lo segnala campo per campo.", "In the BLE Beacon app battery voltage, current and temperatures are measured; humidity, addresses and counters of some formats are made up. RadioLab flags this field by field."))
        Body(tr("Il Flipper non è un central BLE generico: per la periferica virtuale serve un altro dispositivo.", "The Flipper is not a generic BLE central: the virtual peripheral needs another device."))
    }
    Panel(tr("Dati e riservatezza", "Data and privacy")) {
        Body(tr("L'app non usa Internet, non ha account e non legge la posizione. Android chiede il permesso di posizione perché i beacon BLE possono rivelarla.", "The app does not use the Internet, has no accounts and does not read your location. Android asks for the location permission because BLE beacons can reveal it."))
        Body(tr("Lo Scanner tiene in memoria ciò che riceve e lo dimentica quando chiudi l'app. Restano sul telefono solo i dispositivi che registri, le sessioni di confronto e gli esperimenti che salvi, finché non li elimini.", "The Scanner keeps what it receives in memory and forgets it when you close the app. Only the devices you register, the comparison sessions and the experiments you save stay on the phone, until you delete them."))
        Body(tr("RadioLab non collega da solo indirizzi diversi allo stesso dispositivo: molti telefoni e accessori li cambiano apposta per non essere seguiti. Lo fai tu, per i tuoi.", "RadioLab never links different addresses to the same device by itself: many phones and accessories change them on purpose so that they cannot be followed. You do it, for your own."))
    }
    Panel(tr("Uso corretto", "Proper use")) {
        Body(tr("Studia solo dispositivi tuoi o di laboratorio, protocolli documentati e dati sintetici. RadioLab non decifra, non clona e non ritrasmette segnali altrui.", "Study only your own or lab devices, documented protocols and synthetic data. RadioLab does not decrypt, clone or retransmit other people's signals."))
    }
    Panel(tr("Riferimenti", "References")) {
        Body(tr("I formati dei beacon sono verificati sul codice di BLE Beacon per Flipper Zero, github.com/steanlab/BLE-Beacon, e sulle specifiche pubbliche di BTHome, Eddystone e iBeacon.", "Beacon formats are checked against the code of BLE Beacon for Flipper Zero, github.com/steanlab/BLE-Beacon, and the public BTHome, Eddystone and iBeacon specifications."))
        Body(tr("Codici dei produttori e dei servizi Bluetooth: tabelle dei progetti bluetooth-numbers e bleak, licenza MIT. I codici più recenti possono mancare.", "Bluetooth manufacturer and service codes: tables from the bluetooth-numbers and bleak projects, MIT licence. The most recent codes may be missing."))
        Body(tr("Carattere dei numeri: JetBrains Mono, licenza SIL Open Font License 1.1.", "Typeface for numbers: JetBrains Mono, SIL Open Font License 1.1."))
        Body(tr("Sezione Codice: CPython e Chaquopy, NumPy, SciPy, pandas, Matplotlib, SymPy e l'editor sora-editor (LGPL 2.1). Le licenze sono elencate nel repository, cartella licenses.", "Code section: CPython and Chaquopy, NumPy, SciPy, pandas, Matplotlib, SymPy and the sora-editor editor (LGPL 2.1). The licences are listed in the repository, folder licenses."))
        Reading(tr("Versione", "Version"), version)
    }
}
