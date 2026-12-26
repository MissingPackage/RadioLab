package app.radiolab.core.mjs

import app.radiolab.core.Tr
import app.radiolab.core.mjs.MjsTokenKind.END
import app.radiolab.core.mjs.MjsTokenKind.KEYWORD
import app.radiolab.core.mjs.MjsTokenKind.NAME
import app.radiolab.core.mjs.MjsTokenKind.NUMBER
import app.radiolab.core.mjs.MjsTokenKind.STRING
import app.radiolab.core.mjs.MjsTokenKind.SYMBOL

/** A piece of a script; [at] is where it begins. */
sealed class Node(val at: MjsToken)

class NameNode(at: MjsToken) : Node(at) { val name get() = at.text }
class NumberNode(at: MjsToken) : Node(at) {
    val value: Double = if (at.text.startsWith("0x", true)) at.text.drop(2).toLongOrNull(16)?.toDouble() ?: 0.0 else at.text.toDouble()
}
class StringNode(at: MjsToken) : Node(at) { val value = MjsTokens.stringValue(at.text) }

/** true, false, null, undefined and this. */
class WordNode(at: MjsToken) : Node(at)
class ArrayNode(at: MjsToken, val items: List<Node>) : Node(at)
class ObjectNode(at: MjsToken, val fields: List<Pair<MjsToken, Node>>) : Node(at)
class FunctionNode(at: MjsToken, val name: MjsToken?, val parameters: List<MjsToken>, val body: BlockNode) : Node(at)
class MemberNode(val owner: Node, val name: MjsToken) : Node(owner.at)
class IndexNode(val owner: Node, val key: Node) : Node(owner.at)
class CallNode(val function: Node, val arguments: List<Node>, val open: MjsToken) : Node(function.at)
class UnaryNode(at: MjsToken, val of: Node) : Node(at)
class PostfixNode(val of: Node, val operator: MjsToken) : Node(of.at)
class BinaryNode(val left: Node, val operator: MjsToken, val right: Node) : Node(left.at)
class AssignNode(val target: Node, val operator: MjsToken, val value: Node) : Node(target.at)
class ChoiceNode(val condition: Node, val yes: Node, val no: Node) : Node(condition.at)

class Declaration(val name: MjsToken, val value: Node?)
class DeclareNode(at: MjsToken, val names: List<Declaration>) : Node(at)
class BlockNode(at: MjsToken, val statements: List<Node>) : Node(at)
class IfNode(at: MjsToken, val condition: Node, val yes: Node, val no: Node?) : Node(at)
class ForNode(at: MjsToken, val start: Node, val condition: Node, val step: Node, val body: Node) : Node(at)
class ForInNode(at: MjsToken, val declared: Boolean, val name: MjsToken, val over: Node, val body: Node) : Node(at)
class WhileNode(at: MjsToken, val condition: Node, val body: Node) : Node(at)
class ReturnNode(at: MjsToken, val value: Node?) : Node(at)

/** break and continue. */
class JumpNode(at: MjsToken) : Node(at)
class ExpressionsNode(at: MjsToken, val expressions: List<Node>) : Node(at)

/** What stops mJS from reading a script. It is not an exception of the program: it is shown at [token]. */
class MjsSyntaxException(val token: MjsToken, val text: Tr) : Exception(text.toString())

/**
 * Reads a script with the grammar of mJS, which is a part of JavaScript with rules of its own: for
 * example the three parts of a `for` cannot be empty and `else` cannot follow a semicolon.
 */
class MjsParser(private val tokens: List<MjsToken>) {
    private var i = 0
    private val token: MjsToken get() = tokens[i]
    private val next: MjsToken get() = tokens[(i + 1).coerceAtMost(tokens.size - 1)]

    fun script(): BlockNode {
        val first = token
        return BlockNode(first, statements(null)).also { if (token.kind != END) fail(token, Tr("Questa } non chiude niente", "This } closes nothing")) }
    }

    private fun advance(): MjsToken = tokens[i].also { if (i < tokens.size - 1) i++ }
    private fun has(symbol: String) = token.isSymbol(symbol)
    private fun fail(t: MjsToken, text: Tr): Nothing = throw MjsSyntaxException(t, text)

    private fun expect(symbol: String): MjsToken {
        if (has(symbol)) return advance()
        unexpected(symbol)
    }

    /** Explains the token that does not fit, if possible with what to write in its place. */
    private fun unexpected(wanted: String? = null): Nothing {
        val t = token
        val before = tokens.getOrNull(i - 1)
        fun s(symbol: String) = t.isSymbol(symbol)
        val touching = next.start == t.end
        val text = when {
            s("`") -> Tr("Le stringhe tra accenti gravi non esistono in mJS: usa \"testo \" + x.toString()", "mJS has no strings between backquotes: use \"text \" + x.toString()")
            s(">") && before?.isSymbol("=") == true && before.end == t.start -> Tr("Le funzioni freccia non esistono in mJS: scrivi function (x) { return x; }", "mJS has no arrow functions: write function (x) { return x; }")
            s(".") && touching && next.isSymbol(".") -> Tr("I tre punti (…) non esistono in mJS: elenca i valori uno per uno", "mJS does not know the three dots: list the values one by one")
            s(".") && next.kind == NUMBER -> Tr("In mJS un numero non può cominciare con il punto: scrivi 0.${next.text}", "A number cannot begin with a point in mJS: write 0.${next.text}")
            (s(".") || s("?")) && before?.isSymbol("?") == true && before.end == t.start -> Tr("?. e ?? non esistono in mJS: controlla il valore con if (x === undefined)", "mJS has no ?. nor ??: check the value with if (x === undefined)")
            (s("*") || s("*=")) && before?.isSymbol("*") == true && before.end == t.start -> Tr("** non esiste in mJS: usa pow() del modulo math", "mJS has no **: use pow() of the math module")
            s("/") || s("/=") -> Tr("Qui manca un valore. Le espressioni regolari non esistono in mJS: usa indexOf() e slice()", "A value is missing here. mJS has no regular expressions: use indexOf() and slice()")
            t.isKeyword("else") -> Tr("In mJS else deve seguire una graffa chiusa: scrivi if (…) { … } else { … }", "In mJS else must follow a closed brace: write if (…) { … } else { … }")
            t.isKeyword("in") -> Tr("L'operatore in vale soltanto dentro for (let k in …): confronta o[k] con undefined", "The operator in works only inside for (let k in …): compare o[k] with undefined")
            t.kind == KEYWORD && t.text in MISSING -> missing(t)
            before?.kind == NAME && before.text == "async" || before?.kind == NAME && before.text == "await" -> Tr("async e await non esistono in mJS: per aspettare usa delay() o il modulo event_loop", "mJS has no async nor await: to wait, use delay() or the event_loop module")
            t.kind == NAME && t.text == "of" -> forOf()
            before?.isKeyword("new") == true -> missing(before)
            t.kind == END && wanted != null -> Tr("Il file finisce prima del previsto: manca $wanted", "The file ends too early: $wanted is missing")
            t.kind == END -> Tr("Il file finisce a metà di un'istruzione", "The file ends in the middle of a statement")
            before?.kind == NUMBER && before.end == t.start -> badNumber(before, t)
            wanted != null -> Tr("Qui serve $wanted, invece c'è ${t.text.short()}", "$wanted was expected here, not ${t.text.short()}")
            else -> Tr("${t.text.short()} non può stare qui", "${t.text.short()} cannot be here")
        }
        fail(if (t.kind == END && before != null) before else t, text)
    }

    private fun String.short() = if (length > 24) take(23) + "…" else this

    private fun missing(t: MjsToken) = when (t.text) {
        "new" -> Tr("new non esiste in mJS: scrivi per esempio Uint8Array([1, 2])", "mJS has no new: write for example Uint8Array([1, 2])")
        "switch", "case", "default" -> Tr("switch non esiste in mJS: usa if … else if …", "mJS has no switch: use if … else if …")
        "do" -> Tr("do … while non esiste in mJS: usa while (true) con break", "mJS has no do … while: use while (true) with break")
        "try", "catch", "throw", "finally" -> Tr("mJS non sa intercettare gli errori: controlla i valori restituiti, o termina con die(\"messaggio\")", "mJS cannot catch errors: check the values returned, or end with die(\"message\")")
        "delete" -> Tr("delete non esiste in mJS: assegna undefined al campo", "mJS has no delete: set the field to undefined")
        "instanceof" -> Tr("instanceof non esiste in mJS: usa typeof", "mJS has no instanceof: use typeof")
        else -> Tr("${t.text} non esiste in mJS", "mJS has no ${t.text}")
    }

    private fun forOf() = Tr("for … of non esiste in mJS: scrivi for (let i = 0; i < lista.length; i++)", "mJS has no for … of: write for (let i = 0; i < list.length; i++)")

    private fun badNumber(number: MjsToken, rest: MjsToken) = Tr("${number.text}${rest.text} non è un numero per mJS: valgono 12, 1.5, 1e3 e 0xFF", "${number.text}${rest.text} is not a number for mJS: write 12, 1.5, 1e3 or 0xFF")

    // Statements

    private fun statements(end: String?): List<Node> {
        val out = ArrayList<Node>()
        while (token.kind != END && !(end != null && has(end))) {
            if (end == null && has("}")) return out
            out += statement()
            while (has(";")) advance()
        }
        return out
    }

    private fun block(): BlockNode {
        val open = expect("{")
        val inside = statements("}")
        if (token.kind == END) fail(open, Tr("Questa { non viene mai chiusa", "This { is never closed"))
        advance()
        return BlockNode(open, inside)
    }

    private fun statement(): Node {
        val t = token
        if (t.kind == KEYWORD) when (t.text) {
            "let", "var", "const" -> return declaration()
            "return" -> return returned()
            "for" -> return loop()
            "while" -> {
                advance()
                expect("(")
                val condition = expression()
                expect(")")
                return WhileNode(t, condition, statementOrBlock())
            }
            "break", "continue" -> return JumpNode(advance())
            "if" -> return condition()
            in MISSING -> fail(t, missing(t))
        }
        if (has("{")) return block()
        if (has(";")) return BlockNode(advance(), emptyList())
        newerSyntax(t)
        val out = arrayListOf(expression())
        while (has(",")) {
            advance()
            out += expression()
        }
        if (has(":") && out.size == 1 && out[0] is NameNode) fail(t, Tr("Le etichette non esistono in mJS", "mJS has no labels"))
        checkEnd()
        return ExpressionsNode(t, out)
    }

    /** mJS takes these words for names and stops only when it runs the line. */
    private fun newerSyntax(t: MjsToken) {
        if (t.kind != NAME || next.firstOfLine) return
        val follows = next.kind == NAME || next.kind == STRING || next.kind == KEYWORD || next.isSymbol("{") || next.isSymbol("*")
        if (!follows) return
        when (t.text) {
            "class" -> fail(t, Tr("Le classi non esistono in mJS: usa un oggetto con dentro delle funzioni", "mJS has no classes: use an object with functions inside"))
            "import", "export" -> fail(t, Tr("import ed export non esistono in mJS: usa require(\"modulo\") o load(percorso)", "mJS has no import nor export: use require(\"module\") or load(path)"))
        }
    }

    /** Two statements on one line without a semicolon are legal for mJS, but almost always a mistake such as a number written badly. */
    private fun checkEnd() {
        val before = tokens[i - 1]
        if (before.kind == NUMBER && before.end == token.start && (token.kind == NAME || token.kind == NUMBER)) fail(before, badNumber(before, token))
    }

    private fun statementOrBlock(): Node = if (has("{")) block() else statement()

    private fun condition(): Node {
        val t = advance()
        expect("(")
        val condition = expression()
        expect(")")
        val yes = statementOrBlock()
        val no = if (token.isKeyword("else")) {
            advance()
            statementOrBlock()
        } else null
        return IfNode(t, condition, yes, no)
    }

    private fun declaration(): DeclareNode {
        val t = advance()
        val names = ArrayList<Declaration>()
        while (true) {
            if (has("{") || has("[")) fail(token, Tr("mJS non sa smontare oggetti e liste: scrivi let a = o.a;", "mJS cannot take objects and lists apart: write let a = o.a;"))
            if (token.kind == KEYWORD) fail(token, Tr("${token.text} è una parola riservata: scegli un altro nome", "${token.text} is a reserved word: choose another name"))
            if (token.kind != NAME) unexpected()
            val name = advance()
            val value = if (has("=")) {
                advance()
                expression()
            } else null
            names += Declaration(name, value)
            if (has(",")) {
                advance()
                if (has(";") || token.kind == END) break
                continue
            }
            if (has(";") || token.kind == END) break
            if (token.kind == NAME && token.text == "of") fail(token, forOf())
            val last = tokens[i - 1]
            if (last.kind == NUMBER && last.end == token.start) fail(last, badNumber(last, token))
            // Where the statement ends and not where the next one begins: there the semicolon goes.
            if (token.firstOfLine || has("}")) fail(last, Tr("Dopo ${t.text} serve il punto e virgola: mJS non lo aggiunge da solo", "A semicolon is needed after ${t.text}: mJS does not add it by itself"))
            unexpected(";")
        }
        return DeclareNode(t, names)
    }

    private fun returned(): Node {
        val t = advance()
        if (has(";") || has("}") || token.kind == END) return ReturnNode(t, null)
        // mJS goes on reading the following line as the value, or as another statement if it cannot be one.
        if (token.firstOfLine && token.kind == KEYWORD && token.text !in VALUES) return ReturnNode(t, null)
        return ReturnNode(t, expression())
    }

    private fun loop(): Node {
        val t = advance()
        expect("(")
        val declares = token.isKeyword("let")
        val name = if (declares) next else token
        val after = tokens.getOrNull(i + if (declares) 2 else 1)
        if (name.kind == NAME && after?.isKeyword("in") == true) {
            repeat(if (declares) 3 else 2) { advance() }
            val over = expression()
            expect(")")
            return ForInNode(t, declares, name, over, statementOrBlock())
        }
        if (token.isKeyword("var") || token.isKeyword("const")) fail(token, Tr("Dentro for mJS accetta soltanto let", "Inside for, mJS accepts only let"))
        fun part(end: String): Node {
            if (has(end)) fail(token, Tr("In mJS le tre parti di for non possono essere vuote: per ripetere sempre usa while (true)", "In mJS none of the three parts of a for can be empty: to repeat forever use while (true)"))
            return expression()
        }
        val start = if (declares) declaration() else part(";")
        expect(";")
        val condition = part(";")
        expect(";")
        val step = part(")")
        if (has(",")) fail(token, Tr("In mJS la terza parte di for contiene una sola espressione", "In mJS the third part of a for holds one expression only"))
        expect(")")
        return ForNode(t, start, condition, step, statementOrBlock())
    }

    // Expressions, from the weakest operator to the strongest

    private fun expression(): Node {
        val left = choice()
        if (token.kind == SYMBOL && token.text in ASSIGNMENTS) {
            if (has("=") && next.isSymbol(">") && next.start == token.end) {
                advance()
                unexpected()
            }
            val operator = advance()
            if (left !is NameNode && left !is MemberNode && left !is IndexNode) fail(operator, Tr("A sinistra di ${operator.text} serve una variabile", "A variable is needed on the left of ${operator.text}"))
            return AssignNode(left, operator, expression())
        }
        return left
    }

    private fun choice(): Node {
        val condition = binary(0)
        if (!has("?")) return condition
        advance()
        val yes = choice()
        expect(":")
        return ChoiceNode(condition, yes, choice())
    }

    private fun binary(level: Int): Node {
        if (level == LEVELS.size) return unary()
        var left = binary(level + 1)
        while (token.kind == SYMBOL && token.text in LEVELS[level]) left = BinaryNode(left, advance(), binary(level + 1))
        return left
    }

    private fun unary(): Node {
        if ((token.kind == SYMBOL && token.text in UNARY) || token.isKeyword("typeof")) return UnaryNode(advance(), unary())
        val value = chain()
        return if (has("++") || has("--")) PostfixNode(value, advance()) else value
    }

    private fun chain(): Node {
        var value = literal()
        while (true) {
            value = when {
                has("[") -> {
                    advance()
                    val key = expression()
                    expect("]")
                    IndexNode(value, key)
                }
                has("(") -> {
                    val open = advance()
                    val arguments = ArrayList<Node>()
                    while (!has(")")) {
                        if (token.kind == END) fail(open, Tr("Questa ( non viene mai chiusa", "This ( is never closed"))
                        arguments += expression()
                        if (has(",")) advance() else if (!has(")")) separated(open, ")")
                    }
                    advance()
                    CallNode(value, arguments, open)
                }
                has(".") -> {
                    advance()
                    if (token.kind == KEYWORD) fail(token, Tr("${token.text} è una parola riservata: scrivi [\"${token.text}\"]", "${token.text} is a reserved word: write [\"${token.text}\"]"))
                    if (token.kind != NAME) unexpected()
                    MemberNode(value, advance())
                }
                else -> return value
            }
        }
    }

    /** mJS does not mind a missing comma, which is nearly always a slip. */
    private fun separated(open: MjsToken, end: String) {
        if (token.kind == END) fail(open, Tr("Questa ${open.text} non viene mai chiusa", "This ${open.text} is never closed"))
        val before = tokens[i - 1]
        if (before.kind == NUMBER && before.end == token.start) fail(before, badNumber(before, token))
        unexpected(if (token.kind == SYMBOL) end else ",")
    }

    private fun literal(): Node {
        val t = token
        return when (t.kind) {
            NAME -> {
                if ((t.text == "async" || t.text == "await") && (next.isKeyword("function") || next.kind == NAME) && !next.firstOfLine) {
                    advance()
                    unexpected()
                }
                NameNode(advance())
            }
            NUMBER -> NumberNode(advance())
            STRING -> {
                if ('\n' in t.text || t.text.length < 2 || t.text.last() != t.text[0]) fail(t, Tr("Questa stringa non viene chiusa sulla stessa riga", "This string is not closed on the same line"))
                StringNode(advance())
            }
            KEYWORD -> when (t.text) {
                "true", "false", "null", "undefined", "this" -> WordNode(advance())
                "function" -> function()
                else -> unexpected()
            }
            SYMBOL -> when (t.text) {
                "(" -> {
                    advance()
                    val inside = expression()
                    if (has(",")) fail(token, Tr("Più espressioni tra parentesi non sono ammesse in mJS", "mJS does not accept several expressions between parentheses"))
                    expect(")")
                    // The function of "(x) => …" is recognised only after its parameters.
                    if (has("=") && next.isSymbol(">") && next.start == token.end) {
                        advance()
                        unexpected()
                    }
                    inside
                }
                "[" -> {
                    advance()
                    val items = ArrayList<Node>()
                    while (!has("]")) {
                        if (token.kind == END) fail(t, Tr("Questa [ non viene mai chiusa", "This [ is never closed"))
                        items += expression()
                        if (has(",")) advance() else if (!has("]")) separated(t, "]")
                    }
                    advance()
                    ArrayNode(t, items)
                }
                "{" -> objectLiteral()
                else -> unexpected()
            }
            END -> unexpected()
        }
    }

    private fun objectLiteral(): Node {
        val open = advance()
        val fields = ArrayList<Pair<MjsToken, Node>>()
        while (!has("}")) {
            val key = token
            when {
                key.kind == END -> fail(open, Tr("Questa { non viene mai chiusa", "This { is never closed"))
                key.kind == NUMBER -> fail(key, Tr("In mJS i nomi dei campi non possono essere numeri: scrivi \"${key.text}\"", "In mJS a field cannot be named with a number: write \"${key.text}\""))
                key.kind == KEYWORD -> fail(key, Tr("${key.text} è una parola riservata: scrivila tra virgolette", "${key.text} is a reserved word: write it between quotes"))
                key.isSymbol("[") -> fail(key, Tr("In mJS il nome di un campo non si può calcolare qui: scrivi o[nome] = valore;", "In mJS the name of a field cannot be computed here: write o[name] = value;"))
                key.kind != NAME && key.kind != STRING -> unexpected()
            }
            advance()
            if (has("(")) fail(key, Tr("Scrivi ${key.text}: function (…) { … }", "Write ${key.text}: function (…) { … }"))
            if (has(",") || has("}")) fail(key, Tr("mJS vuole nome e valore: scrivi ${key.text}: ${key.text}", "mJS wants name and value: write ${key.text}: ${key.text}"))
            expect(":")
            fields += key to expression()
            if (has(",")) advance() else if (!has("}")) separated(open, "}")
        }
        advance()
        return ObjectNode(open, fields)
    }

    private fun function(): Node {
        val t = advance()
        if (has("*")) fail(token, Tr("I generatori (function*) non esistono in mJS", "mJS has no generators (function*)"))
        val name = if (token.kind == NAME) advance() else null
        val open = expect("(")
        val parameters = ArrayList<MjsToken>()
        while (!has(")")) {
            if (has("{") || has("[")) fail(token, Tr("Un parametro in mJS è soltanto un nome", "In mJS a parameter is just a name"))
            if (token.kind != NAME) unexpected()
            parameters += advance()
            if (has("=")) fail(token, Tr("In mJS i parametri non hanno un valore predefinito: controlla if (${parameters.last().text} === undefined)", "In mJS parameters have no default value: check if (${parameters.last().text} === undefined)"))
            if (has(",")) advance() else if (!has(")")) separated(open, ")")
        }
        advance()
        return FunctionNode(t, name, parameters, block())
    }

    companion object {
        /** Words of JavaScript that mJS reserves but refuses. */
        val MISSING = setOf("case", "catch", "delete", "do", "instanceof", "new", "switch", "throw", "try", "void", "with", "debugger", "default", "finally")
        private val VALUES = setOf("true", "false", "null", "undefined", "this", "function", "typeof")
        private val UNARY = setOf("!", "~", "++", "--", "-", "+")
        val ASSIGNMENTS = setOf("=", "+=", "-=", "*=", "/=", "%=", "<<=", ">>=", ">>>=", "&=", "^=", "|=")
        private val LEVELS = listOf(setOf("||"), setOf("&&"), setOf("|"), setOf("^"), setOf("&"), setOf("==", "!=", "===", "!=="), setOf("<", "<=", ">", ">="), setOf("<<", ">>", ">>>"), setOf("+", "-"), setOf("*", "/", "%"))
    }
}
