package com.joshlong.mogul.client.writing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import com.joshlong.mogul.client.ui.MogulTextField
import kotlin.test.Test
import kotlin.test.assertEquals

/** what's selected in a field is still selected when the rich text tool takes its place */
@OptIn(ExperimentalTestApi::class)
class RichTextSelectionTest {

    private var value by mutableStateOf("")

    @Test
    fun aWordSelectedInTheFieldIsSelectedInTheEditorAndCanBeMadeItalic() = runComposeUiTest {
        this@RichTextSelectionTest.value = "see the cat"
        setContent { MogulTextField(this@RichTextSelectionTest.value, { this@RichTextSelectionTest.value = it }, singleLine = false) }
        val field = onAllNodes(hasSetTextAction())[0]
        field.performMouseInput { click() }
        field.performTextInputSelection(TextRange(4, 7))
        waitForIdle()
        // with the mouse, as in the studio
        onNodeWithContentDescription("Next tool").performMouseInput { click() }
        onNodeWithContentDescription("Rich text").performMouseInput { click() }
        waitForIdle()
        mainClock.advanceTimeBy(500)
        waitForIdle()
        val editor = onAllNodes(hasSetTextAction())[0].fetchSemanticsNode()
        assertEquals(TextRange(4, 7), editor.config[SemanticsProperties.TextSelectionRange])
        onNodeWithContentDescription("Italic").performMouseInput { click() }
        runCatching { waitUntil(timeoutMillis = 2_000) { this@RichTextSelectionTest.value == "see *the* cat" } }
        assertEquals("see *the* cat", this@RichTextSelectionTest.value)
    }
}
