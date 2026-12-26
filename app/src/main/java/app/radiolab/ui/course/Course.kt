package app.radiolab.ui.course

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.Tr
import app.radiolab.ui.AppState

/** What you need at hand for the practical experiment. */
enum class Needs(label: Tr) {
    PHONE(Tr("Basta il telefono", "The phone is enough")), FLIPPER(Tr("Telefono e Flipper", "Phone and Flipper")), TWO_PHONES(Tr("Due dispositivi BLE", "Two BLE devices"));

    val label: String by label
}

class Formula(val text: String, val meaning: String)

/** With [answer] the exercise can be checked by typing a number; [tolerance] is relative. */
class Exercise(
    val question: String,
    val solution: String,
    val answer: Double? = null,
    val unit: String = "",
    val tolerance: Double = 0.03,
)

/** Every lesson always has the same seven parts, in the same order. */
class Lesson(
    val id: String,
    val title: String,
    val subtitle: String,
    val minutes: Int,
    val needs: Needs,
    val intuition: List<String>,
    val formulas: List<Formula>,
    val visualHint: String,
    val visual: @Composable () -> Unit,
    val experiment: List<String>,
    val labName: String,
    val openLab: (AppState) -> Unit,
    val observations: List<String>,
    val exercises: List<Exercise>,
)

class Chapter(val title: String, val lessons: List<Lesson>)

@Stable
class CourseState {
    var open by mutableStateOf<String?>(null)
    /** Answers typed in the exercises, by lesson and number. */
    val answers = mutableStateMapOf<String, String>()
}

/** Reads a number with either a decimal comma or a decimal point. */
private val THOUSANDS = Regex("[-+]?[0-9]{1,3}(,[0-9]{3})+(\\.[0-9]+)?")

/** Accepts both decimal separators; in English 173,568 is a whole number. */
internal fun parseNumber(text: String): Double? {
    val t = text.trim().replace(" ", "")
    if (I18n.language == Language.ENGLISH && !t.startsWith("0") && THOUSANDS.matches(t)) return t.replace(",", "").toDoubleOrNull()
    return t.replace(',', '.').toDoubleOrNull()
}

internal fun Exercise.accepts(text: String): Boolean {
    val v = parseNumber(text) ?: return false
    val a = answer ?: return false
    return kotlin.math.abs(v - a) <= kotlin.math.max(kotlin.math.abs(a) * tolerance, 1e-12)
}
