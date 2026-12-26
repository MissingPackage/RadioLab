package app.radiolab.core.python

import java.io.File

/** Runs the interpreter host with the computer's Python. */
fun computerPython(program: String, onStart: () -> Unit = {}) = PythonConnector {
    val source = File(System.getenv("RADIOLAB_PYTHON_SOURCE") ?: "../python/src").absolutePath
    val p = ProcessBuilder(program, "-m", "radiolab_host").redirectError(ProcessBuilder.Redirect.INHERIT).apply { environment()["PYTHONPATH"] = source }.start()
    onStart()
    object : PythonProcess {
        override val input = p.inputStream
        override val output = p.outputStream
        override fun kill() { p.destroyForcibly() }
    }
}
