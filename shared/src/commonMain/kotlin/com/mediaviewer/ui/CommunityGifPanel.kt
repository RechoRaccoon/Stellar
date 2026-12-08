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
    modifier: Modifier = Modifier
) {
    val tap = rememberHapticTap()
    LaunchedEffect(Unit) { c.openGifs() }
    // 0 Trending, 1 Favorites, 2 Categories.
    var tab by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf(c.gifQuery) }
    // (The emoji menu's own colors and corners.)
    val panelBg = Color(red = tint.red * 0.16f, green = tint.green * 0.16f, blue = tint.blue * 0.16f, alpha = 1f)
    val panelShape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .then(if (floating) Modifier.widthIn(max = 440.dp).fillMaxWidth() else Modifier.fillMaxWidth())
            .height(height)
            .then(
                if (floating) Modifier.clip(panelShape).background(panelBg.copy(alpha = 0.96f), panelShape)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), panelShape)
                else Modifier.background(panelBg)
            )
            // Swallow taps so they never fall through to what's behind.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        if (!floating) Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        // Search.
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp).height(36.dp)
                .clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = DimGray, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val family = androidx.compose.material3.LocalTextStyle.current.fontFamily
                BasicTextField(
                    value = query,
                    onValueChange = { query = it; c.searchGifs(it) },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp).let { if (it.fontFamily == null) it.copy(fontFamily = family) else it },
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { c.searchGifs(query, debounce = false) }),
                    modifier = Modifier.fillMaxWidth()
                )
                if (query.isEmpty()) Text("Search GIFs", color = DimGray, fontSize = 14.sp, maxLines = 1)
            }
            if (query.isNotEmpty()) Icon(
                Icons.Default.Close, contentDescription = "Clear", tint = DimGray,
                modifier = Modifier.size(18.dp).clickable { tap(); query = ""; c.searchGifs("", debounce = false) }
            )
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
    val tap = rememberHapticTap()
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
                    .clickable { tap(); onPick(gif) }
            ) {
                AnimatedGifImage(gif.previewUrl, gif.title.ifBlank { null }, Modifier.fillMaxSize(), ContentScale.Crop)
                if (c.gifFavorites != null) {
                    val starred = c.isFavorite(gif)
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable { tap(); c.toggleFavorite(gif) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (starred) Icons.Default.Star else Icons.Outlined.StarBorder, contentDescription = "Favorite",
                            tint = if (starred) Color(0xFFFFC94D) else Color.White, modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}
