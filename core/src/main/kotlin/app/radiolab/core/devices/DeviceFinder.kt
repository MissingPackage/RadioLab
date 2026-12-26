package app.radiolab.core.devices

import app.radiolab.core.ble.LinkException
import app.radiolab.core.python.RefusedException
import app.radiolab.core.tr

/** A device and the addresses it may be using. [own] is set if the user registered it. */
class DeviceTarget(val name: String, val addresses: List<String>, val own: OwnDevice?)

/** Goes from the name of a device to the address it is using at this moment, listening if needed. */
class DeviceFinder(private val radio: LabRadio) {
    fun nameOf(address: String): String =
        radio.own.firstOrNull { address in it.addresses }?.alias ?: radio.heard.firstOrNull { it.address == address }?.name ?: address

    private fun known(name: String): DeviceTarget? {
        val wanted = name.trim()
        if (ADDRESS.matches(wanted)) {
            val address = wanted.uppercase()
            return DeviceTarget(nameOf(address), listOf(address), radio.own.firstOrNull { address in it.addresses })
        }
        radio.own.firstOrNull { it.alias.equals(wanted, true) }?.let { return DeviceTarget(it.alias, it.addresses, it) }
        val now = System.currentTimeMillis()
        val same = radio.heard.filter { it.name.equals(wanted, true) }.sortedByDescending { it.timeMillis }
        // A device that changes its random address leaves the old one behind, silent.
        val live = same.filter { now - it.timeMillis < LIVE }.ifEmpty { same.take(1) }
        if (live.size > 1) throw RefusedException(live.joinToString { it.address }.let { tr("Più dispositivi si chiamano \"$wanted\": usa uno degli indirizzi $it", "Several devices are called \"$wanted\": use one of the addresses $it") }, "ambiguous")
        return live.firstOrNull()?.let { d -> DeviceTarget(d.name ?: d.address, listOf(d.address), radio.own.firstOrNull { d.address in it.addresses }) }
    }

    /** The device with this name or address; waits until it is heard, if its name is not known yet. */
    fun find(name: String, waitSeconds: Double): DeviceTarget {
        if (name.isBlank()) throw RefusedException(tr("Serve il nome di un dispositivo", "The name of a device is needed"), "bad_argument")
        return known(name) ?: listening(waitSeconds) { known(name) }
            ?: throw RefusedException(tr("In ${waitSeconds.toInt()} secondi non si è sentito nessun dispositivo chiamato \"$name\"", "No device called \"$name\" was heard in ${waitSeconds.toInt()} seconds"), LinkException.NOT_FOUND)
    }

    /** Which address the device is using now: a Flipper has one for each way of transmitting. */
    fun present(t: DeviceTarget, waitSeconds: Double): String {
        fun live(connectable: Boolean = true) = radio.heard.filter { it.address in t.addresses && it.connectable == connectable && System.currentTimeMillis() - it.timeMillis < LIVE }.maxByOrNull { it.timeMillis }
        val p = live() ?: listening(waitSeconds) { live() }
        if (p == null && live(connectable = false) != null) throw LinkException(
            tr("${t.name} trasmette solo annunci a cui non ci si può collegare. Se è un Flipper, chiudi l'app BLE Beacon e accendi il Bluetooth dalle impostazioni.", "${t.name} transmits only advertisements that do not accept connections. If it is a Flipper, close the BLE Beacon app and turn on Bluetooth from the settings."),
            LinkException.NOT_FOUND,
        )
        return p?.address
            ?: throw LinkException(
                tr("${t.name} non si è sentito in ${waitSeconds.toInt()} secondi: è acceso, vicino e non collegato ad altro?", "${t.name} was not heard in ${waitSeconds.toInt()} seconds: is it on, near, and not connected to something else?"),
                LinkException.NOT_FOUND,
            )
    }

    private fun <T : Any> listening(seconds: Double, found: () -> T?): T? {
        val s = RecordStream(1000)
        s.owns(radio.listen({ s.offer(null) }, s::end))
        try {
            val limit = System.nanoTime() + (seconds * 1e9).toLong()
            while (System.nanoTime() < limit) {
                found()?.let { return it }
                s.next(1000, 200).ended?.let { throw LinkException(tr("Ascolto interrotto: $it", "Listening stopped: $it"), LinkException.NOT_READY) }
            }
            return found()
        } finally {
            s.end("closed")
        }
    }

    private companion object {
        val ADDRESS = Regex("([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}")

        /** A device heard less than this many milliseconds ago is taken as present. */
        const val LIVE = 15_000L
    }
}
