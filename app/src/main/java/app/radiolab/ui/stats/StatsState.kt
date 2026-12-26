package app.radiolab.ui.stats

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.radiolab.core.Tr
import app.radiolab.core.stats.PathLoss

enum class StatsTool(label: Tr) {
    DISTANCE(Tr("RSSI e distanza", "RSSI and distance")), GAUSSIAN(Tr("Massima verosimiglianza", "Maximum likelihood")), DETECTION(Tr("Test e curva ROC", "Tests and ROC curve")),
    INTERVALS(Tr("Intervalli di confidenza", "Confidence intervals")), MONTE_CARLO(Tr("Monte Carlo"));

    val label: String by label
}

@Stable
class StatsState {
    var tool by mutableStateOf(StatsTool.DISTANCE)

    // RSSI and distance
    var measuredSource by mutableStateOf(false)
    var logAxis by mutableStateOf(true)
    var p0 by mutableStateOf(-59.0)
    var exponent by mutableStateOf(2.2)
    var shadowing by mutableStateOf(4.0)
    var perDistance by mutableStateOf(10)
    var distanceSeed by mutableStateOf(1L)
    val measured = mutableStateListOf<PathLoss.Sample>()
    var target by mutableStateOf<String?>(null)
    var targetDistance by mutableStateOf(1.0)
    var wanted by mutableStateOf(20)
    /** Samples still to collect at the chosen distance; 0 when collection is stopped. */
    var remaining by mutableStateOf(0)

    // Likelihood
    var trueMean by mutableStateOf(1.0)
    var trueSigma by mutableStateOf(1.0)
    var sampleSize by mutableStateOf(30)
    var guessMean by mutableStateOf(0.0)
    var guessSigma by mutableStateOf(1.5)
    var gaussianSeed by mutableStateOf(1L)

    // Detection
    var mu by mutableStateOf(1.0)
    var noise by mutableStateOf(1.0)
    var averaged by mutableStateOf(4)
    var threshold by mutableStateOf(0.5)
    var trials by mutableStateOf(1000)
    var detectionSeed by mutableStateOf(1L)

    // Coverage
    var ciN by mutableStateOf(5)
    var confidence by mutableStateOf(0.95)
    var useT by mutableStateOf(true)
    var ciTrials by mutableStateOf(2000)
    var ciSeed by mutableStateOf(1L)

    // Monte Carlo
    var gamma by mutableStateOf(2.0)
    var mcTrials by mutableStateOf(100_000)
    var mcSeed by mutableStateOf(1L)
}
