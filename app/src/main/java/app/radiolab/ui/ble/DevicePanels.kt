package app.radiolab.ui.ble

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.radiolab.core.ble.AdTypes
import app.radiolab.core.ble.AddressKind
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.FlipperFirmware
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.ble.NameSource
import app.radiolab.core.ble.Reception
import app.radiolab.core.ble.ResolvedName
import app.radiolab.ui.KnownDevice
import app.radiolab.ui.LocalServices
import app.radiolab.ui.ReceivedPacket
import app.radiolab.ui.SeenDevice
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.fixed
import app.radiolab.ui.theme.Lab
import kotlin.math.roundToInt

internal fun ago(millis: Long): String = when {
    millis < 2000 -> "adesso"
    millis < 60_000 -> "${millis / 1000} s fa"
    millis < 3_600_000 -> "${millis / 60_000} min fa"
    else -> "${millis / 3_600_000} h fa"
}

/** RSSI of the last minute before the latest packet, on the same scale for every device. */
@Composable
internal fun Sparkline(history: List<ReceivedPacket>) = Canvas(Modifier.size(72.dp, 22.dp)) {
    val end = history.last().timeMillis
    fun x(t: Long) = size.width * (1 - (end - t) / 60_000f)
    fun y(rssi: Int) = size.height * (1 - ((rssi + 100) / 70f).coerceIn(0f, 1f))
    drawLine(Lab.Line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    val path = Path()
    var last: ReceivedPacket? = null
    for (p in history) {
        val r = p.rssi ?: continue
        if (end - p.timeMillis > 60_000) continue
        // A silence longer than ten seconds breaks the line instead of being drawn as a signal.
        if (last == null || p.timeMillis - last.timeMillis > 10_000) path.moveTo(x(p.timeMillis), y(r)) else path.lineTo(x(p.timeMillis), y(r))
        last = p
    }
    drawPath(path, Lab.Cyan, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
    last?.let { drawCircle(Lab.AmberText, 2.dp.toPx(), Offset(x(it.timeMillis).coerceAtMost(size.width - 2.dp.toPx()), y(it.rssi!!))) }
}

@Composable
internal fun IdentityPanel(d: SeenDevice, title: ResolvedName, now: Long) = Panel(title.text) {
    Reading("Origine del nome", title.source.label)
    d.completeName?.let { Reading("Nome completo annunciato", it) }
    d.shortName?.let { Reading("Nome abbreviato annunciato", it) }
    d.cachedName?.let { Reading("Nome nella memoria di Android", it) }
    Reading("Indirizzo", d.address)
    val kind = AddressKind.of(d.address, d.link.randomAddress)
    Reading("Tipo di indirizzo", kind.label)
    Small(kind.explanation)
    Reading("RSSI", d.rssi?.let { "$it dBm" } ?: "non disponibile")
    Reading("Primo pacchetto", clock(d.firstSeenMillis))
    Reading("Ultimo pacchetto", clock(d.lastSeenMillis))
    Reading("Tempo dall'ultimo", ago(now - d.lastSeenMillis))
}

private const val MY_FLIPPER = "Il mio Flipper"

/** For a device not registered yet. */
@Composable
internal fun RegisterPanel(d: SeenDevice, title: ResolvedName, devices: List<SeenDevice>, known: List<KnownDevice>) {
    val registry = LocalServices.current.registry
    val alias = title.text.takeIf { title.source != NameSource.UNKNOWN && !d.fromFlipper }
    Panel("È un tuo dispositivo?") {
        if (d.beacon == null && FlipperFirmware.advertisedBy(d.packet)) Small("Annuncia il servizio che il firmware del Flipper usa nel Bluetooth normale (da 0x3080 a 0x3083). È un indizio, non una prova.")
        WrapRow {
            PrimaryButton("È il mio Flipper") { registry.register(alias ?: MY_FLIPPER, true, d.address) }
            SecondaryButton("È un altro mio dispositivo") { registry.register(alias ?: "Il mio dispositivo", false, d.address) }
        }
        if (known.isNotEmpty()) {
            Small("Oppure è un altro indirizzo di un dispositivo già registrato:")
            WrapRow { for (k in known) SecondaryButton(k.alias) { registry.link(k.id, d.address) } }
            val names = listOfNotNull(d.completeName, d.shortName, d.cachedName)
            known.firstOrNull { k -> k.alias in names || devices.any { it.address in k.addresses && it.name != null && it.name in names } }
                ?.let { Note("Ha lo stesso nome di ${it.alias}. Il nome da solo non dimostra che sia lui: collegalo solo se lo riconosci, per esempio perché sparisce quando lo spegni.") }
        }
        val kind = AddressKind.of(d.address, d.link.randomAddress)
        if (kind == AddressKind.RESOLVABLE || kind == AddressKind.NON_RESOLVABLE) Note("Questo indirizzo cambia ogni pochi minuti: la registrazione smetterà presto di riconoscere il dispositivo.", NoteKind.WARNING)
        Small("La registrazione resta solo su questo telefono.")
    }
}

/** Alias, kind and addresses of a registered device. */
@Composable
internal fun KnownDevicePanel(k: KnownDevice, devices: List<SeenDevice>, now: Long) {
    val registry = LocalServices.current.registry
    var alias by remember(k.id, k.alias) { mutableStateOf(k.alias) }
    var confirm by remember(k.id) { mutableStateOf(false) }
    Panel(k.alias) {
        LabField("Alias", alias, mono = false) { alias = it.take(40) }
        if (alias.isNotBlank() && alias.trim() != k.alias) PrimaryButton("Salva l'alias") { registry.update(k.id, alias.trim(), k.flipper) }
        LabSwitch("È un Flipper Zero", k.flipper) { registry.update(k.id, k.alias, it) }
        Small("Indirizzi conosciuti: ${k.addresses.size}")
        for (a in k.addresses) {
            val seen = devices.firstOrNull { it.address == a }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Mono(a)
                    Small(if (seen == null) "Non ricevuto da quando è aperta l'app" else listOfNotNull(seen.name, seen.beacon?.format?.label, ago(now - seen.lastSeenMillis)).joinToString(", "))
                }
                SecondaryButton("Scollega") { registry.unlink(a) }
            }
        }
        if (k.addresses.isEmpty()) Small("Apri il dispositivo nello Scanner per collegarne uno.")
        if (confirm) {
            Body("Vengono eliminati anche i suoi esperimenti di confronto.")
            WrapRow {
                SecondaryButton("Sì, dimentica") { registry.forget(k.id) }
                SecondaryButton("Annulla") { confirm = false }
            }
        } else SecondaryButton("Dimentica il dispositivo") { confirm = true }
    }
}

@Composable
internal fun ReceptionPanel(d: SeenDevice, now: Long) = Panel("Ricezione e segnale") {
    val r = remember(d.history) { Reception.of(LongArray(d.history.size) { d.history[it].timeMillis }, d.history.map { it.rssi }) }
    if (d.history.size > 1) RssiPlot(d.history)
    r.rssi?.let { s ->
        Reading("RSSI minimo e massimo", "${s.min.roundToInt()} e ${s.max.roundToInt()} dBm")
        Reading("Media", "${fixed(s.mean, 1)} dBm")
        Reading("Mediana", "${fixed(s.median, 1)} dBm")
        if (s.n > 1) Reading("Deviazione standard", "${fixed(s.sd, 1)} dB")
    }
    if (r.missingRssi > 0) Small(if (r.missingRssi == 1) "Un pacchetto è arrivato senza RSSI ed è escluso dai conti." else "${r.missingRssi} pacchetti sono arrivati senza RSSI e sono esclusi dai conti.")
    Reading("Pacchetti ricevuti", "${d.packetCount}")
    r.rate?.let { Reading("Pacchetti al secondo, in media", fixed(it, 2)) }
    Reading("Pacchetti al secondo, ultimi 10 s", fixed(remember(d.history, now) { Reception.recentRate(LongArray(d.history.size) { d.history[it].timeMillis }, now) }, 1))
    val interval = r.intervalMillis
    if (interval != null) {
        Reading("Intervallo stimato", "${interval.roundToInt()} ms")
        r.receivedShare?.let { Reading("Annunci ricevuti", "circa ${(it * 100).roundToInt()} su 100") }
        Small("Stimato dai tempi di arrivo. Comprende il ritardo casuale da 0 a 10 ms che lo standard aggiunge a ogni annuncio, in media 5 ms.")
    } else Small("Intervallo di annuncio: servono almeno 9 pacchetti con un ritmo regolare.")
    Small("Statistiche sugli ultimi ${d.history.size} pacchetti.")
}

@Composable
internal fun MetadataPanel(d: SeenDevice) = Panel("Metadati dell'annuncio") {
    val p = d.packet
    Reading("Accetta connessioni", if (d.connectable) "sì" else "no")
    Reading("Annuncio", when (d.link.legacy) { true -> "classico (legacy)"; false -> "esteso (Bluetooth 5)"; null -> "non indicato" })
    Reading("PHY", listOfNotNull(d.link.primaryPhy, d.link.secondaryPhy?.let { "dati su $it" }).joinToString(", ").ifEmpty { "non indicato" })
    if (d.link.legacy == true) Small("Gli annunci classici usano sempre LE 1M.")
    d.link.setId?.let { Reading("Numero dell'insieme (SID)", "$it") }
    d.link.periodicIntervalMillis?.let { Reading("Annunci periodici ogni", "${fixed(it, 1)} ms") }
    if (d.link.truncated) Note("Android ha ricevuto solo una parte di questo pacchetto esteso.")
    val tx = p.txPower ?: d.link.headerTxPower
    Reading("Potenza dichiarata", tx?.let { "$it dBm" } ?: "non annunciata")
    if (tx != null) d.rssi?.let { Reading("Attenuazione apparente", "${tx - it} dB") }
    val flags = p.flags
    Reading("Flags", flags?.let { "0x%02X".format(it) } ?: "assenti")
    if (flags != null) Small(AdTypes.flagNames(flags).joinToString().ifEmpty { "Nessun bit acceso" })

    Small("Servizi")
    if (p.services.isEmpty()) Body("Nessuno")
    for (s in p.services) Body("${KnownUuids.compact(s.uuid)}  ${serviceName(s.uuid) ?: "non standard"}, ${s.role.label}")

    Small("Dati del produttore")
    if (p.manufacturers.isEmpty()) Body("Assenti")
    for (m in p.manufacturers) {
        Body("0x%04X  %s".format(m.companyId, m.company ?: "codice non assegnato"))
        Mono(Bytes.hex(m.data).ifEmpty { "senza dati" }, color = Lab.TextDim)
    }
    Note("Produttore, nome e servizi sono dichiarati da chi trasmette e chiunque può copiarli. Non dimostrano quale dispositivo sia: per quello serve un collegamento autenticato.")
}
