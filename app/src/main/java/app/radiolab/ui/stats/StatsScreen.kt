package app.radiolab.ui.stats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.radiolab.core.Export
import app.radiolab.core.stats.Detection
import app.radiolab.core.stats.GaussianMle
import app.radiolab.core.stats.Histogram
import app.radiolab.core.stats.Intervals
import app.radiolab.core.stats.MonteCarlo
import app.radiolab.core.stats.Normal
import app.radiolab.core.stats.Roc
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.ChipChoice
import app.radiolab.ui.components.IntSlider
import app.radiolab.ui.components.LabPane
import app.radiolab.ui.components.LabSlider
import app.radiolab.ui.components.LabSwitch
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.Reading
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.SeedRow
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.ToolTabs
import app.radiolab.ui.plot.Axis
import app.radiolab.ui.plot.Draw
import app.radiolab.ui.plot.Guide
import app.radiolab.ui.plot.Plot
import app.radiolab.ui.plot.Series
import app.radiolab.ui.plot.compact
import app.radiolab.ui.plot.fixed
import app.radiolab.ui.plot.superscript
import app.radiolab.ui.theme.Lab
import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun StatsScreen(s: StatsState) {
    Column(Modifier.fillMaxSize()) {
        ToolTabs(StatsTool.values().toList(), s.tool, { it.label }) { s.tool = it }
        when (s.tool) {
            StatsTool.DISTANCE -> DistanceTool(s)
            StatsTool.GAUSSIAN -> LabPane({ GaussianPlots(s) }, { GaussianControls(s) })
            StatsTool.DETECTION -> LabPane({ DetectionPlots(s) }, { DetectionControls(s) })
            StatsTool.INTERVALS -> LabPane({ IntervalPlots(s) }, { IntervalControls(s) })
            StatsTool.MONTE_CARLO -> LabPane({ MonteCarloPlots(s) }, { MonteCarloControls(s) })
        }
    }
}

// --- Maximum likelihood ---

@Composable
private fun rememberSample(s: StatsState): DoubleArray = remember(s.trueMean, s.trueSigma, s.sampleSize, s.gaussianSeed) {
    val r = Random(s.gaussianSeed)
    DoubleArray(s.sampleSize) { s.trueMean + s.trueSigma * r.nextGaussian() }
}

@Composable
fun GaussianPlots(s: StatsState) {
    val x = rememberSample(s)
    val fit = remember(x) { GaussianMle.fit(x) }
    val density = remember(x, s.guessMean, s.guessSigma) {
        val low = min(-6.0, x.minOrNull()!!)
        val high = max(6.0, x.maxOrNull()!!)
        val h = Histogram.of(x, 36, low, high)
        val w = h.edges[1] - h.edges[0]
        val grid = DoubleArray(300) { low + (high - low) * it / 299 }
        listOf(
            Series("Dati, densità", h.centers, DoubleArray(h.counts.size) { h.counts[it] / (x.size * w) }, Lab.Cyan.copy(alpha = 0.6f), Draw.BARS, barWidth = w),
            Series("Stima ML", grid, DoubleArray(grid.size) { Normal.pdf(grid[it], fit.mean, fit.sigma) }, Lab.Amber),
            Series("La tua ipotesi", grid, DoubleArray(grid.size) { Normal.pdf(grid[it], s.guessMean, s.guessSigma) }, Lab.Rose, dashed = true),
        )
    }
    Plot(density, Axis("Valore"), Axis("Densità", min = 0.0), height = 190.dp)
    val profile = remember(x, s.guessSigma) {
        val grid = DoubleArray(241) { -6 + 12.0 * it / 240 }
        listOf(Series("log L(μ) con la tua σ", grid, DoubleArray(grid.size) { GaussianMle.logLikelihood(x, grid[it], s.guessSigma) }, Lab.Amber))
    }
    Plot(profile, Axis("Media ipotizzata μ"), Axis("Log-verosimiglianza"), height = 160.dp, guides = listOf(Guide(fit.mean, "media", Lab.Cyan), Guide(s.guessMean, "ipotesi", Lab.Rose)))
}

@Composable
fun GaussianControls(s: StatsState) {
    val x = rememberSample(s)
    val fit = remember(x) { GaussianMle.fit(x) }
    val mine = GaussianMle.logLikelihood(x, s.guessMean, s.guessSigma)
    Panel("La tua ipotesi") {
        LabSlider("Media μ", s.guessMean, -5.0..5.0, fixed(s.guessMean, 2)) { s.guessMean = it }
        LabSlider("Deviazione σ", s.guessSigma, 0.2..4.0, fixed(s.guessSigma, 2)) { s.guessSigma = it }
        Reading("log L della tua ipotesi", fixed(mine, 2), color = Lab.AmberText)
        Reading("Distanza dal massimo", fixed(fit.logLikelihood - mine, 2))
    }
    Panel("Stima di massima verosimiglianza") {
        Reading("μ stimata", fixed(fit.mean, 3))
        Reading("σ stimata (divide per n)", fixed(fit.sigma, 3))
        Reading("log L massima", fixed(fit.logLikelihood, 2))
        Reading("Errore standard minimo della media", fixed(GaussianMle.meanBound(s.trueSigma, s.sampleSize), 3))
    }
    Panel("Dati simulati") {
        LabSlider("Media vera", s.trueMean, -3.0..3.0, fixed(s.trueMean, 2)) { s.trueMean = it }
        LabSlider("σ vera", s.trueSigma, 0.3..3.0, fixed(s.trueSigma, 2)) { s.trueSigma = it }
        ChipChoice(listOf(5, 30, 200, 2000), s.sampleSize, { "n = $it" }) { s.sampleSize = it }
        SeedRow(s.gaussianSeed) { s.gaussianSeed = it }
    }
    SaveRow("Massima verosimiglianza", "μ = ${fixed(fit.mean, 3)}, σ = ${fixed(fit.sigma, 3)}, n = ${x.size}", mapOf("true_mean" to s.trueMean, "true_sigma" to s.trueSigma, "n" to s.sampleSize, "seed" to s.gaussianSeed)) {
        Export.csv(listOf("value"), x.map { listOf(it) })
    }
}

// --- Hypothesis testing and ROC ---

private class DetectionRun(val noise: DoubleArray, val signal: DoubleArray)

@Composable
private fun rememberDetection(s: StatsState): Pair<Detection, DetectionRun> {
    val d = Detection(s.mu, s.noise, s.averaged)
    val run = remember(s.mu, s.noise, s.averaged, s.trials, s.detectionSeed) {
        val r = Random(s.detectionSeed)
        DetectionRun(d.simulateMeans(s.trials, false, r), d.simulateMeans(s.trials, true, r))
    }
    return d to run
}

@Composable
fun DetectionPlots(s: StatsState) {
    val (d, run) = rememberDetection(s)
    val se = s.noise / sqrt(s.averaged.toDouble())
    val densities = remember(s.mu, s.noise, s.averaged) {
        val low = -4 * se
        val high = s.mu + 4 * se
        val grid = DoubleArray(300) { low + (high - low) * it / 299 }
        listOf(
            Series("Solo rumore (H0)", grid, DoubleArray(300) { Normal.pdf(grid[it], 0.0, se) }, Lab.Cyan),
            Series("Segnale presente (H1)", grid, DoubleArray(300) { Normal.pdf(grid[it], s.mu, se) }, Lab.Amber),
        )
    }
    Plot(densities, Axis("Media dei campioni"), Axis("Densità", min = 0.0), height = 170.dp, guides = listOf(Guide(s.threshold, "soglia", Lab.Text)))
    val roc = remember(run) {
        val emp = Roc.empirical(run.noise, run.signal)
        val theory = Roc.theoretical(d)
        listOf(
            Series("ROC teorica", theory.map { it.falseAlarm }.toDoubleArray(), theory.map { it.detection }.toDoubleArray(), Lab.Amber),
            Series("ROC simulata", emp.map { it.falseAlarm }.toDoubleArray(), emp.map { it.detection }.toDoubleArray(), Lab.Cyan, Draw.STEP),
            Series("A caso", doubleArrayOf(0.0, 1.0), doubleArrayOf(0.0, 1.0), Lab.TextDim, dashed = true),
        )
    }
    val here = Series("Soglia scelta", doubleArrayOf(d.falseAlarm(s.threshold)), doubleArrayOf(d.detection(s.threshold)), Lab.Rose, Draw.POINTS)
    Plot(roc + here, Axis("Probabilità di falso allarme", min = 0.0, max = 1.0), Axis("Probabilità di rivelazione", min = 0.0, max = 1.0), height = 240.dp)
}

@Composable
fun DetectionControls(s: StatsState) {
    val (d, run) = rememberDetection(s)
    val fa = run.noise.count { it > s.threshold }
    val hit = run.signal.count { it > s.threshold }
    Panel("Decisione") {
        LabSlider("Soglia", s.threshold, -2.0..4.0, fixed(s.threshold, 2)) { s.threshold = it }
        ChipChoice(listOf(0.1, 0.05, 0.01, 0.001), listOf(0.1, 0.05, 0.01, 0.001).firstOrNull { abs(d.threshold(it) - s.threshold) < 1e-6 } ?: -1.0, { "α = ${compact(it, 1)}" }) { s.threshold = d.threshold(it) }
        Reading("Falso allarme, teoria", compact(d.falseAlarm(s.threshold), 3))
        Reading("Falso allarme, simulato", "$fa su ${s.trials}")
        Reading("Rivelazione, teoria", compact(d.detection(s.threshold), 3), color = Lab.AmberText)
        Reading("Rivelazione, simulata", "$hit su ${s.trials}")
        Reading("Area sotto la ROC", fixed(d.auc, 4))
    }
    Panel("Segnale e rumore") {
        LabSlider("Livello del segnale μ", s.mu, 0.1..3.0, fixed(s.mu, 2)) { s.mu = it }
        LabSlider("Rumore σ", s.noise, 0.2..3.0, fixed(s.noise, 2)) { s.noise = it }
        IntSlider("Campioni mediati", s.averaged, 1..64) { s.averaged = it }
        Reading("Separazione d′ = μ√n / σ", fixed(d.separation, 2))
        ChipChoice(listOf(200, 1000, 5000), s.trials, { "$it prove" }) { s.trials = it }
        SeedRow(s.detectionSeed) { s.detectionSeed = it }
    }
    Note("Scegliere la soglia dal falso allarme desiderato e poi leggere la rivelazione è il criterio di Neyman e Pearson: lo stesso di un test a livello α con la sua potenza.")
    SaveRow("Curva ROC", "AUC = ${fixed(d.auc, 3)}, d′ = ${fixed(d.separation, 2)}", mapOf("mu" to s.mu, "sigma" to s.noise, "n" to s.averaged, "trials" to s.trials, "seed" to s.detectionSeed)) {
        Export.csv(listOf("false_alarm", "detection"), Roc.empirical(run.noise, run.signal).map { listOf(it.falseAlarm, it.detection) })
    }
}

// --- Interval coverage ---

@Composable
private fun rememberCoverage(s: StatsState): MonteCarlo.Coverage = remember(s.ciN, s.confidence, s.useT, s.ciTrials, s.ciSeed) {
    MonteCarlo.coverage(0.0, 1.0, s.ciN, s.confidence, s.ciTrials, s.useT, Random(s.ciSeed), keep = 50)
}

@Composable
fun IntervalPlots(s: StatsState) {
    val c = rememberCoverage(s)
    val series = remember(c) {
        // Each interval is a vertical bar; those that miss the true mean have another colour.
        val (good, bad) = c.intervals.withIndex().partition { 0.0 in it.value }
        listOf(
            bars("Contiene la media vera", good.map { it.index to it.value }, Lab.Cyan),
            bars("La manca", bad.map { it.index to it.value }, Lab.Rose),
        ).filter { it.x.isNotEmpty() }
    }
    Plot(series, Axis("Esperimento", min = 0.0, max = 51.0), Axis("Media stimata"), height = 280.dp, guides = listOf(Guide(0.0, "media vera", Lab.Amber, vertical = false)))
}

/** Intervals as a polyline with breaks (NaN) between them. */
private fun bars(label: String, items: List<Pair<Int, app.radiolab.core.stats.Interval>>, color: androidx.compose.ui.graphics.Color): Series {
    val x = DoubleArray(items.size * 3)
    val y = DoubleArray(items.size * 3)
    items.forEachIndexed { i, (at, iv) ->
        for (k in 0..2) x[3 * i + k] = at + 1.0
        y[3 * i] = iv.low
        y[3 * i + 1] = iv.high
        y[3 * i + 2] = Double.NaN
    }
    return Series(label, x, y, color)
}

@Composable
fun IntervalControls(s: StatsState) {
    val c = rememberCoverage(s)
    val iv = Intervals.wilson(c.hits.toLong(), c.trials.toLong(), 0.99)
    Panel("Copertura") {
        Reading("Dichiarata", "${fixed(s.confidence * 100, 1)} %")
        Reading("Osservata su ${c.trials}", "${fixed(c.rate * 100, 1)} %", color = Lab.AmberText)
        Reading("Incertezza (99 %)", "da ${fixed(iv.low * 100, 1)} a ${fixed(iv.high * 100, 1)} %")
        Small(if (s.confidence in iv) "La copertura osservata è compatibile con quella dichiarata." else "La copertura osservata non è compatibile con quella dichiarata: l'intervallo è costruito male.")
    }
    Panel("Esperimento") {
        IntSlider("Campioni per esperimento", s.ciN, 2..50) { s.ciN = it }
        ChipChoice(listOf(0.80, 0.90, 0.95, 0.99), s.confidence, { "${(it * 100).toInt()} %" }) { s.confidence = it }
        LabSwitch("Usa la t di Student", s.useT, detail = "Spento: quantili normali con σ stimata") { s.useT = it }
        ChipChoice(listOf(200, 2000, 20_000), s.ciTrials, { "$it prove" }) { s.ciTrials = it }
        SeedRow(s.ciSeed) { s.ciSeed = it }
    }
    Note("Nel grafico ci sono i primi 50 esperimenti. Un singolo intervallo contiene o non contiene la media vera: il 95 % descrive la procedura, non quel singolo intervallo.")
    SaveRow("Copertura degli intervalli", "${fixed(c.rate * 100, 1)} % osservata, ${fixed(s.confidence * 100, 0)} % dichiarata, n = ${s.ciN}", mapOf("n" to s.ciN, "confidence" to s.confidence, "student_t" to s.useT, "trials" to s.ciTrials, "seed" to s.ciSeed)) {
        Export.csv(listOf("low", "high"), c.intervals.map { listOf(it.low, it.high) })
    }
}

// --- Monte Carlo ---

@Composable
private fun rememberMonteCarlo(s: StatsState): List<MonteCarlo.Step> {
    val steps by produceState(emptyList<MonteCarlo.Step>(), s.gamma, s.mcTrials, s.mcSeed) {
        value = withContext(Dispatchers.Default) { MonteCarlo.tailProbability(s.gamma, s.mcTrials, Random(s.mcSeed)) }
    }
    return steps
}

@Composable
fun MonteCarloPlots(s: StatsState) {
    val steps = rememberMonteCarlo(s)
    val exact = Normal.q(s.gamma)
    if (steps.isEmpty()) return
    val series = remember(steps) {
        val x = DoubleArray(steps.size) { kotlin.math.log10(steps[it].n.toDouble()) }
        listOf(
            Series("Intervallo al 95 %", x, DoubleArray(steps.size) { steps[it].interval.low }, Lab.Cyan, Draw.BAND, DoubleArray(steps.size) { steps[it].interval.high }),
            Series("Stima", x, DoubleArray(steps.size) { steps[it].estimate }, Lab.Cyan),
        )
    }
    val top = min(1.0, max(exact * 3, steps.drop(steps.size / 4).maxOf { it.interval.high }))
    Plot(series, Axis("log₁₀ del numero di prove"), Axis("P(Z > γ)", min = 0.0, max = top), height = 220.dp, guides = listOf(Guide(exact, "valore esatto", Lab.Amber, vertical = false)))
    val error = remember(steps) {
        val x = DoubleArray(steps.size) { kotlin.math.log10(steps[it].n.toDouble()) }
        listOf(
            Series("Errore osservato", x, DoubleArray(steps.size) { max(1e-9, abs(steps[it].estimate - exact)) }, Lab.Cyan),
            Series("√(p(1−p)/N)", x, DoubleArray(steps.size) { sqrt(exact * (1 - exact) / steps[it].n) }, Lab.Amber, dashed = true),
        )
    }
    Plot(error, Axis("log₁₀ del numero di prove"), Axis("Errore assoluto", min = 1e-6, max = 1.0, log = true), height = 190.dp)
}

@Composable
fun MonteCarloControls(s: StatsState) {
    val steps = rememberMonteCarlo(s)
    val exact = Normal.q(s.gamma)
    Panel("Stima di una probabilità rara") {
        LabSlider("Soglia γ", s.gamma, 0.0..4.5, fixed(s.gamma, 2)) { s.gamma = it }
        ChipChoice(listOf(1000, 10_000, 100_000, 1_000_000), s.mcTrials, { "10" + superscript(it.toString().length - 1) }) { s.mcTrials = it }
        SeedRow(s.mcSeed) { s.mcSeed = it }
    }
    steps.lastOrNull()?.let { last ->
        Panel("Risultato") {
            Reading("Stima", compact(last.estimate, 3), color = Lab.AmberText)
            Reading("Valore esatto Q(γ)", compact(exact, 3))
            Reading("Intervallo al 95 %", "${compact(last.interval.low, 2)} … ${compact(last.interval.high, 2)}")
            Reading("Prove per un errore del 10 %", compact(100 * (1 - exact) / exact, 2))
        }
        SaveRow("Monte Carlo", "P(Z > ${fixed(s.gamma, 2)}) ≈ ${compact(last.estimate, 3)}", mapOf("gamma" to s.gamma, "trials" to s.mcTrials, "seed" to s.mcSeed)) {
            Export.csv(listOf("trials", "estimate", "ci_low", "ci_high"), steps.map { listOf(it.n, it.estimate, it.interval.low, it.interval.high) })
        }
    }
    Body("È lo stesso problema della BER: una BPSK sbaglia un bit quando il rumore supera la distanza dalla soglia, cioè con probabilità Q(√(2·Eb/N0)). Più l'errore è raro, più prove servono.")
}

@Composable
internal fun SaveRow(title: String, summary: String, parameters: Map<String, Any?>, measured: Boolean = false, csv: () -> String) {
    val services = LocalServices.current
    app.radiolab.ui.components.WrapRow {
        SecondaryButton("Salva in archivio") { services.experiments.save("Statistica", title, summary, measured, parameters, csv()) }
        SecondaryButton("Esporta CSV") { services.files.export("radiolab-statistica.csv", "text/csv", csv()) }
    }
}
