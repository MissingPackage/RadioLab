package app.radiolab.core.python

import app.radiolab.core.Export
import app.radiolab.core.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One message: a JSON header and raw bytes, for example the samples of a plot. */
class Frame(val header: Map<String, Any?>, val blob: ByteArray = EMPTY) {
    val type: String get() = header["type"] as? String ?: ""

    companion object {
        val EMPTY = ByteArray(0)
    }
}

/**
 * Messages between the app and the interpreter, on any pair of streams.
 *
 * A frame is the length of the header and that of the bytes, as big-endian 32-bit integers,
 * then the header in UTF-8 and the bytes. The Python side is `radiolab_host/protocol.py`.
 */
class Frames(input: InputStream, output: OutputStream) {
    private val input = DataInputStream(input.buffered(1 shl 16))
    private val output = DataOutputStream(output.buffered(1 shl 16))

    /** null when the other side has closed the channel. */
    fun receive(): Frame? = try {
        val h = input.readInt()
        val b = input.readInt()
        if (h < 0 || h > MAX_HEADER || b < 0 || b > MAX_BLOB) throw IOException("Wrong frame size: $h + $b bytes")
        val header = ByteArray(h).also(input::readFully)
        val blob = if (b == 0) Frame.EMPTY else ByteArray(b).also(input::readFully)
        Frame(Json.parseObject(String(header, Charsets.UTF_8)), blob)
    } catch (_: EOFException) {
        null
    }

    fun send(header: Map<String, Any?>, blob: ByteArray = Frame.EMPTY) {
        val h = Export.json(header).toByteArray(Charsets.UTF_8)
        synchronized(output) {
            output.writeInt(h.size)
            output.writeInt(blob.size)
            output.write(h)
            output.write(blob)
            output.flush()
        }
    }

    companion object {
        private const val MAX_HEADER = 64 shl 20
        private const val MAX_BLOB = 256 shl 20

        /** Reads little-endian 64-bit floats. */
        fun doubles(bytes: ByteArray): DoubleArray =
            DoubleArray(bytes.size / 8).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().get(it) }

        fun bytes(values: DoubleArray): ByteArray =
            ByteArray(values.size * 8).also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().put(values) }
    }
}

// Reading headers written by another program: every field may be missing or of another type.

internal fun Map<String, Any?>.text(key: String) = this[key] as? String
internal fun Map<String, Any?>.number(key: String) = (this[key] as? Number)?.toDouble()
internal fun Map<String, Any?>.int(key: String) = (this[key] as? Number)?.toInt()
internal fun Map<String, Any?>.flag(key: String) = this[key] as? Boolean ?: false

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.obj(key: String) = this[key] as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.objects(key: String): List<Map<String, Any?>> = (this[key] as? List<*>).orEmpty().mapNotNull { it as? Map<String, Any?> }
