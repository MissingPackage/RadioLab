package app.radiolab.radio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.radiolab.ui.LogEntry
import app.radiolab.ui.LogKind
import app.radiolab.ui.RadioReadiness
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Permissions and switches the radio depends on, plus the steps to fix them. */
class Radio(private val context: Context) {
    val manager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    val adapter: BluetoothAdapter? get() = manager?.adapter

    /** Foreground activity, used to ask for permissions. Set by MainActivity. */
    var host: Host? = null
    private val listeners = ArrayList<() -> Unit>()

    interface Host {
        val activity: Activity
        fun askPermissions(permissions: Array<String>)
        fun enableBluetooth()
    }

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = changed()
        }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun onChange(action: () -> Unit) { listeners += action }
    fun changed() = listeners.forEach { it() }

    private val hasLe get() = adapter != null && context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    fun missing(scan: Boolean): Array<String> {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (scan) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
            else listOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        } else if (scan) listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION) else emptyList()
        return needed.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
    }

    fun readiness(scan: Boolean): RadioReadiness = when {
        !hasLe -> RadioReadiness.UNSUPPORTED
        missing(scan).isNotEmpty() -> RadioReadiness.MISSING_PERMISSION
        adapter?.isEnabled != true -> RadioReadiness.BLUETOOTH_OFF
        scan && !locationOn() -> RadioReadiness.LOCATION_OFF
        else -> RadioReadiness.READY
    }

    private fun locationOn(): Boolean =
        context.getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) ?: false

    /** Takes the next missing step. After two refusals Android stops showing the prompt, so go to the settings. */
    fun resolve(scan: Boolean) {
        val h = host ?: return
        when (readiness(scan)) {
            RadioReadiness.MISSING_PERMISSION -> {
                val missing = missing(scan)
                val prefs = context.getSharedPreferences("permissions", Context.MODE_PRIVATE)
                val refused = missing.any { prefs.getBoolean(it, false) && !h.activity.shouldShowRequestPermissionRationale(it) }
                prefs.edit().apply { missing.forEach { putBoolean(it, true) } }.apply()
                if (refused) open(h.activity, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                else h.askPermissions(missing)
            }
            RadioReadiness.BLUETOOTH_OFF -> h.enableBluetooth()
            RadioReadiness.LOCATION_OFF -> open(h.activity, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            else -> Unit
        }
    }

    private fun open(activity: Activity, intent: Intent) = try { activity.startActivity(intent) } catch (_: ActivityNotFoundException) { }
}

/** Thread-safe log, limited to the latest lines. */
class EventLog(private val capacity: Int = 300) {
    private val flow = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> get() = flow
    fun add(kind: LogKind, text: String) {
        val e = LogEntry(System.currentTimeMillis(), kind, text)
        flow.update { (it + e).takeLast(capacity) }
    }
    fun clear() { flow.value = emptyList() }
}

/** Tail of the address: enough to tell devices apart in the log. */
@SuppressLint("MissingPermission")
internal fun android.bluetooth.BluetoothDevice.tag(): String = "…" + address.takeLast(5)
