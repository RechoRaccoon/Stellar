package com.mediaviewer.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A name with its handle beside it (two Texts, or only the name), using all
 * the room there is. Two weights in a Row don't: each only ever gets its own
 * half, so the one that needs more is cut short next to the room the other
 * one leaves.
 */
@Composable
internal fun NameAndHandle(modifier: Modifier = Modifier, gap: Dp = 8.dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { texts, limits ->
        val loose = limits.copy(minWidth = 0, minHeight = 0)
        val between = if (texts.size > 1) gap.roundToPx() else 0
        val room = (limits.maxWidth - between).coerceAtLeast(0)
        val handleWants = texts.getOrNull(1)?.maxIntrinsicWidth(limits.maxHeight) ?: 0
        // Too long together: the name goes first, down to half.
        val name = texts[0].measure(loose.copy(maxWidth = (room - handleWants).coerceAtLeast(if (texts.size > 1) room / 2 else room)))
        val handle = texts.getOrNull(1)?.measure(loose.copy(maxWidth = (room - name.width).coerceAtLeast(0)))
        val tall = maxOf(name.height, handle?.height ?: 0)
        layout(maxOf(limits.minWidth, name.width + if (handle != null) between + handle.width else 0), tall) {
            name.placeRelative(0, (tall - name.height) / 2)
            handle?.placeRelative(name.width + between, (tall - handle.height) / 2)
        }
    }
}
