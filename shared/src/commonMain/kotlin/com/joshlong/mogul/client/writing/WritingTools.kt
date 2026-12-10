package com.joshlong.mogul.client.writing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.joshlong.mogul.client.api.Mogul
import com.joshlong.mogul.client.i18n.t
import com.joshlong.mogul.client.theme.Gutter
import com.joshlong.mogul.client.theme.TextSize
import com.joshlong.mogul.client.theme.palette
import com.joshlong.mogul.client.ui.Icon
import com.joshlong.mogul.client.ui.IconButton
import com.joshlong.mogul.client.ui.KeepsTheKeyboard
import com.joshlong.mogul.client.ui.InputTool
import com.joshlong.mogul.client.ui.MogulButton
import com.joshlong.mogul.client.ui.MogulIcon
import com.joshlong.mogul.client.ui.MogulTextField
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.ImageRequest
import com.joshlong.mogul.client.platform.browser
import com.joshlong.mogul.client.publications.formatNumber
import com.joshlong.mogul.client.ui.FieldEditor
import com.joshlong.mogul.client.ui.fieldTextStyle
import com.mohamedrejeb.richeditor.annotation.ExperimentalRichTextApi
import com.mohamedrejeb.richeditor.model.HeadingStyle
import com.mohamedrejeb.richeditor.model.ImageData
import com.mohamedrejeb.richeditor.model.ImageLoader
import com.mohamedrejeb.richeditor.model.LocalImageLoader
import com.mohamedrejeb.richeditor.model.RichTextState
import com.mohamedrejeb.richeditor.model.rememberRichTextState
import com.mohamedrejeb.richeditor.ui.BasicRichTextEditor
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import org.jetbrains.compose.resources.painterResource
import coil3.ImageLoader as CoilImageLoader
import coil3.size.Size as CoilSize

/**
 * the writing assistant (WritingAssistant.vue), as a tool under a text field. [limits] are the
 * lengths the field's text has to fit, if it knows any, offered as one-tap choices under
 * Rewrite > Concise
 */
fun writingAssistantTool(limits: List<CharacterLimit> = emptyList()): InputTool =
    InputTool(MogulIcon.Rewrite, t("icons.writing-assistant")) { value, onValueChange -> WritingAssistant(value, onValueChange, limits) }

/**
 * the rich text editor, as a tool under a text field, where Markdown.vue's toolbar and preview
 * were: while it's open, the field's own text is edited as rich text, and each edit goes back to
 * the field's value as markdown
 */
fun richTextTool(): InputTool =
    InputTool(MogulIcon.Markdown, t("icons.rich-text"), edit = { value, selection, onValueChange -> rememberRichTextFieldEditor(value, selection, onValueChange) })

/** both, as InputTools.vue put them under a long text field */
fun writingTools(limits: List<CharacterLimit> = emptyList()): List<InputTool> = listOf(writingAssistantTool(limits), richTextTool())

private enum class ActiveTool { None, Rewrite, Ai }

// one answer, and two more chances to fix it
private const val MAX_REWRITE_TRIES = 3

private fun aiPrompt(instruction: String, text: String) = """$instruction Return only the new text, and nothing else.
        ==========================================
        $text
      """

/**
 * a single prompt for the ai. when the text box already has content we ask the model to
 * transform it using the user's instruction; when it's empty, to write something from scratch.
 */
private fun buildPrompt(instruction: String, existing: String): String =
    if (existing.isEmpty()) "$instruction\n\nReturn only the requested text, and nothing else."
    else """Follow the instruction below to rewrite or transform the text that appears after the line made of "="'s. Return only the resulting text, and nothing else.

Instruction: $instruction
==========================================
$existing"""

@Composable
private fun WritingAssistant(value: String, onValueChange: (String) -> Unit, limits: List<CharacterLimit>) {
    val scope = rememberCoroutineScope()
    var activeTool by remember { mutableStateOf(ActiveTool.None) }
    var previous by remember { mutableStateOf("") }
    var proposalApprovalRequired by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    // Rewrite > Concise opens a row of its own: how short, each a single tap
    var conciseOpen by remember { mutableStateOf(false) }
    // what's still wrong with a proposal the ai couldn't get right, to say beside accept and revert
    var shortfall by remember { mutableStateOf<String?>(null) }

    // every ai answer is a proposal: the text changes, and the user accepts or reverts it
    fun propose(updated: String) {
        previous = value
        onValueChange(updated)
        proposalApprovalRequired = true
    }

    fun reset() {
        proposalApprovalRequired = false
        activeTool = ActiveTool.None
        conciseOpen = false
        shortfall = null
        prompt = ""
        working = false
    }

    // a rewrite whose answer can be checked is asked again, told what was wrong, until it's
    // right or it's had enough tries; the last answer is proposed either way, with what's
    // still wrong with it
    fun askChecked(request: String, original: String, limit: Int?) {
        if (working) return
        working = true
        scope.launch {
            try {
                var answer = Mogul.ai.chat(request)
                var problems = rewriteProblems(original, answer, limit)
                var tries = 1
                while (problems != null && tries < MAX_REWRITE_TRIES) {
                    answer = Mogul.ai.chat(retryPrompt(request, answer, problems))
                    problems = rewriteProblems(original, answer, limit)
                    tries++
                }
                shortfall = if (problems == null) null
                else buildList {
                    if (limit != null && answer.length > limit) add(t("writingassistant.over-limit", "count" to answer.length, "limit" to limit))
                    val lost = linksLost(original, answer)
                    if (lost.isNotEmpty()) add(t("writingassistant.links-lost", "links" to lost.joinToString(", ")))
                }.joinToString(" ")
                propose(answer)
            } finally {
                working = false
            }
        }
    }

    fun concise(limit: Int?) {
        val text = value.trim()
        if (text.isEmpty()) return
        askChecked(concisePrompt(text, limit), text, limit)
    }

    fun ask(question: String) {
        if (working) return
        working = true
        scope.launch {
            try {
                propose(Mogul.ai.chat(question))
            } finally {
                working = false
            }
        }
    }

    fun rewrite(style: String) {
        if (value.trim().isEmpty()) return
        ask(aiPrompt("""Please rewrite the text following the line made of "="'s $style.""", value))
    }

    if (proposalApprovalRequired) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gutter.third)) {
            shortfall?.let { Text(it, Modifier.fillMaxWidth(), color = palette.danger, fontSize = TextSize.sm, textAlign = TextAlign.Center) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gutter.half, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Text(t("buttons.accept"), Modifier.clickable(role = Role.Button) { reset() }, color = palette.ink, fontWeight = FontWeight.SemiBold, fontSize = TextSize.sm)
                Text("|", color = palette.muted, fontSize = TextSize.sm)
                Text(
                    t("buttons.revert"),
                    Modifier.clickable(role = Role.Button) {
                        onValueChange(previous)
                        reset()
                    },
                    color = palette.ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = TextSize.sm,
                )
            }
        }
        return
    }

    // the tools span the panel, under the carousel that opened it: each row of buttons
    // splits the width evenly, so the rewrite styles line up under the tools that open them
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gutter.third), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gutter.third)) {
            ToolButton(MogulIcon.Proofread, t("writingassistant.buttons.proofread"), active = false, enabled = !working, modifier = Modifier.weight(1f)) {
                val contents = value.trim()
                if (contents.isNotEmpty()) {
                    activeTool = ActiveTool.None
                    ask(
                        """Please proof read the text following the line made of "="'s. Return only the proofread text, and nothing else.
        ==========================================
        $contents
      """,
                    )
                }
            }
            ToolButton(MogulIcon.Rewrite, t("writingassistant.buttons.rewrite"), active = activeTool == ActiveTool.Rewrite, enabled = !working, modifier = Modifier.weight(1f)) {
                activeTool = if (activeTool == ActiveTool.Rewrite) ActiveTool.None else ActiveTool.Rewrite
            }
            ToolButton(MogulIcon.Ai, t("writingassistant.buttons.generate-with-ai"), active = activeTool == ActiveTool.Ai, enabled = !working, modifier = Modifier.weight(1f)) {
                activeTool = if (activeTool == ActiveTool.Ai) ActiveTool.None else ActiveTool.Ai
            }
        }
        when (activeTool) {
            ActiveTool.Rewrite -> {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gutter.third)) {
                    ToolButton(MogulIcon.Friendly, t("writingassistant.buttons.friendly"), active = true, enabled = !working, modifier = Modifier.weight(1f)) { rewrite("to be more friendly in tone") }
                    ToolButton(MogulIcon.Concise, t("writingassistant.buttons.concise"), active = !conciseOpen, enabled = !working, modifier = Modifier.weight(1f)) { conciseOpen = !conciseOpen }
                    ToolButton(MogulIcon.Professional, t("writingassistant.buttons.professional"), active = true, enabled = !working, modifier = Modifier.weight(1f)) { rewrite("to sound more professional") }
                    ToolButton(MogulIcon.Engage, t("writingassistant.buttons.call-to-action"), active = true, enabled = !working, modifier = Modifier.weight(1f)) {
                        val text = value.trim()
                        if (text.isNotEmpty()) askChecked(callToActionPrompt(text), text, null)
                    }
                }
                if (conciseOpen) {
                    // every choice rewrites right away: the plain one, half as long, and whatever
                    // the field says its text has to fit and doesn't yet
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gutter.third)) {
                        ToolButton(null, t("writingassistant.buttons.shorter"), active = true, enabled = !working, modifier = Modifier.weight(1f)) { concise(null) }
                        halfOf(value)?.let { half ->
                            ToolButton(null, t("writingassistant.buttons.half"), active = true, enabled = !working, modifier = Modifier.weight(1f)) { concise(half) }
                        }
                        limitChoices(value, limits).forEach { limit ->
                            ToolButton(
                                null,
                                t("writingassistant.buttons.fits", "label" to limit.label, "max" to formatNumber(limit.max)),
                                active = true,
                                enabled = !working,
                                modifier = Modifier.weight(1f),
                            ) { concise(limit.max) }
                        }
                    }
                }
            }
            ActiveTool.Ai -> Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Gutter.radius)).background(palette.panelBg).padding(Gutter.half),
                verticalArrangement = Arrangement.spacedBy(Gutter.third),
            ) {
                MogulTextField(
                    prompt,
                    { prompt = it },
                    placeholder = t("writingassistant.placeholder"),
                    singleLine = false,
                    minLines = 3,
                    enabled = !working,
                    // a tool's own field doesn't open the tools again
                    withWritingTools = false,
                )
                Row {
                    MogulButton(
                        if (working) t("writingassistant.buttons.generating") else t("writingassistant.buttons.generate"),
                        onClick = {
                            val instruction = prompt.trim()
                            if (instruction.isNotEmpty()) ask(buildPrompt(instruction, value.trim()))
                        },
                        enabled = !working,
                    )
                }
            }
            ActiveTool.None -> Unit
        }
    }
}

/**
 * a writing-tools button: an icon over its label, on the panel color (raised when active). its
 * row gives it its width and the row's height, so a label that wraps keeps the buttons even
 */
@Composable
private fun ToolButton(icon: MogulIcon?, label: String, active: Boolean, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(Gutter.radius))
            .background(if (active) palette.panelBg else palette.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Gutter.half, vertical = Gutter.third),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) Icon(icon, null, size = 20.dp, tint = if (enabled) palette.ink else palette.muted)
        Text(label, color = if (enabled) palette.ink else palette.muted, fontSize = TextSize.sm, textAlign = TextAlign.Center)
    }
}

/** what a formatting button asks for before it can do anything */
private enum class PendingPrompt { None, Link, Image }

private val Bold = SpanStyle(fontWeight = FontWeight.Bold)

private val Italic = SpanStyle(fontStyle = FontStyle.Italic)

/**
 * the field's own text, as rich text (compose-rich-editor): while the tool is open, the field is
 * the editor, and the tool's panel has the toolbar the markdown tool had. the buttons work on the
 * selection, or the line the caret is on, and light up for what's there; each edit goes back to
 * the field's value as markdown (RichTextMarkdown). markdown the editor can't hold (code blocks,
 * quotes, tables, and the like) it never rewrites: the field stays plain text, and the panel
 * says why and shows it rendered, as the markdown tool's preview did
 */
@OptIn(ExperimentalRichTextApi::class, FlowPreview::class)
@Composable
private fun rememberRichTextFieldEditor(value: String, selection: TextRange?, onValueChange: (String) -> Unit): FieldEditor {
    val state = rememberRichTextState()
    // what was selected in the field when the tool opened, to select in the editor once it holds the text
    val opened = remember { selection }
    var restore by remember { mutableStateOf<TextRange?>(null) }
    val field by rememberUpdatedState(value)
    val send by rememberUpdatedState(onValueChange)
    // whether the editor can hold the field's markdown; null until it's been read
    var holdable by remember { mutableStateOf<Boolean?>(null) }
    var pending by remember { mutableStateOf(PendingPrompt.None) }
    var answer by remember { mutableStateOf("") }
    var caption by remember { mutableStateOf("") }
    // the selection a prompt was asked about: answering it takes the keyboard, and the selection with it
    var asked by remember { mutableStateOf(TextRange.Zero) }
    val editor = remember { FocusRequester() }

    LaunchedEffect(state) {
        val writer = RichTextMarkdown.Writer()
        // the markdown the editor's text writes as. it can differ from the field's (`_a_` is
        // written `*a*`), and only an edit in the editor writes it, so opening the tool changes nothing
        var written: String? = null
        // what the editor has sent the field that hasn't come back as its value yet, oldest first.
        // typing fast, the field can come back with one after the editor has sent the next
        val sent = ArrayDeque<String>()
        launch {
            snapshotFlow { field }
                // reading a long post takes a while, so it waits for typing in the field to stop
                .debounce { markdown -> if (written == null || markdown in sent) 0L else 300L }
                .collect { markdown ->
                    val echo = sent.indexOf(markdown)
                    if (echo >= 0) {
                        repeat(echo + 1) { sent.removeFirst() }
                        return@collect
                    }
                    // typed into the field, or rewritten by the writing assistant
                    sent.clear()
                    val document = RichTextMarkdown.holdable(markdown)
                    holdable = document != null
                    if (document != null) {
                        val first = written == null
                        state.setRichTextDocument(document, selection = if (first) null else state.selection)
                        written = writer.write(state.toRichTextDocument())
                        if (first && opened != null) restore = RichTextMarkdown.editorSelection(markdown, opened, state.annotatedString.text)
                    }
                }
        }
        snapshotFlow { state.annotatedString }.collect {
            if (holdable != true || written == null) return@collect
            val markdown = writer.write(state.toRichTextDocument())
            if (markdown != written) {
                written = markdown
                sent.addLast(markdown)
                send(markdown)
            }
        }
    }

    val colors = palette
    LaunchedEffect(state, colors) {
        state.config.linkColor = colors.accent
        state.config.linkTextDecoration = TextDecoration.Underline
        state.config.codeSpanColor = colors.ink
        state.config.codeSpanBackgroundColor = colors.panelBg
        state.config.codeSpanStrokeColor = colors.rule
    }

    if (holdable != true) {
        return FieldEditor(
            panel = {
                if (holdable == false) {
                    Column(verticalArrangement = Arrangement.spacedBy(Gutter.half)) {
                        Text(t("richtext.unsupported"), color = palette.muted, fontSize = TextSize.sm)
                        Column(Modifier.fillMaxWidth().padding(Gutter.half)) { MarkdownView(field) }
                    }
                }
            },
            field = null,
        )
    }

    // the editor takes the keyboard, and the selection, once it's in the field's place (the frame after it's composed)
    LaunchedEffect(restore) {
        val range = restore ?: return@LaunchedEffect
        withFrameNanos {}
        runCatching { editor.requestFocus() }
        state.selection = range
        restore = null
    }

    // a button does its work, then gives the editor back the keyboard, so typing carries on in the new style
    fun format(action: () -> Unit) {
        action()
        editor.requestFocus()
    }

    fun heading(style: HeadingStyle) = format { state.setHeadingStyle(if (state.currentHeadingStyle == style) HeadingStyle.Normal else style) }

    val panel: @Composable () -> Unit = { Column(verticalArrangement = Arrangement.spacedBy(Gutter.half)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gutter.half, Alignment.CenterHorizontally)) {
            IconButton(MogulIcon.Bold, t("icons.bold"), onClick = { format { state.toggleSpanStyle(Bold) } }, size = 20.dp, modifier = KeepsTheKeyboard, toggled = state.currentSpanStyle.fontWeight == FontWeight.Bold)
            IconButton(MogulIcon.Italic, t("icons.italic"), onClick = { format { state.toggleSpanStyle(Italic) } }, size = 20.dp, modifier = KeepsTheKeyboard, toggled = state.currentSpanStyle.fontStyle == FontStyle.Italic)
            IconButton(
                MogulIcon.Link,
                t("icons.link"),
                onClick = {
                    pending = PendingPrompt.Link
                    answer = state.selectedLinkUrl.orEmpty()
                    asked = state.selection
                },
                size = 20.dp,
                modifier = KeepsTheKeyboard,
                toggled = state.isLink,
            )
            IconButton(MogulIcon.List, t("icons.list"), onClick = { format { state.toggleUnorderedList() } }, size = 20.dp, modifier = KeepsTheKeyboard, toggled = state.isUnorderedList)
            IconButton(MogulIcon.H1, t("icons.h1"), onClick = { heading(HeadingStyle.H1) }, size = 20.dp, modifier = KeepsTheKeyboard, toggled = state.currentHeadingStyle == HeadingStyle.H1)
            IconButton(MogulIcon.H2, t("icons.h2"), onClick = { heading(HeadingStyle.H2) }, size = 20.dp, modifier = KeepsTheKeyboard, toggled = state.currentHeadingStyle == HeadingStyle.H2)
            IconButton(MogulIcon.H3, t("icons.h3"), onClick = { heading(HeadingStyle.H3) }, size = 20.dp, modifier = KeepsTheKeyboard, toggled = state.currentHeadingStyle == HeadingStyle.H3)
            IconButton(
                MogulIcon.Image,
                t("icons.image"),
                onClick = {
                    pending = PendingPrompt.Image
                    answer = ""
                    caption = ""
                    asked = state.selection
                },
                size = 20.dp,
                modifier = KeepsTheKeyboard,
            )
        }
        if (pending != PendingPrompt.None) {
            // the Vue client asked with window.prompt; here the question is asked inline
            val submit: () -> Unit = {
                val address = answer.trim()
                state.selection = asked
                when (pending) {
                    // a link the caret is in is changed, or taken away with an empty address
                    PendingPrompt.Link -> when {
                        state.isLink -> if (address.isEmpty()) state.removeLink() else state.updateLink(address)
                        address.isEmpty() -> Unit
                        state.selection.collapsed -> state.addLink(text = address, url = address)
                        else -> state.addLinkToSelection(address)
                    }
                    PendingPrompt.Image -> if (address.isNotEmpty()) state.insertHtmlAfterSelection(imageHtml(address, caption.trim()))
                    PendingPrompt.None -> Unit
                }
                pending = PendingPrompt.None
                editor.requestFocus()
            }
            MogulTextField(
                answer,
                { answer = it },
                label = t(if (pending == PendingPrompt.Link) "markdown.add-link-prompt" else "richtext.image-address-prompt"),
                onSubmit = submit,
                keyboardType = KeyboardType.Uri,
            )
            if (pending == PendingPrompt.Image) {
                // a tool's own field doesn't open the tools again
                MogulTextField(caption, { caption = it }, label = t("markdown.add-image-prompt"), onSubmit = submit, withWritingTools = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Gutter.half)) {
                MogulButton(t("buttons.accept"), onClick = submit)
                MogulButton(t("buttons.cancel"), onClick = { pending = PendingPrompt.None })
            }
        }
    } }
    return FieldEditor(panel = panel, field = { interaction, minLines, maxLines -> RichTextField(state, editor, interaction, minLines, maxLines) })
}

/** the editor, in place of the field's text, with the shortcuts a rich text editor has for bold and italics */
@OptIn(ExperimentalRichTextApi::class)
@Composable
private fun RichTextField(state: RichTextState, focusRequester: FocusRequester, interaction: MutableInteractionSource, minLines: Int, maxLines: Int) {
    var width by remember { mutableStateOf(0f) }
    val images = rememberEditorImages { width }
    CompositionLocalProvider(LocalImageLoader provides images) {
        BasicRichTextEditor(
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onSizeChanged { width = it.width.toFloat() }
                .onPreviewKeyEvent { event ->
                    val shortcut = if (browser.isMac) event.isMetaPressed else event.isCtrlPressed
                    val style = when (event.key) {
                        Key.B -> Bold
                        Key.I -> Italic
                        else -> null
                    }
                    if (event.type == KeyEventType.KeyDown && shortcut && style != null) {
                        state.toggleSpanStyle(style)
                        true
                    } else {
                        false
                    }
                },
            textStyle = fieldTextStyle().copy(color = palette.ink),
            cursorBrush = SolidColor(palette.ink),
            interactionSource = interaction,
            minLines = minLines,
            maxLines = maxLines,
        )
    }
}

/** an <img> for the editor to insert, which is how it takes an image */
private fun imageHtml(src: String, alt: String): String {
    fun attribute(value: String) = value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
    return "<img src=\"${attribute(src)}\" alt=\"${attribute(alt)}\">"
}

/** how tall an image in the editor gets: it's there to show where the image is, not to look at */
private val MaxImageHeight = 200.dp

/**
 * the editor's images. Coil fetches them with a client of its own: the apps' client carries the
 * gateway's token, which mustn't go to wherever an image lives. each is drawn to fit the editor's
 * [width] and [MaxImageHeight], as the editor (unlike the library's read-only text) would draw it
 * as wide as it is; one that can't be fetched (on the web, one whose host doesn't allow it) is the
 * image icon
 */
@OptIn(ExperimentalRichTextApi::class)
@Composable
private fun rememberEditorImages(width: () -> Float): ImageLoader {
    val context = LocalPlatformContext.current
    val coil = remember(context) { CoilImageLoader.Builder(context).components { add(KtorNetworkFetcherFactory()) }.build() }
    val maxHeight = with(LocalDensity.current) { MaxImageHeight.toPx() }
    val broken = painterResource(MogulIcon.Image.resource)
    val tint = palette.muted
    return remember(coil, maxHeight, broken, tint) {
        object : ImageLoader {
            @Composable
            override fun load(model: Any): ImageData {
                val request = remember(model) { ImageRequest.Builder(context).data(model).size(CoilSize.ORIGINAL).build() }
                val painter = rememberAsyncImagePainter(request, coil)
                val loaded by painter.state.collectAsState()
                val shown = if (loaded is AsyncImagePainter.State.Error) remember { TintedPainter(broken, tint) } else painter
                return remember(shown) { ImageData(FittedPainter(shown, width, maxHeight)) }
            }
        }
    }
}

/** [painter], reporting a size no wider than [maxWidth] (once there is one) and no taller than [maxHeight] */
private class FittedPainter(private val painter: Painter, private val maxWidth: () -> Float, private val maxHeight: Float) : Painter() {

    override val intrinsicSize: Size
        get() {
            val size = this.painter.intrinsicSize
            if (size.isUnspecified || size.width <= 0f || size.height <= 0f) return size
            val width = this.maxWidth().takeIf { it > 0f } ?: Float.MAX_VALUE
            val scale = minOf(1f, width / size.width, this.maxHeight / size.height)
            return Size(size.width * scale, size.height * scale)
        }

    override fun DrawScope.onDraw() = with(this@FittedPainter.painter) { draw(size) }
}

/** [painter] drawn in [tint], as the studio's icons are */
private class TintedPainter(private val painter: Painter, private val tint: Color) : Painter() {

    override val intrinsicSize: Size get() = this.painter.intrinsicSize

    override fun DrawScope.onDraw() = with(this@TintedPainter.painter) { draw(size, colorFilter = ColorFilter.tint(this@TintedPainter.tint)) }
}

/** markdown, rendered in the palette's colors */
@Composable
fun MarkdownView(markdown: String, modifier: Modifier = Modifier) {
    Markdown(
        content = markdown,
        modifier = modifier,
        colors = markdownColor(text = palette.ink),
    )
}
