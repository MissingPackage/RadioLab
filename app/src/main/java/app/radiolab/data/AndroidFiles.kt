package app.radiolab.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.radiolab.core.tr
import app.radiolab.ui.FileService
import app.radiolab.ui.ImportedFile
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_BYTES = 20 * 1024 * 1024

/** Reads and writes through the system picker: no file permissions needed. */
class AndroidFiles(private val context: Context, private val scope: CoroutineScope) : FileService {
    /** Set by MainActivity, which owns the pickers. */
    var create: ((name: String, mime: String) -> Unit)? = null
    var open: (() -> Unit)? = null

    override val imported = MutableStateFlow<ImportedFile?>(null)
    override val message = MutableStateFlow<String?>(null)
    private var pending: String? = null

    override fun consumeImported() { imported.value = null }
    override fun consumeMessage() { message.value = null }
    fun say(text: String) { message.value = text }

    override fun export(fileName: String, mime: String, content: String) {
        pending = content
        create?.invoke(fileName, mime)
    }

    fun created(uri: Uri?) {
        val content = pending ?: return
        pending = null
        if (uri == null) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    // "wt" truncates the file if it already existed.
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray(Charsets.UTF_8)) } != null
                } catch (_: IOException) { false } catch (_: SecurityException) { false }
            }
            say(if (ok) tr("File salvato", "File saved") else tr("Non è stato possibile scrivere il file", "The file could not be written"))
        }
    }

    override fun pickSub() { open?.invoke() }

    fun read(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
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
                    ImportedFile(name ?: "registrazione.sub", String(bytes, Charsets.UTF_8))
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
