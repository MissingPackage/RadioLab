package app.radiolab.core.code

import app.radiolab.core.Export
import app.radiolab.core.Tr
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class WorkspaceProblem(message: Tr) {
    INVALID_NAME(Tr("Il nome non è valido: usa al massimo 80 caratteri, senza / \\ : * ? \" < > | e senza punto iniziale.", "This name is not valid: use at most 80 characters, without / \\ : * ? \" < > | and without a leading dot.")),
    EXISTS(Tr("Esiste già un elemento con questo nome.", "Something with this name already exists.")),
    NOT_FOUND(Tr("L'elemento non esiste più.", "The item no longer exists.")),
    NOT_TEXT(Tr("Questo file non contiene testo e non si può aprire nell'editor.", "This file does not contain text and cannot be opened in the editor.")),
    TOO_LARGE(Tr("Il file è troppo grande.", "The file is too large.")),
    BAD_ARCHIVE(Tr("L'archivio ZIP è danneggiato o contiene percorsi non ammessi: non è stato importato nulla.", "The ZIP archive is damaged or contains forbidden paths: nothing was imported.")),
    STORAGE(Tr("Il telefono non è riuscito a scrivere il file. Controlla lo spazio libero.", "The phone could not write the file. Check the free space."));

    val message: String by message
}

class WorkspaceException(val problem: WorkspaceProblem) : Exception(problem.message)

class ProjectInfo(val name: String, val modifiedMillis: Long, val fileCount: Int)

/** [path] is relative to the project, with `/` as separator. */
class ProjectFile(val path: String, val directory: Boolean, val size: Long, val modifiedMillis: Long) {
    val name: String get() = path.substringAfterLast('/')
    val depth: Int get() = path.count { it == '/' }
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
}

class FileVersion(val savedMillis: Long, val size: Long)

/**
 * Programming projects in the app's private storage: one folder each, with ordinary files.
 *
 * Imported files are only written, never executed. Every path coming from outside is checked, so
 * that a prepared archive cannot write elsewhere.
 */
class Workspace(private val root: File, private val now: () -> Long = System::currentTimeMillis) {
    private val projects = File(root, "projects")
    private val history = File(root, "history")

    fun directory(project: String): File = File(projects, checkName(project))

    fun projects(): List<ProjectInfo> = projects.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.map { d ->
        val files = files(d.name).filter { !it.directory }
        ProjectInfo(d.name, files.maxOfOrNull { it.modifiedMillis } ?: d.lastModified(), files.size)
    }.sortedByDescending { it.modifiedMillis }

    fun exists(project: String) = validName(project) && File(projects, project).isDirectory

    /** Creates a project with the given files, by relative path. */
    fun create(name: String, files: Map<String, String> = emptyMap()): String {
        val clean = checkName(name)
        val d = File(projects, clean)
        if (d.exists()) throw WorkspaceException(WorkspaceProblem.EXISTS)
        writing {
            Files.createDirectories(d.toPath())
            Files.createDirectories(File(d, RESULTS).toPath())
            for ((path, text) in files) {
                val f = resolve(clean, path)
                Files.createDirectories(f.parentFile!!.toPath())
                store(f, text.toByteArray())
            }
        }
        return clean
    }

    /** A free name made from [wanted]: "name", "name 2", "name 3"… */
    fun freeName(wanted: String): String {
        val base = wanted.map { if (it in FORBIDDEN || it < ' ') '_' else it }.joinToString("").trim().trimStart('.').take(70).trim().ifEmpty { "project" }
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { !File(projects, it).exists() }
    }

    fun rename(project: String, name: String): String {
        val from = existing(project)
        val clean = checkName(name)
        if (clean == project) return clean
        val to = File(projects, clean)
        if (to.exists() && !to.canonicalFile.equals(from.canonicalFile)) throw WorkspaceException(WorkspaceProblem.EXISTS)
        writing { Files.move(from.toPath(), to.toPath()) }
        File(history, project).takeIf { it.exists() }?.renameTo(File(history, clean))
        return clean
    }

    fun duplicate(project: String): String {
        val from = existing(project)
        val name = freeName(project)
        writing { copy(from, File(projects, name)) }
        return name
    }

    /** Removes the project with its history: it cannot be undone. */
    fun delete(project: String) {
        remove(existing(project))
        remove(File(history, project))
    }

    // Files

    /** Every file and folder, each folder before its content. */
    fun files(project: String): List<ProjectFile> {
        val base = existing(project)
        val out = ArrayList<ProjectFile>()
        fun visit(dir: File, prefix: String) {
            val children = dir.listFiles().orEmpty().filter { it.name != "__pycache__" && !it.name.startsWith(".") && !Files.isSymbolicLink(it.toPath()) }
            for (f in children.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))) {
                val path = prefix + f.name
                out += ProjectFile(path, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
                if (f.isDirectory && out.size < MAX_LISTED) visit(f, "$path/")
            }
        }
        visit(base, "")
        return out
    }

    fun file(project: String, path: String): File = resolve(project, path)

    fun readText(project: String, path: String): String {
        val f = resolve(project, path)
        if (!f.isFile) throw WorkspaceException(WorkspaceProblem.NOT_FOUND)
        // Notebooks hold the numbers and the pictures of their results.
        if (f.length() > if (path.endsWith(".ipynb")) MAX_FILE else MAX_TEXT) throw WorkspaceException(WorkspaceProblem.TOO_LARGE)
        val bytes = f.readBytes()
        if (bytes.any { it == 0.toByte() }) throw WorkspaceException(WorkspaceProblem.NOT_TEXT)
        return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF").replace("\r\n", "\n")
    }

    /** Replaces the content in one step: an interruption leaves either the old text or the new one. */
    fun writeText(project: String, path: String, text: String) {
        val f = resolve(project, path)
        existing(project)
        writing {
            Files.createDirectories(f.parentFile!!.toPath())
            store(f, text.toByteArray())
        }
    }

    fun createFile(project: String, path: String, content: ByteArray = ByteArray(0)): String {
        val clean = checkPath(path)
        val f = resolve(project, clean)
        existing(project)
        if (f.exists()) throw WorkspaceException(WorkspaceProblem.EXISTS)
        writing {
            Files.createDirectories(f.parentFile!!.toPath())
            store(f, content)
        }
        return clean
    }

    /** Adds a file from outside, under a free name. Returns its path. */
    fun importFile(project: String, name: String, content: InputStream): String {
        existing(project)
        val clean = name.substringAfterLast('/').map { if (it in FORBIDDEN || it < ' ') '_' else it }.joinToString("").trim().trimStart('.').takeLast(80).ifEmpty { "file" }
        val bytes = content.readLimited(MAX_FILE)
        val stem = clean.substringBeforeLast('.')
        val extension = clean.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val free = generateSequence(1) { it + 1 }.map { if (it == 1) clean else "$stem-$it$extension" }.first { !resolve(project, it).exists() }
        return createFile(project, free, bytes)
    }

    fun renameFile(project: String, path: String, name: String): String {
        val from = resolve(project, path)
        if (!from.exists()) throw WorkspaceException(WorkspaceProblem.NOT_FOUND)
        val target = checkPath(if ('/' in path) path.substringBeforeLast('/') + "/" + checkName(name) else checkName(name))
        val to = resolve(project, target)
        if (to.exists()) throw WorkspaceException(WorkspaceProblem.EXISTS)
        writing { Files.move(from.toPath(), to.toPath()) }
        val old = versions(project, path)
        if (old.exists()) versions(project, target).let { it.parentFile?.mkdirs(); old.renameTo(it) }
        return target
    }

    /** Copies a file next to itself, under a free name, and returns its path. */
    fun duplicateFile(project: String, path: String): String {
        val from = resolve(project, path)
        if (!from.isFile) throw WorkspaceException(WorkspaceProblem.NOT_FOUND)
        // A dot in the name of a folder, or at the start of the name, is not the start of an extension.
        val extension = from.extension.let { if (it.isEmpty() || from.nameWithoutExtension.isEmpty()) "" else ".$it" }
        val stem = path.removeSuffix(extension)
        val free = generateSequence(2) { it + 1 }.map { "$stem-$it$extension" }.first { !resolve(project, it).exists() }
        writing { Files.copy(from.toPath(), resolve(project, free).toPath()) }
        return free
    }

    fun deleteFile(project: String, path: String) = remove(resolve(project, path))

    // History

    private fun versions(project: String, path: String) = File(File(history, checkName(project)), checkPath(path) + ".versions")

    /** Keeps a copy of [text] if it differs from the latest one. The oldest copies beyond [MAX_VERSIONS] are discarded. */
    fun snapshot(project: String, path: String, text: String) {
        val d = versions(project, path)
        val kept = history(project, path)
        if (kept.isNotEmpty() && version(project, path, kept.first().savedMillis) == text) return
        writing {
            Files.createDirectories(d.toPath())
            store(File(d, maxOf(now(), (kept.firstOrNull()?.savedMillis ?: 0) + 1).toString()), text.toByteArray())
        }
        for (old in kept.drop(MAX_VERSIONS - 1)) File(d, old.savedMillis.toString()).delete()
    }

    /** Newest first. */
    fun history(project: String, path: String): List<FileVersion> =
        versions(project, path).listFiles().orEmpty().mapNotNull { f -> f.name.toLongOrNull()?.let { FileVersion(it, f.length()) } }.sortedByDescending { it.savedMillis }

    fun version(project: String, path: String, savedMillis: Long): String {
        val f = File(versions(project, path), savedMillis.toString())
        if (!f.isFile) throw WorkspaceException(WorkspaceProblem.NOT_FOUND)
        return f.readText()
    }

    // Archives

    /** Writes the project as a ZIP archive with a single top folder. Closes [output]. */
    fun exportZip(project: String, output: OutputStream) = pack(project, output) { }

    /**
     * The archive of [exportZip] with what is needed to repeat the work elsewhere, in the folder
     * `reproduce`: the versions in [environment] and the SHA-256 of each file, as `sha256sum -c` reads them.
     */
    fun exportBundle(project: String, output: OutputStream, environment: Map<String, Any?>) = pack(project, output, leaveOut = REPRODUCE) { zip ->
        val sums = StringBuilder()
        for (f in files(project)) if (!f.directory && !f.path.startsWith("$REPRODUCE/")) sums.append(digest(File(existing(project), f.path))).append("  ").append(f.path).append('\n')
        for ((name, text) in listOf("environment.json" to Export.json(environment) + "\n", "SHA256SUMS" to sums.toString())) {
            zip.putNextEntry(ZipEntry("$project/$REPRODUCE/$name"))
            zip.write(text.toByteArray())
            zip.closeEntry()
        }
    }

    private fun digest(file: File): String {
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val block = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(block)
                if (n < 0) break
                sha.update(block, 0, n)
            }
        }
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    private fun pack(project: String, output: OutputStream, leaveOut: String? = null, more: (ZipOutputStream) -> Unit) {
        val base = existing(project)
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("$project/"))
            zip.closeEntry()
            for (f in files(project)) {
                if (leaveOut != null && f.path.substringBefore('/') == leaveOut) continue
                val e = ZipEntry("$project/${f.path}" + if (f.directory) "/" else "")
                e.time = f.modifiedMillis
                zip.putNextEntry(e)
                if (!f.directory) File(base, f.path).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            more(zip)
        }
    }

    /**
     * Imports an archive as a new project and returns its name. Nothing is kept if any entry is
     * unacceptable: paths leaving the folder, too many files, or too much data once expanded.
     */
    fun importZip(input: InputStream, suggestedName: String): String {
        val temporary = File(root, "import-${now()}")
        try {
            remove(temporary)
            Files.createDirectories(temporary.toPath())
            var total = 0L
            var count = 0
            try {
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val path = e.name.replace('\\', '/')
                        val parts = path.trimEnd('/').split('/')
                        if (path.startsWith("/") || parts.any { it == ".." || it == "." || it.isEmpty() || ':' in it || '\u0000' in it }) throw WorkspaceException(WorkspaceProblem.BAD_ARCHIVE)
                        if (parts.first() == "__MACOSX" || parts.any { it == "__pycache__" || it.startsWith(".") }) continue
                        if (++count > MAX_ENTRIES || parts.size > 20) throw WorkspaceException(WorkspaceProblem.TOO_LARGE)
                        val target = File(temporary, parts.joinToString("/"))
                        if (e.isDirectory) {
                            Files.createDirectories(target.toPath())
                            continue
                        }
                        Files.createDirectories(target.parentFile!!.toPath())
                        target.outputStream().use { out ->
                            val buffer = ByteArray(1 shl 16)
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                total += n
                                if (total > MAX_ARCHIVE) throw WorkspaceException(WorkspaceProblem.TOO_LARGE)
                                out.write(buffer, 0, n)
                            }
                        }
                    }
                }
            } catch (_: ZipException) {
                throw WorkspaceException(WorkspaceProblem.BAD_ARCHIVE)
            } catch (_: IllegalArgumentException) {
                throw WorkspaceException(WorkspaceProblem.BAD_ARCHIVE)
            }
            if (count == 0) throw WorkspaceException(WorkspaceProblem.BAD_ARCHIVE)
            // An archive with a single top folder becomes a project with that name.
            val top = temporary.listFiles().orEmpty()
            val single = top.singleOrNull()?.takeIf { it.isDirectory }
            val name = freeName(single?.name ?: suggestedName.substringBeforeLast('.'))
            writing {
                Files.createDirectories(projects.toPath())
                Files.move((single ?: temporary).toPath(), File(projects, name).toPath())
            }
            return name
        } catch (e: IOException) {
            throw WorkspaceException(WorkspaceProblem.STORAGE).apply { initCause(e) }
        } finally {
            remove(temporary)
        }
    }

    // Paths

    private fun validName(name: String) = name.isNotBlank() && name.length <= 80 && !name.startsWith(".") && name == name.trim() && name.none { it in FORBIDDEN || it < ' ' }

    private fun checkName(name: String): String = name.trim().also { if (!validName(it)) throw WorkspaceException(WorkspaceProblem.INVALID_NAME) }

    private fun checkPath(path: String): String = path.trim().split('/').joinToString("/") { checkName(it) }

    private fun existing(project: String) = directory(project).also { if (!it.isDirectory) throw WorkspaceException(WorkspaceProblem.NOT_FOUND) }

    private fun resolve(project: String, path: String): File {
        val base = directory(project)
        val f = File(base, checkPath(path))
        // A program may have created a link that leads elsewhere.
        if (!f.canonicalPath.startsWith(base.canonicalPath + File.separator)) throw WorkspaceException(WorkspaceProblem.INVALID_NAME)
        return f
    }

    private inline fun writing(block: () -> Unit) = try {
        block()
    } catch (e: IOException) {
        throw WorkspaceException(WorkspaceProblem.STORAGE).apply { initCause(e) }
    }

    private fun store(file: File, bytes: ByteArray) {
        val temporary = File(file.parentFile, ".${file.name}.tmp")
        temporary.writeBytes(bytes)
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun remove(f: File) {
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(
            f.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult = FileVisitResult.CONTINUE.also { Files.delete(file) }
                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE.also { Files.delete(dir) }
            },
        )
    }

    private fun copy(from: File, to: File) {
        Files.createDirectories(to.toPath())
        for (f in from.listFiles().orEmpty()) {
            if (Files.isSymbolicLink(f.toPath()) || f.name == "__pycache__") continue
            if (f.isDirectory) copy(f, File(to, f.name)) else Files.copy(f.toPath(), File(to, f.name).toPath())
        }
    }

    private fun InputStream.readLimited(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) throw WorkspaceException(WorkspaceProblem.TOO_LARGE)
            out.write(buffer, 0, n)
        }
    }

    companion object {
        const val RESULTS = "results"
        const val REPRODUCE = "reproduce"
        const val MAX_VERSIONS = 40
        private const val FORBIDDEN = "/\\:*?\"<>|"
        private const val MAX_TEXT = 2 shl 20
        private const val MAX_FILE = 64 shl 20
        private const val MAX_ARCHIVE = 256L shl 20
        private const val MAX_ENTRIES = 5000
        private const val MAX_LISTED = 5000
    }
}
