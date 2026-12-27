package app.radiolab.core.flipper

import app.radiolab.core.devices.Advertisement
import app.radiolab.core.devices.SimulatedRadio

/**
 * Stands in for the script runner of a Flipper: it reads `config.js` and writes the files that
 * `radiolab.js` writes, without running any JavaScript.
 */
class SimulatedScript(private val radio: SimulatedRadio) {
    enum class Ending { GOOD, ERROR, SILENT, CLOSED }

    var ending = Ending.GOOD

    /** The phone hears the beacon only while it is not connected. */
    var shy = false
    @Volatile var rowsWritten = 0
    private val flipper = radio.flipper
    @Volatile private var advertisement: ByteArray? = null
    private var heard = 0

    init {
        flipper.onStart = { path -> Thread({ run(path) }, "simulated-script").apply { isDaemon = true }.start() }
        radio.beacon = { advertisement?.takeIf { !shy || !flipper.open }?.let { Advertisement("02:52:4C:00:00:02", "RadioLab", -60 + (it[POWER].toInt() - 25) + heard++ % 7 / 3, System.currentTimeMillis(), false, it) } }
    }

    private fun text(config: String, name: String) = Regex("""\b$name: "([^"]*)"""").find(config)!!.groupValues[1]
    private fun number(config: String, name: String) = Regex("""\b$name: ([\d.]+)""").find(config)?.groupValues?.get(1)?.toDouble()
    private fun list(config: String, name: String) = Regex("""\b$name: \[([^\]]*)]""").find(config)?.groupValues?.get(1)?.split(",")?.map { it.trim().toInt() }

    private fun run(path: String) {
        val config = flipper.onDevice { flipper.files["${path.substringBeforeLast('/')}/config.js"]!!.decodeToString() }
        val id = text(config, "id")
        val folder = text(config, "folder")
        val csv = StringBuilder()
        fun tell(state: String, seconds: Double, message: String = "") = flipper.onDevice {
            flipper.files["$folder/status.json"] = """{"schema":1,"id":"$id","state":"$state","seconds":$seconds,"rows":${csv.lines().size - 2},"message":"$message"}""".toByteArray()
            flipper.files["$folder/results.csv"] = csv.toString().toByteArray()
            rowsWritten = csv.lines().size - 2
        }
        fun stopped() = flipper.onDevice { "$folder/stop" in flipper.files || flipper.started.isEmpty() }
        fun end(state: String, seconds: Double, message: String = "") { if (flipper.onDevice { flipper.started.isNotEmpty() }) tell(state, seconds, message) }

        val powers = list(config, "powers")
        if (powers != null) {
            val seconds = number(config, "seconds")!!
            val tag = list(config, "tag")!!
            fun transmit(step: Int, power: Int, time: Double) {
                for (update in 0 until Math.ceil(time).toInt()) {
                    advertisement = intArrayOf(2, 1, 6, 9, 9, 82, 97, 100, 105, 111, 76, 97, 98, 11, 255, 255, 255, 82, 76, 1, tag[0], tag[1], step, power, update).map(Int::toByte).toByteArray()
                    Thread.sleep((minOf(1.0, time - update) * 1000).toLong())
                }
                advertisement = null
                Thread.sleep((number(config, "pause")!! * 1000).toLong())
            }
            csv.append("\"step\",\"power_code\",\"start_s\",\"end_s\",\"updates\"\n")
            tell("RUNNING", 0.0)
            transmit(255, powers.max(), number(config, "probe")!!)
            for ((step, power) in powers.withIndex()) {
                if (stopped()) return end("CANCELLED", 0.0)
                transmit(step, power, seconds)
                csv.append("$step,$power,0,$seconds,${Math.ceil(seconds).toInt()}\n")
            }
            return end("COMPLETED", powers.size * seconds)
        }

        val duration = number(config, "duration") ?: 1.0
        val interval = number(config, "interval") ?: 0.1
        // The columns that the script announces: a time and the values, all equal.
        val source = flipper.onDevice { flipper.files[path]!!.decodeToString() }
        val columns = Regex("""begin\([^;]*\[([^\]]*)]\);""").find(source)!!.groupValues[1].replace(" ", "")
        csv.append(columns).append('\n')
        var time = 0.0
        while (time < duration - 1e-9) {
            val value = if (csv.lines().size == 4) "" else "%.1f".format(java.util.Locale.ROOT, time * 2)
            csv.append("%.1f".format(java.util.Locale.ROOT, time)).append(",$value".repeat(columns.count { it == ',' })).append('\n')
            tell("RUNNING", time)
            if (time >= duration / 2) when (ending) {
                Ending.GOOD -> Unit
                Ending.ERROR -> return end("FAILED", time, "No sensor")
                Ending.SILENT -> return
                Ending.CLOSED -> return flipper.onDevice { flipper.started.clear() }
            }
            Thread.sleep((interval * 1000).toLong())
            time += interval
            if (stopped()) return end("CANCELLED", time)
        }
        end("COMPLETED", time)
    }

    private companion object {
        /** Place of the power in the advertisement. */
        const val POWER = 23
    }
}
