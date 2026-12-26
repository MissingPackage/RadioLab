package app.radiolab.ui.ble

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.radiolab.core.ble.BeaconDecoder
import app.radiolab.core.ble.BeaconEncoder
import app.radiolab.core.ble.BeaconFormat
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.Origin
import app.radiolab.core.gatt.CharacteristicSpec
import app.radiolab.core.gatt.DeviceSpec
import app.radiolab.core.gatt.SeriesGenerator
import app.radiolab.core.gatt.SeriesKind
import app.radiolab.core.gatt.Uuids
import app.radiolab.core.gatt.ValueCodec
import app.radiolab.core.gatt.VirtualDevices
import app.radiolab.core.tr
import app.radiolab.ui.AdvertisePower
import app.radiolab.ui.LocalServices
import app.radiolab.ui.PeripheralState
import app.radiolab.ui.RadioReadiness
import app.radiolab.ui.Services
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.Expandable
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.OriginTag
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.SeedRow
import app.radiolab.ui.components.Small
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.core.plot.fixed
import app.radiolab.ui.theme.Lab
import kotlinx.coroutines.delay

private fun settings(s: BleState, c: CharacteristicSpec): SeriesSettings = s.series[c.key] ?: SeriesSettings(
    SeriesKind.RANDOM_WALK, c.initial, when (c.key) { "pressure" -> 500.0; "battery" -> 10.0; "value" -> 20.0; else -> 5.0 }, 30,
)

/**
 * Produces the time series while the peripheral is active. Keep it at the root of the app,
 * so notifications go on while another screen is visible.
 */
@Composable
fun PeripheralDriver(s: BleState, services: Services) {
    val state by services.peripheral.state.collectAsState()
    val spec = s.activeSpec
    val active = state.running && s.simulate && !s.beaconMode
    LaunchedEffect(active, spec, s.stepMillis, s.seriesSeed, s.series.toMap()) {
        if (!active) return@LaunchedEffect
        val generators = spec.simulatedCharacteristics.mapIndexed { i, c ->
            val g = settings(s, c)
            c to SeriesGenerator(g.kind, g.center, g.amplitude, g.period, c.min, c.max, s.seriesSeed * 31 + i)
        }
        while (true) {
            for ((c, g) in generators) {
                val v = g.next()
                services.peripheral.setValue(c.key, c.codec.encode(v))
                s.produced[c.key] = (s.produced[c.key].orEmpty() + v).takeLast(120)
            }
            delay(s.stepMillis.toLong())
        }
    }
    // A beacon updates its counter every two seconds, like the Flipper app does.
    val beacon = state.running && s.beaconMode
    LaunchedEffect(beacon, s.beaconFormat, s.options) {
        if (!beacon) return@LaunchedEffect
        while (true) {
            delay(2000)
            val v = s.beaconValues
            s.beaconValues = v.copy(counter = v.counter + 1, uptimeSeconds = v.uptimeSeconds + 2)
            services.peripheral.startBeacon(s.beaconFormat, s.beaconValues, s.options)
        }
    }
}

@Composable
internal fun PeripheralTool(s: BleState) {
    val service = LocalServices.current.peripheral
    val state by service.state.collectAsState()
    val log by service.log.collectAsState()
    LabPane(
        plots = {
            StatusPanel(state)
            if (state.running && !s.beaconMode) ValuesPanel(s, state)
            if (s.beaconMode) BeaconPreview(s)
        },
        controls = {
            ReadinessNote(state.readiness, tr("trasmettere come periferica BLE", "transmit as a BLE peripheral"), service::resolve)
            Panel(tr("Cosa simulare", "What to simulate")) {
                ChipChoice(listOf(false, true), s.beaconMode, { if (it) tr("Beacon (solo annunci)", "Beacon (advertising only)") else tr("Periferica GATT", "GATT peripheral") }) { if (!state.running) s.beaconMode = it }
                if (s.beaconMode) {
                    ChipChoice(BeaconEncoder.SUPPORTED, s.beaconFormat, { it.label }) { s.beaconFormat = it }
                    Small(tr("Un beacon trasmette e basta: nessuno può collegarsi. Il telefono scrive i campi come prescrive la specifica pubblica.", "A beacon only transmits: nobody can connect to it. The phone writes the fields as the public specification prescribes."))
                } else {
                    ChipChoice(VirtualDevices.ALL, s.device, { it.title }) { if (!state.running) s.device = it }
                    Small(s.activeSpec.description)
                }
                if (state.running) Small(tr("Ferma la trasmissione per cambiare dispositivo.", "Stop the transmission to change device."))
            }
            val problems = if (s.beaconMode) emptyList() else s.activeSpec.validate()
            for (p in problems) Note(p, NoteKind.ERROR)
            if (state.readiness == RadioReadiness.READY || state.running) {
                if (state.running) SecondaryButton(tr("Ferma la trasmissione", "Stop transmitting"), Modifier.fillMaxWidth(), onClick = service::stop)
                else PrimaryButton(tr("Avvia la trasmissione", "Start transmitting"), Modifier.fillMaxWidth(), enabled = problems.isEmpty()) {
                    s.produced.clear()
                    if (s.beaconMode) service.startBeacon(s.beaconFormat, s.beaconValues, s.options) else service.start(s.activeSpec, s.options)
                }
            }
            state.error?.let { Note(it, NoteKind.ERROR) }
            if (s.beaconMode) BeaconValuesPanel(s) else {
                SeriesPanel(s)
                if (s.device.key == VirtualDevices.CUSTOM.key) CustomEditor(s, !state.running)
                Structure(s.activeSpec)
            }
            Panel(tr("Trasmissione", "Transmission")) {
                val options = listOf(100, 250, 500, 1000, 2000)
                Small(tr("Intervallo fra gli annunci", "Interval between advertisements"))
                ChipChoice(options, s.options.intervalMillis, { if (it >= 1000) "${it / 1000} s" else "$it ms" }) { if (!state.running) s.options = s.options.copy(intervalMillis = it) }
                Small(tr("Potenza", "Power"))
                ChipChoice(AdvertisePower.values().toList(), s.options.power, { it.label }) { if (!state.running) s.options = s.options.copy(power = it) }
                if (!s.beaconMode) LabSwitch(tr("Annuncia il nome del telefono", "Advertise the phone name"), s.options.includeName, !state.running, tr("Il nome può contenere il tuo: di norma resta nascosto", "The name may contain yours: it stays hidden by default")) { s.options = s.options.copy(includeName = it) }
            }
            Note(tr("Per provarlo serve un secondo dispositivo che faccia da central, per esempio un altro telefono con RadioLab o nRF Connect. Il telefono non vede i propri annunci e il Flipper Zero non offre una funzione generica di central BLE.", "To try it you need a second device acting as the central, for example another phone with RadioLab or nRF Connect. The phone does not see its own advertisements and the Flipper Zero has no generic BLE central function."))
            LogPanel(tr("Registro degli eventi", "Event log"), log)
        },
    )
}

/** Stopped → advertising → connected, with a lit notch for the current state. */
@Composable
private fun StatusPanel(state: PeripheralState) = Panel(state.title ?: tr("Periferica ferma", "Peripheral stopped")) {
    val current = when { !state.running -> 0; state.centrals.isEmpty() -> 1; else -> 2 }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(tr("Ferma", "Stopped"), tr("In annuncio", "Advertising"), if (state.centrals.size > 1) "${state.centrals.size} central" else tr("Collegata", "Connected")).forEachIndexed { i, name ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i == current) (if (i == 0) Lab.TextDim else Lab.Amber) else Lab.PanelHigh))
                Text(name, style = MaterialTheme.typography.labelMedium, color = if (i == current) Lab.Text else Lab.TextDim)
            }
        }
    }
    for (c in state.centrals) Mono("Central $c", color = Lab.CyanText)
}

@Composable
private fun ValuesPanel(s: BleState, state: PeripheralState) {
    val service = LocalServices.current.peripheral
    val spec = s.activeSpec
    Panel(tr("Valori", "Values"), trailing = { OriginTag(Origin.SIMULATED) }) {
        Lamp(spec, state)
        for (c in spec.characteristics) {
            val v = state.values[c.key] ?: continue
            val n = state.subscribers[c.key] ?: 0
            Reading(c.name, c.codec.describe(v, c.unit), color = Lab.AmberText)
            Mono("${Bytes.hex(v)}   " + when (n) { 0 -> tr("nessun iscritto", "no subscribers"); 1 -> tr("1 iscritto alle notifiche", "1 subscribed to notifications"); else -> tr("$n iscritti alle notifiche", "$n subscribed to notifications") }, color = Lab.TextDim)
            if (!(s.simulate && c.simulated)) Editor(c, v) { service.setValue(c.key, it) }
            val list = s.produced[c.key]
            if (s.simulate && c.simulated && list != null && list.size > 1) {
                val series = remember(list) { listOf(Series.sampled(c.name, list.toDoubleArray(), s.stepMillis / 1000.0, Lab.Cyan)) }
                Plot(series, Axis(tr("Tempo", "Time"), "s"), Axis(c.name, c.unit), height = 120.dp, cursors = false)
            }
        }
    }
}

/** Visual rendering of lamp, LED and switch: it changes when a central writes. */
@Composable
private fun Lamp(spec: DeviceSpec, state: PeripheralState) {
    val on = (state.values["power"] ?: return).firstOrNull()?.toInt() != 0
    val rgb = state.values["color"]
    val brightness = state.values["brightness"]?.firstOrNull()?.toInt()?.div(100f) ?: 1f
    val full = if (rgb?.size == 3) Color(Bytes.u8(rgb, 0), Bytes.u8(rgb, 1), Bytes.u8(rgb, 2)) else Color(0xFFFFD890)
    val color = if (on) lerp(Lab.PanelHigh, full, 0.25f + 0.75f * brightness) else Lab.PanelHigh
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(color).border(2.dp, Lab.Line, CircleShape))
        Body(if (on) tr("Accesa", "On") else tr("Spenta", "Off")).also { if (spec.key == "switch") Unit }
    }
}

@Composable
private fun Editor(c: CharacteristicSpec, v: ByteArray, onChange: (ByteArray) -> Unit) {
    when (c.codec) {
        ValueCodec.BOOL -> LabSwitch(if (v.firstOrNull()?.toInt() != 0) tr("Acceso", "On") else tr("Spento", "Off"), v.firstOrNull()?.toInt() != 0) { onChange(c.codec.encode(if (it) 1.0 else 0.0)) }
        ValueCodec.TEXT -> LabField(tr("Testo", "Text"), String(v, Charsets.UTF_8)) { onChange(it.toByteArray(Charsets.UTF_8).let { b -> if (b.size > 180) return@LabField else b }) }
        ValueCodec.RGB -> listOf(tr("Rosso", "Red"), tr("Verde", "Green"), tr("Blu", "Blue")).forEachIndexed { i, name ->
            LabSlider(name, Bytes.u8(v, i).toDouble(), 0.0..255.0, "${Bytes.u8(v, i)}") { x -> onChange(v.copyOf().also { it[i] = x.toInt().toByte() }) }
        }
        else -> c.codec.decode(v)?.let { x -> LabSlider(c.name, x, c.min..c.max, c.codec.describe(v, c.unit)) { onChange(c.codec.encode(it)) } }
    }
}

@Composable
private fun SeriesPanel(s: BleState) {
    val list = s.activeSpec.simulatedCharacteristics
    if (list.isEmpty()) return
    Panel(tr("Serie temporale simulata", "Simulated time series")) {
        LabSwitch(tr("Genera i valori automaticamente", "Generate values automatically"), s.simulate, detail = tr("Ogni nuovo valore parte come notifica verso chi è iscritto", "Every new value is sent as a notification to whoever is subscribed")) { s.simulate = it }
        if (s.simulate) {
            Small(tr("Un valore ogni", "One value every"))
            ChipChoice(listOf(200, 500, 1000, 5000), s.stepMillis, { if (it >= 1000) "${it / 1000} s" else "$it ms" }) { s.stepMillis = it }
            for (c in list) {
                val g = settings(s, c)
                Body(c.name)
                ChipChoice(SeriesKind.values().toList(), g.kind, { it.label }) { s.series[c.key] = g.copy(kind = it) }
                LabSlider(tr("Centro", "Centre"), g.center, c.min..c.max, "${fixed(g.center, 1)} ${c.unit}") { s.series[c.key] = g.copy(center = it) }
                if (g.kind != SeriesKind.CONSTANT) LabSlider(tr("Ampiezza", "Amplitude"), g.amplitude, 0.0..(c.max - c.min) / 4, "${fixed(g.amplitude, 1)} ${c.unit}") { s.series[c.key] = g.copy(amplitude = it) }
            }
            SeedRow(s.seriesSeed) { s.seriesSeed = it }
        }
    }
}

@Composable
private fun CustomEditor(s: BleState, enabled: Boolean) = Expandable(tr("Configura UUID e proprietà", "Configure UUIDs and properties"), initiallyOpen = true) {
    if (!enabled) { Small(tr("Ferma la trasmissione per modificare.", "Stop the transmission to edit.")); return@Expandable }
    val service = s.custom.services.first()
    fun update(f: (app.radiolab.core.gatt.ServiceSpec) -> app.radiolab.core.gatt.ServiceSpec) { s.custom = s.custom.copy(services = listOf(f(service))) }
    LabField(tr("UUID del servizio", "Service UUID"), service.uuid, error = if (Uuids.isValid(service.uuid)) null else tr("Formato: 180F oppure 128 bit con i trattini", "Format: 180F or 128 bits with dashes")) { t -> update { it.copy(uuid = t) } }
    service.characteristics.forEachIndexed { i, c ->
        fun change(n: CharacteristicSpec) = update { it.copy(characteristics = it.characteristics.toMutableList().also { l -> l[i] = n }) }
        Body(c.name + ", " + c.codec.label)
        LabField(tr("UUID della caratteristica", "Characteristic UUID"), c.uuid, error = if (Uuids.isValid(c.uuid)) null else tr("UUID non valido", "Invalid UUID")) { change(c.copy(uuid = it)) }
        LabSwitch(tr("Lettura", "Read"), c.read) { change(c.copy(read = it)) }
        LabSwitch(tr("Scrittura", "Write"), c.write) { change(c.copy(write = it)) }
        LabSwitch(tr("Notifica", "Notification"), c.notify) { change(c.copy(notify = it)) }
    }
    SecondaryButton(tr("Ripristina", "Reset")) { s.custom = VirtualDevices.CUSTOM }
}

@Composable
private fun Structure(spec: DeviceSpec) = Expandable(tr("Struttura GATT", "GATT structure")) {
    for (service in spec.services) {
        Body(service.name)
        Mono(Uuids.normalize(service.uuid), color = Lab.TextDim)
        for (c in service.characteristics) Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Body("${c.name}: ${c.codec.label}")
            Mono(Uuids.normalize(c.uuid), color = Lab.TextDim)
            Small(listOfNotNull(if (c.read) tr("lettura", "read") else null, if (c.write) tr("scrittura", "write") else null, if (c.notify) tr("notifica", "notify") else null).joinToString().replaceFirstChar { it.uppercase() } + ". " + c.explanation)
        }
    }
}

@Composable
private fun BeaconPreview(s: BleState) = Panel(tr("Pacchetto trasmesso", "Transmitted packet"), trailing = { OriginTag(Origin.SIMULATED) }) {
    val raw = remember(s.beaconFormat, s.beaconValues) { BeaconEncoder.encode(s.beaconFormat, s.beaconValues).toAdvertisement(flags = false) }
    PacketInspector(raw, s.base, { s.base = it })
    BeaconDecoder.decode(raw)?.let { b -> for (m in b.measurements) Reading(m.name, m.formatted) }
}

@Composable
private fun BeaconValuesPanel(s: BleState) = Panel(tr("Valori annunciati", "Advertised values")) {
    val v = s.beaconValues
    if (s.beaconFormat != BeaconFormat.IBEACON) {
        LabSlider(tr("Temperatura", "Temperature"), v.temperature, -20.0..50.0, "${fixed(v.temperature, 1)} °C") { s.beaconValues = v.copy(temperature = it) }
        if (s.beaconFormat != BeaconFormat.EDDYSTONE_TLM) LabSlider(tr("Umidità", "Humidity"), v.humidity, 0.0..100.0, "${fixed(v.humidity, 1)} %") { s.beaconValues = v.copy(humidity = it) }
        if (s.beaconFormat != BeaconFormat.EDDYSTONE_TLM) LabSlider(tr("Batteria", "Battery"), v.batteryPercent.toDouble(), 0.0..100.0, "${v.batteryPercent} %") { s.beaconValues = v.copy(batteryPercent = it.toInt()) }
        if (s.beaconFormat != BeaconFormat.BTHOME_V1) LabSlider(tr("Tensione", "Voltage"), v.batteryMillivolt.toDouble(), 1800.0..4200.0, "${v.batteryMillivolt} mV") { s.beaconValues = v.copy(batteryMillivolt = it.toInt()) }
    } else Small(tr("UUID di prova generato per RadioLab. Major vale 1 e minor è un contatore, così vedi il pacchetto cambiare.", "Test UUID generated for RadioLab. Major is 1 and minor is a counter, so you can see the packet change."))
    Small(tr("Le modifiche entrano nel pacchetto entro due secondi.", "Changes reach the packet within two seconds."))
}
