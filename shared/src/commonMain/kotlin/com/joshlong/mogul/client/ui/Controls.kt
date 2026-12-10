package com.joshlong.mogul.client.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joshlong.mogul.client.writing.CharacterLimit
import com.joshlong.mogul.client.writing.writingTools
import com.joshlong.mogul.client.i18n.t
import com.joshlong.mogul.client.i18n.tc
import com.joshlong.mogul.client.theme.Gutter
import com.joshlong.mogul.client.theme.TextSize
import com.joshlong.mogul.client.theme.fonts
import com.joshlong.mogul.client.theme.palette

/**
 * a button. buttons are never blue: every one is the chrome color (navy by day), as the
 * re-transcribe button is, and a disabled one is an opaque grey.
 */
@Composable
fun MogulButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val background = when {
        !enabled -> palette.disabled
        danger -> palette.danger
        hovered || focused -> palette.chromeHover
        else -> palette.chrome
    }
    val ink = if (enabled) palette.chromeInk else palette.disabledInk
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Gutter.radius))
            .background(background)
            .hoverable(interaction)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gutter.half),
    ) {
        leading?.invoke()
        Text(text, color = ink, fontWeight = FontWeight.SemiBold, fontSize = TextSize.control, fontFamily = fonts.body)
    }
}

/** a row of buttons (or anything), spaced by the gutter, as a .form-row */
@Composable
fun ButtonRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(Gutter.half, Alignment.End),
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = Gutter.half),
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** a page's title, as the views' h1: big display type with the browser's h1 margins */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(vertical = 21.dp),
        color = palette.ink,
        fontFamily = fonts.display,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.035 * 32).sp,
    )
}

/**
 * the chrome bar a legend or a notes section's title sits in, as base.css draws a .pure-form legend:
 * the display face on the chrome color. its actions go in a row under it, as FormSection puts them.
 * the caller places it with [modifier], e.g. a bleed, and gives it its [shape]; [inset] is how far
 * its text sits in from its left end, which is what lines the text up with whatever is under it
 */
@Composable
fun Legend(
    text: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Gutter.radius),
    inset: Dp = Gutter.full,
) {
    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.chrome)
            .padding(start = inset, end = 2.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            color = palette.chromeInk,
            fontFamily = fonts.display,
            fontWeight = FontWeight.Medium,
            fontSize = TextSize.base,
            lineHeight = 24.sp,
            letterSpacing = (-0.01 * 16).sp,
        )
    }
}

/**
 * a fieldset with its legend, as base.css draws a .pure-form legend: a chrome bar that
 * reaches one gutter left of the fields, so they sit inset under it (and one gutter right too on
 * mobile, so it spans the window), rounded at both ends wherever the page keeps a margin to the
 * window's edges, which is everywhere but mobile, and the fields on the page beneath it.
 * actions are the .toolbar the views put under the legend, e.g. a new-episode plus.
 */
@Composable
fun FormSection(
    legend: String,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val layoutWidth = LocalLayoutWidth.current
    val shape = if (layoutWidth == LayoutWidth.Mobile) RoundedCornerShape(0.dp) else RoundedCornerShape(Gutter.radius)
    Column(modifier = modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Legend(
            legend,
            modifier = Modifier.bleed(start = Gutter.full, end = if (layoutWidth == LayoutWidth.Mobile) Gutter.full else 0.dp),
            shape = shape,
        )
        if (actions != null) {
            Row(
                Modifier.padding(vertical = Gutter.half),
                horizontalArrangement = Arrangement.spacedBy(Gutter.half),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(Gutter.half),
            content = content,
        )
    }
}

/** widens a full-width element by [start] and [end] and shifts it [start] left, as negative left and right margins */
fun Modifier.bleed(start: Dp, end: Dp = 0.dp): Modifier = this.layout { measurable, constraints ->
    val left = start.roundToPx()
    val width = constraints.maxWidth + left + end.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-left, 0) }
}

/** a heading inside a form, as .form-section-title: a rule above, then the title in display type */
@Composable
fun FormSectionTitle(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = Gutter.full)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.rule))
        SectionHeading(text, Modifier.padding(top = 20.dp, bottom = 5.dp))
    }
}

/** the title over a group of fields or a list, in display type, a step above a field's label */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        color = palette.ink,
        fontFamily = fonts.display,
        fontWeight = FontWeight.Bold,
        fontSize = TextSize.lg,
        letterSpacing = (-0.02 * 20).sp,
    )
}

/**
 * a field's label, as a .pure-form label: the body face, capitalized. the Vue forms mark no
 * field as required, so neither does this; the parameter stays for the callers that say so
 */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") required: Boolean = false) {
    Text(
        text.replaceFirstChar { it.uppercase() },
        modifier = modifier.padding(bottom = 4.dp),
        color = palette.ink,
        fontSize = TextSize.base,
        fontWeight = FontWeight.Bold,
    )
}

/**
 * one row of a form: the [label] (with [labelEnd], such as a character count, at its right), then
 * the [field] under it. editable fields and read-only values both lay out through this, so a
 * value shown read-only sits exactly where the field it turns into would be.
 */
@Composable
fun FieldRow(
    label: String?,
    modifier: Modifier = Modifier,
    required: Boolean = false,
    labelEnd: (@Composable () -> Unit)? = null,
    field: @Composable () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gutter.third)) {
        if (label != null || labelEnd != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                if (label != null) FieldLabel(label, Modifier.weight(1f), required) else Spacer(Modifier.weight(1f))
                labelEnd?.invoke()
            }
        }
        field()
    }
}

/**
 * the box a field's value sits in: a 1dp rounded border around the value, inset. an editable
 * field draws it; a read-only value draws it clear, so its text lands where the field's would.
 */
@Composable
fun FieldWell(
    modifier: Modifier = Modifier,
    border: Color = Color.Transparent,
    background: Color = Color.Transparent,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Gutter.radius)
    Box(
        modifier.fillMaxWidth().clip(shape).background(background).border(1.dp, border, shape).padding(horizontal = 10.dp, vertical = 8.dp),
        content = content,
    )
}

/** the face a field's text is set in */
@Composable
internal fun fieldTextStyle(): TextStyle = TextStyle(fontFamily = fonts.body, fontSize = TextSize.control, lineHeight = 24.sp, color = palette.ink)

/** a short, muted explanation under a field, as a .pure-form-message */
@Composable
fun FieldHint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, color = palette.muted, fontSize = TextSize.sm)
}

/**
 * a value shown where a [MogulTextField] would be, read-only and selectable: the same label, and
 * the text in the same face and at the same inset as in the field, so it lines up with the
 * form it turns into. with [onClick], the value is a link.
 */
@Composable
fun MogulReadOnlyField(
    value: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    onClick: (() -> Unit)? = null,
    textStyle: TextStyle? = null,
) {
    FieldRow(label, modifier) {
        FieldWell {
            val style = fieldTextStyle().merge(textStyle)
            SelectionContainer {
                if (value.isEmpty()) {
                    Text(t("components.inputWrapper.empty"), style = style.copy(color = palette.muted))
                } else if (onClick != null) {
                    Text(
                        value,
                        Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick),
                        style = style.copy(textDecoration = TextDecoration.Underline),
                    )
                } else {
                    Text(value, style = style)
                }
            }
        }
    }
}

/**
 * a tool that opens under a text field, as the Vue InputWrapper's children did (the writing
 * assistant, the markdown preview). it gets the field's value and can replace it. most draw only
 * their [content] under the field; one that [edit]s the field's own text (the rich text editor)
 * also stands in for the field's text while it's open
 */
class InputTool(
    val icon: MogulIcon,
    val label: String,
    val edit: (@Composable (value: String, selection: TextRange?, onValueChange: (String) -> Unit) -> FieldEditor)? = null,
    val content: @Composable (value: String, onValueChange: (String) -> Unit) -> Unit = { _, _ -> },
)

/**
 * an open tool that edits a field's own text: its [panel], under the field, and the [field] that
 * takes the place of the field's text, in the field's well (null to leave the text as it is)
 */
class FieldEditor(
    val panel: @Composable () -> Unit,
    val field: (@Composable (interactionSource: MutableInteractionSource, minLines: Int, maxLines: Int) -> Unit)?,
)

/**
 * for a button that works on a text field's selection: a text field that loses the keyboard loses
 * its selection, so a click on one mustn't take the keyboard from the field, or there'd be
 * nothing for it to work on
 */
internal val KeepsTheKeyboard = Modifier.focusProperties { canFocus = false }

/** whether a field with this keyboard is for words, which the writing tools can help with */
internal fun takesProse(keyboardType: KeyboardType): Boolean = keyboardType == KeyboardType.Text || keyboardType == KeyboardType.Ascii

/**
 * a text field in the studio's recessed-well style, with an optional label, a character
 * count, and tools (icons at the field's right; each opens a panel under the field). a field for
 * prose has the writing tools, after its own [tools]; a password, whose value never goes to the
 * writing assistant, and a field for a number, an address, and the like, don't. text dragged by a
 * [DragHandle] can be dropped into it.
 */
@Composable
fun MogulTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    required: Boolean = false,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 20,
    enabled: Boolean = true,
    password: Boolean = false,
    showCount: Boolean = false,
    tools: List<InputTool> = emptyList(),
    keyboardType: KeyboardType = KeyboardType.Text,
    withWritingTools: Boolean = !password && takesProse(keyboardType),
    onSubmit: (() -> Unit)? = null,
    textStyle: TextStyle? = null,
    // the lengths this field's text has to fit, if it knows any: the writing tools offer each
    // as a one-tap Rewrite > Concise
    limits: List<CharacterLimit> = emptyList(),
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val count = if (value.isEmpty()) t("components.inputWrapper.empty") else tc("components.inputWrapper.character-count", value.length)
    val tools = if (withWritingTools) tools + writingTools(limits) else tools
    // which tool the carousel shows, and whether it's open: a tool that edits the field's text
    // takes the field's place while it's open
    var current by rememberSaveable { mutableStateOf(0) }
    var open by rememberSaveable { mutableStateOf(false) }
    val tool = tools.getOrNull(current.coerceIn(0, maxOf(0, tools.lastIndex)))
    // the field's text and selection, and the selection it last had while it had the keyboard
    // (null if it never has), which is handed to a tool that takes the field's place, so what was
    // selected still is. the carousel's buttons don't take the keyboard (KeepsTheKeyboard), or the
    // field would drop its selection before a tool could have it
    var typed by remember { mutableStateOf(TextFieldValue(value)) }
    var hasKeyboard by remember { mutableStateOf(false) }
    var kept by remember { mutableStateOf<TextRange?>(null) }
    fun TextRange.within(length: Int) = TextRange(start.coerceIn(0, length), end.coerceIn(0, length))
    val shown = if (typed.text == value) typed else TextFieldValue(value, typed.selection.within(value.length))
    val editor = if (open && tool?.edit != null) tool.edit.invoke(value, kept?.within(value.length), onValueChange) else null
    // with tools, the count sits under the field, above the tool carousel, as in InputWrapper.vue
    val countAbove = showCount && tools.isEmpty()
    val drop = rememberTextDropTarget(value, onValueChange, enabled && !password, singleLine)
    FieldRow(
        label,
        modifier,
        required,
        labelEnd = if (countAbove) ({ Text(count, color = palette.muted, fontSize = TextSize.xs) }) else null,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            FieldWell(
                Modifier.weight(1f).onGloballyPositioned { drop.well = it },
                border = if (focused || drop.hovered) palette.accent else palette.fieldBorder,
                background = if (enabled) palette.fieldBg else palette.panelBg,
            ) {
                val field = editor?.field
                if (field != null) {
                    field(interaction, minLines, maxLines)
                } else BasicTextField(
                    value = shown,
                    onValueChange = {
                        typed = it
                        if (hasKeyboard) kept = it.selection
                        if (it.text != value) onValueChange(it.text)
                    },
                    enabled = enabled,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = maxLines,
                    interactionSource = interaction,
                    cursorBrush = SolidColor(palette.ink),
                    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    keyboardActions = KeyboardActions(onDone = { onSubmit?.invoke() }, onSearch = { onSubmit?.invoke() }, onGo = { onSubmit?.invoke() }),
                    textStyle = (textStyle ?: fieldTextStyle()).copy(color = palette.ink),
                    onTextLayout = { drop.layout = it },
                    modifier = Modifier.fillMaxWidth().onGloballyPositioned { drop.field = it }.onFocusChanged { hasKeyboard = it.isFocused }.onEnterSubmit(singleLine, onSubmit),
                    decorationBox = { inner ->
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, color = palette.muted, fontSize = TextSize.control)
                        }
                        inner()
                    },
                )
            }
        }
        if (tools.isNotEmpty()) {
            // the count sits over the carousel, not in it, so it stays put when a panel opens
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(count, color = palette.muted, fontSize = TextSize.xs)
                ToolCarousel(tools, current, { current = it }, open, { open = it }, editor, value, onValueChange, enabled)
            }
        }
    }
}

// a tool's icon and the close that takes its place while its panel is open are one size
private val TOOL_ICON_SIZE = 24.dp

/**
 * the tools under a text field (and its count): one tool's icon between arrows that pick another.
 * the icon opens that tool's panel, which drops down with a tinted backdrop reaching up behind the
 * arrows; the icon becomes close.
 */
@Composable
private fun ToolCarousel(
    tools: List<InputTool>,
    current: Int,
    onCurrentChange: (Int) -> Unit,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    editor: FieldEditor?,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
) {
    val tool = tools[current.coerceIn(tools.indices)]
    // while a panel is open the arrows are off, as they were in the Vue menu
    val canMove = !open && tools.size > 1
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (open) palette.raised.copy(alpha = 0.5f) else Color.Transparent)
            // the same padding open or closed, so the arrows don't move when a panel opens
            .padding(Gutter.third),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gutter.half)) {
            CarouselArrow(pointsLeft = true, t("components.inputWrapper.previous-tool"), canMove && current > 0) { onCurrentChange(current - 1) }
            if (open) {
                IconButton(MogulIcon.Close, t("icons.close"), onClick = { onOpenChange(false) }, size = TOOL_ICON_SIZE, modifier = KeepsTheKeyboard)
            } else {
                IconButton(tool.icon, tool.label, onClick = { onOpenChange(true) }, enabled = enabled, size = TOOL_ICON_SIZE, modifier = KeepsTheKeyboard)
            }
            CarouselArrow(pointsLeft = false, t("components.inputWrapper.next-tool"), canMove && current < tools.lastIndex) { onCurrentChange(current + 1) }
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(top = Gutter.half)) { if (editor != null) editor.panel() else tool.content(value, onValueChange) }
        }
    }
}

@Composable
private fun CarouselArrow(pointsLeft: Boolean, label: String, enabled: Boolean, onClick: () -> Unit) {
    // drawn, not ◀ / ▶: with no text glyph in our fonts, the browser's emoji font answers instead
    val color = palette.ink.copy(alpha = if (enabled) 1f else 0.3f)
    Canvas(
        Modifier
            .then(KeepsTheKeyboard)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .semantics { contentDescription = label }
            .padding(4.dp)
            .size(10.dp),
    ) {
        val tip = if (pointsLeft) 0f else size.width
        val base = size.width - tip
        drawPath(
            Path().apply {
                moveTo(base, 0f)
                lineTo(tip, size.height / 2)
                lineTo(base, size.height)
                close()
            },
            color,
        )
    }
}

/**
 * a checkbox and its label. the row takes the click, not the box: a box that takes its own is
 * padded out to a touch target, which would set it in from the left edge of whatever is around it
 */
@Composable
fun MogulCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(
        modifier = modifier.clickable(enabled = enabled, role = Role.Checkbox) { onCheckedChange(!checked) }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gutter.half),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = palette.accent, uncheckedColor = palette.fieldBorder, checkmarkColor = palette.accentInk),
        )
        Text(label, color = palette.ink, fontSize = TextSize.sm)
    }
}

/** a select: the field shows the chosen option, and opens a menu of the rest */
@Composable
fun <T> MogulSelect(
    options: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    optionLabel: (T) -> String,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Gutter.third)) {
        if (label != null) FieldLabel(label)
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Gutter.radius))
                    .background(palette.fieldBg)
                    .border(1.dp, palette.fieldBorder, RoundedCornerShape(Gutter.radius))
                    .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selected?.let(optionLabel) ?: placeholder,
                    modifier = Modifier.weight(1f),
                    color = if (selected == null) palette.muted else palette.ink,
                    fontSize = TextSize.control,
                )
                Icon(MogulIcon.Down, null, size = 16.dp, tint = palette.muted)
            }
            FloatingMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(optionLabel(option), color = palette.ink) },
                        onClick = {
                            open = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

/** a small rounded label, as the Vue client's status pills */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, background: androidx.compose.ui.graphics.Color = palette.chrome, ink: androidx.compose.ui.graphics.Color = palette.chromeInk) {
    Text(
        text,
        modifier = modifier.clip(RoundedCornerShape(999.dp)).background(background).padding(horizontal = 8.dp, vertical = 2.dp),
        color = ink,
        fontSize = TextSize.xs,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
}

/** a thin horizontal rule in the rule color */
@Composable
fun Rule(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(vertical = Gutter.half)) {
    Box(modifier.padding(padding).fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(palette.rule))
}

/** a gap of the given size, in either direction */
@Composable
fun Gap(size: Dp = Gutter.full) = Spacer(Modifier.size(size))

@Composable
fun HorizontalGap(size: Dp = Gutter.full) = Spacer(Modifier.width(size))
