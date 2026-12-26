package app.radiolab.core.ble

import app.radiolab.core.stats.Descriptive
import app.radiolab.core.stats.Summary
import kotlin.math.abs
import kotlin.math.roundToInt

/** What can be inferred from arrival times and signal strength of the packets of one device. */
class Reception(
    val count: Int,
    /** Packets per second between the first and the last one; null with fewer than two instants. */
    val rate: Double?,
    /** Mean time between advertising events, random delay included; null if arrivals show no regular period. */
    val intervalMillis: Double?,
    /** Share of the advertising events that were received, given [intervalMillis]. */
    val receivedShare: Double?,
    /** Statistics of the valid RSSI values, in dBm. */
    val rssi: Summary?,
    /** Packets whose RSSI was not available. */
    val missingRssi: Int,
) {
    companion object {
        /** Reports closer than this belong to the same advertising event: the shortest allowed interval is 20 ms. */
        private const val SAME_EVENT = 15L
        private const val MIN_GAPS = 8

        fun of(times: LongArray, rssi: List<Int?>): Reception {
            require(times.size == rssi.size) { "One RSSI per packet is needed" }
            val sorted = times.sortedArray()
            val span = if (sorted.isEmpty()) 0 else sorted.last() - sorted.first()
            val events = events(sorted)
            val interval = interval(events)
            val valid = rssi.filterNotNull()
            return Reception(
                times.size,
                if (span > 0) (times.size - 1) * 1000.0 / span else null,
                interval,
                interval?.let { ((events.size - 1) / (span / it)).coerceAtMost(1.0) },
                if (valid.isEmpty()) null else Descriptive.summary(DoubleArray(valid.size) { valid[it].toDouble() }),
                rssi.size - valid.size,
            )
        }

        /** Packets per second in the [windowMillis] before [now]. */
        fun recentRate(times: LongArray, now: Long, windowMillis: Long = 10_000): Double = times.count { it > now - windowMillis && it <= now } * 1000.0 / windowMillis

        private fun events(sorted: LongArray): LongArray {
            val out = ArrayList<Long>(sorted.size)
            for (t in sorted) if (out.isEmpty() || t - out.last() >= SAME_EVENT) out += t
            return out.toLongArray()
        }

        /**
         * A receiver misses many packets, so gaps are roughly multiples of the interval. Start from the short
         * gaps, count how many intervals each one spans, and re-estimate. Long gaps are left out, because the
         * random delay of 0–10 ms per event adds up and makes the count ambiguous.
         */
        private fun interval(events: LongArray): Double? {
            val gaps = DoubleArray((events.size - 1).coerceAtLeast(0)) { (events[it + 1] - events[it]).toDouble() }
            if (gaps.size < MIN_GAPS) return null
            var t = Descriptive.quantile(gaps.sortedArray(), 0.1)
            var used = gaps.toList()
            repeat(6) {
                used = gaps.filter { it / t < 5.5 }
                val multiples = used.sumOf { (it / t).roundToInt().coerceAtLeast(1) }
                if (multiples > 0) t = used.sum() / multiples
            }
            val regular = used.count { g -> abs(g / t - (g / t).roundToInt().coerceAtLeast(1)) < 0.2 }
            return t.takeIf { used.size >= MIN_GAPS && regular >= 0.8 * used.size }
        }
    }
}

/** One received packet of a measurement session; [rssi] is null when the controller had no value. */
class RssiSample(val timeMillis: Long, val rssi: Int?) {
    companion object {
        /** One "time,rssi" line per packet. */
        fun encode(samples: List<RssiSample>): String = samples.joinToString("\n") { "${it.timeMillis},${it.rssi ?: ""}" }

        fun decode(text: String): List<RssiSample> = text.lineSequence().mapNotNull { line ->
            line.substringBefore(',').toLongOrNull()?.let { RssiSample(it, line.substringAfter(',').toIntOrNull()) }
        }.toList()
    }
}

/**
 * Picks the packets of a session out of a scanner that only reports how many it has received and the latest ones.
 * Collection ends after [wanted] packets with a valid RSSI.
 */
class SessionCollector(private val wanted: Int) {
    private var seen: Int? = null
    private var valid = 0
    val complete: Boolean get() = valid >= wanted

    /** [total] packets received so far by the scanner; [latest] returns the last n. Returns the new samples. */
    fun update(total: Int, latest: (Int) -> List<RssiSample>): List<RssiSample> {
        val before = seen
        seen = total
        // What was received before the start does not count.
        if (before == null) return emptyList()
        // A smaller total means that the scanner was emptied in the meantime.
        val fresh = if (total < before) total else total - before
        val accepted = ArrayList<RssiSample>()
        if (fresh > 0) for (s in latest(fresh)) {
            if (complete) break
            accepted += s
            if (s.rssi != null) valid++
        }
        return accepted
    }
}
