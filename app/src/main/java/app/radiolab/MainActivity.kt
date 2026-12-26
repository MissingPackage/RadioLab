package app.radiolab

import android.app.Activity
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModel
import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.tr
import app.radiolab.data.AndroidFiles
import app.radiolab.data.AndroidPreferences
import app.radiolab.data.LabDatabase
import app.radiolab.data.RoomExperiments
import app.radiolab.data.RoomRegistry
import app.radiolab.data.RoomSessions
import app.radiolab.radio.AndroidGattClient
import app.radiolab.radio.AndroidPeripheral
import app.radiolab.radio.AndroidScanner
import app.radiolab.radio.Radio
import app.radiolab.ui.AppState
import app.radiolab.ui.Preferences
import app.radiolab.ui.RadioLabApp
import app.radiolab.ui.Services
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.RadioLabTheme
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Services live as long as the process: a running scan or peripheral does not depend on the visible screen. */
class RadioLabApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val radio by lazy { Radio(this) }
    val files by lazy { AndroidFiles(this, scope) }
    private val preferences by lazy { AndroidPreferences(this) }
    private val dao by lazy { LabDatabase.open(this).dao() }
    val services by lazy {
        Services(
            AndroidScanner(radio), AndroidGattClient(this, radio), AndroidPeripheral(this, radio),
            RoomExperiments(dao, scope, files::say), files, RoomRegistry(dao, scope), RoomSessions(dao, scope),
            preferences,
        )
    }

    override fun onCreate() {
        super.onCreate()
        I18n.language = Language.fromCode(preferences.get(Preferences.LANGUAGE)) ?: Language.forSystem(Locale.getDefault().language)
    }
}

class UiViewModel : ViewModel() { val state = AppState() }

class MainActivity : ComponentActivity(), Radio.Host {
    private val app get() = application as RadioLabApplication
    private val model: UiViewModel by viewModels()
    override val activity: Activity get() = this

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { app.radio.changed() }
    private val bluetooth = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { app.radio.changed() }
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { app.files.read(it) }
    private val createCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { app.files.created(it) }
    private val createJson = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { app.files.created(it) }

    override fun askPermissions(permissions: Array<String>) = this.permissions.launch(permissions)
    override fun enableBluetooth() = try { bluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: SecurityException) { app.files.say(tr("Accendi il Bluetooth dalle impostazioni rapide", "Turn on Bluetooth from the quick settings")) }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        super.onCreate(savedInstanceState)
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        val mono = FontFamily(Font(R.font.jetbrains_mono_regular), Font(R.font.jetbrains_mono_bold, FontWeight.Bold))
        setContent {
            // With the screen off Android stops delivering unfiltered scan results.
            val view = LocalView.current
            val recording = model.state.ble.experiment.recording != null
            DisposableEffect(recording) { view.keepScreenOn = recording; onDispose { view.keepScreenOn = false } }
            RadioLabTheme(mono) {
                Box(Modifier.fillMaxSize().background(Lab.Background).safeDrawingPadding()) {
                    RadioLabApp(model.state, app.services, version) { enabled, onBack -> BackHandler(enabled, onBack) }
                }
            }
        }
        if (savedInstanceState == null) receive(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onResume() {
        super.onResume()
        app.radio.host = this
        app.files.create = { name, mime -> picker { (if (mime == "application/json") createJson else createCsv).launch(name) } }
        // .sub files have no MIME type of their own: accept anything, then check the content.
        app.files.open = { picker { openFile.launch(arrayOf("*/*")) } }
        app.radio.changed()
    }

    override fun onDestroy() {
        if (app.radio.host === this) { app.radio.host = null; app.files.create = null; app.files.open = null }
        super.onDestroy()
    }

    private fun picker(launch: () -> Unit) = try { launch() } catch (_: ActivityNotFoundException) { app.files.say(tr("Sul telefono manca un'app per scegliere i file", "This phone has no app for choosing files")) }

    private fun receive(i: Intent?) {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        if (uri?.scheme == "content") app.files.read(uri)
    }
}
