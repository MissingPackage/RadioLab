package app.radiolab.core.flipper

import app.radiolab.core.Tr

/** Contents of `PB.Main` used by this app, with their field number. */
object RpcTag {
    const val EMPTY = 4
    const val PING = 5
    const val PONG = 6
    const val LIST = 7
    const val LIST_ANSWER = 8
    const val READ = 9
    const val READ_ANSWER = 10
    const val WRITE = 11
    const val DELETE = 12
    const val MAKE_FOLDER = 13
    const val MD5 = 14
    const val MD5_ANSWER = 15
    const val APP_START = 16
    const val APP_LOCK = 17
    const val APP_LOCK_ANSWER = 18
    const val SCREEN_START = 20
    const val SCREEN_STOP = 21
    const val SCREEN_FRAME = 22
    const val INPUT = 23
    const val STAT = 24
    const val STAT_ANSWER = 25
    const val STORAGE_INFO = 28
    const val STORAGE_INFO_ANSWER = 29
    const val RENAME = 30
    const val DEVICE_INFO = 32
    const val DEVICE_INFO_ANSWER = 33
    const val DATE = 35
    const val DATE_ANSWER = 36
    const val ALERT = 38
    const val VERSION = 39
    const val VERSION_ANSWER = 40
    const val POWER = 44
    const val POWER_ANSWER = 45
    const val APP_EXIT = 47
    const val APP_STATE = 58
    const val APP_ERROR = 63
    const val APP_ERROR_ANSWER = 64
}

/** One `PB.Main`. [body] is the message inside it, still encoded. */
class RpcMessage(val id: Long, val status: Int, val hasNext: Boolean, val tag: Int, val body: ByteArray) {
    val fields: ProtoFields by lazy { ProtoFields.read(body) }

    /** With its length in front, as it travels. */
    fun encode(): ByteArray {
        val m = ProtoWriter().number(1, id).number(2, status).flag(3, hasNext).bytes(tag, body).toByteArray()
        return ProtoWriter().varint(m.size.toLong()).toByteArray() + m
    }

    companion object {
        private val HEADER = setOf(1, 2, 3)

        fun decode(data: ByteArray): RpcMessage {
            val f = ProtoFields.read(data)
            val tag = f.numbers.lastOrNull { it !in HEADER } ?: 0
            return RpcMessage(f.number(1), f.int(2), f.flag(3), tag, if (tag == 0) ByteArray(0) else f.bytes(tag) ?: ByteArray(0))
        }
    }
}

/** Rebuilds the messages from the pieces in which Bluetooth delivers them. */
class RpcAssembler(private val limit: Int = 1 shl 20) {
    private var held = ByteArray(0)

    fun feed(piece: ByteArray): List<RpcMessage> {
        held += piece
        val out = ArrayList<RpcMessage>()
        var at = 0
        while (true) {
            var size = 0L
            var i = at
            var complete = false
            while (i < held.size && i - at < 5) {
                val b = held[i].toInt()
                size = size or ((b and 0x7F).toLong() shl (7 * (i - at)))
                i++
                if (b and 0x80 == 0) { complete = true; break }
            }
            if (!complete) {
                if (i - at >= 5) throw ProtoException("The stream is out of step")
                break
            }
            if (size > limit) throw ProtoException("A message of $size bytes is announced")
            if (held.size - i < size) break
            out += RpcMessage.decode(held.copyOfRange(i, i + size.toInt()))
            at = i + size.toInt()
        }
        held = held.copyOfRange(at, held.size)
        return out
    }
}

/** Answers of the Flipper other than "done", from `CommandStatus`. */
enum class RpcProblem(val number: Int, val code: String, message: Tr) {
    UNKNOWN(1, "error", Tr("Il Flipper segnala un errore sconosciuto", "The Flipper reports an unknown error")),
    DECODE(2, "protocol", Tr("Il Flipper non è riuscito a leggere la richiesta", "The Flipper could not read the request")),
    NOT_IMPLEMENTED(3, "not_supported", Tr("Questo firmware non conosce la richiesta", "This firmware does not know the request")),
    BUSY(4, "busy", Tr("Il Flipper è occupato", "The Flipper is busy")),
    NOT_READY(5, "no_card", Tr("La memoria non è pronta: la microSD è inserita?", "The storage is not ready: is the microSD card inserted?")),
    EXISTS(6, "exists", Tr("Il file o la cartella esiste già", "The file or folder already exists")),
    MISSING(7, "not_found", Tr("Il file o la cartella non esiste", "The file or folder does not exist")),
    BAD_REQUEST(8, "bad_argument", Tr("La memoria non accetta la richiesta", "The storage does not accept the request")),
    DENIED(9, "denied", Tr("Il Flipper nega l'accesso", "The Flipper denies access")),
    BAD_NAME(10, "bad_name", Tr("Il nome non è valido: sono accettati solo caratteri ASCII", "The name is not valid: only ASCII characters are accepted")),
    INTERNAL(11, "storage", Tr("La memoria segnala un errore interno", "The storage reports an internal error")),
    STORAGE_NOT_IMPLEMENTED(12, "not_supported", Tr("La memoria non permette la richiesta", "The storage does not support the request")),
    ALREADY_OPEN(13, "in_use", Tr("Il file è in uso sul Flipper", "The file is in use on the Flipper")),
    INTERRUPTED(14, "interrupted", Tr("Il trasferimento è stato interrotto da un'altra richiesta", "The transfer was interrupted by another request")),
    BAD_PARAMETERS(15, "bad_argument", Tr("Un parametro manca o non è valido", "A parameter is missing or not valid")),
    APP_CANNOT_START(16, "cannot_start", Tr("L'app non è riuscita ad avviarsi", "The app could not start")),
    APP_RUNNING(17, "busy", Tr("Sul Flipper è aperta un'altra app: prima chiudila", "Another app is running on the Flipper: close it first")),
    NOT_EMPTY(18, "not_empty", Tr("La cartella non è vuota", "The folder is not empty")),
    SCREEN_BUSY(19, "busy", Tr("Lo schermo del Flipper viene già mostrato altrove", "The screen of the Flipper is already being shown elsewhere")),
    APP_NOT_RUNNING(21, "not_running", Tr("Non è aperta nessuna app che accetta comandi", "No app that accepts commands is running")),
    APP_FAILED(22, "app_failed", Tr("L'app non è riuscita a eseguire il comando", "The app could not carry out the command"));

    val message: String by message

    companion object {
        fun of(number: Int) = entries.firstOrNull { it.number == number }
    }
}

/** A request that the Flipper did not carry out, or that never reached it. */
class FlipperException(message: String, val code: String, val problem: RpcProblem? = null) : Exception(message)
