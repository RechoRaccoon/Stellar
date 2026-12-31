package com.mediaviewer.ui

import com.mediaviewer.ui.compat.mousePager
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.compat.navBarSpace

import com.mediaviewer.ui.compat.coilContext

import coil3.request.crossfade

import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.ui.compat.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import com.mediaviewer.ui.theme.spring
import com.mediaviewer.ui.theme.tween
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import com.mediaviewer.ui.compat.horizontalScroll
import androidx.compose.foundation.horizontalScroll as foundationHorizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import com.mediaviewer.ui.compat.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.mediaviewer.model.*
import com.mediaviewer.ui.theme.*
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.*
import androidx.compose.foundation.combinedClickable

// From one post (or picture) to the next. Not one of v3's times: it stays as
// it has always been.
private val SWIPE_ANIM = Motion.asGiven<IntOffset>(200)
private val SWIPE_FADE = Motion.asGiven<Float>(150)
private val SWIPE_SLIDE = Motion.asGiven<Float>(200)

// Item 11 follow-up: threshold used to decide whether the video transport
// controls (bar + buttons) should be visible/interactive at all, and
// whether a tap on the video pauses/plays instead of toggling them. Kept
// just barely above `1f` rather than exactly `1f` purely to absorb
// floating-point noise in the pinch math — in practice this behaves as "any
// zoom at all" hides the UI, not a real deadzone the way the old 1.05f
// threshold was.
private const val VIDEO_UI_ZOOM_EPSILON = 1.001f
private val FADE_ANIM get() = tween<Float>(150)

/**
 * The fade of a swipe between posts (or pictures), drawn the cheap way.
 * AnimatedContent's own fadeIn/fadeOut drew each whole full-screen post into
 * an off-screen copy first, every frame, for both posts — the main cost of a
 * swipe. Here the same fade is applied to each thing as it's drawn
 * (ModulateAlpha), with no copies. Off ([enabled] false) when the swipe
 * itself doesn't animate.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun androidx.compose.animation.AnimatedVisibilityScope.swipeFade(enabled: Boolean): Modifier {
    if (!enabled) return Modifier
    val alpha by transition.animateFloat(transitionSpec = { SWIPE_FADE }, label = "swipeFade") {
        if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f
    }
    return Modifier.graphicsLayer {
        this.alpha = alpha
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
    }
}

private enum class QuickAction { TOP, TOP_RIGHT, RIGHT, BOTTOM_RIGHT, BOTTOM, BOTTOM_LEFT, LEFT, TOP_LEFT }

private fun getHoveredAction(pos: Offset, center: Offset): QuickAction? {
    val dx = pos.x - center.x; val dy = pos.y - center.y
    if (sqrt(dx * dx + dy * dy) < 40f) return null
    val angle = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / kotlin.math.PI) // -180..180, 0=right, 90=down
    return when {
        angle < -157.5 || angle >= 157.5 -> QuickAction.LEFT
        angle < -112.5                   -> QuickAction.TOP_LEFT
        angle < -67.5                    -> QuickAction.TOP
        angle < -22.5                    -> QuickAction.TOP_RIGHT
        angle < 22.5                     -> QuickAction.RIGHT
        angle < 67.5                     -> QuickAction.BOTTOM_RIGHT
        angle < 112.5                    -> QuickAction.BOTTOM
        else                              -> QuickAction.BOTTOM_LEFT
    }
}

// Phase 4 — on-device translation UI state for a single post. Hoisted at
// MainFeedScreen level (see translationStates there) rather than living inside
// PostContent, for the same reason subImageIndices is hoisted: PostContent is
// torn down and recreated every time AnimatedContent swaps to a different
// index, so any state that needs to survive navigating away and back has to
// live above it.
private enum class TranslationStatus { IDLE, TRANSLATING, DONE }
private data class TranslationState(
    val status: TranslationStatus = TranslationStatus.IDLE,
    val translatedText: String = "",
    val sourceLangLabel: String = "",
    val targetLangLabel: String = "",
    // Which target language this result is for — if the user changes their
    // preferred language in Settings, a cached DONE state for the old
    // language is stale and needs to be redone, not reused.
    val targetLangTag: String = "",
    val showingTranslated: Boolean = true
)

// ─── Root ─────────────────────────────────────────────────────────────────────

@Composable
fun MainFeedScreen(
    // Feature request #8: hoisted up to MainActivity so a tap from
    // ProfileOverlay's grid can pre-seed which sub-image a multi-image
    // post's pager should open on (see MainActivity's call site). Nullable
    // with an internal fallback so every other existing call site (previews,
    // tests, etc.) keeps working unchanged.
    subImageIndices: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Int>? = null,
    mediaItems: List<MediaItem>,
    currentIndex: Int,
    currentItem: MediaItem?,
    screenState: ScreenState,
    // Item 12: true for exactly the one SETTINGS -> FEED switch triggered by
    // picking a feed from the Feeds row (already covered by the pixel
    // curtain), false for every other transition including the explicit
    // "Return to Feed" button — which should keep its normal slide.
    skipFeedEntryAnim: Boolean = false,
    hasVisitedFeed: Boolean,
    appMode: AppMode,
    navDirection: Int,
    reducedAnimations: Boolean,
    classicProfileTabRow: Boolean = false,
    onToggleClassicProfileTabRow: (Boolean) -> Unit = {},
    squareGridRounded: Boolean = false,
    onToggleSquareGridRounded: (Boolean) -> Unit = {},
    // Feature: auto-subscribe — used by the Hub's Reviews/Blogs rows to
    // exclude the signed-in user's own reviews/blogs from that preview row
    // (their own account is auto-subscribed too, but only so their reviews
    // show up on the matching title's page alongside everyone else's, not
    // so they see their own name in their own "friends" row).
    selfDid: String = "",
    subscribedReviewDids: Set<String> = emptySet(),
    subscribedBlogDids: Set<String> = emptySet(),
    followerScanState: MainViewModel.FollowerScanState = MainViewModel.FollowerScanState.Idle,
    followerScanCompletedOnce: Boolean = false,
    onStartFollowerScan: () -> Unit = {},
    onRescanFollowersFromScratch: () -> Unit = {},
    onDismissFollowerScanResult: () -> Unit = {},
    liquidGlass: Boolean,
    onToggleLiquidGlass: (Boolean) -> Unit,
    liquidGlassIntensity: Float = 1f,
    onSetLiquidGlassIntensity: (Float) -> Unit = {},
    glassRimIntensity: Float = 1f,
    onSetGlassRimIntensity: (Float) -> Unit = {},
    glassRimVibrantSecondary: Boolean = true,
    onToggleGlassRimVibrantSecondary: (Boolean) -> Unit = {},
    // Item 8: Friends/Livestreams Hub sections.
    dmConversations: List<com.mediaviewer.model.DmConversation> = emptyList(),
    dmConversationsLoading: Boolean = false,
    friendsReviews: List<com.mediaviewer.model.FriendPopfeedReview> = emptyList(),
    friendsReviewsLoading: Boolean = false,
    onLoadFriendsReviews: () -> Unit = {},
    onOpenProfile: (com.mediaviewer.model.AuthorInfo) -> Unit = {},
    onOpenReview: (com.mediaviewer.model.FriendPopfeedReview) -> Unit = {},
    // Hub Blogs section (mirrors Reviews above).
    friendsBlogs: List<com.mediaviewer.model.FriendLeafletBlog> = emptyList(),
    onOpenBlog: (com.mediaviewer.model.FriendLeafletBlog) -> Unit = {},
    // Item (this session): Hub refresh bubble — re-checks Mutuals/Reviews/Blogs.
    onRefreshHub: () -> Unit = {},
    liveFriends: List<com.mediaviewer.model.StreamplaceLiveStream> = emptyList(),
    liveFriendsLoading: Boolean = false,
    onLoadLiveFriends: () -> Unit = {},
    blueskyLiveNow: List<com.mediaviewer.model.BlueskyLiveNowStream> = emptyList(),
    blueskyLiveNowLoading: Boolean = false,
    onLoadMoreLive: () -> Unit = {},
    onLoadBlueskyLiveNow: () -> Unit = {},
    // Item (this session): generic over both Live sources now — see
    // MainViewModel.PlayingLiveStream.
    onOpenLivePlayer: (String, String, String) -> Unit = { _, _, _ -> },
    onEnsureFriends: () -> Unit = {},
    selfAvatarUrl: String? = null,
    // Live Link widget feature
    liveLinkState: com.mediaviewer.model.LiveLinkState = com.mediaviewer.model.LiveLinkState(),
    onSaveLiveTwitchUrl: (String) -> Unit = {},
    onSaveLiveYoutubeUrl: (String) -> Unit = {},
    onCreateLiveLinkWidget: () -> Unit = {},
    onToggleLiveLink: (com.mediaviewer.model.LiveNowPlatform) -> Unit = {},
    onEndLiveLink: () -> Unit = {},
    onMoveFeed: (Int, Int) -> Unit = { _, _ -> },
    onRemoveFeed: (String) -> Unit = {},
    onTogglePinFeed: (String) -> Unit = {},
    /** Explore mode pinched in (back to the profile a feed was opened from). */
    onGridPinchIn: () -> Unit = {},
    exploreFeedStyle: String? = null,
    onClearExploreFeedStyle: () -> Unit = {},
    /** Nothing's open over the timeline / Explore, so the keyboard
     *  shortcuts are theirs (see the key handler below). */
    shortcutsEnabled: Boolean = true,
    availableFeeds: List<BskyFeedInfo>,
    selectedFeedUri: String?,
    authorFeedState: MainViewModel.AuthorFeedSavedState?,
    comments: List<CommentItem>,
    commentsLoading: Boolean,
    downloadOnLike: Boolean,
    downloadProgress: DownloadProgress?,
    e621SearchTags: String,
    isLoading: Boolean,
    bskyLoggedIn: Boolean,
    e621LoggedIn: Boolean,
    bskyHandle: String,
    e621Username: String,
    errorMessage: String?,
    onNavigateNext: () -> Unit,
    onNavigatePrev: () -> Unit,
    onNavigateTo: (Int) -> Unit,
    onSetScreen: (ScreenState) -> Unit,
    onToggleLike: () -> Unit,
    /** Double tap: likes (e621: favorites) only if it isn't already. Reads
     *  the post's current state itself — a lambda here can be held onto by
     *  the gesture handler, so it mustn't decide from a captured item. */
    onDoubleTapLike: () -> Unit = {},
    onToggleRepost: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleFollow: () -> Unit,
    onE621Vote: (Int) -> Unit,
    onPostComment: (String, CommentItem?, List<com.mediaviewer.platform.PlatformUri>, List<String>) -> Unit,
    /** The comment box's GIF picker (Colibri's); null hides GIFs. */
    commentGifs: com.mediaviewer.viewmodel.CommunitiesController? = MessageGifs.controller,
    onPostCommentGif: (String, com.mediaviewer.repository.ColibriGif, CommentItem?) -> Unit = MessageGifs.postComment,
    onGifSignIn: () -> Unit = MessageGifs.signIn,
    onLikeComment: (CommentItem) -> Unit,
    onVoteComment: (CommentItem, Int) -> Unit,
    onSelectFeed: (String?) -> Unit,
    /** Hub Timeline/Explore after picking a feed: open it in the timeline
     *  (explore = false) or Explore mode (true). */
    onOpenFeed: (uri: String?, explore: Boolean) -> Unit = { uri, _ -> onSelectFeed(uri) },
    onToggleDownloadOnLike: (Boolean) -> Unit,
    onDownloadAllLiked: () -> Unit,
    onCancelDownload: () -> Unit,
    // AI Tagging feature
    tagPostWhenLiked: Boolean = false,
    onToggleTagPostWhenLiked: (Boolean) -> Unit = {},
    taggingRunning: Boolean = false,
    taggingScanned: Int = 0,
    taggingTagged: Int = 0,
    ownDatasetCount: Int = 0,
    onLocallyTagAllLiked: () -> Unit = {},
    onDeleteTaggedDatabase: () -> Unit = {},
    settingsExtras: SettingsExtras = SettingsExtras(),
    importedDatasets: List<com.mediaviewer.tagging.TagDatasetInfo> = emptyList(),
    onExportDataset: (String?, String, com.mediaviewer.platform.PlatformUri) -> Unit = { _, _, _ -> },
    onDeleteImportedDataset: (String) -> Unit = {},
    onShowLikes: () -> Unit,
    onShowFriends: () -> Unit,
    onShowE621Following: () -> Unit,
    /** The Hub's Return to Feed — grid or timeline, whichever was last used. */
    onReturnToFeed: () -> Unit = { onSetScreen(ScreenState.FEED) },
    onToggleReducedAnimations: (Boolean) -> Unit,
    combineListsAndPacks: Boolean,
    onToggleCombineListsPacks: (Boolean) -> Unit,
    autoAddToOnFollow: Boolean,
    onToggleAutoAddToOnFollow: (Boolean) -> Unit,
    onLoginBluesky: (String, String) -> Unit,
    onLogoutBluesky: () -> Unit,
    onSaveE621Credentials: (String, String) -> Unit,
    onLogoutE621: () -> Unit,
    onSearchE621: (String) -> Unit,
    onShowE621Favorites: () -> Unit,
    onSwipeToMode: (AppMode) -> Unit,
    onLoadMore: () -> Unit,
    onDownloadCurrent: () -> Unit,
    onRefresh: () -> Unit,
    onTapAuthor: (MediaItem) -> Unit,
    // Pinch navigation: replaces the old unconditional "always jump to the
    // generic grid" behavior. The ViewModel decides whether a pinch-in
    // should instead resurrect a hidden profile (see pinchInFromPost()).
    onPinchIn: () -> Unit,
    // Item 1: pinching away to the grid or to a profile shouldn't leave a
    // video quietly playing behind it. Grid already handles this on its own
    // (AnimatedContent between screenState values tears the FEED branch's
    // VideoPlayer down entirely, releasing the ExoPlayer instance). A profile
    // is different — it's layered on top by MainActivity independently of
    // screenState (see ProfileOverlayState.hidden), so the pager underneath
    // stays fully composed and would otherwise keep playing right through it.
    externallyPaused: Boolean = false,
    onTagClick: (String) -> Unit,
    onTagAdd: (String) -> Unit,
    onTagExclude: (String) -> Unit,
    onSendPost: () -> Unit,
    onQuoteRepost: () -> Unit,
    onBlockAccount: () -> Unit,
    onDownloadGif: () -> Unit,
    // Item 4: "More" menu actions on the interaction bar.
    onReportPost: () -> Unit = {},
    onShowMoreLikeThis: () -> Unit = {},
    onShowLessLikeThis: () -> Unit = {},
    onAddAccountToList: () -> Unit = {},
    // Own posts only: "Delete" at the top of the More menu.
    onDeletePost: () -> Unit = {},
    // Item 9: only a real feed-generator-backed feed can act on the
    // "Show more/less like this" signal — gates whether those two menu
    // items appear at all.
    supportsFeedInteractions: Boolean = false,
    sentByExpanded: Boolean,
    onToggleSentByExpanded: () -> Unit,
    onOpenReplyToSender: () -> Unit,
    onTapSentByAuthor: (AuthorInfo) -> Unit = {},
    friendsFeedLoadingOverlay: Boolean,
    onCurrentBackdropChanged: (GlassBackdrop?, Color) -> Unit = { _, _ -> },
    // Settings Update
    selfProfile: ProfileData? = null,
    hideTextOnlyPosts: Boolean = false,
    onToggleHideTextOnlyPosts: (Boolean) -> Unit = {},
    onOpenOwnProfile: () -> Unit = {},
    onShowSaves: () -> Unit = {},
    onShowHistory: () -> Unit = {},
    onShowMyLikes: () -> Unit = {},
    onShowMyReposts: () -> Unit = {},
    onOpenDmInbox: () -> Unit = {},
    onOpenInbox: () -> Unit = {},
    inboxUnreadCount: Int = 0,
    dmUnreadCount: Int = 0,
    onOpenComposePost: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    // Phase 4 — on-device translation
    translationEnabled: Boolean = false,
    translationTargetLang: String = "en",
    onToggleTranslation: (Boolean) -> Unit = {},
    onSelectTranslationLanguage: (String) -> Unit = {},
    // Phase 4 — custom font pack
    customFontName: String? = null,
    onPickFontFile: (com.mediaviewer.platform.PlatformUri) -> Unit = {},
    onResetFont: () -> Unit = {},
    // Feature request #8: "I hate fun" — the boolean is used directly by
    // FeedView/PostContent below (the actual blur); onToggleHateFunBlurNsfw
    // is only needed to forward into this screen's own internal Settings
    // sheet (ScreenState.SETTINGS branch below), same as
    // onToggleClassicProfileTabRow already is.
    hateFunBlurNsfw: Boolean = false,
    onToggleHateFunBlurNsfw: (Boolean) -> Unit = {},
    // Feature request #7: only used by the Settings sheet below (the
    // Pinterest-grid column count is read directly by ProfileOverlay, which
    // MainActivity provides separately — this screen has no Pinterest grid
    // of its own to apply it to).
    pinterestThreeColumns: Boolean = false,
    onTogglePinterestThreeColumns: (Boolean) -> Unit = {},
    // Share To / Quote Repost / Add To are open over the post: the post's
    // own UI fades away while they're up (and back when they close).
    popupOpen: Boolean = false,
    // [popupOpen] without Add To (the volume buttons keep working over it).
    popupOpenBesidesAddTo: Boolean = false,
    // Tag Media When Liked's queue, shown as a status bubble under the
    // author row (Settings → Show Tagging Status).
    likeTagPhase: MainViewModel.LikeTagPhase = MainViewModel.LikeTagPhase.IDLE,
    likeTagPending: Int = 0,
    /** The More menu opened on a post: look up the author's list
     *  memberships early so Add To opens with its + / − ready. */
    onPrefetchListMemberships: (String) -> Unit = {},
    /** Hub → "Return to Profile" (the feed selector's picked profile). */
    onLeaveMenuPage: () -> Boolean = { false },
    onReturnToProfile: () -> Unit = {}
) {
    val context = LocalContext.current
    val configuration = com.mediaviewer.ui.compat.rememberScreenSizeDp()
    val taggingStatusLabel: String? = taggingStatusLabelFor(tagPostWhenLiked, likeTagPhase, likeTagPending)
    val isLandscape = configuration.width > configuration.height
    // Item 3: which sub-image each multi-image post was left on, keyed by post id.
    // Lives here (above the per-post AnimatedContent) so it survives navigating
    // away to another post and back — a plain remember(item.id) inside PostContent
    // was getting torn down and reset to 0 every time.
    //
    // Feature request #8: now optionally supplied by the caller (see the
    // `subImageIndices` parameter) so ProfileOverlay's Pinterest/All grid can
    // pre-seed a post's starting sub-image before handing off to this screen
    // to show it — falls back to an internally-owned map when no caller
    // needs to seed it, same as before.
    val subImageIndices = subImageIndices ?: remember { mutableStateMapOf<String, Int>() }
    // Whether the text bubble is showing full text (true, the default/natural
    // size) or collapsed to one ellipsized line (false). This is a single global
    // flag, not per-post: swiping the bubble up/down on any post collapses or
    // expands the bubble on every post, so the user can keep them all compressed
    // or all fully out at once, instead of having to redo it post by post.
    var textExpanded by remember { mutableStateOf(true) }
    // Phase 4 — "3-finger pinch out hides UI, reverse shows it again": a single
    // global flag (same reasoning as textExpanded above) rather than per-post,
    // so the chrome stays hidden/shown consistently as the user swipes between
    // posts instead of resetting on every navigation.
    var uiHidden by remember { mutableStateOf(false) }
    // Landscape only: the round fullscreen button's own "UI hidden" (it
    // never changes portrait). Landscape starts from portrait's uiHidden.
    var landscapeFullscreen by remember { mutableStateOf(false) }
    // Phase 4 — on-device translation: cached per post-id (not per-composition,
    // same reasoning as subImageIndices above) so re-visiting an already-
    // translated post doesn't re-run the translator, and so the "showing
    // translated vs. original" toggle survives navigating away and back.
    val translationStates = remember { mutableStateMapOf<String, TranslationState>() }
    // Item 1 fix: Comments/Settings are rendered at this (MainFeedScreen) level,
    // not inside PostContent where dominantColor/backdrop are actually computed,
    // so we mirror the latest reported values here via onBackdropChanged below.
    var lastDominantColor by remember { mutableStateOf(NeutralGlassTint) }
    var lastBackdrop by remember { mutableStateOf<GlassBackdrop?>(null) }
    // Comments slide up OVER the post (which stays put, blurred, its UI
    // faded) rather than replacing it. commentsOpenAnim drives the blur/fade;
    // the sheet's own drag-to-close eases it back off as it's pulled down.
    val commentsOpen = screenState == ScreenState.COMMENTS
    // (Opened from a Timeline list's Reply: its comments come up once it's
    // in place, with the box ready to type in.)
    val commentWanted = LocalOverlays.commentOnOpen
    LaunchedEffect(commentWanted, currentItem?.id, screenState) {
        if (commentWanted == null || screenState != ScreenState.FEED || currentItem?.id != commentWanted) return@LaunchedEffect
        kotlinx.coroutines.delay(Motion.FLIGHT.toLong() + 40)
        LocalOverlays.commentOnOpen = null
        LocalOverlays.typeComment = true
        onSetScreen(ScreenState.COMMENTS)
    }
    // (The comments keep their glass with Gradient Buttons on, so the post
    // under them keeps being recorded while they're open.)
    androidx.compose.runtime.SideEffect { GradientGlass.commentsShowing = commentsOpen }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { GradientGlass.commentsShowing = false } }
    // (Read by the post's long-lived swipe gesture, so it's always current.)
    val latestScreenState by rememberUpdatedState(screenState)
    val commentsOpenAnim by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (commentsOpen) 1f else 0f,
        animationSpec = if (reducedAnimations) androidx.compose.animation.core.snap() else tween(320, easing = FastOutSlowInEasing),
        label = "commentsOpen"
    )
    var commentsDragFraction by remember { mutableFloatStateOf(0f) }
    val commentsFraction = (commentsOpenAnim * (1f - commentsDragFraction)).coerceIn(0f, 1f)
    // Landscape: the comments are the side list on the left (the same
    // width, and drag handle, as every other page's), pushing the post over.
    val commentsSideWidth = rememberSideListWidth()
    // Landscape: a comment's media open over the whole screen (and the blur behind it).
    var commentViewer by remember { mutableStateOf<Pair<List<com.mediaviewer.model.CommentMedia>, Int>?>(null) }
    val commentViewerBlur = if (commentViewer != null) 26.dp else 0.dp

    // ── Keyboard shortcuts (every version, with a keyboard) ──
    // Timeline: L / Space like, R repost, Q quote repost, S share, C comments, B save (asks which
    // folder(s), as saving a post does), F follow / unfollow, ← → (or A / D) the previous / next
    // post, ↑ (or W) the previous post — or, on a multi-image post, open its pictures (then ← →
    // / A D step through them and S or ↓ closes the picture again) — ↓ the next post, E Explore
    // (as pinching in does). Explore: T back to the timeline, at the post it was on. Only while
    // nothing's open over them; typing in a text field never triggers them (the field takes the
    // keys, and the comment box switches them off while it has focus).
    val keyFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val shortcutsOn = shortcutsEnabled && (screenState == ScreenState.FEED || screenState == ScreenState.COMMENTS || screenState == ScreenState.GRID)
    // (A popup closing — Add To, Share To, Quote Repost — hands the keys back.)
    LaunchedEffect(screenState, shortcutsEnabled, popupOpen) {
        if (shortcutsEnabled && !popupOpen && !TypingFocus.inCommentBox && (screenState == ScreenState.FEED || screenState == ScreenState.GRID)) runCatching { keyFocus.requestFocus() }
    }
    // (Off while the comment box has the keys, so typing there is never
    // taken for a shortcut; on again the moment it's let go of.)
    val latestShortcutsOn by rememberUpdatedState(shortcutsOn && !TypingFocus.inCommentBox)
    // (A press elsewhere still takes the keys back from the comment box.)
    val latestShortcutsAllowed by rememberUpdatedState(shortcutsOn)
    val latestIndex by rememberUpdatedState(currentIndex)
    val latestCurrentItem by rememberUpdatedState(currentItem)
    val latestAppMode by rememberUpdatedState(appMode)

    // ── Volume buttons (Settings → "Interact with Timeline using volume buttons") ──
    // Volume up: tap likes / unlikes (like L), double tap reposts, hold
    // follows / unfollows (like F). Volume down: tap is the next post,
    // double tap the previous one, hold is Show more like this. Only on the timeline
    // itself with nothing open over it; anywhere else the buttons change
    // the volume as usual. Add To is the exception: holding volume up
    // follows, which can open it, and the buttons should keep working.
    val volumeButtonsOn = com.mediaviewer.util.UiToggles.volumeButtonsEnabled &&
        screenState == ScreenState.FEED && !popupOpenBesidesAddTo
    val latestNavigateNext by rememberUpdatedState(onNavigateNext)
    val latestNavigatePrev by rememberUpdatedState(onNavigatePrev)
    val latestToggleRepost by rememberUpdatedState(onToggleRepost)
    val latestMoreLikeThis by rememberUpdatedState(onShowMoreLikeThis)
    val latestToggleFollow by rememberUpdatedState(onToggleFollow)
    // (Show more like this only where the feed can act on it, as in
    // the More menu.)
    val latestFeedInteractions by rememberUpdatedState(supportsFeedInteractions)
    DisposableEffect(volumeButtonsOn) {
        if (!volumeButtonsOn) return@DisposableEffect onDispose { }
        val handler: (Boolean, com.mediaviewer.util.VolumeButtons.Press) -> Unit = { up, press ->
            when (press) {
                com.mediaviewer.util.VolumeButtons.Press.TAP ->
                    if (up) FeedKeys.likes++ else latestNavigateNext()
                com.mediaviewer.util.VolumeButtons.Press.DOUBLE_TAP ->
                    if (up) latestToggleRepost() else latestNavigatePrev()
                com.mediaviewer.util.VolumeButtons.Press.HOLD ->
                    if (up) latestToggleFollow() else if (latestFeedInteractions) latestMoreLikeThis()
            }
        }
        com.mediaviewer.util.VolumeButtons.handler = handler
        onDispose {
            if (com.mediaviewer.util.VolumeButtons.handler === handler) com.mediaviewer.util.VolumeButtons.handler = null
        }
    }
    Box(
        Modifier.fillMaxSize().background(OledBlack)
            // Any press on the timeline / Explore takes the keys back (so the
            // shortcuts keep working after a button or popup had them) — a
            // text field pressed then still takes them for itself.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.type == PointerEventType.Press && latestShortcutsAllowed) runCatching { keyFocus.requestFocus() }
                    }
                }
            }
            .focusRequester(keyFocus)
            .focusable()
            .onKeyEvent { e ->
                if (!latestShortcutsOn || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (e.isCtrlPressed || e.isMetaPressed || e.isAltPressed) return@onKeyEvent false
                val state = latestScreenState
                if (state == ScreenState.GRID) {
                    if (e.key == Key.T) { onNavigateTo(latestIndex); true } else false
                } else when (e.key) {
                    // (Played by the post on screen, heart animation and all.)
                    Key.L, Key.Spacebar -> { FeedKeys.likes++; true }
                    Key.R -> { onToggleRepost(); true }
                    Key.Q -> { onQuoteRepost(); true }
                    // (S closes a multi-image post's fullscreen picture first;
                    // only with none open does it open Share With.)
                    Key.S -> { if (FeedKeys.viewerOpen) { FeedKeys.viewerClose++; true } else { onSendPost(); true } }
                    Key.C -> { onSetScreen(if (state == ScreenState.COMMENTS) ScreenState.FEED else ScreenState.COMMENTS); true }
                    Key.F -> { onToggleFollow(); true }
                    // Bluesky: B asks which folder(s) it goes in, as saving a
                    // post already does; e621 keeps its plain favorite toggle.
                    Key.B -> {
                        val cur = latestCurrentItem
                        if (latestAppMode == AppMode.BLUESKY && cur != null && cur.postUri.isNotBlank()) LocalOverlays.bookmarkFolderFor = cur
                        else onToggleBookmark()
                        true
                    }
                    // ← → / A D go to the next / previous post, even from a
                    // multi-image post; its pictures only step with one open.
                    Key.DirectionRight, Key.D -> {
                        if (!FeedKeys.viewerOpen) onNavigateNext()
                        else if (FeedKeys.imagePage < FeedKeys.imageCount - 1) { FeedKeys.imageStepDir = 1; FeedKeys.imageSteps++ }
                        true
                    }
                    Key.DirectionLeft, Key.A -> {
                        if (!FeedKeys.viewerOpen) onNavigatePrev()
                        else if (FeedKeys.imagePage > 0) { FeedKeys.imageStepDir = -1; FeedKeys.imageSteps++ }
                        true
                    }
                    // ↓ closes an open picture too (the way back from ↑ / W).
                    Key.DirectionDown -> { if (FeedKeys.viewerOpen) FeedKeys.viewerClose++ else onNavigateNext(); true }
                    // ↑ / W open a multi-image post's pictures; ↑ is the
                    // previous post anywhere else.
                    Key.DirectionUp, Key.W -> {
                        if (FeedKeys.imageGrid) { if (!FeedKeys.viewerOpen) FeedKeys.viewerOpenAsks++; true }
                        else if (e.key == Key.DirectionUp) { onNavigatePrev(); true }
                        else false
                    }
                    Key.E -> { onPinchIn(); true }
                    else -> false
                }
            }
    ) {
        // Sideways, the timeline is just the normal page rotated (the old
        // media-only landscape view is no longer used).
        AnimatedContent(
            targetState = screenState,
            // FEED and COMMENTS are the same page now — the comments
            // sheet is an overlay (below), so switching between them
            // must not tear the post down or animate it.
            contentKey = { if (it == ScreenState.COMMENTS) ScreenState.FEED else it },
            transitionSpec = {
                // (v3 has no Hub above the feed to slide down from: a stack
                // opens its posts at once.)
                if (reducedAnimations || PageSlide.running || StackFlight.running || (com.mediaviewer.util.UiToggles.v3Ui &&
                        (initialState == ScreenState.SETTINGS || targetState == ScreenState.SETTINGS))) EnterTransition.None togetherWith ExitTransition.None
                else when {
                    targetState == ScreenState.SETTINGS ->
                        slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it } togetherWith
                        slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it }
                    // Item 12: picking a feed from the Feeds row switches
                    // SETTINGS -> FEED while the pixel curtain already
                    // fully covers the screen, so the normal slide here
                    // would just be silent wasted motion (or worse,
                    // bleed through the wipe) — skip it for just this
                    // one switch. The explicit "Return to Feed" button
                    // never sets this flag, so it keeps the slide below.
                    initialState == ScreenState.SETTINGS && (targetState == ScreenState.FEED || targetState == ScreenState.GRID) && skipFeedEntryAnim ->
                        EnterTransition.None togetherWith ExitTransition.None
                    initialState == ScreenState.SETTINGS ->
                        slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it } togetherWith
                        slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { -it }
                    else -> fadeIn(FADE_ANIM) togetherWith fadeOut(FADE_ANIM)
                }
            },
            label = "screen"
        ) { state ->
            when (state) {
                // Landscape: the comments open as the side list on the left,
                // so the post slides over to the right to make room (its
                // picture refitting to stay fully in view) and keeps its buttons.
                ScreenState.FEED, ScreenState.COMMENTS -> Box(
                    // (Pushed over by exactly the comments' width — the open
                    // animation only, nothing else — so they never cover the post's UI.)
                    Modifier.fillMaxSize().padding(start = if (isLandscape) commentsSideWidth * commentsOpenAnim else 0.dp)
                        .pageBlur(commentViewerBlur)
                ) { FeedView(
                    commentsFraction  = if (isLandscape) 0f else commentsFraction,
                    mediaItems        = mediaItems,
                    currentIndex      = currentIndex,
                    currentItem       = currentItem,
                    appMode           = appMode,
                    isLoading         = isLoading,
                    reducedAnimations = reducedAnimations,
                    liquidGlass       = liquidGlass,
                    navDirection      = navDirection,
                    onSwipeLeft       = onNavigateNext,
                    onSwipeRight      = onNavigatePrev,
                    onSwipeUp         = { onSetScreen(ScreenState.COMMENTS) },
                    // (With the comments open, a swipe down closes them first.)
                    onSwipeDown       = { onSetScreen(if (latestScreenState == ScreenState.COMMENTS) ScreenState.FEED else ScreenState.SETTINGS) },
                    onPinchToGrid     = onPinchIn,
                    externallyPaused  = externallyPaused,
                    onDoubleTap       = {
                        // Double tap only ever likes (favorites on e621) —
                        // never unlikes; the heart button does that. The
                        // buzz and the heart play every time regardless.
                        haptic(context)
                        onDoubleTapLike()
                    },
                    onToggleLike      = onToggleLike,
                    onToggleRepost    = onToggleRepost,
                    onToggleBookmark  = onToggleBookmark,
                    onToggleFollow    = onToggleFollow,
                    onE621Vote        = onE621Vote,
                    onDownload        = onDownloadCurrent,
                    onTapAuthor       = onTapAuthor,
                    onSendPost        = onSendPost,
                    onQuoteRepost     = onQuoteRepost,
                    onBlockAccount    = onBlockAccount,
                    onReportPost      = onReportPost,
                    onDownloadGif     = onDownloadGif,
                    onShowMoreLikeThis = onShowMoreLikeThis,
                    onShowLessLikeThis = onShowLessLikeThis,
                    onAddAccountToList = onAddAccountToList,
                    onDeletePost      = onDeletePost,
                    selfDid           = selfDid,
                    supportsFeedInteractions = supportsFeedInteractions,
                    sentByExpanded         = sentByExpanded,
                    onToggleSentByExpanded = onToggleSentByExpanded,
                    onOpenReplyToSender    = onOpenReplyToSender,
                    onTapSentByAuthor      = onTapSentByAuthor,
                    subImageIndices        = subImageIndices,
                    textExpanded           = textExpanded,
                    onToggleTextExpanded    = { textExpanded = !textExpanded },
                    uiHidden               = uiHidden || (isLandscape && landscapeFullscreen),
                    onSetUiHidden           = { hidden -> if (!hidden) landscapeFullscreen = false; uiHidden = hidden },
                    landscape              = isLandscape,
                    onLandscapeFullscreen  = { landscapeFullscreen = true },
                    onRevealUi             = { landscapeFullscreen = false; uiHidden = false },
                    translationEnabled      = translationEnabled,
                    translationTargetLang   = translationTargetLang,
                    translationStates       = translationStates,
                    popupOpen               = popupOpen,
                    taggingStatusLabel      = taggingStatusLabel,
                    onPrefetchListMemberships = onPrefetchListMemberships,
                    onBackdropChanged      = { backdrop, color ->
                        lastDominantColor = color
                        lastBackdrop = backdrop
                        onCurrentBackdropChanged(backdrop, color)
                    },
                    hateFunBlurNsfw        = hateFunBlurNsfw
                ) }
                ScreenState.SETTINGS -> SettingsSheet(
                    appMode                   = appMode,
                    hasVisitedFeed            = hasVisitedFeed,
                    bskyLoggedIn              = bskyLoggedIn,
                    e621LoggedIn              = e621LoggedIn,
                    bskyHandle                = bskyHandle,
                    e621Username              = e621Username,
                    availableFeeds            = availableFeeds,
                    selectedFeedUri           = selectedFeedUri,
                    authorFeedState           = authorFeedState,
                    downloadOnLike            = downloadOnLike,
                    downloadProgress          = downloadProgress,
                    reducedAnimations         = reducedAnimations,
                    liquidGlass               = liquidGlass,
                    onToggleLiquidGlass       = onToggleLiquidGlass,
                    liquidGlassIntensity      = liquidGlassIntensity,
                    onSetLiquidGlassIntensity = onSetLiquidGlassIntensity,
                    glassRimIntensity         = glassRimIntensity,
                    onSetGlassRimIntensity    = onSetGlassRimIntensity,
                    glassRimVibrantSecondary  = glassRimVibrantSecondary,
                    onToggleGlassRimVibrantSecondary = onToggleGlassRimVibrantSecondary,
                    e621SearchTags            = e621SearchTags,
                    isLoading                 = isLoading,
                    onLoginBluesky            = onLoginBluesky,
                    onLogoutBluesky           = onLogoutBluesky,
                    onSaveE621Credentials     = onSaveE621Credentials,
                    onLogoutE621              = onLogoutE621,
                    // Bug fix (item 4 — feed opened before it had
                    // loaded): this used to call onSetScreen(FEED)
                    // immediately, scrolling into the feed pager before
                    // any of its data existed. onSelectFeed (wired from
                    // AppRoot as handleSelectFeed) now owns the whole
                    // sequence itself — start the pixel transition,
                    // load, THEN switch to FEED once that's actually
                    // done — so this is just a passthrough now.
                    onSelectFeed              = onSelectFeed,
                    onToggleDownloadOnLike    = onToggleDownloadOnLike,
                    onDownloadAllLiked        = onDownloadAllLiked,
                    onCancelDownload          = onCancelDownload,
                    tagPostWhenLiked          = tagPostWhenLiked,
                    onToggleTagPostWhenLiked  = onToggleTagPostWhenLiked,
                    taggingRunning            = taggingRunning,
                    taggingScanned            = taggingScanned,
                    taggingTagged             = taggingTagged,
                    ownDatasetCount           = ownDatasetCount,
                    onLocallyTagAllLiked      = onLocallyTagAllLiked,
                    onDeleteTaggedDatabase    = onDeleteTaggedDatabase,
                    settingsExtras            = settingsExtras,
                    importedDatasets          = importedDatasets,
                    onExportDataset           = onExportDataset,
                    onDeleteImportedDataset   = onDeleteImportedDataset,
                    // Opens your own profile's Likes tab (an overlay), so
                    // the Hub stays underneath it.
                    onShowLikes               = onShowLikes,
                    onShowFriends             = onShowFriends, // opens straight into Explore (grid) mode itself
                    onShowE621Following       = { onShowE621Following(); onSetScreen(ScreenState.FEED) },
                    onToggleReducedAnimations = onToggleReducedAnimations,
                    classicProfileTabRow      = classicProfileTabRow,
                    onToggleClassicProfileTabRow = onToggleClassicProfileTabRow,
                    squareGridRounded         = squareGridRounded,
                    onToggleSquareGridRounded = onToggleSquareGridRounded,
                    pinterestThreeColumns     = pinterestThreeColumns,
                    onTogglePinterestThreeColumns = onTogglePinterestThreeColumns,
                    hateFunBlurNsfw           = hateFunBlurNsfw,
                    onToggleHateFunBlurNsfw   = onToggleHateFunBlurNsfw,
                    selfDid                   = selfDid,
                    subscribedReviewDids      = subscribedReviewDids,
                    subscribedBlogDids        = subscribedBlogDids,
                    followerScanState         = followerScanState,
                    followerScanCompletedOnce = followerScanCompletedOnce,
                    onStartFollowerScan       = onStartFollowerScan,
                    onRescanFollowersFromScratch = onRescanFollowersFromScratch,
                    onDismissFollowerScanResult = onDismissFollowerScanResult,
                    combineListsAndPacks      = combineListsAndPacks,
                    onToggleCombineListsPacks = onToggleCombineListsPacks,
                    autoAddToOnFollow         = autoAddToOnFollow,
                    onToggleAutoAddToOnFollow = onToggleAutoAddToOnFollow,
                    onSearchE621              = { tags -> onSearchE621(tags); onSetScreen(ScreenState.FEED) },
                    onShowE621Favorites       = { onShowE621Favorites(); onSetScreen(ScreenState.FEED) },
                    onSwitchMode              = onSwipeToMode,
                    onSwipeToFeed             = onReturnToFeed,
                    onLeaveMenuPage           = onLeaveMenuPage,
                    onReturnToProfile         = onReturnToProfile,
                    onOpenFeed                = onOpenFeed,
                    onEnterFeedView           = { explore -> onSetScreen(if (explore) ScreenState.GRID else ScreenState.FEED) },
                    selfProfile               = selfProfile,
                    hideTextOnlyPosts         = hideTextOnlyPosts,
                    onToggleHideTextOnlyPosts = onToggleHideTextOnlyPosts,
                    onOpenOwnProfile          = onOpenOwnProfile,
                    onShowSaves               = { onShowSaves(); onSetScreen(ScreenState.GRID) },
                    onShowHistory             = { onShowHistory(); onSetScreen(ScreenState.GRID) },
                    onShowMyLikes             = { onShowMyLikes(); onSetScreen(ScreenState.GRID) },
                    onShowMyReposts           = { onShowMyReposts(); onSetScreen(ScreenState.GRID) },
                    onOpenDmInbox             = onOpenDmInbox,
                    onOpenInbox               = onOpenInbox,
                    inboxUnreadCount          = inboxUnreadCount,
                    dmUnreadCount             = dmUnreadCount,
                    onOpenComposePost         = onOpenComposePost,
                    onOpenSearch              = onOpenSearch,
                    translationEnabled          = translationEnabled,
                    translationTargetLang       = translationTargetLang,
                    onToggleTranslation         = onToggleTranslation,
                    onSelectTranslationLanguage = onSelectTranslationLanguage,
                    customFontName              = customFontName,
                    onPickFontFile              = onPickFontFile,
                    onResetFont                 = onResetFont,
                    dominantColor             = lastDominantColor,
                    backdrop                  = lastBackdrop,
                    dmConversations           = dmConversations,
                    dmConversationsLoading    = dmConversationsLoading,
                    friendsReviews            = friendsReviews,
                    friendsReviewsLoading     = friendsReviewsLoading,
                    onLoadFriendsReviews      = onLoadFriendsReviews,
                    onOpenReview              = onOpenReview,
                    onOpenProfile             = onOpenProfile,
                    friendsBlogs              = friendsBlogs,
                    onOpenBlog                = onOpenBlog,
                    onRefreshHub              = onRefreshHub,
                    liveFriends               = liveFriends,
                    liveFriendsLoading        = liveFriendsLoading,
                    onLoadLiveFriends         = onLoadLiveFriends,
                    blueskyLiveNow            = blueskyLiveNow,
                    blueskyLiveNowLoading     = blueskyLiveNowLoading,
                    onLoadMoreLive            = onLoadMoreLive,
                    onLoadBlueskyLiveNow      = onLoadBlueskyLiveNow,
                    onOpenLivePlayer          = onOpenLivePlayer,
                    onEnsureFriends           = onEnsureFriends,
                    selfAvatarUrl             = selfAvatarUrl,
                    liveTwitchUrl             = liveLinkState.twitchUrl,
                    liveYoutubeUrl            = liveLinkState.youtubeUrl,
                    liveActivePlatform        = liveLinkState.activePlatform,
                    onSaveLiveTwitchUrl       = onSaveLiveTwitchUrl,
                    onSaveLiveYoutubeUrl      = onSaveLiveYoutubeUrl,
                    onCreateLiveLinkWidget    = onCreateLiveLinkWidget,
                    onToggleLiveLink          = onToggleLiveLink,
                    onEndLiveLink             = onEndLiveLink,
                    onMoveFeed                = onMoveFeed,
                    onRemoveFeed              = onRemoveFeed,
                    onTogglePinFeed           = onTogglePinFeed
                )
                ScreenState.GRID -> if (com.mediaviewer.util.UiToggles.v3Ui && (LocalOverlays.savedStacks || LocalOverlays.savedStacksLeft && mediaItems.isEmpty() &&
                        (screenState != ScreenState.GRID || authorFeedState?.author?.displayName == "Saved Posts"))) SavedStacksPage(
                    liquidGlass, rememberSelfTint(selfAvatarUrl, NeutralGlassTint), onBack = { LocalOverlays.backFromFeed?.invoke() }
                ) else GridScreen(
                    items           = mediaItems,
                    currentIndex    = currentIndex,
                    appMode         = appMode,
                    // Feeds built on this device follow the saved ones.
                    availableFeeds  = availableFeeds + com.mediaviewer.util.LocalData.localFeeds.map {
                        BskyFeedInfo(uri = it.uri, displayName = it.name.ifBlank { "My Feed" })
                    },
                    selectedFeedUri = selectedFeedUri,
                    authorFeedState = authorFeedState,
                    e621SearchTags  = e621SearchTags,
                    liquidGlass     = liquidGlass,
                    exploreFeedStyle = exploreFeedStyle,
                    onClearExploreFeedStyle = onClearExploreFeedStyle,
                    onItemClick     = { idx, subIdx ->
                        // Bug fix: seed the target sub-image index before
                        // navigating, so a tap on (say) the 2nd of 4 grid
                        // cells for a post opens directly to that image
                        // instead of always index 0. -1 (pinch-out back to
                        // whatever was already showing) leaves it alone.
                        if (subIdx >= 0) {
                            mediaItems.getOrNull(idx)?.let { subImageIndices[it.id] = subIdx }
                        }
                        onNavigateTo(idx)
                    },
                    onLoadMore      = onLoadMore,
                    onSelectFeed    = onSelectFeed,
                    onSearchE621    = onSearchE621,
                    onRefresh       = onRefresh,
                    selfAvatarUrl   = selfAvatarUrl,
                    isLoading       = isLoading,
                    roundedGridTiles = squareGridRounded,
                    reducedAnimations = reducedAnimations,
                    // Pulling down while already at the top opens the Hub.
                    onSwipeDown     = { onSetScreen(ScreenState.SETTINGS) },
                    onPinchIn       = onGridPinchIn,
                    // (The same as the system Back: out of Explore, a profile's
                    // feed, Saved Posts or From Friends.)
                    onBack          = { LocalOverlays.backFromFeed?.invoke() }
                )
            }
        }


        // The dark wash behind the comments: the whole screen at once, fading
        // in together with the blur (it used to be painted on the sheet and
        // slide up with it). Drag-to-close fades it back out with the finger.
        // Item 5: no full-screen dark wash or media blur behind the comments
        // anymore — the post stays exactly as it was, and only the comment
        // bubbles themselves blur what's behind each of them.

        // The comments sheet, over the (blurred) post. Landscape: a panel
        // down the right-hand side, beside the post (see FeedView above).
        @Composable
        fun Comments() {
            // (Glass, even with Gradient Buttons on. v4: its bars bend the post
            // under them; beside the post there's none under them.)
            androidx.compose.runtime.CompositionLocalProvider(LocalKeepGlass provides true, LocalGlassUnder provides if (isLandscape) null else lastBackdrop) {
            CommentsSheet(
                currentItem     = currentItem,
                comments        = comments,
                commentsLoading = commentsLoading,
                appMode         = if (currentItem?.e621PostId != null) AppMode.E621 else appMode,
                liquidGlass     = liquidGlass,
                onPostComment   = onPostComment,
                gifs            = commentGifs,
                onPostGif       = onPostCommentGif,
                onGifSignIn     = onGifSignIn,
                onLikeComment   = onLikeComment,
                onVoteComment   = onVoteComment,
                onSwipeDown     = { onSetScreen(ScreenState.FEED) },
                onTagClick      = onTagClick,
                onTagAdd        = onTagAdd,
                onTagExclude    = onTagExclude,
                dominantColor   = lastDominantColor,
                // (Beside the post there's no post behind the panel to blur.)
                backdrop        = if (isLandscape) null else lastBackdrop,
                reducedAnimations = reducedAnimations,
                onDragFractionChanged = { commentsDragFraction = it },
                onOpenProfile = onOpenProfile,
                sideList = isLandscape,
                selfAvatarUrl = selfProfile?.author?.avatarUrl,
                // (Landscape: a comment's picture opens over the whole screen.)
                onOpenMedia = if (isLandscape) { list, i -> commentViewer = list to i } else null
            )
            }
        }
        LaunchedEffect(commentsOpen, isLandscape) { if (!commentsOpen || !isLandscape) commentViewer = null }
        AnimatedVisibility(
            visible = commentsOpen,
            enter = if (reducedAnimations) EnterTransition.None
                else if (isLandscape) slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it }
                else slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it },
            exit = if (reducedAnimations) ExitTransition.None
                else if (isLandscape) slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it }
                else slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(220)),
            modifier = if (isLandscape) Modifier.align(Alignment.CenterStart).fillMaxHeight().zIndex(5f).pageBlur(commentViewerBlur)
                else Modifier.fillMaxSize().zIndex(5f)
        ) {
            if (isLandscape) {
                // The side list: laid out at the standard side-list width and
                // shrunk evenly when it's narrower (nothing squashed or cut),
                // with the shared drag handle on its edge.
                Row(Modifier.fillMaxHeight()) {
                    Box(
                        Modifier.width(commentsSideWidth).fillMaxHeight()
                            .background(dimSpaceColor(lastDominantColor, 0.18f))
                            .drawBehind { drawLine(lastDominantColor.copy(alpha = 0.55f), Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) }
                    ) {
                        // (Its own size, like every other page's side list —
                        // the pinch on the interaction bar only resizes the
                        // post's UI; dragging the handle resizes this.)
                        Box(Modifier.fillMaxSize().shrinkToFit(SIDE_LIST_LAYOUT_WIDTH)) { Comments() }
                    }
                    SideListEdge(lastDominantColor)
                }
            } else Comments()
        }

        // Landscape: a comment's picture / video / GIF over the whole screen,
        // the post and comments blurred behind it.
        commentViewer?.let { (list, start) ->
            Box(Modifier.fillMaxSize().zIndex(6f)) {
                CommentMediaViewer(list, start, lastDominantColor, liquidGlass, null) { commentViewer = null }
            }
        }

        if (errorMessage != null) {
            Snackbar(
                modifier       = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                containerColor = OffBlack,
                contentColor   = Color.White
            ) { Text(errorMessage, fontSize = 13.sp) }
        }

        // Item 2: shown only when the From Friends feed wasn't already warmed up
        // in the background — disappears the instant it finishes loading.
        if (friendsFeedLoadingOverlay) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black).zIndex(10f),
                contentAlignment = Alignment.Center
            ) {
                Text("Loading From Friends feed…", color = Color.White, fontSize = 15.sp)
            }
        }
    }
}

// ─── Landscape-only fullscreen media view ─────────────────────────────────────

@Composable
private fun LandscapeMediaView(
    mediaItems: List<MediaItem>,
    currentIndex: Int,
    currentItem: MediaItem?,
    reducedAnimations: Boolean,
    isLoading: Boolean,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    externallyPaused: Boolean = false,
    // Item 16: 0 means "this index jump isn't a swipe" (e.g. tapping a post
    // from a profile grid) — skip the slide entirely so it feels seamless
    // instead of playing a left/right transition for an unrelated jump.
    navDirection: Int = 0
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (isLoading && currentItem == null) {
            Box(Modifier.fillMaxSize().behindDock(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 1.5.dp)
            }
        } else {
            AnimatedContent(
                targetState = currentIndex,
                transitionSpec = {
                    if (reducedAnimations || navDirection == 0) EnterTransition.None togetherWith ExitTransition.None
                    else {
                        val dir = if (targetState > initialState) 1 else -1
                        slideInHorizontally(SWIPE_ANIM) { it * dir } togetherWith
                        slideOutHorizontally(SWIPE_ANIM) { -it * dir }
                    }
                },
                label = "landscape"
            ) { idx ->
                val item = mediaItems.getOrNull(idx) ?: return@AnimatedContent
                var dx by remember { mutableFloatStateOf(0f) }
                val fade = swipeFade(!reducedAnimations && navDirection != 0)
                Box(
                    Modifier.fillMaxSize().then(fade)
                        .pointerInput(idx) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                dx = 0f
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Main)
                                    val pressed = ev.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) {
                                        if (dx < -80f) onSwipeLeft()
                                        else if (dx > 80f) onSwipeRight()
                                        break
                                    }
                                    dx += pressed[0].positionChange().x
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    // NSFW blurred: just the still picture, blurred (no
                    // player — a native video view can't be blurred).
                    if (item.nsfwBlurred(LocalHateFunBlurNsfw.current) && !item.isBlocked) {
                        AsyncImage(
                            model = item.thumbUrl.ifBlank { item.mediaUrl }, contentDescription = null,
                            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().blur(90.dp)
                        )
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
                    } else if (item.isVideo && item.videoPlaylistUrl != null) {
                        var lcPlayerRef by remember(item.id) { mutableStateOf<VideoController?>(null) }
                        var lcControlsVisible by remember(item.id) { mutableStateOf(false) }
                        var lcIsPlaying by remember(item.id) { mutableStateOf(true) }
                        var lcPositionMs by remember(item.id) { mutableStateOf(0L) }
                        var lcDurationMs by remember(item.id) { mutableStateOf(0L) }
                        var lcIsSeeking by remember(item.id) { mutableStateOf(false) }
                        var lcSeekPreviewMs by remember(item.id) { mutableStateOf(0L) }
                        // No live-backdrop plumbing in this simpler landscape view (it isn't
                        // part of any recorded backdrop layer, so there's also no risk of the
                        // self-referencing-layer crash the main pager has to work around),
                        // so the bar can live as a normal sibling here with backdrop = null —
                        // LiquidGlassSurface degrades gracefully to a flat tint in that case.
                        VideoPlayer(
                            item.videoPlaylistUrl, Modifier.fillMaxSize(), aspect = item.aspectRatio,
                            controlsVisible = lcControlsVisible,
                            onToggleControls = { lcControlsVisible = !lcControlsVisible },
                            isBlocked = item.isBlocked,
                            thumbUrl = item.thumbUrl,
                            onPlayerReady = { lcPlayerRef = it },
                            onPlaybackState = { playing, pos, dur -> lcIsPlaying = playing; lcPositionMs = pos; lcDurationMs = dur },
                            onBoundsChanged = { _, _ -> },
                            externallyPaused = externallyPaused
                        )
                        VideoControlsOverlay(
                            visible = lcControlsVisible && !item.isBlocked,
                            liquidGlass = true, dominantColor = NeutralGlassTint, backdrop = null,
                            isPlaying = lcIsPlaying,
                            positionMs = if (lcIsSeeking) lcSeekPreviewMs else lcPositionMs,
                            durationMs = lcDurationMs,
                            onPlayPause = { lcPlayerRef?.let { p -> if (p.isPlaying) p.pause() else p.play() } },
                            onSkip = { d -> lcPlayerRef?.seekTo(videoSkipTarget(lcPositionMs, d, lcDurationMs)) },
                            onSeeking = { ms -> lcIsSeeking = true; lcSeekPreviewMs = ms },
                            onSeekFinish = { lcIsSeeking = false; lcPlayerRef?.seekTo(lcSeekPreviewMs) }
                        )
                    } else {
                        AsyncImage(
                            model = ImageRequest.Builder(coil3.compose.LocalPlatformContext.current).data(item.mediaUrl).crossfade(true).build(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

// ─── Feed View ────────────────────────────────────────────────────────────────

@Composable
private fun FeedView(
    mediaItems: List<MediaItem>,
    currentIndex: Int,
    currentItem: MediaItem?,
    appMode: AppMode,
    isLoading: Boolean,
    reducedAnimations: Boolean,
    liquidGlass: Boolean,
    // Item 16: see LandscapeMediaView's identical param — 0 skips the
    // slide/fade transition entirely for a profile-tab post jump.
    navDirection: Int = 0,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    onSwipeUp: () -> Unit,
    onSwipeDown: () -> Unit,
    onPinchToGrid: () -> Unit,
    onDoubleTap: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleRepost: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleFollow: () -> Unit,
    onE621Vote: (Int) -> Unit,
    onDownload: () -> Unit,
    onTapAuthor: (MediaItem) -> Unit,
    onSendPost: () -> Unit,
    onQuoteRepost: () -> Unit,
    onBlockAccount: () -> Unit,
    onDownloadGif: () -> Unit,
    // Item 4: "More" menu actions on the interaction bar.
    onReportPost: () -> Unit = {},
    onShowMoreLikeThis: () -> Unit = {},
    onShowLessLikeThis: () -> Unit = {},
    onAddAccountToList: () -> Unit = {},
    onDeletePost: () -> Unit = {},
    selfDid: String = "",
    supportsFeedInteractions: Boolean = false,
    sentByExpanded: Boolean,
    onToggleSentByExpanded: () -> Unit,
    onOpenReplyToSender: () -> Unit,
    onTapSentByAuthor: (AuthorInfo) -> Unit = {},
    subImageIndices: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Int>,
    textExpanded: Boolean,
    onToggleTextExpanded: () -> Unit,
    uiHidden: Boolean = false,
    onSetUiHidden: (Boolean) -> Unit = {},
    landscape: Boolean = false,
    onLandscapeFullscreen: () -> Unit = {},
    onRevealUi: () -> Unit = {},
    translationEnabled: Boolean = false,
    translationTargetLang: String = "en",
    translationStates: androidx.compose.runtime.snapshots.SnapshotStateMap<String, TranslationState> = remember { mutableStateMapOf() },
    onBackdropChanged: (GlassBackdrop?, Color) -> Unit = { _, _ -> },
    externallyPaused: Boolean = false,
    hateFunBlurNsfw: Boolean = false,
    /** 0 = no comments; 1 = comments fully open (post blurred, UI faded). */
    commentsFraction: Float = 0f,
    popupOpen: Boolean = false,
    taggingStatusLabel: String? = null,
    onPrefetchListMemberships: (String) -> Unit = {}
) {
    val context     = LocalContext.current
    // The app-wide loader (not a private one): prefetches land in the same
    // memory cache the posts draw from, so the next post's image/poster is
    // on screen the moment it's swiped to.
    val imageLoader = remember { coil3.SingletonImageLoader.get(context.coilContext) }

    // v3: the tiny picture of every post that comes in, so none is black when
    // it's scrolled or swiped to.
    val tinied = remember { intArrayOf(0) }
    LaunchedEffect(mediaItems.firstOrNull()?.id, mediaItems.size) {
        if (!com.mediaviewer.util.UiToggles.v3Ui) return@LaunchedEffect
        val from = tinied[0].takeIf { it < mediaItems.size } ?: 0
        tinied[0] = mediaItems.size
        val new = mediaItems.drop(from).take(60)
        ProfileColorStore.learnBanners(new.map { it.author.did to it.author.avatarUrl })
        fetchTiny(context.coilContext, new)
    }
    // v3: every post wears its author's color, so the next few people's are
    // worked out at once (it's two pictures each), not once the slide is over.
    LaunchedEffect(currentIndex, mediaItems.size) {
        if (!com.mediaviewer.util.UiToggles.v3Ui) return@LaunchedEffect
        listOf(0, 1, 2, 3, 4, -1).mapNotNull { mediaItems.getOrNull(currentIndex + it)?.author }
            .filter { it.did.isNotBlank() && ProfileColorStore.fresh(it.did, it.avatarUrl) == null }
            .distinctBy { it.did }
            .forEach { launch { runCatching { fetchProfileColors(context, it.did, it.avatarUrl, null, bannerKnown = false) } } }
    }

    LaunchedEffect(currentIndex, mediaItems.size) {
        // Videos: current, next two, previous — prepared in paused players.
        val videoWindow = listOf(0, 1, 2, -1).mapNotNull { mediaItems.getOrNull(currentIndex + it) }
            .filter { it.isVideo && !it.isBlocked }
            .mapNotNull { it.videoPlaylistUrl }
        FeedVideos.preload(context, videoWindow)
        // The rest waits until the swipe's slide has finished: decoding
        // pictures and working out colours right as it starts competed with
        // the animation for the same frames (on the web, the same and only
        // thread), which is what made swipes stutter. Swiping on again
        // before then cancels it — that post's work is simply skipped.
        delay(260)
        // Images: this post and the next few — every image of a multi-image
        // post (grid thumbnails and the full-size versions the viewer
        // opens), not just the first.
        // (Full-size versions of a multi-image post's pictures only for
        // this post and the next: they're only seen once its viewer opens,
        // and each is far bigger than the tile.)
        (0..4).forEach { ahead ->
            val item = mediaItems.getOrNull(currentIndex + ahead) ?: return@forEach
            val urls = buildList {
                if (item.mediaGroup.size > 1) item.mediaGroup.forEach { g -> add(g.thumbUrl); if (ahead <= 1) add(g.mediaUrl) }
                // (A picture's thumbnail isn't needed once its full version
                // is in memory — see PostContent; a video's is its poster.)
                else if (item.isVideo || item.mediaUrl.isBlank()) add(item.thumbUrl)
                else add(item.mediaUrl)
            }
            urls.filter { it.isNotBlank() }.distinct().forEach { url ->
                // (Only fetched, not unpacked yet: what's further ahead, and
                // the next post's full-size ones that only its viewer shows.)
                val later = com.mediaviewer.util.UiToggles.v3Ui &&
                    (ahead > 2 && item.mediaGroup.size <= 1 || ahead == 1 && item.mediaGroup.size > 1 && item.mediaGroup.none { it.thumbUrl == url })
                if (later) fetchOnly(context.coilContext, url)
                else imageLoader.enqueue(ImageRequest.Builder(context.coilContext).data(url).build())
            }
        }
        // Multi-image posts outline their tiles in the author's profile
        // color, which needs that account's banner + avatar sampled. Work
        // those out ahead of time for the upcoming (and previous) posts, so
        // the outlines are already there the moment a post is swiped to
        // instead of popping in a second later.
        (-2..6).mapNotNull { mediaItems.getOrNull(currentIndex + it) }
            .filter { !com.mediaviewer.util.UiToggles.v3Ui && it.mediaGroup.size > 1 && it.author.did.isNotBlank() }
            .distinctBy { it.author.did }
            .filter { ProfileColorStore.get(it.author.did) == null }
            .forEach { item ->
                launch(kotlinx.coroutines.Dispatchers.Default) {
                    runCatching {
                        fetchProfileColors(context, item.author.did, item.author.avatarUrl, null, bannerKnown = false)
                    }
                }
            }
        // Each post's own color (its glass, accents and buttons) worked out
        // ahead for the next few posts, so it's there from the first frame
        // a post is swiped to — never a placeholder that then changes.
        // (v3's are in their author's color instead, see above.)
        (-1..4).mapNotNull { mediaItems.getOrNull(currentIndex + it) }
            .filter { !com.mediaviewer.util.UiToggles.v3Ui || it.author.did.isBlank() }
            .map { it.thumbUrl.ifBlank { it.mediaUrl } }
            .filter { it.isNotBlank() && knownDominantColor(it) == null }
            .distinct()
            .forEach { url -> launch(kotlinx.coroutines.Dispatchers.Default) { runCatching { fetchDominantColor(context, url) } } }
    }
    DisposableEffect(Unit) { onDispose { FeedVideos.releaseIdle() } }

    Box(
        Modifier.fillMaxSize()
            // Not drawn while a full-screen page covers it (see PageCover).
            .drawWithContent { if (!PageCover.covered) drawContent() }
            .background(OledBlack)
    ) {
        if (isLoading && currentItem == null) {
            Box(Modifier.fillMaxSize().behindDock(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 1.5.dp)
            }
        } else {
            // One post, whole. (Said once, so the next one can be put together
            // here before it's swiped to: see [nextPost].)
            val post: @Composable (Int) -> Unit = post@{ idx ->
                val item = (mediaItems.getOrNull(idx) ?: return@post).forTimeline()
                PostContent(
                    item             = item,
                    isCurrent        = idx == currentIndex,
                    // (By the post: any feed can have some of e621's.)
                    appMode          = if (item.e621PostId != null) AppMode.E621 else appMode,
                    liquidGlass      = liquidGlass,
                    onSwipeLeft      = onSwipeLeft,
                    onSwipeRight     = onSwipeRight,
                    onSwipeUp        = onSwipeUp,
                    onSwipeDown      = onSwipeDown,
                    onPinchToGrid    = onPinchToGrid,
                    onDoubleTap      = onDoubleTap,
                    onToggleLike     = onToggleLike,
                    onToggleRepost   = onToggleRepost,
                    onToggleBookmark = onToggleBookmark,
                    onToggleFollow   = onToggleFollow,
                    onE621Vote       = onE621Vote,
                    onDownload       = onDownload,
                    onTapAuthor      = { onTapAuthor(item) },
                    onSendPost       = onSendPost,
                    onQuoteRepost    = onQuoteRepost,
                    onBlockAccount   = onBlockAccount,
                    onReportPost     = onReportPost,
                    onDownloadGif    = onDownloadGif,
                    onShowMoreLikeThis = onShowMoreLikeThis,
                    onShowLessLikeThis = onShowLessLikeThis,
                    onAddAccountToList = onAddAccountToList,
                    onDeletePost       = onDeletePost,
                    isOwnPost          = appMode == AppMode.BLUESKY && item.e621PostId == null && selfDid.isNotBlank() && item.author.did == selfDid,
                    supportsFeedInteractions = supportsFeedInteractions,
                    sentByExpanded         = sentByExpanded,
                    onToggleSentByExpanded = onToggleSentByExpanded,
                    onOpenReplyToSender    = onOpenReplyToSender,
                    onTapSentByAuthor      = onTapSentByAuthor,
                    subImageIndex          = subImageIndices[item.id] ?: 0,
                    getSubImageIndex       = { subImageIndices[item.id] ?: 0 },
                    onSetSubImageIndex     = { subImageIndices[item.id] = it },
                    textExpanded            = textExpanded,
                    onToggleTextExpanded    = onToggleTextExpanded,
                    reducedAnimations      = reducedAnimations,
                    uiHidden               = uiHidden || commentsFraction > 0.02f || popupOpen,
                    taggingStatusLabel     = taggingStatusLabel,
                    onPrefetchListMemberships = onPrefetchListMemberships,
                    onSetUiHidden          = onSetUiHidden,
                    landscape              = landscape,
                    // Hidden by the user (not by comments/popups): a tap anywhere brings it back.
                    tapToRevealUi          = landscape && uiHidden && commentsFraction <= 0.02f && !popupOpen,
                    onLandscapeFullscreen  = onLandscapeFullscreen,
                    onRevealUi             = onRevealUi,
                    translationEnabled     = translationEnabled,
                    translationTargetLang  = translationTargetLang,
                    translationState       = translationStates[item.id],
                    onSetTranslationState  = { translationStates[item.id] = it },
                    onBackdropChanged      = onBackdropChanged,
                    externallyPaused       = externallyPaused,
                    hateFunBlurNsfw        = hateFunBlurNsfw
                )
            }
            if (com.mediaviewer.util.UiToggles.v3Ui) PostSlides(currentIndex, mediaItems, animated = !reducedAnimations && navDirection != 0, post = post)
            else AnimatedContent(
                targetState = currentIndex,
                transitionSpec = {
                    if (reducedAnimations || navDirection == 0) EnterTransition.None togetherWith ExitTransition.None
                    else {
                        val dir = if (targetState > initialState) 1 else -1
                        slideInHorizontally(SWIPE_ANIM) { it * dir } togetherWith
                        slideOutHorizontally(SWIPE_ANIM) { -it * dir }
                    }
                },
                label = "post"
            ) { idx ->
                Box(swipeFade(!reducedAnimations && navDirection != 0)) {
                    post(idx)
                }
            }
        }
    }
}

/** A post in [PostSlides]: how far aside it is (in screens), and how much of
 *  it shows. */
private class PostSlide(val idx: Int, x: Float, alpha: Float) {
    var x by mutableFloatStateOf(x)
    var alpha by mutableFloatStateOf(alpha)
    var toX = 0f
    var toAlpha = 1f
}

/**
 * v3's posts, one at a time, sliding from one to the next the way they always
 * have. The one a swipe goes to next is put together beside the screen while
 * this one is looked at, so all a swipe does is move them: building it as the
 * swipe began held the slide up by a few frames, every time. (Not a video,
 * which would start playing.)
 */
/** Whether the post around this can be seen: one that's put together ahead of
 *  time can't yet, so nothing in it has to move. Read where it's drawn. */
internal val LocalPostSeen = androidx.compose.runtime.staticCompositionLocalOf { { true } }

@Composable
private fun PostSlides(current: Int, items: List<MediaItem>, animated: Boolean, post: @Composable (Int) -> Unit) {
    val slides = remember { mutableStateListOf<PostSlide>() }
    val last = remember { intArrayOf(current) }
    val way = remember { intArrayOf(1) }
    // (As this is composed, not after: the new post is there in the same frame.)
    remember(current) {
        val side = if (current < last[0]) -1f else 1f
        if (current != last[0]) way[0] = side.toInt()
        last[0] = current
        val coming = slides.firstOrNull { it.idx == current }
        if (!animated || slides.isEmpty()) {
            slides.removeAll { it !== coming }
            if (coming == null) slides.add(PostSlide(current, 0f, 1f)) else { coming.x = 0f; coming.alpha = 1f; coming.toX = 0f; coming.toAlpha = 1f }
        } else {
            // One that's put together but was never seen just goes.
            slides.removeAll { it !== coming && it.alpha == 0f }
            slides.forEach { it.toX = -side; it.toAlpha = 0f }
            val next = coming ?: PostSlide(current, side, 0f).also { slides.add(it) }
            if (next.alpha == 0f) next.x = side
            next.toX = 0f; next.toAlpha = 1f
        }
    }
    LaunchedEffect(current, items.size) {
        kotlinx.coroutines.coroutineScope {
            slides.toList().forEach { s ->
                if (s.x != s.toX) launch { animate(s.x, s.toX, animationSpec = SWIPE_SLIDE) { v, _ -> s.x = v } }
                if (s.alpha != s.toAlpha) launch { animate(s.alpha, s.toAlpha, animationSpec = SWIPE_FADE) { v, _ -> s.alpha = v } }
            }
        }
        val next = current + way[0]
        val fits = items.getOrNull(next)?.isVideo == false
        slides.removeAll { it.idx != current && !(fits && it.idx == next && it.alpha == 0f) }
        delay(150)
        while (StackFlight.running) delay(100)
        if (fits && slides.none { it.idx == next }) slides.add(PostSlide(next, way[0].toFloat(), 0f).also { it.toX = it.x; it.toAlpha = 0f })
    }
    Layout(content = {
        slides.forEach { s ->
            key(s.idx) {
                val seen by remember { derivedStateOf { s.alpha > 0f } }
                androidx.compose.runtime.CompositionLocalProvider(LocalPostSeen provides { seen && !PageCover.covered }) { Box { post(s.idx) } }
            }
        }
    }) { parts, room ->
        val placed = parts.map { it.measure(room) }
        layout(room.maxWidth, room.maxHeight) {
            placed.forEachIndexed { i, part ->
                val s = slides.getOrNull(i) ?: return@forEachIndexed
                part.placeWithLayer((s.x * room.maxWidth).roundToInt(), 0) {
                    alpha = s.alpha
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                }
            }
        }
    }
}

// ─── Post Content ─────────────────────────────────────────────────────────────

/** What's in here is composed on its own: what it reads (where a button is, how
 *  far a video has played) changing isn't the whole post composed again. */
@Composable
private fun OnItsOwn(content: @Composable () -> Unit) = content()

@Composable
private fun PostContent(
    item: MediaItem, appMode: AppMode, liquidGlass: Boolean,
    /** The post being shown (not one sliding away): keyboard likes go to it. */
    isCurrent: Boolean = true,
    onSwipeLeft: () -> Unit, onSwipeRight: () -> Unit,
    onSwipeUp: () -> Unit, onSwipeDown: () -> Unit,
    onPinchToGrid: () -> Unit, onDoubleTap: () -> Unit,
    onToggleLike: () -> Unit, onToggleRepost: () -> Unit,
    onToggleBookmark: () -> Unit, onToggleFollow: () -> Unit,
    onE621Vote: (Int) -> Unit, onDownload: () -> Unit,
    onTapAuthor: () -> Unit,
    onSendPost: () -> Unit, onQuoteRepost: () -> Unit,
    onBlockAccount: () -> Unit, onDownloadGif: () -> Unit,
    // Item 4: "More" menu actions on the interaction bar.
    onReportPost: () -> Unit = {},
    onShowMoreLikeThis: () -> Unit = {},
    onShowLessLikeThis: () -> Unit = {},
    onAddAccountToList: () -> Unit = {},
    onDeletePost: () -> Unit = {},
    isOwnPost: Boolean = false,
    // Item 9: only a real feed-generator-backed feed can act on the
    // "Show more/less like this" interaction signal (chronological
    // Following, profile grids, and search results have no feed generator
    // to proxy it to) — gates whether those two menu items even appear.
    supportsFeedInteractions: Boolean = false,
    sentByExpanded: Boolean, onToggleSentByExpanded: () -> Unit,
    onOpenReplyToSender: () -> Unit,
    onTapSentByAuthor: (AuthorInfo) -> Unit = {},
    subImageIndex: Int, getSubImageIndex: () -> Int, onSetSubImageIndex: (Int) -> Unit,
    textExpanded: Boolean, onToggleTextExpanded: () -> Unit,
    reducedAnimations: Boolean,
    uiHidden: Boolean = false,
    onSetUiHidden: (Boolean) -> Unit = {},
    /** Sideways: smaller UI, bottom cluster a compact width on the left,
     *  author row at the very top, and a round fullscreen button. */
    landscape: Boolean = false,
    tapToRevealUi: Boolean = false,
    onLandscapeFullscreen: () -> Unit = {},
    onRevealUi: () -> Unit = {},
    translationEnabled: Boolean = false,
    translationTargetLang: String = "en",
    translationState: TranslationState? = null,
    onSetTranslationState: (TranslationState) -> Unit = {},
    onBackdropChanged: (GlassBackdrop?, Color) -> Unit = { _, _ -> },
    externallyPaused: Boolean = false,
    // Feature request #8: "I hate fun" — Settings toggle (Bluesky mode
    // only; item.isNsfwLabeled is always false for other modes anyway
    // since only Bluesky posts ever populate MediaItem.labels).
    hateFunBlurNsfw: Boolean = false,
    taggingStatusLabel: String? = null,
    onPrefetchListMemberships: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var scale  by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(item.id) { scale = 1f; offset = Offset.Zero }

    // Feature request #8: `remember(item.id)` — not hoisted any higher, so
    // this naturally resets to unrevealed once the pager scrolls this post
    // far enough away that Compose disposes its page and back again later
    // (a fresh composition), matching the spec ("unblurs...until the user
    // scrolls off and on it again") without needing to hand-roll any
    // "did we scroll away" detection of our own.
    var nsfwRevealed by remember(item.id) { mutableStateOf(false) }
    // Locked: the account's Bluesky settings don't allow this post (adult
    // content off, or its label set to Hide) — it can't be revealed here.
    val nsfwLocked = com.mediaviewer.util.AdultContentPolicy.locked(item)
    val nsfwBlurred = item.nsfwBlurred(hateFunBlurNsfw) && !item.isBlocked && (!nsfwRevealed || nsfwLocked)

    var menuCenter    by remember { mutableStateOf<Offset?>(null) }
    var hoveredAction by remember { mutableStateOf<QuickAction?>(null) }

    // Video controls (Phase 3 "video player UI" item): this state is hoisted
    // up out of VideoPlayer because the glass controls bar needs to render
    // *outside* the recorded backdrop Box below (same reason QuickActionMenu
    // lives outside it, see the comment on that composable) — a LiquidGlassSurface
    // that reads `backdrop` while itself being drawn as part of what `backdrop`
    // is currently recording is a layer drawing itself mid-recording, which
    // Compose throws on. VideoPlayer keeps owning the actual ExoPlayer/AndroidView
    // (those pixels DO need to be inside the recorded box, since the glass
    // "reflection" should include whatever the video is showing) and just
    // reports state up through these.
    var videoPlayerRef       by remember(item.id) { mutableStateOf<VideoController?>(null) }
    var videoControlsVisible by remember(item.id) { mutableStateOf(false) }
    var videoIsPlaying       by remember(item.id) { mutableStateOf(true) }
    var videoPositionMs      by remember(item.id) { mutableStateOf(0L) }
    var videoDurationMs      by remember(item.id) { mutableStateOf(0L) }
    var videoIsSeeking       by remember(item.id) { mutableStateOf(false) }
    var videoSeekPreviewMs   by remember(item.id) { mutableStateOf(0L) }
    var videoBoundsOrigin    by remember(item.id) { mutableStateOf(Offset.Zero) }
    var videoBoundsSize      by remember(item.id) { mutableStateOf(IntSize.Zero) }
    // Root-relative origin of this PostContent's own outer Box — the reference
    // frame the video controls bar (and, if added later, anything else that
    // needs to sit outside the recorded box but aligned to something inside
    // it) converts root-space coordinates back into local placement offsets with.
    var postBoxRootOrigin    by remember { mutableStateOf(Offset.Zero) }
    // …and of the box the picture itself is laid out in.
    var mediaOrigin          by remember { mutableStateOf(Offset.Zero) }
    // The top of the bottom bubbles (the text bubble, or the interaction bar
    // when there's none), in the root: a video's seek bar never goes below
    // the interaction bar, and while it's over the text bubble they both
    // slide away.
    var bottomUiTopRoot      by remember(item.id) { mutableStateOf<Float?>(null) }
    var interactionTopRoot   by remember(item.id) { mutableStateOf<Float?>(null) }
    // Liking: one 3D heart spins up out of the like button, or (bigger)
    // out of the spot that was double-tapped. Positions are in this post's
    // own box.
    val likeBursts = remember { mutableStateListOf<LikeBurst>() }
    var likeButtonCenterRoot by remember { mutableStateOf<Offset?>(null) }
    // A double tap (big) always plays it, liked already or not; the like
    // button only when it's actually liking.
    fun burstAt(at: Offset, big: Boolean) {
        if (reducedAnimations || com.mediaviewer.util.UiToggles.likeAnimation == com.mediaviewer.util.UiToggles.LikeAnimation.NONE) return
        if (!big && (appMode != AppMode.BLUESKY || item.isLiked)) return
        if (likeBursts.size > 12) likeBursts.removeAt(0)
        likeBursts.add(LikeBurst(com.mediaviewer.platform.currentTimeMillis() * 16 + likeBursts.size, at, big))
    }
    // A like from the keyboard (L / Space): just like tapping the heart
    // button — its heart comes out of the button.
    val seenKeyLikes = remember { intArrayOf(FeedKeys.likes) }
    LaunchedEffect(FeedKeys.likes) {
        if (FeedKeys.likes == seenKeyLikes[0]) return@LaunchedEffect
        seenKeyLikes[0] = FeedKeys.likes
        if (!isCurrent) return@LaunchedEffect
        likeButtonCenterRoot?.let { burstAt(it - postBoxRootOrigin, big = false) }
        onToggleLike()
    }

    // Items 5-8: the "More" menu's own state, hoisted up here (out of
    // ActionRow) for the same reason as the indicator pill's Next/Previous
    // buttons above — it needs to render as a sibling of the recorded box,
    // anchored to the action bar's own root-relative bounds, rather than as
    // a Popup (a Popup opens its own separate Android window, whose
    // positionInRoot() is relative to THAT window, not this one — which is
    // exactly why its live blur backdrop never lined up correctly; see
    // MoreBubbleMenu's own doc comment).
    var moreMenuExpanded by remember(item.id) { mutableStateOf(false) }
    var repostMenuExpanded by remember(item.id) { mutableStateOf(false) }
    var repostButtonOrigin by remember(item.id) { mutableStateOf<Offset?>(null) }
    var repostButtonSize by remember(item.id) { mutableStateOf(IntSize.Zero) }
    // v3: where the text bar starts, which the More bubbles stand on.
    var textBarTop       by remember(item.id) { mutableFloatStateOf(0f) }
    var actionBarOrigin  by remember(item.id) { mutableStateOf<Offset?>(null) }
    var actionBarSize    by remember(item.id) { mutableStateOf(IntSize.Zero) }
    // The More button's own bounds: the More bubbles stand right on it.
    var moreButtonOrigin by remember(item.id) { mutableStateOf<Offset?>(null) }
    var moreButtonSize   by remember(item.id) { mutableStateOf(IntSize.Zero) }

    // What's laid out by those goes by where they are in the post, which stays
    // the same as it slides in and out. (By where they are on the screen, the
    // whole post was composed again on every frame of a swipe.)
    val boxTop by remember { derivedStateOf { postBoxRootOrigin.y } }
    val videoInBox by remember(item.id) { derivedStateOf { videoBoundsOrigin - postBoxRootOrigin } }
    val moreInBox by remember(item.id) { derivedStateOf { moreButtonOrigin?.minus(postBoxRootOrigin) } }
    val repostInBox by remember(item.id) { derivedStateOf { repostButtonOrigin?.minus(postBoxRootOrigin) } }
    val barInBox by remember(item.id) { derivedStateOf { actionBarOrigin?.minus(postBoxRootOrigin) } }

    // ── Multi-image posts: every image at once as a grid, tap one to zoom
    // it to full screen (then swipe between them / pick from the selector
    // row above the interaction bar). ──
    val isImageGrid = !item.isVideo && !item.isTextOnly && item.mediaGroup.size >= 2
    // The author has blocked the signed-in user (see MediaItem.authorBlocksViewer).
    val authorBlocksViewer = appMode == AppMode.BLUESKY &&
        (item.authorBlocksViewer || com.mediaviewer.util.BlockedAccounts.isBlockedBy(item.author.did))
    // Non-null while the fullscreen viewer is open (or animating in/out).
    var viewerIndex by remember(item.id) { mutableStateOf<Int?>(null) }
    var viewerClosing by remember(item.id) { mutableStateOf(false) }
    // 0 = the image sits in its grid tile, 1 = fullscreen.
    val viewerAnim = remember(item.id) { Animatable(0f) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { item.mediaGroup.size.coerceAtLeast(1) })
    // Each grid tile's on-screen bounds (root coordinates) — where the zoom starts/ends.
    val tileRects = remember(item.id) { mutableStateMapOf<Int, Rect>() }
    // Each image's width/height, learned as it loads (or from the post).
    val imageAspects = remember(item.id) { mutableStateMapOf<Int, Float>() }
    // The text bubble above the interaction bar: compact, or grown upward
    // to show the whole text.
    var textBubbleExpanded by remember(item.id) { mutableStateOf(false) }
    val postScope = rememberCoroutineScope()
    val viewerSpringIn = spring<Float>(dampingRatio = 0.8f, stiffness = 280f)
    val viewerSpringOut = spring<Float>(dampingRatio = 0.92f, stiffness = 380f)

    fun openViewer(index: Int) {
        if (viewerIndex != null || item.mediaGroup.isEmpty()) return
        val i = index.coerceIn(0, item.mediaGroup.size - 1)
        haptic(context)
        viewerIndex = i
        viewerClosing = false
        textBubbleExpanded = false
        postScope.launch {
            pagerState.scrollToPage(i)
            onSetSubImageIndex(i)
            viewerAnim.snapTo(0f)
            if (reducedAnimations) viewerAnim.snapTo(1f) else viewerAnim.animateTo(1f, viewerSpringIn)
        }
    }

    fun closeViewer() {
        if (viewerIndex == null || viewerClosing) return
        viewerClosing = true
        scale = 1f; offset = Offset.Zero
        postScope.launch {
            if (reducedAnimations) viewerAnim.snapTo(0f) else viewerAnim.animateTo(0f, viewerSpringOut)
            viewerIndex = null
            viewerClosing = false
        }
    }

    // Back closes the fullscreen image first.
    com.mediaviewer.ui.compat.BackHandler(enabled = viewerIndex != null) { closeViewer() }
    // The keyboard (see FeedKeys): ↑ / W open a multi-image post's pictures,
    // ← → / A D step through them while one is open, S / ↓ close it again.
    // With none open, ← → go to the next / previous post instead.
    if (isCurrent) {
        val keyCount = if (item.isVideo || item.isTextOnly) 1 else item.mediaGroup.size
        SideEffect {
            FeedKeys.imagePage = pagerState.currentPage; FeedKeys.imageCount = keyCount
            FeedKeys.imageGrid = isImageGrid
            FeedKeys.viewerOpen = isImageGrid && viewerIndex != null && !viewerClosing
        }
        val seenSteps = remember { intArrayOf(FeedKeys.imageSteps) }
        LaunchedEffect(FeedKeys.imageSteps) {
            if (FeedKeys.imageSteps == seenSteps[0]) return@LaunchedEffect
            seenSteps[0] = FeedKeys.imageSteps
            if (!isImageGrid || viewerIndex == null) return@LaunchedEffect
            val target = (pagerState.currentPage + FeedKeys.imageStepDir).coerceIn(0, (keyCount - 1).coerceAtLeast(0))
            FeedKeys.imagePage = target
            postScope.launch { pagerState.animateScrollToPage(target) }
        }
        val seenOpens = remember { intArrayOf(FeedKeys.viewerOpenAsks) }
        LaunchedEffect(FeedKeys.viewerOpenAsks) {
            if (FeedKeys.viewerOpenAsks == seenOpens[0]) return@LaunchedEffect
            seenOpens[0] = FeedKeys.viewerOpenAsks
            // (Back on the picture it was last left on.)
            if (isImageGrid && viewerIndex == null) openViewer(getSubImageIndex())
        }
        val seenCloses = remember { intArrayOf(FeedKeys.viewerClose) }
        LaunchedEffect(FeedKeys.viewerClose) {
            if (FeedKeys.viewerClose == seenCloses[0]) return@LaunchedEffect
            seenCloses[0] = FeedKeys.viewerClose
            if (isImageGrid) closeViewer()
        }
    }
    LaunchedEffect(pagerState, item.id) {
        snapshotFlow { pagerState.currentPage }.collect { page -> if (viewerIndex != null) onSetSubImageIndex(page) }
    }

    // Big Update #1: sampled average color of the current post's media — feeds
    // the liquid-glass panels so their tint/"reflection" shifts with whatever
    // is on screen, per post.
    val glassBackdropUrl = item.thumbUrl.ifBlank { item.mediaUrl }
    // Text-only posts have no media to take a color from: they wear the
    // uploader's own profile color (banner/avatar blend) instead.
    // (v3: every post does, so a person is the same color everywhere.)
    val authorTint = if (liquidGlass && (item.isTextOnly || com.mediaviewer.util.UiToggles.v3Ui) && item.author.did.isNotBlank())
        rememberAuthorProfileTint(item.author.did, item.author.avatarUrl) else null
    val dominantColor = authorTint ?: if (liquidGlass) rememberDominantColor(glassBackdropUrl) else Color.White

    // Big Update #4: a single shared layer this post re-records every frame
    // with its actual rendered pixels (background gradient + media + quick
    // action menu) — never a separate static picture — so every glass panel
    // on this post can sample a live, real-time backdrop of whatever is
    // really behind it, the same way real glass would.
    val backdropLayer = rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    // Remembered (not rebuilt every recomposition) so its identity is stable — it's
    // reported upward via onBackdropChanged so overlays living outside the pager
    // (Share, Add To) can reflect this same post, and a stable identity keeps that
    // reporting from looping back into new recompositions of its own.
    val glassBackdrop = remember(liquidGlass, backdropLayer) {
        if (liquidGlass) GlassBackdrop(backdropLayer) { backdropOrigin } else null
    }
    // Big Update #10: report this post's live backdrop + dominant color upward so
    // the Share and Add To overlays — which live above the whole pager, not inside
    // it — can show the same real-time reflection the in-post glass panels do.
    // (Only the post being shown: while one slides away, the two of them each
    // reporting their own color took turns, and the whole app was put together
    // again on every frame of a swipe.)
    if (isCurrent) SideEffect { onBackdropChanged(glassBackdrop, dominantColor) }

    // Phase 4 — on-device translation: fires when this post first appears with
    // translation on, and re-fires if the user flips the setting on for a post
    // already on screen, or changes their preferred target language. Skips
    // outright if there's already a cached result for this exact target
    // language (see translationState's targetLangTag) — including a cached
    // "nothing to translate" (Skipped/IDLE) result, so a post that's already
    // in the target language doesn't get re-checked every time it's revisited.
    // (Not one that's only put together ahead.)
    LaunchedEffect(item.id, translationEnabled, translationTargetLang, item.text, isCurrent) {
        if (!translationEnabled || item.text.isBlank() || !isCurrent) return@LaunchedEffect
        val cached = translationState
        if (cached != null && cached.targetLangTag == translationTargetLang) return@LaunchedEffect
        onSetTranslationState(TranslationState(status = TranslationStatus.TRANSLATING, targetLangTag = translationTargetLang))
        when (val outcome = com.mediaviewer.util.TranslationManager.translate(item.text, translationTargetLang)) {
            is com.mediaviewer.util.TranslationManager.Outcome.Success -> {
                onSetTranslationState(
                    TranslationState(
                        status = TranslationStatus.DONE,
                        translatedText = outcome.translatedText,
                        sourceLangLabel = outcome.sourceLanguageDisplayName,
                        targetLangLabel = com.mediaviewer.util.TranslationManager.displayNameFor(translationTargetLang),
                        targetLangTag = translationTargetLang,
                        showingTranslated = true
                    )
                )
                // (No haptic when a translation finishes any more.)
            }
            is com.mediaviewer.util.TranslationManager.Outcome.Skipped,
            is com.mediaviewer.util.TranslationManager.Outcome.Failure ->
                onSetTranslationState(TranslationState(status = TranslationStatus.IDLE, targetLangTag = translationTargetLang))
        }
    }

    // v3: the post is laid out from the camera down (see TIMELINE_BAR).
    val mediaTop = if (com.mediaviewer.util.UiToggles.v3Ui && !landscape) rememberTopCutoutClearance() else 0.dp
    val mediaTopPx = with(LocalDensity.current) { mediaTop.toPx() }
    fun mediaMiddle() = Offset(containerSize.width / 2f, (containerSize.height + mediaTopPx) / 2f)
    fun clampOffset(raw: Offset, s: Float): Offset {
        if (s <= 1.001f || containerSize == IntSize.Zero) return Offset.Zero
        val maxX = containerSize.width  * (s - 1f) / 2f
        val maxY = containerSize.height * (s - 1f) / 2f
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    // Bug fix: AuthorRow's text pill is a sibling of the box below (not a
    // descendant of it) and draws on top via its own zIndex — so a touch that
    // starts on the pill hit-tests exclusively to the pill and the outer
    // gesture below never sees it at all, regardless of what the pill does or
    // doesn't consume. The pill's own gesture only understood vertical drags
    // (expand/collapse), so a horizontal swipe that started there used to just
    // go nowhere — not blocked on purpose, just never handled by anything.
    // Both the outer gesture and AuthorRow now call this same resolver so a
    // swipe does the same thing (cycle sub-images, then fall through to next/
    // previous post) no matter where on the post it starts.
    val handleHorizontalSwipe: (Float) -> Unit = { totalDx ->
        // Multi-image posts show every image at once now (grid), so a swipe
        // always moves to the next/previous post; inside the fullscreen
        // viewer the pager itself takes horizontal swipes.
        if (totalDx < 0) onSwipeLeft() else onSwipeRight()
    }

    // Phase 4 — "Tapping the indicator or the translated text toggles original
    // <-> translated": only meaningful once a translation has actually finished
    // (no-op while still translating, or if translation was skipped/never ran).
    val onToggleTranslationView: () -> Unit = {
        val cur = translationState
        if (cur != null && cur.status == TranslationStatus.DONE) {
            onSetTranslationState(cur.copy(showingTranslated = !cur.showingTranslated))
        }
    }

    // (A tick when a pinch on the bar locks onto the standard size.)
    val barSnapTap = rememberHapticTap()
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { postBoxRootOrigin = it.positionInRoot() }
            .landscapeBarPinch(landscape, item.id, onSnap = { barSnapTap() }) {
                // The interaction bar, in this box's coordinates.
                actionBarOrigin?.takeIf { actionBarSize != IntSize.Zero }?.let { o ->
                    androidx.compose.ui.geometry.Rect(o - postBoxRootOrigin, actionBarSize.toSize())
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { containerSize = it }
                .then(if (liquidGlass) Modifier.onGloballyPositioned { backdropOrigin = it.positionInRoot() } else Modifier)
                .then(
                    // Re-record this frame's real pixels into the shared layer,
                    // then draw them to the actual screen as normal.
                    if (liquidGlass) Modifier.recordBackdrop(backdropLayer) else Modifier
                )
                .pointerInput(item.id) {
                    var lastTapMs = 0L
                    var lastTapPos: Offset? = null
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downTime = com.mediaviewer.platform.currentTimeMillis()
                        val prevPos = lastTapPos
                        val isNearLastTap = prevPos != null && run {
                            val ddx = downPos.x - prevPos.x; val ddy = downPos.y - prevPos.y
                            kotlin.math.sqrt(ddx * ddx + ddy * ddy) < 60.dp.toPx()
                        }
                        // Interactions-while-zoomed item: double-tap now fires
                        // regardless of zoom level, same as unzoomed — it already
                        // decides purely from tap timing/proximity at the down
                        // event, before any drag could happen, so there's no new
                        // risk of misfiring mid-pan by dropping the scale check here.
                        if (downTime - lastTapMs < 280L && isNearLastTap) {
                            down.consume(); lastTapMs = 0L; lastTapPos = null
                            // Double-tap and drag (like Firefox / Maps): the
                            // second touch held and dragged zooms around where
                            // it landed — down zooms in, up zooms out. Only a
                            // double-tap that's let go without dragging likes
                            // the post, so zooming never likes by accident.
                            val zoomable = !item.isTextOnly && !(isImageGrid && viewerIndex == null)
                            if (!zoomable) { burstAt(downPos, big = true); onDoubleTap(); return@awaitEachGesture }
                            val slop = 12.dp.toPx()
                            val perDoubling = 160.dp.toPx()
                            val startScale = scale
                            var totalDy = 0f
                            var zooming = false
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Main)
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                                if (!ch.pressed || ev.changes.none { it.pressed }) break
                                if (ev.changes.count { it.pressed } > 1) { zooming = true; break }
                                totalDy += ch.positionChange().y
                                if (!zooming && abs(totalDy) > slop) zooming = true
                                if (zooming) {
                                    val oldScale = scale
                                    val newScale = (startScale * kotlin.math.exp(totalDy / perDoubling)).coerceIn(1f, 8f)
                                    scale = newScale
                                    offset = if (newScale > 1.02f) {
                                        val containerCenter = mediaMiddle()
                                        val ratio = if (oldScale != 0f) newScale / oldScale else 1f
                                        clampOffset(offset * ratio + (downPos - containerCenter) * (1f - ratio), newScale)
                                    } else Offset.Zero
                                }
                                ch.consume()
                            }
                            if (!zooming) { burstAt(downPos, big = true); onDoubleTap() }
                            else if (scale <= 1.02f) { scale = 1f; offset = Offset.Zero }
                            return@awaitEachGesture
                        }
                        lastTapMs = downTime
                        lastTapPos = downPos

                        var dx = 0f; var dy = 0f
                        // Interactions-while-zoomed item: dx/dy above only
                        // accumulate in the unzoomed branch below (they're used
                        // for swipe-threshold detection, which stays disabled
                        // while zoomed — panning shouldn't also trigger a page
                        // swipe). stillDx/stillDy accumulate in BOTH branches
                        // instead, purely to answer "has this finger actually
                        // moved," so the long-press-for-quick-shortcuts gate
                        // below can work the same way whether zoomed or not,
                        // rather than being blanket-disabled by zoom level.
                        var stillDx = 0f; var stillDy = 0f
                        // The wheel only opens for a finger held still: once it
                        // has strayed past the touch slop from where it went
                        // down (measured from its actual position, so a drag
                        // something else consumed, or one that wandered back,
                        // still counts), this touch never opens the wheel.
                        var strayed = false
                        var menuOpen = false; var longPressFired = false
                        var prevPinchDist = -1f; var prevCentroid = downPos
                        var pointerCountEverTwo = false
                        var gridArmDist = -1f; var gridArmed = false
                        // Phase 4 — "3-finger pinch out hides UI, reverse shows it
                        // again": start3Dist is fixed at the first 3-finger reading
                        // for this gesture (unlike prevPinchDist above, which
                        // updates every frame for continuous 2-finger zoom) — this
                        // is a one-shot threshold crossing, not a continuous
                        // gesture, so it's compared against where the fingers
                        // started, not frame-to-frame.
                        var start3Dist = -1f
                        var ui3Fired = false
                        // Item 4 fix: once the 3-finger UI-hide gesture has
                        // engaged, it's possible for a finger to lift back down
                        // to 2 while the rest are still releasing — without this
                        // flag, that transient 2-finger reading could satisfy the
                        // pinch-to-grid distance check below using gridArmDist/
                        // prevPinchDist state left over from earlier in the same
                        // gesture, accidentally opening the grid right after
                        // hiding the UI. Once true, the 2-finger branch below is
                        // fully disabled for the rest of this gesture.
                        var threeFingerEngaged = false
                        // Item 6: once a sibling composable (e.g. the text
                        // bubble's own swipe-to-expand gesture) consumes this
                        // pointer, this outer gesture stops tracking it —
                        // no page swipe, no long-press menu — for the rest
                        // of this touch.
                        var externallyClaimed = false
                        // In the full-screen image viewer the picture pager
                        // takes sideways drags; a mostly-downward one (even if
                        // the pager started on it) still closes the viewer.
                        var viewerDx = 0f; var viewerDy = 0f

                        while (true) {
                            val elapsed = com.mediaviewer.platform.currentTimeMillis() - downTime
                            if (!menuOpen && !longPressFired && !pointerCountEverTwo && !externallyClaimed && !strayed &&
                                elapsed >= 450L && abs(stillDx) < 28f && abs(stillDy) < 28f) {
                                longPressFired = true; haptic(context)
                                menuCenter = downPos; menuOpen = true
                            }
                            val result = withTimeoutOrNull(16L) { awaitPointerEvent(PointerEventPass.Main) }
                            val event = result ?: continue
                            val pressed = event.changes.filter { it.pressed }

                            if (pressed.isEmpty()) {
                                if (menuOpen) {
                                    haptic(context)
                                    when (hoveredAction) {
                                        QuickAction.TOP          -> if (appMode == AppMode.BLUESKY) onToggleLike()     else onE621Vote(1)
                                        QuickAction.BOTTOM       -> if (appMode == AppMode.BLUESKY) onDownload()       else onE621Vote(-1)
                                        QuickAction.LEFT         -> if (appMode == AppMode.BLUESKY) onToggleBookmark() else onDownload()
                                        QuickAction.RIGHT        -> if (appMode == AppMode.BLUESKY) onToggleRepost()   else onToggleBookmark()
                                        QuickAction.TOP_RIGHT    -> if (appMode == AppMode.BLUESKY) onSendPost()
                                        QuickAction.BOTTOM_RIGHT -> if (appMode == AppMode.BLUESKY) onQuoteRepost()
                                        // Your own post: Edit (as in the More menu) where
                                        // everyone else's has Block.
                                        QuickAction.BOTTOM_LEFT  -> if (appMode == AppMode.BLUESKY) {
                                            if (!isOwnPost) onBlockAccount()
                                            else if (com.mediaviewer.util.Supporter.active) LocalOverlays.editWarningOpen = true
                                            else com.mediaviewer.util.Supporter.openPage()
                                        }
                                        QuickAction.TOP_LEFT     -> if (appMode == AppMode.BLUESKY) onDownloadGif()
                                        null -> {}
                                    }
                                    menuCenter = null; hoveredAction = null
                                } else if (scale <= 1.05f && externallyClaimed && viewerIndex != null) {
                                    if (viewerDy > 64f && viewerDy > abs(viewerDx) * 1.5f) closeViewer()
                                } else if (scale <= 1.05f && !externallyClaimed) {
                                    // (Up and down win a near-diagonal swipe: the comments
                                    // and closing a picture were too easy to miss.)
                                    when {
                                        abs(dy) > 64f && abs(dy) >= abs(dx) * 0.9f ->
                                            if (dy < 0) onSwipeUp()
                                            else if (viewerIndex != null) closeViewer()
                                            else onSwipeDown()
                                        abs(dx) > 80f && abs(dx) > abs(dy) * 1.1f -> handleHorizontalSwipe(dx)
                                    }
                                }
                                if (scale <= 1.02f) { scale = 1f; offset = Offset.Zero }
                                break
                            }
                            if (pressed.size >= 3) {
                                // Phase 4 — 3-finger pinch to hide/show UI. Takes
                                // priority over the 2-finger pinch-to-grid/zoom
                                // handling below (a third finger touching down
                                // mid-2-finger-pinch just upgrades it to this
                                // instead). One-shot: fires at most once per
                                // gesture, comparing the current average spread
                                // against the spread when the third finger first
                                // touched down, not frame-to-frame.
                                pointerCountEverTwo = true; menuOpen = false; menuCenter = null; hoveredAction = null
                                prevPinchDist = -1f
                                threeFingerEngaged = true; gridArmed = false
                                val q1 = pressed[0].position; val q2 = pressed[1].position; val q3 = pressed[2].position
                                val centroid3 = Offset((q1.x + q2.x + q3.x) / 3f, (q1.y + q2.y + q3.y) / 3f)
                                val avgDist3 = ((q1 - centroid3).getDistance() + (q2 - centroid3).getDistance() + (q3 - centroid3).getDistance()) / 3f
                                if (start3Dist < 0f) {
                                    start3Dist = avgDist3
                                } else if (!ui3Fired) {
                                    val ratio = avgDist3 / start3Dist
                                    if (ratio > 1.35f) {
                                        ui3Fired = true; haptic(context); onSetUiHidden(true)
                                    } else if (ratio < 0.7f) {
                                        ui3Fired = true; haptic(context); onSetUiHidden(false)
                                    }
                                }
                                pressed.forEach { it.consume() }
                            } else if (pressed.size == 2) {
                                if (!threeFingerEngaged) {
                                    pointerCountEverTwo = true; menuOpen = false; menuCenter = null; hoveredAction = null
                                    val p1 = pressed[0].position; val p2 = pressed[1].position
                                    val dist = (p1 - p2).getDistance(); val centroid = (p1 + p2) / 2f
                                    if (gridArmDist < 0f) { gridArmDist = dist; gridArmed = scale <= 1.01f }
                                    if (prevPinchDist > 0f) {
                                        val rawNew = scale * dist / prevPinchDist
                                        if (gridArmed && dist < gridArmDist * 0.7f) {
                                            scale = 1f; offset = Offset.Zero
                                            // In the fullscreen image viewer, pinching in
                                            // zooms back out to the grid instead.
                                            if (viewerIndex != null) closeViewer() else onPinchToGrid()
                                            break
                                        }
                                        // Item 3 fix: a text-only post has no image/video to
                                        // magnify — letting scale/offset change anyway used to
                                        // leave it stuck zoomed in with no visible content to pan,
                                        // which permanently routed every single-finger drag into
                                        // the "pan while zoomed" branch further down instead of
                                        // the normal swipe-to-next-post handling, making the post
                                        // look frozen (couldn't scroll in any direction). Pinch-to-
                                        // grid detection above still works on text posts — only
                                        // the magnification itself is disabled.
                                        if (!item.isTextOnly && !(isImageGrid && viewerIndex == null)) {
                                            val oldScale = scale
                                            val newScale = rawNew.coerceIn(1f, 8f)
                                            scale = newScale
                                            // Bug fix (item 10): this used to just add the pinch
                                            // centroid's frame-to-frame movement to `offset` — a
                                            // pure "follow the fingers" pan. It never corrected for
                                            // the fact that graphicsLayer scales around the
                                            // component's own center by default, so growth from
                                            // any change in `scale` always visually expanded
                                            // outward from dead center regardless of where the
                                            // pinch actually was or where the user had since
                                            // panned to. The `ratio`/`containerCenter` terms below
                                            // solve for the translation that keeps the point
                                            // currently under the fingers (`centroid`) fixed on
                                            // screen as scale changes from oldScale to newScale —
                                            // on top of the existing finger-follow pan, which still
                                            // handles panning while scale itself stays constant.
                                            offset = if (newScale > 1.02f) {
                                                val containerCenter = mediaMiddle()
                                                val ratio = if (oldScale != 0f) newScale / oldScale else 1f
                                                val pivotCorrected = offset * ratio + (centroid - containerCenter) * (1f - ratio)
                                                clampOffset(pivotCorrected + (centroid - prevCentroid), newScale)
                                            } else Offset.Zero
                                        }
                                    }
                                    prevPinchDist = dist; prevCentroid = centroid
                                }
                                pressed.forEach { it.consume() }
                            } else {
                                prevPinchDist = -1f
                                val ch = pressed[0]; val delta = ch.positionChange()
                                if (!strayed && (ch.position - downPos).getDistance() > viewConfiguration.touchSlop) strayed = true
                                if (menuOpen) { hoveredAction = getHoveredAction(ch.position, menuCenter!!); ch.consume() }
                                else if (scale > 1.05f) {
                                    stillDx += delta.x; stillDy += delta.y
                                    offset = clampOffset(offset + delta, scale); ch.consume()
                                }
                                else if (ch.isConsumed) {
                                    externallyClaimed = true
                                    val moved = ch.position - ch.previousPosition
                                    viewerDx += moved.x; viewerDy += moved.y
                                }
                                else {
                                    dx += delta.x; dy += delta.y
                                    stillDx += delta.x; stillDy += delta.y
                                    if (abs(dx) > viewConfiguration.touchSlop || abs(dy) > viewConfiguration.touchSlop) longPressFired = true
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            // The post's background: its own color, dimmed, under the stars.
            if (liquidGlass) SpaceSky(dominantColor, Modifier.matchParentSize())
            Box(Modifier.fillMaxSize().padding(top = mediaTop).onGloballyPositioned { mediaOrigin = it.positionInRoot() }, contentAlignment = Alignment.Center) {
            val mediaModifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            }.let { if (item.isBlocked || nsfwBlurred) it.blur(90.dp) else it }
            if (item.quoted != null) {
                // A quote repost: the quoted post as a bubble of its own in the
                // middle (its author above its picture / video or words); the
                // quoter's words are the text bubble below, and the quoter is
                // the author up top. Tapping it opens the quoted post in front.
                Box(contentAlignment = Alignment.Center) {
                    QuotedPostCard(
                        card = Modifier.flightPart(item.id, words = true, corner = 12.dp),
                        quoted = item.quoted, tint = dominantColor, blurred = item.isBlocked || nsfwBlurred,
                        onOpen = { if (item.quoted.uri.isNotBlank() && menuCenter == null) LocalOverlays.openQuotedPostUri = item.quoted.uri }
                    )
                }
            } else if (item.isTextOnly) {
                // Big Update #3: text-only posts get a liquid-glass card shaped
                // like a piece of media, centered where an image would sit.
                val poll = item.isPoll && PollFormat.parse(item.text) != null
                val card = Modifier.flightPart(item.id, words = true, corner = 12.dp, fill = if (poll) v3Bar(dominantColor) else v3Fill(dominantColor))
                Box(contentAlignment = Alignment.Center) {
                    if (poll) {
                        // A Stellar poll: tappable answers with live percentages.
                        PollCard(item, dominantColor, liquidGlass, card = card)
                    } else TextOnlyPostCard(
                        item.text, dominantColor, translationState, onToggleTranslationView,
                        emojiImageUrl = item.textshotImageUrl, emojiAspectRatio = item.aspectRatio,
                        facets = item.facets, card = card
                    )
                }
            } else if (item.isVideo && item.videoPlaylistUrl != null) {
                // (The grid's picture of it stays until this one has something to show.)
                var videoShown by remember(item.id) { mutableStateOf(false) }
                VideoPlayer(
                    item.videoPlaylistUrl, Modifier.flightPart(item.id, still = true, aspect = item.aspectRatio, ready = { videoShown }).then(mediaModifier),
                    aspect = item.aspectRatio, onShown = { videoShown = true },
                    controlsVisible = videoControlsVisible,
                    // Item 11 follow-up: was gated at `scale > 1.05f`, which
                    // let a small window of zoom (1.0–1.05) through where the
                    // controls were still visible but already stale/
                    // mispositioned (the exact bug this item exists to fix)
                    // before finally snapping hidden. Tightened to
                    // `VIDEO_UI_ZOOM_EPSILON` (effectively "any zoom at all")
                    // so the hide and the tap-to-pause switchover both kick
                    // in together, right at the start of a pinch.
                    onToggleControls = {
                        // (Letting go of the shortcuts wheel isn't a tap.)
                        if (menuCenter != null) Unit
                        else if (scale > VIDEO_UI_ZOOM_EPSILON) {
                            videoPlayerRef?.let { p -> if (p.isPlaying) p.pause() else p.play() }
                        } else {
                            videoControlsVisible = !videoControlsVisible
                        }
                    },
                    isBlocked = item.isBlocked,
                    thumbUrl = item.thumbUrl,
                    onPlayerReady = { videoPlayerRef = it },
                    onPlaybackState = { playing, pos, dur -> videoIsPlaying = playing; videoPositionMs = pos; videoDurationMs = dur },
                    onBoundsChanged = { origin, size -> videoBoundsOrigin = origin; videoBoundsSize = size },
                    externallyPaused = externallyPaused
                )
            } else if (isImageGrid) OnItsOwn {
                val gridBlurred = item.isBlocked || nsfwBlurred
                val progress = viewerAnim.value
                val openIdx = viewerIndex
                // The image that flies between its tile and full screen: the
                // one tapped while opening, whichever is showing while closing.
                val flyPage = if (viewerClosing || openIdx == null) pagerState.currentPage else openIdx
                val outline = rememberAuthorProfileTint(item.author.did, item.author.avatarUrl)
                MultiImageGrid(
                    postId = item.id,
                    images = item.mediaGroup,
                    outline = outline,
                    blurred = gridBlurred,
                    // The rest of the grid fades away as the picked image
                    // flies up to full screen (and back as it returns).
                    alpha = if (openIdx == null) 1f else (1f - progress).coerceIn(0f, 1f),
                    hiddenIndex = if (openIdx == null) null else minOf(flyPage, 8),
                    onTileBounds = { i, r -> if (tileRects[i] != r) tileRects[i] = r },
                    onAspect = { i, a -> if (!imageAspects.containsKey(i)) imageAspects[i] = a },
                    onTap = { i -> if (menuCenter == null && !gridBlurred) openViewer(i) }
                )
                if (openIdx != null) {
                    val tile = tileRects[minOf(flyPage, 8)]
                    MultiImageViewer(
                        images = item.mediaGroup,
                        pagerState = pagerState,
                        flyPage = flyPage,
                        progress = progress,
                        // The uncropped pager takes over once the zoom has
                        // fully come to rest (the spring may overshoot a hair).
                        settled = !viewerClosing && !viewerAnim.isRunning && progress >= 0.99f,
                        fromRect = tile?.translate(-mediaOrigin),
                        aspectFor = { i -> imageAspects[i] ?: item.mediaGroup.getOrNull(i)?.aspectRatio },
                        zoomScale = scale,
                        zoomOffset = offset,
                        interactive = !viewerClosing,
                        onAspect = { i, a -> if (imageAspects[i] != a) imageAspects[i] = a },
                        onTap = { closeViewer() },
                        onOverscrollNext = onSwipeLeft,
                        onOverscrollPrev = onSwipeRight
                    )
                }
            } else {
                // Item 3: sub-image switches animate with the same slide+fade the
                // outer post-to-post transition uses, instead of an instant cut.
                var loaded by remember(item.id) { mutableStateOf(false) }
                // (A picture whose shape the post doesn't say has the one it loads with.)
                var ownAspect by remember(item.id) { mutableStateOf<Float?>(null) }
                AnimatedContent(
                    modifier = Modifier.flightPart(
                        item.id, aspect = ownAspect ?: item.mediaGroup.getOrNull(subImageIndex)?.aspectRatio ?: item.aspectRatio, ready = { loaded }
                    ),
                    targetState = subImageIndex,
                    transitionSpec = {
                        if (reducedAnimations) EnterTransition.None togetherWith ExitTransition.None
                        else {
                            val dir = if (targetState > initialState) 1 else -1
                            slideInHorizontally(SWIPE_ANIM) { it * dir } togetherWith
                            slideOutHorizontally(SWIPE_ANIM) { -it * dir }
                        }
                    },
                    label = "subImage"
                ) { idx ->
                    val currentImage = item.mediaGroup.getOrNull(idx)
                    val displayThumb = currentImage?.thumbUrl ?: item.thumbUrl
                    val displayFull  = currentImage?.mediaUrl ?: item.mediaUrl
                    val displayAlt   = currentImage?.altText ?: item.altText
                    Box(Modifier.fillMaxSize().then(swipeFade(!reducedAnimations)), contentAlignment = Alignment.Center) {
                        val isGif = displayFull.substringBefore('?').endsWith(".gif", ignoreCase = true)
                        val hasFull = !isGif && displayFull != displayThumb && displayFull.isNotBlank()
                        // The thumbnail only stands in until the full picture
                        // is there: not at all when the full one is already in
                        // memory (preloaded), and gone once it has faded in.
                        // Both used to be decoded and drawn, every frame, for
                        // as long as the post was open.
                        val coilContext = coil3.compose.LocalPlatformContext.current
                        val fullInMemory = remember(displayFull) {
                            hasFull && runCatching {
                                coil3.SingletonImageLoader.get(coilContext).memoryCache?.keys?.any { it.key == displayFull } == true
                            }.getOrDefault(false)
                        }
                        var fullShown by remember(displayFull) { mutableStateOf(fullInMemory) }
                        var fullLoaded by remember(displayFull) { mutableStateOf(false) }
                        LaunchedEffect(fullLoaded) {
                            if (fullLoaded) { kotlinx.coroutines.delay(450); fullShown = true }
                        }
                        if (!hasFull || !fullShown) {
                            val still = displayThumb.ifBlank { displayFull }
                            var stillShown by remember(still) { mutableStateOf(false) }
                            // (v3: never black. The tiny one is square, so it
                            // fills the place the picture will have.)
                            if (com.mediaviewer.util.UiToggles.v3Ui && !stillShown && !fullLoaded) Box(mediaModifier, contentAlignment = Alignment.Center) {
                                TinyPicture(still, Modifier.aspectRatio((ownAspect ?: item.aspectRatio)?.takeIf { it > 0f } ?: 1f))
                            }
                            AsyncImage(model = pictureAt(still), contentDescription = null,
                                contentScale = ContentScale.Fit, modifier = mediaModifier,
                                onSuccess = { st ->
                                    val d = st.result.image
                                    if (d.width > 0 && d.height > 0) ownAspect = d.width.toFloat() / d.height
                                    loaded = true; stillShown = true
                                })
                        }
                        // A GIF (a GIF link no video service has an MP4 of)
                        // moves, looping, over its still.
                        if (isGif) {
                            AnimatedGifImage(displayFull, displayAlt.ifBlank { null }, mediaModifier, ContentScale.Fit)
                        } else if (hasFull) {
                            AsyncImage(
                                model = ImageRequest.Builder(coilContext).data(displayFull).crossfade(true).build(),
                                contentDescription = displayAlt.ifBlank { null },
                                contentScale = ContentScale.Fit, modifier = mediaModifier,
                                onSuccess = { fullLoaded = true; loaded = true }
                            )
                        }
                    }
                }
            }
            }
            // The NSFW notices are the app's, so they're in your own colors.
            val selfTint = rememberSelfTint(null, dominantColor)
            if (item.isBlocked) {
                Text("Blocked", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center))
            } else if (nsfwBlurred && nsfwLocked) {
                // Not allowed by the account's Bluesky settings: says so,
                // with the way to change it (Bluesky's website, opened in
                // the phone's own browser — adult content is turned on
                // outside the app).
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = 32.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "This post has NSFW content. To see posts like this, enable NSFW content in your Bluesky settings.",
                        color = Color.White, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(16.dp))
                            .background(vividAccent(selfTint).copy(alpha = 0.9f))
                            .clickable { com.mediaviewer.ui.compat.openUrl(context, com.mediaviewer.util.AdultContentPolicy.MANAGE_URL) }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text("Open Bluesky Settings", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (nsfwBlurred) {
                // Blurred (Android's NSFW Posts = Blur, or iOS's Bluesky
                // label setting = Warn): Show Post reveals this one, in the
                // post's color (worked out ahead — see FeedView's preload);
                // plain grey for the odd moment it isn't known yet.
                val colorKnown = authorTint != null || !liquidGlass || dominantColor != Color(0xFF2C2C2C)
                val showPostColor = if (colorKnown) vividAccent(dominantColor) else Color(0xFF6E6E6E)
                Box(
                    Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(18.dp))
                        .background(showPostColor.copy(alpha = 0.9f))
                        .clickable { nsfwRevealed = true }
                        .padding(horizontal = 20.dp, vertical = 11.dp)
                ) {
                    Text("Show Post", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // The long-press radial menu is a SIBLING of the recorded box above, not a
        // child of it. It used to be drawn inside that box, but that box re-records
        // its own drawn pixels into backdropLayer every frame (`backdropLayer.record
        // { drawContent() }`) — and the menu's own glass buttons draw FROM that same
        // backdropLayer (via LiquidGlassSurface's `drawLayer(backdrop.layer)`). Drawing
        // a GraphicsLayer while it's in the middle of being recorded is a layer
        // drawing itself, which Compose throws on — that was the long-press crash.
        // Living outside the recorded box (but still sized/positioned identically,
        // since both are plain fillMaxSize with no offset) keeps `menuCenter`'s
        // coordinates valid while no longer feeding back into its own source layer.
        val mc = menuCenter
        if (com.mediaviewer.util.UiToggles.v3Ui) ShortcutsWheel(mc, hoveredAction, appMode, item, dominantColor, isOwnPost, glassBackdrop)
        else if (mc != null) QuickActionMenu(center = mc, hoveredAction = hoveredAction, appMode = appMode, item = item, liquidGlass = liquidGlass, dominantColor = dominantColor, backdrop = glassBackdrop, isOwnPost = isOwnPost)

        // Video controls bar: same crash-avoidance reasoning as QuickActionMenu
        // above — it reads the live `glassBackdrop`, so it has to live outside
        // the recorded box too (see the doc comment on VideoPlayer). Positioned
        // by converting the video's reported root-relative bounds back into this
        // Box's own local coordinate space via `postBoxRootOrigin`.
        // Item 11: also gated on `scale <= 1.05f` — while zoomed in, this bar's
        // position was computed from the video's *unzoomed* on-screen bounds
        // (videoBoundsOrigin/Size, reported by VideoPlayer's own
        // onGloballyPositioned before the zoom graphicsLayer transform is
        // applied to it), so once the video itself was scaled/panned via
        // pinch, this bar just sat at its old, now-wrong position — reading
        // as "the UI breaks and moves off screen". Simplest correct fix:
        // don't show it at all while zoomed (matches the tap-to-pause
        // replacement above), rather than trying to keep a second transform
        // in sync with the first.
        // Item 11 follow-up: same tightened threshold as the tap-to-pause
        // switchover above — was `scale <= 1.05f`, which is why the bar
        // used to visibly slide/glitch off to the side for the first bit of
        // a pinch before finally disappearing (its position is computed
        // from the video's *unzoomed* bounds and doesn't track the zoom
        // transform, so any zoom at all makes it stale). Now it disappears
        // at the very start of a pinch instead of partway through one.
        // (Not gated on videoControlsVisible here: the controls animate in
        // and out themselves — see VideoControlsOverlay.)
        // (Portrait: the bubbles run the whole width under the video.)
        val videoControlsBottom: Float? = if (landscape || !item.isVideo) null else interactionTopRoot?.let { top ->
            minOf(top - boxTop, videoInBox.y + videoBoundsSize.height)
        }
        val seekBarHeightPx = with(LocalDensity.current) { 60.dp.toPx() }
        val seekBarOverBubbles = videoControlsBottom != null && !uiHidden && bottomUiTopRoot?.let {
            val top = it - boxTop
            // (v3: the buttons at the side stand higher than the text, so it's
            // only when the seek bar really is behind them.)
            if (com.mediaviewer.util.UiToggles.v3Ui) videoControlsBottom > top else videoControlsBottom - seekBarHeightPx < top
        } == true
        if (item.isVideo && !item.isBlocked) OnItsOwn { if (scale <= VIDEO_UI_ZOOM_EPSILON && videoBoundsSize != IntSize.Zero) {
            val density = LocalDensity.current
            val localOrigin = videoInBox
            val vbx = with(density) { localOrigin.x.toDp() }
            val vby = with(density) { localOrigin.y.toDp() }
            val vbw = with(density) { videoBoundsSize.width.toDp() }
            // (Never lower than the top of the interaction bar.)
            val vbh = with(density) { (videoControlsBottom ?: (localOrigin.y + videoBoundsSize.height)).minus(localOrigin.y).coerceAtLeast(0f).toDp() }
            Box(Modifier.offset(x = vbx, y = vby).size(width = vbw, height = vbh).zIndex(2.5f)) {
                VideoControlsOverlay(
                    visible = videoControlsVisible,
                    liquidGlass = liquidGlass, dominantColor = dominantColor, backdrop = glassBackdrop,
                    isPlaying = videoIsPlaying,
                    positionMs = if (videoIsSeeking) videoSeekPreviewMs else videoPositionMs,
                    durationMs = videoDurationMs,
                    onPlayPause = { videoPlayerRef?.let { p -> if (p.isPlaying) p.pause() else p.play() } },
                    onSkip = { d -> videoPlayerRef?.seekTo(videoSkipTarget(videoPositionMs, d, videoDurationMs)) },
                    onSeeking = { ms -> videoIsSeeking = true; videoSeekPreviewMs = ms },
                    onSeekFinish = { videoIsSeeking = false; videoPlayerRef?.seekTo(videoSeekPreviewMs) }
                )
            }
        } }

        // Author and action rows on top (zIndex ensures they're tappable over the media).
        // (While the video's seek bar is over the text bubble, the bubble
        // and the interaction bar slide down out of the way — the bar's own
        // rise in reverse — and come back up when the controls go.)
        // (Landscape: the bubbles sit over the video itself, so they go
        // whenever its controls show — and the Explore / Hide UI buttons
        // in the same bottom cluster go with them.)
        val bottomUiAway by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (videoControlsVisible && (seekBarOverBubbles || (landscape && item.isVideo && !item.isBlocked && !uiHidden))) 1f else 0f,
            animationSpec = if (reducedAnimations) snap() else tween(if (videoControlsVisible) 280 else 220, easing = FastOutSlowInEasing),
            label = "bottomUiAway"
        )
        // Phase 4 — "3-finger pinch out hides UI": wrapped in AnimatedVisibility so
        // it fades away/back rather than cutting instantly, matching the rest of
        // the app's animation conventions (skipped when reducedAnimations is on).
        AnimatedVisibility(
            visible = !uiHidden,
            enter = if (reducedAnimations) EnterTransition.None else fadeIn(FADE_ANIM),
            exit = if (reducedAnimations) ExitTransition.None else fadeOut(FADE_ANIM),
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).zIndex(2f)
        ) {
            // (v4: its bars are glass bending the post under them.)
            CompositionLocalProvider(LocalGlassUnder provides glassBackdrop) {
            LandscapeChromeScale(landscape) {
            // (Pinching the bar resizes this top row too.)
            LandscapeBarScale(landscape) {
            Column(
                Modifier.fillMaxWidth()
                    // Sideways the camera cutout is at a side: keep clear of it.
                    .then(if (landscape) Modifier.landscapeSideSafe() else Modifier)
            ) {
                // Item 7: "Sent by" header shown above the regular post header for DM-shared posts
                // (v3: the poster's bar is always at the top, with this under it,
                // and only for a post sent to you in a DM.)
                val v3 = com.mediaviewer.util.UiToggles.v3Ui
                val sentBy = item.sentByAuthor?.takeUnless { item.sentByIsRepost && (v3 || item.quoted != null) }
                if (v3) TimelineTopBar(
                    item, dominantColor, cutout = if (landscape) 0.dp else rememberTopCutoutClearance(),
                    onTapAuthor = onTapAuthor, onTapReposter = onTapSentByAuthor, onHorizontalSwipe = handleHorizontalSwipe,
                    onToggleFollow = if ((appMode != AppMode.BLUESKY && item.e621PostId == null) || isOwnPost || item.isBlocked) null else onToggleFollow,
                    followEnabled = !authorBlocksViewer
                )
                sentBy?.let { sender -> CompositionLocalProvider(LocalGlassLight provides GlassLight.BOTTOM) {
                    SentByHeader(
                        sender = sender, message = item.sentByMessage,
                        expanded = sentByExpanded, onToggleExpanded = onToggleSentByExpanded,
                        onReply = onOpenReplyToSender,
                        onTapAuthor = onTapSentByAuthor,
                        leadingLabel = if (item.sentByIsRepost) null else "Sent by ",
                        verb = if (item.sentByIsRepost) " reposted:" else ":",
                        showReply = !item.sentByIsRepost,
                        modifier = Modifier.fillMaxWidth()
                            .then(if (v3) Modifier.v3Glass(dominantColor, edges = GlassEdges.TOP_AND_BOTTOM) else Modifier.background(Color.Black.copy(0.55f)))
                            .padding(top = if (v3) 0.dp else if (landscape) 6.dp else rememberTopCutoutClearance())
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                } }
                // Item 5: blocking hides the username/text bubble and follow
                // bubble along with the media blur/"Blocked" overlay — nothing
                // identifying or interactive should remain visible for a
                // blocked account. Unblocking (item.isBlocked flips back to
                // false) reveals it again automatically since this is driven
                // straight off that same state.
                if (!item.isBlocked) {
                    if (v3) Spacer(Modifier.height(6.dp))
                    else AuthorRow(item, appMode, onToggleFollow, onTapAuthor,
                        Modifier.fillMaxWidth()
                            // Sideways: right at the very top (no notch row there).
                            .then(if (item.sentByAuthor == null || (item.quoted != null && item.sentByIsRepost)) Modifier.padding(top = if (landscape) 6.dp else rememberTopCutoutClearance()) else Modifier),
                        liquidGlass = liquidGlass,
                        dominantColor = dominantColor,
                        backdrop = glassBackdrop,
                        onHorizontalSwipe = handleHorizontalSwipe,
                        followEnabled = !authorBlocksViewer,
                        ownPost = isOwnPost
                    )
                    // Status bubbles, centered right under the author row:
                    // translation (Settings → Show Translation Status),
                    // like-tagging (Settings → Show Tagging Status) and
                    // "This user has you blocked". Each one grows in and
                    // shrinks back out on its own.
                    val showTranslateStatus = translationEnabled && com.mediaviewer.util.UiToggles.showTranslationStatus &&
                        item.text.isNotBlank() && translationState != null && translationState.status != TranslationStatus.IDLE
                    PostStatusRow(
                        translation = if (showTranslateStatus) translationState else null,
                        taggingLabel = taggingStatusLabel,
                        blockedByAuthor = authorBlocksViewer,
                        liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                        reducedAnimations = reducedAnimations,
                        onToggleTranslationView = onToggleTranslationView,
                        edited = !item.editedAt.isNullOrBlank(),
                        onOpenEditHistory = { LocalOverlays.editHistoryFor = item },
                        downloadLabel = com.mediaviewer.util.PostDownloads.labelFor(item.id),
                        downloadRunning = com.mediaviewer.util.PostDownloads.isRunning(item.id)
                    )
                }
            }
            }
            }
            }
        }

        // Four extra quick-shortcuts (item 3) now live as diagonal buttons in the
        // long-press radial menu above (see QuickActionMenu / getHoveredAction) —
        // they are Bluesky-only, matching the existing radial menu's action set.

        // Bottom cluster, bottom to top: the interaction bar; right above it
        // the post's text bubble (or, while a multi-image post's fullscreen
        // viewer is open, the image selector row in its place); and the audio
        // visualizer resting on top of whichever of those is showing.
        AnimatedVisibility(
            visible = !uiHidden,
            enter = if (reducedAnimations) EnterTransition.None else fadeIn(FADE_ANIM),
            exit = if (reducedAnimations) ExitTransition.None else fadeOut(FADE_ANIM),
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).zIndex(2f)
                .onGloballyPositioned { bottomUiTopRoot = it.positionInRoot().y }
                .graphicsLayer {
                    if (bottomUiAway > 0f) { translationY = size.height * 0.5f * bottomUiAway; alpha = 1f - bottomUiAway }
                }
        ) {
            // (v4: the text bar and the buttons are glass bending the post under them.)
            CompositionLocalProvider(LocalGlassUnder provides glassBackdrop) {
            LandscapeChromeScale(landscape) {
            Box(Modifier.fillMaxWidth()) {
            // Sideways: a compact fixed width at the bottom left, drawn at
            // the size set by pinching on the bar — from that corner, so it
            // grows up and to the right (portrait: edge to edge, as always).
            Box(
                // (v3: edge to edge as ever, the text at one end and the buttons at the other.)
                if (landscape && com.mediaviewer.util.UiToggles.v3Ui) Modifier.fillMaxWidth().landscapeSideSafe()
                else if (landscape) Modifier.align(Alignment.BottomStart).landscapeSideSafe()
                else Modifier.fillMaxWidth()
            ) {
            LandscapeBarScale(landscape) {
            Column(
                // (v2 sideways: the visualizer runs along the whole bottom of the
                // window and steps up onto this — see AudioVisualizerSkyline.
                // v3 draws its own row on the text bar, portrait and landscape.)
                modifier = if (landscape && !com.mediaviewer.util.UiToggles.v3Ui) Modifier.width(landscapeClusterWidth(appMode, liquidGlass)).visualizerFloor("feed.cluster." + item.id, "feed")
                    else Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val v3 = com.mediaviewer.util.UiToggles.v3Ui
                @Composable
                fun Visualizer() {
                // The visualizer takes up no layout space at all (drawn upward
                // from a zero-height slot), so turning it on never moves anything.
                // v3 keeps this row in landscape too, sitting on the text bar;
                // v2 landscape uses the window-wide skyline instead.
                if ((!landscape || v3) && (com.mediaviewer.util.UiToggles.audioVisualizer && !com.mediaviewer.util.LocalData.batterySaverActive)) {
                    val barsColor = if (liquidGlass) dominantColor else rememberDominantColor(glassBackdropUrl)
                    AudioVisualizerBars(
                        color = barsColor,
                        // (Landscape's text bar is narrower: keep each bar as wide as portrait's.)
                        matchTimelineBarWidth = landscape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .layout { measurable, constraints ->
                                val h = 34.dp.roundToPx()
                                val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                                layout(placeable.width, 0) { placeable.place(0, -placeable.height) }
                            }
                            // v3: from the text bar's left edge, stopping before
                            // its top-right corner (12.dp). v2 keeps the old inset.
                            .then(if (v3) Modifier.padding(end = 12.dp) else Modifier.padding(horizontal = 20.dp))
                    )
                }
                }
                val viewerShowing = isImageGrid && viewerIndex != null && !viewerClosing
                // Text posts show their text on the card itself — except a
                // Textshot's own caption (the regular post text typed
                // alongside the Textshot), which gets the normal bubble.
                val originalBubbleText = when {
                    item.isBlocked -> ""
                    item.isTextOnly -> item.captionText.orEmpty()
                    else -> item.text
                }
                val postBubbleText = if (!item.isTextOnly && translationState?.status == TranslationStatus.DONE && translationState.showingTranslated && originalBubbleText.isNotBlank())
                    translationState!!.translatedText else originalBubbleText
                // Bookmark folders (supporters): right after a post is saved,
                // its text bubble reads "Tap to Add Saved Post to Folder" for
                // a few seconds (collapsing first if it was expanded), then
                // goes back to the post's text.
                var folderPrompt by remember(item.id) { mutableStateOf(false) }
                var wasBookmarked by remember(item.id) { mutableStateOf(item.isBookmarked) }
                LaunchedEffect(item.isBookmarked) {
                    val justSaved = item.isBookmarked && !wasBookmarked
                    wasBookmarked = item.isBookmarked
                    if (!item.isBookmarked) folderPrompt = false
                    else if (justSaved && appMode == AppMode.BLUESKY && com.mediaviewer.util.Supporter.active && item.postUri.isNotBlank()) {
                        textBubbleExpanded = false
                        folderPrompt = true
                        kotlinx.coroutines.delay(4500)
                        folderPrompt = false
                    }
                }
                val bubbleText = if (folderPrompt) "Tap to Add Saved Post to Folder" else postBubbleText
                // The row under the full text: counts (unless hidden in
                // Settings) and the date (unless that's hidden too).
                val showCounts = !com.mediaviewer.util.UiToggles.hidePostStats
                val showDate = !com.mediaviewer.util.UiToggles.hidePostDate
                val postStats = if (appMode != AppMode.BLUESKY || (!showCounts && !showDate)) null else PostBubbleStats(
                    likes = item.likeCount, reposts = item.repostCount, saves = item.bookmarkCount, comments = item.replyCount,
                    date = if (showDate) item.createdAt?.takeIf { it.isNotBlank() }?.let { iso ->
                        runCatching { com.mediaviewer.util.DateText.format(com.mediaviewer.platform.parseIsoInstantMillis(iso), "MMM d, yyyy") }.getOrNull()
                    } else null,
                    showCounts = showCounts,
                    // (v3: the bubble is that color itself.)
                    iconTint = if (v3) Color.White else vividAccent(dominantColor)
                )
                @Composable
                fun TextSlot() {
                // v3: the text is a bar standing on the dock, from the screen's edge
                // to the buttons.
                val bubblePlace = if (v3) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 4.dp)
                AnimatedContent(
                    targetState = viewerShowing,
                    transitionSpec = {
                        if (reducedAnimations) EnterTransition.None togetherWith ExitTransition.None
                        else ((fadeIn(tween(240, delayMillis = 60)) + scaleIn(tween(240, delayMillis = 60), initialScale = 0.96f)) togetherWith
                            fadeOut(tween(160))) using SizeTransform(clip = false) { _, _ -> snap() }
                    },
                    contentAlignment = Alignment.BottomCenter,
                    label = "bubbleOrSelector"
                ) { showSelector ->
                    if (showSelector) {
                        ImageSelectorRow(
                            images = item.mediaGroup,
                            currentPage = pagerState.currentPage,
                            outline = rememberAuthorProfileTint(item.author.did, item.author.avatarUrl),
                            liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                            onSelect = { i, animate ->
                                postScope.launch { if (animate) pagerState.animateScrollToPage(i) else pagerState.scrollToPage(i) }
                            },
                            onPrevPost = { haptic(context); onSwipeRight() },
                            onNextPost = { haptic(context); onSwipeLeft() },
                            // (v3: standing on the dock, as the text bar does.)
                            modifier = Modifier.fillMaxWidth().padding(bottom = if (v3) 0.dp else 2.dp),
                            blurred = nsfwBlurred
                        )
                    } else if (bubbleText.isNotBlank()) {
                        PostTextBubble(
                            text = bubbleText,
                            expanded = textBubbleExpanded,
                            onToggle = {
                                if (folderPrompt) {
                                    folderPrompt = false
                                    LocalOverlays.bookmarkFolderFor = item
                                } else textBubbleExpanded = !textBubbleExpanded
                            },
                            liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                            reducedAnimations = reducedAnimations,
                            onHorizontalSwipe = handleHorizontalSwipe,
                            modifier = bubblePlace,
                            centeredText = "Tap to Add Saved Post to Folder",
                            stats = postStats,
                            // The facets belong to the post's own text:
                            // only when the bubble is actually showing it
                            // (not the folder prompt, not a translation).
                            facets = if (bubbleText == item.text) item.facets else null
                        )
                    } else if (postStats != null) {
                        // Text posts show their text in the middle, and media
                        // posts may have none: the bubble here reads "Stats"
                        // and opens to the counts and date (gone when both
                        // are turned off).
                        PostStatsBubble(
                            stats = postStats,
                            liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                            onHorizontalSwipe = handleHorizontalSwipe,
                            modifier = bubblePlace
                        )
                    } else {
                        Spacer(Modifier.fillMaxWidth().height(0.dp))
                    }
                }
                }
                if (v3) Row(Modifier.fillMaxWidth().flightOver(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    val slot = if (landscape) Modifier.width(landscapeClusterWidth(appMode, liquidGlass)).visualizerFloor("feed.cluster." + item.id, "feed") else Modifier.weight(1f)
                    Column(slot.onGloballyPositioned { textBarTop = it.positionInRoot().y }) { Visualizer(); TextSlot() }
                    if (landscape) {
                        Spacer(Modifier.weight(1f))
                        TimelineCell(Icons.Default.GridView, "Explore", dominantColor, first = true) { moreMenuExpanded = false; onPinchToGrid() }
                        TimelineCell(Icons.Default.VisibilityOff, "Hide UI", dominantColor) { moreMenuExpanded = false; onLandscapeFullscreen() }
                    }
                    TimelineButtons(
                        item, appMode, dominantColor, interactionsBlocked = authorBlocksViewer,
                        moreOpen = moreMenuExpanded, repostOpen = repostMenuExpanded,
                        onLike = {
                            likeButtonCenterRoot?.let { burstAt(it - postBoxRootOrigin, big = false) }
                            onToggleLike()
                        },
                        onLikeCenter = { likeButtonCenterRoot = it },
                        onRepost = {
                            moreMenuExpanded = false
                            onToggleRepost()
                        },
                        onQuoteRepost = {
                            moreMenuExpanded = false
                            if (!authorBlocksViewer) onQuoteRepost()
                        },
                        onRepostBounds = { origin, size -> repostButtonOrigin = origin; repostButtonSize = size },
                        onBookmark = onToggleBookmark, onShare = onSendPost,
                        onMore = {
                            moreMenuExpanded = !moreMenuExpanded
                            if (moreMenuExpanded) { repostMenuExpanded = false; if (appMode == AppMode.BLUESKY) onPrefetchListMemberships(item.author.did) }
                        },
                        onMoreBounds = { origin, size -> moreButtonOrigin = origin; moreButtonSize = size },
                        onVote = onE621Vote, onDownload = onDownload, onUnblock = onBlockAccount,
                        more = moreActions(
                            moreMenuExpanded, onShowMoreLikeThis, onShowLessLikeThis, onAddAccountToList, onBlockAccount,
                            onReportPost, supportsFeedInteractions, isOwnPost, onDeletePost, item
                        ),
                        still = reducedAnimations
                    )
                } else { Visualizer(); TextSlot() }
                // (The video controls still need to know where the post's own
                // bubbles end.)
                if (v3) Spacer(
                    Modifier.fillMaxWidth()
                        // (On its side the dock isn't below, and neither is anything else.)
                        .then(if (landscape) Modifier else Modifier.windowInsetsPadding(WindowInsets.navBarSpace))
                        .onGloballyPositioned { if (bottomUiAway == 0f) interactionTopRoot = it.positionInRoot().y }
                )
                else ActionRow(item, appMode, {
                        likeButtonCenterRoot?.let { burstAt(it - postBoxRootOrigin, big = false) }
                        onToggleLike()
                    }, onToggleRepost, onToggleBookmark, onE621Vote,
                    onQuoteRepost, onDownload, onDownloadGif, onBlockAccount, onSendPost,
                    Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navBarSpace)
                        .height(if (liquidGlass) 60.dp else 52.dp),
                    liquidGlass = liquidGlass,
                    dominantColor = dominantColor,
                    backdrop = glassBackdrop,
                    moreMenuExpanded = moreMenuExpanded,
                    onToggleMoreMenu = {
                        moreMenuExpanded = !moreMenuExpanded
                        if (moreMenuExpanded) repostMenuExpanded = false
                        if (moreMenuExpanded && appMode == AppMode.BLUESKY) onPrefetchListMemberships(item.author.did)
                    },
                    onVisibleBoundsChanged = { origin, size ->
                        actionBarOrigin = origin; actionBarSize = size
                        // (Only where it rests, not while it's slid away.)
                        if (bottomUiAway == 0f) interactionTopRoot = origin.y
                    },
                    onMoreButtonBounds = { origin, size -> moreButtonOrigin = origin; moreButtonSize = size },
                    onLikeButtonCenter = { likeButtonCenterRoot = it },
                    interactionsBlocked = authorBlocksViewer,
                    repostMenuExpanded = repostMenuExpanded,
                    onToggleRepostMenu = { repostMenuExpanded = !repostMenuExpanded; if (repostMenuExpanded) moreMenuExpanded = false },
                    onRepostButtonBounds = { origin, size -> repostButtonOrigin = origin; repostButtonSize = size },
                    onAddTo = onAddAccountToList
                )
            }
            }
            }
            // (v3 has it beside the post's buttons.)
            if (landscape && !com.mediaviewer.util.UiToggles.v3Ui) {
                // Round hide-UI button, bottom right: hides the UI
                // (landscape only); a tap anywhere brings it back.
                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.navBarSpace)
                        .landscapeSideSafe()
                        .padding(end = 12.dp, bottom = if (liquidGlass) 8.dp else 4.dp)
                ) {
                    LandscapeBarScale(landscape) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Explore (the grid) — what pinching in does.
                            LandscapeFullscreenButton(
                                liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                                onClick = { moreMenuExpanded = false; onPinchToGrid() },
                                icon = Icons.Default.GridView, contentDescription = "Explore"
                            )
                            LandscapeFullscreenButton(
                                liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                                onClick = { moreMenuExpanded = false; onLandscapeFullscreen() }
                            )
                        }
                    }
                }
            }
            }
            }
            }
        }

        // Landscape with the UI hidden: a single tap brings it back. Watched
        // without consuming, and shared with what's under it (a plain
        // pointerInput on top would keep every touch to itself), so with the
        // UI hidden the post still scrolls to the next one, opens comments,
        // zooms, opens the shortcut wheel and goes to the Hub, as in portrait.
        if (tapToRevealUi) {
            val revealLatest by rememberUpdatedState(onRevealUi)
            Box(Modifier.fillMaxSize().zIndex(7f).then(TapToRevealElement { revealLatest() }))
        }

        // Items 5-8: rendered as a sibling of the recorded backdrop box (same
        // reasoning as PostIndicatorNavButtons above) so its live blur reads
        // the same real-time backdrop the rest of the UI does, and so it's a
        // completely normal composable — not a system Popup — meaning taps
        // outside its own small footprint fall straight through to whatever
        // is really there (swiping to another post, tapping other buttons,
        // etc.) instead of being silently swallowed. It closes only via its
        // own onToggleMoreMenu (the X button) or by this whole PostContent
        // being disposed — which happens automatically the moment the user
        // swipes to a different post, or navigates to the hub, comments, or
        // grid — never from an outside tap.
        // (v3: beside the column of buttons, not over it: the repost ones level
        // with their button, More's on the text bar.)
        OnItsOwn {
        val beside = com.mediaviewer.util.UiToggles.v3Ui
        val besideBy = with(LocalDensity.current) { 54.dp.toPx() }
        val barOrigin = if (beside) Offset(0f, textBarTop - boxTop) else barInBox
        val moreOrigin = moreInBox?.let { if (beside) it - Offset(besideBy, 0f) else it }
        val repostOrigin = repostInBox?.let { if (beside) it - Offset(besideBy, 0f) else it }
        if (barOrigin != null && repostOrigin != null && appMode == AppMode.BLUESKY) {
            BubbleActionStack(
                visible = repostMenuExpanded && !uiHidden,
                anchorOriginRoot = Offset(repostOrigin.x, if (beside) repostOrigin.y + repostButtonSize.height else barOrigin.y),
                anchorSize = repostButtonSize,
                containerRootOrigin = Offset.Zero,
                actions = listOf(
                    BubbleAction(if (item.isReposted) "Undo Repost" else "Repost", icon = Icons.Default.Repeat,
                        iconTint = if (item.isReposted) vividAccent(dominantColor) else null) { onToggleRepost() },
                    BubbleAction("Quote Repost", icon = Icons.Default.FormatQuote, iconTint = if (item.isQuoteReposted) vividAccent(dominantColor) else null) { onQuoteRepost() }
                ),
                liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                onDismissRequest = { repostMenuExpanded = false },
                gapAboveAnchor = if (beside) 0.dp else 6.dp
            )
        }
        // (v3: More is on the back of the buttons, see FlippingButtons.)
        if (!beside && barOrigin != null && moreOrigin != null) {
            MoreBubbleMenu(
                visible = moreMenuExpanded && !uiHidden,
                anchorOriginRoot = moreOrigin,
                anchorSize = moreButtonSize,
                barTopRoot = barOrigin.y,
                containerRootOrigin = Offset.Zero,
                onDismissRequest = { moreMenuExpanded = false },
                liquidGlass = liquidGlass, tint = dominantColor, backdrop = glassBackdrop,
                onShowMoreLikeThis = onShowMoreLikeThis,
                onShowLessLikeThis = onShowLessLikeThis,
                onAddAccountToList = onAddAccountToList,
                onBlock = onBlockAccount,
                onReport = onReportPost,
                supportsFeedInteractions = supportsFeedInteractions,
                isOwnPost = isOwnPost,
                onDelete = onDeletePost, item = item
            )
        }
        }
        // The like hearts, over everything on the post — including the
        // author and interaction bars (zIndex 2) and the More menu (7).
        if (likeBursts.isNotEmpty()) Box(Modifier.fillMaxSize().zIndex(8f)) {
            likeBursts.forEach { b ->
                androidx.compose.runtime.key(b.id) {
                    LikeHeart(b, vividAccent(dominantColor), boxTop, glassBackdrop) { likeBursts.remove(b) }
                }
            }
        }
    }
}

/** One like heart: where it starts (in the post's box) and how big. */
private class LikeBurst(val id: Long, val at: Offset, val big: Boolean)

/**
 * A single 3D heart in the post's colors. It pops out of [burst]'s spot
 * with a little overshoot and a ring, and is already
 * rising from the first frame — then keeps speeding up, swaying and
 * spinning, until it has floated off the top of the screen. It doesn't
 * fade; it's removed once it's out of view. [topInRoot] is where the
 * post's box starts on screen, so it knows how far up "off screen" is.
 */
@Composable
private fun LikeHeart(burst: LikeBurst, color: Color, topInRoot: Float, backdrop: GlassBackdrop? = null, onDone: () -> Unit) {
    // Settings › UI Customization › Like Animation (3D by default).
    val threeD = remember { com.mediaviewer.util.UiToggles.likeAnimation != com.mediaviewer.util.UiToggles.LikeAnimation.HEART_2D }
    if (!threeD) { FlatLikeHeart(burst, color, topInRoot, onDone); return }
    val done by rememberUpdatedState(onDone)
    // (Read only while it's drawn: nothing is put together again each frame.)
    val elapsed = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val sizeDp = if (burst.big) 48.dp else 26.dp
    val s = with(density) { sizeDp.toPx() }
    val dpPx = with(density) { 1.dp.toPx() }
    // Far enough that the whole heart (at its largest) clears the top.
    val travel = burst.at.y + topInRoot + s * 2.2f
    // Longer trips take a little longer, but it always feels quick.
    val duration = (0.7f + travel / (2400f * dpPx)).coerceIn(0.75f, 1.35f)
    val rnd = remember { kotlin.random.Random(burst.id) }
    val swayDir = remember { if (rnd.nextBoolean()) 1f else -1f }
    val spinDir = remember { if (rnd.nextBoolean()) 1f else -1f }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            elapsed.floatValue = (now - start) / 1_000_000_000f
            if (elapsed.floatValue >= duration) break
        }
        done()
    }
    // Where it is, how big and how far turned, at [t] seconds.
    class Pose(val x: Float, val y: Float, val scale: Float, val angle: Float)
    fun pose(t: Float): Pose {
        val p = (t / duration).coerceIn(0f, 1f)
        // Moving up from the very first frame, then faster.
        val y = burst.at.y - travel * (0.42f * p + 0.58f * p * p)
        val x = burst.at.x + swayDir * kotlin.math.sin(p * kotlin.math.PI.toFloat() * 1.5f) * s * 0.55f * (p * 3f).coerceAtMost(1f)
        // Pops to a bit over full size, settles, then swells as it goes.
        val pp = (t / 0.32f).coerceIn(0f, 1f)
        val c1 = 2.4f
        val pop = 1f + (c1 + 1f) * (pp - 1f) * (pp - 1f) * (pp - 1f) + c1 * (pp - 1f) * (pp - 1f)
        val scale = pop.coerceAtLeast(0f) * (1f + 0.18f * p)
        // A quick half turn as it pops, then a steady spin.
        val angle = spinDir * (kotlin.math.PI.toFloat() * (1f - (1f - pp) * (1f - pp)) + p * 2.2f * kotlin.math.PI.toFloat())
        return Pose(x, y, scale, angle)
    }
    // v4: a heart of glass, bending the post behind it (see LiquidGlass.SHADER).
    // Elsewhere the solid one, from pictures drawn once for each angle: drawn
    // anew, it was dozens of slices every frame.
    val glass = com.mediaviewer.util.UiToggles.v4Ui && backdrop != null && LiquidGlass.bends
    val sprites = if (glass) null else remember(color, s) { LikeHeartSprites.of(color, s * 1.6f) }
    val light = color
    Box(Modifier.fillMaxSize()) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val t = elapsed.floatValue
        // The same ring as the 2D heart's, at the spot it came from.
        val ringP = (t / 0.4f).coerceIn(0f, 1f)
        if (ringP < 1f) {
            val e = 1f - (1f - ringP) * (1f - ringP) * (1f - ringP)
            drawCircle(
                light.copy(alpha = 0.6f * (1f - ringP)), radius = s * (0.6f + 1.5f * e), center = burst.at,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = s * 0.12f * (1f - ringP) + dpPx)
            )
        }
        if (sprites == null) return@Canvas
        val at = pose(t)
        val image = sprites.frame(at.angle, this)
        val drawn = (sprites.px * at.scale / 1.6f).toInt().coerceAtLeast(1)
        drawImage(
            image,
            dstOffset = androidx.compose.ui.unit.IntOffset((at.x - drawn / 2f).toInt(), (at.y - drawn / 2f).toInt()),
            dstSize = androidx.compose.ui.unit.IntSize(drawn, drawn),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium
        )
    }
    if (glass && backdrop != null) {
        // (Its own small layer, as big as it ever gets, moved each frame: the
        // shader only ever runs over that.)
        val side = s * 3.8f
        Box(
            Modifier.size(with(density) { side.toDp() })
                .graphicsLayer {
                    val at = pose(elapsed.floatValue)
                    translationX = at.x - side / 2f
                    translationY = at.y - side / 2f
                    val face = kotlin.math.abs(kotlin.math.cos(at.angle)).coerceAtLeast(0.15f)
                    val unit = s * at.scale / 0.6f
                    renderEffect = liquidGlassEffect(
                        side, side, face, unit, unit * 0.35f, color, 0.32f, 0.95f, 0f, GlassEdges.HEART
                    )
                }
                .drawBehind {
                    // (What's behind it: the post, from where the heart is.)
                    val at = pose(elapsed.floatValue)
                    if (!backdrop.layer.isReleased) translate(-(at.x - side / 2f), -(at.y - side / 2f)) { drawLayer(backdrop.layer) }
                }
        )
    }
    }
}

/**
 * The 2D like heart: it bursts in a little too big and settles with a
 * wobble, holds a beat where it landed (a flat heart reads best standing
 * still for a moment), then lifts off — slowly at first, then quicker and
 * quicker — tilting into a gentle sway until it's off the top of the
 * screen. No fade; removed once out of view.
 */
@Composable
private fun FlatLikeHeart(burst: LikeBurst, color: Color, topInRoot: Float, onDone: () -> Unit) {
    val done by rememberUpdatedState(onDone)
    var elapsed by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val s = with(density) { (if (burst.big) 52.dp else 26.dp).toPx() }
    val dpPx = with(density) { 1.dp.toPx() }
    val travel = burst.at.y + topInRoot + s * 2.4f
    val popEnd = 0.36f          // burst in and settle
    val hold = 0.16f            // the beat where it sits
    val fly = (0.55f + travel / (2600f * dpPx)).coerceIn(0.6f, 1.0f)
    val total = popEnd + hold + fly
    val tiltDir = remember { if (kotlin.random.Random(burst.id).nextBoolean()) 1f else -1f }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            elapsed = (now - start) / 1_000_000_000f
            if (elapsed >= total) break
        }
        done()
    }
    val light = color
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val t = elapsed
        // Ring at the spot as it bursts in.
        val ringP = (t / 0.4f).coerceIn(0f, 1f)
        if (ringP < 1f) {
            val e = 1f - (1f - ringP) * (1f - ringP) * (1f - ringP)
            drawCircle(
                light.copy(alpha = 0.6f * (1f - ringP)), radius = s * (0.6f + 1.5f * e), center = burst.at,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = s * 0.12f * (1f - ringP) + dpPx)
            )
        }
        // Pop: a damped spring from nothing to full size.
        val pp = (t / popEnd).coerceIn(0f, 1f)
        val spring = 1f - kotlin.math.exp(-6.5f * pp) * kotlin.math.cos(pp * 11f)
        val scale = if (pp >= 1f) 1f else spring.coerceAtLeast(0f)
        // A small wobble while it settles and holds.
        val wobble = tiltDir * 12f * kotlin.math.exp(-5f * t) * kotlin.math.sin(t * 22f)
        // Flight: eased in (still → fast), with a sway and lean.
        val f = ((t - popEnd - hold) / fly).coerceIn(0f, 1f)
        val rise = travel * f * f * (0.35f + 0.65f * f)
        val sway = tiltDir * kotlin.math.sin(f * kotlin.math.PI.toFloat() * 1.3f) * s * 0.45f
        val lean = tiltDir * 14f * kotlin.math.sin(f * kotlin.math.PI.toFloat() * 1.3f + 0.6f) * f
        drawHeart2D(
            Offset(burst.at.x + sway, burst.at.y - rise), s * scale * (1f + 0.12f * f), wobble + lean, color
        )
    }
}

// ─── "Sent by" header (item 7) ────────────────────────────────────────────────

@Composable
private fun SentByHeader(
    sender: AuthorInfo, message: String, expanded: Boolean,
    onToggleExpanded: () -> Unit, onReply: () -> Unit, modifier: Modifier = Modifier,
    // Quote-repost attribution reuses this exact composable (see
    // sentByIsRepost on MediaItem) but reads "<name> reposted: ..." instead
    // of "Sent by <name>: ...", and has no Reply action since there's no DM
    // to reply to in that case.
    leadingLabel: String? = "Sent by ",
    verb: String = ":",
    showReply: Boolean = true,
    // Item 27: tapping the sender's avatar should open their profile instead
    // of just toggling the expanded/collapsed text.
    onTapAuthor: (AuthorInfo) -> Unit = {}
) {
    // Item 3: name + message are built as one flowing, wrapping Text instead of
    // two fixed rows, so the message starts right after the ":" and only spills
    // onto its own line once it's actually long enough to need it.
    val avatarContentId = "sentByAvatar"
    // Item 27: character offset the avatar placeholder sits at, so a tap can
    // be resolved against it separately from a tap anywhere else in the text.
    // Computed together with the annotated string (same remember keys) so it
    // stays in sync and survives recompositions where the string is cached.
    val (annotated, avatarCharIndex) = remember(sender, message, leadingLabel, verb) {
        var charIndex = -1
        val text = buildAnnotatedString {
            if (leadingLabel != null) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) {
                    append(leadingLabel)
                }
            }
            if (sender.avatarUrl != null) {
                charIndex = length
                appendInlineContent(avatarContentId, "[avatar]")
                append(" ")
            }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) {
                append(sender.displayName)
                append(verb)
            }
            if (message.isNotBlank()) {
                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.9f))) {
                    append(" ")
                    append(message)
                }
            }
        }
        text to charIndex
    }
    val inlineContent = remember(sender.avatarUrl) {
        mapOf(
            avatarContentId to InlineTextContent(
                Placeholder(width = 16.sp, height = 16.sp, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)
            ) {
                IconPicture(sender.did, sender.avatarUrl, Modifier.fillMaxSize().clip(iconShape(sender.did)))
            }
        )
    }

    // Reply always sits flush against the far right edge — it only drops to its
    // own line below once the last line of text is actually long enough that
    // there's no room left for it up there. "Reply" is a fixed, known label at a
    // fixed size, so its width is reserved as a constant rather than re-measured
    // per post (which would otherwise cause a one-frame layout flash every time
    // a new post scrolls into view).
    val density = LocalDensity.current
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val fitsInline = remember(layoutResult) {
        val lr = layoutResult
        if (lr == null || !showReply) false
        else {
            val reservedPx = with(density) { 54.dp.roundToPx() } // "Reply" label + gap
            val lastLine = lr.lineCount - 1
            (lr.size.width - lr.getLineRight(lastLine)) >= reservedPx
        }
    }

    Column(modifier = modifier) {
        Box(Modifier.fillMaxWidth()) {
            Text(
                text = annotated,
                fontSize = 13.sp,
                inlineContent = inlineContent,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layoutResult = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(avatarCharIndex, sender) {
                        detectTapGestures { pos ->
                            val lr = layoutResult
                            val hitAvatar = avatarCharIndex >= 0 && lr != null &&
                                lr.getOffsetForPosition(pos) in avatarCharIndex..(avatarCharIndex + 1)
                            if (hitAvatar) onTapAuthor(sender) else onToggleExpanded()
                        }
                    }
            )
            if (fitsInline) {
                val lr = layoutResult!!
                val lastLineTop = lr.getLineTop(lr.lineCount - 1)
                Text(
                    "Reply", color = VoteGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(y = with(density) { lastLineTop.toDp() })
                        .clickable(onClick = onReply)
                )
            }
        }
        if (!fitsInline && showReply) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
                Text("Reply", color = VoteGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onReply))
            }
        }
    }
}

// ─── Quick Action Menu ────────────────────────────────────────────────────────

/** What the shortcuts wheel offers, and each one's color when it's already on. */
private fun quickActions(appMode: AppMode, item: MediaItem, dominantColor: Color, isOwnPost: Boolean): List<Triple<QuickAction, ImageVector, Color>> =
    if (appMode == AppMode.BLUESKY) listOf(
        Triple(QuickAction.TOP,          Icons.Filled.Favorite,  if (item.isLiked) vividAccent(dominantColor) else Color.White),
        Triple(QuickAction.TOP_RIGHT,    Icons.Default.Send,     Color.White),
        Triple(QuickAction.RIGHT,        Icons.Default.Repeat,   if (item.isReposted) vividAccent(dominantColor) else Color.White),
        Triple(QuickAction.BOTTOM_RIGHT, Icons.Default.FormatQuote, if (item.isQuoteReposted) vividAccent(dominantColor) else Color.White),
        Triple(QuickAction.BOTTOM,       Icons.Default.Download, if (item.isDownloaded) vividAccent(dominantColor) else Color.White),
        if (isOwnPost) Triple(QuickAction.BOTTOM_LEFT, Icons.Default.Edit, Color.White)
        else Triple(QuickAction.BOTTOM_LEFT,  Icons.Default.Block,    if (item.isBlocked) Color(0xFFE0245E) else Color.White),
        Triple(QuickAction.LEFT,         Icons.Filled.Bookmark,  if (item.isBookmarked) vividAccent(dominantColor) else Color.White),
        Triple(QuickAction.TOP_LEFT,     Icons.Default.Download, if (item.isGifDownloaded) vividAccent(dominantColor) else Color.White) // rendered as "GIF" text, see below
    ) else listOf(
        Triple(QuickAction.TOP,    Icons.Default.ArrowUpward,   if (item.e621UserVote == 1) vividAccent(dominantColor) else Color.White),
        Triple(QuickAction.RIGHT,  Icons.Filled.Star,           if (item.isBookmarked) vividAccent(dominantColor) else Color.White),
        Triple(QuickAction.BOTTOM, Icons.Default.ArrowDownward, if (item.e621UserVote == -1) vividAccent(dominantColor) else Color.White),
        Triple(QuickAction.LEFT,   Icons.Default.Download,      if (item.isDownloaded) vividAccent(dominantColor) else Color.White)
    )

/** Where on the wheel each one is: a step of length 1 from its middle. */
private fun QuickAction.direction(): Offset = when (this) {
    QuickAction.TOP          -> Offset(0f, -1f)
    QuickAction.TOP_RIGHT    -> Offset(0.7071f, -0.7071f)
    QuickAction.RIGHT        -> Offset(1f, 0f)
    QuickAction.BOTTOM_RIGHT -> Offset(0.7071f, 0.7071f)
    QuickAction.BOTTOM       -> Offset(0f, 1f)
    QuickAction.BOTTOM_LEFT  -> Offset(-0.7071f, 0.7071f)
    QuickAction.LEFT         -> Offset(-1f, 0f)
    QuickAction.TOP_LEFT     -> Offset(-0.7071f, -0.7071f)
}

/**
 * v3's shortcuts wheel: the buttons shoot out from under the finger, past
 * their places and back into them, and are pulled back in when it's let go.
 * The one the finger is on swells and lights up, with a tick.
 */
@Composable
private fun ShortcutsWheel(center: Offset?, hovered: QuickAction?, appMode: AppMode, item: MediaItem, tint: Color, isOwnPost: Boolean, backdrop: GlassBackdrop? = null) {
    val out = remember { Animatable(0f) }
    var at by remember { mutableStateOf(Offset.Zero) }
    // (What was picked, for the way back in: by then nothing's under the finger.)
    var picked by remember { mutableStateOf<QuickAction?>(null) }
    if (center != null) { at = center; picked = hovered }
    val open = center != null
    LaunchedEffect(open) { if (open) out.animateTo(1f, Motion.burst()) else if (out.value > 0f) out.animateTo(0f, tween(Motion.QUICK)) }
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    LaunchedEffect(hovered) {
        if (hovered != null) runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.KEYBOARD_TAP) }
    }
    if (!open && out.value <= 0f) return
    val fill = v3Fill(tint)
    val shape = RoundedCornerShape(12.dp)
    // (v4: glass over the post, bending it; the one under the finger white.)
    val glass = com.mediaviewer.util.UiToggles.v4Ui && backdrop != null
    CompositionLocalProvider(LocalGlassUnder provides backdrop) {
    Box(Modifier.fillMaxSize().zIndex(3f)) {
        quickActions(appMode, item, tint, isOwnPost).forEach { (action, icon, color) ->
            val isHovered = picked == action
            val swell by animateFloatAsState(if (isHovered) 1.35f else 1f, Motion.burst(), label = "wheelSwell")
            val on = color != Color.White
            Box(
                Modifier.graphicsLayer {
                    val p = out.value
                    val way = action.direction() * (76.dp.toPx() * p * if (isHovered) 1.08f else 1f)
                    translationX = at.x + way.x - size.width / 2
                    translationY = at.y + way.y - size.height / 2
                    val s = (0.3f + 0.7f * p) * swell
                    scaleX = s; scaleY = s
                    alpha = (p * 3f).coerceIn(0f, 1f)
                }.size(48.dp).clip(shape).then(
                    if (glass && !isHovered) Modifier.v3Glass(tint, shape)
                    else Modifier.background(if (isHovered) Color.White else fill).border(1.dp, if (isHovered) fill else Color.Black, shape)
                ),
                contentAlignment = Alignment.Center
            ) {
                val ink = if (isHovered) fill else Color.White
                if (action == QuickAction.TOP_LEFT && appMode == AppMode.BLUESKY) Text(
                    "GIF", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = if (com.mediaviewer.platform.PlatformFeature.GIF_EXPORT.isAvailable) Modifier else Modifier.grayedOut()
                ) else Icon(
                    icon, contentDescription = null, tint = if (on) fill else ink,
                    modifier = (if (on && !isHovered) Modifier.background(Color.White, shape) else Modifier).size(28.dp).padding(2.dp)
                )
            }
        }
    }
    }
}

@Composable
private fun QuickActionMenu(center: Offset, hoveredAction: QuickAction?, appMode: AppMode, item: MediaItem, liquidGlass: Boolean, dominantColor: Color, backdrop: GlassBackdrop?, isOwnPost: Boolean = false) {
    val density = LocalDensity.current
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val menuScale by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "ms"
    )
    val cx = with(density) { center.x.toDp() }; val cy = with(density) { center.y.toDp() }
    val radius = 70.dp
    val diag = radius * 0.7071f // equal distance from center on the diagonals
    val actions = quickActions(appMode, item, dominantColor, isOwnPost)
    Box(Modifier.fillMaxSize().zIndex(3f)) {
        actions.forEach { (action, icon, tint) ->
            val (bx, by) = when (action) {
                QuickAction.TOP          -> Pair(cx - 24.dp, cy - radius - 24.dp)
                QuickAction.BOTTOM       -> Pair(cx - 24.dp, cy + radius - 24.dp)
                QuickAction.LEFT         -> Pair(cx - radius - 24.dp, cy - 24.dp)
                QuickAction.RIGHT        -> Pair(cx + radius - 24.dp, cy - 24.dp)
                QuickAction.TOP_LEFT     -> Pair(cx - diag - 24.dp, cy - diag - 24.dp)
                QuickAction.TOP_RIGHT    -> Pair(cx + diag - 24.dp, cy - diag - 24.dp)
                QuickAction.BOTTOM_LEFT  -> Pair(cx - diag - 24.dp, cy + diag - 24.dp)
                QuickAction.BOTTOM_RIGHT -> Pair(cx + diag - 24.dp, cy + diag - 24.dp)
            }
            val isHovered = hoveredAction == action
            val btnScale by animateFloatAsState(
                targetValue = if (isHovered) 1.3f else 1f,
                animationSpec = spring(Spring.DampingRatioMediumBouncy), label = "btn"
            )
            // Item 4 fix: this button's exact root-relative resting position,
            // computed analytically instead of tracked through the animated
            // scale — see the staticOrigin doc comment on LiquidGlassSurface.
            val baseRootOrigin = backdrop?.originInRoot?.invoke() ?: Offset.Zero
            val buttonStaticOrigin = with(density) { baseRootOrigin + Offset(bx.toPx(), by.toPx()) }
            if (liquidGlass) {
                LiquidGlassSurface(
                    modifier = Modifier.offset(x = bx, y = by).scale(menuScale * btnScale).size(48.dp),
                    shape = CircleShape,
                    tint = if (isHovered) Color.White.copy(alpha = 0.6f) else dominantColor,
                    backdrop = backdrop,
                    staticOrigin = buttonStaticOrigin
                ) {
                    Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                        if (action == QuickAction.TOP_LEFT && appMode == AppMode.BLUESKY) {
                            Text(
                                "GIF", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                modifier = if (com.mediaviewer.platform.PlatformFeature.GIF_EXPORT.isAvailable) Modifier else Modifier.grayedOut()
                            )
                        } else {
                            Icon(icon, contentDescription = null, tint = v3LitIcon(tint), modifier = Modifier.v3LitCell(tint).size(24.dp))
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.offset(x = bx, y = by).scale(menuScale * btnScale)
                        .size(48.dp).clip(CircleShape).background(if (isHovered) Color.White.copy(0.25f) else Color(0xFF1C1C1C)),
                    contentAlignment = Alignment.Center
                ) {
                    if (action == QuickAction.TOP_LEFT && appMode == AppMode.BLUESKY) {
                        Text(
                            "GIF", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = if (com.mediaviewer.platform.PlatformFeature.GIF_EXPORT.isAvailable) Modifier else Modifier.grayedOut()
                        )
                    } else {
                        Icon(icon, contentDescription = null, tint = v3LitIcon(tint), modifier = Modifier.v3LitCell(tint).size(24.dp))
                    }
                }
            }
        }
    }
}

// ─── Liquid Glass primitives (Big Update #1) ───────────────────────────────────
// rememberDominantColor / LiquidGlassSurface / UploadPlaceholderButton now live
// in GlassTheme.kt so Settings, Comments, and the quick-action menu can share
// them too.

// ─── Translation indicator (Phase 4) ───────────────────────────────────────────

/** Phase 4 — sits in the same bottom-cluster spot as the "1/N" image-count
 *  pill (see the bottom AnimatedVisibility block in PostContent), styled the
 *  same way. Shows a spinner + "Translating…" while in flight, then
 *  "Translated (source) to (target)" once done — permanently, not just a
 *  toast, per spec — and stays tappable afterward to flip the post's text
 *  between original and translated. */
@Composable
private fun TranslationIndicatorPill(
    state: TranslationState, liquidGlass: Boolean, dominantColor: Color, backdrop: GlassBackdrop?, onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = when (state.status) {
        TranslationStatus.TRANSLATING -> "Translating…"
        TranslationStatus.DONE ->
            if (state.showingTranslated) "Translated ${state.sourceLangLabel} to ${state.targetLangLabel}"
            else "Showing original · tap to translate"
        TranslationStatus.IDLE -> ""
    }
    StatusPill(
        label = label,
        spinning = state.status == TranslationStatus.TRANSLATING,
        liquidGlass = liquidGlass, tint = dominantColor, backdrop = backdrop,
        onClick = if (state.status == TranslationStatus.DONE) onClick else null,
        modifier = modifier
    )
}

/** One of the small status bubbles under the author row (translation,
 *  like-tagging): an optional spinner and a one-line label. */
@Composable
private fun StatusPill(
    label: String, spinning: Boolean, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** On a solid fill (over something it covers, like the Hub's search bar). */
    filled: Boolean = false
) {
    val shape = RoundedCornerShape(14.dp)

    @Composable
    fun PillBody() {
        Row(
            modifier = Modifier
                .then(
                    if (onClick != null)
                        Modifier.clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick)
                    else Modifier
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (spinning) {
                CircularProgressIndicator(Modifier.size(11.dp), color = Color.White, strokeWidth = 1.5.dp)
            }
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    if (filled) {
        Box(modifier.widthIn(max = 300.dp).popupButtonFill(tint, shape)) { PillBody() }
    } else if (liquidGlass) {
        LiquidGlassSurface(modifier = modifier.widthIn(max = 300.dp), shape = shape, tint = tint, backdrop = backdrop) { PillBody() }
    } else {
        Box(modifier.widthIn(max = 300.dp).clip(shape).background(Color.Black.copy(0.5f))) { PillBody() }
    }
}

/** Big Update #3: text-only posts (no image/video) render as a centered,
 *  media-shaped liquid glass card holding just the post text.
 *  Phase 4: when [translationState] has a finished translation, the card shows
 *  either the original or translated text depending on [TranslationState.showingTranslated] —
 *  tapping the text (once a translation exists) calls [onToggleTranslationView]
 *  to flip between them, per the Phase 4 spec ("tapping ... the translated
 *  text toggles original <-> translated"). Note this Text is a *descendant* of
 *  PostContent's main gesture-owning Box (unlike AuthorRow's pill, which is a
 *  sibling — see the sibling zIndex hit-testing note near the top of this
 *  file), so its clickable here does consume taps on it; that's harmless
 *  since the outer gesture's own tap handling (double-tap-to-like, long-press)
 *  is resolved independently at pointer-down time, before any child gets a
 *  chance to consume anything. */
@Composable
private fun TextOnlyPostCard(
    text: String,
    dominantColor: Color,
    translationState: TranslationState? = null,
    onToggleTranslationView: () -> Unit = {},
    // A Textshot with custom emoji can't be shown as text (the emoji would
    // vanish), so it's shown as its posted picture on the same glass card,
    // shaped to the picture's aspect ratio.
    emojiImageUrl: String = "",
    emojiAspectRatio: Float? = null,
    /** The post's facets, as posted — custom emoji facets included. */
    facets: List<kotlinx.serialization.json.JsonElement>? = null,
    /** On the card itself. */
    card: Modifier = Modifier
) {
    // (Landscape: a card of a comfortable reading width, not the window's.)
    val sideways = rememberLandscape()
    if (emojiImageUrl.isNotBlank()) {
        LiquidGlassSurface(
            modifier = Modifier.then(if (sideways) Modifier.widthIn(max = 520.dp) else Modifier)
                .fillMaxWidth(0.94f).aspectRatio((emojiAspectRatio ?: 1f).coerceIn(0.66f, 2f)).then(card),
            shape = RoundedCornerShape(28.dp),
            tint = dominantColor
        ) {
            TextshotEmojiImage(emojiImageUrl, cornerRadius = 28.dp, modifier = Modifier.fillMaxSize())
        }
        return
    }
    val showTranslated = translationState?.status == TranslationStatus.DONE && translationState.showingTranslated
    val displayText = (if (showTranslated) translationState!!.translatedText else text).ifBlank { " " }
    val toggleable = translationState?.status == TranslationStatus.DONE
    // Custom emoji, as in DMs: the pictures draw inline. (Never over a
    // translation — the facets belong to the original text.) The card's
    // shrink-to-fit measures the ":name:" form instead: it runs longer
    // than the pictures, so the size it picks can only ever be safe.
    val emojiSpans = remember(displayText, facets, showTranslated) {
        if (showTranslated) emptyList() else com.mediaviewer.util.EmojiCloud.emojiSpans(displayText, facets)
    }
    val measureText = if (emojiSpans.isEmpty()) displayText
        else com.mediaviewer.util.EmojiCloud.readableText(displayText, facets)
    // The whole text always shows (a long Textshot used to be cut off at 14
    // lines here, while the profile's Text Posts tab showed all of it): the
    // card grows into the space between the author row and the bottom
    // bubbles, the text shrinks until it fits, and only if it still doesn't
    // fit at the smallest size does the card scroll.
    // Sized to fit between the author row (top) and the text + interaction
    // bars (bottom), but centered on the screen itself — only nudged if
    // centering would run it into either (same rule as multi-image grids).
    // (v3: the same at both ends, so it's always exactly in the middle.)
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val topClear = if (v3) TIMELINE_BAR else 104.dp
    val bottomClear = if (v3) topClear else 176.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val baseStyle = LocalTextStyle.current
        val cardWidth = if (sideways) minOf(maxWidth * 0.94f, 640.dp) else maxWidth * 0.94f
        val maxCardHeight = (maxHeight - topClear - bottomClear).coerceAtLeast(160.dp)
        val topClearPx = with(density) { topClear.roundToPx() }
        val bottomClearPx = with(density) { bottomClear.roundToPx() }
        val hPad = 18.dp
        val vPad = 26.dp
        val (fontSizeSp, fits) = remember(measureText, cardWidth, maxCardHeight, baseStyle) {
            val widthPx = with(density) { (cardWidth - hPad * 2).roundToPx() }.coerceAtLeast(1)
            val heightPx = with(density) { (maxCardHeight - vPad * 2).toPx() }
            var size = 19f
            var fitsAtSize = false
            while (size >= 11f) {
                val result = measurer.measure(
                    androidx.compose.ui.text.AnnotatedString(measureText),
                    style = baseStyle.merge(androidx.compose.ui.text.TextStyle(
                        fontSize = size.sp, lineHeight = (size * 1.37f).sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center
                    )),
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = widthPx)
                )
                if (result.size.height <= heightPx) { fitsAtSize = true; break }
                if (size <= 11f) break
                size -= 1f
            }
            size to fitsAtSize
        }
        LiquidGlassSurface(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val h = constraints.maxHeight
                    val centered = (h - placeable.height) / 2
                    val maxTop = (h - bottomClearPx - placeable.height).coerceAtLeast(topClearPx)
                    val top = centered.coerceIn(topClearPx, maxTop)
                    layout(constraints.maxWidth, h) {
                        placeable.place((constraints.maxWidth - placeable.width) / 2, top)
                    }
                }
                .width(cardWidth)
                .heightIn(min = 160.dp, max = maxCardHeight)
                .wrapContentHeight()
                // (On the card as it's seen: a short post's is less tall
                // than the least room it's given above.)
                .then(card),
            shape = RoundedCornerShape(28.dp),
            tint = dominantColor
        ) {
            Box(
                // Scrolls only when even the smallest size can't fit it all,
                // so normal text posts keep their swipe-up/down gestures.
                Modifier.then(if (fits) Modifier else Modifier.verticalScroll(rememberScrollState()))
                    .padding(horizontal = hPad, vertical = vPad).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (emojiSpans.isEmpty() && remember(displayText, facets) { com.mediaviewer.util.PostLinks.of(displayText, facets).isEmpty() }) {
                    Text(
                        displayText,
                        color = Color.White, fontSize = fontSizeSp.sp, lineHeight = (fontSizeSp * 1.37f).sp,
                        fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                        modifier = if (toggleable) {
                            Modifier.clickable(
                                indication = null, interactionSource = remember { MutableInteractionSource() },
                                onClick = onToggleTranslationView
                            )
                        } else Modifier
                    )
                } else {
                    // (DmMessageText falls back to plain text on its own
                    // when the spans are empty; here they aren't.)
                    DmMessageText(
                        displayText, facets,
                        color = Color.White, fontSize = fontSizeSp.sp, lineHeight = (fontSizeSp * 1.37f).sp,
                        textAlign = TextAlign.Center, fontWeight = FontWeight.Medium, links = linkInk(dominantColor),
                        modifier = if (toggleable) {
                            Modifier.clickable(
                                indication = null, interactionSource = remember { MutableInteractionSource() },
                                onClick = onToggleTranslationView
                            )
                        } else Modifier
                    )
                }
            }
        }
    }
}

/** What the Timeline draws for [this]: a quote repost has no picture or video of
 *  its own in the middle (the quoted post's is drawn inside [QuotedPostCard]),
 *  and its words are the text bubble's. Everything else is as it is. */
private fun MediaItem.forTimeline(): MediaItem {
    if (quoted == null) return this
    return copy(
        mediaUrl = "", thumbUrl = "", isVideo = false, videoPlaylistUrl = null, mediaGroup = emptyList(),
        isPoll = false, isTextshot = false, textshotImageUrl = "", captionText = text
    )
}

/**
 * The post a quote repost quotes, as a bubble in the middle of the Timeline:
 * its author's icon and name on top, then its picture or video (a still with a
 * play badge) and/or its words. It's edge to edge with the author row, text
 * bubble and interaction bar (the same 10.dp in), and sits centered between
 * them like the other cards. Tapping it opens the quoted post in front.
 */
@Composable
private fun QuotedPostCard(quoted: QuotedPost, tint: Color, blurred: Boolean, card: Modifier = Modifier, onOpen: () -> Unit) {
    val sideways = rememberLandscape()
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val topClear = if (v3) TIMELINE_BAR else 104.dp
    val bottomClear = if (v3) topClear else 176.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val cardWidth = if (sideways) minOf(maxWidth - 20.dp, 560.dp) else maxWidth - 20.dp
        // Centered on the screen itself, so the larger clearance applies both sides.
        val maxCardHeight = (maxHeight - maxOf(topClear, bottomClear) * 2).coerceAtLeast(160.dp)
        val topClearPx = with(density) { topClear.roundToPx() }
        val bottomClearPx = with(density) { bottomClear.roundToPx() }
        val pad = 14.dp
        val hasText = quoted.text.isNotBlank()
        val innerWidth = cardWidth - pad * 2
        // The picture's room: what's left of the card after the author line
        // and (when there are words) a few lines of them.
        val mediaMaxHeight = (maxCardHeight - pad * 2 - 46.dp - if (hasText) 92.dp else 0.dp).coerceAtLeast(120.dp)
        val aspect = (quoted.aspectRatio ?: 1f).coerceIn(0.75f, 1.9f)
        val mediaHeight = minOf(innerWidth / aspect, mediaMaxHeight)
        LiquidGlassSurface(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val h = constraints.maxHeight
                    val centered = (h - placeable.height) / 2
                    val top = centered.coerceAtLeast(0)
                    layout(constraints.maxWidth, h) {
                        placeable.place((constraints.maxWidth - placeable.width) / 2, top)
                    }
                }
                .then(card)
                .width(cardWidth)
                .heightIn(max = maxCardHeight)
                .wrapContentHeight()
                .quickTap(quoted.uri) { onOpen() },
            shape = RoundedCornerShape(24.dp),
            tint = postCardTint(tint)
        ) {
            Column(Modifier.fillMaxWidth().padding(pad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Whose post it is.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (quoted.author.avatarUrl != null) {
                        IconPicture(quoted.author.did, quoted.author.avatarUrl, Modifier.size(32.dp).clip(iconShape(quoted.author.did)))
                    } else {
                        Box(
                            Modifier.size(32.dp).clip(iconShape(quoted.author.did)).background(Color.White.copy(0.14f)),
                            contentAlignment = Alignment.Center
                        ) { Text(quoted.author.displayName.take(1).uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            quoted.author.displayName.ifBlank { quoted.author.handle }, color = Color.White, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "@${quoted.author.handle}", color = Color.White.copy(0.7f), fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Filled.FormatQuote, contentDescription = null, tint = Color.White.copy(0.5f), modifier = Modifier.size(20.dp))
                }
                // Its picture, or the still of its video.
                if (quoted.hasMedia) {
                    Box(
                        Modifier.fillMaxWidth().height(mediaHeight).clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(0.28f))
                    ) {
                        AsyncImage(
                            model = quoted.thumbUrl.ifBlank { quoted.mediaUrl }, contentDescription = quoted.altText.ifBlank { null },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().then(if (blurred) Modifier.blur(60.dp) else Modifier)
                        )
                        if (quoted.isVideo) {
                            Box(
                                Modifier.align(Alignment.Center).size(50.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(0.45f)),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp)) }
                        }
                        if (quoted.mediaCount > 1) {
                            Row(
                                Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(0.55f)).padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                Text("${quoted.mediaCount}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                // Its words: a few lines under a picture, more when they're all there is.
                if (hasText) {
                    Text(
                        quoted.text, color = Color.White.copy(0.95f),
                        fontSize = if (quoted.hasMedia) 14.sp else 16.sp, lineHeight = if (quoted.hasMedia) 19.sp else 22.sp,
                        maxLines = if (quoted.hasMedia) 4 else 14, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ─── Author Row ───────────────────────────────────────────────────────────────

/** Top of the post: one bubble with the author's icon, display name and
 *  handle (the post text now lives in its own bubble above the interaction
 *  bar — see [PostTextBubble]), and the Follow button, both the same height. */
@Composable
private fun AuthorRow(
    item: MediaItem, appMode: AppMode, onToggleFollow: () -> Unit, onTapAuthor: () -> Unit,
    modifier: Modifier, liquidGlass: Boolean, dominantColor: Color, backdrop: GlassBackdrop?,
    onHorizontalSwipe: (Float) -> Unit = {},
    followEnabled: Boolean = true,
    /** Your own post: the Follow button doesn't react. */
    ownPost: Boolean = false
) {
    val author = item.author
    val pillShape = RoundedCornerShape(14.dp)

    @Composable
    fun PillContent() {
        Row(
            modifier = Modifier.fillMaxHeight().padding(start = 4.dp, end = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // (v2: always round here, the square icon from Edit Profile is
            // only shown on profile pages.)
            val iconShape = iconShape(author.did)
            if (author.avatarUrl != null) {
                IconPicture(author.did, author.avatarUrl, Modifier.size(22.dp).clip(iconShape))
            } else {
                Box(Modifier.size(22.dp).clip(iconShape).background(Color.White.copy(0.12f)))
            }
            Text(author.displayName, color = Color.White, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp))
            if (appMode == AppMode.BLUESKY) {
                Text("@${author.handle}", color = if (liquidGlass) Color.White.copy(0.75f) else DimGray,
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    Row(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 6.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // This bubble sits above (not inside) the post's own gesture area, so
        // a horizontal swipe that starts on it is handled here the same way.
        val pillModifier = Modifier
            .weight(1f, fill = false)
            .tipAnchor("tl.author")
            .fillMaxHeight()
            .heightIn(min = 30.dp)
            .clip(pillShape)
            .horizontalSwipeWatcher(onHorizontalSwipe)
            .clickable(
                indication = null, interactionSource = remember { MutableInteractionSource() },
                onClick = onTapAuthor
            )
        if (liquidGlass) {
            LiquidGlassSurface(modifier = pillModifier, shape = pillShape, tint = dominantColor, backdrop = backdrop) { PillContent() }
        } else {
            Box(pillModifier.background(Color.Black.copy(alpha = 0.55f))) { PillContent() }
        }

        // (v3: no greyed-out Follow on your own post, only the name.)
        if (!ownPost || !com.mediaviewer.util.UiToggles.v3Ui) Spacer(Modifier.width(8.dp))

        // Shared with the profile page's follow button (see FollowButton in
        // GlassTheme.kt) so both look and behave identically.
        if (!ownPost || !com.mediaviewer.util.UiToggles.v3Ui) FollowButton(
            isFollowing = author.isFollowing,
            liquidGlass = liquidGlass,
            tint = dominantColor,
            backdrop = backdrop,
            onClick = onToggleFollow,
            modifier = Modifier.fillMaxHeight().heightIn(min = 30.dp).tipAnchor("tl.follow"),
            enabled = followEnabled,
            clickable = !ownPost
        )
    }
}

/**
 * v3: whose post it is, in a bar from edge to edge at the top of the screen.
 * It starts behind the camera; what's in it is below that, as tall as the
 * closed text bar at the other end. A tap opens their profile.
 */
@Composable
private fun TimelineTopBar(
    item: MediaItem, tint: Color, cutout: Dp, onTapAuthor: () -> Unit, onTapReposter: (AuthorInfo) -> Unit, onHorizontalSwipe: (Float) -> Unit,
    /** null: no Follow button (your own post). */
    onToggleFollow: (() -> Unit)?, followEnabled: Boolean
) {
    val author = item.author
    val tap = rememberHapticTap()
    // (Its top is the screen's edge: the light is along its bottom, where the post is.)
    androidx.compose.material3.ProvideTextStyle(v3GlassText()) { CompositionLocalProvider(LocalGlassLight provides GlassLight.BOTTOM) {
        Row(
            Modifier.fillMaxWidth().flightOver().horizontalSwipeWatcher(onHorizontalSwipe).v3Glass(tint, edges = GlassEdges.TOP_AND_BOTTOM).padding(top = cutout).height(TIMELINE_BAR),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.weight(1f).fillMaxHeight().tipAnchor("tl.author")
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { tap(); onTapAuthor() }
                    .padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!item.isBlocked) {
                    if (author.avatarUrl != null) IconPicture(author.did, author.avatarUrl, Modifier.size(28.dp).clip(iconShape(author.did))) else Box(Modifier.size(28.dp).clip(iconShape(author.did)).background(Color.Black), contentAlignment = Alignment.Center) {
                        // (An artist on e621 has no picture.)
                        com.mediaviewer.ui.theme.PlainText(author.handle.take(1).uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    NameAndHandle {
                        Text(
                            author.displayName.ifBlank { author.handle }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (author.handle.isNotBlank() && item.e621PostId == null) Text(
                            "@${author.handle}", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            // Who reposted it into this feed: their picture, beside a Repost.
            // (A quote's is whose post it is: they're at the start already.)
            item.sentByAuthor?.takeIf { item.sentByIsRepost && !item.isBlocked && it.did != author.did }?.let { reposter ->
                Row(
                    Modifier.fillMaxHeight().clickable { tap(); onTapReposter(reposter) }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Default.Repeat, contentDescription = com.mediaviewer.i18n.tr("Reposted by") + " " + reposter.displayName.ifBlank { reposter.handle },
                        tint = Color.White, modifier = Modifier.size(18.dp)
                    )
                    IconPicture(reposter.did, reposter.avatarUrl, Modifier.size(24.dp).clip(iconShape(reposter.did)).background(Color.Black))
                }
            }
            if (onToggleFollow != null) Box(
                Modifier.width(TIMELINE_BUTTON).fillMaxHeight().tipAnchor("tl.follow").graphicsLayer { alpha = if (followEnabled) 1f else 0.4f }
                    .clickable { tap(); onToggleFollow() },
                contentAlignment = Alignment.Center
            ) {
                val mutual = author.isMutual
                Crossfade(author.isFollowing to mutual, animationSpec = motion(), label = "follow") { (following, isMutual) ->
                    Icon(
                        followGlyph(following, isMutual),
                        contentDescription = com.mediaviewer.i18n.tr(if (following) "Unfollow" else "Follow"), tint = Color.White, modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    } }
}

/** How wide v3's Timeline buttons are. */
private val TIMELINE_BUTTON = 48.dp

/**
 * v3: a post's buttons, one on top of the other at the bottom right, the last
 * one level with the closed text bar beside it.
 */
@Composable
private fun TimelineButtons(
    item: MediaItem, appMode: AppMode, tint: Color, interactionsBlocked: Boolean, moreOpen: Boolean, repostOpen: Boolean,
    onLike: () -> Unit, onLikeCenter: (Offset) -> Unit,
    onRepost: () -> Unit, onQuoteRepost: () -> Unit, onRepostBounds: (Offset, IntSize) -> Unit,
    onBookmark: () -> Unit, onShare: () -> Unit, onMore: () -> Unit, onMoreBounds: (Offset, IntSize) -> Unit,
    onVote: (Int) -> Unit, onDownload: () -> Unit, onUnblock: () -> Unit,
    /** What's on the back of the buttons, for More. */
    more: List<BubbleAction>,
    /** Reduced Animations: they just change. */
    still: Boolean
) {
    val fill = v3Fill(tint)
    // (Its own for every post: going to the next one isn't a press.)
    key(item.id) {
        if (item.isBlocked) FlippingButtons(listOf(TimelineButton(ButtonMove.FLIP, Icons.Default.Block, "Unblock", on = true, onClick = onUnblock)), emptyList(), false, {}, tint, still)
        else if (appMode != AppMode.BLUESKY) FlippingButtons(
            listOf(
                TimelineButton(ButtonMove.FALL, Icons.Default.Download, "Download", on = item.isDownloaded, again = com.mediaviewer.util.PostDownloads.again(item.id), onClick = onDownload),
                TimelineButton(ButtonMove.SPIN, Icons.Outlined.StarBorder, "Favorite", on = item.isBookmarked, onIcon = Icons.Filled.Star, onClick = onBookmark),
                TimelineButton(ButtonMove.FALL, Icons.Default.ArrowDownward, "Downvote", on = item.e621UserVote == -1) { onVote(-1) },
                TimelineButton(ButtonMove.RISE, Icons.Default.ArrowUpward, "Upvote", on = item.e621UserVote == 1) { onVote(1) }
            ), emptyList(), false, {}, tint, still
        )
        else FlippingButtons(
            listOf(
                TimelineButton(
                    ButtonMove.TURN, Icons.Default.Menu, "More", tip = "tl.more",
                    place = Modifier.onGloballyPositioned { onMoreBounds(it.positionInRoot(), it.size) }, onClick = onMore
                ),
                TimelineButton(ButtonMove.FALL, Icons.Default.Download, "Download", on = item.isDownloaded, again = com.mediaviewer.util.PostDownloads.again(item.id), tip = "tl.download", onClick = onDownload),
                TimelineButton(ButtonMove.FLIP, Icons.Default.Send, "Share", eachPress = true, tip = "tl.send", onClick = onShare),
                TimelineButton(ButtonMove.RISE, Icons.Outlined.BookmarkBorder, "Save", on = item.isBookmarked, onIcon = Icons.Filled.Bookmark, tip = "tl.save", onClick = onBookmark),
                TimelineButton(
                    ButtonMove.TURN, Icons.Default.Repeat, "Repost", on = item.isReposted || item.isQuoteReposted, open = repostOpen, openIcon = Icons.Default.Close,
                    tip = "tl.repost", enabled = !interactionsBlocked, place = Modifier.onGloballyPositioned { onRepostBounds(it.positionInRoot(), it.size) },
                    onLongClick = onQuoteRepost, onClick = onRepost
                ),
                TimelineButton(
                    ButtonMove.SPIN, Icons.Outlined.FavoriteBorder, "Like", on = item.isLiked, onIcon = Icons.Filled.Favorite, tip = "tl.like",
                    enabled = !interactionsBlocked, place = Modifier.onGloballyPositioned { onLikeCenter(it.boundsInRoot().center) }, onClick = onLike
                )
            ), more, moreOpen, onMore, tint, still
        )
    }
}

/** One more button, at the bottom left of theirs. [first]: the one with
 *  nothing beside it. */
@Composable
private fun TimelineCell(icon: ImageVector, label: String, tint: Color, first: Boolean = false, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, spring(), label = "timelineCell")
    Box(
        Modifier.size(TIMELINE_BUTTON, TIMELINE_BAR)
            .v3Glass(tint, if (first) RoundedCornerShape(topStart = 12.dp) else RectangleShape)
            .clickable(interactionSource = press, indication = null) { tap(); onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = com.mediaviewer.i18n.tr(label), tint = Color.White, modifier = Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale }) }
}

/** One of them. */
internal class TimelineButton(
    val move: ButtonMove, val icon: ImageVector, val label: String, val on: Boolean = false, val onIcon: ImageVector = icon,
    val open: Boolean = false, val openIcon: ImageVector? = null,
    /** Nothing to turn on: it plays on every press. */
    val eachPress: Boolean = false,
    /** Goes up each time it's done once more while it's on already, wherever
     *  that was asked for (this button or the shortcuts wheel): it plays then. */
    val again: Int = 0,
    val tip: String? = null, val enabled: Boolean = true, val place: Modifier = Modifier,
    val onLongClick: (() -> Unit)? = null, val onClick: () -> Unit
)

/** How long after the one under it each button turns around. */
private const val FLIP_AFTER = 38L
/** How long the last button's spin takes to settle, so More can be tapped again. */
private const val FLIP_SETTLE = 560L

/**
 * The column itself: [front], bottom one first, and on their backs what More
 * has ([back], top one first) with a Close under it. Opened, each spins
 * around to its other side, one after the other from the bottom, and where
 * there are more on the back they all move up to let the rest in from below.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun FlippingButtons(
    front: List<TimelineButton>, back: List<BubbleAction>, open: Boolean, onClose: () -> Unit, tint: Color, still: Boolean,
    /** On a page, not over a picture: there's nothing to see through them. */
    solid: Boolean = false,
    /** What the last one does on the back. */
    close: BubbleAction = BubbleAction("Close", icon = Icons.Default.Close) {}
) {
    val fill = v3Fill(tint)
    val tap = rememberHapticTap()
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val scope = rememberCoroutineScope()
    // (Over a picture, one column of glass: each bends only at its free left
    // side, and the top one at its top too.)
    fun Modifier.filled(shape: Shape, top: Boolean) = if (solid) v3Surface(tint, filled = true, shape = shape)
        else v3Glass(tint, shape, if (top) GlassEdges.COLUMN_TOP else GlassEdges.COLUMN)
    val backs = if (back.isEmpty()) emptyList() else listOf(close) + back.asReversed()
    val up = (backs.size - front.size).coerceAtLeast(0)
    val step = TIMELINE_BAR + 1.dp
    val spots = maxOf(front.size + up, backs.size)
    // (Spam on More used to cancel the flip mid-way and leave it stuck.)
    var flipping by remember { mutableStateOf(false) }
    var primed by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (!primed) { primed = true; return@LaunchedEffect }
        flipping = true
        try {
            if (!still) delay((spots - 1).coerceAtLeast(0) * FLIP_AFTER + FLIP_SETTLE)
        } finally {
            flipping = false
        }
    }
    // (Where the column is: a button's glass shows what's under the place
    // its turn has it at, read from here. Its own place, turned on its side
    // halfway, was somewhere else entirely, and the glass went wrong.)
    val column = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val stepPx = with(LocalDensity.current) { step.toPx() }
    val barPx = with(LocalDensity.current) { TIMELINE_BAR.toPx() }
    // (Always as tall as the front: what's above it stays where it is.)
    Box(Modifier.width(TIMELINE_BUTTON).height(step * front.size - 1.dp).tipAnchor("tl.actions").onPlaced { column[0] = it }, contentAlignment = Alignment.BottomCenter) {
        for (spot in 0 until spots) key(spot) {
            // [spot]: where it is once they're turned, from the bottom.
            val button = front.getOrNull(spot - up)
            val action = backs.getOrNull(spot)
            val turn = remember { Animatable(if (open) 1f else 0f) }
            LaunchedEffect(open) {
                val to = if (open) 1f else 0f
                if (still) { turn.snapTo(to); return@LaunchedEffect }
                if (turn.value == to) return@LaunchedEffect
                delay(spot * FLIP_AFTER)
                runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK) }
                turn.animateTo(to, Motion.spin())
            }
            // (The lock ended: land on the side that's showing, even if a
            // cancelled spin left it halfway.)
            LaunchedEffect(flipping) {
                if (!flipping && primed) turn.snapTo(if (open) 1f else 0f)
            }
            // (Its back is only there once it can be seen, or the post has come to
            // rest: with it, a post being swiped to had twice as many buttons
            // to make before it could move.)
            var hasBack by remember { mutableStateOf(open) }
            LaunchedEffect(open) { if (!open) delay(500); hasBack = true }
            var playing by remember { mutableStateOf(false) }
            var presses by remember { mutableStateOf(0) }
            val press = remember { MutableInteractionSource() }
            val pressed by press.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) 0.86f else 1f, spring(), label = "timelineButton")
            val act by rememberUpdatedState(button?.onClick ?: {})
            val held by rememberUpdatedState(button?.onLongClick)
            // (Nothing on the side that's showing: there's no button there.)
            val there = (if (open) action != null else button != null) && !flipping
            val glassAt: () -> Offset = {
                val c = column[0]?.takeIf { it.isAttached }
                if (c == null) Offset.Zero
                else c.positionInRoot() + Offset(0f, c.size.height - barPx - (spot - up + up * turn.value) * stepPx)
            }
            CompositionLocalProvider(LocalGlassAt provides glassAt) {
            Box(
                Modifier.zIndex(if (playing) 1f else 0f).size(TIMELINE_BUTTON, TIMELINE_BAR).tipAnchor(button?.tip)
                    .graphicsLayer {
                        translationY = -(spot - up + up * turn.value) * step.toPx()
                        rotationY = 180f * turn.value
                        cameraDistance = 14f * density
                    }
                    .then(button?.place ?: Modifier)
                    .then(
                        if (!open && held != null) Modifier.combinedClickable(
                            interactionSource = press, indication = null, enabled = there,
                            onClick = {
                                tap()
                                if (button != null && button.eachPress && !still) { presses++; scope.launch { delay(FLIP_SEEN); act() } } else act()
                            },
                            onLongClick = { tap(); held?.invoke() }
                        ) else Modifier.clickable(interactionSource = press, indication = null, enabled = there) {
                            tap()
                            if (open) {
                                if (spot == 0 || action == null) onClose()
                                else { if (!action.keepOpen) onClose(); action.onClick() }
                            } else if (button != null && button.eachPress && !still) { presses++; scope.launch { delay(FLIP_SEEN); act() } } else act()
                        }
                    )
            ) {
                // (One column: the light is only along the top of the top one.)
                if (button != null) CompositionLocalProvider(LocalGlassLight provides if (spot - up == front.lastIndex) GlassLight.TOP else GlassLight.NONE) { Box(
                    Modifier.fillMaxSize().graphicsLayer { alpha = if (turn.value < 0.5f) 1f else 0f }
                        .filled(if (spot - up == front.lastIndex) RoundedCornerShape(topStart = 12.dp) else RectangleShape, top = spot - up == front.lastIndex)
                        .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (button.enabled) 1f else 0.4f }
                ) { PostButtonIcon(button.move, button.icon, button.on, fill, button.label, still, button.onIcon, presses + button.again, button.open, button.openIcon) { playing = it } } }
                if (action != null && (open || hasBack)) CompositionLocalProvider(LocalGlassLight provides if (spot == backs.lastIndex) GlassLight.TOP else GlassLight.NONE) { Box(
                    // (Seen from behind, so it's turned the right way round again.)
                    Modifier.fillMaxSize().graphicsLayer { rotationY = 180f; alpha = if (turn.value >= 0.5f) 1f else 0f }
                        .filled(if (spot == backs.lastIndex) RoundedCornerShape(topStart = 12.dp) else RectangleShape, top = spot == backs.lastIndex)
                        .graphicsLayer { scaleX = scale; scaleY = scale },
                    contentAlignment = Alignment.Center
                ) {
                    val lit = action.iconTint != null
                    val ink = if (lit) fill else Color.White
                    val size = (if (lit) Modifier.background(Color.White, RoundedCornerShape(12.dp)) else Modifier).size(28.dp).padding(if (lit) 3.dp else 2.dp)
                    if (action.iconContent != null) action.iconContent.invoke(size, ink)
                    else if (action.icon != null) Icon(action.icon, contentDescription = com.mediaviewer.i18n.tr(action.label), tint = ink, modifier = size)
                } }
            }
            }
        }
    }
}

/** Watches a touch on a bubble that sits above the post's own gesture area
 *  (so the post never sees it): a clear horizontal swipe is claimed — so the
 *  bubble's own tap/scroll don't also fire — and handed to [onSwipe] with its
 *  total distance, exactly like a swipe anywhere else on the post. */
private fun Modifier.horizontalSwipeWatcher(onSwipe: (Float) -> Unit): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var totalX = 0f; var totalY = 0f
        var claimed = false
        var vertical = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            val d = change.positionChange()
            totalX += d.x; totalY += d.y
            if (!claimed && !vertical) {
                if (abs(totalX) > viewConfiguration.touchSlop && abs(totalX) > abs(totalY) * 1.2f) claimed = true
                else if (abs(totalY) > viewConfiguration.touchSlop) vertical = true
            }
            if (claimed) change.consume()
        }
        if (claimed && abs(totalX) > 80f) onSwipe(totalX)
    }
}

/** A tap that ignores drags (unlike detectTapGestures, which still fires
 *  after a swipe that stayed inside the element) and long presses. Nothing
 *  is consumed, so the post's own gestures (double-tap to like, swipes)
 *  keep working over it. */
private fun Modifier.quickTap(key: Any?, onTap: () -> Unit): Modifier = this.pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var moved = false
        var upAt = -1L
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } > 1) moved = true
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
            if (!change.pressed) { upAt = change.uptimeMillis; break }
        }
        if (!moved && upAt >= 0 && upAt - down.uptimeMillis < 400L) onTap()
    }
}

// ─── Post text bubble ─────────────────────────────────────────────────────────

/** The post's text, in its own edge-to-edge bubble right above the
 *  interaction bar: one line (ending in "…" when there's more) until tapped,
 *  then it grows upward — its bottom edge never moves — to show all of it;
 *  tap again to shrink it back down. */
@Composable
private fun PostTextBubble(
    text: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    reducedAnimations: Boolean,
    onHorizontalSwipe: (Float) -> Unit,
    modifier: Modifier = Modifier,
    /** Text that should sit centered (the "add to folder" prompt). */
    centeredText: String? = null,
    /** The counts and date shown under the full text (null: none). */
    stats: PostBubbleStats? = null,
    /** The post's facets, as posted — custom emoji facets included, so
     *  the bubble draws the pictures inline (as DMs do). Only ever the
     *  post's own text's facets: the caller passes null whenever the
     *  bubble is showing anything else (the folder prompt, a
     *  translation), and Body drops them for the prompt too. */
    facets: List<kotlinx.serialization.json.JsonElement>? = null
) {
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    // (v3: at the screen's edges but for the top right, where the buttons are.)
    val shape = if (v3) RoundedCornerShape(topEnd = 12.dp) else RoundedCornerShape(18.dp)
    val density = LocalDensity.current
    val progress = remember { Animatable(if (expanded) 1f else 0f) }
    // v3: it can be pulled open and shut too. It follows the finger, and
    // let go it finishes the way it was going.
    val dragScope = rememberCoroutineScope()
    var travel by remember { mutableIntStateOf(0) }
    var thrown by remember { mutableFloatStateOf(0f) }
    // From 0 (a tap, or a pull that had stopped) to 1 (a hard flick).
    var force by remember { mutableFloatStateOf(0f) }
    var letGo by remember { mutableIntStateOf(0) }
    // How far a full length past either end is, so that a short text swings
    // as visibly as a long one.
    val swing = with(density) { 90.dp.toPx() }
    val pull = rememberDraggableState { dy ->
        if (travel > 0) dragScope.launch {
            val p = progress.value
            // (Past the end it still gives, but pulls back.)
            val step = if (p >= 1f && dy < 0f) -dy * 0.35f / maxOf(travel.toFloat(), swing) else -dy / travel
            progress.snapTo((p + step).coerceIn(0f, 1.4f))
        }
    }
    LaunchedEffect(expanded, letGo) {
        val target = if (expanded) 1f else 0f
        if (reducedAnimations) progress.snapTo(target)
        // (v3: how much it bounces is how fast it was thrown.)
        else progress.animateTo(
            target, if (v3) com.mediaviewer.ui.theme.Motion.bounce(force) else spring(dampingRatio = 0.86f, stiffness = 340f), initialVelocity = thrown
        )
        thrown = 0f; force = 0f
    }
    val bubbleModifier = modifier
        .tipAnchor("tl.text")
        .clip(shape)
        .horizontalSwipeWatcher(onHorizontalSwipe)
        .then(if (!v3) Modifier else Modifier.draggable(
            pull, Orientation.Vertical, enabled = text != centeredText,
            onDragStopped = { velocity ->
                // (Up is a negative speed, and opens it.)
                val flung = abs(velocity) > with(density) { 300.dp.toPx() }
                val open = if (flung) velocity < 0f else progress.value > 0.5f
                // (Capped: a hard flick swings further, but never off the screen.)
                thrown = if (travel > 0) (-velocity / travel).coerceIn(-9f, 9f) else 0f
                force = (abs(velocity) / with(density) { 2600.dp.toPx() }).coerceIn(0f, 1f)
                if (open != expanded) onToggle() else letGo++
            }
        ))
        .clickable(
            indication = null, interactionSource = remember { MutableInteractionSource() },
            onClick = onToggle
        )

    @Composable
    fun Body() {
        val style = androidx.compose.ui.text.TextStyle(
            color = Color.White.copy(alpha = 0.95f), fontSize = 13.sp, lineHeight = 18.sp,
            fontFamily = if (com.mediaviewer.util.UiToggles.v3Ui) androidx.compose.material3.LocalTextStyle.current.fontFamily else null
        )
        // Both versions are laid out; the bubble's height slides between the
        // one-line height and the full height (the column it sits in is
        // anchored at the bottom, so it grows upward) while the two
        // cross-fade.
        Layout(
            content = {
                // Cross-fades when the text itself changes (the "Tap to Add
                // Saved Post to Folder" prompt and back) — the bubble keeps
                // its shape.
                Crossfade(text, animationSpec = tween(260), label = "bubbleTextOne") { t ->
                    // Custom emoji draw as pictures, as in DMs — never
                    // over the folder prompt (its text isn't the post's).
                    DmMessageText(
                        t, if (t == centeredText) null else facets,
                        color = Color.White.copy(alpha = 0.95f), fontSize = 13.sp, lineHeight = 18.sp,
                        modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = if (t == centeredText) TextAlign.Center else TextAlign.Start
                    )
                }
                Crossfade(text, animationSpec = tween(260), label = "bubbleTextFull") { t ->
                    Column(Modifier.fillMaxWidth()) {
                        DmMessageText(
                            t, if (t == centeredText) null else facets,
                            color = Color.White.copy(alpha = 0.95f), fontSize = 13.sp, lineHeight = 18.sp,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = if (t == centeredText) TextAlign.Center else TextAlign.Start,
                            links = if (t == centeredText) null else linkInk(tint)
                        )
                        if (stats != null && t != centeredText) PostStatsRow(stats, style)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (v3) 12.dp else 14.dp, vertical = if (v3) 11.dp else 10.dp)
        ) { measurables, constraints ->
            val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
            val one = measurables[0].measure(loose)
            val full = measurables[1].measure(loose)
            travel = full.height - one.height
            val p = progress.value.coerceIn(if (v3) -1f else 0f, if (v3) 1.6f else 1.1f)
            val h = if (v3) (one.height + travel * p.coerceIn(0f, 1f) + (p - 1f).coerceAtLeast(0f) * swing +
                // (Shut, it dips a little into the dock.)
                p.coerceAtMost(0f) * swing * 0.4f).roundToInt().coerceAtLeast(one.height / 2)
            else (one.height + (full.height - one.height) * p).roundToInt().coerceAtLeast(one.height)
            layout(constraints.maxWidth, h) {
                one.placeWithLayer(0, 0) { alpha = (1f - p * 4f).coerceIn(0f, 1f) }
                full.placeWithLayer(0, 0) { alpha = ((p - 0.08f) * 4f).coerceIn(0f, 1f) }
            }
        }
    }

    // (v4: only its top bends; it stands on the dock, from the screen's edge.)
    if (v3) Box(bubbleModifier.v3Glass(tint, shape, GlassEdges.TOP)) { androidx.compose.material3.ProvideTextStyle(v3GlassText()) { Body() } }
    else if (liquidGlass) {
        LiquidGlassSurface(modifier = bubbleModifier, shape = shape, tint = tint, backdrop = backdrop) { Body() }
    } else {
        Box(bubbleModifier.background(Color.Black.copy(alpha = 0.55f))) { Body() }
    }
}

/** The bubble of a post with no text under it (a text post, or media
 *  without words): reads "Stats"; tap to fade to the counts and date, tap
 *  again to fade back. */
@Composable
private fun PostStatsBubble(
    stats: PostBubbleStats, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onHorizontalSwipe: (Float) -> Unit, modifier: Modifier = Modifier
) {
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    // (v3: at the screen's edges but for the top right, where the buttons are.)
    val shape = if (v3) RoundedCornerShape(topEnd = 12.dp) else RoundedCornerShape(18.dp)
    val style = androidx.compose.ui.text.TextStyle(
            color = Color.White.copy(alpha = 0.95f), fontSize = 13.sp, lineHeight = 18.sp,
            fontFamily = if (com.mediaviewer.util.UiToggles.v3Ui) androidx.compose.material3.LocalTextStyle.current.fontFamily else null
        )
    var open by remember { mutableStateOf(false) }
    val bubbleModifier = modifier.tipAnchor("tl.text").clip(shape).horizontalSwipeWatcher(onHorizontalSwipe)
        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { open = !open }
    @Composable
    fun Body() {
        // (v3's bar is only as tall as the counts, so they're simply there.)
        if (v3) Box(Modifier.fillMaxWidth().height(TIMELINE_BAR).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { PostStatsRow(stats, style, gap = 0.dp) }
        else Crossfade(open, animationSpec = tween(240), label = "statsBubble") { showing ->
            if (showing) {
                // (The row's own top gap is for sitting under text; here
                // it's the whole bubble, so it's evened out.)
                Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp)) { PostStatsRow(stats, style) }
            } else {
                Text(
                    "Stats", style = style, maxLines = 1, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
    // (v4: only its top bends; it stands on the dock, from the screen's edge.)
    if (v3) Box(bubbleModifier.v3Glass(tint, shape, GlassEdges.TOP)) { androidx.compose.material3.ProvideTextStyle(v3GlassText()) { Body() } }
    else if (liquidGlass) {
        LiquidGlassSurface(modifier = bubbleModifier, shape = shape, tint = tint, backdrop = backdrop) { Body() }
    } else {
        Box(bubbleModifier.background(Color.Black.copy(alpha = 0.55f))) { Body() }
    }
}

/** What the row at the bottom of an opened text bubble shows. */
private class PostBubbleStats(
    val likes: Int, val reposts: Int, val saves: Int, val comments: Int,
    /** "Oct 10, 2026", or null for none. */
    val date: String?,
    val showCounts: Boolean,
    /** The post's own color for the icons (as the interaction bar's). */
    val iconTint: Color
)

private fun compactCount(n: Int): String = when {
    n >= 1_000_000 -> (n / 100_000).let { "${it / 10}.${it % 10}M" }.replace(".0M", "M")
    n >= 1_000 -> (n / 100).let { "${it / 10}.${it % 10}K" }.replace(".0K", "K")
    else -> n.toString()
}

/** Likes, reposts, saves and comments on the left, the date on the right —
 *  the same size as the post's text. */
@Composable
private fun PostStatsRow(
    stats: PostBubbleStats, textStyle: androidx.compose.ui.text.TextStyle,
    gap: Dp = if (com.mediaviewer.util.UiToggles.v3Ui) 4.dp else 8.dp
) {
    val style = if (com.mediaviewer.util.UiToggles.v3Ui) textStyle.copy(shadow = v3GlassText().shadow) else textStyle
    Row(
        Modifier.fillMaxWidth().padding(top = gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The counts take what room the date leaves (the date is laid out
        // first, so it always shows — on a narrow bubble it used to be the
        // one squeezed out).
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (stats.showCounts) {
                @Composable
                fun Stat(icon: ImageVector, count: Int) {
                    Icon(icon, contentDescription = null, tint = stats.iconTint, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(compactCount(count), style = style, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(12.dp))
                }
                Stat(Icons.Filled.Favorite, stats.likes)
                Stat(Icons.Default.Repeat, stats.reposts)
                Stat(Icons.Filled.Bookmark, stats.saves)
                Stat(Icons.Default.ChatBubble, stats.comments)
            }
        }
        if (stats.date != null) Text(stats.date, style = style, maxLines = 1, softWrap = false)
    }
}

// ─── Post status bubbles ─────────────────────────────────────────────────────

/** The tagging status's words, or null when it isn't showing (nothing being
 *  tagged, tagging off, or Settings › Show Tagging Status off). */
internal fun taggingStatusLabelFor(tagPostWhenLiked: Boolean, phase: MainViewModel.LikeTagPhase, pending: Int): String? =
    if ((!tagPostWhenLiked && !com.mediaviewer.util.UiToggles.tagWhenViewed) || !com.mediaviewer.util.UiToggles.showTaggingStatus) null
    else when (phase) {
        MainViewModel.LikeTagPhase.ACTIVATING -> "Activating tagger…"
        MainViewModel.LikeTagPhase.TAGGING -> "Tagging $pending post" + if (pending == 1) "" else "s"
        MainViewModel.LikeTagPhase.IDLE -> null
    }

/** The tagging status bubble. Tagging can run a long while: on an OLED
 *  screen it drifts a few dp and breathes slowly, so it never sits burning
 *  one spot. Tapping it opens the tagging page, following the posts being
 *  tagged; closing that comes back here. */
@Composable
internal fun TaggingStatusPill(
    label: String, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, reducedAnimations: Boolean,
    modifier: Modifier = Modifier, filled: Boolean = false
) {
    val drift = androidx.compose.animation.core.rememberInfiniteTransition(label = "tagPillDrift")
    val dx by drift.animateFloat(-3f, 3f, androidx.compose.animation.core.infiniteRepeatable(tween(23_000, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "tagPillX")
    val dy by drift.animateFloat(-1.5f, 1.5f, androidx.compose.animation.core.infiniteRepeatable(tween(31_000, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "tagPillY")
    val glow by drift.animateFloat(0.72f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(9_000, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "tagPillAlpha")
    StatusPill(
        label = label, spinning = true, liquidGlass = liquidGlass,
        tint = tint, backdrop = backdrop, filled = filled,
        onClick = { LocalOverlays.onOpenTaggingQueue?.invoke() },
        modifier = modifier.graphicsLayer {
            if (!reducedAnimations) { translationX = dx * density; translationY = dy * density; alpha = glow }
        }
    )
}

/** The tagging status on pages other than the Timeline (the Hub, profiles):
 *  centered, growing in and shrinking out like the Timeline's. */
@Composable
internal fun PageTaggingStatus(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, modifier: Modifier = Modifier, filled: Boolean = false) {
    val label = LocalOverlays.taggingStatusLabel
    val reduced = LocalOverlays.reducedAnimations
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        AnimatedStatus(label, reduced) { TaggingStatusPill(it, liquidGlass, tint, backdrop, reduced, filled = filled) }
    }
}

/** A status bubble that grows in when [value] appears (including every time
 *  its post comes on screen) and shrinks smoothly back out when it goes —
 *  still showing its last contents while it does. */
@Composable
private fun <T : Any> RowScope.AnimatedStatus(value: T?, reducedAnimations: Boolean, content: @Composable (T) -> Unit) {
    val holder = remember { arrayOfNulls<Any>(1) }
    if (value != null) holder[0] = value
    val state = remember { MutableTransitionState(false) }
    LaunchedEffect(value != null) { state.targetState = value != null }
    AnimatedVisibility(
        visibleState = state,
        enter = if (reducedAnimations) EnterTransition.None
            // (The space opens up for it, but the bubble itself isn't
            // clipped while it does — it just fades and scales in whole,
            // rounded ends and all.)
            else expandIn(tween(260, easing = FastOutSlowInEasing), expandFrom = Alignment.TopCenter, clip = false) + scaleIn(tween(260), initialScale = 0.85f),
        exit = if (reducedAnimations) ExitTransition.None
            else shrinkOut(tween(240, easing = FastOutSlowInEasing), shrinkTowards = Alignment.TopCenter, clip = false) + scaleOut(tween(240), targetScale = 0.85f)
    ) {
        // The fade is done here, on each thing the bubble draws, rather than
        // by AnimatedVisibility's fadeIn: that draws the bubble into a layer
        // its own size while it's see-through, which cut off its rim and
        // glow at the edges until it was fully in.
        val alpha by transition.animateFloat(
            transitionSpec = { tween(if (targetState == androidx.compose.animation.EnterExitState.Visible) 220 else 180) },
            label = "statusFade"
        ) { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
        @Suppress("UNCHECKED_CAST")
        val shown = (value ?: holder[0]) as T?
        if (shown != null) Box(Modifier.graphicsLayer {
            this.alpha = if (reducedAnimations) 1f else alpha
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
        }) { content(shown) }
    }
}

@Composable
private fun PostStatusRow(
    translation: TranslationState?,
    taggingLabel: String?,
    blockedByAuthor: Boolean,
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    reducedAnimations: Boolean,
    onToggleTranslationView: () -> Unit,
    /** The post was edited in Stellar: an "Edited" bubble that opens its
     *  version history. */
    edited: Boolean = false,
    onOpenEditHistory: () -> Unit = {},
    /** This post's download bubble ("Downloading…", "Downloaded"…). */
    downloadLabel: String? = null,
    downloadRunning: Boolean = false
) {
    // Centered as a group; if they don't all fit, the row scrolls sideways.
    // Left to right: Edited, blocked, trackers, Tagging, Download, and
    // Translation always last (far right).
    // (The scrolling area is always the full width — it clips to its own
    // edges, so if it were only as wide as the bubbles, a bubble appearing
    // would be cut off at the sides while the row grew around it.)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val rowMinWidth = maxWidth
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
    ) {
    Row(
        Modifier.widthIn(min = rowMinWidth).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Top
    ) {
        AnimatedStatus(if (edited) "edited" else null, reducedAnimations) {
            StatusPill(
                label = "Edited", spinning = false, liquidGlass = liquidGlass,
                tint = tint, backdrop = backdrop, onClick = onOpenEditHistory,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        AnimatedStatus(if (blockedByAuthor) "blocked" else null, reducedAnimations) {
            StatusPill(
                label = "This user has you blocked", spinning = false, liquidGlass = liquidGlass,
                tint = tint, backdrop = backdrop, onClick = null,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        // VRM mode's trackers downloading (keeps going if VRM mode is left).
        AnimatedStatus(com.mediaviewer.util.TrackerDownload.label, reducedAnimations) { label ->
            StatusPill(
                label = label, spinning = true, liquidGlass = liquidGlass,
                tint = tint, backdrop = backdrop, onClick = null,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        AnimatedStatus(taggingLabel, reducedAnimations) { label ->
            TaggingStatusPill(label, liquidGlass, tint, backdrop, reducedAnimations, Modifier.padding(bottom = 4.dp))
        }
        // This post downloading (normally or as a GIF), then done.
        AnimatedStatus(downloadLabel, reducedAnimations) { label ->
            StatusPill(
                label = label, spinning = downloadRunning, liquidGlass = liquidGlass,
                tint = tint, backdrop = backdrop, onClick = null,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        AnimatedStatus(translation, reducedAnimations) { t ->
            TranslationIndicatorPill(
                state = t, liquidGlass = liquidGlass, dominantColor = tint, backdrop = backdrop,
                onClick = onToggleTranslationView, modifier = Modifier.padding(bottom = 4.dp)
            )
        }
    }
    }
    }
}

// ─── Multi-image posts ────────────────────────────────────────────────────────

/** How many tiles go in each row for [count] images (2 → 2; 3 → 2·1;
 *  4 → 2·2; 5 → 2·2·1; 6 → 2·2·2; 7/8/9 → 3·3·(1/2/3); 10+ → 3·3·3, the
 *  9th showing "+N" for the rest). */
private fun gridRowsFor(count: Int): List<Int> = when {
    count <= 1 -> listOf(1)
    count == 2 -> listOf(2)
    count == 3 -> listOf(2, 1)
    count == 4 -> listOf(2, 2)
    count == 5 -> listOf(2, 2, 1)
    count == 6 -> listOf(2, 2, 2)
    // Seven: two across, three down, the sixth saying "+1".
    count == 7 -> listOf(2, 2, 2)
    count == 8 -> listOf(3, 3, 2)
    else -> listOf(3, 3, 3)
}

/** Every image of a multi-image post at once: rounded squares with the
 *  author's profile color as their outline (v3's one corner, a hairline and
 *  small even gaps), centered in the space between the author row and the bottom
 *  bubbles. */
@Composable
private fun MultiImageGrid(
    postId: String,
    images: List<MediaGroupItem>,
    outline: Color,
    blurred: Boolean,
    alpha: Float,
    hiddenIndex: Int?,
    onTileBounds: (Int, Rect) -> Unit,
    onAspect: (Int, Float) -> Unit,
    onTap: (Int) -> Unit
) {
    val context = LocalContext.current
    val count = images.size
    val landscape = rememberLandscape()
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val shape = RoundedCornerShape(if (v3) 12.dp else 16.dp)
    val rim = remember(outline) {
        solidOr(outline) { Brush.linearGradient(listOf(shade(outline, Color.White, 0.35f), outline, shade(outline, Color.White, 0.2f))) }
    }
    // The tiles are sized to fit between the author bubble (top) and the
    // text + interaction bars (bottom), but the group itself sits centered
    // on the screen — only nudged up/down if centering would run it into
    // either of those.
    // (Landscape: the author row and the bars sit off to the sides, so the
    // tiles get nearly the full height, in as many rows as makes them biggest.)
    // (v3: the same at both ends, so it's always exactly in the middle.)
    val topClear = if (v3) TIMELINE_BAR else if (landscape) 76.dp else 104.dp
    val bottomClear = if (v3) topClear else if (landscape) 76.dp else 176.dp
    BoxWithConstraints(
        // (Portrait: edged like the text bubble and bars under it.)
        Modifier.fillMaxSize().padding(horizontal = if (v3) PROFILE_EDGE else if (landscape) 16.dp else 12.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        val gap = if (v3) PROFILE_EDGE else 8.dp
        fun cellFor(rows: List<Int>): Dp {
            val cols = rows.maxOrNull() ?: 1
            val cellW = (maxWidth - gap * (cols - 1)) / cols
            val cellH = (maxHeight - topClear - bottomClear - gap * (rows.size - 1)) / rows.size
            return minOf(cellW, cellH)
        }
        val rows = remember(count, landscape, maxWidth, maxHeight) {
            if (!landscape) gridRowsFor(count)
            else {
                fun split(n: Int, r: Int): List<Int> {
                    // r rows, the earlier ones taking any extra.
                    val base = n / r
                    val extra = n % r
                    return List(r) { base + if (it < extra) 1 else 0 }.filter { it > 0 }
                }
                val n = count.coerceIn(1, 9)
                val grouped = (1..3).map { split(n, it) }
                // With 10+ images, a wide 1- or 2-row strip shows the tenth
                // tile on its own; a 3-row grid keeps the 9 + "+N" grouping.
                val strips = if (count >= 10) (1..2).map { split(10, it) } else emptyList()
                (strips + grouped).maxByOrNull { cellFor(it) } ?: listOf(n)
            }
        }
        val starts = remember(rows) { rows.runningFold(0) { acc, n -> acc + n } }
        val shown = rows.sum()
        val cell = cellFor(rows).coerceAtLeast(48.dp)
        // Portrait: the tiles always reach both edges; when the height runs
        // short they get a little wider than tall instead of shrinking away
        // from the edges.
        val cols = rows.maxOrNull() ?: 1
        val cellW = if (landscape) cell else ((maxWidth - gap * (cols - 1)) / cols).coerceAtLeast(cell)
        val groupH = cell * rows.size + gap * (rows.size - 1)
        val centeredTop = (maxHeight - groupH) / 2
        val maxTop = (maxHeight - bottomClear - groupH).coerceAtLeast(topClear)
        val groupTop = centeredTop.coerceIn(topClear, maxTop)
        Column(
            verticalArrangement = Arrangement.spacedBy(gap),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(top = groupTop)
                .graphicsLayer { this.alpha = alpha }
                .then(if (blurred) Modifier.blur(90.dp) else Modifier)
        ) {
            rows.forEachIndexed { r, n ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (k in 0 until n) {
                        val i = starts[r] + k
                        val img = images.getOrNull(i) ?: continue
                        var loaded by remember(postId, i) { mutableStateOf(false) }
                        Box(
                            Modifier
                                .size(cellW, cell)
                                .flightPart(postId, i, ready = { loaded })
                                .onGloballyPositioned { onTileBounds(i, it.boundsInRoot()) }
                                .graphicsLayer { this.alpha = if (hiddenIndex == i) 0f else 1f }
                                .clip(shape)
                                .background(Color.White.copy(alpha = 0.06f))
                                .then(if (v3) Modifier else Modifier.border(2.dp, rim, shape))
                                .quickTap(i) { onTap(i) }
                        ) {
                            if (v3 && !loaded) TinyPicture(img.thumbUrl.ifBlank { img.mediaUrl })
                            AsyncImage(
                                model = if (v3) pictureAt(img.thumbUrl.ifBlank { img.mediaUrl }) else ImageRequest.Builder(context.coilContext).data(img.thumbUrl.ifBlank { img.mediaUrl }).crossfade(true).build(),
                                contentDescription = img.altText.ifBlank { null },
                                contentScale = ContentScale.Crop,
                                onSuccess = { st ->
                                    loaded = true
                                    val d = st.result.image
                                    if (d.width > 0 && d.height > 0) onAspect(i, d.width.toFloat() / d.height)
                                },
                                modifier = Modifier.fillMaxSize().then(if (v3) Modifier else Modifier.padding(2.dp).clip(RoundedCornerShape(14.dp)))
                            )
                            if (i == shown - 1 && count > shown) {
                                Box(
                                    Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    // (How many more there are past the ones showing.)
                                    Text("+${count - shown}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            // (Over the picture, which reaches the corners.)
                            if (v3) Box(Modifier.matchParentSize().border(1.dp, v3Fill(outline), shape))
                        }
                    }
                }
            }
        }
    }
}

/** The biggest rect of aspect [aspect] (w/h) that fits a [w]×[h] box, centered. */
private fun fitRect(aspect: Float, w: Float, h: Float): Rect {
    val a = if (aspect.isFinite() && aspect > 0f) aspect else 1f
    var fw = w
    var fh = w / a
    if (fh > h) { fh = h; fw = h * a }
    val left = (w - fw) / 2f
    val top = (h - fh) / 2f
    return Rect(left, top, left + fw, top + fh)
}

/** A multi-image post's fullscreen viewer: the picked image zooms from its
 *  grid tile to full screen (uncropped), then the images can be swiped
 *  through. [progress] 0 = in its tile, 1 = fullscreen — the zoom flies a
 *  cropped copy between the tile's rect and the image's fitted rect, so it
 *  lands exactly where the uncropped pager page takes over. */
@Composable
private fun MultiImageViewer(
    images: List<MediaGroupItem>,
    pagerState: PagerState,
    flyPage: Int,
    progress: Float,
    settled: Boolean,
    fromRect: Rect?,
    aspectFor: (Int) -> Float?,
    zoomScale: Float,
    zoomOffset: Offset,
    interactive: Boolean,
    onAspect: (Int, Float) -> Unit,
    onTap: () -> Unit,
    /** Swiping past the last image: on to the next post. */
    onOverscrollNext: () -> Unit = {},
    /** Swiping back past the first image: the previous post. */
    onOverscrollPrev: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var pendingClose by remember { mutableStateOf<Job?>(null) }
    val latestZoom = rememberUpdatedState(zoomScale)
    val latestNext = rememberUpdatedState(onOverscrollNext)
    val latestPrev = rememberUpdatedState(onOverscrollPrev)
    BoxWithConstraints(
        Modifier.fillMaxSize()
            // Scrolling past either end of the images moves on to the
            // next/previous post. Watched passively (Initial pass, nothing
            // consumed) so the pager's own swiping is untouched; only a
            // clearly horizontal drag that starts on the first/last image
            // and pushes further out past it counts.
            .pointerInput(interactive, images.size) {
                if (!interactive) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPage = pagerState.currentPage
                    val atStart = startPage == 0 && abs(pagerState.currentPageOffsetFraction) < 0.02f
                    val atEnd = startPage == images.lastIndex && abs(pagerState.currentPageOffsetFraction) < 0.02f
                    var dx = 0f; var dy = 0f
                    var multi = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } > 1) multi = true
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.positionChange()
                        dx += delta.x; dy += delta.y
                        if (!change.pressed) break
                    }
                    if (multi || latestZoom.value > 1.02f) return@awaitEachGesture
                    val threshold = 72.dp.toPx()
                    if (abs(dx) > threshold && abs(dx) > abs(dy) * 1.3f) {
                        if (dx < 0 && atEnd && pagerState.currentPage == images.lastIndex) latestNext.value()
                        else if (dx > 0 && atStart && pagerState.currentPage == 0) latestPrev.value()
                    }
                }
            }
            // A single tap goes back to the grid — held back briefly so a
            // double-tap (like) doesn't also close it.
            .pointerInput(interactive) {
                if (!interactive) return@pointerInput
                var lastTapUp = -1L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // A second tap soon after the first is a double tap (a
                    // like): the first tap's pending close is cancelled, and
                    // this tap mustn't schedule one of its own either.
                    val secondTap = pendingClose != null || (lastTapUp >= 0 && down.uptimeMillis - lastTapUp < 320L)
                    pendingClose?.cancel(); pendingClose = null
                    var moved = false
                    var upAt = -1L
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } > 1) moved = true
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (!change.pressed) { upAt = change.uptimeMillis; break }
                    }
                    if (!moved && upAt >= 0 && upAt - down.uptimeMillis < 400L && zoomScale <= 1.02f) {
                        if (secondTap) lastTapUp = -1L
                        else {
                            lastTapUp = upAt
                            pendingClose = scope.launch { delay(280); pendingClose = null; onTap() }
                        }
                    } else lastTapUp = -1L
                }
            }
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (settled) 1f else 0f }
                .mousePager(pagerState, settled && interactive && zoomScale <= 1.02f),
            userScrollEnabled = settled && interactive && zoomScale <= 1.02f
        ) { page ->
            val img = images[page]
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    if (page == pagerState.currentPage) {
                        scaleX = zoomScale; scaleY = zoomScale
                        translationX = zoomOffset.x; translationY = zoomOffset.y
                    }
                },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(model = img.thumbUrl.ifBlank { img.mediaUrl }, contentDescription = null,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                if (img.mediaUrl.isNotBlank() && img.mediaUrl != img.thumbUrl) {
                    AsyncImage(
                        model = ImageRequest.Builder(context.coilContext).data(img.mediaUrl).crossfade(true).build(),
                        contentDescription = img.altText.ifBlank { null },
                        contentScale = ContentScale.Fit,
                        onSuccess = { st ->
                            val d = st.result.image
                            if (d.width > 0 && d.height > 0) onAspect(page, d.width.toFloat() / d.height)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        if (!settled && fromRect != null && w > 0f && h > 0f) {
            val page = flyPage.coerceIn(0, images.size - 1)
            val img = images[page]
            val tileAspect = if (fromRect.height > 0f) fromRect.width / fromRect.height else 1f
            val end = fitRect(aspectFor(page) ?: tileAspect, w, h)
            val p = progress.coerceIn(0f, 1.2f)
            val left = fromRect.left + (end.left - fromRect.left) * p
            val top = fromRect.top + (end.top - fromRect.top) * p
            val rw = (fromRect.width + (end.width - fromRect.width) * p).coerceAtLeast(1f)
            val rh = (fromRect.height + (end.height - fromRect.height) * p).coerceAtLeast(1f)
            val corner = (16f * (1f - p.coerceIn(0f, 1f))).dp
            Box(
                Modifier
                    .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .size(with(density) { rw.toDp() }, with(density) { rh.toDp() })
                    .clip(RoundedCornerShape(corner))
            ) {
                AsyncImage(model = img.thumbUrl.ifBlank { img.mediaUrl }, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (img.mediaUrl.isNotBlank() && img.mediaUrl != img.thumbUrl) {
                    AsyncImage(model = img.mediaUrl, contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** Replaces the text bubble while a multi-image post's fullscreen viewer is
 *  open: every image as a small square (the current one outlined), tap one
 *  to jump to it or hold and drag along the row to scrub through them. The
 *  arrows at the screen's edges skip to the previous/next post. */
@Composable
private fun ImageSelectorRow(
    images: List<MediaGroupItem>,
    currentPage: Int,
    outline: Color,
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    onSelect: (Int, Boolean) -> Unit,
    onPrevPost: () -> Unit,
    onNextPost: () -> Unit,
    modifier: Modifier = Modifier,
    /** The post is NSFW-blurred: its thumbnails are too. */
    blurred: Boolean = false
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val n = images.size
    if (com.mediaviewer.util.UiToggles.v3Ui) { FlatImageSelector(images, currentPage, tint, onSelect, onPrevPost, onNextPost, modifier, blurred); return }
    val arrowSize = 40.dp
    Row(modifier.padding(horizontal = 6.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        SelectorArrow(Icons.Default.ChevronLeft, "Previous post", liquidGlass, tint, backdrop, arrowSize, onPrevPost)
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            val gap = 5.dp
            val thumb = ((maxWidth - gap * (n - 1)) / n).coerceIn(20.dp, 44.dp)
            val stepPx = with(density) { (thumb + gap).toPx() }
            val latestPage = rememberUpdatedState(currentPage)
            val latestSelect = rememberUpdatedState(onSelect)
            Row(
                Modifier
                    // (Foundation's own scroll, not the mouse-drag one: a
                    // mouse drag here scrubs the pictures, like a finger.)
                    .foundationHorizontalScroll(rememberScrollState())
                    .pointerInput(n, stepPx) {
                        // Tap = jump there; hold (or drag) = scrub along the row.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun indexAt(x: Float) = (x / stepPx).toInt().coerceIn(0, n - 1)
                            var scrubbing = false
                            var last = indexAt(down.position.x)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (!scrubbing) latestSelect.value(last, true)
                                    break
                                }
                                val held = change.uptimeMillis - down.uptimeMillis > 220L
                                val dragged = abs(change.position.x - down.position.x) > viewConfiguration.touchSlop
                                if (!scrubbing && (held || dragged)) {
                                    scrubbing = true
                                    if (last != latestPage.value) latestSelect.value(last, false)
                                    haptic(context)
                                }
                                if (scrubbing) {
                                    val i = indexAt(change.position.x)
                                    if (i != last) {
                                        last = i
                                        latestSelect.value(i, false)
                                        haptic(context)
                                    }
                                    change.consume()
                                }
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                images.forEachIndexed { i, img ->
                    val selected = i == currentPage
                    val thumbScale by animateFloatAsState(if (selected) 1f else 0.86f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "thumbScale")
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        Modifier
                            .size(thumb)
                            .graphicsLayer { scaleX = thumbScale; scaleY = thumbScale; alpha = if (selected) 1f else 0.6f }
                            .clip(shape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) shade(outline, Color.White, 0.3f) else Color.White.copy(alpha = 0.25f),
                                shape
                            )
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context.coilContext).data(img.thumbUrl.ifBlank { img.mediaUrl }).build(),
                            contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().then(if (blurred) Modifier.blur(14.dp) else Modifier)
                        )
                    }
                }
            }
        }
        SelectorArrow(Icons.Default.ChevronRight, "Next post", liquidGlass, tint, backdrop, arrowSize, onNextPost)
    }
}

/**
 * v3: the pictures of a post, in the text bar's place: one flat bar from the
 * screen's edge to the buttons, as the text bar is, its pictures filling it,
 * square and 1dp apart, with the way to the post before and after as cells at
 * its ends. A tap goes to one, holding (or dragging) scrubs along them.
 */
@Composable
private fun FlatImageSelector(
    images: List<MediaGroupItem>, currentPage: Int, tint: Color,
    onSelect: (Int, Boolean) -> Unit, onPrevPost: () -> Unit, onNextPost: () -> Unit,
    modifier: Modifier, blurred: Boolean
) {
    val context = LocalContext.current
    val n = images.size
    val fill = v3Fill(tint)
    val gap = 1.dp
    val tap = rememberHapticTap()
    val latestPage = rememberUpdatedState(currentPage)
    val latestSelect = rememberUpdatedState(onSelect)
    // (The text bar's own shape: its one free corner rounded, beside the buttons.)
    val shape = RoundedCornerShape(topEnd = 12.dp)
    @Composable
    fun Arrow(icon: ImageVector, label: String, onClick: () -> Unit) = Box(
        Modifier.width(TIMELINE_BUTTON).fillMaxHeight().v3Glass(tint, edges = GlassEdges.TOP).clickable { tap(); onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = com.mediaviewer.i18n.tr(label), tint = Color.White, modifier = Modifier.size(26.dp)) }
    Row(modifier.height(SELECTOR_HEIGHT).clip(shape), horizontalArrangement = Arrangement.spacedBy(gap)) {
        Arrow(Icons.Default.ChevronLeft, "Previous post", onPrevPost)
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val stepPx = with(LocalDensity.current) { ((maxWidth + gap) / n).toPx() }
            Row(
                Modifier.fillMaxSize().pointerInput(n, stepPx) {
                    // Tap = go there; hold (or drag) = scrub along the row.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        fun indexAt(x: Float) = (x / stepPx).toInt().coerceIn(0, n - 1)
                        var scrubbing = false
                        var last = indexAt(down.position.x)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) { if (!scrubbing) latestSelect.value(last, true); break }
                            val held = change.uptimeMillis - down.uptimeMillis > 220L
                            val dragged = abs(change.position.x - down.position.x) > viewConfiguration.touchSlop
                            if (!scrubbing && (held || dragged)) {
                                scrubbing = true
                                if (last != latestPage.value) latestSelect.value(last, false)
                                haptic(context)
                            }
                            if (scrubbing) {
                                val i = indexAt(change.position.x)
                                if (i != last) { last = i; latestSelect.value(i, false); haptic(context) }
                                change.consume()
                            }
                        }
                    }
                },
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                images.forEachIndexed { i, img ->
                    val selected = i == currentPage
                    val shown by animateFloatAsState(if (selected) 1f else 0.55f, tween(Motion.QUICK), label = "thumbShown")
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color.Black)) {
                        AsyncImage(
                            model = ImageRequest.Builder(context.coilContext).data(img.thumbUrl.ifBlank { img.mediaUrl }).build(),
                            contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown }.then(if (blurred) Modifier.blur(14.dp) else Modifier)
                        )
                        // (The one showing: outlined in the color, inside its edges.)
                        if (selected) Box(Modifier.matchParentSize().border(2.dp, fill))
                    }
                }
            }
        }
        Arrow(Icons.Default.ChevronRight, "Next post", onNextPost)
    }
}

/** How tall v3's picture bar is: the text bar's height and a little more,
 *  so the pictures can be told apart. */
private val SELECTOR_HEIGHT = 56.dp

@Composable
private fun SelectorArrow(
    icon: ImageVector, description: String, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    size: Dp, onClick: () -> Unit
) {
    val m = Modifier.size(size).clip(CircleShape).clickable(onClick = onClick)
    if (liquidGlass) {
        LiquidGlassSurface(modifier = m, shape = CircleShape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(26.dp))
        }
    } else {
        Box(m.background(Color.Black.copy(0.55f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

// ─── Action Row ───────────────────────────────────────────────────────────────

@Composable
private fun ActionRow(
    item: MediaItem, appMode: AppMode,
    onToggleLike: () -> Unit, onToggleRepost: () -> Unit,
    onToggleBookmark: () -> Unit, onE621Vote: (Int) -> Unit,
    onQuoteRepost: () -> Unit, onDownload: () -> Unit,
    onDownloadGif: () -> Unit, onBlockAccount: () -> Unit, onShare: () -> Unit,
    modifier: Modifier, liquidGlass: Boolean, dominantColor: Color, backdrop: GlassBackdrop?,
    // Items 5-8/1: the "More" menu's expanded/collapsed state and its toggle
    // now live in the caller (PostContent) instead of here — see the doc
    // comment on MoreBubbleMenu for why it's rendered as a sibling there
    // rather than nested inside this composable's own clipped surface.
    moreMenuExpanded: Boolean = false,
    onToggleMoreMenu: () -> Unit = {},
    // Bug fix (item 4 — More stack's right edge didn't line up with the
    // bar's own right edge): the caller used to track this bar's position
    // via `onGloballyPositioned` attached to the *outside* of `modifier`,
    // before the 12dp horizontal / 8dp vertical padding this composable
    // then applies internally around the actual glass pill (in the
    // liquidGlass branch only — see below). That reported the row's full,
    // un-padded bounds, 12dp wider on the right than where the visible
    // glass pill actually ends — exactly the gap the More stack's right
    // edge was visibly missing by. Reporting bounds from *inside*, after
    // that padding's been applied, gives the caller the pill's true visible
    // edge to align against instead.
    onVisibleBoundsChanged: (Offset, IntSize) -> Unit = { _, _ -> },
    /** The More button's own bounds (the More bubbles stand on it). */
    onMoreButtonBounds: (Offset, IntSize) -> Unit = { _, _ -> },
    /** Where the like button's middle is (root coordinates): the like heart starts there. */
    onLikeButtonCenter: (Offset) -> Unit = {},
    /** The author has blocked you: like / repost / quote are greyed out. */
    interactionsBlocked: Boolean = false,
    /** The repost button opens its own little menu (Quote Repost / Repost). */
    repostMenuExpanded: Boolean = false,
    onToggleRepostMenu: () -> Unit = {},
    onRepostButtonBounds: (Offset, IntSize) -> Unit = { _, _ -> },
    /** Add To (lists), where Quote Repost used to be. */
    onAddTo: () -> Unit = {}
) {
    val blockedTint = Color.White.copy(alpha = 0.28f)
    @Composable
    fun RowContent() {
        if (appMode == AppMode.BLUESKY) {
            // Item 9: blocking collapses the whole bar down to a single
            // centered "Unblock" button — every normal action is hidden
            // while an account is blocked, since none of them apply to a
            // blocked account's posts. Tapping anywhere on the bar unblocks.
            if (item.isBlocked) {
                Box(
                    Modifier.fillMaxSize().clickable(onClick = onBlockAccount),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Unblock", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                return
            }
            // An archived post (Launchpad → Archived): the whole bar is one
            // "Add to Profile" button. Holding it offers to delete the
            // archived copy for good instead (tap again to confirm).
            if (com.mediaviewer.util.PostArchive.isArchived(item)) {
                ArchivedPostBar()
                return
            }
            // Item 3: with the old upload placeholder removed from this bar
            // (it moved to the Hub's Return to Feed bar — see
            // ReturnToFeedBar/HubUploadBubble in SettingsSheet.kt), every
            // remaining button is just spread evenly across the full row —
            // the same single flat SpaceEvenly Row the e621 branch below
            // already used, now with Like as the first anchor and the new
            // "More" button (item 4) as the last.
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalArrangement = if (LocalCompactActionRow.current) Arrangement.SpaceBetween else Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                // Toggled-on actions light up in the post author's own
                // profile color (brightened to read on the glass) instead
                // of fixed red/green/yellow — like the rest of the UI.
                val activeTint = vividAccent(dominantColor)
                Box(Modifier.tipAnchor("tl.like").onGloballyPositioned { onLikeButtonCenter(it.boundsInRoot().center) }) {
                ActionButton(if (item.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    if (interactionsBlocked) blockedTint else if (item.isLiked) activeTint else Color.White, null, onToggleLike)
                }
                Box(Modifier.tipAnchor("tl.save")) {
                ActionButton(if (item.isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    if (item.isBookmarked) activeTint else Color.White, null, onToggleBookmark)
                }
                // Tap: a normal repost. Hold: a quote repost.
                Box(Modifier.tipAnchor("tl.repost").onGloballyPositioned { onRepostButtonBounds(it.positionInRoot(), it.size) }) {
                ActionButton(Icons.Default.Repeat,
                    if (interactionsBlocked) blockedTint else if (item.isReposted || item.isQuoteReposted) activeTint else Color.White, null,
                    onClick = onToggleRepost, onLongClick = if (interactionsBlocked) null else onQuoteRepost)
                }
                // Add To (lists), where Quote Repost used to be.
                Box(Modifier.tipAnchor("tl.quote")) {
                ActionButton(Icons.Filled.PlaylistAdd, Color.White, null, onAddTo)
                }
                Box(Modifier.tipAnchor("tl.download")) { ActionButton(Icons.Default.Download, if (item.isDownloaded) activeTint else Color.White, null, onDownload) }
                Box(Modifier.tipAnchor("tl.gif")) { GifActionButton(onDownloadGif, if (item.isGifDownloaded) activeTint else Color.White) }
                Box(Modifier.tipAnchor("tl.send")) { ActionButton(Icons.Default.Send, Color.White, null, onShare) }
                // Item 6: the hamburger icon flips to an X while the menu is
                // up, and back again once it closes — same button, same
                // tap target, just toggling moreMenuExpanded either way.
                Box(Modifier.tipAnchor("tl.more").onGloballyPositioned { onMoreButtonBounds(it.positionInRoot(), it.size) }) {
                    ActionButton(if (moreMenuExpanded) Icons.Default.Close else Icons.Default.Menu, Color.White, null, onToggleMoreMenu)
                }
            }
        } else {
            // Item 15: matches the AT Protocol bar's layout language — no raw score
            // numbers cluttering the row, everything evenly spaced across the full
            // width instead of packed/scrolling on the left with dead space on the right.
            // Item 10: e621 mode has no upload action, so the bar is just the
            // four remaining buttons spread evenly across the full width.
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalArrangement = if (LocalCompactActionRow.current) Arrangement.SpaceBetween else Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                val activeTint = vividAccent(dominantColor)
                ActionButton(Icons.Default.ArrowUpward, if (item.e621UserVote == 1) activeTint else Color.White, null, onClick = { onE621Vote(1) })
                ActionButton(Icons.Default.ArrowDownward, if (item.e621UserVote == -1) activeTint else Color.White, null, onClick = { onE621Vote(-1) })
                ActionButton(if (item.isBookmarked) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    if (item.isBookmarked) activeTint else Color.White, null, onToggleBookmark)
                ActionButton(Icons.Default.Download, if (item.isDownloaded) activeTint else Color.White, null, onDownload)
                GifActionButton(onDownloadGif, if (item.isGifDownloaded) activeTint else Color.White)
            }
        }
    }

    val content: @Composable () -> Unit = { RowContent() }
    val boundsModifier = Modifier.onGloballyPositioned { coords ->
        onVisibleBoundsChanged(coords.positionInRoot(), coords.size)
    }

    if (com.mediaviewer.util.UiToggles.v3Ui) {
        // Edge to edge, standing on the dock.
        Box(modifier.padding(top = 8.dp).then(boundsModifier).tipAnchor("tl.actions").v3Surface(dominantColor, filled = true)) { content() }
    } else if (liquidGlass) {
        val shape = RoundedCornerShape(26.dp)
        LiquidGlassSurface(
            modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp).then(boundsModifier).tipAnchor("tl.actions"),
            shape = shape, tint = dominantColor, backdrop = backdrop
        ) { content() }
    } else {
        Box(modifier.then(boundsModifier).tipAnchor("tl.actions").background(Color.Black.copy(0.55f))) { content() }
    }
}

/** Items 1/4-9: the interaction bar's "More" menu — a hamburger-style icon
 *  (toggling to an X while open, item 6) whose menu is a stack of
 *  individually separate pill bubbles (not one continuous panel like
 *  [GlassDropdownMenu] in GlassTheme.kt, which is still used as-is for the
 *  Hub's unrelated upload button). "Add account to list" opens the app's
 *  existing Add To sheet; "Show more/less like this" sends Bluesky's own
 *  feed-personalization interaction signal (see
 *  MainViewModel.sendShowMoreLikeThis/sendShowLessLikeThis) and only
 *  appears when [supportsFeedInteractions] is true, i.e. the current view
 *  is actually backed by a feed generator that can act on the signal
 *  (item 9); "Block" is the same block/unblock action the old fixed button
 *  used to trigger directly.
 *
 *  Bug fix (items 7/8): this used to be a [Popup]. A Popup opens its own
 *  separate Android window, and `positionInRoot()` for anything inside it
 *  is relative to THAT window — not the main content window the rest of
 *  the UI (and the live backdrop layer's own tracked origin) is measured
 *  in. That mismatch is exactly why the bubbles' live blur never lined up
 *  right (item 7). A focusable Popup also captures every touch anywhere on
 *  screen just to detect outside-taps, which both closed the menu on any
 *  stray tap AND silently ate gestures (like swiping to the next post)
 *  meant for the content underneath (item 8). Rendering this as a plain
 *  sibling composable instead — positioned with a manual offset computed
 *  from the action bar's own tracked root-relative bounds, the same
 *  pattern [PostIndicatorNavButtons] already uses — fixes both: it shares
 *  the same coordinate space as the real backdrop layer (so the blur lines
 *  up), and it has no special touch-interception behavior at all, so
 *  anything outside its own small footprint hits whatever's really there.
 *  A blanket `clickable` with no visual indication on the wrapping Column
 *  absorbs taps that land in the gaps *between* bubbles so those don't
 *  fall through either, without closing the menu — it only closes via
 *  [onDismissRequest] (wired to the X button) or by this whole composable
 *  being disposed, which happens automatically on swiping to another post
 *  or navigating to the hub, comments, or grid.
 *
 *  Item 5: bubbles are twice as tall as before (40dp vs the old 20dp), and
 *  use the exact same 26dp corner radius as the interaction bar itself
 *  (rather than a height-relative stadium radius) so they read as "just as
 *  round" as the bar, not rounder or flatter. */
@Composable
private fun MoreBubbleMenu(
    visible: Boolean,
    anchorOriginRoot: Offset,
    anchorSize: IntSize,
    /** Top of the interaction bar: the bubbles start just above it. */
    barTopRoot: Float,
    containerRootOrigin: Offset,
    onDismissRequest: () -> Unit,
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onShowMoreLikeThis: () -> Unit, onShowLessLikeThis: () -> Unit,
    onAddAccountToList: () -> Unit, onBlock: () -> Unit,
    onReport: () -> Unit = {},
    supportsFeedInteractions: Boolean,
    isOwnPost: Boolean = false,
    onDelete: () -> Unit = {},
    item: MediaItem
) {
    val actions = moreActions(
        visible, onShowMoreLikeThis, onShowLessLikeThis, onAddAccountToList, onBlock, onReport, supportsFeedInteractions, isOwnPost, onDelete, item
    )
    BubbleActionStack(
        visible = visible,
        anchorOriginRoot = Offset(anchorOriginRoot.x, barTopRoot),
        anchorSize = anchorSize,
        containerRootOrigin = containerRootOrigin,
        actions = actions,
        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
        onDismissRequest = onDismissRequest,
        gapAboveAnchor = 6.dp
    )
}

/** What More has for a post, first one at the top. */
@Composable
private fun moreActions(
    visible: Boolean, onShowMoreLikeThis: () -> Unit, onShowLessLikeThis: () -> Unit, onAddAccountToList: () -> Unit, onBlock: () -> Unit,
    onReport: () -> Unit, supportsFeedInteractions: Boolean, isOwnPost: Boolean, onDelete: () -> Unit, item: MediaItem
): List<BubbleAction> {
    // Delete is two taps: the first turns the bubble red (the menu stays
    // open), the second deletes.
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(visible) { if (!visible) confirmDelete = false }
    val supporter = com.mediaviewer.util.Supporter.active
    return buildList {
        if (isOwnPost) {
            // Archive (supporters): the post leaves your profile and is kept
            // on this device (Launchpad → Archived) until you add it back.
            add(BubbleAction(
                "Archive",
                iconContent = { m, c ->
                    Icon(Icons.Default.Inventory2, contentDescription = "Archive", tint = c, modifier = m.supporterShine(!supporter))
                }
            ) { if (supporter) LocalOverlays.archiveCurrentPost?.invoke() else com.mediaviewer.util.Supporter.openPage() })
            // Edit (supporters): the same pen as editing your own profile.
            // Everyone else sees it in the supporter pink; tapping it opens
            // the Support page.
            add(BubbleAction(
                "Edit",
                iconContent = { m, c ->
                    Icon(Icons.Default.Edit, contentDescription = "Edit", tint = c, modifier = m.supporterShine(!supporter))
                }
            ) { if (supporter) LocalOverlays.editWarningOpen = true else com.mediaviewer.util.Supporter.openPage() })
            add(BubbleAction(
                if (confirmDelete) "Tap again to delete" else "Delete",
                icon = if (confirmDelete) Icons.Default.DeleteForever else Icons.Default.Delete,
                iconTint = if (confirmDelete && !com.mediaviewer.util.UiToggles.v3Ui) Color(0xFFFF5A7A) else null,
                keepOpen = !confirmDelete
            ) { if (confirmDelete) onDelete() else confirmDelete = true })
        }
        if (supportsFeedInteractions) {
            add(BubbleAction("Show more like this", icon = Icons.Default.ThumbUp) { onShowMoreLikeThis() })
            add(BubbleAction("Show less like this", icon = Icons.Default.ThumbDown) { onShowLessLikeThis() })
        }
        // (v3: it has no button of its own there.)
        if (com.mediaviewer.util.UiToggles.v3Ui) add(BubbleAction("Add To", icon = Icons.Filled.PlaylistAdd) { onAddAccountToList() })
        if (!isOwnPost) {
            add(BubbleAction("Report", icon = Icons.Default.Flag) { onReport() })
            add(BubbleAction("Block", icon = Icons.Default.Block) { onBlock() })
            // (Only for the owner and admins.)
            moderating(listOf(item), "")?.let { page -> add(BubbleAction("Moderate", icon = Icons.Filled.Shield) { ModPages.go(page) }) }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ArchivedPostBar() {
    val tap = rememberHapticTap()
    val busy = LocalOverlays.archiveBusy
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(confirmDelete) { if (confirmDelete) { kotlinx.coroutines.delay(3000); confirmDelete = false } }
    Box(
        Modifier.fillMaxSize().combinedClickable(
            enabled = !busy,
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            onClick = {
                tap()
                if (confirmDelete) { confirmDelete = false; LocalOverlays.deleteArchivedPost?.invoke() }
                else LocalOverlays.restoreArchivedPost?.invoke()
            },
            onLongClick = { tap(); confirmDelete = true }
        ),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(15.dp), color = Color.White, strokeWidth = 1.5.dp)
            else Icon(
                if (confirmDelete) Icons.Default.DeleteForever else Icons.Default.Unarchive, contentDescription = null,
                tint = if (confirmDelete && !com.mediaviewer.util.UiToggles.v3Ui) Color(0xFFFF5A7A) else Color.White, modifier = Modifier.size(20.dp)
            )
            Text(
                when {
                    busy -> "Adding to Profile…"
                    confirmDelete -> "Tap again to delete from Archive"
                    else -> "Add to Profile"
                },
                color = if (confirmDelete && !com.mediaviewer.util.UiToggles.v3Ui) Color(0xFFFF5A7A) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun GifActionButton(onClick: () -> Unit, tint: Color = Color.White) {
    val tap = rememberHapticTap()
    Box(
        // No ripple/"square shadow" press effect on the interaction bar.
        modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { tap(); onClick() })
            .padding(horizontal = if (LocalCompactActionRow.current) ACTION_COMPACT_PAD else 8.dp, vertical = 10.dp)
            .v3LitCell(tint).size(width = 30.dp, height = 26.dp),
        contentAlignment = Alignment.Center
    ) {
        // Android only: grayed out elsewhere (a tap explains why).
        val gifModifier = if (com.mediaviewer.platform.PlatformFeature.GIF_EXPORT.isAvailable) Modifier else Modifier.grayedOut()
        Text("GIF", color = v3LitIcon(tint), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = gifModifier)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ActionButton(icon: ImageVector, tint: Color, label: String? = null, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val tap = rememberHapticTap()
    val compact = LocalCompactActionRow.current
    val press = remember { MutableInteractionSource() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.then(
            if (onLongClick != null) Modifier.combinedClickable(interactionSource = press, indication = null, onClick = { tap(); onClick() }, onLongClick = { tap(); onLongClick() })
            else Modifier.clickable(interactionSource = press, indication = null, onClick = { tap(); onClick() })
        ).padding(horizontal = if (compact) ACTION_COMPACT_PAD else 8.dp, vertical = 10.dp)) {
        Icon(icon, contentDescription = null, tint = v3LitIcon(tint), modifier = Modifier.v3LitCell(tint).size(26.dp).padding(if (v3LitIcon(tint) != tint) 3.dp else 0.dp))
        if (label != null) Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

// ─── Video Player ─────────────────────────────────────────────────────────────

/** Phase 3 "Video player UI" item: the transport UI is drawn by Compose, not
 *  PlayerView's native Android controller. `useController = true` used to make
 *  PlayerView flash its own controls briefly the moment a video became visible
 *  — the exact "auto-shown on scroll" behavior the spec asked to avoid — and
 *  those native controls also couldn't pick up the app's glass theme.
 *  `useController` is now always false, and a single tap toggles the bar.
 *
 *  Bug fix: the transport bar itself is NOT rendered by this composable
 *  anymore. It used to be, using [LiquidGlassSurface] with the post's live
 *  `backdrop` — but in the main pager this composable is called *inside* the
 *  same Box that's re-recorded every frame into that exact backdrop layer
 *  (see `backdropLayer.record { ... }` in `PostContent`), so drawing a glass
 *  panel that reads that layer from in here means the layer is being asked to
 *  draw itself in the middle of its own recording. Compose throws on that —
 *  it's the same class of bug the "long-press crash" (QuickActionMenu) hit
 *  and was fixed by moving that composable outside the recorded box; the
 *  video controls bar needed the same treatment. This composable now just
 *  owns the ExoPlayer/AndroidView and reports state up via callbacks so the
 *  caller can render [VideoTransportButtons]/[VideoSeekBar] from a sibling location outside the
 *  recorded box (see the `videoControlsVisible` etc. state + the sibling
 *  render block in `PostContent`, and the equivalent one in the landscape
 *  view, which never had this problem since it isn't part of any recorded
 *  layer to begin with). */
@Composable
private fun VideoPlayer(
    url: String,
    modifier: Modifier = Modifier,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    isBlocked: Boolean = false,
    thumbUrl: String = "",
    /** The shape it's said to have, until the player knows. */
    aspect: Float? = null,
    /** There's something to see: its thumbnail, or the video itself. */
    onShown: () -> Unit = {},
    onPlayerReady: (VideoController) -> Unit = {},
    onPlaybackState: (isPlaying: Boolean, positionMs: Long, durationMs: Long) -> Unit = { _, _, _ -> },
    onBoundsChanged: (originInRoot: Offset, size: IntSize) -> Unit = { _, _ -> },
    externallyPaused: Boolean = false
) {
    val context = LocalContext.current
    // Instant start: the player comes from FeedVideoPool, which usually
    // already prepared this exact video (playlist parsed, first seconds
    // buffered) while the previous post was on screen — see its doc.
    val player = remember(url) { FeedVideos.acquire(context, url) }
    DisposableEffect(player) { onDispose { FeedVideos.recycle(url, player) } }
    // Item 5: the transport controls are drawn over whatever bounds PlayerView
    // is given — so instead of stretching PlayerView across the whole screen
    // (which spreads controls across empty letterboxed space and lets them
    // overlap the rest of the UI), size it to the video's own aspect ratio and
    // center it, the same way the image posts are fit.
    var aspectRatio by remember(url) {
        mutableStateOf(player.aspectRatio.takeIf { it > 0f } ?: aspect?.takeIf { it.isFinite() && it > 0f } ?: 1f)
    }
    // Only reset via `d > 0` writes below — keeps the last known duration
    // visible instead of flickering back to 0 between polls/readiness checks.
    var lastKnownDuration by remember(url) { mutableStateOf(0L) }
    // Phase 3 "thumbnail instead of black screen" item: images already had a
    // thumb-then-full crossfade (see the sub-image branch above); video never
    // had an equivalent and just showed nothing until the first frame decoded.
    // These two drive a poster-image layer (gone once real video pixels
    // are on screen) and a small buffering spinner over it.
    var firstFrameRendered by remember(url) { mutableStateOf(false) }
    var isBuffering by remember(url) {
        mutableStateOf(player.isBuffering)
    }

    LaunchedEffect(player) { onPlayerReady(player) }
    val volume = VideoVolume.level
    LaunchedEffect(player, volume) { player.setVolume(volume) }

    DisposableEffect(player) {
        val listener = object : FeedVideoListener {
            override fun onAspectRatio(ratio: Float) {
                aspectRatio = ratio
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                val d = player.duration
                if (d > 0) lastKnownDuration = d
                onPlaybackState(playing, player.currentPosition.coerceAtLeast(0L), lastKnownDuration)
            }
            override fun onFirstFrame() { firstFrameRendered = true }
            override fun onBuffering(buffering: Boolean) {
                isBuffering = buffering
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) { if (!isBlocked && !externallyPaused) player.play() }
    // (One that was played before doesn't always say its first picture is there again.)
    LaunchedEffect(player) {
        while (!firstFrameRendered) {
            if (player.isPlaying && player.currentPosition > 150L) firstFrameRendered = true
            delay(200L)
        }
    }
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(firstFrameRendered, thumbUrl) { if (firstFrameRendered || thumbUrl.isBlank()) shown() }
    // Blocking a post mid-playback (or scrolling to one that's already blocked)
    // should pause it immediately rather than letting it keep playing silently
    // behind the "Blocked"/blur overlay.
    LaunchedEffect(isBlocked) { if (isBlocked) player.pause() }
    // Item 25: same idea, for whenever something else (the grid, a profile)
    // covers this video instead of the block overlay. Pinching in pauses it;
    // pinching back out should resume it too (unless it's blocked, which
    // stays paused regardless).
    LaunchedEffect(externallyPaused) {
        if (externallyPaused) player.pause() else if (!isBlocked) player.play()
    }

    // Only poll playback position while the bar is actually visible — no
    // sense burning a coroutine tick for a seek bar nobody can see.
    LaunchedEffect(controlsVisible, player) {
        while (controlsVisible) {
            val d = player.duration
            if (d > 0) lastKnownDuration = d
            onPlaybackState(player.isPlaying, player.currentPosition.coerceAtLeast(0L), lastKnownDuration)
            delay(200L)
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .aspectRatio(aspectRatio)
                .onGloballyPositioned { coords -> onBoundsChanged(coords.positionInRoot(), coords.size) }
                // Item (video controls): a tap toggles the transport bar. This
                // sibling pointerInput consumes its own down/up, same pattern
                // the text bubble's swipe-to-expand gesture already uses (see
                // the `externallyClaimed`/`ch.isConsumed` handling in the
                // outer post gesture loop above) — so a tap here doesn't also
                // register as a page-swipe attempt on the surrounding post.
                // Skipped entirely when blocked, so a blocked video's player
                // UI can never be summoned in the first place.
                .pointerInput(url, isBlocked) {
                    if (isBlocked) return@pointerInput
                    detectTapGestures(onTap = { onToggleControls() })
                }
        ) {
            FeedVideoView(player, Modifier.matchParentSize())
            // Over the video until its first picture is there: the player is
            // black until then, and under it the thumbnail was hidden by that.
            // (Then it's gone at once: it's a frame of the same video.)
            if (thumbUrl.isNotBlank() && !firstFrameRendered) AsyncImage(
                model = thumbUrl, contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { shown() }, onError = { shown() },
                modifier = Modifier.matchParentSize()
            )
            if (isBuffering && !isBlocked) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp).align(Alignment.Center),
                    color = Color.White, strokeWidth = 2.5.dp
                )
            }
        }
    }
}

/**
 * The video player's controls, compact: one glass bar along the bottom of
 * the video with play/pause, the time, the seek track, and the volume
 * (an icon that mutes, and a small slider; half to begin with, see
 * [VideoVolume]). The glass reflects the video behind it.
 */
@Composable
internal fun VideoControlBar(
    liquidGlass: Boolean,
    dominantColor: Color,
    backdrop: GlassBackdrop?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onPlayPause: () -> Unit,
    onSeeking: (Long) -> Unit,
    onSeekFinish: () -> Unit
) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(18.dp)
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val progress = dragProgress ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    var unmutedLevel by remember { mutableStateOf(0.5f) }
    fun clock(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return "${t / 60}:${(t % 60).toString().padStart(2, '0')}"
    }
    @Composable
    fun Track(fraction: Float, modifier: Modifier, onChange: (Float) -> Unit, onDone: () -> Unit, thumb: Dp) {
        Box(
            modifier.height(28.dp).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onChange((down.position.x / size.width).coerceIn(0f, 1f))
                    while (true) {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        onChange((ch.position.x / size.width).coerceIn(0f, 1f))
                    }
                    onDone()
                }
            },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.22f)))
            Box(Modifier.fillMaxWidth(fraction).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                Box(Modifier.offset(x = (maxWidth - thumb) * fraction).size(thumb).clip(CircleShape).background(Color.White))
            }
        }
    }
    val content: @Composable BoxScope.() -> Unit = {
        // (Play/pause is the big button in the middle of the video now —
        // see VideoControlsOverlay.)
        Row(
            Modifier.fillMaxWidth().height(40.dp).padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(clock(dragProgress?.let { (it * durationMs).toLong() } ?: positionMs), color = Color.White, fontSize = 11.sp, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Track(
                progress, Modifier.weight(1f),
                onChange = { f -> if (durationMs > 0) { dragProgress = f; onSeeking((f * durationMs).toLong()) } },
                onDone = { if (dragProgress != null) { onSeekFinish(); dragProgress = null } },
                thumb = 10.dp
            )
            Spacer(Modifier.width(8.dp))
            Text(clock(durationMs), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            val level = VideoVolume.level
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable {
                    tap()
                    if (level > 0f) { unmutedLevel = level; VideoVolume.set(0f) } else VideoVolume.set(unmutedLevel.takeIf { it > 0f } ?: 0.5f)
                },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    when { level <= 0f -> Icons.AutoMirrored.Filled.VolumeOff; level < 0.5f -> Icons.AutoMirrored.Filled.VolumeDown; else -> Icons.AutoMirrored.Filled.VolumeUp },
                    contentDescription = if (level <= 0f) "Unmute" else "Mute", tint = Color.White, modifier = Modifier.size(18.dp)
                )
            }
            Track(level, Modifier.width(64.dp), onChange = { VideoVolume.set(it) }, onDone = {}, thumb = 9.dp)
        }
    }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = Modifier.fillMaxWidth().padding(10.dp), shape = shape, tint = dominantColor, backdrop = backdrop, content = content)
    } else {
        Box(Modifier.fillMaxWidth().padding(10.dp).clip(shape).background(Color.Black.copy(alpha = 0.55f)), content = content)
    }
}

/**
 * A video's controls, over it: in the middle, back 10 seconds, play/pause
 * and forward 10 seconds, in the same compact glass as the bar; along the
 * bottom, [VideoControlBar]. They come in together — the middle buttons
 * growing in, the bar rising — and go the same way.
 */
@Composable
internal fun BoxScope.VideoControlsOverlay(
    visible: Boolean,
    liquidGlass: Boolean,
    dominantColor: Color,
    backdrop: GlassBackdrop?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onPlayPause: () -> Unit,
    /** Jump by this many milliseconds (negative: back). */
    onSkip: (Long) -> Unit,
    onSeeking: (Long) -> Unit,
    onSeekFinish: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + scaleIn(tween(280, easing = FastOutSlowInEasing), initialScale = 0.8f),
        exit = fadeOut(tween(180)) + scaleOut(tween(200, easing = FastOutSlowInEasing), targetScale = 0.86f),
        modifier = Modifier.align(Alignment.Center)
    ) {
        VideoCenterButtons(liquidGlass, dominantColor, backdrop, isPlaying, onPlayPause, onSkip)
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it / 2 },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it / 2 },
        modifier = Modifier.align(Alignment.BottomCenter)
    ) {
        VideoControlBar(
            liquidGlass = liquidGlass, dominantColor = dominantColor, backdrop = backdrop,
            isPlaying = isPlaying, positionMs = positionMs, durationMs = durationMs,
            onPlayPause = onPlayPause, onSeeking = onSeeking, onSeekFinish = onSeekFinish
        )
    }
}

/** Where a skip of [delta] ms from [position] lands, within the video
 *  (its length unknown yet: only kept from going below the start). */
internal fun videoSkipTarget(position: Long, delta: Long, duration: Long): Long {
    val t = (position + delta).coerceAtLeast(0L)
    return if (duration > 0L) t.coerceAtMost(duration) else t
}

/** Back 10 s · play/pause · forward 10 s: compact glass bubbles, the middle one bigger. */
@Composable
private fun VideoCenterButtons(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    isPlaying: Boolean, onPlayPause: () -> Unit, onSkip: (Long) -> Unit
) {
    val tap = rememberHapticTap()
    @Composable
    fun Bubble(size: Dp, iconSize: Dp, icon: ImageVector, label: String, onClick: () -> Unit) {
        val shape = CircleShape
        val m = Modifier.size(size).clip(shape).clickable { tap(); onClick() }
        val inner: @Composable BoxScope.() -> Unit = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(iconSize))
            }
        }
        if (liquidGlass) LiquidGlassSurface(modifier = m, shape = shape, tint = tint, backdrop = backdrop, content = inner)
        else Box(m.background(Color.Black.copy(alpha = 0.55f)), content = inner)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
        Bubble(42.dp, 22.dp, Icons.Default.Replay10, "Back 10 seconds") { onSkip(-10_000L) }
        Bubble(56.dp, 30.dp, if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (isPlaying) "Pause" else "Play") { onPlayPause() }
        Bubble(42.dp, 22.dp, Icons.Default.Forward10, "Forward 10 seconds") { onSkip(10_000L) }
    }
}

/** The glass seek bar — sits at the bottom of the video's own bounds, per the
 *  "within post shape" spec. Split out from the transport buttons (below)
 *  since those now render as their own bigger individual glass bubbles in
 *  the middle rather than sharing one bottom bar. */
@Composable
internal fun VideoSeekBar(
    liquidGlass: Boolean,
    dominantColor: Color,
    backdrop: GlassBackdrop?,
    positionMs: Long,
    durationMs: Long,
    onSeeking: (Long) -> Unit,
    onSeekFinish: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    // Item 12: a fully custom track/thumb, replacing Material3's Slider.
    // Slider's built-in thumb reserves extra horizontal touch-target
    // padding on both ends — the reported gaps flanking the visible track
    // inside this bar — always paints a second, lower-alpha "inactive"
    // track spanning the remaining duration, and draws a small
    // stop-indicator dot at the track's far end. This custom version has
    // none of that: the track genuinely spans this bar's full inner width
    // (no reserved end padding), only the watched portion draws anything
    // (no grey inactive segment), and the thumb marks the *current*
    // position rather than a fixed track endpoint (no end dot).
    //
    // Bug fix: the thumb is a vertical bar (matching Slider's own default
    // thumb shape, which this is otherwise a drop-in replacement for) —
    // not the round dot an earlier pass here mistakenly used. And the tap
    // and drag handling below is now a single gesture recognizer instead of
    // two independent `pointerInput` blocks each separately calling
    // `detectTapGestures`/`detectDragGestures` — those were competing to
    // consume the same pointer events, which is what made the bar
    // unreliable to tap or drag. One `awaitEachGesture` loop tracks a
    // finger from first touch to release: it seeks immediately on touch
    // down (covering a plain tap), keeps updating continuously if the
    // finger moves (covering a drag), and commits via `onSeekFinish` once
    // on release either way.
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val committedProgress = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val shownProgress = dragProgress ?: committedProgress
    var trackWidthPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    // Bug fix (follow-up — only the grab zone and the thumb should grow,
    // not the whole bar): the visible bar itself is back to its original
    // footprint (20dp content height, 3dp track). The thumb — the "current
    // point" marker the person actually needs to see/grab — is just a
    // little bigger than the original (6dp x 18dp, up from 4dp x 16dp),
    // not the much bigger 10dp x 22dp from the previous pass.
    val thumbWidthPx = with(density) { 6.dp.roundToPx() }

    val barContent: @Composable BoxScope.() -> Unit = {
        Box(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .onSizeChanged { trackWidthPx = it.width },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                Modifier
                    .fillMaxWidth(shownProgress)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.9f))
            )
            Box(
                Modifier
                    .size(width = 6.dp, height = 18.dp)
                    .offset { IntOffset((shownProgress * trackWidthPx).toInt() - thumbWidthPx / 2, 0) }
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White)
            )
        }
    }
    Box {
        if (liquidGlass) {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                shape = shape, tint = dominantColor, backdrop = backdrop,
                content = barContent
            )
        } else {
            Box(
                Modifier.fillMaxWidth().padding(10.dp).clip(shape).background(Color.Black.copy(alpha = 0.55f)),
                content = barContent
            )
        }
        // Bug fix (follow-up — bar very difficult to grab): a separate,
        // invisible, genuinely bigger touch target laid on top of the
        // visible bar rather than baked into it — this is what makes the
        // bar easy to grab without changing how big it looks. Its
        // horizontal inset (10dp glass padding + 14dp inner padding = 24dp
        // each side) is deliberately the same inset the visible track above
        // uses, so this box's width always matches `trackWidthPx` — a touch
        // anywhere in it lands on exactly the position it visually lines up
        // with, never off by the difference between two different insets.
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
                .pointerInput(durationMs) {
                    if (durationMs <= 0) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var frac = (down.position.x / size.width).coerceIn(0f, 1f)
                        dragProgress = frac
                        onSeeking((frac * durationMs).toLong())
                        var pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull() ?: break
                            pointerId = change.id
                            if (!change.pressed) break
                            change.consume()
                            frac = (change.position.x / size.width).coerceIn(0f, 1f)
                            dragProgress = frac
                            onSeeking((frac * durationMs).toLong())
                        }
                        onSeekFinish()
                        dragProgress = null
                    }
                }
        )
    }
}

/** Play/pause + ±10s skip as three separate, bigger glass "bubble" buttons in
 *  the middle of the video, instead of sharing one bar with the seek bar. */
@Composable
internal fun VideoTransportButtons(
    liquidGlass: Boolean,
    dominantColor: Color,
    backdrop: GlassBackdrop?,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onSkip: (Long) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        TransportBubble(
            icon = Icons.Default.Replay10, contentDescription = "Back 10 seconds",
            size = 56.dp, iconSize = 30.dp,
            liquidGlass = liquidGlass, dominantColor = dominantColor, backdrop = backdrop,
            onClick = { onSkip(-10_000L) }
        )
        TransportBubble(
            icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = if (isPlaying) "Pause" else "Play",
            size = 78.dp, iconSize = 40.dp,
            liquidGlass = liquidGlass, dominantColor = dominantColor, backdrop = backdrop,
            onClick = onPlayPause
        )
        TransportBubble(
            icon = Icons.Default.Forward10, contentDescription = "Forward 10 seconds",
            size = 56.dp, iconSize = 30.dp,
            liquidGlass = liquidGlass, dominantColor = dominantColor, backdrop = backdrop,
            onClick = { onSkip(10_000L) }
        )
    }
}

/** A single round glass transport button. Plain clickable circle rather than
 *  Material's IconButton — same Item-12-style fix reused throughout this
 *  file, since IconButton draws a bounded ripple that shows as a flat black
 *  square over clear glass. */
@Composable
private fun TransportBubble(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    liquidGlass: Boolean,
    dominantColor: Color,
    backdrop: GlassBackdrop?,
    onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    val shape = CircleShape
    if (liquidGlass) {
        LiquidGlassSurface(
            modifier = Modifier.size(size).clip(shape).clickable(onClick = { tap(); onClick() }),
            shape = shape, tint = dominantColor, backdrop = backdrop
        ) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(iconSize))
            }
        }
    } else {
        Box(
            Modifier.size(size).clip(shape).background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = { tap(); onClick() }),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(iconSize))
        }
    }
}

private fun haptic(context: PlatformContext) {
    try {
        com.mediaviewer.ui.compat.vibrateOneShot(context, 38)
    } catch (_: Exception) {}
}

/** Landscape: the interaction bar's buttons sit close together (see
 *  [landscapeClusterWidth]); portrait spreads them across the full width. */
private val LocalCompactActionRow = androidx.compose.runtime.staticCompositionLocalOf { false }
private val ACTION_COMPACT_PAD = 5.dp

/** Landscape bottom cluster width: just enough for the interaction bar's
 *  buttons packed close (text bubble and visualizer match it). */
private fun landscapeClusterWidth(appMode: AppMode, liquidGlass: Boolean): Dp {
    val iconButton = 26.dp + ACTION_COMPACT_PAD * 2
    val gifButton = 30.dp + ACTION_COMPACT_PAD * 2
    val (icons, gifs) = if (appMode == AppMode.BLUESKY) 7 to 1 else 4 to 1
    val buttons = iconButton * icons + gifButton * gifs
    val gaps = 4.dp * (icons + gifs - 1)
    return buttons + gaps + 20.dp + (if (liquidGlass) 24.dp else 0.dp)
}

/** Landscape: the text bubble and interaction bar at the size set by
 *  pinching on the bar (see [landscapeBarPinch]), on top of
 *  [LandscapeChromeScale]'s own — the top row (author, status pills) and
 *  the fullscreen button follow it too, so the whole UI resizes together. */
@Composable
private fun LandscapeBarScale(landscape: Boolean, content: @Composable () -> Unit) {
    val scale = com.mediaviewer.util.UiToggles.landscapeBarScale
    if (!landscape || scale == 1f) { content(); return }
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * scale, d.fontScale),
        content = content
    )
}

/**
 * Landscape: pinching with two fingers that starts on the interaction bar
 * resizes the post's UI (not the comments beside it), smaller or bigger than
 * the standard size — locking onto the standard size, with a haptic tick,
 * as it passes (remembered — see UiToggles.landscapeBarScale). Watched before the post's own gestures and
 * only claimed then, so swipes, taps and zooming the picture are
 * unaffected. With a mouse: Ctrl + wheel over the bar (Windows touchpads
 * send their pinches that way too).
 */
private fun Modifier.landscapeBarPinch(
    landscape: Boolean, key: Any?, onSnap: () -> Unit = {}, barBounds: () -> androidx.compose.ui.geometry.Rect?
): Modifier =
    if (!landscape) this else this.pointerInput(key) {
        val util = com.mediaviewer.util.UiToggles
        // The size as pinched, before locking onto the standard size: near
        // 1 it shows exactly 1 (one haptic tick on the way in), and keeps
        // following the fingers once they've moved clear of it again.
        var raw = util.landscapeBarScale
        fun show(save: Boolean) {
            raw = raw.coerceIn(util.LANDSCAPE_BAR_MIN_SCALE, util.LANDSCAPE_BAR_MAX_SCALE)
            val locked = kotlin.math.abs(raw - 1f) < 0.06f
            val wasLocked = util.landscapeBarScale == 1f
            util.setLandscapeBarScale(if (locked) 1f else raw, save)
            if (locked && !wasLocked) onSnap()
        }
        kotlinx.coroutines.coroutineScope {
        var glide: kotlinx.coroutines.Job? = null
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                val onBar = barBounds()?.inflate(12.dp.toPx())?.contains(change.position) == true
                when {
                    event.type == PointerEventType.Scroll -> {
                        if (onBar && event.keyboardModifiers.isCtrlPressed && change.scrollDelta.y != 0f) {
                            // One wheel notch is ±1 on desktop but ~±100 in a
                            // browser (and touchpads send many small steps):
                            // the same few percent per notch everywhere, and
                            // glided to rather than jumped.
                            val d = change.scrollDelta.y.let { if (kotlin.math.abs(it) > 8f) it / 100f else it }.coerceIn(-3f, 3f)
                            raw = (raw * kotlin.math.exp(-d * 0.06f)).coerceIn(util.LANDSCAPE_BAR_MIN_SCALE, util.LANDSCAPE_BAR_MAX_SCALE)
                            val locked = kotlin.math.abs(raw - 1f) < 0.04f
                            val target = if (locked) 1f else raw
                            if (locked && util.landscapeBarScale != 1f) onSnap()
                            glide?.cancel()
                            glide = launch {
                                androidx.compose.animation.core.animate(util.landscapeBarScale, target, animationSpec = tween(120)) { v, _ ->
                                    util.setLandscapeBarScale(v, false)
                                }
                                util.setLandscapeBarScale(target, true)
                            }
                            change.consume()
                        }
                    }
                    event.type == PointerEventType.Press && onBar && event.changes.count { it.pressed } == 1 -> {
                        // A finger on the bar: if a second joins, it's a pinch.
                        var pinching = false
                        raw = util.landscapeBarScale
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val down = e.changes.count { it.pressed }
                            if (down == 0) break
                            if (down >= 2) {
                                pinching = true
                                raw *= e.calculateZoom()
                                show(save = false)
                            }
                            if (pinching) e.changes.forEach { it.consume() }
                        }
                        if (pinching) util.setLandscapeBarScale(util.landscapeBarScale, save = true)
                    }
                }
            }
        }
        }
    }

/** Landscape: the post's UI drawn at the size that suits the screen
 *  (everything scaled by the same factor, so it stays proportional) — see
 *  [landscapeUiBaseScale] for how it's chosen. */
@Composable
private fun LandscapeChromeScale(landscape: Boolean, content: @Composable () -> Unit) {
    if (!landscape) { content(); return }
    val d = androidx.compose.ui.platform.LocalDensity.current
    val screen = com.mediaviewer.ui.compat.rememberScreenSizeDp()
    val base = landscapeUiBaseScale(screen.height, screen.width)
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * base, d.fontScale),
        LocalCompactActionRow provides true,
        content = content
    )
}

/** Landscape side margin: the camera cutout's width, applied to BOTH sides
 *  so the UI sits evenly (and clear of rounded screen corners) whichever
 *  way the phone is turned. */
@Composable
private fun Modifier.landscapeSideSafe(): Modifier {
    val cutout = WindowInsets.displayCutout
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    // (v3's bars touch the edges, all but the camera's.)
    if (com.mediaviewer.util.UiToggles.v3Ui) return with(density) {
        this@landscapeSideSafe.padding(start = cutout.getLeft(this, dir).toDp(), end = cutout.getRight(this, dir).toDp())
    }
    val side = with(density) {
        maxOf(cutout.getLeft(this, dir), cutout.getRight(this, dir)).toDp()
    }.coerceAtLeast(16.dp)
    return this.padding(horizontal = side)
}

/** Keyboard likes, handed to the post on screen (see PostContent). */
private object FeedKeys {
    var likes by mutableIntStateOf(0)
    /** The post on screen's pictures: which one is showing, and how many
     *  (kept by that post; ← → step through them before moving on). */
    var imagePage = 0
    var imageCount = 0
    /** The post on screen is a multi-image post, and whether one of its
     *  pictures is open full screen right now. */
    var imageGrid = false
    var viewerOpen = false
    /** ↑ / W asked to open its pictures; S / ↓ asked to close them (counters). */
    var viewerOpenAsks by mutableIntStateOf(0)
    var viewerClose by mutableIntStateOf(0)
    /** ← / → asked for the previous / next picture (a counter, and which way). */
    var imageSteps by mutableIntStateOf(0)
    var imageStepDir = 0
}

/** Landscape's round buttons at the bottom right: hide the UI (the
 *  crossed-out eye people know as "hide"), and Explore above it. */
@Composable
private fun LandscapeFullscreenButton(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onClick: () -> Unit, modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.VisibilityOff,
    contentDescription: String = "Hide UI"
) {
    val tap = rememberHapticTap()
    val m = modifier.size(46.dp).clip(CircleShape).clickable { tap(); onClick() }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = m, shape = CircleShape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    } else {
        Box(m.background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}


/** A tap anywhere (not a drag, not two fingers, quickly let go): [onTap].
 *  Sees every touch without taking it, and lets the siblings under it see
 *  it too (see sharePointerInputWithSiblings). */
private class TapToRevealElement(val onTap: () -> Unit) : androidx.compose.ui.node.ModifierNodeElement<TapToRevealNode>() {
    override fun create() = TapToRevealNode(onTap)
    override fun update(node: TapToRevealNode) { node.onTap = onTap }
    override fun equals(other: Any?) = other is TapToRevealElement && other.onTap === onTap
    override fun hashCode() = onTap.hashCode()
}

private class TapToRevealNode(var onTap: () -> Unit) : Modifier.Node(), androidx.compose.ui.node.PointerInputModifierNode {
    private var downId: PointerId? = null
    private var downAt = Offset.Zero
    private var downMs = 0L
    private var cancelled = false

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Initial) return
        val changes = pointerEvent.changes
        val id = downId
        if (id == null) {
            val first = changes.firstOrNull { it.pressed && !it.previousPressed } ?: return
            downId = first.id; downAt = first.position; downMs = first.uptimeMillis; cancelled = changes.count { it.pressed } > 1
            return
        }
        if (changes.count { it.pressed } > 1) cancelled = true
        val c = changes.firstOrNull { it.id == id } ?: run { downId = null; return }
        val slop = 8f * requireDensity().density
        if ((c.position - downAt).getDistance() > slop) cancelled = true
        if (!c.pressed) {
            if (!cancelled && c.uptimeMillis - downMs < 350) onTap()
            downId = null
        }
    }

    override fun onCancelPointerInput() { downId = null }
    override fun sharePointerInputWithSiblings(): Boolean = true
}
