package app.radiolab.code

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import app.radiolab.R
import app.radiolab.core.code.Completion
import app.radiolab.core.code.JavaScriptSyntax
import app.radiolab.core.code.PythonSyntax
import app.radiolab.core.code.SuggestionKind
import app.radiolab.core.code.Syntax
import app.radiolab.core.code.Token
import app.radiolab.core.code.TokenKind
import app.radiolab.ui.code.Document
import app.radiolab.ui.code.EditorHandle
import app.radiolab.ui.code.EditorOptions
import app.radiolab.ui.code.EditorSlot
import app.radiolab.ui.code.Shortcut
import app.radiolab.ui.theme.Lab
import app.radiolab.core.mjs.MjsCompletion
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.EditorKeyEvent
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.analysis.StyleReceiver
import io.github.rosemoe.sora.lang.brackets.OnlineBracketsMatcher
import io.github.rosemoe.sora.lang.completion.CompletionItemKind
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.SelectionMovement
import io.github.rosemoe.sora.widget.SymbolPairMatch
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/** The sora-editor library with the colours, the languages and the suggestions of this app. */
object SoraEditor : EditorSlot {
    @Composable
    override fun Editor(document: Document, options: EditorOptions, modifier: Modifier) {
        val held = remember { arrayOfNulls<View>(1) }
        Box(modifier.then(LeavesQuietly(held)), propagateMinConstraints = true) {
            AndroidView(
                factory = { context -> LabEditor(context, document, options).also { held[0] = it } },
                onRelease = { it.close() },
                update = { it.apply(options) },
            )
        }
    }
}

/**
 * Takes the focus away from an editor just before it leaves the screen, without giving it to anything else.
 * Otherwise Android looks for the next element to focus while Compose is taking the elements apart, and Compose fails.
 * Elements are taken apart from the outside in, so this must be around the editor and not on it.
 */
private class LeavesQuietly(val held: Array<View?>) : ModifierNodeElement<LeavesQuietlyNode>() {
    override fun create() = LeavesQuietlyNode(held)
    override fun update(node: LeavesQuietlyNode) { node.held = held }
    override fun equals(other: Any?) = other is LeavesQuietly && other.held === held
    override fun hashCode() = System.identityHashCode(held)
}

private class LeavesQuietlyNode(var held: Array<View?>) : Modifier.Node() {
    override fun onDetach() {
        val view = held[0]?.takeIf { it.hasFocus() } ?: return
        val root = view.rootView as? ViewGroup ?: return
        val before = root.descendantFocusability
        root.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        view.clearFocus()
        root.descendantFocusability = before
    }
}

private class LabEditor(context: Context, private val document: Document, private var options: EditorOptions) : CodeEditor(context), EditorHandle {
    private var jumpToMatch = false
    private var syntax = document.syntax

    init {
        val mono = ResourcesCompat.getFont(context, R.font.jetbrains_mono_regular)
        typefaceText = mono
        typefaceLineNumber = mono
        colorScheme = LabScheme()
        tabWidth = Syntax.INDENT.length
        isScalable = false
        isBlockLineEnabled = false
        // Keyboards must not correct code as if it were prose.
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextSize(options.fontSize.toFloat())
        isWordwrap = options.wrap
        setEditorLanguage(language())
        if (options.fit) {
            isLineNumberEnabled = false
            isHighlightCurrentLine = false
            isVerticalScrollBarEnabled = false
            // Nothing below the last line: the height is that of the text.
            verticalExtraSpaceFactor = 0f
        }

        // The content carries the undo history: keeping it makes Undo work after changing file or layout.
        val kept = document.kept as? Content
        setText(kept ?: Content(document.text), true, null)
        document.kept = text
        val line = document.line.coerceIn(0, text.lineCount - 1)
        if (kept == null || kept.cursor.leftLine != line) setSelection(line, document.column.coerceIn(0, text.getColumnCount(line)), false)
        post { ensureSelectionVisible() }

        subscribeAlways(ContentChangeEvent::class.java) {
            if (it.action != ContentChangeEvent.ACTION_SET_NEW_TEXT) {
                document.edited()
                refit()
                // The history is updated after this event.
                post { history() }
            }
        }
        subscribeAlways(SelectionChangeEvent::class.java) {
            document.hasSelection = it.isSelected
            document.line = it.left.line
            document.column = it.left.column
        }
        subscribeAlways(PublishSearchResultEvent::class.java) {
            if (jumpToMatch && searcher.hasQuery()) {
                jumpToMatch = false
                searcher.gotoNext()
            }
        }
        subscribeAlways(EditorKeyEvent::class.java) { e ->
            if (e.eventType == EditorKeyEvent.Type.DOWN) shortcut(e)?.let {
                options.onShortcut(it)
                e.markAsConsumed()
            }
        }
        document.hasSelection = isTextSelected
        history()
        document.attach(this)
    }

    fun apply(new: EditorOptions) {
        if (new.fontSize != options.fontSize) setTextSize(new.fontSize.toFloat())
        if (new.wrap != options.wrap) isWordwrap = new.wrap
        options = new
        if (document.syntax !== syntax) {
            // The file was renamed.
            syntax = document.syntax
            setEditorLanguage(language())
        }
        refit()
    }

    private fun language() = LabLanguage(syntax, { options.localModules() }) { options.before() }

    // A cell of a notebook is as tall as its text

    private fun textHeight() = rowHeight * (if (isWordwrap && width > 0) layout.rowCount.coerceAtLeast(lineCount) else lineCount)

    private fun refit() {
        // The rows are counted again after the event that reports the change.
        if (options.fit) post { if (textHeight() != height) requestLayout() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (options.fit && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(textHeight().coerceAtLeast(suggestedMinimumHeight), heightMeasureSpec))
        } else super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(w, h, oldWidth, oldHeight)
        if (w != oldWidth) refit()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // The page scrolls under the finger, except while a selection handle is dragged.
        if (options.fit && eventHandler.hasAnyHeldHandle()) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }

    fun close() {
        document.detach(this)
        release()
    }

    private fun history() {
        document.canUndo = canUndo()
        document.canRedo = canRedo()
    }

    private fun shortcut(e: EditorKeyEvent): Shortcut? = when (e.keyCode) {
        KeyEvent.KEYCODE_F5 -> if (e.isShiftPressed) Shortcut.STOP else Shortcut.RUN
        KeyEvent.KEYCODE_ENTER -> Shortcut.RUN.takeIf { e.isCtrlPressed }
        KeyEvent.KEYCODE_PERIOD -> Shortcut.STOP.takeIf { e.isCtrlPressed }
        KeyEvent.KEYCODE_S -> Shortcut.SAVE.takeIf { e.isCtrlPressed }
        KeyEvent.KEYCODE_F -> Shortcut.FIND.takeIf { e.isCtrlPressed }
        else -> null
    }

    // EditorHandle

    override fun text() = text.toString()

    override fun replaceAll(text: String) {
        val c = getText()
        val line = cursor.leftLine
        c.replace(0, 0, c.lineCount - 1, c.getColumnCount(c.lineCount - 1), text)
        goTo(line)
    }

    override fun insert(text: String) = commitText(text, false, false)

    override fun surround(before: String, after: String) {
        val left = cursor.left()
        val right = cursor.right()
        val c = text
        c.beginBatchEdit()
        c.insert(right.line, right.column, after)
        c.insert(left.line, left.column, before)
        c.endBatchEdit()
        val shift = before.length
        val end = if (right.line == left.line) right.column + shift else right.column
        if (left == right) setSelection(left.line, left.column + shift) else setSelectionRegion(left.line, left.column + shift, right.line, end)
    }

    override fun selection(): String = if (cursor.isSelected) text.substring(cursor.left, cursor.right) else ""
    override fun cursorLine() = cursor.leftLine
    override fun cursorColumn() = cursor.leftColumn

    override fun caret(): Pair<Float, Float> {
        // Bottom of the row of the cursor.
        val y = getCharOffsetY(cursor.leftLine.coerceAtMost(lineCount - 1), cursor.leftColumn)
        return (y - rowHeight) to y
    }

    override fun focus() {
        requestFocus()
        showSoftInput()
    }

    override fun goTo(line: Int) = setSelection(line.coerceIn(0, text.lineCount - 1), 0)

    override fun moveCursor(columns: Int) = repeat(kotlin.math.abs(columns)) { moveSelection(if (columns < 0) SelectionMovement.LEFT else SelectionMovement.RIGHT) }

    override fun indent() = indentOrCommitTab()
    override fun unindent() = unindentSelection()

    override fun undo() {
        super.undo()
        history()
    }

    override fun redo() {
        super.redo()
        history()
    }

    override fun find(query: String, matchCase: Boolean) {
        if (query.isEmpty()) return searcher.stopSearch()
        // From the beginning of the current match, so that typing one more letter stays on it.
        if (cursor.isSelected) setSelection(cursor.leftLine, cursor.leftColumn)
        jumpToMatch = true
        searcher.search(query, EditorSearcher.SearchOptions(EditorSearcher.SearchOptions.TYPE_NORMAL, !matchCase))
    }

    override fun findNext() { if (searcher.hasQuery()) searcher.gotoNext() }
    override fun findPrevious() { if (searcher.hasQuery()) searcher.gotoPrevious() }

    override fun replaceMatch(with: String) {
        if (!searcher.hasQuery()) return
        if (searcher.isMatchedPositionSelected) {
            jumpToMatch = true
            searcher.replaceCurrentMatch(with)
        } else searcher.gotoNext()
    }

    override fun replaceMatches(with: String) { if (searcher.hasQuery()) searcher.replaceAll(with) }

    override fun hideKeyboard() = hideSoftInput()
}

private class LabLanguage(private val syntax: Syntax?, private val localModules: () -> List<String>, private val programBefore: () -> String) : EmptyLanguage() {
    private val colours = Colours(syntax)
    private val pairs = SymbolPairMatch().apply {
        for ((open, close) in listOf('(' to ")", '[' to "]", '{' to "}")) putPair(open, SymbolPairMatch.SymbolPair(open.toString(), close))
        if (syntax != null) putPair('"', SymbolPairMatch.SymbolPair("\"", "\""))
    }

    override fun getAnalyzeManager(): AnalyzeManager = colours
    override fun getSymbolPairs() = pairs
    override fun useTab() = false

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int): Int {
        val before = content.getLine(line).take(column)
        val now = before.takeWhile { it == ' ' || it == '\t' }.sumOf { (if (it == '\t') Syntax.INDENT.length else 1).toInt() }
        return (syntax ?: return 0).indentAfter(before).length - now
    }

    override fun requireAutoComplete(content: ContentReference, position: CharPosition, publisher: CompletionPublisher, extraArguments: Bundle) {
        val text = StringBuilder(programBefore()).append('\n')
        var cursor = 0
        for (i in 0 until content.lineCount) {
            if (i == position.line) cursor = text.length + position.column
            text.append(content.getLine(i)).append('\n')
        }
        val suggestions = when (syntax) {
            PythonSyntax -> Completion.suggest(text.toString(), content.getLine(position.line).take(position.column), localModules())
            JavaScriptSyntax -> MjsCompletion.suggest(text.toString(), text.substring(0, cursor.coerceAtMost(text.length)))
            else -> return
        }
        for (s in suggestions) {
            publisher.addItem(SimpleCompletionItem(s.label, s.detail, s.replaced, s.insert).kind(kind(s.kind)))
        }
    }

    private fun kind(k: SuggestionKind) = when (k) {
        SuggestionKind.KEYWORD -> CompletionItemKind.Keyword
        SuggestionKind.FUNCTION -> CompletionItemKind.Function
        SuggestionKind.CLASS -> CompletionItemKind.Class
        SuggestionKind.VALUE -> CompletionItemKind.Value
        SuggestionKind.MODULE -> CompletionItemKind.Module
        SuggestionKind.WORD -> CompletionItemKind.Text
    }
}

/** Runs on a thread of the library every time the text changes. */
private class Colours(private val syntax: Syntax?) : SimpleAnalyzeManager<Unit>() {
    private val brackets = OnlineBracketsMatcher(charArrayOf('(', ')', '[', ']', '{', '}'), 100_000)
    private var receiver: StyleReceiver? = null

    override fun setReceiver(receiver: StyleReceiver?) {
        super.setReceiver(receiver)
        this.receiver = receiver
    }

    override fun reset(content: ContentReference, extraArguments: Bundle) {
        super.reset(content, extraArguments)
        receiver?.updateBracketProvider(this, brackets)
    }

    override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
        val lines = text.lines()
        val spans = MappedSpans.Builder(lines.size)
        val tokens = ArrayList<Token>()
        var state = 0
        for ((i, line) in lines.withIndex()) {
            if (delegate.isCancelled) break
            tokens.clear()
            if (syntax != null) state = syntax.line(line, state, tokens)
            if (tokens.isEmpty()) spans.addIfNeeded(i, 0, PLAIN)
            for (t in tokens) spans.addIfNeeded(i, t.start, style(t.kind))
        }
        spans.determine(lines.size - 1)
        return Styles(spans.build())
    }

    private companion object {
        val PLAIN = TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL)
        val STYLES = TokenKind.entries.associateWith {
            when (it) {
                TokenKind.PLAIN, TokenKind.BRACKET -> PLAIN
                TokenKind.KEYWORD -> TextStyle.makeStyle(EditorColorScheme.KEYWORD)
                TokenKind.BUILTIN -> TextStyle.makeStyle(EditorColorScheme.IDENTIFIER_NAME)
                TokenKind.STRING -> TextStyle.makeStyle(EditorColorScheme.ATTRIBUTE_VALUE)
                TokenKind.NUMBER -> TextStyle.makeStyle(EditorColorScheme.LITERAL)
                TokenKind.COMMENT -> TextStyle.makeStyle(EditorColorScheme.COMMENT)
                TokenKind.DEFINITION -> TextStyle.makeStyle(EditorColorScheme.FUNCTION_NAME)
                TokenKind.DECORATOR -> TextStyle.makeStyle(EditorColorScheme.ANNOTATION)
                TokenKind.OPERATOR -> TextStyle.makeStyle(EditorColorScheme.OPERATOR)
            }
        }

        fun style(kind: TokenKind) = STYLES.getValue(kind)
    }
}

private class LabScheme : EditorColorScheme(true) {
    // Called by the constructor of the library class: it must not use fields of this one.
    override fun applyDefault() {
        super.applyDefault()
        fun put(color: androidx.compose.ui.graphics.Color, vararg ids: Int) { for (id in ids) setColor(id, color.toArgb()) }
        put(Lab.Screen, WHOLE_BACKGROUND, LINE_NUMBER_BACKGROUND)
        put(Lab.PanelHigh, COMPLETION_WND_BACKGROUND, TEXT_ACTION_WINDOW_BACKGROUND, LINE_NUMBER_PANEL, HOVER_BACKGROUND, SIGNATURE_BACKGROUND)
        put(Lab.Line, LINE_DIVIDER, COMPLETION_WND_CORNER, COMPLETION_WND_ITEM_CURRENT, HOVER_BORDER, SIGNATURE_BORDER, NON_PRINTABLE_CHAR)
        put(Lab.Panel, CURRENT_LINE)
        put(Lab.Text, TEXT_NORMAL, LINE_NUMBER_CURRENT, LINE_NUMBER_PANEL_TEXT, COMPLETION_WND_TEXT_PRIMARY, TEXT_ACTION_WINDOW_ICON_COLOR)
        put(Lab.TextDim, COMMENT, OPERATOR, COMPLETION_WND_TEXT_SECONDARY)
        put(Lab.TextDim.copy(alpha = 0.6f), LINE_NUMBER)
        put(Lab.AmberText, KEYWORD, SELECTION_INSERT, SELECTION_HANDLE, COMPLETION_WND_TEXT_MATCHED, HIGHLIGHTED_DELIMITERS_FOREGROUND)
        put(Lab.CyanText, LITERAL, IDENTIFIER_NAME)
        put(Lab.Good, ATTRIBUTE_VALUE)
        put(Lab.Warning, FUNCTION_NAME)
        put(Lab.Violet, ANNOTATION)
        put(Lab.Cyan.copy(alpha = 0.35f), SELECTED_TEXT_BACKGROUND)
        put(Lab.Amber.copy(alpha = 0.35f), MATCHED_TEXT_BACKGROUND)
        put(Lab.TextDim.copy(alpha = 0.4f), SCROLL_BAR_THUMB)
        put(Lab.TextDim, SCROLL_BAR_THUMB_PRESSED)
        put(androidx.compose.ui.graphics.Color.Transparent, SCROLL_BAR_TRACK, UNDERLINE, HIGHLIGHTED_DELIMITERS_BACKGROUND)
    }
}
