package app.radiolab.core.mjs

import app.radiolab.core.Tr

/** ERROR stops the script on the Flipper; WARNING lets it run, perhaps not as intended. */
enum class MjsSeverity { ERROR, WARNING }

class MjsProblem(val severity: MjsSeverity, val token: MjsToken, private val text: Tr) {
    val line: Int get() = token.line
    val column: Int get() = token.column
    val message: String get() = text.toString()
}

/** Result of reading a script without running it. */
class MjsReport(val problems: List<MjsProblem>, val modules: List<String>, private val types: Map<String, String>) {
    val errors: Int get() = problems.count { it.severity == MjsSeverity.ERROR }
    val warnings: Int get() = problems.size - errors

    /** Type of a global variable such as `File` or `module:storage`, if it can be told from the text. */
    fun typeOf(variable: String): String? = types[variable]
}

/**
 * Looks for what would stop a script on the Flipper: JavaScript that mJS does not have, names that do
 * not exist, wrong arguments. It cannot see values known only while the script runs, so a script
 * without problems may still fail.
 */
object MjsCheck {
    /** Largest interval of the beacon: the firmware keeps it in one byte. */
    const val MAX_INTERVAL = 255
    const val MIN_INTERVAL = 20
    const val MAX_ADVERTISEMENT = 31

    fun check(text: String): MjsReport {
        val tokens = MjsTokens.split(text)
        val problems = ArrayList<MjsProblem>()
        for (t in tokens) if (t.isSymbol("==") || t.isSymbol("!=")) problems += MjsProblem(MjsSeverity.ERROR, t, Tr("mJS si ferma su ${t.text}: scrivi ${t.text}=", "mJS stops at ${t.text}: write ${t.text}="))
        val script = try {
            MjsParser(tokens).script()
        } catch (e: MjsSyntaxException) {
            problems += MjsProblem(MjsSeverity.ERROR, e.token, e.text)
            // With the text only partly understood, the other checks would report things that are not there.
            return MjsReport(problems.sortedBy { it.token.start }, emptyList(), emptyMap())
        } catch (_: StackOverflowError) {
            problems += MjsProblem(MjsSeverity.ERROR, tokens[0], Tr("Troppe parentesi una dentro l'altra", "Too many parentheses inside each other"))
            return MjsReport(problems, emptyList(), emptyMap())
        }
        val analysis = Analysis(problems)
        analysis.run(script)
        return MjsReport(problems.sortedBy { it.token.start }, analysis.modules.keys.toList(), analysis.globalTypes())
    }
}

private class Variable(val token: MjsToken?, var type: String?)

/** [function] is the function whose call creates this scope, null for the blocks inside it. */
private class Scope(val parent: Scope?, val function: FunctionNode?) {
    val names = HashMap<String, Variable>()

    /** Names declared further down in the same block, to tell "too early" from "does not exist". */
    var later: Map<String, MjsToken> = emptyMap()
}

private class Analysis(private val problems: MutableList<MjsProblem>) {
    val modules = LinkedHashMap<String, MjsToken>()
    private val global = Scope(null, null)
    private val assignments = HashMap<String, MutableList<AssignNode>>()

    /** Bodies are examined after everything else: when they are called, the global names exist. */
    private val bodies = ArrayDeque<Pair<FunctionNode, Scope>>()
    private var loadsOthers = false
    private var subscribes: MjsToken? = null
    private var runsLoop = false
    private var loops = 0
    private var inFunction = false

    fun globalTypes(): Map<String, String> = global.names.mapNotNull { (n, v) -> v.type?.let { n to it } }.toMap()

    private fun error(t: MjsToken, it: String, en: String) { problems += MjsProblem(MjsSeverity.ERROR, t, Tr(it, en)) }
    private fun warn(t: MjsToken, it: String, en: String) { problems += MjsProblem(MjsSeverity.WARNING, t, Tr(it, en)) }

    fun run(script: BlockNode) {
        collect(script)
        statements(script.statements, global)
        inFunction = true
        while (bodies.isNotEmpty()) {
            val (f, scope) = bodies.removeFirst()
            loops = 0
            val inside = Scope(scope, f)
            for (p in f.parameters) inside.names[p.text] = Variable(p, null)
            statements(f.body.statements, inside)
        }
        subscribes?.let { if (!runsLoop) warn(it, "Le funzioni iscritte agli eventi partono solo dopo eventLoop.run(), che qui manca", "Functions subscribed to events start only after eventLoop.run(), which is missing here") }
    }

    /** Finds the assignments of the whole script: a name changed anywhere may change type. */
    private fun collect(n: Node?) {
        when (n) {
            null, is NameNode, is NumberNode, is StringNode, is WordNode, is JumpNode -> Unit
            is ArrayNode -> n.items.forEach(::collect)
            is ObjectNode -> n.fields.forEach { collect(it.second) }
            is FunctionNode -> collect(n.body)
            is MemberNode -> collect(n.owner)
            is IndexNode -> { collect(n.owner); collect(n.key) }
            is CallNode -> { collect(n.function); n.arguments.forEach(::collect) }
            is UnaryNode -> collect(n.of)
            is PostfixNode -> collect(n.of)
            is BinaryNode -> { collect(n.left); collect(n.right) }
            is AssignNode -> {
                (n.target as? NameNode)?.let { assignments.getOrPut(it.name) { ArrayList() } += n }
                collect(n.target)
                collect(n.value)
            }
            is ChoiceNode -> { collect(n.condition); collect(n.yes); collect(n.no) }
            is DeclareNode -> n.names.forEach { collect(it.value) }
            is BlockNode -> n.statements.forEach(::collect)
            is IfNode -> { collect(n.condition); collect(n.yes); collect(n.no) }
            is ForNode -> { collect(n.start); collect(n.condition); collect(n.step); collect(n.body) }
            is ForInNode -> { collect(n.over); collect(n.body) }
            is WhileNode -> { collect(n.condition); collect(n.body) }
            is ReturnNode -> collect(n.value)
            is ExpressionsNode -> n.expressions.forEach(::collect)
        }
    }

    // Statements

    private fun statements(list: List<Node>, scope: Scope) {
        val later = HashMap<String, MjsToken>()
        for (s in list) {
            if (s is DeclareNode) for (d in s.names) later.putIfAbsent(d.name.text, d.name)
            if (s is ExpressionsNode) for (e in s.expressions) if (e is FunctionNode && e.name != null) later.putIfAbsent(e.name.text, e.name)
        }
        scope.later = later
        for (s in list) statement(s, scope)
    }

    private fun inside(n: Node, scope: Scope) = if (n is BlockNode) statements(n.statements, Scope(scope, null)) else statement(n, scope)

    private fun statement(n: Node, scope: Scope) {
        when (n) {
            is DeclareNode -> for (d in n.names) {
                d.value?.let { visit(it, scope) }
                declare(d.name, d.value?.let { type(it, scope) }, scope, known = d.value != null)
            }
            is BlockNode -> inside(n, scope)
            is IfNode -> {
                visit(n.condition, scope)
                inside(n.yes, scope)
                n.no?.let { inside(it, scope) }
            }
            is ForNode -> {
                val own = Scope(scope, null)
                if (n.start is DeclareNode) statement(n.start, own) else visit(n.start, own)
                visit(n.condition, own)
                loop { inside(n.body, own) }
                visit(n.step, own)
            }
            is ForInNode -> {
                visit(n.over, scope)
                val own = Scope(scope, null)
                if (n.declared) own.names[n.name.text] = Variable(n.name, "string") else resolve(n.name, scope)
                loop { inside(n.body, own) }
            }
            is WhileNode -> {
                visit(n.condition, scope)
                loop { inside(n.body, Scope(scope, null)) }
            }
            is ReturnNode -> {
                if (!inFunction) error(n.at, "return può stare solo dentro una funzione: per finire lo script usa die(\"messaggio\")", "return can only be inside a function: to end the script use die(\"message\")")
                n.value?.let { visit(it, scope) }
            }
            is JumpNode -> if (loops == 0) error(n.at, "${n.at.text} può stare solo dentro un ciclo", "${n.at.text} can only be inside a loop")
            is ExpressionsNode -> for (e in n.expressions) {
                visit(e, scope)
                if (e is FunctionNode && e.name == null) warn(e.at, "Questa funzione non ha un nome e nessuno potrà chiamarla", "This function has no name, so nobody can call it")
            }
            else -> visit(n, scope)
        }
    }

    private fun loop(body: () -> Unit) {
        loops++
        body()
        loops--
    }

    private fun declare(name: MjsToken, type: String?, scope: Scope, known: Boolean) {
        val v = Variable(name, type)
        scope.names[name.text] = v
        if (name.text in PREDEFINED && scope === global) warn(name, "${name.text} esiste già in mJS: qui viene sostituito", "${name.text} already exists in mJS: it is replaced here")
        for (a in assignments[name.text].orEmpty()) {
            val given = if (a.operator.text == "=") type(a.value, scope) else if (a.operator.text == "+=") sum(v.type, type(a.value, scope)) else "number"
            if (!known && v.type == null && given != null && assignments.getValue(name.text).size == 1) v.type = given
            else if (given != v.type) v.type = null
        }
    }

    // Expressions

    private fun visit(n: Node, scope: Scope) {
        when (n) {
            is NameNode -> resolve(n.at, scope)
            is ArrayNode -> n.items.forEach { visit(it, scope) }
            is ObjectNode -> n.fields.forEach { visit(it.second, scope) }
            is FunctionNode -> {
                if (n.name != null) scope.names[n.name.text] = Variable(n.name, "function")
                bodies += n to scope
            }
            is MemberNode -> {
                visit(n.owner, scope)
                member(n, scope)
            }
            is IndexNode -> { visit(n.owner, scope); visit(n.key, scope) }
            is CallNode -> call(n, scope)
            is UnaryNode -> visit(n.of, scope)
            is PostfixNode -> visit(n.of, scope)
            is BinaryNode -> {
                visit(n.left, scope)
                visit(n.right, scope)
                operands(n.operator, type(n.left, scope), type(n.right, scope))
            }
            is AssignNode -> {
                visit(n.value, scope)
                visit(n.target, scope)
                if (n.operator.text != "=") operands(n.operator, type(n.target, scope), type(n.value, scope))
            }
            is ChoiceNode -> { visit(n.condition, scope); visit(n.yes, scope); visit(n.no, scope) }
            else -> Unit
        }
    }

    /** mJS never converts numbers and texts into each other. */
    private fun operands(operator: MjsToken, left: String?, right: String?) {
        if (left == null || right == null || operator.text !in ARITHMETIC) return
        val plus = operator.text == "+" || operator.text == "+="
        if (left == "number" && right == "number" || plus && left == "string" && right == "string") return
        val both = setOf(left, right)
        if (plus && both == setOf("string", "number")) error(operator, "mJS non unisce testo e numeri: scrivi x.toString()", "mJS does not join text and numbers: write x.toString()")
        else if (both.all { it in PRIMITIVES }) error(operator, "${operator.text} non funziona tra ${name(left).first} e ${name(right).first}", "${operator.text} does not work between ${name(left).second} and ${name(right).second}")
    }

    private fun name(type: String): Pair<String, String> = when (type) {
        "string" -> "testo" to "text"
        "number" -> "numero" to "number"
        "boolean" -> "vero/falso" to "true/false"
        "array" -> "lista" to "list"
        "object" -> "oggetto" to "object"
        "function" -> "funzione" to "function"
        else -> type to type
    }

    private fun resolve(t: MjsToken, scope: Scope): Variable? {
        var s: Scope? = scope
        var crossed: FunctionNode? = null
        while (s != null) {
            val found = s.names[t.text]
            if (found != null) {
                if (crossed != null && s !== global) {
                    if (s.root() === global) warn(t, "${t.text} esiste solo dentro il suo blocco: quando questa funzione parte può non esserci più. Dichiarala fuori o passala come argomento", "${t.text} exists only inside its block: when this function runs it may be gone. Declare it outside or pass it as an argument")
                    else warn(t, "mJS non conserva le variabili della funzione esterna: ${t.text} c'è solo finché quella è in corso. Passala come argomento", "mJS does not keep the variables of the outer function: ${t.text} is there only while that one is running. Pass it as an argument")
                }
                return found
            }
            if (crossed == null) s.later[t.text]?.let {
                if (it.start > t.start && lookup(t.text, s!!.parent) == null) {
                    error(t, "${t.text} viene creata più sotto, alla riga ${it.line}: mJS legge dall'alto in basso", "${t.text} is created further down, at line ${it.line}: mJS reads from top to bottom")
                    return null
                }
            }
            if (s.function != null) crossed = s.function
            s = s.parent
        }
        if (FlipperApi.globals.entries.any { it.name == t.text } || t.text in HIDDEN) return null
        val hint = MISSING[t.text]
        when {
            hint != null -> error(t, hint.first, hint.second)
            loadsOthers -> warn(t, "${t.text} non è definita qui: deve crearla il file caricato con load()", "${t.text} is not defined here: the file loaded with load() must create it")
            else -> error(t, "${t.text} non è definita", "${t.text} is not defined")
        }
        return null
    }

    private fun Scope.root(): Scope {
        var s = this
        while (s.function == null && s.parent != null) s = s.parent!!
        return s
    }

    private fun lookup(name: String, from: Scope?): Variable? = generateSequence(from) { it.parent }.firstNotNullOfOrNull { it.names[name] }

    private fun entry(n: MemberNode, scope: Scope): JsEntry? = type(n.owner, scope)?.let { members(it) }?.firstOrNull { it.name == n.name.text }

    private fun members(type: String): List<JsEntry>? =
        if (type.startsWith(MODULE)) FlipperApi.module(type.removePrefix(MODULE))?.entries else FlipperApi.type(type)?.let { FlipperApi.members(type) }

    private fun member(n: MemberNode, scope: Scope, called: Boolean = false) {
        val owner = type(n.owner, scope) ?: return
        val list = members(owner) ?: return
        if (list.any { it.name == n.name.text }) return
        val hint = MEMBER_HINTS[n.name.text]?.takeIf { owner in PRIMITIVES }
        val label = if (owner.startsWith(MODULE)) "il modulo ${owner.removePrefix(MODULE)}" to "the ${owner.removePrefix(MODULE)} module" else name(owner)
        val near = list.firstOrNull { it.name.equals(n.name.text, true) } ?: list.filter { distance(it.name, n.name.text) <= 2 }.minByOrNull { distance(it.name, n.name.text) }
        val more = hint ?: near?.let { "forse ${it.name}" to "perhaps ${it.name}" }
        // Reading a missing field of an object gives undefined; everything else stops the script.
        val report = if (called || owner == "string" || owner == "number") ::error else ::warn
        report(n.name, "${n.name.text} non esiste in mJS per ${label.first}" + (more?.let { ": ${it.first}" } ?: ""), "${n.name.text} does not exist in mJS for ${label.second}" + (more?.let { ": ${it.second}" } ?: ""))
    }

    private fun call(n: CallNode, scope: Scope) {
        val f = n.function
        if (f is MemberNode) {
            visit(f.owner, scope)
            member(f, scope, called = true)
        } else visit(f, scope)
        for (a in n.arguments) visit(a, scope)
        val entry = when {
            f is NameNode && lookup(f.name, scope) == null -> FlipperApi.globals.entries.firstOrNull { it.name == f.name }
            f is MemberNode -> entry(f, scope)
            else -> null
        }
        if (entry == null) {
            val t = type(f, scope)
            if (t != null && t != "function" && t != "any") error(n.open, "Questo non è una funzione e non si può chiamare", "This is not a function and cannot be called")
            return
        }
        val at = if (f is MemberNode) f.name else f.at
        if (entry.kind != JsKind.FUNCTION) return error(n.open, "${entry.name} è un valore, non una funzione: togli le parentesi", "${entry.name} is a value, not a function: remove the parentheses")
        arguments(entry, at, n.arguments, scope)
        when {
            f is NameNode && f.name == "require" -> require(n)
            f is NameNode && f.name == "load" -> loadsOthers = true
            f is MemberNode -> method(type(f.owner, scope).orEmpty(), entry, n, scope)
        }
    }

    private fun arguments(entry: JsEntry, at: MjsToken, given: List<Node>, scope: Scope) {
        if (given.size < entry.required) {
            val missing = entry.parameters[given.size].name
            error(at, "A ${entry.name}() manca $missing: ${entry.signature}", "${entry.name}() needs $missing: ${entry.signature}")
        } else if (given.size > entry.most) warn(given[entry.most].at, "${entry.name}() prende al massimo ${entry.most} argomenti: ${entry.signature}", "${entry.name}() takes at most ${entry.most} arguments: ${entry.signature}")
        for ((i, g) in given.withIndex()) {
            val p = entry.parameter(i) ?: continue
            if (p.choices.isNotEmpty() && g is StringNode && g.value !in p.choices) {
                error(g.at, "${p.name} può essere ${p.choices.joinToString(" o ") { "\"$it\"" }}", "${p.name} can be ${p.choices.joinToString(" or ") { "\"$it\"" }}")
                continue
            }
            val t = type(g, scope) ?: continue
            if (t in PRIMITIVES && p.type in PRIMITIVES && t != p.type || p.type == "Contract" && t in PRIMITIVES || p.type == "Uint8Array" && t in PRIMITIVES)
                error(g.at, "${p.name} deve essere ${name(p.type).first}, non ${name(t).first}", "${p.name} must be a ${name(p.type).second}, not a ${name(t).second}")
        }
    }

    private fun require(n: CallNode) {
        val a = n.arguments.firstOrNull() as? StringNode ?: return
        val name = a.value.removePrefix("@flipperdevices/fz-sdk/")
        modules[name]?.let { return error(a.at, "Il modulo $name è già stato caricato alla riga ${it.line}: riusa quella variabile", "The $name module was already loaded at line ${it.line}: use that variable again") }
        modules[name] = a.at
        val module = FlipperApi.module(name) ?: return warn(a.at, "RadioLab non conosce il modulo $name: lo script funziona solo se il firmware ce l'ha", "RadioLab does not know the $name module: the script works only if the firmware has it")
        for (needed in module.needs) if (needed !in modules) error(a.at, "Prima di $name serve require(\"$needed\")", "require(\"$needed\") is needed before $name")
    }

    /** Checks of single functions, on facts read in the sources of the firmware. */
    private fun method(owner: String, entry: JsEntry, n: CallNode, scope: Scope) {
        val a = n.arguments
        when (owner.removePrefix(MODULE) + "." + entry.name) {
            "event_loop.run" -> runsLoop = true
            "event_loop.subscribe" -> {
                if (subscribes == null) subscribes = (n.function as MemberNode).name
                val f = a.getOrNull(1) as? FunctionNode ?: return
                val extra = a.size - 2
                f.parameters.getOrNull(extra + 2)?.let { warn(it, "${it.text} non riceve niente: aggiungi il suo valore dopo la funzione, in fondo a subscribe()", "${it.text} receives nothing: add its value after the function, at the end of subscribe()") }
            }
            "event_loop.timer" -> number(a.getOrNull(1))?.let { if (it < 1) error(a[1].at, "L'intervallo deve essere almeno 1 ms", "The interval must be at least 1 ms") }
            "blebeacon.setConfig" -> {
                bytes(a.getOrNull(0))?.let { if (it != 6) error(a[0].at, "Un indirizzo ha 6 byte, qui sono $it", "An address has 6 bytes, not $it") }
                number(a.getOrNull(1))?.let { if (it < 0 || it > 0x1F) error(a[1].at, "La potenza va da 0x00 a 0x1F: è una posizione in una tabella, non un valore in dBm", "The power goes from 0x00 to 0x1F: it is a position in a table, not a value in dBm") }
                for (i in 2..3) number(a.getOrNull(i))?.let {
                    if (it > MjsCheck.MAX_INTERVAL) error(a[i].at, "Il firmware tiene l'intervallo in un byte: oltre ${MjsCheck.MAX_INTERVAL} ms ne userebbe un altro", "The firmware keeps the interval in one byte: above ${MjsCheck.MAX_INTERVAL} ms it would use another one")
                    else if (it < MjsCheck.MIN_INTERVAL) error(a[i].at, "L'intervallo minimo è ${MjsCheck.MIN_INTERVAL} ms", "The shortest interval is ${MjsCheck.MIN_INTERVAL} ms")
                }
                val shortest = number(a.getOrNull(2))
                val longest = number(a.getOrNull(3))
                if (shortest != null && longest != null && longest < shortest) error(a[3].at, "L'intervallo massimo è più corto del minimo", "The longest interval is shorter than the shortest one")
            }
            "blebeacon.setData" -> bytes(a.getOrNull(0))?.let { if (it > MjsCheck.MAX_ADVERTISEMENT) error(a[0].at, "Un annuncio contiene al massimo ${MjsCheck.MAX_ADVERTISEMENT} byte, qui sono $it", "An advertisement holds at most ${MjsCheck.MAX_ADVERTISEMENT} bytes, not $it") }
        }
        if (entry.name == "makeWith") {
            val view = entry.type
            val known = FlipperApi.properties(view).map { it.name }
            (a.getOrNull(0) as? ObjectNode)?.fields?.forEach { (key, _) -> property(key, field(key), view, known) }
        }
        if (entry.name == "set" && "View" in FlipperApi.lineage(owner) && owner != "View") (a.getOrNull(0) as? StringNode)?.let { property(it.at, it.value, owner, FlipperApi.properties(owner).map { p -> p.name }) }
    }

    private fun field(key: MjsToken) = if (key.kind == MjsTokenKind.STRING) MjsTokens.stringValue(key.text) else key.text

    private fun property(at: MjsToken, name: String, view: String, known: List<String>) {
        if (name in known) return
        val list = known.joinToString(", ")
        if (known.isEmpty()) error(at, "Questa vista non ha opzioni: usa {} e metti gli elementi nel secondo argomento", "This view has no options: use {} and put the elements in the second argument")
        else error(at, "$view non ha l'opzione $name: ci sono $list", "$view has no option $name: there are $list")
    }

    private fun number(n: Node?): Double? = when (n) {
        is NumberNode -> n.value
        is UnaryNode -> if (n.at.text == "-") number(n.of)?.let { -it } else null
        else -> null
    }

    /** Length of `Uint8Array([…])` written in place. */
    private fun bytes(n: Node?): Int? = ((n as? CallNode)?.takeIf { (it.function as? NameNode)?.name == "Uint8Array" }?.arguments?.singleOrNull() as? ArrayNode)?.items?.size

    // Types, as far as the text tells them

    private fun sum(a: String?, b: String?): String? = if (a == b && (a == "string" || a == "number")) a else null

    private fun type(n: Node, scope: Scope): String? = when (n) {
        is StringNode -> "string"
        is NumberNode -> "number"
        is WordNode -> if (n.at.text == "true" || n.at.text == "false") "boolean" else null
        is ArrayNode -> "array"
        is ObjectNode -> null
        is FunctionNode -> "function"
        is NameNode -> {
            val v = lookup(n.name, scope)
            if (v != null) v.type else FlipperApi.globals.entries.firstOrNull { it.name == n.name }?.let { if (it.kind == JsKind.FUNCTION) "function" else it.type }
        }
        is MemberNode -> entry(n, scope)?.let { if (it.kind == JsKind.FUNCTION) "function" else known(it.type) }
        is IndexNode -> if (type(n.owner, scope) == "string") "string" else null
        is CallNode -> called(n, scope)
        is UnaryNode -> when (n.at.text) {
            "!" -> "boolean"
            "typeof" -> "string"
            else -> "number"
        }
        is PostfixNode -> "number"
        is BinaryNode -> when (n.operator.text) {
            "+" -> sum(type(n.left, scope), type(n.right, scope))
            "||", "&&" -> type(n.left, scope)?.takeIf { it == type(n.right, scope) }
            in COMPARISONS -> "boolean"
            else -> "number"
        }
        is AssignNode -> if (n.operator.text == "=") type(n.value, scope) else null
        is ChoiceNode -> type(n.yes, scope)?.takeIf { it == type(n.no, scope) }
        else -> null
    }

    private fun known(type: String) = type.takeIf { it != "any" && it != "void" && it != "object" && !it.startsWith("\"") }

    private fun called(n: CallNode, scope: Scope): String? {
        val f = n.function
        if (f is MemberNode) return entry(f, scope)?.takeIf { it.kind == JsKind.FUNCTION }?.let { known(it.type) }
        if (f !is NameNode || lookup(f.name, scope) != null) return null
        if (f.name == "require") return (n.arguments.firstOrNull() as? StringNode)?.let { FlipperApi.module(it.value) }?.let { MODULE + it.name }
        return FlipperApi.globals.entries.firstOrNull { it.name == f.name }?.let { known(it.type) }
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val new = IntArray(b.length + 1)
            new[0] = i
            for (j in 1..b.length) new[j] = minOf(new[j - 1] + 1, row[j] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = new
        }
        return row[b.length]
    }

    companion object {
        const val MODULE = "module:"
        val PRIMITIVES = setOf("string", "number", "boolean", "array", "function")
        val COMPARISONS = setOf("===", "!==", "==", "!=", "<", ">", "<=", ">=")
        val ARITHMETIC = setOf("+", "-", "*", "/", "%", "+=", "-=", "*=", "/=", "%=")

        /** Names that exist but are of no use to who writes scripts. */
        val HIDDEN = setOf("mkstr", "getMJS", "s2o", "ffi_cb_free", "global")
        val PREDEFINED: Set<String> by lazy { FlipperApi.globals.entries.mapTo(HashSet()) { it.name } }

        /** Things of JavaScript that mJS lacks, with what to use instead. */
        val MISSING = mapOf(
            "Math" to ("Math non esiste in mJS: scrivi let math = require(\"math\"); e poi math.floor(x)" to "mJS has no Math: write let math = require(\"math\"); and then math.floor(x)"),
            "JSON" to ("JSON non esiste in mJS sul Flipper: componi il testo a pezzi, con toString() per i numeri" to "mJS has no JSON on the Flipper: build the text piece by piece, with toString() for numbers"),
            "Date" to ("Date non esiste in mJS: lo script non può leggere l'orologio" to "mJS has no Date: a script cannot read the clock"),
            "setTimeout" to ("setTimeout non esiste in mJS: usa delay() o eventLoop.timer(\"oneshot\", ms)" to "mJS has no setTimeout: use delay() or eventLoop.timer(\"oneshot\", ms)"),
            "setInterval" to ("setInterval non esiste in mJS: usa eventLoop.timer(\"periodic\", ms)" to "mJS has no setInterval: use eventLoop.timer(\"periodic\", ms)"),
            "parseFloat" to ("parseFloat non esiste in mJS: c'è solo parseInt() per i numeri interi" to "mJS has no parseFloat: there is only parseInt() for whole numbers"),
            "Number" to ("Number() non esiste in mJS: usa parseInt()" to "mJS has no Number(): use parseInt()"),
            "String" to ("String() non esiste in mJS: usa x.toString()" to "mJS has no String(): use x.toString()"),
            "Infinity" to ("Infinity non esiste in mJS" to "mJS has no Infinity"),
            "Array" to ("Array() non esiste in mJS: scrivi []" to "mJS has no Array(): write []"),
            "Float32Array" to ("mJS ha solo liste di interi: Int8Array, Int16Array, Int32Array e quelle senza segno" to "mJS has only lists of whole numbers: Int8Array, Int16Array, Int32Array and the unsigned ones"),
            "class" to ("Le classi non esistono in mJS" to "mJS has no classes"),
        )
        val MEMBER_HINTS = mapOf(
            "map" to ("usa un ciclo for" to "use a for loop"), "filter" to ("usa un ciclo for" to "use a for loop"), "forEach" to ("usa un ciclo for" to "use a for loop"),
            "reduce" to ("usa un ciclo for" to "use a for loop"), "join" to ("unisci i testi con + in un ciclo" to "join the texts with + in a loop"),
            "split" to ("usa indexOf() e slice()" to "use indexOf() and slice()"), "substring" to ("usa slice()" to "use slice()"), "substr" to ("usa slice()" to "use slice()"),
            "charAt" to ("scrivi testo[i]" to "write text[i]"), "includes" to ("usa indexOf(x) >= 0" to "use indexOf(x) >= 0"),
            "toFixed" to ("arrotonda con il modulo math, poi toString()" to "round with the math module, then toString()"),
            "pop" to ("usa splice(lista.length - 1, 1)" to "use splice(list.length - 1, 1)"), "shift" to ("usa splice(0, 1)" to "use splice(0, 1)"),
            "concat" to ("unisci con +" to "join with +"), "trim" to ("usa slice()" to "use slice()"), "replace" to ("usa indexOf() e slice()" to "use indexOf() and slice()"),
        )
    }
}
