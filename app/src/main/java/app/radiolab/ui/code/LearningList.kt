package app.radiolab.ui.code

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.radiolab.core.code.LearningNotebook
import app.radiolab.core.tr
import app.radiolab.ui.LocalServices
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.Small
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import app.radiolab.ui.theme.LocalMono

/** The notebooks that come with the app. A tap opens the user's own copy, made the first time. */
@Composable
internal fun LearningList(state: CodeState) {
    val all = LocalServices.current
    val copies = remember(state.filesVersion) { all.code.workspace.projects().map { it.name }.toSet() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Lab.Panel), verticalAlignment = Alignment.CenterVertically) {
            BarIcon(LabIcons.Back, tr("Torna ai progetti", "Back to the projects")) { state.learning = false }
            Text(tr("Notebook didattici", "Learning notebooks"), style = MaterialTheme.typography.titleMedium)
        }
        LazyVerticalGrid(
            GridCells.Adaptive(300.dp), Modifier.fillMaxSize(), state.learningPosition, contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Body(
                    tr(
                        "Ognuno parte da qualcosa che si osserva con il telefono o con il Flipper e arriva alla teoria. Il codice si esegue e si cambia. Tutti funzionano senza altri dispositivi, con dati simulati.",
                        "Each starts from something you observe with the phone or the Flipper and gets to the theory. The code can be run and changed. All of them work without other devices, on simulated data.",
                    ),
                    dim = true,
                )
            }
            items(LearningNotebook.entries, key = { it.name }) { n -> LearningRow(n, n.project in copies) { state.openLearning(all.code, all.preferences, n) } }
        }
    }
}

@Composable
private fun LearningRow(n: LearningNotebook, copied: Boolean, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(10.dp)).background(Lab.Panel).clickable(role = Role.Button, onClick = onOpen).padding(12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Box(Modifier.size(30.dp).border(1.5.dp, if (copied) Lab.AmberText else Lab.Line, CircleShape), Alignment.Center) {
        Text("${n.ordinal + 1}", style = MaterialTheme.typography.labelMedium.copy(fontFamily = LocalMono.current), color = if (copied) Lab.AmberText else Lab.TextDim)
    }
    Column(Modifier.weight(1f)) {
        Text(n.title, style = MaterialTheme.typography.titleSmall)
        Small(n.description)
        val notes = listOfNotNull(
            when (n.optional) {
                LearningNotebook.Hardware.NONE -> null
                LearningNotebook.Hardware.BLUETOOTH -> tr("Facoltativo: un dispositivo Bluetooth", "Optional: a Bluetooth device")
                LearningNotebook.Hardware.FLIPPER -> tr("Facoltativo: il Flipper", "Optional: the Flipper")
            },
            if (copied) tr("riprende la tua copia", "goes on with your copy") else null,
        )
        if (notes.isNotEmpty()) Text(notes.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = Lab.CyanText)
    }
}

/** The way to the list, from the projects and from the course. */
@Composable
internal fun LearningCard(onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, Lab.AmberText, RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onOpen).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Icon(LabIcons.Course, null, Modifier.size(22.dp), tint = Lab.AmberText)
    Column(Modifier.weight(1f)) {
        Text(tr("Notebook didattici", "Learning notebooks"), style = MaterialTheme.typography.titleSmall)
        Small(tr("${LearningNotebook.entries.size} esperimenti da eseguire e modificare, dal primo programma a Python e JavaScript insieme.", "${LearningNotebook.entries.size} experiments to run and change, from the first program to Python and JavaScript together."))
    }
    Icon(LabIcons.Next, null, Modifier.size(18.dp), tint = Lab.TextDim)
}
