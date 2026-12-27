package app.radiolab.ui.course

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.radiolab.core.tr
import app.radiolab.ui.AppState
import app.radiolab.ui.LocalServices
import app.radiolab.ui.Place
import app.radiolab.ui.code.LearningCard
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.Note
import app.radiolab.ui.components.NoteKind
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.PrimaryButton
import app.radiolab.ui.components.ProgressBar
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.components.WrapRow
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LabIcons
import app.radiolab.ui.theme.LocalMono

@Composable
fun CourseScreen(state: AppState) {
    val lesson = state.course.open?.let(Lessons::find)
    if (lesson == null) LessonList(state) else key(lesson.id) { LessonPage(state, lesson) }
}

@Composable
private fun LessonList(state: AppState) {
    val services = LocalServices.current
    val experiments = services.experiments
    val done by experiments.completedLessons.collectAsState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 660.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel {
                val count = Lessons.all.count { it.id in done }
                Body(tr("Dalla portante a un protocollo sconosciuto da decodificare. Ogni lezione ha teoria, formule, un grafico da manovrare, un esperimento ed esercizi con soluzione.", "From the carrier to an unknown protocol to decode. Every lesson has theory, formulas, a chart to play with, an experiment and exercises with solutions."))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProgressBar(count / Lessons.all.size.toFloat(), Modifier.weight(1f))
                    Small(tr("$count di ${Lessons.all.size}", "$count of ${Lessons.all.size}"))
                }
                val next = Lessons.all.firstOrNull { it.id !in done }
                if (next != null) PrimaryButton(if (count == 0) tr("Comincia", "Start") else tr("Continua: ${next.title}", "Continue: ${next.title}")) { state.course.open = next.id }
            }
            LearningCard {
                state.code.closeProject(services.code, services.preferences)
                state.code.learning = true
                state.go(Place.CODE)
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val (left, right) = Lessons.chapters.withIndex().partition { it.index % 2 == 0 }
                for (side in listOf(left, right)) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (c in side) ChapterPanel(c.value, done, state)
                }
            } else for (c in Lessons.chapters) ChapterPanel(c, done, state)
        }
    }
}

@Composable
private fun ChapterPanel(c: Chapter, done: Set<String>, state: AppState) = Panel(c.title) {
    for (l in c.lessons) {
        val finished = l.id in done
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { state.course.open = l.id }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(30.dp).border(1.5.dp, if (finished) Lab.Good else Lab.Line, CircleShape), Alignment.Center) {
                if (finished) Icon(LabIcons.Check, tr("Completata", "Completed"), Modifier.size(18.dp), tint = Lab.Good)
                else Text("${Lessons.all.indexOf(l) + 1}", style = MaterialTheme.typography.labelMedium.copy(fontFamily = LocalMono.current), color = Lab.TextDim)
            }
            Column(Modifier.weight(1f)) {
                Text(l.title, style = MaterialTheme.typography.titleSmall)
                Small(l.subtitle)
                if (l.needs != Needs.PHONE) Text(l.needs.label, style = MaterialTheme.typography.labelSmall, color = Lab.CyanText)
            }
            Icon(LabIcons.Next, null, Modifier.size(18.dp), tint = Lab.TextDim)
        }
    }
}

@Composable
private fun LessonPage(state: AppState, l: Lesson) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 660.dp) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // On an unfolded device the plot stays visible next to the text.
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Head(l); Theory(l); Practice(state, l); Exercises(state, l); Finish(state, l)
            }
            Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) { Visual(l) }
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Head(l); Theory(l); Visual(l); Practice(state, l); Exercises(state, l); Finish(state, l)
        }
    }
}

@Composable
private fun Section(number: Int, title: String, content: @Composable () -> Unit) = Panel {
    Row(Modifier.semantics { heading() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$number", style = MaterialTheme.typography.titleSmall.copy(fontFamily = LocalMono.current), color = Lab.AmberText)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
    content()
}

@Composable
private fun Head(l: Lesson) = Small(tr("Lezione ${Lessons.all.indexOf(l) + 1} di ${Lessons.all.size}, circa ${l.minutes} minuti. ${l.needs.label}.", "Lesson ${Lessons.all.indexOf(l) + 1} of ${Lessons.all.size}, about ${l.minutes} minutes. ${l.needs.label}."))

@Composable
private fun Theory(l: Lesson) {
    Section(1, tr("L'idea", "The idea")) { for (p in l.intuition) Body(p) }
    Section(2, tr("Le formule", "The formulas")) {
        for (f in l.formulas) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(f.text, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = LocalMono.current), color = Lab.AmberText)
            Small(f.meaning)
        }
    }
}

@Composable
private fun Visual(l: Lesson) = Section(3, tr("Da manovrare", "Hands on")) {
    Small(l.visualHint)
    l.visual()
}

@Composable
private fun Numbered(items: List<String>) {
    items.forEachIndexed { i, t ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${i + 1}", style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalMono.current), color = Lab.CyanText)
            Body(t, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Practice(state: AppState, l: Lesson) {
    Section(4, tr("L'esperimento", "The experiment")) {
        Numbered(l.experiment)
        SecondaryButton(l.labName) { l.openLab(state) }
    }
    Section(5, tr("Cosa dovresti osservare", "What you should observe")) { Numbered(l.observations) }
}

@Composable
private fun Exercises(state: AppState, l: Lesson) = Section(6, tr("Esercizi e soluzioni", "Exercises and solutions")) {
    l.exercises.forEachIndexed { i, e ->
        val id = "${l.id}/$i"
        var shown by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Body("${'a' + i}) ${e.question}")
            if (e.answer != null) {
                val text = state.course.answers[id].orEmpty()
                LabField(if (e.unit.isEmpty()) tr("La tua risposta", "Your answer") else tr("La tua risposta, in ${e.unit}", "Your answer, in ${e.unit}"), text) { state.course.answers[id] = it }
                if (text.isNotBlank()) when {
                    parseNumber(text) == null -> Small(tr("Scrivi un numero, per esempio 3,5 oppure 2e-4.", "Write a number, for example 3.5 or 2e-4."))
                    e.accepts(text) -> Note(tr("Giusto.", "Correct."), NoteKind.GOOD)
                    else -> Small(tr("Non torna ancora.", "Not right yet."))
                }
            }
            WrapRow { SecondaryButton(if (shown) tr("Nascondi la soluzione", "Hide the solution") else tr("Mostra la soluzione", "Show the solution")) { shown = !shown } }
            // Seventh part: the explanation, visible only on request.
            if (shown) Note(e.solution)
        }
    }
}

@Composable
private fun Finish(state: AppState, l: Lesson) {
    val experiments = LocalServices.current.experiments
    val done by experiments.completedLessons.collectAsState()
    val next = Lessons.all.getOrNull(Lessons.all.indexOf(l) + 1)
    WrapRow {
        if (l.id in done) SecondaryButton(tr("Segna da rifare", "Mark as to be redone")) { experiments.setLessonCompleted(l.id, false) }
        else PrimaryButton(if (next == null) tr("Ho finito il corso", "I have finished the course") else tr("Fatta, vai alla prossima", "Done, go to the next one")) {
            experiments.setLessonCompleted(l.id, true)
            state.course.open = next?.id
        }
        if (l.id in done && next != null) PrimaryButton(tr("Prossima: ${next.title}", "Next: ${next.title}")) { state.course.open = next.id }
    }
}
