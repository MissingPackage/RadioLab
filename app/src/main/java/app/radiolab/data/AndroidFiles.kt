package app.radiolab.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.radiolab.core.code.WorkspaceException
import app.radiolab.core.tr
import app.radiolab.ui.FileService
import app.radiolab.ui.ImportedFile
import app.radiolab.ui.code.FileTransfer
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_BYTES = 20 * 1024 * 1024

/** Reads and writes through the system picker: no file permissions needed. */
class AndroidFiles(private val context: Context, private val scope: CoroutineScope) : FileService, FileTransfer {
    /** Set by MainActivity, which owns the pickers. */
    var create: ((name: String, mime: String) -> Unit)? = null
    var open: (() -> Unit)? = null

    override val imported = MutableStateFlow<ImportedFile?>(null)
    override val message = MutableStateFlow<String?>(null)
    private var writer: ((OutputStream) -> Unit)? = null
    private var reader: ((String, InputStream) -> Unit)? = null

    override fun consumeImported() { imported.value = null }
    override fun consumeMessage() { message.value = null }
    override fun say(message: String) { this.message.value = message }

    override fun export(fileName: String, mime: String, content: String) = save(fileName, mime) { it.write(content.toByteArray(Charsets.UTF_8)) }

    override fun save(name: String, mime: String, write: (OutputStream) -> Unit) {
        writer = write
        create?.invoke(name, mime)
    }

    fun created(uri: Uri?) {
        val write = writer ?: return
        writer = null
        if (uri == null) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    // "wt" truncates the file if it already existed.
                    context.contentResolver.openOutputStream(uri, "wt")?.use(write) != null
                } catch (_: IOException) { false } catch (_: SecurityException) { false } catch (_: WorkspaceException) { false }
            }
            say(if (ok) tr("File salvato", "File saved") else tr("Non è stato possibile scrivere il file", "The file could not be written"))
        }
    }

    override fun pickSub() {
        reader = null
        open?.invoke()
    }

    override fun pick(onPicked: (name: String, content: InputStream) -> Unit) {
        reader = onPicked
        open?.invoke()
    }

    /** Answer of the system picker, null if the user went back. */
    fun opened(uri: Uri?) {
        val use = reader
        reader = null
        if (use == null) read(uri) else if (uri != null) scope.launch {
            val problem = withContext(Dispatchers.IO) {
                try {
                    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("no content")
                    input.use { use(name(uri) ?: "file", it) }
                    null
                } catch (e: WorkspaceException) {
                    e.problem.message
                } catch (_: IOException) {
                    tr("Non è stato possibile leggere il file", "The file could not be read")
                } catch (_: SecurityException) {
                    tr("L'altra app non ha concesso l'accesso al file", "The other app did not grant access to the file")
                }
            }
            problem?.let(::say)
        }
    }

    private fun name(uri: Uri): String? = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    fun read(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > MAX_BYTES) throw IOException("too large")
                        }
                        out.toByteArray()
                    } ?: throw IOException("no content")
                    ImportedFile(name(uri) ?: "recording.sub", String(bytes, Charsets.UTF_8))
                }
                imported.value = file
            } catch (_: IOException) {
                say(tr("Non è stato possibile leggere il file (massimo 20 MB)", "The file could not be read (20 MB at most)"))
            } catch (_: SecurityException) {
                say(tr("L'altra app non ha concesso l'accesso al file", "The other app did not grant access to the file"))
            }
        }
    }
}
