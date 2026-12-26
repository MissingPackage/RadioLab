package app.radiolab.core.notebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    private fun show(list: List<Inline>): String = list.joinToString("") { p ->
        when (p) {
            is Inline.Text -> (if (p.bold) "B" else "") + (if (p.italic) "I" else "") + (if (p.link != null) "L" else "") + "(${p.text})"
            is Inline.Code -> "C(${p.text})"
            is Inline.Formula -> "F(${p.source})"
            Inline.Break -> "/"
        }
    }

    private fun show(b: Block): String = when (b) {
        is Block.Heading -> "h${b.level} ${show(b.text)}"
        is Block.Paragraph -> "p ${show(b.text)}"
        is Block.Code -> "code[${b.language}] ${b.text}"
        is Block.Item -> "${"-".repeat(b.depth)}${b.marker} ${show(b.text)}"
        is Block.Quote -> "quote ${b.blocks.map(::show)}"
        is Block.Table -> "table ${b.header.map(::show)} ${b.align} ${b.rows.map { r -> r.map(::show) }}"
        is Block.Formula -> "formula ${b.source}"
        is Block.Image -> "image ${b.description} ${b.path}"
        Block.Rule -> "rule"
    }

    private fun check(source: String, vararg expected: String) = assertEquals(expected.toList(), Markdown.parse(source).map(::show))

    @Test fun blocks() {
        check("# Title #\ntext\nmore\n\nother", "h1 (Title)", "p (text more)", "p (other)")
        check("```python\nx = 1\n\n# no\n```\nend", "code[python] x = 1\n\n# no", "p (end)")
        check("- a\n- b\n  - c\n    d\n1. e\n\n2) f\n\nend", "• (a)", "• (b)", "-• (c d)", "1. (e)", "2. (f)", "p (end)")
        check("> one\n> - two\n\n---\n***", "quote [p (one), • (two)]", "rule", "rule")
        check("| a | b |\n|:-:|--:|\n| 1 | `x|y` |\n| 2 |", "table [(a), (b)] cr [[(1), C(x|y)], [(2), ]]")
        check("text\n$$\nE = mc^2\n$$\n$\$a$$ then", "p (text)", "formula E = mc^2", "formula a", "p (then)")
        check("\\begin{align}\na &= b\n\\end{align}", "formula \\begin{align}\na &= b\n\\end{align}")
        check("![a map](results/map.png)", "image a map results/map.png")
    }

    @Test fun inlines() {
        check("a **b *c*** d", "p (a )B(b )BI(c)( d)")
        check("_it_ and snake_case_name __bold__", "p I(it)( and snake_case_name )B(bold)")
        check("2 * 3 * 4 and \\*this\\*", "p (2 * 3 * 4 and *this*)")
        check("`a*b*c` ``x`y``", "p C(a*b*c)( )C(x`y)")
        check("so \$x_1 * y_2\$ costs \$5 or \$6", "p (so )F(x_1 * y_2)( costs \$5 or \$6)")
        check("[the **docs**](https://example.org \"t\")", "p L(the )BL(docs)")
        check("one  \ntwo\\\nthree", "p (one)/(two)/(three)")
        check("**open and *never", "p (**open and *never)")
    }

    private fun show(t: Tex): String = when (t) {
        is Tex.Row -> t.items.joinToString(" ", "[", "]") { show(it) }
        is Tex.Symbol -> t.text
        is Tex.Fraction -> "(${show(t.top)}${if (t.line) "/" else "¦"}${show(t.bottom)})"
        is Tex.Root -> "√${t.index?.let { "{${show(it)}}" } ?: ""}(${show(t.body)})"
        is Tex.Script -> show(t.base) + (if (t.limits) "!" else "") + (t.below?.let { "_" + show(it) } ?: "") + (t.above?.let { "^" + show(it) } ?: "")
        is Tex.Fenced -> "<${t.open} ${show(t.body)} ${t.close}>"
        is Tex.Accent -> "${t.mark}(${show(t.body)})"
        is Tex.Grid -> t.align + t.rows.joinToString(";", "{", "}") { r -> r.joinToString(",") { show(it) } }
        is Tex.Space -> "~"
    }

    private fun tex(source: String, expected: String) = assertEquals(expected, show(Tex.parse(source)))

    @Test fun formulas() {
        tex("x_i^2", "x_i^2")
        tex("P_r = P_0 - 10 n \\log_{10} d", "[P_r = P_0 − 10 n log_10 d]")
        tex("\\frac{a+b}2", "([a + b]/2)")
        tex("\\sqrt[3]{x}+\\sqrt 2", "[√{3}(x) + √(2)]")
        tex("\\sum_{n=0}^{N-1} x[n]e^{-j2\\pi kn/N}", "[∑!_[n = 0]^[N − 1] x [ n ] e^[− j 2 π k n / N]]")
        tex("\\left( \\frac12 \\right)^2", "<( (1/2) )>^2")
        tex("f'(t)", "[f^′ ( t )]")
        tex("\\hat x \\overline{ab}", "[HAT(x) BAR([a b])]")
        tex("\\begin{cases} 0 & t < 0 \\\\ 1 \\end{cases}", "<{ ll{0,[t < 0];1} >")
        tex("\\begin{aligned} a &= b \\\\ c &= d \\\\ \\end{aligned}", "rl{a,[= b];c,[= d]}")
        tex("\\text{SNR in dB}\\,\\mathrm{d}t", "[SNR in dB ~ d t]")
        tex("\\binom{n}{k}", "<( (n¦k) )>")
        tex("\\left\\| v \\right.", "<‖ v >")
    }

    @Test fun brokenFormulasNeverFail() {
        for (s in listOf("", "\\", "{", "}", "x^", "_", "\\frac", "\\frac{a", "\\left(", "\\right)", "\\begin{pmatrix} 1 & 2", "\\sqrt[", "\\text{", "&", "\\unknown{x}", "a % comment", "\\begin", "\\end{x}", "''")) Tex.parse(s)
        assertTrue("\\unknown" in show(Tex.parse("\\unknown x")))
        val pieces = listOf("\\frac", "{", "}", "^", "_", "x", "\\left(", "\\right)", "\\begin{cases}", "\\end{cases}", "&", "\\\\", "[", "]", "\\sqrt", "$", "**", "`", "|", "\n", "- ", "> ")
        val r = java.util.Random(1)
        repeat(3000) {
            val s = List(r.nextInt(14)) { pieces[r.nextInt(pieces.size)] }.joinToString("")
            Tex.parse(s)
            Markdown.parse(s)
        }
    }
}
