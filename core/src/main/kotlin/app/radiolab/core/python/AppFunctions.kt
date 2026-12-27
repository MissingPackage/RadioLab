package app.radiolab.core.python

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.ble.AdParser
import app.radiolab.core.ble.BeaconDecoder
import app.radiolab.core.ble.Bytes
import app.radiolab.core.flipper.FlipperScripts
import app.radiolab.core.mjs.MjsCheck
import app.radiolab.core.mjs.MjsSeverity
import app.radiolab.core.mjs.ScriptLibrary
import app.radiolab.core.plot.PlotSvg
import app.radiolab.core.stats.Clustering
import app.radiolab.core.subghz.Pulse
import app.radiolab.core.subghz.PulseChannel
import app.radiolab.core.subghz.SubFormatException
import app.radiolab.core.subghz.SubParser
import app.radiolab.core.subghz.SyntheticProtocol
import java.util.Random
import kotlin.math.abs

/**
 * Parsers and computations of the app for Python programs, so that each exists only once.
 * Results are always in English: a program must behave the same whatever the interface language.
 */
object AppFunctions : AppLibrary {
    private val table: Map<String, (Map<String, Any?>, ByteArray) -> Answer> = mapOf(
        "ble.parse" to { _, blob -> advertisement(blob) },
        "subghz.parse" to { a, _ -> recording(a.text("text").orEmpty()) },
        "subghz.cluster" to { a, blob -> clusters(Frames.doubles(blob), a.int("groups")) },
        "subghz.protocols" to { _, _ -> protocols() },
        "subghz.synthesize" to { a, _ -> synthesize(a) },
        "script.library" to { a, _ -> Answer((ScriptLibrary.of(a.text("name").orEmpty()) ?: throw RefusedException("The app has no script named ${a.text("name")}", "not_found")).program) },
        "script.check" to { _, blob -> script(blob.toString(Charsets.UTF_8)) },
        "plot.svg" to { a, blob -> Answer(drawing(a, blob)) },
        "subghz.decode" to { a, blob -> decode(protocol(a), pulses(Frames.doubles(blob))) },
    )

    val names: Set<String> get() = table.keys

    override fun call(name: String, arguments: Map<String, Any?>, blob: ByteArray, progress: (Long, Long) -> Unit): Answer {
        val f = table[name] ?: throw RefusedException("This version of the app has no function named $name", "unknown_function")
        return I18n.within(Language.ENGLISH) { f(arguments, blob) }
    }

    private fun advertisement(raw: ByteArray): Answer {
        val packet = AdParser.parse(raw)
        val beacon = BeaconDecoder.decode(packet)
        return Answer(
            mapOf(
                "name" to packet.name,
                "services" to packet.services.map { it.uuid },
                "tx_power" to packet.txPower,
                "structures" to packet.structures.map { mapOf("type" to it.type, "name" to it.typeName, "data" to Bytes.hex(it.data, "")) },
                "format" to beacon?.format?.label,
                "fields" to (beacon?.fields ?: AdParser.describe(packet)).map {
                    mapOf("offset" to it.offset, "length" to it.length, "name" to it.name, "value" to it.value, "explanation" to it.explanation, "origin" to it.origin?.label)
                },
                "measurements" to beacon?.measurements.orEmpty().map { mapOf("name" to it.name, "value" to it.value, "unit" to it.unit, "origin" to it.origin.label) },
                "notes" to beacon?.notes.orEmpty() + listOfNotNull(packet.error),
            ),
        )
    }

    private fun drawing(header: Map<String, Any?>, blob: ByteArray): String = try {
        PlotSvg.draw(PlotSpec.read(header, blob))
    } catch (e: IllegalArgumentException) {
        throw RefusedException(e.message ?: "This plot cannot be drawn", "bad_argument")
    }

    private fun script(text: String) = Answer(
        mapOf(
            "loads" to FlipperScripts.loads(text),
            "problems" to MjsCheck.check(text).problems.map { mapOf("line" to it.line, "message" to it.message, "error" to (it.severity == MjsSeverity.ERROR)) },
        ),
    )

    private fun recording(text: String): Answer {
        val file = try {
            SubParser.parse(text)
        } catch (e: SubFormatException) {
            throw RefusedException(e.message ?: "This is not a Flipper .sub file", "not_raw")
        }
        if (!file.isRaw) {
            throw RefusedException("This .sub file holds a decoded key (protocol ${file.protocol ?: "unknown"}) and no RAW durations", "not_raw")
        }
        return Answer(mapOf("frequency" to file.frequency, "preset" to file.preset, "warnings" to file.warnings), Frames.bytes(signed(file.pulses)))
    }

    private fun clusters(durations: DoubleArray, groups: Int?): Answer {
        if (durations.size < 2 || durations.any { !(it > 0) || it.isInfinite() }) throw RefusedException("At least two positive durations are needed", "bad_argument")
        if (groups != null && groups !in 1..50) throw RefusedException("The number of groups must be between 1 and 50", "bad_argument")
        val (_, found) = Clustering.kMeansLog(durations, groups ?: Clustering.suggestK(durations))
        return Answer(found.filter { it.count > 0 }.map { mapOf("center" to it.center, "sd" to it.sd, "count" to it.count, "low" to it.min, "high" to it.max) })
    }

    private fun key(p: SyntheticProtocol) = p.name.lowercase()

    private fun protocol(a: Map<String, Any?>): SyntheticProtocol {
        val name = a.text("protocol").orEmpty()
        return SyntheticProtocol.entries.firstOrNull { key(it) == name.lowercase() }
            ?: throw RefusedException("Unknown protocol \"$name\": choose among ${SyntheticProtocol.entries.joinToString { key(it) }}", "bad_argument")
    }

    private fun protocols() = Answer(
        SyntheticProtocol.entries.map { p ->
            mapOf(
                "key" to key(p), "title" to p.title, "coding" to p.coding, "time_unit" to p.timeUnit,
                "fields" to p.fields.map { mapOf("name" to it.name, "bits" to it.bits, "unit" to it.unit, "low" to it.min, "high" to it.max, "default" to it.default) },
            )
        },
    )

    private fun synthesize(a: Map<String, Any?>): Answer {
        val p = protocol(a)
        val given = a.obj("values").orEmpty()
        val unknown = given.keys - p.fields.map { it.name }.toSet()
        if (unknown.isNotEmpty()) throw RefusedException("No field named ${unknown.joinToString()}: this protocol has ${p.fields.joinToString { it.name }}", "bad_argument")
        val values = p.fields.map { f ->
            val v = given.number(f.name) ?: f.default
            if (v < f.min || v > f.max) throw RefusedException("${f.name} must be between ${f.min} and ${f.max} ${f.unit}".trim(), "bad_argument")
            v
        }
        val channel = PulseChannel(a.number("jitter") ?: 15.0, a.number("clock_error") ?: 0.0, a.number("glitches") ?: 0.0, a.flag("noise"))
        return Answer(null, Frames.bytes(signed(channel.apply(p.transmit(values), Random((a["seed"] as? Number)?.toLong() ?: 1L)))))
    }

    private fun decode(p: SyntheticProtocol, pulses: List<Pulse>) = Answer(
        p.receive(pulses).map { d ->
            mapOf("valid" to d.valid, "values" to p.fields.map { it.name }.zip(d.values).toMap(), "bits" to d.bits, "start" to d.startPulse)
        },
    )

    private fun signed(pulses: List<Pulse>) = DoubleArray(pulses.size) { if (pulses[it].high) pulses[it].micros else -pulses[it].micros }
    private fun pulses(durations: DoubleArray) = durations.filter { it != 0.0 && it.isFinite() }.map { Pulse(it > 0, abs(it)) }
}
