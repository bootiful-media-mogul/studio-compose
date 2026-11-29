package com.joshlong.mogul.client.writing

import com.mohamedrejeb.richeditor.annotation.ExperimentalRichTextApi
import com.mohamedrejeb.richeditor.document.RichTextBlock
import com.mohamedrejeb.richeditor.document.RichTextBlockType
import com.mohamedrejeb.richeditor.document.RichTextDocument
import com.mohamedrejeb.richeditor.document.RichTextSpanMark
import androidx.compose.ui.text.TextRange
import com.mohamedrejeb.richeditor.model.RichTextState
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.MarkdownParser

/**
 * markdown to and from the rich text editor's documents. the editor has a markdown codec of its
 * own, but it reads escapes wrong (`2 \* 3` comes in as `2 \ *3`), writes what you type without
 * escaping it (`2 * 3 * 4` goes out as italics), and drops what it can't show (code blocks,
 * quotes, tables) without a word. this one [read]s only what the editor can hold, and says so
 * (with null) when the markdown has anything else; it [write]s markdown that reads back as the
 * document it came from.
 *
 * a document's paragraphs are the markdown's lines, as the library's own codec has them: a blank
 * line is an empty paragraph, so the text the editor writes lines up with the text field's.
 */
@OptIn(ExperimentalRichTextApi::class)
internal object RichTextMarkdown {

    private val flavour = GFMFlavourDescriptor()

    /** the document for [markdown], or null if it has markdown the editor can't hold */
    fun read(markdown: String): RichTextDocument? = readWithSources(markdown)?.document

    private fun normalized(markdown: String) = markdown.replace("\r\n", "\n").replace('\r', '\n')

    private fun readWithSources(markdown: String): Read? = try {
        Reader(normalized(markdown)).read()
    } catch (_: Unsupported) {
        null
    }

    /**
     * a document, and where each of its blocks came from in the markdown it was read from: the
     * offset each block starts at ([origins]), and each of its characters' ([sources]; -1 for a
     * space that stands for a line break)
     */
    private class Read(val document: RichTextDocument, val origins: List<Int>, val sources: List<IntArray>)

    /** the most a list item's bullet or number, and the space after it, take up in the editor's text */
    private const val MAX_PREFIX = 12

    /**
     * the selection in [editorText] (the text of a RichTextState holding [markdown]) that covers
     * what [selection] covers in [markdown], so text selected in the field is still selected when
     * the field becomes the editor; null if the editor can't hold [markdown], or its text isn't
     * laid out as expected. a selection of only markup (the `**` around a word) is a caret where it was
     */
    fun editorSelection(markdown: String, selection: TextRange, editorText: String): TextRange? {
        val read = readWithSources(markdown) ?: return null
        val blocks = read.document.blocks
        // the editor's text is its blocks, a space between each, a list item's after its bullet or
        // number. it holds an image's place with a character of its own (U+FFFD), as long as ours
        val laidOut = editorText.replace(IMAGE, EDITOR_IMAGE)
        val starts = IntArray(blocks.size)
        var next = 0
        for ((index, block) in blocks.withIndex()) {
            val start = if (block.text.isEmpty()) next else laidOut.indexOf(block.text.replace(IMAGE, EDITOR_IMAGE), next)
            if (start < next || start > next + MAX_PREFIX) return null
            starts[index] = start
            next = start + block.text.length + 1
        }
        if (next - 1 != editorText.length) return null

        // offsets in the markdown as it was read, with its line endings made \n
        fun inRead(offset: Int) = normalized(markdown.substring(0, offset.coerceIn(0, markdown.length))).length

        // where the editor's text first has what's at or after [offset] in the markdown
        fun from(offset: Int): Int {
            for ((index, sources) in read.sources.withIndex()) {
                if (read.origins[index] >= offset) return starts[index]
                val at = sources.indexOfFirst { it >= offset }
                if (at >= 0) return starts[index] + at
            }
            return editorText.length
        }

        // where the editor's text last has what's before [offset] in the markdown
        fun upTo(offset: Int): Int {
            for (index in read.sources.indices.reversed()) {
                val at = read.sources[index].indexOfLast { it in 0 until offset }
                if (at >= 0) return starts[index] + at + 1
                if (read.origins[index] < offset) return starts[index]
            }
            return 0
        }

        val start = from(inRead(selection.min))
        if (selection.collapsed) return TextRange(start)
        return TextRange(start, maxOf(start, upTo(inRead(selection.max))))
    }

    /**
     * markdown for [document]. it escapes only what has to be escaped, so the text reads as typed,
     * and checks that each line reads back as it was; when a corner of markdown's grammar defeats
     * that, it escapes more, then everything it can
     */
    fun write(document: RichTextDocument): String = Writer().write(document)

    /**
     * writes documents as [write] does, remembering the lines it worked out, so that writing a
     * document again after an edit only works out the lines the edit changed. checking a line
     * means parsing it, which for a whole long post is too slow to do on every keystroke
     */
    class Writer {

        private var lines: Map<RichTextBlock, String> = emptyMap()

        fun write(document: RichTextDocument): String {
            val written = HashMap<RichTextBlock, String>()
            val markdown = assemble(fitted(document)) { block -> written.getOrPut(block) { this.lines[block] ?: inline(block) } }
            this.lines = written
            return markdown
        }
    }

    /**
     * the document for [markdown] if the editor can hold all of it: what the editor makes of the
     * document, written back out, means what [markdown] does. null if anything would be lost
     */
    fun holdable(markdown: String): RichTextDocument? {
        val document = read(markdown) ?: return null
        val held = RichTextState().setRichTextDocument(document).toRichTextDocument()
        return document.takeIf { sameMeaning(markdown, write(held)) }
    }

    /** whether [a] and [b] render the same, give or take whitespace, and bold in a heading (which is bold anyway) */
    fun sameMeaning(a: String, b: String): Boolean = html(a) == html(b)

    private fun html(markdown: String): String {
        val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(markdown)
        return HtmlGenerator(markdown, tree, flavour).generateHtml()
            .replace(whitespace, " ")
            .replace(spaceBeforeTag, "<")
            .replace(spaceAfterTag, ">")
            .replace(heading) { it.value.replace(strong, "") }
    }

    private val whitespace = Regex("\\s+")
    private val spaceBeforeTag = Regex(" <")
    private val spaceAfterTag = Regex("> ")
    private val heading = Regex("<h[1-6]>.*?</h[1-6]>")
    private val strong = Regex("</?strong>")

    // -----------------------------------------------------------------------------------------
    // reading

    private class Unsupported : RuntimeException()

    /** the inline styles markdown and the editor share */
    private data class Style(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
        val code: Boolean = false,
        val link: String? = null,
    )

    /** a piece of a line: text in one style, an image, or the end of the line */
    private sealed interface Piece {
        /** [sources] has where in the markdown each character came from; null for a space standing for a line break */
        class Text(val text: String, val style: Style, val sources: IntArray? = null) : Piece

        class Image(val url: String, val description: String, val style: Style, val source: Int) : Piece

        data object Break : Piece
    }

    private val atxLevels: Map<IElementType, Int> = mapOf(
        MarkdownElementTypes.ATX_1 to 1,
        MarkdownElementTypes.ATX_2 to 2,
        MarkdownElementTypes.ATX_3 to 3,
        MarkdownElementTypes.ATX_4 to 4,
        MarkdownElementTypes.ATX_5 to 5,
        MarkdownElementTypes.ATX_6 to 6,
    )

    /** tokens that are only ever their own text */
    private val literalTokens: Set<IElementType> = setOf(
        MarkdownTokenTypes.WHITE_SPACE,
        MarkdownTokenTypes.SINGLE_QUOTE,
        MarkdownTokenTypes.DOUBLE_QUOTE,
        MarkdownTokenTypes.LPAREN,
        MarkdownTokenTypes.RPAREN,
        MarkdownTokenTypes.LBRACKET,
        MarkdownTokenTypes.RBRACKET,
        MarkdownTokenTypes.LT,
        MarkdownTokenTypes.GT,
        MarkdownTokenTypes.COLON,
        MarkdownTokenTypes.EXCLAMATION_MARK,
        MarkdownTokenTypes.EMPH,
        MarkdownTokenTypes.BACKTICK,
        GFMTokenTypes.TILDE,
        GFMTokenTypes.DOLLAR,
        GFMTokenTypes.EQUALS,
    )

    private class Reader(private val src: String) {

        private val blocks = mutableListOf<RichTextBlock>()
        private val origins = mutableListOf<Int>()
        private val sources = mutableListOf<IntArray>()

        private val lineStarts: List<Int> = buildList {
            add(0)
            src.forEachIndexed { index, c -> if (c == '\n') add(index + 1) }
        }

        /** the first line of the source no block has accounted for yet */
        private var nextLine = 0

        fun read(): Read {
            val root = MarkdownParser(flavour).buildMarkdownTreeFromString(src)
            for (node in root.children) {
                val type = node.type
                when {
                    type == MarkdownTokenTypes.EOL || type == MarkdownTokenTypes.WHITE_SPACE -> continue
                    type == MarkdownElementTypes.PARAGRAPH -> {
                        blankLinesBefore(node)
                        lines(pieces(node.children, Piece.Break)).forEach { block(it, origin = node.startOffset) }
                    }
                    type in atxLevels -> {
                        blankLinesBefore(node)
                        val content = node.children.firstOrNull { it.type == MarkdownTokenTypes.ATX_CONTENT }
                        block(pieces(content?.children.orEmpty(), Piece.Break), origin = node.startOffset, heading = atxLevels.getValue(type))
                    }
                    type == MarkdownElementTypes.SETEXT_1 || type == MarkdownElementTypes.SETEXT_2 -> {
                        blankLinesBefore(node)
                        val content = node.children.firstOrNull { it.type == MarkdownTokenTypes.SETEXT_CONTENT }
                        val level = if (type == MarkdownElementTypes.SETEXT_1) 1 else 2
                        block(pieces(content?.children.orEmpty(), Piece.Text(" ", Style())), origin = node.startOffset, heading = level)
                    }
                    type == MarkdownElementTypes.UNORDERED_LIST || type == MarkdownElementTypes.ORDERED_LIST -> list(node, indent = 0)
                    // code, quotes, rules, tables, html, link definitions: the editor has nothing to hold them
                    else -> throw Unsupported()
                }
                nextLine = lineOf(node.endOffset - 1) + 1
            }
            blankLinesBefore(lineStarts.size)
            if (blocks.isEmpty()) blank(0)
            return Read(RichTextDocument(blocks), origins, sources)
        }

        private fun blank(origin: Int) {
            blocks += RichTextBlock("")
            origins += origin
            sources += IntArray(0)
        }

        private fun lineOf(offset: Int): Int {
            var low = 0
            var high = lineStarts.lastIndex
            while (low < high) {
                val middle = (low + high + 1) / 2
                if (lineStarts[middle] <= offset) low = middle else high = middle - 1
            }
            return low
        }

        private fun blankLinesBefore(node: ASTNode) = blankLinesBefore(lineOf(node.startOffset))

        /** the blank lines up to [line], each an empty paragraph */
        private fun blankLinesBefore(line: Int) {
            while (nextLine < line) {
                blank(lineStarts[nextLine])
                nextLine++
            }
        }

        private fun list(node: ASTNode, indent: Int) {
            val ordered = node.type == MarkdownElementTypes.ORDERED_LIST
            val items = node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }
            if (node.children.any { it.type != MarkdownElementTypes.LIST_ITEM && it.type != MarkdownTokenTypes.EOL && it.type != MarkdownTokenTypes.WHITE_SPACE }) {
                throw Unsupported()
            }
            // an ordered list counts up from its first number, whatever the others say
            val start = items.firstOrNull()?.children?.firstOrNull { it.type == MarkdownTokenTypes.LIST_NUMBER }?.let(::number) ?: 1
            items.forEachIndexed { index, item ->
                val afterBlankLine = lineOf(item.startOffset) > nextLine
                blankLinesBefore(item)
                // the editor numbers a list from 1 unless told otherwise, and starts again after a blank line
                val number = start + index
                val startNumber = if (ordered && (if (index == 0) number != 1 else afterBlankLine)) number else null
                item(item, RichTextBlockType.ListItem(ordered = ordered, indent = indent, startNumber = startNumber))
            }
        }

        private fun item(node: ASTNode, type: RichTextBlockType.ListItem) {
            // an item is one line of text (or a heading), then the items under it
            var text: ASTNode? = null
            val nested = mutableListOf<ASTNode>()
            for (child in node.children) {
                when {
                    child.type == MarkdownTokenTypes.LIST_BULLET || child.type == MarkdownTokenTypes.LIST_NUMBER -> Unit
                    child.type == MarkdownTokenTypes.EOL || child.type == MarkdownTokenTypes.WHITE_SPACE -> Unit
                    child.type == MarkdownElementTypes.PARAGRAPH || child.type in atxLevels -> if (text == null && nested.isEmpty()) text = child else throw Unsupported()
                    child.type == MarkdownElementTypes.UNORDERED_LIST || child.type == MarkdownElementTypes.ORDERED_LIST -> nested += child
                    else -> throw Unsupported()
                }
            }
            val heading = text?.type?.let { atxLevels[it] } ?: 0
            val content = if (heading > 0) text?.children?.firstOrNull { it.type == MarkdownTokenTypes.ATX_CONTENT } else text
            // an item's text can run over several lines of markdown; it's one line here
            block(content?.let { pieces(it.children, Piece.Text(" ", Style())) }.orEmpty(), origin = node.startOffset, heading = heading, type = type)
            nextLine = lineOf(text?.let { it.endOffset - 1 } ?: node.startOffset) + 1
            nested.forEach { list(it, type.indent + 1) }
        }

        private fun number(listNumber: ASTNode): Int = text(listNumber).trim().dropLast(1).toIntOrNull() ?: throw Unsupported()

        private fun text(node: ASTNode): String = src.substring(node.startOffset, node.endOffset)

        private fun pieces(nodes: List<ASTNode>, softBreak: Piece): List<Piece> = buildList { nodes.forEach { inline(it, Style(), this, softBreak) } }

        private fun inline(node: ASTNode, style: Style, out: MutableList<Piece>, softBreak: Piece) {
            val type = node.type
            when {
                type == MarkdownTokenTypes.TEXT || type == MarkdownTokenTypes.ESCAPED_BACKTICKS -> out += unescaped(text(node), node.startOffset, style)
                // the spaces that indent a line that carries on a paragraph aren't part of its text
                type == MarkdownTokenTypes.WHITE_SPACE && out.lastOrNull() === softBreak -> Unit
                type in literalTokens -> out += literal(text(node), node.startOffset, style)
                type == MarkdownTokenTypes.EOL -> out += softBreak
                type == MarkdownElementTypes.EMPH -> node.children.drop(1).dropLast(1).forEach { inline(it, style.copy(italic = true), out, softBreak) }
                type == MarkdownElementTypes.STRONG -> node.children.drop(2).dropLast(2).forEach { inline(it, style.copy(bold = true), out, softBreak) }
                type == GFMElementTypes.STRIKETHROUGH -> node.children.drop(2).dropLast(2).forEach { inline(it, style.copy(strike = true), out, softBreak) }
                type == MarkdownElementTypes.CODE_SPAN -> out += code(node, style.copy(code = true))
                type == MarkdownElementTypes.INLINE_LINK -> {
                    val (label, url) = link(node)
                    label.forEach { inline(it, style.copy(link = url), out, softBreak) }
                }
                type == MarkdownElementTypes.IMAGE -> {
                    val link = node.children.firstOrNull { it.type == MarkdownElementTypes.INLINE_LINK } ?: throw Unsupported()
                    val (label, url) = link(link)
                    val description = buildList { label.forEach { inline(it, Style(), this, Piece.Text(" ", Style())) } }
                        .joinToString("") { if (it is Piece.Text) it.text else if (it is Piece.Image) it.description else "" }
                    out += Piece.Image(url, description, style, node.startOffset)
                }
                type == MarkdownElementTypes.AUTOLINK -> {
                    val email = node.children.firstOrNull { it.type == MarkdownTokenTypes.EMAIL_AUTOLINK }
                    val address = email ?: node.children.firstOrNull { it.type == MarkdownTokenTypes.AUTOLINK } ?: throw Unsupported()
                    val text = text(address)
                    out += literal(text, address.startOffset, style.copy(link = if (email != null) "mailto:$text" else text))
                }
                type == GFMTokenTypes.GFM_AUTOLINK -> {
                    val text = text(node)
                    val url = when {
                        text.startsWith("www.") -> "http://$text"
                        '@' in text && "://" !in text -> "mailto:$text"
                        else -> text
                    }
                    out += literal(text, node.startOffset, style.copy(link = url))
                }
                // a reference link without its definition (which the editor can't hold) is just its text
                type == MarkdownElementTypes.SHORT_REFERENCE_LINK || type == MarkdownElementTypes.FULL_REFERENCE_LINK -> literally(node, style, out, softBreak)
                // hard line breaks, html, math, highlights, and anything newer than this
                else -> throw Unsupported()
            }
        }

        private fun literally(node: ASTNode, style: Style, out: MutableList<Piece>, softBreak: Piece) {
            node.children.forEach {
                if (it.type == MarkdownElementTypes.LINK_LABEL || it.type == MarkdownElementTypes.LINK_TEXT) literally(it, style, out, softBreak) else inline(it, style, out, softBreak)
            }
        }

        /** a link's label (inside its brackets) and its address */
        private fun link(node: ASTNode): Pair<List<ASTNode>, String> {
            if (node.children.any { it.type == MarkdownElementTypes.LINK_TITLE }) throw Unsupported()
            val label = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT } ?: throw Unsupported()
            val destination = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }?.let(::text).orEmpty()
            val url = unescape(if (destination.startsWith("<") && destination.endsWith(">")) destination.substring(1, destination.length - 1) else destination)
            return label.children.drop(1).dropLast(1) to url
        }

        /** a code span's text: between its backticks, with a space either side taken off if both have one */
        private fun code(node: ASTNode, style: Style): Piece.Text {
            val from = node.children.first().endOffset
            val text = src.substring(from, node.children.last().startOffset).replace('\n', ' ')
            val trimmed = text.length >= 2 && text.first() == ' ' && text.last() == ' ' && text.isNotBlank()
            return if (trimmed) literal(text.substring(1, text.length - 1), from + 1, style) else literal(text, from, style)
        }

        /** text that's what it says, from [from] in the markdown */
        private fun literal(text: String, from: Int, style: Style) = Piece.Text(text, style, IntArray(text.length) { from + it })

        /** text from [from] in the markdown with its escapes and entities turned into what they stand for, each from where it was */
        private fun unescaped(text: String, from: Int, style: Style): Piece.Text {
            val out = StringBuilder()
            val sources = mutableListOf<Int>()
            var last = 0
            for (match in escapeOrEntity.findAll(text)) {
                for (index in last until match.range.first) {
                    out.append(text[index])
                    sources += from + index
                }
                val meant = meaning(match)
                out.append(meant)
                repeat(meant.length) { sources += from + match.range.first }
                last = match.range.last + 1
            }
            for (index in last until text.length) {
                out.append(text[index])
                sources += from + index
            }
            return Piece.Text(out.toString(), style, sources.toIntArray())
        }

        private fun lines(pieces: List<Piece>): List<List<Piece>> {
            val lines = mutableListOf(mutableListOf<Piece>())
            pieces.forEach { if (it == Piece.Break) lines += mutableListOf<Piece>() else lines.last() += it }
            return lines
        }

        /** adds the block [pieces] make; [origin] is where it starts in the markdown, if it has no characters to say so */
        private fun block(pieces: List<Piece>, origin: Int, heading: Int = 0, type: RichTextBlockType = RichTextBlockType.Paragraph) {
            val text = StringBuilder()
            val styles = mutableListOf<Style>()
            val from = mutableListOf<Int>()
            val images = mutableMapOf<Int, Piece.Image>()
            for (piece in pieces) {
                when (piece) {
                    is Piece.Text -> {
                        text.append(piece.text)
                        repeat(piece.text.length) { styles += piece.style }
                        repeat(piece.text.length) { from += piece.sources?.get(it) ?: -1 }
                    }
                    is Piece.Image -> {
                        images[text.length] = piece
                        text.append(IMAGE)
                        styles += piece.style
                        from += piece.source
                    }
                    Piece.Break -> throw Unsupported()
                }
            }
            // markdown doesn't keep the spaces at either end of a line, except in code
            var start = 0
            var end = text.length
            while (start < end && text[start].isWhitespace() && !styles[start].code && start !in images) start++
            while (end > start && text[end - 1].isWhitespace() && !styles[end - 1].code && (end - 1) !in images) end--
            val marks = buildList {
                runs(start, end, { styles[it].bold }) { add(RichTextSpanMark.Bold(it.shift(start))) }
                runs(start, end, { styles[it].italic }) { add(RichTextSpanMark.Italic(it.shift(start))) }
                runs(start, end, { styles[it].strike }) { add(RichTextSpanMark.Strikethrough(it.shift(start))) }
                runs(start, end, { styles[it].code }) { add(RichTextSpanMark.CodeSpan(it.shift(start))) }
                var index = start
                while (index < end) {
                    val url = styles[index].link
                    var last = index
                    while (url != null && last + 1 < end && styles[last + 1].link == url) last++
                    if (url != null) add(RichTextSpanMark.Link((index..last).shift(start), url))
                    index = last + 1
                }
                images.filterKeys { it in start until end }.forEach { (at, image) ->
                    add(RichTextSpanMark.Image(at - start..at - start, image.url, description = image.description))
                }
            }
            blocks += RichTextBlock(text.substring(start, end), type = type, spans = marks, headingLevel = heading)
            val kept = from.subList(start, end).toIntArray()
            // a paragraph's lines after its first start where their text does
            origins += if (type == RichTextBlockType.Paragraph && heading == 0) kept.firstOrNull { it >= 0 } ?: origin else origin
            sources += kept
        }

        private fun runs(start: Int, end: Int, has: (Int) -> Boolean, add: (IntRange) -> Unit) {
            var index = start
            while (index < end) {
                if (!has(index)) {
                    index++
                    continue
                }
                var last = index
                while (last + 1 < end && has(last + 1)) last++
                add(index..last)
                index = last + 1
            }
        }

        private fun IntRange.shift(by: Int): IntRange = (first - by)..(last - by)
    }

    /** the character the editor holds an image's place with */
    private const val IMAGE = '\uFFFC'

    /** the character the editor's text holds an image's place with */
    private const val EDITOR_IMAGE = '\uFFFD'

    private val escapeOrEntity = Regex("""\\([!-/:-@\[-`{-~])|&(#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[A-Za-z][A-Za-z0-9]{1,31});""")

    private val entities: Map<String, String> = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0",
        "copy" to "©", "reg" to "®", "trade" to "™", "hellip" to "…", "mdash" to "—", "ndash" to "–",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "laquo" to "«", "raquo" to "»",
        "bull" to "•", "middot" to "·", "deg" to "°", "times" to "×", "divide" to "÷", "euro" to "€",
        "pound" to "£", "yen" to "¥", "cent" to "¢", "sect" to "§", "para" to "¶",
    )

    /** markdown text as it reads: backslash escapes and entities turned into what they stand for */
    private fun unescape(text: String): String = escapeOrEntity.replace(text) { meaning(it) }

    private fun meaning(match: MatchResult): String = match.groups[1]?.value ?: entity(match.groupValues[2]) ?: match.value

    private fun entity(name: String): String? {
        val code = when {
            name.startsWith("#x") || name.startsWith("#X") -> name.substring(2).toIntOrNull(16)
            name.startsWith("#") -> name.substring(1).toIntOrNull()
            else -> return entities[name]
        } ?: return null
        return when {
            code == 0 || code > 0x10FFFF || code in 0xD800..0xDFFF -> "\uFFFD"
            code < 0x10000 -> code.toChar().toString()
            else -> (code - 0x10000).let { charArrayOf((0xD800 + (it shr 10)).toChar(), (0xDC00 + (it and 0x3FF)).toChar()).concatToString() }
        }
    }

    // -----------------------------------------------------------------------------------------
    // writing

    /** how hard [write] tries: the first that reads back as the line wins */
    private enum class Options(val escapeAll: Boolean, val underscoreItalics: Boolean) {
        Plain(false, false),
        UnderscoreItalics(false, true),
        EscapeAll(true, false),
        EscapeAllUnderscoreItalics(true, true),
    }

    /** a line's text (a block's), as markdown: the plainest that reads back as the line */
    private fun inline(block: RichTextBlock): String {
        if (block.text.isEmpty()) return ""
        // the line on its own, as a list item at the top of a list if it's one
        val alone = RichTextDocument(listOf((block.type as? RichTextBlockType.ListItem)?.let { block.copy(type = it.copy(indent = 0, startNumber = null)) } ?: block))
        val expected = signature(alone)
        return Options.entries.asSequence()
            .map { inline(block, it) }
            .firstOrNull { inline -> read(assemble(alone) { inline })?.let(::signature) == expected }
            ?: inline(block, Options.Plain)
    }

    /** the document's lines, given each one's text as markdown */
    private fun assemble(document: RichTextDocument, inline: (RichTextBlock) -> String): String {
        val lines = mutableListOf<String>()
        // for each level of the list being written: the column its items' text starts at, and the
        // number its last item had (null for a bullet)
        val columns = mutableListOf<Int>()
        val numbers = mutableListOf<Int?>()
        var previous: RichTextBlock? = null
        for (block in document.blocks) {
            val type = block.type
            val inline = inline(block)
            when {
                type is RichTextBlockType.ListItem -> {
                    // right under a line of text or a heading, an item could be read as more of it (or, empty, as an underline)
                    if (previous != null && previous.isText()) lines += ""
                    // an item can't be more than one level under the one before it
                    val level = minOf(type.indent, columns.size)
                    val last = numbers.getOrNull(level)
                    while (columns.size > level) {
                        columns.removeAt(columns.lastIndex)
                        numbers.removeAt(numbers.lastIndex)
                    }
                    val number = if (type.ordered) type.startNumber ?: (last?.plus(1) ?: 1) else null
                    val marker = number?.let { "$it." } ?: "-"
                    val leading = if (level == 0) 0 else columns[level - 1]
                    val text = if (block.headingLevel > 0) heading(block.headingLevel, inline) else escapeLineStart(inline)
                    lines += " ".repeat(leading) + marker + (if (text.isEmpty()) "" else " $text")
                    columns += leading + marker.length + 1
                    numbers += number
                }
                block.headingLevel > 0 -> {
                    columns.clear()
                    numbers.clear()
                    lines += heading(block.headingLevel, inline)
                }
                // a blank line doesn't end a list: the items after it carry on with it
                inline.isEmpty() -> lines += ""
                else -> {
                    // right under an item, a line of text would be read as more of the item
                    if (previous?.type is RichTextBlockType.ListItem) lines += ""
                    columns.clear()
                    numbers.clear()
                    lines += escapeLineStart(inline)
                }
            }
            previous = block
        }
        return lines.joinToString("\n")
    }

    private fun heading(level: Int, inline: String): String {
        // a # at the end would be read as the end of the heading's markup
        val text = if (inline.endsWith("#") && !inline.endsWith("\\#")) inline.dropLast(1) + "\\#" else inline
        return "#".repeat(level) + (if (text.isEmpty()) "" else " $text")
    }

    private fun RichTextBlock.isText(): Boolean = type == RichTextBlockType.Paragraph && (headingLevel > 0 || text.isNotBlank())

    private val bulletStart = Regex("""^[-+](\s|$)""")
    private val underlineOrRule = Regex("""^[-=+\s]+$""")
    private val orderedStart = Regex("""^(\d{1,9})([.)])(\s|$)""")

    /**
     * [document] with its bold, italics, and strikethrough taken off what markdown can't mark: the
     * spaces at either end of a run, punctuation at an end that touches a letter (`a**.b**` isn't
     * bold), and a heading's text (which is bold anyway). the punctuation loses the style, which
     * no one sees
     */
    internal fun fitted(document: RichTextDocument): RichTextDocument = RichTextDocument(
        document.blocks.map { block ->
            val text = block.text
            val bold = BooleanArray(text.length)
            val italic = BooleanArray(text.length)
            val strike = BooleanArray(text.length)
            val code = BooleanArray(text.length)
            val link = arrayOfNulls<String>(text.length)
            for (mark in block.spans) {
                if (mark is RichTextSpanMark.Link) for (index in mark.range) if (index in text.indices) link[index] = mark.url
                val marked = when (mark) {
                    is RichTextSpanMark.CodeSpan -> code
                    is RichTextSpanMark.Bold -> bold
                    is RichTextSpanMark.Italic -> italic
                    is RichTextSpanMark.Strikethrough -> strike
                    else -> null
                }
                for (index in mark.range) if (marked != null && index in text.indices) marked[index] = true
            }
            if (block.headingLevel > 0) bold.fill(false)
            listOf(bold, italic, strike).forEach { fit(text, it, code, link) }
            val others = block.spans.filter { it !is RichTextSpanMark.Bold && it !is RichTextSpanMark.Italic && it !is RichTextSpanMark.Strikethrough }
            block.copy(
                spans = others + runs(bold).map { RichTextSpanMark.Bold(it) } + runs(italic).map { RichTextSpanMark.Italic(it) } +
                    runs(strike).map { RichTextSpanMark.Strikethrough(it) },
            )
        },
    )

    private fun Char.isPunctuation(): Boolean = !isLetterOrDigit() && !isWhitespace()

    private fun fit(text: String, marked: BooleanArray, code: BooleanArray, link: Array<String?>) {
        // code and links are written with backticks and brackets, which are punctuation to the markup beside them
        fun punctuation(index: Int) = text[index].isPunctuation() || code[index] || link[index] != null
        fun letter(index: Int) = index in text.indices && text[index].isLetterOrDigit() && !code[index] && link[index] == null
        runs(marked).forEach { run ->
            var first = run.first
            var last = run.last
            while (first <= last && (text[first].isWhitespace() || (punctuation(first) && letter(first - 1)))) marked[first++] = false
            while (last >= first && (text[last].isWhitespace() || (punctuation(last) && letter(last + 1)))) marked[last--] = false
        }
    }

    private fun runs(marked: BooleanArray): List<IntRange> = buildList {
        var index = 0
        while (index < marked.size) {
            if (!marked[index]) {
                index++
                continue
            }
            var last = index
            while (last + 1 < marked.size && marked[last + 1]) last++
            add(index..last)
            index = last + 1
        }
    }

    /** a line whose start markdown would read as markup (a heading, a quote, a list, a rule) */
    private fun escapeLineStart(line: String): String {
        if (line.isEmpty()) return line
        val first = line.first()
        return when {
            first == '#' || first == '>' -> "\\$line"
            (first == '-' || first == '+' || first == '=') && (bulletStart.containsMatchIn(line) || underlineOrRule.matches(line)) -> "\\$line"
            else -> orderedStart.find(line)?.let { match ->
                val digits = match.groupValues[1]
                digits + "\\" + line.substring(digits.length)
            } ?: line
        }
    }

    /** a wrapper around a run of text: its markup before and after */
    private sealed interface Wrapper {
        data object Bold : Wrapper

        data object Italic : Wrapper

        data object Strike : Wrapper

        data class Link(val url: String) : Wrapper
    }

    private fun Wrapper.open(options: Options): String = when (this) {
        Wrapper.Bold -> "**"
        Wrapper.Italic -> if (options.underscoreItalics) "_" else "*"
        Wrapper.Strike -> "~~"
        is Wrapper.Link -> "["
    }

    private fun Wrapper.close(options: Options): String = when (this) {
        Wrapper.Bold -> "**"
        Wrapper.Italic -> if (options.underscoreItalics) "_" else "*"
        Wrapper.Strike -> "~~"
        is Wrapper.Link -> "](${destination(url)})"
    }

    /** a run of a line's characters in one style */
    private class Segment(val start: Int, val end: Int, val style: Style, val image: RichTextSpanMark.Image?, val bare: Boolean)

    private fun inline(block: RichTextBlock, options: Options): String {
        val text = block.text
        val styles = Array(text.length) { Style() }
        val images = mutableMapOf<Int, RichTextSpanMark.Image>()
        for (mark in block.spans) {
            for (index in mark.range) {
                if (index !in text.indices) continue
                val style = styles[index]
                styles[index] = when (mark) {
                    is RichTextSpanMark.Bold -> style.copy(bold = true)
                    is RichTextSpanMark.Italic -> style.copy(italic = true)
                    is RichTextSpanMark.Strikethrough -> style.copy(strike = true)
                    is RichTextSpanMark.CodeSpan -> style.copy(code = true)
                    is RichTextSpanMark.Link -> style.copy(link = mark.url)
                    else -> style
                }
                if (mark is RichTextSpanMark.Image) images[index] = mark
            }
        }
        val segments = segments(text, styles, images, options)
        val out = StringBuilder()
        val open = mutableListOf<Wrapper>()
        // whitespace after a run, held until the markup that ends the run has been written
        val pending = StringBuilder()
        segments.forEachIndexed { index, segment ->
            val code = segment.style.code && segment.image == null
            val body = text.substring(segment.start, segment.end)
            if (!code && segment.image == null && body.all { it.isWhitespace() }) {
                pending.append(body)
                return@forEachIndexed
            }
            val wanted = wrappers(segment)
            // close what this run isn't in, and everything opened inside it
            val keep = open.indexOfFirst { it !in wanted }.let { if (it == -1) open.size else it }
            while (open.size > keep) out.append(open.removeAt(open.lastIndex).close(options))
            val lead = if (code || segment.image != null) "" else body.takeWhile { it.isWhitespace() }
            // markdown drops the spaces a line starts with, and reads four of them as code
            if (out.isNotEmpty()) out.append(pending).append(lead)
            pending.clear()
            // open the ones that last longest first, so each closes before the ones around it
            (wanted - open.toSet())
                .sortedByDescending { wrapper -> segments.drop(index).takeWhile { it.blank(text) || wrapper in wrappers(it) }.size }
                .forEach {
                    // a ! right before a link would make it an image
                    if (it is Wrapper.Link && out.endsWith("!") && !out.endsWith("\\!")) out.insert(out.length - 1, '\\')
                    out.append(it.open(options))
                    open += it
                }
            when {
                segment.image != null -> out.append("![")
                    .append(escape(segment.image.description.orEmpty(), 0, segment.image.description.orEmpty().length, options))
                    .append("](").append(destination(segment.image.url)).append(")")
                code -> out.append(codeSpan(body))
                segment.bare -> out.append(body.trim())
                else -> {
                    val trail = body.takeLastWhile { it.isWhitespace() }
                    out.append(escape(text, segment.start + lead.length, segment.end - trail.length, options))
                    pending.append(trail)
                }
            }
        }
        while (open.isNotEmpty()) out.append(open.removeAt(open.lastIndex).close(options))
        return out.toString()
    }

    private fun Segment.blank(text: String): Boolean = image == null && !style.code && text.substring(start, end).all { it.isWhitespace() }

    private fun wrappers(segment: Segment): Set<Wrapper> = buildSet {
        val style = segment.style
        if (style.link != null && !segment.bare) add(Wrapper.Link(style.link))
        if (style.bold) add(Wrapper.Bold)
        if (style.italic) add(Wrapper.Italic)
        if (style.strike) add(Wrapper.Strike)
    }

    private val bareUrl = Regex("""^(https?://|www\.)[^\s<>()\[\]*_~`\\]*[A-Za-z0-9/]$""")

    /**
     * the line cut into runs of one style. a link whose text is its address, alone in its style,
     * is written bare (`https://…`), as people write them, when markdown would read it back as one
     */
    private fun segments(text: String, styles: Array<Style>, images: Map<Int, RichTextSpanMark.Image>, options: Options): List<Segment> {
        val segments = mutableListOf<Segment>()
        var start = 0
        while (start < text.length) {
            var end = start + 1
            if (start !in images) while (end < text.length && end !in images && styles[end] == styles[start]) end++
            val style = styles[start]
            val body = text.substring(start, end)
            val url = style.link
            val linkStart = start == 0 || styles[start - 1].link != url
            val linkEnd = end == text.length || styles[end].link != url
            val bare = !options.escapeAll && url != null && start !in images && !style.code && linkStart && linkEnd &&
                (url == body || url == "http://$body") && bareUrl.matches(body) &&
                (start == 0 || text[start - 1].isWhitespace()) &&
                (end == text.length || text[end].isWhitespace() || text[end] in ".,;:!?")
            segments += Segment(start, end, style, images[start], bare)
            start = end
        }
        return segments
    }

    private val entityLike = Regex("""^&(#[xX]?[0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);""")

    private fun Char.isAsciiPunctuation(): Boolean = this in '!'..'/' || this in ':'..'@' || this in '['..'`' || this in '{'..'~'

    /** [text] from [from] to [to], with what markdown would read as markup escaped */
    private fun escape(text: String, from: Int, to: Int, options: Options): String = buildString {
        for (index in from until to) {
            val c = text[index]
            val previous = text.getOrNull(index - 1)
            val next = text.getOrNull(index + 1)
            val escaped = if (options.escapeAll) {
                c.isAsciiPunctuation()
            } else {
                when (c) {
                    '\\' -> next == null || next.isAsciiPunctuation()
                    '*', '`', '[', ']' -> true
                    // inside a word, an underscore is just an underscore
                    '_' -> !(previous?.isLetterOrDigit() == true && next?.isLetterOrDigit() == true)
                    '<' -> next != null && (next.isLetter() || next == '/' || next == '!' || next == '?')
                    // at either end of the run, a ~ may sit beside a strikethrough's ~~
                    '~' -> previous == '~' || next == '~' || index == from || index == to - 1
                    '&' -> entityLike.containsMatchIn(text.substring(index))
                    else -> false
                }
            }
            if (escaped) append('\\')
            append(c)
        }
    }

    private fun codeSpan(text: String): String {
        val fence = "`".repeat((Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0) + 1)
        val pad = text.startsWith("`") || text.endsWith("`") || (text.length >= 2 && text.startsWith(" ") && text.endsWith(" ") && text.isNotBlank())
        return if (pad) "$fence $text $fence" else "$fence$text$fence"
    }

    /** a link's address, as markdown has it between the parentheses */
    private fun destination(url: String): String {
        if (url.any { it.isWhitespace() || it == '<' || it == '>' }) {
            return "<" + url.replace("\\", "\\\\").replace("<", "\\<").replace(">", "\\>").replace("\n", " ") + ">"
        }
        var depth = 0
        var balanced = true
        for (c in url) {
            if (c == '(') depth++
            if (c == ')' && --depth < 0) balanced = false
        }
        balanced = balanced && depth == 0
        return buildString {
            url.forEachIndexed { index, c ->
                val escaped = when (c) {
                    '\\' -> true
                    '(', ')' -> !balanced
                    '&' -> entityLike.containsMatchIn(url.substring(index))
                    else -> false
                }
                if (escaped) append('\\')
                append(c)
            }
        }
    }

    /** whether a link is one markdown makes of an address on its own */
    private fun autolinked(text: String, url: String): Boolean = url == text || url == "http://$text" || url == "mailto:$text"

    /**
     * what a document says, as markdown can say it: its lines of text (not the blank ones, which
     * the writer adds and markdown drops), each with its kind, its text, and each character's
     * style. markup around a space can't be told from markup beside it, so spaces have only code
     */
    internal fun signature(document: RichTextDocument): List<String> = document.blocks.mapNotNull { block ->
        val text = block.text
        val styles = Array(text.length) { mutableSetOf<String>() }
        for (mark in block.spans) {
            for (index in mark.range) {
                if (index !in text.indices) continue
                val blank = text[index].isWhitespace()
                val style = when (mark) {
                    is RichTextSpanMark.Bold -> if (blank || block.headingLevel > 0) null else "bold"
                    is RichTextSpanMark.Italic -> if (blank) null else "italic"
                    is RichTextSpanMark.Strikethrough -> if (blank) null else "strike"
                    is RichTextSpanMark.CodeSpan -> "code"
                    // markdown links an address on its own, so one may come back linked or not
                    is RichTextSpanMark.Link -> if (blank || autolinked(text.substring(mark.range.first, mark.range.last + 1), mark.url)) null else "link ${mark.url}"
                    is RichTextSpanMark.Image -> "image ${mark.url} ${mark.description.orEmpty()}"
                    else -> null
                }
                if (style != null) styles[index] += style
            }
        }
        var start = 0
        var end = text.length
        while (start < end && text[start].isWhitespace() && styles[start].isEmpty()) start++
        while (end > start && text[end - 1].isWhitespace() && styles[end - 1].isEmpty()) end--
        val kind = when (val type = block.type) {
            is RichTextBlockType.ListItem -> "item ${type.ordered} ${type.indent}"
            else -> "line"
        }
        if (kind == "line" && block.headingLevel == 0 && start == end) {
            null
        } else {
            "$kind ${block.headingLevel}: " + (start until end).joinToString("") { "${text[it]}${styles[it].sorted()}" }
        }
    }
}
