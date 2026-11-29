package com.joshlong.mogul.client.writing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import com.joshlong.mogul.client.ui.MogulTextField
import kotlin.test.Test
import kotlin.test.assertEquals

/** the rich text tool, as it's used: opened from under a text field, edited, and read back from the field */
@OptIn(ExperimentalTestApi::class)
class RichTextToolTest {

    private var value by mutableStateOf("")

    private fun ComposeUiTest.openTheTool(markdown: String) {
        this@RichTextToolTest.value = markdown
        setContent { MogulTextField(this@RichTextToolTest.value, { this@RichTextToolTest.value = it }, singleLine = false) }
        // the writing assistant comes first; the rich text editor is the next tool
        onNodeWithContentDescription("Next tool").performClick()
        onNodeWithContentDescription("Rich text").performClick()
        waitForIdle()
        // as you would, click into it
        if (onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()) editor().performClick()
    }

    /** the editor: the field itself, above the tool's own fields */
    private fun ComposeUiTest.editor(): SemanticsNodeInteraction = onAllNodes(hasSetTextAction())[0]

    private fun ComposeUiTest.waitForValue(expected: String) {
        runCatching { waitUntil(timeoutMillis = 2_000) { this@RichTextToolTest.value == expected } }
        assertEquals(expected, this@RichTextToolTest.value)
    }

    @Test
    fun theFieldItselfBecomesTheEditor() = runComposeUiTest {
        openTheTool("Hello **world**")
        // no second text area: the field's own text is the rich text, without its markup
        assertEquals(1, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        onNodeWithText("Hello world").assertExists()
        // and closing the tool gives the field its markdown back
        onNodeWithContentDescription("Close").performClick()
        onNodeWithText("Hello **world**").assertExists()
    }

    @Test
    fun openingTheToolLeavesTheFieldAlone() = runComposeUiTest {
        // the editor would write these differently, but only an edit writes anything
        openTheTool("Hello _world_\n\n* one\n* two")
        onNodeWithContentDescription("Bold").assertIsOff()
        mainClock.advanceTimeBy(1_000)
        assertEquals("Hello _world_\n\n* one\n* two", this@RichTextToolTest.value)
    }

    @Test
    fun anEditInTheEditorGoesBackToTheFieldAsMarkdown() = runComposeUiTest {
        openTheTool("Hello _world_ now")
        editor().performTextInputSelection(TextRange(15))
        editor().performTextInput(", and 2 * 3")
        waitForValue("Hello *world* now, and 2 \\* 3")
    }

    @Test
    fun theToolbarFormatsTheSelection() = runComposeUiTest {
        openTheTool("Hello world\n\nThe end")
        editor().performTextInputSelection(TextRange(0, 5))
        onNodeWithContentDescription("Bold").performClick()
        waitForValue("**Hello** world\n\nThe end")
        onNodeWithContentDescription("Bold").assertIsOn()

        editor().performTextInputSelection(TextRange(6, 11))
        onNodeWithContentDescription("Italic").performClick()
        waitForValue("**Hello** *world*\n\nThe end")

        // the heading and list buttons work on the line the caret is on
        editor().performTextInputSelection(TextRange(14))
        onNodeWithContentDescription("Heading 2").performClick()
        waitForValue("**Hello** *world*\n\n## The end")
        onNodeWithContentDescription("Heading 2").assertIsOn()
        onNodeWithContentDescription("Heading 2").performClick()
        onNodeWithContentDescription("List").performClick()
        waitForValue("**Hello** *world*\n\n- The end")
    }

    @Test
    fun aLinkIsAddedToTheSelection() = runComposeUiTest {
        openTheTool("Read the docs")
        editor().performTextInputSelection(TextRange(9, 13))
        onNodeWithContentDescription("Link").performClick()
        onAllNodes(hasSetTextAction())[1].performTextInput("https://spring.io")
        onNodeWithText("Accept").performClick()
        waitForValue("Read the [docs](https://spring.io)")
    }

    @Test
    fun anImageIsInsertedAtTheCaret() = runComposeUiTest {
        openTheTool("A cat:")
        editor().performTextInputSelection(TextRange(6))
        onNodeWithContentDescription("Image").performClick()
        onAllNodes(hasSetTextAction())[1].performTextInput("https://example.com/cat.png")
        onAllNodes(hasSetTextAction())[2].performTextInput("a cat")
        onNodeWithText("Accept").performClick()
        waitForValue("A cat:![a cat](https://example.com/cat.png)")
    }

    @Test
    fun theShortcutsBoldAndItalicize() = runComposeUiTest {
        openTheTool("Hello world")
        val shortcut = if (System.getProperty("os.name").startsWith("Mac")) Key.MetaLeft else Key.CtrlLeft
        editor().performTextInputSelection(TextRange(0, 5))
        editor().performKeyInput { withKeyDown(shortcut) { pressKey(Key.B) } }
        waitForValue("**Hello** world")
        editor().performTextInputSelection(TextRange(6, 11))
        editor().performKeyInput { withKeyDown(shortcut) { pressKey(Key.I) } }
        waitForValue("**Hello** *world*")
    }

    @Test
    fun aValueFromElsewhereGoesIntoTheEditor() = runComposeUiTest {
        openTheTool("Hello")
        // as the writing assistant, or a save coming back, would set it
        this@RichTextToolTest.value = "Hello **there**"
        waitUntil(timeoutMillis = 3_000) { onAllNodesWithText("Hello there").fetchSemanticsNodes().isNotEmpty() }
        // the editor has it, as an edit there shows
        editor().performTextInputSelection(TextRange(0))
        editor().performTextInput("Oh, ")
        waitForValue("Oh, Hello **there**")
    }

    @Test
    fun markdownTheEditorCantHoldIsOnlyShown() = runComposeUiTest {
        openTheTool("Some code:\n\n```\nprintln(1)\n```")
        onNodeWithText("can't be edited as rich text", substring = true).assertExists()
        onAllNodesWithText("println(1)", substring = true).onLast().assertExists()
        // the field stays plain text, with the markdown in it
        assertEquals(1, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        onAllNodesWithText("```", substring = true)[0].assertExists()
        assertEquals("Some code:\n\n```\nprintln(1)\n```", this@RichTextToolTest.value)
    }
}
