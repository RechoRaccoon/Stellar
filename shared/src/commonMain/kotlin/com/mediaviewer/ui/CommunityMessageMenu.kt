package com.mediaviewer.ui

import androidx.compose.animation.animateContentSize
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.theme.RoundedCornerShape

/**
 * A Communities message held down: Colibri's own message menu, in
 * Stellar's style. A sheet from the bottom with a row of the reactions
 * you used last (topped up with the usual ones; the last tile opens every
 * emoji, your own custom ones first), then the actions in rounded groups, as
 * Colibri lays them out: Edit and Reply; Copy text; Delete (two taps, the
 * second saying "Really?", like every delete in Stellar).
 */
@Composable
internal fun CommunityMessageMenu(
    myReactions: Set<String>,
    store: com.mediaviewer.util.EmojiStore,
    tint: Color,
    liquidGlass: Boolean,
    backdrop: GlassBackdrop?,
    onPick: (String) -> Unit,
    onPickCustom: (com.mediaviewer.util.EmojiEntry) -> Unit,
    onReply: () -> Unit,
    onCopy: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    com.mediaviewer.ui.compat.BackHandler(onBack = onDismiss)
    var allEmoji by remember { mutableStateOf(false) }
    val byId = store.state.byId
    // A custom emoji reacts as its ":alias:" (close enough to tell it's yours here).
    fun customSelected(e: com.mediaviewer.util.EmojiEntry) = ":${com.mediaviewer.util.EmojiCloud.aliasOf(e.name)}:" in myReactions
    // Recents first (one deleted since is skipped), then the usual ones.
    val quick = remember(com.mediaviewer.util.CommunityReactionRecents.recents, byId) {
        val recent = com.mediaviewer.util.CommunityReactionRecents.recents.filter { k ->
            com.mediaviewer.util.CommunityReactionRecents.customId(k)?.let { it in byId } ?: true
        }
        (recent + QUICK_REACTIONS.filterNot { it in recent }).take(6)
    }
    val custom = store.emojiFor(null)
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        appear.animateTo(1f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.85f, stiffness = 420f))
    }
    // (No dimming: the messages behind are already blurred while it's up.)
    Box(
        Modifier.fillMaxSize().clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss
        ),
        contentAlignment = Alignment.BottomCenter
    ) {
        PopupSheetSurface(
            liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
            // The messages' own 12dp edge; no wider than a phone on a big window.
            // Above the keyboard while it's up, so none of it hides behind it.
            modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)
                .windowInsetsPadding(
                    androidx.compose.foundation.layout.WindowInsets.ime.union(androidx.compose.foundation.layout.WindowInsets.navBarSpace)
                )
                .widthIn(max = 480.dp).fillMaxWidth()
                .graphicsLayer {
                    translationY = (1f - appear.value) * size.height
                    alpha = appear.value.coerceIn(0f, 1f)
                }
        ) {
            Column(Modifier.animateContentSize(com.mediaviewer.ui.theme.motion()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (allEmoji) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(36.dp).menuFill(tint, com.mediaviewer.ui.theme.CircleShape)
                                .clickable { allEmoji = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(44.dp),
                        modifier = Modifier.fillMaxWidth().height(280.dp)
                    ) {
                        // Your own emoji first, as in Discord.
                        items(custom.size) { i ->
                            val e = custom[i]
                            Box(
                                Modifier.size(44.dp).padding(2.dp).then(
                                    if (customSelected(e)) Modifier.menuFill(tint, RoundedCornerShape(12.dp), strong = true) else Modifier
                                ).clickable { onPickCustom(e) }.padding(7.dp),
                                contentAlignment = Alignment.Center
                            ) { EmojiPicture(store, e, Modifier.fillMaxSize()) }
                        }
                        items(ALL_REACTIONS.size) { i ->
                            val emoji = ALL_REACTIONS[i]
                            val selected = emoji in myReactions
                            Box(
                                Modifier.size(44.dp).padding(2.dp).then(
                                    if (selected) Modifier.menuFill(tint, RoundedCornerShape(12.dp), strong = true) else Modifier
                                ).clickable { onPick(emoji) },
                                contentAlignment = Alignment.Center
                            ) { com.mediaviewer.ui.theme.PlainText(emoji, fontSize = 22.sp) }
                        }
                    }
                } else {
                    // Quick reactions: equal tiles across the whole width.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        quick.forEach { key ->
                            val e = com.mediaviewer.util.CommunityReactionRecents.customId(key)?.let { byId[it] }
                            if (e != null) QuickTile(tint, selected = customSelected(e), onClick = { onPickCustom(e) }) {
                                EmojiPicture(store, e, Modifier.size(26.dp))
                            } else QuickTile(tint, selected = key in myReactions, onClick = { onPick(key) }) {
                                com.mediaviewer.ui.theme.PlainText(key, fontSize = 22.sp)
                            }
                        }
                        QuickTile(tint, selected = false, onClick = { allEmoji = true }) {
                            Icon(Icons.Default.AddReaction, contentDescription = "More emoji", tint = Color.White.copy(0.85f), modifier = Modifier.size(22.dp))
                        }
                    }
                    MenuGroup(tint) {
                        if (onEdit != null) { MenuRow("Edit Message", Icons.Default.Edit, onClick = onEdit); MenuDivider() }
                        MenuRow("Reply", Icons.AutoMirrored.Filled.Reply, onClick = onReply)
                    }
                    if (onCopy != null) MenuGroup(tint) { MenuRow("Copy Text", Icons.Default.ContentCopy, onClick = onCopy) }
                    if (onDelete != null) MenuGroup(tint) {
                        val key = remember { Any() }
                        val armed = ReallyPrompt.isArmed(key)
                        MenuRow(
                            if (armed) "Really?" else "Delete Message", Icons.Default.Delete,
                            modifier = Modifier.reallyTarget(key), onClick = { ReallyPrompt.tap(key, onDelete) }
                        )
                    }
                }
            }
        }
    }
}

/** The menu's buttons and groups: the popup's own button fill. */
private fun Modifier.menuFill(tint: Color, shape: androidx.compose.ui.graphics.Shape, strong: Boolean = false) =
    this.popupButtonFill(tint, shape, strong)

@Composable
private fun androidx.compose.foundation.layout.RowScope.QuickTile(
    tint: Color, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit
) {
    Box(
        Modifier.weight(1f).height(48.dp)
            .menuFill(tint, RoundedCornerShape(14.dp), strong = selected)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun MenuGroup(tint: Color, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().menuFill(tint, RoundedCornerShape(16.dp))) { content() }
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(color = Color.White.copy(alpha = 0.1f), thickness = 0.5.dp)
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(46.dp).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
