package app.radiolab

import android.app.Activity
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModel
import app.radiolab.code.ServiceConnector
import app.radiolab.code.SoraEditor
import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.code.Workspace
import app.radiolab.core.devices.DeviceFunctions
import app.radiolab.core.flipper.FlipperHub
import app.radiolab.core.tr
import app.radiolab.data.AndroidFiles
import app.radiolab.data.AndroidPreferences
import app.radiolab.data.LabDatabase
import app.radiolab.data.RoomExperiments
import app.radiolab.data.RoomRegistry
import app.radiolab.data.RoomSessions
import app.radiolab.radio.AndroidLabRadio
import app.radiolab.radio.AndroidPeripheral
import app.radiolab.radio.AndroidScanner
import app.radiolab.radio.LinkGattClient
import app.radiolab.radio.Radio
import app.radiolab.ui.AppState
import app.radiolab.ui.Preferences
import app.radiolab.ui.RadioLabApp
import app.radiolab.ui.Services
import app.radiolab.ui.code.CodeServices
import app.radiolab.ui.code.LocalKeyboardVisible
import app.radiolab.ui.code.PythonLab
import app.radiolab.ui.devices.AppArchive
import app.radiolab.ui.devices.ProgramGate
import app.radiolab.ui.flipper.FlipperDesk
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.RadioLabTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/** Services live as long as the process: a running scan or peripheral does not depend on the visible screen. */
class RadioLabApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val radio by lazy { Radio(this) }
    val files by lazy { AndroidFiles(this, scope) }
    private val preferences by lazy { AndroidPreferences(this) }
    private val code by lazy {
        CodeServices(
            Workspace(File(filesDir, "code")), PythonLab(ServiceConnector(this), devices, scope, about()), files, SoraEditor,
            decodeImage = { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() },
            encodeImage = { image ->
                withContext(Dispatchers.Default) {
                    // A picture taken from the screen lives in the memory of the graphics chip, where it cannot be read.
                    val copy = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
                    ByteArrayOutputStream().also { copy.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                }
            },
        )
    }
    private fun about() = mapOf(
        "app" to packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(),
        "android" to Build.VERSION.RELEASE,
        "phone" to "${Build.MANUFACTURER} ${Build.MODEL}",
    )
    private val dao by lazy { LabDatabase.open(this).dao() }
    val scanner by lazy { AndroidScanner(radio) }
    private val registry by lazy { RoomRegistry(dao, scope) }
    private val sessions by lazy { RoomSessions(dao, scope) }
    private val experiments by lazy { RoomExperiments(dao, scope, files::say) }
    private val labRadio by lazy { AndroidLabRadio(this, radio, scanner, registry) }
    private val gate = ProgramGate()
    private val flippers by lazy { FlipperHub(labRadio) }
    private val devices by lazy { DeviceFunctions(labRadio, gate, AppArchive(experiments, sessions, registry), flippers) }
    val services by lazy {
        Services(scanner, LinkGattClient(labRadio), AndroidPeripheral(this, radio), experiments, files, registry, sessions, preferences, code, gate, FlipperDesk(labRadio, flippers, gate, preferences))
    }

    override fun onCreate() {
        super.onCreate()
        I18n.language = Language.fromCode(preferences.get(Preferences.LANGUAGE)) ?: Language.forSystem(Locale.getDefault().language)
    }
}

private class NewFile(val name: String, val mime: String)

/** Like the one of the library, with the type of the file chosen at each call. */
private class CreateFile : ActivityResultContract<NewFile, Uri?>() {
    override fun createIntent(context: Context, input: NewFile) =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.mime).putExtra(Intent.EXTRA_TITLE, input.name)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data?.takeIf { resultCode == Activity.RESULT_OK }
}

class UiViewModel : ViewModel() { val state = AppState() }

class MainActivity : ComponentActivity(), Radio.Host {
    private val app get() = application as RadioLabApplication
    private val model: UiViewModel by viewModels()
    override val activity: Activity get() = this

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { app.radio.changed() }
    private val bluetooth = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { app.radio.changed() }
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { app.files.opened(it) }
    private val createFile = registerForActivityResult(CreateFile()) { app.files.created(it) }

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
            val serving by app.scanner.serving.collectAsState()
            DisposableEffect(recording || serving) { view.keepScreenOn = recording || serving; onDispose { view.keepScreenOn = false } }
            val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            RadioLabTheme(mono) {
                CompositionLocalProvider(LocalKeyboardVisible provides typing) {
                    Box(Modifier.fillMaxSize().background(Lab.Background).safeDrawingPadding()) {
                        RadioLabApp(model.state, app.services, version) { enabled, onBack -> BackHandler(enabled, onBack) }
                    }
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
        app.files.create = { name, mime -> picker { createFile.launch(NewFile(name, mime)) } }
        // .sub files have no MIME type of their own: accept anything, then check the content.
        app.files.open = { picker { openFile.launch(arrayOf("*/*")) } }
        app.radio.changed()
    }

    override fun onStart() {
        super.onStart()
        app.services.flipper.visible(true)
    }

    override fun onStop() {
        app.services.flipper.visible(false)
        super.onStop()
    }

    /** Android may end the app at any moment from here on. */
    override fun onPause() {
        model.state.code.saveAll(app.services.code)
        model.state.code.remember(app.services.preferences)
        super.onPause()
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
