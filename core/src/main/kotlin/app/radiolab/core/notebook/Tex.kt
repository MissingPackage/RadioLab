package app.radiolab.core.notebook

/** A formula as a tree, ready to be measured and drawn. */
sealed interface Tex {
    class Row(val items: List<Tex>) : Tex

    class Symbol(val text: String, val kind: Kind) : Tex {
        enum class Kind {
            /** Letters of variables, in italics. */
            VARIABLE,

            /** Digits, Greek capitals, punctuation. */
            PLAIN,

            /** Names such as sin, and text. */
            UPRIGHT,
            BOLD,

            /** With thin spaces around, unless they are signs. */
            BINARY,
            RELATION,

            /** Sums and integrals, drawn larger. */
            LARGE,
        }
    }

    class Fraction(val top: Tex, val bottom: Tex, val line: Boolean = true) : Tex
    class Root(val body: Tex, val index: Tex?) : Tex

    /** With [limits] the parts go above and below the base. */
    class Script(val base: Tex, val below: Tex?, val above: Tex?, val limits: Boolean) : Tex

    /** Delimiters as tall as the content. An empty one is not drawn. */
    class Fenced(val open: String, val body: Tex, val close: String) : Tex
    class Accent(val mark: Mark, val body: Tex) : Tex { enum class Mark { HAT, TILDE, BAR, VECTOR, DOT, DOUBLE_DOT, UNDERLINE } }

    /** [align] has one letter per column: l, c or r. */
    class Grid(val rows: List<List<Tex>>, val align: String) : Tex

    /** Width in em, negative to come closer. */
    class Space(val em: Double) : Tex

    companion object {
        /** Never fails: a command that is not known appears with its name. */
        fun parse(source: String): Tex = Parser(source).run { row { false } }
    }
}

private class Parser(private val s: String) {
    private var i = 0

    fun row(end: () -> Boolean): Tex {
        val items = ArrayList<Tex>()
        while (i < s.length && !end()) {
            val c = s[i]
            when {
                c.isWhitespace() -> i++
                c == '%' -> while (i < s.length && s[i] != '\n') i++
                c == '^' || c == '_' -> scripts(items)
                c == '\'' -> {
                    var n = 0
                    while (i < s.length && s[i] == '\'') { n++; i++ }
                    attach(items, null, Tex.Symbol("′".repeat(n), Tex.Symbol.Kind.PLAIN))
                }
                c == '}' || c == '&' -> i++ // Without its other half: ignored.
                else -> atom()?.let { items += it }
            }
        }
        return items.singleOrNull() ?: Tex.Row(items)
    }

    private fun scripts(items: MutableList<Tex>) {
        val up = s[i++] == '^'
        val part = argument()
        attach(items, if (up) null else part, if (up) part else null)
    }

    private fun attach(items: MutableList<Tex>, below: Tex?, above: Tex?) {
        val last = items.removeLastOrNull() ?: Tex.Row(emptyList())
        items += if (last is Tex.Script && (below == null || last.below == null) && (above == null || last.above == null)) Tex.Script(last.base, below ?: last.below, above ?: last.above, last.limits)
        else if (last is Tex.Script && above != null && last.above != null && below == null) Tex.Script(last.base, last.below, Tex.Row(listOf(last.above, above)), last.limits)
        else Tex.Script(last, below, above, last is Tex.Symbol && (last.text in LIMITS))
    }

    /** What a command or a script takes: a group in braces or a single item. */
    private fun argument(): Tex {
        while (i < s.length && s[i].isWhitespace()) i++
        if (i >= s.length) return Tex.Row(emptyList())
        if (s[i] == '{') return group()
        // Without braces only one digit: \frac12 is a half.
        if (s[i].isDigit()) return Tex.Symbol(s[i++].toString(), Tex.Symbol.Kind.PLAIN)
        return atom() ?: Tex.Row(emptyList())
    }

    private fun group(): Tex {
        i++
        return row { s[i] == '}' }.also { if (i < s.length) i++ }
    }

    private fun raw(): String {
        while (i < s.length && s[i].isWhitespace()) i++
        if (i >= s.length || s[i] != '{') return if (i < s.length) s[i++].toString() else ""
        val from = ++i
        var depth = 1
        while (i < s.length) {
            if (s[i] == '\\') i++ else if (s[i] == '{') depth++ else if (s[i] == '}' && --depth == 0) break
            i++
        }
        return s.substring(from, i.coerceAtMost(s.length)).also { i++ }
    }

    private fun atom(): Tex? {
        val c = s[i]
        if (c == '{') return group()
        if (c == '\\') return command()
        if (c.isDigit()) {
            val from = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.' && s.getOrNull(i + 1)?.isDigit() == true)) i++
            return Tex.Symbol(s.substring(from, i), Tex.Symbol.Kind.PLAIN)
        }
        i++
        return when {
            c.isLetter() -> Tex.Symbol(c.toString(), Tex.Symbol.Kind.VARIABLE)
            c == '-' -> Tex.Symbol("−", Tex.Symbol.Kind.BINARY)
            c == '*' -> Tex.Symbol("∗", Tex.Symbol.Kind.BINARY)
            c == '+' -> Tex.Symbol("+", Tex.Symbol.Kind.BINARY)
            c == '=' || c == '<' || c == '>' || c == ':' -> Tex.Symbol(c.toString(), Tex.Symbol.Kind.RELATION)
            c == '~' -> Tex.Space(0.33)
            c == ',' || c == ';' -> Tex.Row(listOf(Tex.Symbol(c.toString(), Tex.Symbol.Kind.PLAIN), Tex.Space(0.17)))
            else -> Tex.Symbol(c.toString(), Tex.Symbol.Kind.PLAIN)
        }
    }

    private fun name(): String {
        i++
        if (i >= s.length) return ""
        if (!s[i].isLetter()) return s[i++].toString()
        val from = i
        while (i < s.length && s[i] in LETTERS) i++
        if (i == from) i++
        return s.substring(from, i)
    }

    private fun command(): Tex? {
        val at = i
        val name = name()
        SYMBOLS[name]?.let { (text, kind) -> return Tex.Symbol(text, kind) }
        if (name in FUNCTIONS) return Tex.Symbol(FUNCTIONS.getValue(name), Tex.Symbol.Kind.UPRIGHT)
        SPACES[name]?.let { return Tex.Space(it) }
        ACCENTS[name]?.let { return Tex.Accent(it, argument()) }
        return when (name) {
            "frac", "dfrac", "tfrac", "cfrac" -> Tex.Fraction(argument(), argument())
            "binom" -> Tex.Fenced("(", Tex.Fraction(argument(), argument(), line = false), ")")
            "sqrt" -> {
                while (i < s.length && s[i].isWhitespace()) i++
                val index = if (i < s.length && s[i] == '[') { i++; row { s[i] == ']' }.also { i++ } } else null
                Tex.Root(argument(), index)
            }
            "text", "mathrm", "textrm", "operatorname", "mathsf", "texttt", "mathtt" -> Tex.Symbol(raw().let { if (name == "mathrm") it.replace(" ", "") else it }.replace("\\_", "_").replace("\\%", "%").replace("\\,", " "), Tex.Symbol.Kind.UPRIGHT)
            "mathbf", "boldsymbol", "textbf", "bm" -> Tex.Symbol(SYMBOLS[raw().also { inner = it }.removePrefix("\\")]?.first ?: inner, Tex.Symbol.Kind.BOLD)
            "mathcal", "mathbb", "mathit", "mathfrak" -> raw().let { t -> Tex.Symbol(if (name == "mathbb") t.map { DOUBLE[it] ?: it.toString() }.joinToString("") else t, if (name == "mathbb") Tex.Symbol.Kind.PLAIN else Tex.Symbol.Kind.VARIABLE) }
            "left" -> {
                val open = delimiter()
                val body = row { s.startsWith("\\right", i) && s.getOrNull(i + 6)?.isLetter() != true }
                val close = if (i < s.length) { i += 6; delimiter() } else ""
                Tex.Fenced(open, body, close)
            }
            "right" -> { delimiter(); null }
            "big", "Big", "bigg", "Bigg", "bigl", "bigr", "Bigl", "Bigr", "displaystyle", "textstyle", "limits", "nolimits", "mathstrut", "nonumber", "scriptstyle" -> null
            "begin" -> environment()
            "end" -> { raw(); null }
            "\\" -> null
            "" -> null
            else -> Tex.Symbol(s.substring(at, i), Tex.Symbol.Kind.UPRIGHT)
        }
    }

    private var inner = ""

    private fun delimiter(): String {
        while (i < s.length && s[i].isWhitespace()) i++
        if (i >= s.length) return ""
        if (s[i] == '\\') return name().let { n -> SYMBOLS[n]?.first ?: DELIMITERS[n] ?: "" }
        return s[i++].let { if (it == '.') "" else it.toString() }
    }

    private fun environment(): Tex {
        val name = raw().removeSuffix("*")
        val columns = if (name == "array") raw().filter { it in "lcr" } else ""
        val rows = ArrayList<List<Tex>>()
        var cells = ArrayList<Tex>()
        fun ends() = s.startsWith("\\end", i)
        while (true) {
            cells += row { s[i] == '&' || s.startsWith("\\\\", i) || ends() }
            if (i < s.length && s[i] == '&') { i++; continue }
            // A last empty row comes from a line break before \end.
            if (cells.size > 1 || (cells[0] as? Tex.Row)?.items?.isEmpty() != true) rows += cells
            cells = ArrayList()
            if (i >= s.length) break
            if (ends()) { i += 4; raw(); break }
            i += 2
        }
        val align = when (name) {
            "cases" -> "ll"
            "aligned", "align", "split" -> "rl"
            else -> columns.ifEmpty { "c" }
        }
        val grid = Tex.Grid(rows, align)
        return when (name) {
            "pmatrix" -> Tex.Fenced("(", grid, ")")
            "bmatrix" -> Tex.Fenced("[", grid, "]")
            "vmatrix" -> Tex.Fenced("|", grid, "|")
            "Vmatrix" -> Tex.Fenced("‖", grid, "‖")
            "cases" -> Tex.Fenced("{", grid, "")
            else -> grid
        }
    }

    private companion object {
        val LETTERS = ('a'..'z') + ('A'..'Z')
        val LIMITS = setOf("∑", "∏", "⋃", "⋂", "lim", "max", "min", "sup", "inf", "arg max", "arg min")
        val SPACES = mapOf("," to 0.17, ":" to 0.22, ">" to 0.22, ";" to 0.28, " " to 0.33, "!" to -0.17, "quad" to 1.0, "qquad" to 2.0)
        val DELIMITERS = mapOf("{" to "{", "}" to "}", "|" to "‖")
        val DOUBLE = mapOf('R' to "ℝ", 'C' to "ℂ", 'N' to "ℕ", 'Z' to "ℤ", 'Q' to "ℚ", 'P' to "ℙ", 'E' to "𝔼")
        val ACCENTS = mapOf(
            "hat" to Tex.Accent.Mark.HAT, "widehat" to Tex.Accent.Mark.HAT, "tilde" to Tex.Accent.Mark.TILDE, "widetilde" to Tex.Accent.Mark.TILDE, "bar" to Tex.Accent.Mark.BAR,
            "overline" to Tex.Accent.Mark.BAR, "vec" to Tex.Accent.Mark.VECTOR, "dot" to Tex.Accent.Mark.DOT, "ddot" to Tex.Accent.Mark.DOUBLE_DOT, "underline" to Tex.Accent.Mark.UNDERLINE,
        )
        val FUNCTIONS = listOf(
            "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "exp", "log", "ln", "lg", "lim", "max", "min", "sup", "inf", "det", "dim", "ker",
            "arg", "gcd", "Pr", "deg", "hom", "mod",
        ).associateWith { it } + mapOf("bmod" to "mod", "argmax" to "arg max", "argmin" to "arg min")

        val SYMBOLS: Map<String, Pair<String, Tex.Symbol.Kind>> = buildMap {
            fun put(kind: Tex.Symbol.Kind, vararg pairs: String) { for (p in pairs) put(p.substringBefore(' '), p.substringAfter(' ') to kind) }
            put(
                Tex.Symbol.Kind.VARIABLE,
                "alpha α", "beta β", "gamma γ", "delta δ", "epsilon ϵ", "varepsilon ε", "zeta ζ", "eta η", "theta θ", "vartheta ϑ", "iota ι", "kappa κ", "lambda λ", "mu μ", "nu ν", "xi ξ",
                "pi π", "rho ρ", "sigma σ", "tau τ", "upsilon υ", "phi ϕ", "varphi φ", "chi χ", "psi ψ", "omega ω", "ell ℓ", "imath ı", "jmath ȷ",
            )
            put(
                Tex.Symbol.Kind.PLAIN,
                "Gamma Γ", "Delta Δ", "Theta Θ", "Lambda Λ", "Xi Ξ", "Pi Π", "Sigma Σ", "Phi Φ", "Psi Ψ", "Omega Ω", "infty ∞", "partial ∂", "nabla ∇", "hbar ℏ", "Re ℜ", "Im ℑ", "angle ∠",
                "degree °", "circ ∘", "prime ′", "ldots …", "dots …", "cdots ⋯", "vdots ⋮", "ddots ⋱", "forall ∀", "exists ∃", "emptyset ∅", "varnothing ∅", "% %", "_ _", "# #", "& &", "$ $", "{ {", "} }",
                "langle ⟨", "rangle ⟩", "lfloor ⌊", "rfloor ⌋", "lceil ⌈", "rceil ⌉", "vert |", "Vert ‖", "| ‖", "lvert |", "rvert |", "lVert ‖", "rVert ‖", "neg ¬", "top ⊤", "bot ⊥", "star ⋆", "dagger †", "checkmark ✓",
            )
            put(
                Tex.Symbol.Kind.BINARY,
                "times ×", "cdot ·", "pm ±", "mp ∓", "div ÷", "ast ∗", "oplus ⊕", "ominus ⊖", "otimes ⊗", "odot ⊙", "wedge ∧", "land ∧", "vee ∨", "lor ∨", "cap ∩", "cup ∪", "setminus ∖", "bullet •",
            )
            put(
                Tex.Symbol.Kind.RELATION,
                "le ≤", "leq ≤", "ge ≥", "geq ≥", "ne ≠", "neq ≠", "approx ≈", "sim ∼", "simeq ≃", "cong ≅", "equiv ≡", "propto ∝", "ll ≪", "gg ≫", "in ∈", "notin ∉", "ni ∋", "subset ⊂", "subseteq ⊆", "supset ⊃",
                "supseteq ⊇", "to →", "rightarrow →", "longrightarrow ⟶", "leftarrow ←", "gets ←", "leftrightarrow ↔", "Rightarrow ⇒", "implies ⇒", "Leftarrow ⇐", "Leftrightarrow ⇔", "iff ⇔", "mapsto ↦", "uparrow ↑",
                "downarrow ↓", "mid ∣", "parallel ∥", "perp ⊥", "triangleq ≜",
            )
            put(Tex.Symbol.Kind.LARGE, "sum ∑", "prod ∏", "int ∫", "iint ∬", "oint ∮", "bigcup ⋃", "bigcap ⋂")
        }
    }
}
