package app.radiolab.ui.stats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.ble.Origin
import app.radiolab.core.stats.Descriptive
import app.radiolab.core.stats.PathLoss
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.RadioReadiness
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.IntSlider
import app.radiolab.ui.components.LabChip
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.OriginTag
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.ProgressBar
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.SeedRow
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.core.plot.fixed
import app.radiolab.ui.theme.Lab
import java.util.Random
import kotlin.math.log10
import kotlin.math.pow

private val DISTANCES = doubleArrayOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0, 6.0, 8.0, 12.0, 16.0)

@Composable
private fun rememberSamples(s: StatsState): List<PathLoss.Sample> {
    val measured = s.measured.toList()
    return remember(s.measuredSource, measured, s.p0, s.exponent, s.shadowing, s.perDistance, s.distanceSeed) {
        if (s.measuredSource) measured else PathLoss.simulate(s.p0, s.exponent, s.shadowing, DISTANCES, s.perDistance, Random(s.distanceSeed))
    }
}

/** At least two different distances are needed, otherwise the slope is undefined. */
private fun fit(samples: List<PathLoss.Sample>): PathLoss.Fit? =
    if (samples.size >= 4 && samples.map { it.distance }.distinct().size >= 2) PathLoss.fit(samples) else null

@Composable
fun DistancePlots(s: StatsState, wide: Boolean = false) {
    val samples = rememberSamples(s)
    val series = remember(samples, s.logAxis) {
        fun x(d: Double) = if (s.logAxis) log10(d) else d
        val out = ArrayList<Series>()
        val f = fit(samples)
        if (f != null) {
            val lo = samples.minOf { it.distance } * 0.8
            val hi = samples.maxOf { it.distance } * 1.2
            val d = DoubleArray(120) { lo * (hi / lo).pow(it / 119.0) }
            val gx = DoubleArray(d.size) { x(d[it]) }
            val bands = d.map { f.regression.predictionInterval(log10(it)) }
            out += Series(tr("Previsione al 95 %", "95% prediction"), gx, bands.map { it.low }.toDoubleArray(), Lab.Amber, Draw.BAND, bands.map { it.high }.toDoubleArray())
            out += Series(tr("Retta stimata", "Estimated line"), gx, DoubleArray(d.size) { f.regression.predict(log10(d[it])) }, Lab.Amber)
        }
        if (samples.isNotEmpty()) out += Series(if (s.measuredSource) tr("RSSI misurato", "Measured RSSI") else tr("RSSI simulato", "Simulated RSSI"), samples.map { x(it.distance) }.toDoubleArray(), samples.map { it.rssi }.toDoubleArray(), Lab.Cyan, Draw.POINTS)
        out
    }
    if (series.isEmpty()) Note(tr("Nessuna misura ancora. Scegli un beacon, indica la distanza e raccogli i campioni.", "No measurements yet. Choose a beacon, set the distance and collect the samples."))
    else Plot(series, if (s.logAxis) Axis(tr("log₁₀(distanza / 1 m)", "log₁₀(distance / 1 m)")) else Axis(tr("Distanza", "Distance"), "m"), Axis("RSSI", "dBm"), height = if (wide) 380.dp else 250.dp)
}

@Composable
fun DistanceTool(s: StatsState) {
    LabPane(plots = { wide -> DistancePlots(s, wide) }, controls = { DistanceControls(s) })
}

@Composable
fun DistanceControls(s: StatsState) {
    val samples = rememberSamples(s)
    Panel(tr("Dati", "Data"), trailing = { OriginTag(if (s.measuredSource) Origin.MEASURED else Origin.SIMULATED) }) {
        ChipChoice(listOf(false, true), s.measuredSource, { if (it) tr("Misurati dal telefono", "Measured by the phone") else tr("Simulati", "Simulated") }) { s.measuredSource = it; s.remaining = 0 }
        LabSwitch(tr("Distanza in scala logaritmica", "Distance on a logarithmic scale"), s.logAxis) { s.logAxis = it }
    }
    if (s.measuredSource) MeasurePanel(s) else Panel(tr("Modello", "Model")) {
        LabSlider(tr("RSSI a 1 m, P₀", "RSSI at 1 m, P₀"), s.p0, -90.0..-30.0, "${fixed(s.p0, 0)} dBm") { s.p0 = Math.rint(it) }
        LabSlider(tr("Esponente n", "Exponent n"), s.exponent, 1.0..5.0, fixed(s.exponent, 1)) { s.exponent = Math.rint(it * 10) / 10 }
        LabSlider(tr("Fluttuazioni σ", "Fluctuations σ"), s.shadowing, 0.5..12.0, "${fixed(s.shadowing, 1)} dB") { s.shadowing = it }
        IntSlider(tr("Campioni per distanza", "Samples per distance"), s.perDistance, 1..50) { s.perDistance = it }
        SeedRow(s.distanceSeed) { s.distanceSeed = it }
    }
    val f = remember(samples) { fit(samples) }
    if (f != null) {
        val ci = f.exponentInterval()
        Panel(tr("Regressione", "Regression")) {
            Reading(tr("P₀ stimato", "Estimated P₀"), "${fixed(f.p0, 1)} dBm")
            Reading(tr("Esponente n", "Exponent n"), fixed(f.exponent, 2), color = Lab.AmberText)
            Reading(tr("Intervallo al 95 % di n", "95% interval of n"), tr("da ${fixed(ci.low, 2)} a ${fixed(ci.high, 2)}", "from ${fixed(ci.low, 2)} to ${fixed(ci.high, 2)}"))
            Reading(tr("σ dei residui", "σ of the residuals"), "${fixed(f.sigma, 1)} dB")
            Reading("R²", fixed(f.regression.r2, 3))
            if (f.exponent > 0.2) {
                val factor = 10.0.pow(f.sigma / (10 * f.exponent))
                Small(tr("Un singolo RSSI dà la distanza a meno di un fattore ${fixed(factor, 2)} in più o in meno (una σ): a 4 m si legge da ${fixed(4 / factor, 1)} a ${fixed(4 * factor, 1)} m.", "A single RSSI gives the distance within a factor of ${fixed(factor, 2)} either way (one σ): at 4 m you read from ${fixed(4 / factor, 1)} to ${fixed(4 * factor, 1)} m."))
            }
        }
        if (s.measuredSource) Note(tr("L'intervallo suppone campioni indipendenti. Quelli presi nello stesso punto condividono riflessioni e ostacoli, quindi l'incertezza vera è maggiore: varia posizione e orientamento.", "The interval assumes independent samples. Those taken at the same point share reflections and obstacles, so the true uncertainty is larger: vary position and orientation."))
        SaveRow(tr("RSSI e distanza", "RSSI and distance"), tr("n = ${fixed(f.exponent, 2)}, σ = ${fixed(f.sigma, 1)} dB, ${samples.size} campioni", "n = ${fixed(f.exponent, 2)}, σ = ${fixed(f.sigma, 1)} dB, ${samples.size} samples"), if (s.measuredSource) emptyMap() else mapOf("p0" to s.p0, "n" to s.exponent, "sigma" to s.shadowing, "seed" to s.distanceSeed), s.measuredSource) {
            Export.csv(listOf("distance_m", "rssi_dbm"), samples.map { listOf(it.distance, it.rssi) })
        }
    }
}

@Composable
private fun MeasurePanel(s: StatsState) {
    val scanner = LocalServices.current.scanner
    val state by scanner.state.collectAsState()
    val devices by scanner.devices.collectAsState()
    val target = devices.firstOrNull { it.address == s.target }

    LaunchedEffect(s.remaining > 0, s.target) {
        if (s.remaining <= 0) return@LaunchedEffect
        var last = System.currentTimeMillis()
        scanner.devices.collect { list ->
            val d = list.firstOrNull { it.address == s.target } ?: return@collect
            val fresh = d.history.filter { it.timeMillis > last && it.rssi != null }
            for (p in fresh) if (s.remaining > 0) {
                s.measured += PathLoss.Sample(s.targetDistance, p.rssi!!.toDouble())
                s.remaining--
            }
            d.history.lastOrNull()?.let { last = maxOf(last, it.timeMillis) }
        }
    }

    Panel(tr("Beacon da misurare", "Beacon to measure")) {
        when {
            state.readiness != RadioReadiness.READY -> {
                Note(tr("Per ricevere i beacon servono i permessi, il Bluetooth e la posizione attivi.", "To receive beacons, the permissions, Bluetooth and location must be active."), NoteKind.WARNING)
                PrimaryButton(tr("Abilita", "Enable"), onClick = scanner::resolve)
            }
            !state.scanning -> PrimaryButton(tr("Avvia la scansione", "Start scanning"), onClick = scanner::start)
            devices.isEmpty() -> Small(tr("In ascolto. Avvia BLE Beacon sul Flipper.", "Listening. Start BLE Beacon on the Flipper."))
        }
        val shown = devices.sortedWith(compareByDescending<app.radiolab.ui.SeenDevice> { it.fromFlipper }.thenByDescending { it.rssi ?: -999 }).take(8)
        WrapRow(horizontal = 6.dp, vertical = 6.dp) {
            for (d in shown) LabChip("${d.name ?: d.address.takeLast(8)}  ${d.rssi ?: "–"}", d.address == s.target, enabled = s.remaining == 0) { s.target = d.address }
        }
        LabSlider(tr("Distanza reale, misurata col metro", "Actual distance, measured with a tape"), s.targetDistance, 0.25..15.0, "${fixed(s.targetDistance, 2)} m") { if (s.remaining == 0) s.targetDistance = Math.rint(it * 4) / 4 }
        ChipChoice(listOf(10, 20, 50), s.wanted, { tr("$it campioni", "$it samples") }) { if (s.remaining == 0) s.wanted = it }
        if (s.remaining > 0) {
            ProgressBar(1 - s.remaining / s.wanted.toFloat())
            Small(tr("Raccolti ${s.wanted - s.remaining} su ${s.wanted}. Il Flipper trasmette circa una volta al secondo: tieni fermi i dispositivi.", "Collected ${s.wanted - s.remaining} of ${s.wanted}. The Flipper transmits about once a second: keep the devices still."))
            SecondaryButton(tr("Interrompi", "Interrupt")) { s.remaining = 0 }
        } else PrimaryButton(tr("Raccogli a ${fixed(s.targetDistance, 2)} m", "Collect at ${fixed(s.targetDistance, 2)} m"), enabled = target != null && state.scanning) { s.remaining = s.wanted }
    }
    if (s.measured.isNotEmpty()) Panel(tr("Misure raccolte", "Measurements collected")) {
        Mono(tr("  metri   campioni   media    σ", " metres    samples    mean    σ"), color = Lab.TextDim)
        for ((d, group) in s.measured.toList().groupBy { it.distance }.toSortedMap()) {
            val x = group.map { it.rssi }.toDoubleArray()
            Mono(fixed(d, 2).padStart(7) + "${x.size}".padStart(11) + fixed(Descriptive.mean(x), 1).padStart(8) + fixed(Descriptive.sd(x), 1).padStart(5))
        }
        SecondaryButton(tr("Azzera le misure", "Clear the measurements")) { s.measured.clear(); s.remaining = 0 }
    }
}
