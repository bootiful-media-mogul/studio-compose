package com.joshlong.mogul.client.writing

import androidx.compose.ui.text.TextRange
import com.mohamedrejeb.richeditor.annotation.ExperimentalRichTextApi
import com.mohamedrejeb.richeditor.document.RichTextBlock
import com.mohamedrejeb.richeditor.document.RichTextBlockType
import com.mohamedrejeb.richeditor.document.RichTextDocument
import com.mohamedrejeb.richeditor.document.RichTextSpanMark
import com.mohamedrejeb.richeditor.model.RichTextState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalRichTextApi::class)
class RichTextMarkdownTest {

    /** markdown as the editor holds it, written back out */
    private fun throughTheEditor(markdown: String): String? = RichTextMarkdown.read(markdown)?.let { document ->
        RichTextMarkdown.write(RichTextState().setRichTextDocument(document).toRichTextDocument())
    }

    private fun typed(text: String): String = RichTextMarkdown.write(RichTextState().apply { setText(text) }.toRichTextDocument())

    private fun paragraph(text: String, vararg spans: RichTextSpanMark) = RichTextBlock(text, spans = spans.toList())

    private fun write(vararg blocks: RichTextBlock) = RichTextMarkdown.write(RichTextDocument(blocks.toList()))

    @Test
    fun markdownTheEditorCanHoldComesBackAsItWas() {
        listOf(
            "",
            "plain",
            "First paragraph.\n\nSecond paragraph.",
            "line one\nline two",
            "a\n\n\n\nb",
            "trailing newline\n",
            "**bold** and *italic* and ~~struck~~",
            "**bold *both* bold** and [li**n**k](https://example.com)",
            "# One\n\nbody\n\n## Two\n\n### Three\n\ntext",
            "## a *b*",
            "intro\n\n- a\n- b\n\noutro",
            "- a\n  - nested\n- b\n\n3. three\n4. four",
            "1. x\n   - y\n     1. z",
            "a\n\n1. x\n\n2. y",
            "-\n- b",
            "a [link](https://example.com) here",
            "an image ![a caption](https://example.com/a.png) here",
            "`code` span and ``a ` tick``",
            "https://bare.example.com and www.example.com.",
            "snake_case_name",
            "2 \\* 3 \\* 4",
            "\\# not a heading",
        ).forEach { markdown ->
            assertEquals(markdown, RichTextMarkdown.read(markdown)?.let(RichTextMarkdown::write), "read and written: $markdown")
            assertEquals(markdown, throughTheEditor(markdown), "through the editor: $markdown")
        }
    }

    @Test
    fun markdownTheEditorCanHoldComesBackMeaningTheSame() {
        mapOf(
            "_under_ and __strong__" to "*under* and **strong**",
            "* one\n* two" to "- one\n- two",
            "1) one\n2) two" to "1. one\n2. two",
            "&amp; &lt;x&gt; &copy; &#65;" to "& \\<x> © A",
            "- item\n  carried on\n- b" to "- item carried on\n- b",
            "Title\n=====" to "# Title",
            "<https://example.com>" to "https://example.com",
            "# **bold heading**" to "# bold heading",
            "# head #" to "# head",
            "[ref] without a definition" to "\\[ref\\] without a definition",
        ).forEach { (markdown, expected) ->
            val written = throughTheEditor(markdown)
            assertEquals(expected, written, markdown)
            assertTrue(RichTextMarkdown.sameMeaning(markdown, written!!), "$markdown means what $written does")
            assertNotNull(RichTextMarkdown.holdable(markdown), markdown)
        }
    }

    @Test
    fun markdownWhoseMeaningTheEditorWouldChangeIsntHeld() {
        // two lists, as their bullets differ, which the editor would make one
        assertNotNull(RichTextMarkdown.read("* one\n+ two"))
        assertNull(RichTextMarkdown.holdable("* one\n+ two"))
        // a link inside code: the editor keeps the link and drops the code
        assertNull(RichTextMarkdown.holdable("[`code`](https://example.com)"))
        assertNotNull(RichTextMarkdown.holdable("`code` and [a link](https://example.com)"))
    }

    @Test
    fun markdownTheEditorCantHoldIsntRead() {
        listOf(
            "```\nfenced\n```",
            "a\n\n    indented code",
            "> a quote",
            "| a | b |\n|---|---|\n| 1 | 2 |",
            "---",
            "<div>html</div>",
            "inline <span>html</span>",
            "line one  \nhard break",
            "line one\\\nhard break",
            "[t](/u \"a title\")",
            "[ref]: https://example.com\n\n[ref]",
            "\$x\$ math",
            "==highlighted==",
            "- [ ] a task",
            "- one\n\n  two paragraphs",
        ).forEach { assertNull(RichTextMarkdown.read(it), it) }
    }

    @Test
    fun whatIsTypedComesBackAsTyped() {
        listOf(
            "2 * 3 * 4",
            "snake_case_name and __init__",
            "# not a heading",
            "> not a quote",
            "- not a list",
            "+ not a list",
            "1. not a list",
            "===",
            "---",
            "a [b] c",
            "back\\slash and \\*",
            "<tag> & stuff &amp; a < b",
            "`ticks`",
            "~~tildes~~",
            "x==y==z",
            "\$5 and \$x\$",
            "| a | b |",
            "Hi! [there]",
            "https://example.com/a_b",
            "      indented",
        ).forEach { text ->
            val markdown = typed(text)
            val document = assertNotNull(RichTextMarkdown.read(markdown), "$text as $markdown")
            assertEquals(text.trim(), document.blocks.joinToString("\n") { it.text }, "$text as $markdown")
            assertTrue(document.blocks.all { block -> block.spans.all { it is RichTextSpanMark.Link } }, "$text as $markdown")
        }
        // and as plainly as can be
        assertEquals("2 \\* 3", typed("2 * 3"))
        assertEquals("snake_case_name", typed("snake_case_name"))
        assertEquals("a < b & c", typed("a < b & c"))
        assertEquals("https://example.com/a_b", typed("https://example.com/a_b"))
        assertEquals("indented", typed("    indented"))
    }

    @Test
    fun stylesAreWrittenAsMarkdown() {
        assertEquals("**bold** text", write(paragraph("bold text", RichTextSpanMark.Bold(0..3))))
        // spaces at the ends of a run go outside its markup, or it wouldn't be read as markup
        assertEquals("a **bold** b", write(paragraph("a bold b", RichTextSpanMark.Bold(1..6))))
        assertEquals("**bold *both*** *italic*", write(paragraph("bold both italic", RichTextSpanMark.Bold(0..8), RichTextSpanMark.Italic(5..15))))
        assertEquals("un*believ*able", write(paragraph("unbelievable", RichTextSpanMark.Italic(2..7))))
        assertEquals("~~gone~~", write(paragraph("gone", RichTextSpanMark.Strikethrough(0..3))))
        assertEquals("see [the **docs**](https://example.com)", write(paragraph("see the docs", RichTextSpanMark.Link(4..11, "https://example.com"), RichTextSpanMark.Bold(8..11))))
        assertEquals("[a (b)](https://example.com/a_(b))", write(paragraph("a (b)", RichTextSpanMark.Link(0..4, "https://example.com/a_(b)"))))
        assertEquals("[a](https://example.com/a\\(b)", write(paragraph("a", RichTextSpanMark.Link(0..0, "https://example.com/a(b"))))
        assertEquals("[a](<https://example.com/a b>)", write(paragraph("a", RichTextSpanMark.Link(0..0, "https://example.com/a b"))))
        assertEquals("run `x = 1` now", write(paragraph("run x = 1 now", RichTextSpanMark.CodeSpan(4..8))))
        assertEquals("``a`b``", write(paragraph("a`b", RichTextSpanMark.CodeSpan(0..2))))
        assertEquals("![a cat](https://example.com/cat.png)", write(paragraph("￼", RichTextSpanMark.Image(0..0, "https://example.com/cat.png", description = "a cat"))))
        // a ! before a link would make it an image
        assertEquals("Hi\\![there](https://example.com)", write(paragraph("Hi!there", RichTextSpanMark.Link(3..7, "https://example.com"))))
        // markdown can't start or end a run on punctuation that touches a letter, so the punctuation goes without
        assertEquals("a.**b**", write(paragraph("a.b", RichTextSpanMark.Bold(1..2))))
        // a heading is bold already
        assertEquals("# Title", write(RichTextBlock("Title", spans = listOf(RichTextSpanMark.Bold(0..4)), headingLevel = 1)))
        assertEquals("## a \\#", write(RichTextBlock("a #", headingLevel = 2)))
    }

    @Test
    fun listsAreSetApartAndNumbered() {
        fun item(text: String, ordered: Boolean = false, indent: Int = 0, startNumber: Int? = null) =
            RichTextBlock(text, type = RichTextBlockType.ListItem(ordered, indent, startNumber))
        // a list right under a line of text could be read as more of it, and a line right under an item would be
        assertEquals("intro\n\n- a\n- b\n\noutro", write(paragraph("intro"), item("a"), item("b"), paragraph("outro")))
        assertEquals("# Title\n\n-", write(RichTextBlock("Title", headingLevel = 1), item("")))
        assertEquals("1. a\n2. b\n3. c", write(item("a", true), item("b", true), item("c", true)))
        assertEquals("7. a\n8. b", write(item("a", true, startNumber = 7), item("b", true)))
        // an item's items line up with its text, however wide its marker
        assertEquals("1. a\n   - b\n     10. c\n         - d", write(item("a", true), item("b", indent = 1), item("c", true, 2, startNumber = 10), item("d", indent = 3)))
        // an item can't be two levels under the one before it
        assertEquals("- a\n  - b", write(item("a"), item("b", indent = 2)))
        assertEquals("- # Heading", write(RichTextBlock("Heading", type = RichTextBlockType.ListItem(false, 0), headingLevel = 1)))
        assertEquals("- # Heading", throughTheEditor("- # Heading"))
    }

    /** text styled a word or more at a time, as it is in the editor, always reads back as it was written */
    @Test
    fun styledProseComesBackAsItWas() {
        val random = Random(42)
        val alphabet = "abcdefghij klmno pqrst  uvw, xyz. Hi! (a) \"q\" 3: it's ok?"
        repeat(2000) {
            var linked = false
            val blocks = List(random.nextInt(1, 4)) {
                val text = CharArray(random.nextInt(1, 24)) { alphabet[random.nextInt(alphabet.length)] }.concatToString()
                val spans = List(random.nextInt(0, 4)) {
                    var first = random.nextInt(text.length)
                    var last = random.nextInt(first, text.length)
                    while (first > 0 && text[first - 1] != ' ') first--
                    while (last < text.lastIndex && text[last + 1] != ' ') last++
                    when (random.nextInt(5)) {
                        0 -> RichTextSpanMark.Bold(first..last)
                        1 -> RichTextSpanMark.Italic(first..last)
                        2 -> RichTextSpanMark.Strikethrough(first..last)
                        3 -> RichTextSpanMark.CodeSpan(first..last)
                        else -> if (linked) RichTextSpanMark.Bold(first..last) else RichTextSpanMark.Link(first..last, "https://example.com/$it").also { linked = true }
                    }
                }
                val type = if (random.nextInt(4) == 0) RichTextBlockType.ListItem(random.nextBoolean(), 0) else RichTextBlockType.Paragraph
                RichTextBlock(text, type = type, spans = spans, headingLevel = if (random.nextInt(6) == 0) 2 else 0)
            }
            val document = RichTextDocument(blocks)
            val markdown = RichTextMarkdown.write(document)
            val read = assertNotNull(RichTextMarkdown.read(markdown), markdown)
            assertEquals(RichTextMarkdown.signature(RichTextMarkdown.fitted(document)), RichTextMarkdown.signature(read), markdown)
        }
    }

    /** what's selected in the editor after [selected] (its first appearance, or the one after [after]) is selected in the field */
    private fun selectedInTheEditor(markdown: String, selected: String, after: Int = 0): String? {
        val text = RichTextState().setRichTextDocument(assertNotNull(RichTextMarkdown.read(markdown))).annotatedString.text
        val from = markdown.indexOf(selected, after)
        val range = RichTextMarkdown.editorSelection(markdown, TextRange(from, from + selected.length), text) ?: return null
        return text.substring(range.min, range.max)
    }

    @Test
    fun aSelectionInTheFieldIsTheSameTextInTheEditor() {
        assertEquals("the", selectedInTheEditor("see the cat", "the"))
        assertEquals("the", selectedInTheEditor("see **the** cat", "the"))
        assertEquals("the", selectedInTheEditor("see **the** cat", "**the**"))
        assertEquals("the", selectedInTheEditor("# Head *it*\n\nsee the cat", "the"))
        assertEquals("it", selectedInTheEditor("# Head *it*\n\nsee the cat", "it"))
        assertEquals("two", selectedInTheEditor("- one\n- two\n  - nested\n1. a\n2. b", "two"))
        assertEquals("b", selectedInTheEditor("- one\n- two\n  - nested\n1. a\n2. b", "b"))
        assertEquals("link", selectedInTheEditor("a [link](http://x.com) b", "link"))
        assertEquals("link", selectedInTheEditor("a [link](http://x.com) b", "[link](http://x.com)"))
        assertEquals("* 3", selectedInTheEditor("2 \\* 3", "\\* 3"))
        assertEquals("& y", selectedInTheEditor("x &amp; y", "&amp; y"))
        assertEquals("one line", selectedInTheEditor("line one\nline two", "one\nline"))
        assertEquals("code", selectedInTheEditor("run `code` now", "code"))
        assertEquals("the", selectedInTheEditor("a\r\n\r\nsee the cat", "the"))
        assertEquals("the", selectedInTheEditor("a\n\n\nsee ![pic](http://p.png) the cat", "the"))
    }

    @Test
    fun aSelectionOfOnlyMarkupIsACaret() = assertEquals("", selectedInTheEditor("see **the** cat", "**"))

    @Test
    fun aCaretInTheFieldIsACaretInTheEditor() {
        val markdown = "see **the** cat"
        val text = RichTextState().setRichTextDocument(assertNotNull(RichTextMarkdown.read(markdown))).annotatedString.text
        assertEquals(TextRange(text.indexOf("cat")), RichTextMarkdown.editorSelection(markdown, TextRange(markdown.indexOf("cat")), text))
    }

    @Test
    fun markdownTheEditorCantHoldHasNoSelection() =
        assertNull(RichTextMarkdown.editorSelection("```\ncode\n```", TextRange(4, 8), "code"))
}
