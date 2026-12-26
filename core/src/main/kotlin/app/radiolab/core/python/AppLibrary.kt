package app.radiolab.core.python

/** What a program gets back from a function of the app. */
class Answer(val value: Any?, val blob: ByteArray = Frame.EMPTY)

/** A refusal with a stable [code] and a message for the author of the program. */
class RefusedException(message: String, val code: String = "error") : Exception(message)

/**
 * Functions of the app that Python programs can call. Each call has a thread of its own, which is
 * interrupted when the user stops the program.
 */
interface AppLibrary {
    /** [progress] tells the program how far a long operation is: done, total. */
    fun call(name: String, arguments: Map<String, Any?>, blob: ByteArray, progress: (Long, Long) -> Unit = { _, _ -> }): Answer

    /** true while a call waits for the user, whose time does not count for the limit of the program. */
    val waitingForUser: Boolean get() = false

    /** The program that opened connections and streams is gone. Returns at once: what takes time goes on by itself. */
    fun release() {}
}
