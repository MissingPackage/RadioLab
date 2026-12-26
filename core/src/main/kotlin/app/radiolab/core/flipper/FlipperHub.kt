package app.radiolab.core.flipper

import app.radiolab.core.devices.LabRadio
import java.util.concurrent.locks.ReentrantLock

/**
 * The connections to Flippers, one for each: the phone cannot open two to the same device, and
 * programs and screens need it at the same time.
 */
class FlipperHub(private val radio: LabRadio) {
    private class Shared(val client: FlipperClient, val owners: HashSet<Any>)

    private val open = HashMap<String, Shared>()

    /** Held while connecting, which may take minutes if the user has to pair the devices. */
    private val connecting = ReentrantLock()

    /** Told whenever a connection opens or closes. */
    @Volatile var onChange: () -> Unit = {}

    @Synchronized
    fun isOpen(address: String) = open[address]?.client?.open == true

    @Synchronized
    private fun join(address: String, owner: Any): FlipperClient? = open[address]?.takeIf { it.client.open }?.let {
        it.owners += owner
        it.client
    }

    /** Connects, or joins the connection already open. [owner] must later [release] it. */
    fun acquire(address: String, owner: Any, timeoutSeconds: Int = 90): FlipperClient {
        connecting.lockInterruptibly()
        try {
            join(address, owner)?.let { return it }
            val link = radio.connect(address, pair = true, timeoutSeconds = timeoutSeconds)
            val client = try {
                FlipperClient(SerialServicePort(link))
            } catch (e: Exception) {
                link.close()
                throw e
            }
            client.onClosed = { onChange() }
            synchronized(this) { open[address] = Shared(client, hashSetOf(owner)) }
            onChange()
            return client
        } finally {
            connecting.unlock()
        }
    }

    /** The connection closes when nobody uses it any more. */
    fun release(address: String, owner: Any) {
        val last = synchronized(this) {
            val s = open[address] ?: return
            s.owners -= owner
            if (s.owners.isEmpty()) open.remove(address)?.client else null
        }
        last?.close()
        if (last != null) onChange()
    }
}
