package com.mediaviewer.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Edit
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import com.mediaviewer.ui.theme.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.repository.ColibriChannel
import com.mediaviewer.repository.ColibriMessage
import com.mediaviewer.repository.ColibriSpace
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.ui.theme.OledBlack
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.CommunitiesController

/** What the pages of a space open elsewhere. */
class SpaceActions(
    val onSignInAgain: () -> Unit,
    val onOpenProfile: (String) -> Unit,
    /** A link in a message's preview: Bluesky's open in Stellar, the rest in the browser. */
    val onOpenLink: (String) -> Unit
)

/**
 * Communities (the Launchpad button), v2's: v3 has them in the DMs page
 * (see [SpaceRow]). It's Colibri, inside Stellar. Laid out
 * the way Colibri is — your spaces down the left, a space's channels next
 * to them, the open channel's messages beside those — in Stellar's own
 * look: the starry sky in your color, glass, round corners.
 *
 * Phones show the spaces and channels first; a channel opens over them
 * (Back returns). A wide enough window shows all three side by side, like
 * the DMs page does.
 */
@Composable
fun CommunitiesOverlay(
    c: CommunitiesController,
    liquidGlass: Boolean,
    selfAvatarUrl: String?,
    selfDid: String,
    actions: SpaceActions
) {
    val onSignInAgain = actions.onSignInAgain
    val onOpenProfile = actions.onOpenProfile
    val onOpenLink = actions.onOpenLink
    val tint = rememberSelfTint(selfAvatarUrl, NeutralGlassTint)
    val wide = rememberLandscapeWidthDp() >= 760
    val channelOpen = c.channel != null
    // Turned sideways (or the channels just arrived): the first channel opens.
    LaunchedEffect(wide, c.channels, c.selectedSpace) { c.openFirstChannelIfWide() }
    com.mediaviewer.ui.compat.BackHandler { if (channelOpen && !wide) c.closeChannel() else c.close() }

    // The page's own sky, recorded so the glass on it can show it through.
    val backdropLayer = rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    val backdrop = remember(liquidGlass, backdropLayer) {
        if (liquidGlass) GlassBackdrop(backdropLayer) { backdropOrigin } else null
    }

    Box(Modifier.fillMaxSize().blockClicksBehind()) {
        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { backdropOrigin = it.positionInRoot() }
                .then(
                    if (liquidGlass) Modifier.drawWithContent {
                        if (LiteGlass.LIVE) { backdropLayer.record { this@drawWithContent.drawContent() }; drawLayer(backdropLayer) } else drawContent()
                    } else Modifier.background(OledBlack)
                )
        ) {
            if (liquidGlass) SpaceSky(tint, Modifier.matchParentSize())
        }

        Column(Modifier.fillMaxSize().padding(top = rememberTopCutoutClearance())) {
            // Back, top left, with the page's (or the open channel's) name level with it.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // (v3: the dock is how the page itself is left.)
                val back = !com.mediaviewer.util.UiToggles.v3Ui || (channelOpen && !wide)
                if (back) ProfileBackBubble(liquidGlass, tint, backdrop) { if (channelOpen && !wide) c.closeChannel() else c.close() }
                val ch = c.channel
                if (ch != null && !wide) {
                    Icon(Icons.Default.Tag, contentDescription = null, tint = DimGray, modifier = Modifier.size(18.dp))
                    Text(ch.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                } else {
                    Text("Communities", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Light,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f).heightIn(min = BACK_BUBBLE_SIZE).wrapContentHeight())
                    if (back) Spacer(Modifier.size(BACK_BUBBLE_SIZE))
                }
            }
            HorizontalDivider(color = Color.White.copy(0.08f), thickness = 0.5.dp)

            when {
                // Once per account: the same account's sign-in page, now
                // also listing Colibri's permissions (no new account).
                c.needsSignIn -> CenterNote(null, "Allow Communities", liquidGlass, tint, onSignInAgain)
                // (Still loading: nothing yet, no spinner. The loading
                // animation covers this part when it's on.)
                !c.loaded && c.loading -> Box(Modifier.fillMaxSize())
                !c.loaded && c.problem != null -> CenterNote(c.problem!!, "Try Again", liquidGlass, tint) { c.reload() }
                c.loaded && c.spaces.isEmpty() -> NoSpaces(c, liquidGlass, tint)
                else -> Row(Modifier.fillMaxSize()) {
                    val rail = wide || !channelOpen
                    if (rail) {
                        SpaceRail(c, liquidGlass, tint)
                        Box(Modifier.fillMaxHeight().width(0.5.dp).background(Color.White.copy(0.10f)))
                    }
                    if (wide) {
                        Box(Modifier.width(rememberSideListWidth()).fillMaxHeight()) { ChannelList(c, liquidGlass, tint) }
                        Box(Modifier.fillMaxHeight().width(0.5.dp).background(Color.White.copy(0.10f)))
                        SideListEdge(tint)
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (c.joinArmyShowing) JoinArmyNote(c, liquidGlass, tint)
                            else if (channelOpen) ChannelPane(c, liquidGlass, tint, backdrop, selfAvatarUrl, selfDid, showName = true, onSignInAgain = onSignInAgain, onOpenProfile = onOpenProfile, onOpenLink = onOpenLink)
                            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Groups, contentDescription = null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(44.dp))
                            }
                        }
                    } else {
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (c.joinArmyShowing) JoinArmyNote(c, liquidGlass, tint)
                            else if (channelOpen) ChannelPane(c, liquidGlass, tint, backdrop, selfAvatarUrl, selfDid, showName = false, onSignInAgain = onSignInAgain, onOpenProfile = onOpenProfile, onOpenLink = onOpenLink)
                            else ChannelList(c, liquidGlass, tint)
                        }
                    }
                }
            }
        }
        // A message's picture, video or GIF, full screen (the comments' viewer).
        c.viewer?.let { (list, start) ->
            CommentMediaViewer(list, start, tint, liquidGlass, backdrop, showDots = false) { c.viewer = null }
        }
    }
}

/** Stellar Space Station, selected before joining it: join right here. */
@Composable
private fun JoinArmyNote(c: CommunitiesController, liquidGlass: Boolean, tint: Color) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Join Stellar Space Station?", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            GlassPill("Join Space", liquidGlass, tint, busy = c.joining) {
                c.joinFromField(com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_INVITE) { problem ->
                    problem?.let { com.mediaviewer.ui.compat.showPlatformToast(it) }
                }
            }
        }
    }
}

/** A line and one button, in the middle of the page. */
@Composable
private fun CenterNote(text: String?, button: String, liquidGlass: Boolean, tint: Color, onClick: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (text != null) Text(text, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
            else Icon(Icons.Default.Groups, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(14.dp))
            GlassPill(button, liquidGlass, tint, onClick = onClick)
        }
    }
}

@Composable
private fun GlassPill(label: String, liquidGlass: Boolean, tint: Color, busy: Boolean = false, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.heightIn(min = 40.dp).glassPanel(liquidGlass, tint, shape).clip(shape)
            .clickable(enabled = !busy) { tap(); onClick() }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        else Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** In no space yet: Stellar Space Station, or any invite link. */
@Composable
private fun NoSpaces(c: CommunitiesController, liquidGlass: Boolean, tint: Color) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Groups, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(14.dp))
            GlassPill("Join Stellar Space Station", liquidGlass, tint, busy = c.joining) {
                c.joinFromField(com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_INVITE) { problem ->
                    problem?.let { com.mediaviewer.ui.compat.showPlatformToast(it) }
                }
            }
            Spacer(Modifier.height(18.dp))
            InviteField(c, liquidGlass, tint, onDone = {})
        }
    }
}

/** Paste an invite link, then Join. */
@Composable
private fun InviteField(c: CommunitiesController, liquidGlass: Boolean, tint: Color, onDone: () -> Unit) {
    var link by remember { mutableStateOf("") }
    val shape = RoundedCornerShape(20.dp)
    fun join() {
        if (link.isBlank() || c.joining) return
        c.joinFromField(link) { problem ->
            if (problem == null) { link = ""; onDone() } else com.mediaviewer.ui.compat.showPlatformToast(problem)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.weight(1f).heightIn(min = 40.dp).glassPanel(liquidGlass, tint, shape).padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = link, onValueChange = { link = it }, singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { join() }),
                modifier = Modifier.fillMaxWidth()
            )
            if (link.isEmpty()) Text("Invite link", color = DimGray, fontSize = 14.sp, maxLines = 1)
        }
        GlassPill("Join", liquidGlass, tint, busy = c.joining) { join() }
    }
}

/**
 * The + in the spaces rail: Stellar's own centred popup, with one field
 * for the invite link. Something wrong with it reopens the popup with the
 * link still in it, so it can be fixed instead of pasted again.
 */
private fun askForInvite(c: CommunitiesController, tint: Color, link: String = "") {
    LocalOverlays.confirm = ConfirmRequest(
        "Join a space", "", "Join", tint, destructive = false,
        input = link, inputPlaceholder = "Invite link"
    ) {
        val typed = LocalOverlays.confirm?.text.orEmpty()
        if (typed.isBlank()) return@ConfirmRequest
        val problem = kotlinx.coroutines.withContext(com.mediaviewer.platform.ioDispatcher) { c.joinInvite(typed) }
        if (problem != null) {
            com.mediaviewer.ui.compat.showPlatformToast(problem)
            if (problem != "Your request to join was sent") askForInvite(c, tint, typed)
        }
    }
}

/**
 * v3: the row at the top of the DMs page. Your chats first, then your
 * spaces, then + (join with an invite link). What's picked is shown under
 * it. Spaces are held and dragged into another order ([DragSort]).
 */
@Composable
internal fun SpaceRow(c: CommunitiesController, tint: Color, onPick: () -> Unit) {
    val tap = rememberHapticTap()
    val size = 48.dp
    // Colibri's own shape for a space (10px), not v3's corner: the owner's rule.
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    val row = androidx.compose.foundation.lazy.rememberLazyListState()
    val sort = rememberDragSort(row, vertical = false)
    // (The row goes from edge to edge, what's in it slides under them.)
    @Composable
    fun Cell(image: androidx.compose.ui.graphics.vector.ImageVector, label: String, picked: Boolean, onClick: () -> Unit) {
        Box(
            Modifier.size(size).clip(shape)
                .then(if (picked) Modifier.v3Surface(tint, filled = true, shape = shape) else Modifier.v3Surface(tint).border(1.dp, v3Fill(tint), shape))
                .clickable { tap(); onClick() },
            contentAlignment = Alignment.Center
        ) { Icon(image, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp)) }
    }
    Box(Modifier.fillMaxWidth().height(size + 17.dp).v3Surface(tint)) {
        androidx.compose.foundation.lazy.LazyRow(
            Modifier.fillMaxWidth().dragSort(
                sort, canMove = { key -> c.spaces.any { it.did == key && it.isMember } },
                onMove = { from, to -> c.moveSpace(c.spaces.indexOfFirst { it.did == from }, c.spaces.indexOfFirst { it.did == to }) },
                onDone = { c.saveSpaceOrder() }
            ),
            state = row, horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 0.dp, top = 8.dp, end = 12.dp, bottom = 8.dp)
        ) {
            item(key = "dms") { Cell(Icons.Default.Chat, "DMs", !c.spaceOpen) { c.showDms() } }
            if (c.needsSignIn) item(key = "signin") {
                Cell(Icons.Default.Groups, "Communities", c.spaceOpen) { onPick(); c.showSignIn() }
            } else items(c.spaces, key = { it.did }) { s ->
                val picked = c.spaceOpen && s.did == c.selectedSpace
                Box(
                    Modifier.dragSorted(sort, s.did, Modifier.animateItem(placementSpec = com.mediaviewer.ui.theme.motion()))
                        .size(size).clip(shape).v3Surface(tint, filled = true, shape = shape)
                        .clickable { if (sort.held == null) { tap(); onPick(); c.pickSpace(s.did) } },
                    contentAlignment = Alignment.Center
                ) {
                    Text(s.name.take(1).uppercase(), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (!s.picture.isNullOrBlank()) AsyncImage(
                        model = s.picture, contentDescription = s.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                    )
                    // (Black inside the color, so it shows on any picture.)
                    if (picked) Box(Modifier.fillMaxSize().border(4.dp, v3Bar(tint), shape).border(2.5.dp, v3Fill(tint), shape))
                }
            }
            if (!c.needsSignIn && c.loaded) item(key = "join") { Cell(Icons.Default.Add, "Join a space", false) { askForInvite(c, tint) } }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(v3Fill(tint)))
    }
}

/** v3: the space picked in the row, where the chats were: its banner and
 *  its channels. */
@Composable
internal fun SpacePage(c: CommunitiesController, tint: Color, onSignInAgain: () -> Unit) {
    when {
        c.needsSignIn -> CenterNote(null, "Allow Communities", true, tint, onSignInAgain)
        !c.loaded && c.problem != null -> CenterNote(c.problem!!, "Try Again", true, tint) { c.reload() }
        c.joinArmyShowing -> JoinArmyNote(c, true, tint)
        else -> ChannelList(c, true, tint)
    }
}

/** Your spaces, top to bottom, then + (join with an invite link). */
@Composable
private fun SpaceRail(c: CommunitiesController, liquidGlass: Boolean, tint: Color) {
    val tap = rememberHapticTap()
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    fun buzz() { runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK) } }
    // Holding a space lifts it; dragging moves it among the others, as in
    // Colibri (one icon and its gap per step).
    val stepPx = with(androidx.compose.ui.platform.LocalDensity.current) { (46.dp + 10.dp).toPx() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    LazyColumn(
        Modifier.width(68.dp).fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(c.spaces, key = { it.did }) { s ->
            val selected = s.did == c.selectedSpace
            val lifted = dragging == s.did
            val lift by androidx.compose.animation.core.animateFloatAsState(if (lifted) 1.08f else 1f, com.mediaviewer.ui.theme.motion(androidx.compose.animation.core.Spring.StiffnessMedium), label = "spaceLift")
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth()
                    .then(if (lifted) Modifier else Modifier.animateItem())
                    .zIndex(if (lifted) 1f else 0f)
                    .graphicsLayer { translationY = if (lifted) dragOffset else 0f; scaleX = lift; scaleY = lift }
                    .then(if (!s.isMember) Modifier else Modifier.pointerInput(s.did) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragging = s.did; dragOffset = 0f; buzz() },
                            onDragEnd = { dragging = null; dragOffset = 0f; c.saveSpaceOrder() },
                            onDragCancel = { dragging = null; dragOffset = 0f; c.saveSpaceOrder() },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val i = c.spaces.indexOfFirst { it.did == s.did }
                                if (i < 0) return@detectDragGesturesAfterLongPress
                                if (dragOffset > stepPx / 2f && i < c.spaces.lastIndex && c.spaces[i + 1].isMember) {
                                    c.moveSpace(i, i + 1); dragOffset -= stepPx; buzz()
                                } else if (dragOffset < -stepPx / 2f && i > 0 && c.spaces[i - 1].isMember) {
                                    c.moveSpace(i, i - 1); dragOffset += stepPx; buzz()
                                }
                            }
                        )
                    })
            ) {
                // The selected space's marker, at the rail's left edge.
                if (selected) Box(
                    Modifier.width(4.dp).height(30.dp).clip(RoundedCornerShape(2.dp)).background(vividAccent(tint))
                )
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SpaceIcon(s, 46.dp, tint, selected, Modifier.clickable { tap(); c.pickSpace(s.did) })
                }
            }
        }
        item(key = "join") {
            val shape = CircleShape
            Box(
                Modifier.size(46.dp).glassPanel(liquidGlass, tint, shape).clip(shape).clickable { tap(); askForInvite(c, tint) },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = "Join a space", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun SpaceIcon(s: ColibriSpace, size: androidx.compose.ui.unit.Dp, tint: Color, selected: Boolean, modifier: Modifier = Modifier) {
    // Colibri keeps every space icon at the same 10px corner (its rounded-control), selected or not.
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.size(size).clip(shape)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(shade(tint, Color.White, 0.2f), shade(tint, Color.Black, 0.4f))))
            .then(if (selected) Modifier.border(1.5.dp, Color.White.copy(0.7f), shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(s.name.take(1).uppercase(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (!s.picture.isNullOrBlank()) AsyncImage(
            model = s.picture, contentDescription = s.name, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(shape)
        )
    }
}

/** The selected space's name and channels, under their categories. */
@Composable
private fun ChannelList(c: CommunitiesController, liquidGlass: Boolean, tint: Color) {
    val tap = rememberHapticTap()
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    // (v3: only the banner reaches the screen's edges.)
    val inset = if (v3) Modifier.padding(horizontal = 12.dp) else Modifier
    val space = c.spaces.firstOrNull { it.did == c.selectedSpace }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = if (v3) 0.dp else 10.dp, end = if (v3) 0.dp else 10.dp, top = if (v3) 0.dp else 10.dp, bottom = 24.dp)
    ) {
        // The space's banner above its name, at Colibri's 2:1, in a bubble
        // like the rest of Stellar's (the selected channel's glass), within
        // the channels' own edges.
        if (!space?.banner.isNullOrBlank()) item(key = "banner") {
            val bubble = RoundedCornerShape(18.dp)
            if (v3) AsyncImage(
                model = space!!.banner, contentDescription = space.name, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().padding(bottom = if (com.mediaviewer.util.UiToggles.v4Ui) 0.dp else 8.dp).aspectRatio(2f)
            ) else Box(
                Modifier.fillMaxWidth().padding(bottom = 10.dp)
                    .glassPanel(liquidGlass, tint, bubble).clip(bubble).padding(4.dp)
            ) {
                AsyncImage(
                    model = space!!.banner, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f)
                        .clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f))
                )
            }
        }
        // v4: its name and how many are in it, under the banner (as Colibri
        // has them), then its channels: glass from edge to edge, 1dp apart.
        val v4 = com.mediaviewer.util.UiToggles.v4Ui
        if (space != null && v4) item(key = "name") {
            // (How many are in it at its right, level with the name.)
            // (The font's own room above and below its letters trimmed, so the
            // gap under the name is the one over it.)
            // (No room of its own under it: the category row after it has 10 over it already.)
            Row(Modifier.fillMaxWidth().padding(start = PROFILE_EDGE, end = PROFILE_EDGE, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(space.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    style = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(lineHeight = 22.sp,
                        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both))))
                if (space.memberCount > 0) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
                    PlainText(formatCount(space.memberCount), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                    Text("Members", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                }
            }
        }
        // (v3: a banner says whose it is.)
        if (space != null && !v4 && (!v3 || space.banner.isNullOrBlank())) item(key = "name") {
            Text(
                space.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = inset.padding(start = if (v3) 0.dp else 4.dp, top = if (v3) 12.dp else 2.dp, bottom = 6.dp)
            )
        }
        // Channels without a category first, then each category's.
        val known = c.categories.map { it.rkey }.toSet()
        val loose = c.channels.filter { it.category == null || it.category !in known }
        if (v4) {
            items(loose, key = { "ch:" + it.space }) { ch -> ChannelCell(ch, ch.space == c.channel?.space, tint) { tap(); c.selectChannel(ch) } }
            c.categories.forEach { cat ->
                val inCat = c.channels.filter { it.category == cat.rkey }
                if (inCat.isEmpty()) return@forEach
                item(key = "cat:" + cat.rkey) { CategoryCell(cat.name, tint) }
                items(inCat, key = { "ch:" + it.space }) { ch -> ChannelCell(ch, ch.space == c.channel?.space, tint) { tap(); c.selectChannel(ch) } }
            }
            return@LazyColumn
        }
        items(loose, key = { "ch:" + it.space }) { ch -> Box(inset) { ChannelRow(ch, ch.space == c.channel?.space, liquidGlass, tint) { tap(); c.selectChannel(ch) } } }
        c.categories.forEach { cat ->
            val inCat = c.channels.filter { it.category == cat.rkey }
            if (inCat.isEmpty()) return@forEach
            item(key = "cat:" + cat.rkey) { Box(inset) { LayoutSectionDivider(cat.name, tint) } }
            items(inCat, key = { "ch:" + it.space }) { ch -> Box(inset) { ChannelRow(ch, ch.space == c.channel?.space, liquidGlass, tint) { tap(); c.selectChannel(ch) } } }
        }
    }
}

/** v4: a channel, glass from edge to edge, 1dp under the one before it;
 *  the open one filled more with the color. */
@Composable
private fun ChannelCell(ch: ColibriChannel, selected: Boolean, tint: Color, onClick: () -> Unit) {
    val alpha = if (ch.voice) 0.4f else 1f
    Row(
        // (The glass a profile's tab buttons have, stronger while open.)
        Modifier.fillMaxWidth().padding(bottom = 1.dp).height(48.dp)
            .glassPanel(true, tint = if (selected) tint else tint.copy(alpha = 0.4f), shape = androidx.compose.ui.graphics.RectangleShape)
            .clickable(enabled = !ch.voice, onClick = onClick)
            .padding(horizontal = PROFILE_EDGE),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // (Voice channels are listed, but calls happen in Colibri itself.)
        Icon(if (ch.voice) Icons.AutoMirrored.Filled.VolumeUp else Icons.Default.Tag, contentDescription = null,
            tint = Color.White.copy(alpha = 0.7f * alpha), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(ch.name, color = Color.White.copy(alpha = if (selected) 1f else 0.85f * alpha), fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** v4: a category's name, a band of the color from edge to edge above its
 *  channels (as a profile's dividers are). */
@Composable
private fun CategoryCell(name: String, tint: Color) {
    Box(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 1.dp).height(30.dp).background(v3Fill(tint).copy(alpha = 0.32f)).padding(horizontal = PROFILE_EDGE),
        contentAlignment = Alignment.Center
    ) { PlainText(name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun ChannelRow(ch: ColibriChannel, selected: Boolean, liquidGlass: Boolean, tint: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp)
            .then(if (selected) Modifier.glassPanel(liquidGlass, tint, shape) else Modifier)
            .clip(shape)
            .clickable(enabled = !ch.voice, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // (Voice channels are listed, but calls happen in Colibri itself.)
        val alpha = if (ch.voice) 0.4f else 1f
        Icon(if (ch.voice) Icons.AutoMirrored.Filled.VolumeUp else Icons.Default.Tag, contentDescription = null,
            tint = DimGray.copy(alpha = alpha), modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(ch.name, color = Color.White.copy(alpha = if (selected) 1f else 0.82f * alpha), fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The open channel: its messages (newest at the bottom) and the field. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChannelPane(
    c: CommunitiesController,
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    selfAvatarUrl: String?,
    selfDid: String,
    showName: Boolean,
    onSignInAgain: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenLink: (String) -> Unit
) {
    val ch = c.channel ?: return
    val tap = rememberHapticTap()
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // The long-pressed message and where it is (its menu pops from there).
    var picker by remember { mutableStateOf<Pair<ColibriMessage, androidx.compose.ui.geometry.Rect>?>(null) }
    val listBlur by androidx.compose.animation.core.animateDpAsState(if (picker != null) 8.dp else 0.dp, com.mediaviewer.ui.theme.motion(androidx.compose.animation.core.Spring.StiffnessMedium), label = "communitiesBlur")
    fun startReply(m: ColibriMessage) { tap(); c.editing = null; c.replyTo = m }
    fun startEdit(m: ColibriMessage) { tap(); c.replyTo = null; c.editing = m }
    val context = com.mediaviewer.ui.compat.LocalContext.current
    val composer = remember { ComposerState(com.mediaviewer.util.EmojiStore.get(context)) }
    // Landscape: the emoji menu is a popup above the field (like Discord's),
    // not a panel across the whole bottom.
    val emojiFloating = rememberLandscapeWidthDp() >= 760
    // (Your favorite GIFs, for the stars on GIFs in messages.)
    LaunchedEffect(Unit) { c.loadGifFavorites() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().then(if (listBlur > 0.dp) Modifier.blur(listBlur) else Modifier)) {
        if (showName) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Tag, contentDescription = null, tint = DimGray, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(ch.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider(color = Color.White.copy(0.08f), thickness = 0.5.dp)
        }
        val list = rememberLazyListState()
        val messages = c.messages
        // Near the top (oldest shown): the page before.
        val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 } }
        LaunchedEffect(nearEnd, messages.size) { if (messages.isNotEmpty() && nearEnd >= messages.size - 5) c.loadOlder() }
        // (Clipped: a message swiped aside slides under the channel list's
        // edge, not over it.)
        // v4: the messages go on under the message box, which is glass in the
        // dock's place, bending them (recorded for it).
        val v4 = com.mediaviewer.util.UiToggles.v4Ui && liquidGlass
        val listLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
        val listAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
        val listBackdrop = remember(listLayer) { GlassBackdrop(listLayer) { listAt[0]?.takeIf { it.isAttached }?.positionInRoot() ?: androidx.compose.ui.geometry.Offset.Zero } }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            Box(if (v4) Modifier.fillMaxSize().onPlaced { listAt[0] = it }.recordBackdrop(listLayer, followsGradient = false) else Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(), state = list, reverseLayout = true,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp, bottom = 8.dp + if (v4) with(density) { composer.heightPx.toDp() } else 0.dp)
            ) {
                itemsIndexed(messages, key = { _, m -> m.author.did + "/" + m.rkey }) { i, m ->
                    // A new author (or a pause of over five minutes) starts a
                    // new group: name and picture on its first message only.
                    val older = messages.getOrNull(i + 1)
                    val head = older == null || older.author.did != m.author.did || m.replyTo != null || gapMinutes(older.createdAt, m.createdAt) > 5
                    MessageRow(
                        m, head, c, selfAvatarUrl, selfDid,
                        onReply = { startReply(m) },
                        onEdit = { startEdit(m) },
                        onLongPress = { bounds -> picker = m to bounds },
                        onOpenProfile = onOpenProfile,
                        onOpenLink = onOpenLink
                    )
                }
            }
            }
            if (v4) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Composer(c, composer, emojiFloating, liquidGlass, tint, listBackdrop, selfAvatarUrl, selfDid, onSignInAgain)
            }
        }
        if (!v4) Composer(c, composer, emojiFloating, liquidGlass, tint, backdrop, selfAvatarUrl, selfDid, onSignInAgain)
    }
    val composerHeight = with(density) { composer.heightPx.toDp() }
    if ((composer.emojiOpen || composer.gifOpen) && emojiFloating) {
        // A tap on the messages closes it, as in Discord.
        Box(
            Modifier.fillMaxSize().padding(bottom = composerHeight)
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                    composer.emojiOpen = false; composer.emojiEditing = false; composer.gifOpen = false
                }
        )
    }
    // The GIF popup sits at the right, above the field's GIF button.
    if (composer.gifOpen && emojiFloating) CommunityGifPanel(
        c, height = 420.dp, tint = tint, floating = true,
        onPick = { composer.gifOpen = false; c.sendGif(it) }, onSignInAgain = onSignInAgain,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = composerHeight + 4.dp),
        liquidGlass = liquidGlass
    )
    if (composer.emojiOpen && emojiFloating) {
        EmojiPanel(
            store = composer.store, height = 380.dp, compact = false,
            liquidGlass = liquidGlass, tint = tint,
            onPickEmoji = { composer.insertEmoji(it) }, onEditingChange = { composer.emojiEditing = it },
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = composerHeight + 4.dp),
            showAccounts = true, selfDid = selfDid, selfAvatarUrl = selfAvatarUrl, floating = true
        )
    }
    // Long press: Colibri's message menu (quick reactions, Edit and Reply,
    // Copy, Delete), from the bottom over the blurred messages.
    picker?.let { (m, _) ->
        val mine = m.author.did == selfDid
        // (Before the menu draws, so its first frame already has your recents.)
        remember(selfDid) { com.mediaviewer.util.CommunityReactionRecents.ensureLoaded(context, selfDid) }
        CommunityMessageMenu(
            myReactions = m.reactions.filter { it.mine }.map { it.emoji }.toSet(),
            store = composer.store,
            tint = tint,
            liquidGlass = liquidGlass, backdrop = backdrop,
            onPick = { emoji ->
                view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CONFIRM)
                picker = null
                com.mediaviewer.util.CommunityReactionRecents.record(emoji)
                c.toggleReaction(m, emoji)
            },
            onPickCustom = { e ->
                view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CONFIRM)
                picker = null
                com.mediaviewer.util.CommunityReactionRecents.record(com.mediaviewer.util.CommunityReactionRecents.customKey(e))
                c.toggleCustomReaction(m, composer.store, e)
            },
            onReply = { picker = null; startReply(m) },
            onCopy = if (m.text.isNotBlank()) ({
                tap(); picker = null
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(com.mediaviewer.util.EmojiCloud.readableText(m.text, m.facets)))
            }) else null,
            onEdit = if (mine && !m.pending) ({ picker = null; startEdit(m) }) else null,
            onDelete = if (mine && !m.pending) ({ tap(); picker = null; c.delete(m) }) else null,
            onDismiss = { picker = null }
        )
    }
    }
}

private fun gapMinutes(a: String, b: String): Long = runCatching {
    kotlin.math.abs(com.mediaviewer.platform.parseIsoInstantMillis(b) - com.mediaviewer.platform.parseIsoInstantMillis(a)) / 60_000
}.getOrDefault(0)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    m: ColibriMessage, grouped: Boolean, c: CommunitiesController,
    selfAvatarUrl: String?, selfDid: String,
    onReply: () -> Unit, onEdit: () -> Unit,
    onLongPress: (androidx.compose.ui.geometry.Rect) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenLink: (String) -> Unit
) {
    // v4: each message as a post of the Timeline layout is: its author's
    // shade and stars behind it, their picture, name, handle and when, and a
    // line in their color under it. (Never grouped under the one before.)
    val v4 = com.mediaviewer.util.UiToggles.v4Ui
    val head = grouped || v4
    val mine = m.author.did == selfDid
    val avatar = m.author.avatar ?: if (mine) selfAvatarUrl else null
    val nameTint = rememberAuthorProfileTint(m.author.did, avatar)
    val name = m.author.displayName.ifBlank { m.author.handle }.ifBlank { if (mine) "You" else "" }
    // (Emoji already read show at once; the rest once their library is in.)
    val facets by produceState(remember(m, c.emojiVersion) { c.displayFacetsNow(m) }, m, c.emojiVersion) { value = c.displayFacets(m) }
    // Swipe right to left: past the first mark, letting go replies (as in
    // Colibri); on your own messages, pulling on past a second mark edits
    // instead (as in Discord). The row follows the finger, the icon for
    // what letting go will do grows in on the right, and each mark ticks.
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dragX = remember { androidx.compose.animation.core.Animatable(0f) }
    val replyPx = with(density) { 64.dp.toPx() }
    val editPx = with(density) { 150.dp.toPx() }
    val canEdit = mine && !m.pending
    val maxPx = with(density) { (if (canEdit) 190.dp else 96.dp).toPx() }
    // 0 = nothing yet, 1 = reply, 2 = edit.
    var armed by remember { mutableStateOf(0) }
    val latestReply by androidx.compose.runtime.rememberUpdatedState(onReply)
    val latestEdit by androidx.compose.runtime.rememberUpdatedState(onEdit)
    val bounds = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
    Box(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { bounds[0] = it.boundsInRoot() }
            .pointerInput(m.rkey, canEdit) {
                var raw = 0f
                fun settle() = scope.launch {
                    dragX.animateTo(0f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.6f, stiffness = 500f))
                }
                detectHorizontalDragGestures(
                    onDragStart = { raw = 0f },
                    onDragEnd = {
                        when (armed) { 1 -> latestReply(); 2 -> latestEdit() }
                        armed = 0
                        settle()
                    },
                    onDragCancel = { armed = 0; settle() }
                ) { change, amount ->
                    raw = (raw - amount).coerceAtLeast(0f)
                    if (raw > 0f) change.consume()
                    // Follows 1:1 up to the last mark, then stiffens.
                    val last = if (canEdit) editPx else replyPx
                    val shown = if (raw <= last) raw else last + (raw - last) * 0.35f
                    scope.launch { dragX.snapTo(-shown.coerceAtMost(maxPx)) }
                    val now = when {
                        canEdit && raw >= editPx -> 2
                        raw >= replyPx -> 1
                        else -> 0
                    }
                    if (now != armed) {
                        if (now > armed) view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CONTEXT_CLICK)
                        armed = now
                    }
                }
            }
    ) {
        if (v4) {
            SpaceSky(nameTint, fixed = true, modifier = Modifier.matchParentSize())
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(v3Fill(nameTint)))
        }
        val progress = (-dragX.value / replyPx).coerceIn(0f, 1f)
        if (progress > 0f) Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(30.dp)
                .graphicsLayer { alpha = progress; scaleX = 0.5f + 0.5f * progress; scaleY = 0.5f + 0.5f * progress }
                .clip(CircleShape).background(wash(nameTint, if (armed > 0) 0.65f else 0.3f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(if (armed == 2) Icons.Default.Edit else Icons.AutoMirrored.Filled.Reply, contentDescription = null,
                tint = Color.White, modifier = Modifier.size(17.dp))
        }
    Row(
        Modifier.fillMaxWidth()
            .offset { androidx.compose.ui.unit.IntOffset(dragX.value.toInt(), 0) }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {},
                // (combinedClickable gives the long-press haptic itself.)
                onLongClick = { bounds[0]?.let(onLongPress) }
            )
            .then(if (v4) Modifier.padding(start = PROFILE_EDGE + 6.dp, end = PROFILE_EDGE + 9.dp, top = 8.dp, bottom = 10.dp)
                else Modifier.padding(start = 12.dp, end = 12.dp, top = if (head) 10.dp else 1.dp, bottom = 1.dp))
    ) {
        val pic = if (v4) 42.dp else 38.dp
        Box(Modifier.width(pic)) {
            if (head) {
                // Their Stellar style (video icon, square icon), read once
                // when their message first comes on screen (see glance).
                // (v3 knows everyone's already.)
                val v3 = com.mediaviewer.util.UiToggles.v3Ui
                LaunchedEffect(m.author.did) { if (!v3) com.mediaviewer.util.ProfileStyles.glance(m.author.did) }
                val style = if (v3) null else com.mediaviewer.util.ProfileStyles.of(m.author.did)
                val shape = profileIconShape(m.author.did)
                Box(
                    Modifier.size(pic).clip(shape).background(shade(nameTint, Color.Black, 0.3f))
                        .clickable { onOpenProfile(m.author.did) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(name.take(1).uppercase(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    if (!avatar.isNullOrBlank()) IconPicture(m.author.did, avatar, Modifier.fillMaxSize().clip(shape))
                    // (Over the picture, which shows until the video starts.
                    // Only rows on screen are composed, so only they play.)
                    style?.iconVideo?.cid?.let { cid ->
                        ProfileBannerVideo(
                            m.author.did, cid, Modifier.fillMaxSize().clip(shape),
                            cornerPercent = cornerPercentOf(shape, pic)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            m.replyTo?.let { r ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                    Box(Modifier.width(2.dp).height(14.dp).clip(RoundedCornerShape(1.dp)).background(wash(nameTint, 0.7f)))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        r.author.displayName.ifBlank { r.author.handle } + "  " + com.mediaviewer.util.EmojiCloud.readableText(r.text, null),
                        color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (v4) Row(verticalAlignment = Alignment.CenterVertically) {
                NameAndHandle(Modifier.weight(1f, fill = false).clickable { onOpenProfile(m.author.did) }, gap = 4.dp) {
                    com.mediaviewer.ui.theme.PlainText(name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (m.author.handle.isNotBlank()) com.mediaviewer.ui.theme.PlainText("@${m.author.handle}", color = DimGray, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                com.mediaviewer.ui.theme.PlainText(" · " + com.mediaviewer.util.formatRelativeTime(m.createdAt), color = DimGray, fontSize = 15.sp, maxLines = 1)
            }
            else if (head) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = shadeText(nameTint, 0.45f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                        .clickable { onOpenProfile(m.author.did) })
                Spacer(Modifier.width(8.dp))
                Text(com.mediaviewer.util.formatRelativeTime(m.createdAt), color = DimGray, fontSize = 11.sp, maxLines = 1)
            }
            val gif = remember(m) { gifOf(m) }
            // Link previews, as Colibri shows them: the ones the author
            // didn't hide. A message that's only a link to a picture or
            // video shows that instead of the link (as a GIF link does).
            val embeds = remember(m) { if (gif != null) emptyList() else m.embeds.filter { it.uri !in m.suppressedEmbeds } }
            val loneMedia = remember(m, embeds) {
                embeds.singleOrNull { it.uri == m.text.trim() }?.let { inlineMediaOf(it) }
            }
            if (gif != null) {
                val link = m.text.trim()
                val favorite = remember(link, gif) { gifFavoriteOf(link, gif) }
                MessageGif(
                    gif, link,
                    starred = if (c.gifFavorites != null && !m.pending) c.isFavorite(favorite) else null,
                    onStar = { c.toggleFavorite(favorite) },
                    onOpen = {
                        c.viewer = listOf(com.mediaviewer.model.CommentMedia(
                            com.mediaviewer.model.CommentMedia.Kind.GIF, thumbUrl = gif.first, fullUrl = gif.first,
                            aspect = if (gif.second > 0 && gif.third > 0) gif.second.toFloat() / gif.third else 0f
                        )) to 0
                    },
                    onLongPress = { bounds[0]?.let(onLongPress) }
                )
            }
            else if (m.text.isNotBlank() && loneMedia == null) DmMessageText(
                m.text, facets, color = Color.White.copy(alpha = if (m.pending) 0.6f else 0.95f),
                fontSize = if (v4) 15.sp else 14.sp, lineHeight = 20.sp,
                modifier = if (v4) Modifier.padding(top = 2.dp) else Modifier
            )
            // Pictures and videos together, as Colibri lays them out.
            m.attachments.filter { it.mimeType.startsWith("image/") || it.isVideo }.takeIf { it.isNotEmpty() }?.let { pics ->
                MessagePictures(
                    pics,
                    // An uploaded GIF gets Colibri's star too, alone or among others.
                    starredOf = { a -> if (c.gifFavorites != null && !m.pending && a.local == null) c.isFavorite(gifFavoriteOf(a)) else null },
                    onStar = { a -> c.toggleFavorite(gifFavoriteOf(a)) },
                    onOpen = { i ->
                        c.viewer = pics.map { a ->
                            val full = a.local?.toString() ?: a.url
                            val aspect = if (a.width > 0 && a.height > 0) a.width.toFloat() / a.height else 0f
                            // A video plays full screen with the post video controls.
                            if (a.isVideo) com.mediaviewer.model.CommentMedia(
                                com.mediaviewer.model.CommentMedia.Kind.VIDEO,
                                thumbUrl = "", fullUrl = full, videoUrl = full, aspect = aspect, alt = a.name
                            )
                            else com.mediaviewer.model.CommentMedia(
                                com.mediaviewer.model.CommentMedia.Kind.IMAGE,
                                thumbUrl = a.local?.toString() ?: a.previewUrl ?: a.url, fullUrl = full,
                                aspect = aspect, alt = a.name
                            )
                        } to i
                    },
                    onLongPress = { bounds[0]?.let(onLongPress) }
                )
            }
            embeds.forEach { e ->
                val inline = inlineMediaOf(e)
                if (inline != null) InlineEmbedMedia(inline, onOpen = { c.viewer = listOf(inline.asViewerMedia()) to 0 },
                    onLongPress = { bounds[0]?.let(onLongPress) })
                else LinkEmbedCard(
                    e, tint = nameTint, onOpenLink = onOpenLink,
                    onOpenMedia = { list, i -> c.viewer = list to i },
                    onLongPress = { bounds[0]?.let(onLongPress) }
                )
            }
            if (m.reactions.isNotEmpty()) Row(
                Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                m.reactions.take(8).forEach { r ->
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier.clip(shape).background(if (r.mine) wash(nameTint, 0.35f) else Color.White.copy(alpha = 0.08f))
                            .clickable(enabled = !m.pending) { c.toggleReaction(m, r.emoji, r.emojiUri) }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // A custom emoji (":name:") shows its picture once its
                        // library is in; until then (or if it's gone), its name.
                        val custom = remember(r, c.emojiVersion) { c.reactionEmoji(r) }
                        if (custom != null) {
                            val (owner, e) = custom
                            Box(Modifier.size(17.dp)) {
                                androidx.compose.runtime.key(e.cid) { RemoteEmojiPicture(owner, e.cid, e.animated, e.name, Modifier.fillMaxSize()) }
                            }
                        } else com.mediaviewer.ui.theme.PlainText(r.emoji.removeSurrounding(":"), color = Color.White, fontSize = 13.sp, maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        Text("${r.count}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                }
            }
        }
    }
    }
}

/** How a message's pictures sit together, as in Colibri: one on its own
 *  at its own shape; two to ten in rows (three: one tall beside two) inside
 *  a 3:2 frame; past ten, the last shows how many more there are. */
private val PICTURE_ROWS = mapOf(
    1 to listOf(1), 2 to listOf(2), 3 to listOf(1, 2), 4 to listOf(2, 2), 5 to listOf(2, 3),
    6 to listOf(3, 3), 7 to listOf(3, 4), 8 to listOf(4, 4), 9 to listOf(3, 3, 3), 10 to listOf(4, 3, 3)
)
private const val PICTURES_MAX = 10

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessagePictures(
    pictures: List<com.mediaviewer.repository.ColibriAttachment>,
    /** A GIF's star: whether it's a favorite (null: no star on it). */
    starredOf: (com.mediaviewer.repository.ColibriAttachment) -> Boolean?,
    onStar: (com.mediaviewer.repository.ColibriAttachment) -> Unit,
    onOpen: (Int) -> Unit, onLongPress: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val shown = pictures.take(PICTURES_MAX)
    val more = pictures.size - shown.size
    @Composable
    fun Tile(a: com.mediaviewer.repository.ColibriAttachment, modifier: Modifier, extra: Int = 0) {
        // A tap opens it full screen (the rest of the message's pictures a
        // swipe away); holding still opens the message's menu.
        val index = pictures.indexOf(a)
        val hover = remember { MutableInteractionSource() }
        Box(
            modifier.background(Color.White.copy(alpha = 0.06f))
                .hoverable(hover)
                .combinedClickable(onClick = { onOpen(index) }, onLongClick = onLongPress)
        ) {
            if (a.isVideo) VideoTile(a)
            else AsyncImage(
                model = a.local ?: a.previewUrl ?: a.url, contentDescription = a.name,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            )
            if (extra > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                com.mediaviewer.ui.theme.PlainText("+$extra", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            if (extra == 0 && a.mimeType.equals("image/gif", ignoreCase = true)) {
                starredOf(a)?.let { starred -> HoverGifStar(starred, hover, Modifier.align(Alignment.TopEnd)) { onStar(a) } }
            }
        }
    }
    if (shown.size == 1) {
        val a = shown[0]
        val natural = if (a.width > 0 && a.height > 0) a.width.toFloat() / a.height else 4f / 3f
        val aspect = natural.coerceIn(0.5f, 2.5f)
        // (No wider than 416, no taller than 320, as Colibri shows it.)
        Tile(a, Modifier.padding(top = 6.dp).widthIn(max = minOf(416f, 320f * aspect).dp).fillMaxWidth()
            .aspectRatio(aspect).clip(shape))
        return
    }
    val rows = PICTURE_ROWS[shown.size] ?: listOf(shown.size)
    var taken = 0
    val groups = rows.map { n -> shown.subList(taken, taken + n).also { taken += n } }
    val gap = 2.dp
    @Composable
    fun Group(group: List<com.mediaviewer.repository.ColibriAttachment>, modifier: Modifier, across: Boolean) {
        val tiles: @Composable (Modifier) -> Unit = { m ->
            group.forEach { a ->
                val last = a === shown.last() && more > 0
                Tile(a, m, extra = if (last) more + 1 else 0)
            }
        }
        if (across) Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap)) { tiles(Modifier.weight(1f).fillMaxHeight()) }
        else Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) { tiles(Modifier.weight(1f).fillMaxWidth()) }
    }
    Box(Modifier.padding(top = 6.dp).widthIn(max = 416.dp).fillMaxWidth().aspectRatio(1.5f).clip(shape)) {
        if (shown.size == 3) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            groups.forEach { Group(it, Modifier.weight(1f).fillMaxHeight(), across = false) }
        } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
            groups.forEach { Group(it, Modifier.weight(1f).fillMaxWidth(), across = true) }
        }
    }
}

/**
 * A video in a message's media, as Colibri shows one: its first frame with
 * a play button; a tap opens it full screen to play. One still being sent
 * shows just the play button.
 */
@Composable
private fun VideoTile(a: com.mediaviewer.repository.ColibriAttachment) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (a.local == null && a.url.isNotBlank()) {
            // (A paused player draws the first frame: Colibri's server keeps
            // no picture for a video, its previewUrl is for pictures only.)
            val context = com.mediaviewer.ui.compat.LocalContext.current
            val player = remember(a.url) { FeedVideos.acquire(context, a.url) }
            DisposableEffect(player) {
                player.setVolumeMuted(true)
                player.pause()
                onDispose { FeedVideos.recycle(a.url, player) }
            }
            FeedVideoView(player, Modifier.fillMaxSize(), fill = true)
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

/** (Short for the full-screen viewer's kinds of media.) */
private typealias MediaKind = com.mediaviewer.model.CommentMedia.Kind

/** A link preview's picture, video or GIF shown on its own, in place of a
 *  card (Colibri's inline media). */
private data class InlineMedia(
    val kind: com.mediaviewer.model.CommentMedia.Kind, val url: String, val width: Int, val height: Int, val alt: String
) {
    val aspect get() = if (width > 0 && height > 0) width.toFloat() / height else 0f
    fun asViewerMedia() = com.mediaviewer.model.CommentMedia(
        kind, thumbUrl = if (kind == com.mediaviewer.model.CommentMedia.Kind.VIDEO) "" else url, fullUrl = url,
        videoUrl = url.takeIf { kind == com.mediaviewer.model.CommentMedia.Kind.VIDEO }, aspect = aspect, alt = alt
    )
}

/** Colibri's rule for which previews are really just media: a GIF site's
 *  picture, or a link straight to a picture or video file. Null: a card. */
private fun inlineMediaOf(e: com.mediaviewer.repository.ColibriEmbed): InlineMedia? {
    val rest = e.uri.substringAfter("://", "")
    if (rest.isEmpty()) return null
    val host = rest.substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
    val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#').lowercase()
    val gifHost = GIF_HOSTS.any { host == it || host.endsWith(".$it") }
    val alt = e.title.orEmpty()
    val image = e.imageUrl
    // Colibri's "direct" rule: a preview that is just one picture file.
    val direct = e.media.singleOrNull()?.takeIf { it.mimeType?.lowercase()?.startsWith("image/") == true }?.let { d ->
        InlineMedia(if (d.mimeType?.lowercase() == "image/gif") MediaKind.GIF else MediaKind.IMAGE, d.url, d.width, d.height, alt)
    }
    return when {
        image != null && gifHost -> InlineMedia(MediaKind.GIF, image, e.width, e.height, alt)
        image != null && (path.endsWith(".gif") || path.endsWith(".webp")) -> InlineMedia(MediaKind.GIF, image, e.imageWidth, e.imageHeight, alt)
        direct != null -> direct
        image != null && listOf(".png", ".jpg", ".jpeg", ".avif").any { path.endsWith(it) } ->
            InlineMedia(MediaKind.IMAGE, image, e.imageWidth, e.imageHeight, alt)
        e.videoUrl != null && listOf(".mp4", ".m4v", ".webm").any { path.endsWith(it) } ->
            InlineMedia(MediaKind.VIDEO, e.videoUrl, e.width, e.height, alt)
        else -> null
    }
}

/** [InlineMedia] in a message, sized as a single picture is. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InlineEmbedMedia(media: InlineMedia, onOpen: () -> Unit, onLongPress: () -> Unit) {
    val aspect = (media.aspect.takeIf { it > 0f } ?: (4f / 3f)).coerceIn(0.5f, 2.5f)
    Box(
        Modifier.padding(top = 6.dp).widthIn(max = minOf(416f, 320f * aspect).dp).fillMaxWidth()
            .aspectRatio(aspect).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f))
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress),
        contentAlignment = Alignment.Center
    ) {
        when (media.kind) {
            com.mediaviewer.model.CommentMedia.Kind.GIF -> ColibriGifImage(listOf(media.url), null, Modifier.fillMaxSize())
            com.mediaviewer.model.CommentMedia.Kind.IMAGE -> AsyncImage(
                model = media.url, contentDescription = media.alt.ifBlank { null }, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // (No picture for a bare video file: it plays once opened.)
            com.mediaviewer.model.CommentMedia.Kind.VIDEO -> Icon(
                Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(40.dp)
            )
        }
    }
}

/** Colibri's link preview colors: the site's own (#rrggbb) for the edge. */
private fun embedAccent(hex: String?): Color? {
    val h = hex?.removePrefix("#")?.takeIf { it.length == 6 } ?: return null
    val v = h.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or v)
}

/** A domain for a link with no site name ("www." dropped). */
private fun domainOf(url: String): String =
    url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")

/**
 * A link's preview card, laid out as Colibri's: a colored edge on the left,
 * the site (with its icon), the author, the title (the link) and a two-line
 * description, then its picture (small at the side for a "summary", large
 * underneath otherwise) or its pictures and videos. A social post (Bluesky,
 * Mastodon…) shows its author and text instead of a title. A tap opens the
 * link; a picture opens full screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LinkEmbedCard(
    e: com.mediaviewer.repository.ColibriEmbed,
    tint: Color,
    onOpenLink: (String) -> Unit,
    onOpenMedia: (List<com.mediaviewer.model.CommentMedia>, Int) -> Unit,
    onLongPress: () -> Unit
) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(6.dp)
    val accent = embedAccent(e.themeColor) ?: vividAccent(tint)
    val label = e.providerName ?: e.siteName ?: domainOf(e.uri)
    val post = e.postBody?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
    // Pictures and videos of the preview: its own media, or a player's video.
    val media = e.media.map { x ->
        val kind = when (x.kind) { "video" -> MediaKind.VIDEO; "gifv" -> MediaKind.GIF; else -> MediaKind.IMAGE }
        com.mediaviewer.model.CommentMedia(
            kind, thumbUrl = x.previewUrl ?: x.url,
            fullUrl = if (kind == MediaKind.IMAGE) x.url else (x.previewUrl ?: x.url),
            videoUrl = x.url.takeIf { kind != MediaKind.IMAGE },
            aspect = if (x.width > 0 && x.height > 0) x.width.toFloat() / x.height else 0f, alt = x.alt.orEmpty()
        )
    }
    val image = e.imageUrl?.takeIf { media.isEmpty() }
    // Small at the side when the site says so, or the picture isn't wide.
    val thumbnail = image != null && when (e.layout) {
        "summary" -> true
        "largeImage", "player" -> false
        else -> e.imageWidth > 0 && e.imageHeight > 0 && e.imageWidth.toFloat() / e.imageHeight < 1.4f
    }
    val imageAspect = if (e.imageWidth > 0 && e.imageHeight > 0) e.imageWidth.toFloat() / e.imageHeight else 1.91f
    val imageMedia = image?.let {
        com.mediaviewer.model.CommentMedia(
            if (e.videoUrl != null) MediaKind.VIDEO else MediaKind.IMAGE, thumbUrl = it, fullUrl = it,
            videoUrl = e.videoUrl, aspect = imageAspect, alt = e.title.orEmpty()
        )
    }
    Row(
        Modifier.padding(top = 6.dp).widthIn(max = 416.dp).fillMaxWidth()
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
            .clip(shape).background(Color.White.copy(alpha = 0.06f))
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), shape)
            .combinedClickable(onClick = { tap(); onOpenLink(e.uri) }, onLongClick = onLongPress)
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!e.providerIcon.isNullOrBlank()) {
                            AsyncImage(model = e.providerIcon, contentDescription = null, contentScale = ContentScale.Fit,
                                modifier = Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(label, color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (e.authorName != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        if (!e.authorAvatar.isNullOrBlank()) {
                            AsyncImage(model = e.authorAvatar, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(20.dp).clip(AvatarShape))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(e.authorName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (post != null && !e.authorHandle.isNullOrBlank()) Text(
                            "  @" + e.authorHandle.removePrefix("@"), color = DimGray, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (post != null) Text(
                        post.joinToString("\n\n"), color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 20.sp,
                        maxLines = 12, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
                    ) else if (e.title != null) Text(
                        e.title, color = shadeText(accent, 0.55f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    if (post == null && e.description != null) Text(
                        e.description, color = DimGray, fontSize = 14.sp, lineHeight = 19.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                if (thumbnail && imageMedia != null) AsyncImage(
                    model = image, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.06f))
                        .combinedClickable(onClick = { onOpenMedia(listOf(imageMedia), 0) }, onLongClick = onLongPress)
                )
            }
            if (!thumbnail && imageMedia != null) Box(
                Modifier.widthIn(max = (320f * imageAspect).dp).fillMaxWidth().aspectRatio(imageAspect.coerceIn(0.5f, 3f))
                    .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.06f))
                    .combinedClickable(onClick = { onOpenMedia(listOf(imageMedia), 0) }, onLongClick = onLongPress),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(model = image, contentDescription = e.title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                if (imageMedia.kind == MediaKind.VIDEO) PlayBadge()
            }
            // Its pictures and videos: up to four, in a grid.
            if (media.isNotEmpty()) {
                val shown = media.take(4)
                val rows = if (shown.size == 1) listOf(shown) else shown.chunked(2)
                Column(
                    Modifier.fillMaxWidth().then(if (shown.size == 1) Modifier.aspectRatio((shown[0].aspect.takeIf { it > 0f } ?: 1.5f).coerceIn(0.6f, 2.5f)) else Modifier.aspectRatio(if (shown.size == 2) 2f else 1.5f))
                        .clip(RoundedCornerShape(2.dp)),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    var index = 0
                    rows.forEach { row ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            row.forEach { item ->
                                val i = index++
                                Box(
                                    Modifier.weight(1f).fillMaxHeight().background(Color.White.copy(alpha = 0.06f))
                                        .combinedClickable(onClick = { onOpenMedia(media, i) }, onLongClick = onLongPress),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (item.kind == MediaKind.GIF && item.videoUrl == null) ColibriGifImage(listOf(item.thumbUrl), null, Modifier.fillMaxSize())
                                    else AsyncImage(model = item.thumbUrl, contentDescription = item.alt.ifBlank { null },
                                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    if (item.kind == MediaKind.VIDEO) PlayBadge()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A round play mark over a video's picture. */
@Composable
private fun PlayBadge() {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

/** Where GIFs come from, as Colibri counts them. */
private val GIF_HOSTS = listOf("tenor.com", "giphy.com", "klipy.com")

/** A message that is only a GIF's link (how Colibri sends one): the GIF to
 *  show instead of the link (its picture, width, height), or null. */
private fun gifOf(m: ColibriMessage): Triple<String, Int, Int>? {
    val t = m.text.trim()
    if (!t.startsWith("http") || t.any { it.isWhitespace() }) return null
    val rest = t.substringAfter("://")
    val host = rest.substringBefore('/').substringBefore('?').lowercase()
    val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#').lowercase()
    val gifHost = GIF_HOSTS.any { host == it || host.endsWith(".$it") }
    val animated = path.endsWith(".gif") || path.endsWith(".webp")
    val e = m.embeds.firstOrNull { it.uri == t } ?: m.embeds.singleOrNull()
    if (e != null) {
        if ((gifHost || animated) && e.imageUrl != null) return Triple(e.imageUrl, e.width, e.height)
        if (e.gifvPoster != null) return Triple(e.gifvPoster, e.width, e.height)
        // Colibri's "direct" rule: a link whose preview is one GIF file (a
        // GIF uploaded to a message, sent again from Favorites) is that GIF.
        e.media.singleOrNull()?.takeIf { it.mimeType?.lowercase() == "image/gif" }?.let { return Triple(it.url, it.width, it.height) }
    }
    // An uploaded GIF's own link, before its preview has come back.
    if (com.mediaviewer.repository.colibriBlobKey(t) != null && e == null) return Triple(t, 0, 0)
    return if (animated) Triple(t, 0, 0) else null
}

/** A GIF message: the GIF on its own, sized as a single picture is. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageGif(
    gif: Triple<String, Int, Int>, link: String,
    starred: Boolean?, onStar: () -> Unit, onOpen: () -> Unit, onLongPress: () -> Unit
) {
    val (url, w, h) = gif
    val aspect = (if (w > 0 && h > 0) w.toFloat() / h else 4f / 3f).coerceIn(0.5f, 2.5f)
    val hover = remember { MutableInteractionSource() }
    Box(
        Modifier.padding(top = 2.dp).widthIn(max = minOf(416f, 320f * aspect).dp).fillMaxWidth()
            .aspectRatio(aspect).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f))
            .hoverable(hover)
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
    ) {
        ColibriGifImage(listOf(url, link), null, Modifier.fillMaxSize())
        // Colibri's star, to keep it as a favorite (once your favorites are in).
        if (starred != null) HoverGifStar(starred, hover, Modifier.align(Alignment.TopEnd), onStar)
    }
}

/**
 * A GIF's star in a message, as Colibri shows it: with a mouse, only while
 * the pointer is over the GIF (always once it's a favorite); on a phone
 * there's no hovering, so it's always there.
 */
@Composable
private fun HoverGifStar(starred: Boolean, hover: MutableInteractionSource, modifier: Modifier, onStar: () -> Unit) {
    val touch = com.mediaviewer.platform.currentPlatform.let {
        it == com.mediaviewer.platform.PlatformKind.ANDROID || it == com.mediaviewer.platform.PlatformKind.IOS
    }
    val hovered by hover.collectIsHoveredAsState()
    val shown by androidx.compose.animation.core.animateFloatAsState(
        if (touch || starred || hovered) 1f else 0f, label = "gifStar"
    )
    if (shown > 0f) GifStar(starred, modifier.graphicsLayer { alpha = shown }, onStar)
}

/** An uploaded GIF, as a favorite would hold it (Colibri's own way: its
 *  address is its id, its name without ".gif" its title). */
private fun gifFavoriteOf(a: com.mediaviewer.repository.ColibriAttachment): com.mediaviewer.repository.ColibriGif {
    val title = a.name.removeSuffix(".gif").removeSuffix(".GIF")
    return com.mediaviewer.repository.ColibriGif(
        id = a.url, url = a.url, previewUrl = a.url, width = a.width, height = a.height, title = title,
        raw = buildMap {
            put("id", a.url); put("url", a.url); put("previewUrl", a.url)
            put("width", a.width.coerceAtLeast(1)); put("height", a.height.coerceAtLeast(1))
            if (title.isNotBlank()) put("title", title)
        }
    )
}

/** The GIF in a message, as a favorite would hold it (Colibri's own way:
 *  the link is its id). */
private fun gifFavoriteOf(link: String, gif: Triple<String, Int, Int>): com.mediaviewer.repository.ColibriGif {
    val (shown, w, h) = gif
    // A link straight to the GIF's file is its own preview: the server's
    // copy of a preview can stop loading later, which left favorites black.
    val path = link.substringBefore('?').substringBefore('#').lowercase()
    val preview = if (path.endsWith(".gif") || path.endsWith(".webp")) link else shown
    return com.mediaviewer.repository.ColibriGif(
        id = link, url = link, previewUrl = preview, width = w, height = h, title = "",
        raw = buildMap {
            put("id", link); put("url", link); put("previewUrl", preview)
            put("width", w.coerceAtLeast(1)); put("height", h.coerceAtLeast(1))
        }
    )
}

/** What's being written in a channel: kept by the channel pane, so the
 *  landscape emoji popup (drawn over the messages) can type into it. */
private class ComposerState(val store: com.mediaviewer.util.EmojiStore) {
    var field by mutableStateOf(TextFieldValue(""))
    var emojiOpen by mutableStateOf(false)
    var emojiEditing by mutableStateOf(false)
    var gifOpen by mutableStateOf(false)
    /** Pictures and videos picked to go with the next message. */
    var pictures by mutableStateOf(listOf<com.mediaviewer.platform.PlatformUri>())
    /** The field's whole height (the popup sits just above it). */
    var heightPx by mutableStateOf(0)

    fun insertEmoji(entry: com.mediaviewer.util.EmojiEntry) {
        val t = field
        val start = t.selection.min.coerceIn(0, t.text.length)
        val end = t.selection.max.coerceIn(start, t.text.length)
        val token = store.charFor(entry).toString()
        field = TextFieldValue(t.text.substring(0, start) + token + t.text.substring(end), androidx.compose.ui.text.TextRange(start + token.length))
    }
}

/** The message field: pictures, custom emoji (the star), the text, Send —
 *  the comment box's buttons, in Colibri's order. */
@Composable
private fun Composer(
    c: CommunitiesController, state: ComposerState, emojiFloating: Boolean,
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    selfAvatarUrl: String?, selfDid: String, onSignInAgain: () -> Unit
) {
    val tap = rememberHapticTap()
    val context = com.mediaviewer.ui.compat.LocalContext.current
    val emojiStore = state.store
    LaunchedEffect(Unit) { emojiStore.load() }
    var field by state::field
    var emojiOpen by state::emojiOpen
    var emojiEditing by state::emojiEditing
    val focus = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imePx = WindowInsets.ime.getBottom(density)
    // The keyboard's full height, once seen (it animates through smaller
    // ones): the emoji menu takes its place at that height, as in DMs.
    var keyboardPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(imePx) { if (imePx > keyboardPx) keyboardPx = imePx }
    val wide = rememberLandscapeWidthDp() >= 760
    val enterSends = com.mediaviewer.platform.currentPlatform.let {
        it != com.mediaviewer.platform.PlatformKind.ANDROID && it != com.mediaviewer.platform.PlatformKind.IOS
    }
    val picker = com.mediaviewer.ui.compat.rememberLauncherForActivityResult(
        com.mediaviewer.ui.compat.ActivityResultContracts.PickMultipleVisualMedia(PICTURES_MAX)
    ) { uris ->
        if (uris.isNotEmpty()) state.pictures = (state.pictures + uris.filterNot { it in state.pictures }).take(PICTURES_MAX)
    }
    var gifOpen by state::gifOpen
    com.mediaviewer.ui.compat.BackHandler(enabled = emojiOpen) { emojiOpen = false; emojiEditing = false }
    com.mediaviewer.ui.compat.BackHandler(enabled = gifOpen) { gifOpen = false }
    com.mediaviewer.ui.compat.BackHandler(enabled = !emojiOpen && !gifOpen && c.editing != null) { c.editing = null }
    LaunchedEffect(emojiOpen) {
        if (emojiOpen) com.mediaviewer.util.EmojiCloud.requestSync(emojiStore, selfDid)
        else com.mediaviewer.util.EmojiCloud.requestSync(emojiStore, selfDid, force = true)
    }
    val canSend = (field.text.isNotBlank() || (c.editing == null && state.pictures.isNotEmpty())) && !c.sending
    fun send() {
        val text = field.text
        if (!canSend) return
        if (c.editing != null) c.saveEdit(text, emojiStore) { field = TextFieldValue("") }
        else c.send(text, emojiStore, onSent = { field = TextFieldValue(""); state.pictures = emptyList() }, pictures = state.pictures, context = context)
    }
    // Editing one of your messages: its words go in the field, ready to
    // change; leaving the edit empties the field again.
    val editing = c.editing
    var wasEditing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) {
        if (editing != null) {
            field = TextFieldValue(editing.text, androidx.compose.ui.text.TextRange(editing.text.length))
            wasEditing = true
            runCatching { focus.requestFocus() }
            keyboard?.show()
        } else if (wasEditing) {
            wasEditing = false
            field = TextFieldValue("")
        }
    }

    // The keyboard pushes the field (and the messages above it) up: the
    // larger of the keyboard and the nav bar, as the DMs do. (With the
    // emoji menu open below the field, the menu sits in the keyboard's
    // place instead.)
    val menusInPlace = com.mediaviewer.util.UiToggles.v3Ui && !emojiFloating
    val menuPlace = rememberMenuPlace(emojiOpen && menusInPlace, emojiEditing, gifOpen && menusInPlace)
    // (v4: glass from its top down to the screen's edge, as the dock is.)
    val glassBox = com.mediaviewer.util.UiToggles.v4Ui && liquidGlass && backdrop != null
    Column(
        Modifier.fillMaxWidth()
            .then(if (glassBox) Modifier.liquidGlassBehind(backdrop!!, glassTint(tint), edges = GlassEdges.TOP) else Modifier)
            .onSizeChanged { state.heightPx = it.height }
            .windowInsetsPadding(
                // (The emoji menu keeps itself clear of the nav bar, inside
                // its own height, so it isn't counted twice.)
                if (menusInPlace || emojiOpen && !emojiFloating) WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
                else if (gifOpen && !emojiFloating) WindowInsets.navBarSpace
                else WindowInsets.ime.union(WindowInsets.navBarSpace)
            )
    ) {
        if (editing != null) Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Editing message", color = DimGray, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(Icons.Default.Close, contentDescription = "Cancel", tint = DimGray,
                modifier = Modifier.size(18.dp).clickable { tap(); c.editing = null })
        }
        c.replyTo?.let { r ->
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Replying to ${r.author.displayName.ifBlank { r.author.handle }}",
                    color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = DimGray,
                    modifier = Modifier.size(18.dp).clickable { tap(); c.replyTo = null })
            }
        }
        // The pictures going with the message, each with an X (the
        // comment box's own), lined up with the media button.
        if (state.pictures.isNotEmpty() && editing == null) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.pictures.forEach { uri ->
                val video = remember(uri) { com.mediaviewer.platform.MediaBridge.mimeTypeOf(context, uri)?.lowercase()?.startsWith("video/") == true }
                AttachedThumb(uri, motion = video, tint = tint) { state.pictures = state.pictures - uri }
            }
        }
        // The shared message box: pictures on the left (not while editing:
        // an edit keeps the message's own), emoji, GIFs and Send on the right.
        CompositionLocalProvider(LocalBareInput provides glassBox) { MessageInputBox(
            liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
            canSend = canSend, sending = c.sending, onSend = { send() },
            modifier = if (com.mediaviewer.util.UiToggles.v3Ui) Modifier else Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            onMedia = {
                picker.launch(com.mediaviewer.ui.compat.PickVisualMediaRequest(com.mediaviewer.ui.compat.ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            mediaEnabled = editing == null && !c.sending,
            onEmoji = {
                if (emojiOpen) {
                    emojiOpen = false; emojiEditing = false
                    runCatching { focus.requestFocus() }
                    keyboard?.show()
                } else {
                    emojiOpen = true
                    gifOpen = false
                    // (The popup leaves the field typing, as Discord's
                    // does, where there's no on-screen keyboard to hide.)
                    if (!emojiFloating || !enterSends) {
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                }
            },
            onGif = {
                if (gifOpen) gifOpen = false
                else {
                    gifOpen = true
                    emojiOpen = false; emojiEditing = false
                    if (!emojiFloating || !enterSends) {
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                }
            },
            gifEnabled = editing == null && !c.sending
        ) {
            Box(
                Modifier.fillMaxWidth().heightIn(max = 132.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = if (com.mediaviewer.util.UiToggles.v3Ui) 14.dp else 13.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
                val emojiState = emojiStore.state
                val transformation = remember(emojiStore, emojiState) { emojiVisualTransformation(emojiStore) }
                Box(Modifier.fillMaxWidth()) {
                    val family = androidx.compose.material3.LocalTextStyle.current.fontFamily
                    val style = TextStyle(color = Color.White, fontSize = 14.sp, lineHeight = 20.sp).let { if (it.fontFamily == null) it.copy(fontFamily = family) else it }
                    BasicTextField(
                        value = field, onValueChange = { field = it },
                        textStyle = style,
                        cursorBrush = SolidColor(Color.White),
                        visualTransformation = transformation,
                        onTextLayout = { layout = it },
                        keyboardOptions = KeyboardOptions(imeAction = if (enterSends) ImeAction.Send else ImeAction.Default),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                            .onFocusChanged { if (it.isFocused && menusInPlace) gifOpen = false }
                            .onPreviewKeyEvent { e ->
                                if (enterSends && e.type == KeyEventType.KeyDown &&
                                    (e.key == Key.Enter || e.key == Key.NumPadEnter) && !e.isShiftPressed
                                ) { send(); true } else false
                            }
                    )
                    EmojiFieldOverlay(field.text, layout, emojiStore)
                }
                if (field.text.isEmpty()) Text("Message #${c.channel?.name.orEmpty()}", color = DimGray, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        } }
        @Composable
        fun Menus() {
        // Portrait: the GIF picker where the keyboard was (above the
        // keyboard while its search is being typed in).
        if (gifOpen && !emojiFloating) {
            val height = if (menusInPlace) menuPlace.height else if (imePx > 0) 280.dp else 340.dp
            CommunityGifPanel(
                c, height = height, tint = tint, floating = false,
                onPick = { gifOpen = false; c.sendGif(it) }, onSignInAgain = onSignInAgain,
                modifier = if (menusInPlace) Modifier else Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navBarSpace)),
                liquidGlass = liquidGlass
            )
        }
        // Portrait: the emoji menu where the keyboard was. (Landscape's
        // popup is drawn by the channel pane, over the messages.)
        if (emojiOpen && !emojiFloating) {
            // Where the keyboard was, at its height (the DM menu's), riding
            // on the keyboard while a tab is being renamed.
            val height = if (menusInPlace) menuPlace.height else if (wide) 340.dp else with(density) { if (keyboardPx > 0) keyboardPx.toDp() else 300.dp }.coerceIn(240.dp, 480.dp)
            EmojiPanel(
                store = emojiStore, height = height, compact = emojiEditing,
                liquidGlass = liquidGlass, tint = tint,
                onPickEmoji = { state.insertEmoji(it) }, onEditingChange = { emojiEditing = it },
                modifier = Modifier.fillMaxWidth()
                    .padding(bottom = if (emojiEditing && !menusInPlace) with(density) { imePx.toDp() } else 0.dp),
                showAccounts = true, selfDid = selfDid, selfAvatarUrl = selfAvatarUrl
            )
        }
        }
        if (menusInPlace) MenuRoom(menuPlace) { Menus() } else Menus()
    }
    if (emojiOpen) PublicDataNotice(PublicDataKind.EMOJI, liquidGlass = liquidGlass, tint = tint, backdrop = backdrop)
}
