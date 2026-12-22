package com.mediaviewer.ui

import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.ui.compat.LocalContext
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.VideoUpload
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.withContext

/* The pieces of v3's Create page (NewPost.kt). */

/** What there is to make, as stacks like a profile's: each a small picture
 *  of the thing itself. */
@Composable
internal fun CreateStacks(tint: Color, onPick: (CreateKind) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = rememberTopCutoutClearance()), contentAlignment = Alignment.Center) {
        // (No taller than there's room for, on its side.)
        val wide = minOf(maxWidth, (maxHeight - 40.dp) * 2)
        Row(Modifier.widthIn(max = wide).fillMaxWidth().padding(horizontal = PROFILE_EDGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(CreateKind.POST to "Post", CreateKind.BLOG to "Blog").forEach { (kind, name) ->
                val cards = List(STACKED) { depth ->
                    StackCard("create:$name:$depth") {
                        if (depth == 0) Canvas(Modifier.fillMaxSize().background(v3Fill(tint))) { if (kind == CreateKind.POST) drawPost(v3Fill(tint)) else drawBlog(v3Fill(tint)) }
                    }
                }
                StackButton(ProfileStack("create:$name", name, StackShape.SQUARE, cards, loading = false, failed = false) { onPick(kind) }, tint, Modifier.weight(1f))
            }
        }
    }
}

private fun DrawScope.bar(x: Float, y: Float, wide: Float, tall: Float) =
    drawRoundRect(Color.White, Offset(size.width * x, size.height * y), Size(size.width * wide, size.height * tall), CornerRadius(size.width * tall / 3))

/** A picture's own picture: a sun over two hills, cut out of [box]. */
private fun DrawScope.landscape(box: Rect, ink: Color) {
    drawRoundRect(Color.White, box.topLeft, box.size, CornerRadius(size.width * 0.045f))
    drawCircle(ink, box.height * 0.13f, Offset(box.left + box.width * 0.26f, box.top + box.height * 0.3f))
    drawPath(Path().apply {
        moveTo(box.left + box.width * 0.08f, box.bottom - box.height * 0.12f)
        lineTo(box.left + box.width * 0.36f, box.top + box.height * 0.52f)
        lineTo(box.left + box.width * 0.5f, box.top + box.height * 0.68f)
        lineTo(box.left + box.width * 0.68f, box.top + box.height * 0.34f)
        lineTo(box.left + box.width * 0.92f, box.bottom - box.height * 0.12f)
        close()
    }, ink)
}

/** Someone's picture, their words, and a picture. */
private fun DrawScope.drawPost(ink: Color) {
    drawCircle(Color.White, size.width * 0.075f, Offset(size.width * 0.195f, size.height * 0.2f))
    bar(0.31f, 0.145f, 0.36f, 0.045f)
    bar(0.31f, 0.215f, 0.22f, 0.035f)
    bar(0.12f, 0.34f, 0.76f, 0.045f)
    landscape(Rect(size.width * 0.12f, size.height * 0.45f, size.width * 0.88f, size.height * 0.88f), ink)
}

/** A page: a title, a picture with the text around it. */
private fun DrawScope.drawBlog(ink: Color) {
    bar(0.12f, 0.13f, 0.76f, 0.1f)
    bar(0.12f, 0.27f, 0.4f, 0.04f)
    landscape(Rect(size.width * 0.12f, size.height * 0.39f, size.width * 0.5f, size.height * 0.66f), ink)
    listOf(0.4f, 0.48f, 0.56f).forEach { bar(0.56f, it, 0.32f, 0.04f) }
    bar(0.56f, 0.64f, 0.2f, 0.04f)
    bar(0.12f, 0.73f, 0.76f, 0.04f)
    bar(0.12f, 0.81f, 0.76f, 0.04f)
    bar(0.12f, 0.89f, 0.46f, 0.04f)
}

/** Takes what it's on out again. */
@Composable
internal fun RemoveCell(tint: Color, modifier: Modifier, onClick: () -> Unit) = GlassCell(modifier, onClick, tint) {
    Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(18.dp))
}

/** A button over a picture. */
@Composable
private fun GlassCell(modifier: Modifier, onClick: () -> Unit, tint: Color, on: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val tap = rememberHapticTap()
    Box(
        modifier.height(34.dp).widthIn(min = 34.dp).then(if (on) Modifier.background(Color.White) else Modifier.v3Glass(tint)).clickable { tap(); onClick() }.padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center, content = content
    )
}

@Composable
private fun AltCell(modifier: Modifier, tint: Color, on: Boolean, onClick: () -> Unit) = GlassCell(modifier, onClick, tint, on) {
    Text("ALT", color = if (on) v3LitIcon(tint) else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
}

/** A post's pictures, as a post shows them: touching, edge to edge. Held,
 *  one is dragged to another place. */
@Composable
internal fun PostPictures(
    images: List<PlatformUri>, tint: Color, alts: Map<PlatformUri, String>, editable: Boolean,
    onAlt: (PlatformUri) -> Unit, onRemove: (PlatformUri) -> Unit, onOrder: (List<PlatformUri>) -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var shape by remember(images.first()) { mutableStateOf(1f) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val across = when { images.size == 1 -> 1; images.size <= 4 -> 2; else -> 3 }
        val gap = with(density) { 1.dp.toPx() }
        val side = (constraints.maxWidth - gap * (across - 1)) / across
        // (One picture has its own shape, up to a tall one.)
        val tall = if (images.size == 1) (constraints.maxWidth / shape.coerceAtLeast(0.6f)) else side
        // The last row is filled by however many it has.
        fun wide(i: Int): Float {
            val inRow = if (i / across == (images.size - 1) / across) (images.size - 1) % across + 1 else across
            return (constraints.maxWidth - gap * (inRow - 1)) / inRow
        }
        fun spot(i: Int) = Offset((i % across) * (wide(i) + gap), (i / across) * (tall + gap))
        val now by rememberUpdatedState(images)
        val places by rememberUpdatedState({ now.mapIndexed { i, uri -> (uri as Any) to Rect(spot(i), Size(wide(i), tall)) } })
        val lines = (images.size + across - 1) / across
        val whole = tall * lines + gap * (lines - 1)
        val area by rememberUpdatedState(Size(constraints.maxWidth.toFloat(), whole))
        val sort = remember(scope) { DragSort(vertical = true, places = { places() }, viewport = { area }, scrollBy = { 0f }, stayPut = {}, scope = scope) }
        Box(
            Modifier.fillMaxWidth().height(with(density) { whole.toDp() }).dragSort(
                sort, canMove = { editable && images.size > 1 },
                onMove = { from, to ->
                    val a = now.indexOf(from); val b = now.indexOf(to)
                    if (a >= 0 && b >= 0) onOrder(now.toMutableList().apply { add(b, removeAt(a)) })
                }, onDone = {}
            )
        ) {
            images.forEachIndexed { i, uri ->
                key(uri) {
                    val at = spot(i)
                    val slide by animateIntOffsetAsState(IntOffset(at.x.toInt(), at.y.toInt()), motion(), label = "picture")
                    val still = sort.held == uri || sort.landing == uri
                    Box(
                        Modifier.offset { if (still) IntOffset(at.x.toInt(), at.y.toInt()) else slide }
                            .size(with(density) { wide(i).toDp() }, with(density) { tall.toDp() }).dragSorted(sort, uri, Modifier)
                    ) {
                        AsyncImage(
                            model = uri, contentDescription = alts[uri]?.ifBlank { null }, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                            onSuccess = { val d = it.result.image; if (d.width > 0 && d.height > 0 && i == 0) shape = d.width.toFloat() / d.height }
                        )
                        AltCell(Modifier.align(Alignment.TopStart), tint, on = !alts[uri].isNullOrBlank()) { onAlt(uri) }
                        if (editable) RemoveCell(tint, Modifier.align(Alignment.TopEnd)) { onRemove(uri) }
                    }
                }
            }
        }
    }
}

/** A post's video, playing, with the picture it shows before that. */
@Composable
internal fun PostVideo(
    video: PlatformUri, thumbnail: PlatformUri?, tint: Color, hasAlt: Boolean,
    onAlt: () -> Unit, onThumbnail: () -> Unit, onRemove: () -> Unit
) {
    val context = LocalContext.current
    var shape by remember(video) { mutableStateOf(16f / 9f) }
    LaunchedEffect(video) { shape = withContext(ioDispatcher) { probeVideoAspect(context, video) } }
    Box(Modifier.fillMaxWidth().aspectRatio(shape.coerceAtLeast(0.6f)).background(Color.Black)) {
        InlineVideoPlayer(video, Modifier.fillMaxSize())
        RemoveCell(tint, Modifier.align(Alignment.TopEnd), onRemove)
        // (At the top: a tall video's end is further down than the screen.)
        Row(Modifier.align(Alignment.TopStart).padding(end = 35.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            AltCell(Modifier, tint, hasAlt, onAlt)
            GlassCell(Modifier, onThumbnail, tint) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // (The one picked, where its icon was.)
                    if (thumbnail != null) AsyncImage(model = thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(24.dp))
                    else Icon(Icons.Default.Image, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("Thumbnail", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            val label = if (VideoUpload.thumbnailFailed && thumbnail != null) "Couldn't add the thumbnail" else VideoUpload.label
            if (label.isNotEmpty()) Box(Modifier.height(34.dp).v3Glass(tint).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/** The top of a page that makes something: Back, what the page is, and Post
 *  (or whatever comes next). It stays while the page scrolls. */
@Composable
internal fun CreateHeader(
    tint: Color, onBack: () -> Unit, go: String, ready: Boolean, busy: Boolean, onGo: () -> Unit,
    title: String = "", extra: @Composable () -> Unit = {}
) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().padding(top = rememberTopCutoutClearance(), start = 12.dp, end = 12.dp, bottom = 8.dp).height(BACK_BUBBLE_SIZE)) {
        ProfileBackBubble(true, tint, null, onClick = onBack)
        if (title.isNotEmpty()) Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            extra()
            Box(
                Modifier.height(BACK_BUBBLE_SIZE).widthIn(min = 72.dp).clip(shape)
                    .then(if (ready || busy) Modifier.background(v3Fill(tint)) else Modifier.background(Color.Black).border(1.dp, v3Fill(tint), shape))
                    .clickable(enabled = ready && !busy) { tap(); onGo() }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
                else Text(go, color = Color.White.copy(alpha = if (ready) 1f else 0.5f), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** What can be put in a post, in the dock's place: as black and as tall as
 *  the dock, under the same line, and right on the keyboard. */
@Composable
internal fun CreateBar(tint: Color, keys: @Composable RowScope.() -> Unit) {
    val line = v3Fill(tint)
    Row(
        Modifier.fillMaxWidth().height(Dock.HEIGHT).background(Color.Black)
            .drawBehind { drawRect(line, size = Size(size.width, 1.dp.toPx())) }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, content = keys
    )
}

/** One of them. [on]: it's in use. */
@Composable
internal fun CreateKey(
    tint: Color, icon: ImageVector?, name: String, enabled: Boolean = true, on: Boolean = false, size: Int = 22, onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    Box(
        Modifier.width(42.dp).fillMaxHeight().clickable(interactionSource = null, indication = null, enabled = enabled) { tap(); onClick() },
        contentAlignment = Alignment.Center
    ) {
        val ink = if (on) v3LitIcon(tint) else Color.White.copy(alpha = if (enabled) 1f else 0.4f)
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).then(if (on) Modifier.background(Color.White) else Modifier), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, contentDescription = name, tint = ink, modifier = Modifier.requiredSize(size.dp))
            else Text(name, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

/** How much of a post's room is used: a ring, and what's left. */
@Composable
internal fun LettersLeft(tint: Color, used: Int, limit: Int) {
    val part = (used.toFloat() / limit).coerceIn(0f, 1f)
    Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.material3.Text("${limit - used}", color = Color.White, fontSize = 12.sp, maxLines = 1, softWrap = false)
        Canvas(Modifier.size(20.dp)) {
            val thick = 2.5.dp.toPx()
            val at = Offset(thick / 2, thick / 2)
            val box = Size(size.width - thick, size.height - thick)
            drawArc(Color.White.copy(alpha = 0.25f), 0f, 360f, false, at, box, style = Stroke(thick))
            drawArc(v3Fill(tint), -90f, 360f * part, false, at, box, style = Stroke(thick))
        }
    }
}
