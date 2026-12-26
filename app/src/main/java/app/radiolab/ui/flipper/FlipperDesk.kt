package app.radiolab.ui.flipper

import app.radiolab.core.Export
import app.radiolab.core.Json
import app.radiolab.core.ble.LinkException
import app.radiolab.core.devices.DeviceFinder
import app.radiolab.core.devices.DeviceTarget
import app.radiolab.core.devices.LabRadio
import app.radiolab.core.devices.UserGate
import app.radiolab.core.flipper.Delivery
import app.radiolab.core.flipper.FlipperClient
import app.radiolab.core.flipper.FlipperException
import app.radiolab.core.flipper.FlipperFile
import app.radiolab.core.flipper.FlipperHub
import app.radiolab.core.flipper.FlipperKey
import app.radiolab.core.flipper.FlipperScripts
import app.radiolab.core.flipper.Launch
import app.radiolab.core.flipper.Progress
import app.radiolab.core.flipper.ScreenFrame
import app.radiolab.core.flipper.StorageSpace
import app.radiolab.core.python.RefusedException
import app.radiolab.core.tr
import app.radiolab.ui.Preferences
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

/** [about] is the firmware and the battery, as the Flipper reported them when the connection opened. */
class DeskLink(val open: Boolean = false, val name: String = "", val address: String = "", val about: String = "")

/** What the desk is doing now. [total] is 0 when the size of the work is not known. */
class DeskTask(val label: String, val done: Long = 0, val total: Long = 0)

/** [code] is one of those of [LinkException] and [FlipperException]. */
class DeskError(val text: String, val code: String)

/** The last script the user asked to run. */
class DeskLaunch(val path: String, val outcome: Launch, val timeMillis: Long, /** The Flipper says that an app is still open. */ val open: Boolean)

class DeskFolder(val path: String = ROOT, /** null until it is read. */ val entries: List<FlipperFile>? = null, val space: StorageSpace? = null) {
    val parent: String? get() = path.takeIf { it != ROOT }?.substringBeforeLast('/')

    companion object { const val ROOT = "/ext" }
}

/** Something about to be lost on the Flipper: it waits for a yes. */
class DeskQuestion(val path: String, val proceed: () -> Unit)

class OutgoingFile(val path: String, val content: ByteArray)

/**
 * What the screens do with a Flipper: scripts, files and its display. Everything runs on one
 * thread, a task at a time, and starts from an action of the user. The connection is opened by
 * the first task and lasts until the user closes it.
 */
class FlipperDesk(private val radio: LabRadio, private val hub: FlipperHub, private val gate: UserGate, private val preferences: Preferences) {
    val link = MutableStateFlow(DeskLink())
    val task = MutableStateFlow<DeskTask?>(null)
    val error = MutableStateFlow<DeskError?>(null)
    val question = MutableStateFlow<DeskQuestion?>(null)
    val launch = MutableStateFlow<DeskLaunch?>(null)
    val folder = MutableStateFlow(DeskFolder())

    /** Latest picture of the display, null while it is not being followed. */
    val frame = MutableStateFlow<ScreenFrame?>(null)

    /** Checksum of the files on the Flipper that were looked at, null if there is no file. */
    val copies = MutableStateFlow(emptyMap<String, String?>())

    private val finder = DeviceFinder(radio)
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "flipper-desk").apply { isDaemon = true } }
    private val owner = Any()
    private var client: FlipperClient? = null
    private var running: Future<*>? = null
    @Volatile private var cancelled = false

    /** During a transfer: the Flipper must be told that no more data will come, so its thread is not interrupted. */
    @Volatile private var moving = false
    private var wanted = false
    private var visible = true
    @Volatile private var watching = false

    init {
        // Programs share the connections: any of them may have closed, not only this one.
        hub.onChange = { worker.execute(::checkLink) }
    }

    // Tasks

    private fun act(label: String, connect: Boolean = true, block: (FlipperClient?) -> Unit) {
        if (task.value != null) return
        task.value = DeskTask(label)
        error.value = null
        cancelled = false
        running = worker.submit {
            try {
                val c = if (connect) client() else client
                task.value = DeskTask(label)
                block(c)
            } catch (_: InterruptedException) {
                // Cancelled by the user.
            } catch (e: LinkException) {
                fail(e.message, e.code)
            } catch (e: FlipperException) {
                fail(e.message, e.code)
            } catch (e: RefusedException) {
                fail(e.message, e.code)
            } catch (e: Exception) {
                fail(e.message ?: e.javaClass.simpleName, "error")
            } finally {
                moving = false
                checkLink()
                task.value = null
            }
        }
    }

    private fun work(label: String, block: (FlipperClient) -> Unit) = act(label) { block(it!!) }

    private fun fail(text: String?, code: String) {
        if (!cancelled) error.value = DeskError(text.orEmpty(), code)
    }

    fun cancel() {
        cancelled = true
        if (!moving) running?.cancel(true)
    }

    private fun steps(label: String) = Progress { done, total ->
        task.value = DeskTask(label, done, total)
        !cancelled
    }

    private fun <T> transfer(block: () -> T): T {
        moving = true
        try {
            return block()
        } finally {
            moving = false
        }
    }

    // Connection

    private fun client(): FlipperClient {
        client?.takeIf { it.open }?.let { return it }
        checkLink()
        val last = preferences.get(LAST)
        val mine = radio.own.filter { it.flipper }
        val own = mine.firstOrNull { last in it.addresses } ?: mine.singleOrNull()
        val target = when {
            own != null -> DeviceTarget(own.alias, own.addresses, own)
            last != null -> DeviceTarget(finder.nameOf(last).takeIf { it != last } ?: preferences.get(LAST_NAME) ?: last, listOf(last), null)
            else -> {
                task.value = DeskTask(tr("Cerco i Flipper vicini…", "Looking for nearby Flippers…"))
                val address = radio.listen({}, {}).use { gate.choose(true) } ?: throw InterruptedException()
                DeviceTarget(finder.nameOf(address), listOf(address), null)
            }
        }
        task.value = DeskTask(tr("Cerco ${target.name}…", "Looking for ${target.name}…"))
        val address = target.addresses.firstOrNull(hub::isOpen) ?: finder.present(target, WAIT)
        task.value = DeskTask(tr("Mi collego a ${target.name}…", "Connecting to ${target.name}…"))
        val c = hub.acquire(address, owner)
        try {
            preferences.set(LAST, address)
            preferences.set(LAST_NAME, target.name)
            client = c
            c.onScreen = { if (watching) frame.value = it }
            val battery = c.power()["charge_level"]
            val firmware = c.info()["firmware_version"]
            link.value = DeskLink(true, target.name, address, listOfNotNull(firmware?.let { "firmware $it" }, battery?.let { tr("batteria $it%", "battery $it%") }).joinToString(", "))
            if (watching) c.showScreen()
            return c
        } catch (e: Exception) {
            close(address)
            throw e
        }
    }

    private fun checkLink() {
        val c = client ?: return
        if (!c.open) close(link.value.address)
    }

    private fun close(address: String) {
        client = null
        hub.release(address, owner)
        link.value = DeskLink()
        frame.value = null
        copies.value = emptyMap()
        folder.value = DeskFolder(folder.value.path)
        launch.value = launch.value?.let { DeskLaunch(it.path, it.outcome, it.timeMillis, false) }
    }

    fun connect() = work(tr("Mi collego…", "Connecting…")) {}

    fun disconnect() = act(tr("Chiudo il collegamento…", "Closing the connection…"), connect = false) {
        val address = link.value.address
        if (watching && it != null && it.open) it.hideScreen()
        if (it != null) close(address)
    }

    /** Asks again which Flipper to use. */
    fun change() = act(tr("Cambio Flipper…", "Changing the Flipper…"), connect = false) {
        if (it != null) close(link.value.address)
        val address = radio.listen({}, {}).use { gate.choose(true) } ?: return@act
        preferences.set(LAST, address)
        preferences.set(LAST_NAME, finder.nameOf(address))
        client()
    }

    // Scripts

    private fun known(path: String, md5: String?) { copies.value += path to md5 }

    private fun look(c: FlipperClient, path: String): String? {
        val there = c.stat(path)
        val md5 = if (there == null || there.folder) null else c.md5(path)
        known(path, md5)
        return md5
    }

    /** How the file on the Flipper compares with this text; null if it was not looked at. */
    fun delivery(copies: Map<String, String?>, file: OutgoingFile): Delivery? = when {
        file.path !in copies -> null
        copies[file.path] == null -> Delivery.ABSENT
        copies[file.path] == FlipperClient.md5(file.content) -> Delivery.SAME
        else -> Delivery.DIFFERENT
    }

    /** Looks at what the Flipper has at these paths. */
    fun check(paths: List<String>) = work(tr("Guardo che cosa c'è sul Flipper…", "Looking at what is on the Flipper…")) { c -> paths.forEach { look(c, it) } }

    private fun sent(): Map<String, String> = try {
        Json.parseObject(preferences.get(SENT) ?: "{}").mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    } catch (_: IllegalArgumentException) {
        emptyMap()
    }

    /** Copies the files, asking first if one would replace something that did not come from here. */
    fun upload(files: List<OutgoingFile>, replace: Set<String> = emptySet()) {
        val label = tr("Carico ${files.first().path.substringAfterLast('/')}…", "Uploading ${files.first().path.substringAfterLast('/')}…")
        work(label) { c ->
            for (f in files) {
                val there = look(c, f.path)
                val mine = FlipperClient.md5(f.content)
                if (there == mine) continue
                if (there != null && there != sent()[f.path] && f.path !in replace) {
                    question.value = DeskQuestion(f.path) { upload(files, replace + f.path) }
                    return@work
                }
                transfer { FlipperScripts.send(c, f.path, f.content, steps(label)) }
                known(f.path, mine)
                preferences.set(SENT, Export.json((sent() - f.path + (f.path to mine)).entries.toList().takeLast(REMEMBERED).associate { it.key to it.value }))
            }
            refresh(c)
        }
    }

    /** Runs the first of [files], which must be on the Flipper exactly as they are here. */
    fun run(files: List<OutgoingFile>) = work(tr("Avvio lo script…", "Starting the script…")) { c ->
        val path = files.first().path
        launch.value = null
        for (f in files) {
            val there = look(c, f.path) ?: throw FlipperException(tr("${f.path.substringAfterLast('/')} non è sul Flipper: prima caricalo.", "${f.path.substringAfterLast('/')} is not on the Flipper: upload it first."), "not_found")
            if (there != FlipperClient.md5(f.content)) throw FlipperException(tr("Sul Flipper c'è una versione di ${f.path.substringAfterLast('/')} diversa da questa: prima caricala.", "The Flipper has a version of ${f.path.substringAfterLast('/')} different from this one: upload it first."), "different")
        }
        val outcome = FlipperScripts.run(c, path)
        launch.value = DeskLaunch(path, outcome, System.currentTimeMillis(), outcome == Launch.OPENED)
        if (outcome == Launch.OPENED) follow(launch.value!!)
    }

    /** Notices when the script runner is closed. How the script ended, the Flipper does not say. */
    private fun follow(l: DeskLaunch) {
        worker.schedule({
            val c = client
            if (launch.value !== l || c == null || !c.open) return@schedule
            val open = try { c.appIsRunning() } catch (_: Exception) { return@schedule checkLink() }
            if (open) follow(l) else launch.value = DeskLaunch(l.path, l.outcome, l.timeMillis, false)
        }, FOLLOW_SECONDS, TimeUnit.SECONDS)
    }

    /** Leaves the app open on the Flipper, as pressing its Back key would. */
    fun closeApp() = work(tr("Chiudo l'app sul Flipper…", "Closing the app on the Flipper…")) { c ->
        if (!FlipperScripts.close(c)) throw FlipperException(tr("L'app è ancora aperta: chiudila dal Flipper tenendo premuto Indietro.", "The app is still open: close it on the Flipper by holding Back."), "busy")
        launch.value?.let { launch.value = DeskLaunch(it.path, it.outcome, it.timeMillis, false) }
    }

    // Display

    /** Follows the display while a screen shows it, if the Flipper is connected. */
    fun watch(on: Boolean) {
        wanted = on
        show(wanted && visible)
    }

    /** With the app in the background nobody looks at the display. */
    fun visible(on: Boolean) {
        visible = on
        show(wanted && visible)
    }

    private fun show(on: Boolean) {
        if (watching == on) return
        watching = on
        if (!on) frame.value = null
        worker.execute {
            val c = client?.takeIf { it.open } ?: return@execute
            try {
                if (on) c.showScreen() else c.hideScreen()
            } catch (e: Exception) {
                if (on) fail(e.message, "error")
            }
        }
    }

    /** Ignored during a task: a key arriving much later than the touch would do harm. */
    fun press(key: FlipperKey, long: Boolean = false) {
        if (task.value != null) return
        worker.execute { try { client?.takeIf { it.open }?.press(key, long) } catch (_: Exception) { checkLink() } }
    }

    // Files

    private fun refresh(c: FlipperClient, path: String = folder.value.path) {
        folder.value = DeskFolder(path, c.list(path).sortedWith(compareBy({ !it.folder }, { it.name.lowercase() })), c.space(DeskFolder.ROOT))
    }

    fun open(path: String) = work(tr("Leggo la cartella…", "Reading the folder…")) { refresh(it, path) }

    fun makeFolder(name: String) = work(tr("Creo la cartella…", "Creating the folder…")) { c ->
        c.makeFolder(folder.value.path + "/" + name)
        refresh(c)
    }

    fun rename(name: String, to: String) = work(tr("Rinomino…", "Renaming…")) { c ->
        val target = folder.value.path + "/" + to
        if (c.stat(target) != null) throw FlipperException(tr("Esiste già qualcosa che si chiama $to", "Something called $to already exists"), "exists")
        c.rename(folder.value.path + "/" + name, target)
        copies.value = emptyMap()
        refresh(c)
    }

    fun delete(file: FlipperFile) = work(tr("Elimino ${file.name}…", "Deleting ${file.name}…")) { c ->
        c.delete(folder.value.path + "/" + file.name, recursive = file.folder)
        copies.value = emptyMap()
        refresh(c)
    }

    /** [onRead] receives the whole file, on the thread of the desk. */
    fun read(file: FlipperFile, onRead: (ByteArray) -> Unit) {
        val label = tr("Copio ${file.name}…", "Copying ${file.name}…")
        val path = folder.value.path + "/" + file.name
        work(label) { c -> onRead(transfer { c.read(path, progress = steps(label)) }) }
    }

    /** Puts a file in the folder on the screen. */
    fun write(name: String, content: ByteArray, replace: Boolean = false) {
        val label = tr("Copio $name…", "Copying $name…")
        val path = folder.value.path + "/" + name
        work(label) { c ->
            if (!replace && c.stat(path) != null) {
                question.value = DeskQuestion(path) { write(name, content, replace = true) }
                return@work
            }
            transfer { c.write(path, content, steps(label)) }
            copies.value -= path
            refresh(c)
        }
    }

    fun answer(yes: Boolean) {
        val q = question.value ?: return
        question.value = null
        if (yes) q.proceed()
    }

    private companion object {
        const val LAST = "flipper.address"
        const val LAST_NAME = "flipper.name"

        /** Checksums of what was sent, to recognise a file that was changed on the Flipper since. */
        const val SENT = "flipper.sent"
        const val REMEMBERED = 200
        const val WAIT = 20.0
        const val FOLLOW_SECONDS = 2L
    }
}
