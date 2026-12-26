package app.radiolab.code

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.core.os.BundleCompat
import app.radiolab.core.python.Frames
import app.radiolab.core.python.PythonConnector
import app.radiolab.core.python.PythonProcess
import app.radiolab.core.tr
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val OPEN = 1
private const val CHANNEL = "channel"

/**
 * Home of the interpreter, in the `:python` process declared in the manifest. It receives one end
 * of a socket, serves requests until the other end closes, then ends its own process: every
 * session starts from a clean interpreter.
 */
class PythonService : Service() {
    private var serving = false

    private val messenger = Messenger(
        Handler(Looper.getMainLooper()) { message ->
            val channel = BundleCompat.getParcelable(message.data, CHANNEL, ParcelFileDescriptor::class.java)
            if (message.what == OPEN && channel != null && !serving) {
                serving = true
                Thread({ serve(channel) }, "python-host").start()
            }
            true
        },
    )

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun serve(channel: ParcelFileDescriptor) {
        try {
            val host = try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                Python.getInstance().getModule("radiolab_host.android")
            } catch (e: Throwable) {
                // Also linkage errors: a native library may refuse to load on this phone.
                Log.e(TAG, "The interpreter did not start", e)
                ParcelFileDescriptor.AutoCloseOutputStream(channel).use {
                    Frames(ByteArrayInputStream(ByteArray(0)), it).send(mapOf("type" to "failed", "message" to (e.message ?: e.javaClass.simpleName)))
                }
                return
            }
            host.callAttr("serve", channel.detachFd(), File(filesDir, "python").path)
        } catch (e: Throwable) {
            Log.e(TAG, "The interpreter ended", e)
        } finally {
            Process.killProcess(Process.myPid())
        }
    }

    private companion object {
        const val TAG = "RadioLabPython"
    }
}

/** Starts [PythonService] and hands it one end of a socket. */
class ServiceConnector(private val context: Context) : PythonConnector {
    private class Connection : ServiceConnection {
        private val answered = CountDownLatch(1)
        @Volatile private var binder: IBinder? = null

        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            answered.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) = Unit

        fun await(): IBinder? {
            answered.await(START_SECONDS, TimeUnit.SECONDS)
            return binder
        }
    }

    override fun open(): PythonProcess {
        val connection = Connection()
        try {
            // Important: a running program keeps the priority of the app that shows it.
            val found = context.bindService(Intent(context, PythonService::class.java), connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
            val binder = (if (found) connection.await() else null) ?: throw IOException(tr("Android non ha avviato il processo di Python", "Android did not start the Python process"))
            val died = CountDownLatch(1)
            binder.linkToDeath({ died.countDown() }, 0)
            val (ours, theirs) = ParcelFileDescriptor.createSocketPair()
            theirs.use {
                Messenger(binder).send(Message.obtain(null, OPEN).apply { data = Bundle().apply { putParcelable(CHANNEL, it) } })
            }
            return Remote(ours, connection, died)
        } catch (e: Exception) {
            context.unbindService(connection)
            throw e
        }
    }

    private inner class Remote(ours: ParcelFileDescriptor, private val connection: Connection, private val died: CountDownLatch) : PythonProcess {
        override val output: OutputStream = ParcelFileDescriptor.AutoCloseOutputStream(ours.dup())
        override val input: InputStream = ParcelFileDescriptor.AutoCloseInputStream(ours)

        override fun kill() {
            // Unbinding first tells Android not to start the service again when its process disappears.
            context.unbindService(connection)
            val name = context.packageName + ":python"
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            manager.runningAppProcesses.orEmpty().filter { it.processName == name }.forEach { Process.killProcess(it.pid) }
            // The next start must find a new process, not the one that is ending.
            died.await(KILL_SECONDS, TimeUnit.SECONDS)
            for (stream in listOf(output, input)) try { stream.close() } catch (_: IOException) { /* The other end is gone. */ }
        }
    }

    private companion object {
        const val START_SECONDS = 20L
        const val KILL_SECONDS = 3L
    }
}
