package app.radiolab.core.flipper

import java.io.ByteArrayOutputStream

/** The message is not valid Protocol Buffers. */
class ProtoException(message: String) : Exception(message)

/**
 * The little of Protocol Buffers that the RPC of the Flipper needs: variable-length numbers,
 * strings, bytes and nested messages. Fields with their default value are not written, as in proto3.
 */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun varint(value: Long): ProtoWriter {
        var v = value
        while (v and 0x7F.inv() != 0L) {
            out.write((v.toInt() and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v.toInt())
        return this
    }

    fun number(field: Int, value: Long): ProtoWriter = if (value == 0L) this else varint(field.toLong() shl 3).varint(value)
    fun number(field: Int, value: Int) = number(field, value.toLong())
    fun flag(field: Int, value: Boolean) = number(field, if (value) 1L else 0L)
    fun text(field: Int, value: String) = if (value.isEmpty()) this else bytes(field, value.toByteArray())

    /** Also written when empty: a nested message without fields is different from a missing one. */
    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        varint((field.toLong() shl 3) or 2).varint(value.size.toLong())
        out.write(value, 0, value.size)
        return this
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** The fields of a message, in the order received. Unknown ones do no harm. */
class ProtoFields private constructor(private val fields: List<Pair<Int, Any>>) {
    val numbers: List<Int> get() = fields.map { it.first }

    fun number(field: Int): Long = fields.lastOrNull { it.first == field }?.second as? Long ?: 0L
    fun int(field: Int): Int = number(field).toInt()
    fun flag(field: Int): Boolean = number(field) != 0L
    fun bytes(field: Int): ByteArray? = fields.lastOrNull { it.first == field }?.second as? ByteArray
    fun text(field: Int): String = bytes(field)?.toString(Charsets.UTF_8).orEmpty()
    fun message(field: Int): ProtoFields? = bytes(field)?.let(::read)
    fun messages(field: Int): List<ProtoFields> = fields.filter { it.first == field }.mapNotNull { (it.second as? ByteArray)?.let(::read) }

    companion object {
        fun read(data: ByteArray): ProtoFields {
            val fields = ArrayList<Pair<Int, Any>>()
            val r = Cursor(data)
            while (r.at < data.size) {
                val key = r.varint()
                val field = (key ushr 3).toInt()
                if (field <= 0) throw ProtoException("Field number $field")
                when ((key and 7).toInt()) {
                    0 -> fields += field to r.varint()
                    1 -> fields += field to r.take(8)
                    2 -> {
                        val n = r.varint()
                        if (n < 0 || n > data.size - r.at) throw ProtoException("A field is longer than its message")
                        fields += field to r.take(n.toInt())
                    }
                    5 -> fields += field to r.take(4)
                    else -> throw ProtoException("Unknown type of field")
                }
            }
            return ProtoFields(fields)
        }
    }

    private class Cursor(val data: ByteArray) {
        var at = 0

        fun varint(): Long {
            var v = 0L
            for (shift in 0 until 70 step 7) {
                if (at >= data.size) throw ProtoException("The message ends inside a number")
                val b = data[at++].toInt()
                v = v or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return v
            }
            throw ProtoException("A number is too long")
        }

        fun take(n: Int): ByteArray {
            if (n > data.size - at) throw ProtoException("The message is cut short")
            return data.copyOfRange(at, at + n).also { at += n }
        }
    }
}
