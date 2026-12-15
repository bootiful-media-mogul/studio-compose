package com.joshlong.mogul.client.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** a grip carrying several texts, dragged with the mouse into a field, drops them all */
@OptIn(ExperimentalTestApi::class)
class TextDragUiTest {

    private var value by mutableStateOf("")

    @Test
    fun severalTextsDraggedTogetherLandInTheFieldOneAfterAnother() = runComposeUiTest {
        this@TextDragUiTest.value = "see"
        setContent {
            Column {
                MogulTextField(this@TextDragUiTest.value, { this@TextDragUiTest.value = it }, singleLine = false, minLines = 4)
                DragHandle({ listOf("[A](https://a.example) - one", "two") to "2 notes" })
            }
        }
        val grip = onNodeWithContentDescription("Drag into a field")
        val gripBounds = grip.fetchSemanticsNode().boundsInRoot
        val fieldBounds = onAllNodes(hasSetTextAction())[0].fetchSemanticsNode().boundsInRoot
        // from the middle of the grip to well below the field's text, inside the field
        val start = gripBounds.center
        val end = Offset(fieldBounds.center.x, fieldBounds.bottom - 4f)
        grip.performMouseInput {
            moveTo(start - gripBounds.topLeft)
            press()
            for (step in 1..10) moveTo(start - gripBounds.topLeft + (end - start) * (step / 10f))
            release()
        }
        waitForIdle()
        assertEquals("see [A](https://a.example) - one\ntwo\n", this@TextDragUiTest.value)
    }
}
