package app.radiolab.ui.devices

import app.radiolab.core.devices.AccessRequest
import app.radiolab.core.devices.UserGate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.locks.ReentrantLock
import kotlinx.coroutines.flow.MutableStateFlow

/** Brings the questions of a program to the screen, one at a time, and the answers back to it. */
class ProgramGate : UserGate {
    sealed interface Question
    class Allow(val request: AccessRequest, val answer: (Boolean) -> Unit) : Question
    class Choose(val flippersOnly: Boolean, val answer: (String?) -> Unit) : Question

    val question = MutableStateFlow<Question?>(null)
    private val turn = ReentrantLock()

    private fun <T> ask(build: ((T) -> Unit) -> Question): T {
        turn.lockInterruptibly()
        try {
            val answer = CompletableFuture<T>()
            question.value = build { answer.complete(it) }
            // Stopping the program interrupts the wait, and the question disappears.
            return answer.get()
        } finally {
            question.value = null
            turn.unlock()
        }
    }

    override fun allow(request: AccessRequest): Boolean = ask { Allow(request, it) }
    override fun choose(flippersOnly: Boolean): String? = ask { Choose(flippersOnly, it) }
}
