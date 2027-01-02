package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import com.mediaviewer.ui.theme.AvatarShape

import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import com.mediaviewer.ui.compat.navBarSpace
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.*
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.MediaItem
import com.mediaviewer.model.SearchAccountResult
import com.mediaviewer.model.SearchFeedResult
import com.mediaviewer.model.SearchStarterPackResult
import com.mediaviewer.ui.theme.*
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel
import kotlinx.coroutines.flow.first

/** Item 7: full-screen search — round search bar, Posts/Accounts/Lists/
 *  Starter Packs filter row, and grid/list results, with a top-left X
 *  matching the profile page's close button style (see CloseGlassBubble in
 *  ProfileOverlay.kt — mirrored here rather than imported since that one's
 *  private and hard-coded to "Close profile" semantics). */
@Composable
fun SearchOverlay(
    state: MainViewModel.SearchState,
    liquidGlass: Boolean,
    // Item 8: the logged-in user's own avatar, so this page's background
    // and glass surfaces reflect their profile color — same pattern the
    // Hub (SettingsSheet's `dominantColor` shadow) and DM inbox use.
    selfAvatarUrl: String? = null,
    likedTagResults: List<MediaItem> = emptyList(),
    onOpenLikedPost: (Int) -> Unit = {},
    /** Search › Tagged › Sort (see UiToggles.taggedSort for the numbers). */
    onSetTaggedSort: (Int) -> Unit = {},
    /** Tagged results come a page at a time: the next page, whether one
     *  is loading, whether there are no more, and (done, total) while the
     *  sort index is being filled for the first time. */
    onLoadMoreTagged: () -> Unit = {},
    taggedLoadingMore: Boolean = false,
    taggedExhausted: Boolean = true,
    taggedStatsProgress: Pair<Int, Int>? = null,
    // Item 4: e621-style tag autocomplete/autocorrect suggestions for the
    // current in-progress word being typed (only really meaningful on the
    // Liked tab, where the vocabulary is the tagger's own fixed tag list —
    // see TagSuggestionProvider). Empty list = nothing to show.
    tagSuggestions: List<String> = emptyList(),
    /** How many posts each has, and by which other name it was found. */
    tagSuggestionFacts: Map<String, com.mediaviewer.network.AppView.Tag> = emptyMap(),
    onCloseTagSuggestions: () -> Unit = {},
    /** The accounts among [tagSuggestions] ("@handle" → who). */
    tagSuggestionAccounts: Map<String, com.mediaviewer.model.AuthorInfo> = emptyMap(),
    onQueryChange: (String) -> Unit,
    /** All: what's typed, without searching (it searches on the search key). */
    onQueryTextChange: (String) -> Unit = onQueryChange,
    // Item 2: Liked tab's query text updates live (so the field shows what
    // you're typing + suggestions can react to it) but must NOT re-run the
    // actual dataset search until Enter/search is pressed — unlike the
    // other tabs' onQueryChange, which both updates the field and searches
    // immediately. Kept separate from onQueryChange rather than branching
    // inside a single callback so each tab's contract stays simple/explicit
    // at the call site.
    onLikedQueryTextChange: (String) -> Unit = {},
    onLikedSearchSubmit: () -> Unit = {},
    // Item 14: the new "e621" filter option — only rendered in the filter
    // row when true (see the filter row below); reuses the Tagged tab's
    // exact same text-field/autocomplete wiring (onLikedQueryTextChange),
    // just with its own submit action.
    e621LoggedIn: Boolean = false,
    onE621SearchSubmit: () -> Unit = {},
    onOpenE621Post: (MediaItem) -> Unit = {},
    onLoadMoreE621: () -> Unit = {},
    onOpenTitle: (com.mediaviewer.network.AppView.Title) -> Unit = {},
    onOpenNewReview: (com.mediaviewer.model.FriendPopfeedReview) -> Unit = {},
    onLoadMoreNewReviews: () -> Unit = {},
    onTagSuggestionSelected: (String) -> Unit = {},
    onSelectFilter: (MainViewModel.SearchFilter) -> Unit,
    onOpenPost: (Int) -> Unit,
    /** The All tab's Tagged row: a tapped post opens the post itself. */
    onOpenTaggedPost: (MediaItem) -> Unit = {},
    onOpenAccount: (AuthorInfo) -> Unit,
    onAddFeed: (com.mediaviewer.model.SearchFeedResult) -> Unit = {},
    // Feeds / Starter Packs share the profile pages' Lists/Feeds rows.
    /** URIs of every feed already in your feeds list. */
    savedFeedUris: Set<String> = emptySet(),
    /** Busy/finished labels for the rows' buttons, by URI. */
    listActions: Map<String, String> = emptyMap(),
    /** A feed's "Add" / a starter pack's "Follow All" (after its confirm). */
    onListEntryAction: (com.mediaviewer.model.ProfileListEntry) -> Unit = {},
    /** A starter pack tapped: everyone in it. */
    onOpenListEntry: (com.mediaviewer.model.ProfileListEntry) -> Unit = {},
    /** A feed tapped: opens it (leaving it comes back here). */
    onOpenFeed: (com.mediaviewer.model.ProfileListEntry) -> Unit = {},
    onLoadMorePosts: () -> Unit = {},
    /** Bluesky's Trending list (supporters: shown on the Posts tab before a search). */
    trendingTopics: List<com.mediaviewer.repository.BlueskyRepository.TrendingTopic> = emptyList(),
    onLoadTrending: () -> Unit = {},
    /** A trending topic tapped: opens Bluesky's own feed for it. */
    onOpenTrending: (com.mediaviewer.repository.BlueskyRepository.TrendingTopic) -> Unit = {},
    /** The Livestreams tab: the Hub's own list of who's live (Streamplace,
     *  and Go Live links to Twitch / YouTube / …), the people followed first. */
    liveFriends: List<com.mediaviewer.model.StreamplaceLiveStream> = emptyList(),
    blueskyLiveNow: List<com.mediaviewer.model.BlueskyLiveNowStream> = emptyList(),
    liveLoading: Boolean = false,
    onLoadLive: () -> Unit = {},
    /** Nearing the end of the list: the next few live across the network. */
    onLoadMoreLive: () -> Unit = {},
    onRefreshLive: () -> Unit = {},
    /** A bsky.app profile / post / feed link typed in the bar: opens it in
     *  Stellar. True when it was such a link (no search is run). */
    onOpenBlueskyLink: (String) -> Boolean = { false },
    onClose: () -> Unit
) {
    // The bar "splits": the page opens looking exactly like the Hub's search
    // bar (field + round search button), then the field's left end separates
    // into a round back button — mirroring the search button on the right.
    // Closing plays it backwards, so the bar is whole again as the Hub
    // reappears.
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    // (v3: from a post, the page is just there again, for it to land on.)
    val cameFrom = remember { arrayOf(SearchReturn.take()) }
    val split = remember { androidx.compose.animation.core.Animatable(if (v3 && cameFrom[0] != null) 1f else 0f) }
    // (Only for the tab it's come back to, not one that's opened later.)
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(1_000); cameFrom[0] = null }
    val resultsAt = remember { arrayOf(androidx.compose.ui.geometry.Rect.Zero) }
    // (v3: from where Home has it, to the top of this page.)
    val barFrom = remember { SearchBarV3.from.also { SearchBarV3.from = null } }
    var barAt by remember { mutableStateOf<Float?>(null) }
    val splitScope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // (v3: not before the page is made, or it would jump there.)
        if (v3) repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        split.animateTo(1f, com.mediaviewer.ui.theme.spring(dampingRatio = 0.62f, stiffness = 420f))
    }
    val closeWithMerge: () -> Unit = {
        if (!closing) {
            closing = true
            splitScope.launch {
                split.animateTo(0f, com.mediaviewer.ui.theme.tween(150))
                onClose()
            }
        }
    }
    com.mediaviewer.ui.compat.BackHandler(onBack = closeWithMerge)
    val focusRequester = remember { FocusRequester() }
    // (Coming back to results from a feed doesn't pop the keyboard up again.)
    LaunchedEffect(Unit) {
        // (v3: the keyboard comes up once the page has.)
        if (v3) androidx.compose.runtime.snapshotFlow { split.value }.first { it > 0.98f }
        if (state.query.isBlank() && state.filter != MainViewModel.SearchFilter.WEB) focusRequester.requestFocus()
    }
    // Picked posts don't outlive the search page or the tab they were
    // picked on (see GridScreen): leaving the page, or swapping tabs,
    // drops the picks and ends selection.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { PostSelection.clear() } }
    LaunchedEffect(state.filter) { PostSelection.clear() }

    // Item 8: same profile-color pattern as the Hub/DM inbox — falls back
    // to the shared neutral tint when there's no avatar yet.
    val profileTint = rememberSelfTint(selfAvatarUrl, NeutralGlassTint)
    // The starter pack waiting on its "Follow All?" confirmation.
    var pendingFollowAll by remember { mutableStateOf<com.mediaviewer.model.ProfileListEntry?>(null) }

    // Bug fix/roadmap: the search bar, its buttons, and the filter row now
    // float directly over this page's own background gradient — sampling it
    // live, the same way the main feed's glass buttons sample a live
    // recording of the post behind them — instead of sitting on a flat
    // rectangular fill. The background gradient is recorded into its own
    // GraphicsLayer by the bottom-most Box below (which draws nothing else),
    // and every glass piece above it reads that recording as its `backdrop`.
    val backdropLayer = rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    val searchBackdrop = remember(liquidGlass, backdropLayer) {
        if (liquidGlass) GlassBackdrop(backdropLayer) { backdropOrigin } else null
    }
    // The interaction bar's own backdrop: the gradient layer above only
    // ever holds the background gradient, so a bar blurring it looks flat
    // next to a profile bar blurring real content. This layer records
    // just the results area instead (see Results below) — and nothing
    // inside that area reads this layer, so it can't record itself.
    val barBackdropLayer = rememberGraphicsLayer()
    var barBackdropOrigin by remember { mutableStateOf(Offset.Zero) }
    val barBackdrop = remember(liquidGlass, barBackdropLayer) {
        if (liquidGlass) GlassBackdrop(barBackdropLayer) { barBackdropOrigin } else null
    }

    // Item 4: declared at this (outer Box) scope, not inside the Column
    // below, so both the search bar Row (which measures barBottomLeft/
    // barWidthPx) and the suggestions panel (a later sibling of the whole
    // Column, so it draws on top of it) can see them.
    val isLiked = state.filter == MainViewModel.SearchFilter.LIKED_TAGS
    // Tagged › Sort's menu, and where its button is.
    var sortOpen by remember { mutableStateOf(false) }
    LaunchedEffect(isLiked) { if (!isLiked) sortOpen = false }
    var sortBounds by remember { mutableStateOf<Pair<Offset, androidx.compose.ui.unit.IntSize>?>(null) }
    var sortRootOrigin by remember { mutableStateOf<Offset?>(null) }
    // Item 14: e621 reuses the Tagged tab's text-field routing/autocomplete
    // verbatim (see the doc comment on the `e621LoggedIn`/
    // `onE621SearchSubmit` params above) — grouped with isLiked below
    // wherever that means "route through updateLikedQueryText instead of a
    // live per-keystroke query", but kept as its own flag wherever the two
    // filters' *submit* behavior differs (isLiked queries inline; e621
    // jumps straight to the feed).
    val isE621Filter = state.filter == MainViewModel.SearchFilter.E621
    val isTagInputFilter = isLiked || isE621Filter
    val showSuggestions = (isTagInputFilter || state.filter == MainViewModel.SearchFilter.ALL && state.query.isNotBlank()) && tagSuggestions.isNotEmpty()
    var barBottomLeft by remember { mutableStateOf(Offset.Zero) }
    var barWidthPx by remember { mutableStateOf(0) }
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    // Posts / Tagged: which content type is shown (profile-style sub-tabs)
    // and, per sub-tab, which layout (the interaction bar's Grid button).
    // (Posts' are kept only for coming back from one of them.)
    var postsKind by remember {
        if (cameFrom[0] == null) { PostsSearchPlace.kind = PostKindFilter.ALL; PostsSearchPlace.top() }
        mutableStateOf(PostsSearchPlace.kind)
    }
    // (The Tagged tab's sub-tab and scroll position are kept outside the
    // page: opening a post takes the Search page away, and coming back
    // should find it as it was left — see TaggedSearchPlace.)
    var taggedKind by remember { mutableStateOf(TaggedSearchPlace.kind) }
    val isPosts = state.filter == MainViewModel.SearchFilter.POSTS
    // ── Web Browser tab (supporters) ──
    val isWeb = state.filter == MainViewModel.SearchFilter.WEB && !com.mediaviewer.util.UiToggles.v3Ui
    val webPlatform = com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.WEB
    val supporter = com.mediaviewer.util.Supporter.active
    var webQuery by remember { mutableStateOf("") }
    // The address bar shows the page's current address (every page it
    // reaches), and again whenever the Web Browser tab comes back.
    val webUrl = BrowserHome.state.url
    LaunchedEffect(isWeb, webUrl) { if (isWeb) webQuery = webUrl }
    val webFocus = androidx.compose.ui.platform.LocalFocusManager.current
    // Trending Searches (supporters): loaded when the Posts tab is showing.
    LaunchedEffect(isPosts, supporter) { if (isPosts && supporter) onLoadTrending() }
    // Livestreams: loaded (once, like the Hub's row) when the tab is showing.
    val isLive = state.filter == MainViewModel.SearchFilter.LIVESTREAMS
    // (v4's All has a row of who's live that the words find, so it asks too.)
    val allLive = com.mediaviewer.util.UiToggles.v4Ui && state.filter == MainViewModel.SearchFilter.ALL && state.hasSearched && state.query.isNotBlank()
    LaunchedEffect(isLive || allLive) { if (isLive || allLive) onLoadLive() }
    // Leaving Search closes the browser page for good (popped-out windows
    // are separate and stay).
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { BrowserHome.close() } }
    // A lapsed supporter doesn't stay on the browser tab.
    LaunchedEffect(isWeb, supporter) { if (isWeb && (!supporter || webPlatform)) onSelectFilter(MainViewModel.SearchFilter.ALL) }
    val kindForTab = if (isLiked) taggedKind else postsKind
    val gridScreen = if (isLiked) "search_tagged" else "search_posts"
    val submitSearch: () -> Unit = {
        val typedLink = if (isWeb) null else state.query.trim()
        onCloseTagSuggestions()
        when {
            typedLink != null && typedLink.contains("bsky.app/profile/") && onOpenBlueskyLink(typedLink) -> {}
            isWeb -> {
                // The address bar: a web address opens as is; anything else
                // is searched with the engine picked in Supporter Settings.
                BrowserHome.state.load(com.mediaviewer.util.LocalData.searchEngine.urlFor(webQuery))
            }
            isE621Filter -> onE621SearchSubmit()
            isLiked -> { TaggedSearchPlace.top(); onLikedSearchSubmit() }
            else -> { com.mediaviewer.util.RecentAccountSearches.recordQuery(state.query); onQueryChange(state.query) }
        }
        // Searching puts the keyboard away (iOS has no key for that).
        webFocus.clearFocus()
    }

    Box(
        Modifier.fillMaxSize()
            // Bug fix: claim pointer input over the whole overlay so taps on
            // dead space (Spacers, plain Text/dividers with no click handler
            // of their own) can't fall through to the feed/Hub still
            // composed behind this overlay — see blockClicksBehind() in
            // GlassTheme.kt for the full explanation.
            .blockClicksBehind()
    ) {
        // Background layer only — recorded as-is into backdropLayer every
        // frame, with nothing else drawn inside it, so the glass pieces
        // sitting on top of it (as separate siblings below) can sample it
        // without recording themselves into their own reflection.
        Box(
            Modifier.fillMaxSize()
                // (v3: Home fades out under the bar.)
                .then(if (v3) Modifier.graphicsLayer { alpha = split.value.coerceIn(0f, 1f) } else Modifier)
                .onGloballyPositioned { backdropOrigin = it.positionInRoot() }
                .then(
                    if (liquidGlass) Modifier.drawWithContent {
                        if (LiteGlass.LIVE) { backdropLayer.record { this@drawWithContent.drawContent() }; drawLayer(backdropLayer) } else drawContent()
                    } else Modifier.background(OledBlack)
                )
        ) {
            // Dim profile color + stars, blurred by the glass on top.
            if (liquidGlass) SpaceSky(profileTint, Modifier.matchParentSize())
        }

        // The bar sits right under the camera cutout — the same line profile
        // banners (and the Hub's search bar) start on. (v3's is black from
        // the screen's own edge down to there.)
        Column(Modifier.fillMaxSize().padding(top = if (v3) 0.dp else rememberTopCutoutClearance())) {

            // ── Bar: close bubble + round search field ──────────────────────
            // Item 4 (rework #2): back to an overlay for the suggestions
            // panel — per feedback, expanding this bubble in normal layout
            // flow pushed the filter row/results down instead of floating
            // over them. Styled to still read as one continuous bubble
            // though: zero gap between this row's field and the panel
            // below, matching width, and complementary corner rounding
            // (this field's bottom corners go square exactly when the
            // panel is showing beneath it, and the panel's top corners are
            // square to meet them) — so the seam is invisible even though
            // they're two separately-positioned elements.
            // Same size, spacing and position as the Hub's search bar (the
            // back button lives up in the camera row instead, see below).
            val tabs = MainViewModel.SearchFilter.entries.let { all ->
                // (v4: e621 between Tagged and Titles.)
                if (!com.mediaviewer.util.UiToggles.v4Ui) all
                else all.filter { it != MainViewModel.SearchFilter.E621 }.toMutableList().apply { add(indexOf(MainViewModel.SearchFilter.TITLES), MainViewModel.SearchFilter.E621) }
            }.filter { filter ->
                // Item 14: e621 filter only shows once logged into e621.
                // (Tagged is always there: it searches everyone's tags.)
                !(filter == MainViewModel.SearchFilter.E621 && !e621LoggedIn) &&
                    !(filter == MainViewModel.SearchFilter.TITLES && !com.mediaviewer.util.UiToggles.v3Ui) &&
                    // (v3 has no browser of its own.)
                    !(filter == MainViewModel.SearchFilter.WEB && com.mediaviewer.util.UiToggles.v3Ui)
            }
            // Landscape: the tab buttons on the left half and the search bar
            // on the right — the same row, and the same halves, as the
            // Hub's bar and search bar.
            // (v4 has no side list: held sideways, Search is as it is upright.)
            val sideways = rememberLandscape() && !com.mediaviewer.util.UiToggles.v4Ui
            @Composable
            fun SearchBarBlock(m: Modifier, showBack: Boolean = true) {
            if (v3) {
                val haptic = LocalHapticFeedback.current
                OpenedSearchBar(
                    open = { split.value }, tint = profileTint,
                    modifier = m.tipAnchor("search.bar").onGloballyPositioned {
                        val b = it.boundsInRoot()
                        barBottomLeft = Offset(b.left, b.bottom)
                        barWidthPx = b.width.toInt()
                    },
                    onBack = closeWithMerge, onSearch = submitSearch, backdrop = searchBackdrop
                ) {
                    BasicTextFieldWithPlaceholder(
                        value = if (isWeb) webQuery else state.query,
                        onValueChange = if (isWeb) ({ webQuery = it }) else if (isTagInputFilter) onLikedQueryTextChange
                            else if (state.filter == MainViewModel.SearchFilter.ALL) onQueryTextChange else onQueryChange,
                        placeholder = if (isWeb) "Search the web" else "Search", focusRequester = focusRequester, size = 15f,
                        onSearch = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); submitSearch() }
                    )
                }
                return
            }
            Box(m.height(44.dp)) {
                val p = if (showBack) split.value else 0f
                // Back: a round bubble the same size as the search button on
                // the right, sliding out of the field's left end.
                if (showBack) RoundBackButton(
                    liquidGlass = liquidGlass, tint = profileTint, backdrop = searchBackdrop, onClick = closeWithMerge,
                    size = 44.dp,
                    modifier = Modifier.align(Alignment.CenterStart).graphicsLayer {
                        val a = p.coerceIn(0f, 1f)
                        alpha = a
                        val sc = 0.55f + 0.45f * p
                        scaleX = sc; scaleY = sc
                        translationX = (1f - a) * 26.dp.toPx()
                    }
                )
            Row(
                Modifier.fillMaxSize().padding(start = 52.dp * p.coerceAtLeast(0f)).tipAnchor("search.bar"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val fieldShape = if (showSuggestions) {
                    RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
                } else {
                    RoundedCornerShape(22.dp)
                }
                @Composable
                fun SearchFieldContent() {
                    val haptic = LocalHapticFeedback.current
                    // Same icon size, text size and padding as the Hub's bar.
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = DimGray, modifier = Modifier.size(16.dp))
                        // Item 2: the Liked tab's text field routes through
                        // its own live-text-only/submit-on-search callbacks
                        // instead of onQueryChange, so typing doesn't
                        // re-query the dataset on every keystroke — see
                        // onLikedQueryTextChange/onLikedSearchSubmit's doc
                        // comments on MainViewModel.
                        BasicTextFieldWithPlaceholder(
                            value = if (isWeb) webQuery else state.query,
                            onValueChange = if (isWeb) ({ webQuery = it }) else if (isTagInputFilter) onLikedQueryTextChange
                                else if (state.filter == MainViewModel.SearchFilter.ALL) onQueryTextChange else onQueryChange,
                            // Item 1: just "Search" — no app-name text needed.
                            placeholder = if (isWeb) "Search the web" else "Search", focusRequester = focusRequester,
                            // Item 8: haptic tap when the keyboard's search
                            // action actually submits a query.
                            onSearch = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                submitSearch()
                            }
                        )
                    }
                }
                // The field is the very same glass bubble as the Hub's search
                // bar (no dimmed/opaque look). Only while the tag suggestions
                // are open does it switch to the opaque panel, so the field
                // and the dropdown under it read as one solid shape and the
                // suggestions never turn see-through.
                //
                // barBottomLeft/barWidthPx are measured from this field
                // itself, so the suggestions panel lines up with it.
                val fieldModifier = Modifier.weight(1f).height(44.dp).keyboardRegion(0.dp)
                    .onGloballyPositioned {
                        // (As drawn on screen: in landscape the side list —
                        // and the field in it — is drawn scaled, so its laid-
                        // out size isn't the size it shows at.)
                        val b = it.boundsInRoot()
                        barBottomLeft = Offset(b.left, b.bottom)
                        barWidthPx = b.width.toInt()
                    }
                // The look behind the text changes when the suggestions open
                // and close, but the text field itself stays where it is. (It
                // used to be rebuilt inside whichever surface was showing,
                // which made it a new field each time — it lost focus, and
                // on iOS the keyboard closed with every change.)
                Box(fieldModifier) {
                    if (showSuggestions) {
                        Box(Modifier.matchParentSize().opaqueMaskPanel(backdrop = searchBackdrop, tint = profileTint, shape = fieldShape))
                    } else if (liquidGlass) {
                        LiquidGlassSurface(Modifier.matchParentSize(), shape = fieldShape, tint = profileTint, backdrop = searchBackdrop) {}
                    } else {
                        Box(Modifier.matchParentSize().clip(fieldShape).background(Color.White.copy(0.06f)))
                    }
                    SearchFieldContent()
                }
                // Round search button on the right — same as the Hub's.
                val searchTap = rememberHapticTap()
                @Composable
                fun SearchCircleContent() {
                    Box(Modifier.fillMaxSize().clickable { searchTap(); submitSearch() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Search, contentDescription = "Search", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
                if (liquidGlass) {
                    LiquidGlassSurface(Modifier.size(44.dp), shape = CircleShape, tint = profileTint, backdrop = searchBackdrop) { SearchCircleContent() }
                } else {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(0.06f))) { SearchCircleContent() }
                }
            }
            }

            }
            @Composable
            fun TabsBlock() {
            Box(Modifier.fillMaxWidth().tipAnchor("search.tabs")) {
            ProfileStyleTabRow(
                labels = tabs.map { it.label() }, selectedIndex = tabs.indexOf(state.filter),
                liquidGlass = liquidGlass, tint = profileTint,
                // (Search's edge is its search bar's, like the Hub's.)
                edge = SEARCH_EDGE,
                // Web Browser is a supporter benefit: pink for everyone else,
                // and tapping it opens the Support page.
                lockedIndex = if (supporter || webPlatform) -1 else tabs.indexOf(MainViewModel.SearchFilter.WEB),
                // A browser inside the browser isn't possible on the web.
                disabledIndex = if (webPlatform) tabs.indexOf(MainViewModel.SearchFilter.WEB) else -1,
                onSelect = {
                    if (tabs[it] == MainViewModel.SearchFilter.WEB && !supporter) com.mediaviewer.util.Supporter.openPage()
                    else {
                        // Coming to the Tagged tab from another one starts at the top.
                        if (tabs[it] == MainViewModel.SearchFilter.LIKED_TAGS && !isLiked) TaggedSearchPlace.top()
                        onSelectFilter(tabs[it])
                    }
                }
            )
            }
            }
            // Content-type sub-tabs — Posts and Tagged only.
            @Composable
            fun KindTabs() {
            if (isPosts && state.posts.isNotEmpty()) {
                PostKindSubTabRow(state.posts, postsKind, liquidGlass, profileTint, showAll = true) {
                    if (it != postsKind) PostsSearchPlace.top()
                    postsKind = it; PostsSearchPlace.kind = it
                }
            } else if (isLiked && likedTagResults.isNotEmpty()) {
                PostKindSubTabRow(
                    likedTagResults, taggedKind, liquidGlass, profileTint,
                    sort = if (!v3) null else sortMenu(TAGGED_SORTS, com.mediaviewer.util.UiToggles.taggedSort) { onSetTaggedSort(it); TaggedSearchPlace.top() }
                ) {
                    if (it != taggedKind) TaggedSearchPlace.top()
                    taggedKind = it; TaggedSearchPlace.kind = it
                }
            }

            }
            @Composable
            fun Results(m: Modifier) {
            Box(m
                .onGloballyPositioned {
                    barBackdropOrigin = it.positionInRoot()
                    resultsAt[0] = androidx.compose.ui.geometry.Rect(it.positionInRoot(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))
                }
                .then(
                    if (liquidGlass) Modifier.drawWithContent {
                        if (LiteGlass.LIVE) barBackdropLayer.record { this@drawWithContent.drawContent() }
                        drawContent()
                    } else Modifier
                )
            ) {
                when {
                    // Web Browser: a live page filling the space between the
                    // tabs and the interaction bar.
                    isWeb -> {
                        val home = BrowserHome.state
                        Box(
                            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navBarSpace)
                                .then(if (v3) Modifier else Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 64.dp)
                                .clip(RoundedCornerShape(16.dp))).background(Color.Black)
                        ) {
                            if (supporter) PlatformBrowserView(home, Modifier.fillMaxSize())
                        }
                    }
                    // Livestreams: everyone live, narrowed as you type.
                    isLive -> LivestreamsResults(
                        all = remember(liveFriends, blueskyLiveNow) { combineLiveSources(liveFriends, blueskyLiveNow) },
                        query = state.query, loading = liveLoading, liquidGlass = liquidGlass,
                        onOpenProfile = onOpenAccount, onLoadMore = onLoadMoreLive
                    )
                    // Posts tab before searching (supporters): Bluesky's own
                    // Trending list; tap one to search it.
                    isPosts && state.query.isBlank() && supporter && trendingTopics.isNotEmpty() -> {
                        TrendingSearchesList(trendingTopics, liquidGlass, profileTint, searchBackdrop) { topic -> onOpenTrending(topic) }
                    }
                    // Bug fix: this used to sit below the generic
                    // `!state.hasSearched` fallback branch, which intercepts
                    // first when the Liked tab is opened fresh (hasSearched
                    // starts false) — so the "Start Tagging" card/message
                    // never actually rendered, no matter the dataset state.
                    // Checking the LIKED_TAGS filter before that generic
                    // fallback fixes it.
                    state.filter == MainViewModel.SearchFilter.LIKED_TAGS -> {
                        if (state.query.isBlank()) {
                            // (There's nothing to show before something is searched for.)
                        } else if (state.loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 1.5.dp)
                                    taggedStatsProgress?.let { (done, total) ->
                                        Spacer(Modifier.height(10.dp))
                                        Text("Sorting your tagged posts… $done/$total", color = DimGray, fontSize = 13.sp, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                        } else if (likedTagResults.isEmpty()) EmptyResultsText() else {
                            val taggedList = TaggedSearchPlace.list
                            ComeBackTo(cameFrom, taggedList, likedTagResults.filter { taggedKind.matches(it) }) { resultsAt[0] }
                            // A new sort starts at the top.
                            val sortNow = com.mediaviewer.util.UiToggles.taggedSort
                            val lastSort = remember { intArrayOf(sortNow) }
                            LaunchedEffect(sortNow) { if (lastSort[0] != sortNow) { lastSort[0] = sortNow; taggedList.scrollToItem(0) } }
                            val wideDp = rememberLandscapeWidthDp()
                            // Hold-to-select, like profile pages (see LocalPostSelectable):
                            // the shared tiles already pick, they only need this on.
                            val dragSelect = rememberDragSelect(taggedList, remember(likedTagResults, taggedKind) { likedTagResults.filter { taggedKind.matches(it) } })
                            CompositionLocalProvider(LocalPostSelectable provides true, LocalDragSelect provides dragSelect) {
                            LazyColumn(Modifier.fillMaxSize().dragSelects(dragSelect), state = taggedList, contentPadding = PaddingValues(top = postGap(4.dp), bottom = listEnd(96.dp))) {
                                // (v4: All is the Timeline layout, as in feeds.)
                                if (com.mediaviewer.util.UiToggles.v4Ui && taggedKind == PostKindFilter.ALL && wideDp == 0) postsTimelineRows(
                                    likedTagResults, taggedLoadingMore, profileTint,
                                    onTapItem = { list, i -> list.getOrNull(i)?.let { item -> likedTagResults.indexOf(item).takeIf { it >= 0 }?.let(onOpenLikedPost) } },
                                    onLoadMore = onLoadMoreTagged
                                ) else sharedPostResults(
                                    wideDp = wideDp,
                                    items = likedTagResults, loading = taggedLoadingMore, filter = taggedKind,
                                    gridMode = resultsGridMode(gridScreen, taggedKind), tint = profileTint, liquidGlass = liquidGlass,
                                    onTapItem = { item -> likedTagResults.indexOf(item).takeIf { it >= 0 }?.let(onOpenLikedPost) },
                                    onLoadMore = onLoadMoreTagged, exhausted = taggedExhausted
                                )
                            }
                            }
                        }
                    }
                    isE621Filter && com.mediaviewer.util.UiToggles.v3Ui -> if (state.e621.isEmpty()) { if (state.hasSearched && !state.loading) EmptyResultsText() } else {
                        val wideDp = rememberLandscapeWidthDp()
                        ComeBackTo(cameFrom, E621SearchPlace.list, state.e621) { resultsAt[0] }
                        LazyColumn(Modifier.fillMaxSize(), state = E621SearchPlace.list, contentPadding = PaddingValues(bottom = listEnd(96.dp))) {
                            sharedPostResults(
                                wideDp = wideDp,
                                items = state.e621, loading = state.e621Loading, filter = PostKindFilter.ALL,
                                gridMode = resultsGridMode("search_posts", PostKindFilter.ALL), tint = profileTint, liquidGlass = liquidGlass,
                                onTapItem = onOpenE621Post, onLoadMore = onLoadMoreE621, exhausted = state.e621Page == 0
                            )
                        }
                    }
                    // (v2.) Item 14: e621 never shows inline results here — typing
                    // a tag and hitting the keyboard's search key jumps
                    // straight to the e621 feed (see onE621SearchSubmit).
                    isE621Filter -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Type e621 tags, then hit search", color = DimGray, fontSize = 13.sp, textAlign = TextAlign.Center)
                    }
                    // (Only for the first search: while typing on, the last
                    // results stay up until the new ones are in.)
                    state.loading && !state.hasSearched -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 1.5.dp)
                    }
                    // People tab before searching: the accounts you searched
                    // for and opened recently.
                    state.filter == MainViewModel.SearchFilter.ALL && state.hasSearched && state.query.isNotBlank() -> {
                        SearchAllResults(
                            onOpenE621Post = onOpenE621Post,
                            state = state, liquidGlass = liquidGlass, tint = profileTint, backdrop = searchBackdrop,
                            savedFeedUris = savedFeedUris,
                            onOpenAccount = { author ->
                                com.mediaviewer.util.RecentAccountSearches.recordQuery(state.query)
                                com.mediaviewer.util.RecentAccountSearches.record(author); onOpenAccount(author)
                            },
                            onOpenPost = { item ->
                                com.mediaviewer.util.RecentAccountSearches.recordQuery(state.query)
                                state.posts.indexOf(item).takeIf { it >= 0 }?.let(onOpenPost)
                            },
                            onSeeAll = onSelectFilter,
                            onOpenTaggedPost = onOpenTaggedPost,
                            // A tagged post's See all: the Tagged tab, on those tags.
                            onOpenTag = { tag ->
                                TaggedSearchPlace.top()
                                onLikedQueryTextChange("$tag ")
                                onSelectFilter(MainViewModel.SearchFilter.LIKED_TAGS)
                            },
                            onOpenFeed = onOpenFeed, onFeedAction = onListEntryAction, onOpenListEntry = onOpenListEntry,
                            onOpenTitle = { com.mediaviewer.util.RecentAccountSearches.recordQuery(state.query); onOpenTitle(it) },
                            live = if (allLive) remember(liveFriends, blueskyLiveNow, state.query) { combineLiveSources(liveFriends, blueskyLiveNow).filter { it.matches(state.query) } } else emptyList()
                        )
                    }
                    // All, before searching: the accounts you opened (a row
                    // of pictures) over the searches you made.
                    state.filter == MainViewModel.SearchFilter.ALL && state.query.isBlank() -> {
                        RecentSearchesPage(
                            liquidGlass = liquidGlass, tint = profileTint, backdrop = searchBackdrop,
                            onOpen = { author -> com.mediaviewer.util.RecentAccountSearches.record(author); onOpenAccount(author) },
                            onSearch = { q -> com.mediaviewer.util.RecentAccountSearches.recordQuery(q); onQueryChange(q) }
                        )
                    }
                    state.filter == MainViewModel.SearchFilter.ACCOUNTS && state.query.isBlank() -> {
                        RecentAccountSearchesList(
                            liquidGlass = liquidGlass, backdrop = searchBackdrop,
                            onOpen = { author -> com.mediaviewer.util.RecentAccountSearches.record(author); onOpenAccount(author) }
                        )
                    }
                    state.filter == MainViewModel.SearchFilter.TITLES && state.query.isBlank() -> {
                        val lanes = if (rememberLandscape()) 6 else 3
                        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                            androidx.compose.foundation.lazy.grid.GridCells.Fixed(lanes), Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = listEnd(96.dp)),
                            horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            items(state.newReviews.size, key = { state.newReviews[it].review.review.uri }) { i ->
                                if (i == state.newReviews.lastIndex) LaunchedEffect(i) { onLoadMoreNewReviews() }
                                val new = state.newReviews[i]
                                TitleTile(new.title, profileTint, new.review) { onOpenNewReview(new.review) }
                            }
                        }
                    }
                    !state.hasSearched -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (!com.mediaviewer.util.UiToggles.v3Ui) Text("Search posts, accounts, and starter packs", color = DimGray, fontSize = 13.sp)
                    }
                    state.filter == MainViewModel.SearchFilter.FEEDS -> {
                        if (state.feeds.isEmpty()) EmptyResultsText() else {
                            val side = rememberLandscapeSidePadding()
                            val columns = Landscape.textCardLanes(rememberLandscapeWidthDp())
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = side, end = side, top = postGap(4.dp), bottom = listEnd(96.dp))) {
                                landscapeGridRows(state.feeds, columns, key = { it.uri }, spacing = 0.dp) { feed, cell ->
                                    val entry = remember(feed) {
                                        com.mediaviewer.model.ProfileListEntry(
                                            kind = com.mediaviewer.model.ProfileListKind.FEED, uri = feed.uri,
                                            name = feed.displayName.ifBlank { "Feed" },
                                            description = listOfNotNull(
                                                feed.creatorHandle.takeIf { it.isNotBlank() }?.let { "by @$it" },
                                                feed.description?.takeIf { it.isNotBlank() }
                                            ).joinToString(" · ").ifBlank { null },
                                            avatarUrl = feed.avatarUrl
                                        )
                                    }
                                    val saved = feed.uri in savedFeedUris
                                    ProfileListRow(
                                        entry = entry, liquidGlass = liquidGlass, tint = profileTint,
                                        label = if (saved) "Added" else "Add", busy = false, done = saved,
                                        onOpen = { onOpenFeed(entry) },
                                        onAction = { onListEntryAction(entry) },
                                        modifier = cell
                                    )
                                }
                            }
                        }
                    }
                    state.filter == MainViewModel.SearchFilter.TITLES -> if (state.titles.isEmpty()) EmptyResultsText() else {
                        val lanes = if (rememberLandscape()) 6 else 3
                        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                            androidx.compose.foundation.lazy.grid.GridCells.Fixed(lanes), Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = listEnd(96.dp)),
                            horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            items(state.titles.size, key = { state.titles[it].id }) { TitleTile(state.titles[it], profileTint) { onOpenTitle(state.titles[it]) } }
                        }
                    }
                    state.filter == MainViewModel.SearchFilter.POSTS -> {
                        if (state.posts.isEmpty()) EmptyResultsText() else {
                            val wideDp = rememberLandscapeWidthDp()
                            // Hold-to-select, like the Tagged tab (see
                            // LocalPostSelectable): the shared tiles already
                            // pick, they only need this on.
                            val dragSelect = rememberDragSelect(PostsSearchPlace.list, remember(state.posts, postsKind) { state.posts.filter { postsKind.matches(it) } })
                            CompositionLocalProvider(LocalPostSelectable provides true, LocalDragSelect provides dragSelect) {
                            ComeBackTo(cameFrom, PostsSearchPlace.list, state.posts.filter { postsKind.matches(it) }) { resultsAt[0] }
                            LazyColumn(Modifier.fillMaxSize().dragSelects(dragSelect), state = PostsSearchPlace.list, contentPadding = PaddingValues(top = postGap(4.dp), bottom = listEnd(96.dp))) {
                                // (v4: All is the Timeline layout, as in feeds.)
                                if (com.mediaviewer.util.UiToggles.v4Ui && postsKind == PostKindFilter.ALL && wideDp == 0) postsTimelineRows(
                                    state.posts, state.loadingMorePosts, profileTint,
                                    onTapItem = { list, i -> list.getOrNull(i)?.let { item -> state.posts.indexOf(item).takeIf { it >= 0 }?.let(onOpenPost) } },
                                    onLoadMore = onLoadMorePosts
                                ) else sharedPostResults(
                                    wideDp = wideDp,
                                    items = state.posts, loading = state.loadingMorePosts, filter = postsKind,
                                    gridMode = resultsGridMode(gridScreen, postsKind), tint = profileTint, liquidGlass = liquidGlass,
                                    onTapItem = { item -> state.posts.indexOf(item).takeIf { it >= 0 }?.let(onOpenPost) },
                                    // More results as you scroll, like every other feed.
                                    onLoadMore = onLoadMorePosts,
                                    exhausted = state.postsCursor == null
                                )
                            }
                            }
                        }
                    }
                    state.filter == MainViewModel.SearchFilter.ACCOUNTS -> {
                        if (state.accounts.isEmpty()) EmptyResultsText() else {
                            // Landscape: the accounts side by side, as many
                            // across as the cards' Grid Size.
                            val columns = Landscape.textCardLanes(rememberLandscapeWidthDp())
                            val rows = remember(state.accounts, columns) { state.accounts.chunked(columns) }
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = SEARCH_EDGE, end = SEARCH_EDGE, top = searchGap(8.dp), bottom = listEnd(96.dp)),
                                verticalArrangement = Arrangement.spacedBy(searchGap(6.dp))
                            ) {
                                items(rows, key = { it.first().author.did }) { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(searchGap(8.dp))) {
                                        row.forEach { result ->
                                            Box(Modifier.weight(1f)) {
                                                AccountResultRow(
                                                    author = result.author, description = result.description, isFollowing = result.isFollowing,
                                                    liquidGlass = liquidGlass, backdrop = searchBackdrop,
                                                    onClick = {
                                                        com.mediaviewer.util.RecentAccountSearches.record(result.author)
                                                        onOpenAccount(result.author)
                                                    }
                                                )
                                            }
                                        }
                                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                    state.filter == MainViewModel.SearchFilter.STARTER_PACKS -> {
                        if (state.starterPacks.isEmpty()) EmptyResultsText() else {
                            val side = rememberLandscapeSidePadding()
                            val columns = Landscape.textCardLanes(rememberLandscapeWidthDp())
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = side, end = side, top = postGap(4.dp), bottom = listEnd(96.dp))) {
                                landscapeGridRows(state.starterPacks, columns, key = { it.uri }, spacing = 0.dp) { pack, cell ->
                                    val entry = remember(pack) {
                                        com.mediaviewer.model.ProfileListEntry(
                                            kind = com.mediaviewer.model.ProfileListKind.STARTER_PACK, uri = pack.uri,
                                            name = pack.name.ifBlank { "Starter Pack" },
                                            description = listOfNotNull(
                                                "by @${pack.creator.handle}", "${pack.joinedCount} joined",
                                                pack.description?.takeIf { it.isNotBlank() }
                                            ).joinToString(" · "),
                                            avatarUrl = pack.creator.avatarUrl, listUri = pack.listUri
                                        )
                                    }
                                    val action = listActions[pack.uri]
                                    ProfileListRow(
                                        entry = entry, liquidGlass = liquidGlass, tint = profileTint,
                                        label = action ?: "Follow All",
                                        busy = action != null && action != "Followed",
                                        done = action == "Followed" || pack.listUri == null,
                                        onOpen = if (pack.listUri != null) ({ onOpenListEntry(entry) }) else null,
                                        // Following a whole pack asks first.
                                        onAction = { pendingFollowAll = entry },
                                        modifier = cell
                                    )
                                }
                            }
                        }
                    }
                }
                        }
            }
            if (sideways) {
                // Landscape: a side list like the Hub's — the very same
                // search bar at the top (Back splitting out of it), the tabs as a list of
                // buttons, the post-type filters, the grid size slider at
                // the bottom — and the results beside it.
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.width(rememberSideListWidth()).fillMaxHeight().sideListScaled()) {
                        // (Back slides out of the bar's left end, as in portrait.)
                        SearchBarBlock(Modifier.fillMaxWidth().padding(horizontal = SEARCH_EDGE))
                        Spacer(Modifier.height(if (v3) 0.dp else 10.dp))
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = SEARCH_EDGE),
                            verticalArrangement = Arrangement.spacedBy(sideListGap())
                        ) {
                            androidx.compose.runtime.CompositionLocalProvider(LocalSideList provides true) {
                                TabsBlock()
                                if ((isPosts && state.posts.isNotEmpty()) || (isLiked && likedTagResults.isNotEmpty())) {
                                    SideListDivider(profileTint)
                                    KindTabs()
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            GridSizeSlider(profileTint, cards = state.filter in setOf(
                                MainViewModel.SearchFilter.ACCOUNTS, MainViewModel.SearchFilter.FEEDS, MainViewModel.SearchFilter.STARTER_PACKS
                            ))
                        }
                    }
                    SideListEdge(profileTint)
                    Results(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                if (v3) {
                    Box(Modifier.fillMaxWidth().onGloballyPositioned { barAt = it.positionInRoot().y }.graphicsLayer {
                        val from = barFrom; val at = barAt
                        translationY = if (from == null || at == null) 0f else (from - at) * (1f - split.value)
                    }) { SearchBarBlock(Modifier) }
                    Column(Modifier.fillMaxSize().graphicsLayer { alpha = split.value.coerceIn(0f, 1f) }) {
                        // The tabs and filters are a part of the page: they
                        // scroll away with what's under them.
                        val place = if (isLiked) TaggedSearchPlace else if (isE621Filter) E621SearchPlace else if (isPosts) PostsSearchPlace else null
                        val away = remember(state.filter, kindForTab) { androidx.compose.runtime.mutableFloatStateOf(place?.away ?: 0f) }
                        val asked = remember(away) { state.query }
                        LaunchedEffect(away, state.query) { if (state.query != asked) away.floatValue = 0f }
                        if (place != null) LaunchedEffect(away) { androidx.compose.runtime.snapshotFlow { away.floatValue }.collect { place.away = it } }
                        ScrolledHeader(away, Modifier.weight(1f).fillMaxWidth(), header = {
                            // (One line between the bar and the tabs.)
                            Column(Modifier.offset(y = (-1).dp)) {
                                TabsBlock()
                                Box(Modifier.offset(y = (-1).dp)) { KindTabs() }
                            }
                        }) { Results(Modifier.fillMaxSize()) }
                    }
                    return@Column
                }
                SearchBarBlock(Modifier.fillMaxWidth().padding(horizontal = 16.dp))

            Spacer(Modifier.height(10.dp))

            // ── Filter row ────────────────────────────────────────────────
            // Roadmap: restyled to match the Hub's "Feeds" row — rounder,
            // compact, horizontally scrollable pills that float over the
            // live backdrop, instead of a fixed SpaceEvenly row between two
            // dividers.
            // Main tabs — the same big pills as a profile's tab row, framed
            // by the same thin dividers.
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            TabsBlock()
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            KindTabs()
            Results(Modifier.weight(1f).fillMaxWidth())
            }

        }
        // (v4, held sideways: the grid's size at the bottom left, where the side list had it.)
        if (com.mediaviewer.util.UiToggles.v4Ui && rememberLandscape()) GridSizeCard(
            profileTint, Modifier.align(Alignment.BottomStart).padding(bottom = dockRoom()),
            cards = state.filter in setOf(MainViewModel.SearchFilter.ACCOUNTS, MainViewModel.SearchFilter.FEEDS, MainViewModel.SearchFilter.STARTER_PACKS)
        )

        // Profile-style interaction bar, trimmed to Refresh + Grid layout.
        if (isWeb) {
            // Previous Page · Next Page · Refresh · Popout.
            BrowserInteractionBar(
                state = BrowserHome.state, liquidGlass = liquidGlass, tint = profileTint, backdrop = searchBackdrop,
                onPopout = { LocalOverlays.popOut(BrowserHome.state.url) },
                // (Landscape: at the far right, on the results' own edge.)
                modifier = if (rememberLandscape()) Modifier.align(Alignment.BottomEnd).padding(end = SEARCH_EDGE)
                    else Modifier.align(Alignment.BottomCenter)
            )
        } else if (!isE621Filter && !(isLiked && state.query.isBlank())) {
            val sortTap = rememberHapticTap()
            val sideways = rememberLandscape()
            ResultsInteractionBar(
                liquidGlass = liquidGlass, tint = profileTint, backdrop = barBackdrop,
                refreshing = state.loading || (isLive && liveLoading), animateRefresh = true,
                onRefresh = { if (isLive) onRefreshLive() else if (state.query.isNotBlank() || isLiked) submitSearch() },
                filter = if (isPosts || isLiked) kindForTab else null,
                gridMode = effectiveGridMode(kindForTab, resultsGridMode(gridScreen, kindForTab), sideways),
                onGrid = { cycleResultsGridMode(gridScreen, kindForTab, landscape = sideways) },
                // (Landscape: at the far right, on the results' own edge.)
                // The profile's parent adds a nav-bar inset the search page
                // lacked, so its bar sat one inset lower; match it.
                modifier = (if (sideways) Modifier.align(Alignment.BottomEnd).padding(end = SEARCH_EDGE) else Modifier.align(Alignment.BottomCenter))
                    .windowInsetsPadding(WindowInsets.navBarSpace),
                // Tagged: Sort, at the right end — its choices pop up off it
                // like the More button's.
                trailing = if (!isLiked) null else ({
                    Box(
                        Modifier.size(44.dp)
                            .onGloballyPositioned { sortBounds = it.positionInRoot() to it.size }
                            .clip(CircleShape)
                            .clickable { sortTap(); sortOpen = !sortOpen },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (sortOpen) Icons.Default.Close else Icons.Filled.SwapVert,
                            contentDescription = if (sortOpen) "Close" else "Sort", tint = Color.White, modifier = Modifier.size(20.dp)
                        )
                    }
                })
            )
        }

        // Tagged › Sort: most liked, reposted, saved, commented, recently
        // uploaded, oldest — top to bottom; the chosen one lit in your color.
        if (isLiked) Box(Modifier.fillMaxSize().onGloballyPositioned { sortRootOrigin = it.positionInRoot() }) {
            val bounds = sortBounds
            val origin = sortRootOrigin
            if (bounds != null && origin != null) {
                val selected = com.mediaviewer.util.UiToggles.taggedSort
                val accent = vividAccent(profileTint)
                val options = TAGGED_SORTS
                BubbleActionStack(
                    visible = sortOpen,
                    anchorOriginRoot = bounds.first,
                    anchorSize = bounds.second,
                    containerRootOrigin = origin,
                    actions = options.mapIndexed { i, (label, icon) ->
                        BubbleAction(label, icon = icon, iconTint = if (i == selected) accent else null) {
                            onSetTaggedSort(i)
                            TaggedSearchPlace.top()
                        }
                    },
                    liquidGlass = liquidGlass, tint = profileTint, backdrop = searchBackdrop,
                    onDismissRequest = { sortOpen = false },
                    gapAboveAnchor = 6.dp
                )
            }
        }

        // (The back button is part of the search bar now — see the top.)

        // Item 4: the suggestions panel — a later sibling of the Column
        // above (so it draws on top of the filter row and results grid,
        // floating over them rather than pushing them down), positioned
        // from the search bar's own tracked bottom-left corner so it
        // always sits directly under the field regardless of tab or
        // scroll state. Only ever populated (by MainViewModel.
        // updateLikedQueryText) while the Liked tab is active and there's
        // an in-progress word to suggest for; hitting space clears the
        // in-progress word, which clears this list, which closes the
        // panel — no separate "dismiss" logic needed.
        // Where this page itself sits on screen, so the panel can be placed
        // in its coordinates rather than the window's.
        Spacer(Modifier.size(0.dp).onGloballyPositioned { overlayOrigin = it.positionInRoot() })
        if (showSuggestions) {
            // (A tap beside them puts them away. The bar itself stays as it is.)
            com.mediaviewer.ui.compat.BackHandler(onBack = onCloseTagSuggestions)
            Box(Modifier.fillMaxSize().offset { androidx.compose.ui.unit.IntOffset(0, (barBottomLeft.y - overlayOrigin.y).toInt()) }.clickable(interactionSource = null, indication = null) { onCloseTagSuggestions() })
            val density = androidx.compose.ui.platform.LocalDensity.current
            val suggestionsShape = if (v3) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
            Box(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset((barBottomLeft.x - overlayOrigin.x).toInt(), (barBottomLeft.y - overlayOrigin.y).toInt()) }
                    .width(with(density) { barWidthPx.toDp() })
                    .then(
                        if (v3) Modifier.offset(y = (-1).dp).v3Surface(profileTint).border(1.dp, v3Fill(profileTint))
                        else Modifier.opaqueMaskPanel(backdrop = searchBackdrop, tint = profileTint, shape = suggestionsShape)
                    )
            ) {
                Column(Modifier.fillMaxWidth()) {
                    tagSuggestions.forEachIndexed { index, suggestion ->
                        if (index > 0) HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                        val account = tagSuggestionAccounts[suggestion]
                        if (account != null) {
                            // An account: its picture, name and handle.
                            Row(
                                Modifier.fillMaxWidth().clickable { onTagSuggestionSelected(suggestion) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconPicture(account.did, account.avatarUrl, Modifier.size(28.dp).clip(iconShape(account.did)).background(Color.White.copy(alpha = 0.08f)))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    if (account.displayName.isNotBlank()) Text(
                                        account.displayName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Text(
                                        suggestion, color = DimGray, fontSize = 12.sp,
                                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else Row(
                            Modifier.fillMaxWidth().clickable { onTagSuggestionSelected(suggestion) }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val fact = tagSuggestionFacts[suggestion]
                            Column(Modifier.weight(1f)) {
                                PlainText(suggestion, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                if (fact != null) IdeaNote(fact, 12)
                            }
                            if (fact != null) PlainText(com.mediaviewer.util.DateText.groupedInteger(fact.posts.toLong()), color = DimGray, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        }

        pendingFollowAll?.let { entry ->
            ConfirmPopup(
                title = "Follow All?",
                message = "Follow every account in \"${entry.name}\"?",
                confirmLabel = "Follow All",
                liquidGlass = liquidGlass, tint = profileTint, backdrop = searchBackdrop,
                onConfirm = { pendingFollowAll = null; onListEntryAction(entry) },
                onDismiss = { pendingFollowAll = null },
                preview = entry.avatarUrl,
                destructive = false
            )
        }
    }
}

/**
 * Where one of Search's tabs was left. Opening a post from the results takes
 * the whole Search page off the screen, so the list's own state is kept here:
 * it comes back to the same spot instead of the top. A new search, another
 * sub-tab, or opening the tab afresh starts from the top again.
 */
internal open class SearchPlace {
    var list by mutableStateOf(androidx.compose.foundation.lazy.LazyListState())
        private set
    /** v3: how far the tabs above it were scrolled away. */
    var away = 0f
    fun top() { list = androidx.compose.foundation.lazy.LazyListState(); away = 0f }
}
internal object TaggedSearchPlace : SearchPlace() { var kind = PostKindFilter.ALL }
internal object E621SearchPlace : SearchPlace()
internal object PostsSearchPlace : SearchPlace() { var kind = PostKindFilter.ALL }

/** The post Search is come back to from: the one that was open last, which
 *  goes to its own place in the results. */
internal object SearchReturn {
    /** The one that was tapped. */
    var opened: String? = null
    var from: String? = null
    fun take(): String? = from.also { from = null }
}

/** Brings the post [from] holds into the [list] of [items], once, if it isn't
 *  there to be seen. [view]: where the list is. */
@Composable
private fun ComeBackTo(from: Array<String?>, list: androidx.compose.foundation.lazy.LazyListState, items: List<MediaItem>, view: () -> androidx.compose.ui.geometry.Rect) {
    LaunchedEffect(Unit) {
        val id = from[0] ?: return@LaunchedEffect
        from[0] = null
        androidx.compose.runtime.withFrameNanos { }
        var at = StackFlight.spot(id)
        if (at == null) {
            // (Rows are only made once they're near.)
            val i = items.indexOfFirst { it.id == id }
            val rows = list.layoutInfo.totalItemsCount
            if (i < 0 || rows == 0) return@LaunchedEffect
            list.scrollToItem((i.toLong() * rows / items.size).toInt().coerceIn(0, rows - 1))
            androidx.compose.runtime.withFrameNanos { }
            at = StackFlight.spot(id) ?: return@LaunchedEffect
        }
        val page = view()
        val seen = (minOf(at.bottom, page.bottom) - maxOf(at.top, page.top)).coerceAtLeast(0f)
        // (The one that was tapped is right where it was, unless it's nowhere.)
        if (seen <= 0f || id != SearchReturn.opened && seen < minOf(at.height, page.height) / 2) list.scrollBy(at.center.y - page.center.y)
    }
}

/** The orders Tagged's posts can be in, by their number (UiToggles.taggedSort). */
private val TAGGED_SORTS = listOf(
    "Most liked" to Icons.Filled.Favorite,
    "Most reposted" to Icons.Filled.Repeat,
    "Most saved" to Icons.Filled.Bookmark,
    "Most comments" to Icons.Filled.ChatBubble,
    "Most recently uploaded" to Icons.Filled.Schedule,
    "Oldest first" to Icons.Filled.History
)

@Composable
private fun EmptyResultsText(text: String = "No results") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = DimGray, fontSize = 13.sp)
    }
}

private fun MainViewModel.SearchFilter.label(): String = when (this) {
    MainViewModel.SearchFilter.ALL           -> "All"
    MainViewModel.SearchFilter.ACCOUNTS      -> "People"
    MainViewModel.SearchFilter.POSTS         -> "Posts"
    MainViewModel.SearchFilter.LIKED_TAGS    -> "Tagged"
    MainViewModel.SearchFilter.TITLES        -> "Titles"
    MainViewModel.SearchFilter.FEEDS         -> "Feeds"
    MainViewModel.SearchFilter.STARTER_PACKS -> "Starter Packs"
    MainViewModel.SearchFilter.LIVESTREAMS   -> "Livestreams"
    MainViewModel.SearchFilter.E621          -> "e621"
    MainViewModel.SearchFilter.WEB           -> "Web Browser"
}

/** Posts tab, before a search (supporters): Bluesky's Trending list, titled
 *  like the People tab's "Recent Searches". Tapping a topic searches it. */
@Composable
private fun TrendingSearchesList(
    topics: List<com.mediaviewer.repository.BlueskyRepository.TrendingTopic>,
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onPick: (com.mediaviewer.repository.BlueskyRepository.TrendingTopic) -> Unit
) {
    val tap = rememberHapticTap()
    // Landscape: two rows of five across the whole page, instead of one
    // narrow column down the middle.
    val sideways = rememberLandscape()
    val side = if (sideways) 0.dp else rememberLandscapeSidePadding()
    @Composable
    fun TrendCard(i: Int, cell: Modifier) {
        val topic = topics[i]
        if (com.mediaviewer.util.UiToggles.v3Ui) { SearchRowV3(topic.title, topic.detail, tint, number = "${i + 1}", modifier = cell) { onPick(topic) }; return }
        val shape = RoundedCornerShape(22.dp)
        val m = cell.clip(shape).clickable { tap(); onPick(topic) }
        val row: @Composable () -> Unit = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${i + 1}.", color = shadeText(tint, 0.55f), fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp)
                )
                Column(Modifier.weight(1f)) {
                    Text(topic.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (topic.detail.isNotBlank()) Text(
                        topic.detail, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = if (sideways) 1 else 2, overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.Default.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
            }
        }
        if (liquidGlass) LiquidGlassSurface(m, shape = shape, tint = tint, backdrop = backdrop) { row() }
        else Box(m.background(Color.White.copy(0.06f))) { row() }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SEARCH_EDGE + side, end = SEARCH_EDGE + side, top = searchGap(10.dp), bottom = listEnd(96.dp)),
        verticalArrangement = Arrangement.spacedBy(searchGap(6.dp))
    ) {
        item(key = "trending_header") {
            if (com.mediaviewer.util.UiToggles.v3Ui) SearchHeaderV3("Trending Searches", null, tint, null) else
            Text(
                "Trending Searches", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 4.dp)
            )
        }
        if (sideways) {
            // (One line of detail each, so the cards in a row match.)
            val rows = topics.indices.chunked(5)
            items(rows.size, key = { "trend_row_" + it }) { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows[r].forEach { i -> TrendCard(i, Modifier.weight(1f)) }
                    repeat(5 - rows[r].size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else items(topics.size, key = { "trend_" + it }) { i -> TrendCard(i, Modifier.fillMaxWidth()) }
    }
}

/** Search's Livestreams tab: everyone live (the Hub's own list, the
 *  people followed first), narrowed to [query] as it's typed. Portrait:
 *  one card under another. Landscape: rows of them across the page, as
 *  many across as the Grid Size slider says. */
@Composable
private fun LivestreamsResults(
    all: List<LiveCardSource>, query: String, loading: Boolean, liquidGlass: Boolean,
    onOpenProfile: (AuthorInfo) -> Unit, onLoadMore: () -> Unit
) {
    val shown = remember(all, query) { all.filter { it.matches(query) } }
    // Placeholders until the first look has finished: the tab opens a
    // moment before its load starts, and "No results" shouldn't flash up
    // first. (Already loaded, e.g. by the Hub, it settles straight away.)
    var sawLoading by remember { mutableStateOf(false) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) sawLoading = true
        else if (sawLoading) settled = true
        else { kotlinx.coroutines.delay(400); settled = true }
    }
    val placeholders = shown.isEmpty() && (loading || !settled)
    if (shown.isEmpty() && !placeholders) { EmptyResultsText(); return }
    // v4: two across, touching, 1dp apart, from edge to edge; nothing stands
    // in for them while they're looked up.
    if (com.mediaviewer.util.UiToggles.v4Ui) {
        if (placeholders) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 1.5.dp) }; return }
        val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        val nearEndGrid by remember {
            androidx.compose.runtime.derivedStateOf {
                val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                last >= gridState.layoutInfo.totalItemsCount - 4
            }
        }
        LaunchedEffect(nearEndGrid, all.size) { if (nearEndGrid) onLoadMore() }
        val lanes = if (rememberLandscape()) Landscape.videoCardLanes(rememberLandscapeWidthDp()).coerceAtLeast(2) else 2
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            androidx.compose.foundation.lazy.grid.GridCells.Fixed(lanes), Modifier.fillMaxSize(), state = gridState,
            contentPadding = PaddingValues(bottom = listEnd(96.dp)),
            horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            items(shown.size, key = { shown[it].liveKey() }) { i -> LiveCard(shown[i], liquidGlass, { _, _, _ -> }, onOpenProfile, width = Dp.Unspecified) }
        }
        return
    }
    val columns = if (rememberLandscape()) Landscape.videoCardLanes(rememberLandscapeWidthDp()).coerceAtLeast(2) else 1
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val nearEnd by remember {
        androidx.compose.runtime.derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    // Nearing the end asks for more of the people live elsewhere — keyed on
    // the whole list, so a search keeps looking until something matches.
    LaunchedEffect(nearEnd, all.size) { if (nearEnd) onLoadMore() }
    LazyColumn(
        Modifier.fillMaxSize(), state = listState,
        contentPadding = PaddingValues(start = SEARCH_EDGE, end = SEARCH_EDGE, top = searchGap(8.dp), bottom = listEnd(96.dp)),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (placeholders) landscapeGridRows((0 until columns * 2).toList(), columns, key = { "live_placeholder_$it" }) { _, cell ->
            LiveCardPlaceholder(width = Dp.Unspecified, modifier = cell)
        } else {
            landscapeGridRows(shown, columns, key = { it.liveKey() }) { source, cell ->
                LiveCard(source, liquidGlass, { _, _, _ -> }, onOpenProfile, width = Dp.Unspecified, modifier = cell)
            }
            // More still being looked up: a row of placeholders at the end.
            if (loading) landscapeGridRows((0 until columns).toList(), columns, key = { "live_more_$it" }) { _, cell ->
                LiveCardPlaceholder(width = Dp.Unspecified, modifier = cell)
            }
        }
    }
}

private fun LiveCardSource.liveKey(): String = when (this) {
    is LiveCardSource.Streamplace -> "sp_" + stream.authorDid.ifBlank { stream.uri }
    is LiveCardSource.BlueskyLive -> "gl_" + stream.author.did
}

@Composable
private fun SearchPostCell(item: MediaItem, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    // "I Hate Fun": NSFW-labeled results are blurred here too.
    val blurNsfw = item.nsfwBlurred(LocalHateFunBlurNsfw.current)
    Box(
        Modifier.aspectRatio(1f).clip(androidx.compose.ui.graphics.RectangleShape)
            .then(if (blurNsfw) Modifier.blur(60.dp) else Modifier)
            .clickable(onClick = { tap(); onClick() })
    ) {
        if (item.isEmojiTextshot) {
            Box(Modifier.fillMaxSize().background(OffBlack)) {
                TextshotEmojiImage(item.textshotImageUrl, cornerRadius = 0.dp, modifier = Modifier.fillMaxSize())
            }
        } else if (item.isTextOnly) {
            // The uploader's own color, dimmed, behind their text.
            val authorTint = if (item.author.did.isNotBlank()) rememberAuthorProfileTint(item.author.did, item.author.avatarUrl) else Color.Black
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.lerp(OffBlack, authorTint, 0.35f)).padding(6.dp), contentAlignment = Alignment.Center) {
                Text(item.text, color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        } else {
            AsyncImage(
                model = item.thumbUrl.ifBlank { item.mediaUrl }, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** One account in the People results / Recent Searches: its own compact
 *  glass bubble in that account's profile color — avatar ringed in the
 *  same color, name, handle, a line of their bio, and "Following" when
 *  you follow them. [onRemove] adds a small X (Recent Searches). */
@Composable
private fun AccountResultRow(
    author: AuthorInfo,
    description: String?,
    isFollowing: Boolean,
    liquidGlass: Boolean,
    backdrop: GlassBackdrop?,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
    /** A line for their bio (always there, blank without one, so a grid
     *  of results lines up). Recent Searches has none: just name and handle. */
    bioLine: Boolean = true
) {
    if (com.mediaviewer.util.UiToggles.v3Ui) { SearchAccountV3(author, description, isFollowing, onRemove, onClick); return }
    val tap = rememberHapticTap()
    val color = rememberAuthorProfileTint(author.did, author.avatarUrl)
    val accent = vividAccent(color)
    val shape = RoundedCornerShape(22.dp)
    val m = Modifier.fillMaxWidth().clip(shape).clickable(onClick = { tap(); onClick() })
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.size(44.dp).clip(iconShape(author.did))
                    .border(1.5.dp, wash(accent, 0.85f), iconShape(author.did))
                    .padding(2.dp).clip(insideFrame(iconShape(author.did), 2.dp)).background(Color.White.copy(0.1f))
            ) {
                if (author.avatarUrl != null) {
                    IconPicture(author.did, author.avatarUrl, Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Default.Person, contentDescription = null, tint = DimGray, modifier = Modifier.align(Alignment.Center).size(22.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(author.displayName.ifBlank { author.handle }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@${author.handle}", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // (Always a third line, empty without a bio, so every bubble
                // in the People grid is the same height and the rows line up.)
                if (bioLine) Text(
                    description?.replace('\n', ' ')?.takeIf { it.isNotBlank() } ?: " ",
                    color = Color.White.copy(0.78f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp)
                )
            }
            if (isFollowing) {
                Text(
                    "Following", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(wash(accent, 0.28f))
                        .border(1.dp, wash(accent, 0.7f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            if (onRemove != null) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(sunken(0.3f))
                        .clickable { tap(); onRemove() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Close, contentDescription = "Remove from recent searches", tint = Color.White, modifier = Modifier.size(15.dp)) }
            }
        }
    }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = m, shape = shape, tint = color, backdrop = backdrop) { content() }
    } else {
        Box(m.background(androidx.compose.ui.graphics.lerp(OffBlack, color, 0.18f))) { content() }
    }
}

/**
 * The All tab before a search: the accounts you searched for and opened, as
 * a row of pictures with their names under (like the Hub's Mutuals, a
 * little bigger), then the searches you made — tap one to search it again.
 * Hold a picture, or tap a search's X, to take it off.
 */
private val RECENT_AVATAR_SIZE = 78.dp
private val RECENT_SLOT_WIDTH = 92.dp
/** Search's edge: its search bar's (everything under it starts there too). */
private val SEARCH_EDGE: Dp get() = if (com.mediaviewer.util.UiToggles.v3Ui) 0.dp else 16.dp
/** Between rows: v3's touch each other but for a hairline. */
private fun searchGap(v2: Dp): Dp = if (com.mediaviewer.util.UiToggles.v3Ui) LIST_ROW_GAP else v2

/** A section's title (People, Posts, Recent Searches...) with an optional
 *  "See all" — one look for the results page and the recent-searches page. */
@Composable
private fun SearchSectionHeader(title: String, accent: Color, tap: () -> Unit, sub: String? = null, onAll: (() -> Unit)? = null) {
    if (com.mediaviewer.util.UiToggles.v3Ui) { SearchHeaderV3(title, sub, accent, onAll); return }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        // (The sub takes all the leftover width itself: with a weighted
        // Spacer beside it too, the two split the leftover, the sub's
        // unfilled half is never handed over, and "See all" ends up
        // stranded mid-row — worst on wide (landscape) screens.)
        if (sub != null) Text(
            "  ·  $sub", color = accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        ) else Spacer(Modifier.weight(1f))
        if (onAll != null) Text(
            "See all", color = accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { tap(); onAll() }.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/**
 * The row of accounts under "People" — the one layout both the search
 * results and the recent searches use: a big picture in its color ring, the
 * display name, and the @handle under it. Both lines shrink until the whole
 * text shows (never cut off with "…"). [onLongPress] (recent searches: take
 * it off the list) is optional.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SearchPeopleRow(
    people: List<AuthorInfo>,
    keyPrefix: String,
    tap: () -> Unit,
    onOpen: (AuthorInfo) -> Unit,
    onLongPress: ((AuthorInfo) -> Unit)? = null
) {
    if (com.mediaviewer.util.UiToggles.v3Ui) { SearchPeopleV3(people, onLongPress, onOpen); return }
    com.mediaviewer.ui.compat.LazyRow(
        // (Each picture sits centered in a slot wider than it, so the row is
        // moved left by half the difference: the first picture's edge is the
        // page's, and the gaps stay even.)
        contentPadding = PaddingValues(horizontal = SEARCH_EDGE - (RECENT_SLOT_WIDTH - RECENT_AVATAR_SIZE) / 2),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(people, key = { keyPrefix + it.did }) { author ->
            val ring = vividAccent(rememberAuthorProfileTint(author.did, author.avatarUrl))
            Column(
                Modifier.width(RECENT_SLOT_WIDTH).clip(RoundedCornerShape(14.dp))
                    .combinedClickable(
                        onClick = { tap(); onOpen(author) },
                        onLongClick = if (onLongPress != null) ({ onLongPress(author) }) else null
                    )
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(RECENT_AVATAR_SIZE).clip(iconShape(author.did))
                        .border(2.dp, ring.copy(alpha = 0.9f), iconShape(author.did))
                        .padding(3.dp).clip(insideFrame(iconShape(author.did), 3.dp)).background(Color.White.copy(0.1f))
                ) {
                    if (!author.avatarUrl.isNullOrBlank()) IconPicture(author.did, author.avatarUrl, Modifier.fillMaxSize()) else Icon(Icons.Default.Person, contentDescription = null, tint = DimGray, modifier = Modifier.align(Alignment.Center).size(30.dp))
                }
                Spacer(Modifier.height(5.dp))
                // (People's own words: shrunk to fit, never translated.)
                FitText(
                    author.displayName.ifBlank { author.handle },
                    modifier = Modifier.fillMaxWidth().height(17.dp),
                    maxSize = 13.sp, minSize = 6.sp, singleLine = true, shadow = false
                )
                FitText(
                    "@" + author.handle,
                    modifier = Modifier.fillMaxWidth().height(14.dp),
                    maxSize = 10.5.sp, minSize = 6.sp, color = DimGray, fontWeight = FontWeight.Normal, singleLine = true, shadow = false
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RecentSearchesPage(
    liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onOpen: (AuthorInfo) -> Unit, onSearch: (String) -> Unit
) {
    val context = com.mediaviewer.ui.compat.LocalContext.current
    remember { com.mediaviewer.util.RecentAccountSearches.ensureLoaded(context); true }
    val recents = com.mediaviewer.util.RecentAccountSearches.accounts
    val queries = com.mediaviewer.util.RecentAccountSearches.queries
    if (recents.isEmpty() && queries.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!com.mediaviewer.util.UiToggles.v3Ui) Text("Search posts, accounts, and starter packs", color = DimGray, fontSize = 13.sp)
        }
        return
    }
    val tap = rememberHapticTap()
    // (Landscape: the whole width, exactly like the results — not a narrow
    // centered column — with the searches two across, filling left, then right.)
    val side = 0.dp
    val wide = rememberLandscapeWidthDp() > 0
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = side, end = side, top = searchGap(10.dp), bottom = listEnd(96.dp)),
        verticalArrangement = Arrangement.spacedBy(searchGap(6.dp))
    ) {
        if (recents.isNotEmpty()) {
            item(key = "recent_people_h") { SearchSectionHeader("People", accent = tint, tap = tap) }
            item(key = "recent_people") {
                SearchPeopleRow(
                    recents, keyPrefix = "rp_", tap = tap, onOpen = onOpen,
                    onLongPress = { author ->
                        tap()
                        LocalOverlays.confirm = ConfirmRequest(
                            "Remove from Recent Searches?", author.displayName.ifBlank { "@" + author.handle },
                            "Remove", tint, destructive = false
                        ) { com.mediaviewer.util.RecentAccountSearches.remove(author.did) }
                    }
                )
            }
        }
        if (queries.isNotEmpty()) {
            item(key = "recent_header") { SearchSectionHeader("Recent Searches", accent = tint, tap = tap) }
            val perRow = if (wide) 2 else 1
            items(queries.chunked(perRow), key = { "rq_" + it.first() }) { rowQueries ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = SEARCH_EDGE),
                    horizontalArrangement = Arrangement.spacedBy(searchGap(8.dp))
                ) {
                    rowQueries.forEach { q ->
                        if (com.mediaviewer.util.UiToggles.v3Ui) {
                            SearchRowV3(q, "", tint, icon = Icons.Default.History, modifier = Modifier.weight(1f), onRemove = { com.mediaviewer.util.RecentAccountSearches.removeQuery(q) }) { onSearch(q) }
                            return@forEach
                        }
                        val shape = RoundedCornerShape(20.dp)
                        val m = Modifier.weight(1f).clip(shape).clickable { tap(); onSearch(q) }
                        val row: @Composable () -> Unit = {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(q, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Box(
                                    Modifier.size(30.dp).clip(CircleShape).clickable { tap(); com.mediaviewer.util.RecentAccountSearches.removeQuery(q) },
                                    contentAlignment = Alignment.Center
                                ) { Icon(Icons.Default.Close, contentDescription = "Remove from recent searches", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(15.dp)) }
                            }
                        }
                        if (liquidGlass) LiquidGlassSurface(m, shape = shape, tint = tint, backdrop = backdrop) { row() }
                        else Box(m.background(Color.White.copy(0.06f))) { row() }
                    }
                    // An odd last search keeps its half of the row.
                    if (rowQueries.size < perRow) Spacer(Modifier.weight((perRow - rowQueries.size).toFloat()))
                }
            }
        }
    }
}

/** People tab before any search: "Recent Searches" — accounts you
 *  searched for and opened, newest first (kept on this device). */
@Composable
private fun RecentAccountSearchesList(liquidGlass: Boolean, backdrop: GlassBackdrop?, onOpen: (AuthorInfo) -> Unit) {
    val context = com.mediaviewer.ui.compat.LocalContext.current
    remember { com.mediaviewer.util.RecentAccountSearches.ensureLoaded(context); true }
    val recents = com.mediaviewer.util.RecentAccountSearches.accounts
    if (recents.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!com.mediaviewer.util.UiToggles.v3Ui) Text("Search posts, accounts, and starter packs", color = DimGray, fontSize = 13.sp)
        }
        return
    }
    val side = rememberLandscapeSidePadding()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SEARCH_EDGE + side, end = SEARCH_EDGE + side, top = searchGap(10.dp), bottom = listEnd(96.dp)),
        verticalArrangement = Arrangement.spacedBy(searchGap(6.dp))
    ) {
        item(key = "recent_header") {
            if (com.mediaviewer.util.UiToggles.v3Ui) SearchHeaderV3("Recent Searches", null, Color.White, null) else
            Text(
                "Recent Searches", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 4.dp)
            )
        }
        items(recents, key = { it.did }) { author ->
            AccountResultRow(
                author = author, description = null, isFollowing = false,
                liquidGlass = liquidGlass, backdrop = backdrop,
                onClick = { onOpen(author) },
                onRemove = { com.mediaviewer.util.RecentAccountSearches.remove(author.did) },
                bioLine = false
            )
        }
    }
}

// Roadmap: same rounded-pill treatment as the Hub's FeedChip — a Box/Row
// with a proper pill shape and glass rim, rather than plain Text with a
// small-radius background, so this filter row visually matches the Hub's
// "Feeds" row style the person asked for.
// Item 7: restyled to match the profile pages' own sub-filter chips
// (ProfileSubFilterRow in ProfileOverlay.kt — e.g. the Media tab's All/
// Images/Videos row) instead of the bigger, more prominent tab-style pills
// this used before: smaller corner radius, smaller/tighter text, and a
// lower-alpha tint on the unselected state, so Search reads as visually
// consistent with the rest of the app's filter rows rather than a heavier,
// one-off treatment.
@Composable
private fun FilterChip(label: String, active: Boolean, liquidGlass: Boolean, tint: Color = NeutralGlassTint, backdrop: GlassBackdrop? = null, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    @Composable
    fun ChipLabel() {
        Text(
            label, color = if (active) Color.White else DimGray, fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
    if (liquidGlass) {
        LiquidGlassSurface(
            modifier = Modifier.clickable(onClick = { tap(); onClick() }),
            shape = shape, tint = if (active) tint else tint.copy(alpha = 0.4f), backdrop = backdrop
        ) {
            Box(Modifier.padding(horizontal = 9.dp, vertical = 4.dp)) { ChipLabel() }
        }
    } else {
        Box(
            Modifier.clip(shape).background(if (active) Color.White.copy(0.15f) else Color.White.copy(0.06f))
                .clickable(onClick = { tap(); onClick() }).padding(horizontal = 9.dp, vertical = 4.dp)
        ) { ChipLabel() }
    }
}

/** Matches ProfileOverlay's CloseGlassBubble exactly (30dp glass circle,
 *  Close icon) — that one is private to ProfileOverlay.kt and hard-coded to
 *  "Close profile" content description, so it's mirrored here rather than
 *  reused. */
@Composable
private fun SearchCloseBubble(liquidGlass: Boolean, tint: Color = NeutralGlassTint, backdrop: GlassBackdrop? = null, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = CircleShape
    if (liquidGlass) {
        LiquidGlassSurface(modifier = Modifier.size(30.dp).clickable(onClick = { tap(); onClick() }), shape = shape, tint = tint, backdrop = backdrop) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    } else {
        Box(Modifier.size(30.dp).clip(shape).background(Color.White.copy(0.14f)).clickable(onClick = { tap(); onClick() }), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun BasicTextFieldWithPlaceholder(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    size: Float = 13f,
    onSearch: () -> Unit
) {
    val typed = size
    var boxWidth by remember { mutableStateOf(0) }
    Box(Modifier.fillMaxWidth().onSizeChanged { boxWidth = it.width }) {
        val themeFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily
        val fieldStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = typed.sp).let { if (it.fontFamily == null) it.copy(fontFamily = themeFamily) else it }
        BasicTextField(
            value = value, onValueChange = onValueChange,
            singleLine = true,
            textStyle = fieldStyle,
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
        )
        if (value.isEmpty()) {
            // One line always: when the field gets squished (the side list
            // dragged narrow), the word shrinks to fit instead of wrapping.
            var size by remember(placeholder, boxWidth) { mutableStateOf(typed) }
            Text(
                placeholder, color = DimGray, fontSize = size.sp,
                maxLines = 1, softWrap = false,
                onTextLayout = { if (it.didOverflowWidth && size > 6f) size = (size - 0.5f).coerceAtLeast(6f) }
            )
        }
    }
}


/**
 * Search › All: a little of everything the query finds, one section each —
 * People (a row of pictures to swipe through), Posts and Tagged (rows of
 * thumbnails; Tagged searches the tags the query most likely means), then
 * Feeds and Starter Packs (their first few rows). Each section's "See all"
 * opens its own tab, already filled in. Sections with nothing are left out.
 */
@Composable
private fun SearchAllResults(
    state: MainViewModel.SearchState, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    savedFeedUris: Set<String>,
    onOpenAccount: (AuthorInfo) -> Unit,
    onOpenPost: (MediaItem) -> Unit,
    onOpenTaggedPost: (MediaItem) -> Unit = {},
    onOpenE621Post: (MediaItem) -> Unit = {},
    onSeeAll: (MainViewModel.SearchFilter) -> Unit,
    onOpenTitle: (com.mediaviewer.network.AppView.Title) -> Unit = {},
    /** Who's live that the words find (v4). */
    live: List<LiveCardSource> = emptyList(),
    onOpenTag: (String) -> Unit,
    onOpenFeed: (com.mediaviewer.model.ProfileListEntry) -> Unit,
    onFeedAction: (com.mediaviewer.model.ProfileListEntry) -> Unit,
    onOpenListEntry: (com.mediaviewer.model.ProfileListEntry) -> Unit
) {
    val tap = rememberHapticTap()
    // (Landscape: the whole width, like the Hub — not a narrow column.)
    val side = 0.dp
    val wide = rememberLandscapeWidthDp() > 0
    val nothing = state.accounts.isEmpty() && state.posts.isEmpty() && state.allTagged.isEmpty() && state.e621.isEmpty() &&
        state.feeds.isEmpty() && state.starterPacks.isEmpty() && state.titles.isEmpty() && live.isEmpty()
    if (nothing) { EmptyResultsText(); return }
    val accent = if (com.mediaviewer.util.UiToggles.v3Ui) tint else shade(tint, Color.White, 0.5f)

    @Composable
    fun Header(title: String, sub: String? = null, onAll: (() -> Unit)?) = SearchSectionHeader(title, accent, tap, sub, onAll)

    @Composable
    fun Thumbs(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
        val size = if (wide) 150.dp else 112.dp
        com.mediaviewer.ui.compat.LazyRow(
            contentPadding = PaddingValues(horizontal = postGap(SEARCH_EDGE)),
            horizontalArrangement = Arrangement.spacedBy(postGap(8.dp))
        ) {
            // (Keyed by place too: two posts can share one picture, and so an id.)
            items(items.size, key = { "all_thumb_${it}_" + items[it].id }) { i ->
                val item = items[i]
                val shape = RoundedCornerShape(postGap(14.dp))
                val itemTint = if (item.isTextOnly) rememberAuthorProfileTint(item.author.did, item.author.avatarUrl) else tint
                Box(
                    Modifier.size(width = size, height = size * 1.25f).clip(shape)
                        .then(if (item.isTextOnly) Modifier.textPostFill(itemTint, shape) else Modifier.background(Color.White.copy(alpha = 0.06f)))
                        .clickable { tap(); onOpen(item) }
                ) {
                    val thumb = item.thumbUrl.ifBlank { item.mediaUrl }
                    if (!item.isTextOnly && thumb.isNotBlank()) {
                        coil3.compose.AsyncImage(
                            model = thumb, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (item.isVideo) Icon(
                            Icons.Default.PlayArrow, contentDescription = null, tint = Color.White,
                            modifier = Modifier.align(Alignment.Center).size(26.dp)
                        )
                    } else {
                        DmMessageText(
                            item.text, item.facets, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 16.sp,
                            maxLines = 7, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = side, end = side, top = 2.dp, bottom = listEnd(96.dp))) {
        if (state.accounts.isNotEmpty()) {
            item(key = "all_people_h") { Header("People", onAll = { onSeeAll(MainViewModel.SearchFilter.ACCOUNTS) }) }
            item(key = "all_people") {
                SearchPeopleRow(
                    state.accounts.take(20).map { it.author }, keyPrefix = "all_person_", tap = tap, onOpen = onOpenAccount
                )
            }
        }
        if (state.posts.isNotEmpty()) {
            item(key = "all_posts_h") { Header("Posts", onAll = { onSeeAll(MainViewModel.SearchFilter.POSTS) }) }
            item(key = "all_posts") { Thumbs(state.posts.distinctBy { it.postUri.ifBlank { it.id } }.take(20), onOpenPost) }
        }
        val tag = state.allTag
        if (tag != null && state.allTagged.isNotEmpty()) {
            item(key = "all_tagged_h") { Header("Tagged", sub = tag, onAll = { onOpenTag(tag) }) }
            item(key = "all_tagged") { Thumbs(state.allTagged.distinctBy { it.postUri.ifBlank { it.id } }) { onOpenTaggedPost(it) } }
        }
        if (state.e621.isNotEmpty()) {
            item(key = "all_e621_h") { Header("e621", onAll = { onSeeAll(MainViewModel.SearchFilter.E621) }) }
            item(key = "all_e621") { Thumbs(state.e621.take(20), onOpenE621Post) }
        }
        // (The last of the rows that scroll sideways: titles, as the Titles tab has them.)
        if (state.titles.isNotEmpty()) {
            item(key = "all_titles_h") { Header("Titles", onAll = { onSeeAll(MainViewModel.SearchFilter.TITLES) }) }
            item(key = "all_titles") {
                val titles = state.titles.take(20)
                com.mediaviewer.ui.compat.LazyRow(
                    contentPadding = PaddingValues(horizontal = postGap(SEARCH_EDGE)),
                    horizontalArrangement = Arrangement.spacedBy(postGap(8.dp))
                ) {
                    items(titles.size, key = { "all_title_" + titles[it].id }) { i ->
                        Box(Modifier.width(if (wide) 150.dp else 112.dp)) { TitleTile(titles[i], tint) { onOpenTitle(titles[i]) } }
                    }
                }
            }
        }
        // (Who's live, as the Livestreams tab has them: the last row before the lists.)
        if (live.isNotEmpty()) {
            item(key = "all_live_h") { Header("Livestreams", onAll = { onSeeAll(MainViewModel.SearchFilter.LIVESTREAMS) }) }
            item(key = "all_live") {
                com.mediaviewer.ui.compat.LazyRow(
                    contentPadding = PaddingValues(horizontal = postGap(SEARCH_EDGE)),
                    horizontalArrangement = Arrangement.spacedBy(postGap(8.dp))
                ) {
                    items(live.size, key = { "all_live_" + live[it].liveKey() }) { i ->
                        Box(Modifier.width(if (wide) 260.dp else 200.dp)) { LiveCard(live[i], liquidGlass, { _, _, _ -> }, onOpenAccount, width = Dp.Unspecified) }
                    }
                }
            }
        }
        @Composable
        fun FeedsBlock() {
            Header("Feeds", onAll = if (state.feeds.size > 3) ({ onSeeAll(MainViewModel.SearchFilter.FEEDS) }) else null)
            state.feeds.distinctBy { it.uri }.take(3).forEach { feed ->
                androidx.compose.runtime.key(feed.uri) {
                    val entry = remember(feed) {
                        com.mediaviewer.model.ProfileListEntry(
                            kind = com.mediaviewer.model.ProfileListKind.FEED, uri = feed.uri,
                            name = feed.displayName.ifBlank { "Feed" },
                            description = listOfNotNull(
                                feed.creatorHandle.takeIf { it.isNotBlank() }?.let { "by @$it" },
                                feed.description?.takeIf { it.isNotBlank() }
                            ).joinToString(" · ").ifBlank { null },
                            avatarUrl = feed.avatarUrl
                        )
                    }
                    val saved = feed.uri in savedFeedUris
                    ProfileListRow(
                        entry = entry, liquidGlass = liquidGlass, tint = tint,
                        label = if (saved) "Added" else "Add", busy = false, done = saved,
                        onOpen = { onOpenFeed(entry) }, onAction = { onFeedAction(entry) }
                    )
                }
            }
        }
        @Composable
        fun PacksBlock() {
            Header("Starter Packs", onAll = if (state.starterPacks.size > 3) ({ onSeeAll(MainViewModel.SearchFilter.STARTER_PACKS) }) else null)
            state.starterPacks.distinctBy { it.uri }.take(3).forEach { pack ->
                androidx.compose.runtime.key(pack.uri) {
                    val entry = remember(pack) {
                        com.mediaviewer.model.ProfileListEntry(
                            kind = com.mediaviewer.model.ProfileListKind.STARTER_PACK, uri = pack.uri,
                            name = pack.name.ifBlank { "Starter Pack" },
                            description = listOfNotNull("by @${pack.creator.handle}", "${pack.joinedCount} joined").joinToString(" · "),
                            avatarUrl = pack.creator.avatarUrl, listUri = pack.listUri
                        )
                    }
                    ProfileListRow(
                        entry = entry, liquidGlass = liquidGlass, tint = tint,
                        label = "Open", busy = false, done = pack.listUri == null,
                        onOpen = if (pack.listUri != null) ({ onOpenListEntry(entry) }) else null,
                        onAction = { if (pack.listUri != null) onOpenListEntry(entry) }
                    )
                }
            }
        }
        val hasFeeds = state.feeds.isNotEmpty()
        val hasPacks = state.starterPacks.isNotEmpty()
        if (wide && hasFeeds && hasPacks) {
            // Landscape: feeds and starter packs side by side.
            item(key = "all_feeds_packs") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(searchGap(8.dp))) {
                    Column(Modifier.weight(1f)) { FeedsBlock() }
                    Column(Modifier.weight(1f)) { PacksBlock() }
                }
            }
        } else {
            if (hasFeeds) item(key = "all_feeds") { Column { FeedsBlock() } }
            if (hasPacks) item(key = "all_packs") { Column { PacksBlock() } }
        }
    }
}
