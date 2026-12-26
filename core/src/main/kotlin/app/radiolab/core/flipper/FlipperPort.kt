package app.radiolab.core.flipper

import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.LinkException
import app.radiolab.core.tr
import app.radiolab.core.ble.RemoteCharacteristic
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** A stream of bytes to and from the Flipper. */
interface FlipperPort {
    /** Waits until everything has been handed to the radio. */
    fun send(data: ByteArray)

    /** Set once, before the first [send]. */
    fun listen(onData: (ByteArray) -> Unit, onClosed: (String) -> Unit)
    fun close()
}

/**
 * The serial service of the Flipper. Its receive buffer is small: the phone may send as many bytes
 * as the flow control characteristic says and must then stop until a notification renews them.
 * The firmware sends that notification only once the whole credit has been spent, so the last
 * piece must use up exactly what is left, neither more nor less.
 */
class SerialServicePort(private val link: BleConnection, private val waitSeconds: Long = 15) : FlipperPort {
    private val rx = need(RX)
    private val tx = need(TX)
    private val flow = need(FLOW)

    private val lock = ReentrantLock()
    private val renewed = lock.newCondition()
    private var credit = 0
    private var closed: String? = null

    private fun need(uuid: String): RemoteCharacteristic =
        link.find(SERVICE, uuid) ?: throw FlipperException(tr("Questo dispositivo non offre il servizio seriale del Flipper", "This device does not offer the serial service of the Flipper"), "not_a_flipper")

    override fun listen(onData: (ByteArray) -> Unit, onClosed: (String) -> Unit) {
        link.onClosed { reason ->
            lock.withLock {
                closed = reason
                renewed.signalAll()
            }
            onClosed(reason)
        }
        link.subscribe(tx.id) { data, _ -> onData(data) }
        link.subscribe(flow.id) { data, _ -> renew(data) }
        // Notifications start with the first renewal: the initial value has to be read.
        renew(link.read(flow.id))
    }

    private fun renew(data: ByteArray) {
        val n = credit(data) ?: return
        lock.withLock {
            credit = n
            renewed.signalAll()
        }
    }

    override fun send(data: ByteArray) {
        var at = 0
        while (at < data.size) {
            val n = lock.withLock {
                var left = TimeUnit.SECONDS.toNanos(waitSeconds)
                while (credit == 0 && closed == null) {
                    if (left <= 0) throw LinkException(tr("Il Flipper ha smesso di ricevere", "The Flipper has stopped receiving"), LinkException.TIMEOUT)
                    left = renewed.awaitNanos(left)
                }
                closed?.let { throw LinkException(it, LinkException.LOST) }
                minOf(data.size - at, link.mtu - 3, credit).also { credit -= it }
            }
            link.write(rx.id, data.copyOfRange(at, at + n), response = !rx.writeWithoutResponse)
            at += n
        }
    }

    override fun close() = link.close()

    companion object {
        const val SERVICE = "8fe5b3d5-2e7f-4a98-2a48-7acc60fe0000"
        const val TX = "19ed82ae-ed21-4c9d-4145-228e61fe0000"
        const val RX = "19ed82ae-ed21-4c9d-4145-228e62fe0000"
        const val FLOW = "19ed82ae-ed21-4c9d-4145-228e63fe0000"

        /** Four bytes, most significant first. */
        fun credit(data: ByteArray): Int? =
            if (data.size != 4) null else data.fold(0L) { a, b -> (a shl 8) or (b.toLong() and 0xFF) }.takeIf { it <= Int.MAX_VALUE }?.toInt()
    }
}
