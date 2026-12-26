package app.radiolab.core.subghz

import app.radiolab.core.Tr
import app.radiolab.core.stats.Cluster
import app.radiolab.core.stats.Clustering
import app.radiolab.core.stats.Descriptive
import app.radiolab.core.stats.Summary
import kotlin.math.max
import kotlin.math.min

enum class PulseFilter(label: Tr) {
    ALL(Tr("Tutti", "All")), HIGH(Tr("Solo impulsi", "Pulses only")), LOW(Tr("Solo pause", "Gaps only"));

    val label: String by label
}

class PulseGroup(val startIndex: Int, val endIndex: Int, val startMicros: Double, val durationMicros: Double) {
    val count: Int get() = endIndex - startIndex
}

object PulseAnalysis {
    /** Removes glitches shorter than [minMicros] by merging the two neighbouring stretches. */
    fun removeGlitches(pulses: List<Pulse>, minMicros: Double): List<Pulse> {
        if (minMicros <= 0) return pulses
        val out = ArrayList<Pulse>(pulses.size)
        for (p in pulses) {
            if (p.micros < minMicros && out.isNotEmpty()) {
                val last = out[out.size - 1]
                out[out.size - 1] = Pulse(last.high, last.micros + p.micros)
            } else SubParser.append(out, p)
        }
        return out
    }

    /** Splits the recording into bursts separated by gaps longer than [gapMicros]. */
    fun split(pulses: List<Pulse>, gapMicros: Double, minPulses: Int = 8): List<PulseGroup> {
        val out = ArrayList<PulseGroup>()
        var start = 0
        var startTime = 0.0
        var time = 0.0
        for (i in pulses.indices) {
            val p = pulses[i]
            if (!p.high && p.micros >= gapMicros) {
                if (i - start >= minPulses) out += PulseGroup(start, i, startTime, time - startTime)
                start = i + 1
                startTime = time + p.micros
            }
            time += p.micros
        }
        if (pulses.size - start >= minPulses) out += PulseGroup(start, pulses.size, startTime, time - startTime)
        return out
    }

    fun durations(pulses: List<Pulse>, filter: PulseFilter, maxMicros: Double = Double.MAX_VALUE): DoubleArray =
        pulses.filter {
            it.micros <= maxMicros && when (filter) {
                PulseFilter.ALL -> true
                PulseFilter.HIGH -> it.high
                PulseFilter.LOW -> !it.high
            }
        }.map { it.micros }.toDoubleArray()

    /** Sampled square wave: used for autocorrelation and spectrum. */
    fun sample(pulses: List<Pulse>, stepMicros: Double, maxSamples: Int = 8192): DoubleArray {
        require(stepMicros > 0)
        val total = pulses.sumOf { it.micros }
        val n = min(maxSamples, max(1, (total / stepMicros).toInt()))
        val out = DoubleArray(n)
        var index = 0
        var end = pulses.firstOrNull()?.micros ?: 0.0
        for (i in 0 until n) {
            val t = (i + 0.5) * stepMicros
            while (t >= end && index < pulses.size - 1) {
                index++
                end += pulses[index].micros
            }
            out[i] = if (pulses.isNotEmpty() && pulses[index].high) 1.0 else 0.0
        }
        return out
    }

    class Report(val summary: Summary, val clusters: List<Cluster>, val labels: IntArray, val durations: DoubleArray) {
        /** The shortest cluster with at least 5 % of the pulses: a good estimate of the time unit. */
        val timeUnit: Double? = clusters.filter { it.count >= 0.05 * durations.size }.minByOrNull { it.center }?.center

        /** Mean relative jitter, weighted over the clusters. */
        val relativeJitter: Double = clusters.filter { it.count > 1 && it.center > 0 }
            .let { cs -> if (cs.isEmpty()) 0.0 else cs.sumOf { it.sd / it.center * it.count } / cs.sumOf { it.count } }
    }

    fun report(durations: DoubleArray, k: Int? = null): Report? {
        if (durations.isEmpty()) return null
        val clusters = k ?: Clustering.suggestK(durations)
        val (labels, list) = Clustering.kMeansLog(durations, clusters)
        return Report(Descriptive.summary(durations), list.filter { it.count > 0 }.sortedBy { it.center }, labels, durations)
    }
}
