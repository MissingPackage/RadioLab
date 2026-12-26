package app.radiolab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.radiolab.core.I18n
import app.radiolab.core.Tr
import app.radiolab.core.tr
import app.radiolab.ui.archive.ArchiveScreen
import app.radiolab.ui.archive.InfoScreen
import app.radiolab.ui.ble.BleScreen
import app.radiolab.ui.ble.BleState
import app.radiolab.ui.ble.PeripheralDriver
import app.radiolab.ui.ble.SessionRecorder
import app.radiolab.ui.code.CodeScreen
import app.radiolab.ui.code.CodeState
import app.radiolab.ui.code.LocalKeyboardVisible
import app.radiolab.ui.course.CourseScreen
import app.radiolab.ui.course.CourseState
import app.radiolab.ui.course.Lessons
import app.radiolab.ui.devices.ProgramQuestions
import app.radiolab.ui.signals.SignalsScreen
import app.radiolab.ui.signals.SignalsState
import app.radiolab.ui.stats.StatsScreen
import app.radiolab.ui.stats.StatsState
import app.radiolab.ui.subghz.SubFileReceiver
import app.radiolab.ui.subghz.SubGhzScreen
import app.radiolab.ui.subghz.SubGhzState
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import kotlinx.coroutines.delay

enum class Place(label: Tr, title: Tr, val icon: ImageVector) {
    COURSE(Tr("Corso", "Course"), Tr("Corso", "Course"), LabIcons.Course),
    BLE(Tr("BLE"), Tr("Laboratorio BLE", "BLE lab"), LabIcons.Ble),
    SIGNALS(Tr("Segnali", "Signals"), Tr("Segnali e DSP", "Signals and DSP"), LabIcons.Signals),
    SUB_GHZ(Tr("Sub-GHz"), Tr("Laboratorio Sub-GHz", "Sub-GHz lab"), LabIcons.SubGhz),
    STATS(Tr("Statistica", "Statistics"), Tr("Esperimenti statistici", "Statistical experiments"), LabIcons.Stats),
    CODE(Tr("Codice", "Code"), Tr("Programmi Python", "Python programs"), LabIcons.Code);

    val label: String by label
    val title: String by title
}

enum class Overlay(title: Tr) {
    ARCHIVE(Tr("Archivio degli esperimenti", "Experiment archive")), INFO(Tr("Limiti e informazioni", "Limits and information"));

    val title: String by title
}

/** All UI state: it survives screen changes and unfolding the device. */
@Stable
class AppState {
    var place by mutableStateOf(Place.COURSE)
    var overlay by mutableStateOf<Overlay?>(null)
    val course = CourseState()
    val ble = BleState()
    val signals = SignalsState()
    val subGhz = SubGhzState()
    val stats = StatsState()
    val code = CodeState()

    fun go(p: Place) {
        overlay = null
        // Tapping the course entry again goes back to the lesson list.
        if (p == Place.COURSE && place == Place.COURSE) course.open = null
        place = p
    }

    /** Texts kept in the state, and not read from the interface, are replaced here. */
    fun languageChanged() = ble.languageChanged()

    val canGoBack: Boolean get() = overlay != null || (place == Place.COURSE && course.open != null) ||
        (place == Place.BLE && ble.selected != null) || place != Place.COURSE

    fun back(services: Services) {
        when {
            overlay != null -> overlay = null
            place == Place.COURSE -> course.open = null
            place == Place.BLE && ble.selected != null -> if (ble.showGatt) ble.showGatt = false else ble.selected = null
            place == Place.CODE && code.canGoBack -> code.back(services.code, services.preferences)
            else -> place = Place.COURSE
        }
    }
}

@Composable
fun RadioLabApp(state: AppState, services: Services, version: String, backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit) {
    var language by remember { mutableStateOf(I18n.language) }
    val switch = LanguageSwitch(language) {
        I18n.language = it
        services.preferences.set(Preferences.LANGUAGE, it.code)
        state.languageChanged()
        language = it
    }
    CompositionLocalProvider(LocalServices provides services, LocalLanguage provides switch) {
        backHandler(state.canGoBack) { state.back(services) }
        PeripheralDriver(state.ble, services)
        SessionRecorder(state.ble.experiment, services)
        SubFileReceiver(state.subGhz) { state.overlay = null; state.place = Place.SUB_GHZ }
        // Nothing on the screen observes the language: it is rebuilt from scratch instead.
        key(language) {
            Frame(state, version)
            ProgramQuestions(services.gate)
        }
    }
}

@Composable
private fun Frame(state: AppState, version: String) =
    BoxWithConstraints(Modifier.fillMaxSize().background(Lab.Background)) {
        val rail = maxWidth >= 600.dp
        // An open project has a bar of its own, and while typing on a phone every line counts.
        val project = state.overlay == null && state.place == Place.CODE && state.code.project != null
        val typing = project && LocalKeyboardVisible.current
        if (rail) Row(Modifier.fillMaxSize()) {
            Rail(state)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (!project) TopBar(state, actions = false)
                Box(Modifier.weight(1f)) { Content(state, version) }
            }
        } else Column(Modifier.fillMaxSize()) {
            if (!project) TopBar(state, actions = true)
            Box(Modifier.weight(1f)) { Content(state, version) }
            if (!typing) BottomBar(state)
        }
        Message(Modifier.align(Alignment.BottomCenter).padding(bottom = if (rail) 16.dp else 80.dp))
    }

@Composable
private fun Content(state: AppState, version: String) {
    when (state.overlay) {
        Overlay.ARCHIVE -> ArchiveScreen()
        Overlay.INFO -> InfoScreen(version)
        null -> when (state.place) {
            Place.COURSE -> CourseScreen(state)
            Place.BLE -> BleScreen(state.ble)
            Place.SIGNALS -> SignalsScreen(state.signals)
            Place.SUB_GHZ -> SubGhzScreen(state.subGhz)
            Place.STATS -> StatsScreen(state.stats)
            Place.CODE -> CodeScreen(state.code)
        }
    }
}

@Composable
private fun TopBar(state: AppState, actions: Boolean) {
    val services = LocalServices.current
    val lesson = state.course.open?.takeIf { state.place == Place.COURSE }?.let(Lessons::find)
    val title = state.overlay?.title ?: lesson?.title ?: state.place.title
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.overlay != null || lesson != null) IconAction(LabIcons.Back, tr("Indietro", "Back")) { state.back(services) } else Box(Modifier.width(12.dp))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (actions && state.overlay == null) {
            IconAction(LabIcons.Archive, Overlay.ARCHIVE.title) { state.overlay = Overlay.ARCHIVE }
            IconAction(LabIcons.Info, Overlay.INFO.title) { state.overlay = Overlay.INFO }
        }
    }
}

@Composable
private fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Icon(icon, null, Modifier.size(24.dp), tint = Lab.TextDim)
    }

@Composable
private fun BottomBar(state: AppState) = Column(Modifier.background(Lab.Panel)) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Lab.Line))
    Row(Modifier.fillMaxWidth()) {
        for (p in Place.values()) Destination(p.icon, p.label, state.overlay == null && state.place == p, Modifier.weight(1f)) { state.go(p) }
    }
}

@Composable
private fun Rail(state: AppState) = Column(
    Modifier.width(84.dp).fillMaxHeight().background(Lab.Panel).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
) {
    for (p in Place.values()) Destination(p.icon, p.label, state.overlay == null && state.place == p, Modifier.fillMaxWidth()) { state.go(p) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(1.dp).background(Lab.Line))
    Destination(LabIcons.Archive, tr("Archivio", "Archive"), state.overlay == Overlay.ARCHIVE, Modifier.fillMaxWidth()) { state.overlay = Overlay.ARCHIVE }
    Destination(LabIcons.Info, tr("Limiti", "Limits"), state.overlay == Overlay.INFO, Modifier.fillMaxWidth()) { state.overlay = Overlay.INFO }
}

@Composable
private fun Destination(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 58.dp).selectable(selected, role = Role.Tab, onClick = onClick).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(Modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 14.dp, vertical = 3.dp)) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (selected) Lab.AmberText else Lab.TextDim)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) Lab.Text else Lab.TextDim, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Message(modifier: Modifier) {
    val files = LocalServices.current.files
    val text by files.message.collectAsState()
    LaunchedEffect(text) { if (text != null) { delay(4000); files.consumeMessage() } }
    text?.let {
        Text(it, modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2E3740)).padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
