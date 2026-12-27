package app.radiolab.ui.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import app.radiolab.core.code.PythonSyntax
import app.radiolab.core.code.Syntax
import app.radiolab.core.code.Token
import app.radiolab.core.code.TokenKind
import app.radiolab.core.notebook.Block
import app.radiolab.core.notebook.Inline
import app.radiolab.core.notebook.Markdown
import app.radiolab.core.notebook.Tex
import app.radiolab.core.tr
import app.radiolab.ui.components.Note
import app.radiolab.ui.theme.Lab
import app.radiolab.ui.theme.LocalMono

/** Text of a notebook. [image] reads a picture of the project by its path. */
@Composable
fun MarkdownView(source: String, modifier: Modifier = Modifier, image: (String) -> ImageBitmap?) {
    val blocks = remember(source) { Markdown.parse(source) }
    Blocks(blocks, modifier, image)
}

@Composable
private fun Blocks(blocks: List<Block>, modifier: Modifier, image: (String) -> ImageBitmap?): Unit = Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
    val type = MaterialTheme.typography
    for (b in blocks) when (b) {
        is Block.Heading -> Rich(
            b.text,
            when (b.level) { 1 -> type.headlineSmall; 2 -> type.titleLarge; 3 -> type.titleMedium; else -> type.titleSmall },
            Modifier.padding(top = if (b.level <= 2) 4.dp else 2.dp).semantics { heading() },
        )
        is Block.Paragraph -> Rich(b.text, type.bodyLarge)
        is Block.Item -> Row(Modifier.padding(start = 4.dp + 18.dp * b.depth)) {
            Text(b.marker, Modifier.widthIn(min = 18.dp).padding(end = 6.dp), style = type.bodyLarge, color = Lab.AmberText)
            Rich(b.text, type.bodyLarge, Modifier.weight(1f))
        }
        is Block.Code -> CodeText(b.text, Syntax.forFile("x." + when (b.language) { "python", "" -> "py"; "javascript" -> "js"; else -> b.language }), Modifier.clip(RoundedCornerShape(8.dp)).background(Lab.Screen))
        is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(Lab.Cyan))
            Blocks(b.blocks, Modifier.padding(start = 12.dp).weight(1f), image)
        }
        is Block.Formula -> TexView(b.source, Modifier.padding(vertical = 4.dp))
        is Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Lab.Line))
        is Block.Table -> Table(b)
        is Block.Image -> {
            val picture = remember(b.path) { image(b.path) }
            if (picture != null) Image(picture, b.description, Modifier.fillMaxWidth().heightIn(max = 420.dp), contentScale = ContentScale.Inside)
            else Note(tr("Immagine non trovata nel progetto: ${b.path}", "Picture not found in the project: ${b.path}"))
        }
    }
}

/** Text with bold, code, links and formulas on the line of writing. */
@Composable
private fun Rich(parts: List<Inline>, style: TextStyle, modifier: Modifier = Modifier, align: TextAlign? = null) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val mono = LocalMono.current
    val size = if (style.fontSize.isSpecified) style.fontSize else 16.sp
    val inks = remember(parts, size, density) {
        val setter = TexSetter(measurer, density, with(density) { size.toPx() } * 1.06f, Lab.Text)
        parts.filterIsInstance<Inline.Formula>().associate { it.source to setter.set(Tex.parse(it.source), 1) }
    }
    val text = remember(parts, mono) {
        buildAnnotatedString {
            for (p in parts) when (p) {
                is Inline.Text -> withStyle(
                    SpanStyle(
                        fontWeight = if (p.bold) FontWeight.Bold else null, fontStyle = if (p.italic) FontStyle.Italic else null,
                        color = if (p.link != null) Lab.CyanText else Color.Unspecified, textDecoration = if (p.link != null) TextDecoration.Underline else null,
                    ),
                ) { append(p.text) }
                is Inline.Code -> withStyle(SpanStyle(fontFamily = mono, fontSize = size * 0.9f, background = Lab.PanelHigh)) { append(p.text) }
                is Inline.Formula -> appendInlineContent(p.source, p.source)
                Inline.Break -> append('\n')
            }
        }
    }
    val content = inks.mapValues { (source, ink) ->
        // Tall formulas are centred on the line, the others stand on the line of writing and may hang below it.
        val tall = ink.below > with(density) { size.toPx() } * 0.42f
        with(density) {
            InlineTextContent(Placeholder(ink.width.toSp(), (if (tall) ink.above + ink.below else ink.above).toSp(), if (tall) PlaceholderVerticalAlign.Center else PlaceholderVerticalAlign.AboveBaseline)) {
                Canvas(Modifier.fillMaxSize().semantics { contentDescription = source }) { ink.draw(this, 0f, ink.above) }
            }
        }
    }
    val links = parts.mapNotNull { (it as? Inline.Text)?.link }.distinct()
    val uri = LocalUriHandler.current
    val open = if (links.size != 1) Modifier else Modifier.clickable(onClickLabel = links[0]) { try { uri.openUri(links[0]) } catch (_: Exception) { } }
    Text(text, modifier.then(open), style = style.copy(lineHeight = style.lineHeight * 1.08f), textAlign = align, inlineContent = content)
}

/** Every column is as wide as its longest cell, up to a limit after which text wraps; the cells of a row share its height. */
@Composable
private fun Table(t: Block.Table) = Box(Modifier.horizontalScroll(rememberScrollState())) {
    val columns = t.header.size
    val rows = listOf(t.header) + t.rows
    Layout({
        val style = MaterialTheme.typography.bodyMedium
        Box(Modifier.background(Lab.PanelHigh))
        for (r in t.rows) Box(Modifier.background(Lab.Line))
        for ((n, r) in rows.withIndex()) for (c in 0 until columns) {
            val align = when (t.align[c]) { 'c' -> TextAlign.Center; 'r' -> TextAlign.End; else -> TextAlign.Start }
            Rich(r[c], if (n == 0) style.copy(fontWeight = FontWeight.SemiBold) else style, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), align)
        }
    }) { all, _ ->
        val fills = all.take(rows.size)
        val cells = all.drop(rows.size)
        val widths = IntArray(columns) { c -> rows.indices.maxOf { cells[it * columns + c].maxIntrinsicWidth(Constraints.Infinity) }.coerceAtMost(260.dp.roundToPx()) }
        val texts = cells.mapIndexed { n, m -> m.measure(Constraints.fixedWidth(widths[n % columns])) }
        val heights = IntArray(rows.size) { r -> (0 until columns).maxOf { texts[r * columns + it].height } }
        val line = 1.dp.roundToPx()
        val width = widths.sum()
        val drawn = fills.mapIndexed { r, m -> m.measure(Constraints.fixed(width, if (r == 0) heights[0] else line)) }
        layout(width, heights.sum() + line * (rows.size - 1)) {
            var y = 0
            for (r in rows.indices) {
                drawn[r].place(0, if (r == 0) 0 else y + heights[r])
                var x = 0
                for (c in 0 until columns) { texts[r * columns + c].place(x, y); x += widths[c] }
                y += heights[r] + if (r == 0) 0 else line
            }
        }
    }
}

internal fun color(kind: TokenKind): Color = when (kind) {
    TokenKind.PLAIN, TokenKind.BRACKET -> Lab.Text
    TokenKind.KEYWORD -> Lab.AmberText
    TokenKind.BUILTIN, TokenKind.NUMBER -> Lab.CyanText
    TokenKind.STRING -> Lab.Good
    TokenKind.COMMENT, TokenKind.OPERATOR -> Lab.TextDim
    TokenKind.DEFINITION -> Lab.Warning
    TokenKind.DECORATOR -> Lab.Violet
}

private fun coloured(text: String, syntax: Syntax?): AnnotatedString = buildAnnotatedString {
    if (syntax == null) { append(text); return@buildAnnotatedString }
    var state = 0
    val tokens = ArrayList<Token>()
    for ((i, line) in text.split('\n').withIndex()) {
        if (i > 0) append('\n')
        tokens.clear()
        state = syntax.line(line, state, tokens)
        for (t in tokens) withStyle(SpanStyle(color = color(t.kind))) { append(line, t.start, t.end) }
    }
}

/** A program that is not being edited, with the colours of the editor. */
@Composable
internal fun CodeText(text: String, syntax: Syntax? = PythonSyntax, modifier: Modifier = Modifier, fontSize: Int = 13) {
    val coloured = remember(text, syntax) { coloured(text, syntax) }
    Box(modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Text(coloured, Modifier.padding(10.dp), style = TextStyle(fontFamily = LocalMono.current, fontSize = fontSize.sp, lineHeight = (fontSize * 1.45f).sp, color = Lab.Text), softWrap = false)
    }
}
