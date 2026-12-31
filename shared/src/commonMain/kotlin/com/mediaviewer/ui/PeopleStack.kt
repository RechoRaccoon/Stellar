package com.mediaviewer.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.ui.theme.OledBlack
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.background
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.FeedQuery
import com.mediaviewer.util.LocalFeed
import com.mediaviewer.util.People
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.launch

/** The first of [feed]'s people as a stack's cards: their icons. */
internal fun peopleCards(feed: LocalFeed): List<StackCard> = People.of(feed.people).take(STACKED).map { who ->
    StackCard(who.did, icon = who.did) { IconPicture(who.did, who.avatarUrl, Modifier.fillMaxSize().background(Color.Black)) }
}

@Composable
internal fun LoadPeople(feed: LocalFeed) {
    val dids = feed.people
    LaunchedEffect(dids) {
        People.load(dids)
        while (People.failed(dids)) { kotlinx.coroutines.delay(20_000); People.load(dids) }
    }
}

/** A Profile Stack that's open. [save]: it's yours, and this keeps it as it was arranged. */
class OpenPeople(val feed: LocalFeed, val save: ((LocalFeed) -> Unit)?)

private const val PERSON = "person:"

/** What a Profile Stack opens: everyone on it, three to a line, in the order
 *  whoever made it put them in. That one drags them into another. */
@Composable
internal fun PeoplePage(open: OpenPeople, liquidGlass: Boolean, tint: Color, onBack: (() -> Unit)?, onEdit: (() -> Unit)?) {
    val feed = open.feed
    val save = open.save
    val scope = rememberCoroutineScope()
    LoadPeople(feed)
    val dids = feed.people
    // While one is held, the order it's being dragged into.
    var dragged by remember(feed.id) { mutableStateOf<List<String>?>(null) }
    val everyone = People.of((dragged ?: dids).filter { it in dids }.let { it + (dids - it.toSet()) })
    val fresh = rememberLazyGridState()
    val state = remember(feed.uri) { GridScrollMemory.people?.takeIf { it.first == feed.uri }?.second ?: fresh.also { GridScrollMemory.people = feed.uri to it } }
    val sort = rememberDragSort(state)
    val wide = rememberLandscapeWidthDp() > 0
    val top = rememberTopCutoutClearance()
    Box(Modifier.fillMaxSize().then(if (liquidGlass) Modifier else Modifier.background(OledBlack))) {
        if (liquidGlass) SpaceSky(tint, Modifier.matchParentSize())
        CompositionLocalProvider(LocalFlightPage provides StackFlight.GRID) {
            // (Covered by a whole page: the pictures go, the place stays. See PageCover.)
            if (!PageCover.covered) LazyVerticalGrid(
                columns = GridCells.Fixed(if (wide) 6 else 3), state = state,
                modifier = Modifier.fillMaxSize().then(
                    if (save == null) Modifier else Modifier.dragSort(
                        sort, canMove = { it is String && it.startsWith(PERSON) },
                        onMove = { from, to ->
                            val order = everyone.map { it.did }.toMutableList()
                            val who = (from as String).removePrefix(PERSON)
                            val at = order.indexOf((to as String).removePrefix(PERSON))
                            if (at >= 0 && order.remove(who)) { order.add(at, who); dragged = order }
                        },
                        onDone = {
                            // (Someone who's gone for now stays on it, at the end.)
                            dragged?.let { order -> val all = order + (dids - order.toSet()); if (all != dids) save(feed.copy(sources = FeedQuery.arranged(feed.sources, all))) }
                            dragged = null
                        }
                    )
                ),
                contentPadding = PaddingValues(start = PROFILE_EDGE, end = PROFILE_EDGE, bottom = 14.dp + dockRoom()),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "name", span = { GridItemSpan(maxLineSpan) }) {
                    // (Level with the Back button, like every feed's.)
                    Box(Modifier.fillMaxWidth().padding(top = top).height(BACK_BUBBLE_SIZE).padding(horizontal = 50.dp), contentAlignment = Alignment.Center) {
                        PlainText(feed.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
                items(everyone, key = { PERSON + it.did }) { who ->
                    PersonTile(who, Modifier.dragSorted(sort, PERSON + who.did, Modifier.animateItem(placementSpec = motion()))) {
                        if (sort.held == null) LocalOverlays.openProfile?.invoke(who)
                    }
                }
                if (everyone.isEmpty() && !People.loading(dids)) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                    val failed = People.failed(dids)
                    Box(
                        Modifier.fillMaxWidth().then(if (failed) Modifier.clickable { scope.launch { People.load(dids, again = true) } } else Modifier).padding(vertical = 160.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(if (failed) "Try Again" else "Nothing here yet", color = Color.White, fontSize = 13.sp) }
                }
            }
        }
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = top), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) ProfileBackBubble(liquidGlass, tint, null, onClick = onBack)
            Spacer(Modifier.weight(1f))
            if (onEdit != null) ProfileBackBubble(liquidGlass, tint, null, image = Icons.Default.Edit, label = "Edit", onClick = onEdit)
        }
    }
}

/** One of them: their icon, as wide as the tile, and their names under it. */
@Composable
private fun PersonTile(who: AuthorInfo, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = iconShape(who.did)
    Column(modifier.fillMaxWidth().clickable(interactionSource = null, indication = null) { tap(); onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        IconPicture(who.did, who.avatarUrl, Modifier.fillMaxWidth().aspectRatio(1f).flightTile(who.did, icon = shape).clip(shape).background(Color.White.copy(alpha = 0.1f)))
        // (Someone's own words: never translated.)
        PlainText(
            who.displayName.ifBlank { who.handle }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
        )
        PlainText(
            "@" + who.handle, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
    }
}
