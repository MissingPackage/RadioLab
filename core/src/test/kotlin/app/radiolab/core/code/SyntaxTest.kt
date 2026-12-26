package app.radiolab.core.code

import org.junit.Assert.assertEquals
import org.junit.Test

class SyntaxTest {
    private fun tokens(s: Syntax, text: String): List<Pair<String, TokenKind>> {
        var state = 0
        return text.split('\n').flatMap { l ->
            val out = ArrayList<Token>()
            state = s.line(l, state, out)
            // Pieces cover the whole line, in order.
            assertEquals(l, out.joinToString("") { l.substring(it.start, it.end) })
            out.map { l.substring(it.start, it.end) to it.kind }
        }.filter { it.first.isNotBlank() }
    }

    private fun kind(s: Syntax, text: String, piece: String) = tokens(s, text).first { piece in it.first }.second

    @Test fun python() {
        assertEquals(TokenKind.KEYWORD, kind(PythonSyntax, "for x in y:", "for"))
        assertEquals(TokenKind.DEFINITION, kind(PythonSyntax, "def fft(x):", "fft"))
        assertEquals(TokenKind.DECORATOR, kind(PythonSyntax, "@a.b", "@a.b"))
        assertEquals(TokenKind.OPERATOR, kind(PythonSyntax, "a @ b", "@"))
        assertEquals(TokenKind.COMMENT, kind(PythonSyntax, "x = 1  # for", "# for"))
        assertEquals(TokenKind.STRING, kind(PythonSyntax, "x = f\"a # b\" + 1", "a # b"))
        assertEquals(TokenKind.STRING, kind(PythonSyntax, "'it\\'s' + 1", "it\\'s"))
        for (n in listOf("1e-9", "0xFF", "1_000.5", ".5", "2j")) assertEquals(n, TokenKind.NUMBER, kind(PythonSyntax, "x = $n + y", n))
        assertEquals(TokenKind.PLAIN, kind(PythonSyntax, "a.print", "a.print"))
        assertEquals(TokenKind.PLAIN, kind(PythonSyntax, "match = 1", "match"))
        assertEquals(TokenKind.KEYWORD, kind(PythonSyntax, "match x:", "match"))
    }

    @Test fun longStringsContinueOnTheNextLines() {
        val t = tokens(PythonSyntax, "a = \"\"\"one\n'two' # three\nfour\"\"\" + b")
        assertEquals(listOf("\"\"\"one", "'two' # three", "four\"\"\""), t.filter { it.second == TokenKind.STRING }.map { it.first })
        assertEquals(TokenKind.COMMENT, kind(JavaScriptSyntax, "/* a\nlet b */ let c", "let b"))
        assertEquals(TokenKind.STRING, kind(JavaScriptSyntax, "`a\nlet b` + 1", "let b"))
    }

    @Test fun indentation() {
        fun after(s: String) = PythonSyntax.indentAfter(s).length
        assertEquals(4, after("if x:"))
        assertEquals(8, after("    for i in x:  # comment"))
        assertEquals(0, after("x = 1"))
        assertEquals(4, after("f("))
        assertEquals(0, after("x = 'a:'"))
        assertEquals(0, after("# note:"))
        assertEquals(4, after("        return x"))
        assertEquals(8, after("        returned = 1"))
        assertEquals(4, JavaScriptSyntax.indentAfter("function f() {").length)
    }
}
