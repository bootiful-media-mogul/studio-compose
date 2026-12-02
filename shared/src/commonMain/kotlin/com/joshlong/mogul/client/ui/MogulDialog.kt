package com.joshlong.mogul.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.joshlong.mogul.client.theme.Gutter
import com.joshlong.mogul.client.theme.palette

/**
 * a box over the page, the page dimmed behind it, that clicking outside or escape dismisses:
 * the raised color, rounded, with a deep shadow, its [content] stacked a gutter apart and its
 * [buttons], if any, along the bottom on the right. it's at most [maxWidth] wide, and keeps a
 * gutter clear of the window's edges on a screen narrower than that
 */
@Composable
fun MogulDialog(
    onDismissRequest: () -> Unit,
    maxWidth: Dp = 480.dp,
    buttons: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Gutter.radius)
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(Gutter.full)
                .widthIn(max = maxWidth)
                .shadow(24.dp, shape)
                .clip(shape)
                .background(palette.raised)
                .padding(Gutter.full),
            verticalArrangement = Arrangement.spacedBy(Gutter.full),
        ) {
            content()
            if (buttons != null) ButtonRow(content = buttons)
        }
    }
}
