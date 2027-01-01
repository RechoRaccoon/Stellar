package com.mediaviewer.ui

import com.mediaviewer.ui.compat.mousePager
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.compat.navBarSpace

import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.compat.ActivityResultContracts
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.mediaviewer.ui.theme.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.clickable
import com.mediaviewer.ui.compat.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.mediaviewer.ui.compat.HapticFeedbackConstants
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import com.mediaviewer.ui.compat.rememberPlatformView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.mediaviewer.model.AppMode
import com.mediaviewer.model.isSpecialFeed
import com.mediaviewer.model.BskyFeedInfo
import com.mediaviewer.model.DownloadProgress
import com.mediaviewer.ui.theme.*
import com.mediaviewer.viewmodel.MainViewModel
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Repeat

// Item 5: which panel of the Hub is currently showing. This is purely local
// UI state for the sheet itself — separate from `appMode`, which tracks
// which content mode (Bluesky vs e621) is actually active for the feed
// behind the sheet. SETTINGS has no corresponding AppMode; AT_PROTOCOL/E621
// correspond to AppMode.BLUESKY/AppMode.E621, but bug fix (per feedback):
// merely browsing to the AT Protocol or e621 Hub page does NOT call
// onSwitchMode anymore — it used to, which meant just landing on (or
// accidentally swiping past) the e621 page immediately switched the active
// feed and triggered a load/refresh even if the user never actually swiped
// up into the feed itself. onSwitchMode is now only called from the
// swipe-up-to-feed handler below, at the moment the user actually leaves
// the Hub for the feed, based on whichever Hub page they're leaving from.
private enum class HubPage { SETTINGS, MAIN }

@Composable
fun SettingsSheet(
    appMode: AppMode,
    // Feature (this session): drives the Hub's Return to Feed button's
    // label — see MainViewModel.hasVisitedFeed's doc comment for why this
    // is tracked centrally in the ViewModel rather than as local state
    // here (this whole sheet gets torn down and rebuilt across Hub/feed
    // screen switches, so any state kept only in this composable would
    // reset on every round-trip).
    hasVisitedFeed: Boolean,
    bskyLoggedIn: Boolean,
    e621LoggedIn: Boolean,
    bskyHandle: String,
    e621Username: String,
    availableFeeds: List<BskyFeedInfo>,
    selectedFeedUri: String?,
    authorFeedState: MainViewModel.AuthorFeedSavedState?,
    downloadOnLike: Boolean,
    downloadProgress: DownloadProgress?,
    reducedAnimations: Boolean,
    classicProfileTabRow: Boolean = false,
    onToggleClassicProfileTabRow: (Boolean) -> Unit = {},
    pinterestThreeColumns: Boolean = false,
    onTogglePinterestThreeColumns: (Boolean) -> Unit = {},
    hateFunBlurNsfw: Boolean = false,
    onToggleHateFunBlurNsfw: (Boolean) -> Unit = {},
    // Fix (per feedback): "Rounded grid tiles" — off by default (flat
    // square tiles with no outline in the profile square grid).
    squareGridRounded: Boolean = false,
    onToggleSquareGridRounded: (Boolean) -> Unit = {},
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
    // Item 26: 0f..1f blur/magnify strength dial, only meaningful while
    // liquidGlass (above) is on.
    liquidGlassIntensity: Float = 1f,
    onSetLiquidGlassIntensity: (Float) -> Unit = {},
    // Bug fix: independent rim/outline strength dial, split out from the
    // background dial above.
    glassRimIntensity: Float = 1f,
    onSetGlassRimIntensity: (Float) -> Unit = {},
    glassRimVibrantSecondary: Boolean = true,
    onToggleGlassRimVibrantSecondary: (Boolean) -> Unit = {},
    combineListsAndPacks: Boolean,
    e621SearchTags: String,
    isLoading: Boolean,
    onLoginBluesky: (String, String) -> Unit,
    onLogoutBluesky: () -> Unit,
    onSaveE621Credentials: (String, String) -> Unit,
    onLogoutE621: () -> Unit,
    onSelectFeed: (String?) -> Unit,
    onToggleDownloadOnLike: (Boolean) -> Unit,
    onDownloadAllLiked: () -> Unit,
    onCancelDownload: () -> Unit,
    // AI Tagging feature
    tagPostWhenLiked: Boolean,
    onToggleTagPostWhenLiked: (Boolean) -> Unit,
    taggingRunning: Boolean,
    taggingScanned: Int,
    taggingTagged: Int,
    ownDatasetCount: Int = 0,
    onLocallyTagAllLiked: () -> Unit,
    onDeleteTaggedDatabase: () -> Unit = {},
    // Import/Export (item 4)
    importedDatasets: List<com.mediaviewer.tagging.TagDatasetInfo> = emptyList(),
    onExportDataset: (String?, String, com.mediaviewer.platform.PlatformUri) -> Unit = { _, _, _ -> },
    onDeleteImportedDataset: (String) -> Unit = {},
    onShowLikes: () -> Unit,
    onShowFriends: () -> Unit,
    onShowE621Following: () -> Unit,
    onToggleReducedAnimations: (Boolean) -> Unit,
    onToggleCombineListsPacks: (Boolean) -> Unit,
    autoAddToOnFollow: Boolean,
    onToggleAutoAddToOnFollow: (Boolean) -> Unit,
    onSearchE621: (String) -> Unit,
    onShowE621Favorites: () -> Unit,
    onSwitchMode: (AppMode) -> Unit,
    onSwipeToFeed: () -> Unit,
    /** The feed selector's picked profile: back to that profile page. */
    /** v3: back to the profile whose menu this was opened from, if it was. */
    onLeaveMenuPage: () -> Boolean = { false },
    onReturnToProfile: () -> Unit = {},
    /** Hub → Timeline/Explore after picking a different feed: open that
     *  feed in the timeline (explore = false) or Explore mode (true). */
    onOpenFeed: (uri: String?, explore: Boolean) -> Unit = { _, _ -> },
    /** Hub → Timeline/Explore with no new pick: back into the current feed
     *  in that view. */
    onEnterFeedView: (explore: Boolean) -> Unit = {},
    // Settings Update
    selfProfile: com.mediaviewer.model.ProfileData?,
    hideTextOnlyPosts: Boolean,
    onToggleHideTextOnlyPosts: (Boolean) -> Unit,
    onOpenOwnProfile: () -> Unit,
    onShowSaves: () -> Unit,
    onShowHistory: () -> Unit,
    onShowMyLikes: () -> Unit = {},
    onShowMyReposts: () -> Unit = {},
    onOpenDmInbox: () -> Unit,
    onOpenInbox: () -> Unit = {},
    inboxUnreadCount: Int = 0,
    dmUnreadCount: Int = 0,
    // Upload flow: the Hub's "+" -> "Post" bubble opens the Bluesky post
    // composer (see ComposePostScreen.kt). Default no-op keeps every other
    // existing call site of SettingsSheet compiling unchanged.
    onOpenComposePost: () -> Unit = {},
    // Item 7
    onOpenSearch: () -> Unit = {},
    // Phase 4 — on-device translation
    translationEnabled: Boolean = false,
    translationTargetLang: String = "en",
    onToggleTranslation: (Boolean) -> Unit = {},
    onSelectTranslationLanguage: (String) -> Unit = {},
    // Phase 4 — custom app-wide font pack
    customFontName: String? = null,
    onPickFontFile: (com.mediaviewer.platform.PlatformUri) -> Unit = {},
    onResetFont: () -> Unit = {},
    // Item 1 (Phase 3): the post the user was last looking at, so Settings'
    // glass rims pick up its color the same way the in-post glass buttons do.
    dominantColor: Color = NeutralGlassTint,
    backdrop: GlassBackdrop? = null,
    // Item 8: Friends section (Profiles/Reviews sub-tabs).
    dmConversations: List<com.mediaviewer.model.DmConversation> = emptyList(),
    dmConversationsLoading: Boolean = false,
    friendsReviews: List<com.mediaviewer.model.FriendPopfeedReview> = emptyList(),
    friendsReviewsLoading: Boolean = false,
    onLoadFriendsReviews: () -> Unit = {},
    onOpenProfile: (com.mediaviewer.model.AuthorInfo) -> Unit = {},
    onOpenReview: (com.mediaviewer.model.FriendPopfeedReview) -> Unit = {},
    // Item 8/19: Livestreams section.
    liveFriends: List<com.mediaviewer.model.StreamplaceLiveStream> = emptyList(),
    liveFriendsLoading: Boolean = false,
    onLoadLiveFriends: () -> Unit = {},
    blueskyLiveNow: List<com.mediaviewer.model.BlueskyLiveNowStream> = emptyList(),
    blueskyLiveNowLoading: Boolean = false,
    onLoadMoreLive: () -> Unit = {},
    onLoadBlueskyLiveNow: () -> Unit = {},
    onOpenLivePlayer: (String, String, String) -> Unit = { _, _, _ -> },
    // Bug fix (this session): lets the Hub's AT Protocol page trigger a
    // Mutuals (dmConversations) load/retry itself on compose, the same way
    // it already does for friendsReviews/liveFriends — see the matching
    // comment on AtProtocolPageContent's LaunchedEffect below.
    onEnsureFriends: () -> Unit = {},
    // Hub Blogs section — mirrors Reviews above.
    friendsBlogs: List<com.mediaviewer.model.FriendLeafletBlog> = emptyList(),
    onOpenBlog: (com.mediaviewer.model.FriendLeafletBlog) -> Unit = {},
    // Item (this session): Hub refresh bubble.
    onRefreshHub: () -> Unit = {},
    // Feature (this session): the logged-in user's own avatar URL, so the
    // Hub's rims/background can reflect the user's own profile color
    // instead of whatever post they were last looking at (see below).
    selfAvatarUrl: String? = null,
    // Live Link widget feature: saved Twitch/YouTube channel URLs (Settings
    // input), the live state shared with the widget/periodic worker
    // (LiveLinkManager/PreferencesManager are the actual source of truth —
    // these are just read-outs of it for this composition), and the three
    // actions every one of the widget/Settings/Hub-row surfaces funnels
    // through the exact same way.
    liveTwitchUrl: String? = null,
    liveYoutubeUrl: String? = null,
    liveActivePlatform: com.mediaviewer.model.LiveNowPlatform? = null,
    onSaveLiveTwitchUrl: (String) -> Unit = {},
    onSaveLiveYoutubeUrl: (String) -> Unit = {},
    onCreateLiveLinkWidget: () -> Unit = {},
    onToggleLiveLink: (com.mediaviewer.model.LiveNowPlatform) -> Unit = {},
    onEndLiveLink: () -> Unit = {},
    // Hub feed row: drag a feed chip to reorder it / drop it on "Remove".
    onMoveFeed: (Int, Int) -> Unit = { _, _ -> },
    onRemoveFeed: (String) -> Unit = {},
    /** Pins / unpins a feed (Bluesky's own pinned feeds). */
    onTogglePinFeed: (String) -> Unit = {},
    // Reworked Settings page: multiple accounts, tagging-model download and
    // the e621 download button — see SettingsExtras.
    settingsExtras: SettingsExtras = SettingsExtras()
) {
    // Feature (this session): every rim/background tint throughout the Hub
    // (all three pages — Settings/AT Protocol/e621 — plus the background
    // gradient and the page-switcher chips at the top) used to reflect the
    // currently-viewed POST's dominant color, inherited from the same
    // `dominantColor` the feed/Grid/Comments screens use. Per feedback, the
    // Hub should instead reflect the logged-in user's OWN profile picture —
    // the same idea DmInboxOverlay already applies to "your" message
    // bubbles via `selfAvatarUrl` (see its `myTint`). Shadowing the
    // `dominantColor` parameter here, once, is what actually makes this
    // apply everywhere: every one of this file's `tint = dominantColor` /
    // `panelTint = dominantColor` call sites (in this composable and in the
    // three page-content composables it calls, which all just receive
    // whatever's passed in under that same parameter name) automatically
    // picks up the profile color with no per-call-site changes needed, and
    // no risk of missing one across a file this size. Falls back to the
    // post color if there's no avatar yet (e.g. profile hasn't loaded).
    val dominantColor = rememberSelfTint(selfAvatarUrl, dominantColor)
    // (Drawn anew while Settings is open from your profile's menu, like when
    // the phone turns dark, it's still Settings.)
    var hubPage by remember { mutableStateOf(if (com.mediaviewer.util.UiToggles.v3Ui && Dock.menuPage == ProfileMenuItem.SETTINGS) HubPage.SETTINGS else HubPage.MAIN) }
    // Settings/Credits switch at the right end of the bottom bar — only
    // meaningful while the Settings page is showing, and always starts on
    // Settings.
    var settingsTab by remember { mutableStateOf(SettingsTab.SETTINGS) }
    LaunchedEffect(hubPage) { if (hubPage != HubPage.SETTINGS) settingsTab = SettingsTab.SETTINGS }
    androidx.compose.runtime.SideEffect { Tips.hubMainShowing = hubPage == HubPage.MAIN }
    // Tracks the direction of the most recent page change (Settings <-> Main
    // via the More button / its own back action).
    var hubPageForward by remember { mutableStateOf(true) }
    val hubPages = remember { listOf(HubPage.SETTINGS, HubPage.MAIN) }
    // Bug fix (per feedback): this used to also call onSwitchMode(...) here,
    // meaning just navigating to (or swiping past) the AT Protocol/e621 Hub
    // page immediately flipped the active feed and triggered a load/refresh
    // — even if the user was just passing through and never actually
    // swiped up into that feed. Now this purely changes which Hub page is
    // showing; see onReturnToFeed below for where the actual mode switch
    // now happens.
    fun goToHubPage(target: HubPage, forward: Boolean = hubPages.indexOf(target) >= hubPages.indexOf(hubPage)) {
        hubPageForward = forward
        hubPage = target
    }
    // Back from the Settings page returns to the Hub.
    fun leaveSettings() { if (!onLeaveMenuPage()) goToHubPage(HubPage.MAIN) }
    com.mediaviewer.ui.compat.BackHandler(enabled = hubPage == HubPage.SETTINGS) { leaveSettings() }
    // (v3's Settings have no dock.)
    androidx.compose.runtime.DisposableEffect(hubPage) {
        val here = hubPage == HubPage.SETTINGS
        SettingsPages.showing = here
        // (Only on leaving it: coming in may have asked for one of its pages.)
        onDispose { if (here) SettingsPages.leave() }
    }
    fun showSupport() {
        if (com.mediaviewer.util.UiToggles.v3Ui) SettingsPages.open = SettingsGroup.SUPPORT else settingsTab = SettingsTab.SUPPORT
    }
    // A profile's "Supporter" label (and anything else that asks): jump
    // straight to Settings → Support Stellar.
    val supportPageRequest = com.mediaviewer.util.UiToggles.supportPageRequest
    LaunchedEffect(supportPageRequest) {
        if (supportPageRequest > 0) {
            goToHubPage(HubPage.SETTINGS)
            showSupport()
            com.mediaviewer.util.UiToggles.supportPageRequest = 0
        }
    }
    // (v3: Settings is in your profile's menu.)
    val settingsRequest = Dock.settingsRequest
    LaunchedEffect(settingsRequest) {
        if (settingsRequest != null) { goToHubPage(HubPage.SETTINGS); if (settingsRequest == SettingsTab.SUPPORT) showSupport() else settingsTab = settingsRequest; Dock.settingsRequest = null }
    }
    // The dock's Home button: the Hub's main page.
    val homeRequest = Dock.homeRequest
    LaunchedEffect(homeRequest) {
        if (homeRequest > 0) {
            HubCustomize.open = false
            if (hubPage != HubPage.MAIN) goToHubPage(HubPage.MAIN)
            Dock.homeRequest = 0
        }
    }
    // Item 14: the Hub is one page now (Settings/AT Protocol/e621 chips are
    // gone — e621's own navigation folded into this page, its login moved
    // to Settings, see AtProtocolPageContent/SettingsPageContent), so
    // there's only one feed mode a generic "Return to Feed" tap can mean
    // anymore: Bluesky. e621 Hot/Favorites/Following are self-contained
    // now — each one switches mode and jumps straight to the feed itself,
    // rather than deferring to this button (see AtProtocolPageContent's
    // onOpenE621* handlers).
    //
    // Tapping a feed chip only *picks* it (highlights it) — nothing opens
    // until Timeline or Explore is tapped, which then opens the picked feed
    // in that view. With nothing new picked, they just go back into the
    // current feed in that view.
    var pickedFeed by remember { mutableStateOf<PickedFeed?>(null) }
    fun onReturnToFeed(explore: Boolean) {
        val picked = pickedFeed
        pickedFeed = null
        val isNewPick = picked != null && (authorFeedState != null || picked.uri != selectedFeedUri)
        if (hubPage == HubPage.MAIN) onSwitchMode(AppMode.BLUESKY)
        if (isNewPick) onOpenFeed(picked!!.uri, explore) else onEnterFeedView(explore)
    }

    // Bug fix (item 5 — Hub upload bubbles need a genuine "cutout" look):
    // a dedicated layer that paints — and, when liquidGlass, live-records
    // into its own GraphicsLayer — *only* this plain background gradient,
    // with nothing else ever drawn into it. Every other bit of the Hub
    // (chips, cards, the scrollable page content) is a sibling drawn on top
    // of this, never inside it, so this layer's recorded pixels are always
    // just the flat gradient alone, never whatever happens to be visually
    // on top of it at that spot on screen. Sampling this as a GlassBackdrop
    // (see hubBackgroundBackdrop below) is what gives the new upload bubble
    // stack (HubUploadBubble) an actual "hole punched through to the
    // background" look even where it visually overlaps a card, instead of
    // just a translucent tint over that card's own sharp pixels — the same
    // effect ReturnToFeedBar gets "for free" by sitting below all the
    // scrollable content instead, where there's simply nothing else to
    // punch through in the first place.
    val hubBackgroundLayer = rememberGraphicsLayer()
    var hubBackgroundOrigin by remember { mutableStateOf(Offset.Zero) }
    val hubBackgroundBackdrop = remember(liquidGlass, hubBackgroundLayer) {
        if (liquidGlass) GlassBackdrop(hubBackgroundLayer) { hubBackgroundOrigin } else null
    }

    val feedDrag = remember { HubFeedDragState() }
    // (Customize Hub doesn't stay open behind a closed Hub.)
    DisposableEffect(Unit) { onDispose { HubCustomize.open = false } }

    // Settings/Timeline/Explore/Post: at the bottom, or (landscape, the
    // main page) in the top row beside the search bar.
    val hubLandscape = rememberLandscape()
    // (Separate portrait/landscape Hub layouts: the one for this way up.)
    LaunchedEffect(hubLandscape) { com.mediaviewer.util.HubLayout.setOrientation(hubLandscape) }
    val hubBarAtTop = !com.mediaviewer.util.UiToggles.v3Ui && hubLandscape && hubPage == HubPage.MAIN && bskyLoggedIn
    val hubBar: @Composable (Boolean) -> Unit = { atTop ->
        // A profile picked in the feed selector: Timeline/Explore
        // become one "Return to Profile" button.
        val profileFeed = authorFeedState?.author?.takeIf { !it.isSpecialFeed() }
        ReturnToFeedBar(
            returnToProfile = hubPage == HubPage.MAIN && pickedFeed == null && profileFeed != null,
            // Same as swiping up on the Hub: back into that
            // profile's feed in whichever of Timeline/Explore was
            // used last.
            onReturnToProfile = { if (bskyLoggedIn) { onSwitchMode(AppMode.BLUESKY); onSwipeToFeed() } else onReturnToProfile() },
            liquidGlass = liquidGlass, tint = dominantColor, backdrop = null,
            uploadBackdrop = hubBackgroundBackdrop,
            onReturnToFeed = { explore -> onReturnToFeed(explore) },
            onOpenSettings = { goToHubPage(if (hubPage == HubPage.SETTINGS) HubPage.MAIN else HubPage.SETTINGS) },
            // Fix (per feedback): the More popup's Refresh bubble
            // must always appear — ReturnToFeedBar only feeds this
            // through to HubSettingsButton, so pass it unconditionally
            // instead of nulling it on the Settings page.
            onRefresh = onRefreshHub,
            showPillAndUpload = hubPage == HubPage.MAIN && bskyLoggedIn,
            hasVisitedFeed = hasVisitedFeed,
            onOpenComposePost = onOpenComposePost,
            settingsOpen = (hubPage == HubPage.SETTINGS),
            settingsTab = settingsTab,
            onSettingsTabChange = { settingsTab = it },
            atTop = atTop
        )

    }

    Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { feedDrag.rootOrigin = it.positionInRoot() }) {
        // The Hub's background: a dim wash of your profile color with the
        // starry sky over it (see SpaceSky). Recorded into
        // hubBackgroundLayer so every glass bubble on the Hub blurs the
        // stars behind it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (liquidGlass) Modifier
                        .onGloballyPositioned { hubBackgroundOrigin = it.positionInRoot() }
                        .drawWithContent {
                            if (GradientGlass.recording) { hubBackgroundLayer.record { this@drawWithContent.drawContent() }; drawLayer(hubBackgroundLayer) } else drawContent()
                        }
                    else Modifier.background(OledBlack)
                )
        ) {
            // Signed out (the login page): plain black space, no tint.
            if (!bskyLoggedIn) SpaceSky(Color.Black, Modifier.matchParentSize())
            else if (liquidGlass) SpaceSky(dominantColor, Modifier.matchParentSize())
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                // (Landscape Settings: no gap for a camera cutout at the top.)
                // (v3's homescreen runs on behind the camera, and starts below it.)
                .padding(top = if (hubLandscape && hubPage == HubPage.SETTINGS || hubPage == HubPage.MAIN && com.mediaviewer.util.UiToggles.v3Ui && bskyLoggedIn) 0.dp else rememberTopCutoutClearance())
                // (…and the camera cutout and gesture bar's room on the left
                // and right instead, the same on both sides.)
                .then(if (hubLandscape && hubPage == HubPage.SETTINGS) Modifier.padding(horizontal = rememberLandscapeEdgePadding()) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The main page's search bar sits right under the camera cutout
            // (the same line profile banners start on); Settings keeps a gap.
            if (hubPage == HubPage.SETTINGS && !hubLandscape) Spacer(Modifier.height(8.dp))

            // Item 14: the Settings/AT Protocol/e621 chip row is gone — the
            // Hub is a single page now (this Column's own scroll content
            // starts with the search bar, per item 14's "search bar will
            // now be at the top"), reached by default, with Settings
            // reachable only via the new HubSettingsButton at the bottom (see
            // ReturnToFeedBar) instead of a top-level chip.

            Box(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    targetState = hubPage,
                    transitionSpec = {
                        val dir = if (hubPageForward) 1 else -1
                        if (PageSlide.running) return@AnimatedContent androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                        (slideInHorizontally(animationSpec = tween(220)) { w -> dir * w })
                            .togetherWith(slideOutHorizontally(animationSpec = tween(220)) { w -> -dir * w })
                    },
                    label = "hubPage"
                ) { page ->
                    when (page) {
                        HubPage.SETTINGS -> Crossfade(
                            targetState = settingsTab,
                            animationSpec = tween(if (reducedAnimations || PageSlide.running) 0 else 200),
                            label = "settingsTab"
                        ) { tab ->
                            when (tab) {
                                SettingsTab.CREDITS -> AboutPageContent()
                                SettingsTab.SUPPORT -> SupportPageContent(liquidGlass = liquidGlass, tint = dominantColor)
                                SettingsTab.SETTINGS -> SettingsPageContent(
                                    selfAvatarUrl = selfAvatarUrl, onBack = { leaveSettings() },
                                    reducedAnimations = reducedAnimations, onToggleReducedAnimations = onToggleReducedAnimations,
                                    hateFunBlurNsfw = hateFunBlurNsfw, onToggleHateFunBlurNsfw = onToggleHateFunBlurNsfw,
                                    squareGridRounded = squareGridRounded, onToggleSquareGridRounded = onToggleSquareGridRounded,
                                    followerScanState = followerScanState, onRescanFollowersFromScratch = onRescanFollowersFromScratch,
                                    hideTextOnlyPosts = hideTextOnlyPosts, onToggleHideTextOnlyPosts = onToggleHideTextOnlyPosts,
                                    liquidGlass = liquidGlass, onToggleLiquidGlass = onToggleLiquidGlass,
                                    liquidGlassIntensity = liquidGlassIntensity, onSetLiquidGlassIntensity = onSetLiquidGlassIntensity,
                                    glassRimIntensity = glassRimIntensity, onSetGlassRimIntensity = onSetGlassRimIntensity,
                                    glassRimVibrantSecondary = glassRimVibrantSecondary, onToggleGlassRimVibrantSecondary = onToggleGlassRimVibrantSecondary,
                                    translationEnabled = translationEnabled, translationTargetLang = translationTargetLang,
                                    onToggleTranslation = onToggleTranslation, onSelectTranslationLanguage = onSelectTranslationLanguage,
                                    customFontName = customFontName, onPickFontFile = onPickFontFile, onResetFont = onResetFont,
                                    bskyLoggedIn = bskyLoggedIn, bskyHandle = bskyHandle,
                                    isLoading = isLoading, onLoginBluesky = onLoginBluesky, onLogoutBluesky = onLogoutBluesky,
                                    e621LoggedIn = e621LoggedIn, e621Username = e621Username,
                                    onLoginE621 = { user, key -> onSaveE621Credentials(user, key) }, onLogoutE621 = onLogoutE621,
                                    downloadOnLike = downloadOnLike, onToggleDownloadOnLike = onToggleDownloadOnLike,
                                    downloadProgress = downloadProgress, onDownloadAllLiked = onDownloadAllLiked, onCancelDownload = onCancelDownload,
                                    tagPostWhenLiked = tagPostWhenLiked, onToggleTagPostWhenLiked = onToggleTagPostWhenLiked,
                                    taggingRunning = taggingRunning, taggingScanned = taggingScanned, taggingTagged = taggingTagged,
                                    ownDatasetCount = ownDatasetCount,
                                    onLocallyTagAllLiked = onLocallyTagAllLiked,
                                    onDeleteTaggedDatabase = onDeleteTaggedDatabase,
                                    importedDatasets = importedDatasets,
                                    onExportDataset = onExportDataset,
                                    onDeleteImportedDataset = onDeleteImportedDataset,
                                    combineListsAndPacks = combineListsAndPacks, onToggleCombineListsPacks = onToggleCombineListsPacks,
                                    autoAddToOnFollow = autoAddToOnFollow, onToggleAutoAddToOnFollow = onToggleAutoAddToOnFollow,
                                    extras = settingsExtras,
                                    dominantColor = dominantColor, backdrop = hubBackgroundBackdrop ?: backdrop,
                                    liveTwitchUrl = liveTwitchUrl, liveYoutubeUrl = liveYoutubeUrl,
                                    onSaveLiveTwitchUrl = onSaveLiveTwitchUrl, onSaveLiveYoutubeUrl = onSaveLiveYoutubeUrl,
                                    onCreateLiveLinkWidget = onCreateLiveLinkWidget
                                )
                            }
                        }
                        // v3: the homescreen. None of the Hub is composed, so
                        // none of it loads or runs. (Signed out, this page is
                        // the login page in both looks.)
                        HubPage.MAIN -> if (com.mediaviewer.util.UiToggles.v3Ui && bskyLoggedIn) HomeFeeds(availableFeeds, liquidGlass, dominantColor, wide = hubLandscape, onOpenSearch = onOpenSearch, onRemoveFeed = onRemoveFeed)
                        else AtProtocolPageContent(
                            bskyLoggedIn = bskyLoggedIn, bskyHandle = bskyHandle,
                            availableFeeds = availableFeeds, selectedFeedUri = selectedFeedUri, authorFeedState = authorFeedState,
                            onShowLikes = onShowLikes, onShowFriends = onShowFriends,
                            selfProfile = selfProfile, onOpenOwnProfile = onOpenOwnProfile,
                            onShowSaves = onShowSaves, onShowHistory = onShowHistory, onOpenDmInbox = onOpenDmInbox,
                            onShowMyLikes = onShowMyLikes, onShowMyReposts = onShowMyReposts,
                            onOpenInbox = onOpenInbox, inboxUnreadCount = inboxUnreadCount, dmUnreadCount = dmUnreadCount,
                            onSelectFeed = { uri -> pickedFeed = PickedFeed(uri) }, isLoading = isLoading,
                            highlightedFeedUri = pickedFeed.let { if (it != null) it.uri else selectedFeedUri },
                            authorChipSelected = pickedFeed == null && authorFeedState != null,
                            onTapAuthorChip = { pickedFeed = null },
                            onLoginBluesky = onLoginBluesky, onOpenSearch = onOpenSearch,
                            liquidGlass = liquidGlass, dominantColor = dominantColor, backdrop = hubBackgroundBackdrop ?: backdrop,
                            dmConversations = dmConversations, dmConversationsLoading = dmConversationsLoading,
                            friendsReviews = friendsReviews,
                            friendsReviewsLoading = friendsReviewsLoading, onLoadFriendsReviews = onLoadFriendsReviews,
                            onOpenProfile = onOpenProfile, onOpenReview = onOpenReview,
                            liveFriends = liveFriends, liveFriendsLoading = liveFriendsLoading,
                            onLoadLiveFriends = onLoadLiveFriends,
                            blueskyLiveNow = blueskyLiveNow, blueskyLiveNowLoading = blueskyLiveNowLoading, onLoadMoreLive = onLoadMoreLive,
                            onLoadBlueskyLiveNow = onLoadBlueskyLiveNow, onOpenLivePlayer = onOpenLivePlayer,
                            onEnsureFriends = onEnsureFriends,
                            friendsBlogs = friendsBlogs, onOpenBlog = onOpenBlog, selfDid = selfDid,
                            subscribedReviewDids = subscribedReviewDids, subscribedBlogDids = subscribedBlogDids,
                            followerScanState = followerScanState, followerScanCompletedOnce = followerScanCompletedOnce,
                            onStartFollowerScan = onStartFollowerScan, onDismissFollowerScanResult = onDismissFollowerScanResult,
                            onRefreshHub = onRefreshHub,
                            onReturnToFeed = { onReturnToFeed(explore = false) },
                            // (A feed picked in the Feeds row but not opened yet:
                            // scrolling past the end opens THAT feed in Explore,
                            // not the one that was open before.)
                            onSwipeBackToFeed = {
                                if (bskyLoggedIn) {
                                    if (pickedFeed != null) onReturnToFeed(explore = true)
                                    else { onSwitchMode(AppMode.BLUESKY); onSwipeToFeed() }
                                }
                            },
                            hasVisitedFeed = hasVisitedFeed,
                            liveTwitchUrl = liveTwitchUrl, liveYoutubeUrl = liveYoutubeUrl,
                            liveActivePlatform = liveActivePlatform,
                            onToggleLiveLink = onToggleLiveLink, onEndLiveLink = onEndLiveLink,
                            feedDrag = feedDrag, onMoveFeed = onMoveFeed, onRemoveFeed = onRemoveFeed, onTogglePinFeed = onTogglePinFeed,
                            // Item 14: e621's Hot/Favorites/Following quick
                            // buttons folded in here (were the standalone
                            // e621 page's whole reason to exist) — shown
                            // only once logged in, and each one now jumps
                            // straight to the feed itself (switching
                            // AppMode.E621 first) instead of relying on a
                            // separate page-aware "Return to Feed" tap, now
                            // that there's only one such button left and it
                            // always means Bluesky (see onReturnToFeed
                            // above).
                            otherAccounts = settingsExtras.otherBskyAccounts,
                            showSwitchAccountsRow = settingsExtras.showSwitchAccountsRow,
                            onSwitchAccount = settingsExtras.onSwitchBskyAccount,
                            e621LoggedIn = e621LoggedIn && com.mediaviewer.util.FeatureFlags.E621_ENABLED, e621SearchTags = e621SearchTags,
                            onOpenE621Hot = { onSwitchMode(AppMode.E621); onSearchE621("order:hot"); onSwipeToFeed() },
                            onOpenE621Search = { tags -> onSwitchMode(AppMode.E621); onSearchE621(tags); onSwipeToFeed() },
                            onOpenE621Favorites = { onSwitchMode(AppMode.E621); onShowE621Favorites(); onSwipeToFeed() },
                            onOpenE621Following = { onSwitchMode(AppMode.E621); onShowE621Following(); onSwipeToFeed() },
                            hubLists = settingsExtras.hubLists,
                            onLoadHubList = settingsExtras.onLoadHubList,
                            onLoadMoreHubList = settingsExtras.onLoadMoreHubList,
                            onOpenHubListPost = settingsExtras.onOpenHubListPost,
                            topBar = if (hubBarAtTop) ({ hubBar(true) }) else null,
                            settingsExtras = settingsExtras
                        )
                    }
                }
            }

            // Item 11: the Refresh/Return to Feed/Upload bar now renders
            // once, here — outside and below the scrollable per-page
            // content (the `weight(1f)` Box above) — instead of being
            // pinned as an overlay layer on top of it inside each page.
            // This Column has no scroll container of its own, so this bar
            // sits on the exact same plain, un-scrolling background
            // gradient the "Created by Recho Raccoon" credit right below it
            // does — nothing can ever scroll behind it, which is why the
            // old opaque-backing workaround inside ReturnToFeedBar/
            // HubRefreshBubble/HubUploadBubble is gone too (see their own
            // comments). Hidden on the Settings page, same as before (it
            // has no corresponding feed mode to return to), and only shown
            // for a page once its account is actually logged in — matching
            // exactly what AtProtocolPageContent/E621PageContent used to
            // gate on internally.
            val showReturnBar = when (hubPage) {
                HubPage.MAIN -> bskyLoggedIn
                HubPage.SETTINGS -> false
            }
            // While a feed chip is held: a "Remove" bubble floats just above
            // the Return to Feed bar (a zero-height anchor, so it overlays the
            // page instead of pushing the bar down). Drop the chip on it to
            // unsave that feed.
            Box(Modifier.fillMaxWidth().height(0.dp).zIndex(2f), contentAlignment = Alignment.BottomCenter) {
                HubRemoveDropTarget(feedDrag, liquidGlass, tint = dominantColor)
            }
            // The bar sits right at the bottom now (the old credit line under
            // it is gone), just clear of the system navigation bar.
            // Landscape, on the Hub's main page: the bar moves up into the
            // top row beside the search bar (see AtProtocolPageContent's
            // topBar); on the Settings page it stays down here, its edges
            // lined up with the Settings column's.
            // (Signed out, the login page stands alone: no Settings button.)
            // (v3 has no second bar above the dock.)
            if (!(com.mediaviewer.util.UiToggles.v3Ui && bskyLoggedIn) && !hubBarAtTop && (bskyLoggedIn || hubPage == HubPage.SETTINGS)) Box(
                Modifier.landscapeReadable(if (hubPage == HubPage.SETTINGS && settingsTab == SettingsTab.SETTINGS) SETTINGS_LANDSCAPE_WIDTH else Landscape.READABLE_WIDTH)
                    .padding(horizontal = if (hubLandscape && hubPage == HubPage.SETTINGS) 0.dp else if (hubLandscape) 16.dp else 14.dp).padding(top = if (hubLandscape) 2.dp else 6.dp)
                    // (Landscape Settings: no gap for the navigation bar — its
                    // handle sits between the bar's two ends.)
                    .then(if (hubLandscape && hubPage == HubPage.SETTINGS) Modifier else Modifier.windowInsetsPadding(WindowInsets.navBarSpace))
                    .padding(bottom = if (hubLandscape) 4.dp else 10.dp)
            ) { hubBar(false) }
        }

        // The held feed chip, popped up and following the finger.
        HubFeedDragGhost(feedDrag, liquidGlass, dominantColor)

        // Customize Hub: a page of its own over the whole Hub (no search
        // bar or Timeline / Explore), with a Back button at its top left.
        androidx.compose.animation.AnimatedVisibility(
            visible = HubCustomize.open && bskyLoggedIn,
            enter = androidx.compose.animation.slideInHorizontally(tween(220)) { it } + androidx.compose.animation.fadeIn(tween(220)),
            exit = androidx.compose.animation.slideOutHorizontally(tween(220)) { it } + androidx.compose.animation.fadeOut(tween(220))
        ) {
            CustomizeHubPage(settingsExtras, liquidGlass, dominantColor, hubBackgroundBackdrop)
        }
    }
}

/** Whether Customize Hub's page is open (it's left with Back). */
internal object HubCustomize {
    var open by mutableStateOf(false)
}

/** Customize Hub's own page (see CustomizeHubSection): the Hub's starry
 *  background, Back at the top left with the page's name beside it, and
 *  the layout and settings under them, edged like the Hub's search bar. */
@Composable
private fun CustomizeHubPage(extras: SettingsExtras, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?) {
    com.mediaviewer.ui.compat.BackHandler { HubCustomize.open = false }
    val top = rememberTopCutoutClearance()
    val landscape = rememberLandscape()
    Box(
        Modifier.fillMaxSize()
            // (Touches stop here: nothing under the page reacts.)
            .blockClicksBehind()
            .then(if (liquidGlass) Modifier else Modifier.background(OledBlack))
    ) {
        if (liquidGlass) SpaceSky(tint, Modifier.matchParentSize())
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .then(if (landscape) Modifier.padding(horizontal = rememberLandscapeEdgePadding()) else Modifier)
                .padding(start = 16.dp, end = 16.dp, top = top, bottom = 24.dp)
                .windowInsetsPadding(WindowInsets.navBarSpace)
        ) {
            Box(Modifier.fillMaxWidth().height(BACK_BUBBLE_SIZE), contentAlignment = Alignment.Center) {
                Text(
                    "Customize Hub", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 52.dp)
                )
            }
            CustomizeHubSection(
                extras = extras, liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                // Landscape: the layout on the left, the settings on the right.
                split = landscape
            )
        }
        // Back, fixed at the top left: the very button profiles have.
        Box(Modifier.padding(start = 12.dp, top = top)) {
            ProfileBackBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop, onClick = { HubCustomize.open = false })
        }
    }
}

// ── AT Protocol page: login form, feed row, quick-access buttons, and every
// Bluesky-specific setting — item 5. ──────────────────────────────────────
/** A feed chip the person has tapped in the Hub (not opened yet). The
 *  wrapper keeps "picked a feed whose uri is null" distinct from "nothing
 *  picked". */
private data class PickedFeed(val uri: String?)

@Composable
private fun AtProtocolPageContent(
    bskyLoggedIn: Boolean,
    bskyHandle: String,
    availableFeeds: List<BskyFeedInfo>,
    selectedFeedUri: String?,
    authorFeedState: MainViewModel.AuthorFeedSavedState?,
    onShowLikes: () -> Unit,
    onShowFriends: () -> Unit,
    selfProfile: com.mediaviewer.model.ProfileData?,
    onOpenOwnProfile: () -> Unit,
    onShowSaves: () -> Unit,
    onShowHistory: () -> Unit,
    onShowMyLikes: () -> Unit = {},
    onShowMyReposts: () -> Unit = {},
    onOpenDmInbox: () -> Unit,
    onOpenInbox: () -> Unit = {},
    inboxUnreadCount: Int = 0,
    dmUnreadCount: Int = 0,
    onSelectFeed: (String?) -> Unit,
    isLoading: Boolean,
    onLoginBluesky: (String, String) -> Unit,
    onOpenSearch: () -> Unit,
    liquidGlass: Boolean,
    dominantColor: Color,
    backdrop: GlassBackdrop?,
    // Which feed chip shows as picked (the one Timeline/Explore will open).
    highlightedFeedUri: String? = selectedFeedUri,
    authorChipSelected: Boolean = authorFeedState != null,
    onTapAuthorChip: () -> Unit = {},
    // Item 8: Friends section (Profiles/Reviews sub-tabs).
    dmConversations: List<com.mediaviewer.model.DmConversation> = emptyList(),
    dmConversationsLoading: Boolean = false,
    friendsReviews: List<com.mediaviewer.model.FriendPopfeedReview> = emptyList(),
    friendsReviewsLoading: Boolean = false,
    onLoadFriendsReviews: () -> Unit = {},
    onOpenProfile: (com.mediaviewer.model.AuthorInfo) -> Unit = {},
    onOpenReview: (com.mediaviewer.model.FriendPopfeedReview) -> Unit = {},
    // Feature: auto-subscribe — the signed-in user is now auto-subscribed
    // to their own Reviews/Blogs too (so their reviews show up on a
    // title's page alongside everyone else's), but that means
    // friendsReviews/friendsBlogs can contain the user's own entries. Used
    // below to filter those back out of just the Hub preview rows, which
    // are meant to be "what your friends posted", not "what you posted".
    selfDid: String = "",
    subscribedReviewDids: Set<String> = emptySet(),
    subscribedBlogDids: Set<String> = emptySet(),
    followerScanState: MainViewModel.FollowerScanState = MainViewModel.FollowerScanState.Idle,
    followerScanCompletedOnce: Boolean = false,
    onStartFollowerScan: () -> Unit = {},
    onDismissFollowerScanResult: () -> Unit = {},
    // Item 8/19: Livestreams section.
    liveFriends: List<com.mediaviewer.model.StreamplaceLiveStream> = emptyList(),
    liveFriendsLoading: Boolean = false,
    onLoadLiveFriends: () -> Unit = {},
    blueskyLiveNow: List<com.mediaviewer.model.BlueskyLiveNowStream> = emptyList(),
    blueskyLiveNowLoading: Boolean = false,
    onLoadMoreLive: () -> Unit = {},
    onLoadBlueskyLiveNow: () -> Unit = {},
    // Item (this session): generic over both Live sources — see
    // MainViewModel.PlayingLiveStream.
    onOpenLivePlayer: (String, String, String) -> Unit = { _, _, _ -> },
    onEnsureFriends: () -> Unit = {},
    // Hub Blogs section — mirrors Reviews.
    friendsBlogs: List<com.mediaviewer.model.FriendLeafletBlog> = emptyList(),
    onOpenBlog: (com.mediaviewer.model.FriendLeafletBlog) -> Unit = {},
    // Item (this session): Hub refresh bubble.
    onRefreshHub: () -> Unit = {},
    // Item (this session): replaces the removed swipe-up-to-feed gesture.
    onReturnToFeed: () -> Unit = {},
    /** A swipe up that starts at the very bottom of the page. */
    onSwipeBackToFeed: () -> Unit = {},
    hasVisitedFeed: Boolean = false,
    feedDrag: HubFeedDragState = remember { HubFeedDragState() },
    onMoveFeed: (Int, Int) -> Unit = { _, _ -> },
    onRemoveFeed: (String) -> Unit = {},
    onTogglePinFeed: (String) -> Unit = {},
    // Live Link widget feature: mirrors the widget's own toggle as the very
    // bottom row of this page, per the feature request — only rendered once
    // at least one channel URL is saved (see the bottom of this function).
    liveTwitchUrl: String? = null,
    liveYoutubeUrl: String? = null,
    liveActivePlatform: com.mediaviewer.model.LiveNowPlatform? = null,
    onToggleLiveLink: (com.mediaviewer.model.LiveNowPlatform) -> Unit = {},
    onEndLiveLink: () -> Unit = {},
    // Item 14: e621's Hot/Favorites/Following/tag-search quick access,
    // folded in here from the removed standalone e621 page — shown only
    // once logged in (login itself now lives in Settings).
    // Multiple accounts: every other signed-in AT Protocol account, for the
    // "Switch Accounts" row at the very bottom of this page.
    otherAccounts: List<com.mediaviewer.util.StoredBskyAccount> = emptyList(),
    showSwitchAccountsRow: Boolean = true,
    onSwitchAccount: (String) -> Unit = {},
    e621LoggedIn: Boolean = false,
    e621SearchTags: String = "",
    onOpenE621Hot: () -> Unit = {},
    onOpenE621Search: (String) -> Unit = {},
    onOpenE621Favorites: () -> Unit = {},
    onOpenE621Following: () -> Unit = {},
    // Customize Hub: list rows' content + actions (see HubListSection).
    hubLists: Map<String, MainViewModel.HubListState> = emptyMap(),
    onLoadHubList: (String) -> Unit = {},
    onLoadMoreHubList: (String) -> Unit = {},
    onOpenHubListPost: (String, String, Int) -> Unit = { _, _, _ -> },
    /** Landscape: the Settings/Timeline/Explore/Post bar, sharing the top
     *  row with the search bar (each takes half). */
    topBar: (@Composable () -> Unit)? = null,
    /** What the Hub's own Customize Hub needs (the same as Settings had). */
    settingsExtras: SettingsExtras = SettingsExtras()
) {
    // Pinned feeds first (Bluesky's pinned feeds) — in the feed chips
    // and the landscape side list alike. A move in this order is turned
    // back into one in the saved order.
    val savedFeeds = availableFeeds
    val onMoveSavedFeed = onMoveFeed
    @Suppress("NAME_SHADOWING")
    val availableFeeds = remember(savedFeeds) {
        savedFeeds.filter { it.pinned } + savedFeeds.filterNot { it.pinned }
    }
    @Suppress("NAME_SHADOWING")
    val onMoveFeed: (Int, Int) -> Unit = { from, to ->
        val a = availableFeeds.getOrNull(from)
        val b = availableFeeds.getOrNull(to)
        if (a != null && b != null) onMoveSavedFeed(savedFeeds.indexOf(a), savedFeeds.indexOf(b))
    }
    // Item 8: both of the new sections' fetches are lazy — kick them off once
    // when this page first composes rather than eagerly for every Hub visit
    // (they only matter once the person actually scrolls down to them, and
    // both no-op internally if already loading/loaded).
    // Bug fix (this session): the Mutuals avatar row used to rely entirely
    // on the app-launch background prefetch succeeding, with no retry if it
    // silently failed (see MainViewModel.ensureDmConversationsLoaded's
    // comment for the actual root cause) — onEnsureFriends() here gives it
    // the same "retry on every Hub visit if not loaded yet" self-healing
    // onLoadFriendsReviews/onLoadLiveFriends already had.
    LaunchedEffect(Unit) {
        onLoadFriendsReviews()
        onLoadLiveFriends()
        onLoadBlueskyLiveNow()
        onEnsureFriends()
    }
    if (!bskyLoggedIn) {
        // Bug fix (this session): this used to be the first child of a
        // Modifier.verticalScroll(...) Column below — a scrollable parent
        // measures its child with an unbounded height, so the child's own
        // fillMaxSize()+Arrangement.Center had no finite height to center
        // within and just wrapped to the top of the content instead. This
        // screen has nothing to scroll (two fields + a button), so it gets
        // its own non-scrolling, fillMaxSize Column instead, which centering
        // actually works inside of.
        // The login page: black space, the big Stellar logo, compact
        // rounded fields in Stellar pink (see LoginScreen). The Hub's own
        // background already draws the starry black sky behind it.
        // (Not while the saved login is still being read: signed in last time,
        // the whole page was made on every launch only to be thrown away.)
        if (!settingsExtras.signingBackIn) LoginScreen(isLoading = isLoading, onLogin = onLoginBluesky, drawBackground = false)
        return
    }

    // Bug fix (revert per feedback — Hub is meant to scroll again): same
    // revert as the Settings page above — re-adding verticalScroll here too.
    // The "fit on one screen without scrolling" constraint that motivated
    // this session's card/skeleton sizing no longer applies once this is
    // reverted, but the sizing itself is left as-is (still reasonable, no
    // reason to churn it further).
    // Bug fix (item 11): the Refresh/Return to Feed/Upload bar no longer
    // lives inside this page's own Box at all — it used to be pinned here
    // as a second layer directly on top of this scrollable Column, which is
    // exactly why it needed a forced-opaque background to stay legible over
    // whatever was scrolling underneath it (see the old comment on
    // ReturnToFeedBar, now removed). It's rendered once, by the outer Hub
    // composable, below the whole page-switching area — see the call site
    // there — sitting on the same plain, un-scrolling background gradient
    // the "Created by Recho Raccoon" credit does, so nothing ever scrolls
    // behind it. This Column now just needs a small fixed bottom margin for
    // breathing room, not a height reserved to avoid an overlay.
    //
    // Feature: auto-subscribe — wrapped in a Box now (it used to be the
    // bare top-level content) purely so the follower-scan completion popup
    // below can layer on top of this scrollable Column instead of needing
    // its own separate screen/route.
    Box(Modifier.fillMaxSize()) {
    // The search bar is fixed (it no longer scrolls with the page); the rest
    // of the Hub scrolls underneath it and is clipped at its bottom edge —
    // the same way content stops at the Return to Feed bar below.
    Column(Modifier.fillMaxSize()) {
        // Landscape (the Hub's main page): a side list down the left like a
        // profile's — search at the top, the Launchpad (swiping between its
        // pages), the feeds as a list, Create Feed, and the Settings/
        // Timeline/Explore/Post bar at the bottom — and every other row
        // scrolling on the right. Portrait: the search bar on top, as ever.
        val hubSidebar = topBar != null
        @Composable
        fun SearchRow(modifier: Modifier) {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val barShape = RoundedCornerShape(22.dp)
            @Composable
            fun SearchBarContent() {
                val tap = rememberHapticTap()
                Row(
                    Modifier.fillMaxSize().clickable { tap(); onOpenSearch() }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = DimGray, modifier = Modifier.size(16.dp))
                    // (One line, shrinking with a narrow side list rather than wrapping.)
                    FitText(
                        com.mediaviewer.i18n.tr("Search"), Modifier.weight(1f), maxSize = 13.sp, minSize = 6.sp,
                        color = DimGray, fontWeight = FontWeight.Normal, textAlign = TextAlign.Start,
                        singleLine = true, shadow = false, alignment = Alignment.CenterStart
                    )
                }
            }
            if (liquidGlass) {
                LiquidGlassSurface(Modifier.weight(1f).height(44.dp), shape = barShape, tint = dominantColor, backdrop = backdrop) { SearchBarContent() }
            } else {
                Box(Modifier.weight(1f).height(44.dp).clip(barShape).background(Color.White.copy(0.06f))) { SearchBarContent() }
            }
            val circleShape = CircleShape
            @Composable
            fun SearchCircleContent() {
                Box(Modifier.fillMaxSize().clickable(onClick = onOpenSearch), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Search, contentDescription = "Search", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            if (liquidGlass) {
                LiquidGlassSurface(Modifier.size(44.dp), shape = circleShape, tint = dominantColor, backdrop = backdrop) { SearchCircleContent() }
            } else {
                Box(Modifier.size(44.dp).clip(circleShape).background(Color.White.copy(0.06f))) { SearchCircleContent() }
            }
        }
        }
        if (!hubSidebar) {
            // The tagging status: in front of the search bar, on a solid
            // fill (nothing moves while it shows).
            Box(Modifier.fillMaxWidth()) {
                SearchRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                PageTaggingStatus(liquidGlass = liquidGlass, tint = dominantColor, backdrop = backdrop, modifier = Modifier.align(Alignment.Center), filled = true)
            }
            Spacer(Modifier.height(6.dp))
        }
    // At the very bottom of the Hub, a further swipe up returns to the
    // Timeline/Explore page you came from — but only a swipe that *starts*
    // at the bottom, so scrolling down to the end never overshoots into it.
    // A lazy list: only the rows on screen are laid out and drawn. It used to
    // be one tall scrolling column, so every row (and every picture in it)
    // was built and kept up to date even far off screen — the Hub's lag.
    val hubScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val latestSwipeBack by rememberUpdatedState(onSwipeBackToFeed)
    val swipeView = rememberPlatformView()
        // Settings → Customize Hub decides which rows show, and in what
        // order (see HubLayout); each row below is its own piece.
        @Composable
        fun FeedsSection() {
        HubRowHeader("Feeds", dominantColor)
        Spacer(Modifier.height(6.dp))

        Box(Modifier.fillMaxWidth().tipAnchor("hub.feeds")) {
        HubFeedRow(
            availableFeeds = availableFeeds, selectedFeedUri = selectedFeedUri, authorFeedState = authorFeedState,
            liquidGlass = liquidGlass, dominantColor = dominantColor, drag = feedDrag,
            onSelectFeed = onSelectFeed, onMoveFeed = onMoveFeed, onRemoveFeed = onRemoveFeed, onTogglePinFeed = onTogglePinFeed,
            highlightedFeedUri = highlightedFeedUri, authorChipSelected = authorChipSelected,
            onTapAuthorChip = onTapAuthorChip
        )
        }
        }

        @Composable
        fun ButtonsSection() {
        Spacer(Modifier.height(8.dp))
        HubRowHeader(selfProfile?.author?.displayName?.ifBlank { null } ?: bskyHandle, dominantColor, Modifier.tipAnchor("hub.launchpad.label"))
        // The Launchpad swipes sideways between two pages. Hold any button
        // and drag it to rearrange: anywhere on its page, onto the other
        // page (hold it at the side of the pad to turn the page), or into a
        // new row under a page's full ones (no limit on rows). The order is kept per
        // account on this device (HubLayout.launchpad).
        val launchPager = androidx.compose.foundation.pager.rememberPagerState { com.mediaviewer.util.HubLayout.launchpad.size }
        // Landscape: both pages side by side, each in full (no swiping).
        val lpSideBySide = rememberLandscape() && !hubSidebar
        val launchpad = com.mediaviewer.util.HubLayout.launchpad
        val lpDrag = remember { LaunchpadDragState() }
        val lpView = rememberPlatformView()
        val lpScope = rememberCoroutineScope()
        val lpSlots = remember { HashMap<Pair<Int, Int>, Rect>() }
        var lpOrigin by remember { mutableStateOf(Offset.Zero) }
        var lpBounds by remember { mutableStateOf<Rect?>(null) }
        val latestLaunchpad by rememberUpdatedState(launchpad)
        val supporter = com.mediaviewer.util.Supporter.active
        fun openApp(app: LaunchApp): () -> Unit = {
            if (supporter) LocalOverlays.launchApp = app else com.mediaviewer.util.Supporter.openPage()
        }
        /** The four parts of the lists button, left to right. */
        val listActions = listOf(onShowMyLikes, onShowMyReposts, onShowSaves, onShowHistory)
        fun lpAction(id: String): () -> Unit = when (id) {
            com.mediaviewer.util.HubLayout.LP_INBOX -> onOpenInbox
            com.mediaviewer.util.HubLayout.LP_PROFILE -> onOpenOwnProfile
            com.mediaviewer.util.HubLayout.LP_DMS -> onOpenDmInbox
            com.mediaviewer.util.HubLayout.LP_LISTS -> onShowSaves
            com.mediaviewer.util.HubLayout.LP_SERVER -> ({ LocalOverlays.openCommunities?.invoke() })
            com.mediaviewer.util.HubLayout.LP_FRIENDS -> onShowFriends
            com.mediaviewer.util.HubLayout.LP_CALENDAR -> openApp(LaunchApp.CALENDAR)
            com.mediaviewer.util.HubLayout.LP_NOTES -> openApp(LaunchApp.NOTES)
            com.mediaviewer.util.HubLayout.LP_CALCULATOR -> openApp(LaunchApp.CALCULATOR)
            com.mediaviewer.util.HubLayout.LP_TIMER -> openApp(LaunchApp.TIMER)
            else -> ({})
        }
        /** One Launchpad button's face (no tap handling: the slot does that). */
        @Composable
        fun LaunchButtonFace(id: String, modifier: Modifier) {
            val locked = !supporter && id in com.mediaviewer.util.HubLayout.UTILITIES
            fun grid(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, iconTint: Color = Color.White, badge: Int = 0,
                     tint: Color = dominantColor, m: Modifier = modifier): @Composable () -> Unit = {
                SettingsGridButton(label, icon, iconTint, liquidGlass, m, {}, panelTint = tint, backdrop = backdrop, badge = badge, locked = locked, tappable = false)
            }
            when (id) {
                com.mediaviewer.util.HubLayout.LP_INBOX -> grid("Inbox", Icons.Default.Email, badge = inboxUnreadCount)()
                com.mediaviewer.util.HubLayout.LP_PROFILE -> ProfileGridButton(selfProfile, bskyHandle, liquidGlass, modifier, {}, panelTint = dominantColor, backdrop = backdrop, tappable = false)
                // (Drop a held feed on DMs to share it in a chat.)
                com.mediaviewer.util.HubLayout.LP_DMS -> grid(
                    "DMs", Icons.Default.Chat, badge = dmUnreadCount,
                    tint = if (feedDrag.overDm) vividAccent(dominantColor) else dominantColor,
                    m = modifier.onGloballyPositioned { if (!lpDrag.active) feedDrag.dmBounds = it.boundsInRoot() }
                        .graphicsLayer { val sc = if (feedDrag.overDm) 1.08f else 1f; scaleX = sc; scaleY = sc }
                )()
                com.mediaviewer.util.HubLayout.LP_LISTS -> LaunchSplitButton(
                    listOf(
                        Icons.Filled.Favorite to "Likes", Icons.Default.Repeat to "Reposts",
                        Icons.Filled.Bookmark to "Saved Posts", Icons.Default.History to "History"
                    ),
                    liquidGlass, modifier, dominantColor, backdrop
                )
                // Colibri spaces (see CommunitiesOverlay).
                com.mediaviewer.util.HubLayout.LP_SERVER -> grid("Communities", Icons.Default.Groups)()
                com.mediaviewer.util.HubLayout.LP_FRIENDS -> grid("From Friends", Icons.Default.Send)()
                com.mediaviewer.util.HubLayout.LP_CALENDAR -> grid("Calendar", Icons.Default.CalendarMonth)()
                com.mediaviewer.util.HubLayout.LP_NOTES -> grid("Notes", Icons.Default.StickyNote2)()
                com.mediaviewer.util.HubLayout.LP_CALCULATOR -> grid("Calculator", Icons.Default.Calculate)()
                com.mediaviewer.util.HubLayout.LP_TIMER -> grid("Timer", Icons.Default.Timer)()
            }
        }
        /** Where the held button would land: the slot under the finger on
         *  the page showing (past the last button = at the end). */
        fun lpRetarget() {
            val id = lpDrag.id ?: return
            val shownPage = launchPager.currentPage
            // (Side by side, every page's slots are under the finger's reach.)
            val hit = lpSlots.entries.firstOrNull { (k, r) -> (lpSideBySide || k.first == shownPage) && r.contains(lpDrag.pointer) }?.key ?: return
            val page = hit.first
            val others = latestLaunchpad.getOrNull(page).orEmpty().filter { it != id }
            val fromPage = latestLaunchpad.indexOfFirst { id in it }
            if (page != fromPage && others.size >= com.mediaviewer.util.HubLayout.LAUNCHPAD_PER_PAGE) return
            val index = hit.second.coerceAtMost(others.size)
            if (page != lpDrag.targetPage || index != lpDrag.targetIndex) {
                lpDrag.targetPage = page
                lpDrag.targetIndex = index
                lpView.hubHaptic(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        // Holding a button at the pad's left/right edge turns the page.
        val lpDensity = LocalDensity.current.density
        LaunchedEffect(lpDrag.active) {
            var edgeSince = 0L
            while (lpDrag.active && !lpSideBySide) {
                androidx.compose.runtime.withFrameMillis { }
                val b = lpBounds ?: continue
                val x = lpDrag.pointer.x
                val edge = 30f * lpDensity
                val dir = when {
                    x < b.left + edge -> -1
                    x > b.right - edge -> 1
                    else -> 0
                }
                val next = launchPager.currentPage + dir
                if (dir == 0 || next !in 0 until launchPager.pageCount || launchPager.isScrollInProgress) { edgeSince = 0L; continue }
                val now = com.mediaviewer.platform.currentTimeMillis()
                if (edgeSince == 0L) edgeSince = now
                else if (now - edgeSince > 450L) {
                    edgeSince = 0L
                    lpView.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY)
                    launchPager.animateScrollToPage(next)
                    lpRetarget()
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().zIndex(if (lpDrag.active) 5f else 0f)
                .tipAnchor("hub.launchpad")
                .onGloballyPositioned { lpOrigin = it.positionInRoot(); lpBounds = it.boundsInRoot() }
                // Hold and drag, handled here for the whole pad (not on each
                // button) so the gesture survives the button moving between
                // slots and pages while it's held.
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { off ->
                            val at = lpOrigin + off
                            val shownPage = launchPager.currentPage
                            val hit = lpSlots.entries.firstOrNull { (k, r) -> (lpSideBySide || k.first == shownPage) && r.contains(at) }
                                ?: return@detectDragGesturesAfterLongPress
                            val page = hit.key.first
                            val id = latestLaunchpad.getOrNull(page)?.getOrNull(hit.key.second)
                                ?: return@detectDragGesturesAfterLongPress
                            lpDrag.id = id
                            lpDrag.grab = at - hit.value.topLeft
                            lpDrag.size = hit.value.size
                            lpDrag.pointer = at
                            lpDrag.targetPage = page
                            lpDrag.targetIndex = hit.key.second
                            lpDrag.active = true
                            feedDrag.launchActive = true
                            lpView.hubHaptic(HapticFeedbackConstants.LONG_PRESS)
                        },
                        onDrag = { change, amount ->
                            if (!lpDrag.active) return@detectDragGesturesAfterLongPress
                            change.consume()
                            lpDrag.pointer += amount
                            lpRetarget()
                        },
                        onDragEnd = {
                            val moved = lpDrag.id
                            if (lpDrag.active && moved != null) {
                                com.mediaviewer.util.HubLayout.moveLaunchpadButton(moved, lpDrag.targetPage, lpDrag.targetIndex)
                                lpView.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY)
                            }
                            lpDrag.reset(); feedDrag.launchActive = false
                        },
                        onDragCancel = { lpDrag.reset(); feedDrag.launchActive = false }
                    )
                }
        ) {
        @Composable
        fun LaunchPage(page: Int) {
            val held = lpDrag.id.takeIf { lpDrag.active }
            val base = launchpad.getOrNull(page).orEmpty().filter { it != held }
            val shown: List<String> = if (held != null && lpDrag.targetPage == page)
                base.toMutableList().apply { add(lpDrag.targetIndex.coerceIn(0, size), held) } else base
            val perRow = com.mediaviewer.util.HubLayout.LAUNCHPAD_PER_ROW
            // While a button is held, every page with room shows one more
            // slot (a third row appears under two full ones).
            val wanted = if (held != null) maxOf(shown.size, base.size + 1) else shown.size
            val slotCount = ((wanted + perRow - 1) / perRow * perRow)
                .coerceIn(perRow, com.mediaviewer.util.HubLayout.LAUNCHPAD_PER_PAGE)
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (row in 0 until slotCount / perRow) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (col in 0 until perRow) {
                            val slot = row * perRow + col
                            val id = shown.getOrNull(slot)
                            Box(
                                Modifier.weight(1f).height(36.dp)
                                    .onGloballyPositioned { lpSlots[page to slot] = it.boundsInRoot() }
                            ) {
                                if (id == null) {
                                    // An empty slot: a faint outline while dragging.
                                    if (held != null) Box(
                                        Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                    )
                                } else key(id) {
                                    val isHeld = id == held
                                    val action by rememberUpdatedState(lpAction(id))
                                    Box(
                                        Modifier.fillMaxSize()
                                            .graphicsLayer { alpha = if (isHeld) 0.25f else 1f }
                                            .pointerInput(id) {
                                                detectTapGestures(onTap = { at ->
                                                    lpView.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY)
                                                    // The lists button: whichever quarter was tapped.
                                                    if (id == com.mediaviewer.util.HubLayout.LP_LISTS) {
                                                        listActions[(at.x / size.width.coerceAtLeast(1) * listActions.size).toInt().coerceIn(0, listActions.lastIndex)]()
                                                    } else action()
                                                })
                                            }
                                    ) { LaunchButtonFace(id, Modifier.fillMaxWidth()) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (lpSideBySide) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).graphicsLayer { clip = false },
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                repeat(launchPager.pageCount) { page -> Box(Modifier.weight(1f)) { LaunchPage(page) } }
            }
        } else androidx.compose.foundation.pager.HorizontalPager(
            state = launchPager,
            // (Landscape's side list: closer to its edges, so the buttons
            // have room for their labels.)
            contentPadding = PaddingValues(horizontal = if (hubSidebar) 6.dp else 16.dp),
            pageSpacing = if (hubSidebar) 12.dp else 16.dp,
            // (No swiping while a button is held: the edges turn the page.)
            userScrollEnabled = !lpDrag.active,
            // The badges poke out past the buttons' corners.
            modifier = Modifier.fillMaxWidth().graphicsLayer { clip = false }.mousePager(launchPager, !lpDrag.active),
            verticalAlignment = Alignment.Top
        ) { page ->
            LaunchPage(page)
        }
        // The held button, lifted and following the finger.
        val ghostId = lpDrag.id
        if (lpDrag.active && ghostId != null) {
            val lift = remember(ghostId) { Animatable(1f) }
            LaunchedEffect(ghostId) { lift.animateTo(1.1f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.5f, stiffness = 600f)) }
            val density = LocalDensity.current
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (lpDrag.pointer.x - lpDrag.grab.x - lpOrigin.x).roundToInt(),
                            (lpDrag.pointer.y - lpDrag.grab.y - lpOrigin.y).roundToInt()
                        )
                    }
                    .size(with(density) { lpDrag.size.width.toDp() }, with(density) { lpDrag.size.height.toDp() })
                    .graphicsLayer {
                        scaleX = lift.value; scaleY = lift.value
                        shadowElevation = 14.dp.toPx()
                        shape = RoundedCornerShape(12.dp)
                        clip = false
                    }
            ) { LaunchButtonFace(ghostId, Modifier.fillMaxWidth()) }
        }
        }
        // Two little dots for the Launchpad's page — drawn over the gap
        // below it (a zero-height anchor), so they add no space of their own.
        // (Not side by side: both pages already show.)
        if (!lpSideBySide && launchPager.pageCount > 1) Box(Modifier.fillMaxWidth().height(0.dp).zIndex(1f), contentAlignment = Alignment.TopCenter) {
            Row(
                Modifier.wrapContentHeight(align = Alignment.Top, unbounded = true).padding(top = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                repeat(launchPager.pageCount) { i ->
                    val on = launchPager.currentPage == i
                    Box(
                        Modifier.size(if (on) 5.dp else 4.dp).clip(CircleShape)
                            .background(if (on) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.32f))
                    )
                }
            }
        }
        }

        @Composable
        fun MutualsSection() {
        // ── Item 8: Mutuals — quick-access avatar row (DM/mutual contacts) ──
        // Bug fix: renamed from "Friends" to "Mutuals" — this row is
        // specifically the mutual-follow set (see loadDmRecipients), and
        // "Friends" was ambiguous/confusing next to the "From Friends" grid
        // button above, which is a different, broader concept.
        // No mutuals at all (once loading has finished): no Mutuals row —
        // not an empty header over a blank strip.
        if (!dmConversationsLoading && dmConversations.none { !it.isGroup && it.isMutual }) return
        Spacer(Modifier.height(14.dp))
        HubRowHeader("Mutuals", dominantColor)
        Spacer(Modifier.height(8.dp))

        // Feature (this session): skeleton placeholders while loading,
        // YouTube-style, instead of a spinner/empty-state swap that used to
        // change this section's height depending on whether it had 0, a
        // few, or many results. Always render at least SKELETON_SLOTS slots
        // (enough to fill a row without scrolling on a typical phone
        // width); real avatars fill in from the front as they arrive, any
        // slots still loading show a pulsing placeholder, and any slots
        // left over once loading is done (genuinely fewer mutuals than
        // slots, or zero) go fully invisible but stay laid out — so the
        // row's height, and therefore the whole page's scroll position,
        // never jumps around loading or after it finishes.
        //
        // Bug fix: this used to filter to `convoId.isNotBlank()` (existing
        // DM threads only) — copied from the DM inbox picker, where that
        // filter is correct (you can't show "history" for a thread that
        // doesn't exist yet), but wrong here. dmConversations already
        // includes every mutual (see loadDmRecipients — mutuals without an
        // existing thread are included with a blank convoId, resolved
        // lazily at send time), so this quick-access row should show all of
        // them, not just people already messaged. Already sorted by most
        // recent interaction by loadDmRecipients.
        // Fix: only people you both follow — open chats with anyone else
        // used to fill this row too.
        val friends = remember(dmConversations) { dmConversations.filter { !it.isGroup && it.isMutual }.map { it.member } }
        // Lazy: only the avatars on screen are loaded (someone with
        // hundreds of mutuals used to load every one of them).
        com.mediaviewer.ui.compat.LazyRow(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(maxOf(MUTUAL_SKELETON_SLOTS, friends.size)) { i ->
                val friend = friends.getOrNull(i)
                val avatarShape = AvatarShape
                Column(
                    Modifier.width(60.dp).then(if (friend != null) Modifier.clickable { onOpenProfile(friend) } else Modifier),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when {
                        friend != null -> {
                            // Item 4: this avatar's own outline is tinted
                            // with its own picture's dominant color, not the
                            // Hub page's shared dominantColor (the signed-in
                            // account's own tint) — every mutual's outline
                            // should reflect the profile icon it's actually
                            // wrapped around.
                            val friendTint = if (friend.avatarUrl != null) rememberDominantColor(friend.avatarUrl) else dominantColor
                            AvatarBubble(friend.avatarUrl, friendTint, liquidGlass)
                            Spacer(Modifier.height(4.dp))
                            Text(friend.displayName, color = Color.White, fontSize = 10.sp, lineHeight = 11.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        dmConversationsLoading -> {
                            ShimmerBox(avatarShape, Modifier.size(52.dp))
                            Spacer(Modifier.height(4.dp))
                            ShimmerBox(RoundedCornerShape(3.dp), Modifier.width(40.dp).height(9.dp))
                        }
                        else -> {
                            // Genuinely no more mutuals to show — invisible,
                            // same footprint, not removed (see comment above).
                            Box(Modifier.size(52.dp))
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.width(40.dp).height(9.dp))
                        }
                    }
                }
            }
        }
        }

        // ── Item: Live / Reviews / Blogs — reorderable Hub sections ──
        // Sorted by most recent post, except Live: the moment someone
        // followed is live right now, Live jumps to the very front — a
        // live stream happening beats "posted 10 minutes ago" regardless
        // of its own recency, per feedback. When nobody's live, Live
        // doesn't really have a "most recent post" of its own to sort by,
        // so it just falls to the back rather than claiming one.
        // Everyone live (Streamplace, and Go Live links anywhere on the
        // network), the people followed first. A Streamplace streamer's own
        // Go Live link would be the same stream twice: only its Streamplace
        // card shows.
        val combinedLive: List<LiveCardSource> = remember(liveFriends, blueskyLiveNow) { combineLiveSources(liveFriends, blueskyLiveNow) }
        // (Only someone followed being live moves the row to the front.)
        val hasCurrentLive = liveFriends.any { it.followed } || blueskyLiveNow.any { it.followed }
        val reviewsRecency = friendsReviews.firstOrNull { it.author.did != selfDid }?.review?.createdAt ?: ""
        val blogsRecency = friendsBlogs.firstOrNull { it.author.did != selfDid }?.blog?.createdAt ?: ""

        // ── Item 8/19: Livestreams — everyone the user follows, combining
        // two distinct sources: Streamplace (an AT-Protocol-native
        // streaming service) and Bluesky's own built-in "Live Now" profile
        // badge (an off-platform link to Twitch/YouTube/etc, added this
        // session — see BlueskyLiveNowStream in Models.kt and
        // MainViewModel.loadBlueskyLiveNowIfNeeded). Both render as the same
        // card shape in one merged, combined row so they read as one
        // section rather than two.
        // Item (this session): every section below only renders at all when
        // it actually has something to show (Livestreams, nearly always
        // busy, has placeholders while it loads) — no skeleton placeholders, no
        // invisible empty-slot spacers reserving a row's worth of height for
        // nothing. A quiet Hub (no subscriptions yet, or subscribed
        // accounts with nothing new) just has fewer sections, not blank/
        // loading ones. Loading states are silent — the section simply
        // appears once the fetch resolves with results instead of showing
        // a spinner or shimmer first.
        @Composable
        fun LiveSectionContent() {
            // While it loads, placeholders the size of the cards hold its
            // place, so it doesn't pop in and push the rows below down.
            val placeholders = combinedLive.isEmpty() && blueskyLiveNowLoading
            if (combinedLive.isEmpty() && !placeholders) return
            // Bug fix (per feedback — too much space above whichever
            // section lands right under Mutuals): tightened from 14dp to
            // 6dp, matching the compact spacing used elsewhere between
            // stacked Hub elements now that the friend-name Text just above
            // (see the Mutuals row) also got its own explicit lineHeight
            // fix — this was partly compensating for that same "Text's
            // default line-height reserves more vertical space than its
            // visible glyphs need" pattern already fixed for pills earlier
            // this session.
            Spacer(Modifier.height(6.dp))
            HubRowHeader("Livestreams", dominantColor)
            Spacer(Modifier.height(8.dp))
            // Lazy, like Reviews: only the cards on screen are built, and
            // nearing the end asks for more of the people live elsewhere.
            val liveListState = androidx.compose.foundation.lazy.rememberLazyListState()
            val nearEnd by remember {
                derivedStateOf {
                    val last = liveListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    last >= liveListState.layoutInfo.totalItemsCount - 3
                }
            }
            LaunchedEffect(nearEnd, combinedLive.size) { if (nearEnd) onLoadMoreLive() }
            com.mediaviewer.ui.compat.LazyRow(
                Modifier.fillMaxWidth(),
                state = liveListState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (placeholders) items(3) { LiveCardPlaceholder() }
                else items(combinedLive.size) { i -> LiveCard(combinedLive[i], liquidGlass, onOpenLivePlayer, onOpenProfile) }
            }
        }

        // ── Item 8: Latest Reviews — sourced from the profile-level
        // "Subscribe" list now (see the Reviews tab's sub-row in
        // ProfileOverlay.kt), not everyone followed.
        @Composable
        fun ReviewsSectionContent() {
            val friendOnlyReviews = remember(friendsReviews, selfDid) { friendsReviews.filter { it.author.did != selfDid }.take(20) }
            if (friendOnlyReviews.isEmpty()) return
            // Bug fix (per feedback): see LiveSectionContent's matching
            // comment just above — same tightened spacing applied here so
            // it's consistent no matter which section ends up first.
            Spacer(Modifier.height(6.dp))
            HubRowHeader("Reviews", dominantColor)
            Spacer(Modifier.height(8.dp))
            // Lazy: only the cards actually on screen are composed (each is
            // a blurred glass card with artwork — building all 20 up front
            // was a big part of the Hub's open time).
            com.mediaviewer.ui.compat.LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(friendOnlyReviews.size) { i ->
                    MutualReviewCard(friendOnlyReviews[i], liquidGlass, onOpenReview, onOpenProfile)
                }
            }
        }

        // ── Item: Blogs — same Subscribe-list model as Reviews, its own
        // separate list (see ProfileOverlay.kt's Blogs sub-row).
        @Composable
        fun BlogsSectionContent() {
            val friendOnlyBlogs = remember(friendsBlogs, selfDid) { friendsBlogs.filter { it.author.did != selfDid }.take(20) }
            if (friendOnlyBlogs.isEmpty()) return
            // Bug fix (per feedback): see LiveSectionContent's matching
            // comment above — same tightened spacing applied here so it's
            // consistent no matter which section ends up first.
            Spacer(Modifier.height(6.dp))
            HubRowHeader("Blogs", dominantColor)
            Spacer(Modifier.height(8.dp))
            // Item 5: every Hub blog card now shares one HEIGHT
            // (HUB_BLOG_CARD_HEIGHT) instead of one width — each card's
            // width instead follows its own thumbnail's aspect ratio at
            // that fixed height (see BlogBubble's fixedHeight param), the
            // same way a plain Image auto-sizes when only one dimension is
            // constrained. Pills inside each card are also scaled down
            // (BlogBubble's compact mode) to actually look like a smaller
            // version of the profile card instead of an oversized one.
            // Each card also gets its own small author (icon + name) bubble
            // above it — the Hub mixes posts from many different accounts
            // in one row, unlike a profile's Blogs tab where the author is
            // implicit, so each card needs to say whose it is.
            com.mediaviewer.ui.compat.LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                items(friendOnlyBlogs.size) { i ->
                    val fb = friendOnlyBlogs[i]
                    // Bug fix (per feedback): the author bubble now (a)
                    // centers horizontally over its own blog card instead
                    // of hugging the card's left edge — Column defaults to
                    // Start alignment, which left the bubble stranded off
                    // to one side whenever it was narrower than the card
                    // below it — and (b) reflects that same blog's own
                    // thumbnail color (falling back to the author's avatar
                    // color) instead of the page-wide dominantColor, so it
                    // visually matches the card it belongs to.
                    // No image: the author's real profile color (banner +
                    // avatar blend) rather than the avatar-only one.
                    // The author's own profile colour — the colour the blog's
                    // page has once it's opened.
                    val blogTint = rememberAuthorProfileTint(fb.author.did, fb.author.avatarUrl)
                    // Whose blog it is, in a small bubble above the card
                    // (like the Reviews row), then the card: the same page
                    // the blog opens onto — cover, title, tagline, date and
                    // the start of the text.
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HubAuthorBubble(
                            displayName = fb.author.displayName.ifBlank { fb.author.handle }, avatarUrl = fb.author.avatarUrl,
                            liquidGlass = liquidGlass, tint = blogTint, cardWidth = HUB_BLOG_CARD_WIDTH,
                            onClick = { onOpenProfile(fb.author) }
                        )
                        Spacer(Modifier.height(6.dp))
                        HubBlogCard(
                            blog = fb.blog, author = fb.author, tint = blogTint, liquidGlass = liquidGlass,
                            onOpen = { onOpenBlog(fb) }, onOpenAuthor = { onOpenProfile(fb.author) }
                        )
                    }
                }
            }
        }

        @Composable
        fun SwitchAccountsSection() {
        // ── Switch Accounts — same avatar-row look as Mutuals, at the very
        // bottom of the Hub. Only present once another AT Protocol account is
        // signed in (and the person hasn't turned it off in Settings). Tapping
        // an account switches to it straight away; the whole app refreshes.
        if (showSwitchAccountsRow && otherAccounts.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            HubRowHeader("Switch Accounts", dominantColor)
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                otherAccounts.forEach { account ->
                    Column(
                        Modifier.width(60.dp).clickable { onSwitchAccount(account.did) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AvatarBubble(account.avatarUrl, dominantColor, liquidGlass)
                        Spacer(Modifier.height(4.dp))
                        Text(account.displayName.ifBlank { account.handle }, color = Color.White, fontSize = 10.sp, lineHeight = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        }

        // Dev Tools can force the scan bubble in place of Reviews/Blogs;
        // otherwise it shows until the first scan (or until its X closes it).
        val notYetScanned = !followerScanCompletedOnce
        val isScanningNow = followerScanState is MainViewModel.FollowerScanState.Scanning
        val showScanIntro = com.mediaviewer.util.UiToggles.devForceScanBubble || isScanningNow || (
            notYetScanned && !com.mediaviewer.util.UiToggles.scanBubbleDismissed &&
                subscribedReviewDids.isEmpty() && subscribedBlogDids.isEmpty()
        )

    // ── Landscape: the side list ──
    @Composable
    fun SidebarFeeds() = BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The Launchpad above is laid out at HUB_SIDEBAR_NORMAL_WIDTH and drawn
        // smaller to fit (fitMinWidth), so its 6dp edge and 12dp corners shrink
        // with it. The feeds use the same, shrunk the same way, so their edges
        // line up with the buttons' and their corners match.
        val lpScale = (maxWidth / HUB_SIDEBAR_NORMAL_WIDTH).coerceAtMost(1f)
        val edge = 6.dp * lpScale
        val corner = 12.dp * lpScale
        val rim = 1.2.dp * lpScale
        Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = edge), verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = wash(dominantColor, 0.6f))
            Text("Feeds", color = hubDividerLabel(dominantColor), fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp))
            HorizontalDivider(modifier = Modifier.weight(1f), color = wash(dominantColor, 0.6f))
        }
        Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth().padding(horizontal = edge), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // Press and hold a feed to drag it to a new place (as the row of
            // feed chips does in portrait).
            // Dragged onto the Remove / Pin bubbles above the bottom bar, it's
            // removed or (un)pinned instead.
            val sideView = rememberPlatformView()
            ReorderableSideColumn(
                items = availableFeeds, key = { it.uri }, onMove = onMoveFeed,
                modifier = Modifier.fillMaxWidth(),
                // Pinned feeds move among the pinned, the rest among the rest.
                canPass = { a, b -> a.pinned == b.pinned },
                onHeld = { f ->
                    if (f != null) { feedDrag.feed = f; feedDrag.sideActive = true } else feedDrag.reset()
                },
                onPointer = { p ->
                    feedDrag.pointer = p
                    fun near(r: Rect?) = r?.let { Rect(r.left - 16f, r.top - 20f, r.right + 16f, r.bottom + 20f).contains(p) } == true
                    val overRemove = near(feedDrag.removeBounds)
                    val overPin = !overRemove && near(feedDrag.pinBounds)
                    if (overRemove != feedDrag.overRemove || overPin != feedDrag.overPin) {
                        sideView.hubHaptic(if (overRemove || overPin) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
                    }
                    feedDrag.overRemove = overRemove
                    feedDrag.overPin = overPin
                },
                onDropOutside = { f ->
                    when {
                        feedDrag.overRemove -> { onRemoveFeed(f.uri); true }
                        feedDrag.overPin -> { onTogglePinFeed(f.uri); true }
                        else -> false
                    }
                }
            ) { feed ->
                Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    // The Hub's own feed chip (the size the feeds are
                    // everywhere else), a whole row wide.
                    FeedChip(
                        feed.displayName, feed.avatarUrl, isSelected = feed.uri == highlightedFeedUri && !authorChipSelected,
                        liquidGlass = liquidGlass, dominantColor = dominantColor, modifier = Modifier.fillMaxWidth(),
                        // (Clear of the pin button drawn over the chip's right end.)
                        nameFills = true, endSpace = 22.dp, corner = corner, launchpadRim = rim
                    ) { onSelectFeed(feed.uri) }
                    // Pin / unpin, at the far right.
                    val pinned = feed.pinned
                    val pinTap = rememberHapticTap()
                    Box(
                        Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).size(30.dp).clip(CircleShape)
                            .clickable { pinTap(); onTogglePinFeed(feed.uri) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (pinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (pinned) "Unpin" else "Pin",
                            tint = if (pinned) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
            // Create Feed (the Feed Builder; supporters): a feed chip in
            // the same wrapper as the feeds above it, so it lines up with
            // them — same shape, width and spacing. (It was a SideListButton:
            // the nav lists' shape, wider and taller than the feeds.)
            val supporter = com.mediaviewer.util.Supporter.active
            Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                FeedChip(
                    "Create Feed", avatarUrl = null, isSelected = false,
                    liquidGlass = liquidGlass, dominantColor = dominantColor,
                    modifier = Modifier.fillMaxWidth(), corner = corner, launchpadRim = rim,
                    icon = Icons.Default.Add, locked = !supporter
                ) {
                    if (supporter) LocalOverlays.feedBuilder = com.mediaviewer.util.LocalFeed()
                    else com.mediaviewer.util.Supporter.openPage()
                }
            }
        }
        }
    }
    Row(Modifier.fillMaxWidth().weight(1f)) {
    if (hubSidebar) {
        Column(Modifier.width(rememberSideListWidth()).fillMaxHeight().sideListScaled()) {
            Box(Modifier.fillMaxWidth()) {
                SearchRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp))
                PageTaggingStatus(liquidGlass = liquidGlass, tint = dominantColor, backdrop = backdrop, modifier = Modifier.align(Alignment.Center), filled = true)
            }
            Column(Modifier.weight(1f).fillMaxWidth().clipToBounds().verticalScroll(rememberScrollState())) {
                // (The Launchpad at its normal size: drawn smaller to fit a
                // narrow side list, never squeezed.)
                Box(Modifier.fillMaxWidth().fitMinWidth(HUB_SIDEBAR_NORMAL_WIDTH)) { Column { ButtonsSection() } }
                SidebarFeeds()
                Spacer(Modifier.height(8.dp))
            }
            // (While a feed is held: Remove and Pin just above this bar.)
            Box(Modifier.fillMaxWidth().height(0.dp).zIndex(3f), contentAlignment = Alignment.BottomCenter) {
                HubRemoveDropTarget(feedDrag, liquidGlass, visible = feedDrag.sideActive, tint = dominantColor)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 6.dp)) { HubSizeSlider(dominantColor) }
            Box(Modifier.fillMaxWidth().fitMinWidth(HUB_SIDEBAR_NORMAL_WIDTH).padding(horizontal = 4.dp).padding(top = 6.dp, bottom = 10.dp)) { topBar?.invoke() }
        }
        SideListEdge(dominantColor)
    }
    // The Customize Hub button: the last thing in the Hub, under its rows —
    // part of the page, not floating over it. It opens Customize Hub, a
    // page of its own (see CustomizeHubPage).
    @Composable
    fun CustomizeHubButton() {
        if (!bskyLoggedIn) return
        val tap = rememberHapticTap()
        val shape = RoundedCornerShape(22.dp)
        Box(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp), contentAlignment = Alignment.Center) {
            val m = Modifier.height(44.dp).clip(shape).clickable { tap(); HubCustomize.open = true }
            @Composable
            fun ButtonLabel() {
                Row(
                    Modifier.fillMaxHeight().padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Customize Hub", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Default.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
            when {
                com.mediaviewer.util.UiToggles.devGradientButtons -> Box(m.popupButtonFill(dominantColor, shape)) { ButtonLabel() }
                liquidGlass -> LiquidGlassSurface(m, shape = shape, tint = dominantColor, backdrop = backdrop) { ButtonLabel() }
                else -> Box(m.background(shade(dominantColor, Color.Black, 0.35f)).border(1.dp, wash(dominantColor, 0.7f), shape)) { ButtonLabel() }
            }
        }
    }
    Box(Modifier.weight(1f).fillMaxHeight()) {
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            // Landscape: the Hub Size slider in the side list.
            .then(if (hubSidebar) Modifier.drawnAtScale { com.mediaviewer.util.UiToggles.hubScale } else Modifier)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val armed = !hubScroll.canScrollForward
                    if (!armed) return@awaitEachGesture
                    var dy = 0f; var dx = 0f
                    var fired = false
                    val threshold = 90.dp.toPx()
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } > 1) break
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val d = change.positionChange()
                        dy += d.y; dx += d.x
                        if (!fired && feedDrag.active.not() && !feedDrag.launchActive && -dy > threshold && -dy > kotlin.math.abs(dx) * 1.5f) {
                            fired = true
                            swipeView.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY)
                            latestSwipeBack()
                        }
                    }
                }
            },
        state = hubScroll,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)
    ) {
        // Livestreams is its own row in Customize Hub now (it only shows
        // while someone you follow is live).
        val enabledRows = com.mediaviewer.util.HubLayout.rows.filter { it.enabled }
        // The scan's intro bubble stands in for the first Blogs/Reviews row.
        val scanRowId = if (showScanIntro) enabledRows.firstOrNull {
            it.id == com.mediaviewer.util.HubLayout.BLOGS || it.id == com.mediaviewer.util.HubLayout.REVIEWS
        }?.id else null
        // Keyed by each row's own id, so a row scrolled off screen and back
        // keeps its sideways position (saved by the list) even after rows
        // are turned on or off; a repeated id gets a count so no two rows
        // ever share a key.
        val rowKeys = run {
            val seen = HashMap<String, Int>()
            enabledRows.map { r -> val n = seen.getOrElse(r.id) { 0 }; seen[r.id] = n + 1; if (n == 0) r.id else "${r.id}#$n" }
        }
        items(enabledRows.size, key = { i -> rowKeys[i] }) { i ->
            val row = enabledRows[i]
            when (row.id) {
                // (Landscape: these two are in the side list.)
                com.mediaviewer.util.HubLayout.FEEDS -> if (!hubSidebar) FeedsSection()
                com.mediaviewer.util.HubLayout.BUTTONS -> if (!hubSidebar) ButtonsSection()
                com.mediaviewer.util.HubLayout.MUTUALS -> MutualsSection()
                com.mediaviewer.util.HubLayout.LIVESTREAMS -> LiveSectionContent()
                com.mediaviewer.util.HubLayout.BLOGS, com.mediaviewer.util.HubLayout.REVIEWS -> {
                    if (showScanIntro) {
                        if (row.id == scanRowId) {
                            ReviewsBlogsScanIntroBubble(
                                followerScanState, liquidGlass, dominantColor, backdrop, onStartFollowerScan,
                                followsCount = selfProfile?.followsCount ?: 0,
                                onDismiss = { com.mediaviewer.util.UiToggles.dismissScanBubble() }
                            )
                        }
                    } else if (row.id == com.mediaviewer.util.HubLayout.BLOGS) BlogsSectionContent() else ReviewsSectionContent()
                }
                com.mediaviewer.util.HubLayout.SWITCH_ACCOUNTS -> SwitchAccountsSection()
                else -> {
                    // A Bluesky list, Stellar Supporters, or a Profiles row
                    // (accounts kept on this device) — all the same section.
                    if (row.isFeed) {
                        // A Feed Builder feed (Add → Create Feed), in its own style.
                        val feed = com.mediaviewer.util.LocalData.localFeed(com.mediaviewer.util.LocalData.LOCAL_FEED_PREFIX + row.feedId)
                        if (feed != null) {
                            val key = row.id
                            BuiltFeedRow(
                                feed = feed, title = feed.name.ifBlank { row.label }, state = hubLists[key],
                                liquidGlass = liquidGlass, tint = dominantColor, headerStyle = RowHeaderStyle.hub,
                                onLoad = { LocalOverlays.loadFeedRow?.invoke(key, feed, false) },
                                onLoadMore = { LocalOverlays.loadFeedRow?.invoke(key, feed, true) },
                                onOpenPost = { index -> onOpenHubListPost(key, feed.name.ifBlank { row.label }, index) },
                                onOpenProfile = onOpenProfile
                                // (Edited from Customize Hub, not here.)
                            )
                        }
                    } else if (row.id == com.mediaviewer.util.HubLayout.WIDGET_EVENTS) {
                        // Add → Widgets → Upcoming Events (supporters).
                        if (com.mediaviewer.util.Supporter.active) HubUpcomingEventsSection(
                            liquidGlass = liquidGlass, tint = dominantColor, backdrop = backdrop,
                            onOpenCalendar = { LocalOverlays.launchApp = LaunchApp.CALENDAR },
                            onOpenDay = { day ->
                                LocalOverlays.openCalendarDay = day
                                LocalOverlays.launchApp = LaunchApp.CALENDAR
                            }
                        )
                    } else if (row.hasMembers) {
                        val key = row.contentKey
                        HubListSection(
                            row = row, state = hubLists[key], liquidGlass = liquidGlass, tint = dominantColor,
                            onLoad = { onLoadHubList(key) },
                            onLoadMore = { onLoadMoreHubList(key) },
                            onOpenProfile = onOpenProfile,
                            onOpenPost = { index -> onOpenHubListPost(key, row.label, index) }
                        )
                    }
                }
            }
        }

        // ── Live Link widget feature: mirrored row at the very bottom of
        // the Hub — per the feature request, only shown once at least one
        // channel link is saved, and shaped for a single full-width row
        // (side-by-side toggle buttons) rather than the widget's own
        // stacked top/bottom layout, which was sized for a small home-
        // screen bubble instead of the Hub's full page width. Every tap
        // here funnels through the exact same LiveLinkManager/prefs path
        // as the widget, so the two surfaces can never disagree about
        // whether a Live Link is currently active. ─────────────────────
        //
        // Gated behind FeatureFlags.LIVE_LINK_ENABLED — hidden for now,
        // left in place to pick back up later.
        if (com.mediaviewer.util.FeatureFlags.LIVE_LINK_ENABLED) item(key = "live_link") {
        val hasTwitchLink = !liveTwitchUrl.isNullOrBlank()
        val hasYoutubeLink = !liveYoutubeUrl.isNullOrBlank()
        if (hasTwitchLink || hasYoutubeLink) {
            Spacer(Modifier.height(10.dp))
            val rowShape = RoundedCornerShape(20.dp)
            @Composable
            fun LiveLinkRowContent() {
                val tap = rememberHapticTap()
                if (liveActivePlatform != null) {
                    val label = if (liveActivePlatform == com.mediaviewer.model.LiveNowPlatform.TWITCH) "End Twitch Link" else "End YouTube Link"
                    val bg = if (liveActivePlatform == com.mediaviewer.model.LiveNowPlatform.TWITCH) TwitchPurple else YouTubeRed
                    Box(
                        Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(16.dp))
                            .background(bg.copy(alpha = 0.85f)).clickable { tap(); onEndLiveLink() },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White))
                            Spacer(Modifier.width(6.dp))
                            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                } else {
                    Row(Modifier.fillMaxSize().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hasTwitchLink) {
                            Box(
                                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                                    .background(TwitchPurple.copy(alpha = 0.85f))
                                    .clickable { tap(); onToggleLiveLink(com.mediaviewer.model.LiveNowPlatform.TWITCH) },
                                contentAlignment = Alignment.Center
                            ) { Text("Activate Twitch Link", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
                        }
                        if (hasYoutubeLink) {
                            Box(
                                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                                    .background(YouTubeRed.copy(alpha = 0.85f))
                                    .clickable { tap(); onToggleLiveLink(com.mediaviewer.model.LiveNowPlatform.YOUTUBE) },
                                contentAlignment = Alignment.Center
                            ) { Text("Activate YouTube Link", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
                        }
                    }
                }
            }
            if (liquidGlass) {
                LiquidGlassSurface(Modifier.fillMaxWidth().height(52.dp), shape = rowShape, tint = dominantColor, backdrop = backdrop) { LiveLinkRowContent() }
            } else {
                Box(Modifier.fillMaxWidth().height(52.dp).clip(rowShape).background(Color.White.copy(0.06f))) { LiveLinkRowContent() }
            }
        }
        }
        item(key = "customize_hub") {
            Spacer(Modifier.height(8.dp))
            CustomizeHubButton()
        }
    }
    } // Box (the rows, or Customize Hub)
    } // Row (landscape side list + the rows)
    } // fixed search bar + scrolling content

    // Feature: auto-subscribe — the one-time follower scan's completion
    // popup, layered over everything else on this page while it's up.
    // Dismissing it (the centered close bubble) just clears the popup;
    // FOLLOWER_SCAN_COMPLETED stays set, so the intro bubble below doesn't
    // come back — a "no accounts added" result explains that a rescan is
    // always available from Settings instead of nagging again here.
    val completedScan = followerScanState as? MainViewModel.FollowerScanState.Completed
    if (completedScan != null) {
        FollowerScanCompletionPopup(completedScan, liquidGlass, dominantColor, backdrop, onDismissFollowerScanResult)
    }
    }
}

/** The follower scan's result, once it finishes: a compact centered card —
 *  the three numbers side by side, a short note, and Done. */
@Composable
private fun FollowerScanCompletionPopup(
    result: MainViewModel.FollowerScanState.Completed, liquidGlass: Boolean, dominantColor: Color,
    backdrop: GlassBackdrop?, onDismiss: () -> Unit
) {
    val foundNothing = result.reviewsFound == 0 && result.blogsFound == 0
    val tap = rememberHapticTap()
    val accent = remember(dominantColor) { shade(dominantColor, Color.White, 0.2f) }
    Box(
        Modifier.fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        val cardShape = RoundedCornerShape(26.dp)
        @Composable
        fun Stat(value: Int, label: String, modifier: Modifier) {
            Column(
                modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.3f)).padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("$value", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(label, color = Color.White.copy(0.7f), fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
        @Composable
        fun CardContent() {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Scan Complete", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat(result.accountsScanned, "Checked", Modifier.weight(1f))
                    Stat(result.reviewsFound, "Reviews", Modifier.weight(1f))
                    Stat(result.blogsFound, "Blogs", Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    if (foundNothing) "Nobody you follow posts reviews or blogs yet. You can scan again anytime from Settings."
                    else "Their latest reviews and blogs will show up in the Hub.",
                    color = Color.White.copy(0.75f), fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(20.dp))
                        .background(wash(accent, 0.85f))
                        .clickable { tap(); onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("Done", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        val m = Modifier.padding(horizontal = 36.dp).widthIn(max = 360.dp).fillMaxWidth()
        if (PopupStyle.glass(liquidGlass)) {
            LiquidGlassSurface(m, shape = cardShape, tint = dominantColor, backdrop = backdrop) { CardContent() }
        } else {
            Box(m.popupPanel(dominantColor, cardShape)) { CardContent() }
        }
    }
}

/** The Hub's "scan your follows for blogs and reviews" bubble: one compact,
 *  round row — an X on the left (closes it for good), the question in the
 *  middle, Start Scan on the right. While the scan runs the same bubble
 *  shows how far it's got (with a progress bar when your follow count is
 *  known). */
@Composable
private fun ReviewsBlogsScanIntroBubble(
    scanState: MainViewModel.FollowerScanState, liquidGlass: Boolean, dominantColor: Color,
    backdrop: GlassBackdrop?, onStartScan: () -> Unit,
    followsCount: Int = 0,
    onDismiss: () -> Unit = {}
) {
    val scanning = scanState as? MainViewModel.FollowerScanState.Scanning
    val shape = RoundedCornerShape(26.dp)
    val tap = rememberHapticTap()
    val accent = remember(dominantColor) { shade(dominantColor, Color.White, 0.2f) }
    @Composable
    fun BubbleContent() {
        if (scanning != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Scanning who you follow…", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        val checked = if (followsCount > 0) "${scanning.accountsScanned} of ${followsCount + 1} checked" else "${scanning.accountsScanned} checked"
                        Text(
                            "$checked · ${scanning.reviewsFound} reviews · ${scanning.blogsFound} blogs",
                            color = Color.White.copy(0.7f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (followsCount > 0) {
                    Spacer(Modifier.height(8.dp))
                    val fraction = (scanning.accountsScanned.toFloat() / (followsCount + 1)).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(0.12f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(RoundedCornerShape(2.dp)).background(accent))
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                        .clickable { tap(); onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Text(
                    "Locally scan following for blogs and reviews? (This could take awhile if you're following thousands of people.)",
                    color = Color.White.copy(0.9f), fontSize = 11.sp, lineHeight = 14.sp,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                )
                Box(
                    Modifier.height(32.dp).clip(RoundedCornerShape(16.dp))
                        .background(wash(accent, 0.85f))
                        .clickable { tap(); onStartScan() }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Start Scan", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    val m = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    if (liquidGlass) {
        LiquidGlassSurface(m, shape = shape, tint = dominantColor, backdrop = backdrop) { BubbleContent() }
    } else {
        Box(m.clip(shape).background(Color.White.copy(0.06f))) { BubbleContent() }
    }
}

/** Customize Hub → a Bluesky list (or a Profiles row) as its own Hub row. "Profiles" mode: the
 *  members' icons (like Mutuals), whoever posted most recently first.
 *  "Posts" mode: the members' latest original posts, each with a little
 *  bubble above saying whose it is, all the same height as the Blogs cards.
 *  Loaded from Bluesky's AppView (see BlueskyRepository.getHubListContent). */
@Composable
private fun HubListSection(
    row: com.mediaviewer.util.HubLayout.Row,
    state: MainViewModel.HubListState?,
    liquidGlass: Boolean,
    tint: Color,
    onLoad: () -> Unit,
    onOpenProfile: (com.mediaviewer.model.AuthorInfo) -> Unit,
    onOpenPost: (Int) -> Unit,
    onLoadMore: () -> Unit = {}
) {
    LaunchedEffect(row.contentKey, row.profiles) { onLoad() }
    // A failed load (e.g. the list was just renamed and Bluesky was still
    // re-indexing it) retries by itself instead of staying broken.
    LaunchedEffect(row.contentKey, state?.failed, state?.loadedAt) {
        if (state?.failed == true) {
            kotlinx.coroutines.delay(20_000)
            onLoad()
        }
    }
    val loading = state == null || (state.loading && state.members.isEmpty() && state.posts.isEmpty())
    FeedRowTitle(row.label, tint, RowHeaderStyle.hub)
    val tap = rememberHapticTap()
    if (!row.showPosts) {
        val members = state?.members ?: emptyList()
        if (loading) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(MUTUAL_SKELETON_SLOTS) {
                    Column(Modifier.width(60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        ShimmerBox(CircleShape, Modifier.size(52.dp))
                        Spacer(Modifier.height(4.dp))
                        ShimmerBox(RoundedCornerShape(3.dp), Modifier.width(40.dp).height(9.dp))
                    }
                }
            }
        } else if (members.isEmpty()) {
            Text(
                if (state?.failed == true) "Couldn't load this list · Tap to retry" else "Nobody on this list yet",
                color = DimGray, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .then(if (state?.failed == true) Modifier.clickable { tap(); onLoad() } else Modifier)
            )
        } else {
            com.mediaviewer.ui.compat.LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(members.size, key = { i -> members[i].did }) { i ->
                    val member = members[i]
                    val avatarShape = AvatarShape
                    Column(
                        Modifier.width(60.dp).clickable { tap(); onOpenProfile(member) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val memberTint = if (member.avatarUrl != null) rememberDominantColor(member.avatarUrl) else tint
                        Box(
                            Modifier.size(52.dp)
                                .then(if (liquidGlass) Modifier.glassPanel(true, shape = avatarShape, tint = memberTint) else Modifier.clip(avatarShape).background(Color.White.copy(0.1f))),
                            contentAlignment = Alignment.Center
                        ) {
                            if (member.avatarUrl != null) {
                                AsyncImage(model = member.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(46.dp).clip(avatarShape))
                            } else {
                                Box(Modifier.size(46.dp).clip(avatarShape).background(Color.White.copy(0.15f)))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(member.displayName, color = Color.White, fontSize = 10.sp, lineHeight = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    } else {
        val posts = state?.posts ?: emptyList()
        // Nothing to show yet but more to read (e.g. the row was just
        // switched to Posts): start reading without waiting for a scroll.
        LaunchedEffect(row.contentKey, posts.isEmpty(), state?.loading, state?.loadingMore, state?.hasMore) {
            if (state != null && !state.loading && !state.loadingMore && posts.isEmpty() && state.hasMore) onLoadMore()
        }
        if (loading || (posts.isEmpty() && state?.loadingMore == true)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(4) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ShimmerBox(RoundedCornerShape(12.dp), Modifier.width(72.dp).height(20.dp))
                        Spacer(Modifier.height(6.dp))
                        ShimmerBox(RoundedCornerShape(14.dp), Modifier.size(HUB_BLOG_CARD_HEIGHT))
                    }
                }
            }
        } else if (posts.isEmpty()) {
            Text(
                if (state?.failed == true) "Couldn't load this list · Tap to retry" else "No recent posts",
                color = DimGray, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .then(if (state?.failed == true) Modifier.clickable { tap(); onLoad() } else Modifier)
            )
        } else {
            // Scrolling near the end of the row loads the next page.
            val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
            val latestLoadMore by rememberUpdatedState(onLoadMore)
            // Re-armed whenever a page finishes (even one that added nothing
            // new), so sitting at the end keeps pulling until the list ends.
            LaunchedEffect(rowState, posts.size, state?.loadingMore, state?.postsCursor, state?.membersExhausted) {
                snapshotFlow {
                    val info = rowState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                    // Near the end, or everything already fits on screen.
                    (info.totalItemsCount > 0 && last >= info.totalItemsCount - 4) || !rowState.canScrollForward
                }.collect { nearEnd -> if (nearEnd && state?.hasMore != false) latestLoadMore() }
            }
            com.mediaviewer.ui.compat.LazyRow(
                Modifier.fillMaxWidth(),
                state = rowState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                items(posts.size, key = { i -> posts[i].postUri.ifBlank { posts[i].id } + "#" + i }) { i ->
                    val post = posts[i]
                    val authorTint = rememberAuthorProfileTint(post.author.did, post.author.avatarUrl)
                    val tileWidth = rememberHubPostTileWidth(post, HUB_BLOG_CARD_HEIGHT)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HubAuthorBubble(
                            displayName = post.author.displayName, avatarUrl = post.author.avatarUrl,
                            liquidGlass = liquidGlass, tint = authorTint, cardWidth = tileWidth.coerceAtLeast(90.dp),
                            onClick = { onOpenProfile(post.author) }
                        )
                        Spacer(Modifier.height(6.dp))
                        HubPostTile(post, authorTint, liquidGlass, HUB_BLOG_CARD_HEIGHT) { onOpenPost(i) }
                    }
                }
                if (state?.loadingMore == true) {
                    item(key = "hub_list_more") {
                        Box(Modifier.width(48.dp).height(HUB_BLOG_CARD_HEIGHT + 26.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
                        }
                    }
                }
            }
        }
    }
}

// Feature (this session): skeleton-placeholder slot counts for the Hub's
// horizontally-scrolling sections — chosen to fill a typical phone-width
// row without scrolling, per feedback ("show enough to fill up the row").
// Mutuals avatars are narrow (60.dp incl. spacing) so 6 fit comfortably;
// the Review/Livestream cards are much wider (140-ish dp) so 3 is the
// realistic fill count without visibly overflowing on most screens.
private const val MUTUAL_SKELETON_SLOTS = 6
private const val REVIEW_SKELETON_SLOTS = 3
private const val LIVESTREAM_SKELETON_SLOTS = 3
private val REVIEW_CARD_WIDTH = 108.dp
// Item 5: every Hub blog card shares this one height — width instead
// follows each card's own thumbnail aspect ratio at that height (see
// BlogBubble's fixedHeight param), so cards no longer read as
// uniformly-wide-but-randomly-tall poster tiles.
private val HUB_BLOG_CARD_HEIGHT = 150.dp

// Platform brand colors for Bluesky "Live Now" cards/badges — Twitch and
// YouTube's own accent colors, so a glance at the card tint alone tells you
// which platform it links to before you even read the badge text.
private val TwitchPurple = Color(0xFF9146FF)
private val YouTubeRed = Color(0xFFFF0000)

/** One entry in the merged Livestreams row — either a Streamplace stream or
 *  a Bluesky-native "Live Now" badge. A sealed class instead of two parallel
 *  lists means the row can interleave/render them with one loop instead of
 *  duplicating the whole card block per source. */
internal sealed class LiveCardSource {
    data class Streamplace(val stream: com.mediaviewer.model.StreamplaceLiveStream) : LiveCardSource()
    data class BlueskyLive(val stream: com.mediaviewer.model.BlueskyLiveNowStream) : LiveCardSource()
}

/** Everyone live (Streamplace, and Go Live links anywhere on the network),
 *  the people followed first. A Streamplace streamer's own Go Live link
 *  would be the same stream twice: only its Streamplace card shows. (The
 *  Hub's Livestreams row and Search's Livestreams tab both list this.) */
internal fun combineLiveSources(
    liveFriends: List<com.mediaviewer.model.StreamplaceLiveStream>,
    blueskyLiveNow: List<com.mediaviewer.model.BlueskyLiveNowStream>
): List<LiveCardSource> {
    val onStreamplace = liveFriends.map { it.authorDid }.toSet()
    val all = liveFriends.map { LiveCardSource.Streamplace(it) to it.followed } +
        blueskyLiveNow.filter { it.author.did !in onStreamplace }.map { LiveCardSource.BlueskyLive(it) to it.followed }
    return all.sortedByDescending { it.second }.map { it.first }
}

/** What a search on Search's Livestreams tab matches: the stream's title,
 *  the streamer's name and handle, and where it's streamed. */
internal fun LiveCardSource.matches(query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    val words = when (this) {
        is LiveCardSource.Streamplace -> listOf(stream.title, stream.authorDisplayName.orEmpty(), stream.authorHandle, "Streamplace")
        is LiveCardSource.BlueskyLive -> listOf(stream.title, stream.author.displayName, stream.author.handle, stream.platform.name)
    }
    return words.any { it.contains(q, ignoreCase = true) }
}

/** How wide a livestream card is in a row: the horizontal video card's
 *  shape (16:9 picture, the words under it), a little wider than the
 *  200.dp "Horizontal" feed tiles so a title has room. */
internal val LIVE_CARD_WIDTH = 240.dp

/** The small marker pill on a livestream's picture — exactly the backing
 *  and text size of the "Video" / image-count markers on Explore's tiles,
 *  with an optional dot in front (the red one marking "live"). */
@Composable
private fun LiveCoverBadge(text: String, modifier: Modifier = Modifier, dot: Color? = null) {
    Row(
        modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot != null) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** One person's profile icon the way the Hub's avatar rows render it
 *  (Mutuals, Switch Accounts): a 52dp bubble — glass with the picture's own
 *  tint when liquid glass is on, plain dim backing otherwise — with the
 *  picture inset to 46dp inside it, so the bubble reads as a ring around
 *  the icon. Used by the livestream card too, so every icon on the screen
 *  is the same system, not a lookalike. */
@Composable
internal fun AvatarBubble(
    avatarUrl: String?, tint: Color, liquidGlass: Boolean,
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
    // Same bubble, different size: the Mutuals rows use 52dp; the
    // livestream card keeps its original 32dp. The picture stays inset
    // 3dp inside either way, so the ring reads the same.
    size: Dp = 52.dp
) {
    val avatarShape = AvatarShape
    val tap = rememberHapticTap()
    Box(
        modifier.size(size)
            .then(if (liquidGlass) Modifier.glassPanel(true, shape = avatarShape, tint = tint) else Modifier.clip(avatarShape).background(Color.White.copy(0.1f)))
            .then(if (onClick != null) Modifier.clickable { tap(); onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (avatarUrl != null) {
            AsyncImage(model = avatarUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(size - 6.dp).clip(avatarShape))
        } else {
            Box(Modifier.size(size - 6.dp).clip(avatarShape).background(Color.White.copy(0.15f)))
        }
    }
}

/** Renders one livestream as the horizontal video card Stellar uses for
 *  videos (see the Horizontal layout): the stream's thumbnail at 16:9 with
 *  its Twitch / YouTube colored outline, "Live" and the platform as marker
 *  pills on the picture like the "Video" marker, and under it the streamer's
 *  icon, the stream's title, their name and what it is. Both sources hand
 *  their real, direct stream URL straight to the system via LocalUriHandler
 *  (the user's actual Twitch/YouTube/Streamplace app or browser): Bluesky
 *  Live Now uses the stream's own `uri` (its real page), not
 *  embedUrlFor's embeddable-player URL, which only made sense for loading
 *  the stream inside this app's WebView. [onOpenLivePlayer] is still a
 *  param so callers' wiring doesn't need touching. */
@Composable
internal fun LiveCard(
    source: LiveCardSource, liquidGlass: Boolean,
    @Suppress("UNUSED_PARAMETER") onOpenLivePlayer: (String, String, String) -> Unit,
    onOpenProfile: (com.mediaviewer.model.AuthorInfo) -> Unit,
    // (Dp.Unspecified: as wide as its slot, for Search's Livestreams tab.)
    width: Dp = LIVE_CARD_WIDTH,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    val tap = rememberHapticTap()
    val (thumbUrl, title, accountName, accountAvatarUrl, tint, badgeText, onClick) = when (source) {
        is LiveCardSource.Streamplace -> {
            val s = source.stream
            val name = s.authorDisplayName ?: s.authorHandle
            SevenTuple(s.thumbUrl, s.title.ifBlank { "Untitled stream" }, name, s.authorAvatarUrl, LikeRed, "Streamplace") {
                uriHandler.openUri("https://stream.place/${s.authorHandle}")
            }
        }
        is LiveCardSource.BlueskyLive -> {
            val s = source.stream
            val tint = when (s.platform) {
                com.mediaviewer.model.LiveNowPlatform.TWITCH -> TwitchPurple
                com.mediaviewer.model.LiveNowPlatform.YOUTUBE -> YouTubeRed
                com.mediaviewer.model.LiveNowPlatform.OTHER -> LikeRed
            }
            val badge = when (s.platform) {
                com.mediaviewer.model.LiveNowPlatform.TWITCH -> "Twitch"
                com.mediaviewer.model.LiveNowPlatform.YOUTUBE -> "YouTube"
                com.mediaviewer.model.LiveNowPlatform.OTHER -> "Stream"
            }
            SevenTuple(s.thumbUrl, s.title, s.author.displayName, s.author.avatarUrl, tint, badge) {
                uriHandler.openUri(s.uri)
            }
        }
    }
    // The streamer's icon opens their profile (Streamplace authors are
    // AT-Protocol accounts too, so one is built from their DID and handle).
    val author = when (source) {
        is LiveCardSource.Streamplace -> com.mediaviewer.model.AuthorInfo(did = source.stream.authorDid, handle = source.stream.authorHandle, displayName = accountName, avatarUrl = accountAvatarUrl)
        is LiveCardSource.BlueskyLive -> source.stream.author
    }
    // Same bubble as the Mutuals row: the streamer's own picture tint.
    val bubbleTint = if (accountAvatarUrl != null) rememberDominantColor(accountAvatarUrl) else tint
    val thumbShape = RoundedCornerShape(12.dp)
    // v4, Search's Livestreams: a cell of a grid two across, touching the
    // ones beside it: the picture from edge to edge, then who and what on
    // the bar's shade.
    if (com.mediaviewer.util.UiToggles.v4Ui && width == Dp.Unspecified) {
        val fallback = when (source) {
            is LiveCardSource.BlueskyLive -> source.stream.fallbackThumbUrl
            is LiveCardSource.Streamplace -> source.stream.fallbackThumbUrl
        }
        val tries = remember(thumbUrl, fallback, accountAvatarUrl) { listOfNotNull(thumbUrl, fallback, accountAvatarUrl).filter { it.isNotBlank() }.distinct() }
        var attempt by remember(tries) { mutableStateOf(0) }
        Column(modifier.fillMaxWidth().background(v3Bar(tint)).clickable { tap(); onClick() }) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                tries.getOrNull(attempt)?.let { shown ->
                    AsyncImage(model = shown, contentDescription = null, contentScale = ContentScale.Crop, onError = { attempt++ }, modifier = Modifier.fillMaxSize())
                }
                LiveCoverBadge("Live", Modifier.align(Alignment.BottomStart).padding(6.dp), dot = LikeRed)
                LiveCoverBadge(badgeText, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconPicture(author.did, accountAvatarUrl, Modifier.size(28.dp).clip(iconShape(author.did)).clickable { tap(); onOpenProfile(author) })
                Column(Modifier.weight(1f)) {
                    Text(title.ifBlank { "Live now" }, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(accountName, color = DimGray, fontSize = 11.sp, lineHeight = LIVE_NAME_LINE, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        return
    }
    Column(modifier.liveCardWidth(width).clip(thumbShape).clickable { tap(); onClick() }) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(thumbShape)
                .background(wash(tint, 0.18f))
                .border(2.dp, tint, thumbShape)
        ) {
            // (A live preview falls back to the stream's own picture if it
            // won't load, and that to the streamer's profile picture, so a
            // card is never left blank.)
            val fallback = when (source) {
                is LiveCardSource.BlueskyLive -> source.stream.fallbackThumbUrl
                is LiveCardSource.Streamplace -> source.stream.fallbackThumbUrl
            }
            val tries = remember(thumbUrl, fallback, accountAvatarUrl) {
                listOfNotNull(thumbUrl, fallback, accountAvatarUrl).filter { it.isNotBlank() }.distinct()
            }
            var attempt by remember(tries) { mutableStateOf(0) }
            tries.getOrNull(attempt)?.let { shown ->
                AsyncImage(model = shown, contentDescription = null, contentScale = ContentScale.Crop,
                    onError = { attempt++ },
                    modifier = Modifier.fillMaxSize().clip(thumbShape))
            }
            LiveCoverBadge("Live", Modifier.align(Alignment.BottomStart).padding(6.dp), dot = LikeRed)
            LiveCoverBadge(badgeText, Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }
        // (No bottom padding: the card ends flush like the post tiles do, so
        // the gap to the next row is just that row's header spacing — the
        // same as every other row. A bottom pad here stacked on top of
        // the next header's spacing and made this card's below-gap bigger
        // than the gap above it.)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp, end = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AvatarBubble(accountAvatarUrl, bubbleTint, liquidGlass, onClick = { onOpenProfile(author) }, size = 32.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    title.ifBlank { "Live now" }, color = Color.White, fontSize = LIVE_TITLE_SIZE, lineHeight = LIVE_TITLE_LINE,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(accountName, color = DimGray, fontSize = 12.sp, lineHeight = LIVE_NAME_LINE, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun Modifier.liveCardWidth(width: Dp): Modifier =
    if (width == Dp.Unspecified) this.fillMaxWidth() else this.width(width)

private val LIVE_TITLE_SIZE = 13.sp
private val LIVE_TITLE_LINE = 16.sp
private val LIVE_NAME_LINE = 12.sp

/** [LiveCard] while the row loads: the same picture, icon and two title
 *  lines and name line, at exactly their sizes and places (the text
 *  lines' bars sit inside boxes as tall as those lines). */
@Composable
internal fun LiveCardPlaceholder(width: Dp = LIVE_CARD_WIDTH, modifier: Modifier = Modifier) {
    val thumbShape = RoundedCornerShape(12.dp)
    val bar = RoundedCornerShape(3.dp)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val titleLine = with(density) { LIVE_TITLE_LINE.toDp() }
    val nameLine = with(density) { LIVE_NAME_LINE.toDp() }
    Column(modifier.liveCardWidth(width)) {
        ShimmerBox(thumbShape, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp, end = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShimmerBox(AvatarShape, Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(titleLine), contentAlignment = Alignment.CenterStart) {
                    ShimmerBox(bar, Modifier.fillMaxWidth(0.95f).height(titleLine * 0.62f))
                }
                Box(Modifier.fillMaxWidth().height(titleLine), contentAlignment = Alignment.CenterStart) {
                    ShimmerBox(bar, Modifier.fillMaxWidth(0.6f).height(titleLine * 0.62f))
                }
                Spacer(Modifier.height(3.dp))
                Box(Modifier.fillMaxWidth().height(nameLine), contentAlignment = Alignment.CenterStart) {
                    ShimmerBox(bar, Modifier.fillMaxWidth(0.4f).height(nameLine * 0.7f))
                }
            }
        }
    }
}

/** Tiny local helper so [LiveCard] can destructure the per-source card data
 *  in one `when` branch instead of a longer if/else with repeated fields. */
private data class SevenTuple(
    val thumbUrl: String?, val title: String, val accountName: String, val accountAvatarUrl: String?,
    val tint: Color, val badgeText: String, val onClick: () -> Unit
)

/** In-app WebView player for a live link — both Live sources (Streamplace
 *  and Bluesky Live Now) open this now, instead of Streamplace bouncing out
 *  to the system browser like it used to. Reuses this file's established
 *  overlay conventions: blockClicksBehind on the root so taps can't fall
 *  through to the feed behind it, and a close button in the same position/
 *  style other overlays use. `url` is either a resolved embeddable-player
 *  URL (Bluesky Live Now — see embedUrlFor) or the live page's own direct
 *  link (Streamplace — no known embed format to build one for, so this
 *  just loads its real page). */
@Composable
fun LiveNowPlayerOverlay(stream: com.mediaviewer.viewmodel.MainViewModel.PlayingLiveStream, onClose: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).blockClicksBehind(),
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.fillMaxWidth().padding(top = rememberTopCutoutClearance())) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stream.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stream.subtitle, color = DimGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(0.12f)).clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            // 16:9 embed player — most live platform embeds (Twitch, YouTube)
            // are widescreen regardless of the source stream's own aspect;
            // Streamplace's own page will just letterbox inside this if its
            // real layout isn't 16:9, same as any page loaded in a WebView.
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                EmbeddedWebView(stream.url, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Live via ${stream.url.substringAfter("://").substringBefore("/")}",
                color = DimGray, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

/** Builds the actual embeddable-player URL for a Bluesky Live Now link.
 *  Twitch's embed requires a `parent` query param naming the embedding
 *  page's host — Twitch only validates this as a string match, not real
 *  domain ownership, and third-party (non-browser) embedders commonly
 *  supply a placeholder value for exactly this reason since there's no real
 *  "page host" inside a native app's WebView. YouTube just needs the video
 *  ID out of any of its common URL shapes. Anything else (a platform this
 *  app doesn't have a known embed format for) falls back to loading the
 *  link directly, which will render its normal (non-embed) page in the
 *  WebView — not a true inline player, but still viewable without leaving
 *  the app. */
private fun embedUrlFor(stream: com.mediaviewer.model.BlueskyLiveNowStream): String {
    val uri = stream.uri
    return when (stream.platform) {
        com.mediaviewer.model.LiveNowPlatform.TWITCH -> {
            val channel = uri.trimEnd('/').substringAfterLast('/')
            "https://player.twitch.tv/?channel=$channel&parent=raccnetlite.app&muted=false"
        }
        com.mediaviewer.model.LiveNowPlatform.YOUTUBE -> {
            val videoId = Regex("(?:v=|youtu\\.be/|embed/|live/)([A-Za-z0-9_-]{6,})").find(uri)?.groupValues?.get(1)
            if (videoId != null) "https://www.youtube.com/embed/$videoId?autoplay=1" else uri
        }
        com.mediaviewer.model.LiveNowPlatform.OTHER -> uri
    }
}

/** Master switch for the Hub's Refresh bubble. While false (current), the
 *  Hub's left-hand button is just a plain Settings button. Flip to true to
 *  bring back the old "More" behavior: a ⋮ button that pops open Settings +
 *  Refresh bubbles above it. All of that code is still in [HubSettingsButton]
 *  and the `onRefresh` wiring is still passed all the way down, so nothing
 *  else needs to change. */
private const val HUB_REFRESH_IN_UI = false

/** The Hub's left-hand bottom-bar button: a circular Settings (gear) button
 *  — visually identical to the feed interaction bar's own round buttons.
 *  While [HUB_REFRESH_IN_UI] is true it doubles as the old "More" button
 *  (Settings + Refresh popup stack); otherwise it goes straight to Settings. */
@Composable
private fun HubSettingsButton(
    liquidGlass: Boolean, tint: Color, onOpenSettings: () -> Unit, onRefresh: () -> Unit = {},
    size: Dp = 26.dp, modifier: Modifier = Modifier, backdrop: GlassBackdrop? = null,
    // True while the Hub is showing the Settings page — the button then
    // reads as "back to Hub" (right arrow) instead of the gear, and tapping
    // it calls onOpenSettings() (which the caller wires to toggle back to
    // MAIN).
    settingsOpen: Boolean = false,
    /** The bar sits at the top of the page (landscape): the menu opens
     *  downward instead of up. */
    popDown: Boolean = false
) {
    val stackEnabled = HUB_REFRESH_IN_UI
    var expanded by remember { mutableStateOf(false) }
    val rotation = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val shape = CircleShape
    // Item 8: haptic tap on opening/closing the stack.
    val tap = rememberHapticTap()
    // If the Settings page opens while the popup is expanded, collapse it —
    // the button is a back-arrow there, not a menu.
    LaunchedEffect(settingsOpen) { if (settingsOpen) expanded = false }


    // Item 7: fixed-size root so the expanded popups (drawn above via
    // negative offsets, unclipped) can never change this Box's measured
    // height — without this, opening the popup stretched the whole bottom
    // bar upward. Each bubble is its own AnimatedVisibility with its own
    // upward offset (no shared Column that a fixed-size parent can clip),
    // so both always render: Settings above, Refresh below.
    Box(modifier.size(size)) {
        if (stackEnabled) {
        // Settings bubble — two slots above the button.
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f, transformOrigin = TransformOrigin(0f, 1f)),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f, transformOrigin = TransformOrigin(0f, 1f)),
            modifier = if (popDown) Modifier.align(Alignment.TopStart).offset(y = size * 2 + 16.dp) else Modifier.align(Alignment.BottomStart).offset(y = -(size * 2 + 16.dp))
        ) {
            val settingsMod = Modifier.size(size).clickable { tap(); expanded = false; onOpenSettings() }
            if (liquidGlass) {
                LiquidGlassSurface(settingsMod, shape = shape, tint = tint, backdrop = backdrop) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Settings, "Settings", tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            } else {
                Box(settingsMod.clip(shape).background(Color.White.copy(0.10f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Settings, "Settings", tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
        // Refresh bubble — one slot above the button.
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f, transformOrigin = TransformOrigin(0f, 1f)),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f, transformOrigin = TransformOrigin(0f, 1f)),
            modifier = if (popDown) Modifier.align(Alignment.TopStart).offset(y = size + 8.dp) else Modifier.align(Alignment.BottomStart).offset(y = -(size + 8.dp))
        ) {
            val refreshMod = Modifier.size(size).clickable {
                tap()
                expanded = false
                onRefresh()
                scope.launch { rotation.snapTo(0f); rotation.animateTo(360f, animationSpec = tween(600, easing = LinearEasing)) }
            }
            if (liquidGlass) {
                LiquidGlassSurface(refreshMod, shape = shape, tint = tint, backdrop = backdrop) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Refresh, "Refresh", tint = Color.White,
                            modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = rotation.value })
                    }
                }
            } else {
                Box(refreshMod.clip(shape).background(Color.White.copy(0.10f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Refresh, "Refresh", tint = Color.White,
                        modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = rotation.value })
                }
            }
        }
        }

        val clickModifier = Modifier.size(size).clickable {
            tap()
            // On the Settings page this button is a back-to-Hub arrow, and
            // with the Refresh stack disabled it's a plain Settings button:
            // either way tapping just toggles via onOpenSettings().
            if (settingsOpen || !stackEnabled) onOpenSettings() else expanded = !expanded
        }
        @Composable
        fun ButtonIconContent() {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val icon = when {
                    settingsOpen -> Icons.AutoMirrored.Filled.ArrowForward
                    !stackEnabled -> Icons.Filled.Settings
                    expanded -> Icons.Default.Close
                    else -> Icons.Default.MoreVert
                }
                Icon(icon, contentDescription = if (stackEnabled) "More" else "Settings",
                    tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        if (liquidGlass) {
            LiquidGlassSurface(clickModifier, shape = shape, tint = tint, backdrop = backdrop) { ButtonIconContent() }
        } else {
            Box(clickModifier.clip(shape).background(Color.White.copy(0.10f))) { ButtonIconContent() }
        }
    }
}

/** Item 3/5: the Hub's own upload placeholder — moved here from the feed's
 *  interaction bar (that bar's old center [UploadPlaceholderButton] is gone;
 *  see ActionRow in MainFeedScreen.kt). A circular "+" bubble, matching
 *  [HubRefreshBubble]'s sizing/shape so the pair reads as symmetric anchors
 *  on either end of the Return to Feed pill.
 *
 *  Bug fix (this session): this used to pop open a "Post"/"Review"/"Go
 *  Live" stack of bubbles (and before that, a single [GlassDropdownMenu]
 *  panel) — "Review" and "Go Live" were always placeholders with no
 *  functionality behind them, so the whole picker step was just friction.
 *  Tapping "+" now jumps straight to the post composer, no intermediate
 *  menu and (since nothing ever animates open) no "+" -> "x" rotation
 *  affordance either — both removed outright rather than kept around
 *  unused. */
@Composable
fun HubUploadBubble(
    liquidGlass: Boolean, tint: Color, size: androidx.compose.ui.unit.Dp = 26.dp,
    modifier: Modifier = Modifier, backdrop: GlassBackdrop? = null,
    // Mirroring the button: the profile page's Archived button reuses
    // this bubble with the launchpad Archived icon and action instead
    // of Add/compose. Callers that pass neither keep the upload button.
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.Add,
    iconDescription: String = "Upload",
    onClick: (() -> Unit)? = null,
    // Item 5 (rework): see ReturnToFeedBar's own doc comment on
    // `uploadBackdrop` — kept as a parameter for source compatibility with
    // existing callers even though this bubble no longer pops open a menu
    // that would need it.
    menuBackdrop: GlassBackdrop? = null,
    // Upload flow: tapping this bubble now opens the Bluesky post composer
    // (ComposePostScreen.kt) directly.
    onOpenComposePost: () -> Unit = {}
) {
    val circleShape = CircleShape
    val tap = rememberHapticTap()
    val clickModifier = Modifier.size(size).clickable { tap(); (onClick ?: onOpenComposePost)() }

    @Composable
    fun IconContent() {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = iconDescription, tint = Color.White,
                modifier = Modifier.size(16.dp))
        }
    }

    Box(modifier.size(size)) {
        if (liquidGlass) {
            LiquidGlassSurface(clickModifier, shape = circleShape, tint = tint, backdrop = backdrop) { IconContent() }
        } else {
            Box(clickModifier.clip(circleShape).background(Color.White.copy(0.10f))) { IconContent() }
        }
    }
}

/** The "Settings / Credits" tab switch at the right end of the Hub's bottom
 *  bar (visible only on the Settings page): a glass pill split into two
 *  segments, the selected one filled in. */
@Composable
private fun SettingsCreditsSwitch(
    selected: SettingsTab, onSelect: (SettingsTab) -> Unit,
    liquidGlass: Boolean, tint: Color, height: Dp, modifier: Modifier = Modifier,
    /** v3's bar: three equal square cells instead of a pill. */
    edgeToEdge: Boolean = false
) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(20.dp)
    val context = com.mediaviewer.ui.compat.LocalContext.current
    val view = rememberPlatformView()
    // Holding "Settings" for 10 seconds straight unlocks (or hides again)
    // the hidden Dev Tools section at the bottom of the Settings page.
    val devHold = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val released = withTimeoutOrNull(10_000L) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                }
                true
            }
            if (released == null) {
                val unlock = !com.mediaviewer.util.UiToggles.devToolsUnlocked
                com.mediaviewer.util.UiToggles.updateDevToolsUnlocked(unlock)
                view.hubHaptic(HapticFeedbackConstants.LONG_PRESS)
                com.mediaviewer.ui.compat.Toast.makeText(
                    context, if (unlock) "Dev Tools unlocked — see the bottom of Settings" else "Dev Tools hidden",
                    com.mediaviewer.ui.compat.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    @Composable
    fun Segments() {
        Row(if (edgeToEdge) Modifier.fillMaxWidth() else Modifier.padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(
                SettingsTab.SETTINGS to "Settings",
                SettingsTab.SUPPORT to "Support Recho",
                SettingsTab.CREDITS to "About"
            ).forEach { (tab, label) ->
                val isSelected = tab == selected
                Box(
                    Modifier
                        .then(if (edgeToEdge) Modifier.weight(1f).height(height) else Modifier.height(height - 6.dp))
                        .then(if (tab == SettingsTab.SETTINGS) devHold else Modifier)
                        .clip(if (edgeToEdge) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(17.dp))
                        .background(if (edgeToEdge) cellFill(isSelected, tint, v2On = Color.Transparent) else if (isSelected) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { if (!isSelected) { tap(); onSelect(tab) } }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label, color = if (isSelected) Color.White else if (edgeToEdge) Color.White.copy(alpha = 0.7f) else DimGray,
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false
                    )
                }
            }
        }
    }
    if (edgeToEdge) Box(modifier.height(height)) { Segments() }
    else if (liquidGlass) {
        LiquidGlassSurface(modifier.height(height), shape = shape, tint = tint, backdrop = null) { Segments() }
    } else {
        Box(modifier.height(height).clip(shape).background(Color.White.copy(0.10f))) { Segments() }
    }
}

/** Bottom-of-page control group that replaces the removed swipe-up-to-feed
 *  gesture: a centered "Return to Feed" glass pill, with the Hub's
 *  Settings button (see [HubSettingsButton]) at its left
 *  edge and the upload bubble (item 3/5) at its right edge — both
 *  height-matched to the pill, so the group reads as one centered control
 *  rather than several separate ones. The More button (and its left-edge
 *  slot) always renders, even when [showPillAndUpload] is false — Settings
 *  has to stay reachable before the person has logged into anything, when
 *  there's no feed to return to and nothing to refresh yet. */
@Composable
private fun ReturnToFeedBar(
    returnToProfile: Boolean = false,
    onReturnToProfile: () -> Unit = {},
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    /** false = Timeline (the normal feed), true = Explore mode. */
    onReturnToFeed: (explore: Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit = {},
    // Item 14: false pre-login (nothing to return to / refresh yet, only
    // Settings needs to be reachable) — the pill/label/upload bubble are
    // skipped entirely and only the More button shows, still left-aligned
    // in its usual spot.
    showPillAndUpload: Boolean = true,
    // Item 5 (rework): the dedicated background-only backdrop the upload
    // bubble stack uses for its "cutout" look — see the doc comment where
    // this is built, on the Hub's root `hubBackgroundLayer`. Deliberately a
    // separate parameter from [backdrop] above: [backdrop] is `null`
    // everywhere on this bar today (see its own comment), while this one
    // is real and only ever feeds the upload menu's popped-open bubbles,
    // which — unlike this bar itself — can end up visually overlapping the
    // scrollable card content above when expanded.
    uploadBackdrop: GlassBackdrop? = null,
    // Feature (this session): "Open Feed" the very first time (before the
    // person has ever been to the feed this session — the app now opens
    // straight on the Hub, see MainViewModel's init{} change), "Return to
    // Feed" from then on — see MainViewModel.hasVisitedFeed's own doc
    // comment for why this is tracked centrally rather than as local
    // per-button state.
    hasVisitedFeed: Boolean = false,
    // Upload flow: forwarded down to HubUploadBubble's "Post" entry.
    onOpenComposePost: () -> Unit = {},
    // Fix (per feedback): forwarded to HubSettingsButton — true while the Hub
    // is showing the Settings page, turning the Settings button into a
    // right-arrow "back to Hub" button.
    settingsOpen: Boolean = false,
    // Settings/Credits switch shown at the right end of the bar while the
    // Settings page is open.
    settingsTab: SettingsTab = SettingsTab.SETTINGS,
    onSettingsTabChange: (SettingsTab) -> Unit = {},
    /** Landscape: the bar shares the top row with the search bar (its
     *  height, menus opening downward, no visualizer above it). */
    atTop: Boolean = false
) {
    val barHeight = if (atTop) 44.dp else 40.dp
    val shape = RoundedCornerShape(20.dp)
    // Item 8: haptic tap when leaving the Hub back to the feed.
    val tap = rememberHapticTap()
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val onTimeline = { tap(); onReturnToFeed(false) }
    val onExplore = { tap(); onReturnToFeed(true) }
    // Bug fix (per feedback): the pill used to shrink-wrap its own text
    // and sit centered as a small standalone group with the refresh bubble
    // — not the wide, left-anchored bar it used to be. The pill itself now
    // spans the full row again (from the actual left edge), just with its
    // sides trimmed back by the refresh/upload bubbles' own width so
    // neither ever overlaps it; the two bubbles are siblings pinned to
    // CenterStart/CenterEnd instead of trailing after the pill in a Row.
    // The label text is a third sibling, aligned to Center of this *whole*
    // Box (the full row width) rather than centered within the pill's own
    // — trimmed, therefore off-center — bounds, so it reads as centered on
    // the screen the way a plain "Return to Feed" button always did,
    // regardless of how much room the bubbles eat out of either side.
    //
    // Item 14: the left slot is always reserved now — it's the Hub's More
    // button (Settings + Refresh), which always shows, not the old
    // conditionally-optional refresh bubble.
    val moreReserve = barHeight + 10.dp
    val uploadReserve = if (v3) 0.dp else barHeight + 10.dp

    // (Landscape: the window-wide visualizer steps up onto this bar.)
    val barLandscape = rememberLandscape()
    Box(Modifier.fillMaxWidth().visualizerFloor("hub.bar", "hub", enabled = barLandscape), contentAlignment = Alignment.CenterStart) {
        if (showPillAndUpload) {
        // Bug fix (item 11): this used to force an opaque
        // Color.Black.copy(alpha = 0.62f) backing under the glass tint,
        // because this bar used to be layered on top of the same busy
        // scrolling content the page's cards live in — the extra opacity
        // was a workaround to keep it legible over whatever happened to be
        // scrolling underneath. Per feedback, that's undone here: this bar
        // is no longer drawn as an overlay on top of scrolling content at
        // all — the caller (see the outer Hub composable) now renders it
        // below the scrollable page area entirely, over the same plain
        // background gradient the "Created by Recho Raccoon" credit sits
        // on, so there's nothing to visually fight with underneath it and
        // no reason to force extra opacity. It now uses a completely
        // normal LiquidGlassSurface, same as the HubChip row above it.
        // The old single Return to Feed pill, split in two: Timeline (the
        // normal one-post-at-a-time feed) on the left, Explore (the grid)
        // on the right. Both open whichever feed is picked in the row above.
        // Audio visualizer resting on top of the Timeline/Explore pills, in
        // your own color: laid out at zero height and drawn upward, so it
        // never moves the bar or anything above it.
        if (!atTop && !barLandscape && (com.mediaviewer.util.UiToggles.audioVisualizer && !com.mediaviewer.util.LocalData.batterySaverActive)) {
            AudioVisualizerBars(
                color = tint,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    // Spans the whole bar: over the Settings and Post
                    // buttons too, not just Timeline/Explore.
                    .padding(horizontal = 2.dp)
                    .layout { measurable, constraints ->
                        val h = 34.dp.roundToPx() // same height as the Timeline's
                        val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                        layout(placeable.width, 0) { placeable.place(0, -placeable.height - 2.dp.roundToPx()) }
                    }
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = moreReserve, end = uploadReserve).height(barHeight),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            @Composable
            fun HalfPill(label: String, anchor: String? = null, onClick: () -> Unit) {
                val m = Modifier.weight(1f).fillMaxHeight().tipAnchor(anchor)
                if (liquidGlass) {
                    LiquidGlassSurface(m.clickable(onClick = onClick), shape = shape, tint = tint, backdrop = backdrop) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Box(
                        m.clip(shape).background(Color.White.copy(0.08f)).clickable(onClick = onClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (returnToProfile) {
                HalfPill("Return to Profile") { tap(); onReturnToProfile() }
            } else {
                HalfPill("Timeline", "hub.timeline", onTimeline)
                // (v3: in the dock.)
                if (!v3) HalfPill("Explore", "hub.explore", onExplore)
            }
        }
        if (!v3) HubUploadBubble(
            liquidGlass, tint, size = barHeight, modifier = Modifier.align(Alignment.CenterEnd).tipAnchor("hub.post"),
            backdrop = backdrop, menuBackdrop = uploadBackdrop,
            onOpenComposePost = onOpenComposePost
        )
        }
        if (settingsOpen) {
            SettingsCreditsSwitch(
                selected = settingsTab, onSelect = onSettingsTabChange,
                liquidGlass = liquidGlass, tint = tint, height = barHeight,
                modifier = Modifier.align(Alignment.CenterEnd).padding(start = moreReserve)
            )
        }
        // Item 14: always shown, in the same left slot, whether or not the
        // pill/upload bubble above are — Settings must stay reachable even
        // pre-login.
        HubSettingsButton(
            liquidGlass, tint, onOpenSettings = onOpenSettings, onRefresh = onRefresh,
            size = barHeight, modifier = Modifier.align(Alignment.CenterStart).tipAnchor("hub.settings"), backdrop = backdrop,
            // Fix (per feedback): on the Settings page the More button
            // becomes a right-arrow "back to Hub" button.
            settingsOpen = settingsOpen,
            popDown = atTop
        )
    }
}

/** A single pulsing placeholder block — the Hub's YouTube-style loading
 *  skeleton primitive, reused for every section's placeholder slots. */
@Composable
internal fun ShimmerBox(shape: androidx.compose.ui.graphics.Shape, modifier: Modifier = Modifier) {
    // (Nothing pretends to load in v3: its room is kept, empty.)
    if (com.mediaviewer.util.UiToggles.v3Ui) { Box(modifier); return }
    val transition = rememberInfiniteTransition(label = "hubShimmer")
    val alpha = transition.animateFloat(
        initialValue = 0.05f, targetValue = 0.15f,
        animationSpec = infiniteRepeatable(animation = tween(700, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "hubShimmerAlpha"
    )
    // The pulse is read while drawing, so it only redraws the block each
    // frame instead of recomposing it (there can be a dozen of these).
    Box(modifier.clip(shape).drawBehind { drawRect(Color.White.copy(alpha = alpha.value)) })
}

/** Latest-Reviews-From-Subscribed-Accounts card. Item (this session): the
 *  old author-strip-above/title-row-below layout is gone — the poster now
 *  fills the entire card, with author (avatar + name) and title each as
 *  their own small glass bubble layered directly on the artwork, same
 *  visual language as the star-rating pill already used — author bubble
 *  top-left, title bubble bottom-left.
 *
 *  Bug fix (this session): the rating pill used to sit at TopEnd, which on
 *  this card's narrow width overlapped the author bubble at TopStart once
 *  the author's name pushed it wide enough — the two were laid out
 *  independently with no awareness of each other. The rating pill now lives
 *  directly under the author bubble in the same top-left-anchored Column, so
 *  it's a second row instead of a competing corner. */
/** Item 7: review cards' glass rim/background reflect the review's own
 *  thumbnail color (falling back to the reviewing account's avatar color if
 *  the review has no media image) instead of one shared [dominantColor] for
 *  every card in the row — matching how a post's own glass panels reflect
 *  its own dominant color rather than some page-wide constant. */
@Composable
internal fun MutualReviewCard(
    fr: com.mediaviewer.model.FriendPopfeedReview,
    liquidGlass: Boolean,
    onOpenReview: (com.mediaviewer.model.FriendPopfeedReview) -> Unit,
    onOpenProfile: (com.mediaviewer.model.AuthorInfo) -> Unit = {}
) {
    val shape = RoundedCornerShape(14.dp)
    val cover = rememberTitleCover(
        fr.review.mediaImageUrl ?: fr.review.mediaBackdropUrl, fr.review.mediaTitle, fr.review.mediaCategory,
        fr.review.identifiersJson, fr.review.releaseDate, fr.review.mainCredit, fr.review.imdbId
    )
    val tint = rememberDominantColor(cover ?: fr.author.avatarUrl ?: "")
    // Bug fix (per feedback): the author icon+name used to float INSIDE the
    // card as a TopStart overlay, competing for the same corner as the star
    // rating pill — the two routinely overlapped on this card's narrow
    // (REVIEW_CARD_WIDTH) width. It now sits in its own small bubble above
    // the card, exactly like Blogs' HubAuthorBubble treatment, and the star
    // rating moved into the room that freed up at the card's top-right.
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HubAuthorBubble(displayName = fr.author.displayName, avatarUrl = fr.author.avatarUrl, liquidGlass = liquidGlass, tint = tint, cardWidth = REVIEW_CARD_WIDTH,
            onClick = { onOpenProfile(fr.author) })
        Spacer(Modifier.height(6.dp))
        // The cover is recorded as it's drawn, so the two bubbles on top
        // of it (rating, title) blur the part of the artwork behind them.
        val coverLayer = rememberGraphicsLayer()
        var coverOrigin by remember { mutableStateOf(Offset.Zero) }
        val coverBackdrop = remember(liquidGlass, coverLayer) {
            if (liquidGlass) GlassBackdrop(coverLayer) { coverOrigin } else null
        }
        Box(
            Modifier.width(REVIEW_CARD_WIDTH).aspectRatio(2f / 3f)
                .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape) else Modifier.clip(shape).background(Color.White.copy(0.06f)))
                .clickable { onOpenReview(fr) }
        ) {
            val recorded = if (coverBackdrop != null) Modifier
                .onGloballyPositioned { coverOrigin = it.positionInRoot() }
                .drawWithContent {
                    if (LiteGlass.LIVE) { coverLayer.record { this@drawWithContent.drawContent() }; drawLayer(coverLayer) } else drawContent()
                } else Modifier
            if (cover != null) {
                AsyncImage(model = cover, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(shape).then(recorded))
            } else {
                Box(Modifier.fillMaxSize().clip(shape).then(recorded).background(Color.White.copy(0.10f)))
            }
            StarRatingPill(
                rating = fr.review.ratingOutOf5, liquidGlass = liquidGlass, tint = tint,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                backdrop = coverBackdrop
            )
            val titleShape = RoundedCornerShape(10.dp)
            val title: @Composable () -> Unit = {
                Text(
                    fr.review.mediaTitle, color = Color.White, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp).widthIn(max = 92.dp)
                )
            }
            if (coverBackdrop != null) {
                LiquidGlassSurface(
                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                    shape = titleShape, tint = tint, backdrop = coverBackdrop
                ) { title() }
            } else {
                Box(Modifier.align(Alignment.BottomStart).padding(4.dp).clip(titleShape).background(Color.Black.copy(0.55f))) { title() }
            }
        }
    }
}

/** Item 5: the small author (icon + name) bubble the Hub shows above each
 *  Blog/Review/Livestream card — the Hub mixes cards from many different
 *  accounts in one row, unlike a profile's own tabs where the author is
 *  implicit from context, so each card needs its own "whose is this" label.
 *  Deliberately plain rather than tinted per-author (unlike the cards
 *  themselves) so the row of little author pills reads as one consistent
 *  strip rather than a row of mismatched colors. Takes plain strings rather
 *  than a whole AuthorInfo so non-Bluesky sources (e.g. a livestream's
 *  platform-native account name) can use it too.
 *
 *  [cardWidth] is the exact width of the card this bubble sits above (the
 *  same value each call site already uses to size that card) — item 11:
 *  rather than a fixed max-width truncating long names with an ellipsis,
 *  the name's own font size now shrinks (down to a sane floor) until the
 *  whole bubble fits within that width, so its rounded ends land flush
 *  with the card's own edges instead of overhanging them. Short names are
 *  unaffected — they just render at the normal size, narrower than the
 *  card, exactly as before. */
@Composable
internal fun HubAuthorBubble(
    displayName: String, avatarUrl: String?, liquidGlass: Boolean, tint: Color, cardWidth: Dp,
    // Tapping the bubble opens that person's profile.
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(10.dp)
    val tap = rememberHapticTap()
    val avatarSize = 14.dp
    val spacing = 5.dp
    val horizontalPad = 6.dp
    // Budget left for the name text alone once the avatar, the gap between
    // it and the text, and the bubble's own left/right padding are all
    // subtracted from the card's width — this is what actually gets
    // measured/shrunk against, not the bubble's total outer width.
    val textBudget = (cardWidth - avatarSize - spacing - horizontalPad * 2).coerceAtLeast(20.dp)
    var fontSizeSp by remember(displayName, cardWidth) { mutableStateOf(10f) }
    Row(
        Modifier
            .then(if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape) else Modifier.clip(shape).background(Color.Black.copy(0.55f)))
            .then(if (onClick != null) Modifier.clickable { tap(); onClick() } else Modifier)
            .padding(horizontal = horizontalPad, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        Box(Modifier.size(avatarSize).clip(AvatarShape).background(Color.White.copy(0.15f))) {
            if (avatarUrl != null) {
                AsyncImage(model = avatarUrl, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(AvatarShape))
            }
        }
        Text(
            displayName, color = Color.White, fontSize = fontSizeSp.sp, lineHeight = (fontSizeSp + 1f).sp,
            fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
            modifier = Modifier.widthIn(max = textBudget),
            onTextLayout = { result ->
                // Item 11: one step down per overflowing layout pass — each
                // shrink triggers a fresh measure/onTextLayout call, so this
                // settles within a handful of frames rather than needing an
                // explicit measuring loop of its own. 6sp floor keeps it
                // legible instead of shrinking to nothing for pathologically
                // long names.
                if (result.didOverflowWidth && fontSizeSp > 6f) fontSizeSp = (fontSizeSp - 0.5f).coerceAtLeast(6f)
            }
        )
    }
}


// ── Settings Update: quick-access button grid ────────────────────────────────

@Composable
private fun SettingsGridButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    liquidGlass: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    panelTint: Color = NeutralGlassTint,
    backdrop: GlassBackdrop? = null,
    /** Unseen count: a small bubble on the button's top-right corner. */
    badge: Int = 0,
    /** A supporter-only button shown to a non-supporter: shimmering pink. */
    locked: Boolean = false,
    /** False when the caller handles taps itself (the Launchpad, whose
     *  buttons can also be held and dragged). */
    tappable: Boolean = true
) {
    val shape = RoundedCornerShape(12.dp)
    Box(modifier) {
        SettingsGridButtonBody(label, icon, iconTint, liquidGlass, Modifier.fillMaxWidth(), onClick, panelTint, backdrop, shape, locked, tappable)
        HubCountBadge(badge, panelTint, Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-6).dp))
    }
}

/** A count bubble for the Hub's Inbox/DMs buttons: pops in with a little
 *  spring when something new arrives, and is gone entirely at zero. */
@Composable
internal fun HubCountBadge(count: Int, tint: Color, modifier: Modifier = Modifier, color: Color? = null) {
    val shown = count > 0
    val scale by animateFloatAsState(
        if (shown) 1f else 0f,
        com.mediaviewer.ui.theme.spring(dampingRatio = 0.45f, stiffness = 500f), label = "hubBadge"
    )
    var last by remember { mutableStateOf(count) }
    if (count > 0) last = count
    if (scale <= 0.01f && !shown) return
    // (The dock's is in your own color.)
    val accent = color ?: Color(0xFFFF3B6B)
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .heightIn(min = 18.dp).widthIn(min = 18.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(solidOr(accent) { Brush.verticalGradient(listOf(shade(accent, Color.White, 0.18f), accent)) })
            .border(1.5.dp, if (com.mediaviewer.util.UiToggles.v3Ui) Color.Black else androidx.compose.ui.graphics.lerp(Color(0xFF0B0B10), tint, 0.25f), RoundedCornerShape(9.dp))
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (last > 99) "99+" else last.toString(), color = Color.White,
            fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1
        )
    }
}

/** One Launchpad button split into icon-only parts, side by side with
 *  small cuts between: rounded only at the group's outer ends, so it reads
 *  as one button. (No tap handling: the Launchpad's slot does that.) */
@Composable
private fun LaunchSplitButton(
    parts: List<Pair<androidx.compose.ui.graphics.vector.ImageVector, String>>,
    liquidGlass: Boolean,
    modifier: Modifier,
    panelTint: Color,
    backdrop: GlassBackdrop?
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        parts.forEachIndexed { i, (icon, label) ->
            val shape = RoundedCornerShape(
                topStart = if (i == 0) 12.dp else 0.dp, bottomStart = if (i == 0) 12.dp else 0.dp,
                topEnd = if (i == parts.lastIndex) 12.dp else 0.dp, bottomEnd = if (i == parts.lastIndex) 12.dp else 0.dp
            )
            SettingsGridButtonBody(
                label, icon, Color.White, liquidGlass, Modifier.weight(1f), {}, panelTint, backdrop, shape,
                tappable = false, iconOnly = true
            )
        }
    }
}

@Composable
private fun SettingsGridButtonBody(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    liquidGlass: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    panelTint: Color,
    backdrop: GlassBackdrop?,
    shape: RoundedCornerShape,
    locked: Boolean = false,
    tappable: Boolean = true,
    /** Just the icon, centred (a part of a split button). */
    iconOnly: Boolean = false
) {
    @Composable
    fun ButtonContent() {
        if (iconOnly) {
            Box(Modifier.fillMaxSize().supporterShine(locked), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            return
        }
        // Item 1: half the previous height, icon and label share one row
        // with the icon on the right instead of stacked icon-over-label.
        Row(
            Modifier.fillMaxSize().then(if (tappable) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 8.dp).supporterShine(locked),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // (Shrinks to fit rather than cutting a long label off.)
            OneLineText(label, Color.White, 11f, Modifier.weight(1f, fill = false), FontWeight.Medium, minSp = 7f)
            Spacer(Modifier.width(6.dp))
            Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(16.dp))
        }
    }

    if (liquidGlass) {
        LiquidGlassSurface(modifier = modifier.height(36.dp), shape = shape, tint = panelTint, backdrop = backdrop) { ButtonContent() }
    } else {
        Box(modifier.height(36.dp).clip(shape).background(Color.White.copy(0.06f))) { ButtonContent() }
    }
}

/** The "Profile" quick-access button — shows the user's own avatar big on the
 *  left, "Profile" on the centered right, their banner blurred into the glass
 *  background, and a rim that reflects the avatar/banner's own colors, same
 *  as every other glass surface in the app. */
@Composable
private fun ProfileGridButton(
    profile: com.mediaviewer.model.ProfileData?,
    fallbackHandle: String,
    liquidGlass: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    // Item 3/11: the rim reflects the currently-viewed post's own dominant
    // color, same as every other Hub button (SettingsGridButton etc.),
    // instead of this button's own avatar/banner color — keeps every button
    // in the grid visually consistent instead of each picking its own tint.
    // The banner image itself still shows blurred through the glass behind
    // the rim; only the rim/tint color changed source.
    panelTint: Color = NeutralGlassTint,
    backdrop: GlassBackdrop? = null,
    tappable: Boolean = true
) {
    val shape = RoundedCornerShape(12.dp)
    val avatarUrl = profile?.author?.avatarUrl
    val bannerUrl = profile?.bannerUrl
    val tint = panelTint

    Box(
        modifier
            .height(36.dp)
            .clip(shape)
            .then(if (tappable) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        // Item: the banner should be blurred/magnified into the glass the
        // same way every other liquid-glass panel treats its live backdrop
        // (see LiquidGlassSurface) — previously this just painted the banner
        // crisp and dropped a static tint over it, so nothing was actually
        // "reflecting" through the glass.
        // Item 26: scaled by the same intensity dial as everything else.
        val glassIntensity = LocalGlassIntensity.current
        if (bannerUrl != null) {
            if (liquidGlass && CAN_BLUR && glassIntensity > 0.01f) {
                AsyncImage(
                    model = bannerUrl, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                        .graphicsLayer { scaleX = 1f + 0.3f * glassIntensity; scaleY = 1f + 0.3f * glassIntensity }
                        .blur(22.dp * glassIntensity)
                )
            } else {
                AsyncImage(model = bannerUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
        } else {
            Box(Modifier.matchParentSize().background(wash(tint, 0.4f)))
        }
        // The glass reflecting treatment blurs/tints the banner underneath and
        // gives the rim the avatar/banner's own dominant color.
        if (liquidGlass) {
            Box(Modifier.matchParentSize().glassPanel(true, tint = tint, shape = shape))
        } else {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        // Item 1: half height, and the avatar (this button's "icon") sits to
        // the right of the label instead of the left.
        Row(
            Modifier.fillMaxSize().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Profile", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(20.dp).clip(AvatarShape).background(Color.White.copy(0.15f))) {
                if (avatarUrl != null) {
                    AsyncImage(model = avatarUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(AvatarShape))
                }
            }
        }
    }
}

// ── Shared feed-row chip composables ─────────────────────────────────────────

@Composable
fun AuthorChip(
    author: com.mediaviewer.model.AuthorInfo, liquidGlass: Boolean = false, dominantColor: Color = NeutralGlassTint,
    // Selected while it's the feed Timeline/Explore would open (nothing
    // else picked); tapping it picks it again.
    selected: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = if (selected) dominantColor else dominantColor.copy(alpha = 0.5f), shape = RoundedCornerShape(20.dp))
                else Modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) Color.White.copy(0.18f) else Color.White.copy(0.06f))
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (author.displayName == "From Friends") {
            Icon(Icons.Default.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        } else if (author.displayName == "Liked Posts") {
            Icon(Icons.Default.Favorite, contentDescription = null, tint = LikeRed, modifier = Modifier.size(16.dp))
        } else if (author.avatarUrl != null) {
            AsyncImage(model = author.avatarUrl, contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(16.dp).clip(AvatarShape))
        } else {
            Box(Modifier.size(16.dp).clip(AvatarShape).background(Color.White.copy(0.2f)))
        }
        Text(author.displayName.take(16), color = if (selected) Color.White else DimGray, fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun FeedChip(name: String, avatarUrl: String?, isSelected: Boolean, liquidGlass: Boolean = false, dominantColor: Color = NeutralGlassTint, modifier: Modifier = Modifier, pinned: Boolean = false, icon: ImageVector? = null, locked: Boolean = false,
    /** A whole-row-wide chip (the Hub's side list): the name takes the rest
     *  of the row, ending [endSpace] short of the edge (the pin button). */
    nameFills: Boolean = false, endSpace: Dp = 0.dp,
    /** The chip's corner radius (the side list matches its Launchpad's). */
    corner: Dp = 20.dp,
    /** Set: the Launchpad buttons' rim (their outline color, at this
     *  thickness) in place of the chip's own fainter one (the side list). */
    launchpadRim: Dp? = null, onClick: (() -> Unit)?) {
    val ownRim = launchpadRim != null && liquidGlass && !gradientGlassHere()
    val rimIntensity = LocalGlassRimIntensity.current
    val rimVibrantSecondary = LocalGlassRimVibrantSecondary.current
    Row(
        modifier = modifier
            .then(
                if (liquidGlass) Modifier.glassPanel(
                    true, tint = if (isSelected) dominantColor else dominantColor.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(corner), rim = !ownRim
                ).then(if (ownRim) Modifier.border(
                    // (As LiquidGlassSurface draws the Launchpad's rim.)
                    launchpadRim!!, glassRimBrush(dominantColor, rimIntensity, rimVibrantSecondary, edgeAlpha = 0.95f, midAlpha = 0.55f),
                    RoundedCornerShape(corner)
                ) else Modifier)
                else Modifier.clip(RoundedCornerShape(corner))
                    .background(if (isSelected) Color.White.copy(0.15f) else Color.White.copy(0.06f))
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (avatarUrl != null) {
            AsyncImage(model = avatarUrl, contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(16.dp).clip(AvatarShape))
        } else if (icon != null) {
            // (No picture: an icon in the picture's spot instead, so the
            // label still lines up with the feeds that have one.)
            Icon(icon, contentDescription = null, tint = Color.White,
                modifier = Modifier.size(16.dp).supporterShine(locked))
        }
        // One line, cut short with "…" if long. In a whole-row chip the name
        // is given the row's width outright rather than its own measured
        // width: on the web a Japanese name measured before its font had
        // loaded kept that too-narrow width and broke into a tall block.
        Text(name, color = if (isSelected || locked) Color.White else DimGray, fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = (if (nameFills) Modifier.weight(1f) else Modifier).supporterShine(locked))
        if (endSpace > 0.dp) Spacer(Modifier.width(endSpace))
        // A pinned feed (Bluesky's pinned feeds): a small pin at its right.
        if (pinned) Icon(Icons.Default.PushPin, contentDescription = "Pinned", tint = Color.White.copy(alpha = if (isSelected) 0.9f else 0.6f), modifier = Modifier.size(12.dp))
    }
}

@Composable
private fun HubChip(
    label: String, active: Boolean, liquidGlass: Boolean, modifier: Modifier = Modifier,
    // Item 3/11: tint the rim with the post's own dominant color, same as
    // every other glass surface in the Hub, instead of a hardcoded neutral
    // tint — keeps the whole Hub visually consistent.
    dominantColor: Color = NeutralGlassTint, backdrop: GlassBackdrop? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    @Composable
    fun ChipContent() {
        Box(Modifier.fillMaxSize().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Text(
                label, color = if (active) Color.White else DimGray, fontSize = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = modifier.height(36.dp), shape = shape, tint = dominantColor, backdrop = backdrop) { ChipContent() }
    } else {
        Box(modifier.height(36.dp).clip(shape).background(Color.White.copy(0.06f))) { ChipContent() }
    }
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
    focusedBorderColor = Color.White.copy(0.3f), unfocusedBorderColor = Color.White.copy(0.1f),
    cursorColor = Color.White, focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent
)

/** Item 4 (Import/Export): naming prompt shown when tapping Settings'
 *  "Export" button — the name typed here becomes both the suggested
 *  filename and the dataset's display name once someone else imports the
 *  resulting file (see MainViewModel.DatasetFile/exportDataset). Deliberately
 *  minimal — a title, one text field, Cancel/Export — mirroring
 *  ReplyDialog's own scaffold rather than introducing a different dialog
 *  shape into the app. */
@Composable
internal fun ExportDatasetNameDialog(
    liquidGlass: Boolean,
    dominantColor: Color,
    backdrop: GlassBackdrop?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    /** What the name starts as (Your Dataset: "(your name)'s Tag Dataset"). */
    initialName: String = ""
) {
    var name by remember { mutableStateOf(initialName) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = true, dismissOnBackPress = true, usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            val shape = RoundedCornerShape(20.dp)
            @Composable
            fun DialogContent() {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        "Name This Dataset", color = Color.White, fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Shown to anyone you share this file with when they import it.",
                        color = DimGray, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        placeholder = { Text("e.g. My Tagged Posts", color = DimGray, fontSize = 13.sp) },
                        singleLine = true,
                        colors = fieldColors(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onDismiss,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) { Text("Cancel") }
                        Button(
                            onClick = { onConfirm(name.trim()) },
                            colors = ButtonDefaults.buttonColors(containerColor = dominantColor),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) { Text("Export", color = Color.White, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            if (com.mediaviewer.util.UiToggles.v3Ui) {
                Box(Modifier.fillMaxWidth(0.88f).popupPanel(dominantColor, shape)) { DialogContent() }
            } else if (liquidGlass) {
                LiquidGlassSurface(modifier = Modifier.fillMaxWidth(0.88f), shape = shape, tint = dominantColor, backdrop = backdrop) { DialogContent() }
            } else {
                Box(Modifier.fillMaxWidth(0.88f).clip(shape).background(OffBlack)) { DialogContent() }
            }
        }
    }
}


// ── Hub feed row: long-press a feed to pick it up, drag to reorder, drop on
// "Remove" to unsave it. The new order is written to the account's Bluesky
// preferences (MainViewModel.moveFeed / removeFeed), so every AT Protocol
// app shows the same order. ───────────────────────────────────────────────

/** What's being dragged. Lives at the Hub's root so the floating chip and
 *  the Remove bubble (both outside the scrolling page) can see it. */
@Stable
/** A Launchpad button being held and dragged (see ButtonsSection). */
private class LaunchpadDragState {
    var active by mutableStateOf(false)
    var id by mutableStateOf<String?>(null)
    /** Finger position, root coordinates. */
    var pointer by mutableStateOf(Offset.Zero)
    var grab by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(androidx.compose.ui.geometry.Size.Zero)
    var targetPage by mutableIntStateOf(0)
    var targetIndex by mutableIntStateOf(0)
    fun reset() { active = false; id = null }
}

class HubFeedDragState {
    /** A Launchpad button is being dragged (the page mustn't swipe away). */
    var launchActive by mutableStateOf(false)
    var active by mutableStateOf(false)
    var feed by mutableStateOf<BskyFeedInfo?>(null)
    var fromIndex by mutableIntStateOf(-1)
    var targetIndex by mutableIntStateOf(-1)
    /** Finger position, root coordinates. */
    var pointer by mutableStateOf(Offset.Zero)
    /** Where on the chip it was grabbed. */
    var grab by mutableStateOf(Offset.Zero)
    var chipWidthPx by mutableIntStateOf(0)
    var overRemove by mutableStateOf(false)
    var removeBounds: Rect? = null
    /** The "Pin" / "Unpin" bubble beside Remove: dropping a feed there pins or unpins it. */
    var overPin by mutableStateOf(false)
    var pinBounds: Rect? = null
    /** Landscape: a feed held in the side list (it follows the finger itself,
     *  so there's no floating copy — just the Remove / Pin bubbles). */
    var sideActive by mutableStateOf(false)
    var rootOrigin: Offset = Offset.Zero
    /** The Launchpad's DMs button: dropping a feed on it shares the feed. */
    var dmBounds: Rect? = null
    var overDm by mutableStateOf(false)

    fun reset() {
        active = false; feed = null; fromIndex = -1; targetIndex = -1; overRemove = false; overDm = false; overPin = false; sideActive = false
    }
}

private fun com.mediaviewer.ui.compat.PlatformView.hubHaptic(kind: Int) { runCatching { performHapticFeedback(kind) } }

@Composable
private fun HubFeedRow(
    availableFeeds: List<BskyFeedInfo>,
    selectedFeedUri: String?,
    authorFeedState: MainViewModel.AuthorFeedSavedState?,
    liquidGlass: Boolean,
    dominantColor: Color,
    drag: HubFeedDragState,
    onSelectFeed: (String?) -> Unit,
    onMoveFeed: (Int, Int) -> Unit,
    onRemoveFeed: (String) -> Unit,
    onTogglePinFeed: (String) -> Unit = {},
    highlightedFeedUri: String? = selectedFeedUri,
    authorChipSelected: Boolean = authorFeedState != null,
    onTapAuthorChip: () -> Unit = {}
) {
    // The row's own copy of the order, so a drop re-lays it out in the same
    // frame the drag ends (no one-frame jump while the ViewModel catches up).
    var order by remember(availableFeeds) { mutableStateOf(availableFeeds) }
    val latestOrder by rememberUpdatedState(order)
    val scroll = rememberScrollState()
    val view = rememberPlatformView()
    val density = LocalDensity.current
    val spacingPx = with(density) { 8.dp.toPx() }
    val edgePx = with(density) { 56.dp.toPx() }
    val coords = remember { HashMap<String, LayoutCoordinates>() }
    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun recomputeTarget() {
        val f = drag.feed ?: return
        val x = drag.pointer.x
        val others = latestOrder.filter { it.uri != f.uri }
        // Pinned feeds come first: a pinned one stays among the pinned, an
        // unpinned one among the unpinned.
        val pinnedOthers = others.count { it.pinned }
        val t = others.count { o ->
            val c = coords[o.uri]?.takeIf { it.isAttached } ?: return@count false
            c.localToRoot(Offset(c.size.width / 2f, 0f)).x < x
        }.let { if (f.pinned) it.coerceIn(0, pinnedOthers) else it.coerceIn(pinnedOthers, others.size) }
        if (t != drag.targetIndex) {
            if (drag.targetIndex >= 0) view.hubHaptic(HapticFeedbackConstants.CLOCK_TICK)
            drag.targetIndex = t
        }
        val over = drag.removeBounds?.let { r ->
            Rect(r.left - 24f, r.top - 32f, r.right + 24f, r.bottom + 32f).contains(drag.pointer)
        } == true
        if (over != drag.overRemove) {
            view.hubHaptic(if (over) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
            drag.overRemove = over
        }
        val overPin = !over && drag.pinBounds?.let { r ->
            Rect(r.left - 24f, r.top - 32f, r.right + 24f, r.bottom + 32f).contains(drag.pointer)
        } == true
        if (overPin != drag.overPin) {
            view.hubHaptic(if (overPin) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
            drag.overPin = overPin
        }
        val overDm = !over && !overPin && drag.dmBounds?.let { r ->
            Rect(r.left - 10f, r.top - 14f, r.right + 10f, r.bottom + 14f).contains(drag.pointer)
        } == true
        if (overDm != drag.overDm) {
            view.hubHaptic(if (overDm) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
            drag.overDm = overDm
        }
    }

    fun finish(commit: Boolean) {
        val f = drag.feed
        val from = drag.fromIndex
        val to = drag.targetIndex
        if (commit && f != null) {
            if (drag.overRemove) {
                order = latestOrder.filterNot { it.uri == f.uri }
                view.hubHaptic(if (com.mediaviewer.ui.compat.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
                onRemoveFeed(f.uri)
            } else if (drag.overPin) {
                // Dropped on Pin / Unpin.
                view.hubHaptic(HapticFeedbackConstants.LONG_PRESS)
                onTogglePinFeed(f.uri)
            } else if (drag.overDm) {
                // Dropped on the DMs button: share this feed in a chat.
                view.hubHaptic(HapticFeedbackConstants.LONG_PRESS)
                LocalOverlays.shareFeed = f
            } else if (from >= 0 && to >= 0 && to != from) {
                order = latestOrder.toMutableList().apply { add(to, removeAt(from)) }
                view.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY)
                onMoveFeed(from, to)
            } else {
                view.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY)
            }
        }
        drag.reset()
    }

    // Holding a chip near either edge scrolls the row.
    LaunchedEffect(drag.active) {
        while (drag.active) {
            androidx.compose.runtime.withFrameNanos { }
            val rc = rowCoords?.takeIf { it.isAttached } ?: continue
            val left = rc.localToRoot(Offset.Zero).x
            val right = left + rc.size.width
            val x = drag.pointer.x
            val delta = when {
                x < left + edgePx -> -(1f - (x - left).coerceAtLeast(0f) / edgePx) * 18f
                x > right - edgePx -> (1f - (right - x).coerceAtLeast(0f) / edgePx) * 18f
                else -> 0f
            }
            if (delta != 0f && scroll.dispatchRawDelta(delta) != 0f) recomputeTarget()
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .onGloballyPositioned { rowCoords = it }
            .horizontalScroll(scroll)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val saved = authorFeedState
        // Saved Posts / From Friends / History aren't feeds to pick here.
        if (saved != null && !saved.author.isSpecialFeed()) {
            AuthorChip(
                author = saved.author, liquidGlass = liquidGlass, dominantColor = dominantColor,
                selected = authorChipSelected,
                onClick = { view.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY); onTapAuthorChip() }
            )
        }
        order.forEachIndexed { index, feed ->
            key(feed.uri) {
                val isHeld = drag.active && drag.feed?.uri == feed.uri
                val shiftTarget = if (!drag.active || isHeld) 0f else {
                    val from = drag.fromIndex
                    val t = drag.targetIndex
                    val w = drag.chipWidthPx + spacingPx
                    when {
                        from < t && index in (from + 1)..t -> -w
                        from > t && index in t until from -> w
                        else -> 0f
                    }
                }
                val shift by animateFloatAsState(
                    targetValue = shiftTarget,
                    animationSpec = if (drag.active) com.mediaviewer.ui.theme.spring(dampingRatio = 0.75f, stiffness = 420f)
                        else androidx.compose.animation.core.snap(),
                    label = "feedShift"
                )
                // Dropped chips settle in with a small bounce.
                val settle = remember { Animatable(1f) }
                LaunchedEffect(isHeld) {
                    if (!isHeld && settle.value != 1f) settle.animateTo(1f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.45f, stiffness = 500f))
                    if (isHeld) settle.snapTo(0.85f)
                }
                Box(
                    Modifier
                        .onGloballyPositioned { coords[feed.uri] = it }
                        .pointerInput(feed.uri, availableFeeds) {
                            detectTapGestures(onTap = { view.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY); onSelectFeed(feed.uri) })
                        }
                        .pointerInput(feed.uri, availableFeeds) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { off ->
                                    val c = coords[feed.uri] ?: return@detectDragGesturesAfterLongPress
                                    drag.feed = feed
                                    drag.fromIndex = latestOrder.indexOfFirst { it.uri == feed.uri }
                                    drag.targetIndex = drag.fromIndex
                                    drag.grab = off
                                    drag.chipWidthPx = c.size.width
                                    drag.pointer = c.localToRoot(off)
                                    drag.overRemove = false
                                    drag.active = true
                                    view.hubHaptic(HapticFeedbackConstants.LONG_PRESS)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val c = coords[feed.uri]?.takeIf { it.isAttached } ?: return@detectDragGesturesAfterLongPress
                                    drag.pointer = c.localToRoot(change.position)
                                    recomputeTarget()
                                },
                                onDragEnd = { finish(commit = true) },
                                onDragCancel = { finish(commit = false) }
                            )
                        }
                ) {
                    FeedChip(
                        feed.displayName, feed.avatarUrl,
                        highlightedFeedUri == feed.uri && !authorChipSelected,
                        liquidGlass = liquidGlass, dominantColor = dominantColor,
                        pinned = feed.pinned,
                        modifier = Modifier.graphicsLayer {
                            translationX = shift
                            alpha = if (isHeld) 0f else 1f
                            scaleX = settle.value; scaleY = settle.value
                        },
                        onClick = null
                    )
                }
            }
        }
        // Feeds built on this device (Feed Builder): after the saved feeds.
        // Tap to open; press and hold to edit or delete.
        com.mediaviewer.util.LocalData.localFeeds.forEach { local ->
            key(local.uri) {
                Box(
                    Modifier.pointerInput(local.uri) {
                        detectTapGestures(
                            onTap = { view.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY); onSelectFeed(local.uri) },
                            onLongPress = { view.hubHaptic(HapticFeedbackConstants.LONG_PRESS); LocalOverlays.feedBuilder = local }
                        )
                    }
                ) {
                    FeedChip(
                        local.name.ifBlank { "My Feed" }, null,
                        highlightedFeedUri == local.uri && !authorChipSelected,
                        liquidGlass = liquidGlass, dominantColor = dominantColor, onClick = null
                    )
                }
            }
        }
        // The Feed Builder's "+" (supporters). Everyone else sees it in the
        // supporter pink; tapping it opens the Support page.
        val supporter = com.mediaviewer.util.Supporter.active
        val plusShape = CircleShape
        Box(
            Modifier.size(30.dp)
                .then(
                    if (liquidGlass) Modifier.glassPanel(true, tint = dominantColor.copy(alpha = 0.5f), shape = plusShape)
                    else Modifier.clip(plusShape).background(Color.White.copy(0.06f))
                )
                .clip(plusShape)
                .clickable {
                    view.hubHaptic(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (supporter) LocalOverlays.feedBuilder = com.mediaviewer.util.LocalFeed()
                    else com.mediaviewer.util.Supporter.openPage()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Add, contentDescription = "Feed Creator", tint = Color.White,
                modifier = Modifier.size(17.dp).supporterShine(!supporter)
            )
        }
    }
}

/** The picked-up chip: lifted (bigger, with a shadow) and following the
 *  finger; shrinks over the Remove bubble. */
@Composable
private fun HubFeedDragGhost(drag: HubFeedDragState, liquidGlass: Boolean, tint: Color) {
    val feed = drag.feed ?: return
    if (!drag.active) return
    val lift = remember(feed.uri) { Animatable(1f) }
    LaunchedEffect(feed.uri) { lift.animateTo(1.14f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.5f, stiffness = 600f)) }
    val overScale by animateFloatAsState(if (drag.overRemove || drag.overDm) 0.78f else 1f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.6f, stiffness = 500f), label = "ghostOver")
    Box(
        Modifier
            .zIndex(30f)
            .offset {
                IntOffset(
                    (drag.pointer.x - drag.grab.x - drag.rootOrigin.x).roundToInt(),
                    (drag.pointer.y - drag.grab.y - drag.rootOrigin.y).roundToInt()
                )
            }
            .graphicsLayer {
                val sc = lift.value * overScale
                scaleX = sc; scaleY = sc
                transformOrigin = TransformOrigin(
                    (drag.grab.x / drag.chipWidthPx.coerceAtLeast(1)).coerceIn(0f, 1f), 0.5f
                )
                shadowElevation = 14.dp.toPx()
                shape = RoundedCornerShape(20.dp)
                clip = false
            }
    ) {
        // Solid: the page's own background color under it, so it looks
        // exactly as it does in the feed row (never see-through over the
        // Remove / Pin bubbles).
        val pageColor = if (liquidGlass) dimSpaceColor(tint) else OledBlack
        FeedChip(
            feed.displayName, feed.avatarUrl, isSelected = true,
            liquidGlass = liquidGlass, dominantColor = tint,
            pinned = feed.pinned,
            modifier = Modifier.background(pageColor, RoundedCornerShape(20.dp)),
            onClick = null
        )
    }
}

/** Pops the Remove bubble in/out while a feed is held. (Its own function so
 *  the plain AnimatedVisibility is used, not a parent Column's scoped one.) */
@Composable
private fun HubRemoveDropTarget(feedDrag: HubFeedDragState, liquidGlass: Boolean, visible: Boolean = feedDrag.active, tint: Color = NeutralGlassTint) {
    // The held feed is cleared the moment it's let go, while the bubbles are
    // still fading out: keep the last one's Pin / Unpin so the label doesn't
    // flip on the way out.
    var heldPinned by remember { mutableStateOf(false) }
    feedDrag.feed?.let { heldPinned = it.pinned }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.6f, animationSpec = com.mediaviewer.ui.theme.spring(dampingRatio = 0.55f, stiffness = 500f)),
        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.7f, animationSpec = tween(140)),
        modifier = Modifier.wrapContentHeight(align = Alignment.Bottom, unbounded = true).padding(bottom = 10.dp)
    ) {
        // Remove and Pin / Unpin, centred together as one group.
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            HubRemoveBubble(hovered = feedDrag.overRemove, liquidGlass = liquidGlass, tint = tint,
                modifier = Modifier.onGloballyPositioned { feedDrag.removeBounds = it.boundsInRoot() })
            HubPinBubble(
                hovered = feedDrag.overPin, liquidGlass = liquidGlass, tint = tint,
                pinned = heldPinned,
                modifier = Modifier.onGloballyPositioned { feedDrag.pinBounds = it.boundsInRoot() }
            )
        }
    }
}

/** "Pin" (or "Unpin", for a pinned feed) — beside Remove while a feed is held. */
@Composable
internal fun HubPinBubble(hovered: Boolean, liquidGlass: Boolean, pinned: Boolean, modifier: Modifier = Modifier, tint: Color = NeutralGlassTint) {
    HubDropBubble(Icons.Default.PushPin, if (pinned) "Unpin" else "Pin", hovered, liquidGlass, tint, modifier)
}

/** "Remove" drop target shown above Return to Feed while a feed is held. */
@Composable
internal fun HubRemoveBubble(hovered: Boolean, liquidGlass: Boolean, modifier: Modifier = Modifier, tint: Color = NeutralGlassTint) {
    HubDropBubble(Icons.Default.Delete, "Remove", hovered, liquidGlass, tint, modifier)
}

/** A drop target that appears while something is held (Remove, Pin):
 *  all the same size and shape, in the profile color, brighter while the
 *  held thing is over it; a dark base dims whatever's behind it. */
@Composable
internal fun HubDropBubble(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
    hovered: Boolean, liquidGlass: Boolean, tint: Color, modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    val scale by animateFloatAsState(if (hovered) 1.12f else 1f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.5f, stiffness = 500f), label = "dropScale")
    val color = shadeText(tint, 0.12f)
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .width(126.dp).height(44.dp)
            .clip(shape).background(Color(0xFF0E0E12).copy(alpha = 0.82f), shape)
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = if (hovered) color else color.copy(alpha = 0.55f), shape = shape)
                    .background(color.copy(alpha = if (hovered) 0.42f else 0.16f), shape)
                else Modifier.background(color.copy(alpha = if (hovered) 0.65f else 0.32f))
                    .border(1.dp, color.copy(alpha = if (hovered) 0.95f else 0.6f), shape)
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Hub section-divider labels: the profile color, lifted a little so the
 *  text stays readable on the dim profile-colored background. */
private fun hubDividerLabel(tint: Color): Color = shadeText(tint, 0.35f)


/** A Hub row's name, as Hub Settings say (see RowHeaderStyle). The built-in
 *  rows' divider look sits a little tighter than a feed row's (no gap above
 *  it of its own: the section before it ends with one). */
@Composable
internal fun HubRowHeader(label: String, tint: Color, modifier: Modifier = Modifier) {
    val style = RowHeaderStyle.hub
    if (!style.divider) Box(modifier) { Column { FeedRowTitle(label, tint, style) } }
    else Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (style.align != 0) HorizontalDivider(modifier = Modifier.weight(1f), color = wash(tint, 0.6f))
        Text(label, color = hubDividerLabel(tint), fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (style.align == 0) 0.dp else 10.dp, end = if (style.align == 2) 0.dp else 10.dp))
        if (style.align != 2) HorizontalDivider(modifier = Modifier.weight(1f), color = wash(tint, 0.6f))
    }
}

/** The width the Hub's Launchpad and Timeline / Explore bar are laid out
 *  at in the landscape side list (their portrait size; see fitMinWidth). */
private val HUB_SIDEBAR_NORMAL_WIDTH = 330.dp
