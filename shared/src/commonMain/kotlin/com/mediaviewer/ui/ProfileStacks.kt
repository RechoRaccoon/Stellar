package com.mediaviewer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.StarHalf
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.viewmodel.MainViewModel
import com.mediaviewer.viewmodel.MainViewModel.ProfileTab

/**
 * What v3's profile has in place of tabs: a stack of the newest of each
 * kind of thing the account has. Opening one shows that kind's own page.
 * One with nothing in it is left out, but for posts.
 */
internal fun profileKindStacks(
    state: MainViewModel.ProfileOverlayState, liquidGlass: Boolean, tint: Color,
    label: (ProfileTab) -> String, onOpen: (ProfileTab) -> Unit
): List<ProfileStack> = ProfileTab.entries.filter { it in state.availableTabs }.mapNotNull { tab ->
    val st = state.tabStates[tab]
    val cards: List<StackCard> = when (tab) {
        ProfileTab.POSTS, ProfileTab.REPOSTS, ProfileTab.LIKES -> postCards(st?.items.orEmpty(), liquidGlass)
        ProfileTab.REVIEWS -> st?.reviews.orEmpty().take(STACKED).map { r ->
            StackCard(r.uri) {
                PictureCard(
                    rememberTitleCover(r.mediaImageUrl ?: r.mediaBackdropUrl, r.mediaTitle, r.mediaCategory, r.identifiersJson, r.releaseDate, r.mainCredit, r.imdbId),
                    r.mediaTitle
                )
                CardStars(r.ratingOutOf5, tint, Modifier.align(Alignment.BottomCenter))
            }
        }
        ProfileTab.BACKLOG -> st?.backlog.orEmpty().take(STACKED).map { b ->
            StackCard(b.uri) {
                PictureCard(
                    rememberTitleCover(b.imageUrl ?: b.mediaBackdropUrl, b.title, b.mediaCategory, b.identifiersJson, b.releaseDate, b.mainCredit, b.imdbId),
                    b.title
                )
            }
        }
        // (One album played through is one cover, not three of the same.)
        ProfileTab.MUSIC_HISTORY -> st?.musicHistory.orEmpty().distinctBy { it.albumArtUrl ?: it.title }.take(STACKED).map { t ->
            StackCard(t.uri) { PictureCard(t.albumArtUrl, t.title) }
        }
        ProfileTab.VODS -> st?.vods.orEmpty().take(STACKED).map { v -> StackCard(v.uri) { PictureCard(v.thumbUrl, v.title) } }
        ProfileTab.BLOGS -> st?.blogs.orEmpty().take(STACKED).map { b -> StackCard(b.uri) { BlogCard(b.thumbnailUrl, b.title) } }
        ProfileTab.LISTS_FEEDS -> state.lists.entries.take(STACKED).map { e -> StackCard(e.uri) { PictureCard(e.avatarUrl, e.name) } }
    }
    val loading = cards.isEmpty() && (if (tab == ProfileTab.LISTS_FEEDS) !state.lists.loaded else st?.loaded != true)
    if (cards.isEmpty() && !loading && tab != ProfileTab.POSTS && tab != ProfileTab.LISTS_FEEDS) null
    else ProfileStack(
        key = "kind_" + tab.name, name = label(tab),
        shape = when (tab) {
            ProfileTab.REVIEWS, ProfileTab.BACKLOG -> StackShape.TALL
            ProfileTab.VODS -> StackShape.WIDE
            else -> StackShape.SQUARE
        },
        cards = cards, loading = loading, failed = false, onOpen = { onOpen(tab) }
    )
}

/** A card that's just a picture, or [name] where there's none. */
@Composable
private fun PictureCard(url: String?, name: String) {
    if (!url.isNullOrBlank()) AsyncImage(model = url, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    else Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
        CardTitle(name, TextAlign.Center)
    }
}

@Composable
private fun BlogCard(picture: String?, title: String) {
    if (picture.isNullOrBlank()) { PictureCard(null, title); return }
    Column(Modifier.fillMaxSize()) {
        AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().fillMaxHeight(0.56f))
        Box(Modifier.fillMaxSize().padding(8.dp)) { CardTitle(title, TextAlign.Start) }
    }
}

@Composable
private fun CardTitle(text: String, align: TextAlign) =
    // (Someone's own words: never translated.)
    androidx.compose.material3.Text(
        text, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
        textAlign = align, maxLines = 4, overflow = TextOverflow.Ellipsis
    )

/** A review's stars, along the bottom of its poster. */
@Composable
private fun CardStars(rating: Float, tint: Color, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().height(20.dp).v3Glass(tint),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(5) { i ->
            Icon(
                when { rating >= i + 0.75f -> Icons.Filled.Star; rating >= i + 0.25f -> Icons.Filled.StarHalf; else -> Icons.Filled.StarBorder },
                contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp)
            )
        }
    }
}
