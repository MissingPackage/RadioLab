package app.radiolab.ui.signals

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.dsp.Ber
import app.radiolab.core.dsp.Modulation
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.LabChip
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.SeedRow
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.core.plot.compact
import app.radiolab.ui.theme.Lab
import java.util.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Colour follows the modulation, not the position. QPSK has the same curve as BPSK, hence the same colour. */
private fun color(m: Modulation): Color = when (m) {
    Modulation.BPSK, Modulation.QPSK -> Lab.Cyan
    Modulation.OOK -> Lab.Amber
    Modulation.FSK -> Lab.Rose
    Modulation.ASK -> Lab.Violet
}

private val EB_N0 = (0..14).map { it.toDouble() }

@Composable
fun BerPlot(s: SignalsState, height: Dp = 280.dp) {
    val points = s.berResults.toList()
    val series = remember(s.berModulations, points) {
        s.berModulations.sortedBy { it.ordinal }.flatMap { m ->
            val x = DoubleArray(141) { it * 0.1 }
            val mine = points.filter { it.first == m }.map { it.second }
            listOfNotNull(
                Series(tr("${m.label}, teoria", "${m.label}, theory"), x, DoubleArray(x.size) { Ber.theory(m, x[it]) }, color(m), dashed = m == Modulation.QPSK),
                if (mine.isEmpty()) null else Series("", mine.map { it.ebN0Db }.toDoubleArray(), mine.map { it.interval.low.coerceAtLeast(1e-7) }.toDoubleArray(), color(m), Draw.BAND, mine.map { it.interval.high }.toDoubleArray(), inLegend = false),
                if (mine.isEmpty()) null else Series(tr("${m.label}, simulata", "${m.label}, simulated"), mine.map { it.ebN0Db }.toDoubleArray(), mine.map { it.ber }.toDoubleArray(), color(m), Draw.POINTS),
            )
        }
    }
    Plot(series, Axis("Eb/N0", "dB", 0.0, 14.0), Axis(tr("Probabilità d'errore sul bit", "Bit error probability"), min = 1e-6, max = 1.0, log = true), height = height)
}

/** Runs the simulation while `berRunning` is true; it stops when the screen is left. */
@Composable
fun BerRunner(s: SignalsState) {
    LaunchedEffect(s.berRunning) {
        if (!s.berRunning) return@LaunchedEffect
        try {
            s.berResults.clear()
            // Settings are read once: changing them halfway would mix two experiments.
            val seed = s.berSeed
            val bits = s.berBits.toLong()
            val confidence = s.berConfidence
            for (m in s.berModulations.sortedBy { it.ordinal }) for (db in EB_N0) {
                val p = withContext(Dispatchers.Default) {
                    // A different seed for each point, but always derived from the chosen one.
                    val point = seed * 1_000_003 + m.ordinal * 1009 + db.toLong()
                    val scope = this
                    Ber.simulate(m, db, bits, Random(point), confidence = confidence, cancelled = { !scope.isActive })
                }
                s.berResults += m to p
                // Below one expected error, further points would almost always be zero.
                if (p.theory * bits < 1) break
            }
        } finally {
            s.berRunning = false
        }
    }
}

@Composable
internal fun BerTool(s: SignalsState) {
    BerRunner(s)
    val services = LocalServices.current
    LabPane(
        plots = { wide -> BerPlot(s, if (wide) 420.dp else 270.dp) },
        controls = {
            Panel(tr("Simulazione Monte Carlo", "Monte Carlo simulation")) {
                WrapRow(horizontal = 6.dp, vertical = 6.dp) {
                    for (m in Modulation.values()) LabChip(m.label, m in s.berModulations, enabled = !s.berRunning) {
                        val next = if (m in s.berModulations) s.berModulations - m else s.berModulations + m
                        if (next.isNotEmpty()) s.berModulations = next
                    }
                }
                Small(tr("Bit per punto", "Bits per point"))
                ChipChoice(listOf(10_000, 100_000, 1_000_000), s.berBits, { "10" + app.radiolab.core.plot.superscript(it.toString().length - 1) }) { if (!s.berRunning) s.berBits = it }
                Small(tr("Livello di confidenza della banda", "Confidence level of the band"))
                ChipChoice(listOf(0.90, 0.95, 0.99), s.berConfidence, { "${(it * 100).toInt()} %" }) { if (!s.berRunning) s.berConfidence = it }
                SeedRow(s.berSeed) { if (!s.berRunning) s.berSeed = it }
                if (s.berRunning) SecondaryButton(tr("Ferma", "Stopped")) { s.berRunning = false } else PrimaryButton(tr("Avvia", "Start")) { s.berRunning = true }
            }
            if (s.berResults.isNotEmpty()) Panel(tr("Punti simulati", "Simulated points")) {
                Mono(tr("mod.   dB  errori      BER   teoria", "mod.   dB  errors      BER  theory"), color = Lab.TextDim)
                for ((m, p) in s.berResults) Mono(
                    m.label.padEnd(5) + "%4d".format(p.ebN0Db.toInt()) + p.errors.toString().padStart(8) + compact(p.ber, 2).padStart(9) + compact(p.theory, 2).padStart(9),
                )
                if (!s.berRunning) WrapRow {
                    val csv = {
                        Export.csv(
                            listOf("modulation", "eb_n0_db", "bits", "errors", "ber", "ci_low", "ci_high", "ber_theory"),
                            s.berResults.map { (m, p) -> listOf(m.label, p.ebN0Db, p.bits, p.errors, p.ber, p.interval.low, p.interval.high, p.theory) },
                        )
                    }
                    SecondaryButton(tr("Salva in archivio", "Save to archive")) {
                        services.experiments.save(
                            "BER", tr("BER di ", "BER of ") + s.berModulations.joinToString { it.label }, tr("${s.berResults.size} punti da ${s.berBits} bit", "${s.berResults.size} points of ${s.berBits} bits"), false,
                            mapOf("bits_per_point" to s.berBits, "seed" to s.berSeed, "confidence" to s.berConfidence), csv(),
                        )
                    }
                    SecondaryButton(tr("Esporta CSV", "Export CSV")) { services.files.export("radiolab-ber.csv", "text/csv", csv()) }
                }
            }
            Note(tr("La banda è l'intervallo di Wilson. Regola pratica: per stimare una BER servono almeno 100 errori, cioè circa 100/BER bit. OOK, ASK, BPSK e QPSK hanno qui un ricevitore coerente, la FSK uno non coerente.", "The band is the Wilson interval. Rule of thumb: estimating a BER takes at least 100 errors, that is about 100/BER bits. OOK, ASK, BPSK and QPSK have a coherent receiver here, FSK a non-coherent one."))
        },
    )
}
