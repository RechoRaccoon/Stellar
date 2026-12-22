package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.repository.ColibriGif
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.CommunitiesController

/**
 * Communities' GIF picker, Colibri's own: a search, then Trending,
 * Favorites (your Colibri favorites, starred here or in Colibri) and
 * Categories, the GIFs in two columns at their own shapes. Sits where the
 * emoji menu does: in the keyboard's place, or (landscape, [floating]) a
 * popup above the field.
 */
@Composable
internal fun CommunityGifPanel(
    c: CommunitiesController,
    height: Dp,
    tint: Color,
    floating: Boolean,
    onPick: (ColibriGif) -> Unit,
    onSignInAgain: () -> Unit,
    modifier: Modifier = Modifier,
    /** Glass on: the search bar is glass, as the message box is. */
    liquidGlass: Boolean = true
) {
    val tap = rememberHapticTap()
    LaunchedEffect(Unit) { c.openGifs() }
    // 0 Trending, 1 Favorites, 2 Categories.
    var tab by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf(c.gifQuery) }
    // Stellar's filled popup (the "New chat" look); in the keyboard's
    // place, the same color without the rim.
    val panelShape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .then(if (floating) Modifier.widthIn(max = 440.dp).fillMaxWidth() else Modifier.fillMaxWidth())
            .height(height)
            .then(
                if (floating) Modifier.popupPanel(tint, panelShape)
                else Modifier.background(PopupStyle.panel(tint))
            )
            // Swallow taps so they never fall through to what's behind.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        if (!floating) Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        // Search: the same background and shape as the message box.
        MessageBoxSurface(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp).height(44.dp),
            liquidGlass, tint, backdrop = null
        ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = shadeText(tint, 0.5f), modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val family = androidx.compose.material3.LocalTextStyle.current.fontFamily
                BasicTextField(
                    value = query,
                    onValueChange = { query = it; c.searchGifs(it) },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp).let { if (it.fontFamily == null) it.copy(fontFamily = family) else it },
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { c.searchGifs(query, debounce = false) }),
                    modifier = Modifier.fillMaxWidth()
                )
                if (query.isEmpty()) Text("Search GIFs", color = DimGray, fontSize = 15.sp, maxLines = 1)
            }
            if (query.isNotEmpty()) Icon(
                Icons.Default.Close, contentDescription = "Clear", tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp).clip(CircleShape).clickable { tap(); query = ""; c.searchGifs("", debounce = false) }
            )
        }
        }
        val searching = query.isNotBlank()
        if (!searching) ConnectedChoice(
            options = listOf(ChoiceOption("Trending"), ChoiceOption("Favorites"), ChoiceOption("Categories")),
            selected = tab, onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp), fill = true
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
            when {
                searching || tab == 0 -> {
                    val gifs = c.gifs
                    when {
                        c.gifsFailed -> PanelButton("Try Again", tint) { c.searchGifs(query, debounce = false) }
                        gifs == null -> Loading()
                        else -> GifGrid(gifs, c, onPick)
                    }
                }
                tab == 1 -> when {
                    c.gifFavoritesNeedSignIn -> PanelButton("Allow Communities", tint, onSignInAgain)
                    c.gifFavorites == null -> Loading()
                    // (Newest first, as the picker shows them.)
                    else -> GifGrid(c.gifFavorites.orEmpty().asReversed(), c, onPick)
                }
                else -> {
                    val categories = c.gifCategories
                    if (categories == null) Loading()
                    else LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Adaptive(140.dp),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalItemSpacing = 6.dp,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(categories, key = { it.name }) { cat ->
                            Box(
                                Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .clickable { tap(); query = cat.name; c.searchGifs(cat.name, debounce = false) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (cat.previewUrl != null) AsyncImage(
                                    model = cat.previewUrl, contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                                androidx.compose.material3.Text(
                                    cat.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
    }
}

@Composable
private fun PanelButton(label: String, tint: Color, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.height(36.dp).popupButtonFill(tint, shape).clickable { tap(); onClick() }.padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) { Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** GIFs in two columns (more on a wide panel), each at its own shape,
 *  with Colibri's star in the corner to keep it as a favorite. */
@Composable
private fun GifGrid(gifs: List<ColibriGif>, c: CommunitiesController, onPick: (ColibriGif) -> Unit) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalItemSpacing = 6.dp,
        modifier = Modifier.fillMaxSize()
    ) {
        items(gifs, key = { it.url }) { gif ->
            val ratio = if (gif.width > 0 && gif.height > 0) (gif.width.toFloat() / gif.height).coerceIn(0.5f, 2.5f) else 1f
            Box(
                Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .clickable { onPick(gif) }
            ) {
                // (A favorite uploaded to a message: its signed link may have run out,
                // so a fresh one is used where one is on screen.)
                ColibriGifImage(listOf(c.freshLink(gif.previewUrl), c.freshLink(gif.url), gif.fileLink), gif.title.ifBlank { null }, Modifier.fillMaxSize())
                if (c.gifFavorites != null) GifStar(c.isFavorite(gif), Modifier.align(Alignment.TopEnd)) { c.toggleFavorite(gif) }
            }
        }
    }
}

/** Colibri's star on a GIF: keeps it as a favorite (lit when it is one). */
@Composable
internal fun GifStar(starred: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val tap = rememberHapticTap()
    Box(
        modifier.padding(5.dp).size(28.dp).clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable { tap(); onToggle() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (starred) Icons.Default.Star else Icons.Outlined.StarBorder, contentDescription = "Favorite",
            tint = if (starred) Color(0xFFFFC94D) else Color.White, modifier = Modifier.size(17.dp)
        )
    }
}

/** A browser's User-Agent for GIF hosts: GIFs loaded as an image library
 *  asks for them came up blank, and GIF hosts such as Klipy (Colibri's) can
 *  turn away requests that don't look like a browser's. (A web page sends
 *  its own.) */
private const val GIF_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/** The first of [urls] that loads (a GIF's preview, then the GIF itself). */
private suspend fun loadGifBytes(urls: List<String>): ByteArray? {
    val web = com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.WEB
    val headers = if (web) emptyList() else listOf("User-Agent" to GIF_USER_AGENT, "Accept" to "image/webp,image/gif,image/*,*/*;q=0.8")
    // An uploaded GIF's signed link runs out; the same file can still be
    // read from the uploader's own PDS, tried last.
    val lasting = urls.mapNotNull { com.mediaviewer.repository.colibriBlobKey(it) }.distinct().mapNotNull { key ->
        runCatching { com.mediaviewer.worker.BlueskyBlobResolver.resolveBlobUrl(key.substringBefore('|'), key.substringAfter('|')) }.getOrNull()
    }
    for (u in urls + lasting) {
        val resp = runCatching { com.mediaviewer.network.PlainHttp.get(u, headers = headers) }.getOrNull() ?: continue
        // Only a picture counts: a GIF site can answer an old or moved link
        // with a web page (or a video), which drew as a black box.
        if (resp.code in 200..299 && pictureKind(resp.body) != null) return resp.body
    }
    return null
}

/** A picked GIF fetched and made ready to upload as a comment's GIF (see
 *  GifPick.fromBytes); null when it can't be (not a GIF file, or no video
 *  maker on this platform). */
internal suspend fun gifForUpload(
    context: com.mediaviewer.platform.PlatformContext, gif: ColibriGif
): com.mediaviewer.platform.PlatformUri? {
    val bytes = loadGifBytes(listOf(gif.fileLink, gif.url)) ?: return null
    if (pictureKind(bytes) != "gif") return null
    return com.mediaviewer.util.GifPick.fromBytes(context, bytes)
}

/** A picked GIF as a file of its own, for a blog: the biggest of it that a
 *  blog's picture can be. */
internal suspend fun gifFile(context: com.mediaviewer.platform.PlatformContext, gif: ColibriGif): com.mediaviewer.platform.PlatformUri? {
    for (url in listOf(gif.fileLink, gif.url, gif.previewUrl).distinct()) {
        val bytes = loadGifBytes(listOf(url)) ?: continue
        if (pictureKind(bytes) != "gif" || bytes.size > 1_000_000) continue
        val name = "blog-${com.mediaviewer.platform.currentTimeMillis()}.gif"
        com.mediaviewer.platform.PrivateFiles.write(context, "blog_gifs", name, bytes)?.let { return com.mediaviewer.platform.LocalPlatform.parseUri(it) }
    }
    return null
}

/** "gif", "webp" or "still" (PNG/JPEG) from a file's first bytes; null
 *  for anything that isn't a picture. */
private fun pictureKind(b: ByteArray): String? {
    fun at(i: Int, text: String) = b.size >= i + text.length && text.indices.all { b[i + it] == text[it].code.toByte() }
    return when {
        at(0, "GIF8") -> "gif"
        at(0, "RIFF") && at(8, "WEBP") -> "webp"
        (b.isNotEmpty() && b[0] == 0x89.toByte() && at(1, "PNG")) || (b.size > 2 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) -> "still"
        else -> null
    }
}

/** A Colibri GIF (in the picker or a message), playing: fetched the way a
 *  browser would, trying each of [urls]; as a plain picture if none can be. */
@Composable
internal fun ColibriGifImage(urls: List<String>, contentDescription: String?, modifier: Modifier) {
    val list = remember(urls) { urls.filter { it.isNotBlank() }.distinct() }
    val first = list.firstOrNull() ?: return
    var failed by remember(list) { mutableStateOf(false) }
    // A picture the GIF player here can't play (a WebP or a still, off
    // Android): shown as a picture instead of a black box.
    var still by remember(list) { mutableStateOf<ByteArray?>(null) }
    if (failed) {
        AsyncImage(model = first, contentDescription = contentDescription, contentScale = ContentScale.Crop, modifier = modifier)
        return
    }
    still?.let {
        AsyncImage(model = it, contentDescription = contentDescription, contentScale = ContentScale.Crop, modifier = modifier)
        return
    }
    val android = com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.ANDROID
    AnimatedGifBytes(
        key = "colibri-gif:$first",
        load = {
            val bytes = loadGifBytes(list)
            when {
                bytes == null -> { failed = true; null }
                // (Android's player takes WebP too.)
                pictureKind(bytes) == "gif" || (android && pictureKind(bytes) == "webp") -> bytes
                else -> { still = bytes; null }
            }
        },
        contentDescription = contentDescription, modifier = modifier, contentScale = ContentScale.Crop
    )
}
