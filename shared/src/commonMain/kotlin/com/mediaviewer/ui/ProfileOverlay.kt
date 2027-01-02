package com.mediaviewer.ui

import com.mediaviewer.ui.compat.mousePager
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.compat.navBarSpace

import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.PersonAdd

import androidx.compose.material.icons.filled.Flag

import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.ui.zIndex

import androidx.compose.foundation.layout.IntrinsicSize

import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda

import androidx.compose.ui.draw.alpha

import androidx.compose.ui.unit.IntOffset

import androidx.compose.ui.unit.IntSize

import com.mediaviewer.ui.compat.coilContext

import com.mediaviewer.resources.ic_bluesky_butterfly

import com.mediaviewer.ui.compat.rememberPlatformView

import com.mediaviewer.ui.compat.jformat

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloat
import com.mediaviewer.ui.theme.tween
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import com.mediaviewer.ui.compat.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.StarHalf
// Icon-only profile tab row (new default layout)
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Album
import androidx.compose.material3.*
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.ink
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.FriendPopfeedReview
import com.mediaviewer.model.LeafletAlign
import com.mediaviewer.model.LeafletBlock
import com.mediaviewer.model.LeafletBlog
import com.mediaviewer.model.LeafletTextSpan
import com.mediaviewer.model.MediaItem
import com.mediaviewer.model.PopfeedBacklogItem
import com.mediaviewer.model.PopfeedReview
import com.mediaviewer.model.RockskyTrack
import com.mediaviewer.model.TitleSearchResult
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.ui.theme.OledBlack
import com.mediaviewer.util.formatRelativeTime
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.compat.PickVisualMediaRequest
import com.mediaviewer.ui.compat.ActivityResultContracts

private fun MainViewModel.ProfileTab.label(): String = when (this) {
    MainViewModel.ProfileTab.POSTS      -> "Posts"
    MainViewModel.ProfileTab.REPOSTS    -> "Reposts"
    MainViewModel.ProfileTab.LIKES      -> "Likes"
    MainViewModel.ProfileTab.BLOGS      -> "Blogs"
    MainViewModel.ProfileTab.REVIEWS    -> "Reviews"
    MainViewModel.ProfileTab.BACKLOG    -> "Backlog"
    MainViewModel.ProfileTab.VODS       -> "Vods"
    // Item 16: always last — see the enum's own declaration order
    // (MainViewModel.ProfileTab), which availableTabs.filter{} above
    // preserves, plus the explicit sort in ProfileTabsRow's own doc
    // comment/call site.
    MainViewModel.ProfileTab.MUSIC_HISTORY -> "Music History"
    // Always the far-right tab.
    MainViewModel.ProfileTab.LISTS_FEEDS -> "Collections"
}

// ─── Profile tabs sub-filter row ────────────────────────────────────────────
// A second, half-height row of pills under the main tab row (Popfeed does
// this too — a type filter directly under the tab strip). Only shown for
// tabs where it means something: Posts/Reposts/Likes filter by content
// type, Reviews/Backlog filter by the media's own category.

private enum class MediaKindFilter { ALL, IMAGES, VIDEOS }
private fun MediaKindFilter.label() = when (this) {
    MediaKindFilter.ALL -> "All"; MediaKindFilter.IMAGES -> "Images"; MediaKindFilter.VIDEOS -> "Videos"
}
private fun MediaKindFilter.matches(item: MediaItem) = when (this) {
    MediaKindFilter.ALL -> true
    MediaKindFilter.IMAGES -> !item.isVideo
    MediaKindFilter.VIDEOS -> item.isVideo
}

// Profile "Posts" tab redesign: replaces the old MEDIA/TEXT_POSTS pair of
// top-level tabs with a single POSTS tab and this five-way sub-filter row.
// Each option gets its own distinct layout — see PostsLayoutRows below.
private fun PostKindFilter.label() = when (this) {
    PostKindFilter.ALL               -> if (com.mediaviewer.util.UiToggles.v4Ui) "Timeline" else "All"
    PostKindFilter.IMAGES             -> "Images"
    PostKindFilter.TEXT_POSTS         -> if (com.mediaviewer.util.UiToggles.v3Ui) "Text" else "Text Posts"
    PostKindFilter.HORIZONTAL_VIDEOS  -> "Horizontal Videos"
    PostKindFilter.VERTICAL_VIDEOS    -> "Vertical Videos"
    PostKindFilter.MEDIA              -> "Media"
    PostKindFilter.VIDEOS             -> "Videos"
    PostKindFilter.TEXT_ONLY          -> "Posts"
    PostKindFilter.POLLS              -> "Polls"
}

// Not private: Search's Titles tab (SearchOverlay.kt) reuses this exact
// enum/label/bucketing for its own sub-filter row, per spec ("subtabs...
// just like in the profile tabs").

// ─── Profile grid-mode cycling (adjustment #2/#5) ───────────────────────────
// The interaction bar's Grid button now cycles through three layouts instead
// of toggling two, and — per feedback — each tab/sub-tab remembers its own
// choice independently instead of sharing one flag across the whole profile.
//
// Fix (per feedback): this map used to live inside ProfileOverlay as
// remember(author.did) — per-profile — so setting square-grid on one
// profile's Images sub-tab didn't carry over to the next profile. It's now
// a process-global snapshot-state map keyed by (tab, filter) ONLY, so a
// layout choice applies to every profile's same tab/sub-tab and survives
// profile switches. (mutableStateMapOf is a @Composable-free runtime API —
// safe at top level — and Compose still observes reads/writes to it.)
// Now one choice for the whole app (not per tab, sub-tab or page): every
// picture layout (Pinterest 2, Pinterest 3, square grid) shares one, every
// text-post layout another — keyed only by which of the two it is.
// (v3 picks them in Settings, so there they're remembered: see UiToggles.)
private object sharedGridModes {
    operator fun get(list: Boolean): Int? = if (list) com.mediaviewer.util.UiToggles.textGrid else com.mediaviewer.util.UiToggles.pictureGrid
    operator fun set(list: Boolean, mode: Int) = com.mediaviewer.util.UiToggles.updateGrid(list, mode)
}

/** Settings: a small drawing of one of the layouts. */
@Composable
internal fun GridModePicture(list: Boolean, mode: Int, ink: Color) {
    // The page itself, small: how tall the tiles of each column are.
    val columns = when {
        list && mode == 0 -> listOf(listOf(3f, 2f, 4f, 2f))
        (if (list) mode + 1 else mode + 2) == 2 -> listOf(listOf(5f, 3f, 4f), listOf(3f, 5f, 4f))
        list || mode < 2 -> listOf(listOf(3f, 5f, 3f), listOf(5f, 3f, 3f), listOf(2f, 4f, 5f))
        else -> List(3) { listOf(1f, 1f, 1f) }
    }
    val own = com.mediaviewer.ui.theme.rememberInk()
    Canvas(Modifier.size(44.dp).ink(own)) {
        val color = own.of(ink)
        val gap = 2.dp.toPx()
        val wide = (size.width - gap * (columns.size - 1)) / columns.size
        columns.forEachIndexed { c, tiles ->
            val room = size.height - gap * (tiles.size - 1)
            var y = 0f
            tiles.forEach { part ->
                val tall = room * part / tiles.sum()
                drawRoundRect(color, Offset(c * (wide + gap), y), Size(wide, tall), CornerRadius(2.dp.toPx()))
                y += tall + gap
            }
        }
    }
}
private fun gridModeKey(filter: PostKindFilter): Boolean = filter.isListKind()
// Which trio applies depends on the sub-tab's own natural shape:
//  - Image-like sub-tabs (All/Images) cycle 2-col masonry -> 3-col
//    "experimental" masonry (previously Settings-only) -> the uniform
//    square 3-wide grid.
//  - Text Posts/Horizontal Videos default to their own dedicated list
//    layout, then cycle into the same 2-col/3-col masonry the image tabs
//    use (PinterestEntryTile already renders text posts and horizontal
//    videos fine inside that masonry — it just wasn't reachable from these
//    two sub-tabs before).
// Encoded as a plain 0/1/2 index (rather than two separate enums) so one map
// can hold every sub-tab's choice; PostKindFilter.isMasonryKind()/
// isListKind() below decide which of the two meanings applies when reading
// it back.
private fun PostKindFilter.isMasonryKind() = this == PostKindFilter.ALL || this == PostKindFilter.IMAGES ||
    this == PostKindFilter.MEDIA || this == PostKindFilter.VIDEOS
private fun PostKindFilter.isListKind() = this == PostKindFilter.TEXT_POSTS || this == PostKindFilter.TEXT_ONLY || this == PostKindFilter.POLLS

/** Small custom vector icons for the Grid button — none of these shapes
 *  (uneven 2-col / uneven 3-col / dots+lines list) exist in the Material
 *  icon set the rest of the app draws from, so they're hand-drawn here with
 *  a plain Canvas instead. Deliberately simple/geometric to read clearly at
 *  a small icon size. */
@Composable
private fun UnevenColumnsIcon(columns: Int, modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val gap = size.width * 0.12f
        val colWidth = (size.width - gap * (columns - 1)) / columns
        // A fixed, hand-picked pattern of short/tall bars per column count —
        // just needs to visually read as "uneven", not track any real data.
        val heightFractions = if (columns == 2) listOf(0.62f, 1f) else listOf(1f, 0.55f, 0.8f)
        for (c in 0 until columns) {
            val h = size.height * heightFractions[c % heightFractions.size]
            drawRoundRect(
                color = tint,
                topLeft = Offset(c * (colWidth + gap), size.height - h),
                size = Size(colWidth, h),
                cornerRadius = CornerRadius(colWidth * 0.18f, colWidth * 0.18f)
            )
        }
    }
}

@Composable
private fun ListModeIcon(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val rowGap = size.height * 0.18f
        val rowHeight = (size.height - rowGap * 2) / 3f
        val dotSize = rowHeight * 0.62f
        val lineStartX = size.width * 0.32f
        for (row in 0 until 3) {
            val cy = row * (rowHeight + rowGap) + rowHeight / 2f
            drawCircle(color = tint, radius = dotSize / 2f, center = Offset(rowHeight / 2f, cy))
            drawRoundRect(
                color = tint,
                topLeft = Offset(lineStartX, cy - rowHeight * 0.14f),
                size = Size(size.width - lineStartX, rowHeight * 0.28f),
                cornerRadius = CornerRadius(rowHeight * 0.14f, rowHeight * 0.14f)
            )
        }
    }
}

/** Bluesky's own logo — a simplified butterfly silhouette good enough to
 *  read clearly at a small button size — drawn by hand since it isn't part
 *  of the Material icon set the rest of the app's icon buttons pull from. */
// Item 1: this used to be a hand-drawn Canvas approximation of a butterfly
// that didn't actually read as one (see the profile interaction bar
// screenshot in the feedback — it looked closer to a mask than a
// butterfly). Swapped for the real attached butterfly artwork
// (ic_bluesky_butterfly, drawable-nodpi) rendered through a color filter, so
// the shape is pixel-exact to spec and just recolored — white by default
// (was blue in the source art) — rather than approximated by hand again.
@Composable
internal fun BlueskyLogoIcon(modifier: Modifier = Modifier, tint: Color = Color.White) {
    val (color, under) = com.mediaviewer.ui.theme.fieldInk(tint)
    androidx.compose.foundation.Image(
        painter = org.jetbrains.compose.resources.painterResource(com.mediaviewer.resources.Res.drawable.ic_bluesky_butterfly),
        contentDescription = "Bluesky",
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color),
        modifier = modifier.then(under)
    )
}

// Feature request #8: "I hate fun" — a CompositionLocal rather than a
// parameter threaded through every tile-rendering function in this very
// large file (ThumbBox, PinterestEntryTile, CompactTextPostBubble, and the
// handful of LazyListScope row-builder functions between ProfileOverlay and
// them) — the setting is a single global toggle that every tile everywhere
// in the profile needs to see, which is exactly the "implicit, ambient
// value most of the subtree wants" case CompositionLocal exists for, rather
// than a cross-cutting concern threaded through unrelated intermediate
// signatures. Provided once, high up, in ProfileOverlay itself.
/** Settings → "I Hate Fun": blur NSFW-labeled media. Provided app-wide from
 *  AppRoot (and again by ProfileOverlay), so every tile/grid/search result
 *  reading it honours the setting — not just profile pages. */
internal val LocalHateFunBlurNsfw = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun <T> ProfileSubFilterRow(
    options: List<T>, selected: T, liquidGlass: Boolean, tint: Color, labelOf: (T) -> String, onSelect: (T) -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    // Landscape's side list: the filters as an even list of buttons.
    if (LocalSideList.current) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sideListGap())) {
            options.forEach { option ->
                SideListButton(labelOf(option), option == selected, liquidGlass, tint, small = true) { onSelect(option) }
            }
            if (trailing != null) Box(Modifier.padding(top = 4.dp)) { trailing() }
        }
        return
    }
    // (v4: the Reviews tab's chips, on every tab.)
    if (com.mediaviewer.util.UiToggles.v3Ui && !com.mediaviewer.util.UiToggles.v4Ui && trailing == null) {
        EdgeCells(options.map(labelOf), options.indexOf(selected), tint) { onSelect(options[it]) }
        return
    }
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            // The side padding is inside the scrolling row (like the main
            // tabs), so chips scroll right to the screen's edges instead of
            // being cut off short of them.
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = PROFILE_EDGE),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .then(
                            if (liquidGlass) Modifier.glassPanel(true, tint = if (isSelected) tint else tint.copy(alpha = 0.4f), shape = shape)
                            else Modifier.clip(shape).background(if (isSelected) Color.White.copy(0.15f) else Color.White.copy(0.06f))
                        )
                        .clickable { tap(); onSelect(option) }
                        .height(FILTER_CHIP_HEIGHT)
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(labelOf(option), color = if (isSelected) Color.White else DimGray, fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        // Item (this session): "Subscribe" button — pinned to the row's far
        // right, outside the horizontally-scrolling chip list (so it never
        // scrolls out of view alongside All/Movies/TV/etc, and never
        // overlaps them either).
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
            // (Its right edge lines up with the posts', as the chips' left does.)
            Spacer(Modifier.width(PROFILE_EDGE))
        }
    }
}

/**
 * Profile Overhaul — a full-screen overlay page for viewing an account's
 * profile. Rendered above everything else (see MainActivity) so closing it
 * just removes this composable and drops the user back exactly where they
 * were underneath.
 *
 * The whole page — banner/bio/counts, tabs, and results — is one continuous
 * scroll (a single [LazyColumn]) rather than a fixed header with an
 * independently-scrolling results section below it. Once the user scrolls
 * past the bottom of the tabs row, a "scroll to top" glass bubble appears
 * under the status bar to jump back up quickly.
 */
@Composable
fun ProfileOverlay(
    state: MainViewModel.ProfileOverlayState,
    liquidGlass: Boolean,
    reducedAnimations: Boolean,
    // Item (this session): profile row layout — the icon-only single-row
    // layout (ProfileIconTabRow) was tried as the default and then reverted
    // per feedback. The classic two-row text-label layout (ProfileTabsRow +
    // ProfileSubFilterRow) is the default again, and the settings toggle
    // that used to switch between them was removed, so this parameter is no
    // longer read (see the ignoreUnusedClassicToggleParam note below) — the
    // classic layout is always shown. It's kept as a parameter rather than
    // deleted so callers don't all need edits, and ProfileIconTabRow itself
    // is kept in this file, unused, in case the icon layout is revisited.
    @Suppress("UNUSED_PARAMETER") classicProfileTabRow: Boolean = false,
    // The logged-in user's own did — used only to detect "this is my own
    // profile" so the banner shows a placeholder "Edit" button instead of
    // Follow/Following (following yourself doesn't make sense).
    selfDid: String,
    onClose: () -> Unit,
    onSelectTab: (MainViewModel.ProfileTab) -> Unit,
    /** v3's stacks: open one (null: back to all of them), and read one. */
    onOpenStack: (MainViewModel.ProfileTab?) -> Unit = {},
    onLoadStack: (MainViewModel.ProfileTab) -> Unit = {},
    onLoadMore: () -> Unit,
    onToggleFollow: () -> Unit,
    onTapItem: (List<MediaItem>, Int) -> Unit,
    // Feature request #8: seeds MainFeedScreen's per-post sub-image page map
    // (keyed by post id) *before* onTapItem switches the screen over to the
    // post pager, so a multi-image post that was swiped to, say, its 3rd
    // image in the grid opens the pager already showing that same image
    // instead of always resetting to the first.
    onSeedSubImageIndex: (String, Int) -> Unit,
    onOpenBlog: (LeafletBlog) -> Unit,
    onCloseBlog: () -> Unit,
    // Item 12: the blog reader's pen/trash buttons (own blogs).
    onEditBlog: (LeafletBlog) -> Unit = {},
    onDeleteBlog: (LeafletBlog) -> Unit = {},
    onOpenReview: (PopfeedReview) -> Unit,
    onCloseReview: () -> Unit,
    // Backlog cards' "full info menu" (Titles feature) — see
    // MainViewModel.openProfileTitle's own doc comment.
    onOpenTitle: (PopfeedBacklogItem) -> Unit = {},
    onCloseTitle: () -> Unit = {},
    // Item 10: title page's "Review" bar — opens the composer in Review
    // mode/status for that exact title.
    onOpenReviewCompose: (TitleSearchResult) -> Unit = {},
    // Item 12: the app's local "reviews collected on app start" cache (see
    // MainViewModel.friendsReviews) — TitleDetailOverlay filters this down
    // to just the reviews for whichever title is currently open.
    friendsReviews: List<FriendPopfeedReview> = emptyList(),
    reviewSocial: Map<String, MainViewModel.ReviewSocialState> = emptyMap(),
    onLoadReviewSocial: (PopfeedReview) -> Unit = {},
    onToggleReviewLike: (PopfeedReview) -> Unit = {},
    onPostReviewComment: (PopfeedReview, String) -> Unit = { _, _ -> },
    // Item 9: the "Delete" segment on a review's own action bar only shows
    // when it's the signed-in account's own review — TitleDetailOverlay
    // compares this against the review's own author did.
    onDeleteReview: (PopfeedReview) -> Unit = {},
    // Pinch navigation: the mirror of the post pager's pinch-in. Only takes
    // effect (see pinchOutFromProfile() in the ViewModel) when this profile
    // is the one currently hidden behind a post — hiding it again is what
    // reveals that post.
    onPinchOut: () -> Unit,
    // Bug fix: captures the current scroll position into the ViewModel right
    // before this profile is hidden (see ProfileOverlayState.scrollIndex/
    // scrollOffset doc comment) so it can be force-restored on the way back.
    onSaveScroll: (Int, Int) -> Unit,
    // Item (this session): profile-level "Subscribe" toggle for the Hub's
    // Reviews/Blogs sections — see PreferencesManager.SUBSCRIBED_REVIEW_DIDS/
    // SUBSCRIBED_BLOG_DIDS. Two independent lists: subscribing to someone's
    // Reviews doesn't imply their Blogs, or vice versa.
    isReviewSubscribed: Boolean = false,
    isBlogSubscribed: Boolean = false,
    onToggleReviewSubscribe: () -> Unit = {},
    onToggleBlogSubscribe: () -> Unit = {},
    // Feature request #6: profile page interaction bar.
    onOpenAddTo: (String) -> Unit = {},
    onOpenDm: (AuthorInfo) -> Unit = {},
    /** Holding the DM button: start a group chat with them. */
    onNewGroupWith: (AuthorInfo) -> Unit = {},
    /** People you already have a 1:1 chat with (always reachable). */
    existingDmDids: Set<String> = emptySet(),
    // Interaction bar's Refresh button (leftmost) — reloads this profile in
    // place; see MainViewModel.refreshProfile.
    onRefresh: () -> Unit = {},
    // Fix (per feedback): "Rounded grid tiles" setting — off by default, so
    // the square grid renders flat squares with no outline; on restores the
    // old rounded + outlined tiles.
    roundedGridTiles: Boolean = false,
    // Adjustment #7: promotes the sub-filter row's selection out of local
    // Compose state and into the ViewModel (see
    // ProfileOverlayState.postKindFilter's own doc comment) so it survives
    // the parent-chain "tab remembering thing" restore.
    onSelectPostKindFilter: (PostKindFilter) -> Unit,
    onSelectReviewKindFilter: (ReviewKindFilter) -> Unit,
    // Music History's sub-tabs: 0 = Recent, else "Top <year>".
    onSelectMusicYear: (Int) -> Unit = {},
    // Feature request #7: experimental 3-wide Pinterest grid (Settings).
    pinterestThreeColumns: Boolean = false,
    // Feature request #8: "I hate fun" — blur Bluesky-labeled sexual/adult
    // content behind a tap-to-reveal cover.
    hateFunBlurNsfw: Boolean = false,
    // Item 19: own profile's edit popup → Save.
    onSaveOwnProfile: (displayName: String, bio: String, handle: String, avatar: com.mediaviewer.platform.PlatformUri?, banner: com.mediaviewer.platform.PlatformUri?, links: List<com.mediaviewer.model.ProfileLinkDraft>?, onDone: (String?) -> Unit) -> Unit =
        { _, _, _, _, _, _, done -> done("Editing isn't available here") },
    /** Own profile page: the Hub's plus bubble opens the post composer. */
    onOpenComposePost: () -> Unit = {},
    /** Reports this page's live glass backdrop + color, so popups opened
     *  over it (Add To) blur the profile instead of the post behind it. */
    onBackdropChanged: (GlassBackdrop?, Color) -> Unit = { _, _ -> },
    /** You're blocking this account (drives the bar's Block button). */
    isBlocking: Boolean = false,
    /** Block / unblock this account (same as the timeline's Block). */
    onToggleBlock: (AuthorInfo) -> Unit = {},
    onReportAccount: (AuthorInfo) -> Unit = {},
    onShareProfile: (AuthorInfo) -> Unit = {},
    /** The bar's QR code button: (author, banner URL). */
    onOpenQr: (AuthorInfo, String?) -> Unit = { _, _ -> },
    /** Profile › Sort (see ProfileOverlayState.postSort). */
    onSetProfileSort: (Int) -> Unit = {},
    /** Title pages' Backlog/Remove button. */
    titleBacklog: MainViewModel.TitleBacklogState? = null,
    onCheckTitleBacklog: (TitleSearchResult) -> Unit = {},
    onToggleTitleBacklog: (TitleSearchResult) -> Unit = {},
    // ── Lists/Feeds tab ──
    /** URIs of every feed/list already in your feeds list. */
    savedFeedUris: Set<String> = emptySet(),
    /** Busy/finished labels for the tab's row buttons, by entry URI. */
    listActions: Map<String, String> = emptyMap(),
    onSelectProfileListKind: (com.mediaviewer.model.ProfileListKind?) -> Unit = {},
    /** Tapping a row: a feed opens in Explore, anything else lists its accounts. */
    onOpenListEntry: (com.mediaviewer.model.ProfileListEntry) -> Unit = {},
    /** The row's button: Add / Pin to Feeds / Follow All / Block All. */
    onListEntryAction: (com.mediaviewer.model.ProfileListEntry) -> Unit = {},
    /** Your own Music History: a listen's deletion was confirmed. */
    onDeleteScrobble: (RockskyTrack) -> Unit = {},
    /** An @handle in the bio was tapped. */
    onOpenMention: (String) -> Unit = {},
    /** The "Supporter" label was tapped: Settings' Support Stellar page. */
    onOpenSupportPage: () -> Unit = {},
    /** Looks up the handle for a DID in a bio's bsky.app link. */
    onResolveActor: suspend (String) -> String? = { null },
    /** The loading screen over this profile has completely finished. */
    loadingScreenDone: Boolean = true
) {
    val author  = state.author
    val profile = state.profile
    val bannerUrl = profile?.bannerUrl
    val avatarUrl = author.avatarUrl

    // The profile's real colors from the first frame: remembered per
    // account, so it no longer opens in the avatar-only color and shifts
    // once the banner arrives. (The banner comes with the profile load
    // itself, so no separate lookup here.)
    val profileColors = rememberProfileColors(
        did = author.did, avatarUrl = avatarUrl, bannerUrl = bannerUrl,
        bannerKnown = profile != null, resolve = false
    )
    // (v3: the one color for all of it.)
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    // v4: v3, but a profile is v2's page of tabs, not a page of stacks.
    val v4 = com.mediaviewer.util.UiToggles.v4Ui
    val bannerColor = if (v3) profileColors.blended else profileColors.banner
    val avatarColor = if (v3) profileColors.blended else profileColors.avatar
    val blended = profileColors.blended
    // Their icon shape / colors / effect: the record is read the first time
    // this profile is opened each session, and reused after that.
    LaunchedEffect(author.did) { com.mediaviewer.util.ProfileStyles.refresh(author.did) }
    // Picked posts don't outlive the profile they were picked on.
    DisposableEffect(author.did) { onDispose { PostSelection.clear() } }
    // Their Home tab (see ProfileHome): read straight away, so a profile
    // that has one opens on it. Your own always offers it, to set it up.
    val isOwn = selfDid.isNotBlank() && author.did == selfDid
    LaunchedEffect(author.did) {
        val feeds = com.mediaviewer.util.ProfileHome.load(author.did)
        if (feeds.isNotEmpty() && author.did !in ProfileHomeTab.showing && state.selectedTab == MainViewModel.ProfileTab.POSTS) {
            ProfileHomeTab.showing[author.did] = true
        }
    }
    val homeFeeds = com.mediaviewer.util.ProfileHome.byAccount[author.did].orEmpty()
    // (v3 has no Home tab: its playlists are stacks among the others.)
    val homeAvailable = !v3 && (isOwn || homeFeeds.isNotEmpty())
    val homeShowing = homeAvailable && ProfileHomeTab.showing[author.did] == true && state.selectedTab == MainViewModel.ProfileTab.POSTS
    // Customizing ends on leaving the Home tab, or the profile.
    LaunchedEffect(homeShowing, state.stackOpen) { if (if (v3 && !v4) state.stackOpen else !homeShowing) ProfileHomeTab.customizing.remove(author.did) }
    DisposableEffect(author.did) { onDispose { ProfileHomeTab.customizing.remove(author.did) } }
    val feedRowFlow = LocalOverlays.feedRows
    val feedRows = if (feedRowFlow != null) feedRowFlow.collectAsState().value else emptyMap()

    // v3: a page of stacks, and the page of the one that's open.
    val stackOpen = v3 && !v4 && state.stackOpen
    // (v3: hidden behind one of its posts, Back is the post's, which comes
    // back here. v2 leaves the profile too.)
    com.mediaviewer.ui.compat.BackHandler(enabled = !v3 || (!state.hidden && !LocalOverlays.profileMenuOpen)) { if (stackOpen) onOpenStack(null) else onClose() }
    // (At once, beside the profile itself, not after it.)
    if (v3 && !v4 && !stackOpen) LaunchedEffect(author.did) { onLoadStack(MainViewModel.ProfileTab.REPOSTS); onLoadStack(MainViewModel.ProfileTab.LIKES) }
    val stacksState = if (v3 && selfDid.isNotBlank() && author.did == selfDid) Dock.listState("profile:$selfDid") else rememberLazyListState()
    // (Landscape: the side with the bio.)
    val headState = rememberLazyListState()

    // Bug fix: seed from the last explicitly-saved position too (not just
    // relied on the LazyListState surviving the hide/show cycle on its
    // own — see the force-restore LaunchedEffect below and the doc comment
    // on ProfileOverlayState.scrollIndex/scrollOffset).
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = state.scrollIndex,
        initialFirstVisibleItemScrollOffset = state.scrollOffset
    )
    val coroutineScope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    // Bug fix: force-restore the saved scroll position the moment this
    // profile is revealed again (hidden flips false->true->false), instead
    // of trusting that collapsing/expanding the LazyColumn via the 0dp-size
    // trick in MainActivity kept the LazyListState's position intact on its
    // own — in practice it doesn't reliably, which was the cause of the
    // "jumps to the bottom of the results" bug. Also covers the very first
    // open (hidden starts false), which is a harmless scrollToItem(0, 0).
    LaunchedEffect(state.hidden) {
        if (!state.hidden) {
            listState.scrollToItem(state.scrollIndex, state.scrollOffset)
        }
    }

    if (v3 && (stackOpen || v4) && !state.hidden) androidx.compose.runtime.SideEffect {
        Dock.keepPlace = { onSaveScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
    }
    // (v3: a stack opened goes back to where its page was. v4 has tabs: a tab
    // opened stays where the page is, not where it was when a post was
    // last opened, which jumped it down.)
    LaunchedEffect(stackOpen, state.selectedTab) {
        if (stackOpen && !v4) listState.scrollToItem(state.scrollIndex, state.scrollOffset)
    }

    // Item 0 = header, item 1 = tabs+divider. Once both have fully scrolled
    // past the top of the viewport (i.e. we're rendering item index 2+),
    // we've passed the bottom of the tabs — show the "scroll to top" bubble.
    val pastTabs by remember { derivedStateOf { listState.firstVisibleItemIndex >= 2 } }
    val profileScrollHide = rememberScrollHide { !listState.canScrollBackward }

    // Bug fix (per feedback): the old black full-screen "content ready"
    // cover + spinner used to live here, shown until the profile's first
    // fetch/tab finished. It's now fully superseded by the app-level
    // pixel-matrix transition overlay (see PixelTransitionOverlay.kt and
    // AppRoot's profile-navigation wiring), which already covers the
    // screen for exactly this same window (from tapping a profile until
    // state.loadingProfile clears) — so this one was just a redundant
    // second loading screen stacked underneath it.

    // Profile tabs sub-filter row state. mediaKindFilter is dead/unreachable
    // code (see ProfileIconTabRow's own doc comment) and stays purely
    // local. postKindFilter/reviewKindFilter, though, are now read straight
    // off `state` (round-tripped through the ViewModel via
    // onSelectPostKindFilter/onSelectReviewKindFilter below) instead of
    // local Compose state — see ProfileOverlayState.postKindFilter's own
    // doc comment for why (adjustment #7).
    var mediaKindFilter by remember(author.did, state.selectedTab) { mutableStateOf(MediaKindFilter.ALL) }
    // (v4 has no Text: what was left on it is the Timeline.)
    val postKindFilter = state.postKindFilter.let { if (v4 && it.profileParent() == PostKindFilter.TEXT_POSTS) PostKindFilter.ALL else it }
    // (v4: Timeline and Media lay the same posts out differently, so the same
    // row number is somewhere else: scrolled into them, it's their top again,
    // with the tabs in sight.)
    val lastKind = remember { arrayOf(postKindFilter.profileParent()) }
    LaunchedEffect(postKindFilter.profileParent()) {
        val was = lastKind[0]; lastKind[0] = postKindFilter.profileParent()
        if (v4 && was != lastKind[0] && listState.firstVisibleItemIndex >= 1) listState.scrollToItem(1)
    }
    val reviewKindFilter = state.reviewKindFilter

    // Adjustment #5: "Grid" interaction-bar button — now a 3-way cycle
    // instead of a plain on/off toggle, remembered *per tab + sub-tab*
    // (keyed on the PostKindFilter too, not just the ProfileTab) so
    // switching from, say, Images back to Text Posts and back doesn't lose
    // whichever layout was picked for each. Reset whenever the profile
    // changes, same reasoning as the filters above. 0/1/2 — see
    // PostKindFilter.isMasonryKind()/isListKind() above for what each
    // index actually renders in a given sub-tab.
    // Fix (per feedback): grid-mode choices are shared across profiles —
    // see the file-level sharedGridModes above; keyed by (tab, filter)
    // only, no author.did.
    fun gridModeFor(@Suppress("UNUSED_PARAMETER") tab: MainViewModel.ProfileTab, filter: PostKindFilter): Int = sharedGridModes[gridModeKey(filter)] ?: 0
    val density = LocalDensity.current
    val configuration = com.mediaviewer.ui.compat.rememberScreenSizeDp()

    // Adjustment #6: the previous version of this "keep the same post in
    // view across a layout switch" logic only ever tracked/restored the
    // post at the very *top* of the viewport (offset 0), which is why it
    // "didn't quite work" — a post that was actually centered on screen
    // would end up pinned to the top edge after switching instead. Both
    // halves below now target the viewport's own vertical middle: reading
    // back which post currently sits there (adding half the viewport
    // height to the raw scroll offset before walking the column), and,
    // when landing in the new layout, pulling the scroll target back up by
    // that same half-viewport amount so the post lands near the middle
    // again instead of flush against the top. Still an estimate (not
    // pixel-perfect — see assignMasonryColumns' own doc comment), just a
    // meaningfully closer one.
    val viewportMidDp = configuration.height.toFloat() * 0.4f
    val outerHorizontalPaddingDp = 6f
    val gapDp = 6f
    val rowTopPaddingDp = 3f
    val screenWidthDp = configuration.width.toFloat()

    // mode 2 is always the uniform square 3-wide grid (profileMediaGridRows);
    // modes 0/1 are masonry at 2 or 3 columns respectively (postsPinterestGridRows).
    fun masonryColumnsFor(mode: Int) = if (mode == 1) 3 else 2

    fun localIndexAtViewportMiddle(mode: Int, matched: List<MediaItem>): Int {
        if (matched.isEmpty() || listState.firstVisibleItemIndex < 2) return 0
        return if (mode == 2) {
            val colWidthDp = (screenWidthDp - 2 * outerHorizontalPaddingDp) / 3f
            val topRow = listState.firstVisibleItemIndex - 2
            val offsetDp = listState.firstVisibleItemScrollOffset / density.density
            val rowAtMiddle = topRow + ((offsetDp + viewportMidDp) / colWidthDp).toInt()
            (rowAtMiddle * 3).coerceIn(0, matched.lastIndex)
        } else {
            if (listState.firstVisibleItemIndex != 2) return 0
            val columns = masonryColumnsFor(mode)
            val columnWidthDp = (screenWidthDp - 2 * outerHorizontalPaddingDp - (columns - 1) * gapDp) / columns
            val targetDp = (listState.firstVisibleItemScrollOffset / density.density) - rowTopPaddingDp + viewportMidDp
            val cols = assignMasonryColumns(matched, columns)
            val col = cols.firstOrNull { it.isNotEmpty() } ?: emptyList()
            var cumulative = 0f
            var found = col.firstOrNull()?.localIndex ?: 0
            for (entry in col) {
                val h = entry.item.estimatedMasonryHeightUnits() * columnWidthDp
                if (cumulative + h > targetDp.coerceAtLeast(0f)) { found = entry.localIndex; break }
                cumulative += h + gapDp
                found = entry.localIndex
            }
            found
        }
    }

    fun scrollToViewportMiddle(mode: Int, matched: List<MediaItem>, localIndex: Int) {
        if (mode == 2) {
            val colWidthDp = (screenWidthDp - 2 * outerHorizontalPaddingDp) / 3f
            val targetRow = localIndex / 3
            val extraRows = (viewportMidDp / colWidthDp).toInt()
            val fractionalDp = viewportMidDp - extraRows * colWidthDp
            val startRow = targetRow - extraRows
            val targetIndex = (2 + startRow).coerceAtLeast(2)
            val offsetPx = if (startRow >= 0) (fractionalDp * density.density).roundToInt() else 0
            coroutineScope.launch { listState.scrollToItem(targetIndex, offsetPx.coerceAtLeast(0)) }
        } else {
            val columns = masonryColumnsFor(mode)
            val cols = assignMasonryColumns(matched, columns)
            val columnWidthDp = (screenWidthDp - 2 * outerHorizontalPaddingDp - (columns - 1) * gapDp) / columns
            var offsetDp = rowTopPaddingDp
            var matchedCol = false
            for (col in cols) {
                val idxInCol = col.indexOfFirst { it.localIndex == localIndex }
                if (idxInCol >= 0) {
                    matchedCol = true
                    for (i in 0 until idxInCol) offsetDp += col[i].item.estimatedMasonryHeightUnits() * columnWidthDp + gapDp
                    break
                }
            }
            val centeredOffsetDp = (offsetDp - viewportMidDp).coerceAtLeast(0f)
            val offsetPx = if (matchedCol) (centeredOffsetDp * density.density).roundToInt() else 0
            coroutineScope.launch { listState.scrollToItem(2, offsetPx.coerceAtLeast(0)) }
        }
    }

    fun onGridButtonTap() {
        val key = gridModeKey(postKindFilter)
        val curMode = sharedGridModes[key] ?: 0
        // (Landscape: two layouts, see effectiveGridMode.)
        val sideways = configuration.width > configuration.height
        val newMode = nextGridMode(postKindFilter, curMode, sideways)
        val tabItems = state.tabStates[state.selectedTab]?.items ?: emptyList()
        val matched = tabItems.filter { postKindFilter.matches(it) }
        if (sideways || matched.isEmpty() || state.selectedTab !in setOf(MainViewModel.ProfileTab.POSTS, MainViewModel.ProfileTab.REPOSTS, MainViewModel.ProfileTab.LIKES)) {
            sharedGridModes[key] = newMode
            return
        }
        val localIndex = localIndexAtViewportMiddle(curMode, matched)
        sharedGridModes[key] = newMode
        scrollToViewportMiddle(newMode, matched, localIndex)
    }

    // Adjustment #2: the bottom interaction bar now needs to blur whatever's
    // actually behind it, not just show a flat tint — the same live
    // "record what's drawn, read it back through a blurred glass panel"
    // system TitleDetailOverlay's own bottom bar and the feed/timeline's
    // post bubbles already use (see GlassBackdrop's doc comment). Recording
    // this whole Box (rather than just a fixed banner, like
    // TitleDetailOverlay does) means the bar reads real live pixels of
    // whatever's scrolled underneath it — header, tabs, grid tiles, all of
    // it — not an approximation.
    val backdropLayer = rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    val backdrop = if (liquidGlass) remember(backdropLayer) { GlassBackdrop(backdropLayer) { backdropOrigin } } else null
    LaunchedEffect(backdrop, blended) { onBackdropChanged(backdrop, blended) }

    var editingProfile by remember { mutableStateOf(false) }
    LaunchedEffect(Dock.taps) { editingProfile = false }
    // v3's Edit Profile: the page itself (see ProfileEditMode).
    var edit by remember(author.did) { mutableStateOf<ProfileEdit?>(null) }
    // v3: pulling the page down reads all of it again.
    val pull = rememberPullRefresh(on = v3 && edit == null && !PostSelection.active, refreshing = state.refreshing, onRefresh = onRefresh)
    // (v4: the page goes no further down than where it's read again.)
    pull.capped = v4
    var justSaved by remember(author.did) { mutableStateOf<SavedPictures?>(null) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun leaveEdit() { focus.clearFocus(); edit = null; Dock.editing = null; com.mediaviewer.util.ProfileStyles.preview = null }
    LaunchedEffect(state.hidden, stackOpen) { if (state.hidden || stackOpen) leaveEdit() }
    DisposableEffect(author.did) { onDispose { if (edit != null) leaveEdit() } }
    /** A profile link's preview popup (long-press), or null when closed. */
    var linkPreview by remember { mutableStateOf<com.mediaviewer.model.BskyProfileLinkView?>(null) }
    // The profile picture opened full screen (tapped in the header).
    var viewingAvatar by remember(author.did) { mutableStateOf(false) }
    var viewingBanner by remember(author.did) { mutableStateOf(false) }
    // Your own profile: the status box (see ProfileStatusEditor).
    var editingStatus by remember { mutableStateOf(false) }
    // Lists/Feeds: the starter pack / moderation list waiting on a
    // "Follow All" / "Block All" confirmation.
    var pendingListAction by remember(author.did) { mutableStateOf<com.mediaviewer.model.ProfileListEntry?>(null) }
    // Music History (your own): the listen waiting on a "Delete?" confirmation.
    var pendingScrobbleDelete by remember(author.did) { mutableStateOf<RockskyTrack?>(null) }
    // Music History (your own): the song a new cover is being picked for.
    var coverTarget by remember(author.did) { mutableStateOf<RockskyTrack?>(null) }
    val coverContext = com.mediaviewer.ui.compat.LocalContext.current
    val coverScope = rememberCoroutineScope()
    LaunchedEffect(Unit) { com.mediaviewer.util.RockskyScrobbler.initCovers(coverContext) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val track = coverTarget
        coverTarget = null
        if (uri != null && track != null) coverScope.launch {
            com.mediaviewer.ui.compat.Toast.makeText(coverContext, "Updating the cover…", com.mediaviewer.ui.compat.Toast.LENGTH_SHORT).show()
            val problem = kotlinx.coroutines.withContext(com.mediaviewer.platform.ioDispatcher) {
                val jpeg = runCatching { com.mediaviewer.platform.MediaBridge.squareJpeg(coverContext, uri, 600) }.getOrNull()
                if (jpeg == null) "That picture couldn't be read."
                else com.mediaviewer.util.RockskyScrobbler.setSongCover(coverContext, author.did, track.title, track.artist, jpeg)
            }
            com.mediaviewer.ui.compat.Toast.makeText(
                coverContext, problem ?: "Cover updated for \"${track.title}\"", com.mediaviewer.ui.compat.Toast.LENGTH_LONG
            ).show()
        }
    }
    val isSupporter = com.mediaviewer.util.StellarSupporters.isSupporter(author.did)
    // (A profile's posts can be picked — see PostSelection.)
    CompositionLocalProvider(LocalHateFunBlurNsfw provides hateFunBlurNsfw, LocalPostSelectable provides (edit == null), LocalPageEdited provides (edit != null), LocalFlightPage provides StackFlight.PROFILE) {
    Box(Modifier.fillMaxSize().onGloballyPositioned { edit?.linkDrag?.rootOrigin = it.positionInRoot() }) {
    // Item 19: the whole page blurs behind the edit popup.
    Box(Modifier.fillMaxSize().pageBlur(if (editingProfile || edit?.popupOpen == true) 18.dp else if (viewingAvatar || viewingBanner) 26.dp else 0.dp)) {
        // Bug fix: this recording box must wrap *only* the scrollable
        // content (the LazyColumn) — not the interaction bar or anything
        // else on this page that itself reads [backdrop] to render. The
        // very first version of this wrapped the entire page, which made
        // recording it also draw (and thus re-enter/read) the interaction
        // bar's own LiquidGlassSurface mid-recording — a circular draw
        // that crashed on every profile open. TitleDetailOverlay's own
        // bottom-bar backdrop (its "fixed background" Box, further down in
        // this file) avoids exactly this by keeping its recorded box
        // scoped to just the banner, not the whole page; this keeps the
        // same separation while still recording the *real* scrolled
        // content instead of a fixed banner, since nothing that reads
        // [backdrop] lives inside this particular Box.
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { backdropOrigin = it.positionInRoot() }
                .drawWithContent {
                    if (liquidGlass && LiteGlass.LIVE) backdropLayer.record { this@drawWithContent.drawContent() }
                    drawContent()
                }
                // Pinch-out detection: watched passively (PointerEventPass.Initial,
                // never consumed) purely to peek at 2-finger spread without
                // interfering with the LazyColumn's own single-finger scroll
                // handling below. One-shot per gesture, same "compare against the
                // spread when the 2nd finger first touched down" approach as the
                // pager's existing pinch gestures in MainFeedScreen.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        var startDist = -1f
                        var fired = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size < 2 || PostSelection.dragging) {
                                if (pressed.isEmpty()) break
                                startDist = -1f; fired = false
                                continue
                            }
                            val dist = (pressed[0].position - pressed[1].position).getDistance()
                            if (startDist < 0f) {
                                startDist = dist
                            } else if (!fired && dist / startDist > 1.4f) {
                                fired = true
                                // Bug fix: capture scroll position before hiding.
                                onSaveScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                                onPinchOut()
                            }
                        }
                    }
                }
        ) {
        // Dim profile color + stars, recorded with the page so the glass
        // blurs them.
        SpaceSky(blended, Modifier.matchParentSize())
        // Landscape: the grids below get more columns as the window widens,
        // and the tabs and filters are a list down the left (see SideList).
        val wideDp = rememberLandscapeWidthDp()
        // (v4 has no side list: held sideways, the page as upright, a column in
        // the middle with handles at its sides, see CenteredTimeline.)
        val sideways = wideDp > 0 && !v4
        @Composable
        fun TabsAndFilters() {
            // Compact divider above the tab row (per feedback) — the
            // existing divider below the tabs stays where it was;
            // this just adds the matching one above so the tab strip
            // reads as its own bounded section rather than floating
            // directly under the header.
            if (!LocalSideList.current && (!v3 || v4)) HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            // Backlog lives inside Reviews now (the pill on its filter row):
            // one Reviews tab when there's either.
            val availableTabs = MainViewModel.ProfileTab.entries.filter { it in state.availableTabs }.let { tabs ->
                if (MainViewModel.ProfileTab.REVIEWS in tabs) tabs - MainViewModel.ProfileTab.BACKLOG else tabs
            }
            val subFilterTabState = state.tabStates[state.selectedTab]
            // Item (this session): the icon-only tab row is disabled
            // (see classicProfileTabRow's doc comment above) — the
            // classic branch always runs now. The `else` branch
            // below (ProfileIconTabRow) is unreachable but left in
            // place in case this is revisited.
            if (true) {
                // ── Classic layout: text-label tab row, then a
                // second half-height row of text-label sub-filter
                // pills underneath. Kept as an opt-in fallback
                // (Settings → Classic Profile Tabs) for anyone who
                // preferred it to the new icon row below.
                // (v3: only the filters of the stack that's open.)
                if (!v3 || v4) Box(Modifier.fillMaxWidth().tipAnchor("profile.tabs").offWhileEdited(edit != null)) {
                ProfileTabsRow(
                    tabs = availableTabs,
                    selected = if (state.selectedTab == MainViewModel.ProfileTab.BACKLOG && MainViewModel.ProfileTab.BACKLOG !in availableTabs)
                        MainViewModel.ProfileTab.REVIEWS else state.selectedTab,
                    liquidGlass = liquidGlass, tint = blended, onSelect = onSelectTab,
                    reviewsHaveBacklog = MainViewModel.ProfileTab.REVIEWS in state.availableTabs && MainViewModel.ProfileTab.BACKLOG in state.availableTabs,
                    backlogSelected = state.selectedTab == MainViewModel.ProfileTab.BACKLOG
                )
                }
                // (Side list: a line in the profile's color between the tabs and the filters.)
                if (v3 && !v4) Unit
                // (v4: the filters right under the tabs, 1dp apart as they are.)
                else if (LocalSideList.current) { if (v4) Spacer(Modifier.height(sideListGap())) else SideListDivider(blended) }
                else HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                // Feature request #7: a pill only shows up once
                // there's at least one loaded item it would actually
                // match. The currently-selected option always stays
                // visible even at zero matches, so picking a filter
                // can't make its own pill disappear out from under
                // the selection.
                Box(Modifier.fillMaxWidth().tipAnchor("profile.kinds").offWhileEdited(edit != null)) {
                when (state.selectedTab) {
                    MainViewModel.ProfileTab.POSTS -> {
                        val loadedPosts = subFilterTabState?.items ?: emptyList()
                        // Fix (per feedback): union the remembered
                        // subtab set so the strip renders instantly
                        // from memory, reconciling once fresh data
                        // arrives.
                        val remembered = state.seededSubtabs[MainViewModel.ProfileTab.POSTS] ?: emptySet()
                        // Every post type is always offered; an empty one
                        // looks further down the profile (see
                        // emptyAfterFilterLoadMore).
                        PostKindRowWithFacets(
                            postKindFilter, liquidGlass, blended, onSelectPostKindFilter,
                            home = homeAvailable, homeOn = homeShowing,
                            onHome = { ProfileHomeTab.showing[author.did] = it },
                            customizing = if (isOwn && homeAvailable) ProfileHomeTab.customizing[author.did] == true else null,
                            onCustomize = { ProfileHomeTab.customizing[author.did] = it },
                            sort = if (!v3) null else sortMenu(PROFILE_SORTS, state.postSort) { i ->
                                onSetProfileSort(i)
                                coroutineScope.launch { listState.scrollToItem(0) }
                            }
                        )
                    }
                    // Feature request #5: Reposts/Likes now use the
                    // exact same PostKindFilter sub-tabs as Posts
                    // (All/Images/Text Posts/Horizontal Videos/
                    // Vertical Videos), routed to the same
                    // per-filter layouts below — see
                    // profileResultsContent's REPOSTS/LIKES branch.
                    MainViewModel.ProfileTab.REPOSTS, MainViewModel.ProfileTab.LIKES -> {
                        val loadedItems = subFilterTabState?.items ?: emptyList()
                        // Fix (per feedback): same remembered-subtab
                        // union as Posts — per tab (this branch
                        // covers both Reposts and Likes, keyed by
                        // whichever is selected).
                        val remembered = state.seededSubtabs[state.selectedTab] ?: emptySet()
                        PostKindRowWithFacets(postKindFilter, liquidGlass, blended, onSelectPostKindFilter)
                    }
                    MainViewModel.ProfileTab.REVIEWS -> {
                        val loadedReviews = subFilterTabState?.reviews ?: emptyList()
                        // Fix (per feedback): remembered-subtab union.
                        val remembered = state.seededSubtabs[MainViewModel.ProfileTab.REVIEWS] ?: emptySet()
                        val visibleReviewFilters = ReviewKindFilter.entries.filter {
                            it == reviewKindFilter || it.name in remembered || loadedReviews.any { r -> it.matchesReview(r) }
                        }
                        ProfileSubFilterRow(
                            options = visibleReviewFilters, selected = reviewKindFilter,
                            liquidGlass = liquidGlass, tint = blended, labelOf = { it.label() },
                            onSelect = onSelectReviewKindFilter,
                            // (Landscape: it's the Reviews button's own end instead.)
                            trailing = if ((!v3 || v4) && MainViewModel.ProfileTab.BACKLOG in state.availableTabs && !LocalSideList.current) ({
                                FacetPill(listOf("Reviews", "Backlog"), 0, liquidGlass, blended) { if (it == 1) onSelectTab(MainViewModel.ProfileTab.BACKLOG) }
                            }) else null
                        )
                    }
                    MainViewModel.ProfileTab.BACKLOG -> {
                        val loadedBacklog = subFilterTabState?.backlog ?: emptyList()
                        // Fix (per feedback): remembered-subtab union.
                        val remembered = state.seededSubtabs[MainViewModel.ProfileTab.BACKLOG] ?: emptySet()
                        val visibleBacklogFilters = ReviewKindFilter.entries.filter {
                            it == reviewKindFilter || it.name in remembered || loadedBacklog.any { b -> it.matchesBacklog(b) }
                        }
                        ProfileSubFilterRow(
                            options = visibleBacklogFilters, selected = reviewKindFilter,
                            liquidGlass = liquidGlass, tint = blended, labelOf = { it.label() },
                            onSelect = onSelectReviewKindFilter,
                            trailing = if ((!v3 || v4) && MainViewModel.ProfileTab.REVIEWS in state.availableTabs && !LocalSideList.current) ({
                                FacetPill(listOf("Reviews", "Backlog"), 1, liquidGlass, blended) { if (it == 0) onSelectTab(MainViewModel.ProfileTab.REVIEWS) }
                            }) else null
                        )
                    }
                    MainViewModel.ProfileTab.MUSIC_HISTORY -> {
                        // "Recent", then one "Top <year>" per year
                        // with any history (appear as they load).
                        ProfileSubFilterRow(
                            options = listOf(0) + state.musicYears, selected = state.musicYear,
                            liquidGlass = liquidGlass, tint = blended,
                            labelOf = { if (it == 0) "Recent" else "Top $it" },
                            onSelect = onSelectMusicYear
                        )
                    }
                    MainViewModel.ProfileTab.LISTS_FEEDS -> {
                        // "All", then one per kind.
                        val options = listOf("all") + com.mediaviewer.model.ProfileListKind.entries.map { it.name }
                        ProfileSubFilterRow(
                            options = options,
                            selected = state.listKindFilter?.name ?: "all",
                            liquidGlass = liquidGlass, tint = blended,
                            labelOf = { key ->
                                when (key) {
                                    "all" -> "All"
                                    else -> com.mediaviewer.model.ProfileListKind.valueOf(key).label
                                }
                            },
                            onSelect = { key ->
                                onSelectProfileListKind(com.mediaviewer.model.ProfileListKind.entries.firstOrNull { it.name == key })
                            }
                        )
                    }
                    else -> {}
                }
                }
            } else {
                // ── New default layout: one row, icons only, two
                // independently-scrolling halves — see
                // ProfileIconTabRow's own doc comment.
                // Fix (per feedback): the unreachable icon row gets the
                // same remembered-subtab unions as the classic
                // strips above, so it stays correct if revisited.
                val rememberedPost = state.seededSubtabs[state.selectedTab] ?: emptySet()
                val rememberedReviews = state.seededSubtabs[MainViewModel.ProfileTab.REVIEWS] ?: emptySet()
                val rememberedBacklog = state.seededSubtabs[MainViewModel.ProfileTab.BACKLOG] ?: emptySet()
                ProfileIconTabRow(
                    tabs = availableTabs, selectedTab = state.selectedTab, onSelectTab = onSelectTab,
                    liquidGlass = liquidGlass, tint = blended,
                    postKindFilter = postKindFilter, onSelectPostKindFilter = onSelectPostKindFilter,
                    visiblePostFilters = PostKindFilter.entries,
                    mediaKindFilter = mediaKindFilter, onSelectMediaKindFilter = { mediaKindFilter = it },
                    visibleMediaFilters = MediaKindFilter.entries.filter {
                        it == mediaKindFilter || (subFilterTabState?.items ?: emptyList()).any { item -> it.matches(item) }
                    },
                    reviewKindFilter = reviewKindFilter, onSelectReviewKindFilter = onSelectReviewKindFilter,
                    visibleReviewFilters = ReviewKindFilter.entries.filter {
                        it == reviewKindFilter || it.name in rememberedReviews || (subFilterTabState?.reviews ?: emptyList()).any { r -> it.matchesReview(r) }
                    },
                    visibleBacklogFilters = ReviewKindFilter.entries.filter {
                        it == reviewKindFilter || it.name in rememberedBacklog || (subFilterTabState?.backlog ?: emptyList()).any { b -> it.matchesBacklog(b) }
                    }
                )
            }
        }
        // [stacks]: v3's page of stacks. Otherwise it's the tabs' page, or
        // (v3) the open stack's, which has a title where the profile was.
        @Composable
        fun Header() {
                ProfileHeaderSection(
                    author = author,
                    profile = profile,
                    loadingProfile = state.loadingProfile,
                    liquidGlass = liquidGlass,
                    bannerColor = bannerColor,
                    avatarColor = avatarColor,
                    isOwnProfile = selfDid.isNotBlank() && author.did == selfDid,
                    linkColor = blended,
                    onToggleFollow = onToggleFollow,
                    onClose = onClose,
                    nowPlaying = state.nowPlaying,
                    onEditProfile = { editingProfile = true },
                    isSupporter = isSupporter,
                    onOpenSupportPage = onOpenSupportPage,
                    onOpenMention = onOpenMention,
                    onResolveActor = onResolveActor,
                    onOpenStatus = { editingStatus = true },
                    onOpenAvatar = { if (author.avatarUrl != null) viewingAvatar = true },
                    onOpenBanner = {
                        if (profile?.bannerUrl != null || com.mediaviewer.util.ProfileStyles.of(author.did)?.bannerVideo != null) viewingBanner = true
                    },
                    onShowLinkPreview = { linkPreview = it },
                    // (Edited, it's always the one that has everything to edit.)
                    layout = if (edit != null) 4 else com.mediaviewer.util.UiToggles.profileLayout,
                    edit = edit, justSaved = justSaved
                )
        }
        @Composable
        fun Page(stacks: Boolean) {
        val sideList = sideways && !stacks
        // v3, on its side: who it is at the left, the stacks at the right.
        val split = sideways && stacks
        val rememberedSide = rememberSideListWidth()
        MaybeCentered(v4 && wideDp > 0, blended) {
        Row(Modifier.fillMaxSize().then(if (v3) Modifier.pullRefresh(pull).pulledDown(pull) else Modifier)) {
        if (sideList) LandscapeSideList(
            tint = blended, liquidGlass = liquidGlass, backLabel = "Back", onBack = { if (v3 && !v4) onOpenStack(null) else onClose() },
            // (v4, your own: its Edit is there, fixed, not a Back.)
            back = !(v4 && selfDid.isNotBlank() && author.did == selfDid),
            footer = {
                // (Home up: its rows scale smoothly, like the Hub's, with
                // their own size — not a count of grid columns.)
                if (homeShowing) HomeSizeSlider(blended)
                else GridSizeSlider(blended, cards = state.selectedTab.usesCardGrid())
            }
        ) { TabsAndFilters() }
        if (split) LazyColumn(Modifier.width(rememberSideListWidth()).fillMaxHeight().then(if (edit != null) Modifier.imePadding() else Modifier), state = headState) {
            item { ProfileSideScale { Header() } }
        }
        if (sideList || split) SideListEdge(blended)
        val board = rememberStackBoard(stacksState)
        val shownItems = state.tabStates[state.selectedTab]?.items
        val dragSelect = rememberDragSelect(listState, remember(shownItems, postKindFilter) { shownItems.orEmpty().filter { postKindFilter.matches(it) } })
        CompositionLocalProvider(LocalStackBoard provides board, LocalDragSelect provides (if (stacks) null else dragSelect)) { LazyColumn(
            state = if (stacks) stacksState else listState,
            // Bug fix (per feedback): the last item in a tab (e.g. the
            // bottom-most Blogs card) used to end flush with the very
            // bottom of the screen, so on gesture-nav devices it sat
            // partly hidden under the gesture bar with nothing but its own
            // padding between them. A little reserved space at the end of
            // the scroll content — the actual navigation-bar/gesture-bar
            // inset, plus a small fixed buffer so it's not flush even
            // against that — keeps the last item fully visible and clear
            // of it once scrolled all the way down.
            // Item 22: the notch-row gap above the banner is CONTENT padding,
            // not layout padding — so it's there at rest, but once you scroll
            // the banner slides up behind the notch and off the top instead
            // of being cut off at the gap's edge.
            // (Profile Layouts 2 and 3: no gap — the banner runs up to the
            // screen's top edge, behind the camera.)
            contentPadding = PaddingValues(
                top = if (com.mediaviewer.util.UiToggles.profileLayout == 1 || (v3 && !v4 && !stacks) || split) rememberTopCutoutClearance() else 0.dp,
                bottom = WindowInsets.navBarSpace.asPaddingValues().calculateBottomPadding() + barRoom(16.dp + 76.dp)
            ),
            // (Edited: what's being typed stays above the keyboard.)
            modifier = Modifier.weight(1f).fillMaxHeight().then(if (profileScrollHide != null) Modifier.nestedScroll(profileScrollHide) else Modifier).then(if (stacks) Modifier else Modifier.dragSelects(dragSelect)).then(if (edit != null) Modifier.imePadding() else Modifier).then(
                // (Your profile being edited: its stacks can be dragged about.)
                if (stacks && isOwn && edit != null) Modifier.dragSort(
                    board.sort, canMove = { it in board.shown }, onMove = board::move,
                    onDone = { board.dragged?.let(board.save); board.dragged = null }
                ) else Modifier
            )
        ) {
            if (v3 && !v4 && !stacks) item(key = "profile_header") {
                // (Level with the fixed Back button.)
                Box(
                    Modifier.fillMaxWidth().padding(top = profileFixedRowGap(com.mediaviewer.util.UiToggles.profileLayout), bottom = 8.dp).height(BACK_BUBBLE_SIZE),
                    contentAlignment = Alignment.Center
                ) {
                    Text(state.selectedTab.label(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            } else if (!split) item(key = "profile_header") {
                Header()
            }

            // (Landscape: these are in the side list instead.)
            if (!sideways && !stacks) item(key = "profile_tabs") {
                Column { TabsAndFilters() }
            }

            if (stacks) {
                profileHomeRows(
                    did = author.did, feeds = homeFeeds, own = isOwn, rows = feedRows,
                    liquidGlass = liquidGlass, tint = blended,
                    onOpenPost = { key, i -> if (!PostSelection.active) feedRows[key]?.posts?.let { if (i in it.indices) onTapItem(it, i) } },
                    onSeeAll = { key -> LocalOverlays.openHomeRowExplore?.invoke(key) },
                    rowScaled = sideways,
                    columns = if (split) ((wideDp.dp - rememberedSide) / 150.dp).toInt().coerceIn(2, 6) else 2,
                    kinds = profileKindStacks(state, liquidGlass, blended, { it.label() }, { onOpenStack(it) }),
                    editing = isOwn && edit != null
                )
                return@LazyColumn
            }

            // Home (see ProfileHome): its feed rows in place of the posts.
            if (homeShowing) {
                profileHomeRows(
                    did = author.did, feeds = homeFeeds, own = isOwn, rows = feedRows,
                    liquidGlass = liquidGlass, tint = blended,
                    onOpenPost = { key, i -> if (!PostSelection.active) feedRows[key]?.posts?.let { if (i in it.indices) onTapItem(it, i) } },
                    onSeeAll = { key -> LocalOverlays.openHomeRowExplore?.invoke(key) },
                    rowScaled = sideways
                )
            } else profileResultsContent(
                state = state,
                liquidGlass = liquidGlass,
                mediaKindFilter = mediaKindFilter,
                postKindFilter = postKindFilter,
                reviewKindFilter = reviewKindFilter,
                profileTint = blended,
                // Pressing and holding a listen offers to delete it — on
                // your own profile only, since it's your own repo's record.
                onLongPressTrack = if (selfDid.isNotBlank() && author.did == selfDid) { track -> pendingScrobbleDelete = track } else null,
                // Double-tapping a cover picks a new one for that song.
                onDoubleTapCover = if (selfDid.isNotBlank() && author.did == selfDid) { track ->
                    coverTarget = track
                    coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } else null,
                onLoadMore = onLoadMore,
                // Bug fix: capture scroll position before this profile gets
                // hidden behind the post that's about to open — see
                // onSaveScroll's doc comment above.
                onTapItem = { list, index ->
                    // (Being edited: its posts are out of reach.)
                    if (edit != null) Unit
                    // (Picking posts: a tap anywhere else on a tile picks it too.)
                    else if (PostSelection.active) list.getOrNull(index)?.let { PostSelection.toggle(it) }
                    else {
                        onSaveScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                        onTapItem(list, index)
                    }
                },
                onSeedSubImageIndex = onSeedSubImageIndex,
                onOpenBlog = onOpenBlog,
                onOpenReview = onOpenReview,
                onOpenTitle = onOpenTitle,
                gridModeFor = { filter -> gridModeFor(state.selectedTab, filter) },
                roundedGridTiles = roundedGridTiles,
                savedFeedUris = savedFeedUris,
                listActions = listActions,
                onOpenListEntry = { entry ->
                    // A feed takes over the screen: remember where this was.
                    if (entry.kind == com.mediaviewer.model.ProfileListKind.FEED) {
                        onSaveScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                    }
                    onOpenListEntry(entry)
                },
                onListEntryAction = { entry ->
                    when (entry.kind) {
                        // Following or blocking a whole list asks first.
                        com.mediaviewer.model.ProfileListKind.STARTER_PACK -> pendingListAction = entry
                        com.mediaviewer.model.ProfileListKind.MOD_LIST ->
                            if (entry.blockUri == null) pendingListAction = entry else onListEntryAction(entry)
                        else -> onListEntryAction(entry)
                    }
                },
                wideDp = wideDp
            )
        } }
        } // Row (side list + page)
        }
        }
        if (v3 && !v4) PullRefreshMark(pull, Modifier.align(Alignment.TopCenter))
        if (!v3 || v4) Page(false)
        // (A stack's page is just there, like a playlist's.)
        else Page(stacks = !stackOpen)
        // (v4: in front of the page, which would cover it.)
        if (v4) PullRefreshMark(pull, Modifier.align(Alignment.TopCenter).zIndex(10f))
        } // close the backdrop-recording Box (LazyColumn only) — see its own doc comment above

        if (!state.loadingProfile && profile == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Couldn't load this profile", color = DimGray, fontSize = 13.sp)
            }
        }

        // Adjustment #2: profile page interaction bar — Grid/Add To/
        // Bluesky/DM, fixed to the bottom (same "reserve extra bottom
        // content padding above" pattern as TitleDetailOverlay's own bottom
        // bar). Hidden while loading (no profile yet to act on).
        // Also shown once loading has *failed* (no profile, not loading) so
        // the Refresh button is there exactly when it's needed most.
        // The bar's "More" (Report / Block) — open state, and where the
        // bar's pill sits so the stack can line up with its right edge.
        var profileMoreOpen by remember(author.did) { mutableStateOf(false) }
        // Entering selection closes the profile's own More menu, so the
        // two More stacks never overlap; leaving selection already
        // closes the selection menu (see PostSelection.clear/toggle).
        LaunchedEffect(PostSelection.active) { if (PostSelection.active) profileMoreOpen = false }
        var profilePillBounds by remember { mutableStateOf<Pair<Offset, IntSize>?>(null) }
        var profileMoreBounds by remember { mutableStateOf<Pair<Offset, IntSize>?>(null) }
        var profileRootOrigin by remember { mutableStateOf<Offset?>(null) }
        var profileSortOpen by remember(author.did) { mutableStateOf(false) }
        var profileSortBounds by remember { mutableStateOf<Pair<Offset, IntSize>?>(null) }
        val canMessage = selfDid.isNotBlank() && author.did != selfDid && profile != null && !profile.blockedEitherWay && (
            author.did in existingDmDids || when (profile.chatAllowIncoming) {
                "all" -> true
                "none" -> false
                else -> profile.followedByMe
            }
        )
        // v3: what the bar and its More had is in the menu.
        if (com.mediaviewer.util.UiToggles.v3Ui && author.did != selfDid) {
            fun pick(then: () -> Unit): () -> Unit = { LocalOverlays.profileMenuOpen = false; then() }
            val rows = buildList {
                if (canMessage) {
                    add(ProfileMenuRow("Message", Icons.Filled.Chat, onPick = pick { onOpenDm(author) }))
                    add(ProfileMenuRow("New Group Chat", Icons.Filled.GroupAdd, onPick = pick { onNewGroupWith(author) }))
                }
                if (selfDid.isNotBlank()) {
                    add(ProfileMenuRow("Add To", Icons.Filled.PlaylistAdd, onPick = pick { onOpenAddTo(author.did) }))
                    add(ProfileMenuRow("Share profile", Icons.Filled.Send, onPick = pick { onShareProfile(author) }))
                }
                // (A page, so it slides in over the menu.)
                add(ProfileMenuRow("QR Code", Icons.Filled.QrCode2) { onOpenQr(author, profile?.bannerUrl) })
                add(ProfileMenuRow("Profile Note", Icons.Filled.StickyNote2, onPick = pick { LocalOverlays.profileNoteFor = author }))
                add(ProfileMenuRow("View on Bluesky", mark = { m -> BlueskyLogoIcon(m, tint = Color.White) }, onPick = pick { uriHandler.openUri("https://bsky.app/profile/${author.handle}") }))
                add(ProfileMenuRow("View on PDSls", Icons.Filled.Storage, onPick = pick { uriHandler.openUri("https://pdsls.dev/at/${author.did}") }))
                if (selfDid.isNotBlank()) {
                    add(ProfileMenuRow("Report", Icons.Filled.Flag, onPick = pick { onReportAccount(author) }))
                    add(ProfileMenuRow(if (isBlocking) "Unblock" else "Block", Icons.Filled.Block, onPick = pick { onToggleBlock(author) }))
                }
                // (A page as well.)
                if (com.mediaviewer.util.Moderation.staff) add(ProfileMenuRow("Moderate", Icons.Filled.Shield) { ModPages.go(ModPage.Act(author, emptyList(), null), fromMenu = true) })
            }
            androidx.compose.runtime.SideEffect { if (!state.hidden) LocalOverlays.othersMenu = blended to rows }
        }
        // (Picking posts: the same bar shows selection's buttons.)
        if ((profile != null || !state.loadingProfile) && !editingStatus) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = if (configuration.width > configuration.height) rememberSideListWidth() else 0.dp).windowInsetsPadding(WindowInsets.navBarSpace)) {
                ProfileInteractionBar(
                    liquidGlass = liquidGlass, tint = blended, backdrop = backdrop,
                    refreshing = state.refreshing, animateRefresh = !reducedAnimations, onRefresh = onRefresh,
                    gridMode = effectiveGridMode(postKindFilter, gridModeFor(state.selectedTab, postKindFilter), configuration.width > configuration.height),
                    gridCyclesListLayout = postKindFilter.isListKind(),
                    showGrid = state.selectedTab in setOf(MainViewModel.ProfileTab.POSTS, MainViewModel.ProfileTab.REPOSTS, MainViewModel.ProfileTab.LIKES) &&
                        (postKindFilter.isMasonryKind() || postKindFilter.isListKind()),
                    // Anyone Bluesky lets you message: their "who can
                    // message me" setting is "everyone", or "people I
                    // follow" and they follow you — or you already have a
                    // chat with them.
                    showDm = canMessage,
                    onGrid = { onGridButtonTap() },
                    onAddTo = { onOpenAddTo(author.did) },
                    onDm = { onOpenDm(author) },
                    onDmLongPress = { onNewGroupWith(author) },
                    // Share (after DM): the same "Share with" popup as posts.
                    showShare = selfDid.isNotBlank(),
                    onShare = { onShareProfile(author) },
                    // QR code, then More (Bluesky link / Report / Block).
                    showBlock = true,
                    isBlocking = isBlocking,
                    sortOpen = profileSortOpen,
                    sortActive = state.postSort != 4,
                    onToggleSort = { profileSortOpen = !profileSortOpen; profileMoreOpen = false },
                    onSortBounds = { origin, size -> profileSortBounds = origin to size },
                    moreOpen = profileMoreOpen,
                    onToggleMore = { profileMoreOpen = !profileMoreOpen; profileSortOpen = false },
                    onPillBounds = { origin, size -> profilePillBounds = origin to size },
                    onMoreBounds = { origin, size -> profileMoreBounds = origin to size },
                    onArchived = if (com.mediaviewer.util.UiToggles.v3Ui && selfDid.isNotBlank() && author.did == selfDid) ({
                        if (com.mediaviewer.util.Supporter.active) LocalOverlays.openArchive?.invoke()
                        else com.mediaviewer.util.Supporter.openPage()
                    }) else null
                )
                // Own profile only: the Hub's posting plus button, far
                // right in this same row but its own standalone bubble,
                // not part of the interaction bar. Same button as the Hub's:
                // the bar's own height for size, and this page's live
                // backdrop (the Hub passes its own) so the glass renders
                // the same instead of a solid tint fill. Mirrored far
                // left: the launchpad's Archived button, same bubble,
                // same Inventory2 icon, same page, same supporter gating
                // as the launchpad tile.
                // (v3: Archived is in the bar, and Create is in the dock.)
                if (!com.mediaviewer.util.UiToggles.v3Ui && selfDid.isNotBlank() && author.did == selfDid && !PostSelection.active) {
                    Box(Modifier.align(Alignment.CenterStart).padding(start = 16.dp)) {
                        HubUploadBubble(
                            liquidGlass = liquidGlass, tint = blended,
                            size = if (liquidGlass) 44.dp else 36.dp, backdrop = backdrop,
                            icon = Icons.Default.Inventory2, iconDescription = "Archived",
                            onClick = {
                                if (com.mediaviewer.util.Supporter.active) LocalOverlays.openArchive?.invoke()
                                else com.mediaviewer.util.Supporter.openPage()
                            }
                        )
                    }
                    Box(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp)) {
                        HubUploadBubble(
                            liquidGlass = liquidGlass, tint = blended,
                            size = if (liquidGlass) 44.dp else 36.dp, backdrop = backdrop,
                            onOpenComposePost = onOpenComposePost
                        )
                    }
                }
            }
            // More: Bluesky link on top, then Report and Block (not on your
            // own profile) — round glass bubbles popping up off the button,
            // drawn over the audio visualizer.
            val pill = profilePillBounds
            val more = profileMoreBounds
            // (v2's: v3 has no bar for it to come out of, and keeping its place
            // built the whole page again in every frame of a slide.)
            if (!com.mediaviewer.util.UiToggles.v3Ui) Box(Modifier.fillMaxSize().onGloballyPositioned { profileRootOrigin = it.positionInRoot() }) {
                val rootOrigin = profileRootOrigin
                if (pill != null && more != null && rootOrigin != null) {
                    val isOwn = selfDid.isNotBlank() && author.did == selfDid
                    BubbleActionStack(
                        visible = profileMoreOpen,
                        anchorOriginRoot = Offset(more.first.x, pill.first.y),
                        anchorSize = more.second,
                        containerRootOrigin = rootOrigin,
                        actions = buildList {
                            // Profile Note (supporters): a private note about
                            // this profile, kept on this device. Pink for
                            // everyone else — tapping it opens the Support page.
                            val supporter = com.mediaviewer.util.Supporter.active
                            add(BubbleAction(
                                "Profile Note",
                                iconContent = { m, c ->
                                    Icon(Icons.Filled.StickyNote2, contentDescription = "Profile Note", tint = c, modifier = m.supporterShine(!supporter))
                                }
                            ) {
                                if (supporter) LocalOverlays.profileNoteFor = author else com.mediaviewer.util.Supporter.openPage()
                            })
                            add(BubbleAction("QR Code", icon = Icons.Filled.QrCode2) { onOpenQr(author, profile?.bannerUrl) })
                            add(BubbleAction("View on Bluesky", iconContent = { m, c -> BlueskyLogoIcon(m, tint = c) }) {
                                uriHandler.openUri("https://bsky.app/profile/${author.handle}")
                            })
                            if (!isOwn && selfDid.isNotBlank()) {
                                add(BubbleAction("Report", icon = Icons.Filled.Flag) { onReportAccount(author) })
                                add(BubbleAction(
                                    if (isBlocking) "Unblock" else "Block", icon = Icons.Filled.Block,
                                    iconTint = if (isBlocking) Color(0xFFFF6B6B) else null
                                ) { onToggleBlock(author) })
                            }
                            // PDSls: this account's repo in the PDSls browser.
                            add(BubbleAction(
                                "PDSls",
                                iconContent = { m, c ->
                                    Box(m, contentAlignment = Alignment.Center) {
                                        Text(
                                            "PDSls", color = c, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                            maxLines = 1, softWrap = false,
                                            modifier = Modifier.wrapContentSize(unbounded = true)
                                        )
                                    }
                                }
                            ) { uriHandler.openUri("https://pdsls.dev/at/${author.did}") })
                        },
                        liquidGlass = liquidGlass, tint = blended, backdrop = backdrop,
                        onDismissRequest = { profileMoreOpen = false },
                        gapAboveAnchor = 10.dp
                    )
                }
                // Sort: the Posts tab's order — most liked, reposted,
                // saved, commented, or newest (Bluesky's own order, the
                // default) — top to bottom, the chosen one lit.
                val sortAt = profileSortBounds
                if (pill != null && sortAt != null && rootOrigin != null) {
                    val accent = vividAccent(blended)
                    val options = PROFILE_SORTS
                    BubbleActionStack(
                        visible = profileSortOpen,
                        anchorOriginRoot = Offset(sortAt.first.x, pill.first.y),
                        anchorSize = sortAt.second,
                        containerRootOrigin = rootOrigin,
                        actions = sortMenuOrder(options).map { i ->
                            val (label, icon) = options[i]
                            BubbleAction(label, icon = icon, iconTint = if (i == state.postSort) accent else null) {
                                if (i != state.postSort) {
                                    onSetProfileSort(i)
                                    coroutineScope.launch { listState.scrollToItem(0) }
                                }
                            }
                        },
                        liquidGlass = liquidGlass, tint = blended, backdrop = backdrop,
                        onDismissRequest = { profileSortOpen = false },
                        gapAboveAnchor = 10.dp
                    )
                }
            }
        }

        // They've blocked you: a status bubble just under the camera notch,
        // there straight away (no animation) for as long as the page is open.
        if (profile?.blocksYou == true) {
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = rememberTopCutoutClearance() + 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(1.dp, shade(blended, Color.White, 0.3f, 0.7f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("This user has you blocked", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // (Old black full-screen loading cover + CircularProgressIndicator
        // removed here — see the comment near this composable's top; the
        // app-level pixel transition now owns this loading window.)

        // ── Scroll-to-top bubble — appears once scrolled past the tabs ──
        // (Level with the fixed Back / Follow row: its touch area is bigger
        // than the bubble, so it starts that much higher. The tagging status
        // sits there too while it shows, so it moves down under it — by the
        // pill's measured height, not a hardcoded guess: a taller pill
        // (bigger system font) used to let the arrow creep onto it.)
        var tagStatusHeightPx by remember { mutableStateOf(0) }
        val statusPush by androidx.compose.animation.core.animateDpAsState(
            if (LocalOverlays.taggingStatusLabel != null) {
                if (tagStatusHeightPx > 0) with(density) { tagStatusHeightPx.toDp() } + 10.dp else 38.dp
            } else 0.dp, label = "topArrowUnderStatus"
        )
        // (v4: Back, Jump to top and the rest of that row go while it's
        // scrolled down, and come back scrolling up.)
        // (v4: they follow the list's scrolling away and back: see ScrollHide.
        // Not while it's edited or posts are being picked.)
        val fixedShown = true
        val hideFixed = profileScrollHide.takeUnless { edit != null || PostSelection.active }
        RecomposesAlone {
            // (Read here only: read where the page is put together, the whole page
            // was put together again as the list went past its tabs, and it stuttered.)
            AnimatedVisibility(
                visible = pastTabs && (!v3 || stackOpen || v4) && fixedShown,
                modifier = Modifier
                    .align(Alignment.TopCenter).hiddenBy(hideFixed)
                    .padding(top = rememberTopCutoutClearance())
                    .offset(y = profileFixedRowGap(com.mediaviewer.util.UiToggles.profileLayout) - SCROLL_TOP_HIT_EXTRA + statusPush),
                enter = fadeIn(tween(if (reducedAnimations) 0 else 180)) + scaleIn(com.mediaviewer.ui.theme.motion(), initialScale = 0.8f),
                exit = fadeOut(tween(if (reducedAnimations) 0 else 180)) + scaleOut(com.mediaviewer.ui.theme.motion(), targetScale = 0.8f)
            ) {
                ScrollToTopBubble(liquidGlass = liquidGlass, tint = blended, backdrop = backdrop) {
                    coroutineScope.launch {
                        if (reducedAnimations) listState.scrollToItem(0) else listState.animateScrollToItem(0)
                    }
                }
            }
        }

        // v4, someone else's profile: Back at the top left with Jump to top,
        // once the page's own Back has scrolled away with it, as a feed has.
        val ownPage = selfDid.isNotBlank() && author.did == selfDid
        RecomposesAlone {
            AnimatedVisibility(
                visible = v4 && !ownPage && pastTabs && edit == null && !PostSelection.active && fixedShown,
                modifier = Modifier.align(Alignment.TopStart).hiddenBy(hideFixed)
                    .padding(top = rememberTopCutoutClearance(), start = 12.dp)
                    .offset(y = profileFixedRowGap(com.mediaviewer.util.UiToggles.profileLayout)),
                enter = fadeIn(tween(if (reducedAnimations) 0 else 180)) + scaleIn(com.mediaviewer.ui.theme.motion(), initialScale = 0.8f),
                exit = fadeOut(tween(if (reducedAnimations) 0 else 180)) + scaleOut(com.mediaviewer.ui.theme.motion(), targetScale = 0.8f)
            ) {
                ProfileBackBubble(liquidGlass = liquidGlass, tint = blended, backdrop = backdrop) { if (stackOpen) onOpenStack(null) else onClose() }
            }
        }

        // v4: Timeline or Media, its icon the one it's in, as a feed's is, at
        // the top right level with Jump to top, once the tabs are scrolled
        // past (what's up there then has scrolled away with the page).
        val layoutToggle = v4 && !PostSelection.active && edit == null && !rememberLandscape() &&
            state.selectedTab in listOf(MainViewModel.ProfileTab.POSTS, MainViewModel.ProfileTab.REPOSTS, MainViewModel.ProfileTab.LIKES)
        RecomposesAlone {
            // (Read here only: read where the page is put together, the whole page
            // was put together again as the list went past its tabs, and it stuttered.)
            AnimatedVisibility(
                visible = layoutToggle && pastTabs && fixedShown,
                modifier = Modifier.align(Alignment.TopEnd).hiddenBy(hideFixed).padding(top = rememberTopCutoutClearance(), end = 12.dp)
                    .offset(y = profileFixedRowGap(com.mediaviewer.util.UiToggles.profileLayout)),
                enter = fadeIn(tween(if (reducedAnimations) 0 else 180)) + scaleIn(com.mediaviewer.ui.theme.motion(), initialScale = 0.8f),
                exit = fadeOut(tween(if (reducedAnimations) 0 else 180)) + scaleOut(com.mediaviewer.ui.theme.motion(), targetScale = 0.8f)
            ) {
                val media = postKindFilter.profileParent() == PostKindFilter.MEDIA
                ProfileTextBubble(liquidGlass, blended, backdrop, if (media) "Media" else "Timeline") {
                    com.mediaviewer.util.UiToggles.updateFeedMedia(!media)
                    StackFlight.relayout(StackFlight.PROFILE) { onSelectPostKindFilter(if (media) PostKindFilter.ALL else PostKindFilter.MEDIA) }
                }
            }
        }

        // ── Back: fixed (it doesn't scroll away), the size of the scroll-to-top
        // arrow, just under the camera notch at the far left. (Landscape: the
        // side list's first row instead.)
        // Profile Layouts 2 and 3: the row sits right under the camera
        // (like the Hub's search bar), with Follow / Edit at its right.
        val fixedLandscape = rememberLandscape()
        val fixedLayout = com.mediaviewer.util.UiToggles.profileLayout
        val selecting = PostSelection.active
        val ownV3 = v3 && selfDid.isNotBlank() && author.did == selfDid
        // (v3's stacks have no side list with a Back: it's over the banner.)
        val fixedSplit = v3 && !v4 && fixedLandscape && !stackOpen
        // (v4's page is its tabs' list: that's what they leave with.)
        val topState = if (fixedSplit) headState else if (v4) listState else stacksState
        if (!fixedLandscape || fixedLayout != 1 || selecting || ownV3 || fixedSplit) {
            val layout = fixedLayout
            // v3, your own profile: Edit and the menu are part of the page.
            // They leave with it as it scrolls, fading, and come back with
            // it. (While it's edited they stay: Save has to be in reach.)
            val held by androidx.compose.animation.core.animateFloatAsState(if (edit != null) 1f else 0f, motion(), label = "editHeld")
            val leaving = Modifier.graphicsLayer {
                val gone = if (topState.firstVisibleItemIndex > 0) size.height * 4 else topState.firstVisibleItemScrollOffset.toFloat()
                translationY = -gone * (1f - held) + (if (pull.capped) 0f else pull.down.value)
                alpha = maxOf(held, 1f - gone / 72.dp.toPx()).coerceIn(0f, 1f)
            }
            val sideWidth = rememberSideListWidth()
            // (v4: these stay where they are while the page scrolls under them,
            // so their glass doesn't show it going by: the sheen alone.)
            val fixedGlass = if (com.mediaviewer.util.UiToggles.v4Ui) null else backdrop
            val fixedRow = @Composable { Row(
                (if (fixedSplit && !selecting) Modifier else Modifier.align(Alignment.TopStart)).fillMaxWidth()
                    // (v4: on every profile they're the page's, and go with it as
                    // it scrolls, not coming back till its top does.)
                    .then(if (v4) Modifier else Modifier.hiddenBy(hideFixed))
                    .then(if ((!ownV3 && !v4) || stackOpen || selecting) Modifier else leaving)
                    .padding(top = rememberTopCutoutClearance())
                    .padding(top = profileFixedRowGap(layout), start = 12.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Picking posts: Back becomes Cancel (an X), and Follow / Edit
                // becomes the count.
                if (selecting) SelectionCancelBubble(liquidGlass = liquidGlass, tint = blended, backdrop = fixedGlass)
                else if (stackOpen) { if (!fixedLandscape) ProfileBackBubble(liquidGlass = liquidGlass, tint = blended, backdrop = fixedGlass) { onOpenStack(null) } }
                // (Landscape: Back is the side list's first row.)
                // (v3, your own profile: Edit and the menu instead. The dock
                // is how you leave it, or the phone's own Back.)
                else if (ownV3) EditProfileBubble(
                    edit, liquidGlass, blended, fixedGlass,
                    // (Not before the profile is in: there'd be nothing to edit yet.)
                    onEdit = {
                        if (profile != null) {
                            edit = ProfileEdit(author, profile, com.mediaviewer.util.ProfileStyles.peek(author.did) ?: com.mediaviewer.util.ProfileStyle())
                                .also { Dock.editing = it }
                            coroutineScope.launch { topState.animateScrollToItem(0) }
                        }
                    },
                    onSave = {
                        focus.clearFocus()
                        edit?.let { e -> e.save(onSaveOwnProfile) { if (e.changed) justSaved = SavedPictures(e, author, profile); leaveEdit() } }
                    }
                )
                else if (!fixedLandscape || fixedSplit) ProfileBackBubble(liquidGlass = liquidGlass, tint = blended, backdrop = fixedGlass, onClick = onClose)
                Spacer(Modifier.weight(1f))
                if (selecting) SelectionCountBubble(liquidGlass = liquidGlass, tint = blended, backdrop = fixedGlass)
                else if (stackOpen) Unit
                else if (ownV3) androidx.compose.animation.AnimatedVisibility(
                    edit == null, enter = androidx.compose.animation.fadeIn(motion()), exit = androidx.compose.animation.fadeOut(motion())
                ) {
                    ProfileBackBubble(
                        liquidGlass = liquidGlass, tint = blended, backdrop = fixedGlass, image = Icons.Default.Menu, label = "Menu"
                    ) { LocalOverlays.profileMenuOpen = true }
                }
                // (Someone else's: Follow, and a menu too. Only Back stays put.)
                else if (v3) Row(leaving, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selfDid.isNotBlank()) {
                        val canFollow = profile?.blocksYou != true
                        val mutual = author.isFollowing && (author.isMutual || profile?.followedByMe == true)
                        Box(Modifier.tipAnchor("profile.follow").graphicsLayer { alpha = if (canFollow) 1f else 0.4f }) {
                            // (Following: its icon. Follow and Mutuals: the word.)
                            if (author.isFollowing && !mutual) ProfileBackBubble(
                                liquidGlass = liquidGlass, tint = blended, backdrop = fixedGlass,
                                image = followGlyph(true, false), label = "Unfollow"
                            ) { if (canFollow) onToggleFollow() }
                            else ProfileTextBubble(liquidGlass, blended, fixedGlass, if (mutual) "Mutuals" else "Follow") { if (canFollow) onToggleFollow() }
                        }
                    }
                    ProfileBackBubble(
                        liquidGlass = liquidGlass, tint = blended, backdrop = fixedGlass, image = Icons.Default.Menu, label = "Menu"
                    ) { LocalOverlays.profileMenuOpen = true }
                }
                else if (layout != 1) {
                    val own = selfDid.isNotBlank() && author.did == selfDid
                    if (own) {
                        EditGlassBubble(liquidGlass = liquidGlass, tint = blended, onClick = { editingProfile = true }, backdrop = backdrop)
                    } else {
                        FollowButton(
                            isFollowing = author.isFollowing, liquidGlass = liquidGlass, tint = blended, onClick = onToggleFollow,
                            backdrop = backdrop, isMutual = profile?.followedByMe == true, enabled = profile?.blocksYou != true
                        )
                    }
                }
            } }
            // (Over the banner, so the same size as what's around it.)
            if (fixedSplit && !selecting) Box(Modifier.align(Alignment.TopStart).width(sideWidth)) { ProfileSideScale(fixedRow) } else fixedRow()
        }

        // The tagging status, under the camera (between Back and Follow).
        PageTaggingStatus(
            liquidGlass = liquidGlass, tint = blended, backdrop = backdrop,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = rememberTopCutoutClearance())
                .padding(top = profileFixedRowGap(fixedLayout) + 6.dp, start = 64.dp, end = 64.dp)
                .onGloballyPositioned { tagStatusHeightPx = it.size.height }
        )

        state.openBlog?.let { blog ->
            BlogDetailOverlay(
                blog = blog, author = author, liquidGlass = liquidGlass, tint = blended,
                isOwn = selfDid.isNotBlank() && author.did == selfDid,
                onClose = onCloseBlog, onEdit = onEditBlog, onDelete = onDeleteBlog
            )
        }
        state.openReview?.let { review ->
            ReviewDetailOverlay(review = review, author = author, liquidGlass = liquidGlass, onClose = onCloseReview)
        }
        state.openTitle?.let { title ->
            // Item 12: local reviews cache filtered down to this exact
            // title — matched by imdbId when both sides have one (the
            // reliable case), falling back to a case-insensitive title
            // match otherwise (e.g. a Backlog item with no imdbId at all).
            // The review this page was opened *from* (if any — see
            // MainViewModel.openMutualReview/openProfileReview) is folded
            // in too, deduped by URI, so it's guaranteed to be present even
            // if its author isn't someone this account subscribes to.
            val titleImdb = title.id.removePrefix("imdb:").takeIf { title.id.startsWith("imdb:") }
            val v3 = com.mediaviewer.util.UiToggles.v3Ui
            val matched = if (v3) state.openTitleReviews else friendsReviews.filter { fr ->
                val r = fr.review
                (titleImdb != null && r.imdbId == titleImdb) ||
                    (titleImdb == null && r.mediaTitle.equals(title.title, ignoreCase = true))
            }
            // (v3: mutuals, then friends of friends, then everyone else; the one it
            // was opened from before them all, so it stays the one picked.)
            val withPreselected = if (v3) listOfNotNull(state.openTitlePreselectedReview) + matched.filter { it.review.uri != state.openTitlePreselectedReview?.review?.uri }
            else (state.openTitlePreselectedReview?.let { pre ->
                if (matched.any { it.review.uri == pre.review.uri }) matched else matched + pre
            } ?: matched).sortedByDescending { it.review.createdAt }

            TitleDetailOverlay(
                title = title, liquidGlass = liquidGlass, onClose = onCloseTitle,
                reviews = withPreselected, preselectedReviewUri = state.openTitlePreselectedReview?.review?.uri,
                onOpenReview = onOpenReviewCompose,
                reviewSocial = reviewSocial, onLoadReviewSocial = onLoadReviewSocial,
                onToggleReviewLike = onToggleReviewLike, onPostReviewComment = onPostReviewComment,
                selfDid = selfDid, onDeleteReview = onDeleteReview,
                backlogState = titleBacklog, onCheckBacklog = onCheckTitleBacklog, onToggleBacklog = onToggleTitleBacklog
            )
        }
    }
        // A profile opens with the effect its owner picked in Edit Profile
        // ("None" — the default — plays nothing). Only once the loading
        // screen is completely gone and the page is actually showing.
        val effectName = com.mediaviewer.util.ProfileStyles.of(author.did)?.effect
        val profileEffect = com.mediaviewer.util.ProfileStyles.effectOf(effectName)
        var confettiStarted by remember(author.did) { mutableStateOf(false) }
        // (A review or blog opened by itself isn't a visit to this profile.)
        if (profileEffect != null && !reducedAnimations && loadingScreenDone && !state.hidden && !state.loadingProfile && !state.standaloneDetail) {
            LaunchedEffect(author.did) { confettiStarted = true }
        }
        // A new effect picked (Edit Profile › Save): it plays straight away.
        var effectPlays by remember(author.did) { mutableStateOf(0) }
        var lastEffect by remember(author.did) { mutableStateOf(effectName) }
        LaunchedEffect(effectName) {
            if (effectName == lastEffect) return@LaunchedEffect
            lastEffect = effectName
            if (profileEffect != null && !reducedAnimations && !state.hidden && !state.standaloneDetail) { confettiStarted = true; effectPlays++ }
        }
        // Stays composed once started, so it plays once per visit.
        if (confettiStarted && profileEffect != null) {
            // (Hearts take this profile's own two colors.)
            val heartColors = styledProfileColors(author.did) ?: ProfileColorStore.get(author.did)
            DmEffectLayer(
                effect = profileEffect, playKey = author.did.hashCode() * 31 + effectPlays,
                colors = heartColors?.let { listOf(it.banner, it.avatar) } ?: listOf(blended),
                backdrop = backdrop
            )
        }
        pendingListAction?.let { entry ->
            val starter = entry.kind == com.mediaviewer.model.ProfileListKind.STARTER_PACK
            val n = entry.itemCount
            ConfirmPopup(
                title = if (starter) "Follow All?" else "Block All?",
                message = if (starter) "Follow ${if (n != null) "all $n accounts" else "every account"} in \"${entry.name}\"?"
                else "Block ${if (n != null) "all $n accounts" else "every account"} on \"${entry.name}\"? You can undo this here at any time.",
                confirmLabel = if (starter) "Follow All" else "Block All",
                liquidGlass = liquidGlass, tint = blended, backdrop = backdrop,
                onConfirm = { pendingListAction = null; onListEntryAction(entry) },
                onDismiss = { pendingListAction = null },
                preview = entry.avatarUrl,
                destructive = !starter
            )
        }
        pendingScrobbleDelete?.let { track ->
            ConfirmPopup(
                title = "Delete this listen?",
                message = "\"${track.title}\" by ${track.artist} will be removed from your Music History and from Rocksky. This can't be undone.",
                confirmLabel = "Delete",
                liquidGlass = liquidGlass, tint = blended, backdrop = backdrop,
                onConfirm = { pendingScrobbleDelete = null; onDeleteScrobble(track) },
                onDismiss = { pendingScrobbleDelete = null },
                preview = track.albumArtUrl
            )
        }
        // The picture or the banner, full screen (its video when it has one),
        // to zoom into and download.
        val style = com.mediaviewer.util.ProfileStyles.of(author.did)
        if (viewingAvatar) {
            val full = fullSizeProfileImage(author.avatarUrl)
            ProfileMediaViewer(
                did = author.did, imageUrl = full, videoCid = style?.iconVideo?.cid, aspect = 1f,
                tint = blended, liquidGlass = liquidGlass,
                onDownload = { LocalOverlays.downloadProfileMedia?.invoke(author.did, full, style?.iconVideo?.cid, "icon") },
                onClose = { viewingAvatar = false }
            )
        } else if (viewingBanner) {
            val banner = profile?.bannerUrl
            // (Its shape comes from the picture as it's drawn: decoding it a
            // second time just to measure it is what held the page up.)
            ProfileMediaViewer(
                did = author.did, imageUrl = banner, videoCid = style?.bannerVideo?.cid,
                aspect = com.mediaviewer.ui.BANNER_VIDEO_ASPECT, measureImage = style?.bannerVideo == null,
                tint = blended, liquidGlass = liquidGlass,
                onDownload = { LocalOverlays.downloadProfileMedia?.invoke(author.did, banner, style?.bannerVideo?.cid, "banner") },
                onClose = { viewingBanner = false }
            )
        }
        // (v4: not on the page's recording, which is of the list as it lies under
        // its own glass, not of the blurred page behind a popup: bent, it
        // showed the page's words sharp and out of place.)
        edit?.let { ProfileEditPopups(it, author, profile, liquidGlass, blended, if (v4) null else backdrop, onLeave = ::leaveEdit) }
        if (editingProfile) {
            EditProfileDialog(
                author = author, profile = profile, tint = blended, liquidGlass = liquidGlass,
                backdrop = backdrop,
                initialLinks = profile?.links?.map { com.mediaviewer.model.ProfileLinkDraft(url = it.url, title = it.title, uri = it.uri, iconUrl = it.icon) },
                onDismiss = { editingProfile = false },
                onSave = onSaveOwnProfile
            )
        }
        if (linkPreview != null) {
            val previewLink = linkPreview!!
            val uriHandler = LocalUriHandler.current
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            LinkPreviewPopup(
                link = previewLink, tint = blended,
                liquidGlass = liquidGlass, backdrop = backdrop,
                onDismiss = { linkPreview = null },
                onOpen = { linkPreview = null; runCatching { uriHandler.openUri(previewLink.url) } },
                onCopy = {
                    linkPreview = null
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(previewLink.url))
                    com.mediaviewer.ui.compat.Toast.makeText(null, "Link copied", com.mediaviewer.ui.compat.Toast.LENGTH_SHORT).show()
                }
            )
        }
        if (editingStatus) {
            val ownStyle = com.mediaviewer.util.ProfileStyles.peek(author.did) ?: com.mediaviewer.util.ProfileStyle()
            fun save(next: com.mediaviewer.util.ProfileStyle) {
                editingStatus = false
                val saver = com.mediaviewer.util.ProfileStyles.saver ?: return
                saver(next) { err ->
                    if (err != null) com.mediaviewer.ui.compat.Toast.makeText(null, err, com.mediaviewer.ui.compat.Toast.LENGTH_LONG).show()
                }
            }
            val statusScope = rememberCoroutineScope()
            val statusContext = com.mediaviewer.ui.compat.LocalContext.current
            val pictureContext = coil3.compose.LocalPlatformContext.current
            ProfileStatusEditor(
                did = author.did,
                current = ownStyle.status, tint = blended, liquidGlass = liquidGlass,
                selfAvatarUrl = author.avatarUrl,
                onPost = { text, minutes ->
                    editingStatus = false
                    statusScope.launch {
                        // Custom emoji: uploaded (if they aren't yet) and kept
                        // beside the words.
                        val store = com.mediaviewer.util.EmojiStore.get(statusContext)
                        val (words, emoji) = runCatching { com.mediaviewer.util.EmojiCloud.prepareStatus(store, author.did, text) { cid, bytes -> EmojiPictures.keep(pictureContext, cid, bytes) } }
                            .getOrElse { store.toShortcodes(text) to emptyList() }
                        val status = newProfileStatus(words, minutes, emoji)
                        // Kept on this device too (Archived → Statuses), at once.
                        com.mediaviewer.util.StatusHistory.add(author.did, status)
                        save(ownStyle.copy(status = status))
                    }
                },
                onClear = { save(ownStyle.copy(status = null)) },
                onDismiss = { editingStatus = false }
            )
        }
    }
    }
}

/** Adjustment #2: profile page's bottom interaction bar — redesigned from a
 *  row of separate, edge-to-edge text pills into a single vertically-
 *  centered bubble (matching the feed/timeline's own [ActionRow] bubble)
 *  holding icon-only buttons, sized to exactly fit its own buttons rather
 *  than stretching edge to edge. Blurs whatever's actually behind it via
 *  [backdrop] — same live system [ActionRow]/[LiquidGlassSurface] use.
 *
 *  Grid/Add To/DM all reuse icons already used elsewhere for the same
 *  action (Grid: see [gridMode]'s own icon mapping below; Add To: the same
 *  "add to a list" icon Settings' DMs/list features use; DM: the same
 *  [Icons.Default.Chat] the Settings "DMs" button and the old text pill
 *  both already used). Bluesky has no Material icon, so it's a small
 *  hand-drawn butterfly mark ([BlueskyLogoIcon]) instead of a text label.
 *
 *  DM only renders when [showDm] is true — restricted to mutuals (each
 *  account follows the other); see ProfileData.followedByMe and
 *  AuthorInfo.isFollowing for the two halves of that check.
 *
 *  [gridMode] is 0/1/2, and [gridCyclesListLayout] picks which of the two
 *  three-icon sequences it's read against (see PostKindFilter.isListKind()
 *  above) — image-like sub-tabs cycle uneven-2-col -> uneven-3-col ->
 *  square-3x3; Text Posts cycles list -> uneven-2-col -> uneven-3-col
 *  instead, per feedback. Horizontal Videos has no grid options (always
 *  the YouTube-style list). [showGrid] hides the button
 *  entirely on tabs/sub-tabs the Grid cycle has nothing to do to (Blogs,
 *  Reviews, Backlog, Vods, Vertical Videos — the last already renders as
 *  its own fixed 3-wide grid with no alternate layout to offer). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ProfileInteractionBar(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    refreshing: Boolean, animateRefresh: Boolean, onRefresh: () -> Unit,
    gridMode: Int, gridCyclesListLayout: Boolean, showGrid: Boolean, showDm: Boolean,
    onGrid: () -> Unit, onAddTo: () -> Unit, onDm: () -> Unit,
    onDmLongPress: () -> Unit = {},
    showShare: Boolean = false,
    onShare: () -> Unit = {},
    showBlock: Boolean = false,
    isBlocking: Boolean = false,
    /** Sort (Posts tab order): open state, whether a sort other than
     *  newest is on (lit), and where the button is for its stack. */
    sortOpen: Boolean = false,
    sortActive: Boolean = false,
    onToggleSort: () -> Unit = {},
    onSortBounds: (Offset, IntSize) -> Unit = { _, _ -> },
    /** "More" (where Block used to be): opens the Report / Block stack. */
    moreOpen: Boolean = false,
    onToggleMore: () -> Unit = {},
    onPillBounds: (Offset, IntSize) -> Unit = { _, _ -> },
    onMoreBounds: (Offset, IntSize) -> Unit = { _, _ -> },
    /** v3, your own profile: Archived is in the bar (v2 has it beside it). */
    onArchived: (() -> Unit)? = null
) {
    // (v3 has no second bar above the dock. While posts are being picked,
    // what to do with them is in the dock itself, see SelectionDock.)
    if (com.mediaviewer.util.UiToggles.v3Ui) return
    // v3: the bar fills the width and stands on the dock.
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val shape = if (v3) RectangleShape else RoundedCornerShape(26.dp)
    val iconSize = 20.dp
    // The pill's visible height — 44dp glass / 36dp flat, exactly what the
    // old full-width pill measured after its 8dp vertical padding inside
    // the 60dp/52dp bar. Declared up here so BarContent's Row can use it.
    val pillHeight = if (liquidGlass) 44.dp else 36.dp
    // Item 8: haptic tap on the grid-layout swap button specifically.
    // Fix 9: the shared deep-tap helper (see util/Haptics.kt).
    val tap = rememberHapticTap()
    val onGridHaptic = { tap(); onGrid() }
    // Item 4: PlaylistAdd is a thin, mostly-negative-space glyph, so at the
    // same 20dp/44dp box every other icon here uses it reads visually tiny
    // next to Grid/Bluesky/DM. Its own box (and the glyph inside it) is
    // deliberately bigger than the rest so it takes up more physical space
    // in the row — pushing its neighbors outward — rather than just scaling
    // the glyph inside an unchanged hit target.
    val addToIconSize = 28.dp
    // Slightly narrower slots than before, so the bar still fits a
    // 360dp-wide phone now that QR code + Block sit at its right end.
    val addToBoxSize = 50.dp
    @Composable
    fun IconButton(onClick: () -> Unit, anchor: String? = null, content: @Composable () -> Unit) {
        Box(
            Modifier.size(width = 40.dp, height = 44.dp).tipAnchor(anchor).clip(CircleShape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
            content = { content() }
        )
    }
    @Composable
    fun BigIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
        Box(
            Modifier.size(addToBoxSize).clip(CircleShape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
            content = { content() }
        )
    }
    @Composable
    fun BarContent() {
        // Fix (per feedback): the pill hugs its own buttons — the Row wraps
        // its content width (icons + even 2.dp gaps) instead of stretching
        // across the whole bar, while keeping the same fixed visible height
        // (44dp glass / 36dp flat) it always had.
        Row(
            Modifier.height(pillHeight).then(if (v3) Modifier.fillMaxWidth() else Modifier.wrapContentWidth()).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (v3) Arrangement.SpaceEvenly else Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)
        ) {
            // Picking posts: the same bar, with selection's buttons instead.
            if (PostSelection.active) { SelectionBarButtons(iconSize); return@Row }
            if (onArchived != null) IconButton(onClick = { tap(); onArchived() }) {
                Icon(Icons.Default.Inventory2, contentDescription = "Archived", tint = Color.White, modifier = Modifier.size(iconSize))
            }
            // Refresh — always the leftmost button. Spins while a reload is
            // in flight (dimmed instead when animations are reduced); taps
            // are ignored until it finishes. Haptic comes from the ViewModel.
            IconButton(onClick = { if (!refreshing) onRefresh() }, anchor = "profile.refresh") {
                val angleState: androidx.compose.runtime.State<Float>? = if (refreshing && animateRefresh) {
                    androidx.compose.animation.core.rememberInfiniteTransition(label = "profileRefresh").animateFloat(
                        initialValue = 0f, targetValue = 360f,
                        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                            com.mediaviewer.ui.theme.tween(900, easing = androidx.compose.animation.core.LinearEasing)
                        ),
                        label = "profileRefreshSpin"
                    )
                } else null
                Icon(
                    Icons.Filled.Refresh, contentDescription = "Refresh profile",
                    tint = Color.White.copy(alpha = if (refreshing && !animateRefresh) 0.5f else 1f),
                    modifier = Modifier.size(iconSize).graphicsLayer { rotationZ = angleState?.value ?: 0f }
                )
            }
            if (showGrid) {
                IconButton(onClick = onGridHaptic, anchor = "profile.layout") {
                    when {
                        gridCyclesListLayout && gridMode == 0 -> ListModeIcon(Modifier.size(iconSize))
                        gridCyclesListLayout && gridMode == 1 -> UnevenColumnsIcon(2, Modifier.size(iconSize))
                        gridCyclesListLayout -> UnevenColumnsIcon(3, Modifier.size(iconSize))
                        gridMode == 0 -> UnevenColumnsIcon(2, Modifier.size(iconSize))
                        gridMode == 1 -> UnevenColumnsIcon(3, Modifier.size(iconSize))
                        else -> Icon(Icons.Filled.GridOn, contentDescription = "Grid layout", tint = Color.White, modifier = Modifier.size(iconSize))
                    }
                }
            }
            Box(Modifier.tipAnchor("profile.addto")) { BigIconButton(onClick = { tap(); onAddTo() }) {
                Icon(Icons.Filled.PlaylistAdd, contentDescription = "Add To", tint = Color.White, modifier = Modifier.size(addToIconSize))
            } }
            if (showDm) {
                // Tap: open (or start) your chat with them. Hold: start a
                // group chat with them instead.
                val dmView = com.mediaviewer.ui.compat.rememberPlatformView()
                Box(
                    Modifier.size(width = 44.dp, height = 48.dp).tipAnchor("profile.dm").clip(CircleShape).combinedClickable(
                        onClick = { tap(); onDm() },
                        onLongClick = {
                            dmView.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.LONG_PRESS)
                            onDmLongPress()
                        }
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Chat, contentDescription = "DM (hold for a group chat)", tint = Color.White, modifier = Modifier.size(iconSize))
                }
            }
            if (showShare) {
                // Same Share button (and popup) as on posts.
                IconButton(onClick = { tap(); onShare() }, anchor = "profile.share") {
                    Icon(Icons.Default.Send, contentDescription = "Share profile", tint = Color.White, modifier = Modifier.size(iconSize))
                }
            }
            // Sort (the Posts tab's order), then More at the very end. The
            // QR code lives in More.
            Box(Modifier.onGloballyPositioned { onSortBounds(it.positionInRoot(), it.size) }) {
                IconButton(onClick = { tap(); onToggleSort() }, anchor = "profile.sort") {
                    Icon(
                        if (sortOpen) Icons.Default.Close else Icons.Filled.SwapVert,
                        contentDescription = if (sortOpen) "Close" else "Sort",
                        tint = v3LitIcon(if (sortActive && !sortOpen) vividAccent(tint) else Color.White),
                        modifier = Modifier.v3LitCell(if (sortActive && !sortOpen) vividAccent(tint) else Color.White).size(iconSize)
                    )
                }
            }
            if (showBlock) {
                // "More" — Report / Block, in the same stacked bubbles as a
                // post's More menu. Red while you're blocking them, like the
                // old Block button.
                Box(Modifier.onGloballyPositioned { onMoreBounds(it.positionInRoot(), it.size) }) {
                IconButton(onClick = { tap(); onToggleMore() }, anchor = "profile.more") {
                    Icon(
                        if (moreOpen) Icons.Default.Close else Icons.Default.Menu,
                        contentDescription = if (moreOpen) "Close" else "More",
                        tint = v3LitIcon(if (isBlocking && !moreOpen) Color(0xFFFF6B6B) else Color.White),
                        modifier = Modifier.v3LitCell(if (isBlocking && !moreOpen) Color(0xFFFF6B6B) else Color.White).size(iconSize)
                    )
                }
                }
            }
        }
    }

    // Item 2 (round 2) + fix (per feedback): the bar keeps its full-width
    // 60dp/52dp slot, but the pill inside it now hugs its own buttons and
    // sits centered horizontally instead of stretching edge to edge.
    val barModifier = Modifier.windowInsetsPadding(WindowInsets.navBarSpace)
        .height(if (v3) pillHeight else if (liquidGlass) 60.dp else 52.dp).fillMaxWidth()
    val pillModifier = Modifier.height(pillHeight).then(if (v3) Modifier.fillMaxWidth() else Modifier)
    Box(modifier = barModifier, contentAlignment = Alignment.Center) {
        val barLandscape = rememberLandscape()
        Box(Modifier.tipAnchor("profile.bar").onGloballyPositioned { onPillBounds(it.positionInRoot(), it.size) }
            // (Landscape: the window-wide visualizer steps up onto this bar.)
            .visualizerFloor("profile.bar", "profile", enabled = barLandscape)) {
            if (liquidGlass) {
                LiquidGlassSurface(modifier = pillModifier, shape = shape, tint = tint, backdrop = backdrop) { BarContent() }
            } else {
                Box(pillModifier.clip(shape).background(Color.Black.copy(alpha = 0.7f))) { BarContent() }
            }
            // Audio visualizer resting on top of the bar, as wide as the
            // pill, in this profile's color — drawn just above it, so it
            // takes no layout space and never moves the bar.
            if (!barLandscape && (com.mediaviewer.util.UiToggles.audioVisualizer && !com.mediaviewer.util.LocalData.batterySaverActive)) {
                AudioVisualizerBars(
                    color = tint,
                    matchTimelineBarWidth = true,
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer { translationY = -size.height - 2.dp.toPx() }
                        .padding(horizontal = 14.dp)
                        .padding(top = 8.dp)
                )
            }
        }
    }
}

/** The Back button's size (pages line their title up with it). */
internal val BACK_BUBBLE_SIZE = 38.dp

@Composable
internal fun ProfileBackBubble(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    /** The same button for something else in that spot (v3's own profile). */
    image: androidx.compose.ui.graphics.vector.ImageVector = Icons.AutoMirrored.Filled.ArrowBack, label: String = "Back",
    onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    val shape = CircleShape
    val base = Modifier.size(BACK_BUBBLE_SIZE).clip(shape).clickable { tap(); onClick() }
    val icon: @Composable () -> Unit = {
        Icon(image, contentDescription = label, tint = Color.White, modifier = Modifier.size(18.dp))
    }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = base, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) { icon() }
    } else {
        Box(base.background(Color.Black.copy(0.6f)), contentAlignment = Alignment.Center) { icon() }
    }
}

/** v4's side list: Sort as one of its rows, what it's sorted by at its end;
 *  tapped, v4's dropdown. */
@Composable
private fun SideSortButton(sort: SortChoices, liquidGlass: Boolean, tint: Color) {
    var open by remember { mutableStateOf(false) }
    Box {
        SideListButton("Sort", open, liquidGlass, tint, small = true, trailing = {
            Text(sort.options.getOrNull(sort.selected)?.first.orEmpty(), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(end = 10.dp))
        }) { open = !open }
        if (open) androidx.compose.ui.window.Popup(
            alignment = Alignment.TopEnd, offset = androidx.compose.ui.unit.IntOffset(0, 0),
            onDismissRequest = { open = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)
        ) {
            DropList(sort.options.map { (label, icon) -> DropItem(label, icon) }, sort.selected, tint) { i -> open = false; if (i != sort.selected) sort.onPick(i) }
        }
    }
}

/** The Back bubble's size and look, with a word in it instead ([label]). */
@Composable
internal fun ProfileTextBubble(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, label: String, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    val base = Modifier.height(BACK_BUBBLE_SIZE).clip(shape).clickable { tap(); onClick() }
    val word: @Composable () -> Unit = {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp))
    }
    if (liquidGlass) LiquidGlassSurface(modifier = base, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) { word() }
    else Box(base.background(Color.Black.copy(0.6f)), contentAlignment = Alignment.Center) { word() }
}

/** The Back bubble's twin: a plus that adds the opened feed to your feeds. */
@Composable
internal fun ProfileAddBubble(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = CircleShape
    val base = Modifier.size(BACK_BUBBLE_SIZE).clip(shape).clickable { tap(); onClick() }
    val icon: @Composable () -> Unit = {
        Icon(Icons.Default.Add, contentDescription = "Add Feed", tint = Color.White, modifier = Modifier.size(20.dp))
    }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = base, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) { icon() }
    } else {
        Box(base.background(Color.Black.copy(0.6f)), contentAlignment = Alignment.Center) { icon() }
    }
}

/** How far below the camera's clearance the fixed Back / Follow row sits. */
private fun profileFixedRowGap(layout: Int): Dp = if (layout == 1) 8.dp else 0.dp

/** How much bigger than its bubble, on each side, the scroll-to-top
 *  button's touch area is. */
private val SCROLL_TOP_HIT_EXTRA = 9.dp

@Composable
private fun ScrollToTopBubble(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop? = null, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Box(
        Modifier.size(38.dp + SCROLL_TOP_HIT_EXTRA * 2)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { tap(); onClick() },
        contentAlignment = Alignment.Center
    ) {
        ScrollToTopGlassBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop, onClick = onClick)
    }
}

/**
 * v4: the room beside the camera, over a profile's banner. It's the banner
 * itself, mirrored up from the line where the two meet and run through the
 * glass's shader (bent, a little darker, a touch of [tint]), so the banner
 * seems to go on in a pane of glass there. Redrawn whenever the banner is
 * (a video banner moves in it too). Without the shader: the reflection,
 * dimmed.
 */
@Composable
private fun NotchReflection(banner: GlassBackdrop?, tint: Color, height: Dp) {
    val bends = LiquidGlass.bends
    Box(
        Modifier.fillMaxWidth().height(height)
            .graphicsLayer {
                renderEffect = if (banner != null && bends) liquidGlassEffect(
                    size.width, size.height, 0f, LiquidGlass.EDGE.toPx(), LiquidGlass.BEND.toPx() * 1.4f,
                    v3Fill(tint), LiquidGlass.TINT, LiquidGlass.DIM, 0f, GlassEdges.TOP_AND_BOTTOM, GlassLight.BOTTOM
                ) else null
                clip = true
            }
            .drawBehind {
                if (banner == null || banner.layer.isReleased) { drawRect(v3SpaceColor(tint)); return@drawBehind }
                // (Drawn again with the banner.)
                LiquidGlass.versionOf(banner.layer).intValue
                // y here is the banner at (height − y): mirrored at the bottom edge.
                withTransform({ scale(1f, -1f, pivot = androidx.compose.ui.geometry.Offset(0f, size.height)) }) {
                    translate(0f, size.height) { drawLayer(banner.layer) }
                }
                if (!bends) drawRect(Color.Black.copy(alpha = 0.35f))
            }
    )
}

/** Intercepts the system back gesture/button while the overlay is up. */
@Composable
private fun BackHandler(onClose: () -> Unit) {
    com.mediaviewer.ui.compat.BackHandler(onBack = onClose)
}

// ─── Header ──────────────────────────────────────────────────────────────────

@Composable
private fun ProfileHeaderSection(
    author: AuthorInfo,
    profile: com.mediaviewer.model.ProfileData?,
    loadingProfile: Boolean,
    liquidGlass: Boolean,
    bannerColor: Color,
    avatarColor: Color,
    isOwnProfile: Boolean,
    // Same blended banner/avatar color used everywhere else in the profile
    // (tabs, bubbles) — links in the bio use it too, per spec.
    linkColor: Color,
    onToggleFollow: () -> Unit,
    onClose: () -> Unit,
    // Item 16: Rocksky "Listening to ..." bio line — see openProfile()'s
    // own doc comment on where this is fetched from.
    nowPlaying: RockskyTrack? = null,
    onEditProfile: () -> Unit = {},
    isSupporter: Boolean = false,
    onOpenSupportPage: () -> Unit = {},
    onOpenMention: (String) -> Unit = {},
    onResolveActor: suspend (String) -> String? = { null },
    /** Your own profile: the status bubble opens the status box. */
    onOpenStatus: () -> Unit = {},
    /** The profile picture was tapped: show it full screen. */
    onOpenAvatar: () -> Unit = {},
    /** The banner was tapped (not a button over it): show it full screen. */
    onOpenBanner: () -> Unit = {},
    /** A profile link was long-pressed: show its preview popup. */
    onShowLinkPreview: (com.mediaviewer.model.BskyProfileLinkView) -> Unit = {},
    /** Settings → Dev Tools → Profile Layout (1 in landscape). */
    layout: Int = 1,
    /** v3's edit mode (your own profile), and what it last saved. */
    edit: ProfileEdit? = null,
    justSaved: SavedPictures? = null
) {
    val pick = edit?.let { rememberProfilePicturePicker(it) }
    Column(Modifier.fillMaxWidth()) {
        // ── Banner ──
        // Big Update #4 (extended to profiles): a shared layer re-recorded
        // every frame with the banner's actual rendered pixels (photo + glass
        // wash), the exact same mechanism the main feed's posts use — so the
        // close bubble, follow/edit button, and name/username pills sitting
        // over it sample a live, real-time crop instead of a flat tint. The
        // rest of the profile (tabs, bubbles further down) sit over a plain
        // background gradient rather than any real media, so they keep the
        // still-tint glass — a live blur of a flat gradient would look
        // identical anyway, and it isn't worth the extra recorded layers.
        val backdropLayer = rememberGraphicsLayer()
        var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
        val bannerBackdrop = remember(liquidGlass, backdropLayer) {
            if (liquidGlass) GlassBackdrop(backdropLayer) { backdropOrigin } else null
        }
        // The banner is always Bluesky's own shape, 3:1 (1500×500), on every
        // platform and orientation: whatever picture was uploaded is cropped
        // to it, as Bluesky shows it. Tapped, it opens whole.
        val bannerAspect = BANNER_VIDEO_ASPECT
        // v4: the banner starts under the camera, not behind it; the room
        // above it is the banner again, reflected up from where they meet and
        // bent by the glass (see NotchReflection).
        if (com.mediaviewer.util.UiToggles.v4Ui && !rememberLandscape()) NotchReflection(bannerBackdrop, bannerColor, rememberTopCutoutClearance())
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val bannerHeight = maxWidth / bannerAspect
        Box(Modifier.fillMaxWidth().height(bannerHeight)) {
            // Only the raw photo + wash gets recorded into the shared backdrop
            // layer — ProfileBannerOverlayLayout (a SubcomposeLayout) is kept
            // as a separate sibling below rather than nested inside this
            // recording box, so it's only ever drawn once per frame (its own
            // normal draw pass) instead of twice (once via backdropLayer.record
            // {drawContent()}, once via the real drawContent() right after) —
            // SubcomposeLayout is a much heavier, stateful layout primitive
            // than anything the main feed's equivalent backdrop ever wraps,
            // and double-drawing it within one frame isn't a safe assumption
            // to carry over from there.
            Box(
                Modifier.matchParentSize()
                    .onGloballyPositioned { backdropOrigin = it.positionInRoot() }
                    .then(
                        if (liquidGlass) Modifier.recordBackdrop(backdropLayer) else Modifier
                    )
                    // A tap on the banner itself (not a button over it) shows it full screen.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (pick != null) pick(false) else onOpenBanner() }
            ) {
                val bannerVideo = com.mediaviewer.util.ProfileStyles.of(author.did)?.bannerVideo
                val bannerFile = edit?.bannerVideo ?: justSaved?.bannerVideo(bannerVideo?.cid)
                val banner: Any? = edit?.banner ?: justSaved?.banner(profile?.bannerUrl) ?: profile?.bannerUrl
                if (bannerFile != null) LoopingVideoPreview(bannerFile, Modifier.matchParentSize(), fill = true)
                else if (banner != null) {
                    // (With a video banner the picture isn't shown at all —
                    // switching between the two flickered.)
                    if (bannerVideo == null) AsyncImage(
                        model = banner, contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()
                    )
                } else if (bannerVideo == null) {
                    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(bannerColor.copy(0.55f), Color.Black))))
                }
                // A video banner (muted, looping), when they have one: the
                // same 3:1, filled like the picture.
                if (bannerFile == null) bannerVideo?.let { video -> ProfileBannerVideo(author.did, video.cid, Modifier.matchParentSize(), fill = true, still = video.still) }
                // (No dark wash over it any more: that's what made banners look
                // dimmer here than elsewhere. Just a faint shade along the
                // bottom, under the name pills.)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(0.18f))))
                UploadTint(edit, icon = false, tint = linkColor)
            }

            // Everything below is positioned by a single custom layout so the
            // pieces can reference each other's *actual* measured sizes:
            //  - the close bubble (top-left) needs to line up with wherever
            //    the follow button (top-right) actually ends up
            //  - the avatar's height needs to exactly span from the top of
            //    the display-name pill down to the bottom of the username
            //    pill, whatever those pills' real heights turn out to be.
            // The pieces over the banner are laid out at a fixed height (all
            // of them fit there) and scaled as a whole to the room they get:
            // the banner's full height in portrait, its lower three quarters
            // in landscape — so they never run past the banner's edges, at
            // any width.
            val overlayHeight = if (rememberLandscape()) bannerHeight * 0.75f else bannerHeight
            if (layout == 1) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(overlayHeight).scaleToHeight(BANNER_OVERLAY_REFERENCE)) {
            ProfileBannerOverlayLayout(
                author = author,
                liquidGlass = liquidGlass,
                bannerColor = bannerColor,
                avatarColor = avatarColor,
                isOwnProfile = isOwnProfile,
                // Both follow each other: the button reads "Mutuals".
                isMutual = profile?.followedByMe == true,
                followEnabled = profile?.blocksYou != true,
                backdrop = bannerBackdrop,
                onToggleFollow = onToggleFollow,
                onClose = onClose,
                onEditProfile = onEditProfile,
                status = com.mediaviewer.util.ProfileStyles.statusOf(author.did),
                onOpenStatus = onOpenStatus,
                onOpenAvatar = onOpenAvatar,
                liveUrl = profile?.liveUrl
            )
            }
        }
        when (layout) {
            // Layout 2: the picture and name pills in a row of their own
            // under the banner (Follow / Edit is up by Back).
            2 -> Box(Modifier.padding(top = bannerHeight).fillMaxWidth().height(PROFILE_LAYOUT2_ROW)) {
                ProfileBannerOverlayLayout(
                    author = author, liquidGlass = liquidGlass, bannerColor = bannerColor, avatarColor = avatarColor,
                    isOwnProfile = isOwnProfile, backdrop = null,
                    onToggleFollow = onToggleFollow, onClose = onClose, onEditProfile = onEditProfile,
                    status = com.mediaviewer.util.ProfileStyles.statusOf(author.did),
                    onOpenStatus = onOpenStatus, onOpenAvatar = onOpenAvatar,
                    liveUrl = profile?.liveUrl,
                    showFollow = false
                )
            }
            // Layout 3: the name above the picture, which sits centered on
            // the banner's bottom edge, and the handle under it.
            3 -> ProfileIdentityCentered(
                author = author, liquidGlass = liquidGlass, bannerColor = bannerColor, avatarColor = avatarColor,
                isOwnProfile = isOwnProfile, bannerHeight = bannerHeight, backdrop = bannerBackdrop,
                status = com.mediaviewer.util.ProfileStyles.statusOf(author.did),
                onOpenStatus = onOpenStatus, onOpenAvatar = onOpenAvatar,
                liveUrl = profile?.liveUrl
            )
            else -> {}
        }
        }
        if (layout == 4) {
            ProfileCompactIdentity(
                author = author, profile = profile, loadingProfile = loadingProfile,
                liquidGlass = liquidGlass, avatarColor = avatarColor, linkColor = linkColor, isOwnProfile = isOwnProfile,
                isSupporter = isSupporter, onOpenSupportPage = onOpenSupportPage,
                onOpenMention = onOpenMention, onResolveActor = onResolveActor,
                onOpenStatus = onOpenStatus, onOpenAvatar = { if (pick != null) pick(true) else onOpenAvatar() },
                edit = edit, justSaved = justSaved
            )
        }

        // ── Profile note (supporters; private, on this device) ──
        // Above the "Listening to" line and the bio, in YOUR own profile
        // colors so it never reads as part of their profile. Tap to edit.
        val profileNote = com.mediaviewer.util.LocalData.profileNote(author.did)
        if (profileNote.isNotBlank() && com.mediaviewer.util.Supporter.active) {
            val noteTint = rememberSelfTint(null, NeutralGlassTint)
            val noteShape = RoundedCornerShape(12.dp)
            val noteTap = rememberHapticTap()
            // Wrapped tightly around the note (only as wide as its text).
            Row(
                Modifier.padding(horizontal = PROFILE_EDGE).padding(top = 10.dp)
                    .then(
                        if (liquidGlass) Modifier.glassPanel(true, tint = noteTint, shape = noteShape)
                        else Modifier.clip(noteShape).background(androidx.compose.ui.graphics.lerp(Color(0xFF16161B), noteTint, 0.3f))
                    )
                    .clip(noteShape)
                    .clickable { noteTap(); LocalOverlays.profileNoteFor = author }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    Icons.Filled.StickyNote2, contentDescription = "Your note",
                    tint = shadeText(noteTint, 0.55f), modifier = Modifier.padding(top = 1.dp).size(13.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(profileNote, color = Color.White.copy(alpha = 0.95f), fontSize = 12.sp, lineHeight = 15.sp)
            }
        }

        // ── "Listening to ..." (Rocksky, item 16) ──
        // Pushes the bio text down (its own Column-sibling padding does
        // that automatically) only when actually present — most profiles
        // have no Rocksky connection or nothing currently playing, and
        // shouldn't reserve any space for this at all in that case.
        if (nowPlaying != null) {
            // ♪ + "Listening to"/"by" in the profile's color; the song and
            // artist in that track's own cover color (the same color its
            // Music History row uses), lifted a little so it stays readable.
            val coverTint = rememberDominantColor(nowPlaying.albumArtUrl ?: "")
            val songColor = if (nowPlaying.albumArtUrl.isNullOrBlank()) Color.White
                else shade(coverTint, Color.White, 0.35f)
            Row(
                // One line that scrolls sideways on its own when the song is
                // long, instead of wrapping. The side padding is inside the
                // scrolling row (like the tabs) so the text still starts at
                // PROFILE_EDGE but scrolls out to the screen's edges.
                Modifier.fillMaxWidth().padding(top = 10.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PROFILE_EDGE),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.MusicNote, contentDescription = null, tint = linkColor, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = linkColor)) { append("Listening to ") }
                        withStyle(SpanStyle(color = songColor)) { append(nowPlaying.title) }
                        withStyle(SpanStyle(color = linkColor)) { append(" by ") }
                        withStyle(SpanStyle(color = songColor)) { append(nowPlaying.artist) }
                    },
                    fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, softWrap = false
                )
            }
        }

        // ── Bio ──
        // (Under the "Listening to" line. Layout 4: as far below the
        // picture's row as that row is below the banner.)
        val bio = profile?.description.orEmpty()
        val bioPlace = Modifier.fillMaxWidth().then(
            // (Straight under a "Listening to" line there's no gap at all.)
            if (layout == 4) Modifier.padding(start = PROFILE_EDGE, end = PROFILE_EDGE, top = if (nowPlaying != null) 0.dp else 10.dp, bottom = 4.dp)
            else Modifier.padding(start = PROFILE_EDGE, end = PROFILE_EDGE, top = if (nowPlaying != null) 0.dp else 12.dp, bottom = 12.dp)
        )
        if (edit != null) BioField(edit, BIO_STYLE, bioPlace)
        else if (bio.isNotBlank()) {
            LinkableBioText(
                text = bio, linkColor = linkColor, onOpenMention = onOpenMention, onResolveActor = onResolveActor,
                modifier = bioPlace
            )
        } else if (loadingProfile && !com.mediaviewer.util.UiToggles.v3Ui) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.CenterStart) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
        } else {
            Spacer(Modifier.height(8.dp))
        }

        // ── Profile links ──
        // Under the bio in their own row, starting at the profile's left
        // edge (the same PROFILE_EDGE the bio and tabs use) and scrolling
        // horizontally when there are too many to fit. A tap opens the
        // link; a long press shows the preview popup.
        val profileLinks = profile?.links.orEmpty()
        if (edit != null) LinksEditorRow(
            links = edit.links, tint = linkColor, liquidGlass = liquidGlass, enabled = !edit.saving,
            onChange = { edit.links = it }, onEdit = { edit.linkForm = it ?: -1 },
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (v3Links) 0.dp else PROFILE_EDGE, vertical = 4.dp),
            drag = edit.linkDrag
        )
        else if (profileLinks.isNotEmpty()) {
            val uriHandler = LocalUriHandler.current
            ProfileLinksRow(
                links = profileLinks, tint = linkColor,
                onOpenLink = { runCatching { uriHandler.openUri(it.url) } },
                onLongPressLink = onShowLinkPreview,
                liquidGlass = liquidGlass,
                modifier = Modifier.fillMaxWidth().padding(horizontal = if (v3Links) 0.dp else PROFILE_EDGE, vertical = 4.dp)
            )
        }

        // ── Counts ──
        if (profile != null && layout != 4) {
            ShrinkToFitRow(
                // Feature request #2: matched to the bio's own top gap
                // (bio's `vertical = 12.dp` padding) so the space below the
                // counts row down to the tab strip reads the same as the
                // space above the bio down from the banner, instead of the
                // much larger gap this used to leave (4dp here + a 10dp
                // spacer + the tab row's own top padding stacked on top of
                // each other).
                Modifier.fillMaxWidth().padding(start = PROFILE_EDGE, top = 4.dp, end = PROFILE_EDGE, bottom = 0.dp)
            ) {
                CountStat(profile.postsCount, "Posts")
                CountStat(profile.followersCount, "Followers") { LocalOverlays.followList = FollowListRequest(author.did, followers = true) }
                CountStat(profile.followsCount, "Following") { LocalOverlays.followList = FollowListRequest(author.did, followers = false) }
                // Stellar supporters: a shining "Supporter" after the stats.
                if (isSupporter) SupporterBadge(onClick = onOpenSupportPage)
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** The bio's words, read or being typed. */
private val BIO_STYLE = androidx.compose.ui.text.TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 18.sp)

/** Renders a bio with any http(s)/www links styled in [linkColor] and made
 *  tappable — opened via the system's normal URL handler (whatever browser
 *  the person has set as default), the same way any other Android app would
 *  open a link. Detection is regex-based since Bluesky's profile records
 *  don't carry rich-text facets for the bio the way posts do for their text. */
@Composable
private fun LinkableBioText(
    text: String, linkColor: Color, modifier: Modifier = Modifier, onOpenMention: (String) -> Unit = {},
    /** DID → handle (null if it can't be found). */
    onResolveActor: suspend (String) -> String? = { null }
) {
    val uriHandler = LocalUriHandler.current
    // Handles for bsky.app/profile/did:… links in the bio, looked up once.
    val resolved = remember(text) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    LaunchedEffect(text) {
        bioLinkRegex.findAll(text)
            .mapNotNull { bioProfileLinkRegex.find(it.value)?.groupValues?.get(1) }
            .filter { it.startsWith("did:") }.distinct().toList()
            .forEach { did -> runCatching { onResolveActor(did) }.getOrNull()?.let { resolved[did] = it } }
    }
    val resolvedSnapshot = resolved.toMap()
    val annotated = remember(text, linkColor, resolvedSnapshot) {
        // Every tappable piece, in order: (start, end, what's shown, tag, target).
        class Piece(val start: Int, val end: Int, val shown: String, val tag: String, val target: String)
        val pieces = ArrayList<Piece>()
        for (match in bioLinkRegex.findAll(text)) {
            // Trim common trailing punctuation a link often gets caught up
            // in mid-sentence ("check out guns.lol/foo." shouldn't include
            // the period).
            val start = match.range.first
            var end = match.range.last + 1
            while (end > start && text[end - 1] in ".,;:!?)]}\"'") end--
            if (end <= start) continue
            var raw = text.substring(start, end)
            // A bsky.app profile (or post) link reads as the account's tag
            // and opens in Stellar instead of the browser. An account link
            // is exactly the account and nothing more: it stops at the end
            // of the handle (right after ".bsky.social" when it has one),
            // whatever is typed straight after it.
            val profile = bioProfileLinkRegex.find(raw)?.takeIf { it.range.first == 0 }
            if (profile != null) {
                end = start + profile.range.last + 1
                raw = text.substring(start, end)
                val actor = profile.groupValues[1]
                val rkey = profile.groupValues[2]
                // A link by DID shows the account's handle once it's known.
                val shown = when {
                    rkey.isNotEmpty() -> raw
                    actor.startsWith("did:") -> resolved[actor]?.let { "@$it" } ?: raw
                    else -> "@$actor"
                }
                pieces += Piece(start, end, shown, "MENTION", if (rkey.isEmpty()) actor else "$actor|$rkey")
                continue
            }
            val url = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) raw else "https://$raw"
            pieces += Piece(start, end, raw, "URL", url)
        }
        // @handles (e.g. "@RechoRaccoon.bsky.social") open that profile in
        // Stellar. Skipped inside links and e-mail addresses.
        for (match in bioMentionRegex.findAll(text)) {
            val start = match.range.first
            if (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] in "._-/@")) continue
            var end = match.range.last + 1
            while (end > start && text[end - 1] in ".-") end--
            // Same rule for a typed tag: it ends right after ".bsky.social".
            val social = text.substring(start, end).indexOf(".bsky.social", ignoreCase = true)
            if (social >= 0) end = start + social + ".bsky.social".length
            val handle = text.substring(start + 1, end)
            if (!handle.contains('.')) continue
            if (pieces.any { start < it.end && end > it.start }) continue
            pieces += Piece(start, end, text.substring(start, end), "MENTION", handle.lowercase())
        }
        pieces.sortBy { it.start }
        buildAnnotatedString {
            var at = 0
            for (piece in pieces) {
                if (piece.start < at) continue
                append(text.substring(at, piece.start))
                val from = length
                append(piece.shown)
                // Links are underlined; tags are bold, in the profile's color.
                addStyle(
                    if (piece.tag == "URL") SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                    else SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold),
                    from, length
                )
                addStringAnnotation(tag = piece.tag, annotation = piece.target, start = from, end = length)
                at = piece.end
            }
            append(text.substring(at))
        }
    }
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = annotated,
        style = androidx.compose.material3.LocalTextStyle.current.merge(BIO_STYLE),
        onTextLayout = { layoutResult = it },
        modifier = modifier.pointerInput(annotated) {
            detectTapGestures { tapPos ->
                val lr = layoutResult ?: return@detectTapGestures
                val offset = lr.getOffsetForPosition(tapPos)
                annotated.getStringAnnotations("MENTION", offset, offset).firstOrNull()?.let { ann ->
                    onOpenMention(ann.item)
                    return@detectTapGestures
                }
                annotated.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { ann ->
                    runCatching { uriHandler.openUri(ann.item) }
                }
            }
        }
    )
}

// A link ends at the first character that can't be part of a URL — so a
// symbol or emoji typed straight after it (".social𖤐") is left out.
private const val URL_CHARS = """[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+"""
private val bioLinkRegex = Regex("https?://$URL_CHARS|www\\.$URL_CHARS|bsky\\.app/profile/$URL_CHARS", RegexOption.IGNORE_CASE)
private val bioMentionRegex = Regex("""@[A-Za-z0-9][A-Za-z0-9.-]*""")
private val bioProfileLinkRegex = Regex(
    """(?:https?://)?(?:www\.)?bsky\.app/profile/(did:[a-z0-9]+:[A-Za-z0-9._:%-]+|[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*?\.bsky\.social|[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+)(?:/post/([A-Za-z0-9]+))?""",
    RegexOption.IGNORE_CASE
)

/** The profile stats row: lays its items out at their natural size and, if
 *  they don't fit the width (long counts plus "Supporter"), scales the whole
 *  row down just enough that they do. */
@Composable
private fun ShrinkToFitRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(
        content = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.Start),
                verticalAlignment = Alignment.CenterVertically
            ) { content() }
        },
        modifier = modifier
    ) { measurables, constraints ->
        val placeable = measurables.first().measure(androidx.compose.ui.unit.Constraints())
        val maxW = constraints.maxWidth
        val s = if (placeable.width > maxW && placeable.width > 0) maxW.toFloat() / placeable.width else 1f
        layout(maxW, (placeable.height * s).toInt()) {
            placeable.placeWithLayer(0, 0) {
                scaleX = s; scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            }
        }
    }
}

/**
 * Positions the banner's overlay pieces:
 *  - a close ("x") glass bubble, top-left, vertically aligned with the
 *    follow button
 *  - the follow button, display-name pill, and username pill stacked and
 *    right-aligned, centered vertically as a group within the banner
 *  - the avatar, left-aligned, whose height exactly spans from the top of
 *    the display-name pill to the bottom of the username pill
 *
 * A [SubcomposeLayout] is used (rather than nested Boxes/Rows) because the
 * avatar's size and the close bubble's position both depend on the *actual
 * measured* sizes of the name pills and follow button — sizes that vary with
 * text length/font scale and can't be hard-coded.
 */
@Composable
private fun ProfileBannerOverlayLayout(
    author: AuthorInfo,
    liquidGlass: Boolean,
    bannerColor: Color,
    avatarColor: Color,
    isOwnProfile: Boolean,
    isMutual: Boolean = false,
    followEnabled: Boolean = true,
    // Big Update #4 (extended to profiles): live backdrop of the banner photo
    // itself, re-recorded every frame by ProfileHeaderSection — see the
    // comment there. Every glass piece in this layout sits directly over
    // that photo, so they all sample it the same way the main feed's
    // AuthorRow/FollowButton sample a post's media.
    backdrop: GlassBackdrop?,
    onToggleFollow: () -> Unit,
    onClose: () -> Unit,
    onEditProfile: () -> Unit = {},
    status: com.mediaviewer.util.ProfileStatus? = null,
    onOpenStatus: () -> Unit = {},
    onOpenAvatar: () -> Unit = {},
    liveUrl: String? = null,
    /** False (Profile Layout 2): Follow / Edit sits up by Back instead. */
    showFollow: Boolean = true
) {
    // (Back is a fixed button of its own now — see ProfileBackBubble — and
    // landscape's is the side list's first row.)
    val showClose = false
    val inset = 16.dp
    val gap = 8.dp
    val nameGap = 6.dp

    // (Sideways, as close to the screen's edges as the posts below.)
    androidx.compose.ui.layout.SubcomposeLayout(
        Modifier.fillMaxSize().padding(horizontal = PROFILE_EDGE, vertical = inset)
    ) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gapPx = gap.roundToPx()
        val nameGapPx = nameGap.roundToPx()

        // Name pills, measured first: their combined height dictates the
        // avatar's height.
        val displayNamePlaceable = subcompose("displayName") {
            ProfileGlassPill(text = author.displayName, liquidGlass = liquidGlass, tint = bannerColor, fontSize = 15.sp, bold = true, backdrop = backdrop,
                modifier = Modifier.copyOnTap(author.displayName))
        }.first().measure(loose)
        val usernamePlaceable = subcompose("username") {
            ProfileGlassPill(text = "@${author.handle}", liquidGlass = liquidGlass, tint = bannerColor.copy(alpha = 0.8f), fontSize = 12.sp, bold = false, backdrop = backdrop,
                modifier = Modifier.copyOnTap("@${author.handle}"))
        }.first().measure(loose)
        val namesHeight = displayNamePlaceable.height + nameGapPx + usernamePlaceable.height

        val followPlaceable = subcompose("follow") {
            // (Picking posts: the count is at the top of the page instead.)
            // (v3: it's up in the corner, for every layout.)
            if (!showFollow || PostSelection.active || com.mediaviewer.util.UiToggles.v3Ui) Box(Modifier) else if (isOwnProfile) {
                // Item 19: the same pencil the blog editor uses, as a round
                // bubble the size of the X on the left (and level with it).
                EditGlassBubble(liquidGlass = liquidGlass, tint = bannerColor, onClick = onEditProfile, backdrop = backdrop)
            } else {
                FollowButton(isFollowing = author.isFollowing, liquidGlass = liquidGlass, tint = bannerColor, onClick = onToggleFollow, backdrop = backdrop, isMutual = isMutual, enabled = followEnabled, modifier = Modifier.tipAnchor("profile.follow"))
            }
        }.first().measure(loose)
        // (Its room in the stack: none when it's elsewhere.)
        val followH = if (showFollow) followPlaceable.height + gap.roundToPx() else 0
        val followW = if (showFollow) followPlaceable.width else 0

        val closePlaceable = subcompose("close") {
            CloseGlassBubble(liquidGlass = liquidGlass, tint = bannerColor, onClick = onClose, backdrop = backdrop)
        }.first().measure(loose)

        // Avatar's height exactly spans display-name-top → username-bottom.
        val avatarSizeDp = with(this) { namesHeight.toDp() }
        val avatarPlaceable = subcompose("avatar") {
            ProfileAvatarGlass(
                url = author.avatarUrl, size = avatarSizeDp, liquidGlass = liquidGlass, tint = avatarColor, backdrop = backdrop,
                shape = profileIconShape(author.did),
                videoDid = author.did, videoCid = com.mediaviewer.util.ProfileStyles.of(author.did)?.iconVideo?.cid,
                onClick = onOpenAvatar,
                liveUrl = liveUrl
            )
        }.first().measure(androidx.compose.ui.unit.Constraints.fixed(namesHeight, namesHeight))
        // (Always its own square: measured within a short row's height it
        // was squeezed into an oval.)

        val stackHeight = followH + namesHeight
        val width = constraints.maxWidth
        val height = constraints.maxHeight

        // The status bubble: up and to the right of the avatar, never as
        // far as the follow button and name pills on the other side.
        val statusRoom = (width - avatarPlaceable.width - maxOf(followW, displayNamePlaceable.width) - gapPx * 2).coerceAtLeast(0)
        // Its pointer's tip sits just inside the picture's top-right edge
        // (45° round from the top); it can grow up to the banner's top.
        val stackYEstimate = ((constraints.maxHeight - stackHeight) / 2).coerceAtLeast(0)
        val tipX = (avatarPlaceable.width * 0.80f).toInt()
        val tipY = stackYEstimate + followH + (avatarPlaceable.height * 0.20f).toInt()
        val statusMaxH = (tipY + inset.roundToPx()).coerceAtLeast(0)
        // (It may grow over the name pills when a long status needs the room.)
        val statusPreferred = (statusRoom + avatarPlaceable.width - tipX).coerceAtLeast(0)
        val liveBadge = if (liveUrl == null) null else subcompose("live") { ProfileLiveBadge(avatarColor, liveUrl) }
            .firstOrNull()?.measure(androidx.compose.ui.unit.Constraints())
        val statusPlaceable = subcompose("status") {
            ProfileStatusBubble(
                status = status, isOwn = isOwnProfile, tint = avatarColor, onClick = onOpenStatus,
                preferredWidth = statusPreferred.toDp()
            )
        }.firstOrNull()?.measure(loose.copy(maxWidth = (width - tipX).coerceAtLeast(0), maxHeight = statusMaxH))

        layout(width, height) {
            // Follow button + name pills, centered vertically as one group, far right.
            val stackY = ((height - stackHeight) / 2).coerceAtLeast(0)
            if (showFollow) followPlaceable.placeRelative(width - followPlaceable.width, stackY)
            val namesY = stackY + followH
            displayNamePlaceable.placeRelative(width - displayNamePlaceable.width, namesY)
            usernamePlaceable.placeRelative(
                width - usernamePlaceable.width,
                namesY + displayNamePlaceable.height + nameGapPx
            )

            // Close bubble — top-left, vertically aligned with the follow button.
            if (showClose) closePlaceable.placeRelative(0, stackY)

            // Avatar — left-aligned, top matching the display-name pill's top.
            avatarPlaceable.placeRelative(0, namesY)
            liveBadge?.let { it.placeRelative((avatarPlaceable.width - it.width) / 2, liveBadgeTop(namesY, avatarPlaceable.width, it.height)) }

            // Status — its pointer just over the avatar's top-right.
            statusPlaceable?.let { it.placeRelative(tipX, tipY - it.height) }
        }
    }
}

/** Profile Layout 2: the height of the row under the banner holding the
 *  picture and name pills. */
private val PROFILE_LAYOUT2_ROW = 124.dp

/**
 * Profile Layout 3: the picture centered on the banner's bottom edge, the
 * display name to its left and the handle to its right — both under the
 * banner, level with the picture's lower half. Its height runs from the
 * banner's top to the bottom of whichever of them reaches lowest (place it
 * over the banner).
 */
@Composable
private fun ProfileIdentityCentered(
    author: AuthorInfo, liquidGlass: Boolean, bannerColor: Color, avatarColor: Color, isOwnProfile: Boolean,
    bannerHeight: Dp, backdrop: GlassBackdrop?,
    status: com.mediaviewer.util.ProfileStatus?, onOpenStatus: () -> Unit, onOpenAvatar: () -> Unit,
    liveUrl: String? = null
) {
    val avatarSize = 88.dp
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gap = 8.dp.roundToPx()
        val edge = PROFILE_EDGE.roundToPx()
        val w = constraints.maxWidth
        val avatar = subcompose("avatar") {
            ProfileAvatarGlass(
                url = author.avatarUrl, size = avatarSize, liquidGlass = liquidGlass, tint = avatarColor, backdrop = backdrop,
                shape = profileIconShape(author.did),
                videoDid = author.did, videoCid = com.mediaviewer.util.ProfileStyles.of(author.did)?.iconVideo?.cid,
                onClick = onOpenAvatar,
                liveUrl = liveUrl
            )
        }.first().measure(androidx.compose.ui.unit.Constraints.fixed(avatarSize.roundToPx(), avatarSize.roundToPx()))
        // Each side gets the room between the picture and the screen's edge.
        val side = ((w - avatar.width) / 2 - gap - edge).coerceAtLeast(0)
        val sideConstraints = androidx.compose.ui.unit.Constraints(maxWidth = side)
        val name = subcompose("name") {
            ProfileGlassPill(text = author.displayName, liquidGlass = liquidGlass, tint = bannerColor, fontSize = 13.sp, bold = true, backdrop = null,
                modifier = Modifier.copyOnTap(author.displayName))
        }.first().measure(sideConstraints)
        val handle = subcompose("handle") {
            ProfileGlassPill(text = "@${author.handle}", liquidGlass = liquidGlass, tint = bannerColor.copy(alpha = 0.8f), fontSize = 11.sp, bold = false, backdrop = null,
                modifier = Modifier.copyOnTap("@${author.handle}"))
        }.first().measure(sideConstraints)
        val bannerPx = bannerHeight.roundToPx()
        val avatarX = (w - avatar.width) / 2
        val avatarTop = bannerPx - avatar.height / 2
        // Level with the middle of the picture's lower half.
        val lowerMid = bannerPx + avatar.height / 4
        val nameY = (lowerMid - name.height / 2).coerceAtLeast(bannerPx + gap / 2)
        val handleY = (lowerMid - handle.height / 2).coerceAtLeast(bannerPx + gap / 2)
        val bottom = maxOf(avatarTop + avatar.height, nameY + name.height, handleY + handle.height) + gap
        // The status bubble: its pointer just over the picture's top-right.
        val tipX = avatarX + (avatar.width * 0.80f).toInt()
        val tipY = avatarTop + (avatar.height * 0.20f).toInt()
        val statusPlaceable = subcompose("status") {
            ProfileStatusBubble(status = status, isOwn = isOwnProfile, tint = avatarColor, onClick = onOpenStatus)
        }.firstOrNull()?.measure(
            androidx.compose.ui.unit.Constraints(maxWidth = (w - tipX - edge).coerceAtLeast(0), maxHeight = tipY.coerceAtLeast(0))
        )
        val liveBadge = if (liveUrl == null) null else subcompose("live") { ProfileLiveBadge(avatarColor, liveUrl) }
            .firstOrNull()?.measure(androidx.compose.ui.unit.Constraints())
        layout(w, bottom) {
            name.placeRelative(avatarX - gap - name.width, nameY)
            avatar.placeRelative(avatarX, avatarTop)
            liveBadge?.let { it.placeRelative(avatarX + (avatar.width - it.width) / 2, liveBadgeTop(avatarTop, avatar.width, it.height)) }
            handle.placeRelative(avatarX + avatar.width + gap, handleY)
            statusPlaceable?.let { it.placeRelative(tipX, tipY - it.height) }
        }
    }
}

/**
 * Profile Layout 4: compact, with the banner shown whole above it. The
 * picture sits in its own row under the banner at the left, its status
 * floating above its top-right; beside it the display name (one line, shrunk
 * to fit), the handle and the counts, spread from the picture's top edge to
 * its bottom edge. (The bio — after any "Listening to" line — runs the
 * full width under them, in the page's own bio section.)
 */
@Composable
private fun ProfileCompactIdentity(
    author: AuthorInfo, profile: com.mediaviewer.model.ProfileData?, loadingProfile: Boolean,
    liquidGlass: Boolean, avatarColor: Color, linkColor: Color, isOwnProfile: Boolean,
    isSupporter: Boolean, onOpenSupportPage: () -> Unit,
    onOpenMention: (String) -> Unit, onResolveActor: suspend (String) -> String?,
    onOpenStatus: () -> Unit, onOpenAvatar: () -> Unit,
    edit: ProfileEdit? = null, justSaved: SavedPictures? = null
) {
    val avatarSize = 88.dp
    val liveUrl = profile?.liveUrl
    // The space between the banner and this row, and between this row and the bio.
    val sectionGap = 10.dp
    // (The picture's outline and the bio line up with the posts' left edge.)
    val side = PROFILE_EDGE
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth().padding(start = side, end = side, top = sectionGap)) { constraints ->
        val w = constraints.maxWidth
        val gap = 12.dp.roundToPx()
        val avatar = subcompose("avatar") {
            val videoCid = com.mediaviewer.util.ProfileStyles.of(author.did)?.iconVideo?.cid
            ProfileAvatarGlass(
                url = edit?.avatar ?: justSaved?.avatar(author.avatarUrl) ?: author.avatarUrl,
                size = avatarSize, liquidGlass = liquidGlass, tint = avatarColor, backdrop = null,
                shape = profileIconShape(author.did),
                videoDid = author.did, videoCid = videoCid,
                videoFile = edit?.iconVideo ?: justSaved?.iconVideo(videoCid),
                onClick = onOpenAvatar,
                liveUrl = liveUrl
            ) { UploadTint(edit, icon = true, tint = avatarColor) }
        }.first().measure(androidx.compose.ui.unit.Constraints.fixed(avatarSize.roundToPx(), avatarSize.roundToPx()))
        val liveBadge = if (liveUrl == null) null else subcompose("live") { ProfileLiveBadge(avatarColor, liveUrl) }
            .firstOrNull()?.measure(androidx.compose.ui.unit.Constraints())
        val info = subcompose("info") {
            Column(verticalArrangement = Arrangement.SpaceBetween) {
                if (edit != null) {
                    NameField(
                        edit.name, { edit.name = it.take(64) },
                        androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
                        enabled = !edit.saving
                    )
                    // (The handle, and after it the pronouns, as Bluesky has them.)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NameField(
                            edit.handle, { v -> edit.handle = v.filterNot { it.isWhitespace() }.removePrefix("@") },
                            androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp),
                            enabled = !edit.saving, prefix = "@", modifier = Modifier.weight(1f)
                        )
                        Box(Modifier.width(90.dp)) {
                            NameField(
                                edit.pronouns, { v -> edit.pronouns = v.take(20) },
                                androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp),
                                enabled = !edit.saving
                            )
                            if (edit.pronouns.isEmpty()) Text("Pronouns", color = DimGray, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 2.dp))
                        }
                    }
                } else {
                ShrinkToFitRow(Modifier.fillMaxWidth()) {
                    Text(
                        author.displayName.ifBlank { author.handle }, color = Color.White, fontSize = 20.sp, lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                        modifier = Modifier.copyOnTap(author.displayName)
                    )
                }
                ShrinkToFitRow(Modifier.fillMaxWidth()) {
                    // (v4: the grey the numbers' names are, and their pronouns after it.)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "@${author.handle}", color = if (com.mediaviewer.util.UiToggles.v4Ui) DimGray else shadeText(linkColor, 0.45f), fontSize = 13.sp,
                            maxLines = 1, softWrap = false,
                            modifier = Modifier.copyOnTap("@${author.handle}")
                        )
                        profile?.pronouns?.takeIf { it.isNotBlank() }?.let { p ->
                            com.mediaviewer.ui.theme.PlainText(p, color = if (com.mediaviewer.util.UiToggles.v4Ui) DimGray else shadeText(linkColor, 0.45f), fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
                }
                if (profile != null) {
                    ShrinkToFitRow(Modifier.fillMaxWidth()) {
                        CountStat(profile.postsCount, "Posts")
                        CountStat(profile.followersCount, "Followers") { LocalOverlays.followList = FollowListRequest(author.did, followers = true) }
                        CountStat(profile.followsCount, "Following") { LocalOverlays.followList = FollowListRequest(author.did, followers = false) }
                        if (isSupporter) SupporterBadge(onClick = onOpenSupportPage)
                    }
                }
            }
        }.first().measure(androidx.compose.ui.unit.Constraints(maxWidth = (w - avatar.width - gap).coerceAtLeast(0), minHeight = avatar.height))
        val baseHeight = maxOf(avatar.height, info.height)
        val avatarY = (baseHeight - avatar.height) / 2
        val height = baseHeight
        // The status bubble: its pointer a little above and right of the
        // picture's top-right, floating over the banner.
        val tipX = (avatar.width * 0.86f).toInt()
        val tipY = avatarY + (avatar.height * 0.08f).toInt()
        val status = com.mediaviewer.util.ProfileStyles.statusOf(author.did)
        val statusPlaceable = if (status == null && !isOwnProfile) null else subcompose("status") {
            androidx.compose.animation.AnimatedVisibility(
                edit == null, enter = androidx.compose.animation.fadeIn(motion()), exit = androidx.compose.animation.fadeOut(motion())
            ) { ProfileStatusBubble(status = status, isOwn = isOwnProfile, tint = avatarColor, onClick = onOpenStatus) }
        }.firstOrNull()?.measure(
            androidx.compose.ui.unit.Constraints(maxWidth = (w - tipX).coerceAtLeast(0), maxHeight = 80.dp.roundToPx())
        )
        val shapeToggle = edit?.let { subcompose("shape") { IconShapeToggle(it, avatarColor) }.first().measure(androidx.compose.ui.unit.Constraints()) }
        // Dev Tools › Status Position (see UiToggles.statusPosition):
        // where the bubble sits against the pointer.
        val threeLines = 58.dp.roundToPx()
        layout(w, height) {
            avatar.placeRelative(0, avatarY)
            liveBadge?.let { it.placeRelative((avatar.width - it.width) / 2, liveBadgeTop(avatarY, avatar.width, it.height)) }
            info.placeRelative(avatar.width + gap, 0)
            // (On the picture's top right corner, over its edge.)
            shapeToggle?.let { it.placeRelative(avatar.width + 6.dp.roundToPx() - it.width, avatarY - it.height / 2) }
            statusPlaceable?.let {
                val y = when (com.mediaviewer.util.UiToggles.statusPosition) {
                    2 -> tipY - threeLines / 2 - it.height / 2
                    3 -> tipY - threeLines
                    4 -> tipY - it.height - 8.dp.roundToPx()
                    else -> tipY - it.height
                }
                it.placeRelative(tipX, y)
            }
        }
    }
    // (The bio follows in the page's own bio section, under "Listening to".)
}

/** How far a profile's header (banner pieces, bio, stats, tab rows) sits
 *  from the screen's sides: about as close as its posts. */
internal val PROFILE_EDGE = 6.dp

/** The height of a filter chip (All, Media…) and of the Images / Videos pill beside them. */
val FILTER_CHIP_HEIGHT = 24.dp

/** The height a profile banner's buttons and name pills are laid out at
 *  before they're scaled to the banner (see scaleToHeight). */
private val BANNER_OVERLAY_REFERENCE = 140.dp

@Composable
private fun CountStat(count: Int, label: String, onClick: (() -> Unit)? = null) {
    val tap = rememberHapticTap()
    Row(
        (if (onClick != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable { tap(); onClick() } else Modifier),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(formatCount(count), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = DimGray, fontSize = 12.sp)
    }
}

internal fun formatCount(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM".jformat(n / 1_000_000f)
    n >= 1_000     -> "%.1fK".jformat(n / 1_000f)
    else           -> n.toString()
}

@Composable
private fun EditGlassBubble(liquidGlass: Boolean, tint: Color, onClick: () -> Unit, backdrop: GlassBackdrop? = null) {
    // A pill that says "Edit", the pencil at its right.
    val shape = RoundedCornerShape(50)
    val tap = rememberHapticTap()
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxHeight().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Edit", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Default.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
    if (liquidGlass) {
        LiquidGlassSurface(
            modifier = Modifier.height(30.dp).clickable(onClick = { tap(); onClick() }),
            shape = shape, tint = tint, backdrop = backdrop
        ) { content() }
    } else {
        Box(Modifier.height(30.dp).clip(shape).background(Color.White.copy(0.14f)).clickable(onClick = { tap(); onClick() })) { content() }
    }
}

@Composable
private fun CloseGlassBubble(liquidGlass: Boolean, tint: Color, onClick: () -> Unit, backdrop: GlassBackdrop? = null) {
    val shape = CircleShape
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    if (liquidGlass) {
        LiquidGlassSurface(
            modifier = Modifier.size(30.dp).clickable(onClick = { tap(); onClick() }),
            shape = shape, tint = tint, backdrop = backdrop
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    } else {
        Box(
            Modifier.size(30.dp).clip(shape).background(Color.White.copy(0.14f)).clickable(onClick = { tap(); onClick() }),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

// ─── Small building blocks ──────────────────────────────────────────────────

/** Someone's profile icon by itself, playing if they have a video one. */
@Composable
internal fun ProfileIconImage(did: String, url: String?, shape: androidx.compose.ui.graphics.Shape, side: Dp, modifier: Modifier) =
    ProfileIconPicture(url, did, com.mediaviewer.util.ProfileStyles.of(did)?.iconVideo?.cid, shape, modifier, side)

@Composable
private fun ProfileIconPicture(
    url: Any?, videoDid: String?, videoCid: String?, shape: androidx.compose.ui.graphics.Shape, modifier: Modifier,
    /** How big it is, for a video's corners. */
    side: Dp,
    /** A video on this device, in place of the saved one. */
    videoFile: com.mediaviewer.platform.PlatformUri? = null
) {
    if (videoFile != null) {
        LoopingVideoPreview(videoFile, modifier.clip(shape), fill = true, cornerPercent = cornerPercentOf(shape, side))
        return
    }
    // A video icon is only the video (no picture under or before it:
    // switching between the two flickered).
    if (videoDid != null && videoCid != null) {
        ProfileBannerVideo(
            videoDid, videoCid, modifier.clip(shape),
            cornerPercent = cornerPercentOf(shape, side),
            still = com.mediaviewer.util.ProfileStyles.of(videoDid)?.iconVideo?.takeIf { it.cid == videoCid }?.still
        )
    } else if (url != null) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.clip(shape))
    } else {
        Box(modifier.clip(shape).background(Color.White.copy(0.15f)))
    }
}

@Composable
private fun ProfileAvatarGlass(
    url: Any?, size: Dp, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop? = null,
    /** Round, or a supporter's rounded square (see [profileIconShape]). */
    shape: androidx.compose.ui.graphics.Shape = AvatarShape,
    /** A video icon (whose, and its blob), played over the picture. */
    videoDid: String? = null, videoCid: String? = null,
    onClick: (() -> Unit)? = null,
    /** Live on Bluesky right now: the stream's link. The bubble is filled
     *  and a "Live" button over the picture opens the stream. */
    liveUrl: String? = null,
    /** A video on this device, in place of the saved one. */
    videoFile: com.mediaviewer.platform.PlatformUri? = null,
    /** Drawn over the picture, clipped to it. */
    over: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}
) {
    val tapMod = if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier
    // (Live fills with the profile's own color.)
    val liveFill = tint
    @Composable
    fun AvatarImage() {
        val inside = insideFrame(shape, 5.dp)
        ProfileIconPicture(url, videoDid, videoCid, inside, Modifier.fillMaxSize(), size - 10.dp, videoFile)
        Box(Modifier.fillMaxSize().clip(inside), content = over)
    }
    Box(Modifier.size(size)) {
        if (liquidGlass) {
            LiquidGlassSurface(modifier = Modifier.size(size).then(tapMod), shape = shape, tint = tint, backdrop = backdrop) {
                // (Live: the bubble itself is filled in.)
                if (liveUrl != null) Box(Modifier.matchParentSize().background(liveFill.copy(alpha = 0.9f)))
                Box(Modifier.fillMaxSize().padding(5.dp)) { AvatarImage() } // thick rim
            }
        } else {
            Box(
                Modifier.size(size).then(tapMod).clip(shape)
                    .background(if (liveUrl != null) liveFill else Color.Black.copy(0.5f)).padding(5.dp)
            ) { AvatarImage() }
        }
    }
}

/** The "Live" button over a live profile's icon (see [ProfileAvatarGlass]):
 *  a rounded pill in the profile's color, centered on the icon's bottom
 *  edge. Laid out by the profile layouts themselves (not inside the icon,
 *  whose bounds would cut off its tap area), over whatever is there, and
 *  tapping any part of it opens the stream. */
@Composable
private fun ProfileLiveBadge(tint: Color, url: String) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val tap = rememberHapticTap()
    Box(
        Modifier.height(LIVE_BADGE_HEIGHT).clip(RoundedCornerShape(50)).background(tint)
            .clickable { tap(); runCatching { uriHandler.openUri(url) } }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("Live", color = Color.White, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private val LIVE_BADGE_HEIGHT = 16.dp

/** Top of the Live button for an icon at [avatarTop] of [avatarSize]: its
 *  bottom edge sits on the icon bubble's bottom edge. */
private fun liveBadgeTop(avatarTop: Int, avatarSize: Int, badgeH: Int): Int = avatarTop + avatarSize - badgeH

/** Tapping copies [text] to the clipboard, with a "Copied" message. */
@Composable
private fun Modifier.copyOnTap(text: String): Modifier {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val tap = rememberHapticTap()
    return this.clip(RoundedCornerShape(14.dp)).clickable {
        if (text.isBlank()) return@clickable
        tap()
        clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
        com.mediaviewer.ui.compat.showPlatformToast(com.mediaviewer.i18n.tr("Copied"))
    }
}

@Composable
private fun ProfileGlassPill(
    text: String, liquidGlass: Boolean, tint: Color, fontSize: androidx.compose.ui.unit.TextUnit, bold: Boolean,
    modifier: Modifier = Modifier, backdrop: GlassBackdrop? = null,
    // Bug fix (per feedback): the Hub's blog title bubble used this same
    // fixed 12dp/6dp padding as the profile's full-size version even
    // though it's passed a much smaller fontSize — combined with Text's
    // default line-height (which reserves extra vertical space above/below
    // the glyphs based on the font's own metrics, not the padding here),
    // the pill ended up looking roughly twice as tall as the text inside
    // it actually needed. `compact` tightens both the padding and the
    // text's line-height together so the pill hugs its (smaller) text the
    // same way the profile's full-size pill hugs its (larger) text.
    compact: Boolean = false,
    // Feature (per feedback): blog titles need to be able to wrap onto
    // more than one line instead of always truncating to a single
    // ellipsized line — callers that want that pass a higher maxLines (and
    // usually textAlign = TextAlign.Start alongside it, see below).
    maxLines: Int = 1,
    // When non-null, the Text inside actually gets `Modifier.fillMaxWidth()`
    // — textAlign is a no-op otherwise, since a Text that only wraps to its
    // own content width has no extra room on either side to align *within*.
    // This is opt-in (only when a caller passes a non-null value) so every
    // other existing caller keeps its old shrink-to-fit-content sizing
    // unchanged.
    textAlign: TextAlign? = null,
    // Item 9 (scoped centering): LiquidGlassSurface's content now defaults
    // to TopStart again — callers that stretch this pill taller than its
    // own text (the review-page pills sized to fillMaxHeight to match a
    // sibling row's height) pass centerContent = true so their text sits
    // in the pill's middle instead of pinned to its top. The same
    // conditional applies to the non-glass fallback Box so both modes
    // read identically.
    centerContent: Boolean = false
) {
    val shape = RoundedCornerShape(14.dp)
    val padH = if (compact) 8.dp else 12.dp
    val padV = if (compact) 3.dp else 6.dp
    val contentAlignment = if (centerContent) Alignment.Center else Alignment.TopStart
    @Composable
    fun Label() {
        Text(text, color = Color.White, fontSize = fontSize, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            lineHeight = if (compact) fontSize else androidx.compose.ui.unit.TextUnit.Unspecified,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = textAlign,
            modifier = if (textAlign != null) Modifier.fillMaxWidth() else Modifier)
    }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = modifier, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = contentAlignment) {
            Box(Modifier.padding(horizontal = padH, vertical = padV), contentAlignment = Alignment.Center) { Label() }
        }
    } else {
        Box(
            modifier.clip(shape).background(Color.Black.copy(0.55f)).padding(horizontal = padH, vertical = padV),
            contentAlignment = contentAlignment
        ) { Label() }
    }
}

/** The orders a profile's posts can be in, by their number (ProfileOverlayState.postSort). */
private val PROFILE_SORTS = listOf(
    "Most liked" to Icons.Filled.Favorite,
    "Most reposted" to Icons.Filled.Repeat,
    "Most saved" to Icons.Filled.Bookmark,
    "Most comments" to Icons.Filled.ChatBubble,
    "Newest" to Icons.Filled.Schedule,
    "Oldest first" to Icons.Filled.History
)

/** What Media drops down. */
private val MEDIA_KINDS = listOf(
    PostKindFilter.MEDIA to Icons.Filled.PermMedia, PostKindFilter.IMAGES to Icons.Filled.Photo, PostKindFilter.VIDEOS to Icons.Filled.Videocam
)

/** The Posts / Reposts / Likes kind row: All, Media, Text Posts — and, for
 *  Media, the round pill at the right: Images / Videos. Neither picked
 *  shows both; picking one shows just that; tapping the picked one again
 *  (or Media) goes back to both. */
@Composable
private fun PostKindRowWithFacets(
    selected: PostKindFilter, liquidGlass: Boolean, tint: Color, onSelect: (PostKindFilter) -> Unit,
    /** Posts only: the profile has a Home tab (see ProfileHome) — a "Home"
     *  option goes first; [homeOn] = it's the one showing. */
    home: Boolean = false, homeOn: Boolean = false, onHome: (Boolean) -> Unit = {},
    /** Your own Home tab showing: Customize (or Done, while customizing)
     *  beside it, where Media's Images / Videos go. null = not offered. */
    customizing: Boolean? = null, onCustomize: (Boolean) -> Unit = {},
    /** v3: what their Sort offers, where they can be sorted. */
    sort: SortChoices? = null
) {
    val parent = selected.profileParent()
    val facets = if (parent == PostKindFilter.MEDIA && !homeOn) listOf(PostKindFilter.IMAGES, PostKindFilter.VIDEOS) else emptyList()
    val customizeLabel = customizing?.let { if (it) "Done" else "Customize" }
    // (null stands for Home.)
    // (v4 has no Text: the Timeline shows them along with the rest.)
    val options: List<PostKindFilter?> = (if (home) listOf(null) else emptyList<PostKindFilter?>()) +
        PROFILE_POST_KINDS.filter { !com.mediaviewer.util.UiToggles.v4Ui || it != PostKindFilter.TEXT_POSTS }
    fun pick(option: PostKindFilter?) {
        if (option == null) { onHome(true); return }
        if (homeOn) onHome(false)
        if (option != selected) onSelect(option)
    }
    // v4's side list: one row each; Images and Videos their own rows under
    // Media while it's picked; Sort a row like them, its choice at its end.
    if (LocalSideList.current && com.mediaviewer.util.UiToggles.v4Ui) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sideListGap())) {
            options.forEach { option ->
                SideListButton(option?.label() ?: "Home", if (option == null) homeOn else option == parent && !homeOn && (option != PostKindFilter.MEDIA || selected == PostKindFilter.MEDIA), liquidGlass, tint, small = true) { pick(option) }
                if (option == PostKindFilter.MEDIA && parent == PostKindFilter.MEDIA && !homeOn) {
                    listOf(PostKindFilter.IMAGES, PostKindFilter.VIDEOS).forEach { facet ->
                        SideListButton(facet.label(), selected == facet, liquidGlass, tint, small = true, modifier = Modifier.padding(start = 16.dp)) {
                            onSelect(if (selected == facet) PostKindFilter.MEDIA else facet)
                        }
                    }
                }
            }
            if (sort != null) SideSortButton(sort, liquidGlass, tint)
        }
        return
    }
    // Landscape's side list: Images / Videos are the Media button's own
    // right end — one button, split there.
    if (LocalSideList.current) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sideListGap())) {
            options.forEach { option ->
                SideListButton(
                    option?.label() ?: "Home", if (option == null) homeOn else option == parent && !homeOn, liquidGlass, tint, small = true,
                    trailing = when {
                        // Always there, Home picked or not (like Media's
                        // Images / Videos): from another tab it opens Home
                        // already being customized.
                        option == null && customizeLabel != null -> ({
                            MediaFacetEnd(listOf(customizeLabel), if (customizing == true && homeOn) 0 else -1) {
                                if (!homeOn) { onHome(true); onCustomize(true) } else onCustomize(customizing != true)
                            }
                        })
                        option != PostKindFilter.MEDIA -> null
                        else -> ({
                            // Always there, Media picked or not: tapping one
                            // picks Media along with that Images / Videos.
                            val sideFacets = listOf(PostKindFilter.IMAGES, PostKindFilter.VIDEOS)
                            val active = parent == PostKindFilter.MEDIA && !homeOn
                            MediaFacetEnd(sideFacets.map { it.label() }, if (active) sideFacets.indexOf(selected) else -1) { i ->
                                if (homeOn) onHome(false)
                                onSelect(if (active && sideFacets[i] == selected) PostKindFilter.MEDIA else sideFacets[i])
                            }
                        })
                    }
                ) { pick(option) }
            }
            if (sort != null) Box(Modifier.fillMaxWidth().height(38.dp)) { SortCell(sort, tint) }
        }
        return
    }
    // v4: the Reviews tab's chips, Timeline and Media at the start and Sort at
    // the end. (Media, tapped again, drops down its two halves.)
    if (com.mediaviewer.util.UiToggles.v4Ui) {
        val media = MEDIA_KINDS.indexOfFirst { it.first == selected }
        val tap = rememberHapticTap()
        @Composable
        fun Chip(label: String, on: Boolean, onClick: () -> Unit) = Box(
            Modifier.glassPanel(true, tint = if (on) tint else tint.copy(alpha = 0.4f), shape = RoundedCornerShape(12.dp))
                .clickable { tap(); onClick() }.height(FILTER_CHIP_HEIGHT).padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center
        ) { Text(label, color = if (on) Color.White else DimGray, fontSize = 11.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = PROFILE_EDGE),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                if (home) Chip("Home", homeOn) { pick(null) }
                Chip(PostKindFilter.ALL.label(), !homeOn && parent == PostKindFilter.ALL) { pick(PostKindFilter.ALL) }
                DropCell(
                    (if (media >= 0) selected else PostKindFilter.MEDIA).label(),
                    SortChoices(MEDIA_KINDS.map { (kind, icon) -> kind.label() to icon }, media) { if (homeOn) onHome(false); onSelect(MEDIA_KINDS[it].first) },
                    tint, on = !homeOn && parent == PostKindFilter.MEDIA, fromStart = true, chip = true
                ) { pick(PostKindFilter.MEDIA) }
            }
            val end: (@Composable () -> Unit)? = when {
                homeOn && customizeLabel != null -> ({
                    FacetPill(listOf(customizeLabel), if (customizing == true) 0 else -1, liquidGlass, tint) { onCustomize(customizing != true) }
                })
                sort != null && !homeOn -> ({ SortCell(sort, tint, chip = true) })
                else -> null
            }
            if (end != null) {
                Spacer(Modifier.width(8.dp))
                end()
                Spacer(Modifier.width(PROFILE_EDGE))
            }
        }
        return
    }
    if (com.mediaviewer.util.UiToggles.v3Ui && !home) {
        // (Media, tapped again, drops down its two halves.)
        val cells = PROFILE_POST_KINDS
        val media = MEDIA_KINDS.indexOfFirst { it.first == selected }
        EdgeCells(
            cells.map { it.label() }, cells.indexOf(parent), tint, fit = true, end = sort?.let { { SortCell(it, tint) } },
            drops = mapOf(cells.indexOf(PostKindFilter.MEDIA) to {
                DropCell(
                    (if (media >= 0) selected else PostKindFilter.MEDIA).label(),
                    SortChoices(MEDIA_KINDS.map { (kind, icon) -> kind.label() to icon }, media) { onSelect(MEDIA_KINDS[it].first) },
                    tint, on = parent == PostKindFilter.MEDIA, fromStart = true
                ) { onSelect(PostKindFilter.MEDIA) }
            })
        ) { if (cells[it] != selected) onSelect(cells[it]) }
        return
    }
    ProfileSubFilterRow(
        options = options, selected = if (homeOn) null else parent,
        liquidGlass = liquidGlass, tint = tint, labelOf = { it?.label() ?: "Home" },
        onSelect = { pick(it) },
        trailing = when {
            homeOn && customizeLabel != null -> ({
                FacetPill(listOf(customizeLabel), if (customizing == true) 0 else -1, liquidGlass, tint) { onCustomize(customizing != true) }
            })
            facets.isEmpty() -> null
            else -> ({
                FacetPill(facets.map { it.label() }, facets.indexOf(selected), liquidGlass, tint) { i ->
                    onSelect(if (facets[i] == selected) PostKindFilter.MEDIA else facets[i])
                }
            })
        }
    )
}

/** The end of the side list's Media button: Images | Videos, split from it
 *  (and each other) by thin lines, running its full height. */
@Composable
private fun MediaFacetEnd(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val tap = rememberHapticTap()
    Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, label ->
            Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 8.dp).background(Color.White.copy(alpha = 0.25f)))
            val on = i == selected
            Box(
                Modifier.fillMaxHeight()
                    .background(if (on) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { tap(); onSelect(i) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) Color.White else DimGray, fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

/**
 * Side-by-side choices in one fully round bubble, split by thin lines —
 * set apart from the ordinary filter chips beside it.
 */
@Composable
private fun FacetPill(labels: List<String>, selected: Int, liquidGlass: Boolean, tint: Color, onSelect: (Int) -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(50)
    // (The side list: a row of its own, full width.)
    val side = LocalSideList.current
    Row(
        Modifier.then(if (side) Modifier.fillMaxWidth() else Modifier).height(FILTER_CHIP_HEIGHT)
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = tint.copy(alpha = 0.7f), shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.08f))
            )
            .then(if (com.mediaviewer.util.UiToggles.v3Ui) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), shape))
            .clip(shape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { i, label ->
            if (i > 0 && com.mediaviewer.util.UiToggles.v3Ui) Box(Modifier.width(1.dp).fillMaxHeight().background(v3Bar(tint)))
            else if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 5.dp).background(Color.White.copy(alpha = 0.25f)))
            val on = i == selected
            Box(
                Modifier.then(if (side) Modifier.weight(1f) else Modifier)
                    .background(cellFill(on, tint, v2On = Color.White.copy(alpha = 0.16f)))
                    .clickable { tap(); onSelect(i) }
                    .fillMaxHeight()
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) Color.White else DimGray, fontSize = 11.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ProfileTabsRow(
    tabs: List<MainViewModel.ProfileTab>, selected: MainViewModel.ProfileTab, liquidGlass: Boolean, tint: Color,
    onSelect: (MainViewModel.ProfileTab) -> Unit,
    /** Landscape: the Reviews button's own right end is Reviews | Backlog
     *  (like Media's Images | Videos) when the profile has both;
     *  [backlogSelected] says which of the two is showing. */
    reviewsHaveBacklog: Boolean = false, backlogSelected: Boolean = false
) {
    // Landscape's side list: the tabs as an even list of buttons.
    if (LocalSideList.current) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sideListGap())) {
            tabs.forEach { tab ->
                val split = tab == MainViewModel.ProfileTab.REVIEWS && reviewsHaveBacklog
                // Reviews with a Backlog: the button split evenly down the
                // middle, one half each, so either is a single tap away.
                if (split) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SideListButton("Reviews", tab == selected && !backlogSelected, liquidGlass, tint, Modifier.weight(1f)) {
                        onSelect(MainViewModel.ProfileTab.REVIEWS)
                    }
                    SideListButton("Backlog", tab == selected && backlogSelected, liquidGlass, tint, Modifier.weight(1f)) {
                        onSelect(MainViewModel.ProfileTab.BACKLOG)
                    }
                } else SideListButton(tab.label(), tab == selected, liquidGlass, tint) { onSelect(tab) }
            }
        }
        return
    }
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = PROFILE_EDGE, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tabs.forEach { tab ->
            val isSelected = tab == selected
            val shape = RoundedCornerShape(20.dp)
            Box(
                Modifier
                    .then(
                        if (liquidGlass) Modifier.glassPanel(true, tint = if (isSelected) tint else tint.copy(alpha = 0.4f), shape = shape)
                        else Modifier.clip(shape).background(if (isSelected) Color.White.copy(0.15f) else Color.White.copy(0.06f))
                    )
                    .clickable { tap(); onSelect(tab) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(tab.label(), color = if (isSelected) Color.White else DimGray, fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

// ─── Icon-only profile tab row (new default layout) ────────────────────────
// One 48dp row, two independently horizontally-scrolling halves:
//   LEFT  — the content-type filter for whichever source is selected (what
//           used to be the text-label sub-filter row underneath the tabs),
//           now icon bubbles. Scrolls on its own since Reviews/Backlog can
//           have more filters than fit on screen.
//   RIGHT — the post *source*: Posts, Reposts, Likes, Blogs, Reviews
//           (filled star), Backlog (outline star), Vods. Drawn on top of
//           the left row in a floating capsule, right-aligned, and sized to
//           its own content (not stretched or scrolled) so every source
//           icon is always visible without needing a scroll gesture.
// Blogs has no left-side filters at all (Blogs posts aren't bucketed by
// type) — selecting it just leaves the left side empty.
private fun MainViewModel.ProfileTab.icon() = when (this) {
    MainViewModel.ProfileTab.POSTS   -> Icons.Filled.GridOn
    MainViewModel.ProfileTab.REPOSTS -> Icons.Filled.Repeat
    MainViewModel.ProfileTab.LIKES   -> Icons.Filled.Favorite
    MainViewModel.ProfileTab.BLOGS   -> Icons.Filled.Article
    MainViewModel.ProfileTab.REVIEWS -> Icons.Filled.Star       // filled star, per spec
    MainViewModel.ProfileTab.BACKLOG -> Icons.Filled.StarBorder // unfilled star, per spec
    MainViewModel.ProfileTab.VODS    -> Icons.Filled.OndemandVideo
    MainViewModel.ProfileTab.MUSIC_HISTORY -> Icons.Filled.MusicNote
    MainViewModel.ProfileTab.LISTS_FEEDS -> Icons.Filled.GridOn
}
private fun PostKindFilter.icon() = when (this) {
    PostKindFilter.ALL               -> Icons.Filled.Apps
    PostKindFilter.IMAGES            -> Icons.Filled.Photo
    PostKindFilter.TEXT_POSTS        -> Icons.Filled.Chat
    PostKindFilter.HORIZONTAL_VIDEOS -> Icons.Filled.CropLandscape
    PostKindFilter.VERTICAL_VIDEOS   -> Icons.Filled.CropPortrait
    PostKindFilter.MEDIA             -> Icons.Filled.Photo
    PostKindFilter.VIDEOS            -> Icons.Filled.Videocam
    PostKindFilter.TEXT_ONLY         -> Icons.Filled.Chat
    PostKindFilter.POLLS             -> Icons.Filled.Chat
}
private fun MediaKindFilter.icon() = when (this) {
    MediaKindFilter.ALL    -> Icons.Filled.Apps
    MediaKindFilter.IMAGES -> Icons.Filled.Photo
    MediaKindFilter.VIDEOS -> Icons.Filled.Videocam
}
private fun ReviewKindFilter.icon() = when (this) {
    ReviewKindFilter.ALL    -> Icons.Filled.Apps
    ReviewKindFilter.MOVIES -> Icons.Filled.Theaters
    ReviewKindFilter.TV     -> Icons.Filled.Tv
    ReviewKindFilter.GAMES  -> Icons.Filled.SportsEsports
    ReviewKindFilter.MUSIC  -> Icons.Filled.MusicNote
    ReviewKindFilter.BOOKS  -> Icons.Filled.MenuBook
}

/** One circular icon-only bubble — the shared building block for both
 *  halves of [ProfileIconTabRow]. */
@Composable
private fun IconTabBubble(
    icon: androidx.compose.ui.graphics.vector.ImageVector, contentDescription: String,
    isSelected: Boolean, liquidGlass: Boolean, tint: Color, size: Dp = 34.dp, onClick: () -> Unit
) {
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    Box(
        Modifier
            .size(size)
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = if (isSelected) tint else tint.copy(alpha = 0.4f), shape = CircleShape)
                else Modifier.clip(CircleShape).background(if (isSelected) Color.White.copy(0.18f) else Color.White.copy(0.07f))
            )
            .clickable(onClick = { tap(); onClick() }),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = if (isSelected) Color.White else DimGray, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ProfileIconTabRow(
    tabs: List<MainViewModel.ProfileTab>, selectedTab: MainViewModel.ProfileTab, onSelectTab: (MainViewModel.ProfileTab) -> Unit,
    liquidGlass: Boolean, tint: Color,
    postKindFilter: PostKindFilter, onSelectPostKindFilter: (PostKindFilter) -> Unit, visiblePostFilters: List<PostKindFilter>,
    mediaKindFilter: MediaKindFilter, onSelectMediaKindFilter: (MediaKindFilter) -> Unit, visibleMediaFilters: List<MediaKindFilter>,
    reviewKindFilter: ReviewKindFilter, onSelectReviewKindFilter: (ReviewKindFilter) -> Unit,
    visibleReviewFilters: List<ReviewKindFilter>, visibleBacklogFilters: List<ReviewKindFilter>
) {
    Box(Modifier.fillMaxWidth().height(52.dp)) {
        // LEFT — content-type filter icons for the currently selected
        // source. Right-padded generously so its last icon can still
        // scroll out from underneath the floating source capsule on the
        // right rather than being permanently hidden behind it.
        Row(
            Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (selectedTab) {
                MainViewModel.ProfileTab.POSTS -> if (visiblePostFilters.size > 1) {
                    visiblePostFilters.forEach { f ->
                        IconTabBubble(f.icon(), f.label(), f == postKindFilter, liquidGlass, tint) { onSelectPostKindFilter(f) }
                    }
                }
                MainViewModel.ProfileTab.REPOSTS, MainViewModel.ProfileTab.LIKES -> if (visibleMediaFilters.size > 1) {
                    visibleMediaFilters.forEach { f ->
                        IconTabBubble(f.icon(), f.label(), f == mediaKindFilter, liquidGlass, tint) { onSelectMediaKindFilter(f) }
                    }
                }
                MainViewModel.ProfileTab.REVIEWS -> visibleReviewFilters.forEach { f ->
                    IconTabBubble(f.icon(), f.label(), f == reviewKindFilter, liquidGlass, tint) { onSelectReviewKindFilter(f) }
                }
                MainViewModel.ProfileTab.BACKLOG -> visibleBacklogFilters.forEach { f ->
                    IconTabBubble(f.icon(), f.label(), f == reviewKindFilter, liquidGlass, tint) { onSelectReviewKindFilter(f) }
                }
                // Blogs/Vods: no content-type filter, left side stays empty.
                else -> {}
            }
            // Lets the leftmost/rightmost icons clear the floating source
            // capsule on the right when scrolled all the way over.
            Spacer(Modifier.width(148.dp))
        }
        // RIGHT — post source icons, floating over the left row in their
        // own capsule. Not given horizontalScroll: per spec this side is
        // meant to size itself to fit every source icon without scrolling.
        Row(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(vertical = 8.dp, horizontal = 6.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(OledBlack.copy(alpha = 0.82f))
                .padding(horizontal = 5.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            tabs.forEach { tab ->
                IconTabBubble(tab.icon(), tab.label(), tab == selectedTab, liquidGlass, tint, size = 32.dp) { onSelectTab(tab) }
            }
        }
    }
}

// ─── Results ─────────────────────────────────────────────────────────────────

/**
 * Adds the selected tab's results directly into the profile's single outer
 * [LazyColumn] (see [ProfileOverlay]) — grid tabs are laid out as one item
 * per row-of-3 so the whole page, media grid included, is one continuous
 * lazily-loaded scroll instead of a nested independently-scrolling grid.
 */
private fun LazyListScope.profileResultsContent(
    state: MainViewModel.ProfileOverlayState,
    liquidGlass: Boolean,
    profileTint: Color,
    mediaKindFilter: MediaKindFilter,
    postKindFilter: PostKindFilter,
    reviewKindFilter: ReviewKindFilter,
    onLoadMore: () -> Unit,
    onTapItem: (List<MediaItem>, Int) -> Unit,
    onSeedSubImageIndex: (String, Int) -> Unit,
    onOpenBlog: (LeafletBlog) -> Unit,
    onOpenReview: (PopfeedReview) -> Unit,
    onOpenTitle: (PopfeedBacklogItem) -> Unit = {},
    /** Music History: a listen was pressed and held (null = not your profile). */
    onLongPressTrack: ((RockskyTrack) -> Unit)? = null,
    /** Music History: a cover was double-tapped (null = not your profile). */
    onDoubleTapCover: ((RockskyTrack) -> Unit)? = null,
    // Adjustment #5: the interaction bar's Grid button is now a 3-way cycle
    // remembered per (tab, sub-tab) — ProfileOverlay owns that map as a
    // file-level shared map (sharedGridModes) so the choice applies to
    // every profile's same tab/sub-tab, and hands back just this tab's
    // current mode for whichever PostKindFilter is asked about. See PostKindFilter.isMasonryKind()/
    // isListKind() and postsLayoutRows below for what each index means.
    gridModeFor: (PostKindFilter) -> Int = { 0 },
    // Fix (per feedback): "Rounded grid tiles" setting — forwarded to the
    // square grid (profileMediaGridRows) below.
    roundedGridTiles: Boolean = false,
    savedFeedUris: Set<String> = emptySet(),
    listActions: Map<String, String> = emptyMap(),
    onOpenListEntry: (com.mediaviewer.model.ProfileListEntry) -> Unit = {},
    onListEntryAction: (com.mediaviewer.model.ProfileListEntry) -> Unit = {},
    /** Landscape: the window's width (more columns); 0 in portrait. */
    wideDp: Int = 0
) {
    // Lists/Feeds keeps its own state (not a ProfileTabState) and has its
    // own loading/empty rows.
    if (state.selectedTab == MainViewModel.ProfileTab.LISTS_FEEDS) {
        profileListsRows(
            state = state, liquidGlass = liquidGlass, tint = profileTint,
            savedFeedUris = savedFeedUris, listActions = listActions,
            onOpen = onOpenListEntry, onAction = onListEntryAction, wideDp = wideDp
        )
        return
    }
    val tabState = state.tabStates[state.selectedTab]

    // Shared by both the Posts and Reposts/Likes branches below (feature
    // request #5 made Reposts/Likes use the exact same sub-tabs and
    // per-filter layouts Posts does) — picks one of five layouts per
    // PostKindFilter, and within the ALL/IMAGES/TEXT_POSTS sub-tabs, one of
    // three further layouts per that sub-tab's own remembered grid-mode
    // index (adjustment #5). HORIZONTAL_VIDEOS is always the list.
    fun postsLayoutRowsInner(allItems: List<MediaItem>, loading: Boolean) {
        // v4: the Timeline sub-tab, the posts one under the other (see TimelineFeed).
        if (com.mediaviewer.util.UiToggles.v4Ui && postKindFilter == PostKindFilter.ALL) {
            postsTimelineRows(allItems, loading, profileTint, onTapItem, onLoadMore, wide = wideDp > 0)
            return
        }
        sharedPostResults(
            items = allItems, loading = loading, filter = postKindFilter, gridMode = gridModeFor(postKindFilter),
            tint = profileTint, liquidGlass = liquidGlass, roundedGridTiles = roundedGridTiles,
            onTapItemAt = onTapItem, onSeedSubImageIndex = onSeedSubImageIndex, onLoadMore = onLoadMore,
            wideDp = wideDp
        )
    }
    fun postsLayoutRows(allItems: List<MediaItem>, loading: Boolean) {
        // Whether this tab has nothing left to load — lets an empty filter
        // say "none" instead of looking for more forever.
        filterRowsExhausted = tabState != null && tabState.loaded && tabState.cursor == null && !tabState.loading
        postsLayoutRowsInner(allItems, loading)
        filterRowsExhausted = false
    }

    when (state.selectedTab) {
        // Profile "Posts" tab redesign: one tab, one fetch, one unfiltered
        // items list — which layout renders is decided purely by the
        // sub-filter row (PostKindFilter) plus that sub-tab's own
        // remembered grid-mode (postsLayoutRows above), same "pass the
        // predicate in, keep indices pointing at the real list" contract
        // as the old Media/Reposts/Likes grid used.
        MainViewModel.ProfileTab.POSTS -> {
            postsLayoutRows(tabState?.items ?: emptyList(), tabState?.loading == true)
        }
        // Feature request #5: Reposts and Likes share the exact same
        // sub-tabs (PostKindFilter) and the exact same per-filter layouts
        // as Posts, instead of their own separate MediaKindFilter + one
        // generic 3-wide square grid — same branch as POSTS above, just
        // reading this tab's own tabState.
        MainViewModel.ProfileTab.REPOSTS, MainViewModel.ProfileTab.LIKES -> {
            postsLayoutRows(tabState?.items ?: emptyList(), tabState?.loading == true)
        }
        // (Landscape: blogs, reviews and VODs sit side by side, about
        // 460 dp each, filling the window — see landscapeGridRows.)
        MainViewModel.ProfileTab.BLOGS -> {
            landscapeGridRows(tabState?.blogs ?: emptyList(), Landscape.textCardLanes(wideDp), key = { "blog_${it.uri}" },
                rowModifier = Modifier.padding(horizontal = 6.dp), spacing = 0.dp) { blog, cell ->
                // Item 7: rims/background reflect the blog's own thumbnail
                // color when it has one, same as Reviews — falling back to
                // this profile's own avatar color (via the shared
                // fallbackAvatarUrl param) when the blog has no thumbnail
                // of its own to pull a color from.
                BlogBubble(blog = blog, liquidGlass = liquidGlass, fallbackAvatarUrl = state.author.avatarUrl, onOpenBlog = onOpenBlog,
                    fallbackTint = profileTint,
                    modifier = cell.fillMaxWidth().then(if (wideDp > 0) Modifier.shrinkToWidth(Landscape.TEXT_CARD_REFERENCE) else Modifier).padding(horizontal = if (wideDp > 0) 6.dp else 12.dp, vertical = 5.dp))
            }
        }
        MainViewModel.ProfileTab.REVIEWS -> {
            val reviews = (tabState?.reviews ?: emptyList()).filter { reviewKindFilter.matchesReview(it) }
            // (v3: as Search's Titles are, each with its own stars.)
            if (com.mediaviewer.util.UiToggles.v3Ui) titleRows(reviews, "review", Landscape.posterLanes(wideDp), { it.uri }) { review, cell -> ReviewTile(review, profileTint, onOpenReview, cell) }
            else landscapeGridRows(reviews, Landscape.textCardLanes(wideDp), key = { "review_${it.uri}" },
                rowModifier = Modifier.padding(horizontal = 6.dp), spacing = 0.dp) { review, cell ->
                ReviewRow(review = review, liquidGlass = liquidGlass, onOpenReview = onOpenReview,
                    modifier = cell.then(if (wideDp > 0) Modifier.shrinkToWidth(Landscape.TEXT_CARD_REFERENCE) else Modifier).padding(horizontal = if (wideDp > 0) 6.dp else 12.dp, vertical = 5.dp))
            }
        }
        MainViewModel.ProfileTab.BACKLOG -> {
            val backlog = (tabState?.backlog ?: emptyList()).filter { reviewKindFilter.matchesBacklog(it) }
            if (com.mediaviewer.util.UiToggles.v3Ui) titleRows(backlog, "backlog", Landscape.posterLanes(wideDp), { it.uri }) { item, cell -> BacklogTile(item, profileTint, onOpenTitle, cell) }
            else profileBacklogGridRows(items = backlog, liquidGlass = liquidGlass, onOpenTitle = onOpenTitle,
                columns = Landscape.posterLanes(wideDp))
        }
        MainViewModel.ProfileTab.VODS -> {
            landscapeGridRows(tabState?.vods ?: emptyList(), Landscape.textCardLanes(wideDp), key = { "vod_${it.uri}" },
                rowModifier = Modifier.padding(horizontal = 6.dp), spacing = 0.dp) { vod, cell ->
                VodBubble(vod = vod, liquidGlass = liquidGlass, tint = profileTint,
                    modifier = cell.then(if (wideDp > 0) Modifier.shrinkToWidth(Landscape.TEXT_CARD_REFERENCE) else Modifier).padding(horizontal = if (wideDp > 0) 6.dp else 12.dp, vertical = 5.dp))
            }
        }
        MainViewModel.ProfileTab.MUSIC_HISTORY -> {
            if (state.musicYear != 0) {
                // "Top <year>": that year's Rocksky Wrapped.
                profileMusicWrappedRows(
                    year = state.musicYear, wrapped = state.musicWrapped[state.musicYear],
                    liquidGlass = liquidGlass, tint = profileTint
                )
            } else {
            // Item 16/7: songs are list-only (the old 1/2/3-column
            // Grid-button cycle was removed per feedback) — see
            // profileMusicHistoryRows for the pagination/key fix.
            profileMusicHistoryRows(
                tracks = tabState?.musicHistory ?: emptyList(), loading = tabState?.loading ?: false,
                liquidGlass = liquidGlass, tint = profileTint, onLoadMore = onLoadMore,
                onLongPress = onLongPressTrack,
                onDoubleTapCover = onDoubleTapCover,
                columns = Landscape.textCardLanes(wideDp)
            )
            }
        }
        MainViewModel.ProfileTab.LISTS_FEEDS -> {} // handled above
    }

    val isEmpty = tabState != null &&
        tabState.items.isEmpty() && tabState.blogs.isEmpty() && tabState.reviews.isEmpty() &&
        tabState.backlog.isEmpty() && tabState.vods.isEmpty() && tabState.musicHistory.isEmpty()
    if (tabState == null || (tabState.loading && isEmpty)) {
        item(key = "results_loading") {
            Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 1.5.dp)
                    // A sorted Posts tab reading the account's posts.
                    if (state.selectedTab == MainViewModel.ProfileTab.POSTS) state.sortProgress?.let { n ->
                        Spacer(Modifier.height(10.dp))
                        Text(if (n == 0) "Sorting posts…" else "Sorting posts… $n", color = DimGray, fontSize = 13.sp)
                    }
                }
            }
        }
    } else if (tabState.loaded && isEmpty) {
        item(key = "results_empty") {
            Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
                Text("Nothing here yet", color = DimGray, fontSize = 13.sp)
            }
        }
    }
}

private fun LazyListScope.profileMediaGridRows(
    items: List<MediaItem>, loading: Boolean, profileTint: Color, liquidGlass: Boolean,
    onTapItem: (List<MediaItem>, Int) -> Unit, onLoadMore: () -> Unit,
    filter: (MediaItem) -> Boolean = { true },
    // Fix (per feedback): the "Rounded grid tiles" setting — off by default,
    // so square-grid tiles are flat squares with no outline; on keeps the
    // old rounded + outlined look.
    roundedGridTiles: Boolean,
    // Fix (per feedback): multi-image posts are swipeable right in the
    // square grid, like Pinterest mode — needs the sub-image seed callback.
    onSeedSubImageIndex: (String, Int) -> Unit,
    /** 3 in portrait; more in landscape. */
    columns: Int = 3
) {
    val matched = items.filter(filter)
    // Fix (per feedback): flat squares by default — no rounded corners, no
    // outline (ThumbBox/SwipeableThumbBox skip the rim entirely when
    // rounded is false).
    val shape = if (roundedGridTiles) RoundedCornerShape(10.dp) else RoundedCornerShape(0.dp)

    // Edge case: a sub-filter (e.g. "Videos") can match nothing in the
    // currently-loaded page even though `items` itself isn't empty — in
    // that case `rows` is empty too, so the itemsIndexed loop below never
    // renders a row and its own near-the-end onLoadMore trigger never
    // fires. Without this, a filter that happens to match zero items on the
    // current page would just show a dead-end empty grid instead of
    // continuing to page in looking for a match.
    emptyAfterFilterLoadMore(this, matched, items, loading, onLoadMore, "grid_filtered_empty_loadmore")

    val rows = matched.mapIndexed { i, item -> i to item }.chunked(columns)
    itemsIndexed(rows, key = { i, row -> "grid_row_${columns}_${i}_${row.firstOrNull()?.first ?: i}" }) { rowIndex, row ->
        // Fire load-more once we're rendering near the last few rows.
        if (!loading && items.isNotEmpty() && rowIndex >= rows.size - 4) {
            LaunchedEffect(rowIndex, matched.size) { onLoadMore() }
        }
        Row(Modifier.fillMaxWidth()) {
            row.forEach { (localIndex, item) ->
                // Fix (per feedback): multi-image posts page through their
                // images right in the square grid (same as Pinterest mode)
                // instead of only ever showing the first one.
                val cellModifier = Modifier.weight(1f).aspectRatio(1f)
                if (item.mediaGroup.size > 1) {
                    SwipeableThumbBox(item, profileTint, shape, cellModifier, liquidGlass,
                        onSeedSubImageIndex = onSeedSubImageIndex, rounded = roundedGridTiles,
                        onClick = { onTapItem(matched, localIndex) })
                } else {
                    ThumbBox(item, profileTint, shape, cellModifier, liquidGlass, rounded = roundedGridTiles, playIconSize = 16.dp) {
                        onTapItem(matched, localIndex)
                    }
                }
            }
            // Pad out a short last row so cells keep their square aspect ratio and stay left-aligned.
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    // Same fix as the Text Posts tab: only show this "load more" spinner
    // once there are already items on screen, since the very first load
    // (items empty) is already covered by the shared "results_loading"
    // spinner — showing both at once rendered two spinners at once.
    if (loading && items.isNotEmpty()) {
        item(key = "grid_loading_more") {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
        }
    }
}

// ─── Posts tab: shared row helpers ──────────────────────────────────────────
// Every one of the four helpers below, like profileMediaGridRows above,
// filters `items` down to `matched` and always calls onTapItem with that
// exact matched list plus a *local* index into it — never the original
// index into the tab's full, unfiltered item list. This is what keeps the
// post pager scoped to only what a given sub-tab actually showed (feature
// request #5): opening a post from, say, Vertical Videos hands the pager
// precisely the vertical videos list, so swiping through afterward can only
// ever reach more of that same list, never images/text/horizontal videos
// the sub-tab had filtered out. Each also fires onLoadMore once it's
// rendering near its own tail, and shows the same "empty-after-filter, keep
// paging" fallback as the old grid.

/** A stand-in aspect ratio for tiles that don't carry a real one — clamped
 *  so a bad/extreme value from a source API can't blow up a whole masonry
 *  row's height. Text posts default to a slightly-portrait card since they
 *  have no natural media shape of their own. */
private fun MediaItem.tileAspectRatio(): Float = when {
    // A Textshot with emoji keeps the Textshot picture's own shape (usually a square).
    isEmojiTextshot -> (aspectRatio ?: 1f).coerceIn(0.2f, 5f)
    isTextOnly -> 0.8f
    else -> aspectRatio?.takeIf { it in 0.2f..5f } ?: 1f
}

/** Height estimate used only for the masonry's greedy column-balancing
 *  pass (see postsPinterestGridRows) — never for actual render size.
 *  Image/video tiles use their real aspect ratio, same as before. Text
 *  posts don't have a fixed-size box anymore (CompactTextPostBubble sizes
 *  itself to its own text, per feedback), so this is a rough per-line
 *  estimate at the compact bubble's narrow width/small font instead —
 *  just needs to be roughly proportional to how tall that bubble will
 *  actually end up, not exact. */
private fun MediaItem.estimatedMasonryHeightUnits(): Float = if (isTextOnly && !isEmojiTextshot) {
    // (The opened post's card, ~370 dp wide: its 19 sp lines plus
    // padding — see TimelineShapedTextTile.)
    val lines = kotlin.math.ceil(text.length.coerceAtLeast(1) / 26f) + text.count { it == '\n' }
    ((lines * 26f + 52f) / 370f).coerceAtMost(1.6f)
} else {
    1f / tileAspectRatio()
}

/** Matches the exact rim recipe every glass button/pill in the app already
 *  uses (see Modifier.glassPanel in GlassTheme.kt) — same 1.dp width, same
 *  three-stop tint/white/tint gradient, same rim-intensity setting — so a
 *  grid tile's outline reads as the same weight and vividness as the rest
 *  of the UI instead of a fainter, flatter one-off. Bug fix (per feedback):
 *  grid tiles previously used a flat, dim `tint.copy(alpha = 0.4f)` border,
 *  which was the same 1.dp width as button rims but far less visible next
 *  to them because of that low, non-gradient opacity. */
private fun Modifier.tileRim(tint: Color, shape: RoundedCornerShape, liquidGlass: Boolean): Modifier = composed {
    if (com.mediaviewer.util.UiToggles.v3Ui) return@composed this
    if (!liquidGlass) return@composed this.border(1.dp, Color.White.copy(alpha = 0.35f), shape)
    val rimIntensity = LocalGlassRimIntensity.current
    // (Web: a flat rim of the same color — see LiteGlass.)
    if (!LiteGlass.LIVE) return@composed this.border(1.dp, wash(tint, 0.8f * rimIntensity), shape)
    this.border(
        width = 1.dp,
        brush = Brush.linearGradient(listOf(tint.copy(alpha = 0.85f * rimIntensity), Color.White.copy(alpha = 0.5f * rimIntensity), tint.copy(alpha = 0.7f * rimIntensity))),
        shape = shape
    )
}

/** Set (only while a profile tab's rows are being built) when that tab has
 *  loaded everything — see profileResultsContent's postsLayoutRows. */
private var filterRowsExhausted = false

/** A post-type filter with nothing in it yet: keeps loading more of the
 *  profile until something turns up, and says so plainly once everything
 *  has been loaded and there's still nothing. */
private fun <T> emptyAfterFilterLoadMore(
    scope: LazyListScope, matched: List<T>, rawItems: List<*>, loading: Boolean, onLoadMore: () -> Unit, key: String
) {
    if (matched.isNotEmpty() || rawItems.isEmpty()) return
    val exhausted = filterRowsExhausted
    scope.item(key = key) {
        Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
            if (exhausted && !loading) {
                Text("No posts of this type", color = DimGray, fontSize = 13.sp)
            } else {
                if (!loading) LaunchedEffect(rawItems.size) { onLoadMore() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 1.5.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Looking for more…", color = DimGray, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ThumbBox(item: MediaItem, tint: Color, shape: RoundedCornerShape, modifier: Modifier, liquidGlass: Boolean, playIconSize: Dp = 18.dp, rounded: Boolean = true, onClick: () -> Unit) {
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    @Suppress("NAME_SHADOWING") val shape = if (com.mediaviewer.util.UiToggles.v3Ui) RoundedCornerShape(0.dp) else shape
    // A video plays while it's hovered or held (see videoPreviewTrigger).
    val previewUrl = item.videoPlaylistUrl?.takeIf { item.isVideo && !item.nsfwBlurred(LocalHateFunBlurNsfw.current) }
    var previewing by remember(item.id) { mutableStateOf(false) }
    Box(
        modifier
            .flightTile(item.id)
            .clip(shape)
            .postSelectable(item, shape)
            .then(if (previewUrl != null) Modifier.videoPreviewTrigger { previewing = it } else Modifier)
            // A subtle fill behind the image (rather than nothing) so a post
            // whose thumbnail fails to resolve — a dead link, a repost of
            // now-deleted media — reads as "no preview" instead of a stark
            // empty void with just an outline around it.
            .background(Color.White.copy(alpha = 0.05f))
            // Fix (per feedback): with the "Rounded grid tiles" setting off,
            // square-grid tiles are flat — no rounded corners (the caller
            // passes a 0.dp shape) and no outline at all.
            .then(if (rounded) Modifier.tileRim(tint, shape, liquidGlass) else Modifier)
            .clickable(onClick = { if (!PostSelection.active) { tap(); onClick() } })
    ) {
        // Bug fix: the NSFW cover used to be a solid, already-opaque black
        // box that was itself given a `.blur()` — blurring a flat single
        // color box against its own square edge does essentially nothing
        // visible (no edges inside it to soften), so it rendered as a plain
        // grey/dim tint instead of an actual blur of the thumbnail
        // underneath. The blur now applies to the thumbnail content itself
        // (same technique MainFeedScreen's pager uses for its own NSFW/
        // blocked blur), with a light scrim on top just to guarantee it
        // reads as fully obscured even for a low-detail thumbnail a blur
        // alone might not fully hide.
        val blurNsfw = item.nsfwBlurred(LocalHateFunBlurNsfw.current)
        val contentModifier = Modifier.fillMaxSize().let { if (blurNsfw) it.blur(80.dp) else it }
        if (item.isEmojiTextshot) {
            // Textshot with custom emoji: show the posted picture (its text
            // would lose the emoji), not the alt-text shortcodes.
            Box(contentModifier.background(OledBlack)) {
                TextshotEmojiImage(item.textshotImageUrl, cornerRadius = postGap(10.dp), modifier = Modifier.fillMaxSize())
            }
        } else if (item.isTextOnly) {
            // A square text bubble in the uploader's own color, inset in the
            // tile, with ALL of their words scaled to fit inside it.
            val authorTint = if (item.author.did.isNotBlank()) rememberAuthorProfileTint(item.author.did, item.author.avatarUrl) else tint
            // (v3: it fills the tile.)
            val bubbleShape = RoundedCornerShape(postGap(12.dp))
            Box(contentModifier.background(OledBlack).padding(postGap(5.dp))) {
                Box(
                    Modifier.fillMaxSize()
                        .textPostFill(authorTint, bubbleShape)
                        .clip(bubbleShape)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    FittedPostText(item.text, maxSp = 15f, minSp = 2f, modifier = Modifier.fillMaxSize(), facets = item.facets)
                }
            }
        } else {
            val thumb = item.mediaGroup.firstOrNull()?.thumbUrl?.ifBlank { item.mediaGroup.firstOrNull()?.mediaUrl }
                ?: item.thumbUrl.ifBlank { item.mediaUrl }
            if (thumb.isNotBlank()) {
                SoonPicture(thumb, contentModifier)
            }
        }
        if (previewing && previewUrl != null) VideoTilePreview(previewUrl, Modifier.matchParentSize())
        if (!blurNsfw) {
            if (item.isVideo) {
                VideoCoverBadge(iconSize = (playIconSize - 4.dp).coerceAtLeast(12.dp), modifier = Modifier.align(Alignment.BottomEnd).padding(if (LocalTinyTiles.current) 0.dp else 6.dp))
            }
            if (item.mediaGroup.size > 1) {
                MultiImageCountBadge(count = item.mediaGroup.size, modifier = Modifier.align(Alignment.BottomEnd).padding(if (LocalTinyTiles.current) 0.dp else 6.dp))
            }
        }
        // Feature request #8: rendered last so it sits on top of everything
        // else — a light scrim (not the whole effect on its own anymore,
        // the blur above now does the actual obscuring) just to even out
        // any thumbnail that's still readable through the blur alone.
        if (blurNsfw) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f)))
        }
    }
}

// A swipeable variant of ThumbBox for multi-image posts in the Pinterest/All
// grid (feature request #8): lets the user page through that post's other
// images right from the grid tile instead of only ever seeing the first one,
// and remembers whichever page it's currently showing so tapping opens the
// post to that same image rather than always jumping back to the first.
@Composable
private fun SwipeableThumbBox(
    item: MediaItem, tint: Color, shape: RoundedCornerShape, modifier: Modifier, liquidGlass: Boolean,
    onSeedSubImageIndex: (String, Int) -> Unit, onClick: () -> Unit, rounded: Boolean = true
) {
    @Suppress("NAME_SHADOWING") val shape = if (com.mediaviewer.util.UiToggles.v3Ui) RoundedCornerShape(0.dp) else shape
    // Keyed by the post: the masonry's tiles aren't, so when a page loads
    // a tile can be handed another post, and an unkeyed pager kept the old
    // post's page (clamped to this one's last picture).
    // (Plain remember, not rememberPagerState's saved state: a page saved for
    // one tile came back on others — clamped to their last picture — so every
    // multi-image tile on a profile jumped to its last image.)
    val pageCount by androidx.compose.runtime.rememberUpdatedState(item.mediaGroup.size)
    val pagerState = remember(item.id) { androidx.compose.foundation.pager.PagerState(currentPage = 0) { pageCount } }
    // Every image of the post is fetched as soon as the tile appears (not
    // only once it's swiped to), so paging through them is instant.
    val preloadContext = com.mediaviewer.ui.compat.LocalContext.current
    LaunchedEffect(item.id) {
        val loader = coil3.SingletonImageLoader.get(preloadContext.coilContext)
        item.mediaGroup.drop(1).forEachIndexed { i, g ->
            val url = g.thumbUrl.ifBlank { g.mediaUrl }
            // (v3: the one a swipe shows next is read, the ones after it only
            // fetched. All of them unpacked, ten to a post, left no memory
            // for the tiles themselves.)
            if (com.mediaviewer.util.UiToggles.v3Ui && url.isNotBlank()) {
                if (i == 0) loader.enqueue(tileRequest(preloadContext.coilContext, url)) else fetchOnly(preloadContext.coilContext, url)
            } else if (url.isNotBlank()) loader.enqueue(coil3.request.ImageRequest.Builder(preloadContext.coilContext).data(url).build())
        }
    }
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    Box(
        modifier
            .flightTile(item.id) { pagerState.currentPage }
            .clip(shape)
            .postSelectable(item, shape)
            .background(Color.White.copy(alpha = 0.05f))
            // Fix (per feedback): flat tiles when the "Rounded grid tiles"
            // setting is off — same treatment as ThumbBox.
            .then(if (rounded) Modifier.tileRim(tint, shape, liquidGlass) else Modifier)
            .clickable { if (!PostSelection.active) { tap(); onSeedSubImageIndex(item.id, pagerState.currentPage); onClick() } }
    ) {
        // Bug fix: see ThumbBox's own comment above — blur the actual page
        // content, not a solid box laid on top of it, or the effect reads
        // as a flat grey dim instead of a real blur.
        val blurNsfw = item.nsfwBlurred(LocalHateFunBlurNsfw.current)
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize().mousePager(pagerState).let { if (blurNsfw) it.blur(80.dp) else it }) { page ->
            val img = item.mediaGroup.getOrNull(page)
            val thumb = img?.thumbUrl?.ifBlank { img.mediaUrl }?.takeIf { it.isNotBlank() } ?: item.thumbUrl.ifBlank { item.mediaUrl }
            if (thumb.isNotBlank()) {
                SoonPicture(thumb)
            }
        }
        if (!blurNsfw) {
            if (item.isVideo) {
                VideoCoverBadge(modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            MultiImageCountBadge(count = item.mediaGroup.size, currentPage = pagerState.currentPage, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }
        if (blurNsfw) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f)))
        }
    }
}

// Picks the static or swipeable tile depending on whether there's more than
// one image to page through — used by the Pinterest/All grid.
@Composable
private fun PinterestTile(item: MediaItem, tint: Color, shape: RoundedCornerShape, liquidGlass: Boolean, onSeedSubImageIndex: (String, Int) -> Unit, onClick: () -> Unit) {
    val sizeModifier = Modifier.fillMaxWidth().aspectRatio(item.tileAspectRatio())
    if (item.mediaGroup.size > 1) {
        SwipeableThumbBox(item, tint, shape, sizeModifier, liquidGlass, onSeedSubImageIndex, onClick)
    } else {
        ThumbBox(item, tint, shape, sizeModifier, liquidGlass, onClick = onClick)
    }
}

// ─── Posts tab: "All" and "Images" — Pinterest-style masonry ────────────────
// True two-column masonry: each tile keeps its source image's own aspect
// ratio, and a single greedy shortest-column assignment runs across the
// *entire* loaded list (not in separate batches, which used to leave a seam
// wherever one column ran a bit longer than the other within a batch).
//
// Bug fix (per feedback): the previous renderer still paired left[row] with
// right[row] inside a shared Row for every row index, which forces both
// columns to advance in lockstep — any time one side's tile was taller than
// the other's *at that same row*, the shorter side was left with dead space
// underneath it until the next row began. That's what produced the random
// gaps. True masonry needs each column to just stack its own tiles directly
// on top of one another with no forced per-row sync, so tiles are now
// grouped into chunks and each chunk renders as one Row containing two
// Columns — one per side — each holding that chunk's tiles back-to-back.
// Because the greedy assignment already balances height across the whole
// list, the two columns entering any chunk boundary are already close in
// cumulative height, so a boundary introduces at most a tiny seam, never a
// gap on every row.
//
// Text posts now take part in the same masonry pass instead of interrupting
// it as full-width rows (feature request #2): each one competes for
// whichever column is currently shorter, same as an image tile, and renders
// as a shrunk-down bubble sized to one column's width (see
// CompactTextPostBubble) rather than spanning both.
private data class IndexedItem(val localIndex: Int, val item: MediaItem)

/** Greedy shortest-column-first balancing across [columns] columns — the
 *  masonry layout's placement logic (postsPinterestGridRows), generalized
 *  from a hardcoded 2 columns to support feature request #7's experimental
 *  3-column mode. Also reused by ProfileOverlay's Grid-mode toggle (feature
 *  request #6) to work out roughly which post is centered on screen before
 *  switching layouts, and where that same post ends up afterward. */
private fun assignMasonryColumns(matched: List<MediaItem>, columns: Int): List<List<IndexedItem>> {
    val cols = List(columns) { mutableListOf<IndexedItem>() }
    val heights = FloatArray(columns)
    matched.forEachIndexed { i, item ->
        val h = item.estimatedMasonryHeightUnits()
        var shortest = 0
        for (c in 1 until columns) if (heights[c] < heights[shortest]) shortest = c
        cols[shortest] += IndexedItem(i, item)
        heights[shortest] += h
    }
    return cols
}

/** Which masonry each post was last in, by that masonry's first post. */
private val masonryOf = LinkedHashMap<String, String>()

/** What a masonry of [posts] is known by: its first post, and still that one
 *  when a newer post comes in on top (or it's deleted). Going by whatever is
 *  first now, one new post took every tile down and put them all up again. */
private fun masonryKey(posts: List<MediaItem>): String {
    val first = posts.firstOrNull()?.id ?: return "empty"
    if (!com.mediaviewer.util.UiToggles.v3Ui) return first
    val top = posts.take(30)
    val key = top.firstNotNullOfOrNull { masonryOf[it.id] } ?: first
    top.forEach { masonryOf.remove(it.id); masonryOf[it.id] = key }
    while (masonryOf.size > 2000) masonryOf.remove(masonryOf.keys.first())
    return key
}

private fun LazyListScope.postsPinterestGridRows(
    items: List<MediaItem>, loading: Boolean, profileTint: Color, liquidGlass: Boolean,
    onTapItem: (List<MediaItem>, Int) -> Unit, onSeedSubImageIndex: (String, Int) -> Unit,
    onLoadMore: () -> Unit, filter: (MediaItem) -> Boolean,
    // Feature request #7: experimental toggle (Settings) renders 3 columns
    // side by side instead of the default 2, for the All/Images filters
    // only — see the pinterestThreeColumns doc comment where this is read.
    columns: Int = 2
) {
    val matched = items.filter(filter)
    emptyAfterFilterLoadMore(this, matched, items, loading, onLoadMore, "pinterest_filtered_empty_loadmore")
    if (matched.isEmpty()) return

    val mediaShape = RoundedCornerShape(postGap(14.dp))
    val textShape = RoundedCornerShape(postGap(12.dp))

    // Bug fix (feature request #3): this used to split `assigned` into
    // fixed-size chunks (18 items) and render each chunk as its own Row of
    // two Columns. That reintroduced the exact row-sync problem the
    // masonry was supposed to fix, just at a coarser interval: a Row's
    // height is always the *taller* of its two Columns, so if one 18-item
    // chunk happened to hand many more of its items — or its tallest
    // items — to one side (which the *height estimate* used for balancing
    // can easily do, since the estimate is only ever approximate,
    // especially for text posts, which don't render at their estimated
    // size), the shorter column in that chunk was left with genuinely
    // empty space under it up to the taller column's height, then both
    // columns reset to zero at the very next chunk's Row. That's the
    // "random giant gaps that don't line up with where posts actually are"
    // bug. A real two-column masonry can't have any such per-chunk reset:
    // each column has to be free to keep stacking its own tiles straight
    // down with nothing forcing it to wait on the other column's height at
    // any point, not just every 18 items.
    //
    // So instead of rendering many small Row-of-two-Columns chunks, this
    // renders the *entire* currently-loaded, currently-filtered list as
    // ONE Row containing two plain (non-lazy) Columns — one down each
    // side — as a single LazyListScope item. That's structurally
    // incapable of producing a mid-list gap, since there's no boundary at
    // which either column's height gets reset or clipped to the other's.
    // The trade-off is that this one item isn't itself virtualized the way
    // separate lazy items would be, but the outer LazyColumn still only
    // composes it at all once it scrolls into view, and Coil already only
    // loads images once *they're* on-screen — so this is a reasonable
    // trade for a masonry that's actually gap-free. Pagination still kicks
    // in the same way, just via a single trailing LaunchedEffect instead
    // of one per chunk.
    // Adjustment #3: performance — this item's key used to include
    // `matched.size`. Since this whole masonry renders as a single
    // LazyListScope item (see the big comment above), changing that item's
    // key on every page load-more (matched.size grows each time) told
    // Compose this was now a *completely different* item — which tears
    // down and rebuilds this entire non-virtualized Row/Column tree from
    // scratch, including every tile composed and measured again, rather
    // than just adding the newly-appended tiles onto the existing columns.
    // That's O(total tiles loaded so far) of redundant work repeated on
    // *every single* load-more page, i.e. quadratic overall as someone
    // scrolls further and further down a masonry tab. Dropping `size` from
    // the key (keeping just `columns` and the first item's id, which is
    // stable across a load-more and still changes when the underlying
    // profile/tab/filter genuinely changes to something with a different
    // leading post) means Compose treats this as the *same* item across a
    // load-more, and the per-entry `key(e.item.id)` wrapping below still
    // does its normal job of only composing the newly-appended tiles
    // instead of every tile again — same visual result, without the
    // rebuild.
    item(key = "pinterest_grid_${columns}_${masonryKey(matched)}") {
        // Load more only once the bottom of the masonry is actually coming
        // into view. This used to fire on every page that arrived while the
        // masonry was on screen at all — so just opening a profile kept
        // paging in (and composing, since this one item isn't virtualized)
        // its ENTIRE post history in the background, getting slower and
        // slower the longer it stayed open.
        val windowHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) {
            com.mediaviewer.ui.compat.rememberScreenSizeDp().height.dp.toPx()
        }
        var masonryNearEnd by remember { mutableStateOf(false) }
        LaunchedEffect(masonryNearEnd, matched.size, loading) {
            if (masonryNearEnd && !loading && items.isNotEmpty()) onLoadMore()
        }
        // Adjustment #3 (performance, continued): the column-balancing pass
        // itself is an O(matched.size) walk, re-run from scratch here on
        // every recomposition of this item — which, before this fix, meant
        // every unrelated recomposition of the profile page (theme change,
        // an unrelated state update bubbling through, scrolling, etc.), not
        // just an actual change to the loaded/filtered post list. Wrapping
        // it in `remember(matched)` means it's now only ever recomputed
        // when the matched list itself actually changed (a new page
        // loaded, or the sub-filter changed), which — combined with this
        // item no longer being torn down and rebuilt wholesale on every
        // load-more page (see the key change above) — is what actually
        // fixes the reported slowdown as a Pinterest-layout tab accumulates
        // more and more loaded posts.
        val cols = remember(matched) { assignMasonryColumns(matched, columns) }
        // This one item holds every loaded tile, so it isn't virtualized:
        // the tiles further than ~1.5 screens from the window show a
        // same-sized stand-in instead, which lets their pictures go
        // (decoded images are the big cost — memory, and on the web the
        // drawing too). They're back long before they scroll into view.
        // Where the window is, in this masonry's own coordinates.
        val viewTop = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        val placed = Modifier.fillMaxWidth().padding(horizontal = postGap(6.dp), vertical = postGap(3.dp))
            .onGloballyPositioned { c ->
                // Unclipped bottom edge vs. ~1.5 screens down.
                val top = c.positionInWindow().y
                val bottom = top + c.size.height
                val near = bottom < windowHeightPx * 2.5f
                if (near != masonryNearEnd) masonryNearEnd = near
                viewTop.floatValue = -top
            }
        // v3: all in one layout, so a tile that ends up in another column (a
        // new post came in above it) is moved there with its picture, not
        // taken down and loaded again.
        if (com.mediaviewer.util.UiToggles.v3Ui) {
            val laneOf = remember(cols) {
                IntArray(matched.size).also { lanes -> cols.forEachIndexed { lane, entries -> entries.forEach { lanes[it.localIndex] = lane } } }
            }
            androidx.compose.ui.layout.Layout(
                modifier = placed,
                content = {
                    matched.forEachIndexed { i, item ->
                        key(item.id) {
                            // (One tile, one thing to place.)
                            MasonryWindowed(item, viewTop, windowHeightPx, mediaShape) {
                                PinterestEntryTile(item, profileTint, mediaShape, textShape, liquidGlass, onSeedSubImageIndex) { onTapItem(matched, i) }
                            }
                        }
                    }
                }
            ) { tiles, constraints ->
                val gap = postGap(6.dp).roundToPx()
                val full = constraints.maxWidth
                fun left(lane: Int) = (full + gap) * lane / columns
                val heights = IntArray(columns)
                val spots = tiles.mapIndexed { i, tile ->
                    val lane = laneOf[i]
                    val width = left(lane + 1) - gap - left(lane)
                    val p = tile.measure(androidx.compose.ui.unit.Constraints.fixedWidth(width))
                    val y = heights[lane]
                    heights[lane] = y + p.height + gap
                    Triple(p, left(lane), y)
                }
                layout(full, (heights.max() - gap).coerceAtLeast(0)) { spots.forEach { (p, x, y) -> p.place(x, y) } }
            }
        } else Row(
            placed,
            horizontalArrangement = Arrangement.spacedBy(postGap(6.dp))
        ) {
            cols.forEach { colEntries ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(postGap(6.dp))) {
                    colEntries.forEach { e ->
                        key(e.item.id) {
                            MasonryWindowed(e.item, viewTop, windowHeightPx, mediaShape) {
                                PinterestEntryTile(e.item, profileTint, mediaShape, textShape, liquidGlass, onSeedSubImageIndex) { onTapItem(matched, e.localIndex) }
                            }
                        }
                    }
                }
            }
        }
    }
    if (loading && items.isNotEmpty()) {
        item(key = "pinterest_loading_more") {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
        }
    }
}

/** One masonry tile, shown only while it's within ~1.5 screens of the
 *  window ([viewTop] = the window's top in the masonry's coordinates);
 *  further away, a stand-in of exactly its size (see postsPinterestGridRows).
 *  Text-only tiles have no picture to let go of, so they always show. */
@Composable
private fun MasonryWindowed(
    item: MediaItem, viewTop: androidx.compose.runtime.State<Float>, windowHeightPx: Float,
    shape: RoundedCornerShape, tile: @Composable () -> Unit
) {
    if (item.isTextOnly && !item.isEmojiTextshot) { tile(); return }
    var y by remember { mutableStateOf(Float.NaN) }
    var h by remember { mutableStateOf(0f) }
    val searched = LocalFlightPage.current.isEmpty()
    if (searched) androidx.compose.runtime.DisposableEffect(item.id) { onDispose { StackFlight.far.remove(item.id) } }
    val near by remember {
        androidx.compose.runtime.derivedStateOf {
            val top = viewTop.value
            y.isNaN() || (y + h > top - windowHeightPx * 1.5f && y < top + windowHeightPx * 2.5f)
        }
    }
    Box(Modifier.fillMaxWidth().onPlaced { c ->
        // (The tile's place in its column = its place in the masonry.)
        y = c.positionInParent().y; h = c.size.height.toFloat()
        if (searched) StackFlight.far[item.id] = c
    }) {
        if (near) tile()
        else Box(Modifier.fillMaxWidth().aspectRatio(item.tileAspectRatio()).clip(shape).background(Color.White.copy(alpha = 0.05f)))
    }
}

/** Picks the compact text bubble or the normal image/video tile depending
 *  on the entry — used by the masonry columns above so both kinds of post
 *  can live in the same stack. */
@Composable
private fun PinterestEntryTile(
    item: MediaItem, tint: Color, mediaShape: RoundedCornerShape, textShape: RoundedCornerShape,
    liquidGlass: Boolean, onSeedSubImageIndex: (String, Int) -> Unit, onClick: () -> Unit
) {
    if (item.isTextOnly && !item.isEmojiTextshot) {
        // Exactly the card the post is when opened, shrunk to the column.
        Box(Modifier.flightTile(item.id, words = true)) { TimelineShapedTextTile(item, liquidGlass, tint, onClick) }
    } else if (item.isTextOnly) {
        // (Shrinks with narrower columns rather than growing taller — and,
        // in landscape, the longer the post the smaller, see textLengthFactor.)
        val sideways = rememberLandscape()
        val factor = if (sideways) textLengthFactor(item.text) else 1f
        Box(Modifier.fillMaxWidth().shrinkToWidth(COMPACT_TEXT_REFERENCE * factor)) {
            // (A very long one is cut off with "…": tap it to read it all.)
            CompactTextPostBubble(item = item, liquidGlass = liquidGlass, tint = tint, shape = textShape, onOpen = onClick,
                maxLines = if (sideways) TEXT_TILE_MAX_LINES else Int.MAX_VALUE)
        }
    } else {
        // A quote repost: the quoter's words over the quoted post's media,
        // like the From Friends grid.
        val quoter = item.sentByAuthor?.takeIf { item.sentByIsRepost && item.sentByMessage.isNotBlank() }
        if (quoter != null) SentByTileOverlay(quoter, item.sentByMessage, tint, liquidGlass) {
            PinterestTile(item, tint, mediaShape, liquidGlass, onSeedSubImageIndex, onClick)
        } else PinterestTile(item, tint, mediaShape, liquidGlass, onSeedSubImageIndex, onClick)
    }
}

// ─── Posts tab: "Text Posts" — unchanged from the old top-level tab, just
// moved under the Posts sub-filter row instead of being its own tab. ───────
private fun LazyListScope.postsTextRows(
    items: List<MediaItem>, loading: Boolean, liquidGlass: Boolean, profileTint: Color,
    onTapItem: (List<MediaItem>, Int) -> Unit, onLoadMore: () -> Unit, filter: (MediaItem) -> Boolean,
    /** 1 in portrait; landscape sets the bubbles side by side. */
    columns: Int = 1
) {
    val matched = items.filter(filter)
    emptyAfterFilterLoadMore(this, matched, items, loading, onLoadMore, "textposts_filtered_empty_loadmore")
    if (columns > 1) {
        // Landscape: the bubbles stacked in columns (each column takes the
        // next post when it's the shortest), so a long post never leaves a
        // gap beside short ones the way rows of bubbles did.
        item(key = "textposts_masonry_${columns}_${matched.firstOrNull()?.id ?: "empty"}") {
            val cols = remember(matched, columns) {
                val c = List(columns) { mutableListOf<IndexedValue<MediaItem>>() }
                val heights = FloatArray(columns)
                matched.forEachIndexed { i, item ->
                    var shortest = 0
                    for (k in 1 until columns) if (heights[k] < heights[shortest]) shortest = k
                    c[shortest] += IndexedValue(i, item)
                    // About how tall the bubble will be: its lines of text,
                    // laid out wider and shrunk the longer it is.
                    val f = textLengthFactor(item.text)
                    heights[shortest] += (2.2f + minOf(TEXT_TILE_MAX_LINES.toFloat(), kotlin.math.ceil(item.text.length.coerceAtLeast(1) / (48f * f)) + item.text.count { it == '\n' })) / f
                }
                c
            }
            LaunchedEffect(matched.size, loading) { if (!loading && items.isNotEmpty()) onLoadMore() }
            Row(Modifier.fillMaxWidth().padding(horizontal = postGap(6.dp), vertical = postGap(3.dp)), horizontalArrangement = Arrangement.spacedBy(postGap(10.dp))) {
                cols.forEach { col ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(postGap(10.dp))) {
                        col.forEach { (localIndex, item) ->
                            key(item.id) {
                                Box(Modifier.fillMaxWidth().shrinkToWidth(TEXT_BUBBLE_REFERENCE * textLengthFactor(item.text))) {
                                    TextPostBubble(item = item, liquidGlass = liquidGlass, tint = profileTint, onOpen = { onTapItem(matched, localIndex) },
                                        maxLines = TEXT_TILE_MAX_LINES)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (loading && items.isNotEmpty()) {
            item(key = "textposts_loading_more") {
                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
                }
            }
        }
        return
    }

    itemsIndexed(matched, key = { i, item -> "textpost_${item.id}_$i" }) { localIndex, item ->
        if (!loading && items.isNotEmpty() && localIndex >= matched.size - 4) {
            LaunchedEffect(localIndex, matched.size) { onLoadMore() }
        }
        TextPostBubble(item = item, liquidGlass = liquidGlass, tint = profileTint, onOpen = { onTapItem(matched, localIndex) },
            modifier = Modifier.padding(horizontal = postGap(PROFILE_EDGE), vertical = postGap(5.dp)))
    }
    if (loading && items.isNotEmpty()) {
        item(key = "textposts_loading_more") {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
        }
    }
}

// ─── Posts tab: "Horizontal Videos" — YouTube-style edge-to-edge list,
// thumbnail on the left, title/meta on the right. ───────────────────────────
private fun LazyListScope.postsHorizontalVideoRows(
    items: List<MediaItem>, loading: Boolean, profileTint: Color, liquidGlass: Boolean,
    onTapItem: (List<MediaItem>, Int) -> Unit, onLoadMore: () -> Unit, filter: (MediaItem) -> Boolean,
    /** 1 in portrait (the list); landscape: this many video cards a row. */
    columns: Int = 1
) {
    val matched = items.filter(filter)
    emptyAfterFilterLoadMore(this, matched, items, loading, onLoadMore, "hvideo_filtered_empty_loadmore")
    val shape = RoundedCornerShape(10.dp)
    if (columns > 1) {
        // Landscape: a video site's grid — the picture on top, its title,
        // who posted it and its numbers underneath.
        val rows = matched.mapIndexed { i, item -> i to item }.chunked(columns)
        itemsIndexed(rows, key = { i, row -> "hvcard_${columns}_${i}_${row.firstOrNull()?.second?.id}" }) { rowIndex, row ->
            if (!loading && items.isNotEmpty() && rowIndex >= rows.size - 3) {
                LaunchedEffect(rowIndex, matched.size) { onLoadMore() }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = postGap(8.dp), vertical = postGap(6.dp)), horizontalArrangement = Arrangement.spacedBy(postGap(12.dp))) {
                row.forEach { (localIndex, item) ->
                    VideoCard(item, profileTint, liquidGlass, Modifier.weight(1f)) { onTapItem(matched, localIndex) }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (loading && items.isNotEmpty()) {
            item(key = "hvideo_loading_more") {
                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
                }
            }
        }
        return
    }

    itemsIndexed(matched, key = { i, item -> "hvideo_${item.id}_$i" }) { localIndex, item ->
        // Fix 9: the shared light tap, via the shared helper.
        val tap = rememberHapticTap()
        if (!loading && items.isNotEmpty() && localIndex >= matched.size - 4) {
            LaunchedEffect(localIndex, matched.size) { onLoadMore() }
        }
        // Bug fix (per feedback): 8.dp of padding on both the top and bottom
        // of every row stacked up to a 16.dp gap between videos — much more
        // than the thin one-line dividers a real YouTube-style list uses.
        Row(
            Modifier.fillMaxWidth().clickable { tap(); onTapItem(matched, localIndex) }.padding(start = postGap(10.dp), end = 10.dp, top = postGap(4.dp), bottom = postGap(4.dp)),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ThumbBox(
                item, profileTint, shape,
                Modifier.width(168.dp).aspectRatio(16f / 9f), liquidGlass,
                onClick = { onTapItem(matched, localIndex) },
                playIconSize = 20.dp
            )
            Column(Modifier.weight(1f).padding(top = 2.dp)) {
                Text(
                    item.text.ifBlank { "@${item.author.handle}" }, color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(item.author.displayName.ifBlank { item.author.handle }, color = DimGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text("${item.likeCount} likes · ${item.replyCount} replies", color = DimGray, fontSize = 11.sp)
            }
        }
    }
    if (loading && items.isNotEmpty()) {
        item(key = "hvideo_loading_more") {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
        }
    }
}

/** Landscape's horizontal-video card: the 16:9 picture, then the post's
 *  text as its title, who posted it, and its likes/replies. */
/**
 * A text post in a Pinterest-style grid: the very card the post is when
 * it's opened (Timeline's TextOnlyPostCard — its width, its padding, its
 * 19 sp centered words shrinking only when they'd run past the
 * room between the author row and the bars), shrunk as a whole to fit the
 * column. So it's the same shape there as here — usually much shorter than
 * a plain bubble of the same words.
 */
@Composable
private fun TimelineShapedTextTile(
    item: MediaItem, liquidGlass: Boolean, tint: Color, onOpen: () -> Unit,
    /** At least this tall, its words centered (the Hub's square tiles). */
    minHeight: Dp = 0.dp,
    /** How much bigger its words are drawn, as laid out (same line breaks). */
    zoom: Float = 1f,
    /** Its corners (the Hub shrinks the whole card, so it asks for bigger
     *  ones that end up the size of its other tiles'). */
    cornerRadius: Dp = 28.dp
) {
    val authorTint = if (item.author.did.isNotBlank()) rememberAuthorProfileTint(item.author.did, item.author.avatarUrl) else tint
    val tap = rememberHapticTap()
    val screen = com.mediaviewer.ui.compat.rememberScreenSizeDp()
    val sideways = screen.width > screen.height
    val cardWidth = if (sideways) minOf(screen.width * 0.94f, 640f).dp else (screen.width * 0.94f).dp
    val maxCardHeight = (screen.height - 104 - 176).coerceAtLeast(160).dp
    val shape = RoundedCornerShape(postGap(cornerRadius))
    val blurNsfw = LocalHateFunBlurNsfw.current && item.isNsfwLabeled
    Box(Modifier.fillMaxWidth().shrinkToWidth(cardWidth)) {
        Box(
            // (No least height: the opened card wraps its words too.)
            // The poster's color filling it, the same as every text tile
            // (a glass one alone all but vanished on a dark color).
            Modifier.fillMaxWidth().heightIn(min = minHeight)
                .textPostFill(authorTint, shape)
                .clip(shape)
                .postSelectable(item, shape)
                .clickable { if (!PostSelection.active) { tap(); onOpen() } }
                .padding(horizontal = 18.dp, vertical = 26.dp),
            contentAlignment = Alignment.Center
        ) {
            FittedPostText(
                item.text.ifBlank { " " }, maxSp = 19f, minSp = 11f, maxHeight = maxCardHeight - 52.dp,
                modifier = Modifier.fillMaxWidth()
                    .then(if (zoom != 1f) Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom } else Modifier)
                    .then(if (blurNsfw) Modifier.blur(40.dp) else Modifier),
                facets = item.facets
            )
            if (blurNsfw) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f)))
        }
    }
}

/** The widths these tiles are laid out at before shrinking to their
 *  column (see shrinkToWidth): about what each gets on a phone in portrait. */
private val COMPACT_TEXT_REFERENCE = 170.dp

/** The size each text was found to fit at, so a tile scrolled back to doesn't
 *  work it out again. (Only ever touched while composing.) */
private val fittedSizes = com.mediaviewer.util.LruMap<FittedKey, Float>(400)
private data class FittedKey(
    val text: String, val width: Int, val height: Float, val maxSp: Float, val minSp: Float, val lineFactor: Float,
    val base: androidx.compose.ui.text.TextStyle, val density: Float, val fontScale: Float
)

private fun fittedStyle(base: androidx.compose.ui.text.TextStyle, sp: Float, lineFactor: Float) = base.merge(androidx.compose.ui.text.TextStyle(
    fontSize = sp.sp, lineHeight = (sp * lineFactor).sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center
))

/** The largest size, in steps of a half, that [key]'s text fits at. */
private fun fittedSize(key: FittedKey, measurer: androidx.compose.ui.text.TextMeasurer): Float = fittedSizes[key] ?: run {
    val text = androidx.compose.ui.text.AnnotatedString(key.text)
    val room = androidx.compose.ui.unit.Constraints(maxWidth = key.width)
    fun height(sp: Float) = measurer.measure(text, fittedStyle(key.base, sp, key.lineFactor), constraints = room).size.height
    val whole = height(key.maxSp)
    if (whole <= key.height) key.maxSp else {
        var tooBig = 0
        var ok = kotlin.math.ceil((key.maxSp - key.minSp) / 0.5f).toInt()
        // (Trying every size in turn took up to 16 layouts of the text for a
        // tile, which was most of what made scrolling a grid stutter. Letters
        // take room both ways, so how much too tall it is says about which size
        // it will be; that one and the next to it are nearly always enough.)
        var next = kotlin.math.ceil((key.maxSp - key.maxSp * kotlin.math.sqrt(key.height / whole)) / 0.5f).toInt()
        var near = 0
        while (ok - tooBig > 1) {
            val at = if (near < 3) next.coerceIn(tooBig + 1, ok - 1) else (ok + tooBig) / 2
            if (height(key.maxSp - at * 0.5f) <= key.height) { ok = at; next = at - 1 } else { tooBig = at; next = at + 1 }
            near++
        }
        (key.maxSp - ok * 0.5f).coerceAtLeast(key.minSp)
    }
}.also { fittedSizes[key] = it }

/** How the last text tile was laid out: the next ones are the same but for
 *  their words. */
private var lastFitted: Pair<FittedKey, androidx.compose.ui.text.TextMeasurer>? = null

/** Finds the sizes of [texts] before they're scrolled to, one at a time and
 *  only while the page is [still], so a tile that comes in has less to do. */
internal suspend fun fitAhead(texts: List<String>, still: () -> Boolean) {
    for (text in texts) {
        val (like, measurer) = lastFitted ?: return
        val key = like.copy(text = text.ifBlank { " " })
        if (fittedSizes[key] != null) continue
        while (!still()) kotlinx.coroutines.delay(150)
        fittedSize(key, measurer)
        kotlinx.coroutines.delay(16)
    }
}

/**
 * A text post's words the way the opened post shows them (centered,
 * medium weight), at the largest size from [maxSp] down to [minSp] that
 * fits: in the whole box (a square grid tile), or within [maxHeight]
 * (the text sizes the bubble). Still too long at [minSp]: cut off with "…".
 */
@Composable
internal fun FittedPostText(text: String, maxSp: Float, minSp: Float, modifier: Modifier = Modifier, maxHeight: Dp? = null,
    /** The post's facets, as posted — custom emoji facets included. */
    facets: List<kotlinx.serialization.json.JsonElement>? = null) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val density = LocalDensity.current
        val base = LocalTextStyle.current
        val widthPx = constraints.maxWidth.coerceAtLeast(1)
        val heightPx = with(density) { (maxHeight ?: this@BoxWithConstraints.maxHeight).toPx() }
        // Custom emoji, as in the timeline: the pictures draw inline. The
        // size is picked by measuring the ":name:" form instead — it runs
        // longer than the pictures, so the size it picks can only ever be
        // safe — and lines are taller when emoji are present, since the
        // pictures are 1.75em tall (DmMessageText's INLINE_EM).
        val spans = remember(text, facets) {
            if (facets == null) emptyList() else com.mediaviewer.util.EmojiCloud.emojiSpans(text, facets)
        }
        val measureText = if (spans.isEmpty()) text else com.mediaviewer.util.EmojiCloud.readableText(text, facets)
        val lineFactor = if (spans.isEmpty()) 1.3f else 1.75f
        val size = remember(measureText, widthPx, heightPx, base, lineFactor, density) {
            val key = FittedKey(measureText, widthPx, heightPx, maxSp, minSp, lineFactor, base, density.density, density.fontScale)
            if (maxHeight != null && spans.isEmpty()) lastFitted = key to measurer
            fittedSize(key, measurer)
        }
        val lines = with(density) { (heightPx / (size * lineFactor).sp.toPx()).toInt().coerceAtLeast(1) }
        if (spans.isEmpty()) {
            Text(
                text, style = fittedStyle(base, size, lineFactor), color = Color.White.copy(alpha = 0.94f),
                maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth()
            )
        } else {
            DmMessageText(
                text, facets, color = Color.White.copy(alpha = 0.94f), fontSize = size.sp,
                lineHeight = (size * lineFactor).sp, modifier = Modifier.fillMaxWidth(),
                maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * Landscape grids: how much wider than usual a text post is laid out before
 * it's shrunk to its column — so a longer post gets somewhat smaller text
 * and fewer lines (its tile about factor² shorter), while a short one
 * stays as it is. 1 up to ~150 characters, growing with the square root of
 * the length (≈1.4 at 300) up to 1.7 from ~430 on — no further, so the text
 * stays readable; past that, [TEXT_TILE_MAX_LINES] cuts it off. Each line
 * break counts as 40 characters, since it starts a new line.
 */
internal fun textLengthFactor(text: String): Float {
    val n = text.length + 40 * text.count { it == '\n' }
    return kotlin.math.sqrt(n / 150f).coerceIn(1f, 1.7f)
}

/** Landscape grids: the most lines a text post's tile shows ("…" after). */
private const val TEXT_TILE_MAX_LINES = 18
private val TEXT_BUBBLE_REFERENCE = 260.dp
private val VIDEO_CARD_REFERENCE = 280.dp

@Composable
private fun VideoCard(item: MediaItem, tint: Color, liquidGlass: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    // (Shrinks as a whole in narrow columns, picture, icon and text alike.)
    Column(modifier.shrinkToWidth(VIDEO_CARD_REFERENCE).clip(RoundedCornerShape(postGap(12.dp))).clickable { tap(); onClick() }) {
        ThumbBox(item, tint, RoundedCornerShape(12.dp), Modifier.fillMaxWidth().aspectRatio(16f / 9f), liquidGlass,
            playIconSize = 22.dp, onClick = onClick)
        val textInset = if (com.mediaviewer.util.UiToggles.v3Ui) 8.dp else 2.dp
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = textInset, end = textInset, bottom = if (com.mediaviewer.util.UiToggles.v3Ui) 10.dp else 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(32.dp).clip(iconShape(item.author.did)).background(Color.White.copy(0.1f))) {
                if (item.author.avatarUrl != null) IconPicture(item.author.did, item.author.avatarUrl, Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(
                    item.text.ifBlank { "@${item.author.handle}" }, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(item.author.displayName.ifBlank { item.author.handle }, color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Likes and when it was posted, like a video site's card.
                val date = item.createdAt?.let { com.mediaviewer.util.formatRelativeTime(it) }.orEmpty()
                Text(
                    if (date.isNotBlank()) "${item.likeCount} likes · $date" else "${item.likeCount} likes",
                    color = DimGray, fontSize = 12.sp, maxLines = 1
                )
            }
        }
    }
}

// ─── Posts tab: "Vertical Videos" — TikTok-style grid, fixed 9:16 tiles
// instead of squares. Square/non-landscape videos live here too (see
// MediaItem.isVerticalVideo). ────────────────────────────────────────────────
private fun LazyListScope.postsVerticalVideoGridRows(
    items: List<MediaItem>, loading: Boolean, profileTint: Color, liquidGlass: Boolean,
    onTapItem: (List<MediaItem>, Int) -> Unit, onLoadMore: () -> Unit, filter: (MediaItem) -> Boolean,
    /** 3 in portrait; more in landscape. */
    columns: Int = 3
) {
    val matched = items.filter(filter)
    emptyAfterFilterLoadMore(this, matched, items, loading, onLoadMore, "vvideo_filtered_empty_loadmore")
    val indexedRows = matched.mapIndexed { i, item -> i to item }.chunked(columns)
    val shape = RoundedCornerShape(10.dp)

    itemsIndexed(indexedRows, key = { i, row -> "vvideo_row_${columns}_${i}_${row.firstOrNull()?.first ?: i}" }) { rowIndex, row ->
        if (!loading && items.isNotEmpty() && rowIndex >= indexedRows.size - 4) {
            LaunchedEffect(rowIndex, matched.size) { onLoadMore() }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = postGap(4.dp), vertical = postGap(2.dp)), horizontalArrangement = Arrangement.spacedBy(postGap(4.dp))) {
            row.forEach { (localIndex, item) ->
                ThumbBox(item, profileTint, shape, Modifier.weight(1f).aspectRatio(9f / 16f), liquidGlass) { onTapItem(matched, localIndex) }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    if (loading && items.isNotEmpty()) {
        item(key = "vvideo_loading_more") {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
        }
    }
}

/** Tiles hardly bigger than their label (a notification's post): the label is
 *  smaller, and right in the tile's corner instead of over its picture. */
internal val LocalTinyTiles = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
private fun TinyTileLabel(text: String, modifier: Modifier) {
    Box(modifier.background(Color.Black).padding(start = 3.dp, end = 2.dp, top = 1.dp, bottom = 1.dp)) {
        Text(text, color = Color.White, fontSize = 7.sp, lineHeight = 8.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ─── Shared: multi-image post cover badge ───────────────────────────────────
// Per feature request: grids across the app show only a multi-image post's
// first image, with this small pill marking how many more there are, rather
// than laying out every image in the post as its own separate tile.
@Composable
private fun MultiImageCountBadge(count: Int, currentPage: Int = 0, modifier: Modifier = Modifier) {
    if (LocalTinyTiles.current) { TinyTileLabel("${currentPage + 1}/$count", modifier); return }
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text("${currentPage + 1}/$count", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Customize Hub → a list row in "Posts" mode: one post as a rounded,
 *  outlined tile at its full aspect ratio, every tile the same [height]
 *  (width follows the aspect ratio) — the profile Pinterest grid's tile,
 *  just laid out in a row. Text posts get a small fixed-shape text card. */
@Composable
fun HubPostTile(item: MediaItem, tint: Color, liquidGlass: Boolean, height: Dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    if (item.isTextOnly && !item.isEmojiTextshot) {
        HubTextTile(item, tint, liquidGlass, height, onClick)
    } else if (item.isEmojiTextshot) {
        Box(Modifier.width(hubPostTileWidth(item, height)).height(height)) {
            CompactTextPostBubble(item = item, liquidGlass = liquidGlass, tint = tint, shape = RoundedCornerShape(postGap(12.dp)), onOpen = onClick)
        }
    } else {
        ThumbBox(
            item, tint, shape,
            Modifier.width(if (LocalTinyTiles.current) height else hubPostTileWidth(item, height)).height(height),
            liquidGlass, playIconSize = 16.dp, onClick = onClick
        )
    }
}

/** The width a text post's card has when it's opened (see TimelineShapedTextTile). */
@Composable
private fun openedTextCardWidth(): Dp {
    val screen = com.mediaviewer.ui.compat.rememberScreenSizeDp()
    return if (screen.width > screen.height) minOf(screen.width * 0.94f, 640f).dp else (screen.width * 0.94f).dp
}

/**
 * A text post in a Hub row: exactly its card as it is when opened — the
 * same width, so the same line breaks and letter size — scaled as a whole
 * to the row's height. A card shorter than it is wide is drawn square
 * instead (its words centered, still laid out as when opened), so short
 * posts are squares rather than thin strips.
 */
@Composable
private fun HubTextTile(item: MediaItem, tint: Color, liquidGlass: Boolean, height: Dp, onClick: () -> Unit) {
    val cardWidth = openedTextCardWidth()
    val words = rememberOpenedTextSize(item, cardWidth)
    // A square one's words are drawn bigger, as laid out, until they reach
    // its padding (so a line or two doesn't sit tiny in the middle).
    val zoom = if (words.height + 52.dp >= cardWidth) 1f
        else minOf((cardWidth - 36.dp) / words.width.coerceAtLeast(1.dp), (cardWidth - 52.dp) / words.height.coerceAtLeast(1.dp)).coerceIn(1f, 3f)
    // (Shrunk to the row, the card's own corners all but vanished on a wide
    // window: these come out the same as the row's other tiles.)
    val cardHeight = maxOf(words.height + 52.dp, cardWidth)
    val corner = 12.dp * (cardHeight / height.coerceAtLeast(1.dp))
    androidx.compose.ui.layout.Layout(
        content = { TimelineShapedTextTile(item, liquidGlass, tint, onClick, minHeight = cardWidth, zoom = zoom, cornerRadius = corner) },
        modifier = Modifier.height(height)
    ) { measurables, _ ->
        val w0 = cardWidth.roundToPx()
        val card = measurables.first().measure(androidx.compose.ui.unit.Constraints.fixedWidth(w0))
        val h = height.roundToPx()
        val scale = h.toFloat() / card.height.coerceAtLeast(1)
        layout((card.width * scale).toInt(), h) {
            card.placeWithLayer(0, 0) {
                scaleX = scale; scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            }
        }
    }
}

/** A text post's words as its opened card lays them out (19 sp, centered,
 *  at the card's inner width): the widest line, and their height. */
@Composable
private fun rememberOpenedTextSize(item: MediaItem, cardWidth: Dp): androidx.compose.ui.unit.DpSize {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    val base = LocalTextStyle.current
    return remember(item.text, cardWidth, base) {
        with(density) {
            val style = base.merge(androidx.compose.ui.text.TextStyle(fontSize = 19.sp, lineHeight = (19f * 1.3f).sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
            val r = measurer.measure(
                androidx.compose.ui.text.AnnotatedString(item.text.ifBlank { " " }), style,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = (cardWidth - 36.dp).roundToPx().coerceAtLeast(1))
            )
            val widest = (0 until r.lineCount).maxOfOrNull { r.getLineRight(it) - r.getLineLeft(it) } ?: 0f
            androidx.compose.ui.unit.DpSize(widest.toDp(), r.size.height.toDp())
        }
    }
}

/** How wide a Hub tile is for [item] at [height] (a text post: its card's
 *  shape, as [HubTextTile] draws it). */
@Composable
fun rememberHubPostTileWidth(item: MediaItem, height: Dp): Dp {
    if (!item.isTextOnly || item.isEmojiTextshot) return hubPostTileWidth(item, height)
    val cardWidth = openedTextCardWidth()
    // The card's height when opened: its words plus its padding — at least square.
    val cardHeight = maxOf(rememberOpenedTextSize(item, cardWidth).height + 52.dp, cardWidth)
    return height * (cardWidth / cardHeight)
}

/** How wide [HubPostTile] draws [item] at [height]. */
fun hubPostTileWidth(item: MediaItem, height: Dp): Dp = height * item.tileAspectRatio().coerceIn(0.5f, 1.9f)

/** The video marker on a post's cover: the word "Video", bottom-right, on
 *  exactly the same backing (and text size) as [MultiImageCountBadge]. */
@Composable
private fun VideoCoverBadge(modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") iconSize: Dp = 14.dp) {
    if (LocalTinyTiles.current) { TinyTileLabel("Video", modifier); return }
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text("Video", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ─── Backlog (Popfeed) ───────────────────────────────────────────────────────

/** Item 16/7: Rocksky "Music History" tab — always a vertical list of
 *  horizontal rows (cover left, info right — same shape as [VodBubble]
 *  above). Fix (per feedback): the old 1/2/3-column Grid-button cycle is
 *  gone — songs are list-only now, so there's no grid button on this tab
 *  and no columns parameter anymore.
 *
 *  Bug fix (Item 7): the list's key used to be
 *  "track_${playedAt}_${title}_${artist}" — if two scrobbles ever shared
 *  that combination (repeat plays logged with the same timestamp
 *  granularity, or a track missing playedAt entirely), Compose's
 *  LazyColumn silently keeps only one row per duplicate key, which is
 *  exactly what "shows the most recent, then one random one at the
 *  bottom" was: most rows have unique timestamps and rendered fine, a
 *  cluster of collisions among the rest collapsed down to whichever one
 *  survived. Every scrobble's own AT-URI (see RockskyTrack.uri) is
 *  actually unique per play, so that's the real key now — falling back to
 *  the old composite only for a track with no uri at all. */
private fun LazyListScope.profileMusicHistoryRows(
    tracks: List<RockskyTrack>, loading: Boolean, liquidGlass: Boolean, tint: Color, onLoadMore: () -> Unit,
    onLongPress: ((RockskyTrack) -> Unit)? = null,
    onDoubleTapCover: ((RockskyTrack) -> Unit)? = null,
    /** 1 in portrait; landscape sets the songs side by side. */
    columns: Int = 1
) {
    // The same song played several times in a row is one row with a
    // counter ("x2", "x26"), dated by its latest play.
    val grouped = ArrayList<Pair<RockskyTrack, Int>>()
    for (t in tracks) {
        val last = grouped.lastOrNull()
        if (last != null && last.first.title.trim().equals(t.title.trim(), ignoreCase = true) &&
            last.first.artist.trim().equals(t.artist.trim(), ignoreCase = true)
        ) grouped[grouped.size - 1] = last.first to last.second + 1
        else grouped += t to 1
    }
    if (columns <= 1) items(grouped, key = { (it) -> it.uri.ifBlank { "track_${it.playedAt}_${it.title}_${it.artist}" } }) { (track, count) ->
        MusicHistoryRow(track = track, liquidGlass = liquidGlass, tint = tint, count = count,
            // (Only a listen that is a record of its own can be deleted.)
            onLongPress = if (onLongPress != null && track.uri.isNotBlank()) { { onLongPress(track) } } else null,
            onDoubleTapCover = if (onDoubleTapCover != null) { { onDoubleTapCover(track) } } else null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp))
    } else {
        // Landscape: the songs side by side, a row of [columns] at a time.
        val rows = grouped.chunked(columns)
        itemsIndexed(rows, key = { i, row -> "music_row_${columns}_${i}_${row.first().first.uri}" }) { _, row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                row.forEach { (track, count) ->
                    MusicHistoryRow(track = track, liquidGlass = liquidGlass, tint = tint, count = count,
                        onLongPress = if (onLongPress != null && track.uri.isNotBlank()) { { onLongPress(track) } } else null,
                        onDoubleTapCover = if (onDoubleTapCover != null) { { onDoubleTapCover(track) } } else null,
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 5.dp))
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    // Item 7: pages in the next chunk once the person's actually scrolled
    // near the bottom of what's loaded so far — same "fire once the list
    // grows" trigger every other paged tab already uses (see
    // emptyAfterFilterLoadMore above for the equivalent on Posts/Reposts/
    // Likes). Guarded on tracks being non-empty so it doesn't fire while
    // the very first page is still loading.
    if (tracks.isNotEmpty()) {
        item(key = "music_history_loadmore") { LaunchedEffect(tracks.size, loading) { if (!loading) onLoadMore() } }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun MusicHistoryRow(
    track: RockskyTrack, liquidGlass: Boolean, tint: Color, modifier: Modifier = Modifier,
    count: Int = 1,
    onLongPress: (() -> Unit)? = null,
    onDoubleTapCover: (() -> Unit)? = null
) {
    // A cover picked by hand on this phone wins over what Rocksky has.
    val ownerDid = track.uri.removePrefix("at://").substringBefore('/')
    val cover = (if (ownerDid.isNotBlank()) com.mediaviewer.util.RockskyScrobbler.coverFor(ownerDid, track.title, track.artist) else null)
        ?: track.albumArtUrl
    // Fix (per feedback): the bubble's outline matches the song's own cover
    // color — the same dominant-color treatment review bubbles get — and
    // the bubble is wrapped tighter around its content (cover closer to the
    // left edge, same overall width).
    val coverTint = rememberDominantColor(cover ?: "")
    val shape = RoundedCornerShape(16.dp)
    val tap = rememberHapticTap()
    // (Its stack's card is only the cover: the whole row comes out of that.)
    val coverAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .flightTile(track.uri, focus = { row -> coverAt[0]?.takeIf { it.isAttached }?.let { row.localBoundingBoxOf(it, clipBounds = false) } })
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = coverTint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f))
                    .border(1.dp, wash(coverTint, 0.6f), shape)
            )
            .then(
                if (onLongPress != null) Modifier.clip(shape).combinedClickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClick = {}, onLongClick = onLongPress
                ) else Modifier
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.size(56.dp).onGloballyPositioned { coverAt[0] = it }.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(0.3f))
                .then(
                    // Your own history: double-tap the cover to pick a new one.
                    if (onDoubleTapCover != null) Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClick = {}, onDoubleClick = { tap(); onDoubleTapCover() }, onLongClick = onLongPress
                    ) else Modifier
                )
        ) {
            if (cover != null) {
                AsyncImage(model = pictureAt(cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f).align(Alignment.CenterVertically)) {
            Text(track.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (count > 1) {
            // Played several times in a row: "x26" at the top right, and
            // when (the latest play) at the bottom right.
            Column(
                Modifier.fillMaxHeight(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("x$count", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(formatRelativeTime(track.playedAt), color = DimGray, fontSize = 12.sp, maxLines = 1)
            }
        } else {
            // Fix 4: relative "played X ago" stamp, right-aligned at the
            // row's end (renders as nothing for live now-playing entries,
            // which leave playedAt blank).
            Text(
                formatRelativeTime(track.playedAt), color = DimGray, fontSize = 12.sp, maxLines = 1,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

// ─── Music History → "Top <year>" (Rocksky Wrapped) ─────────────────────────
// A person's year in music, from Rocksky's own year-in-review endpoint
// (app.rocksky.stats.getWrapped): a totals card with four stat tiles, then
// their top artists, tracks, albums and genres. Laid out like the rest of
// the profile — glass bubbles rimmed with each cover's own color, one item
// per row of the profile's single LazyColumn.

/** Small accent palette for the stat tiles and genre chips — Stellar pink
 *  first, then colors that sit well beside it on the dark sky. */
private val WrappedAccents = listOf(
    Color(0xFFFF4FA1), Color(0xFFA78BFA), Color(0xFF22D3EE),
    Color(0xFFFBBF24), Color(0xFF34D399), Color(0xFFFB7185), Color(0xFF818CF8)
)

private fun wrappedCount(n: Long): String = com.mediaviewer.util.DateText.groupedInteger(n)

private fun wrappedListeningTime(minutes: Long): String {
    if (minutes < 60) return "${minutes}m"
    val h = minutes / 60
    val m = minutes % 60
    if (h < 24) return "${h}h ${m}m"
    return "${h / 24}d ${h % 24}h"
}

/** Rocksky reports the peak hour in UTC; shown in the viewer's own time. */
private fun wrappedPeakHour(hourUtc: Int): String {
    val local = com.mediaviewer.util.DateText.utcHourToLocal(hourUtc)
    return when {
        local == 0 -> "12 AM"
        local < 12 -> "$local AM"
        local == 12 -> "12 PM"
        else -> "${local - 12} PM"
    }
}

private fun wrappedDay(date: String?): String? = runCatching {
    com.mediaviewer.util.DateText.format(com.mediaviewer.util.parseIsoDateUtcMillis(date!!), "MMM d", utc = true)
}.getOrNull()

private fun LazyListScope.profileMusicWrappedRows(
    year: Int,
    wrapped: com.mediaviewer.model.RockskyWrapped?,
    liquidGlass: Boolean,
    tint: Color
) {
    if (wrapped == null) {
        item(key = "wrapped_loading_$year") {
            Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
        }
        return
    }
    item(key = "wrapped_totals_$year") {
        WrappedTotalsCard(wrapped, liquidGlass, tint, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
    if (wrapped.topArtists.isNotEmpty()) {
        item(key = "wrapped_artists_h_$year") { WrappedSectionHeader("Top Artists", tint) }
        wrapped.topArtists.forEachIndexed { i, e ->
            item(key = "wrapped_artist_${year}_$i") {
                if (i == 0) WrappedFeaturedRow(e, "#1 ARTIST", circle = true, liquidGlass, tint)
                else WrappedRankRow(i + 1, e, circle = true, liquidGlass, tint)
            }
        }
    }
    if (wrapped.topTracks.isNotEmpty()) {
        item(key = "wrapped_tracks_h_$year") { WrappedSectionHeader("Top Tracks", tint) }
        wrapped.topTracks.forEachIndexed { i, e ->
            item(key = "wrapped_track_${year}_$i") {
                if (i == 0) WrappedFeaturedRow(e, "#1 TRACK", circle = false, liquidGlass, tint)
                else WrappedRankRow(i + 1, e, circle = false, liquidGlass, tint)
            }
        }
    }
    if (wrapped.topAlbums.isNotEmpty()) {
        item(key = "wrapped_albums_h_$year") { WrappedSectionHeader("Top Albums", tint) }
        wrapped.topAlbums.chunked(3).forEachIndexed { r, row ->
            item(key = "wrapped_albums_${year}_$r") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEachIndexed { c, e ->
                        WrappedAlbumCard(r * 3 + c + 1, e, liquidGlass, tint, Modifier.weight(1f))
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    if (wrapped.topGenres.isNotEmpty()) {
        item(key = "wrapped_genres_h_$year") { WrappedSectionHeader("Top Genres", tint) }
        item(key = "wrapped_genres_$year") { WrappedGenreChips(wrapped.topGenres, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
    }
    item(key = "wrapped_credit_$year") {
        Text(
            "Stats from Rocksky", color = DimGray.copy(alpha = 0.7f), fontSize = 10.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)
        )
    }
}

/** A section title between two hairlines, the same way Hub rows are
 *  labelled. */
@Composable
private fun WrappedSectionHeader(title: String, tint: Color) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = wash(tint, 0.6f))
        Text(
            title, color = shadeText(tint, 0.35f), fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp)
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = wash(tint, 0.6f))
    }
}

/** Total scrobbles (big, in a gradient of the profile's own color), the
 *  listening time, and four stat tiles: new artists, longest streak, peak
 *  hour and best day. */
@Composable
private fun WrappedTotalsCard(w: com.mediaviewer.model.RockskyWrapped, liquidGlass: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                else Modifier.clip(shape).background(
                    Brush.verticalGradient(listOf(tint.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f)))
                ).border(1.dp, wash(tint, 0.45f), shape)
            )
            .padding(horizontal = 14.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("TOTAL SCROBBLES", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, letterSpacing = 3.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        val light = shade(tint, Color.White, 0.7f)
        val deep = shade(tint, Color.White, 0.15f)
        Text(
            wrappedCount(w.totalScrobbles),
            style = androidx.compose.ui.text.TextStyle(
                brush = Brush.linearGradient(listOf(deep, light, deep)),
                fontSize = 52.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp,
                fontFamily = if (com.mediaviewer.util.UiToggles.v3Ui) androidx.compose.material3.LocalTextStyle.current.fontFamily else null
            ),
            maxLines = 1
        )
        Text(
            "${wrappedListeningTime(w.listeningMinutes)} of music in ${w.year}",
            color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WrappedStatTile(androidx.compose.material.icons.Icons.Default.Mic, WrappedAccents[1],
                wrappedCount(w.newArtists), "New artists", liquidGlass, Modifier.weight(1f))
            WrappedStatTile(androidx.compose.material.icons.Icons.Default.LocalFireDepartment, WrappedAccents[0],
                "${w.longestStreakDays}d", "Longest streak", liquidGlass, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WrappedStatTile(androidx.compose.material.icons.Icons.Default.Schedule, WrappedAccents[2],
                w.peakHourUtc?.let { wrappedPeakHour(it) } ?: "—", "Peak hour", liquidGlass, Modifier.weight(1f))
            WrappedStatTile(androidx.compose.material.icons.Icons.Default.CalendarMonth, WrappedAccents[3],
                if (w.bestDayPlays > 0) "${wrappedCount(w.bestDayPlays)} plays" else "—",
                wrappedDay(w.bestDayDate)?.let { "Best day · $it" } ?: "Best day", liquidGlass, Modifier.weight(1f))
        }
    }
}

@Composable
private fun WrappedStatTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Color, value: String, label: String,
    liquidGlass: Boolean, modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = accent.copy(alpha = 0.55f), shape = shape)
                else Modifier.clip(shape).background(sunken(0.25f)).border(1.dp, wash(accent, 0.3f), shape)
            )
            .padding(12.dp)
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(wash(accent, 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Cover art / artist picture, with a music-note or person placeholder when
 *  Rocksky has none. */
@Composable
private fun WrappedArt(url: String?, circle: Boolean, size: Dp) {
    val shape = if (circle) CircleShape else RoundedCornerShape(size * 0.18f)
    Box(Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                if (circle) androidx.compose.material.icons.Icons.Default.Person else androidx.compose.material.icons.Icons.Default.MusicNote,
                contentDescription = null, tint = DimGray, modifier = Modifier.size(size * 0.42f)
            )
        }
    }
}

/** The #1 artist/track: a bigger bubble, rimmed and washed with its own
 *  cover color. */
@Composable
private fun WrappedFeaturedRow(e: com.mediaviewer.model.RockskyWrappedEntry, badge: String, circle: Boolean, liquidGlass: Boolean, tint: Color) {
    val coverTint = if (e.imageUrl != null) rememberDominantColor(e.imageUrl) else tint
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = coverTint, shape = shape)
                else Modifier.clip(shape).background(
                    Brush.horizontalGradient(listOf(coverTint.copy(alpha = 0.35f), Color.White.copy(alpha = 0.05f)))
                ).border(1.dp, wash(coverTint, 0.6f), shape)
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        WrappedArt(e.imageUrl, circle, 76.dp)
        Column(Modifier.weight(1f)) {
            Text(badge, color = shadeText(coverTint, 0.45f), fontSize = 11.sp,
                letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Text(e.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(e.subtitle.takeIf { it.isNotBlank() }, "${wrappedCount(e.plays)} plays").joinToString(" · ")
            Text(sub, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** #2–#5: the same bubble shape as a Recent row, rank first, plays last. */
@Composable
private fun WrappedRankRow(rank: Int, e: com.mediaviewer.model.RockskyWrappedEntry, circle: Boolean, liquidGlass: Boolean, tint: Color) {
    val coverTint = if (e.imageUrl != null) rememberDominantColor(e.imageUrl) else tint
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = coverTint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f)).border(1.dp, wash(coverTint, 0.6f), shape)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("$rank", color = DimGray, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.width(18.dp))
        WrappedArt(e.imageUrl, circle, 46.dp)
        Column(Modifier.weight(1f)) {
            Text(e.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.subtitle.isNotBlank()) {
                Text(e.subtitle, color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Text(wrappedCount(e.plays), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun WrappedAlbumCard(rank: Int, e: com.mediaviewer.model.RockskyWrappedEntry, liquidGlass: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val coverTint = if (e.imageUrl != null) rememberDominantColor(e.imageUrl) else tint
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = coverTint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f)).border(1.dp, wash(coverTint, 0.6f), shape)
            )
            .padding(6.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center) {
            if (e.imageUrl != null) {
                AsyncImage(model = pictureAt(e.imageUrl), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(androidx.compose.material.icons.Icons.Default.Album, contentDescription = null, tint = DimGray, modifier = Modifier.size(30.dp))
            }
        }
        Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
            Text("#$rank", color = if (rank == 1) shade(coverTint, Color.White, 0.45f) else DimGray,
                fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(e.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.subtitle.isNotBlank()) {
                Text(e.subtitle, color = DimGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WrappedGenreChips(genres: List<Pair<String, Long>>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        genres.forEachIndexed { i, (genre, count) ->
            val accent = WrappedAccents[i % WrappedAccents.size]
            val shape = RoundedCornerShape(50)
            Row(
                Modifier.clip(shape).background(wash(accent, 0.12f)).border(1.dp, wash(accent, 0.45f), shape)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(genre, color = shadeText(accent, 0.15f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text(wrappedCount(count), color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
            }
        }
    }
}

private fun LazyListScope.profileBacklogGridRows(items: List<PopfeedBacklogItem>, liquidGlass: Boolean, onOpenTitle: (PopfeedBacklogItem) -> Unit = {}, columns: Int = 3) =
    posterRows(items, "backlog", columns, { it.uri }) { item, cell -> BacklogCard(item = item, liquidGlass = liquidGlass, onOpenTitle = onOpenTitle, modifier = cell) }

/** Posters, [columns] to a line. */
private fun <T> LazyListScope.posterRows(items: List<T>, name: String, columns: Int, uri: (T) -> String, card: @Composable (T, Modifier) -> Unit) {
    val rows = items.chunked(columns)
    itemsIndexed(rows, key = { i, row -> "${name}_row_${columns}_${i}_${row.firstOrNull()?.let(uri) ?: i}" }) { _, row ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            row.forEach { card(it, Modifier.weight(1f)) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** v3: titles as Search's Titles tab has them: [columns] to a line, from edge
 *  to edge, 1dp apart. */
private fun <T> LazyListScope.titleRows(items: List<T>, name: String, columns: Int, uri: (T) -> String, card: @Composable (T, Modifier) -> Unit) {
    val rows = items.chunked(columns)
    itemsIndexed(rows, key = { i, row -> "${name}_titles_${columns}_${i}_${row.firstOrNull()?.let(uri) ?: i}" }) { i, row ->
        Row(Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else 1.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            row.forEach { card(it, Modifier.weight(1f)) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** v3: a title's tile as Search's Titles tab draws it (see TitleTile): its
 *  cover, its name where there's none, and a bar in the color under it. */
@Composable
private fun ProfileTitleTile(cover: String?, title: String, year: String?, tint: Color, flight: String, onClick: () -> Unit, modifier: Modifier, bar: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val tap = rememberHapticTap()
    Column(modifier.flightTile(flight).v3Surface(tint).clickable { tap(); onClick() }) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f), contentAlignment = Alignment.Center) {
            Text(
                listOfNotNull(title, year).joinToString("\n"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(8.dp)
            )
            if (cover != null) AsyncImage(model = pictureAt(cover), contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(Color.Black))
        }
        // (In the cover's own color, as the title's page is. v4: its outline
        // at the sides and bottom only, so it comes out of the cover.)
        val coverColor = v3Fill(rememberDominantColor(cover ?: ""))
        Row(
            Modifier.fillMaxWidth().height(28.dp).then(
                if (!com.mediaviewer.util.UiToggles.v4Ui) Modifier.background(coverColor)
                else Modifier.glassSheen(coverColor, RectangleShape, rim = false).drawBehind {
                    val line = 1.dp.toPx()
                    val rim = coverColor.copy(alpha = 0.85f * coverColor.alpha.coerceAtLeast(0.6f))
                    drawRect(rim, size = Size(line, size.height))
                    drawRect(rim, Offset(size.width - line, 0f), Size(line, size.height))
                    drawRect(rim, Offset(0f, size.height - line), Size(size.width, line))
                }
            ), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally), content = bar
        )
    }
}

/** v3: one review, its own stars in the bar. */
@Composable
private fun ReviewTile(review: PopfeedReview, tint: Color, onOpen: (PopfeedReview) -> Unit, modifier: Modifier) {
    val cover = rememberTitleCover(
        review.mediaImageUrl ?: review.mediaBackdropUrl, review.mediaTitle, review.mediaCategory, review.identifiersJson,
        review.releaseDate, review.mainCredit, review.imdbId
    )
    ProfileTitleTile(cover, review.mediaTitle, review.releaseDate.take(4).ifBlank { null }, tint, review.uri, { onOpen(review) }, modifier) {
        val rating = review.ratingOutOf5
        repeat(5) { i ->
            Icon(
                when { rating >= i + 0.75f -> Icons.Filled.Star; rating >= i + 0.25f -> Icons.Filled.StarHalf; else -> Icons.Filled.StarBorder },
                contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp)
            )
        }
    }
}

/** v3: one title on the Backlog, its name in the bar. */
@Composable
private fun BacklogTile(item: PopfeedBacklogItem, tint: Color, onOpen: (PopfeedBacklogItem) -> Unit, modifier: Modifier) {
    val cover = rememberTitleCover(
        item.imageUrl ?: item.mediaBackdropUrl, item.title, item.mediaCategory, item.identifiersJson,
        item.releaseDate, item.mainCredit, item.imdbId
    )
    ProfileTitleTile(cover, item.title, item.releaseDate.take(4).ifBlank { null }, tint, item.uri, { onOpen(item) }, modifier) {
        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

/** v3: a review as the card its stack has, with the stars under it. */
@Composable
private fun ReviewCard(review: PopfeedReview, tint: Color, onOpen: (PopfeedReview) -> Unit, modifier: Modifier) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.flightTile(review.uri).clip(shape).v3Surface(tint).border(1.5.dp, v3Fill(tint), shape).padding(1.5.dp).clip(shape)
            .clickable { tap(); onOpen(review) }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            PictureCard(
                rememberTitleCover(
                    review.mediaImageUrl ?: review.mediaBackdropUrl, review.mediaTitle, review.mediaCategory, review.identifiersJson,
                    review.releaseDate, review.mainCredit, review.imdbId
                ), review.mediaTitle
            )
        }
        CardStars(review.ratingOutOf5, tint, Modifier)
    }
}

/** A single Backlog tile: poster-shaped thumbnail in a liquid glass frame
 *  that extends a little further down to leave room for the title —
 *  tapping opens the same "full info menu" (Titles feature) Search's
 *  Titles tab cards do, via [TitleDetailOverlay] — see
 *  MainViewModel.openProfileTitle's own doc comment. Rim/background tint
 *  reflects that item's own poster color, the same way Reviews tiles
 *  reflect their thumbnail's color.
 *
 *  Just a thin wrapper around [TitlePosterCard] now — see that function's
 *  own doc comment for why it was pulled out. */
@Composable
private fun BacklogCard(item: PopfeedBacklogItem, liquidGlass: Boolean, onOpenTitle: (PopfeedBacklogItem) -> Unit = {}, modifier: Modifier = Modifier) {
    val cover = rememberTitleCover(
        item.imageUrl ?: item.mediaBackdropUrl, item.title, item.mediaCategory, item.identifiersJson,
        item.releaseDate, item.mainCredit, item.imdbId
    )
    TitlePosterCard(
        title = item.title, imageUrl = cover, liquidGlass = liquidGlass,
        onClick = { onOpenTitle(item) }, modifier = modifier.flightTile(item.uri)
    )
}

/** Titles feature: the exact same poster-tile format/style [BacklogCard]
 *  above already used for the profile's Backlog tab, pulled out so Search's
 *  Titles tab results grid (see SearchOverlay.kt) can render its results in
 *  that identical format, per spec ("It should show results in the same
 *  way they get shown in a profile's Backlog tab. Same format and
 *  style."). Rim/background tint reflects the poster's own dominant color,
 *  same as before. */
@Composable
fun TitlePosterCard(title: String, imageUrl: String?, liquidGlass: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tint = rememberDominantColor(imageUrl ?: "")
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(14.dp)
    val imageShape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    Column(
        modifier
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f))
            )
            .clickable(onClick = { tap(); onClick() })
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            if (imageUrl != null) {
                AsyncImage(model = pictureAt(imageUrl), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(imageShape))
            } else {
                Box(Modifier.fillMaxSize().clip(imageShape).background(Color.White.copy(0.10f)))
            }
        }
        // Title area is a single row — the text shrinks to fit rather than
        // wrapping to a second line, and is centered rather than left-aligned.
        Box(
            if (com.mediaviewer.util.UiToggles.v3Ui) Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 6.dp) else Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            ShrinkToFitText(title, baseFontSize = 10.sp, minFontSize = 7.sp)
        }
    }
}

/** A single line of text that shrinks its font size (down to [minFontSize])
 *  until it fits on one line, instead of wrapping or truncating with an
 *  ellipsis. Used for the Backlog card title, which needs to always show
 *  the whole title on exactly one row. */
@Composable
private fun ShrinkToFitText(text: String, baseFontSize: androidx.compose.ui.unit.TextUnit, minFontSize: androidx.compose.ui.unit.TextUnit) {
    var fontSize by remember(text) { mutableStateOf(baseFontSize) }
    var readyToDraw by remember(text) { mutableStateOf(false) }
    Text(
        text,
        color = Color.White,
        fontSize = fontSize,
        lineHeight = if (com.mediaviewer.util.UiToggles.v3Ui) fontSize * 1.3f else androidx.compose.ui.unit.TextUnit.Unspecified,
        fontWeight = FontWeight.Medium,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { result ->
            if (result.didOverflowWidth && fontSize > minFontSize) {
                fontSize = (fontSize.value - 1f).coerceAtLeast(minFontSize.value).sp
            } else {
                readyToDraw = true
            }
        },
        modifier = Modifier.fillMaxWidth().drawWithContent { if (readyToDraw) drawContent() }
    )
}

// ─── Text Posts ──────────────────────────────────────────────────────────────

/** A "Text Posts" tab bubble — same card treatment as [BlogBubble], but shows
 *  the post's full text (no title/truncation-to-one-line) since these posts
 *  don't have a separate title the way blogs do. */
@Composable
private fun TextPostBubble(item: MediaItem, liquidGlass: Boolean, tint: Color, onOpen: () -> Unit, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    // A text post wears its uploader's own profile color, wherever it shows.
    @Suppress("NAME_SHADOWING")
    val tint = if (item.author.did.isNotBlank()) rememberAuthorProfileTint(item.author.did, item.author.avatarUrl) else tint
    val shape = RoundedCornerShape(postGap(16.dp))
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    val emoji = item.isEmojiTextshot
    Box(
        modifier
            .fillMaxWidth()
            .flightTile(item.id, words = !item.isEmojiTextshot)
            .postSelectable(item, shape)
            .then(
                if (com.mediaviewer.util.UiToggles.v3Ui) Modifier.v3PostFill(tint)
                else if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f))
            )
            // A Textshot with emoji is a picture: the bubble takes the
            // picture's own aspect ratio (a square, normally) and the
            // picture fills it. Plain text keeps its padded, text-sized bubble.
            .then(if (emoji) Modifier.aspectRatio((item.aspectRatio ?: 1f).coerceIn(0.2f, 5f)) else Modifier)
            .clickable(onClick = { if (!PostSelection.active) { tap(); onOpen() } })
            .then(if (emoji) Modifier else Modifier.padding(16.dp))
    ) {
        val blurNsfw = LocalHateFunBlurNsfw.current && item.isNsfwLabeled
        if (emoji) {
            TextshotEmojiImage(
                item.textshotImageUrl, cornerRadius = postGap(16.dp),
                modifier = (if (blurNsfw) Modifier.blur(40.dp) else Modifier).fillMaxSize()
            )
        } else DmMessageText(
            item.text, item.facets, color = Color.White.copy(0.92f), fontSize = 14.sp, lineHeight = 19.sp,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            modifier = if (blurNsfw) Modifier.blur(40.dp) else Modifier
        )
        if (blurNsfw) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f)))
        }
    }
}

/** The "All"/masonry-grid version of [TextPostBubble] (feature request #2):
 *  a text post taking part in the two-column masonry needs to actually fit
 *  in one column, not spill across both — but per feedback it needs to
 *  stay the *same bubble* otherwise: sized to its own text (not a fixed
 *  aspect-ratio box, which was leaving huge empty space under short posts),
 *  no line cap/ellipsis, just narrower and with smaller font+padding so
 *  the same content that used to span the full width now settles into one
 *  column's worth instead. */
@Composable
private fun CompactTextPostBubble(item: MediaItem, liquidGlass: Boolean, tint: Color, shape: RoundedCornerShape, onOpen: () -> Unit, maxLines: Int = Int.MAX_VALUE) {
    // A text post wears its uploader's own profile color, wherever it shows.
    @Suppress("NAME_SHADOWING")
    val tint = if (item.author.did.isNotBlank()) rememberAuthorProfileTint(item.author.did, item.author.avatarUrl) else tint
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    val emoji = item.isEmojiTextshot
    Box(
        Modifier
            .fillMaxWidth()
            .postSelectable(item, shape)
            .then(
                if (com.mediaviewer.util.UiToggles.v3Ui) Modifier.v3PostFill(tint)
                else if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f))
            )
            // Textshot with emoji: bubble matches the picture's aspect ratio.
            .then(if (emoji) Modifier.aspectRatio((item.aspectRatio ?: 1f).coerceIn(0.2f, 5f)) else Modifier)
            .clickable(onClick = { if (!PostSelection.active) { tap(); onOpen() } })
            .then(if (emoji) Modifier else Modifier.padding(10.dp))
    ) {
        val blurNsfw = LocalHateFunBlurNsfw.current && item.isNsfwLabeled
        if (emoji) {
            TextshotEmojiImage(
                item.textshotImageUrl, cornerRadius = postGap(12.dp),
                modifier = (if (blurNsfw) Modifier.blur(36.dp) else Modifier).fillMaxSize()
            )
        } else DmMessageText(
            item.text, item.facets, color = Color.White.copy(0.92f), fontSize = 9.sp, lineHeight = 12.sp,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            modifier = if (blurNsfw) Modifier.blur(36.dp) else Modifier
        )
        if (blurNsfw) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f)))
        }
    }
}

// ─── Blogs (Leaflet) ─────────────────────────────────────────────────────────

/** A single blog card.
 *
 *  With a thumbnail: the image fills the card, title pill top-right with
 *  the date pill directly under it — mirrors the blog reader's own header
 *  layout — and, if the blog has a description, a bubble bottom-left.
 *  Item 2 (bug fix): the title pill used to be capped at a small fixed
 *  width regardless of how much wider the card actually was, truncating
 *  titles that had plenty of room left to grow into — it's now measured
 *  against the card's own real width (via BoxWithConstraints) instead.
 *
 *  Without a thumbnail (item 3): rather than reusing the same
 *  overlaid-bubbles-on-a-blank-panel treatment, this is a compact two-row
 *  layout — title on the far left and the date on the far right of one
 *  row, with the description (if any) on its own row underneath, left
 *  aligned. No thumbnail means no art for pills to float over, so a plain
 *  compact block reads better than empty bubbles on a flat panel.
 *
 *  Item 7: the card's glass rim/background reflects the blog's own
 *  thumbnail color, same as Review cards — falling back to [fallbackAvatarUrl]
 *  (the posting account's own avatar color) when the blog has no thumbnail
 *  of its own to pull a color from.
 *
 *  Not private — the Hub's Blogs section (item: Hub Blogs) reuses this same
 *  card, passing [fixedHeight] (item 5) so every Hub blog card shares one
 *  height instead of one width, with width instead following each
 *  thumbnail's own aspect ratio at that height — the same way a plain
 *  Image/AsyncImage auto-sizes when only one dimension is constrained. */
@Composable
fun BlogBubble(
    blog: LeafletBlog, liquidGlass: Boolean, onOpenBlog: (LeafletBlog) -> Unit,
    modifier: Modifier = Modifier,
    fallbackAvatarUrl: String? = null,
    titleFontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
    fixedHeight: androidx.compose.ui.unit.Dp? = null,
    /** The author's DID: a card with no image wears the author's real
     *  profile color (banner + avatar blend), looked up by it. */
    authorDid: String? = null,
    /** The author's profile color when the caller already has it. */
    fallbackTint: Color? = null
) {
    val shape = RoundedCornerShape(16.dp)
    val dateText = formatCreatedAt(blog.createdAt)
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    // Imageless blogs wear the author's profile color — the real banner +
    // avatar blend, not the avatar alone (the old color).
    val tint = when {
        blog.thumbnailUrl != null -> rememberDominantColor(blog.thumbnailUrl)
        fallbackTint != null -> fallbackTint
        !authorDid.isNullOrBlank() -> rememberAuthorProfileTint(authorDid, fallbackAvatarUrl)
        else -> rememberDominantColor(fallbackAvatarUrl ?: "")
    }
    // Item 5: the Hub passes fixedHeight, which also means smaller/tighter
    // pills than the profile's full-size ones — same visual language, just
    // scaled down to fit a shorter horizontally-scrolling card.
    val compact = fixedHeight != null
    val dateFontSize = if (compact) 9.sp else 11.sp
    val descFontSize = if (compact) 9.sp else 11.sp
    val pillPadH = if (compact) 7.dp else 10.dp
    val pillPadV = if (compact) 3.dp else 5.dp
    val cardPad = if (compact) 6.dp else 10.dp
    // Bug fix (per feedback): a Hub blog card with no thumbnail used to
    // fall through to the profile's wide two-row title/date layout below —
    // a visibly different card shape sitting in the middle of a
    // horizontally-scrolling row of otherwise-identical thumbnail cards.
    // The Hub (fixedHeight != null) now always uses the "art card" layout:
    // a real thumbnail renders as before, and a missing one just renders
    // as a plain 1:1 square in that same layout (see the `hasThumbnail`
    // check just below) instead of switching card shapes. The profile's
    // own Blogs tab (fixedHeight == null) is unaffected — it keeps its
    // dedicated wide, stacked, no-thumbnail layout, since that context has
    // no "square thumbnail" size to imitate in the first place.
    val hasThumbnail = blog.thumbnailUrl != null
    val useArtLayout = hasThumbnail || fixedHeight != null

    BoxWithConstraints(
        modifier
            .then(if (fixedHeight != null) Modifier.height(fixedHeight) else Modifier)
            .flightTile(blog.uri)
            .clip(shape)
            .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape) else Modifier.background(Color.White.copy(0.06f)))
            .clickable { tap(); onOpenBlog(blog) }
    ) {
        // Item 2: title pill can grow to use the card's actual measured
        // width (minus the row's own edge padding) instead of a small
        // fixed cap. Bug avoidance: this only reads maxWidth on the
        // profile's non-fixedHeight cards, which sit in a fillMaxWidth
        // column and so get a real finite constraint here — the Hub's
        // fixedHeight cards sit in a horizontally-scrolling row, where the
        // incoming width constraint is unbounded (the row itself decides
        // width per-child from content, i.e. from the image's own aspect
        // ratio at a fixed height) — maxWidth in that case would read as
        // effectively infinite and wouldn't actually cap anything, so a
        // fixed heuristic proportional to the card's own height is used
        // there instead.
        //
        // Bug fix (per feedback — one thumbnailless Hub card still wasn't
        // square): that "* 1.15f" heuristic is deliberately generous for a
        // REAL thumbnail's card (its true width, set by the image's own
        // aspect ratio, isn't knowable synchronously here, so this only
        // needs to be a safe outer cap). But the no-thumbnail placeholder
        // is a true, exact 1:1 square (fillMaxHeight + aspectRatio(1f)) —
        // its width is fixedHeight, known exactly — and this same value
        // also bounds the bottom description pill (still a non-
        // matchParentSize child, so it still participates in sizing this
        // BoxWithConstraints). Capping it at `fixedHeight * 1.15f` let a
        // card with a long-enough description grow ~15% wider than its own
        // square thumbnail placeholder whenever that description's
        // natural wrapped width happened to want that room. Using the
        // square's exact width instead (minus this pill's own padding, so
        // its outer footprint — not just its inner content — stays within
        // the square) makes every thumbnailless Hub card square no matter
        // what its description says.
        val availableTitleWidth = when {
            fixedHeight != null && !hasThumbnail -> (fixedHeight - cardPad * 2).coerceAtLeast(24.dp)
            fixedHeight != null -> fixedHeight * 1.15f
            else -> (maxWidth - cardPad * 2).coerceAtLeast(40.dp)
        }

        if (useArtLayout) {
            // Bug fix (per feedback — inconsistent card shapes among
            // "thumbnailless" Hub cards): `hasThumbnail` above only checks
            // whether the blog record HAS a thumbnailUrl at all, not
            // whether that URL actually resolves to a real image. A blog
            // whose thumbnail blob is missing, private, or otherwise fails
            // to load doesn't fall back to the square placeholder used for
            // an actually-absent thumbnail — it stays on this branch and
            // renders through AsyncImage, which (with no successfully
            // loaded intrinsic size to scale from) has no reliable, shared
            // fallback width, so different failed thumbnails end up
            // differently — and non-square — sized instead of all matching
            // the same square footprint. SubcomposeAsyncImage's loading/
            // error slots let the *exact* square placeholder used for a
            // truly-absent thumbnail also render for one that's merely
            // failing to load, so every non-image card in the row ends up
            // the same shape regardless of which of those two cases it is.
            @Composable
            fun ThumbnailPlaceholder() {
                Box(Modifier.fillMaxHeight().aspectRatio(1f).background(Color.White.copy(0.10f)))
            }
            if (hasThumbnail) {
                if (fixedHeight != null) {
                    // Height fixed by the outer BoxWithConstraints above; width
                    // follows the image's own aspect ratio at that height,
                    // exactly like a plain Image constrained on one axis only.
                    SubcomposeAsyncImage(
                        model = pictureAt(blog.thumbnailUrl), contentDescription = null, contentScale = ContentScale.FillHeight,
                        modifier = Modifier.fillMaxHeight(),
                        loading = { ThumbnailPlaceholder() },
                        error = { ThumbnailPlaceholder() }
                    )
                } else {
                    // No forced height here — FillWidth scales the image to the
                    // card's width while preserving its native aspect ratio,
                    // and with no height constraint of its own the Box (and
                    // therefore the whole card) just wraps to whatever height
                    // that produces.
                    AsyncImage(model = pictureAt(blog.thumbnailUrl), contentDescription = null, contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth())
                }
            } else {
                // Hub-only (fixedHeight != null, see useArtLayout above): no
                // real thumbnail, so this card just acts as if it had a
                // plain 1x1 square one — same footprint a thumbnail would
                // have at this card height, so it lines up with its
                // neighbors in the row instead of standing out.
                ThumbnailPlaceholder()
            }
            // Scrim so the title/date/description bubbles stay legible over
            // busy thumbnail art — same idea used for media-post captions.
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(listOf(Color.Black.copy(0.05f), Color.Black.copy(0.4f)))
                )
            )

            // Bug fix (Hub blog cards stretching way past a square/the
            // image's real width, long titles left dead space or got
            // clipped to one line): this header used to be a hug-content
            // Column pinned to TopEnd with `.fillMaxWidth()`. Two problems
            // with that: (1) a long title could only grow from the right
            // edge inward, leaving a gap on the left instead of using that
            // space, and (2) fillMaxWidth() sizes against this
            // BoxWithConstraints's own INCOMING constraints — but the Hub
            // renders these cards inside a horizontally-scrolling Row (see
            // BlogsSectionContent), which measures its children with an
            // effectively unbounded max width so the whole row can scroll.
            // fillMaxWidth() under an unbounded max width blows up to that
            // huge value instead of the card's real (bounded) width — set
            // by the OTHER child here (the square ThumbnailPlaceholder, or
            // the loaded image's own aspect-ratio-derived width) — so the
            // title pill, and with it the whole card (Box sizes to its
            // widest child), stretched out far past the square shape a
            // thumbnailless card is supposed to have.
            //
            // matchParentSize() (already used correctly by the scrim Box
            // right above) fixes both: it sizes this Column to whatever the
            // Box actually resolved to from its real, bounded children —
            // exactly the square/image width, no more and no less — so the
            // title pill reaches both true edges and wraps up to 3 lines
            // instead of overflowing or leaving dead space. The profile's
            // own Blogs tab is a normal fillMaxWidth column (never
            // unbounded) and is unaffected either way. The date pill stays
            // on its own line underneath, right-aligned via its own
            // Modifier.align(Alignment.End).
            Column(Modifier.matchParentSize().padding(cardPad), horizontalAlignment = Alignment.Start) {
                ProfileGlassPill(
                    text = blog.title, liquidGlass = liquidGlass, tint = tint, fontSize = titleFontSize, bold = true,
                    compact = compact, maxLines = 3, textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
                if (dateText.isNotBlank()) {
                    Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
                    val pillShape = RoundedCornerShape(12.dp)
                    Box(
                        Modifier
                            .align(Alignment.End)
                            .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = pillShape) else Modifier.clip(pillShape).background(Color.White.copy(0.08f)))
                            .padding(horizontal = pillPadH, vertical = pillPadV)
                    ) {
                        Text(dateText, color = Color.White.copy(0.85f), fontSize = dateFontSize, lineHeight = dateFontSize)
                    }
                }
            }

            if (!blog.description.isNullOrBlank()) {
                val descShape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(cardPad)
                        .widthIn(max = availableTitleWidth)
                        .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = descShape) else Modifier.clip(descShape).background(Color.White.copy(0.08f)))
                        .padding(horizontal = pillPadH, vertical = if (compact) 6.dp else 8.dp)
                ) {
                    Text(blog.description, color = Color.White.copy(0.9f), fontSize = descFontSize, lineHeight = (descFontSize.value * 1.35f).sp,
                        maxLines = if (compact) 2 else 4, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            // Item 3: compact no-thumbnail layout, profile only (see
            // useArtLayout above — the Hub never reaches this branch). No
            // art means no reason to keep the overlaid-pills-on-a-blank-
            // panel treatment — this is just title/date on one row and
            // (optional) description on the next, both left-anchored,
            // inside the same glass card.
            Column(
                Modifier.fillMaxWidth().padding(cardPad),
                verticalArrangement = Arrangement.Top
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        blog.title, color = Color.White, fontSize = titleFontSize, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    if (dateText.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(dateText, color = Color.White.copy(0.6f), fontSize = dateFontSize, maxLines = 1)
                    }
                }
                if (!blog.description.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        blog.description, color = Color.White.copy(0.75f), fontSize = descFontSize,
                        lineHeight = (descFontSize.value * 1.35f).sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** Item 19: a single Streamplace VOD in the profile's Vods tab — thumbnail,
 *  title, and a duration/date pill row, in the same glass-bubble language
 *  as blogs/reviews elsewhere on the profile. Tapping opens it externally
 *  for now since this app has no video-playback surface for Streamplace's
 *  own playlist format (distinct from the Bluesky video posts it already
 *  plays) — see item 19's "Live Now"/playback follow-up. */
@Composable
private fun VodBubble(vod: com.mediaviewer.model.StreamplaceVideoView, liquidGlass: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val context = com.mediaviewer.ui.compat.LocalContext.current
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    Row(
        modifier
            .fillMaxWidth()
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f))
            )
            .clickable {
                tap()
                val webUrl = "https://stream.place/${vod.authorHandle}/vod/${vod.uri.substringAfterLast('/')}"
                runCatching {
                    com.mediaviewer.ui.compat.openUrl(context, webUrl)
                }
            }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(width = 96.dp, height = 60.dp).flightTile(vod.uri).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(0.3f))) {
            if (vod.thumbUrl != null) {
                AsyncImage(model = pictureAt(vod.thumbUrl), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            val totalSeconds = vod.durationMs / 1000
            val durationText = "%d:%02d".jformat(totalSeconds / 60, totalSeconds % 60)
            Text(
                durationText, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .background(Color.Black.copy(0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        Column(Modifier.weight(1f)) {
            Text(vod.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val dateText = formatCreatedAt(vod.createdAt)
            if (dateText.isNotBlank()) {
                Text(dateText, color = DimGray, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Formats an ISO-8601 timestamp (e.g. a record's createdAt) as a short
 *  human-readable date like "Jan 5, 2026". Returns "" if it can't be parsed
 *  so callers can just skip rendering the date pill. */
private fun formatCreatedAt(iso: String): String {
    if (iso.isBlank()) return ""
    return runCatching {
        com.mediaviewer.util.DateText.format(com.mediaviewer.platform.parseIsoInstantMillis(iso), "MMM d, yyyy")
    }.getOrDefault("")
}

/** "By @username" on the left, creation date on the right — same row, same
 *  sized glass pills. Used under the title in both the Blog and Review
 *  detail overlays. */
@Composable
private fun ByAndDateRow(author: AuthorInfo, createdAt: String, liquidGlass: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val pillShape = RoundedCornerShape(12.dp)
    val dateText = formatCreatedAt(createdAt)
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.fillMaxHeight()
                .then(
                    if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = pillShape)
                    else Modifier.clip(pillShape).background(Color.White.copy(0.08f))
                )
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text("By", color = DimGray, fontSize = 11.sp)
            if (author.avatarUrl != null) {
                IconPicture(author.did, author.avatarUrl, Modifier.size(16.dp).clip(iconShape(author.did)))
            }
            Text("@${author.handle}", color = Color.White.copy(0.85f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (dateText.isNotBlank()) {
            Box(
                Modifier.fillMaxHeight()
                    .then(
                        if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = pillShape)
                        else Modifier.clip(pillShape).background(Color.White.copy(0.08f))
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(dateText, color = Color.White.copy(0.85f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun BlogDetailOverlay(
    blog: LeafletBlog, author: AuthorInfo, liquidGlass: Boolean, tint: Color,
    isOwn: Boolean = false,
    onClose: () -> Unit,
    onEdit: (LeafletBlog) -> Unit = {},
    onDelete: (LeafletBlog) -> Unit = {}
) {
    // Item 12: the reader's page is a soft, dark version of the author's own
    // color — white text stays crisp on it — instead of flat black.
    val pageBrush = remember(tint) { blogPageBrush(tint) }
    val tap = rememberHapticTap()
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); Tips.request(TipTours.BLOG) }
    val context = com.mediaviewer.ui.compat.LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }
    // Live backdrop: the scrolling text is recorded so every header bubble
    // and the bottom bar blur exactly what's passing behind each of them
    // (the text is no longer cut off under a solid header).
    val layer = rememberGraphicsLayer()
    var layerOrigin by remember { mutableStateOf(Offset.Zero) }
    val backdrop = if (liquidGlass) remember(layer) { GlassBackdrop(layer) { layerOrigin } } else null
    val bubbleTint = remember(tint) { shade(tint, Color.Black, 0.1f) }
    DockWears(tint)
    val blogScroll = rememberScrollState()
    val blogScope = rememberCoroutineScope()

    Box(
        Modifier.fillMaxSize().background(pageBrush)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
    ) {
        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { layerOrigin = it.positionInRoot() }
                .drawWithContent {
                    if (liquidGlass && LiteGlass.LIVE) layer.record { this@drawWithContent.drawContent() }
                    drawContent()
                }
                .background(pageBrush)
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(blogScroll).landscapeReadable().padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(rememberTopCutoutClearance() + if (com.mediaviewer.util.UiToggles.v3Ui) BACK_BUBBLE_SIZE + 14.dp else 18.dp))
                // Title, byline and date are part of the page itself now
                // (they used to float above it as glass bubbles) — set like
                // the top of a printed article, so they scroll away with
                // the text and leave the whole screen for reading.
                val serif = androidx.compose.ui.text.font.FontFamily.Serif
                val accent = remember(tint) { shade(tint, Color.White, 0.55f) }
                val name = author.displayName.ifBlank { author.handle }
                val v3 = com.mediaviewer.util.UiToggles.v3Ui
                @Composable
                fun Title() {
                    Text(
                        blog.title.ifBlank { "Untitled" }, color = Color.White,
                        fontFamily = serif, fontWeight = FontWeight.Bold,
                        fontSize = 28.sp, lineHeight = 34.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                @Composable
                fun By() {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White.copy(0.6f))) { append("by ") }
                            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append(name) }
                            if (name != author.handle) {
                                withStyle(SpanStyle(color = Color.White.copy(0.45f))) { append("  @${author.handle}") }
                            }
                        },
                        fontSize = 14.sp, lineHeight = 19.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                // (v3: who it's by comes first, like on a post.)
                if (v3) By() else Title()
                Spacer(Modifier.height(10.dp))
                if (v3) Title() else By()
                val dateText = formatCreatedAt(blog.createdAt)
                val words = remember(blog.bodyText) { blog.bodyText.split(Regex("\\s+")).count { it.isNotBlank() } }
                val readMinutes = (words / 220).coerceAtLeast(1)
                val meta = listOfNotNull(dateText.takeIf { it.isNotBlank() }, if (words > 0) "$readMinutes min read" else null)
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        meta.joinToString("  ·  ").uppercase(), color = Color.White.copy(0.45f),
                        fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.width(56.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(wash(accent, 0.8f)))
                Spacer(Modifier.height(18.dp))
                if (!blog.description.isNullOrBlank()) {
                    Text(
                        blog.description, color = Color.White.copy(0.78f), fontSize = 16.sp, lineHeight = 23.sp,
                        fontFamily = serif,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                    )
                }
                // A Stellar blog's cover is its first inline image, so it
                // isn't repeated as a banner.
                if (blog.thumbnailUrl != null && !blog.isStellar) {
                    val bannerShape = RoundedCornerShape(16.dp)
                    AsyncImage(model = pictureAt(blog.thumbnailUrl), contentDescription = null, contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().clip(bannerShape))
                    Spacer(Modifier.height(16.dp))
                }
                if (blog.blocks.isNotEmpty()) {
                    LeafletBlocksContent(blocks = blog.blocks, liquidGlass = liquidGlass, tint = tint)
                } else {
                    if (blog.bodyText.isNotBlank() && looksLikeMarkdown(blog.bodyText)) {
                        MarkdownView(blog.bodyText, tint, Modifier.fillMaxWidth())
                    } else Text(blog.bodyText.ifBlank { "This blog has no readable text content." },
                        color = Color.White.copy(0.92f), fontSize = 15.sp, lineHeight = 23.sp)
                }
                Spacer(Modifier.height((if (com.mediaviewer.util.UiToggles.v3Ui) 24.dp else 120.dp) + WindowInsets.navBarSpace.asPaddingValues().calculateBottomPadding()))
            }
        }

        // Back to the top, once you've started reading down (same glass
        // arrow as profiles and Explore mode, blurring the text behind it).
        val showTop by remember { androidx.compose.runtime.derivedStateOf { blogScroll.value > with(density) { 320.dp.toPx() } } }
        androidx.compose.animation.AnimatedVisibility(
            visible = showTop,
            // (Level with Back: the same top, and the same size.)
            modifier = Modifier.align(Alignment.TopCenter).padding(top = rememberTopCutoutClearance()),
            enter = androidx.compose.animation.fadeIn(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleIn(com.mediaviewer.ui.theme.motion(), initialScale = 0.8f),
            exit = androidx.compose.animation.fadeOut(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleOut(com.mediaviewer.ui.theme.motion(), targetScale = 0.8f)
        ) {
            ScrollToTopGlassBubble(liquidGlass = liquidGlass, tint = bubbleTint, backdrop = backdrop) {
                blogScope.launch { blogScroll.animateScrollTo(0) }
            }
        }

        // ── Interaction bar (like the profile's), on every blog: Back is
        // its first button on the left (it used to be a separate bubble in
        // the top corner); your own blogs add Edit/Delete after it. ──
        val barShape = RoundedCornerShape(26.dp)
        val pillHeight = if (liquidGlass) 44.dp else 36.dp
        @Composable
        fun BarIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable { tap(); onClick() }, contentAlignment = Alignment.Center) { content() }
        }
        val barContent: @Composable () -> Unit = {
            Row(
                Modifier.height(pillHeight).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BarIcon(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(21.dp))
                }
                if (isOwn) BarIcon(onClick = { onEdit(blog) }) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit blog", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                if (isOwn) BarIcon(onClick = { confirmDelete = true }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete blog", tint = Color(0xFFFF8A80), modifier = Modifier.size(21.dp))
                }
            }
        }
        // v3 has no second bar above the dock: Back is at the top left, as on
        // every other page.
        if (com.mediaviewer.util.UiToggles.v3Ui) Box(Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = rememberTopCutoutClearance())) {
            ProfileBackBubble(liquidGlass = liquidGlass, tint = bubbleTint, backdrop = backdrop, onClick = onClose)
        }
        if (com.mediaviewer.util.UiToggles.v3Ui) {
            if (isOwn) PageActions(
                listOf(
                    PageAction(Icons.Default.Edit, "Edit blog") { onEdit(blog) },
                    PageAction(Icons.Default.Delete, "Delete blog") { confirmDelete = true }
                ), tint, Modifier.align(Alignment.BottomEnd)
            )
        } else Box(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navBarSpace)
                .height(if (liquidGlass) 60.dp else 52.dp).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (liquidGlass) {
                LiquidGlassSurface(modifier = Modifier.height(pillHeight), shape = barShape, tint = bubbleTint, backdrop = backdrop) { barContent() }
            } else {
                Box(Modifier.height(pillHeight).clip(barShape).background(Color.Black.copy(alpha = 0.7f))) { barContent() }
            }
        }

        if (confirmDelete) {
            Box(
                Modifier.fillMaxSize()
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { confirmDelete = false },
                contentAlignment = Alignment.Center
            ) {
                val shape = RoundedCornerShape(20.dp)
                Column(
                    Modifier.padding(horizontal = 36.dp).widthIn(max = 340.dp).fillMaxWidth()
                        .popupPanel(tint, shape)
                        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
                        .padding(18.dp)
                ) {
                    Text("Delete this blog?", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (blog.isStellar) "\"${blog.title}\" will be removed for good."
                        else "\"${blog.title}\" is a Leaflet blog — it'll be removed from Leaflet too.",
                        color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.weight(1f).height(42.dp).popupButtonFill(tint, RoundedCornerShape(21.dp))
                                .clickable { tap(); confirmDelete = false },
                            contentAlignment = Alignment.Center
                        ) { Text("Cancel", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                        Box(
                            Modifier.weight(1f).height(42.dp).popupButtonFill(if (com.mediaviewer.util.UiToggles.v3Ui) tint else Color(0xFFE5484D), RoundedCornerShape(21.dp), strong = true)
                                .clickable { tap(); confirmDelete = false; onDelete(blog) },
                            contentAlignment = Alignment.Center
                        ) { Text("Delete", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

/** Item 8: renders a Leaflet document's parsed block tree — headers, bold
 *  runs, checklist items, and inline images — instead of just printing
 *  [LeafletBlog.bodyText]'s flattened plain text. Consecutive
 *  [LeafletBlock.ChecklistItem]s are grouped so they sit tight against each
 *  other (a real checklist) rather than getting the same paragraph spacing
 *  as everything else. */
@Composable
private fun LeafletBlocksContent(blocks: List<LeafletBlock>, liquidGlass: Boolean, tint: Color) {
    // Bug fix (per feedback): text-row alignment (Leaflet's own per-block
    // "text-align-left/center/right", now carried through as
    // LeafletBlock's `alignment` field — see BlueskyRepository.
    // parseLeafletBlocks' `alignmentOf`) wasn't applied here at all, so
    // every block rendered start-aligned regardless of what the original
    // document actually specified. `textAlign` alone is a no-op unless the
    // Text also has room to align *within* — i.e. actually spans the full
    // width instead of just wrapping to its own text's natural width — so
    // this also adds `Modifier.fillMaxWidth()` to each text block below,
    // matching what its alignment needs to have any visible effect.
    fun LeafletAlign.toTextAlign(): TextAlign = when (this) {
        LeafletAlign.START -> TextAlign.Start
        LeafletAlign.CENTER -> TextAlign.Center
        LeafletAlign.END -> TextAlign.End
    }
    fun LeafletAlign.toHorizontalArrangement(): Arrangement.Horizontal = when (this) {
        LeafletAlign.START -> Arrangement.Start
        LeafletAlign.CENTER -> Arrangement.Center
        LeafletAlign.END -> Arrangement.End
    }

    var i = 0
    Column(Modifier.fillMaxWidth()) {
        while (i < blocks.size) {
            val block = blocks[i]
            when (block) {
                is LeafletBlock.Header -> {
                    val fontSize = when (block.level) { 1 -> 22.sp; 2 -> 19.sp; 3 -> 17.sp; else -> 15.sp }
                    Text(markdownInline(block.text), color = Color.White, fontSize = fontSize, fontWeight = FontWeight.Bold,
                        lineHeight = fontSize.value.times(1.3f).sp, textAlign = block.alignment.toTextAlign(),
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp))
                    i++
                }
                is LeafletBlock.Paragraph -> {
                    // Markdown (the way Notes is written): rendered like
                    // Notes renders it — bold, italics, checklists, lists,
                    // headings, quotes.
                    val plainRuns = block.spans.none { it.bold }
                    val joined = block.spans.joinToString("") { it.text }
                    if (plainRuns && looksLikeMarkdown(joined)) {
                        MarkdownView(joined, tint, Modifier.fillMaxWidth().padding(bottom = 10.dp))
                        i++
                        continue
                    }
                    Text(
                        buildAnnotatedString {
                            block.spans.forEach { span ->
                                if (span.bold) {
                                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(markdownInline(span.text)) }
                                } else {
                                    append(markdownInline(span.text))
                                }
                            }
                        },
                        color = Color.White.copy(0.92f), fontSize = 14.sp, lineHeight = 21.sp,
                        textAlign = block.alignment.toTextAlign(),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                    )
                    i++
                }
                is LeafletBlock.ImageBlock -> {
                    // Bug fix (per feedback — cropped images with a black
                    // gap below them): this used to force the image's
                    // container into a fixed heightIn(min=120, max=320)
                    // range that had nothing to do with the image's own
                    // aspect ratio at its rendered width. A wide/short
                    // image (natural height under 120dp) left a visible
                    // gap of the panel's own background between the image
                    // and the panel's bottom edge/outline; a tall/narrow
                    // image (natural height over 320dp) got its bottom
                    // portion silently clipped off once the panel's own
                    // height was capped at 320dp. The container now just
                    // wraps to whatever height FillWidth naturally
                    // produces for that specific image, exactly like every
                    // other image-wraps-a-Box pattern elsewhere in this
                    // app (see BlogBubble's own no-fixedHeight thumbnail
                    // branch) — no min, no max, so no gap and no crop
                    // either way. The 10dp spacing before the next block
                    // also moves to being the outermost modifier (an
                    // actual external margin) instead of sitting inside
                    // the clipped/bordered panel, where it was rendering
                    // as an internal gap between the image and the panel's
                    // own bottom outline rather than real spacing between
                    // blocks.
                    // Item 12: no glass fill behind images any more — it showed
                    // through transparent PNGs as a white-ish box. Aligned
                    // like the row it came from.
                    val shape = RoundedCornerShape(14.dp)
                    Box(
                        Modifier.padding(bottom = 10.dp).fillMaxWidth(),
                        contentAlignment = when (block.alignment) {
                            LeafletAlign.START -> Alignment.CenterStart
                            LeafletAlign.CENTER -> Alignment.Center
                            LeafletAlign.END -> Alignment.CenterEnd
                        }
                    ) {
                        AsyncImage(model = block.url, contentDescription = block.alt, contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth().clip(shape))
                    }
                    i++
                }
                is LeafletBlock.ChecklistItem -> {
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape) else Modifier.clip(shape).background(Color.White.copy(0.06f)))
                            .padding(vertical = 4.dp)
                            .padding(bottom = 10.dp)
                    ) {
                        // Consume every consecutive checklist item here so
                        // the whole run shares one glass panel instead of
                        // one panel per line.
                        while (i < blocks.size) {
                            val item = blocks[i] as? LeafletBlock.ChecklistItem ?: break
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = item.alignment.toHorizontalArrangement()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        Modifier.size(18.dp).clip(RoundedCornerShape(5.dp))
                                            .then(
                                                if (item.checked) Modifier.background(wash(tint, (tint.alpha).coerceAtLeast(0.7f)))
                                                else Modifier.border(1.5.dp, Color.White.copy(0.4f), RoundedCornerShape(5.dp))
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (item.checked) {
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                    Text(
                                        markdownInline(item.text), color = if (item.checked) Color.White.copy(0.55f) else Color.White.copy(0.92f),
                                        fontSize = 14.sp, lineHeight = 19.sp,
                                        textDecoration = if (item.checked) TextDecoration.LineThrough else null
                                    )
                                }
                            }
                            i++
                        }
                    }
                }
            }
        }
    }
}

// ─── Reviews (Popfeed) ───────────────────────────────────────────────────────

@Composable
private fun ReviewRow(review: PopfeedReview, liquidGlass: Boolean, onOpenReview: (PopfeedReview) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    // Rims/backgrounds reflect the thumbnail's own colors, not a fixed neutral
    // tint — same idea as everywhere else these bubbles pull from a source
    // image, just per-review instead of per-profile.
    val cover = rememberTitleCover(
        review.mediaImageUrl ?: review.mediaBackdropUrl, review.mediaTitle, review.mediaCategory, review.identifiersJson,
        review.releaseDate, review.mainCredit, review.imdbId
    )
    val tint = rememberDominantColor(cover ?: "")
    Row(
        modifier
            .fillMaxWidth()
            .height(96.dp)
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f))
            )
            .clickable { tap(); onOpenReview(review) }
    ) {
        val imgShape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
        Box(
            Modifier.fillMaxHeight().width(70.dp).flightTile(review.uri)
                .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = imgShape) else Modifier.clip(imgShape))
        ) {
            if (cover != null) {
                AsyncImage(model = pictureAt(cover), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(imgShape))
            }
        }
        Column(Modifier.fillMaxHeight().weight(1f).padding(10.dp)) {
            Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                ProfileGlassPill(text = review.mediaTitle, liquidGlass = liquidGlass, tint = tint, fontSize = 13.sp, bold = true,
                    centerContent = true, modifier = Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(6.dp))
                StarRatingPill(rating = review.ratingOutOf5, liquidGlass = liquidGlass, tint = tint, centerContent = true, modifier = Modifier.fillMaxHeight())
            }
            Spacer(Modifier.height(6.dp))
            Text(
                review.reviewText, color = Color.White.copy(0.85f), fontSize = 12.sp, lineHeight = 15.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// Made non-private (this session) so the Hub's Mutual Review cards in
// SettingsSheet.kt can reuse the exact same star-rating look instead of
// re-implementing it — per feedback, "look at how Review stars look in the
// Reviews tab on profiles for reference."
@Composable
fun StarRatingPill(
    rating: Float, liquidGlass: Boolean, tint: Color = NeutralGlassTint, modifier: Modifier = Modifier,
    backdrop: GlassBackdrop? = null, compact: Boolean = false,
    // Bigger stars are opt-in per call site (TitleDetailOverlay's header
    // pill and its Reviews tab review-card rows pass their own larger
    // value) rather than a global default, so every other page that uses
    // this pill (profile Reviews tab rows, the standalone review popup,
    // the Hub's mutual review cards) keeps its original, unchanged size.
    starSize: Dp = 11.dp,
    // Item 9 (scoped centering): LiquidGlassSurface's content now defaults
    // to TopStart again — callers that stretch this pill taller than its
    // own stars (the review-page pills sized to fillMaxHeight to match a
    // sibling row's height) pass centerContent = true so the stars sit in
    // the pill's middle instead of pinned to its top. The same conditional
    // applies to the non-glass fallback Box so both modes read
    // identically.
    centerContent: Boolean = false
) {
    // Bug fix: this used to have its own bespoke shape (10.dp corner radius)
    // and padding (6.dp/3.dp) — visibly smaller/differently-rounded than
    // every other bubble on TitleDetailOverlay, which all go through
    // ProfileGlassPill's 14.dp-corner/8.dp-or-12.dp-padding "compact" pill
    // look. Matching those exactly (and drawing through the same
    // LiquidGlassSurface + live [backdrop], instead of the flat
    // [glassPanel] tint) makes this bubble genuinely the same size/style as
    // its neighbors rather than just visually similar.
    val shape = RoundedCornerShape(14.dp)
    val padH = if (compact) 8.dp else 12.dp
    val padV = if (compact) 3.dp else 6.dp
    @Composable
    fun Stars() {
    Row(
        Modifier.padding(horizontal = padH, vertical = padV),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Round to the nearest half star first (rather than just checking the
        // fractional part against a fixed 0.25 threshold) so a rating like
        // 4.8 correctly rounds up to a full 5th star instead of stalling on a
        // half star that's actually closer to the next whole star.
        val rounded = (kotlin.math.round(rating.coerceIn(0f, 5f) * 2f) / 2f)
        val full = kotlin.math.floor(rounded).toInt().coerceIn(0, 5)
        val hasHalf = (rounded - full) >= 0.5f && full < 5
        repeat(5) { i ->
            val icon = when {
                i < full -> Icons.Filled.Star
                i == full && hasHalf -> Icons.Filled.StarHalf
                else -> Icons.Filled.StarBorder
            }
            Icon(
                icon, contentDescription = null,
                tint = if (i < full || (i == full && hasHalf)) Color(0xFFFFC107) else Color.White.copy(0.3f),
                modifier = Modifier.size(starSize)
            )
        }
    }
    }
    if (liquidGlass) {
        LiquidGlassSurface(
            modifier = modifier, shape = shape, tint = tint, backdrop = backdrop,
            contentAlignment = if (centerContent) Alignment.Center else Alignment.TopStart
        ) { Stars() }
    } else {
        Box(
            modifier.clip(shape).background(Color.Black.copy(0.55f)),
            contentAlignment = if (centerContent) Alignment.Center else Alignment.TopStart
        ) { Stars() }
    }
}

@Composable
private fun ReviewDetailOverlay(review: PopfeedReview, author: AuthorInfo, liquidGlass: Boolean, onClose: () -> Unit) {
    val tint = rememberDominantColor(review.mediaImageUrl ?: "")
    DockWears(tint)
    // Prefer Popfeed's actual landscape/backdrop art for the wide banner.
    // Only fall back to the portrait poster (cropped) if the record truly
    // doesn't carry a separate landscape image.
    val bannerImage = review.mediaBackdropUrl ?: review.mediaImageUrl
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(0.94f))
            // Consumes all touches so they can't fall through to the tabs/
            // results underneath while this popup is open — a plain
            // .background() alone doesn't register as a hit-testable pointer
            // target in Compose, so without this a tap would pass straight
            // through to whatever's rendered beneath the popup.
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
    ) {
        Column(Modifier.fillMaxSize().padding(top = rememberTopCutoutClearance())) {
            // (Landscape: the top rows are as wide as the review below them.)
            Row(
                Modifier.landscapeReadable().padding(12.dp).height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CloseGlassBubble(liquidGlass = liquidGlass, tint = tint, onClick = onClose)
                Spacer(Modifier.width(10.dp))
                // Title bubble and star-rating bubble — same row, same height.
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    ProfileGlassPill(text = review.mediaTitle, liquidGlass = liquidGlass, tint = tint, fontSize = 15.sp, bold = true,
                        centerContent = true, modifier = Modifier.fillMaxHeight())
                    Spacer(Modifier.width(8.dp))
                    StarRatingPill(rating = review.ratingOutOf5, liquidGlass = liquidGlass, tint = tint, centerContent = true, modifier = Modifier.fillMaxHeight())
                }
            }
            ByAndDateRow(
                author = author, createdAt = review.createdAt, liquidGlass = liquidGlass, tint = tint,
                modifier = Modifier.landscapeReadable().padding(horizontal = 12.dp, vertical = 6.dp)
            )
            HorizontalDivider(color = Color.White.copy(0.08f), thickness = 0.5.dp, modifier = Modifier.landscapeReadable().padding(horizontal = if (rememberLandscape()) 12.dp else 0.dp))
            // Horizontal padding matches the 12dp used by the header row
            // above so the banner and body text's edges line up with the
            // buttons above them.
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).landscapeReadable().padding(horizontal = 12.dp, vertical = 20.dp)) {
                if (bannerImage != null) {
                    val shape = RoundedCornerShape(16.dp)
                    Box(
                        Modifier.fillMaxWidth().height(220.dp)
                            .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape) else Modifier.clip(shape))
                    ) {
                        AsyncImage(model = bannerImage, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(shape))
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Text(review.reviewText, color = Color.White.copy(0.92f), fontSize = 14.sp, lineHeight = 21.sp)
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

// ─── Titles (Review Support feature) ───────────────────────────────────────

/**
 * Titles feature: a title card's "full info menu" — used by Profile's
 * Backlog tab (Search's Titles tab was removed) and by tapping into a
 * review anywhere in the app (openMutualReview/openProfileReview route
 * here now too — see item 12's own reasoning below). Deliberately modeled
 * on [ReviewDetailOverlay] above for its tint — every bubble here, and the
 * background, are tinted from the same dominant-color-of-the-poster
 * pattern that overlay uses — but the layout is its own:
 *  - A fixed landscape/backdrop image fills the background — it does NOT
 *    scroll with the rest of the page (see the scroll structure below);
 *    every glass bubble on this page reads and blurs *that* live layer,
 *    the exact same [GlassBackdrop]/[LiquidGlassSurface] system the
 *    feed/timeline's own post bubbles use (item 9/11), rather than the
 *    flat static-tint [glassPanel] this page used before.
 *  - A portrait poster sits close to the left edge, slightly overlapping
 *    the bottom of the backdrop. To its right, height-confined to match
 *    the poster: the full title, then a row with the release date on the
 *    left and the star rating on the right, then "Directed by" (or the
 *    category's equivalent credit), then one separate bubble per genre in
 *    their own horizontally-scrolling row (item 6) — four rows total now
 *    that the tagline placeholder row is gone (item 8), each stretched to
 *    fill the poster's full height evenly instead of leaving the extra
 *    room as gaps.
 *  - Everything from here down is scrollable, and can be scrolled up to
 *    just under the phone's camera notch — only the backdrop stays put
 *    (item 11).
 *  - A horizontally-scrolling strip of round bubbles: "Summary" first,
 *    then one bubble per person (from the local reviews cache — see
 *    MainViewModel.friendsReviews) who's reviewed this exact title, most
 *    recent first. Tapping one — or swiping the panel below — switches
 *    between a Summary panel (the Wikipedia synopsis, plus its required
 *    attribution row when it's showing real Wikipedia text — see
 *    WikipediaRepository's own doc comment on why that's a real license
 *    requirement, not just a courtesy) and that person's full review.
 *    The selected bubble grows a small connector down into whichever
 *    panel is showing, so the two visually read as one continuous shape
 *    — a simplified take on the "extends down and connects, outline
 *    wraps around" effect from spec; the full elastic edge-locking
 *    physics described there is approximated here by auto-scrolling the
 *    strip to keep the selected bubble in view rather than true
 *    per-frame position-locking.
 *  - The bottom bar reads "Review" over the Summary panel, and splits
 *    into even Like/Review/Comment buttons over a review panel (item 12's
 *    second half) — Review always opens the composer in Review mode for
 *    this title; Like/Comment act on whichever review is currently open.
 *
 * Uses whatever real data [title] actually carries — Backlog cards and
 * reviews both supply real title/poster/backdrop/release date/genres/
 * director-or-equivalent (confirmed real fields on Popfeed's public
 * lexicon). `overview` is filled in a moment after this page opens, from
 * Wikipedia (see WikipediaRepository) — the one field Popfeed's schema has
 * no equivalent for at all — so it briefly shows a muted loading line
 * before either the real synopsis or a "no description found" message
 * replaces it.
 */

/** Maps Popfeed's raw `mainCreditRole` value (confirmed real lexicon enum:
 *  director/author/artist/showrunner/lead_actor/creator/studio/publisher/
 *  developer/performer/network) to the display prefix shown next to
 *  [TitleSearchResult.creator] — e.g. "director" -> "Directed by".
 *
 *  Bug fix: `mainCreditRole` is an optional field on Popfeed's lexicon — a
 *  fair number of real records carry a `mainCredit` name but no explicit
 *  role, which used to fall all the way through to the generic "By" even
 *  for a movie/TV title, where the main credit is overwhelmingly the
 *  director. [mediaCategory] (the record's own `creativeWorkType`, e.g.
 *  "movie"/"tv_show") lets that blank-role case default to "Directed by"
 *  specifically for those two categories instead, while still falling back
 *  to the generic "By" for everything else (games, books, music, etc.)
 *  where there's no single safe default to assume. */
private fun creatorRoleLabel(role: String?, mediaCategory: String? = null): String = when (role?.lowercase()) {
    "director" -> "Directed by"
    "author" -> "Written by"
    "showrunner", "creator" -> "Created by"
    "developer" -> "Developed by"
    "publisher" -> "Published by"
    "studio" -> "Studio"
    "network" -> "Network"
    "lead_actor" -> "Starring"
    "artist", "performer" -> "By"
    else -> when (mediaCategory?.lowercase()) {
        "movie", "tv_show", "tv_season", "tv_episode", "episode" -> "Directed by"
        else -> "By"
    }
}

/** Item 5: the header star pill's rating — averaged across every review
 *  [TitleDetailOverlay] actually has in hand for this title (its own
 *  `reviews` param: this account's own review, if any, plus whoever it
 *  subscribes to for Reviews — the exact same set already populating the
 *  Summary/Reviews tab strip just below). Popfeed doesn't run a server-side
 *  AppView that indexes every account's reviews into one queryable place
 *  (see BlueskyRepository's own comment on getPopfeedLikeSummary for the
 *  same limitation on likes) — an honest "every review across all of
 *  Popfeed" average isn't something this client, which only ever reads
 *  individual accounts' own repos, can compute. This is the most complete
 *  real number available, and it's consistent with what's shown just below
 *  it: 0 (no stars filled) only when there's truly nothing to average yet. */
private fun averageRating(reviews: List<FriendPopfeedReview>): Float =
    if (reviews.isEmpty()) 0f else reviews.map { it.review.ratingOutOf5 }.average().toFloat()

/** Popfeed's `releaseDate` is a raw ISO-8601 datetime string (e.g.
 *  "2010-07-16T00:00:00Z"). Popfeed's lexicon carries the *full* date (not
 *  just a year), so this now formats the whole thing as a short, readable
 *  date — "Jul 16, 2010" — for [TitleDetailOverlay]'s release pill, instead
 *  of truncating down to just the 4-digit year. Null (caller falls back to
 *  its own "Placeholder" text) if [iso] is blank or unparsable. */
private fun releaseDateLabel(iso: String): String? {
    if (iso.isBlank()) return null
    return runCatching {
        com.mediaviewer.util.DateText.format(com.mediaviewer.platform.parseIsoInstantMillis(iso), "MMM d, yyyy", utc = true)
    }.getOrNull() ?: iso.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }
}

@Composable
fun TitleDetailOverlay(
    title: TitleSearchResult,
    liquidGlass: Boolean,
    onClose: () -> Unit,
    // Item 12: the caller (ProfileOverlay) hands over the local reviews
    // cache already filtered down to this exact title and sorted most-
    // recent-first — see ProfileOverlay's own filtering right above where
    // this is called.
    reviews: List<FriendPopfeedReview> = emptyList(),
    preselectedReviewUri: String? = null,
    onOpenReview: (TitleSearchResult) -> Unit = {},
    reviewSocial: Map<String, MainViewModel.ReviewSocialState> = emptyMap(),
    onLoadReviewSocial: (PopfeedReview) -> Unit = {},
    onToggleReviewLike: (PopfeedReview) -> Unit = {},
    onPostReviewComment: (PopfeedReview, String) -> Unit = { _, _ -> },
    // Item 9: which review (if any) currently open belongs to me.
    selfDid: String = "",
    onDeleteReview: (PopfeedReview) -> Unit = {},
    // Backlog/Remove button: whether this title is in your Popfeed backlog.
    backlogState: MainViewModel.TitleBacklogState? = null,
    onCheckBacklog: (TitleSearchResult) -> Unit = {},
    onToggleBacklog: (TitleSearchResult) -> Unit = {}
) {
    // Covers: the Popfeed record's own images (stored on AT Protocol) first;
    // Wikipedia's lead image only when the record has none. A landscape
    // Wikipedia image (e.g. a TV logo) fills both the banner and the poster.
    val ownPoster = title.posterUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) }
    val ownBackdrop = title.backdropUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) }
    val wikiCover = title.wikipediaCoverUrl?.takeIf { ownPoster == null && ownBackdrop == null }
    val posterImage = ownPoster ?: wikiCover
    // A landscape Wikipedia image (often the show's logo) is shown whole in
    // the poster box rather than cropped to its middle.
    val posterFits = ownPoster == null && wikiCover != null && title.wikipediaCoverWide
    val coverSource = when {
        ownPoster != null || ownBackdrop != null -> CoverSource.POPFEED
        wikiCover != null -> CoverSource.WIKIPEDIA
        else -> CoverSource.NONE
    }
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    /** v3: the review a comment is being written on. */
    var commenting by remember(title.id) { mutableStateOf<String?>(null) }
    if (commenting != null) com.mediaviewer.ui.compat.BackHandler { commenting = null }
    val coverTint = rememberDominantColor(posterImage ?: ownBackdrop ?: wikiCover ?: "")
    LaunchedEffect(title.id, title.title) { onCheckBacklog(title) }
    // First time on a title page: its walkthrough (Tips.kt).
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); Tips.request(TipTours.TITLE) }
    // "Backlog" to add it, "Remove" once it's in your backlog; "…" while
    // that's being checked or changed. Null = not signed in (no button).
    val backlogLabel: String? = if (selfDid.isBlank()) null else when {
        backlogState == null || backlogState.checking || backlogState.busy -> "…"
        backlogState.listItemUri != null -> "Remove"
        else -> "Backlog"
    }
    val uriHandler = LocalUriHandler.current

    // Item 9/11: the exact same live "record what's actually drawn behind
    // the bubbles, then blur/reflect that" system the feed/timeline's own
    // post bubbles use — see MainFeedScreen's PostContent for the
    // reference this mirrors. The Box below that records into
    // [backdropLayer] is the ONLY thing on this page that doesn't scroll
    // (item 11) — every bubble further down reads this same live layer no
    // matter how far the page has been scrolled up over it.
    val backdropLayer = rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    val backdrop = if (liquidGlass) remember(backdropLayer) { GlassBackdrop(backdropLayer) { backdropOrigin } } else null

    // Item 11: "scroll up to just under the phone camera notch" — offsets
    // the scrollable viewport down by the cutout's own height (or a small
    // fixed minimum on phones with no cutout), so scrolled-up content stops
    // there instead of continuing all the way to the true top edge.
    //
    // Item 2: unioned with WindowInsets.statusBars' own top inset (which on
    // many devices still reports the status bar's normal height even while
    // hidden — the OS deliberately keeps that reserved so hidden-bar apps
    // don't draw straight into the cutout) and a 32dp floor (a typical real
    // status bar height, comfortably taller than a small circular camera
    // cutout) instead of displayCutout alone with a thin 14dp fallback —
    // that thinner number was always what this actually cleared, it just
    // went unnoticed while the now-fixed opaque status bar color painted a
    // solid bar tall enough to cover the shortfall regardless.
    val cutoutTop = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val topClearance = maxOf(cutoutTop, statusBarTop, rememberTopCutoutClearance()) // (small in landscape)

    val bannerHeight = 220.dp
    val posterWidth = 108.dp
    val posterHeight = posterWidth * 3f / 2f
    val overlap = 44.dp
    val bannerImage = ownBackdrop ?: ownPoster ?: wikiCover

    // Item 12: index 0 = Summary, 1..n = reviews. Starts on whichever
    // review this page was opened from (see ProfileOverlay's
    // preselectedReviewUri), or Summary otherwise.
    var selectedIndex by remember(title.id) {
        mutableStateOf(
            preselectedReviewUri?.let { uri -> reviews.indexOfFirst { it.review.uri == uri } }
                ?.takeIf { it >= 0 }?.plus(1) ?: 0
        )
    }
    // (Without a cover it has the color of whoever's review is open.)
    val reviewer = reviews.getOrNull(selectedIndex - 1)?.author
    val tint = if (!v3 || coverSource != CoverSource.NONE) coverTint
        else if (reviewer != null) rememberAuthorProfileTint(reviewer.did, reviewer.avatarUrl) else rememberSelfTint(null, coverTint)
    DockWears(tint)
    val tabsListState = rememberLazyListState()
    var selectorCenterX by remember { mutableStateOf<Float?>(null) }
    var dragAccum by remember { mutableStateOf(0f) }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex > 0) reviews.getOrNull(selectedIndex - 1)?.let { onLoadReviewSocial(it.review) }
        // Simplified stand-in for the described edge-locking behavior (see
        // this function's own doc comment above) — keeps the selected
        // bubble scrolled into view whenever the tab changes, whether that
        // was a tap or a swipe.
        runCatching { tabsListState.animateScrollToItem((selectedIndex - 1).coerceAtLeast(0)) }
    }

    Box(
        Modifier.fillMaxSize()
            // Same "swallow all touches" reasoning as ReviewDetailOverlay —
            // a plain .background() isn't hit-testable on its own.
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
    ) {
        // v4: the whole page, as it scrolls, recorded for Back's glass to bend
        // (the cover sliding up under it), as every page's is.
        val pageLayer = rememberGraphicsLayer()
        val pageAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
        val pageBackdrop = remember(pageLayer) { GlassBackdrop(pageLayer) { pageAt[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero } }
        val v4Page = com.mediaviewer.util.UiToggles.v4Ui && liquidGlass
        Box(if (v4Page) Modifier.fillMaxSize().onPlaced { pageAt[0] = it }.recordBackdrop(pageLayer, followsGradient = false) else Modifier.fillMaxSize()) {
        // ── Fixed background (item 11) — banner image + fade, recorded
        // live into backdropLayer for every glass bubble below to read. ──
        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { backdropOrigin = it.positionInRoot() }
                .drawWithContent {
                    if (liquidGlass && LiteGlass.LIVE) backdropLayer.record { this@drawWithContent.drawContent() }
                    drawContent()
                }
                .then(if (liquidGlass) Modifier else Modifier.background(OledBlack))
        ) {
            if (liquidGlass) SpaceSky(tint, Modifier.matchParentSize())
            // (Landscape: the banner, the page and its bottom bar share one width.)
            // (v3: without a banner the page itself is there.)
            if (bannerImage != null || !v3) Box(Modifier.fillMaxWidth().landscapeReadable(900.dp).height(bannerHeight)) {
                if (bannerImage != null) {
                    AsyncImage(model = bannerImage, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(wash(tint, 0.35f)), contentAlignment = Alignment.Center) {
                        Text("Placeholder", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                    }
                }
                // Fade under the banner into the dark fill covering the
                // rest of the fixed background beneath it.
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
            }
        }

        Column(Modifier.fillMaxSize()) {
            // Item 6: BoxWithConstraints just to learn how tall this
            // viewport actually is at runtime (varies by device/window
            // size) — the scrollable Column below uses that to floor its
            // own height at "enough to always scroll the poster clear of
            // the banner", per this function's own doc comment.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val viewportHeight = maxHeight
                val minScrollableHeight = (viewportHeight - topClearance) + (bannerHeight - overlap)
                Column(
                    Modifier.fillMaxWidth().padding(top = topClearance).verticalScroll(rememberScrollState())
                        .heightIn(min = minScrollableHeight)
                        // (Landscape: the title's page in a column of a comfortable width.)
                        .landscapeReadable(900.dp)
                ) {
                Spacer(Modifier.height(bannerHeight - overlap))

                // ── Poster + details row ────────────────────────────────
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 14.dp)) {
                    val posterShape = RoundedCornerShape(14.dp)
                    @Composable
                    fun PosterImage() {
                        if (posterImage != null) {
                            AsyncImage(
                                model = posterImage, contentDescription = null,
                                contentScale = if (posterFits) ContentScale.Fit else ContentScale.Crop,
                                modifier = if (posterFits) Modifier.fillMaxSize().padding(8.dp) else Modifier.fillMaxSize()
                            )
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (v3) com.mediaviewer.ui.theme.PlainText(title.title, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 6, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(6.dp))
                                else Text("Placeholder", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                    if (liquidGlass) {
                        LiquidGlassSurface(Modifier.width(posterWidth).height(posterHeight), shape = posterShape, tint = tint, backdrop = backdrop) {
                            Box(Modifier.fillMaxSize().clip(posterShape)) { PosterImage() }
                        }
                    } else {
                        Box(Modifier.width(posterWidth).height(posterHeight).clip(posterShape).background(Color.White.copy(0.10f))) { PosterImage() }
                    }
                    Spacer(Modifier.width(12.dp))
                    // Item 8: tagline row removed — the remaining four rows
                    // now stretch to fill the poster's full height evenly
                    // (top edge to bottom edge) instead of leaving the extra
                    // room as gaps between them.
                    // (v3 leaves out a row it has nothing for: the others stay
                    // as tall as they are when all four are there.)
                    fun ColumnScope.quarter() = if (v3) Modifier.height((posterHeight - 18.dp) / 4) else Modifier.weight(1f)
                    Column(Modifier.weight(1f).height(posterHeight), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ShrinkToFitTitleBubble(
                            title.title.ifBlank { "Placeholder" }, liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                            modifier = quarter().fillMaxWidth()
                        )
                        Row(quarter().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            // Item 7: Popfeed's own full release date, not
                            // just the year.
                            // (v3 leaves out what isn't known.)
                            val released = releaseDateLabel(title.releaseDate)
                            if (released != null || !v3) ProfileGlassPill(
                                text = released ?: "Placeholder",
                                liquidGlass = liquidGlass, tint = tint, fontSize = 12.sp, bold = false, compact = true,
                                backdrop = backdrop, centerContent = true, modifier = Modifier.fillMaxHeight()
                            )
                            Spacer(Modifier.weight(1f))
                            // Item 4: now the same shape/padding/backdrop as
                            // every other bubble on this page — see
                            // StarRatingPill's own doc comment.
                            //
                            // Item 5 (new): averaged from the real reviews
                            // this client actually has for this title — see
                            // averageRating's own doc comment just below
                            // this function for why that's this account's
                            // own review plus its Reviews-subscriptions,
                            // not a true site-wide average (Popfeed has no
                            // aggregation endpoint this app could call for
                            // that). Bigger stars (item 2) since this pill,
                            // sized to the poster's own height, has more
                            // room to spare than the smaller pills elsewhere
                            // on this page.
                            StarRatingPill(
                                rating = averageRating(reviews), liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                                starSize = 18.dp, centerContent = true, modifier = Modifier.fillMaxHeight()
                            )
                        }
                        // Item 5: defaults to "Directed by" for movie/TV
                        // when the record's own role is blank — see
                        // creatorRoleLabel's own doc comment.
                        if (title.creator != null || !v3) ProfileGlassPill(
                            text = title.creator?.let { "${creatorRoleLabel(title.creatorRole, title.mediaCategory)} $it" } ?: "Placeholder",
                            liquidGlass = liquidGlass, tint = tint, fontSize = 12.sp, bold = false, compact = true,
                            backdrop = backdrop, textAlign = TextAlign.Center, centerContent = true,
                            modifier = quarter().fillMaxWidth()
                        )
                        // Item 6: each genre gets its own bubble now,
                        // instead of one bubble with a comma-joined string.
                        if (title.genres.isNotEmpty() || !v3) Row(
                            quarter().fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val genreList = title.genres.takeIf { it.isNotEmpty() } ?: if (v3) emptyList() else listOf("Placeholder")
                            genreList.forEach { g ->
                                ProfileGlassPill(
                                    text = g, liquidGlass = liquidGlass, tint = tint, fontSize = 12.sp, bold = false, compact = true,
                                    backdrop = backdrop, centerContent = true, modifier = Modifier.fillMaxHeight()
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                // ── Item 12: Summary/Reviews tab strip ──────────────────
                Box(Modifier.fillMaxWidth().tipAnchor("title.tabs")) {
                TabBubbleRow(
                    reviews = reviews, selectedIndex = selectedIndex, listState = tabsListState,
                    liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                    onSelect = { selectedIndex = it },
                    onSelectorMoved = { selectorCenterX = it }
                )
                }
                TabConnectorNotch(centerX = selectorCenterX, tint = tint, liquidGlass = liquidGlass)

                // Swiping anywhere under the movie info section (on top of
                // the Summary/Review panel and below) switches tabs — a
                // discrete "drag far enough, snap to the next/previous tab"
                // gesture rather than a continuous drag-follow, since the
                // Summary and Review panels have very different natural
                // heights and don't fit a fixed-height page format.
                Box(
                    Modifier.fillMaxWidth().pointerInput(reviews.size) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (dragAccum < -70f && selectedIndex < reviews.size) selectedIndex++
                                else if (dragAccum > 70f && selectedIndex > 0) selectedIndex--
                                dragAccum = 0f
                            },
                            onDragCancel = { dragAccum = 0f }
                        ) { change, amount -> dragAccum += amount; change.consume() }
                    }
                ) {
                    if (selectedIndex == 0) {
                        Column {
                            SummaryPanel(title = title, liquidGlass = liquidGlass, tint = tint, backdrop = backdrop, onOpenLink = { uriHandler.openUri(it) })
                            Spacer(Modifier.height(8.dp))
                            CoverSourceBubble(
                                source = coverSource, articleUrl = title.wikipediaArticleUrl,
                                liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                                onOpenLink = { runCatching { uriHandler.openUri(it) } }
                            )
                        }
                    } else {
                        val fr = reviews.getOrNull(selectedIndex - 1)
                        if (fr != null) {
                            ReviewPanel(fr = fr, social = reviewSocial[fr.review.uri], liquidGlass = liquidGlass, tint = tint, backdrop = backdrop)
                        }
                    }
                }

                // Room for the fixed bottom bar so it never covers the tail
                // end of the scrolled content.
                Spacer(Modifier.height(listEnd(90.dp)))
                }
            }

            // ── Fixed bottom bar (item 3/12) ────────────────────────────
            // (Not in v3, which has no second bar above the dock.)
            val currentReview = reviews.getOrNull(selectedIndex - 1)
            if (v3) {
                if (commenting != null && commenting == currentReview?.review?.uri) DockGivesWay(true) { reach ->
                    Box(Modifier.fillMaxWidth().then(reach)) {
                        CommentComposerRow(
                            liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                            onSubmit = { text -> onPostReviewComment(currentReview!!.review, text); commenting = null }
                        )
                    }
                }
            } else if (selectedIndex == 0 || currentReview == null) {
                Box(Modifier.landscapeReadable(900.dp)) {
                TitleReviewBar(
                    liquidGlass = liquidGlass, tint = tint, backdrop = backdrop, onClick = { onOpenReview(title) },
                    backlogLabel = backlogLabel, onBacklog = { onToggleBacklog(title) }
                )
                }
            } else {
                var showCommentBox by remember(currentReview.review.uri) { mutableStateOf(false) }
                val social = reviewSocial[currentReview.review.uri]
                Column(Modifier.fillMaxWidth().landscapeReadable(900.dp)) {
                    if (showCommentBox) {
                        CommentComposerRow(
                            liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                            onSubmit = { text -> onPostReviewComment(currentReview.review, text); showCommentBox = false }
                        )
                    }
                    LikeReviewCommentBar(
                        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                        likedByMe = social?.likedByMe == true,
                        // Item 9: only my own review gets a Delete segment.
                        isOwnReview = selfDid.isNotBlank() && currentReview.author.did == selfDid,
                        onLike = { onToggleReviewLike(currentReview.review) },
                        onReview = { onOpenReview(title) },
                        onComment = { showCommentBox = !showCommentBox },
                        onDelete = { onDeleteReview(currentReview.review) },
                        // (Your own review: you've already seen it, so no Backlog.)
                        backlogLabel = backlogLabel.takeUnless { selfDid.isNotBlank() && currentReview.author.did == selfDid },
                        onBacklog = { onToggleBacklog(title) }
                    )
                }
            }
        }
        }

        // Close button — fixed in place, doesn't scroll away with the rest
        // of the page (item 11 only asks for the *background* to stay put,
        // but leaving the close control reachable at all times is the
        // obviously-intended usability behavior here).
        Box(Modifier.fillMaxWidth().landscapeReadable(900.dp).padding(top = topClearance + 4.dp, start = 12.dp, end = 12.dp)) {
            if (v4Page) ProfileBackBubble(liquidGlass, tint, pageBackdrop, onClick = onClose)
            else CloseGlassBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop, onClick = onClose)
        }
        if (v3 && commenting == null) {
            val shown = reviews.getOrNull(selectedIndex - 1)
            val mine = shown != null && selfDid.isNotBlank() && shown.author.did == selfDid
            val inBacklog = backlogLabel == "Remove"
            PageActions(
                buildList {
                    if (shown != null) {
                        add(PageAction(
                            Icons.Filled.FavoriteBorder, "Like", on = reviewSocial[shown.review.uri]?.likedByMe == true, onIcon = Icons.Filled.Favorite, move = ButtonMove.SPIN
                        ) { onToggleReviewLike(shown.review) })
                    }
                    add(PageAction(Icons.Filled.RateReview, "Review") { onOpenReview(title) })
                    if (shown != null) add(PageAction(Icons.Filled.ChatBubble, "Comment") { commenting = shown.review.uri })
                    if (mine) add(PageAction(Icons.Filled.Delete, "Delete review") {
                        LocalOverlays.confirm = ConfirmRequest("Delete this review?", "", "Delete", tint) { onDeleteReview(shown!!.review) }
                    })
                    // (Your own review: you've already seen it, so no Backlog.)
                    else if (backlogLabel != null) add(PageAction(Icons.Filled.WatchLater, "Backlog", on = inBacklog, onIcon = Icons.Filled.WatchLater, move = ButtonMove.RISE) { onToggleBacklog(title) })
                }, tint, Modifier.align(Alignment.BottomEnd),
                // (v4: their names, not icons.)
                textOnly = com.mediaviewer.util.UiToggles.v4Ui
            )
        }
    }
}

/** Item 12: the Summary/Reviews bubble strip between the movie info row and
 *  the tab content panel — "Summary" first, then one bubble per reviewer
 *  (icon + display name), most-recent-first. [onSelectorMoved] reports the
 *  selected bubble's own center-x (in this row's local coordinate space) so
 *  [TabConnectorNotch] can draw its connector directly beneath it. */
@Composable
private fun TabBubbleRow(
    reviews: List<FriendPopfeedReview>, selectedIndex: Int,
    listState: androidx.compose.foundation.lazy.LazyListState,
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onSelect: (Int) -> Unit, onSelectorMoved: (Float?) -> Unit
) {
    var rowLeft by remember { mutableStateOf(0f) }
    com.mediaviewer.ui.compat.LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { rowLeft = it.positionInRoot().x },
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            TabBubble(
                selected = selectedIndex == 0, liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                onClick = { onSelect(0) }, onPositioned = { if (selectedIndex == 0) onSelectorMoved(it - rowLeft) }
            ) {
                Text("Summary", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        itemsIndexed(reviews) { i, fr ->
            val tabIndex = i + 1
            TabBubble(
                selected = selectedIndex == tabIndex, liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                onClick = { onSelect(tabIndex) }, onPositioned = { if (selectedIndex == tabIndex) onSelectorMoved(it - rowLeft) }
            ) {
                IconPicture(fr.author.did, fr.author.avatarUrl, Modifier.size(20.dp).clip(iconShape(fr.author.did)).background(Color.White.copy(0.15f)))
                Spacer(Modifier.width(6.dp))
                Text(
                    fr.author.displayName.ifBlank { fr.author.handle }, color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TabBubble(
    selected: Boolean, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onClick: () -> Unit, onPositioned: (Float) -> Unit, content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    // Item 12: the selected bubble reads as visually "extended" via a
    // stronger fill + rim rather than an actual bottom-edge shape morph —
    // see this function's own doc comment on TitleDetailOverlay for why
    // that's a deliberate simplification of the fuller effect described in
    // spec.
    // (v3: as every tab is there, filled or black with an outline.)
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val bubbleTint = if (v3) tint.copy(alpha = if (selected) 1f else 0.3f) else if (selected) tint.copy(alpha = (tint.alpha + 0.25f).coerceAtMost(1f)) else tint
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    val outerModifier = Modifier
        .onGloballyPositioned { onPositioned(it.positionInRoot().x + it.size.width / 2f) }
        .then(if (selected && !v3) Modifier.border(1.5.dp, Color.White.copy(0.5f), shape) else Modifier)
        .clickable(onClick = { tap(); onClick() })
    @Composable
    fun Inner() {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
    // Item 9/11: every bubble on this page — including these tab
    // selectors — reads the same live [backdrop] the feed's post bubbles
    // do, instead of a flat static tint.
    if (liquidGlass) {
        LiquidGlassSurface(outerModifier, shape = shape, tint = bubbleTint, backdrop = backdrop) { Inner() }
    } else {
        Box(outerModifier.clip(shape).background(Color.White.copy(if (selected) 0.20f else 0.08f))) { Inner() }
    }
}

/** Item 12: a small downward notch drawn directly beneath the selected
 *  bubble, bridging the gap into the tab content panel below — the
 *  simplified stand-in for the described "outline opens up and wraps
 *  around" connector effect (see TitleDetailOverlay's own doc comment). */
@Composable
private fun TabConnectorNotch(centerX: Float?, tint: Color, liquidGlass: Boolean) {
    // v3: everything here is one solid color, so it's a neck the tab and the
    // panel flow into, not a tab of its own hanging in the gap.
    if (com.mediaviewer.util.UiToggles.v3Ui) {
        Canvas(Modifier.fillMaxWidth().height(4.dp)) {
            val x = centerX ?: return@Canvas
            val half = 8.dp.toPx()
            val flare = size.height
            val path = androidx.compose.ui.graphics.Path().apply {
                // (Half a pixel into both, so no seam shows.)
                moveTo(x - half - flare, -0.5f); lineTo(x + half + flare, -0.5f)
                quadraticTo(x + half, 0f, x + half, size.height / 2)
                quadraticTo(x + half, size.height, x + half + flare, size.height + 0.5f)
                lineTo(x - half - flare, size.height + 0.5f)
                quadraticTo(x - half, size.height, x - half, size.height / 2)
                quadraticTo(x - half, 0f, x - half - flare, -0.5f)
                close()
            }
            drawPath(path, v3Fill(tint))
        }
        return
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.fillMaxWidth().height(8.dp)) {
        if (centerX != null && liquidGlass) {
            val notchWidth = 20.dp
            val xDp = with(density) { centerX.toDp() } - notchWidth / 2
            Box(
                Modifier
                    .offset(x = xDp)
                    .width(notchWidth).height(8.dp)
                    .background(wash(tint, 0.35f), RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp))
            )
        }
    }
}

/** Item 12's Summary tab — the same Wikipedia-sourced synopsis this page
 *  always showed, now living inside the tab strip's first bubble instead of
 *  a standalone always-visible section. Includes the required CC BY-SA
 *  attribution row (item 2) whenever [title.overview] actually came from a
 *  real Wikipedia article (i.e. [title.wikipediaArticleUrl] is set) — see
 *  WikipediaRepository's class doc comment for why that attribution is a
 *  real license requirement here, not optional flavor text. */
@Composable
private fun SummaryPanel(title: TitleSearchResult, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onOpenLink: (String) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    @Composable
    fun Content() {
        val wikiUrl = title.wikipediaArticleUrl
        Column(Modifier.padding(14.dp)) {
            Text(
                title.overview ?: "No description found for this title yet.",
                color = Color.White.copy(if (title.overview != null) 0.92f else 0.55f),
                fontSize = 14.sp, lineHeight = 21.sp,
                // Item 7: tapping the synopsis itself also opens the full
                // Wikipedia article, same destination as the attribution
                // row's own "Wikipedia" link below.
                modifier = if (title.overview != null && wikiUrl != null) Modifier.clickable { tap(); onOpenLink(wikiUrl) } else Modifier
            )
            if (title.overview != null && wikiUrl != null) {
                // Item 7: tight divider spacing (was 12dp/12dp) and the
                // whole attribution block folded into one compact line
                // instead of a standalone label plus two stacked
                // sentences — "Attribution" is now just the line's own
                // leading word. ClickableText (rather than two separate
                // Text composables) is what lets "Wikipedia" and
                // "CC BY-SA 4.0" stay independently tappable while still
                // living in a single line of text.
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Color.White.copy(0.12f))
                val ccUrl = "https://creativecommons.org/licenses/by-sa/4.0/"
                val annotated = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White.copy(0.5f), fontWeight = FontWeight.SemiBold)) { append("Attribution: ") }
                    append("Synopsis from ")
                    pushStringAnnotation("url", wikiUrl)
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)) { append("Wikipedia") }
                    pop()
                    append(", available under ")
                    pushStringAnnotation("url", ccUrl)
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)) { append("CC BY-SA 4.0") }
                    pop()
                }
                ClickableText(
                    text = annotated,
                    style = androidx.compose.ui.text.TextStyle(color = Color.White.copy(0.65f), fontSize = 11.sp, fontFamily = if (com.mediaviewer.util.UiToggles.v3Ui) androidx.compose.material3.LocalTextStyle.current.fontFamily else null),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    onClick = { offset ->
                        annotated.getStringAnnotations("url", offset, offset).firstOrNull()?.let { onOpenLink(it.item) }
                    }
                )
            }
        }
    }
    if (liquidGlass) {
        LiquidGlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = shape, tint = tint, backdrop = backdrop) { Content() }
    } else {
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(shape).background(Color.White.copy(0.06f))) { Content() }
    }
}

internal enum class CoverSource { POPFEED, WIKIPEDIA, NONE }

/** A short edge-to-edge bubble under the Summary saying where the title's
 *  cover art comes from. */
@Composable
private fun CoverSourceBubble(
    source: CoverSource, articleUrl: String?, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onOpenLink: (String) -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    val tap = rememberHapticTap()
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = Color.White.copy(0.5f), fontWeight = FontWeight.SemiBold)) { append("Cover: ") }
        when (source) {
            CoverSource.POPFEED -> append("from this title's Popfeed entry")
            CoverSource.WIKIPEDIA -> {
                append("via ")
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)) { append("Wikipedia") }
                append(", shown for identification")
            }
            CoverSource.NONE -> append("none available for this title")
        }
    }
    val link = articleUrl?.takeIf { source == CoverSource.WIKIPEDIA }
    @Composable
    fun Content() {
        Text(
            text, color = Color.White.copy(0.7f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
                .then(if (link != null) Modifier.clickable { tap(); onOpenLink(link) } else Modifier)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
    if (liquidGlass) {
        LiquidGlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = shape, tint = tint, backdrop = backdrop) { Content() }
    } else {
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(shape).background(Color.White.copy(0.06f))) { Content() }
    }
}

/** Item 12's Review tab content — the revised layout ("Actually, we're
 *  going to lay out the reviews a little differently"): icon + display name
 *  top-left, rating top-right, the review text, then a bottom row with
 *  total likes (heart + counter) on the left and the posted date on the
 *  right, then that review's own comments underneath. */
@Composable
private fun ReviewPanel(fr: FriendPopfeedReview, social: MainViewModel.ReviewSocialState?, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?) {
    val shape = RoundedCornerShape(16.dp)
    @Composable
    fun Content() {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // (Their picture and name open their profile.)
                val tapWho = rememberHapticTap()
                Box(Modifier.weight(1f)) {
                    Row(
                        Modifier.clickable(interactionSource = null, indication = null) { tapWho(); LocalOverlays.openProfile?.invoke(fr.author) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconPicture(fr.author.did, fr.author.avatarUrl, Modifier.size(34.dp).clip(iconShape(fr.author.did)).background(Color.White.copy(0.15f)))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            fr.author.displayName.ifBlank { fr.author.handle }, color = Color.White, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                StarRatingPill(rating = fr.review.ratingOutOf5, liquidGlass = liquidGlass, tint = tint, backdrop = backdrop, compact = true, starSize = 14.dp)
            }
            if (fr.review.reviewText.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(fr.review.reviewText, color = Color.White.copy(0.9f), fontSize = 14.sp, lineHeight = 21.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val liked = social?.likedByMe == true
                Icon(
                    if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = null, tint = if (liked) Color(0xFFFF4D6D) else Color.White.copy(0.6f),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("${social?.likeCount ?: 0}", color = Color.White.copy(0.7f), fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(formatCreatedAt(fr.review.createdAt), color = Color.White.copy(0.5f), fontSize = 11.sp)
            }
            val comments = social?.comments.orEmpty()
            if (comments.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Color.White.copy(0.12f))
                comments.forEach { comment ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                        IconPicture(comment.author.did, comment.author.avatarUrl, Modifier.size(22.dp).clip(iconShape(comment.author.did)).background(Color.White.copy(0.15f)))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                comment.author.displayName.ifBlank { comment.author.handle },
                                color = Color.White.copy(0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                            )
                            Text(comment.text, color = Color.White.copy(0.8f), fontSize = 13.sp, lineHeight = 18.sp)
                        }
                    }
                }
            }
        }
    }
    if (liquidGlass) {
        LiquidGlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = shape, tint = tint, backdrop = backdrop) { Content() }
    } else {
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(shape).background(Color.White.copy(0.06f))) { Content() }
    }
}

/** Item 3/10: the "Review" bottom bar — now built with the exact same
 *  modifier/shape/height/padding as the feed's own [ActionRow] bar (see
 *  MainFeedScreen.ActionRow's single-button "Unblock" state, which this
 *  mirrors) instead of its own bespoke 46dp/20dp-radius version, so the two
 *  actually match. */
@Composable
private fun TitleReviewBar(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onClick: () -> Unit,
    /** "Backlog"/"Remove"/"…" for the pill on the right of Review (an even
     *  half each); null hides it, and Review takes the whole row. */
    backlogLabel: String? = null,
    onBacklog: () -> Unit = {}
) {
    val shape = RoundedCornerShape(26.dp)
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    @Composable
    fun RowScope.Pill(label: String, weight: Float, textColor: Color, onPillClick: () -> Unit) {
        val m = Modifier.weight(weight).fillMaxHeight().clickable(onClick = { tap(); onPillClick() })
        if (liquidGlass) {
            LiquidGlassSurface(m, shape = shape, tint = tint, backdrop = backdrop) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(label, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Box(m.clip(shape).background(Color.White.copy(0.10f)), contentAlignment = Alignment.Center) {
                Text(label, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navBarSpace).height(60.dp).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxSize().tipAnchor("title.bar"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Review", 1f, Color.White, onClick)
            if (backlogLabel != null) {
                Pill(backlogLabel, 1f, if (backlogLabel == "Remove" && !com.mediaviewer.util.UiToggles.v3Ui) Color(0xFFFF6B6B) else Color.White, onBacklog)
            }
        }
    }
}

/** Item 12's second half, reworked for item 10: over an opened review, the
 *  bottom bar shows Like/Review/Comment as their own individual pill
 *  bubbles spread evenly across the row — same height and corner
 *  roundness as one another (and as [TitleReviewBar]'s single "Review"
 *  pill) — instead of one wide bar with three text labels crammed inside
 *  it. Item 9 adds a fourth "Delete" bubble, shown only when [isOwnReview]
 *  is true (the signed-in account's own review). */
@Composable
private fun LikeReviewCommentBar(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, likedByMe: Boolean, isOwnReview: Boolean,
    onLike: () -> Unit, onReview: () -> Unit, onComment: () -> Unit, onDelete: () -> Unit,
    /** "Backlog"/"Remove"/"…" — the segment after Comment; null hides it. */
    backlogLabel: String? = null,
    onBacklog: () -> Unit = {}
) {
    val shape = RoundedCornerShape(26.dp)
    // Fix 9: the shared light tap, via the shared helper.
    val tap = rememberHapticTap()
    @Composable
    fun RowScope.Segment(label: String, textColor: Color, onClick: () -> Unit) {
        val modifier = Modifier.weight(1f).fillMaxHeight().clickable(onClick = { tap(); onClick() })
        @Composable
        fun Label() { Text(label, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        if (liquidGlass) {
            LiquidGlassSurface(modifier, shape = shape, tint = tint, backdrop = backdrop) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Label() }
            }
        } else {
            Box(modifier.clip(shape).background(Color.White.copy(0.10f)), contentAlignment = Alignment.Center) { Label() }
        }
    }
    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navBarSpace).height(60.dp).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxSize().tipAnchor("title.bar"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Segment("Like", if (likedByMe) Color(0xFFFF4D6D) else Color.White, onLike)
            Segment("Review", Color.White, onReview)
            Segment("Comment", Color.White, onComment)
            if (backlogLabel != null) Segment(backlogLabel, if (backlogLabel == "Remove" && !com.mediaviewer.util.UiToggles.v3Ui) Color(0xFFFF6B6B) else Color.White, onBacklog)
            if (isOwnReview) Segment("Delete", if (com.mediaviewer.util.UiToggles.v3Ui) Color.White else Color(0xFFFF6B6B), onDelete)
        }
    }
}

/** Item 12: the inline "box to comment" — appears above [LikeReviewCommentBar]
 *  when "Comment" is tapped. */
@Composable
private fun CommentComposerRow(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    // The shared message box (DMs', Communities' and comments'), with just Send.
    MessageInputBox(
        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
        canSend = text.isNotBlank(), sending = false, onSend = { onSubmit(text); text = "" },
        modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp)
    ) {
        val themeFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily
        val fieldStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp, lineHeight = 20.sp).let { if (it.fontFamily == null) it.copy(fontFamily = themeFamily) else it }
        BasicTextField(
            value = text, onValueChange = { text = it },
            textStyle = fieldStyle,
            cursorBrush = SolidColor(Color.White),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            decorationBox = { inner ->
                if (text.isEmpty()) Text("Add a comment…", color = Color.White.copy(0.4f), fontSize = 14.sp)
                inner()
            }
        )
    }
}

/** A pill-wrapped [ShrinkToFitText] — the title bubble on [TitleDetailOverlay],
 *  which per spec needs to both (a) look like the page's other bubbles and
 *  (b) always keep the full title on one row by shrinking its font rather
 *  than truncating, the way [TitlePosterCard]'s footer already does. */
@Composable
private fun ShrinkToFitTitleBubble(text: String, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop? = null, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    @Composable
    fun Inner() { ShrinkToFitText(text, baseFontSize = 20.sp, minFontSize = 13.sp) }
    if (liquidGlass && com.mediaviewer.util.UiToggles.v3Ui) {
        // (A long name goes on in another line instead of off the edge.)
        LiquidGlassSurface(modifier = modifier.fillMaxWidth(), shape = shape, tint = tint, backdrop = backdrop) {
            Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    text, color = Color.White, fontWeight = FontWeight.Bold,
                    fontSize = if (text.length > 22) 13.sp else 18.sp, lineHeight = if (text.length > 22) 16.sp else 22.sp,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
    } else if (liquidGlass) {
        LiquidGlassSurface(modifier = modifier.fillMaxWidth(), shape = shape, tint = tint, backdrop = backdrop) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { Inner() }
        }
    } else {
        Box(
            modifier.fillMaxWidth().clip(shape).background(Color.Black.copy(0.55f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) { Inner() }
    }
}

// ─── Shared with Search (Posts/Tagged) and the feed Grid ────────────────────
// The same main-tab pills, content-type sub-tabs, per-sub-tab layouts and
// Refresh/Grid interaction bar profile pages use, exposed for the two other
// places that show lists of posts, so all three look and behave alike.

/** The grid-layout choice here: the same one profiles use (see
 *  [sharedGridModes]) — one for the whole app, whatever the page. */
fun resultsGridMode(@Suppress("UNUSED_PARAMETER") screen: String, filter: PostKindFilter): Int = sharedGridModes[gridModeKey(filter)] ?: 0
fun cycleResultsGridMode(screen: String, filter: PostKindFilter, landscape: Boolean = false) {
    sharedGridModes[gridModeKey(filter)] = nextGridMode(filter, resultsGridMode(screen, filter), landscape)
}

/**
 * Landscape has two layouts a sub-tab, not three (the column count is the
 * slider's instead): pictures are the Pinterest-style masonry (0) or the
 * square grid (2); text posts are bubbles side by side (0) or the masonry
 * (1). The mode a stored choice stands for there; portrait: as stored.
 */
fun effectiveGridMode(filter: PostKindFilter, mode: Int, landscape: Boolean): Int = when {
    !landscape -> mode
    filter.isListKind() -> if (mode == 0) 0 else 1
    else -> if (mode == 2) 2 else 0
}

/** What the Grid button switches to from [mode]. */
fun nextGridMode(filter: PostKindFilter, mode: Int, landscape: Boolean): Int = when {
    !landscape -> (mode + 1) % 3
    filter.isListKind() -> if (effectiveGridMode(filter, mode, true) == 0) 1 else 0
    else -> if (effectiveGridMode(filter, mode, true) == 2) 0 else 2
}
/** Whether the Grid button does anything for this sub-tab. */
fun PostKindFilter.hasGridLayouts(): Boolean = isMasonryKind() || isListKind()

/** Profile-style main tab row (the big pills), for arbitrary labels. */
@Composable
fun ProfileStyleTabRow(
    labels: List<String>, selectedIndex: Int, liquidGlass: Boolean, tint: Color,
    /** Popups: each tab bubble gets the same dim backing as the popup's other bubbles. */
    shadowed: Boolean = false,
    /** A supporter-only tab shown to a non-supporter: shimmering pink. */
    lockedIndex: Int = -1,
    /** A small round picture before each label (a feed's icon), or null. */
    icons: List<String?>? = null,
    /** A tab this platform can't use: grayed out, ignores taps. */
    disabledIndex: Int = -1,
    /** A small icon at a tab's right end (a folder's lock or world), and
     *  what it does: tapped in landscape's side list, the tab pressed and
     *  held in portrait. */
    trailingIcons: List<androidx.compose.ui.graphics.vector.ImageVector?>? = null,
    onTrailing: ((Int) -> Unit)? = null,
    /** A tab pressed and held (Saved Posts: rename that folder). */
    onLongPress: ((Int) -> Unit)? = null,
    /** Where the first tab starts: the page's own edge. */
    edge: Dp = PROFILE_EDGE,
    onSelect: (Int) -> Unit
) {
    // Landscape's side list: an even list of buttons.
    if (LocalSideList.current) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sideListGap())) {
            labels.forEachIndexed { index, label ->
                Box(if (index == disabledIndex) Modifier.grayedOut() else Modifier) {
                    val end = trailingIcons?.getOrNull(index)
                    SideListButton(
                        label, index == selectedIndex, liquidGlass, tint, iconUrl = icons?.getOrNull(index), locked = index == lockedIndex,
                        trailing = if (end == null || onTrailing == null) null else ({
                            val endTap = rememberHapticTap()
                            Box(
                                Modifier.fillMaxHeight().width(44.dp).clickable { endTap(); onTrailing(index) },
                                contentAlignment = Alignment.Center
                            ) { Icon(end, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp)) }
                        })
                    ) { if (index != disabledIndex) onSelect(index) }
                }
            }
        }
        return
    }
    if (com.mediaviewer.util.UiToggles.v3Ui && !shadowed) {
        EdgeCells(
            labels, selectedIndex, tint, height = 42.dp, icons = icons, trailing = trailingIcons, locked = lockedIndex, disabled = disabledIndex,
            onHold = onLongPress ?: onTrailing, onSelect = onSelect
        )
        return
    }
    val tap = rememberHapticTap()
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            // (Edged like the filters and posts under it.)
            .padding(horizontal = edge, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val isSelected = index == selectedIndex
            val shape = RoundedCornerShape(20.dp)
            Box(
                Modifier
                    .then(if (shadowed) Modifier.popupTextShadow(shape, tint) else Modifier)
                    .then(
                        if (liquidGlass) Modifier.glassPanel(true, tint = if (isSelected) tint else tint.copy(alpha = 0.4f), shape = shape)
                        else Modifier.clip(shape).background(if (isSelected) Color.White.copy(0.15f) else Color.White.copy(0.06f))
                    )
                    .then(
                        if (index == disabledIndex) Modifier.grayedOut()
                        else if (onLongPress != null) Modifier.combinedClickable(
                            onClick = { tap(); onSelect(index) }, onLongClick = { tap(); onLongPress(index) }
                        )
                        else if (onTrailing != null && trailingIcons?.getOrNull(index) != null) Modifier.combinedClickable(
                            onClick = { tap(); onSelect(index) }, onLongClick = { tap(); onTrailing(index) }
                        )
                        else Modifier.clickable { tap(); onSelect(index) }
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // A feed's own icon before its name (like the Hub's feeds).
                    val iconUrl = icons?.getOrNull(index)
                    if (iconUrl != null) {
                        AsyncImage(model = iconUrl, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(16.dp).clip(CircleShape))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(label, color = if (isSelected || index == lockedIndex) Color.White else DimGray, fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                        modifier = Modifier.supporterShine(index == lockedIndex))
                    trailingIcons?.getOrNull(index)?.let { end ->
                        Spacer(Modifier.width(6.dp))
                        Icon(end, contentDescription = null, tint = Color.White.copy(alpha = if (isSelected) 0.9f else 0.55f), modifier = Modifier.size(13.dp))
                    }
                }
            }
        }
    }
}

/** Profile-style content-type sub-tabs (All / Images / Text Posts /
 *  Horizontal Videos / Vertical Videos). A pill only appears once at least
 *  one loaded post matches it (the selected one always stays). */
@Composable
fun PostKindSubTabRow(
    items: List<MediaItem>, selected: PostKindFilter, liquidGlass: Boolean, tint: Color,
    /** Offer every post type even when none are loaded yet (like a
     *  profile): an empty one keeps loading further results to fill it. */
    showAll: Boolean = false,
    sort: SortChoices? = null,
    /** False: no Timeline and Media (a feed's own button swaps them), only Sort. */
    kinds: Boolean = true,
    onSelect: (PostKindFilter) -> Unit
) {
    // The same row profiles have: All, Media, Text Posts, with the round
    // pill (Both / Images / Videos, Both / Posts / Polls) — every explore
    // page alike. (An old horizontal/vertical video choice reads as Videos.)
    val shown = when (selected) {
        PostKindFilter.HORIZONTAL_VIDEOS, PostKindFilter.VERTICAL_VIDEOS -> PostKindFilter.VIDEOS
        else -> selected
    }
    if (!kinds && com.mediaviewer.util.UiToggles.v4Ui) {
        if (sort != null) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).padding(end = PROFILE_EDGE), horizontalArrangement = Arrangement.End) { SortCell(sort, tint, chip = true) }
        return
    }
    PostKindRowWithFacets(shown, liquidGlass, tint, onSelect, sort = sort)
}

/** One of your past statuses (the status box's history): its words and
 *  when it was posted. Tap to use it again; press and hold to delete it
 *  from the history. */
@Composable
fun StatusHistoryTile(
    entry: com.mediaviewer.util.StatusHistory.Entry, tint: Color, liquidGlass: Boolean,
    onClick: () -> Unit = {}, onLongPress: () -> Unit
) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    val longTap = rememberHapticTap()
    val posted = remember(entry.createdAt) {
        runCatching {
            com.mediaviewer.util.DateText.format(com.mediaviewer.platform.parseIsoInstantMillis(entry.createdAt), "MMM d, yyyy · h:mm a")
        }.getOrNull()
    }
    Column(
        Modifier.fillMaxWidth()
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                else Modifier.clip(shape).background(Color.White.copy(0.06f))
            )
            .clip(shape)
            .pointerInput(entry) { detectTapGestures(onTap = { tap(); onClick() }, onLongPress = { longTap(); onLongPress() }) }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        StatusRichText(entry.text, entry.emoji, Color.White.copy(0.92f), 13.sp, 17.sp)
        if (posted != null) {
            Spacer(Modifier.height(6.dp))
            Text(posted, color = DimGray, fontSize = 11.sp)
        }
    }
}

/** Posts rendered with the profile's per-sub-tab layouts (masonry, square
 *  grid, text list, YouTube-style list, 9:16 grid). [onTapItem] gets the
 *  tapped post itself. */
fun LazyListScope.sharedPostResults(
    items: List<MediaItem>,
    loading: Boolean,
    filter: PostKindFilter,
    gridMode: Int,
    tint: Color,
    liquidGlass: Boolean,
    roundedGridTiles: Boolean = false,
    onTapItem: (MediaItem) -> Unit,
    onSeedSubImageIndex: (String, Int) -> Unit = { _, _ -> },
    onLoadMore: () -> Unit = {},
    /** Nothing further to load (non-null = this caller knows; see
     *  emptyAfterFilterLoadMore's "No posts of this type"). */
    exhausted: Boolean? = null,
    /** Landscape: the window's width (more columns); 0 in portrait. */
    wideDp: Int = 0
) {
    if (exhausted != null) filterRowsExhausted = exhausted
    val tap: (List<MediaItem>, Int) -> Unit = { list, i -> list.getOrNull(i)?.let(onTapItem) }
    sharedPostResults(items, loading, filter, gridMode, tint, liquidGlass, roundedGridTiles, tap, onSeedSubImageIndex, onLoadMore, wideDp)
}

/** Same as the one above, with [onTapItemAt] getting the list the tapped
 *  post is in (only the posts this sub-tab shows) and its index there. */
fun LazyListScope.sharedPostResults(
    items: List<MediaItem>,
    loading: Boolean,
    filter: PostKindFilter,
    gridMode: Int,
    tint: Color,
    liquidGlass: Boolean,
    roundedGridTiles: Boolean,
    onTapItemAt: (List<MediaItem>, Int) -> Unit,
    onSeedSubImageIndex: (String, Int) -> Unit,
    onLoadMore: () -> Unit,
    wideDp: Int
) {
    @Suppress("NAME_SHADOWING") val gridMode = effectiveGridMode(filter, gridMode, wideDp > 0)
    val tap = onTapItemAt
    val match: (MediaItem) -> Boolean = { filter.matches(it) }
    // Portrait column counts; landscape adds columns as the window widens.
    fun lanes(portrait: Int) = if (wideDp > 0) Landscape.postLanes(portrait, wideDp) else portrait
    when (filter) {
        PostKindFilter.ALL, PostKindFilter.IMAGES, PostKindFilter.MEDIA, PostKindFilter.VIDEOS -> when (gridMode) {
            2 -> profileMediaGridRows(items, loading, tint, liquidGlass, tap, onLoadMore, match, roundedGridTiles, onSeedSubImageIndex, columns = lanes(3))
            1 -> postsPinterestGridRows(items, loading, tint, liquidGlass, tap, onSeedSubImageIndex, onLoadMore, match, columns = lanes(3))
            else -> postsPinterestGridRows(items, loading, tint, liquidGlass, tap, onSeedSubImageIndex, onLoadMore, match, columns = lanes(2))
        }
        PostKindFilter.TEXT_POSTS, PostKindFilter.TEXT_ONLY, PostKindFilter.POLLS -> when (gridMode) {
            2 -> postsPinterestGridRows(items, loading, tint, liquidGlass, tap, onSeedSubImageIndex, onLoadMore, match, columns = lanes(3))
            1 -> postsPinterestGridRows(items, loading, tint, liquidGlass, tap, onSeedSubImageIndex, onLoadMore, match, columns = lanes(2))
            else -> postsTextRows(items, loading, liquidGlass, tint, tap, onLoadMore, match, columns = lanes(1))
        }
        // Fix (per feedback): Horizontal Videos is always the YouTube-style
        // list — no grid options, so gridMode is ignored here. (Landscape:
        // a grid of video cards.)
        PostKindFilter.HORIZONTAL_VIDEOS -> postsHorizontalVideoRows(items, loading, tint, liquidGlass, tap, onLoadMore, match,
            columns = if (wideDp > 0) Landscape.videoCardLanes(wideDp) else 1)
        PostKindFilter.VERTICAL_VIDEOS -> postsVerticalVideoGridRows(items, loading, tint, liquidGlass, tap, onLoadMore, match, columns = lanes(3))
    }
}

/** The profile page's bottom interaction bar, trimmed to Refresh + Grid. */
@Composable
fun ResultsInteractionBar(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    refreshing: Boolean, animateRefresh: Boolean, onRefresh: () -> Unit,
    filter: PostKindFilter?, gridMode: Int, onGrid: () -> Unit,
    modifier: Modifier = Modifier,
    /** Tips: names for the Refresh and layout buttons (see Tips.kt). */
    refreshAnchor: String? = null,
    gridAnchor: String? = null,
    /** An extra button at the right end (Search › Tagged's Sort). */
    trailing: (@Composable () -> Unit)? = null
) {
    // (v3 has no second bar above the dock. While posts are being picked,
    // what to do with them is in the dock itself, see SelectionDock.)
    if (com.mediaviewer.util.UiToggles.v3Ui) return
    // v3: the bar fills the width and stands on the dock.
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val shape = if (v3) RectangleShape else RoundedCornerShape(26.dp)
    val iconSize = 20.dp
    val pillHeight = if (liquidGlass) 44.dp else 36.dp
    val tap = rememberHapticTap()
    val showGrid = filter != null && filter.hasGridLayouts()
    @Composable
    fun BarContent() {
        Row(
            Modifier.height(pillHeight).then(if (v3) Modifier.fillMaxWidth() else Modifier.wrapContentWidth()).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (v3) Arrangement.SpaceEvenly else Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)
        ) {
            // Picking posts: the same bar, with selection's buttons instead.
            if (PostSelection.active) { SelectionBarButtons(iconSize); return@Row }
            Box(
                Modifier.size(44.dp).tipAnchor(refreshAnchor).clip(CircleShape).clickable { if (!refreshing) { tap(); onRefresh() } },
                contentAlignment = Alignment.Center
            ) {
                val angleState: androidx.compose.runtime.State<Float>? = if (refreshing && animateRefresh) {
                    androidx.compose.animation.core.rememberInfiniteTransition(label = "resultsRefresh").animateFloat(
                        initialValue = 0f, targetValue = 360f,
                        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                            com.mediaviewer.ui.theme.tween(900, easing = androidx.compose.animation.core.LinearEasing)
                        ),
                        label = "resultsRefreshSpin"
                    )
                } else null
                Icon(
                    Icons.Filled.Refresh, contentDescription = "Refresh",
                    tint = Color.White.copy(alpha = if (refreshing && !animateRefresh) 0.5f else 1f),
                    modifier = Modifier.size(iconSize).graphicsLayer { rotationZ = angleState?.value ?: 0f }
                )
            }
            if (showGrid) {
                val listKind = filter!!.isListKind()
                Box(
                    Modifier.size(44.dp).tipAnchor(gridAnchor).clip(CircleShape).clickable { tap(); onGrid() },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        listKind && gridMode == 0 -> ListModeIcon(Modifier.size(iconSize))
                        listKind && gridMode == 1 -> UnevenColumnsIcon(2, Modifier.size(iconSize))
                        listKind -> UnevenColumnsIcon(3, Modifier.size(iconSize))
                        gridMode == 0 -> UnevenColumnsIcon(2, Modifier.size(iconSize))
                        gridMode == 1 -> UnevenColumnsIcon(3, Modifier.size(iconSize))
                        else -> Icon(Icons.Filled.GridOn, contentDescription = "Grid layout", tint = Color.White, modifier = Modifier.size(iconSize))
                    }
                }
            }
            trailing?.invoke()
        }
    }
    Box(modifier.windowInsetsPadding(WindowInsets.navBarSpace).height(if (v3) pillHeight else if (liquidGlass) 60.dp else 52.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (liquidGlass) {
            LiquidGlassSurface(modifier = Modifier.height(pillHeight).then(if (v3) Modifier.fillMaxWidth() else Modifier), shape = shape, tint = tint, backdrop = backdrop) { BarContent() }
        } else {
            Box(Modifier.height(pillHeight).clip(shape).background(Color.Black.copy(alpha = 0.7f))) { BarContent() }
        }
    }
}

// ─── Virtualized results (feed Grid) ────────────────────────────────────────
// The LazyColumn helpers above render a masonry as ONE lazy item holding
// every tile, which is fine for a profile's first pages but crawls on a feed
// with hundreds of posts (every tile — each with its own image request and,
// for multi-image posts, its own pager — stays composed at once). These two
// pieces let a LazyVerticalStaggeredGrid do the same layouts with only the
// on-screen tiles composed: [resultsLayoutSpec] says how many lanes and what
// spacing a (sub-tab, grid mode) uses, [PostResultTile] draws one post in
// that layout, reusing the profile's own tiles so everything looks the same.

/** Lanes/spacing of one results layout (see [sharedPostResults] for what
 *  each (filter, gridMode) pair means). */
data class ResultsLayoutSpec(val lanes: Int, val spacing: Dp, val horizontalPadding: Dp)

/** [wideDp]: landscape's window width (0 in portrait) — the same layouts
 *  with more columns as the window widens (see [Landscape]). */
fun resultsLayoutSpec(filter: PostKindFilter, storedGridMode: Int, roundedGridTiles: Boolean, wideDp: Int = 0): ResultsLayoutSpec {
    val gridMode = effectiveGridMode(filter, storedGridMode, wideDp > 0)
    val spec = portraitResultsLayoutSpec(filter, gridMode, roundedGridTiles).let {
        // (v3: posts touch each other and the edges.)
        it.copy(spacing = postGap(it.spacing), horizontalPadding = postGap(it.horizontalPadding))
    }
    if (wideDp <= 0) return spec
    val lanes = if (filter == PostKindFilter.HORIZONTAL_VIDEOS) Landscape.videoCardLanes(wideDp) else Landscape.postLanes(spec.lanes, wideDp)
    return if (filter == PostKindFilter.HORIZONTAL_VIDEOS) ResultsLayoutSpec(lanes, postGap(12.dp), postGap(10.dp))
        else if (filter == PostKindFilter.TEXT_POSTS && gridMode == 0) ResultsLayoutSpec(lanes, postGap(10.dp), postGap(10.dp))
        else spec.copy(lanes = lanes)
}

private fun portraitResultsLayoutSpec(filter: PostKindFilter, gridMode: Int, roundedGridTiles: Boolean): ResultsLayoutSpec = when (filter) {
    PostKindFilter.ALL, PostKindFilter.IMAGES, PostKindFilter.MEDIA, PostKindFilter.VIDEOS -> when (gridMode) {
        2 -> if (roundedGridTiles) ResultsLayoutSpec(3, 4.dp, 4.dp) else ResultsLayoutSpec(3, 0.dp, 0.dp)
        1 -> ResultsLayoutSpec(3, 6.dp, 6.dp)
        else -> ResultsLayoutSpec(2, 6.dp, 6.dp)
    }
    PostKindFilter.TEXT_POSTS, PostKindFilter.TEXT_ONLY, PostKindFilter.POLLS -> when (gridMode) {
        2 -> ResultsLayoutSpec(3, 6.dp, 6.dp)
        1 -> ResultsLayoutSpec(2, 6.dp, 6.dp)
        else -> ResultsLayoutSpec(1, 10.dp, 12.dp)
    }
    PostKindFilter.HORIZONTAL_VIDEOS -> ResultsLayoutSpec(1, 0.dp, 0.dp)
    PostKindFilter.VERTICAL_VIDEOS -> ResultsLayoutSpec(3, 4.dp, 4.dp)
}

/** One post, drawn the way the profile draws it in this (filter, gridMode). */
@Composable
fun PostResultTile(
    item: MediaItem,
    filter: PostKindFilter,
    gridMode: Int,
    tint: Color,
    liquidGlass: Boolean,
    roundedGridTiles: Boolean,
    onSeedSubImageIndex: (String, Int) -> Unit,
    /** Landscape: horizontal videos as video cards (a grid of them). */
    videoCards: Boolean = false,
    onClick: () -> Unit
) {
    // While posts are being picked, a tile never opens its post — whatever
    // reaches it (a stray tap, a second finger, a fast double tap) is
    // dropped here. The picking itself is PostSelection's (see
    // postSelectable), which handles the tap before this.
    val openTile = onClick
    val onClick: () -> Unit = { if (!PostSelection.active) openTile() }
    val mediaShape = RoundedCornerShape(postGap(14.dp))
    val textShape = RoundedCornerShape(postGap(12.dp))
    if (videoCards && filter == PostKindFilter.HORIZONTAL_VIDEOS) {
        VideoCard(item, tint, liquidGlass, Modifier.fillMaxWidth(), onClick)
        return
    }
    when (filter) {
        PostKindFilter.ALL, PostKindFilter.IMAGES, PostKindFilter.MEDIA, PostKindFilter.VIDEOS -> if (gridMode == 2) {
            val shape = if (roundedGridTiles) RoundedCornerShape(10.dp) else RoundedCornerShape(0.dp)
            val cell = Modifier.fillMaxWidth().aspectRatio(1f)
            // (A stack's card isn't swiped through, and shouldn't fetch every
            // picture of the post: those were ahead of the other stacks'.)
            if (item.mediaGroup.size > 1 && LocalFlightTiles.current) {
                SwipeableThumbBox(item, tint, shape, cell, liquidGlass, onSeedSubImageIndex = onSeedSubImageIndex, onClick = onClick, rounded = roundedGridTiles)
            } else {
                ThumbBox(item, tint, shape, cell, liquidGlass, playIconSize = 16.dp, rounded = roundedGridTiles, onClick = onClick)
            }
        } else {
            PinterestEntryTile(item, tint, mediaShape, textShape, liquidGlass, onSeedSubImageIndex, onClick)
        }
        PostKindFilter.TEXT_POSTS, PostKindFilter.TEXT_ONLY, PostKindFilter.POLLS -> if (gridMode == 0) {
            TextPostBubble(item = item, liquidGlass = liquidGlass, tint = tint, onOpen = onClick)
        } else if (gridMode == 2) {
            // The square grid: a square bubble, its text centered and sized to fill it.
            val shape = if (roundedGridTiles) RoundedCornerShape(10.dp) else RoundedCornerShape(0.dp)
            ThumbBox(item, tint, shape, Modifier.fillMaxWidth().aspectRatio(1f), liquidGlass, playIconSize = 16.dp, rounded = roundedGridTiles, onClick = onClick)
        } else {
            PinterestEntryTile(item, tint, mediaShape, textShape, liquidGlass, onSeedSubImageIndex, onClick)
        }
        PostKindFilter.HORIZONTAL_VIDEOS -> {
            val tap = rememberHapticTap()
            Row(
                Modifier.fillMaxWidth().clickable { tap(); onClick() }.padding(start = postGap(10.dp), end = 10.dp, top = postGap(4.dp), bottom = postGap(4.dp)),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ThumbBox(item, tint, RoundedCornerShape(10.dp), Modifier.width(168.dp).aspectRatio(16f / 9f), liquidGlass,
                    playIconSize = 20.dp, onClick = onClick)
                Column(Modifier.weight(1f).padding(top = 2.dp)) {
                    Text(
                        item.text.ifBlank { "@${item.author.handle}" }, color = Color.White, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(item.author.displayName.ifBlank { item.author.handle }, color = DimGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text("${item.likeCount} likes · ${item.replyCount} replies", color = DimGray, fontSize = 11.sp)
                }
            }
        }
        PostKindFilter.VERTICAL_VIDEOS ->
            ThumbBox(item, tint, RoundedCornerShape(10.dp), Modifier.fillMaxWidth().aspectRatio(9f / 16f), liquidGlass, onClick = onClick)
    }
}
