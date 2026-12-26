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
import app.radiolab.core.tr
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
import app.radiolab.core.plot.fixed
import app.radiolab.ui.theme.Lab
import kotlin.math.roundToInt

internal fun ago(millis: Long): String = when {
    millis < 2000 -> tr("adesso", "now")
    millis < 60_000 -> tr("${millis / 1000} s fa", "${millis / 1000} s ago")
    millis < 3_600_000 -> tr("${millis / 60_000} min fa", "${millis / 60_000} min ago")
    else -> tr("${millis / 3_600_000} h fa", "${millis / 3_600_000} h ago")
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
    Reading(tr("Origine del nome", "Source of the name"), title.source.label)
    d.completeName?.let { Reading(tr("Nome completo annunciato", "Complete name advertised"), it) }
    d.shortName?.let { Reading(tr("Nome abbreviato annunciato", "Shortened name advertised"), it) }
    d.cachedName?.let { Reading(tr("Nome nella memoria di Android", "Name in Android's memory"), it) }
    Reading(tr("Indirizzo", "Address"), d.address)
    val kind = AddressKind.of(d.address, d.link.randomAddress)
    Reading(tr("Tipo di indirizzo", "Address type"), kind.label)
    Small(kind.explanation)
    Reading("RSSI", d.rssi?.let { "$it dBm" } ?: tr("non disponibile", "not available"))
    Reading(tr("Primo pacchetto", "First packet"), clock(d.firstSeenMillis))
    Reading(tr("Ultimo pacchetto", "Last packet"), clock(d.lastSeenMillis))
    Reading(tr("Tempo dall'ultimo", "Time since the last"), ago(now - d.lastSeenMillis))
}

private val MY_FLIPPER: String get() = tr("Il mio Flipper", "My Flipper")

/** For a device not registered yet. */
@Composable
internal fun RegisterPanel(d: SeenDevice, title: ResolvedName, devices: List<SeenDevice>, known: List<KnownDevice>) {
    val registry = LocalServices.current.registry
    val alias = title.text.takeIf { title.source != NameSource.UNKNOWN && !d.fromFlipper }
    Panel(tr("È un tuo dispositivo?", "Is this device yours?")) {
        if (d.beacon == null && FlipperFirmware.advertisedBy(d.packet)) Small(tr("Annuncia il servizio che il firmware del Flipper usa nel Bluetooth normale (da 0x3080 a 0x3083). È un indizio, non una prova.", "It advertises the service that the Flipper firmware uses in normal Bluetooth (from 0x3080 to 0x3083). It is a hint, not a proof."))
        WrapRow {
            PrimaryButton(tr("È il mio Flipper", "It is my Flipper")) { registry.register(alias ?: MY_FLIPPER, true, d.address) }
            SecondaryButton(tr("È un altro mio dispositivo", "It is another device of mine")) { registry.register(alias ?: tr("Il mio dispositivo", "My device"), false, d.address) }
        }
        if (known.isNotEmpty()) {
            Small(tr("Oppure è un altro indirizzo di un dispositivo già registrato:", "Or it is another address of a device you already registered:"))
            WrapRow { for (k in known) SecondaryButton(k.alias) { registry.link(k.id, d.address) } }
            val names = listOfNotNull(d.completeName, d.shortName, d.cachedName)
            known.firstOrNull { k -> k.alias in names || devices.any { it.address in k.addresses && it.name != null && it.name in names } }
                ?.let { Note(tr("Ha lo stesso nome di ${it.alias}. Il nome da solo non dimostra che sia lui: collegalo solo se lo riconosci, per esempio perché sparisce quando lo spegni.", "It has the same name as ${it.alias}. The name alone does not prove it is the same device: link it only if you recognise it, for example because it disappears when you switch it off.")) }
        }
        val kind = AddressKind.of(d.address, d.link.randomAddress)
        if (kind == AddressKind.RESOLVABLE || kind == AddressKind.NON_RESOLVABLE) Note(tr("Questo indirizzo cambia ogni pochi minuti: la registrazione smetterà presto di riconoscere il dispositivo.", "This address changes every few minutes: the registration will soon stop recognising the device."), NoteKind.WARNING)
        Small(tr("La registrazione resta solo su questo telefono.", "The registration stays on this phone only."))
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
        if (alias.isNotBlank() && alias.trim() != k.alias) PrimaryButton(tr("Salva l'alias", "Save the alias")) { registry.update(k.id, alias.trim(), k.flipper) }
        LabSwitch(tr("È un Flipper Zero", "It is a Flipper Zero"), k.flipper) { registry.update(k.id, k.alias, it) }
        Small(tr("Indirizzi conosciuti: ${k.addresses.size}", "Known addresses: ${k.addresses.size}"))
        for (a in k.addresses) {
            val seen = devices.firstOrNull { it.address == a }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Mono(a)
                    Small(if (seen == null) tr("Non ricevuto da quando è aperta l'app", "Not received since the app was opened") else listOfNotNull(seen.name, seen.beacon?.format?.label, ago(now - seen.lastSeenMillis)).joinToString(", "))
                }
                SecondaryButton(tr("Scollega", "Unlink")) { registry.unlink(a) }
            }
        }
        if (k.addresses.isEmpty()) Small(tr("Apri il dispositivo nello Scanner per collegarne uno.", "Open the device in the Scanner to link one."))
        if (confirm) {
            Body(tr("Vengono eliminati anche i suoi esperimenti di confronto.", "Its comparison experiments are deleted too."))
            WrapRow {
                SecondaryButton(tr("Sì, dimentica", "Yes, forget it")) { registry.forget(k.id) }
                SecondaryButton(tr("Annulla", "Cancel")) { confirm = false }
            }
        } else SecondaryButton(tr("Dimentica il dispositivo", "Forget the device")) { confirm = true }
    }
}

@Composable
internal fun ReceptionPanel(d: SeenDevice, now: Long) = Panel(tr("Ricezione e segnale", "Reception and signal")) {
    val r = remember(d.history) { Reception.of(LongArray(d.history.size) { d.history[it].timeMillis }, d.history.map { it.rssi }) }
    if (d.history.size > 1) RssiPlot(d.history)
    r.rssi?.let { s ->
        Reading(tr("RSSI minimo e massimo", "Lowest and highest RSSI"), tr("${s.min.roundToInt()} e ${s.max.roundToInt()} dBm", "${s.min.roundToInt()} and ${s.max.roundToInt()} dBm"))
        Reading(tr("Media", "Medium"), "${fixed(s.mean, 1)} dBm")
        Reading(tr("Mediana", "Median"), "${fixed(s.median, 1)} dBm")
        if (s.n > 1) Reading(tr("Deviazione standard", "Standard deviation"), "${fixed(s.sd, 1)} dB")
    }
    if (r.missingRssi > 0) Small(if (r.missingRssi == 1) tr("Un pacchetto è arrivato senza RSSI ed è escluso dai conti.", "One packet arrived without RSSI and is left out of the figures.") else tr("${r.missingRssi} pacchetti sono arrivati senza RSSI e sono esclusi dai conti.", "${r.missingRssi} packets arrived without RSSI and are left out of the figures."))
    Reading(tr("Pacchetti ricevuti", "Packets received"), "${d.packetCount}")
    r.rate?.let { Reading(tr("Pacchetti al secondo, in media", "Packets per second, average"), fixed(it, 2)) }
    Reading(tr("Pacchetti al secondo, ultimi 10 s", "Packets per second, last 10 s"), fixed(remember(d.history, now) { Reception.recentRate(LongArray(d.history.size) { d.history[it].timeMillis }, now) }, 1))
    val interval = r.intervalMillis
    if (interval != null) {
        Reading(tr("Intervallo stimato", "Estimated interval"), "${interval.roundToInt()} ms")
        r.receivedShare?.let { Reading(tr("Annunci ricevuti", "Advertisements received"), tr("circa ${(it * 100).roundToInt()} su 100", "about ${(it * 100).roundToInt()} in 100")) }
        Small(tr("Stimato dai tempi di arrivo. Comprende il ritardo casuale da 0 a 10 ms che lo standard aggiunge a ogni annuncio, in media 5 ms.", "Estimated from arrival times. It includes the random delay from 0 to 10 ms that the standard adds to every advertisement, 5 ms on average."))
    } else Small(tr("Intervallo di annuncio: servono almeno 9 pacchetti con un ritmo regolare.", "Advertising interval: at least 9 packets with a regular rhythm are needed."))
    Small(tr("Statistiche sugli ultimi ${d.history.size} pacchetti.", "Statistics over the last ${d.history.size} packets."))
}

@Composable
internal fun MetadataPanel(d: SeenDevice) = Panel(tr("Metadati dell'annuncio", "Advertisement metadata")) {
    val p = d.packet
    Reading(tr("Accetta connessioni", "Accepts connections"), if (d.connectable) tr("sì", "yes") else "no")
    Reading(tr("Annuncio", "Advertisement"), when (d.link.legacy) { true -> tr("classico (legacy)", "classic (legacy)"); false -> tr("esteso (Bluetooth 5)", "extended (Bluetooth 5)"); null -> tr("non indicato", "not stated") })
    Reading("PHY", listOfNotNull(d.link.primaryPhy, d.link.secondaryPhy?.let { tr("dati su $it", "data on $it") }).joinToString(", ").ifEmpty { tr("non indicato", "not stated") })
    if (d.link.legacy == true) Small(tr("Gli annunci classici usano sempre LE 1M.", "Classic advertisements always use LE 1M."))
    d.link.setId?.let { Reading(tr("Numero dell'insieme (SID)", "Set number (SID)"), "$it") }
    d.link.periodicIntervalMillis?.let { Reading(tr("Annunci periodici ogni", "Periodic advertising every"), "${fixed(it, 1)} ms") }
    if (d.link.truncated) Note(tr("Android ha ricevuto solo una parte di questo pacchetto esteso.", "Android received only part of this extended packet."))
    val tx = p.txPower ?: d.link.headerTxPower
    Reading(tr("Potenza dichiarata", "Declared power"), tx?.let { "$it dBm" } ?: tr("non annunciata", "not advertised"))
    if (tx != null) d.rssi?.let { Reading(tr("Attenuazione apparente", "Apparent attenuation"), "${tx - it} dB") }
    val flags = p.flags
    Reading("Flags", flags?.let { "0x%02X".format(it) } ?: tr("assenti", "absent"))
    if (flags != null) Small(AdTypes.flagNames(flags).joinToString().ifEmpty { tr("Nessun bit acceso", "No bit set") })

    Small(tr("Servizi", "Services"))
    if (p.services.isEmpty()) Body(tr("Nessuno", "None"))
    for (s in p.services) Body(tr("${KnownUuids.compact(s.uuid)}  ${serviceName(s.uuid) ?: "non standard"}, ${s.role.label}", "${KnownUuids.compact(s.uuid)}  ${serviceName(s.uuid) ?: "non-standard"}, ${s.role.label}"))

    Small(tr("Dati del produttore", "Manufacturer data"))
    if (p.manufacturers.isEmpty()) Body(tr("Assenti", "Absent"))
    for (m in p.manufacturers) {
        Body("0x%04X  %s".format(m.companyId, m.company ?: tr("codice non assegnato", "unassigned code")))
        Mono(Bytes.hex(m.data).ifEmpty { tr("senza dati", "no data") }, color = Lab.TextDim)
    }
    Note(tr("Produttore, nome e servizi sono dichiarati da chi trasmette e chiunque può copiarli. Non dimostrano quale dispositivo sia: per quello serve un collegamento autenticato.", "Manufacturer, name and services are declared by the sender and anyone can copy them. They do not prove which device it is: that takes an authenticated connection."))
}
