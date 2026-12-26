package app.radiolab.ui.ble

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.radiolab.core.tr
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.ToolTabs
import app.radiolab.ui.flipper.FlipperTool

@Composable
fun BleScreen(state: BleState) {
    Column(Modifier.fillMaxSize()) {
        ToolTabs(BleTool.values().toList(), state.tool, { it.label }) { state.tool = it }
        when (state.tool) {
            BleTool.SCANNER -> ScannerTool(state)
            BleTool.PACKETS -> PacketsTool(state)
            BleTool.EXPERIMENTS -> ExperimentTool(state)
            BleTool.FLIPPER -> FlipperTool()
            BleTool.PERIPHERAL -> PeripheralTool(state)
            BleTool.GUIDE -> Guide()
        }
    }
}

@Composable
private fun Guide() = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Panel(tr("I due modi del Flipper", "The Flipper's two modes")) {
        Body(tr("Con l'app BLE Beacon il Flipper trasmette un beacon con nome FZ e un indirizzo scelto dall'app. Con il Bluetooth normale, acceso dalle impostazioni, annuncia invece il proprio nome e un altro indirizzo.", "With the BLE Beacon app the Flipper transmits a beacon with an FZ name and an address chosen by the app. With normal Bluetooth, turned on from the settings, it advertises its own name and a different address."))
        Body(tr("Per lo Scanner sono quindi due dispositivi diversi. Registra il primo con È il mio Flipper, poi apri il secondo e collegalo allo stesso dispositivo: da quel momento compaiono entrambi in I miei Flipper e si possono confrontare in Esperimenti.", "For the Scanner they are therefore two different devices. Register the first with It is my Flipper, then open the second and link it to the same device: from then on both appear in My Flippers and can be compared in Experiments."))
        Body(tr("Quando il Flipper è collegato all'app del telefono non si annuncia più: per vederlo nello Scanner chiudi quel collegamento.", "When the Flipper is connected to its phone app it stops advertising: to see it in the Scanner, close that connection."))
        Body(tr("Il nome non basta a riconoscerlo da solo, perché chiunque può annunciare lo stesso nome: per questo il collegamento lo fai tu.", "The name alone is not enough to recognise it, because anyone can advertise the same name: that is why you make the link yourself."))
    }
    Panel(tr("Bastano il telefono e il Flipper", "Phone and Flipper are enough")) {
        Body(tr("Ricevere i beacon del Flipper con l'app BLE Beacon, leggerne la telemetria, confrontare i pacchetti, misurare l'RSSI a distanze diverse.", "Receive the Flipper's beacons from the BLE Beacon app, read the telemetry, compare packets, measure RSSI at different distances."))
        Body(tr("Registrare un segnale con Sub-GHz, Read RAW sul Flipper e studiarlo nel laboratorio Sub-GHz.", "Record a signal with Sub-GHz, Read RAW on the Flipper and study it in the Sub-GHz lab."))
    }
    Panel(tr("Basta il telefono", "The phone is enough")) {
        Body(tr("Tutto il laboratorio Segnali, gli esperimenti statistici, i protocolli sintetici Sub-GHz, l'esame di pacchetti incollati e il corso.", "The whole Signals lab, the statistical experiments, the synthetic Sub-GHz protocols, the analysis of pasted packets and the course."))
    }
    Panel(tr("Serve un secondo telefono o un computer", "A second phone or a computer is needed")) {
        Body(tr("La periferica virtuale ha bisogno di qualcuno che la ascolti e si colleghi: un central BLE. Va bene un secondo telefono con RadioLab, che la mostra nello Scanner e ne esplora i servizi, oppure con nRF Connect.", "The virtual peripheral needs someone to listen and connect: a BLE central. A second phone works, either with RadioLab, which shows it in the Scanner and explores its services, or with nRF Connect."))
        Body(tr("Con due telefoni: sul primo avvia Periferica virtuale, sul secondo apri Scanner, scegli il dispositivo e poi Esplora i servizi GATT.", "With two phones: start Virtual peripheral on the first, open Scanner on the second, choose the device and then Explore the GATT services."))
    }
    Panel(tr("Cosa non può fare il Flipper", "What the Flipper cannot do")) {
        Body(tr("Il firmware del Flipper Zero usa il BLE come periferica: verso l'app per telefono, come tastiera o come beacon. Non offre una funzione generica per cercare altri dispositivi e collegarsi, quindi non può fare da central per questi esperimenti.", "The Flipper Zero firmware uses BLE as a peripheral: towards the phone app, as a keyboard or as a beacon. It has no generic function for finding other devices and connecting to them, so it cannot act as the central in these experiments."))
    }
    Panel(tr("Limiti di Android", "Android limits")) {
        Body(tr("L'intervallo richiesto è un'indicazione: il sistema può arrotondarlo e aggiunge sempre un ritardo casuale fino a 10 ms.", "The requested interval is a hint: the system may round it and always adds a random delay of up to 10 ms."))
        Body(tr("Il telefono cambia da solo il proprio indirizzo ogni tanto, per riservatezza: lo stesso dispositivo può ricomparire con un altro indirizzo.", "The phone changes its own address from time to time, for privacy: the same device may reappear with another address."))
        Body(tr("Android limita chi avvia la scansione più di 5 volte in 30 secondi: in quel caso i risultati smettono di arrivare per un po'.", "Android throttles apps that start scanning more than 5 times in 30 seconds: results then stop arriving for a while."))
        Body(tr("La trasmissione dura finché l'app resta aperta.", "Transmission lasts as long as the app stays open."))
        Body(tr("L'RSSI è in dBm interi e non è calibrato: due telefoni nello stesso punto possono differire di 10 dB.", "RSSI is a whole number of dBm and is not calibrated: two phones in the same spot can differ by 10 dB."))
    }
    Note(tr("Usa scanner e connessioni solo con dispositivi tuoi o di laboratorio.", "Use scanning and connections only with your own or lab devices."))
}
