package app.radiolab.core.devices

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.ble.AdParser
import app.radiolab.core.ble.BleConnection
import app.radiolab.core.ble.Bytes
import app.radiolab.core.ble.KnownUuids
import app.radiolab.core.ble.LinkException
import app.radiolab.core.flipper.FlipperClient
import app.radiolab.core.flipper.FlipperException
import app.radiolab.core.flipper.FlipperFile
import app.radiolab.core.flipper.FlipperHub
import app.radiolab.core.flipper.Progress
import app.radiolab.core.python.Answer
import app.radiolab.core.python.AppFunctions
import app.radiolab.core.python.AppLibrary
import app.radiolab.core.python.RefusedException
import app.radiolab.core.python.flag
import app.radiolab.core.python.int
import app.radiolab.core.python.number
import app.radiolab.core.python.obj
import app.radiolab.core.python.text
import java.util.concurrent.atomic.AtomicInteger

/**
 * What Python programs can do with Bluetooth, with the user's Flippers and with the archive.
 *
 * Listening needs no permission. Devices registered by the user can be connected to directly; any
 * other one, and anything that changes a device, needs a yes from the user on the screen. The yes
 * lasts until the program ends, except for replacing and deleting files, asked every time.
 */
class DeviceFunctions(
    private val radio: LabRadio,
    private val gate: UserGate,
    private val archive: LabArchive,
    private val hub: FlipperHub = FlipperHub(radio),
    private val others: AppLibrary = AppFunctions,
) : AppLibrary {
    private class Link(val connection: BleConnection, val name: String)
    private class Flipper(val client: FlipperClient, val address: String, val name: String, val owner: Any) {
        /** What the program itself has put on the device, which it may change again without asking. */
        val created = HashSet<String>()
    }

    /** What the current program has opened. */
    private class Opened {
        val links = HashMap<Int, Link>()
        val flippers = HashMap<Int, Flipper>()
        val streams = HashMap<Int, RecordStream>()
        val allowed = HashSet<String>()
    }

    private val numbers = AtomicInteger()
    private val asking = AtomicInteger()
    @Volatile private var opened = Opened()

    override val waitingForUser: Boolean get() = asking.get() > 0

    override fun release() {
        val old = opened
        opened = Opened()
        val (links, flippers, streams) = synchronized(old) { Triple(old.links.values.toList(), old.flippers.values.toList(), old.streams.values.toList()) }
        if (links.isEmpty() && flippers.isEmpty() && streams.isEmpty()) return
        Thread({
            streams.forEach { it.end("closed") }
            links.forEach { it.connection.close() }
            flippers.forEach { hub.release(it.address, it.owner) }
        }, "device-release").apply { isDaemon = true }.start()
    }

    override fun call(name: String, arguments: Map<String, Any?>, blob: ByteArray, progress: (Long, Long) -> Unit): Answer = try {
        // Programs read the messages: they must not depend on the language of the app.
        I18n.within(Language.ENGLISH) { run(opened, name, arguments, blob, progress) } ?: others.call(name, arguments, blob, progress)
    } catch (e: LinkException) {
        throw RefusedException(e.message.orEmpty(), e.code)
    } catch (e: FlipperException) {
        throw RefusedException(e.message.orEmpty(), e.code)
    }

    private fun run(o: Opened, name: String, a: Map<String, Any?>, blob: ByteArray, progress: (Long, Long) -> Unit): Answer? {
        val steps = Progress { done, total -> progress(done, total); !Thread.currentThread().isInterrupted }
        return when (name) {
            "devices.list" -> Answer(radio.own.map { mapOf("name" to it.alias, "flipper" to it.flipper, "addresses" to it.addresses) })
            "ble.heard" -> Answer(radio.heard.map(::sight))
            "ble.find" -> find(a.text("name").orEmpty(), a.number("wait") ?: 10.0).let { Answer(mapOf("name" to it.name, "addresses" to it.addresses, "own" to (it.own != null))) }
            "ble.select" -> Answer(choose(a.flag("flipper")))
            "ble.listen" -> Answer(listen(o, a["addresses"] as? List<*>))
            "ble.next" -> next(o, a)
            "ble.stop" -> { synchronized(o) { o.streams.remove(a.int("stream")) }?.end("closed"); Answer(null) }
            "ble.connect" -> Answer(connect(o, a))
            "ble.read" -> Answer(null, link(o, a).connection.read(characteristic(o, a)))
            "ble.write" -> { write(o, a, blob); Answer(null) }
            "ble.subscribe" -> Answer(subscribe(o, a))
            "ble.rssi" -> Answer(link(o, a).connection.rssi())
            "ble.disconnect" -> { synchronized(o) { o.links.remove(a.int("connection")) }?.connection?.close(); Answer(null) }

            "flipper.connect" -> Answer(connectFlipper(o, a))
            "flipper.disconnect" -> { synchronized(o) { o.flippers.remove(a.int("flipper")) }?.let { hub.release(it.address, it.owner) }; Answer(null) }
            "flipper.ping" -> Answer(null, flipper(o, a).client.ping(blob))
            "flipper.version" -> Answer(flipper(o, a).client.version().toList())
            "flipper.info" -> Answer(flipper(o, a).client.info())
            "flipper.power" -> Answer(flipper(o, a).client.power())
            "flipper.alert" -> { flipper(o, a).client.alert(); Answer(null) }
            "flipper.space" -> flipper(o, a).client.space(path(a)).let { Answer(mapOf("total" to it.total, "free" to it.free)) }
            "flipper.list" -> Answer(flipper(o, a).client.list(path(a)).map(::file))
            "flipper.stat" -> Answer(flipper(o, a).client.stat(path(a))?.let(::file))
            "flipper.md5" -> Answer(flipper(o, a).client.md5(path(a)))
            "flipper.read" -> Answer(null, flipper(o, a).client.read(path(a), progress = steps))
            "flipper.write" -> { writeFile(o, flipper(o, a), path(a), blob, a.flag("overwrite"), steps); Answer(null) }
            "flipper.folder" -> {
                val f = flipper(o, a)
                if (f.client.stat(path(a))?.folder != true) {
                    allow(o, AccessKind.CREATE, f.name, f.address, path(a))
                    f.client.makeFolders(path(a))
                    f.created += path(a)
                }
                Answer(null)
            }
            "flipper.delete" -> { delete(o, flipper(o, a), path(a), a.flag("recursive")); Answer(null) }
            "flipper.rename" -> { rename(o, flipper(o, a), path(a), path(a, "to")); Answer(null) }
            "flipper.start" -> {
                val f = flipper(o, a)
                val app = a.text("app").orEmpty()
                val given = a.text("arguments").orEmpty()
                allow(o, AccessKind.START, f.name, f.address, "$app $given".trim())
                f.client.startApp(app, given)
                Answer(null)
            }
            "flipper.running" -> Answer(flipper(o, a).client.appIsRunning())

            "archive.list" -> Answer(archive.all.map { saved(it) - "csv" - "parameters" })
            "archive.load" -> Answer(saved(archive.all.firstOrNull { it.id == a.text("id") } ?: throw RefusedException("Nothing in the archive is called \"${a.text("id")}\"", "not_found")))
            "archive.save" -> {
                archive.save(a.text("title").orEmpty(), a.text("summary").orEmpty(), a.flag("measured"), a.obj("parameters").orEmpty(), blob.toString(Charsets.UTF_8))
                Answer(null)
            }
            else -> null
        }
    }

    // Asking the user

    private fun <T> ask(question: () -> T): T {
        asking.incrementAndGet()
        try {
            return question()
        } finally {
            asking.decrementAndGet()
        }
    }

    private fun allow(o: Opened, kind: AccessKind, device: String, address: String, detail: String) {
        val lasting = when (kind) {
            AccessKind.CONNECT, AccessKind.WRITE, AccessKind.CREATE -> "$kind $address"
            AccessKind.START -> "$kind $address $detail"
            AccessKind.REPLACE, AccessKind.DELETE -> null
        }
        // One question at a time: two calls that need the same yes must not ask twice.
        synchronized(o.allowed) {
            if (lasting != null && lasting in o.allowed) return
            if (!ask { gate.allow(AccessRequest(kind, device, address, detail)) }) throw RefusedException("The user did not allow it", "not_allowed")
            if (lasting != null) o.allowed += lasting
        }
    }

    private fun choose(flippersOnly: Boolean): Map<String, Any?> {
        // The list on the screen fills up while the phone listens.
        val address = radio.listen({}, {}).use { ask { gate.choose(flippersOnly) } } ?: throw RefusedException("No device was chosen", "not_allowed")
        return mapOf("name" to nameOf(address), "address" to address)
    }

    // Finding devices

    private class Target(val name: String, val addresses: List<String>, val own: OwnDevice?)

    private fun nameOf(address: String): String =
        radio.own.firstOrNull { address in it.addresses }?.alias ?: radio.heard.firstOrNull { it.address == address }?.name ?: address

    private fun known(name: String): Target? {
        val wanted = name.trim()
        if (ADDRESS.matches(wanted)) {
            val address = wanted.uppercase()
            val own = radio.own.firstOrNull { address in it.addresses }
            return Target(own?.alias ?: nameOf(address), listOf(address), own)
        }
        radio.own.firstOrNull { it.alias.equals(wanted, true) }?.let { return Target(it.alias, it.addresses, it) }
        val now = System.currentTimeMillis()
        val same = radio.heard.filter { it.name.equals(wanted, true) }.sortedByDescending { it.timeMillis }
        // A device that changes its random address leaves the old one behind, silent.
        val live = same.filter { now - it.timeMillis < LIVE }.ifEmpty { same.take(1) }
        if (live.size > 1) throw RefusedException("Several devices are called \"$wanted\": use one of the addresses ${live.joinToString { it.address }}", "ambiguous")
        return live.firstOrNull()?.let { d -> Target(d.name ?: d.address, listOf(d.address), radio.own.firstOrNull { d.address in it.addresses }) }
    }

    /** The device with this name or address; waits until it is heard, if its name is not known yet. */
    private fun find(name: String, waitSeconds: Double): Target {
        if (name.isBlank()) throw RefusedException("The name of a device is needed", "bad_argument")
        return known(name) ?: listening(waitSeconds) { known(name) }
            ?: throw RefusedException("No device called \"$name\" was heard in ${waitSeconds.toInt()} seconds", LinkException.NOT_FOUND)
    }

    private fun <T : Any> listening(seconds: Double, found: () -> T?): T? {
        val s = RecordStream(1000)
        s.owns(radio.listen({ s.offer(null) }, s::end))
        try {
            val limit = System.nanoTime() + (seconds * 1e9).toLong()
            while (System.nanoTime() < limit) {
                found()?.let { return it }
                s.next(1000, 200).ended?.let { throw LinkException("Listening stopped: $it", LinkException.NOT_READY) }
            }
            return found()
        } finally {
            s.end("closed")
        }
    }

    private fun sight(p: Advertisement): Map<String, Any?> {
        val own = radio.own.firstOrNull { p.address in it.addresses }
        return mapOf(
            "address" to p.address, "name" to (own?.alias ?: p.name), "rssi" to p.rssi, "time" to p.timeMillis / 1000.0, "connectable" to p.connectable,
            "own" to (own != null), "services" to AdParser.parse(p.raw).services.map { it.uuid }, "data" to Bytes.hex(p.raw, ""),
        )
    }

    // Listening

    private fun open(o: Opened, s: RecordStream): Int {
        val id = numbers.incrementAndGet()
        synchronized(o) { o.streams[id] = s }
        return id
    }

    private fun listen(o: Opened, addresses: List<*>?): Int {
        val only = addresses?.map { it.toString().uppercase() }?.toSet()
        val s = RecordStream()
        s.owns(radio.listen({ p -> if (only == null || p.address in only) s.offer(listOf(p.timeMillis / 1000.0, p.address, p.name, p.rssi, Bytes.hex(p.raw, ""))) }, s::end))
        return open(o, s)
    }

    private fun next(o: Opened, a: Map<String, Any?>): Answer {
        val s = synchronized(o) { o.streams[a.int("stream")] } ?: return Answer(mapOf("records" to emptyList<Any>(), "lost" to 0, "ended" to "closed"))
        val b = s.next(a.int("max") ?: 1000, ((a.number("wait") ?: 1.0) * 1000).toLong().coerceIn(0, 60_000))
        return Answer(mapOf("records" to b.records, "lost" to b.lost, "ended" to b.ended))
    }

    // Connections

    private fun connect(o: Opened, a: Map<String, Any?>): Map<String, Any?> {
        val wait = a.number("timeout") ?: 20.0
        val t = find(a.text("name").orEmpty(), wait)
        val address = present(t, wait)
        if (t.own == null) allow(o, AccessKind.CONNECT, t.name, address, "")
        val c = radio.connect(address, a.flag("pair"), wait.toInt().coerceAtLeast(5))
        val id = numbers.incrementAndGet()
        synchronized(o) { o.links[id] = Link(c, t.name) }
        if (o !== opened) c.close() // The program ended in the meantime.
        return mapOf(
            "connection" to id, "name" to t.name, "address" to address, "mtu" to c.mtu,
            "characteristics" to c.characteristics.map {
                mapOf(
                    "id" to it.id, "service" to it.service, "uuid" to it.uuid, "name" to KnownUuids.describe(it.uuid), "service_name" to KnownUuids.describe(it.service),
                    "read" to it.read, "write" to it.write, "write_without_response" to it.writeWithoutResponse, "notify" to it.notify, "indicate" to it.indicate,
                )
            },
        )
    }

    /** Which address the device is using now: a Flipper has one for each way of transmitting. */
    private fun present(t: Target, waitSeconds: Double): String {
        fun live() = radio.heard.filter { it.address in t.addresses && System.currentTimeMillis() - it.timeMillis < LIVE }.sortedWith(compareBy({ !it.connectable }, { -it.timeMillis })).firstOrNull()
        val p = live() ?: listening(waitSeconds) { live() }
            ?: throw LinkException("${t.name} was not heard in ${waitSeconds.toInt()} seconds: is it on, near, and not connected to something else?", LinkException.NOT_FOUND)
        return p.address
    }

    private fun link(o: Opened, a: Map<String, Any?>): Link =
        synchronized(o) { o.links[a.int("connection")] } ?: throw LinkException("This connection is closed", LinkException.LOST)

    private fun characteristic(o: Opened, a: Map<String, Any?>): Int {
        val c = link(o, a).connection
        return c.characteristics.firstOrNull { it.id == a.int("characteristic") }?.id ?: throw RefusedException("The device has no such characteristic", "bad_argument")
    }

    private fun write(o: Opened, a: Map<String, Any?>, data: ByteArray) {
        val l = link(o, a)
        val c = l.connection.characteristics.first { it.id == characteristic(o, a) }
        if (!c.write && !c.writeWithoutResponse) throw RefusedException("This characteristic cannot be written", "not_supported")
        allow(o, AccessKind.WRITE, l.name, l.connection.address, KnownUuids.describe(c.uuid) ?: c.uuid)
        l.connection.write(c.id, data, response = if (a["response"] == null) c.write else a.flag("response"))
    }

    private fun subscribe(o: Opened, a: Map<String, Any?>): Int {
        val c = link(o, a).connection
        val id = characteristic(o, a)
        val s = RecordStream()
        c.subscribe(id) { data, time -> s.offer(listOf(time / 1000.0, Bytes.hex(data, ""))) }
        c.onClosed(s::end)
        s.owns { if (c.open) try { c.subscribe(id, null) } catch (_: LinkException) { } }
        return open(o, s)
    }

    // Flipper

    private fun connectFlipper(o: Opened, a: Map<String, Any?>): Map<String, Any?> {
        val wait = a.number("timeout") ?: 20.0
        val name = a.text("name") ?: radio.own.filter { it.flipper }.let { own ->
            own.singleOrNull()?.alias ?: choose(flippersOnly = true)["address"].toString()
        }
        val t = find(name, wait)
        val address = t.addresses.firstOrNull(hub::isOpen) ?: present(t, wait)
        if (t.own == null) allow(o, AccessKind.CONNECT, t.name, address, "")
        val id = numbers.incrementAndGet()
        val owner = Any()
        // Pairing may need the user to type the code shown by the Flipper.
        val f = Flipper(ask { hub.acquire(address, owner) }, address, t.name, owner)
        synchronized(o) { o.flippers[id] = f }
        if (o !== opened) hub.release(address, owner)
        return mapOf("flipper" to id, "name" to t.name, "address" to address)
    }

    private fun flipper(o: Opened, a: Map<String, Any?>): Flipper =
        synchronized(o) { o.flippers[a.int("flipper")] } ?: throw LinkException("This connection is closed", LinkException.LOST)

    private fun file(f: FlipperFile) = mapOf("name" to f.name, "folder" to f.folder, "size" to f.size)

    private fun path(a: Map<String, Any?>, key: String = "path"): String {
        val p = a.text(key).orEmpty().trimEnd('/')
        if (!p.startsWith("/") || p.split('/').any { it == ".." || it == "." }) throw RefusedException("\"$p\" is not a full path: it must start with /ext or /int", "bad_argument")
        return p
    }

    private fun own(f: Flipper, path: String) = f.created.any { path == it || path.startsWith("$it/") }

    private fun writeFile(o: Opened, f: Flipper, path: String, data: ByteArray, overwrite: Boolean, steps: Progress) {
        val before = f.client.stat(path)
        if (before?.folder == true) throw RefusedException("$path is a folder", "bad_argument")
        if (before != null && !own(f, path)) {
            if (!overwrite) throw RefusedException("$path already exists: pass overwrite=True to replace it", "exists")
            allow(o, AccessKind.REPLACE, f.name, f.address, path)
        } else allow(o, AccessKind.CREATE, f.name, f.address, path)
        f.client.write(path, data, steps)
        if (before == null) f.created += path
    }

    private fun delete(o: Opened, f: Flipper, path: String, recursive: Boolean) {
        if (path.count { it == '/' } < 2) throw RefusedException("A whole storage cannot be deleted from a program", "bad_argument")
        f.client.stat(path) ?: throw RefusedException("$path does not exist", "not_found")
        if (!own(f, path)) allow(o, AccessKind.DELETE, f.name, f.address, path)
        f.client.delete(path, recursive)
        f.created.removeAll { it == path || it.startsWith("$path/") }
    }

    private fun rename(o: Opened, f: Flipper, from: String, to: String) {
        if (f.client.stat(to) != null) throw RefusedException("$to already exists", "exists")
        if (!own(f, from)) allow(o, AccessKind.REPLACE, f.name, f.address, "$from → $to") else allow(o, AccessKind.CREATE, f.name, f.address, to)
        f.client.rename(from, to)
        if (f.created.remove(from)) f.created += to
    }

    private fun saved(d: SavedData) = mapOf(
        "id" to d.id, "kind" to d.kind, "title" to d.title, "summary" to d.summary, "time" to d.createdMillis / 1000.0, "measured" to d.measured,
        "parameters" to d.parameters, "csv" to d.csv,
    )

    private companion object {
        val ADDRESS = Regex("([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}")

        /** A device heard less than this many milliseconds ago is taken as present. */
        const val LIVE = 15_000L
    }
}
