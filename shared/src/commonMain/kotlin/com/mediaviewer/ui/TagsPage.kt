package com.mediaviewer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.PostTags
import com.mediaviewer.util.rememberHapticTap

/**
 * After Next, on a post with media: the tags it gets (PostTags), all of them
 * there to be tapped, and Bluesky's own labels. None is fine too.
 */
@Composable
internal fun TagsPage(
    tint: Color, picked: Set<String>, onPicked: (Set<String>) -> Unit,
    /** The post's own tags couldn't be read, so they can't be changed. */
    locked: Boolean,
    adult: AdultContentLabel?, graphic: Boolean, onAdult: (AdultContentLabel) -> Unit, onGraphic: () -> Unit,
    postLabel: String, posting: Boolean, showing: Boolean, onBack: () -> Unit, onPost: () -> Unit
) {
    val tap = rememberHapticTap()
    var asked by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val own = PostTags.own.map { it.tag }
    val communities = PostTags.COMMUNITIES + own
    // (A post being edited may have some this device doesn't know.)
    val known = communities + PostTags.STYLES + PostTags.own.flatMap { it.styles }
    val others = remember { picked - known.toSet() }
    val styles = PostTags.stylesFor(picked)
    val ownPicked = own.filter { it in picked }.toSet()

    fun flipCommunity(tag: String) {
        val next = if (tag in picked) picked - tag else picked + tag
        // A style goes with the communities it was offered for.
        onPicked(next - (PostTags.stylesFor(picked).toSet() - PostTags.stylesFor(next).toSet()))
    }

    DockGivesWay(showing) { reach ->
        Column(reach.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).landscapeReadable()
                    .padding(top = rememberTopCutoutClearance(), bottom = 20.dp)
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(BACK_BUBBLE_SIZE)) {
                    ProfileBackBubble(false, tint, null) { onBack() }
                    Text("Tags", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                }
                if (!locked) {
                    TagGroup("Community") {
                        communities.forEach { tag ->
                            TagCell(tag, tag in picked, tint, onHold = if (tag !in own) null else ({ asked = tag to { if (tag in picked) flipCommunity(tag); PostTags.removeCommunity(tag) } })) { flipCommunity(tag) }
                        }
                        others.forEach { tag -> TagCell(tag, tag in picked, tint) { onPicked(if (tag in picked) picked - tag else picked + tag) } }
                        AddTagCell(tint) { tag -> PostTags.addCommunity(tag); if (tag !in PostTags.COMMUNITIES || tag !in picked) onPicked(picked + tag) }
                    }
                    AnimatedVisibility(
                        communities.any { it in picked },
                        enter = expandVertically(motion()) + fadeIn(motion()), exit = shrinkVertically(motion()) + fadeOut(motion())
                    ) {
                        TagGroup("Style") {
                            styles.forEach { tag ->
                                TagCell(tag, tag in picked, tint, onHold = if (tag in PostTags.STYLES) null else ({ asked = tag to { onPicked(picked - tag); PostTags.removeStyle(tag, ownPicked) } })) {
                                    onPicked(if (tag in picked) picked - tag else picked + tag)
                                }
                            }
                            if (ownPicked.isNotEmpty()) AddTagCell(tint) { tag -> PostTags.addStyle(tag, ownPicked); onPicked(picked + tag) }
                        }
                    }
                }
                TagGroup("Labels") {
                    AdultContentLabel.entries.forEach { TagCell(tr(it.title), it == adult, tint) { onAdult(it) } }
                    TagCell(tr("Graphic Media"), graphic, tint) { onGraphic() }
                }
            }
            val density = LocalDensity.current
            val under = with(density) { maxOf(WindowInsets.ime.getBottom(this), WindowInsets.navBarSpace.getBottom(this)).toDp() }
            Box(
                Modifier.fillMaxWidth().height(Dock.HEIGHT + under).background(v3Fill(tint)).clickable(enabled = !posting) { tap(); onPost() }.padding(bottom = under),
                contentAlignment = Alignment.Center
            ) {
                if (posting) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                else Text(postLabel, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    asked?.let { (tag, remove) ->
        ConfirmPopup(
            title = tr("Remove") + " \"$tag\"?", message = "", confirmLabel = "Remove", liquidGlass = false, tint = tint, backdrop = null,
            onConfirm = { asked = null; remove() }, onDismiss = { asked = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagGroup(name: String, cells: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 22.dp)) {
        Text(name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { cells() }
    }
}

private val CELL = RoundedCornerShape(12.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagCell(tag: String, on: Boolean, tint: Color, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val fill by animateColorAsState(if (on) v3Fill(tint) else Color.Black, motion(), label = "tag")
    Box(
        Modifier.height(44.dp).clip(CELL).background(fill).border(1.dp, v3Fill(tint), CELL)
            .combinedClickable(onLongClick = onHold?.let { { tap(); it() } }) { tap(); onClick() }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        // (As it's written in the post's record, in every language.)
        androidx.compose.material3.Text(tag, color = Color.White, fontSize = 15.sp, maxLines = 1, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** A +, which becomes the tag being typed. */
@Composable
private fun AddTagCell(tint: Color, onAdd: (String) -> Unit) {
    val tap = rememberHapticTap()
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun done() { PostTags.clean(text).takeIf { it.isNotEmpty() }?.let(onAdd); text = ""; typing = false }
    LaunchedEffect(typing) { if (typing) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } } }
    Box(
        Modifier.height(44.dp).widthIn(min = 44.dp).clip(CELL).background(if (typing) Color.Black else v3Fill(tint)).border(1.dp, v3Fill(tint), CELL)
            .clickable(enabled = !typing) { tap(); typing = true },
        contentAlignment = Alignment.Center
    ) {
        if (!typing) Icon(Icons.Default.Add, contentDescription = tr("Add Tag"), tint = Color.White, modifier = Modifier.size(22.dp))
        else androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                text, onValueChange = { text = it.replace('\n', ' ').take(PostTags.MAX_LENGTH) }, singleLine = true, cursorBrush = SolidColor(Color.White),
                textStyle = androidx.compose.material3.LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 15.sp)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier.padding(start = 16.dp).widthIn(min = 60.dp, max = 200.dp).focusRequester(focus)
            )
            Box(Modifier.size(44.dp).clickable { tap(); done() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, contentDescription = tr("Add"), tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}
