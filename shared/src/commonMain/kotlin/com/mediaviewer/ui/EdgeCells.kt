package com.mediaviewer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.rememberHapticTap

/**
 * v3's tabs and filters: a row of cells from one edge of the screen to the
 * other, sharing the lines between them. The picked one is filled, the rest
 * are black with an outline. They share out the width; more than fit in it
 * scroll.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EdgeCells(
    labels: List<String>, selected: Int, tint: Color, height: Dp = 38.dp,
    icons: List<String?>? = null, trailing: List<ImageVector?>? = null,
    /** Supporters only (shimmering), and not possible here (gray). */
    locked: Int = -1, disabled: Int = -1,
    onHold: ((Int) -> Unit)? = null, onSelect: (Int) -> Unit
) {
    val tap = rememberHapticTap()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = constraints.maxWidth
        Layout(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            content = {
                labels.forEachIndexed { i, label ->
                    val on = i == selected
                    val fill by animateColorAsState(if (on) v3Fill(tint) else Color.Black, motion(), label = "edgeCell")
                    Row(
                        Modifier.background(fill).border(1.dp, v3Fill(tint))
                            .then(
                                if (i == disabled) Modifier.grayedOut()
                                else Modifier.combinedClickable(onLongClick = onHold?.let { hold -> { tap(); hold(i) } }) { tap(); onSelect(i) }
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                    ) {
                        icons?.getOrNull(i)?.let {
                            AsyncImage(
                                model = it, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(18.dp).clip(com.mediaviewer.ui.theme.RoundedCornerShape(6.dp))
                            )
                        }
                        Text(
                            label, color = Color.White, fontSize = 13.sp, maxLines = 1, softWrap = false,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.supporterShine(i == locked)
                        )
                        trailing?.getOrNull(i)?.let { Box { Icon(it, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp)) } }
                    }
                }
            }
        ) { cells, _ ->
            val tall = height.roundToPx()
            // (Two outlines next to each other are one line.)
            val line = 1.dp.roundToPx()
            val widths = cells.map { it.maxIntrinsicWidth(tall) }
            val left = (room - (widths.sum() - line * (cells.size - 1))).coerceAtLeast(0)
            val placed = cells.mapIndexed { i, cell ->
                // (What doesn't divide goes to the first ones, a pixel each.)
                val more = left / cells.size + if (i < left % cells.size) 1 else 0
                cell.measure(Constraints.fixed(widths[i] + more, tall))
            }
            layout(placed.sumOf { it.width } - line * (cells.size - 1).coerceAtLeast(0), tall) {
                var x = 0
                placed.forEach { it.place(x, 0); x += it.width - line }
            }
        }
    }
}
