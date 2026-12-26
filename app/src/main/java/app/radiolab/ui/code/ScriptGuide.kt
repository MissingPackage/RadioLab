package app.radiolab.ui.code

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.radiolab.core.mjs.FlipperApi
import app.radiolab.core.mjs.JsEntry
import app.radiolab.core.mjs.JsGroup
import app.radiolab.core.mjs.JsKind
import app.radiolab.core.tr
import app.radiolab.ui.components.Body
import app.radiolab.ui.components.LabField
import app.radiolab.ui.components.Mono
import app.radiolab.ui.components.Panel
import app.radiolab.ui.components.SecondaryButton
import app.radiolab.ui.components.Small
import app.radiolab.ui.theme.Lab

private const val LANGUAGE = "language"

/** What the scripts of the Flipper can use: shown instead of the Python guide while a .js file is open. */
@Composable
internal fun ScriptGuide(state: CodeState) {
    val name = state.scriptModule
    val query = state.guideQuery.trim()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (name == null) item { LabField(tr("Cerca una funzione", "Find a function"), state.guideQuery) { state.guideQuery = it } }
        else item { SecondaryButton(tr("Tutti i moduli", "All modules")) { state.scriptModule = null } }
        when {
            name == LANGUAGE -> item { LanguagePanel() }
            name != null -> {
                val m = FlipperApi.modules.first { it.name == name }
                item { ModuleHead(m) }
                items(m.entries) { JsRow(state, owner(m), it) }
                val types = types(m)
                for (t in types) {
                    item { Mono(t.name + (t.parent?.let { tr(", come ", ", like ") + it } ?: ""), Modifier.padding(top = 8.dp), color = Lab.CyanText) }
                    if (t.doc.isNotEmpty()) item { Small(t.doc) }
                    items(t.entries) { JsRow(state, if (it.kind == JsKind.PROPERTY) "" else ".", it) }
                }
            }
            query.length >= 2 -> {
                val found = FlipperApi.modules.flatMap { m -> (m.entries + types(m).flatMap { it.entries }).filter { query.lowercase() in it.name.lowercase() || query.lowercase() in it.doc.lowercase() }.map { m to it } }.distinctBy { it.second }.sortedBy { !it.second.name.contains(query, true) }.take(80)
                if (found.isEmpty()) item { Body(tr("Nessuna funzione con questo nome.", "No function with this name."), dim = true) }
                items(found) { (m, e) -> JsRow(state, if (e in m.entries) owner(m) else ".", e, tr("Modulo ${title(m)}", "Module ${title(m)}")) }
            }
            else -> {
                item { ModuleRow(tr("Il linguaggio mJS", "The mJS language"), tr("Che cosa manca rispetto al JavaScript dei browser.", "What is missing compared with the JavaScript of browsers."), mono = false) { state.scriptModule = LANGUAGE } }
                items(FlipperApi.modules) { m -> ModuleRow(title(m), m.doc) { state.scriptModule = m.name } }
            }
        }
    }
}

private fun title(m: JsGroup) = if (m.name == FlipperApi.GLOBALS) tr("sempre disponibili", "always available") else m.name

/** Name usually given to what `require()` returns. */
private fun owner(m: JsGroup) = if (m.name == FlipperApi.GLOBALS) "" else m.name.substringAfterLast('/').split('_').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar(Char::uppercase) }.joinToString("") + "."

/** The types that a module hands out, directly or through one of them. */
private fun types(m: JsGroup): List<JsGroup> {
    val out = LinkedHashMap<String, JsGroup>()
    fun add(e: JsEntry) {
        val t = FlipperApi.type(e.type) ?: return
        if (t.name in out) return
        out[t.name] = t
        t.entries.forEach(::add)
    }
    m.entries.forEach(::add)
    return out.values.toList()
}

@Composable
private fun ModuleHead(m: JsGroup) = Panel(title(m)) {
    Small(m.doc)
    if (m.name != FlipperApi.GLOBALS) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Lab.Screen).padding(8.dp)) {
        for (n in m.needs + m.name) Mono("let ${n.substringAfterLast('/').split('_').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar(Char::uppercase) }.joinToString("")} = require(\"$n\");", color = Lab.CyanText)
    }
    m.feature?.let { Small(tr("Non tutti i firmware lo hanno. Si può chiedere con doesSdkSupport([\"$it\"]).", "Not every firmware has it. doesSdkSupport([\"$it\"]) tells.")) }
}

@Composable
private fun JsRow(state: CodeState, owner: String, e: JsEntry, where: String? = null) {
    val d = state.active
    val insert = when (e.kind) { JsKind.FUNCTION -> "$owner${e.name}("; JsKind.VALUE -> "$owner${e.name}"; JsKind.PROPERTY -> "${e.name}: " }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Lab.Panel)
            .clickable(enabled = d?.handle != null, onClickLabel = tr("Inserisci nello script", "Insert into the script")) { d?.handle?.insert(insert) }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Mono(owner + e.signature, color = Lab.AmberText)
        if (where != null) Small(where)
        Small(e.doc)
        for (p in e.parameters) if (p.doc.isNotEmpty() || p.choices.isNotEmpty()) Column(Modifier.padding(start = 12.dp)) {
            Mono(p.name, color = Lab.CyanText)
            Small(listOf(p.choices.joinToString(tr(" o ", " or ")) { "\"$it\"" }, p.doc).filter { it.isNotEmpty() }.joinToString(". "))
        }
    }
}

@Composable
private fun LanguagePanel() = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Panel(tr("Il linguaggio mJS", "The mJS language")) {
        Small(tr("Il Flipper esegue gli script con mJS, un interprete piccolissimo che conosce solo una parte di JavaScript. Il controllo sotto l'editor segnala quello che non accetta.", "The Flipper runs scripts with mJS, a very small interpreter that knows only a part of JavaScript. The check under the editor reports what it does not accept."))
        for ((a, b) in listOf(
            tr("Confronti", "Comparisons") to tr("solo === e !==: con == lo script si ferma", "only === and !==: with == the script stops"),
            tr("Variabili", "Variables") to tr("let, con il punto e virgola alla fine", "let, with a semicolon at the end"),
            tr("Funzioni", "Functions") to tr("function (a, b) { … }, senza =>. Quando parte, una funzione vede solo le variabili globali e i suoi argomenti", "function (a, b) { … }, without =>. When it runs, a function sees only the global variables and its arguments"),
            tr("Cicli", "Loops") to tr("while e for (let i = 0; i < n; i++); non esistono do e for…of", "while and for (let i = 0; i < n; i++); there is no do and no for…of"),
            tr("Testi", "Texts") to tr("\"a\" + (5).toString(): un numero va convertito prima di unirlo; niente `…`", "\"a\" + (5).toString(): a number has to be converted before joining it; no `…`"),
            tr("Errori", "Errors") to tr("non si intercettano: niente try. die(\"messaggio\") termina lo script", "they cannot be caught: no try. die(\"message\") ends the script"),
            tr("Mancano", "Missing") to tr("Math, JSON, Date, switch, class, new, espressioni regolari, map e filter delle liste", "Math, JSON, Date, switch, class, new, regular expressions, map and filter of lists"),
        )) Column {
            Mono(a, color = Lab.AmberText)
            Small(b)
        }
    }
    Panel(tr("Che cosa sa RadioLab", "What RadioLab knows")) {
        Small(tr("Uno script gira sul Flipper e da solo non manda niente al telefono. print() scrive sullo schermo del Flipper, che si può guardare dal vivo; per avere dati, lo script li scrive in un file con il modulo storage e il telefono lo copia.", "A script runs on the Flipper and by itself sends nothing to the phone. print() writes on the screen of the Flipper, which can be watched live; to get data, the script writes them to a file with the storage module and the phone copies it."))
        Small(tr("Le descrizioni seguono l'SDK JavaScript ${FlipperApi.SDK}. I firmware alternativi ne hanno varianti: quello che conta è la risposta del tuo Flipper.", "The descriptions follow the JavaScript SDK ${FlipperApi.SDK}. Alternative firmwares have variants of it: what counts is the answer of your Flipper."))
    }
}
