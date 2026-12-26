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
import app.radiolab.core.tr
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
import app.radiolab.core.plot.compact
import app.radiolab.core.plot.fixed
import app.radiolab.core.plot.superscript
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
            Series(tr("Dati, densità", "Data, density"), h.centers, DoubleArray(h.counts.size) { h.counts[it] / (x.size * w) }, Lab.Cyan.copy(alpha = 0.6f), Draw.BARS, barWidth = w),
            Series(tr("Stima ML", "ML estimate"), grid, DoubleArray(grid.size) { Normal.pdf(grid[it], fit.mean, fit.sigma) }, Lab.Amber),
            Series(tr("La tua ipotesi", "Your hypothesis"), grid, DoubleArray(grid.size) { Normal.pdf(grid[it], s.guessMean, s.guessSigma) }, Lab.Rose, dashed = true),
        )
    }
    Plot(density, Axis(tr("Valore", "Value")), Axis(tr("Densità", "Density"), min = 0.0), height = 190.dp)
    val profile = remember(x, s.guessSigma) {
        val grid = DoubleArray(241) { -6 + 12.0 * it / 240 }
        listOf(Series(tr("log L(μ) con la tua σ", "log L(μ) with your σ"), grid, DoubleArray(grid.size) { GaussianMle.logLikelihood(x, grid[it], s.guessSigma) }, Lab.Amber))
    }
    Plot(profile, Axis(tr("Media ipotizzata μ", "Hypothesised mean μ")), Axis(tr("Log-verosimiglianza", "Log-likelihood")), height = 160.dp, guides = listOf(Guide(fit.mean, tr("media", "mean"), Lab.Cyan), Guide(s.guessMean, tr("ipotesi", "hypothesis"), Lab.Rose)))
}

@Composable
fun GaussianControls(s: StatsState) {
    val x = rememberSample(s)
    val fit = remember(x) { GaussianMle.fit(x) }
    val mine = GaussianMle.logLikelihood(x, s.guessMean, s.guessSigma)
    Panel(tr("La tua ipotesi", "Your hypothesis")) {
        LabSlider(tr("Media μ", "Mean μ"), s.guessMean, -5.0..5.0, fixed(s.guessMean, 2)) { s.guessMean = it }
        LabSlider(tr("Deviazione σ", "Deviation σ"), s.guessSigma, 0.2..4.0, fixed(s.guessSigma, 2)) { s.guessSigma = it }
        Reading(tr("log L della tua ipotesi", "log L of your hypothesis"), fixed(mine, 2), color = Lab.AmberText)
        Reading(tr("Distanza dal massimo", "Distance from the maximum"), fixed(fit.logLikelihood - mine, 2))
    }
    Panel(tr("Stima di massima verosimiglianza", "Maximum likelihood estimate")) {
        Reading(tr("μ stimata", "Estimated μ"), fixed(fit.mean, 3))
        Reading(tr("σ stimata (divide per n)", "Estimated σ (divides by n)"), fixed(fit.sigma, 3))
        Reading(tr("log L massima", "Maximum log L"), fixed(fit.logLikelihood, 2))
        Reading(tr("Errore standard minimo della media", "Smallest standard error of the mean"), fixed(GaussianMle.meanBound(s.trueSigma, s.sampleSize), 3))
    }
    Panel(tr("Dati simulati", "Simulated data")) {
        LabSlider(tr("Media vera", "True mean"), s.trueMean, -3.0..3.0, fixed(s.trueMean, 2)) { s.trueMean = it }
        LabSlider(tr("σ vera", "True σ"), s.trueSigma, 0.3..3.0, fixed(s.trueSigma, 2)) { s.trueSigma = it }
        ChipChoice(listOf(5, 30, 200, 2000), s.sampleSize, { "n = $it" }) { s.sampleSize = it }
        SeedRow(s.gaussianSeed) { s.gaussianSeed = it }
    }
    SaveRow(tr("Massima verosimiglianza", "Maximum likelihood"), "μ = ${fixed(fit.mean, 3)}, σ = ${fixed(fit.sigma, 3)}, n = ${x.size}", mapOf("true_mean" to s.trueMean, "true_sigma" to s.trueSigma, "n" to s.sampleSize, "seed" to s.gaussianSeed)) {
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
            Series(tr("Solo rumore (H0)", "Noise only (H0)"), grid, DoubleArray(300) { Normal.pdf(grid[it], 0.0, se) }, Lab.Cyan),
            Series(tr("Segnale presente (H1)", "Signal present (H1)"), grid, DoubleArray(300) { Normal.pdf(grid[it], s.mu, se) }, Lab.Amber),
        )
    }
    Plot(densities, Axis(tr("Media dei campioni", "Mean of the samples")), Axis(tr("Densità", "Density"), min = 0.0), height = 170.dp, guides = listOf(Guide(s.threshold, tr("soglia", "threshold"), Lab.Text)))
    val roc = remember(run) {
        val emp = Roc.empirical(run.noise, run.signal)
        val theory = Roc.theoretical(d)
        listOf(
            Series(tr("ROC teorica", "Theoretical ROC"), theory.map { it.falseAlarm }.toDoubleArray(), theory.map { it.detection }.toDoubleArray(), Lab.Amber),
            Series(tr("ROC simulata", "Simulated ROC"), emp.map { it.falseAlarm }.toDoubleArray(), emp.map { it.detection }.toDoubleArray(), Lab.Cyan, Draw.STEP),
            Series(tr("A caso", "By chance"), doubleArrayOf(0.0, 1.0), doubleArrayOf(0.0, 1.0), Lab.TextDim, dashed = true),
        )
    }
    val here = Series(tr("Soglia scelta", "Chosen threshold"), doubleArrayOf(d.falseAlarm(s.threshold)), doubleArrayOf(d.detection(s.threshold)), Lab.Rose, Draw.POINTS)
    Plot(roc + here, Axis(tr("Probabilità di falso allarme", "False alarm probability"), min = 0.0, max = 1.0), Axis(tr("Probabilità di rivelazione", "Detection probability"), min = 0.0, max = 1.0), height = 240.dp)
}

@Composable
fun DetectionControls(s: StatsState) {
    val (d, run) = rememberDetection(s)
    val fa = run.noise.count { it > s.threshold }
    val hit = run.signal.count { it > s.threshold }
    Panel(tr("Decisione", "Decision")) {
        LabSlider(tr("Soglia", "Threshold"), s.threshold, -2.0..4.0, fixed(s.threshold, 2)) { s.threshold = it }
        ChipChoice(listOf(0.1, 0.05, 0.01, 0.001), listOf(0.1, 0.05, 0.01, 0.001).firstOrNull { abs(d.threshold(it) - s.threshold) < 1e-6 } ?: -1.0, { "α = ${compact(it, 1)}" }) { s.threshold = d.threshold(it) }
        Reading(tr("Falso allarme, teoria", "False alarm, theory"), compact(d.falseAlarm(s.threshold), 3))
        Reading(tr("Falso allarme, simulato", "False alarm, simulated"), tr("$fa su ${s.trials}", "$fa of ${s.trials}"))
        Reading(tr("Rivelazione, teoria", "Detection, theory"), compact(d.detection(s.threshold), 3), color = Lab.AmberText)
        Reading(tr("Rivelazione, simulata", "Detection, simulated"), tr("$hit su ${s.trials}", "$hit of ${s.trials}"))
        Reading(tr("Area sotto la ROC", "Area under the ROC"), fixed(d.auc, 4))
    }
    Panel(tr("Segnale e rumore", "Signal and noise")) {
        LabSlider(tr("Livello del segnale μ", "Signal level μ"), s.mu, 0.1..3.0, fixed(s.mu, 2)) { s.mu = it }
        LabSlider(tr("Rumore σ", "Noise σ"), s.noise, 0.2..3.0, fixed(s.noise, 2)) { s.noise = it }
        IntSlider(tr("Campioni mediati", "Averaged samples"), s.averaged, 1..64) { s.averaged = it }
        Reading(tr("Separazione d′ = μ√n / σ", "Separation d′ = μ√n / σ"), fixed(d.separation, 2))
        ChipChoice(listOf(200, 1000, 5000), s.trials, { tr("$it prove", "$it trials") }) { s.trials = it }
        SeedRow(s.detectionSeed) { s.detectionSeed = it }
    }
    Note(tr("Scegliere la soglia dal falso allarme desiderato e poi leggere la rivelazione è il criterio di Neyman e Pearson: lo stesso di un test a livello α con la sua potenza.", "Choosing the threshold from the desired false alarm rate and then reading the detection is the Neyman–Pearson criterion: the same as a test at level α with its power."))
    SaveRow(tr("Curva ROC", "ROC curve"), "AUC = ${fixed(d.auc, 3)}, d′ = ${fixed(d.separation, 2)}", mapOf("mu" to s.mu, "sigma" to s.noise, "n" to s.averaged, "trials" to s.trials, "seed" to s.detectionSeed)) {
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
            bars(tr("Contiene la media vera", "Contains the true mean"), good.map { it.index to it.value }, Lab.Cyan),
            bars(tr("La manca", "Misses it"), bad.map { it.index to it.value }, Lab.Rose),
        ).filter { it.x.isNotEmpty() }
    }
    Plot(series, Axis(tr("Esperimento", "Experiment"), min = 0.0, max = 51.0), Axis(tr("Media stimata", "Estimated mean")), height = 280.dp, guides = listOf(Guide(0.0, tr("media vera", "true mean"), Lab.Amber, vertical = false)))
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
    Panel(tr("Copertura", "Coverage")) {
        Reading(tr("Dichiarata", "Declared"), "${fixed(s.confidence * 100, 1)} %")
        Reading(tr("Osservata su ${c.trials}", "Observed over ${c.trials}"), "${fixed(c.rate * 100, 1)} %", color = Lab.AmberText)
        Reading(tr("Incertezza (99 %)", "Uncertainty (99%)"), tr("da ${fixed(iv.low * 100, 1)} a ${fixed(iv.high * 100, 1)} %", "from ${fixed(iv.low * 100, 1)} to ${fixed(iv.high * 100, 1)}%"))
        Small(if (s.confidence in iv) tr("La copertura osservata è compatibile con quella dichiarata.", "The observed coverage is compatible with the declared one.") else tr("La copertura osservata non è compatibile con quella dichiarata: l'intervallo è costruito male.", "The observed coverage is not compatible with the declared one: the interval is badly built."))
    }
    Panel(tr("Esperimento", "Experiment")) {
        IntSlider(tr("Campioni per esperimento", "Samples per experiment"), s.ciN, 2..50) { s.ciN = it }
        ChipChoice(listOf(0.80, 0.90, 0.95, 0.99), s.confidence, { "${(it * 100).toInt()} %" }) { s.confidence = it }
        LabSwitch(tr("Usa la t di Student", "Use Student's t"), s.useT, detail = tr("Spento: quantili normali con σ stimata", "Off: normal quantiles with the estimated σ")) { s.useT = it }
        ChipChoice(listOf(200, 2000, 20_000), s.ciTrials, { tr("$it prove", "$it trials") }) { s.ciTrials = it }
        SeedRow(s.ciSeed) { s.ciSeed = it }
    }
    Note(tr("Nel grafico ci sono i primi 50 esperimenti. Un singolo intervallo contiene o non contiene la media vera: il 95 % descrive la procedura, non quel singolo intervallo.", "The chart shows the first 50 experiments. A single interval either contains the true mean or does not: 95% describes the procedure, not that single interval."))
    SaveRow(tr("Copertura degli intervalli", "Coverage of intervals"), tr("${fixed(c.rate * 100, 1)} % osservata, ${fixed(s.confidence * 100, 0)} % dichiarata, n = ${s.ciN}", "${fixed(c.rate * 100, 1)}% observed, ${fixed(s.confidence * 100, 0)}% declared, n = ${s.ciN}"), mapOf("n" to s.ciN, "confidence" to s.confidence, "student_t" to s.useT, "trials" to s.ciTrials, "seed" to s.ciSeed)) {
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
            Series(tr("Intervallo al 95 %", "95% interval"), x, DoubleArray(steps.size) { steps[it].interval.low }, Lab.Cyan, Draw.BAND, DoubleArray(steps.size) { steps[it].interval.high }),
            Series(tr("Stima", "Estimate"), x, DoubleArray(steps.size) { steps[it].estimate }, Lab.Cyan),
        )
    }
    val top = min(1.0, max(exact * 3, steps.drop(steps.size / 4).maxOf { it.interval.high }))
    Plot(series, Axis(tr("log₁₀ del numero di prove", "log₁₀ of the number of trials")), Axis("P(Z > γ)", min = 0.0, max = top), height = 220.dp, guides = listOf(Guide(exact, tr("valore esatto", "exact value"), Lab.Amber, vertical = false)))
    val error = remember(steps) {
        val x = DoubleArray(steps.size) { kotlin.math.log10(steps[it].n.toDouble()) }
        listOf(
            Series(tr("Errore osservato", "Observed error"), x, DoubleArray(steps.size) { max(1e-9, abs(steps[it].estimate - exact)) }, Lab.Cyan),
            Series("√(p(1−p)/N)", x, DoubleArray(steps.size) { sqrt(exact * (1 - exact) / steps[it].n) }, Lab.Amber, dashed = true),
        )
    }
    Plot(error, Axis(tr("log₁₀ del numero di prove", "log₁₀ of the number of trials")), Axis(tr("Errore assoluto", "Absolute error"), min = 1e-6, max = 1.0, log = true), height = 190.dp)
}

@Composable
fun MonteCarloControls(s: StatsState) {
    val steps = rememberMonteCarlo(s)
    val exact = Normal.q(s.gamma)
    Panel(tr("Stima di una probabilità rara", "Estimating a rare probability")) {
        LabSlider(tr("Soglia γ", "Threshold γ"), s.gamma, 0.0..4.5, fixed(s.gamma, 2)) { s.gamma = it }
        ChipChoice(listOf(1000, 10_000, 100_000, 1_000_000), s.mcTrials, { "10" + superscript(it.toString().length - 1) }) { s.mcTrials = it }
        SeedRow(s.mcSeed) { s.mcSeed = it }
    }
    steps.lastOrNull()?.let { last ->
        Panel(tr("Risultato", "Result")) {
            Reading(tr("Stima", "Estimate"), compact(last.estimate, 3), color = Lab.AmberText)
            Reading(tr("Valore esatto Q(γ)", "Exact value Q(γ)"), compact(exact, 3))
            Reading(tr("Intervallo al 95 %", "95% interval"), "${compact(last.interval.low, 2)} … ${compact(last.interval.high, 2)}")
            Reading(tr("Prove per un errore del 10 %", "Trials for a 10% error"), compact(100 * (1 - exact) / exact, 2))
        }
        SaveRow("Monte Carlo", "P(Z > ${fixed(s.gamma, 2)}) ≈ ${compact(last.estimate, 3)}", mapOf("gamma" to s.gamma, "trials" to s.mcTrials, "seed" to s.mcSeed)) {
            Export.csv(listOf("trials", "estimate", "ci_low", "ci_high"), steps.map { listOf(it.n, it.estimate, it.interval.low, it.interval.high) })
        }
    }
    Body(tr("È lo stesso problema della BER: una BPSK sbaglia un bit quando il rumore supera la distanza dalla soglia, cioè con probabilità Q(√(2·Eb/N0)). Più l'errore è raro, più prove servono.", "It is the same problem as the BER: a BPSK gets a bit wrong when the noise exceeds the distance from the threshold, that is with probability Q(√(2·Eb/N0)). The rarer the error, the more trials are needed."))
}

@Composable
internal fun SaveRow(title: String, summary: String, parameters: Map<String, Any?>, measured: Boolean = false, csv: () -> String) {
    val services = LocalServices.current
    app.radiolab.ui.components.WrapRow {
        SecondaryButton(tr("Salva in archivio", "Save to archive")) { services.experiments.save(tr("Statistica", "Statistics"), title, summary, measured, parameters, csv()) }
        SecondaryButton(tr("Esporta CSV", "Export CSV")) { services.files.export("radiolab-statistica.csv", "text/csv", csv()) }
    }
}
