package app.radiolab.ui.notebook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.radiolab.core.notebook.Tex
import app.radiolab.core.notebook.Tex.Symbol.Kind
import app.radiolab.ui.theme.Lab
import kotlin.math.max

/** A measured part of a formula, in pixels: heights are above and below the line of writing. */
internal class Ink(val width: Float, val above: Float, val below: Float, val draw: DrawScope.(x: Float, y: Float) -> Unit)

/**
 * Places the parts of a formula with the proportions of printed mathematics. The heights of the
 * letters are estimated by class, because text layouts only give those of the whole line.
 */
internal class TexSetter(private val measurer: TextMeasurer, private val density: Density, private val base: Float, private val color: Color) {
    /** 0 is for a formula on its own line, 1 inside the text, 2 and 3 for scripts. */
    fun set(t: Tex, style: Int): Ink {
        val size = base * SIZES[style]
        return when (t) {
            is Tex.Row -> row(t.items, style)
            is Tex.Symbol -> symbol(t, style, size)
            is Tex.Space -> Ink((t.em * size).toFloat(), 0f, 0f) { _, _ -> }
            is Tex.Fraction -> fraction(t, style, size)
            is Tex.Root -> root(t, style, size)
            is Tex.Script -> script(t, style, size)
            is Tex.Fenced -> fenced(t, style, size)
            is Tex.Accent -> accent(t, style, size)
            is Tex.Grid -> grid(t, style, size)
        }
    }

    private fun text(s: String, size: Float, italic: Boolean, bold: Boolean = false, above: Float? = null, below: Float? = null): Ink {
        val style = TextStyle(
            color = color, fontSize = with(density) { size.toSp() }, fontFamily = FontFamily.Serif,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        )
        val layout = measurer.measure(s, style, softWrap = false, maxLines = 1)
        val line = layout.firstBaseline
        val up = above ?: s.maxOf { if (it in SHORT) 0.47f else 0.72f }
        val down = below ?: s.maxOf { if (it in DEEP) 0.22f else 0.02f }
        // The last letter leans out of its box.
        return Ink(layout.size.width + if (italic) size * 0.04f else 0f, up * size, down * size) { x, y -> drawText(layout, topLeft = Offset(x, y - line)) }
    }

    private fun symbol(t: Tex.Symbol, style: Int, size: Float): Ink = when (t.kind) {
        Kind.VARIABLE -> text(t.text, size, italic = true)
        Kind.BOLD -> text(t.text, size, italic = false, bold = true)
        Kind.LARGE -> {
            val s = size * if (style == 0) 1.5f else 1.1f
            val glyph = text(t.text, s, italic = false)
            val shift = AXIS * size - 0.27f * s
            Ink(glyph.width, 0.85f * s + shift, 0.3f * s - shift) { x, y -> glyph.draw(this, x, y - shift) }
        }
        else -> text(t.text, size, italic = false)
    }

    private fun kind(t: Tex): Kind? = ((if (t is Tex.Script) t.base else t) as? Tex.Symbol)?.kind

    private fun row(items: List<Tex>, style: Int): Ink {
        val size = base * SIZES[style]
        val parts = ArrayList<Pair<Float, Ink>>()
        var x = 0f
        var previous: Kind? = null
        var start = true
        for ((i, t) in items.withIndex()) {
            val k = kind(t)
            // After nothing, another sign or an open bracket, minus is a sign and not an operation.
            val opened = (items.getOrNull(i - 1) as? Tex.Symbol)?.text.let { it == "(" || it == "[" || it == "{" || it == "," }
            val operation = k == Kind.BINARY && !start && !opened && previous != Kind.BINARY && previous != Kind.RELATION && i < items.size - 1
            val gap = if (style >= 2) 0f else if (k == Kind.RELATION) 0.27f * size else if (operation) 0.2f * size else 0f
            if (!start) x += gap
            val next = items.getOrNull(i + 1)
            val ink = set(t, style)
            parts += x to ink
            x += ink.width + gap
            val named = (k == Kind.UPRIGHT || k == Kind.LARGE) && next != null && (next as? Tex.Symbol)?.text != "(" && next !is Tex.Fenced && next !is Tex.Space && next !is Tex.Script && kind(next) != Kind.RELATION && kind(next) != Kind.BINARY
            if (named || (k == Kind.UPRIGHT || k == Kind.LARGE) && next is Tex.Script && (next.base as? Tex.Symbol)?.kind == Kind.VARIABLE) x += 0.14f * size
            // A letter before a function name, as in "10 n log d".
            if (next != null && kind(next) == Kind.UPRIGHT && (k == Kind.VARIABLE || k == Kind.PLAIN && (t as? Tex.Symbol)?.text != "(")) x += 0.14f * size
            previous = k
            start = false
        }
        return Ink(x, parts.maxOfOrNull { it.second.above } ?: (0.5f * size), parts.maxOfOrNull { it.second.below } ?: 0f) { ox, y -> for ((dx, p) in parts) p.draw(this, ox + dx, y) }
    }

    private fun thin(size: Float) = max(1f, size * 0.05f)

    private fun fraction(t: Tex.Fraction, style: Int, size: Float): Ink {
        val inner = (style + 1).coerceAtMost(3)
        val top = set(t.top, inner)
        val bottom = set(t.bottom, inner)
        val w = max(top.width, bottom.width) + 0.24f * size
        val axis = AXIS * size
        val gap = size * if (style == 0) 0.2f else 0.13f
        val up = axis + gap + top.below
        val down = gap + bottom.above - axis
        return Ink(w + 0.12f * size, up + top.above, down + bottom.below) { x0, y ->
            val x = x0 + 0.06f * size
            top.draw(this, x + (w - top.width) / 2, y - up)
            bottom.draw(this, x + (w - bottom.width) / 2, y + down)
            if (t.line) drawLine(color, Offset(x, y - axis), Offset(x + w, y - axis), thin(size))
        }
    }

    private fun root(t: Tex.Root, style: Int, size: Float): Ink {
        val body = set(t.body, style)
        val index = t.index?.let { set(it, 3) }
        val gap = 0.14f * size
        val h = max(body.above, 0.6f * size) + gap
        val hook = 0.55f * size
        val lead = max(0f, (index?.width ?: 0f) - 0.3f * size)
        return Ink(lead + hook + body.width + 0.12f * size, h + thin(size) + 0.05f * size, body.below + 0.06f * size) { x0, y ->
            val x = x0 + lead
            val low = y + body.below + 0.04f * size
            val p = Path()
            p.moveTo(x + 0.04f * size, y - 0.24f * size)
            p.lineTo(x + 0.15f * size, y - 0.3f * size)
            p.lineTo(x + 0.3f * size, low)
            p.lineTo(x + hook - 0.04f * size, y - h)
            p.lineTo(x + hook + body.width + 0.08f * size, y - h)
            drawPath(p, color, style = Stroke(thin(size), join = StrokeJoin.Miter))
            index?.draw?.invoke(this, x + 0.28f * size - index.width, y - 0.42f * size)
            body.draw(this, x + hook, y)
        }
    }

    private fun script(t: Tex.Script, style: Int, size: Float): Ink {
        val b = set(t.base, style)
        val inner = (style + 1).coerceIn(2, 3)
        val up = t.above?.let { set(it, inner) }
        val low = t.below?.let { set(it, inner) }
        if (t.limits && style == 0) {
            val w = maxOf(b.width, up?.width ?: 0f, low?.width ?: 0f)
            val gap = 0.12f * size
            val upAt = b.above + gap + (up?.below ?: 0f)
            val lowAt = b.below + gap + (low?.above ?: 0f)
            return Ink(w, if (up == null) b.above else upAt + up.above, if (low == null) b.below else lowAt + low.below) { x, y ->
                b.draw(this, x + (w - b.width) / 2, y)
                up?.draw?.invoke(this, x + (w - up.width) / 2, y - upAt)
                low?.draw?.invoke(this, x + (w - low.width) / 2, y + lowAt)
            }
        }
        var rise = if (up == null) 0f else maxOf(0.38f * size, b.above - 0.3f * size, up.below + 0.25f * size)
        var drop = if (low == null) 0f else max(0.17f * size, b.below + 0.05f * size)
        if (up != null && low != null) {
            // The two must not touch.
            val room = rise - up.below - (low.above - drop)
            val wanted = 0.12f * size
            if (room < wanted) { rise += (wanted - room) / 2; drop += (wanted - room) / 2 }
        }
        val x1 = b.width + 0.03f * size
        val w = x1 + max(up?.width ?: 0f, low?.width ?: 0f) + 0.04f * size
        return Ink(w, max(b.above, if (up == null) 0f else rise + up.above), max(b.below, if (low == null) 0f else drop + low.below)) { x, y ->
            b.draw(this, x, y)
            up?.draw?.invoke(this, x + x1, y - rise)
            low?.draw?.invoke(this, x + x1, y + drop)
        }
    }

    private fun fenced(t: Tex.Fenced, style: Int, size: Float): Ink {
        val body = set(t.body, style)
        val axis = AXIS * size
        val half = maxOf(body.above - axis, body.below + axis, 0.5f * size) + 0.06f * size
        val open = fence(t.open, half, size)
        val close = fence(t.close, half, size)
        return Ink(open.width + body.width + close.width, half + axis, half - axis) { x, y ->
            open.draw(this, x, y - axis)
            body.draw(this, x + open.width, y)
            close.draw(this, x + open.width + body.width, y - axis)
        }
    }

    /** Drawn around the middle of its height. */
    private fun fence(s: String, h: Float, size: Float): Ink {
        if (s.isEmpty()) return Ink(0.08f * size, 0f, 0f) { _, _ -> }
        val w = size * if (s == "|") 0.26f else if (s == "‖") 0.36f else if (s == "{" || s == "}") 0.46f else 0.36f
        val a = 0.1f * size
        return Ink(w, h, h) { x, y ->
            val p = Path()
            // Left delimiters are drawn, right ones mirrored.
            val right = s in ")]}⟩⌋⌉"
            fun at(dx: Float) = if (right) x + w - dx else x + dx
            fun bend(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float) = p.cubicTo(x0 + (cx - x0) * 2 / 3, y0 + (cy - y0) * 2 / 3, x1 + (cx - x1) * 2 / 3, y1 + (cy - y1) * 2 / 3, x1, y1)
            when (s) {
                "(", ")" -> { p.moveTo(at(w - a * 0.6f), y - h); bend(at(w - a * 0.6f), y - h, at(-0.02f * size), y, at(w - a * 0.6f), y + h) }
                "[", "]" -> { p.moveTo(at(w - a), y - h); p.lineTo(at(a), y - h); p.lineTo(at(a), y + h); p.lineTo(at(w - a), y + h) }
                "⌊", "⌋" -> { p.moveTo(at(a), y - h); p.lineTo(at(a), y + h); p.lineTo(at(w - a), y + h) }
                "⌈", "⌉" -> { p.moveTo(at(w - a), y - h); p.lineTo(at(a), y - h); p.lineTo(at(a), y + h) }
                "⟨", "⟩" -> { p.moveTo(at(w - a), y - h); p.lineTo(at(a * 0.6f), y); p.lineTo(at(w - a), y + h) }
                "{", "}" -> {
                    val m = w * 0.5f
                    val r = minOf(0.22f * size, h / 2)
                    p.moveTo(at(w - a * 0.6f), y - h)
                    bend(at(w - a * 0.6f), y - h, at(m), y - h, at(m), y - h + r)
                    p.lineTo(at(m), y - r)
                    bend(at(m), y - r, at(m), y, at(a * 0.4f), y)
                    bend(at(a * 0.4f), y, at(m), y, at(m), y + r)
                    p.lineTo(at(m), y + h - r)
                    bend(at(m), y + h - r, at(m), y + h, at(w - a * 0.6f), y + h)
                }
                "‖" -> { p.moveTo(x + w * 0.35f, y - h); p.lineTo(x + w * 0.35f, y + h); p.moveTo(x + w * 0.65f, y - h); p.lineTo(x + w * 0.65f, y + h) }
                "/" -> { p.moveTo(x + a * 0.5f, y + h); p.lineTo(x + w - a * 0.5f, y - h) }
                else -> { p.moveTo(x + w / 2, y - h); p.lineTo(x + w / 2, y + h) }
            }
            drawPath(p, color, style = Stroke(thin(size) * 1.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    private fun accent(t: Tex.Accent, style: Int, size: Float): Ink {
        val b = set(t.body, style)
        if (t.mark == Tex.Accent.Mark.UNDERLINE) return Ink(b.width, b.above, b.below + 0.16f * size) { x, y ->
            b.draw(this, x, y)
            drawLine(color, Offset(x, y + b.below + 0.1f * size), Offset(x + b.width, y + b.below + 0.1f * size), thin(size))
        }
        val room = 0.24f * size
        return Ink(b.width, b.above + room, b.below) { x, y ->
            b.draw(this, x, y)
            val top = y - b.above - 0.08f * size
            val c = x + b.width / 2 + 0.05f * size
            val half = if (t.mark == Tex.Accent.Mark.BAR || b.width > size) b.width / 2 - 0.02f * size else 0.2f * size
            val line = Stroke(thin(size), cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (t.mark) {
                Tex.Accent.Mark.BAR -> drawLine(color, Offset(x + 0.03f * size, top), Offset(x + b.width + 0.03f * size, top), thin(size))
                Tex.Accent.Mark.HAT -> drawPath(Path().apply { moveTo(c - half, top); lineTo(c, top - 0.13f * size); lineTo(c + half, top) }, color, style = line)
                Tex.Accent.Mark.TILDE -> drawPath(Path().apply { moveTo(c - half, top); cubicTo(c - half * 0.4f, top - 0.2f * size, c + half * 0.4f, top + 0.08f * size, c + half, top - 0.1f * size) }, color, style = line)
                Tex.Accent.Mark.VECTOR -> drawPath(
                    Path().apply { moveTo(c - half, top - 0.04f * size); lineTo(c + half, top - 0.04f * size); moveTo(c + half - 0.1f * size, top - 0.12f * size); lineTo(c + half, top - 0.04f * size); lineTo(c + half - 0.1f * size, top + 0.04f * size) },
                    color, style = line,
                )
                Tex.Accent.Mark.DOT -> drawCircle(color, 0.05f * size, Offset(c, top - 0.05f * size))
                Tex.Accent.Mark.DOUBLE_DOT -> for (d in listOf(-0.1f, 0.1f)) drawCircle(color, 0.05f * size, Offset(c + d * size, top - 0.05f * size))
                Tex.Accent.Mark.UNDERLINE -> Unit
            }
        }
    }

    private fun grid(t: Tex.Grid, style: Int, size: Float): Ink {
        val inner = if (style == 0) 1 else style
        // The second column of aligned equations starts with the sign: it keeps its spaces.
        val cells = t.rows.map { r -> r.map { set(if (t.align == "rl" && it is Tex.Row) Tex.Row(listOf(Tex.Row(emptyList())) + it.items) else it, inner) } }
        val columns = cells.maxOfOrNull { it.size } ?: 0
        if (columns == 0) return Ink(0f, 0f, 0f) { _, _ -> }
        val widths = FloatArray(columns) { c -> cells.maxOf { it.getOrNull(c)?.width ?: 0f } }
        fun gap(c: Int) = size * if (t.align == "rl") (if (c % 2 == 1) 0f else 1.6f) else 0.9f
        val xs = FloatArray(columns)
        for (c in 1 until columns) xs[c] = xs[c - 1] + widths[c - 1] + gap(c)
        val ups = cells.map { r -> max(0.7f * size, r.maxOfOrNull { it.above } ?: 0f) }
        val downs = cells.map { r -> max(0.2f * size, r.maxOfOrNull { it.below } ?: 0f) }
        val lead = 0.28f * size
        val ys = FloatArray(cells.size)
        var y0 = 0f
        for (r in cells.indices) {
            y0 += ups[r]
            ys[r] = y0
            y0 += downs[r] + if (r < cells.size - 1) lead else 0f
        }
        val above = y0 / 2 + AXIS * size
        return Ink(xs.last() + widths.last(), above, y0 - above) { x, y ->
            for ((r, row) in cells.withIndex()) for ((c, ink) in row.withIndex()) {
                val free = widths[c] - ink.width
                val dx = when (t.align[c % t.align.length]) { 'l' -> 0f; 'r' -> free; else -> free / 2 }
                ink.draw(this, x + xs[c] + dx, y - above + ys[r])
            }
        }
    }

    private companion object {
        val SIZES = floatArrayOf(1f, 1f, 0.7f, 0.55f)

        /** Height of the line of the fractions over the line of writing. */
        const val AXIS = 0.26f
        const val SHORT = "aceimnorsuvwxyzαγεϵηικμνοπρςστυφϕχωı.,:;+−=<>~∼≈·∗…⋯∝→←↔≪≫×÷"
        const val DEEP = "gjpqyQβγζημξρςφϕχψ,;()[]{}|‖⟨⟩ȷ"
    }
}

/** A formula measured for drawing. [display] is for one on a line of its own. */
@Composable
internal fun rememberInk(source: String, fontSize: TextUnit, color: Color, display: Boolean): Ink {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val density = LocalDensity.current
    return remember(source, fontSize, color, display, density) { TexSetter(measurer, density, with(density) { fontSize.toPx() }, color).set(Tex.parse(source), if (display) 0 else 1) }
}

@Composable
fun TexView(source: String, modifier: Modifier = Modifier, fontSize: TextUnit = 18.sp, color: Color = Lab.Text) {
    val ink = rememberInk(source, fontSize, color, display = true)
    val density = LocalDensity.current
    val margin = with(density) { fontSize.toPx() } * 0.15f
    Box(modifier.fillMaxWidth(), Alignment.Center) {
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Canvas(with(density) { Modifier.size((ink.width + 2 * margin).toDp(), (ink.above + ink.below + 2 * margin).toDp()) }.semantics { contentDescription = source }) {
                ink.draw(this, margin, margin + ink.above)
            }
        }
    }
}
