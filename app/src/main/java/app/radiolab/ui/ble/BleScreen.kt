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
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.ToolTabs

@Composable
fun BleScreen(state: BleState) {
    Column(Modifier.fillMaxSize()) {
        ToolTabs(BleTool.values().toList(), state.tool, { it.label }) { state.tool = it }
        when (state.tool) {
            BleTool.SCANNER -> ScannerTool(state)
            BleTool.PACKETS -> PacketsTool(state)
            BleTool.EXPERIMENTS -> ExperimentTool(state)
            BleTool.PERIPHERAL -> PeripheralTool(state)
            BleTool.GUIDE -> Guide()
        }
    }
}

@Composable
private fun Guide() = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Panel("I due modi del Flipper") {
        Body("Con l'app BLE Beacon il Flipper trasmette un beacon con nome FZ e un indirizzo scelto dall'app. Con il Bluetooth normale, acceso dalle impostazioni, annuncia invece il proprio nome e un altro indirizzo.")
        Body("Per lo Scanner sono quindi due dispositivi diversi. Registra il primo con È il mio Flipper, poi apri il secondo e collegalo allo stesso dispositivo: da quel momento compaiono entrambi in I miei Flipper e si possono confrontare in Esperimenti.")
        Body("Quando il Flipper è collegato all'app del telefono non si annuncia più: per vederlo nello Scanner chiudi quel collegamento.")
        Body("Il nome non basta a riconoscerlo da solo, perché chiunque può annunciare lo stesso nome: per questo il collegamento lo fai tu.")
    }
    Panel("Bastano il telefono e il Flipper") {
        Body("Ricevere i beacon del Flipper con l'app BLE Beacon, leggerne la telemetria, confrontare i pacchetti, misurare l'RSSI a distanze diverse.")
        Body("Registrare un segnale con Sub-GHz, Read RAW sul Flipper e studiarlo nel laboratorio Sub-GHz.")
    }
    Panel("Basta il telefono") {
        Body("Tutto il laboratorio Segnali, gli esperimenti statistici, i protocolli sintetici Sub-GHz, l'esame di pacchetti incollati e il corso.")
    }
    Panel("Serve un secondo telefono o un computer") {
        Body("La periferica virtuale ha bisogno di qualcuno che la ascolti e si colleghi: un central BLE. Va bene un secondo telefono con RadioLab, che la mostra nello Scanner e ne esplora i servizi, oppure con nRF Connect.")
        Body("Con due telefoni: sul primo avvia Periferica virtuale, sul secondo apri Scanner, scegli il dispositivo e poi Esplora i servizi GATT.")
    }
    Panel("Cosa non può fare il Flipper") {
        Body("Il firmware del Flipper Zero usa il BLE come periferica: verso l'app per telefono, come tastiera o come beacon. Non offre una funzione generica per cercare altri dispositivi e collegarsi, quindi non può fare da central per questi esperimenti.")
    }
    Panel("Limiti di Android") {
        Body("L'intervallo richiesto è un'indicazione: il sistema può arrotondarlo e aggiunge sempre un ritardo casuale fino a 10 ms.")
        Body("Il telefono cambia da solo il proprio indirizzo ogni tanto, per riservatezza: lo stesso dispositivo può ricomparire con un altro indirizzo.")
        Body("Android limita chi avvia la scansione più di 5 volte in 30 secondi: in quel caso i risultati smettono di arrivare per un po'.")
        Body("La trasmissione dura finché l'app resta aperta.")
        Body("L'RSSI è in dBm interi e non è calibrato: due telefoni nello stesso punto possono differire di 10 dB.")
    }
    Note("Usa scanner e connessioni solo con dispositivi tuoi o di laboratorio.")
}
