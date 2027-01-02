package com.mediaviewer.viewmodel

import com.mediaviewer.ui.compat.coilContext
import com.mediaviewer.platform.Log
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.sharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediaviewer.model.*
import com.mediaviewer.repository.BlueskyRepository
import com.mediaviewer.repository.E621Repository
import com.mediaviewer.repository.RockskyRepository
import com.mediaviewer.repository.StreamplaceRepository
import com.mediaviewer.repository.WikipediaRepository
import com.mediaviewer.ui.PostKindFilter
import com.mediaviewer.ui.profileParent
import com.mediaviewer.ui.matchesBits
import com.mediaviewer.ui.ReviewKindFilter
import com.mediaviewer.ui.matches
import com.mediaviewer.ui.matchesReview
import com.mediaviewer.ui.matchesBacklog
import com.mediaviewer.tagging.TagSuggestionProvider
import com.mediaviewer.tagging.TaggerState
import com.mediaviewer.tagging.TagDatasetInfo
import com.mediaviewer.tagging.TagExportedPost
import com.mediaviewer.platform.AppPlatform
import com.mediaviewer.platform.FontImport
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.util.PreferencesManager
import com.mediaviewer.util.StoredBskyAccount
import com.mediaviewer.worker.urlToDownloadInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The app's state and actions — shared by Android and iOS. Everything the
 * operating system has to do (haptics, toasts, downloads, file pickers, AI
 * tagging, widgets…) goes through [platform]; on Android that's
 * AndroidAppPlatform, i.e. the same code this class used to run through its
 * Application context.
 */
class MainViewModel(
    platformFactory: (BlueskyRepository, E621Repository) -> AppPlatform
) : ViewModel() {

    private val bskyRepo  = BlueskyRepository()
    /** The Communities page (Colibri): see CommunitiesController. */
    val communities by lazy {
        CommunitiesController(
            com.mediaviewer.repository.ColibriRepository(bskyRepo), viewModelScope,
            token = { bskyToken }, did = { _bskyDid.value }, refresh = { refreshBskyTokenIfPossible() },
            onScreen = { awaitForeground() }
        ).also { it.openDms = ::openDmInbox }
    }
    private val e621Repo  = E621Repository()
    private val appView by lazy { com.mediaviewer.network.AppView() }
    private val platform: AppPlatform = platformFactory(bskyRepo, e621Repo)
    private val prefs     = PreferencesManager(platform.context)
    private val streamplaceRepo = StreamplaceRepository()
    private val taggingRepo = platform.tagging
    // Item 16: Rocksky music-scrobbling integration.
    private val rockskyRepo = RockskyRepository()

    /** False on platforms without on-device AI tagging (iOS for now) —
     *  the UI hides the feature there. */
    val taggingSupported: Boolean get() = taggingRepo.isSupported

    // Item 8: shared haptic tap, callable from anywhere in the ViewModel
    // (opening a profile, sending a message/comment/post, running a search).
    private fun tapHaptic() = platform.haptic()

    // ── Session ───────────────────────────────────────────────────────────────
    private val _bskyLoggedIn = MutableStateFlow(false)
    val bskyLoggedIn: StateFlow<Boolean> = _bskyLoggedIn

    private val _e621LoggedIn = MutableStateFlow(false)
    val e621LoggedIn: StateFlow<Boolean> = _e621LoggedIn

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage

    private var bskyToken        = ""
    private var bskyRefreshToken = ""
    private val _bskyDid = MutableStateFlow("")
    val bskyDid: StateFlow<String> = _bskyDid
    var bskyHandle               = ""
    var e621Username             = ""
    var e621ApiKey               = ""

    // ── Settings ──────────────────────────────────────────────────────────────
    private val _reducedAnimations = MutableStateFlow(false)
    val reducedAnimations: StateFlow<Boolean> = _reducedAnimations

    // Item (this session): profile row layout toggle — false (default) uses
    // the new single-row icon layout, true swaps back to the classic
    // two-row text-label layout.
    private val _classicProfileTabRow = MutableStateFlow(false)
    val classicProfileTabRow: StateFlow<Boolean> = _classicProfileTabRow

    fun setClassicProfileTabRow(enabled: Boolean) {
        _classicProfileTabRow.value = enabled
        viewModelScope.launch { prefs.setClassicProfileTabRow(enabled) }
    }

    // Fix (per feedback): "Rounded grid tiles" setting — false (default)
    // renders flat square tiles with no outline in the profile square grid.
    private val _squareGridRounded = MutableStateFlow(false)
    val squareGridRounded: StateFlow<Boolean> = _squareGridRounded

    fun setSquareGridRounded(enabled: Boolean) {
        _squareGridRounded.value = enabled
        viewModelScope.launch { prefs.setSquareGridRounded(enabled) }
    }

    // Feature request #7: experimental 3-wide variant of the Pinterest-style
    // masonry (Posts tab's All/Images filters). Default (false) stays 2.
    private val _pinterestThreeColumns = MutableStateFlow(false)
    val pinterestThreeColumns: StateFlow<Boolean> = _pinterestThreeColumns
    fun setPinterestThreeColumns(enabled: Boolean) {
        _pinterestThreeColumns.value = enabled
        viewModelScope.launch { prefs.setPinterestThreeColumns(enabled) }
    }

    // Feature request #8: "I hate fun" — blur Bluesky-labeled sexual/adult
    // posts behind a tap-to-reveal cover instead of hiding them outright.
    private val _hateFunBlurNsfw = MutableStateFlow(false)
    val hateFunBlurNsfw: StateFlow<Boolean> = _hateFunBlurNsfw
    fun setHateFunBlurNsfw(enabled: Boolean) {
        _hateFunBlurNsfw.value = enabled
        viewModelScope.launch { prefs.setHateFunBlurNsfw(enabled) }
    }

    private val _combineListsAndPacks = MutableStateFlow(false)
    val combineListsAndPacks: StateFlow<Boolean> = _combineListsAndPacks

    // Big Update #1 / #9: "Liquid Glass" theme toggle — on by default
    private val _liquidGlass = MutableStateFlow(true)
    val liquidGlass: StateFlow<Boolean> = _liquidGlass

    fun setLiquidGlass(enabled: Boolean) {
        _liquidGlass.value = enabled
        viewModelScope.launch { prefs.setLiquidGlass(enabled) }
    }

    // Item 26: 0f..1f dial on top of the on/off toggle above — 1f is the
    // current full blur/magnify look, 0f is flat and fully transparent.
    private val _liquidGlassIntensity = MutableStateFlow(1f)
    val liquidGlassIntensity: StateFlow<Float> = _liquidGlassIntensity

    fun setLiquidGlassIntensity(intensity: Float) {
        _liquidGlassIntensity.value = intensity.coerceIn(0f, 1f)
        viewModelScope.launch { prefs.setLiquidGlassIntensity(intensity) }
    }

    // Bug fix: independent rim/outline strength dial, split out from the
    // background dial above — 1f is the current full strongly-tinted rim,
    // 0f is no rim at all.
    private val _glassRimIntensity = MutableStateFlow(1f)
    val glassRimIntensity: StateFlow<Float> = _glassRimIntensity

    fun setGlassRimIntensity(intensity: Float) {
        _glassRimIntensity.value = intensity.coerceIn(0f, 1f)
        viewModelScope.launch { prefs.setGlassRimIntensity(intensity) }
    }

    // Item 7: see glassRimVibrantSecondary's doc comment on the
    // PreferencesManager flow this mirrors.
    private val _glassRimVibrantSecondary = MutableStateFlow(true)
    val glassRimVibrantSecondary: StateFlow<Boolean> = _glassRimVibrantSecondary

    fun setGlassRimVibrantSecondary(enabled: Boolean) {
        _glassRimVibrantSecondary.value = enabled
        viewModelScope.launch { prefs.setGlassRimVibrantSecondary(enabled) }
    }

    // Item 2: whether the "Add To" popup should open automatically right after
    // following someone. Defaulted off — the user opts in from Settings.
    private val _autoAddToOnFollow = MutableStateFlow(false)
    val autoAddToOnFollow: StateFlow<Boolean> = _autoAddToOnFollow

    fun setAutoAddToOnFollow(enabled: Boolean) {
        _autoAddToOnFollow.value = enabled
        viewModelScope.launch { prefs.setAutoAddToOnFollow(enabled) }
    }

    // Settings Update: universally hides text-only posts (no image/video) across every feed.
    private val _hideTextOnlyPosts = MutableStateFlow(false)
    val hideTextOnlyPosts: StateFlow<Boolean> = _hideTextOnlyPosts

    fun setHideTextOnlyPosts(enabled: Boolean) {
        _hideTextOnlyPosts.value = enabled
        viewModelScope.launch { prefs.setHideTextOnlyPosts(enabled) }
    }

    // Phase 4 — on-device translation toggle + preferred target language.
    private val _translationEnabled = MutableStateFlow(false)
    val translationEnabled: StateFlow<Boolean> = _translationEnabled

    private val _translationTargetLang = MutableStateFlow(com.mediaviewer.platform.defaultLanguageCode().ifBlank { "en" })
    val translationTargetLang: StateFlow<String> = _translationTargetLang

    fun setTranslationEnabled(enabled: Boolean) {
        _translationEnabled.value = enabled
        viewModelScope.launch { prefs.setTranslateEnabled(enabled) }
    }

    fun setTranslationTargetLang(languageTag: String) {
        _translationTargetLang.value = languageTag
        viewModelScope.launch { prefs.setTranslateTargetLang(languageTag) }
    }

    // Phase 4 — custom app-wide font pack: absolute path to the font file
    // copied onto internal storage, plus its original filename for display.
    private val _customFontPath = MutableStateFlow<String?>(null)
    val customFontPath: StateFlow<String?> = _customFontPath

    private val _customFontName = MutableStateFlow<String?>(null)
    val customFontName: StateFlow<String?> = _customFontName

    /** Copies the picked font file's bytes into internal storage (so it
     *  survives the transient permission a content:// Uri grants) and points
     *  the app-wide Typography at it. Only .ttf/.otf/.ttc are accepted —
     *  anything else fails loudly via the normal error snackbar rather than
     *  silently producing a FontFamily that crashes the first time Compose
     *  actually tries to lay out text with it. */
    fun setCustomFontFromUri(uri: com.mediaviewer.platform.PlatformUri) {
        viewModelScope.launch(ioDispatcher) {
            try {
                val oldPath = _customFontPath.value
                when (val result = platform.importCustomFont(uri)) {
                    is FontImport.Error -> {
                        _errorMessage.value = result.message
                        return@launch
                    }
                    is FontImport.Success -> {
                        prefs.setCustomFontPath(result.path)
                        prefs.setCustomFontName(result.displayName)
                        _customFontPath.value = result.path
                        _customFontName.value = result.displayName
                        // Clean up the previous font file now that the new one is active.
                        oldPath?.let { platform.deleteFile(it) }
                    }
                }
            } catch (e: Exception) {
                _errorMessage.value = "Couldn't load that font file: ${e.message}"
            }
        }
    }

    fun resetCustomFont() {
        viewModelScope.launch {
            _customFontPath.value?.let { path -> platform.deleteFile(path) }
            prefs.setCustomFontPath(null)
            prefs.setCustomFontName(null)
            _customFontPath.value = null
            _customFontName.value = null
        }
    }

    private val _downloadOnLike = MutableStateFlow(false)
    val downloadOnLike: StateFlow<Boolean> = _downloadOnLike

    private val _downloadProgress = MutableStateFlow<DownloadProgress?>(null)
    val downloadProgress: StateFlow<DownloadProgress?> = _downloadProgress

    @kotlin.concurrent.Volatile private var cancelDownloadFlag = false

    // ── App Mode / Screen ─────────────────────────────────────────────────────
    private val _appMode     = MutableStateFlow(AppMode.BLUESKY)
    val appMode: StateFlow<AppMode> = _appMode

    private val _screenState = MutableStateFlow(ScreenState.SETTINGS)
    val screenState: StateFlow<ScreenState> = _screenState
    // Feature (this session): the Hub's "Return to Feed" button reads "Open
    // Feed" the very first time it's shown (the app now opens straight on
    // the Hub, per feedback, instead of auto-jumping into the feed — see
    // this session's init{} change), then switches to "Return to Feed"
    // once the person has actually been to the feed at least once, exactly
    // matching what tapping it will do at that point. Session-only by
    // design (not persisted) — every fresh app launch opens on the Hub
    // again, so "Open Feed" is the right label again too.
    private val _hasVisitedFeed = MutableStateFlow(false)
    val hasVisitedFeed: StateFlow<Boolean> = _hasVisitedFeed

    /** Grid or timeline — whichever the person was last in (updated by the
     *  screenState collector in init). Feeds open in the grid, so that's
     *  also where a first "Open Feed" goes. */
    private var lastFeedView = ScreenState.GRID

    /** The Hub's Return to Feed: back to the grid or the timeline, whichever
     *  the person was last using. */
    fun returnToFeed() = setScreen(lastFeedView)

    // Track swipe direction for animations (1=next/down, -1=prev/up, 0=other)
    private val _navDirection = MutableStateFlow(0)
    val navDirection: StateFlow<Int> = _navDirection

    // ── List picker (shown after following someone) ───────────────────────────
    private val _listPickerTargetDid = MutableStateFlow<String?>(null)
    val listPickerTargetDid: StateFlow<String?> = _listPickerTargetDid

    private val _userLists = MutableStateFlow<List<BskyList>>(emptyList())
    val userLists: StateFlow<List<BskyList>> = _userLists

    private val _userStarterPacks = MutableStateFlow<List<BskyStarterPackView>>(emptyList())
    val userStarterPacks: StateFlow<List<BskyStarterPackView>> = _userStarterPacks

    private val _userListsLoading = MutableStateFlow(false)
    val userListsLoading: StateFlow<Boolean> = _userListsLoading

    /** "LISTS" or "STARTER_PACKS" — persisted so the picker reopens on the last used tab */
    private val _lastPickerTab = MutableStateFlow(com.mediaviewer.util.ListRecency.lastTab ?: "LISTS")
    val lastPickerTab: StateFlow<String> = _lastPickerTab

    fun setPickerTab(tab: String) {
        _lastPickerTab.value = tab
        com.mediaviewer.util.ListRecency.lastTab = tab
        viewModelScope.launch { prefs.setLastPickerTab(tab) }
    }

    // ── Feed ──────────────────────────────────────────────────────────────────
    private val _mediaItems = MutableStateFlow<List<MediaItem>>(emptyList())
    val mediaItems: StateFlow<List<MediaItem>> = _mediaItems

    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex

    private var feedCursor: String?  = null
    // Set by whoever starts a page load *before* it launches (not inside
    // the launched coroutine): two quick "load more" calls used to both see
    // it false and fetch the same page twice, doubling posts.
    @kotlin.concurrent.Volatile private var isLoadingMore = false
    @kotlin.concurrent.Volatile private var e621LoadingMore = false

    // ── Sort, on a feed you made (your profile's or the homescreen's) ──
    /** Which one is picked (see FeedOrder), and the feed's own. */
    private val _feedSort = MutableStateFlow(4)
    val feedSort: StateFlow<Int> = _feedSort
    private var feedSortOwn = 4
    /** While all of it is being listed: how many posts so far. */
    private val _feedSortProgress = MutableStateFlow<Int?>(null)
    val feedSortProgress: StateFlow<Int?> = _feedSortProgress
    private var feedSortJob: Job? = null

    /** The open feed, sorted: every post in it ([order]), and how many of those
     *  are on the page ([taken]). [before]: how it was, for its own order. */
    private class FeedSorted(val feed: com.mediaviewer.util.LocalFeed, val before: List<MediaItem>, val beforeCursor: String?) {
        var order: List<String> = emptyList()
        var taken = 0
    }
    private var feedSorted: FeedSorted? = null

    /** Another page: it starts in [feed]'s own order. */
    private fun startFeedSort(feed: com.mediaviewer.util.LocalFeed?) {
        feedSortJob?.cancel()
        feedSorted = null
        _feedSortProgress.value = null
        feedSortOwn = com.mediaviewer.util.FeedOrder.of(feed?.sort)
        _feedSort.value = feedSortOwn
    }

    private fun openBuiltFeed(): com.mediaviewer.util.LocalFeed? =
        (homeRowExploreKey?.let { feedRowSpecs[it] } ?: com.mediaviewer.util.LocalData.localFeed(_selectedFeedUri.value))?.takeIf { com.mediaviewer.util.FeedOrder.sortable(it) }
    fun feedSortable(): Boolean = openBuiltFeed() != null

    /** v3: the Profile Stack that's open, as it is now. */
    fun openPeople(): com.mediaviewer.ui.OpenPeople? {
        if (!com.mediaviewer.util.UiToggles.v3Ui) return null
        val key = homeRowExploreKey
        if (key == null) {
            if (_authorFeedState.value != null) return null
            val feed = com.mediaviewer.util.LocalData.localFeed(_selectedFeedUri.value)?.takeIf { it.isProfiles } ?: return null
            return com.mediaviewer.ui.OpenPeople(feed) { com.mediaviewer.util.LocalData.saveLocalFeed(it) }
        }
        val opened = feedRowSpecs[key]?.takeIf { it.isProfiles } ?: return null
        val did = key.removePrefix("home:").removeSuffix(":" + opened.id)
        val mine = did == _bskyDid.value
        val now = com.mediaviewer.util.ProfileHome.byAccount[did]?.firstOrNull { it.id == opened.id }
            ?: (if (mine) com.mediaviewer.util.LocalData.hiddenStacks.firstOrNull { it.id == opened.id }?.feed else null)
        return com.mediaviewer.ui.OpenPeople(now?.takeIf { it.isProfiles } ?: opened, if (mine) ({ com.mediaviewer.util.ProfileHome.save(it) }) else null)
    }

    suspend fun readPeople(dids: List<String>): List<AuthorInfo>? = withContext(ioDispatcher) {
        if (!_bskyLoggedIn.value) return@withContext null
        var found = bskyRepo.getAuthorInfos(bskyToken, dids)
        // (Nobody at all: more likely it couldn't be asked.)
        if (found.isEmpty() && refreshBskyTokenIfPossible()) found = bskyRepo.getAuthorInfos(bskyToken, dids)
        found.values.toList().takeIf { it.isNotEmpty() }?.also { saveStacksSoon() }
    }

    fun readPeopleAgain(feed: com.mediaviewer.util.LocalFeed) { viewModelScope.launch { com.mediaviewer.util.People.load(feed.people, again = true) } }

    fun setFeedSort(sort: Int) {
        if (sort == _feedSort.value) return
        val key = homeRowExploreKey
        val feed = openBuiltFeed() ?: return
        feedSortJob?.cancel()
        _feedSort.value = sort
        val was = feedSorted
        if (sort == feedSortOwn) { backToOwnOrder(); return }
        val sorted = FeedSorted(feed, was?.before.orEmpty(), was?.beforeCursor)
        _feedSortProgress.value = 0
        feedSortJob = viewModelScope.launch {
            // (A page that's still on its way belongs to the feed's own order.)
            var waited = 0
            while (was == null && key == null && isLoadingMore && waited++ < 200) delay(100)
            val base = if (was != null) sorted else FeedSorted(feed, _mediaItems.value, feedCursor)
            // (From here on the feed's own pages wait: see loadMore.)
            feedSorted = base
            val order = try { withContext(ioDispatcher) { wholeFeed(feed, sort) } } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
            _feedSortProgress.value = null
            if (order == null) {
                _errorMessage.value = "Couldn't sort this feed"
                _feedSort.value = feedSortOwn
                backToOwnOrder()
                return@launch
            }
            base.order = order
            base.taken = 0
            moreSorted(base, first = true)
        }
    }

    private fun backToOwnOrder() {
        _feedSortProgress.value = null
        val was = feedSorted ?: return
        feedSorted = null
        isLoadingMore = false
        _currentIndex.value = 0
        val key = homeRowExploreKey
        if (key != null) _mediaItems.value = _hubLists.value[key]?.posts ?: was.before
        else { _mediaItems.value = was.before; feedCursor = was.beforeCursor }
    }

    /** The next posts of [sorted], read in full. */
    private suspend fun moreSorted(sorted: FeedSorted, first: Boolean = false) {
        val have = if (first) HashSet() else _mediaItems.value.mapTo(HashSet()) { it.id }
        val out = ArrayList<MediaItem>()
        // (Some may be of a kind it doesn't show, or hidden.)
        while (out.isEmpty() && sorted.taken < sorted.order.size) {
            val uris = sorted.order.subList(sorted.taken, minOf(sorted.order.size, sorted.taken + 50)).toList()
            val posts = withContext(ioDispatcher) {
                var read = bskyRepo.getPostsByUris(bskyToken, uris, orFail = true)
                if (read.isFailure && refreshBskyTokenIfPossible()) read = bskyRepo.getPostsByUris(bskyToken, uris, orFail = true)
                read.getOrNull()
            }
            if (feedSorted !== sorted) return
            if (posts == null) { _errorMessage.value = "Couldn't load more posts"; break }
            sorted.taken += uris.size
            val place = uris.withIndex().associate { (i, u) -> u to i }
            out += filterHidden(posts).filter { sorted.feed.keeps(it) && have.add(it.id) }.sortedBy { place[it.postUri] ?: Int.MAX_VALUE }
        }
        if (first) { _currentIndex.value = 0; _mediaItems.value = out } else if (out.isNotEmpty()) _mediaItems.value = appendNew(_mediaItems.value, out)
    }

    /** Every post in [feed], in [sort]'s order. Null: not all of it could be read. */
    private suspend fun wholeFeed(feed: com.mediaviewer.util.LocalFeed, sort: Int): List<String>? {
        val now = com.mediaviewer.platform.currentTimeMillis()
        val uris = LinkedHashSet<String>()
        val counts = HashMap<String, Int>()
        for (src in com.mediaviewer.util.FeedQuery.apart(feed.sources)) {
            when (src.kind) {
                "tag" -> {
                    val search = cloudSearch(src.value) ?: continue
                    uris += everyTagged(search.tags, search.not, search.by) { _feedSortProgress.value = uris.size + it }
                        ?.filter { u -> search.notBy.none { com.mediaviewer.tagging.TagAliases.isPostBy(u, it) } } ?: return null
                }
                "account", com.mediaviewer.util.FeedQuery.ACCOUNT_BUT -> {
                    val without = if (src.kind == "account") emptySet() else src.label.split(' ').mapNotNull { com.mediaviewer.util.TagCloud.clean(it) }.distinct().joinToString("|")
                        .let { any -> if (any.isEmpty()) emptySet() else everyTagged(listOf(any), emptyList(), src.value) {}?.toSet() ?: return null }
                    val posts = everyPostOf(src.value) { _feedSortProgress.value = uris.size + it } ?: return null
                    for (post in posts) if (post.uri !in without) {
                        uris += post.uri
                        counts[post.uri] = when (sort) { 0 -> post.likes; 1 -> post.reposts; 2 -> post.saves; else -> post.replies }
                    }
                }
                else -> uris += feedSourceUris(src)
            }
            _feedSortProgress.value = uris.size
        }
        if (sort in 0..3) {
            com.mediaviewer.util.TaggedStats.init(platform.context)
            // Tags don't say how liked a post is: Bluesky does, 25 posts at a time. (Kept, and asked again after a day.)
            fun left() = uris.filter { u -> u !in counts && com.mediaviewer.util.TaggedStats.get(u).let { it == null || now - it.fetchedMs > 86_400_000L } }
            var tries = 0
            while (true) {
                val missing = left()
                if (missing.isEmpty()) break
                for (some in missing.chunked(600)) com.mediaviewer.util.TaggedStats.putAll(bskyRepo.getPostStats(bskyToken, some))
                if (left().isEmpty()) break
                if (++tries > 5) return null
                if (tries == 1) refreshBskyTokenIfPossible()
                delay(5_000L * tries)
            }
            com.mediaviewer.util.TaggedStats.save()
        }
        val there = uris.filter { com.mediaviewer.util.TaggedStats.get(it)?.gone != true }
        return com.mediaviewer.util.FeedOrder.order(there, sort) { u ->
            counts[u] ?: com.mediaviewer.util.TaggedStats.get(u)?.let { when (sort) { 0 -> it.likes; 1 -> it.reposts; 2 -> it.saves; else -> it.replies } } ?: 0
        }
    }

    private val wholeLists = HashMap<String, Pair<Long, List<Any>>>()
    /** Read once per ten minutes, for when another order is picked next. */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> wholeList(key: String, read: suspend () -> List<T>?): List<T>? {
        val now = com.mediaviewer.platform.currentTimeMillis()
        com.mediaviewer.platform.synchronizedCompat(wholeLists) { wholeLists[key] }?.takeIf { now - it.first < 10 * 60_000L }?.let { return it.second as List<T> }
        return read()?.also { com.mediaviewer.platform.synchronizedCompat(wholeLists) { if (wholeLists.size > 12) wholeLists.clear(); wholeLists[key] = now to it } }
    }

    /** All posts with these tags, to the last one. */
    private suspend fun everyTagged(tags: List<String>, not: List<String>, by: String?, onCount: (Int) -> Unit): List<String>? =
        wholeList("$tags $not $by ${com.mediaviewer.util.UiToggles.aiTagResults}") {
            val out = LinkedHashSet<String>()
            var next: Long? = null
            var tries = 0
            var pages = 0
            while (true) {
                val answer = runCatching { appView.posts(tags, not, by, next).body() }.getOrNull()
                if (answer == null) { if (++tries > 4) return@wholeList null; delay(4_000L * tries); continue }
                tries = 0
                out += answer.posts
                onCount(out.size)
                val further = answer.cursor ?: break
                if (further == next) break
                next = further
                // (It takes 120 questions a minute from one phone.)
                if (++pages > 40) delay(600)
            }
            out.toList()
        }

    /** All of an account's own posts, quotes too, with their numbers. */
    private suspend fun everyPostOf(did: String, onCount: (Int) -> Unit): List<ProfileEntry>? = wholeList("by $did") {
        val out = ArrayList<ProfileEntry>()
        var cursor: String? = null
        while (true) {
            val (posts, next) = bskyRepo.getOwnPostEntriesPage(bskyToken, did, cursor, quotes = true) ?: return@wholeList null
            out += posts
            onCount(out.size)
            if (next == null || next == cursor) break
            cursor = next
            delay(150)
        }
        out.distinctBy { it.uri }
    }

    /** [current] followed by the posts of [page] it doesn't have yet. */
    private fun appendNew(current: List<MediaItem>, page: List<MediaItem>): List<MediaItem> {
        if (page.isEmpty()) return current
        val known = current.mapTo(HashSet(current.size * 2)) { it.id }
        val fresh = page.filter { known.add(it.id) }
        return if (fresh.isEmpty()) current else current + fresh
    }
    /** Bumped by every feed reset/switch — see loadFeed. */
    @kotlin.concurrent.Volatile private var feedLoadGeneration = 0

    /** Other posts are about to be shown: a page still on its way for the
     *  ones that were must not join them, or say where they go on. (But for a
     *  feed's very first page: it's what there is to come back to.) */
    private fun leaveFeedPages() {
        if (_isLoading.value) return
        feedLoadGeneration++
        isLoadingMore = false
    }

    /** A custom feed read from its top again (see [feedGoesOn]). */
    private val FROM_THE_TOP = ""

    /**
     * Where a feed goes on, once the page after [asked] said [next].
     * Custom feeds (For You and the like) are put together as they're asked
     * for, and say they've ended, or give the same place again, when they only
     * have nothing ready. Taken as the end, nothing more was ever loaded until
     * the app was restarted. So they're asked from the top again instead, and
     * whatever isn't there yet is added.
     */
    private fun feedGoesOn(feedUri: String?, asked: String?, next: String?, broughtNew: Boolean): String? {
        val place = next?.takeIf { it.isNotBlank() }
        if (feedUri?.contains("/app.bsky.feed.generator/") != true) return place
        return if (place == null || (place == asked && !broughtNew)) FROM_THE_TOP else place
    }

    /** The feed's server doesn't know the place it was asked for (anymore). */
    private fun isLostPlace(message: String?): Boolean =
        message != null && message.startsWith("Feed 4") && !message.startsWith("Feed 401") && !isRateLimitError(message)

    /** The next page of the posts on screen, unless others are by the time
     *  it's here: it would leave those without a next page of their own. */
    private fun loadNextPage(read: suspend (String?) -> Result<Pair<List<MediaItem>, String?>>) {
        if (isLoadingMore) return
        isLoadingMore = true
        val generation = feedLoadGeneration
        val from = feedCursor
        viewModelScope.launch(ioDispatcher) {
            var result = read(from)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = read(from)
            }
            if (generation == feedLoadGeneration) result.onSuccess { (items, cursor) ->
                feedCursor = cursor?.takeIf { it.isNotBlank() }
                if (activeFeedMode == ActiveFeedMode.SAVES && _bookmarkFolderId.value == null) {
                    com.mediaviewer.util.LocalData.noteBlueskyBookmarks(items.map { it.postUri })
                }
                _mediaItems.value = appendNew(_mediaItems.value, filterHidden(items))
            }.onFailure { _errorMessage.value = it.message }
            isLoadingMore = false
        }
    }

    // Tracks what kind of feed is active so loadMore() uses the right endpoint
    private enum class ActiveFeedMode { NORMAL, AUTHOR, LIKES, FRIENDS, SAVES, HISTORY, EXTERNAL, MY_LIKES, MY_REPOSTS }
    /** The Launchpad's own lists (Likes, Reposts, Saved Posts, History):
     *  opened in Explore, left again for the Hub's feed. */
    private val ActiveFeedMode.ownList get() = this == ActiveFeedMode.SAVES || this == ActiveFeedMode.HISTORY ||
        this == ActiveFeedMode.MY_LIKES || this == ActiveFeedMode.MY_REPOSTS
    private var activeFeedMode = ActiveFeedMode.NORMAL
    private var activeFeedActorDid: String? = null  // set when mode == AUTHOR or LIKES

    // ── Author-feed overlay — saves main feed state so we can restore exactly ──
    data class AuthorFeedSavedState(
        val author: AuthorInfo,
        val items: List<MediaItem>,
        val currentIndex: Int,
        val cursor: String?,
        val feedUri: String?
    )
    private val _authorFeedState = MutableStateFlow<AuthorFeedSavedState?>(null)
    val authorFeedState: StateFlow<AuthorFeedSavedState?> = _authorFeedState

    // ── Profile Overlay (Profile Overhaul) ──────────────────────────────────
    // Profile "Posts" tab redesign: MEDIA and TEXT_POSTS used to be two
    // separate top-level tabs backed by two separate (redundant) fetches of
    // the exact same underlying post list, just client-side filtered two
    // different ways. Per the feature request they're now a single POSTS
    // tab with a sub-filter row (All/Images/Text Posts/Horizontal Videos/
    // Vertical Videos) — see ProfileOverlay's PostKindFilter.
    // LISTS_FEEDS ("Lists/Feeds") is always the last tab, shown only when
    // the account has any (probed on open, like Blogs/Vods): the account's
    // feeds, lists, starter packs and moderation lists (see loadProfileLists).
    enum class ProfileTab { POSTS, VODS, REPOSTS, LIKES, BLOGS, REVIEWS, BACKLOG, MUSIC_HISTORY, LISTS_FEEDS }

    /** A profile's Lists/Feeds tab content (loaded when the tab is opened). */
    data class ProfileListsState(
        val loading: Boolean = false,
        val loaded: Boolean = false,
        val failed: Boolean = false,
        val entries: List<ProfileListEntry> = emptyList()
    )

    data class ProfileTabState(
        /** v3: only the few posts the tab's stack shows were read (and
         *  [fromCache] is on, so opening it reads the real first page). */
        val preview: Boolean = false,
        val items: List<MediaItem> = emptyList(),
        val blogs: List<LeafletBlog> = emptyList(),
        val reviews: List<PopfeedReview> = emptyList(),
        val backlog: List<PopfeedBacklogItem> = emptyList(),
        // Item 19: VODs listed vertically, newest first — see StreamplaceRepository.
        val vods: List<StreamplaceVideoView> = emptyList(),
        // Item 16: Rocksky scrobble history, most recent first.
        val musicHistory: List<RockskyTrack> = emptyList(),
        val cursor: String? = null,
        val loading: Boolean = false,
        val loaded: Boolean = false,
        // Seeded from the on-disk cache (a trimmed first batch, no cursor):
        // shown instantly, but the tab still fetches for real when opened.
        val fromCache: Boolean = false
    )

    // Feature request #4: on-disk snapshot of one profile's tab strip —
    // which tabs it has, plus a trimmed first batch of each tab's content —
    // written every time a profile's tabs finish (re)loading, and read back
    // the *next* time that same profile is opened so its tabs and first
    // results can render instantly instead of the tab strip staying blank
    // until the network round-trip finishes. This mirrors how the Hub's
    // Reviews/Blogs sections work off HUB_REVIEWS_CACHE_JSON/
    // HUB_BLOGS_CACHE_JSON: show the cached snapshot immediately, kick off
    // the exact same real load in the background regardless (openProfile()
    // always does this unconditionally), and let the real result — whatever
    // it turns out to be — replace the cached one once it comes back. If a
    // tab that used to have content no longer does (e.g. its one post got
    // deleted), or a tab that had nothing before now does, the normal
    // "add/remove from availableTabs" logic in openProfile() already
    // reconciles that once the fresh probe finishes — see the isEmpty()
    // checks added to each probe below.
    @kotlinx.serialization.Serializable
    private data class CachedProfileTabs(
        val availableTabs: Set<String> = emptySet(),
        val posts: List<MediaItem> = emptyList(),
        val reposts: List<MediaItem> = emptyList(),
        val likes: List<MediaItem> = emptyList(),
        val blogs: List<LeafletBlog> = emptyList(),
        val reviews: List<PopfeedReview> = emptyList(),
        val backlog: List<PopfeedBacklogItem> = emptyList(),
        val vods: List<StreamplaceVideoView> = emptyList(),
        val lists: List<ProfileListEntry> = emptyList(),
        // Fix (per feedback): which sub-filter pills had content, per tab —
        // tab name -> sub-filter names that matched at least one loaded
        // item (same predicates the UI's subtab strips use). Lets the
        // subtab strip render instantly from memory on the next open,
        // instead of waiting for fresh data to decide which pills exist.
        val subtabs: Map<String, Set<String>> = emptyMap(),
        /** The years of their Music History, and the newest of it. (Its own
         *  name: what `musicYears` kept had years with nothing in them.) */
        val yearsWithMusic: List<Int> = emptyList(),
        val music: List<com.mediaviewer.model.RockskyTrack> = emptyList(),
        val savedAt: Long = 0L
    )
    // How many items of each per-tab list get persisted to disk — just
    // enough for an instant "first screenful" on reopen, not the entire
    // history (which would make the cache file grow without bound as
    // someone scrolls a big profile).
    private val PROFILE_TAB_CACHE_ITEM_LIMIT = 30
    // Item 7: how many scrobbles each Music History page fetches/pages in
    // at a time — matches RockskyRepository.getScrobbles' own default.
    private val MUSIC_HISTORY_PAGE_SIZE = 30
    // Bounds the number of distinct profiles kept in the cache at all —
    // oldest (by savedAt) evicted first once this is exceeded, so visiting
    // many different profiles over time can't grow the file unboundedly.
    private val PROFILE_TAB_CACHE_MAX_ENTRIES = 25
    // In-memory mirror of the on-disk cache, hydrated once at startup (see
    // init{}) and updated in lockstep with every disk write, so reads don't
    // need to suspend on DataStore.
    private var profileTabCache: MutableMap<String, CachedProfileTabs> = mutableMapOf()
    private var profileTabCacheHydrated = false
    private val profileTabCacheMutex = Mutex()
    /** Guards loading the DM conversation list (see ensureDmConversationsLoadedSuspend). */
    private val dmConversationsMutex = Mutex()

    private suspend fun ensureProfileTabCacheHydrated() {
        if (profileTabCacheHydrated) return
        profileTabCacheMutex.withLock {
            if (profileTabCacheHydrated) return
            runCatching {
                val json = prefs.profileTabCacheJson.first()
                val parsed: Map<String, CachedProfileTabs>? = json?.takeIf { it.isNotBlank() }?.let { com.mediaviewer.json.StellarJson.default.decodeFromString<Map<String, CachedProfileTabs>>(it) }
                if (parsed != null) profileTabCache = parsed.toMutableMap()
            }
            profileTabCacheHydrated = true
        }
    }

    /** Seeds a freshly-created [ProfileOverlayState] with whatever's on
     *  disk for this author, if anything — called synchronously from
     *  [openProfile] before the real network probes kick off. Since disk
     *  hydration is async, the very first profile opened right after
     *  process start may miss the cache once (falls back to the normal
     *  blank-until-loaded behavior); every subsequent open in the same
     *  process is instant. */
    private fun cachedProfileTabsFor(did: String): CachedProfileTabs? {
        if (!profileTabCacheHydrated) return null
        return profileTabCache[did]
    }

    /** Builds a snapshot of the given profile's *currently loaded* tab
     *  state and persists it, called after any tab finishes (re)loading —
     *  see loadProfileTab()'s success path and each of the Blogs/Reviews/
     *  Backlog/Vods probes in openProfile(). */
    private fun persistProfileTabCache(state: ProfileOverlayState) {
        viewModelScope.launch(ioDispatcher) {
            ensureProfileTabCacheHydrated()
            profileTabCacheMutex.withLock {
                // Fix (per feedback): merge with the previously cached
                // subtabs instead of rebuilding from scratch — otherwise a
                // persist that runs before a tab has (re)loaded wipes its
                // remembered pills, and they never survive a reopen.
                val prevSubtabs = profileTabCache[state.author.did]?.subtabs ?: emptyMap()
                val entry = CachedProfileTabs(
                    availableTabs = state.availableTabs.map { it.name }.toSet(),
                    // (A sorted Posts tab keeps the cached newest-first batch.)
                    posts = if (state.postSort.isIndexSort()) (profileTabCache[state.author.did]?.posts ?: emptyList())
                        else state.tabStates[ProfileTab.POSTS]?.items?.take(PROFILE_TAB_CACHE_ITEM_LIMIT) ?: emptyList(),
                    reposts = state.tabStates[ProfileTab.REPOSTS]?.items?.take(PROFILE_TAB_CACHE_ITEM_LIMIT) ?: emptyList(),
                    likes = state.tabStates[ProfileTab.LIKES]?.items?.take(PROFILE_TAB_CACHE_ITEM_LIMIT) ?: emptyList(),
                    blogs = state.tabStates[ProfileTab.BLOGS]?.blogs ?: emptyList(),
                    reviews = state.tabStates[ProfileTab.REVIEWS]?.reviews ?: emptyList(),
                    backlog = state.tabStates[ProfileTab.BACKLOG]?.backlog ?: emptyList(),
                    vods = state.tabStates[ProfileTab.VODS]?.vods?.take(PROFILE_TAB_CACHE_ITEM_LIMIT) ?: emptyList(),
                    lists = state.lists.entries.take(200),
                    // Fix (per feedback): remember which sub-filter pills
                    // had content, using the exact same predicates the
                    // UI's subtab strips use — merged over the previously
                    // cached set so tabs without fresh data keep their
                    // remembered pills instead of being wiped.
                    subtabs = buildMap {
                        putAll(prevSubtabs)
                        fun postSubtabs(tab: ProfileTab) {
                            val items = state.tabStates[tab]?.items
                            if (items.isNullOrEmpty()) return
                            put(tab.name, PostKindFilter.entries
                                .filter { f -> items.any { item -> f.matches(item) } }
                                .map { it.name }.toSet())
                        }
                        postSubtabs(ProfileTab.POSTS)
                        postSubtabs(ProfileTab.REPOSTS)
                        postSubtabs(ProfileTab.LIKES)
                        val reviews = state.tabStates[ProfileTab.REVIEWS]?.reviews
                        if (!reviews.isNullOrEmpty()) {
                            put(ProfileTab.REVIEWS.name, ReviewKindFilter.entries
                                .filter { f -> reviews.any { r -> f.matchesReview(r) } }
                                .map { it.name }.toSet())
                        }
                        val backlog = state.tabStates[ProfileTab.BACKLOG]?.backlog
                        if (!backlog.isNullOrEmpty()) {
                            put(ProfileTab.BACKLOG.name, ReviewKindFilter.entries
                                .filter { f -> backlog.any { b -> f.matchesBacklog(b) } }
                                .map { it.name }.toSet())
                        }
                    },
                    yearsWithMusic = state.musicYears.ifEmpty { profileTabCache[state.author.did]?.yearsWithMusic.orEmpty() },
                    music = state.tabStates[ProfileTab.MUSIC_HISTORY]?.musicHistory?.take(PROFILE_TAB_CACHE_ITEM_LIMIT) ?: emptyList(),
                    savedAt = com.mediaviewer.platform.currentTimeMillis()
                )
                profileTabCache[state.author.did] = entry
                // Evict oldest entries once over the cap.
                if (profileTabCache.size > PROFILE_TAB_CACHE_MAX_ENTRIES) {
                    val toDrop = profileTabCache.entries.sortedBy { it.value.savedAt }
                        .take(profileTabCache.size - PROFILE_TAB_CACHE_MAX_ENTRIES).map { it.key }
                    toDrop.forEach { profileTabCache.remove(it) }
                }
            }
            scheduleProfileTabCacheWrite()
        }
    }

    // Opening one profile finishes several tabs and probes one after another,
    // and each used to write the whole cache (25 profiles of posts) out
    // again. Now they're gathered into one write a moment after the last.
    private var profileTabCacheWriteJob: Job? = null
    private fun scheduleProfileTabCacheWrite() {
        profileTabCacheWriteJob?.cancel()
        profileTabCacheWriteJob = viewModelScope.launch(ioDispatcher) {
            delay(2_000)
            val json = profileTabCacheMutex.withLock {
                runCatching { com.mediaviewer.json.StellarJson.default.encodeToString<Map<String, CachedProfileTabs>>(profileTabCache) }.getOrNull()
            } ?: return@launch
            runCatching { prefs.setProfileTabCacheJson(json) }
        }
    }

    // ── Follower scan (feature: automatic Reviews/Blogs subscriptions) ────
    // See startFollowerScan's doc comment for the full picture. Idle before
    // ever run (and between runs); Scanning while in progress, with running
    // counts the Hub's intro bubble → progress state can render as it goes;
    // Completed once a run finishes, carrying the same three numbers the
    // completion popup is meant to show.
    sealed class FollowerScanState {
        object Idle : FollowerScanState()
        data class Scanning(val accountsScanned: Int, val reviewsFound: Int, val blogsFound: Int) : FollowerScanState()
        data class Completed(val accountsScanned: Int, val reviewsFound: Int, val blogsFound: Int) : FollowerScanState()
    }

    data class ProfileOverlayState(
        val author: AuthorInfo,
        val profile: ProfileData? = null,
        val loadingProfile: Boolean = true,
        // True while a manual "Refresh" (see refreshProfile) is in flight —
        // only drives the refresh button's spinner.
        val refreshing: Boolean = false,
        // Item 16: this profile's live Rocksky now-playing track, if any —
        // see openProfile()'s own probe for how this is fetched.
        val nowPlaying: RockskyTrack? = null,
        val selectedTab: ProfileTab = ProfileTab.POSTS,
        /** v3: the profile is a page of stacks (see ProfileStacks), and this
         *  is one of them opened: [selectedTab]'s own page. */
        val stackOpen: Boolean = false,
        // Blogs/Reviews/Backlog are added to this set only once probing
        // confirms the account actually has Leaflet/Popfeed content — see
        // openProfile().
        val availableTabs: Set<ProfileTab> = setOf(ProfileTab.POSTS, ProfileTab.REPOSTS, ProfileTab.LIKES),
        val tabStates: Map<ProfileTab, ProfileTabState> = emptyMap(),
        // Lists/Feeds tab: its content, and which sub-tab is picked
        // (null = "All").
        val lists: ProfileListsState = ProfileListsState(),
        val listKindFilter: ProfileListKind? = null,
        // Fix (per feedback): which sub-filter pills had content the last
        // time this profile's tabs were loaded (from the on-disk cache —
        // see openProfile's seeding). The subtab strips union this with
        // the freshly-loaded matches, so they render instantly from memory
        // and reconcile once real data arrives.
        val seededSubtabs: Map<ProfileTab, Set<String>> = emptyMap(),
        val openBlog: LeafletBlog? = null,
        val openReview: PopfeedReview? = null,
        // Backlog cards' own "full info menu" (Titles feature) — see
        // openProfileTitle/closeProfileTitle and TitleDetailOverlay.
        val openTitle: TitleSearchResult? = null,
        // Set alongside [openTitle] whenever the title page was opened *from*
        // a specific review (a Hub Mutual Review card, or a row on someone's
        // Reviews tab — see openMutualReview/openProfileReview) rather than
        // from a Backlog card. TitleDetailOverlay uses this to auto-select
        // that reviewer's bubble (as the second option, right after
        // "Summary") the moment the page opens, instead of landing on the
        // Summary tab and making the person find it themselves.
        val openTitlePreselectedReview: FriendPopfeedReview? = null,
        /** v3: everyone's reviews of it, people you follow first. */
        val openTitleReviews: List<FriendPopfeedReview> = emptyList(),
        // Pinch navigation: tapping a post from this profile's grid doesn't
        // destroy this state (see openPostFromProfileTab) — it just flips
        // this to true, so the composable stays alive (scroll position and
        // all) invisibly behind the post pager. Pinching back in from that
        // post flips it back to false instead of reconstructing the profile
        // from scratch.
        val hidden: Boolean = false,
        /** Opened from a Hub title card/blog: only that title/blog is
         *  shown, and closing it closes the whole thing (no profile). */
        val standaloneDetail: Boolean = false,
        // Bug fix: scrolling a profile's grid, tapping a post, then pinching
        // back in was jumping to the bottom of the results instead of
        // staying put. The composable itself does stay alive at zero size
        // while hidden (see `hidden` above) and in principle should keep its
        // own LazyListState untouched, but a LazyColumn collapsed to 0dp and
        // re-expanded doesn't reliably preserve its exact scroll position on
        // its own. So the scroll position is now also explicitly captured
        // here (see saveProfileScrollPosition(), called right before hiding,
        // from both openPostFromProfileTab and pinchOutFromProfile) and
        // force-restored by ProfileOverlay itself the moment `hidden` flips
        // back to false, instead of trusting Compose to have kept it.
        val scrollIndex: Int = 0,
        val scrollOffset: Int = 0,
        /** Posts tab order: 0 most liked, 1 most reposted, 2 most saved,
         *  3 most comments, 4 newest (Bluesky's own order, the default),
         *  5 oldest first. */
        val postSort: Int = 4,
        /** While a sorted Posts tab is reading the account's posts: how
         *  many so far. */
        val sortProgress: Int? = null,
        // Adjustment #7: the "tab remembering thing" below (see `parent`'s
        // own doc comment) only ever restored which main ProfileTab was
        // selected, not which PostKindFilter/ReviewKindFilter sub-tab was
        // active within it — so popping back to a parent profile would
        // land back on, say, Posts, but reset to the "All" sub-filter even
        // if Text Posts had been selected. Moving these two out of
        // ProfileOverlay's local Compose `remember` state and into the
        // state object that `parent` snapshots/restores fixes that; see
        // selectPostKindFilter()/selectReviewKindFilter() below for the
        // setters, and selectProfileTab() for why switching *to* a new
        // main tab still resets these back to ALL (unlike a parent-chain
        // restore, which leaves them alone).
        val postKindFilter: PostKindFilter = PostKindFilter.ALL,
        val reviewKindFilter: ReviewKindFilter = ReviewKindFilter.ALL,
        // Music History's sub-tabs: 0 = "Recent" (the scrobble list), else
        // a year = "Top <year>" (Rocksky Wrapped for that year).
        val musicYear: Int = 0,
        // Years this person has Music History in, newest first — one
        // "Top <year>" sub-tab each. Filled in once the tab is opened.
        val musicYears: List<Int> = emptyList(),
        val musicWrapped: Map<Int, com.mediaviewer.model.RockskyWrapped> = emptyMap(),
        // Item 17: if a profile is opened while another profile overlay is
        // already up (visible or hidden behind a post pager) — e.g. tapping
        // a different author's avatar from inside a post reached via a
        // hidden profile's grid — the profile it was opened on top of is
        // saved here instead of being discarded outright. closeProfile()
        // pops back to it (or unwinds past it entirely if it was only
        // hidden pager scaffolding) instead of jumping straight to null,
        // so the whole stack unwinds properly instead of stranding/losing
        // an intermediate layer.
        val parent: ProfileOverlayState? = null,
        /** v3: opened from a post of a profile that waits behind it: that
         *  post, and all of where it was (a [TabPlace]). */
        val cameFrom: Any? = null
    )

    /**
     * The open profile. Many background loads (tabs, probes) each copy the
     * state they read and write it back; one that read it just before the
     * full profile arrived used to write it back without it — the bio gone
     * and the loading screen left waiting. Once a profile's details are in,
     * a write for the same profile without them keeps them.
     */
    @OptIn(kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi::class)
    private class ProfileOverlayFlow(private val inner: MutableStateFlow<ProfileOverlayState?>) : StateFlow<ProfileOverlayState?> by inner {
        override var value: ProfileOverlayState?
            get() = inner.value
            set(next) {
                val did = next?.author?.did
                next?.profile?.takeIf { it.viewerKnown }?.let { seen.remove(did); seen[did.orEmpty()] = it; if (seen.size > SEEN_MAX) seen.remove(seen.keys.first()) }
                // (One with only what anyone can see never takes the place of
                // the whole one, and is better than none.)
                val had = inner.value?.takeIf { it.author.did == did }?.profile
                val known = if (next == null || next.profile?.viewerKnown == true) null
                    else had?.takeIf { it.viewerKnown } ?: seen[did] ?: had.takeIf { next.profile == null }
                // (Its name and picture too: whatever opened it may only
                // have had an older or shorter version of them.)
                inner.value = if (next != null && known != null) next.copy(profile = known, author = known.author, loadingProfile = next.loadingProfile && !known.viewerKnown) else next
            }

        /** The profiles opened since launch: opening one again shows its bio,
         *  handle and stats at once, while they're read again. */
        private val seen = LinkedHashMap<String, ProfileData>()
        private val SEEN_MAX = 40
        fun remember(profile: ProfileData) { seen[profile.author.did] = profile }
        /** (Whether you follow them and so on belongs to the account.) */
        fun forget() = seen.clear()
    }
    private val _profileOverlay = ProfileOverlayFlow(MutableStateFlow(null))

    /** Profiles kept open under the one showing (see openProfile). */
    private val PROFILE_CHAIN_MAX = 20
    /** How many of those stay exactly as they were; deeper ones are kept
     *  light (see [lightened]). */
    private val PROFILE_CHAIN_FULL = 3

    /** This profile with at most [depth] of the profiles under it; those
     *  past [PROFILE_CHAIN_FULL] levels down are [lightened]. */
    private fun ProfileOverlayState.keepingParents(depth: Int, level: Int = 0): ProfileOverlayState {
        val self = if (level > PROFILE_CHAIN_FULL) lightened() else this
        val p = parent ?: return self
        return if (depth <= 0) self.copy(parent = null) else self.copy(parent = p.keepingParents(depth - 1, level + 1))
    }

    /** A profile further back in the chain, kept light: the tab you were on
     *  stays whole (so going back lands exactly where you were), the others
     *  keep only their first posts and load again when opened (as a tab
     *  seeded from the cache does). */
    private fun ProfileOverlayState.lightened(): ProfileOverlayState = copy(
        tabStates = tabStates.mapValues { (tab, st) ->
            if (tab == selectedTab || st.items.size <= 30 || st.loading) st
            else st.copy(items = st.items.take(30), cursor = null, fromCache = true)
        }
    )
    val profileOverlay: StateFlow<ProfileOverlayState?> = _profileOverlay

    // ── Own profile preview (for the Settings "Profile" button) ────────────────
    private val _selfProfile = MutableStateFlow<ProfileData?>(null)
    val selfProfile: StateFlow<ProfileData?> = _selfProfile

    private fun loadSelfProfile() {
        if (!_bskyLoggedIn.value) return
        viewModelScope.launch(ioDispatcher) { loadSelfProfileSuspend() }
    }

    // Bug fix (per feedback — Hub's reflective profile colors don't show
    // until the feed is opened and returned from): the only other place
    // that ever retried a failed/still-in-flight loadSelfProfile() was
    // setScreen()'s own `if (screen == ScreenState.SETTINGS && ...)` check
    // below — which only fires on an actual *navigation* to Settings via
    // setScreen(). The app now opens directly on the Hub (ScreenState
    // starts as SETTINGS, see this session's init{} change) without ever
    // calling setScreen(SETTINGS) at all, so that retry path never ran on
    // a cold start — if the one-shot loadSelfProfile() call in init{}
    // happened to race the network coming up (very plausible right at
    // process start) and failed silently, nothing on the Hub would ever
    // retry it until the person actually left for the feed and came back
    // (which DOES go through setScreen(SETTINGS)). This suspend version
    // lets startHubBackgroundWarmup's own retryWithBackoff loop (below)
    // cover this the same reliable way it already covers Mutuals/Reviews/
    // Blogs/Livestreams, independent of navigation entirely.
    /** An account's banner URL (null = it has none), for working out its
     *  profile color where only its DID and avatar are known — see
     *  ProfileColorStore. A failed lookup is a failure, not "no banner". */
    suspend fun fetchBannerUrls(dids: List<String>): Result<Map<String, String?>> {
        if (bskyToken.isBlank()) return Result.failure(IllegalStateException("not signed in"))
        var result = bskyRepo.getBanners(bskyToken, dids)
        if (result.isFailure && refreshBskyTokenIfPossible()) result = bskyRepo.getBanners(bskyToken, dids)
        return result
    }

    /** (One read at a time: launching asks for it from two places at once.) */
    private val selfProfileLock = kotlinx.coroutines.sync.Mutex()
    private suspend fun loadSelfProfileSuspend() {
        val had = _selfProfile.value
        selfProfileLock.withLock { if (_selfProfile.value === had) readSelfProfile() }
    }

    private suspend fun readSelfProfile() {
        if (!_bskyLoggedIn.value) return
        var result = bskyRepo.getFullProfile(bskyToken, _bskyDid.value)
        // An expired sign-in (normal right after launch): renew it and try again.
        if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
            result = bskyRepo.getFullProfile(bskyToken, _bskyDid.value)
        }
        result.onFailure { com.mediaviewer.platform.Log.w("Stellar", "Couldn't load your profile: ${it.message}") }
        result.onSuccess {
            _selfProfile.value = it; _profileOverlay.remember(it)
            // Live Link widget feature: keeps a cached copy of the avatar
            // URL in prefs so the widget (a separate RemoteViews surface
            // with no ViewModel/network session of its own) can tint itself
            // to the profile color without needing its own auth round trip
            // — see PreferencesManager.SELF_AVATAR_URL_CACHE's doc comment.
            prefs.setSelfAvatarUrlCache(it.author.avatarUrl)
        }
    }

    /** Item 19: the profile page's edit popup → Save. [onDone] gets null on
     *  success (popup closes, page reloads) or a message to show. */
    fun updateOwnProfile(
        displayName: String, description: String, handle: String,
        avatarUri: com.mediaviewer.platform.PlatformUri?, bannerUri: com.mediaviewer.platform.PlatformUri?,
        links: List<com.mediaviewer.model.ProfileLinkDraft>? = null,
        onDone: (String?) -> Unit
    ) {
        if (!_bskyLoggedIn.value) { onDone("Not signed in"); return }
        val newHandle = handle.trim().removePrefix("@").takeIf { it.isNotBlank() && !it.equals(bskyHandle, ignoreCase = true) }
        viewModelScope.launch(ioDispatcher) {
            val context = platform.context
            var result = bskyRepo.updateOwnProfile(bskyToken, context, _bskyDid.value, displayName, description, avatarUri, bannerUri, newHandle, links)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) {
                    result = bskyRepo.updateOwnProfile(bskyToken, context, _bskyDid.value, displayName, description, avatarUri, bannerUri, newHandle, links)
                }
            }
            val error = result.exceptionOrNull()?.message
            if (error == null && newHandle != null) bskyHandle = newHandle
            withContext(Dispatchers.Main) {
                if (error == null) {
                    // On the page at once, not only when it's read again.
                    fun changed(a: AuthorInfo) = a.copy(displayName = displayName, handle = newHandle ?: a.handle)
                    fun changed(p: ProfileData) = p.copy(author = changed(p.author), description = description)
                    _selfProfile.value = _selfProfile.value?.let(::changed)
                    _profileOverlay.value?.takeIf { it.author.did == _bskyDid.value }?.let { o ->
                        _profileOverlay.value = o.copy(author = changed(o.author), profile = o.profile?.let(::changed))
                    }
                }
                onDone(error)
                if (error == null) {
                    // TEMPORARY diagnostic — remove once the icon-fetch
                    // issue is resolved: the toast truncates past ~2
                    // lines, so the full failure text goes in a popup
                    // instead, where it can actually be read.
                    if (links != null) bskyRepo.lastLinkIconFailures.takeIf { it.isNotEmpty() }?.let { failures ->
                        com.mediaviewer.ui.LocalOverlays.confirm = com.mediaviewer.ui.ConfirmRequest(
                            title = "Couldn't fetch an icon",
                            message = failures.joinToString("\n"),
                            confirmLabel = "OK",
                            tint = androidx.compose.ui.graphics.Color.White,
                            destructive = false
                        ) {}
                    }
                    loadSelfProfile()
                    // Give the AppView a moment to index the new record.
                    viewModelScope.launch { kotlinx.coroutines.delay(1200); refreshProfile() }
                }
            }
        }
    }

    /** Opens the logged-in user's own Profile Overlay — used by the Settings
     *  "Profile" button. */
    fun openOwnProfile() {
        val cached = _selfProfile.value
        val author = cached?.author ?: AuthorInfo(did = _bskyDid.value, handle = bskyHandle, displayName = bskyHandle, avatarUrl = null)
        openProfile(author)
    }

    // ── Local History (Settings Update) ─────────────────────────────────────────
    // Remembers every post the user scrolls onto, purely on-device, so the
    // History button can show them again later. Capped to avoid unbounded growth.
    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    private val HISTORY_LIMIT = 500
    private var historyWriteJob: Job? = null

    private fun loadHistoryFromPrefs() {
        viewModelScope.launch {
            val json = prefs.historyJson.first()
            val parsed = runCatching {
                json?.takeIf { it.isNotBlank() }?.let { com.mediaviewer.json.StellarJson.default.decodeFromString<List<HistoryEntry>>(it) } ?: emptyList()
            }.getOrDefault(emptyList())
            _history.value = parsed
        }
    }

    /** Runs for the whole lifetime of the app: whenever the post on screen
     *  in Timeline mode changes, it's recorded into History after a short
     *  debounce so a fast swipe-through doesn't spam a write for every
     *  frame. Only a post actually looked at counts: Explore's grid (whose
     *  "current" post is just the first one, never opened), the Hub, and a
     *  feed sitting under a profile record nothing. */
    private fun trackHistoryAutomatically() {
        viewModelScope.launch {
            combine(_mediaItems, _currentIndex, _screenState, _profileOverlay) { items, idx, screen, profile ->
                val timeline = screen == ScreenState.FEED || screen == ScreenState.COMMENTS
                if (timeline && (profile == null || profile.hidden)) items.getOrNull(idx) else null
            }
                .filterNotNull()
                .debounce(500)
                .distinctUntilChangedBy { it.postUri.ifBlank { it.id } }
                .collect { item -> recordHistoryEntry(item) }
        }
    }

    private fun recordHistoryEntry(item: MediaItem) {
        val key = item.postUri.ifBlank { item.id }
        if (key.isBlank()) return
        val entry = HistoryEntry(
            uri = item.postUri, cid = item.postCid, mediaUrl = item.mediaUrl, thumbUrl = item.thumbUrl,
            isVideo = item.isVideo, text = item.text, authorDid = item.author.did,
            authorHandle = item.author.handle, authorDisplayName = item.author.displayName,
            authorAvatarUrl = item.author.avatarUrl, viewedAt = com.mediaviewer.platform.currentTimeMillis()
        )
        val updated = (listOf(entry) + _history.value.filterNot { it.uri.ifBlank { it.cid } == key }).take(HISTORY_LIMIT)
        _history.value = updated
        // Saved a few seconds after the last post looked at, not on every
        // one: the whole list (up to 500 posts) was turned into text and
        // written out on each swipe — on the web, on the page's only thread.
        historyWriteJob?.cancel()
        historyWriteJob = viewModelScope.launch(ioDispatcher) {
            delay(3_000)
            prefs.setHistoryJson(com.mediaviewer.json.StellarJson.default.encodeToString<List<HistoryEntry>>(_history.value))
        }
        // Tag Media When Viewed: tagged like a liked post.
        if (com.mediaviewer.util.UiToggles.tagWhenViewed && _appMode.value == AppMode.BLUESKY) enqueueTagging(item)
    }

    private fun HistoryEntry.toMediaItem(): MediaItem = MediaItem(
        id = cid.ifBlank { uri }, mediaUrl = mediaUrl, thumbUrl = thumbUrl, isVideo = isVideo,
        postUri = uri, postCid = cid,
        author = AuthorInfo(did = authorDid, handle = authorHandle, displayName = authorDisplayName, avatarUrl = authorAvatarUrl),
        text = text
    )

    /** v3: Saved Posts (or the folder open in it) or History, pulled down.
     *  What it shows stays there, in its order, until it's been read. */
    fun refreshShown() {
        val shown = com.mediaviewer.ui.LocalOverlays
        if (shown.shownRefreshing || activeFeedMode != ActiveFeedMode.HISTORY && activeFeedMode != ActiveFeedMode.SAVES) return
        shown.shownRefreshing = true
        if (shown.savedStacks) {
            val stacks = listOf(SAVED_STACK) + com.mediaviewer.util.LocalData.bookmarkFolders.map { SAVED_STACK + it.id }
            stacks.forEach { loadFeedStack(it, again = true) }
            viewModelScope.launch {
                _feedStacks.first { now -> stacks.none { now[it]?.loading == true } }
                shown.shownRefreshing = false
            }
            return
        }
        val folder = _bookmarkFolderId.value
        if (activeFeedMode == ActiveFeedMode.HISTORY) showHistory(quiet = true)
        else if (folder != null) showBookmarkFolder(folder, quiet = true)
        else showSaves(quiet = true)
    }

    /** [items], just read again, in the order that was picked. */
    private fun putShown(items: List<MediaItem>) {
        val sort = _savedSort.value
        _savedSort.value = 4; savedOrder = emptyList()
        _mediaItems.value = items
        if (sort != 4) setSavedSort(sort)
    }

    /** One of those pages opened, not refreshed: it starts anew. */
    private fun startShown() {
        _savedSort.value = 4; savedOrder = emptyList()
        com.mediaviewer.ui.LocalOverlays.shownRefreshing = false
    }

    /** Opens the local History feed (Settings "History" button). */
    fun showHistory(quiet: Boolean = false) {
        clearHomeRowExplore()
        if (!_bskyLoggedIn.value) return
        // (Refreshed: what's known about the posts on screen is kept.)
        val known = if (quiet) _mediaItems.value.associateBy { it.postUri } else emptyMap()
        val items = filterHidden(_history.value.map { known[it.uri] ?: it.toMediaItem() })
        if (items.isEmpty()) { com.mediaviewer.ui.LocalOverlays.shownRefreshing = false; showToast("No history yet"); return }
        _currentIndex.value = 0
        if (!quiet) startShown()
        enterSpecialFeed("History")
        feedLoadGeneration++
        _isLoading.value = false
        feedCursor = null
        activeFeedMode = ActiveFeedMode.HISTORY
        activeFeedActorDid = null
        putShown(items)
        // Opens in Explore (grid) mode, like Saved Posts.
        _screenState.value = ScreenState.GRID
        // History only stores what's needed to draw a post, not whether you
        // follow its account or have liked / reposted it — so the posts are
        // read again from Bluesky (25 a request) and swapped in, keeping the
        // order. Posts that can't be read keep their stored version.
        val generation = feedLoadGeneration
        val uris = items.map { it.postUri }.filter { it.startsWith("at://") }.distinct()
        if (uris.isEmpty()) { com.mediaviewer.ui.LocalOverlays.shownRefreshing = false; return }
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.getPostsByUris(bskyToken, uris)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.getPostsByUris(bskyToken, uris)
            }
            if (generation == feedLoadGeneration) com.mediaviewer.ui.LocalOverlays.shownRefreshing = false
            val fresh = result.getOrNull()?.groupBy { it.postUri }?.mapValues { it.value.first() } ?: return@launch
            if (generation != feedLoadGeneration || activeFeedMode != ActiveFeedMode.HISTORY) return@launch
            _mediaItems.value = filterHidden(_mediaItems.value.map { old -> fresh[old.postUri] ?: old })
        }
    }

    /** Switching into Saved Posts / From Friends / History: remembers the
     *  feed to come back to (only the first time — the original feed stays
     *  saved when hopping between these), and always relabels the header to
     *  the one now showing. It used to keep whichever label came first, so
     *  From Friends → Saved Posts still said "From Friends". */
    private fun enterSpecialFeed(label: String) {
        val cur = _authorFeedState.value
        val author = AuthorInfo(_bskyDid.value, bskyHandle, label, null)
        _authorFeedState.value = if (cur == null) {
            AuthorFeedSavedState(
                author = author, items = _mediaItems.value, currentIndex = _currentIndex.value,
                cursor = feedCursor, feedUri = _selectedFeedUri.value
            )
        } else if (cur.author.displayName == label && cur.author.did == author.did) cur
        else cur.copy(author = author)
    }

    // ── Saves / Bookmarks (Settings Update) ─────────────────────────────────────
    fun showSaves(quiet: Boolean = false) {
        clearHomeRowExplore()
        if (!_bskyLoggedIn.value) return
        // Like switching feeds: the grid opens straight away showing
        // placeholder tiles (not the previous feed's posts) until the saves
        // arrive.
        _currentIndex.value = 0
        _bookmarkFolderId.value = null
        if (!quiet) startShown()
        enterSpecialFeed("Saved Posts")
        feedLoadGeneration++
        val generation = feedLoadGeneration
        feedCursor = null
        activeFeedMode = ActiveFeedMode.SAVES
        activeFeedActorDid = null
        if (!quiet) { _mediaItems.value = emptyList(); _isLoading.value = true }
        _screenState.value = ScreenState.GRID
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.getBookmarkedPosts(bskyToken)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.getBookmarkedPosts(bskyToken)
            }
            // They may have moved on to another feed while this loaded.
            if (generation != feedLoadGeneration || activeFeedMode != ActiveFeedMode.SAVES) return@launch
            result.onSuccess { (items, cursor) ->
                feedCursor = cursor
                activeFeedMode = ActiveFeedMode.SAVES
                activeFeedActorDid = null
                com.mediaviewer.util.LocalData.noteBlueskyBookmarks(items.map { it.postUri })
                putShown(filterHidden(items))
                // Opens in Explore (grid) mode, like From Friends.
                if (!quiet) _screenState.value = ScreenState.GRID
            }.onFailure { _errorMessage.value = it.message }
            _isLoading.value = false
            com.mediaviewer.ui.LocalOverlays.shownRefreshing = false
        }
    }

    /** v3: Saved Posts, as a stack for Bluesky's own bookmarks and one for
     *  each folder. */
    fun showSavedStacks() {
        clearHomeRowExplore()
        if (!_bskyLoggedIn.value) return
        com.mediaviewer.ui.LocalOverlays.showSavedStacks(true)
        _currentIndex.value = 0
        _bookmarkFolderId.value = null
        startShown()
        enterSpecialFeed("Saved Posts")
        feedLoadGeneration++
        feedCursor = null
        activeFeedMode = ActiveFeedMode.SAVES
        activeFeedActorDid = null
        _mediaItems.value = emptyList()
        _isLoading.value = false
        _screenState.value = ScreenState.GRID
    }

    /** One of them opened (null: the bookmarks), starting with the very posts
     *  its stack has. */
    fun openSavedStack(id: String?) {
        val posts = _feedStacks.value[SAVED_STACK + id.orEmpty()]?.posts.orEmpty()
        com.mediaviewer.ui.LocalOverlays.showSavedStacks(false)
        com.mediaviewer.ui.GridScrollMemory.forget()
        startShown()
        _mediaItems.value = posts
        if (id == null) showSaves(quiet = true) else showBookmarkFolder(id, quiet = true)
        if (posts.isEmpty()) _isLoading.value = true
    }

    /** Whether Back from the grid goes to those stacks. */
    private val overSavedStacks: Boolean get() = com.mediaviewer.util.UiToggles.v3Ui && activeFeedMode == ActiveFeedMode.SAVES &&
        com.mediaviewer.ui.Dock.menuPage == com.mediaviewer.ui.ProfileMenuItem.SAVED && !com.mediaviewer.ui.LocalOverlays.savedStacks

    // ── Likes / Reposts (the Launchpad's list button) ─────────────────────
    // Opened like Saved Posts: the grid straight away, the posts as they
    // arrive. Reposts has plain reposts and quote posts (a quote shows its
    // words over the quoted post, as on the profile).
    fun showMyLikes() = showOwnList("Likes", ActiveFeedMode.MY_LIKES) { cursor -> bskyRepo.getActorLikes(bskyToken, _bskyDid.value, cursor) }
    fun showMyReposts() = showOwnList("Reposts", ActiveFeedMode.MY_REPOSTS) { cursor -> bskyRepo.getProfileReposts(bskyToken, _bskyDid.value, cursor) }

    private fun showOwnList(label: String, mode: ActiveFeedMode, load: suspend (String?) -> Result<Pair<List<MediaItem>, String?>>) {
        clearHomeRowExplore()
        if (!_bskyLoggedIn.value) return
        _currentIndex.value = 0
        enterSpecialFeed(label)
        feedLoadGeneration++
        val generation = feedLoadGeneration
        feedCursor = null
        activeFeedMode = mode
        activeFeedActorDid = _bskyDid.value
        _mediaItems.value = emptyList()
        _isLoading.value = true
        _screenState.value = ScreenState.GRID
        viewModelScope.launch(ioDispatcher) {
            var result = load(null)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = load(null)
            }
            if (generation != feedLoadGeneration || activeFeedMode != mode) return@launch
            result.onSuccess { (items, cursor) ->
                feedCursor = cursor
                _mediaItems.value = filterHidden(items)
            }.onFailure { _errorMessage.value = it.message }
            _isLoading.value = false
        }
    }

    private fun loadMoreMyReposts() = loadNextPage { bskyRepo.getProfileReposts(bskyToken, _bskyDid.value, it) }

    private fun loadMoreSaves() {
        // A bookmark folder is loaded whole.
        if (_bookmarkFolderId.value != null) return
        loadNextPage { bskyRepo.getBookmarkedPosts(bskyToken, it) }
    }

    private val _availableFeeds = MutableStateFlow<List<BskyFeedInfo>>(emptyList())
    /** Your feed list has arrived (from this device's copy of it, or Bluesky)
     *  — the launch screen waits for it, so the Hub's Feeds row doesn't pop in. */
    private val _feedsListReady = MutableStateFlow(false)
    val feedsListReady: StateFlow<Boolean> = _feedsListReady
    /** The last feed list, per account, so the next launch shows it at once
     *  (Bluesky's copy then replaces it). */
    private val feedListCache by lazy { platform.context.sharedPreferences("feed_list_cache") }
    private fun cachedFeeds(did: String): List<BskyFeedInfo> = runCatching {
        val json = feedListCache.getString(did, null) ?: return emptyList()
        com.mediaviewer.json.StellarJson.default.decodeFromString(kotlinx.serialization.builtins.ListSerializer(BskyFeedInfo.serializer()), json)
    }.getOrDefault(emptyList())
    private fun cacheFeeds(did: String, feeds: List<BskyFeedInfo>) {
        runCatching {
            feedListCache.edit().putString(did, com.mediaviewer.json.StellarJson.default.encodeToString(kotlinx.serialization.builtins.ListSerializer(BskyFeedInfo.serializer()), feeds)).apply()
        }
    }
    val availableFeeds: StateFlow<List<BskyFeedInfo>> = _availableFeeds

    private val _selectedFeedUri = MutableStateFlow<String?>(null)
    val selectedFeedUri: StateFlow<String?> = _selectedFeedUri

    // ── e621 ──────────────────────────────────────────────────────────────────
    private val _e621SearchTags = MutableStateFlow("order:hot")
    val e621SearchTags: StateFlow<String> = _e621SearchTags

    // ── e621 local following ───────────────────────────────────────────────────
    private val _e621FollowedArtists = MutableStateFlow<Set<String>>(emptySet())
    val e621FollowedArtists: StateFlow<Set<String>> = _e621FollowedArtists

    private var e621Page              = 1
    private var e621ShowingFavorites  = false

    // ── Comments ──────────────────────────────────────────────────────────────
    private val _comments = MutableStateFlow<List<CommentItem>>(emptyList())
    val comments: StateFlow<List<CommentItem>> = _comments

    private val _commentsLoading = MutableStateFlow(false)
    val commentsLoading: StateFlow<Boolean> = _commentsLoading

    // ── DMs (item 6) ───────────────────────────────────────────────────────────
    private val _dmConversations = MutableStateFlow<List<DmConversation>>(emptyList())
    // Blocked either way (see BlockedAccounts): never listed, even when an
    // old chat with them still exists on Bluesky's side.
    val dmConversations: StateFlow<List<DmConversation>> = combine(_dmConversations, com.mediaviewer.util.BlockedAccounts.version) { list, _ ->
        list.filterNot { convo -> !convo.isGroup && com.mediaviewer.util.BlockedAccounts.isHidden(convo.member.did) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _dmConversationsLoading = MutableStateFlow(false)
    val dmConversationsLoading: StateFlow<Boolean> = _dmConversationsLoading

    // ── DM Inbox overlay (Settings Update) — pick a conversation, view the full thread ──
    data class DmThreadState(
        val convo: DmConversation,
        val messages: List<BskyMessageView> = emptyList(),
        // Item 12: shared/quoted posts embedded in messages, keyed by message
        // id — parsed once when messages load rather than per-recomposition.
        val embeddedPosts: Map<String, DmEmbeddedPost> = emptyMap(),
        val loading: Boolean = true,
        val sending: Boolean = false,
        val cursor: String? = null,
        // Item 12 follow-up: infinite-scroll-up for older messages — separate
        // from `loading` (the initial/full-thread spinner) so scrolling up to
        // fetch more doesn't replace the whole thread view with a spinner.
        val loadingMore: Boolean = false,
        /** Group chats: every member by DID (names/avatars for each sender). */
        val members: Map<String, AuthorInfo> = emptyMap()
    )
    private val _dmInboxOpen = MutableStateFlow(false)
    val dmInboxOpen: StateFlow<Boolean> = _dmInboxOpen

    private val _dmThread = MutableStateFlow<DmThreadState?>(null)
    val dmThread: StateFlow<DmThreadState?> = _dmThread

    fun openDmInbox() {
        _dmInboxOpen.value = true
        loadDmConversations(silent = false)
        // Always refresh on open: one quick request for the chat list itself
        // (newest activity, unread counts), shown the moment it lands —
        // instead of only ever showing whatever was loaded at app start.
        refreshDmConvosQuick()
        if (com.mediaviewer.util.UiToggles.v3Ui && _bskyLoggedIn.value) readFriends()
    }

    fun closeDmInbox() {
        _dmInboxOpen.value = false; _dmThread.value = null
        if (com.mediaviewer.util.UiToggles.v3Ui) communities.close()
    }

    private var dmQuickRefreshJob: Job? = null
    /** Re-reads just the chat list (not mutuals/blocks/etc.) and merges it in. */
    fun refreshDmConvosQuick() {
        if (!_bskyLoggedIn.value || dmQuickRefreshJob?.isActive == true) return
        dmQuickRefreshJob = viewModelScope.launch(ioDispatcher) {
            bskyRepo.listConvos(bskyToken, _bskyDid.value).onSuccess { convos ->
                val openId = _dmThread.value?.convo?.convoId
                // (The chat list alone doesn't say who's a mutual: kept from
                // the last full load.)
                val mutualDids = _dmConversations.value.filter { it.isMutual }.mapTo(HashSet()) { it.member.did }
                val fresh = convos.map {
                    val c = if (it.convoId == openId) it.copy(unreadCount = 0) else it
                    if (!c.isGroup && c.member.did in mutualDids) c.copy(isMutual = true) else c
                }
                val haveDids = fresh.map { it.member.did }.toSet()
                // Mutuals you haven't chatted with yet stay listed after them.
                val rest = _dmConversations.value.filter { it.convoId.isBlank() && it.member.did !in haveDids }
                _dmConversations.value = fresh + rest
                runCatching {
                    prefs.setHubMutualsCache(com.mediaviewer.json.StellarJson.default.encodeToString<List<DmConversation>>(_dmConversations.value))
                }
            }
        }
    }

    /** Opening a chat reads it: clears its unread count here and on Bluesky. */
    private fun markConvoRead(convoId: String) {
        if (convoId.isBlank()) return
        if (_dmConversations.value.any { it.convoId == convoId && it.unreadCount > 0 }) {
            _dmConversations.value = _dmConversations.value.map { if (it.convoId == convoId) it.copy(unreadCount = 0) else it }
        }
        viewModelScope.launch(ioDispatcher) { bskyRepo.markConvoRead(bskyToken, _bskyDid.value, convoId) }
    }

    // ── Foreground tracking ──────────────────────────────────────────────────
    // Live polling (new DMs, the Inbox count) only runs while the app is on
    // screen — nothing ticks away in the background.
    @kotlin.concurrent.Volatile private var appInForeground = true
    /** The same, to wait on: the polls below sleep until the app is back
     *  instead of waking every few seconds to find it still away. */
    private val foregroundState = MutableStateFlow(true)
    val onScreen: StateFlow<Boolean> = foregroundState
    private suspend fun awaitForeground() { if (!appInForeground) foregroundState.first { it } }
    /** v4's homescreen says how many people have used Stellar and how many
     *  have it open (appview/src/online.js): while the app is open, it says so
     *  every few minutes, and hears both back. Only in v4, the one that shows them. */
    private var onlineJob: Job? = null
    private var nextOnlineAt = 0L
    private val onlineId: String by lazy {
        val p = platform.context.sharedPreferences("online")
        p.getString("id", null) ?: (1..32).map { "0123456789abcdef"[kotlin.random.Random.nextInt(16)] }.joinToString("").also { p.edit().putString("id", it).apply() }
    }
    private fun keepSayingOnline() {
        if (onlineJob?.isActive == true) return
        onlineJob = viewModelScope.launch(ioDispatcher) {
            while (appInForeground) {
                // (Back in the app before the wait was up: the rest of it first.)
                val early = nextOnlineAt - com.mediaviewer.platform.currentTimeMillis()
                if (early > 0) { delay(early); if (!appInForeground) break }
                // (The app has only just started: the account is still being
                // read. Not a ping, so looked at again soon, not in minutes.)
                if (!_bskyLoggedIn.value || !com.mediaviewer.util.UiToggles.v4Ui) { delay(5_000L); continue }
                // (As long as the AppView says: longer as more people are open,
                // so a day stays under Cloudflare's free plan. Five minutes when
                // it couldn't be asked.)
                var wait = 5 * 60L
                runCatching { appView.online(onlineId).body() }.getOrNull()?.let { r ->
                    r.every?.let { wait = it.toLong().coerceIn(5 * 60L, 26 * 60 * 60L) }
                    withContext(Dispatchers.Main) {
                        r.users?.let { com.mediaviewer.ui.StellarCounts.users = it }
                        r.online?.let { com.mediaviewer.ui.StellarCounts.online = it }
                    }
                }
                nextOnlineAt = com.mediaviewer.platform.currentTimeMillis() + wait * 1000L
                delay(wait * 1000L)
            }
        }
    }

    fun setAppForeground(foreground: Boolean) {
        val wasBackground = !appInForeground
        appInForeground = foreground
        foregroundState.value = foreground
        if (foreground) keepSayingOnline()
        if (foreground && wasBackground && _bskyLoggedIn.value) {
            adoptSavedSessionIfNewer()
            refreshInboxUnreadNow()
            refreshDmConvosQuick()
            // Hub list rows: reload any that went stale or came back empty
            // / failed while the app was away (each keeps its 5-minute rule).
            // (v3 has no Hub.)
            if (!com.mediaviewer.util.UiToggles.v3Ui) _hubLists.value.forEach { (uri, st) ->
                val empty = st.members.isEmpty() && st.posts.isEmpty()
                loadHubListIfNeeded(uri, force = empty || st.failed)
            }
        }
    }

    /**
     * The background notification check (Android) signs in on its own and,
     * when the access token has run out, renews the session — which gives
     * the account a NEW refresh token. Coming back to the app, the tokens
     * still in memory would then be dead ones, and the next renewal would
     * fail and sign you out. So whatever is saved wins if it's different.
     */
    private fun adoptSavedSessionIfNewer() {
        viewModelScope.launch {
            val savedDid = prefs.bskyDid.first()
            val access = prefs.bskyAccessJwt.first()
            val refresh = prefs.bskyRefreshJwt.first()
            if (savedDid == _bskyDid.value && !access.isNullOrBlank() && !refresh.isNullOrBlank() && refresh != bskyRefreshToken) {
                bskyToken = access
                bskyRefreshToken = refresh
            }
        }
    }

    // ── Inbox (Bluesky notifications, minus DMs — those live in the DM list) ─
    /** One row in the Inbox: a notification, or several of the same kind
     *  about the same post grouped together ("Sam and 3 others liked…"). */
    data class InboxItem(
        val key: String,
        val reason: String,
        val authors: List<AuthorInfo>,
        /** The post it's about: yours (likes/reposts) or theirs (replies…). */
        val postUri: String?,
        /** Text to preview under the headline. */
        val snippet: String,
        val thumbUrl: String?,
        val indexedAt: String,
        val isRead: Boolean,
        /** Likes/reposts: the post itself, drawn as a tile at the card's right. */
        val preview: MediaItem? = null,
        /** Several in one: each on its own (empty for a single one). */
        val parts: List<InboxPart> = emptyList()
    )
    class InboxPart(val author: AuthorInfo, val indexedAt: String, val isRead: Boolean)
    /** The Inbox's tabs: Bluesky's own, in its order, then Stellar's. (Not its
     *  Post Alerts: nothing here turns those on. They're in All.) Bluesky's
     *  app fills them from a request it asks others not to use yet
     *  (getGroupedNotifications), so they're made from the older one, which can
     *  be asked for some kinds only ([reasons]). */
    enum class InboxTab(val label: String, val reasons: List<String>? = null) {
        ALL("All"),
        /** (There's no asking for these: they're picked out of all of them.) */
        FOLLOWED("People I Follow"),
        REPLIES("Replies", listOf("reply", "quote", "mention")),
        FOLLOWS("Follows", listOf("follow")),
        /** What the AppView says of this account (see Moderation.notes). */
        STELLAR("From Stellar");

        fun has(n: BskyNotification) = when (this) {
            ALL -> true
            FOLLOWED -> n.author.viewer?.following != null
            STELLAR -> false
            else -> n.reason in reasons.orEmpty()
        }
    }
    /** What a tab has loaded so far. */
    private class InboxPages {
        var raw: List<BskyNotification> = emptyList()
        var cursor: String? = null
        /** Asked for since the Inbox was opened. */
        var fresh = false
        var job: Job? = null
    }
    private val _inboxOpen = MutableStateFlow(false)
    val inboxOpen: StateFlow<Boolean> = _inboxOpen
    private val _inboxTab = MutableStateFlow(InboxTab.ALL)
    val inboxTab: StateFlow<InboxTab> = _inboxTab
    private val _inboxItems = MutableStateFlow<Map<InboxTab, List<InboxItem>>>(emptyMap())
    val inboxItems: StateFlow<Map<InboxTab, List<InboxItem>>> = combine(_inboxItems, com.mediaviewer.util.BlockedAccounts.version) { tabs, _ ->
        tabs.mapValues { (_, list) -> list.mapNotNull { item ->
            val visible = item.authors.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.did) }
            when {
                visible.isEmpty() && item.authors.isNotEmpty() -> null
                visible.size == item.authors.size -> item
                else -> item.copy(
                    authors = visible,
                    parts = item.parts.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) }.takeIf { it.size > 1 }.orEmpty()
                )
            }
        } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val _inboxLoading = MutableStateFlow<Set<InboxTab>>(emptySet())
    val inboxLoading: StateFlow<Set<InboxTab>> = _inboxLoading
    /** The tabs that have everything there is. */
    private val _inboxEnded = MutableStateFlow<Set<InboxTab>>(emptySet())
    val inboxEnded: StateFlow<Set<InboxTab>> = _inboxEnded
    private val _inboxUnreadCount = MutableStateFlow(0)
    val inboxUnreadCount: StateFlow<Int> = _inboxUnreadCount
    private var inboxPages = InboxTab.entries.associateWith { InboxPages() }
    /** When the Inbox was last looked at before this time: opening it marks
     *  everything seen, and the tabs opened after that still show what's new. */
    private var inboxSeenAt: String? = null
    private var inboxPollingJob: Job? = null

    /** The Hub's Inbox badge: Bluesky's own unread count, checked once a
     *  minute while the app is open — one small request, answered by the
     *  AppView directly (see BlueskyRepository.viaService), never a fetch of
     *  the notifications themselves. The list is only loaded when you open
     *  the Inbox. */
    fun startInboxPolling() {
        if (inboxPollingJob?.isActive == true || !_bskyLoggedIn.value) return
        inboxPollingJob = viewModelScope.launch(ioDispatcher) {
            var tick = 0
            while (_bskyLoggedIn.value) {
                awaitForeground()
                if (appInForeground) {
                    if (!_inboxOpen.value) {
                        val before = _inboxUnreadCount.value
                        bskyRepo.getNotificationUnreadCount(bskyToken, _bskyDid.value).onSuccess {
                            _inboxUnreadCount.value = it
                            // (Not on the very first check after opening the app.)
                            if (tick > 0 && it > before) announceInboxActivity(it - before)
                        }
                    }
                    // (An invitation, a few times a day at most.)
                    com.mediaviewer.util.Moderation.learnMe(every = 6 * 60 * 60_000L)
                    // The chat list's unread counts: right at app start, then
                    // every 2 minutes (new messages in between are counted
                    // live by the DM poll) — so the DMs badge is right
                    // even if the DM list is never opened. (v3 doesn't poll
                    // for messages just for the badge: it's every minute.)
                    if (tick % 2 == 0 || !dmLiveWanted()) refreshDmConvosQuick()
                    tick++
                }
                delay(if (com.mediaviewer.util.LocalData.batterySaverActive) 240_000 else 60_000)
            }
        }
    }

    /** In-app notifications are a supporter benefit, switched by the same
     *  two toggles as the device notifications. */
    private fun inAppNotifications(dm: Boolean): Boolean =
        com.mediaviewer.util.Supporter.active &&
            (if (dm) com.mediaviewer.util.LocalData.notifyDms else com.mediaviewer.util.LocalData.notifyInbox)

    private fun inboxReasonText(reason: String): String = when (reason) {
        "like", "like-via-repost" -> "liked your post"
        "repost", "repost-via-repost" -> "reposted your post"
        "follow" -> "followed you"
        "mention" -> "mentioned you"
        "reply" -> "replied to you"
        "quote" -> "quoted your post"
        else -> "sent you a notification"
    }

    /** The Inbox's unread count just went up while you're somewhere else
     *  in the app: says what the newest one is (one small request). */
    private suspend fun announceInboxActivity(added: Int) {
        if (_inboxOpen.value || !inAppNotifications(dm = false)) return
        val newest = bskyRepo.listNotifications(bskyToken, _bskyDid.value, limit = 5).getOrNull()
            ?.notifications?.filter { !it.isRead }?.maxByOrNull { it.indexedAt } ?: return
        val who = newest.author.displayName?.ifBlank { null } ?: newest.author.handle
        val what = inboxReasonText(newest.reason)
        com.mediaviewer.util.InAppNotices.show(
            title = if (added > 1) "$added new notifications" else who,
            text = if (added > 1) "$who $what, and ${added - 1} more" else what.replaceFirstChar { it.uppercase() },
            avatarUrl = newest.author.avatar,
            link = "inbox", did = newest.author.did
        )
    }

    /** Opens a chat by its id (a tapped notification or a home-screen
     *  widget) — over whatever is showing. */
    fun openDmFromLink(convoId: String) {
        if (!_bskyLoggedIn.value || convoId.isBlank()) return
        viewModelScope.launch {
            _dmInboxOpen.value = true
            var convo = _dmConversations.value.firstOrNull { it.convoId == convoId }
            if (convo == null) {
                // (A cold start: the chat list isn't in memory yet.)
                convo = withContext(ioDispatcher) { bskyRepo.listConvos(bskyToken, _bskyDid.value).getOrNull() }
                    ?.also { fresh -> if (_dmConversations.value.none { it.convoId.isNotBlank() }) _dmConversations.value = fresh }
                    ?.firstOrNull { it.convoId == convoId }
            }
            if (convo != null) openDmThread(convo) else openDmInbox()
        }
    }

    private fun refreshInboxUnreadNow() {
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.getNotificationUnreadCount(bskyToken, _bskyDid.value).onSuccess { if (!_inboxOpen.value) _inboxUnreadCount.value = it }
        }
    }

    /** [on]: that tab, instead of the one it was left on. */
    fun openInbox(on: InboxTab? = null) {
        if (!_bskyLoggedIn.value) return
        _inboxOpen.value = true
        // (v3 comes back to the tab it was left on.)
        if (on != null || !com.mediaviewer.util.UiToggles.v3Ui) _inboxTab.value = on ?: InboxTab.ALL
        inboxPages.values.forEach { it.fresh = false }
        // Whatever was prefetched/last loaded shows straight away; the first
        // page is refreshed underneath it.
        loadInbox(InboxTab.ALL, reset = true)
        if (_inboxTab.value != InboxTab.ALL) loadInbox(_inboxTab.value, reset = true)
    }

    /** Only the tabs that get opened are ever asked for. */
    fun openInboxTab(tab: InboxTab) {
        _inboxTab.value = tab
        if (!inboxPages.getValue(tab).fresh) loadInbox(tab, reset = true)
    }

    /** Warms the Inbox's first page in the background (without marking
     *  anything seen) so opening it is instant. */
    private fun prefetchInbox() {
        if (!_bskyLoggedIn.value || !_inboxItems.value[InboxTab.ALL].isNullOrEmpty()) return
        loadInbox(InboxTab.ALL, reset = true, markSeen = false)
    }

    /** Subject posts ("liked your post: …") already looked up, by URI, so
     *  paging or refreshing never fetches the same post twice. */
    private val inboxPostCache = com.mediaviewer.platform.ConcurrentHashMap<String, BskyPost>()

    fun closeInbox() { _inboxOpen.value = false }

    fun loadMoreInbox() {
        val tab = _inboxTab.value
        val pages = inboxPages.getValue(tab)
        if (pages.job?.isActive != true && pages.cursor != null) loadInbox(tab, reset = false)
    }

    private fun forgetInbox() {
        inboxPages.values.forEach { it.job?.cancel() }
        inboxPages = InboxTab.entries.associateWith { InboxPages() }
        inboxSeenAt = null
        _inboxTab.value = InboxTab.ALL
        _inboxUnreadCount.value = 0
        _inboxItems.value = emptyMap(); _inboxLoading.value = emptySet(); _inboxEnded.value = emptySet()
        inboxPostCache.clear()
    }

    private fun loadInbox(tab: InboxTab, reset: Boolean, markSeen: Boolean = tab == InboxTab.ALL) {
        if (tab == InboxTab.STELLAR) return
        val all = inboxPages.getValue(InboxTab.ALL)
        val pages = inboxPages.getValue(tab)
        if (pages.job?.isActive == true) {
            // A refresh on open while the background prefetch is still going:
            // let it finish, then just mark everything seen.
            if (reset && markSeen) viewModelScope.launch(ioDispatcher) {
                pages.job?.join()
                _inboxUnreadCount.value = 0
                bskyRepo.markNotificationsSeen(bskyToken, _bskyDid.value)
            }
            return
        }
        _inboxLoading.update { it + tab }
        pages.job = viewModelScope.launch(ioDispatcher) {
            fun millis(iso: String) = runCatching { com.mediaviewer.platform.parseIsoInstantMillis(iso) }.getOrNull()
            suspend fun rows(raw: List<BskyNotification>, fetchMissing: Boolean): List<InboxItem> {
                // (What's new was new when the Inbox was opened, not when this
                // tab was.)
                val seen = inboxSeenAt?.let(::millis)
                val list = if (seen == null) raw
                    else raw.map { n -> millis(n.indexedAt)?.let { n.copy(isRead = it <= seen) } ?: n }
                return buildInboxItems(list, fetchMissing, together = tab != InboxTab.FOLLOWS)
            }
            fun show(items: List<InboxItem>) { if (inboxPages[tab] === pages) _inboxItems.update { it + (tab to items) } }
            try {
                if (reset && tab != InboxTab.ALL) {
                    // What's in All already is there at once.
                    if (pages.raw.isEmpty()) all.raw.filter(tab::has).takeIf { it.isNotEmpty() }?.let { show(rows(it, fetchMissing = false)) }
                    all.job?.join()
                }
                // Smaller first page (30) so the list appears quickly; more
                // pages load as you scroll. People I Follow has to look
                // through everything, so it reads on until there's enough to
                // show, and gives up after five pages with nobody in them.
                val found = mutableListOf<BskyNotification>()
                var cursor = if (reset) null else pages.cursor
                var asked = 0
                do {
                    val answer = bskyRepo.listNotifications(
                        bskyToken, _bskyDid.value, cursor, limit = if (tab == InboxTab.FOLLOWED) 100 else if (reset) 30 else 40, reasons = tab.reasons
                    )
                    val page = answer.getOrNull()
                    if (page == null) {
                        // (What was found before that is still worth showing.)
                        if (asked > 0) break
                        if (_inboxItems.value[tab].isNullOrEmpty() && _inboxOpen.value) _errorMessage.value = "Couldn't load your inbox: ${answer.exceptionOrNull()?.message}"
                        return@launch
                    }
                    if (inboxPages[tab] !== pages) return@launch
                    if (reset && tab == InboxTab.ALL) page.seenAt?.let { inboxSeenAt = it }
                    found += page.notifications.filter(tab::has)
                    cursor = page.cursor
                    asked++
                } while (tab == InboxTab.FOLLOWED && cursor != null && found.size < 15 && asked < 5)
                if (reset && markSeen) {
                    // Opening the Inbox is "seeing" it, same as Bluesky —
                    // sent off on its own, never holding the list up.
                    _inboxUnreadCount.value = 0
                    viewModelScope.launch(ioDispatcher) { bskyRepo.markNotificationsSeen(bskyToken, _bskyDid.value) }
                }
                // Read again from the top, with older ones loaded before: they
                // go on after it, so the list stays where it was left.
                val old = pages.raw
                val meets = if (reset) found.lastOrNull()?.let { last -> old.indexOfFirst { it.uri == last.uri && it.reason == last.reason } } ?: -1 else -1
                if (meets >= 0) pages.raw = found + old.drop(meets + 1)
                else {
                    pages.cursor = cursor.takeIf { found.isNotEmpty() || tab == InboxTab.ALL }
                    pages.raw = if (reset) found else old + found
                }
                pages.fresh = true
                _inboxEnded.update { if (pages.cursor == null) it + tab else it - tab }
                // Show the rows right away with whatever previews are already
                // known, then fill the rest in once their posts arrive.
                show(rows(pages.raw, fetchMissing = false))
                val before = inboxPostCache.size
                val rebuilt = rows(pages.raw, fetchMissing = true)
                if (inboxPostCache.size != before) show(rebuilt)
            } finally {
                if (inboxPages[tab] === pages) _inboxLoading.update { it - tab }
            }
        }
    }

    /** [together]: everyone who followed you in a row is one of them. */
    private suspend fun buildInboxItems(raw: List<BskyNotification>, fetchMissing: Boolean, together: Boolean = true): List<InboxItem> {
        fun author(a: BskyNotificationAuthor) = AuthorInfo(
            did = a.did, handle = a.handle, displayName = a.displayName?.takeIf { it.isNotBlank() } ?: a.handle, avatarUrl = a.avatar
        )
        fun recordText(n: BskyNotification) = runCatching { n.record?.asJsonObject?.get("text")?.asString }.getOrNull().orEmpty()
        // A like or repost of your repost points at the repost (reasonSubject);
        // the post itself is the like/repost record's own subject.
        fun subjectUri(n: BskyNotification): String? =
            if (n.reason.endsWith("-via-repost")) runCatching { n.record?.asJsonObject?.getAsJsonObject("subject")?.get("uri")?.asString }.getOrNull()
                ?: n.reasonSubject
            else n.reasonSubject
        val groupable = setOf("like", "repost", "follow", "like-via-repost", "repost-via-repost", "starterpack-joined")
        // Consecutive notifications of the same kind about the same post
        // become one row, like Bluesky's own list.
        val groups = mutableListOf<MutableList<BskyNotification>>()
        for (n in raw) {
            val last = groups.lastOrNull()?.firstOrNull()
            if (last != null && n.reason in groupable && (together || n.reason != "follow") && last.reason == n.reason && last.reasonSubject == n.reasonSubject) {
                groups.last().add(n)
            } else groups.add(mutableListOf(n))
        }
        // The posts likes/reposts are about — one batched lookup.
        val subjectUris = groups.mapNotNull { g -> g.first().takeIf { it.reason in groupable && it.reason != "follow" }?.let(::subjectUri) }
            .filter { it.contains("app.bsky.feed.post") }
        val missing = subjectUris.distinct().filterNot { inboxPostCache.containsKey(it) }
        if (fetchMissing && missing.isNotEmpty()) {
            inboxPostCache.putAll(bskyRepo.getPostsByUri(bskyToken, _bskyDid.value, missing))
        }
        val posts: Map<String, BskyPost> = inboxPostCache
        return groups.map { g ->
            val first = g.first()
            val subjectUri = subjectUri(first)?.takeIf { it.contains("app.bsky.feed.post") }
            val subject = subjectUri?.let { posts[it] }
            val isPostAbout = first.reason in setOf("reply", "mention", "quote", "subscribed-post")
            val thumb = subject?.embed?.let { e ->
                e.images?.firstOrNull()?.thumb ?: e.items?.firstOrNull()?.thumb ?: e.thumbnail
            }
            InboxItem(
                key = first.uri + "|" + first.reason,
                reason = first.reason,
                authors = g.map { author(it.author) }.distinctBy { it.did },
                postUri = if (isPostAbout) first.uri else subjectUri,
                snippet = if (isPostAbout) recordText(first) else subject?.record?.text.orEmpty(),
                thumbUrl = thumb,
                indexedAt = first.indexedAt,
                isRead = g.all { it.isRead },
                preview = if (first.reason.startsWith("like") || first.reason.startsWith("repost")) subject?.let { bskyRepo.postPreviewItem(it) } else null,
                parts = if (g.size > 1) g.map { InboxPart(author(it.author), it.indexedAt, it.isRead) } else emptyList()
            )
        }
    }

    /** Opens the post an Inbox row is about. A reply opens as its thread:
     *  the original post, with its comments open and the reply picked out. */
    fun openInboxPost(uri: String) {
        viewModelScope.launch(ioDispatcher) {
            val root = runCatching { bskyRepo.replyRootOf(bskyToken, _bskyDid.value, uri) }.getOrNull()
            val rootItems = root?.let { bskyRepo.getPostItems(bskyToken, _bskyDid.value, listOf(it.uri)) }.orEmpty()
            val items = rootItems.ifEmpty { bskyRepo.getPostItems(bskyToken, _bskyDid.value, listOf(uri)) }
            if (items.isEmpty()) { showToast("Post unavailable"); return@launch }
            val asThread = rootItems.isNotEmpty()
            withContext(Dispatchers.Main) {
                com.mediaviewer.ui.CommentFocus.uri = if (asThread) uri else null
                com.mediaviewer.ui.CommentFocus.postUri = if (asThread) items.first().postUri else null
            }
            _currentIndex.value = 0
            leaveFeedPages()
            feedCursor = null
            activeFeedMode = ActiveFeedMode.FRIENDS
            activeFeedActorDid = null
            _mediaItems.value = filterHidden(items)
            _navDirection.value = 0
            _inboxOpen.value = false
            _screenState.value = ScreenState.FEED
            if (asThread) withContext(Dispatchers.Main) { setScreen(ScreenState.COMMENTS) }
        }
    }

    // ── Starting chats / groups ──────────────────────────────────────────────
    /** The "New chat" popup: null = closed. */
    data class NewChatState(
        val group: Boolean = false,
        val preselected: List<AuthorInfo> = emptyList()
    )
    /** A person in the New chat popup, and whether they can be messaged
     *  (their Bluesky "who can message me" setting, blocks). */
    data class ChatCandidate(val author: AuthorInfo, val canMessage: Boolean)

    private val _newChatState = MutableStateFlow<NewChatState?>(null)
    val newChatState: StateFlow<NewChatState?> = _newChatState
    private val _chatCandidates = MutableStateFlow<List<ChatCandidate>>(emptyList())
    val chatCandidates: StateFlow<List<ChatCandidate>> = combine(_chatCandidates, com.mediaviewer.util.BlockedAccounts.version) { list, _ ->
        list.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _chatSearching = MutableStateFlow(false)
    val chatSearching: StateFlow<Boolean> = _chatSearching
    private val _creatingChat = MutableStateFlow(false)
    val creatingChat: StateFlow<Boolean> = _creatingChat

    fun openNewChat(group: Boolean = false, preselected: List<AuthorInfo> = emptyList()) {
        if (!_bskyLoggedIn.value) return
        _newChatState.value = NewChatState(group, preselected)
        // Fresh follow list every time the popup opens (cheap: one page).
        chatSuggestionsJob?.cancel()
        chatSuggestionPool = emptyList(); chatSuggestionCursor = null; chatSuggestionsLoaded = false
        searchChatCandidates("")
    }
    fun setNewChatGroupMode(group: Boolean) {
        _newChatState.value = _newChatState.value?.copy(group = group)
        if (lastChatQuery.isEmpty()) publishChatSuggestions()
    }
    fun closeNewChat() { if (!_creatingChat.value) _newChatState.value = null }

    private var chatSearchJob: Job? = null
    private var lastChatQuery = ""
    // "Suggested": the accounts you follow, newest follow first, exactly like
    // Bluesky's own New chat sheet (InitiateChatFlow) — kept only when they
    // can actually be messaged (or added to a group, in group mode).
    private var chatSuggestionPool: List<BskyActorBasic> = emptyList()
    private var chatSuggestionCursor: String? = null
    private var chatSuggestionsLoaded = false
    private var chatSuggestionsJob: Job? = null

    private fun publishChatSuggestions() {
        val group = _newChatState.value?.group == true
        _chatCandidates.value = chatSuggestionPool
            .filter { if (group) it.canBeAddedToGroup else it.canBeMessaged }
            .distinctBy { it.did }
            .map { a ->
                ChatCandidate(
                    AuthorInfo(did = a.did, handle = a.handle, displayName = a.displayName?.takeIf { it.isNotBlank() } ?: a.handle, avatarUrl = a.avatar),
                    canMessage = true
                )
            }
    }

    /** Loads the next page(s) of follows for the Suggested list. Keeps going
     *  until a page adds at least a screenful of messageable people, since
     *  many follows may not accept messages. */
    fun loadMoreChatSuggestions() {
        if (chatSuggestionsJob?.isActive == true) return
        if (chatSuggestionsLoaded && chatSuggestionCursor == null) return
        chatSuggestionsJob = viewModelScope.launch(ioDispatcher) {
            if (_chatCandidates.value.isEmpty()) _chatSearching.value = true
            var added = 0
            var pages = 0
            do {
                val res = bskyRepo.getFollowsForChat(bskyToken, _bskyDid.value, chatSuggestionCursor)
                val page = res.getOrNull() ?: break
                chatSuggestionsLoaded = true
                chatSuggestionCursor = page.second
                chatSuggestionPool = chatSuggestionPool + page.first
                added += page.first.count { it.canBeMessaged }
                pages++
                if (lastChatQuery.isEmpty()) publishChatSuggestions()
            } while (chatSuggestionCursor != null && added < 20 && pages < 5)
            if (lastChatQuery.isEmpty()) _chatSearching.value = false
        }
    }

    /** Blank query: suggestions (the people you follow, newest first). */
    fun searchChatCandidates(query: String) {
        chatSearchJob?.cancel()
        val q = query.trim()
        lastChatQuery = q
        if (q.isEmpty()) {
            if (chatSuggestionsLoaded) {
                publishChatSuggestions()
                _chatSearching.value = chatSuggestionsJob?.isActive == true && _chatCandidates.value.isEmpty()
            } else {
                _chatCandidates.value = emptyList()
                loadMoreChatSuggestions()
            }
            return
        }
        chatSearchJob = viewModelScope.launch(ioDispatcher) {
            delay(250) // typing debounce
            _chatSearching.value = true
            bskyRepo.searchActorsTypeahead(bskyToken, _bskyDid.value, q).onSuccess { actors ->
                val me = _bskyDid.value
                val existing = _dmConversations.value.filter { it.convoId.isNotBlank() && !it.isGroup }.map { it.member.did }.toSet()
                val list = actors.filter { it.did != me }.map { a ->
                    val blocked = a.viewer?.blockedBy == true || a.viewer?.blocking != null
                    // Same rule Bluesky's own app uses: "everyone", or
                    // "people I follow" when they follow you; an existing
                    // chat can always be reopened.
                    val can = !blocked && (a.did in existing || when (a.allowIncomingChat) {
                        "all" -> true
                        "none" -> false
                        else -> a.viewer?.followedBy != null
                    })
                    ChatCandidate(
                        AuthorInfo(did = a.did, handle = a.handle, displayName = a.displayName?.takeIf { it.isNotBlank() } ?: a.handle, avatarUrl = a.avatar),
                        can
                    )
                }
                // Available first, then the ones that can't be messaged.
                _chatCandidates.value = list.filter { it.canMessage } + list.filterNot { it.canMessage }
            }
            _chatSearching.value = false
        }
    }

    /** Opens (or starts) a 1:1 chat from the New chat popup. */
    fun startChatWith(author: AuthorInfo) {
        _newChatState.value = null
        openDmWithProfile(author)
    }

    /** Creates a Bluesky group chat and opens it. */
    fun createGroupChat(name: String, members: List<AuthorInfo>) {
        if (_creatingChat.value || members.isEmpty()) return
        _creatingChat.value = true
        viewModelScope.launch(ioDispatcher) {
            val groupName = name.trim().ifBlank { members.take(3).joinToString(", ") { it.displayName.substringBefore(' ') } }.take(50)
            bskyRepo.createGroup(bskyToken, _bskyDid.value, members.map { it.did }, groupName)
                .onSuccess { convo ->
                    val dm = bskyRepo.conversationFor(convo, _bskyDid.value).let {
                        // Everyone just added, for the avatars straight away.
                        if (it.groupMembers.size < members.size) it.copy(groupMembers = members, memberCount = maxOf(it.memberCount, members.size + 1)) else it
                    }
                    _dmConversations.value = listOf(dm) + _dmConversations.value.filter { it.convoId != dm.convoId }
                    _newChatState.value = null
                    _dmInboxOpen.value = true
                    openDmThread(dm)
                }
                .onFailure { e ->
                    val msg = e.message.orEmpty()
                    _errorMessage.value = when {
                        "NotFollowedBySender" in msg -> "Some of them only accept group invites from people they follow."
                        "UserForbidsGroups" in msg -> "Someone you picked doesn't allow group chats."
                        "NewAccountCannotCreateGroup" in msg -> "Your account is too new to create group chats yet."
                        "Blocked" in msg -> "You can't add someone you've blocked (or who blocked you)."
                        else -> "Couldn't create the group: ${msg.take(120)}"
                    }
                }
            _creatingChat.value = false
        }
    }

    // ── Compose Post (upload flow — Hub "+" -> "Post") ──────────────────────
    // See ComposePostScreen.kt for the full composer UI. Submitting is wired
    // through here rather than straight from the screen so the screen itself
    // stays a plain, stateless-ish presentation layer — same pattern as every
    // other overlay in this app (DM inbox, Search, Reply).
    private val _composePostOpen = MutableStateFlow(false)
    val composePostOpen: StateFlow<Boolean> = _composePostOpen

    private val _composePostSubmitting = MutableStateFlow(false)
    val composePostSubmitting: StateFlow<Boolean> = _composePostSubmitting

    // Item 10: the title page's "Review" bar opens the composer straight
    // into Review mode/status for one specific title — this is that
    // title's own carried state, read by ComposePostScreen (see
    // reviewTarget param) so it knows to force REVIEW mode and grey out
    // the other mode buttons the moment it opens.
    private val _reviewComposeTarget = MutableStateFlow<TitleSearchResult?>(null)
    val reviewComposeTarget: StateFlow<TitleSearchResult?> = _reviewComposeTarget

    fun openComposePost() {
        if (_composeTucked.value) { _composeTucked.value = false; return }
        _blogEditDraft.value = null; _composePostOpen.value = true
    }

    // ── v3's dock ───────────────────────────────────────────────────────
    /** The composer is open behind another dock tab: Create brings the post
     *  in progress back as it was. */
    private val _composeTucked = MutableStateFlow(false)
    val composeTucked: StateFlow<Boolean> = _composeTucked
    /** Goes up when something else opens the composer (a review, a photo, an
     *  edit) over a tucked-away post, so it starts as that, not as the post. */
    private val _composeSerial = MutableStateFlow(0)
    val composeSerial: StateFlow<Int> = _composeSerial
    private fun composeAfresh() {
        if (!_composeTucked.value) return
        _composeTucked.value = false
        _composeSerial.value++
    }

    /** Leaves every page and popup for the Hub's main page, keeping a post
     *  in progress (see [composeTucked]). */
    private fun dockToHub() {
        if (_composePostOpen.value) _composeTucked.value = true
        com.mediaviewer.ui.LocalOverlays.closeAll()
        com.mediaviewer.ui.Dock.menuPage = null
        com.mediaviewer.ui.Dock.keepPlace = null
        dismissSendPopup(); dismissQuoteRepost(); dismissListPicker(); dismissReport()
        closeNewChat(); closeListMembers(); closeBlockedAccounts(); closeLivePlayer()
        closeSearch()
        _searchHiddenBehindFeed.value = false
        _dmHiddenBehindFeed.value = false
        closeDmInbox(); closeInbox(); communities.close()
        // (Leaving a feed opened from a profile lands on that profile first,
        // so it can take a few rounds.)
        var guard = 0
        com.mediaviewer.ui.StackFlight.atOnce {
            do closeAllProfilesForSettings()
            while ((_profileOverlay.value != null || _screenState.value != ScreenState.SETTINGS) && guard++ < 6)
        }
    }

    /** The dock's tab that what's on screen is part of: the one it was opened
     *  from, until that's been left for the homescreen. */
    fun dockTabHere(): com.mediaviewer.ui.DockTab = when {
        _composePostOpen.value && !_composeTucked.value -> com.mediaviewer.ui.DockTab.CREATE
        _inboxOpen.value -> com.mediaviewer.ui.DockTab.INBOX
        _dmInboxOpen.value -> com.mediaviewer.ui.DockTab.DMS
        com.mediaviewer.ui.Dock.menuPage != null -> com.mediaviewer.ui.DockTab.PROFILE
        _profileOverlay.value == null && _screenState.value == ScreenState.SETTINGS && !_searchOpen.value -> com.mediaviewer.ui.DockTab.HOME
        else -> com.mediaviewer.ui.Dock.tab.takeIf { it != com.mediaviewer.ui.DockTab.CREATE } ?: com.mediaviewer.ui.DockTab.HOME
    }

    /** A page of your profile's menu is said to be open, but the homescreen is
     *  what's showing. The Profile tab must never be left, or kept, like that:
     *  it would show the homescreen for good. */
    private fun menuPageIsGone(): Boolean = com.mediaviewer.ui.Dock.menuPage != null && dockTabHere() == com.mediaviewer.ui.DockTab.PROFILE &&
        _screenState.value == ScreenState.SETTINGS && _profileOverlay.value == null && !_searchOpen.value &&
        !com.mediaviewer.ui.SettingsPages.showing && com.mediaviewer.ui.Dock.settingsRequest == null

    /** A profile that something else was open over is shown again. What was
     *  still being read then never arrived (only the open profile's does), and
     *  a tab left as "loading" never loads anything more: it's asked again. */
    private fun showProfileAgain(overlay: ProfileOverlayState?) {
        val waiting = overlay?.tabStates.orEmpty().filterValues { it.loading }.keys
        _profileOverlay.value = overlay?.copy(tabStates = overlay.tabStates.mapValues { (_, t) -> if (t.loading) t.copy(loading = false) else t })
        waiting.forEach { loadProfileTab(it, reset = true) }
    }

    /** Where one of the dock's tabs was left: every page that was open in it,
     *  the post it was on and what that was scrolled through. */
    private inner class TabPlace {
        val did = _bskyDid.value
        val screen = _screenState.value.let { if (it == ScreenState.COMMENTS) ScreenState.FEED else it }
        val overlay = _profileOverlay.value
        val inbox = _inboxOpen.value
        val dms = _dmInboxOpen.value
        val thread = _dmThread.value?.convo
        val space = communities.spaceOpen
        private val items = _mediaItems.value
        private val index = _currentIndex.value
        private val cursor = feedCursor
        private val author = _authorFeedState.value
        private val mode = activeFeedMode
        private val actor = activeFeedActorDid
        private val feed = _selectedFeedUri.value
        private val seen = localFeedSeen.toSet()
        private val under = screenUnderProfilePost
        private val fromGrid = postFromGrid
        private val fromStack = feedStackOpen
        private val profileReturn = profileFeedReturn
        private val external = externalFeedUri
        private val rowKey = homeRowExploreKey
        private val rowReturn = homeRowExploreReturn
        private val rowStyle = _exploreFeedStyle.value
        private val rowSorted = feedSorted?.takeIf { it.order.isNotEmpty() }
        private val rowSort = if (rowSorted != null) _feedSort.value else feedSortOwn
        private val rowSortOwn = feedSortOwn
        private val folder = _bookmarkFolderId.value
        private val source = pagerSource
        private val sourceFirst = pagerSourceFirstId
        private val sourceFollow = pagerFollow
        private val search = _searchState.value
        private val searchOpen = _searchOpen.value
        private val searchBehindPost = _searchHiddenBehindPost.value
        private val searchBehindFeed = _searchHiddenBehindFeed.value
        private val dmsBehindFeed = _dmHiddenBehindFeed.value
        private val savedStacks = com.mediaviewer.ui.LocalOverlays.savedStacks
        private val menuPage = com.mediaviewer.ui.Dock.menuPage
        private val grid = com.mediaviewer.ui.GridScrollMemory.keep()

        /** Something else has been shown since. */
        val disturbed: Boolean get() = (inbox && !_inboxOpen.value) || (dms && !_dmInboxOpen.value) || (searchOpen && !_searchOpen.value) || activeFeedMode != mode || activeFeedActorDid != actor || homeRowExploreKey != rowKey || profileFeedReturn !== profileReturn ||
            _screenState.value != screen || _mediaItems.value.firstOrNull()?.id != items.firstOrNull()?.id

        /** More than the tab's own first page, which opens by itself. (A feed
         *  left before its first posts were in is opened again instead.) */
        val worthKeeping = when {
            did != _bskyDid.value -> false
            screen != ScreenState.SETTINGS && items.isEmpty() && !savedStacks && openPeople() == null -> false
            overlay?.loadingProfile == true -> false
            screen != ScreenState.SETTINGS || searchOpen || menuPage != null || thread != null || space -> true
            overlay == null -> false
            else -> overlay.parent != null || overlay.stackOpen || overlay.openBlog != null || overlay.openReview != null || overlay.openTitle != null ||
                overlay.author.did != did
        }

        fun comeBack() {
            feedLoadGeneration++
            isLoadingMore = false
            _isLoading.value = false
            _mediaItems.value = items
            _currentIndex.value = index
            feedCursor = cursor
            _authorFeedState.value = author
            activeFeedMode = mode
            activeFeedActorDid = actor
            _selectedFeedUri.value = feed
            localFeedSeen.clear(); localFeedSeen += seen
            screenUnderProfilePost = under
            postFromGrid = fromGrid
            feedStackOpen = fromStack
            profileFeedReturn = profileReturn
            externalFeedUri = external
            homeRowExploreKey = rowKey
            homeRowExploreReturn = rowReturn
            _exploreFeedStyle.value = rowStyle
            startFeedSort(null)
            feedSortOwn = rowSortOwn; _feedSort.value = rowSort; feedSorted = rowSorted
            _bookmarkFolderId.value = folder
            pagerSource = source
            pagerSourceFirstId = sourceFirst
            _searchState.value = search.copy(loading = false, loadingMorePosts = false, e621Loading = false)
            _searchOpen.value = searchOpen
            _searchHiddenBehindPost.value = searchBehindPost
            _searchHiddenBehindFeed.value = searchBehindFeed
            _dmHiddenBehindFeed.value = dmsBehindFeed
            com.mediaviewer.ui.LocalOverlays.showSavedStacks(savedStacks)
            com.mediaviewer.ui.Dock.menuPage = menuPage
            // (Home closes Settings, which can still be under what was open.)
            if (menuPage == com.mediaviewer.ui.ProfileMenuItem.SETTINGS && screen == ScreenState.SETTINGS && !com.mediaviewer.ui.SettingsPages.showing)
                com.mediaviewer.ui.Dock.settingsRequest = com.mediaviewer.ui.SettingsTab.SETTINGS
            grid()
            showProfileAgain(overlay)
            // (It stopped following its list once something else was open.)
            if (currentPagerSource() != PagerSource.FEED) sourceFollow?.invoke()
            _navDirection.value = 0
            _screenState.value = screen
            if (rowKey != null) followHomeRow(rowKey)
            if (inbox) openInbox()
            if (dms) {
                if (space) communities.showSpace()
                openDmInbox()
                thread?.let(::openDmThread)
            }
        }
    }
    private val tabPlaces = HashMap<com.mediaviewer.ui.DockTab, TabPlace>()

    fun openDockTab(tab: com.mediaviewer.ui.DockTab) {
        if (!_bskyLoggedIn.value) return
        if (menuPageIsGone()) { com.mediaviewer.ui.Dock.menuPage = null; com.mediaviewer.ui.Dock.tab = com.mediaviewer.ui.DockTab.HOME }
        val here = dockTabHere()
        // Tapped again, the tab it's on: closed and opened from its start
        // (where it was is forgotten, not kept for later).
        if (tab == here) {
            if (tab == com.mediaviewer.ui.DockTab.CREATE) return
            tapHaptic()
            com.mediaviewer.ui.Dock.taps++
            tabPlaces.remove(tab)
            closeDmThread()
            dockToHub()
            com.mediaviewer.ui.Dock.menuPage = null
            when (tab) {
                com.mediaviewer.ui.DockTab.HOME -> { com.mediaviewer.ui.Dock.homeRequest++; com.mediaviewer.ui.Dock.homeFromTop++ }
                com.mediaviewer.ui.DockTab.INBOX -> openInbox()
                com.mediaviewer.ui.DockTab.DMS -> openDmInbox()
                else -> openOwnProfile()
            }
            return
        }
        tapHaptic()
        com.mediaviewer.ui.Dock.taps++
        if (here != com.mediaviewer.ui.DockTab.CREATE) {
            com.mediaviewer.ui.Dock.keepPlace?.invoke()
            tabPlaces[here] = TabPlace()
        }
        // (Its messages are kept, to be there right away on coming back.)
        closeDmThread()
        dockToHub()
        com.mediaviewer.ui.Dock.tab = tab
        val place = tabPlaces.remove(tab)?.takeIf { it.worthKeeping }
        when {
            tab == com.mediaviewer.ui.DockTab.CREATE -> openComposePost()
            place != null -> com.mediaviewer.ui.StackFlight.atOnce { place.comeBack() }
            tab == com.mediaviewer.ui.DockTab.HOME -> com.mediaviewer.ui.Dock.homeRequest++
            tab == com.mediaviewer.ui.DockTab.INBOX -> openInbox()
            tab == com.mediaviewer.ui.DockTab.DMS -> openDmInbox()
            else -> openOwnProfile()
        }
    }

    /** The plus above your accounts, from holding the dock's Profile: Settings'
     *  Accounts, ready for a handle. */
    fun openAddAccount() {
        if (!_bskyLoggedIn.value) return
        com.mediaviewer.ui.PageSlide.go(forward = true) {
            // (The tab it was opened over stays as it was left.)
            val here = dockTabHere()
            if (here != com.mediaviewer.ui.DockTab.PROFILE && here != com.mediaviewer.ui.DockTab.CREATE) {
                com.mediaviewer.ui.Dock.keepPlace?.invoke()
                tabPlaces[here] = TabPlace()
                closeDmThread()
            }
            settingsFromMenu(com.mediaviewer.ui.SettingsTab.SETTINGS)
            com.mediaviewer.ui.Dock.tab = com.mediaviewer.ui.DockTab.PROFILE
            com.mediaviewer.ui.Dock.menuPage = com.mediaviewer.ui.ProfileMenuItem.SETTINGS
            com.mediaviewer.ui.SettingsPages.open = com.mediaviewer.ui.SettingsGroup.ACCOUNTS
            com.mediaviewer.ui.SettingsPages.addAccount = true
        }
    }

    /** The menu on your own profile (see ProfileMenu). */
    fun openFromProfileMenu(item: com.mediaviewer.ui.ProfileMenuItem) {
        if (!_bskyLoggedIn.value) return
        if (item == com.mediaviewer.ui.ProfileMenuItem.SHARE) { _selfProfile.value?.author?.let(::openShareProfile); return }
        com.mediaviewer.ui.PageSlide.go(forward = true) {
            when (item) {
                com.mediaviewer.ui.ProfileMenuItem.SETTINGS -> settingsFromMenu(com.mediaviewer.ui.SettingsTab.SETTINGS)
                com.mediaviewer.ui.ProfileMenuItem.SAVED -> { dockToHub(); showSavedStacks() }
                com.mediaviewer.ui.ProfileMenuItem.HISTORY -> { dockToHub(); showHistory() }
                com.mediaviewer.ui.ProfileMenuItem.ARCHIVED ->
                    if (com.mediaviewer.util.Supporter.active) openArchive() else settingsFromMenu(com.mediaviewer.ui.SettingsTab.SUPPORT)
                else -> Unit
            }
            com.mediaviewer.ui.Dock.menuPage = item
        }
    }

    private fun settingsFromMenu(tab: com.mediaviewer.ui.SettingsTab) {
        dockToHub()
        com.mediaviewer.ui.Dock.settingsRequest = tab
    }

    /** Whether there's a History to open (says so if there isn't). */
    fun hasHistory(): Boolean = _history.value.isNotEmpty().also { if (!it) showToast("No history yet") }

    /** Leaving a page of the profile's menu: back to the menu. False when
     *  none is open. */
    fun leaveMenuPage(): Boolean {
        if (com.mediaviewer.ui.Dock.menuPage == null) return false
        com.mediaviewer.ui.PageSlide.go(forward = false, toMenu = true) {
            com.mediaviewer.ui.Dock.menuPage = null
            // (Settings closes too, or it stays open under the profile.)
            com.mediaviewer.ui.Dock.homeRequest++
            // (The archive opens over the profile, which is still there.)
            if (isProfileFeedActive()) closeProfileFeed() else { dockToHub(); openOwnProfile() }
        }
        return true
    }

    // ── Item 12: blog editing ───────────────────────────────────────────
    /** Non-null while the composer is editing an existing blog (opened from
     *  the reader's pen button): it opens straight into Blog mode, filled
     *  in, and its Post button reads "Save". Second = the blog's labels. */
    private val _blogEditDraft = MutableStateFlow<Pair<BlogDraft, List<String>>?>(null)
    val blogEditDraft: StateFlow<Pair<BlogDraft, List<String>>?> = _blogEditDraft

    fun openBlogEditor(blog: LeafletBlog) {
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.loadBlogForEditing(bskyToken, _bskyDid.value, blog.uri)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.loadBlogForEditing(bskyToken, _bskyDid.value, blog.uri)
            }
            result.onSuccess { draft ->
                composeAfresh()
                _blogEditDraft.value = draft
                _profileOverlay.value = _profileOverlay.value?.copy(openBlog = null)
                _composePostOpen.value = true
            }.onFailure { _errorMessage.value = it.message ?: "Couldn't open that blog for editing" }
        }
    }

    /** Reader's trash button (after its "are you sure?"). */
    fun deleteBlog(blog: LeafletBlog) {
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.deleteBlog(bskyToken, _bskyDid.value, blog)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.deleteBlog(bskyToken, _bskyDid.value, blog)
            }
            result.onSuccess {
                showToast("Blog deleted")
                val cur = _profileOverlay.value
                if (cur != null) {
                    val tab = cur.tabStates[ProfileTab.BLOGS]
                    _profileOverlay.value = cur.copy(
                        openBlog = null,
                        tabStates = if (tab != null) cur.tabStates + (ProfileTab.BLOGS to tab.copy(blogs = tab.blogs.filterNot { it.uri == blog.uri })) else cur.tabStates
                    )
                }
                _friendsBlogs.value = _friendsBlogs.value.filterNot { it.blog.uri == blog.uri }
            }.onFailure { _errorMessage.value = it.message ?: "Couldn't delete the blog" }
        }
    }
    fun openReviewCompose(target: TitleSearchResult) {
        composeAfresh()
        _reviewComposeTarget.value = target
        _composePostOpen.value = true
    }
    // Item 8: camera-notch button's "Camera" action lands here once the
    // system camera app hands back the file it just captured — opens the
    // composer with that file already attached, same idea as
    // openReviewCompose seeding reviewComposeTarget above.
    private val _initialComposeImageUri = MutableStateFlow<com.mediaviewer.platform.PlatformUri?>(null)
    val initialComposeImageUri: StateFlow<com.mediaviewer.platform.PlatformUri?> = _initialComposeImageUri
    private val _initialComposeVideoUri = MutableStateFlow<com.mediaviewer.platform.PlatformUri?>(null)
    val initialComposeVideoUri: StateFlow<com.mediaviewer.platform.PlatformUri?> = _initialComposeVideoUri
    fun openComposePostWithCapturedMedia(imageUri: com.mediaviewer.platform.PlatformUri?, videoUri: com.mediaviewer.platform.PlatformUri?) {
        composeAfresh()
        _initialComposeImageUri.value = imageUri
        _initialComposeVideoUri.value = videoUri
        _composePostOpen.value = true
    }

    // Item 8: the VRM/VTuber mode screen — see VrmModeScreen.kt. Plain
    // open/close, same pattern as every other full-screen overlay's own
    // Boolean flow in this ViewModel.
    private val _vrmModeOpen = MutableStateFlow(false)
    val vrmModeOpen: StateFlow<Boolean> = _vrmModeOpen
    /** Entering VRM or Camera mode closes every other page first (profiles,
     *  Search, DMs, the Inbox, popups…) and leaves the Hub underneath, so
     *  closing it comes back to a clean Hub. [keepComposer]: the Camera
     *  opened from the posting page returns to that draft. */
    private fun closeAllPagesForCapture(keepComposer: Boolean) {
        _profileOverlay.value = null
        _searchOpen.value = false
        _searchHiddenBehindPost.value = false
        _dmThread.value = null
        _dmInboxOpen.value = false
        _inboxOpen.value = false
        _playingLive.value = null
        _taggingOverlayOpen.value = false
        _blockedAccountsOpen.value = false
        _listPickerTargetDid.value = null
        _sendPopupTarget.value = null
        _quoteRepostTarget.value = null
        _replyToConvo.value = null
        _newChatState.value = null
        _capturePreview.value = null
        if (!keepComposer && _composePostOpen.value) resetComposeState()
        _screenState.value = ScreenState.SETTINGS
    }

    fun openVrmMode() {
        // Off unless Dev Tools → Enable Camera/VRM Features is on.
        if (!com.mediaviewer.util.UiToggles.devCameraVrm) return
        // v3's Cam is the same page; leave it shut while that feature is off.
        // v2's own VRM mode still opens.
        if (com.mediaviewer.util.UiToggles.v3Ui && !com.mediaviewer.util.Features.VRM_CAM_ENABLED) return
        openVrmScreen()
    }
    /** v3 Create's VRM Cam: the same page as [openVrmMode], without the
     *  Dev Tools gate, so the VRM overhaul can take this over as it is. */
    fun openVrmCam() {
        if (!com.mediaviewer.util.Features.VRM_CAM_ENABLED) return
        openVrmScreen()
    }
    private fun openVrmScreen() {
        closeAllPagesForCapture(keepComposer = false)
        // Opened from the posting page's notch bubble: VRM mode replaces the
        // posting page rather than stacking on top of it (a capture taken in
        // VRM mode comes back through its own review page into a fresh
        // composer anyway). A post that's mid-upload keeps uploading.
        if (_composePostOpen.value) resetComposeState()
        _editorOpen.value = false
        _vrmModeOpen.value = true
    }
    fun closeVrmMode() { _vrmModeOpen.value = false }

    // v3 Create's Editor. The page itself is EditorScreen; later work fills it in.
    private val _editorOpen = MutableStateFlow(false)
    val editorOpen: StateFlow<Boolean> = _editorOpen
    fun openEditor() {
        if (!com.mediaviewer.util.Features.EDITOR_ENABLED) return
        closeAllPagesForCapture(keepComposer = false)
        if (_composePostOpen.value) resetComposeState()
        _vrmModeOpen.value = false
        _cameraModeOpen.value = false
        _editorOpen.value = true
    }
    fun closeEditor() { _editorOpen.value = false }

    // The notch bubble's "Camera" page (CameraModeScreen): VRM mode's page
    // with the real camera. Opened over the posting page it stacks on top
    // instead of replacing it, and a capture goes straight into that draft.
    private val _cameraModeOpen = MutableStateFlow(false)
    val cameraModeOpen: StateFlow<Boolean> = _cameraModeOpen
    private var cameraOpenedFromComposer = false
    fun openCameraMode() {
        if (!com.mediaviewer.util.UiToggles.devCameraVrm) return
        cameraOpenedFromComposer = _composePostOpen.value
        closeAllPagesForCapture(keepComposer = cameraOpenedFromComposer)
        _cameraModeOpen.value = true
    }
    fun closeCameraMode() { _cameraModeOpen.value = false }
    /** A photo/video taken on the Camera page. */
    fun onCameraCapture(uri: com.mediaviewer.platform.PlatformUri, isVideo: Boolean) {
        if (cameraOpenedFromComposer && _composePostOpen.value) {
            _cameraModeOpen.value = false
            openComposePostWithCapturedMedia(if (isVideo) null else uri, if (isVideo) uri else null)
        } else {
            _cameraModeOpen.value = false
            _capturePreview.value = CapturePreview(uri, isVideo, fromCamera = true)
        }
    }

    /** A photo/video just taken in VRM mode, shown on its own review page
     *  (CapturePreviewScreen) with VRM mode closed — see [openCapturePreview]. */
    data class CapturePreview(val uri: com.mediaviewer.platform.PlatformUri, val isVideo: Boolean, val fromCamera: Boolean = false)
    private val _capturePreview = MutableStateFlow<CapturePreview?>(null)
    val capturePreview: StateFlow<CapturePreview?> = _capturePreview
    /** Closes VRM mode (camera, trackers and renderer all shut down) and
     *  opens the review page for the capture. */
    fun openCapturePreview(uri: com.mediaviewer.platform.PlatformUri, isVideo: Boolean) {
        _vrmModeOpen.value = false
        _capturePreview.value = CapturePreview(uri, isVideo)
    }
    /** Review page's X: back into VRM mode. */
    fun returnToVrmFromPreview() {
        val fromCamera = _capturePreview.value?.fromCamera == true
        _capturePreview.value = null
        if (fromCamera) { cameraOpenedFromComposer = false; _cameraModeOpen.value = true } else _vrmModeOpen.value = true
    }
    /** Review page's "Create Post": into the composer with the (cropped) capture. */
    fun createPostFromPreview(uri: com.mediaviewer.platform.PlatformUri, isVideo: Boolean) {
        _capturePreview.value = null
        openComposePostWithCapturedMedia(if (isVideo) null else uri, if (isVideo) uri else null)
    }

    fun closeComposePost() {
        if (_composePostSubmitting.value) return
        resetComposeState()
    }

    private fun resetComposeState() {
        _composePostOpen.value = false
        _composeTucked.value = false
        _reviewComposeTarget.value = null
        _initialComposeImageUri.value = null
        _initialComposeVideoUri.value = null
        _blogEditDraft.value = null
        com.mediaviewer.ui.ComposerSeed.editPost = null
    }

    // ── Editing a post (supporters) ─────────────────────────────────────
    /** More → Edit: opens the post on screen in the composer, filled in. */
    fun editCurrentPost() {
        val item = currentItem.value ?: return
        if (isE621(item)) return
        if (item.postUri.isBlank() || item.author.did != _bskyDid.value) return
        if (item.isPoll || item.isTextshot) { showToast("Polls and Textshots can't be edited yet"); return }
        val urls = when {
            item.isVideo || item.isTextOnly -> emptyList()
            item.mediaGroup.isNotEmpty() -> item.mediaGroup.map { it.mediaUrl }
            else -> listOf(item.mediaUrl)
        }.filter { it.isNotBlank() }
        _blogEditDraft.value = null
        _reviewComposeTarget.value = null
        _initialComposeImageUri.value = null
        _initialComposeVideoUri.value = null
        composeAfresh()
        com.mediaviewer.ui.ComposerSeed.editPost = com.mediaviewer.ui.EditPostTarget(
            postUri = item.postUri, text = item.text, imageUrls = urls,
            labels = item.labels, imagesEditable = !item.isVideo
        )
        _composePostOpen.value = true
    }

    /** Shows the edit straight away, before Bluesky has re-indexed it. */
    private fun applyEditedPostLocally(edit: com.mediaviewer.ui.EditPostTarget, newText: String, newCid: String?) {
        val now = com.mediaviewer.platform.nowIsoString()
        _mediaItems.value = _mediaItems.value.map { m ->
            if (m.postUri != edit.postUri) m else m.copy(
                text = newText,
                // The old facets belong to the old text (their byte
                // offsets point at the old emoji) — cleared until the
                // fresh copy arrives with the new ones, so no picture
                // ever draws at a wrong spot in between.
                facets = null,
                postCid = newCid ?: m.postCid,
                editedAt = now,
                editHistory = (m.editHistory ?: emptyList()) + com.mediaviewer.util.PostEditVersion(
                    text = edit.text, at = m.editedAt ?: m.createdAt.orEmpty(), images = edit.imageUrls.size,
                    imageUrls = m.mediaGroup.map { it.thumbUrl.ifBlank { it.mediaUrl } }.filter { it.isNotBlank() }.ifEmpty { edit.imageUrls }
                )
            )
        }
    }

    /** Then swaps in Bluesky's own copy once it has caught up (new
     *  pictures, labels…). The item keeps its place and id in the pager. */
    private suspend fun refreshEditedPost(postUri: String) {
        for (attempt in 0 until 4) {
            delay(if (attempt == 0) 1500 else 1200)
            val fresh = bskyRepo.getPostsByUris(bskyToken, listOf(postUri)).getOrNull()?.firstOrNull { it.postUri == postUri } ?: continue
            if (fresh.editedAt == null) continue
            withContext(Dispatchers.Main) {
                _mediaItems.value = _mediaItems.value.map { m ->
                    if (m.postUri != postUri) m
                    else fresh.copy(id = m.id, sentByAuthor = m.sentByAuthor, sentByMessage = m.sentByMessage, sentByConvoId = m.sentByConvoId, sentByIsRepost = m.sentByIsRepost, feedContext = m.feedContext, isBookmarked = m.isBookmarked, bookmarkUri = m.bookmarkUri)
                }
            }
            return
        }
    }

    /** Routes a finished [com.mediaviewer.ui.ComposePostDraft] to the right
     *  BlueskyRepository call for its mode, retrying once on an expired-
     *  session error the same way every other authenticated call in this
     *  ViewModel does (see isAuthError/refreshBskyTokenIfPossible). On
     *  success the composer closes and whatever was just posted opens. */
    fun submitComposePost(draft: com.mediaviewer.ui.ComposePostDraft) {
        if (_composePostSubmitting.value) return
        // Item 8: haptic tap on posting (thread/single/review/blog/textshot
        // all funnel through this one submit function).
        tapHaptic()
        _composePostSubmitting.value = true
        viewModelScope.launch(ioDispatcher) {
            if (stoppedFrom(com.mediaviewer.util.ModLimit.POSTING)) { _composePostSubmitting.value = false; return@launch }
            var result = runCatchingComposePost(draft)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = runCatchingComposePost(draft)
            }
            val error = result.exceptionOrNull()
            if (error != null) {
                // The composer sits above the feed's error snackbar, so a
                // failure used to be completely silent — the Post button just
                // came back. A toast shows over everything.
                val message = error.message?.takeIf { it.isNotBlank() } ?: "Couldn't post that"
                _errorMessage.value = message
                showToast(message)
                _composePostSubmitting.value = false
                return@launch
            }
            // Stellar's own record of it, with its tags (see PostTags). The
            // post is up either way.
            savePostRecords(draft, result.getOrNull())
            // Posted from a saved draft: the draft has done its job.
            draft.fromDraftId?.let { id -> withContext(Dispatchers.Main) { com.mediaviewer.util.LocalData.deleteDraft(id) } }
            // An edit: the post on screen updates in place; nothing to open.
            val edited = draft.editingPost
            if (edited != null) {
                val newCid = (result.getOrNull() as? BskyRef)?.cid?.takeIf { it.isNotBlank() }
                val newText = draft.posts.firstOrNull()?.text.orEmpty()
                withContext(Dispatchers.Main) {
                    applyEditedPostLocally(edited, newText, newCid)
                    _composePostSubmitting.value = false
                    resetComposeState()
                    showToast("Post edited")
                }
                refreshEditedPost(edited.postUri)
                return@launch
            }
            // Work out what to open while the Post button keeps spinning, so
            // the composer closes straight onto the new post/blog/review.
            val open = runCatching { resolvePublished(draft.mode, result.getOrNull()) }.getOrNull()
            withContext(Dispatchers.Main) {
                _composePostSubmitting.value = false
                val composerStillOpen = _composePostOpen.value
                resetComposeState()
                // Closed meanwhile (VRM mode took over the screen): don't
                // yank the person somewhere else, just confirm it went out.
                if (!composerStillOpen || _vrmModeOpen.value) showToast("Posted")
                else if (open != null) open() else showToast("Posted")
            }
        }
    }

    private suspend fun savePostRecords(draft: com.mediaviewer.ui.ComposePostDraft, posted: Any?) {
        val edited = draft.editingPost?.postUri
        val tags = draft.tags.orEmpty()
        if (edited != null) {
            // (One whose tags couldn't be read is left as it is; so is one that has none and gets none.)
            if (draft.tags == null || (tags.isEmpty() && tagsOfPost(edited).isNullOrEmpty())) return
        }
        val uris = when {
            edited != null -> listOf(edited)
            posted is BskyRef -> listOf(posted.uri)
            posted is List<*> -> posted.filterIsInstance<BskyRef>().map { it.uri }
            else -> emptyList()
        }
        val onlyWords = draft.posts.none { it.images.isNotEmpty() || it.video != null }
        uris.forEachIndexed { i, uri ->
            if ("/app.bsky.feed.post/" !in uri) return@forEachIndexed
            // (In a thread, the tags are for the posts that have media, if any do.)
            val on = if (uris.size == 1 || onlyWords || draft.posts.getOrNull(i)?.let { it.images.isNotEmpty() || it.video != null } == true) tags else emptyList()
            // (On its Tags page at once, not only once everyone's have been added up.)
            val own = on.map { com.mediaviewer.util.PostTags.clean(it) }.filter { it.isNotEmpty() }.toSet()
            val had = com.mediaviewer.util.TagCloud.authored[uri]
            withContext(Dispatchers.Main) { com.mediaviewer.util.TagCloud.authored[uri] = own }
            com.mediaviewer.util.TagCloud.noteRecent(on)
            var saved = bskyRepo.savePostRecord(bskyToken, _bskyDid.value, uri, on)
            if (saved.isFailure) {
                delay(1000)
                if (isAuthError(saved.exceptionOrNull()?.message)) refreshBskyTokenIfPossible()
                saved = bskyRepo.savePostRecord(bskyToken, _bskyDid.value, uri, on)
            }
            // (Without tags there's nothing anyone would miss.)
            if (saved.isFailure) withContext(Dispatchers.Main) { if (had == null) com.mediaviewer.util.TagCloud.authored.remove(uri) else com.mediaviewer.util.TagCloud.authored[uri] = had }
            if (saved.isFailure && on.isNotEmpty()) { showToast("Posted, but the tags couldn't be saved"); return }
        }
    }

    /** The tags on a post of yours that's being edited. */
    suspend fun tagsOfPost(postUri: String): List<String>? = bskyRepo.postTags(bskyToken, _bskyDid.value, postUri)

    /** The signed-in account as an [AuthorInfo]. */
    private fun selfAuthorInfo(): AuthorInfo =
        _selfProfile.value?.author ?: AuthorInfo(did = _bskyDid.value, handle = bskyHandle, displayName = bskyHandle, avatarUrl = null)

    /**
     * After posting: fetches whatever was just published and returns the
     * action that opens it (run on the main thread) — the post itself in the
     * pager (reached through your own profile, so pinching in lands on it),
     * or your profile with the new blog/review open. IO thread.
     */
    private suspend fun resolvePublished(mode: com.mediaviewer.ui.ComposeMode, published: Any?): (() -> Unit)? {
        val did = _bskyDid.value
        return when (mode) {
            com.mediaviewer.ui.ComposeMode.BLOG -> {
                val uri = published as? String ?: return { showOwnProfileWith(ProfileTab.BLOGS) }
                val blog = bskyRepo.getBlogByUri(bskyToken, did, uri)
                return { showOwnProfileWith(ProfileTab.BLOGS, blog = blog) }
            }
            com.mediaviewer.ui.ComposeMode.REVIEW -> {
                val uri = published as? String ?: return { showOwnProfileWith(ProfileTab.REVIEWS) }
                val review = bskyRepo.getReviewByUri(bskyToken, did, uri)
                return { showOwnProfileWith(ProfileTab.REVIEWS, review = review) }
            }
            else -> {
                val uris = when (published) {
                    is BskyRef -> listOf(published.uri)
                    is List<*> -> published.filterIsInstance<BskyRef>().map { it.uri }
                    else -> emptyList()
                }
                if (uris.isEmpty()) return { showOwnProfileWith(ProfileTab.POSTS) }
                // The AppView indexes a new post within a second or two;
                // retry briefly until it's there.
                var items: List<MediaItem> = emptyList()
                for (attempt in 0 until 6) {
                    if (attempt > 0) delay(700)
                    items = bskyRepo.getPostsByUris(bskyToken, uris).getOrNull().orEmpty()
                    if (items.isNotEmpty()) break
                }
                val order = uris.withIndex().associate { (i, u) -> u to i }
                val sorted = items.sortedBy { order[it.postUri] ?: Int.MAX_VALUE }
                if (sorted.isEmpty()) return { showOwnProfileWith(ProfileTab.POSTS) }
                // (A thread's others aren't on your profile by themselves.)
                sorted.firstOrNull { it.postUri == uris.first() }?.let { com.mediaviewer.util.JustPosted.add(it) }
                return { openPublishedPosts(sorted) }
            }
        }
    }

    /** Opens your own profile on [tab] with a just-published blog/review
     *  open on top of it. Reuses your profile if it's already the one
     *  showing (refreshing it in place), otherwise opens it fresh. */
    private fun showOwnProfileWith(tab: ProfileTab, blog: LeafletBlog? = null, review: PopfeedReview? = null) {
        if (!_bskyLoggedIn.value) return
        val did = _bskyDid.value
        // Overlays that would sit on top of the profile.
        _dmInboxOpen.value = false
        _dmThread.value = null
        fun seed(o: ProfileOverlayState): ProfileOverlayState {
            // The tab probes haven't run yet (fresh open) or may be stale
            // (already open): make sure the tab exists with the new item in
            // it right away; the probe then replaces it with the full list.
            val content = when (tab) {
                ProfileTab.BLOGS -> blog?.let { b ->
                    val existing = o.tabStates[ProfileTab.BLOGS]?.blogs.orEmpty().filterNot { it.uri == b.uri }
                    ProfileTabState(blogs = listOf(b) + existing, loaded = true)
                }
                ProfileTab.REVIEWS -> review?.let { r ->
                    val existing = o.tabStates[ProfileTab.REVIEWS]?.reviews.orEmpty().filterNot { it.uri == r.uri }
                    ProfileTabState(reviews = listOf(r) + existing, loaded = true)
                }
                else -> null
            }
            val hasTab = tab in o.availableTabs || content != null
            return o.copy(
                selectedTab = if (hasTab) tab else o.selectedTab,
                stackOpen = o.stackOpen || (hasTab && tab != ProfileTab.POSTS),
                availableTabs = if (content != null) o.availableTabs + tab else o.availableTabs,
                tabStates = if (content != null) o.tabStates + (tab to content) else o.tabStates,
                openBlog = blog ?: o.openBlog,
                openReview = review ?: o.openReview
            )
        }
        val cur = _profileOverlay.value
        if (cur != null && !cur.hidden && cur.author.did == did) {
            _profileOverlay.value = seed(cur.copy(openBlog = null, openReview = null, openTitle = null, openTitlePreselectedReview = null))
            // Give the AppView/PDS listing a moment, then reload in place.
            viewModelScope.launch { delay(1200); refreshProfile() }
            return
        }
        openProfile(selfAuthorInfo(), initialTab = if (tab == ProfileTab.BLOGS || tab == ProfileTab.REVIEWS) ProfileTab.POSTS else tab)
        _profileOverlay.value?.let { _profileOverlay.value = seed(it) }
    }

    /** Opens just-posted posts (a thread's posts in order) full-screen in
     *  the pager, with your own profile hidden behind them — pinch in to
     *  see it, exactly like opening a post from your profile's grid. */
    private fun openPublishedPosts(items: List<MediaItem>) {
        if (!_bskyLoggedIn.value) return
        _dmInboxOpen.value = false
        _dmThread.value = null
        // Search draws above the pager; close it so the post is visible.
        _searchOpen.value = false
        _searchHiddenBehindPost.value = false
        openProfile(selfAuthorInfo(), initialTab = ProfileTab.POSTS)
        openPostFromProfileTab(items, 0)
    }

    /** Hub "Liked Posts": your own profile, on its Likes tab. */
    fun openOwnLikes() {
        if (!_bskyLoggedIn.value) return
        openProfile(selfAuthorInfo(), initialTab = ProfileTab.LIKES)
    }

    private suspend fun runCatchingComposePost(draft: com.mediaviewer.ui.ComposePostDraft): Result<Any> {
        val context = platform.context
        val did = _bskyDid.value
        // Custom emoji (see richTextWithEmoji): the composer's library for
        // this account — a no-op when the composer already opened it, a
        // load when it hasn't. Text with no emoji never touches it beyond
        // this (prepareMessage short-circuits on containsEmoji).
        val emojiStore = runCatching {
            val store = com.mediaviewer.util.EmojiStore.get(context)
            store.useAccount(did)
            store
        }.getOrNull()
        return when (draft.mode) {
            com.mediaviewer.ui.ComposeMode.SINGLE -> {
                val post = draft.posts.firstOrNull()
                if (post == null) Result.failure(IllegalStateException("Empty post"))
                else if (draft.editingPost != null) {
                    // More → Edit: rewrite the existing post in place.
                    val edit = draft.editingPost!!
                    bskyRepo.editPost(
                        bskyToken, did, context, edit.postUri, post.text, post.images,
                        edit.imageUrls, edit.imagesEditable, draft.selfLabels,
                        imageAlts = post.imageAlts.map { it.ifBlank { null } },
                        emojiStore = emojiStore
                    )
                }
                else if (draft.pollOptions.isNotEmpty()) {
                    bskyRepo.createPollPost(bskyToken, did, post.text, draft.pollOptions, draft.selfLabels, emojiStore = emojiStore)
                }
                else runCatching {
                    val images = bskyRepo.uploadImageBlobs(bskyToken, context, post.images)
                    bskyRepo.createPost(bskyToken, did, post.text, images, imageAlts = post.imageAlts, selfLabels = draft.selfLabels, emojiStore = emojiStore).getOrElse { throw it }
                }
            }
            com.mediaviewer.ui.ComposeMode.THREAD -> runCatching {
                val posts = draft.posts.map { com.mediaviewer.repository.BlueskyRepository.ThreadPostToSend(it.text, it.images, it.imageAlts, it.video, it.videoThumbnailUri, it.videoAlt) }
                bskyRepo.createThread(bskyToken, did, context, posts, draft.selfLabels, emojiStore = emojiStore).getOrElse { throw it }
            }
            com.mediaviewer.ui.ComposeMode.TEXTSHOT -> runCatching {
                // Custom emoji are drawn into the image; the alt text never
                // carries an emoji's name (see AppPlatform.renderTextshot).
                val shot = platform.renderTextshot(draft.textshotText)
                bskyRepo.createTextshotPost(bskyToken, did, shot.bitmap, shot.altText, draft.selfLabels, shot.hasEmoji, postText = draft.textshotPostText, emojiStore = emojiStore).getOrElse { throw it }
            }
            com.mediaviewer.ui.ComposeMode.VIDEO -> {
                val uri = draft.videoUri
                if (uri == null) Result.failure(IllegalStateException("No video attached"))
                else runCatching {
                    bskyRepo.createVideoPost(bskyToken, did, context, uri, draft.videoThumbnailUri, draft.videoTitle, draft.videoDescription, draft.selfLabels, emojiStore = emojiStore, alt = draft.videoAlt).getOrElse { throw it }
                }
            }
            // Item 10: posts a real social.popfeed.feed.review record (not
            // an app.bsky.feed.post) for the title the composer was opened
            // from, then — per spec ("after posting the review it should
            // remove it from the backlog/watchlist") — deletes the matching
            // social.popfeed.feed.listItem record so the title drops off
            // the Backlog/Watchlist tab now that it's been reviewed. The
            // listItem delete is best-effort: a title reviewed straight
            // from a friend's Mutual Review card (openMutualReview) was
            // never on *this* account's own backlog in the first place, so
            // there's nothing there to remove — that's expected, not an
            // error, and shouldn't fail the review post itself.
            com.mediaviewer.ui.ComposeMode.BLOG -> {
                val blog = draft.blog
                if (blog == null) Result.failure(IllegalStateException("Empty blog"))
                else runCatching {
                    val selfName = _selfProfile.value?.author?.displayName.orEmpty()
                    // Opening it afterwards (see submitComposePost) also
                    // refreshes your profile's Blogs tab if it's open.
                    bskyRepo.publishBlog(bskyToken, did, bskyHandle, selfName, context, blog, draft.selfLabels).getOrElse { throw it }
                }
            }
            com.mediaviewer.ui.ComposeMode.REVIEW -> {
                val target = draft.reviewTarget
                if (target == null) Result.failure(IllegalStateException("No title to review"))
                else runCatching {
                    val uri = bskyRepo.postPopfeedReview(bskyToken, did, target, draft.reviewRating, draft.posts.firstOrNull()?.text.orEmpty(), draft.reviewContainsSpoilers)
                        .getOrElse { throw it }
                    // Only a title opened from an actual Backlog/Watchlist
                    // card (see MainViewModel.openProfileTitle) has an
                    // `id` that's really a social.popfeed.feed.listItem
                    // record's own AT-URI — one opened from a review
                    // instead (openMutualReview/openProfileReview) has a
                    // synthetic "imdb:..." or review-record id, which
                    // deliberately doesn't match this and is skipped.
                    if (target.id.startsWith("at://") && target.id.contains("social.popfeed.feed.listItem")) {
                        runCatching { bskyRepo.removeBacklogListItem(bskyToken, did, target.id) }
                    }
                    uri
                }
            }
        }
    }

    // ── Search (item 7) ──────────────────────────────────────────────────────

    // Reordered/renamed (per feedback): People now first (was Posts), and
    // the old "Lists" slot — which never actually had a working search
    // behind it, see the FEEDS case in runSearch below — is now Feeds,
    // backed by a real search. Enum name kept as ACCOUNTS/FEEDS rather than
    // renaming the Kotlin identifiers too, to keep this diff scoped to
    // what's user-visible; .label() below is what actually says "People".
    // ALL (the default): a little of every kind at once — see runSearch.
    enum class SearchFilter { ALL, ACCOUNTS, POSTS, LIKED_TAGS, TITLES, FEEDS, STARTER_PACKS, LIVESTREAMS, E621, WEB }

    data class SearchState(
        val query: String = "",
        val filter: SearchFilter = SearchFilter.ALL,
        /** All tab: the tags the query most likely means, as a Tagged-tab
         *  query string (see bestTaggedFor), and its top posts. */
        val allTag: String? = null,
        val allTagged: List<MediaItem> = emptyList(),
        val posts: List<MediaItem> = emptyList(),
        val accounts: List<SearchAccountResult> = emptyList(),
        val starterPacks: List<SearchStarterPackResult> = emptyList(),
        val feeds: List<SearchFeedResult> = emptyList(),
        val loading: Boolean = false,
        val hasSearched: Boolean = false,
        /** Posts tab: where the next page of results starts (null = no more). */
        val postsCursor: String? = null,
        val loadingMorePosts: Boolean = false,
        /** Films, shows, games, music and books with reviews (v3). */
        val titles: List<com.mediaviewer.network.AppView.Title> = emptyList(),
        /** Titles before anything's typed: everyone's newest reviews. */
        val newReviews: List<NewReview> = emptyList(),
        val newReviewsCursor: Long? = null,
        /** What e621 has for it: its own tab, and a row in All. */
        val e621: List<MediaItem> = emptyList(),
        /** The next page of those (0 = no more). */
        val e621Page: Int = 0,
        val e621Loading: Boolean = false
    )

    class NewReview(val review: FriendPopfeedReview, val title: com.mediaviewer.network.AppView.Title)

    private val _searchOpen = MutableStateFlow(false)
    val searchOpen: StateFlow<Boolean> = _searchOpen

    // Item 4 (Search page): mirrors ProfileOverlayState.hidden — true once a
    // post opened from search hides the search overlay (rather than fully
    // closing it via closeSearch(), which wipes its results/scroll/filter)
    // so pinchInFromPost() below can restore it exactly as left instead of
    // falling through to the generic grid, same as a hidden profile does.
    private val _searchHiddenBehindPost = MutableStateFlow(false)

    private val _searchState = MutableStateFlow(SearchState())
    val searchState: StateFlow<SearchState> = combine(_searchState, com.mediaviewer.util.BlockedAccounts.version) { st, _ ->
        st.copy(
            posts = st.posts.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) },
            accounts = st.accounts.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) },
            newReviews = st.newReviews.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.review.author.did) }
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SearchState())

    private var searchJob: kotlinx.coroutines.Job? = null

    fun openSearch() { tapHaptic(); _searchOpen.value = true }

    /** Search › Tagged, over whatever's showing; closing it goes back. */
    fun openTaggedPage() {
        tapHaptic()
        _searchHiddenBehindPost.value = false
        _searchOpen.value = true
        setSearchFilter(SearchFilter.LIKED_TAGS)
    }

    /** Opens [url] in Search › Web Browser (over whatever's showing). */
    fun openInAppBrowser(url: String) {
        tapHaptic()
        com.mediaviewer.ui.BrowserHome.state.load(url)
        _searchHiddenBehindPost.value = false
        _searchOpen.value = true
        setSearchFilter(SearchFilter.WEB)
    }
    fun closeSearch() {
        _searchOpen.value = false
        _searchHiddenBehindPost.value = false
        searchJob?.cancel()
        _searchState.value = SearchState()
    }

    fun setSearchFilter(filter: SearchFilter) {
        // (e621's tab shows something without a search; the others don't.)
        if (_searchState.value.filter == SearchFilter.E621 && _searchState.value.query.isBlank()) runSearch("")
        if (filter == SearchFilter.POSTS && _searchState.value.filter != filter) com.mediaviewer.ui.PostsSearchPlace.top()
        _searchState.value = _searchState.value.copy(filter = filter)
        if (filter == SearchFilter.LIKED_TAGS) {
            // Item 2: switching to the Liked tab always (re)loads its
            // current view — either the default "everything tagged, most
            // recent first" browse (blank query) or a re-run of whatever
            // was already typed — rather than the live-search-on-keystroke
            // behavior the other tabs use.
            _tagSuggestions.value = emptyList()
            viewModelScope.launch(ioDispatcher) { performLikedTagSearch(_searchState.value.query) }
        } else if (filter == SearchFilter.E621 && com.mediaviewer.util.UiToggles.v3Ui) {
            searchE621Tab()
        } else if (filter == SearchFilter.WEB) {
            // The Web Browser tab has its own address bar text; nothing to search here.
            searchJob?.cancel()
            _searchState.value = _searchState.value.copy(loading = false)
        } else if (_searchState.value.query.isNotBlank()) runSearch(_searchState.value.query)
        if (filter == SearchFilter.TITLES && _searchState.value.newReviews.isEmpty()) loadNewReviews()
    }

    private var newReviewsJob: Job? = null

    /** Search › Titles, before anything's typed: the next of everyone's
     *  newest reviews. */
    fun loadNewReviews() {
        val from = _searchState.value.newReviewsCursor
        if (newReviewsJob?.isActive == true || (from == null && _searchState.value.newReviews.isNotEmpty())) return
        newReviewsJob = viewModelScope.launch(ioDispatcher) {
            val answer = runCatching { appView.newReviews(from).body() }.getOrNull()
            if (answer == null) { if (from == null) _errorMessage.value = "Couldn't load reviews"; return@launch }
            val people = bskyRepo.getAuthorInfos(bskyToken, answer.reviews.map { it.did })
            val found = answer.reviews.mapNotNull { r ->
                val title = r.title ?: return@mapNotNull null
                // (Someone who can't be looked up is gone, or was taken down.)
                val author = people[r.did] ?: return@mapNotNull null
                NewReview(FriendPopfeedReview(author, reviewOf(title).copy(
                    uri = r.uri, ratingOutOf5 = (r.rating ?: 0f) / 2f, reviewText = r.text.orEmpty(), createdAt = com.mediaviewer.util.isoStringOf(r.at * 1000)
                )), title)
            }
            _searchState.update { st ->
                val shown = st.newReviews.mapTo(HashSet()) { it.title.id }
                st.copy(newReviews = st.newReviews + found.filter { it.title.id !in shown }, newReviewsCursor = answer.cursor)
            }
        }
    }

    fun runSearch(query: String) {
        searchJob?.cancel()
        if (query != _searchState.value.query) com.mediaviewer.ui.PostsSearchPlace.top()
        _searchState.value = _searchState.value.copy(query = query)
        if (query.isBlank()) {
            _searchState.value = _searchState.value.copy(
                posts = emptyList(), accounts = emptyList(), starterPacks = emptyList(), feeds = emptyList(),
                allTag = null, allTagged = emptyList(), titles = emptyList(), e621 = emptyList(), e621Page = 0, loading = false, hasSearched = false
            )
            return
        }
        val filter = _searchState.value.filter
        searchJob = viewModelScope.launch(ioDispatcher) {
            // Searches as you type: a moment's pause after each character
            // first, so a quickly typed word doesn't send a search for
            // every letter (each new character cancels the one before).
            // All asks for every kind at once, so it waits a little longer.
            // The last results stay up meanwhile instead of a spinner.
            delay(if (filter == SearchFilter.ALL) 250 else 150)
            _searchState.value = _searchState.value.copy(loading = true)
            when (filter) {
                // Every kind at once, each a few results (they fill the
                // other tabs too, so "See all" opens straight onto them).
                SearchFilter.ALL -> kotlinx.coroutines.coroutineScope {
                    val people = async { bskyRepo.searchActors(bskyToken, query).getOrNull()?.first }
                    val posts = async { bskyRepo.searchPosts(bskyToken, query).getOrNull() }
                    val feeds = async { bskyRepo.searchFeeds(bskyToken, query).getOrNull() }
                    val packs = async { bskyRepo.searchStarterPacks(bskyToken, query).getOrNull()?.first }
                    val tagged = async { runCatching { bestTaggedFor(query) }.getOrNull() }
                    // (Titles, from the AppView: v3's, as its Titles tab is.)
                    val titleHits = async { if (com.mediaviewer.util.UiToggles.v3Ui) runCatching { appView.titles(query).body()?.titles }.getOrNull().orEmpty() else emptyList() }
                    val art = async { if (com.mediaviewer.util.UiToggles.v3Ui && _e621LoggedIn.value && com.mediaviewer.util.FeatureFlags.E621_ENABLED) e621ForWords(query) else emptyList() }
                    val p = posts.await()
                    val t = tagged.await()
                    _searchState.value = _searchState.value.copy(
                        accounts = people.await().orEmpty(),
                        posts = p?.first.orEmpty(), postsCursor = p?.second?.takeIf { it.isNotBlank() }, loadingMorePosts = false,
                        feeds = feeds.await().orEmpty(),
                        starterPacks = packs.await().orEmpty(),
                        allTag = t?.first, allTagged = t?.second.orEmpty(),
                        e621 = art.await(), e621Page = 0, titles = titleHits.await(),
                        loading = false, hasSearched = true
                    )
                }
                SearchFilter.POSTS -> {
                    bskyRepo.searchPosts(bskyToken, query).onSuccess { (posts, cursor) ->
                        _searchState.value = _searchState.value.copy(
                            posts = posts, loading = false, hasSearched = true,
                            postsCursor = cursor?.takeIf { it.isNotBlank() }, loadingMorePosts = false
                        )
                    }.onFailure { _searchState.value = _searchState.value.copy(loading = false, hasSearched = true) }
                }
                // Item 2: kept only as a safety net — typing on the Liked
                // tab no longer routes through runSearch at all (see
                // updateLikedQueryText/submitLikedSearch), but if anything
                // else ever calls runSearch while that filter is active,
                // this keeps it working rather than silently doing nothing.
                SearchFilter.LIKED_TAGS -> performLikedTagSearch(query)
                // Item 14: same reasoning as LIKED_TAGS above — typing on
                // the e621 filter routes through updateLikedQueryText/
                // submitE621SearchFromOverlay instead, never through here.
                SearchFilter.E621 -> {}
                SearchFilter.WEB -> { _searchState.value = _searchState.value.copy(loading = false) }
                // Livestreams: the Hub's list of who's live, narrowed on
                // the page itself as you type (nothing to ask the network).
                SearchFilter.LIVESTREAMS -> { _searchState.value = _searchState.value.copy(loading = false, hasSearched = true) }
                SearchFilter.TITLES -> {
                    val found = runCatching { appView.titles(query).body()?.titles }.getOrNull()
                    if (found == null) _errorMessage.value = "Couldn't search titles"
                    _searchState.value = _searchState.value.copy(titles = found.orEmpty(), loading = false, hasSearched = true)
                }
                SearchFilter.ACCOUNTS -> {
                    bskyRepo.searchActors(bskyToken, query).onSuccess { (accounts, _) ->
                        _searchState.value = _searchState.value.copy(accounts = accounts, loading = false, hasSearched = true)
                    }.onFailure { _searchState.value = _searchState.value.copy(loading = false, hasSearched = true) }
                }
                SearchFilter.STARTER_PACKS -> {
                    bskyRepo.searchStarterPacks(bskyToken, query).onSuccess { (packs, _) ->
                        _searchState.value = _searchState.value.copy(starterPacks = packs, loading = false, hasSearched = true)
                    }.onFailure { _searchState.value = _searchState.value.copy(loading = false, hasSearched = true) }
                }
                // Feature (this session): replaces the old "Lists" filter,
                // which had no working search behind it at all (Bluesky's
                // public API has no list-search endpoint) — Feeds does,
                // via app.bsky.unspecced.getPopularFeedGenerators's query
                // param, so this tab now actually returns results instead
                // of always showing an explanatory empty state.
                SearchFilter.FEEDS -> {
                    bskyRepo.searchFeeds(bskyToken, query).onSuccess { feeds ->
                        _searchState.value = _searchState.value.copy(feeds = feeds, loading = false, hasSearched = true)
                    }.onFailure { _searchState.value = _searchState.value.copy(loading = false, hasSearched = true) }
                }
            }
        }
    }

    /** e621 has no follows: they're kept here, by artist. */
    private fun withArtistFollows(posts: List<MediaItem>): List<MediaItem> = _e621FollowedArtists.value.let { followed ->
        if (followed.isEmpty()) posts else posts.map { if (it.author.handle in followed) it.copy(author = it.author.copy(isFollowing = true)) else it }
    }

    // ── e621, on Search's own pages (v3) ────────────────────────────────
    /** What [words] are as e621 tags, for All's row: one tag ("red panda"),
     *  or, if there's nothing with that, one for each word. */
    private suspend fun e621ForWords(words: String): List<MediaItem> {
        val typed = words.trim().lowercase().removePrefix("#")
        if (typed.isEmpty() || typed.startsWith("@")) return emptyList()
        suspend fun ask(tags: String) = e621Repo.searchPage(e621Username, e621ApiKey, tags, 1, 20).getOrNull()?.first.orEmpty()
        val one = ask(typed.replace(Regex("\\s+"), "_"))
        return withArtistFollows(filterHidden(if (one.isNotEmpty() || ' ' !in typed) one else ask(typed)).filterNot { com.mediaviewer.util.AdultContentPolicy.filters(it) })
    }

    private var e621TabSearch = 0
    private var e621TabTags = ""

    /** The e621 tab, by e621's own words (tags, -tag, order:score…); what's
     *  popular there without any. */
    private fun searchE621Tab() {
        searchJob?.cancel()
        val mine = ++e621TabSearch
        val typed = _searchState.value.query.trim()
        com.mediaviewer.ui.E621SearchPlace.top()
        _searchState.value = _searchState.value.copy(loading = true, e621 = emptyList(), e621Page = 0, e621Loading = false)
        searchJob = viewModelScope.launch(ioDispatcher) {
            suspend fun ask(tags: String) = e621Repo.searchPage(e621Username, e621ApiKey, tags).onFailure { if (mine == e621TabSearch) _errorMessage.value = it.message }.getOrNull()
            // (Plain words may be one tag, as in All's row.)
            val joined = typed.takeIf { ' ' in it && it.none { c -> c == '_' || c == ':' || c == '-' || c == '~' } }?.replace(Regex("\\s+"), "_")
            var tags = joined ?: typed
            var page = ask(tags)
            if (joined != null && page?.first?.isEmpty() == true) { tags = typed; page = ask(tags) }
            val (posts, more) = page ?: (emptyList<MediaItem>() to false)
            if (mine != e621TabSearch) return@launch
            e621TabTags = tags
            _searchState.value = _searchState.value.copy(e621 = withArtistFollows(filterHidden(posts)), e621Page = if (more) 2 else 0, loading = false, hasSearched = true)
        }
    }

    fun loadMoreE621Search() {
        val st = _searchState.value
        if (st.e621Page == 0 || st.e621Loading || st.loading || st.filter != SearchFilter.E621) return
        val mine = e621TabSearch
        _searchState.value = st.copy(e621Loading = true)
        viewModelScope.launch(ioDispatcher) {
            val page = e621Repo.searchPage(e621Username, e621ApiKey, e621TabTags, st.e621Page).getOrNull()
            if (mine != e621TabSearch) return@launch
            val now = _searchState.value
            // (One that failed can be asked for again.)
            _searchState.value = if (page == null) now.copy(e621Loading = false)
                else now.copy(e621 = (now.e621 + withArtistFollows(filterHidden(page.first))).distinctBy { it.id }, e621Page = if (page.second) st.e621Page + 1 else 0, e621Loading = false)
        }
    }

    /** Search opens on its e621 tab, on [tag] (an artist, or a post's tag). */
    private fun searchE621For(tag: String) {
        if (needsE621()) return
        tapHaptic()
        searchJob?.cancel()
        _searchState.value = SearchState(query = tag, filter = SearchFilter.E621)
        _searchHiddenBehindPost.value = false
        _searchOpen.value = true
        searchE621Tab()
    }

    fun openE621Post(item: MediaItem) = com.mediaviewer.ui.StackFlight.openPost(item.id) {
        val results = _searchState.value.e621
        val index = results.indexOfFirst { it.id == item.id }
        if (index >= 0) {
            _mediaItems.value = results
            _currentIndex.value = index
            _navDirection.value = 0
            _authorFeedState.value = null
            activeFeedMode = ActiveFeedMode.NORMAL
            activeFeedActorDid = null
            _selectedFeedUri.value = null
            _searchOpen.value = false
            _searchHiddenBehindPost.value = true
            _screenState.value = ScreenState.FEED
            com.mediaviewer.ui.SearchReturn.opened = item.id
            followPagerSource(PagerSource.SEARCH_E621, _searchState.map { it.e621 }.distinctUntilChanged())
        }
    }

    /** The All tab's Tagged row: the query's words guessed as tags, the
     *  way the Tagged tab reads them — several words can be several tags
     *  ("Red Panda Raccoon" -> red_panda + raccoon), "-" excludes a tag
     *  and "~" joins tags into one either-group, and the results are the
     *  posts carrying every guessed tag (see TagAliases.parse, which the
     *  rebuilt query below runs through). Returns the rebuilt query (what
     *  the row's header shows and what See all opens in the Tagged tab, so
     *  it reproduces these same results) with its top posts, or null when
     *  no word guesses a tag. Words are segmented greedily, longest run
     *  first: a run is consecutive words joined with "_", matching a
     *  tag exactly, by another name of it, or as its start
     *  (see TagNames) (the old single-tag behaviour was the whole query
     *  as one such run). A run's "-" / "~" comes from its first word; a
     *  prefixed word always starts its own run, never joins the previous
     *  one. "@handle" words are not tags and are skipped, as is a word
     *  nothing matches, so one unguessable word never kills the row. */
    private suspend fun bestTaggedFor(query: String): Pair<String, List<MediaItem>>? {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        // Each word's operator prefix ("-", "~", or none) and its bare word.
        val prefixes = words.map { it.takeWhile { c -> c == '-' || c == '~' } }
        val bare = words.mapIndexed { i, w -> w.drop(prefixes[i].length).lowercase() }
        val include = ArrayList<String>()
        val either = ArrayList<String>()
        val exclude = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            if (bare[i].startsWith("@") || bare[i].isBlank()) { i++; continue }
            // Longest run first: unprefixed words after the first may join
            // it; a prefixed word always starts its own run.
            var matched: String? = null
            var runLen = 0
            var len = 1
            while (i + len <= words.size && len <= 4) {
                if (len > 1 && prefixes[i + len - 1].isNotEmpty()) break
                val candidate = bare.subList(i, i + len).joinToString("_")
                val tag = com.mediaviewer.util.TagNames.guess(candidate)
                if (tag != null) { matched = tag; runLen = len }
                len++
            }
            if (matched == null) { i++; continue }
            when {
                prefixes[i].contains('-') -> exclude += matched
                prefixes[i].contains('~') -> either += matched
                else -> include += matched
            }
            i += runLen
        }
        if (include.isEmpty() && either.isEmpty() && exclude.isEmpty()) return null
        // Rebuilt so a search (TagAliases.parse) reads exactly these groups — and so See all, which opens this string in the
        // Tagged tab, reproduces the row.
        val rebuilt = buildList {
            addAll(include)
            either.forEach { add("~$it") }
            exclude.forEach { add("-$it") }
        }.joinToString(" ")
        val uris = cloudSearch(rebuilt)?.let { taggedBy(it, null, 1).first }.orEmpty().distinct().take(12)
        if (uris.isEmpty()) return rebuilt to emptyList()
        val posts = bskyRepo.getPostsByUris(bskyToken, uris).getOrNull().orEmpty()
        val order = uris.withIndex().associate { (idx, u) -> u to idx }
        return rebuilt to filterHidden(posts).sortedBy { order[it.postUri] ?: Int.MAX_VALUE }
    }

    /** Search page's Posts tab scrolled near its end: the next page, like
     *  every other feed in the app. */
    fun loadMoreSearchPosts() {
        val st = _searchState.value
        val cursor = st.postsCursor ?: return
        if (st.loading || st.loadingMorePosts || st.query.isBlank() || (st.filter != SearchFilter.POSTS && st.filter != SearchFilter.ALL)) return
        _searchState.value = st.copy(loadingMorePosts = true)
        val query = st.query
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.searchPosts(bskyToken, query, cursor)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.searchPosts(bskyToken, query, cursor)
            }
            val cur = _searchState.value
            if (cur.query != query) return@launch
            result.onSuccess { (posts, next) ->
                val known = cur.posts.mapTo(HashSet()) { it.id }
                val fresh = posts.filter { it.id !in known }
                _searchState.value = cur.copy(
                    posts = cur.posts + fresh,
                    postsCursor = next?.takeIf { it.isNotBlank() && it != cursor },
                    loadingMorePosts = false
                )
            }.onFailure { _searchState.value = cur.copy(loadingMorePosts = false) }
        }
    }

    /** Search page's Feeds tab: "Add" on a feed result — writes it into the
     *  user's saved feeds (see BlueskyRepository.addSavedFeed) and refreshes
     *  the Hub's own feed-picker list so it shows up there immediately
     *  without needing to reopen the app. */
    fun addSavedFeedFromSearch(feed: SearchFeedResult) {
        viewModelScope.launch(ioDispatcher) {
            // (Pinned: Home's row shows only those, and an added one belongs there.)
            bskyRepo.addSavedFeed(bskyToken, feed.uri, pinned = true).onSuccess {
                loadAvailableFeeds()
            }
        }
    }

    // ── Hub: reorder / remove saved feeds ─────────────────────────────────
    // Optimistic: the Hub's row changes the moment the chip is dropped, and
    // the new order is written to the user's Bluesky preferences in the
    // background (so it matches in every AT Protocol app). Writes run one
    // at a time, newest state wins; a failure reloads the real list.
    private val feedPrefsMutex = Mutex()

    fun moveFeed(fromIndex: Int, toIndex: Int) {
        val list = _availableFeeds.value.toMutableList()
        if (fromIndex !in list.indices) return
        val to = toIndex.coerceIn(0, list.lastIndex)
        if (to == fromIndex) return
        list.add(to, list.removeAt(fromIndex))
        _availableFeeds.value = list
        persistFeedOrder(emptySet())
    }

    /** Pins / unpins a feed in the account's Bluesky saved feeds (shown at
     *  once; put back if saving fails). */
    fun toggleFeedPinned(uri: String) {
        val before = _availableFeeds.value
        val feed = before.firstOrNull { it.uri == uri } ?: return
        val pinned = !feed.pinned
        _availableFeeds.value = before.map { if (it.uri == uri) it.copy(pinned = pinned) else it }
        if (!_bskyLoggedIn.value) return
        viewModelScope.launch(ioDispatcher) {
            feedPrefsMutex.withLock {
                var result = bskyRepo.setFeedPinned(bskyToken, uri, pinned)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                    if (refreshBskyTokenIfPossible()) result = bskyRepo.setFeedPinned(bskyToken, uri, pinned)
                }
                result.onFailure {
                    _errorMessage.value = "Couldn't update your feeds: ${it.message}"
                    loadAvailableFeeds()
                }
            }
        }
    }

    fun removeFeed(uri: String) {
        val list = _availableFeeds.value
        if (list.none { it.uri == uri }) return
        _availableFeeds.value = list.filterNot { it.uri == uri }
        persistFeedOrder(setOf(uri))
    }

    private fun persistFeedOrder(removed: Set<String>) {
        if (!_bskyLoggedIn.value) return
        viewModelScope.launch(ioDispatcher) {
            feedPrefsMutex.withLock {
                val order = _availableFeeds.value.map { it.uri }
                var result = bskyRepo.saveFeedOrder(bskyToken, order, removed)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                    if (refreshBskyTokenIfPossible()) result = bskyRepo.saveFeedOrder(bskyToken, order, removed)
                }
                result.onFailure {
                    _errorMessage.value = "Couldn't update your feeds: ${it.message}"
                    loadAvailableFeeds()
                }
            }
        }
    }

    /** Opens a post found via search in its own standalone pager, the same
     *  way tapping into any other feed does — navDirection 0 since there's
     *  no meaningful slide direction coming from a flat search result list.
     *
     *  Item 4: now mirrors openPostFromProfileTab exactly — hides the search
     *  overlay instead of closing it (closeSearch() wipes _searchState
     *  entirely: query, results, active filter tab), so pinching back in
     *  from the post (pinchInFromPost()) restores the exact same search
     *  screen the person left, rather than reopening search from scratch. */
    fun openPostFromSearch(index: Int) {
        val item = _searchState.value.posts.getOrNull(index) ?: return
        com.mediaviewer.ui.StackFlight.openPost(item.id) { showSearchPost(index) }
    }

    private fun showSearchPost(index: Int) {
        val results = _searchState.value.posts
        if (index !in results.indices) return
        _mediaItems.value = results
        _currentIndex.value = index
        _navDirection.value = 0
        _authorFeedState.value = null
        activeFeedMode = ActiveFeedMode.NORMAL
        activeFeedActorDid = null
        _selectedFeedUri.value = null
        _searchOpen.value = false
        _searchHiddenBehindPost.value = true
        _screenState.value = ScreenState.FEED
        com.mediaviewer.ui.SearchReturn.opened = results[index].id
        followPagerSource(PagerSource.SEARCH_POSTS, _searchState.map { it.posts }.distinctUntilChanged())
    }

    /** The All tab's Tagged row: a tapped post opens the post itself (its
     *  See all still opens the Tagged tab — see SearchOverlay). The row's
     *  posts are not the Posts tab's list, so they cannot go through
     *  openPostFromSearch's index into state.posts; this opens over the
     *  row's own list instead, following it the same way. (Its pager
     *  source is SEARCH_POSTS, so reaching the end may fetch one more
     *  Posts-tab page into state.posts; the pager itself follows only
     *  allTagged and simply stops.) */
    fun openAllTaggedPost(item: MediaItem) = com.mediaviewer.ui.StackFlight.openPost(item.id) { showTaggedPost(item) }

    private fun showTaggedPost(item: MediaItem) {
        val results = _searchState.value.allTagged.distinctBy { it.postUri.ifBlank { it.id } }
        val index = results.indexOfFirst { it.id == item.id || (it.postUri.isNotBlank() && it.postUri == item.postUri) }
        if (index < 0) return
        _mediaItems.value = results
        _currentIndex.value = index
        _navDirection.value = 0
        _authorFeedState.value = null
        activeFeedMode = ActiveFeedMode.NORMAL
        activeFeedActorDid = null
        _selectedFeedUri.value = null
        _searchOpen.value = false
        _searchHiddenBehindPost.value = true
        _screenState.value = ScreenState.FEED
        followPagerSource(PagerSource.SEARCH_POSTS, _searchState.map { it.allTagged.distinctBy { it.postUri.ifBlank { it.id } } }.distinctUntilChanged())
    }

    fun openDmThread(convo: DmConversation) {
        if (convo.convoId.isBlank()) return // no history yet — nothing to show
        markConvoRead(convo.convoId)
        // A chat opened before shows straight away from memory while its
        // newest messages are fetched underneath.
        val cached = com.mediaviewer.platform.synchronizedCompat(dmThreadCache) { dmThreadCache[convo.convoId] }
        _dmThread.value = cached?.copy(convo = convo, loading = false, loadingMore = false) ?: DmThreadState(
            convo = convo, loading = true,
            members = if (convo.isGroup) convo.groupMembers.associateBy { it.did } else emptyMap()
        )
        if (convo.isGroup) viewModelScope.launch(ioDispatcher) {
            // Group chats: the whole member list, for every sender's
            // avatar/name/color (the convo itself only lists a few).
            bskyRepo.getConvoMembers(bskyToken, _bskyDid.value, convo.convoId).onSuccess { all ->
                val cur = _dmThread.value
                if (cur != null && cur.convo.convoId == convo.convoId) {
                    _dmThread.value = cur.copy(members = cur.members + all.associateBy { it.did })
                }
            }
        }
        viewModelScope.launch(ioDispatcher) {
            // Just the newest page first (small, so it appears quickly);
            // older messages load as the thread is scrolled up.
            bskyRepo.getConvoMessages(bskyToken, _bskyDid.value, convo.convoId, limit = 30)
                .onSuccess { (messages, cursor) ->
                    val cur = _dmThread.value
                    if (cur == null || cur.convo.convoId != convo.convoId) return@onSuccess
                    val next = cur.copy(
                        messages = messages, embeddedPosts = buildEmbeddedPosts(messages),
                        loading = false, cursor = cursor,
                        members = if (convo.isGroup) groupSenders(messages) + cur.members else cur.members
                    )
                    _dmThread.value = next
                    com.mediaviewer.platform.synchronizedCompat(dmThreadCache) { dmThreadCache[convo.convoId] = next }
                }
                .onFailure {
                    _dmThread.value = _dmThread.value?.copy(loading = false)
                    _errorMessage.value = it.message
                }
        }
    }

    /** Feature request #6: the profile page's "DM" interaction-bar button —
     *  looks for an existing conversation with this author first (so a
     *  thread with history opens showing that history), and falls back to
     *  getOrCreateConvo (same call [sendToSelectedRecipients] uses) for a
     *  brand new conversation with no messages yet. Either way, ends by
     *  opening the normal DM thread overlay on it. */
    fun openDmWithProfile(author: AuthorInfo) {
        if (!_bskyLoggedIn.value) return
        // Bug fix: this used to populate _dmThread without ever opening
        // DmInboxOverlay (gated separately by _dmInboxOpen — see
        // openDmInbox()) — MainActivity only renders that overlay when
        // dmInboxOpen is true, so the profile page's DM button silently
        // built a thread nobody could see. DmInboxOverlay itself already
        // knows how to show a single open thread with no conversation list
        // underneath it (that's what onSelectConvo &co. drive it into
        // normally), so opening straight into that same state works here
        // too.
        _dmInboxOpen.value = true
        // (Only a real chat counts — a mutual you've never messaged is in
        // the list too, with no chat yet, and used to make this do nothing.)
        val existing = _dmConversations.value.firstOrNull { it.member.did == author.did && !it.isGroup && it.convoId.isNotBlank() }
        if (existing != null) { openDmThread(existing); return }
        _dmThread.value = DmThreadState(convo = DmConversation(convoId = "", member = author, lastSentByUsAt = "", lastActivityAt = ""), loading = true)
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.getOrCreateConvo(bskyToken, _bskyDid.value, listOf(author.did))
                .onSuccess { convoId ->
                    val wasMutual = _dmConversations.value.any { it.member.did == author.did && it.isMutual }
                    val convo = DmConversation(convoId = convoId, member = author, lastSentByUsAt = "", lastActivityAt = "", isMutual = wasMutual)
                    _dmThread.value = DmThreadState(convo = convo, loading = true)
                    // Newly started chats show up in the DM list right away.
                    _dmConversations.value = listOf(convo) + _dmConversations.value.filter {
                        it.convoId != convoId && !(it.convoId.isBlank() && it.member.did == author.did)
                    }
                    bskyRepo.getConvoMessages(bskyToken, _bskyDid.value, convoId)
                        .onSuccess { (messages, cursor) ->
                            _dmThread.value = _dmThread.value?.copy(
                                messages = messages, embeddedPosts = buildEmbeddedPosts(messages),
                                loading = false, cursor = cursor
                            )
                        }
                        .onFailure { _dmThread.value = _dmThread.value?.copy(loading = false) }
                }
                .onFailure {
                    _dmThread.value = null
                    _errorMessage.value = "Couldn't open DM: ${it.message}"
                }
        }
    }

    // Item 12: parses each message's raw embed once when a batch of messages
    // loads, rather than re-parsing JSON on every recomposition.
    private fun buildEmbeddedPosts(messages: List<BskyMessageView>): Map<String, DmEmbeddedPost> =
        messages.mapNotNull { m -> bskyRepo.parseMessageEmbed(m.embed)?.let { m.id to it } }.toMap()

    fun closeDmThread() {
        _dmThread.value?.let { t -> if (t.convo.convoId.isNotBlank() && !t.loading) com.mediaviewer.platform.synchronizedCompat(dmThreadCache) { dmThreadCache[t.convo.convoId] = t } }
        _dmThread.value = null
    }

    /** Each chat as last shown, so reopening it is instant. */
    // The most recently opened chats only (each holds its messages): it
    // used to keep every chat opened this session.
    private val dmThreadCache = com.mediaviewer.util.LruMap<String, DmThreadState>(12)

    /** Group chats: the people who sent [messages], as far as known. */
    private fun groupSenders(messages: List<BskyMessageView>): Map<String, AuthorInfo> =
        messages.mapNotNull { m -> m.sender?.did?.let { d -> bskyRepo.chatProfiles[d]?.let { d to it } } }.toMap()

    // Item 12 follow-up: infinite-scroll-up for older DMs. `cursor` is
    // Bluesky's "further back in time" pagination token from the last fetch
    // (initial load or a previous call to this) — null means there's nothing
    // older left to load.
    fun loadMoreDmMessages() {
        val thread = _dmThread.value ?: return
        if (thread.loadingMore || thread.loading || thread.cursor == null) return
        _dmThread.value = thread.copy(loadingMore = true)
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.getConvoMessages(bskyToken, _bskyDid.value, thread.convo.convoId, thread.cursor)
                .onSuccess { (olderMessages, newCursor) ->
                    val current = _dmThread.value ?: return@onSuccess
                    // Older messages come back already in chronological order
                    // (same as the existing list), so they just prepend.
                    _dmThread.value = current.copy(
                        messages = olderMessages + current.messages,
                        embeddedPosts = current.embeddedPosts + buildEmbeddedPosts(olderMessages),
                        cursor = newCursor,
                        loadingMore = false,
                        members = if (current.convo.isGroup) groupSenders(olderMessages) + current.members else current.members
                    )
                }
                .onFailure { _dmThread.value = _dmThread.value?.copy(loadingMore = false) }
        }
    }

    // ── DM thread "shared posts" feed (item 12 follow-up) ───────────────────
    // Tapping a shared-post card in a DM thread opens a feed made of every
    // post shared *in that conversation* — both directions, unlike the
    // "From Friends" feed below which only ever shows posts others shared
    // with you. Reuses that same fetch, just scoped to one conversation.
    private val _dmFeedLoadingOverlay = MutableStateFlow(false)
    val dmFeedLoadingOverlay: StateFlow<Boolean> = _dmFeedLoadingOverlay

    fun openDmThreadSharedPostsFeed() {
        val convo = _dmThread.value?.convo ?: return
        viewModelScope.launch(ioDispatcher) {
            _dmFeedLoadingOverlay.value = true
            bskyRepo.getFriendsSharedPosts(bskyToken, _bskyDid.value, listOf(convo), includeSelfSent = true, selfAuthor = _selfProfile.value?.author)
                .onSuccess { items ->
                    if (items.isEmpty()) {
                        showToast("No Shared Posts")
                    } else {
                        _currentIndex.value = 0
                        leaveFeedPages()
                        feedCursor = null
                        activeFeedMode = ActiveFeedMode.FRIENDS
                        activeFeedActorDid = null
                        _mediaItems.value = filterHidden(items)
                        _navDirection.value = 0
                        _dmThread.value = null
                        _dmInboxOpen.value = false
                        _screenState.value = ScreenState.FEED
                    }
                }
                .onFailure { showToast("Feed Empty") }
            _dmFeedLoadingOverlay.value = false
        }
    }

    /** Composer → a video was attached (or its thumbnail changed): the
     *  upload starts now, so posting later is quick. */
    fun prepareVideoUpload(video: com.mediaviewer.platform.PlatformUri, thumbnail: com.mediaviewer.platform.PlatformUri?) {
        if (!_bskyLoggedIn.value) return
        bskyRepo.prepareVideoUpload(bskyToken, _bskyDid.value, platform.context, video, thumbnail)
    }

    fun cancelVideoUpload() = bskyRepo.cancelVideoUpload()

    /**
     * A shared post tapped in a chat: that very post opens straight away,
     * built from the messages already on screen (nothing is loaded again).
     * Swiping moves through the other posts shared in the chat, newest
     * first. The chat stays underneath and comes back when the feed is left.
     * Like/repost state and counters are filled in right after, in one
     * request, without moving the post you're on.
     */
    fun openDmSharedPost(messageId: String) {
        val thread = _dmThread.value ?: return
        val convo = thread.convo
        val me = _bskyDid.value
        val selfAuthor = _selfProfile.value?.author
        var startId: String? = null
        val built = ArrayList<MediaItem>()
        thread.messages.sortedByDescending { it.sentAt }.forEach { m ->
            val parsed = bskyRepo.sharedPostItems(m.embed)
            if (parsed.isEmpty()) return@forEach
            val senderDid = m.sender?.did
            val sender = when {
                senderDid == null -> convo.member
                senderDid == me -> selfAuthor ?: AuthorInfo(did = me, handle = me, displayName = "You", avatarUrl = null)
                convo.isGroup -> thread.members[senderDid] ?: convo.groupMembers.firstOrNull { it.did == senderDid } ?: convo.member
                else -> convo.member
            }
            if (m.id == messageId) startId = parsed.first().id
            parsed.forEach { built += it.copy(sentByAuthor = sender, sentByMessage = m.text, sentByConvoId = convo.convoId, sentByIsRepost = false) }
        }
        val shown = filterHidden(built).distinctBy { it.id }
        val start = shown.indexOfFirst { it.id == startId }
        if (start < 0) { openDmThreadSharedPostsFeed(); return }
        tapHaptic()
        if (profileFeedReturn == null || !isProfileFeedActive()) {
            profileFeedReturn = ProfileFeedReturn(
                _authorFeedState.value, _mediaItems.value, _currentIndex.value, feedCursor,
                activeFeedMode, activeFeedActorDid, _selectedFeedUri.value, _screenState.value
            )
        }
        val pseudo = AuthorInfo(me, PROFILE_FEED_HANDLE_PREFIX + "stellar-dm://" + convo.convoId, "Shared Posts", null)
        val cur = _authorFeedState.value
        _authorFeedState.value = cur?.copy(author = pseudo) ?: AuthorFeedSavedState(
            author = pseudo, items = _mediaItems.value, currentIndex = _currentIndex.value,
            cursor = feedCursor, feedUri = _selectedFeedUri.value
        )
        feedLoadGeneration++
        val generation = feedLoadGeneration
        feedCursor = null
        isLoadingMore = false
        activeFeedMode = ActiveFeedMode.EXTERNAL
        activeFeedActorDid = null
        // (No feed behind it to page through: everything is already here.)
        externalFeedUri = null
        _mediaItems.value = shown
        _currentIndex.value = start
        _navDirection.value = 0
        _isLoading.value = false
        // A profile open underneath (DMs opened from a profile page)
        // would otherwise sit on top of this feed — hide it, the way
        // profile feeds do; closeProfileFeed shows it again on exit.
        _profileOverlay.value?.let { if (!it.hidden) _profileOverlay.value = it.copy(hidden = true) }
        _dmHiddenBehindFeed.value = true
        _screenState.value = ScreenState.FEED
        viewModelScope.launch(ioDispatcher) {
            val fresh = bskyRepo.getPostsByUris(bskyToken, shown.map { it.postUri }.filter { it.isNotBlank() }.distinct()).getOrNull() ?: return@launch
            if (fresh.isEmpty()) return@launch
            val byId = fresh.associateBy { it.id }
            withContext(Dispatchers.Main) {
                if (generation != feedLoadGeneration || !_dmHiddenBehindFeed.value) return@withContext
                _mediaItems.value = _mediaItems.value.map { old ->
                    byId[old.id]?.copy(
                        sentByAuthor = old.sentByAuthor, sentByMessage = old.sentByMessage,
                        sentByConvoId = old.sentByConvoId, sentByIsRepost = false
                    ) ?: old
                }
            }
        }
    }

    // ── Item 8: Hub "Friends" section (Profiles/Reviews) ────────────────────
    // "Friends" is the same set used for the "From Friends" feed and the DM-
    // thread shared-posts feed: mutuals/contacts the person has an existing
    // DM conversation with (dmConversations, already loaded for the DM
    // inbox). Profiles just reuses that list directly for its avatar row;
    // Reviews needs its own fetch, done once lazily the first time the tab
    // is opened rather than eagerly on every Hub visit.
    // Item (this session): Reviews/Blogs are now sourced from local
    // "Subscribe" lists (see the profile Reviews/Blogs tabs' sub-row, and
    // PreferencesManager.SUBSCRIBED_REVIEW_DIDS/SUBSCRIBED_BLOG_DIDS) instead
    // of the removed Jetstream/firehose "everyone you follow" pipeline —
    // direct-per-account PDS fetches (see BlueskyRepository.
    // getSubscribedReviews/getSubscribedBlogs), bounded to whatever the user
    // actually opted into rather than their whole follow list. No firehose,
    // no Jetstream, no listRecords fan-out beyond the subscribed set.
    private val _subscribedReviewDids = MutableStateFlow<Set<String>>(emptySet())
    val subscribedReviewDids: StateFlow<Set<String>> = _subscribedReviewDids
    private val _subscribedBlogDids = MutableStateFlow<Set<String>>(emptySet())
    val subscribedBlogDids: StateFlow<Set<String>> = _subscribedBlogDids

    private val _friendsReviews = MutableStateFlow<List<FriendPopfeedReview>>(emptyList())
    val friendsReviews: StateFlow<List<FriendPopfeedReview>> = combine(_friendsReviews, com.mediaviewer.util.BlockedAccounts.version) { list, _ ->
        list.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _friendsBlogs = MutableStateFlow<List<FriendLeafletBlog>>(emptyList())
    val friendsBlogs: StateFlow<List<FriendLeafletBlog>> = combine(_friendsBlogs, com.mediaviewer.util.BlockedAccounts.version) { list, _ ->
        list.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _friendsReviewsLoading = MutableStateFlow(false)
    val friendsReviewsLoading: StateFlow<Boolean> = _friendsReviewsLoading
    private var reviewsBlogsLoaded = false

    // Feature (this session): a real, non-artificial "cold start finished
    // restoring session state" signal for the app-launch pixel transition
    // (see PixelMatrixOverlay/PixelTransitionController and AppRoot's
    // wiring) — flips true once the init{} auth-restore coroutine below has
    // actually read every stored preference and kicked off whichever
    // initial load applies, not after some guessed/fixed delay.
    private val _appInitialized = MutableStateFlow(false)
    val appInitialized: StateFlow<Boolean> = _appInitialized

    /** Toggles whether `author` is subscribed for the Hub's Reviews section
     *  — called from the "Subscribe" button on their profile's Reviews tab.
     *  Refetches immediately afterward so the Hub (and the button's own
     *  state, read from subscribedReviewDids) reflects the change right
     *  away rather than only on the next Hub visit. */
    fun toggleReviewSubscription(author: AuthorInfo) {
        viewModelScope.launch(ioDispatcher) {
            prefs.toggleSubscribedReviewDid(author.did)
            reviewsBlogsLoaded = false
            loadFriendsReviewsIfNeeded(force = true)
        }
    }

    /** Unfollowing someone also drops them from the Reviews/Blogs
     *  subscription lists: their cards leave the Hub's rows straight away,
     *  then both rows are reloaded. */
    private suspend fun unsubscribeOnUnfollow(did: String) {
        val hadReviews = did in _subscribedReviewDids.value
        val hadBlogs = did in _subscribedBlogDids.value
        if (!hadReviews && !hadBlogs) return
        if (hadReviews) prefs.toggleSubscribedReviewDid(did)
        if (hadBlogs) prefs.toggleSubscribedBlogDid(did)
        _friendsReviews.value = _friendsReviews.value.filterNot { it.author.did == did }
        _friendsBlogs.value = _friendsBlogs.value.filterNot { it.author.did == did }
        reviewsBlogsLoaded = false
        loadFriendsReviewsIfNeeded(force = true)
    }

    /** Blogs-tab equivalent of [toggleReviewSubscription]. */
    fun toggleBlogSubscription(author: AuthorInfo) {
        viewModelScope.launch(ioDispatcher) {
            prefs.toggleSubscribedBlogDid(author.did)
            reviewsBlogsLoaded = false
            loadFriendsReviewsIfNeeded(force = true)
        }
    }

    // ── Automatic Reviews/Blogs subscriptions ──────────────────────────────
    // Replaces the manual "Subscribe" button (removed from the profile
    // Reviews/Blogs sub-rows this session) with two complementary passive
    // paths that need zero extra PDS calls of their own:
    //  1. [maybeAutoSubscribeOnProfileOpen] — opening any profile already
    //     fetches that account's blogs/reviews (see openProfile below); if
    //     it turns out they have some, and the signed-in user follows them
    //     (or it's their own profile), fold them into the subscribed list
    //     right there. Runs on every profile open, not just the first,
    //     since it also keeps [rememberedTitlesJson-free] — no separate
    //     "remembered titles" cache is kept here; friendsReviews/
    //     friendsBlogs (backed by HUB_REVIEWS_CACHE_JSON/HUB_BLOGS_CACHE_JSON)
    //     already is that cache, refreshed by loadFriendsReviewsIfNeeded.
    //  2. [startFollowerScan] — a one-time (or user-re-triggered) sweep of
    //     every account the user follows, for the accounts they never
    //     happen to open a profile for.
    private fun maybeAutoSubscribeOnProfileOpen(
        author: AuthorInfo, isFollowingOrSelf: Boolean, hasReviews: Boolean, hasBlogs: Boolean
    ) {
        if (!hasReviews && !hasBlogs) return
        viewModelScope.launch(ioDispatcher) {
            // Bug fix (reviews from followed accounts never reaching the
            // Hub): the reviews/blogs probes usually finish before the full
            // profile does, and until then the profile's author is just the
            // one from the post that was tapped — which often doesn't carry
            // "you follow them" at all. So a followed account looked
            // unfollowed and was skipped. When it isn't clear yet, wait for
            // the real profile (or look it up) before deciding.
            val follows = isFollowingOrSelf || run {
                val fromOverlay = withTimeoutOrNull(10_000) {
                    while (true) {
                        val o = _profileOverlay.value
                        if (o == null || o.author.did != author.did) break
                        if (o.profile?.viewerKnown == true) return@withTimeoutOrNull o.author.isFollowing
                        delay(150)
                    }
                    null
                }
                fromOverlay ?: bskyRepo.getFullProfile(bskyToken, author.did).getOrNull()?.author?.isFollowing ?: false
            }
            if (!follows) return@launch
            if (hasReviews) prefs.addSubscribedReviewDidIfMissing(author.did)
            if (hasBlogs) prefs.addSubscribedBlogDidIfMissing(author.did)
            // Cheap to just re-run — loadFriendsReviewsIfNeeded's own cache
            // means this doesn't cost anything if nothing actually changed,
            // and force=true is what makes a newly-subscribed account's
            // content show up in the Hub without waiting for the next
            // natural Hub visit.
            reviewsBlogsLoaded = false
            loadFriendsReviewsIfNeeded(force = true)
        }
    }

    private val _followerScanState = MutableStateFlow<FollowerScanState>(FollowerScanState.Idle)
    val followerScanState: StateFlow<FollowerScanState> = _followerScanState
    private val _followerScanCompletedOnce = MutableStateFlow(false)
    val followerScanCompletedOnce: StateFlow<Boolean> = _followerScanCompletedOnce
    private var followerScanJob: Job? = null

    /** Feature: one-time (or user-re-triggered) follower scan — the active
     *  counterpart to [maybeAutoSubscribeOnProfileOpen]'s passive path.
     *  Walks every account the signed-in user follows (plus their own
     *  account, checked first on every run) probing each for Popfeed
     *  reviews / Leaflet blogs, so accounts the user never happens to open
     *  a profile for still end up in the local subscription lists —
     *  without ever touching Jetstream/firehose or any "everyone's
     *  activity" pipeline, just a direct per-account read.
     *
     *  Pacing: this is the same family of request as getSubscribedReviews/
     *  getSubscribedBlogs (see that doc comment for the actual documented
     *  Bluesky HTTP limit this is sized against), but can run against
     *  thousands of accounts in one go instead of the tens a subscribed
     *  list normally holds — so it runs far more conservatively:
     *  concurrency [SCAN_CONCURRENCY] with a fixed [SCAN_STAGGER_MS] delay
     *  before each probe, well under the ~10 req/sec sustained budget with
     *  wide margin left for whatever unknown limit a given third-party PDS
     *  might have of its own. This is explicitly allowed to take a while.
     *
     *  Resumable: the follows-list pagination cursor is persisted after
     *  every fully-processed page (FOLLOWER_SCAN_CURSOR), so an app kill
     *  mid-scan doesn't cost re-spending PDS calls re-checking accounts
     *  already resolved on the next [resume]d run. [resume] = false (the
     *  Settings "rescan from scratch" action) ignores any saved cursor and
     *  walks the whole follow list again — for picking up accounts that
     *  only started posting reviews/blogs after the last scan.
     */
    fun startFollowerScan(resume: Boolean = true) {
        // (v3 has no Hub rows for these, and its title pages ask the AppView.)
        if (com.mediaviewer.util.UiToggles.v3Ui) return
        if (followerScanJob?.isActive == true) return
        val myDid = _bskyDid.value
        if (myDid.isBlank()) return
        followerScanJob = viewModelScope.launch(ioDispatcher) {
            val scanned = com.mediaviewer.platform.AtomicInteger(0)
            val reviewsFound = com.mediaviewer.platform.AtomicInteger(0)
            val blogsFound = com.mediaviewer.platform.AtomicInteger(0)
            _followerScanState.value = FollowerScanState.Scanning(0, 0, 0)

            suspend fun probe(did: String) {
                val reviews = runCatching { bskyRepo.getPopfeedReviews(did, probeConcurrently = did == myDid) }.getOrDefault(emptyList())
                val blogs = runCatching { bskyRepo.getLeafletBlogs(did, probeConcurrently = did == myDid) }.getOrDefault(emptyList())
                if (reviews.isNotEmpty()) { prefs.addSubscribedReviewDidIfMissing(did); reviewsFound.incrementAndGet() }
                if (blogs.isNotEmpty()) { prefs.addSubscribedBlogDidIfMissing(did); blogsFound.incrementAndGet() }
                val s = scanned.incrementAndGet()
                _followerScanState.value = FollowerScanState.Scanning(s, reviewsFound.get(), blogsFound.get())
            }

            // The user's own account, every run, never gated behind the
            // resumable cursor below — this is what keeps a resumed or
            // re-triggered scan picking up the signed-in user's own new
            // reviews/blogs even though it's just one account.
            runCatching { probe(myDid) }

            var cursor: String? = if (resume) prefs.followerScanCursor.first() else null
            val gate = Semaphore(SCAN_CONCURRENCY)
            while (true) {
                val page = bskyRepo.getFollowsPage(bskyToken, myDid, cursor).getOrNull() ?: break
                val (dids, nextCursor) = page
                if (dids.isNotEmpty()) {
                    coroutineScope {
                        dids.filter { it != myDid }.forEach { did ->
                            launch {
                                gate.withPermit {
                                    delay(SCAN_STAGGER_MS)
                                    runCatching { probe(did) }
                                }
                            }
                        }
                    }
                }
                prefs.setFollowerScanCursor(nextCursor)
                cursor = nextCursor
                if (cursor.isNullOrBlank()) break
            }

            prefs.setFollowerScanCompleted(true)
            prefs.setFollowerScanCursor(null)
            prefs.setFollowerScanLastRunMs(com.mediaviewer.platform.currentTimeMillis())
            _followerScanCompletedOnce.value = true
            _followerScanState.value = FollowerScanState.Completed(scanned.get(), reviewsFound.get(), blogsFound.get())

            reviewsBlogsLoaded = false
            loadFriendsReviewsIfNeeded(force = true)
        }
    }

    /** Dismisses the completion popup back to a quiet Idle state — called
     *  when the user taps the popup's close bubble. Leaves the persisted
     *  followerScanCompleted flag (and therefore [followerScanCompletedOnce])
     *  alone, so the Hub's intro bubble stays gone afterward. */
    fun dismissFollowerScanResult() {
        if (_followerScanState.value is FollowerScanState.Completed) _followerScanState.value = FollowerScanState.Idle
    }

    companion object {
        /** Marks a Share with target that's a profile, not a post. */
        const val PROFILE_SHARE_PREFIX = "profile-share:"
        private const val SCAN_CONCURRENCY = 2
        private const val SCAN_STAGGER_MS = 350L
        /** How long after launch the reads nothing on the Hub needs wait. */
        /** Chats read at the same time for From Friends (v3). */
        private const val FRIENDS_AT_ONCE = 12
        private const val LAUNCH_SETTLE_MS = 4_000L
    }

    /** Loads (or reloads) the Hub's Reviews/Blogs sections from the current
     *  subscribed-DID sets. Cache-first, same instant-on-restart shape the
     *  old firehose indexer had: the last persisted snapshot publishes
     *  immediately, then a fresh fetch runs and overwrites/persists it.
     *  `force = true` (subscribe/unsubscribe, or the Hub's manual refresh
     *  bubble) bypasses the "already loaded this session" guard. */
    fun loadFriendsReviewsIfNeeded(force: Boolean = false) {
        // (Only the Hub's rows show these, and v3 has no Hub. Going back to
        // v2 loads them: see onUiVersionChanged.)
        if (com.mediaviewer.util.UiToggles.v3Ui) return
        if (reviewsBlogsLoaded && !force) return
        // A forced reload asked for while one is already running (e.g. a
        // newly-subscribed account from a profile you just opened) used to
        // be silently dropped — the running load had already read the old
        // subscription list, so the new account's reviews never appeared.
        // Now it's queued and runs as soon as the current load finishes.
        // Bug fix (per feedback — Hub reviews/blogs briefly show cached
        // content on app start, then disappear a few seconds later): this
        // used to be two separate lines — `if (_friendsReviewsLoading.value)
        // return` immediately followed by `_friendsReviewsLoading.value =
        // true` — which is a classic check-then-act race. This function is
        // no longer only ever called from one place at a time: on a
        // Hub-first cold start (this session's change), the Hub's own
        // LaunchedEffect(Unit) calls this the instant AtProtocolPageContent
        // composes (on the Main thread) at essentially the same moment
        // startHubBackgroundWarmup's retry loop (this session's earlier
        // fix) also calls it — from ioDispatcher, a genuinely
        // multi-threaded dispatcher. Both can read `_friendsReviewsLoading`
        // as false before either has had a chance to set it true, so both
        // proceed: two independent coroutines both re-run the "load cache
        // from disk" step, both do their own network fetch, and whichever
        // of the two finishes (and clears the loading flag) *first* lets
        // the retry loop's `while (_friendsReviewsLoading.value) delay(300)`
        // wait exit and re-check `isDone` while the *other* copy is still
        // mid-flight — exactly the kind of overlapping-attempt scenario
        // that can end with a still-running older fetch's later, unluckier
        // result (or a subscribed-DID snapshot read mid-race) landing after
        // a newer one and stomping good data with stale/incomplete data.
        // `compareAndSet` makes the whole check-and-claim a single atomic
        // operation — whichever caller sees `false` and swaps it to `true`
        // is the only one that proceeds; every other concurrent caller's
        // compareAndSet fails (sees `true` already) and returns immediately,
        // the same guarantee `if` + separate assignment was only *supposed*
        // to provide.
        if (!_friendsReviewsLoading.compareAndSet(false, true)) {
            if (!force) return
            friendsReloadPending = true
            // The running load may have finished in the meantime (and so
            // missed the flag) — if so, claim it and go now.
            if (!_friendsReviewsLoading.compareAndSet(false, true)) return
            friendsReloadPending = false
        }
        viewModelScope.launch(ioDispatcher) {
            // Bug fix (reviews/blogs getting stuck on "not loading"): the
            // actual network fetch below used to run un-guarded — any
            // exception from it (a real network failure, a malformed
            // record, anything) skipped straight past
            // `_friendsReviewsLoading.value = false`, leaving the Hub
            // permanently stuck showing its loading state (every future
            // call short-circuits on the loading-guard above, and there's
            // no other path that resets it) until the process restarts.
            // try/finally now guarantees that flag always clears, and a
            // failed fetch keeps whatever was already showing (cache or
            // the previous successful fetch) instead of wiping it to
            // empty — better to show slightly-stale content than none.
            try {
                if (!force) {
                    // Instant snapshot from disk before the network round-trip —
                    // never leave the Hub blank while the fetch below is in flight.
                    runCatching {
                        // Bug fix: LeafletBlog gained a `blocks` field this
                        // session that older on-disk caches (written before
                        // it existed) don't have — see LeafletBlog.blocks'
                        // own doc comment for why a missing key can't just
                        // fall back to that field's declared default under
                        // Gson's normal reflective deserialization. This
                        // explicit deserializer sidesteps the whole
                        // problem by never asking Gson to populate `blocks`
                        // from cached JSON at all; the live fetch below
                        // supplies real block data moments later anyway.
                        // LeafletBlog.blocks is @Transient: never cached,
                        // always emptyList() from cache (see its doc comment).
                        val cachedReviews: List<FriendPopfeedReview> = prefs.hubReviewsCacheJson.first()?.takeIf { it.isNotBlank() }
                            ?.let { runCatching { com.mediaviewer.json.StellarJson.default.decodeFromString<List<FriendPopfeedReview>>(it) }.getOrNull() } ?: emptyList()
                        val cachedBlogs: List<FriendLeafletBlog> = prefs.hubBlogsCacheJson.first()?.takeIf { it.isNotBlank() }
                            ?.let { runCatching { com.mediaviewer.json.StellarJson.default.decodeFromString<List<FriendLeafletBlog>>(it) }.getOrNull() } ?: emptyList()
                        if (cachedReviews.isNotEmpty()) _friendsReviews.value = cachedReviews
                        if (cachedBlogs.isNotEmpty()) _friendsBlogs.value = cachedBlogs
                    }
                }
                val reviewDids = prefs.subscribedReviewDids.first()
                val blogDids = prefs.subscribedBlogDids.first()
                _subscribedReviewDids.value = reviewDids
                _subscribedBlogDids.value = blogDids
                // Bug fix (reviews/blogs sections sometimes showing only
                // one, or neither, despite being subscribed to both): this
                // used to fetch `reviews` then `blogs` into two sequential
                // `val`s and only ever published EITHER to state — and only
                // cached them — once BOTH had finished without throwing.
                // If the blogs fetch threw for any reason, the reviews
                // result was silently discarded right along with it (and
                // vice versa if reviews threw first, since `blogs` never
                // even got a chance to run) — so a transient failure on
                // just one side could wipe out a perfectly good result on
                // the other, or leave both sections stuck on whatever
                // (possibly incomplete) cache snapshot was loaded above.
                // Each is now fetched, published to its own state, and
                // cached independently and in parallel, so a failure in
                // one no longer discards — or blocks — a success in the
                // other, and each section updates the moment its own fetch
                // resolves rather than waiting on its sibling.
                var reviewsOk = true
                var blogsOk = true
                coroutineScope {
                    val reviewsJob = async {
                        if (reviewDids.isEmpty()) {
                            _friendsReviews.value = emptyList()
                        } else {
                            runCatching { bskyRepo.getSubscribedReviews(bskyToken, reviewDids.toList()) }
                                .onSuccess { _friendsReviews.value = it }
                                .onFailure { reviewsOk = false }
                        }
                    }
                    val blogsJob = async {
                        if (blogDids.isEmpty()) {
                            _friendsBlogs.value = emptyList()
                        } else {
                            runCatching { bskyRepo.getSubscribedBlogs(bskyToken, blogDids.toList()) }
                                .onSuccess { _friendsBlogs.value = it }
                                .onFailure { blogsOk = false }
                        }
                    }
                    reviewsJob.await()
                    blogsJob.await()
                }
                // Only counted as fully "loaded" (which stops the
                // retryWithBackoff warmup loop in startHubBackgroundWarmup
                // from retrying) once both sides have actually succeeded —
                // a partial success still updated its own section above,
                // but the loop keeps quietly retrying in the background
                // until the other side catches up too.
                reviewsBlogsLoaded = reviewsOk && blogsOk
                runCatching {
                    prefs.setHubCache(com.mediaviewer.json.StellarJson.default.encodeToString<List<FriendPopfeedReview>>(_friendsReviews.value), com.mediaviewer.json.StellarJson.default.encodeToString<List<FriendLeafletBlog>>(_friendsBlogs.value), com.mediaviewer.platform.currentTimeMillis())
                }
            } finally {
                _friendsReviewsLoading.value = false
                if (friendsReloadPending) {
                    friendsReloadPending = false
                    loadFriendsReviewsIfNeeded(force = true)
                }
            }
        }
    }
    @kotlin.concurrent.Volatile private var friendsReloadPending = false

    /** Hub refresh bubble — re-checks Mutuals, Reviews, and Blogs against
     *  the network, bypassing every "already loaded" guard. Live sections
     *  aren't included: they already refresh on their own visit-driven
     *  loader and weren't part of what was asked for here.
     *  Bug fix: this used to call a `loadDmRecipients(force = true)` that
     *  didn't actually exist on the ViewModel (only as a same-named
     *  BlueskyRepository function with an unrelated (token, myDid)
     *  signature) — an unresolved-reference compile error. The real
     *  unconditional Mutuals reloader is loadDmConversationsBlocking;
     *  ensureDmConversationsLoaded/ensureDmConversationsLoadedSuspend both
     *  short-circuit if a list is already loaded, which is exactly the
     *  "already loaded" guard this button needs to bypass. */
    fun refreshHub() {
        viewModelScope.launch(ioDispatcher) { loadDmConversationsBlocking(silent = true) }
        loadFriendsReviewsIfNeeded(force = true)
    }

    /** Settings → Dev Tools → "Force Refresh Hub": reloads every Hub row —
     *  Mutuals, Reviews/Blogs, Livestreams, the feed list, your profile and
     *  any Hub lists — ignoring what's already loaded. */
    fun forceRefreshHub() {
        if (!_bskyLoggedIn.value) return
        tapHaptic()
        refreshHub()
        refreshBlueskyLiveNow()
        liveFriendsLoaded = false
        loadLiveFriendsIfNeeded()
        loadAvailableFeeds()
        loadSelfProfile()
        com.mediaviewer.util.HubLayout.rows.filter { it.hasMembers && it.enabled }.forEach { row ->
            loadHubListIfNeeded(row.contentKey, force = true)
        }
        showToast("Refreshing the Hub…")
    }

    // ── Customize Hub: list rows ─────────────────────────────────────────────
    /** One Hub list row's loaded content (see BlueskyRepository.getHubListContent). */
    data class HubListState(
        val loading: Boolean = false,
        val members: List<AuthorInfo> = emptyList(),
        val posts: List<MediaItem> = emptyList(),
        val loadedAt: Long = 0L,
        val failed: Boolean = false,
        /** Where the next page of posts starts (null = the list feed has
         *  run out; older posts then come from the members' own feeds). */
        val postsCursor: String? = null,
        val loadingMore: Boolean = false,
        /** Every member's own feed has been read to the end too. */
        val membersExhausted: Boolean = false,
        /** A built feed's blogs and reviews (see LocalFeed.blogs/reviews). */
        val blogs: List<FriendLeafletBlog> = emptyList(),
        val reviews: List<FriendPopfeedReview> = emptyList(),
        /** A built feed's livestreams (see LocalFeed.livestreams): who it reads from is live right now. */
        val liveStreams: List<StreamplaceLiveStream> = emptyList(),
        val liveNow: List<BlueskyLiveNowStream> = emptyList()
    ) {
        val hasMore: Boolean get() = postsCursor != null || !membersExhausted
    }

    /** One list member's own feed, read in pages once the list feed runs
     *  out (see loadHubListFromMembers). [oldest] is the createdAt of the
     *  oldest post fetched so far; [buffer] holds fetched posts that can't
     *  be shown yet because another member might still have newer ones. */
    private class HubMemberFeed {
        var cursor: String? = null
        var started = false
        var done = false
        var oldest = Long.MAX_VALUE
        val buffer = ArrayList<Pair<Long, MediaItem>>()
    }
    /** list URI -> member DID -> that member's feed state. Guarded by hubListLock. */
    private val hubMemberFeeds = HashMap<String, LinkedHashMap<String, HubMemberFeed>>()
    private val _hubLists = MutableStateFlow<Map<String, HubListState>>(emptyMap())
    val hubLists: StateFlow<Map<String, HubListState>> = _hubLists
    private val hubListLock = Any()

    private fun setHubList(uri: String, transform: (HubListState) -> HubListState) {
        com.mediaviewer.platform.synchronizedCompat(hubListLock) {
            val map = _hubLists.value
            _hubLists.value = map + (uri to transform(map[uri] ?: HubListState()))
        }
    }

    /** Loads a Hub list row (members + their latest posts) from the AppView.
     *  Kept for 5 minutes unless [force]d. */
    fun loadHubListIfNeeded(uri: String, force: Boolean = false) {
        if (!_bskyLoggedIn.value || uri.isBlank() || com.mediaviewer.util.UiToggles.v3Ui) return
        com.mediaviewer.platform.synchronizedCompat(hubListLock) {
            // Built-feed rows (the Hub's Feed Builder rows, a profile's
            // Home tab rows) share this map but are filled by loadFeedRow,
            // never as lists — their keys aren't list URIs, so loading one
            // as a list can only fail and stamp the row failed. (The
            // foreground sweep passes every key in the map here, which is
            // how a viewer's still-empty Home folder rows got stuck on
            // "Couldn't load this feed".)
            if (feedRowSpecs.containsKey(uri)) return
            val cur = _hubLists.value[uri]
            if (cur?.loading == true) return
            // Loaded content is kept for 5 minutes; a failure only briefly,
            // so the row can recover by itself.
            val keepFor = if (cur?.failed == true) 15_000L else 5 * 60_000L
            if (!force && cur != null && com.mediaviewer.platform.currentTimeMillis() - cur.loadedAt < keepFor) return
            // A Profiles row (accounts kept on this device, no Bluesky list):
            // its members are already known; their posts are read straight
            // from each account's own feed, merged newest first (the same
            // reader a list row falls back to — see loadHubListFromMembers).
            val profilesRow = com.mediaviewer.util.HubLayout.rows.firstOrNull { it.isProfiles && it.id == uri }
            if (profilesRow != null) {
                val members = profilesRow.profiles
                    .filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.did) }
                    .map { AuthorInfo(did = it.did, handle = it.handle, displayName = it.displayName, avatarUrl = it.avatarUrl) }
                val sameMembers = cur != null && cur.members.map { it.did } == members.map { it.did }
                if (!sameMembers || force) hubMemberFeeds.remove(uri)
                _hubLists.value = _hubLists.value + (uri to HubListState(
                    loading = false, members = members,
                    posts = if (sameMembers && !force) cur?.posts ?: emptyList() else emptyList(),
                    loadedAt = com.mediaviewer.platform.currentTimeMillis(),
                    postsCursor = null, membersExhausted = members.isEmpty()
                ))
                return
            }
            if (uri.startsWith("profiles:")) return
            _hubLists.value = _hubLists.value + (uri to (cur ?: HubListState()).copy(loading = true))
        }
        val turn = hubTurn()
        viewModelScope.launch(ioDispatcher) {
            var settled = false
            try {
            var result = bskyRepo.getHubListContent(bskyToken, _bskyDid.value, uri)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.getHubListContent(bskyToken, _bskyDid.value, uri)
            }
            awaitHubTurn(turn)
            settled = true
            result.onSuccess { content ->
                val posts = filterHidden(content.posts)
                com.mediaviewer.platform.synchronizedCompat(hubListLock) { hubMemberFeeds.remove(uri) }
                setHubList(uri) {
                    HubListState(
                        loading = false, members = content.members, posts = posts,
                        loadedAt = com.mediaviewer.platform.currentTimeMillis(), postsCursor = content.postsCursor,
                        membersExhausted = content.members.isEmpty()
                    )
                }
                // Keep the row's name in step with the list's real name
                // (renamed here or in another app).
                content.name?.takeIf { it.isNotBlank() }?.let { name ->
                    withContext(Dispatchers.Main) { com.mediaviewer.util.HubLayout.renameList(uri, name) }
                }
                // Only a few posts on the first page: fill the row right away
                // (rows in Posts mode only — Accounts mode never shows them).
                val showsPosts = com.mediaviewer.util.HubLayout.rows.any { it.contentKey == uri && it.showPosts }
                if (showsPosts && posts.size < HUB_LIST_BATCH) loadMoreHubList(uri)
            }.onFailure {
                setHubList(uri) { it.copy(loading = false, failed = true, loadedAt = com.mediaviewer.platform.currentTimeMillis()) }
            }
            } finally {
                if (!settled) setHubList(uri) { it.copy(loading = false, failed = true, loadedAt = com.mediaviewer.platform.currentTimeMillis()) }
                releaseHubTurn(turn)
            }
        }
    }

    // The Hub's rows load side by side but show in order, top to bottom: a
    // row's first page waits (a few seconds at most) for every row asked
    // for before it — the rows above it — to show theirs first.
    private val hubTurnLock = Any()
    private var hubTurnNext = 0L
    private val hubTurnFinished = HashSet<Long>()
    private val hubTurnDone = MutableStateFlow(0L)
    private fun hubTurn(): Long = com.mediaviewer.platform.synchronizedCompat(hubTurnLock) { hubTurnNext++ }
    private suspend fun awaitHubTurn(turn: Long) {
        kotlinx.coroutines.withTimeoutOrNull(4000) { hubTurnDone.first { it >= turn } }
    }
    private fun releaseHubTurn(turn: Long) = com.mediaviewer.platform.synchronizedCompat(hubTurnLock) {
        hubTurnFinished.add(turn)
        var d = hubTurnDone.value
        while (d in hubTurnFinished) { hubTurnFinished.remove(d); d++ }
        hubTurnDone.value = d
    }

    /** A Hub list row in Posts mode scrolled to its end: the next page.
     *  Reads Bluesky's list feed first; once that stops giving a cursor
     *  (which it does early for some lists, e.g. a newly made one), carries
     *  on further back through the members' own feeds instead. */
    fun loadMoreHubList(uri: String) {
        if (!_bskyLoggedIn.value) return
        val start: Pair<String?, List<String>> = com.mediaviewer.platform.synchronizedCompat(hubListLock) {
            val cur = _hubLists.value[uri] ?: return
            if (cur.loading || cur.loadingMore || !cur.hasMore) return
            _hubLists.value = _hubLists.value + (uri to cur.copy(loadingMore = true))
            cur.postsCursor to cur.members.map { it.did }
        }
        viewModelScope.launch(ioDispatcher) {
            // A list feed page is 100 items, but after dropping reposts,
            // replies (and text-only posts, if that's on) a page can leave
            // only a handful — so keep reading pages until there's a useful
            // batch of new posts, or the list feed runs out (max 6 pages a go).
            var next: String? = start.first
            var added = 0
            var pages = 0
            var failed = false
            while (next != null && added < HUB_LIST_BATCH && pages < 6) {
                val page = next ?: break
                var result = bskyRepo.getHubListPostsPage(bskyToken, _bskyDid.value, uri, page)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    result = bskyRepo.getHubListPostsPage(bskyToken, _bskyDid.value, uri, page)
                }
                val ok = result.getOrNull()
                if (ok == null) { failed = true; break }
                pages++
                next = ok.second
                val newCursor = next
                setHubList(uri) { st ->
                    val known = st.posts.mapTo(HashSet()) { it.postUri }
                    val fresh = filterHidden(ok.first).filter { it.postUri !in known }
                    added += fresh.size
                    st.copy(posts = st.posts + fresh, postsCursor = newCursor)
                }
            }
            if (!failed) setHubList(uri) { it.copy(postsCursor = next) }
            // The list feed has nothing further back: the members' own feeds.
            if (!failed && next == null && added < HUB_LIST_BATCH) {
                runCatching { loadHubListFromMembers(uri, start.second, HUB_LIST_BATCH - added) }
            }
            setHubList(uri) { it.copy(loadingMore = false) }
        }
    }

    /** Pages further back through a Hub list's members' own feeds and adds
     *  up to about [want] posts to the row, newest first. It's a proper
     *  merge: a post is only shown once every member still being read has
     *  been read back past it, so nothing newer can turn up later and land
     *  out of order. Only the [HUB_LIST_MEMBER_CAP] most recently active
     *  members are read (members come sorted that way). */
    private suspend fun loadHubListFromMembers(uri: String, memberDids: List<String>, want: Int) {
        if (memberDids.isEmpty()) { setHubList(uri) { it.copy(membersExhausted = true) }; return }
        val feeds: Map<String, HubMemberFeed> = com.mediaviewer.platform.synchronizedCompat(hubListLock) {
            val m = hubMemberFeeds.getOrPut(uri) { LinkedHashMap() }
            memberDids.take(HUB_LIST_MEMBER_CAP).forEach { d -> m.getOrPut(d) { HubMemberFeed() } }
            LinkedHashMap(m)
        }
        var emitted = 0
        var rounds = 0
        while (emitted < want && rounds < 5) {
            rounds++
            val active = feeds.entries.filter { !it.value.done }
            if (active.isEmpty() && feeds.values.all { it.buffer.isEmpty() }) {
                setHubList(uri) { it.copy(membersExhausted = true) }
                return
            }
            // Fetch whoever is holding the merge back: everyone not read yet,
            // else the few members whose oldest fetched post is the newest.
            val unstarted = active.filter { !it.value.started }
            val toFetch = if (unstarted.isNotEmpty()) unstarted
                else active.sortedByDescending { it.value.oldest }.take(6)
            var anyOk = false
            toFetch.chunked(8).forEach { chunk ->
                coroutineScope {
                    chunk.map { (did, feed) ->
                        async {
                            val res = bskyRepo.getHubListMemberPostsPage(bskyToken, _bskyDid.value, did, feed.cursor).getOrNull()
                            did to res
                        }
                    }.awaitAll()
                }.forEach { (did, res) ->
                    val feed = feeds[did] ?: return@forEach
                    if (res == null) return@forEach
                    anyOk = true
                    val (items, nextCursor) = res
                    com.mediaviewer.platform.synchronizedCompat(hubListLock) {
                        // No cursor, or a page that moved nowhere: that's the end.
                        val stalled = items.isEmpty() && nextCursor == feed.cursor
                        feed.started = true
                        feed.buffer += items
                        items.minOfOrNull { it.first }?.let { feed.oldest = minOf(feed.oldest, it) }
                        feed.cursor = nextCursor
                        if (nextCursor == null || stalled) feed.done = true
                    }
                }
            }
            if (!anyOk && toFetch.isNotEmpty()) return // offline or failing: try again on the next scroll
            // Everything at least as new as the newest "oldest fetched" of the
            // members still being read is safe to show now.
            val stillReading = feeds.values.filter { !it.done }
            val frontier = if (stillReading.isEmpty()) Long.MIN_VALUE
                else stillReading.maxOf { if (it.started) it.oldest else Long.MAX_VALUE }
            val ready = ArrayList<Pair<Long, MediaItem>>()
            com.mediaviewer.platform.synchronizedCompat(hubListLock) {
                feeds.values.forEach { f ->
                    val (take, keep) = f.buffer.partition { it.first >= frontier }
                    ready += take
                    f.buffer.clear(); f.buffer += keep
                }
            }
            if (ready.isNotEmpty()) {
                val sorted = filterHidden(ready.sortedByDescending { it.first }.map { it.second })
                setHubList(uri) { st ->
                    val known = st.posts.mapTo(HashSet()) { it.postUri }
                    val fresh = sorted.filter { it.postUri !in known }.distinctBy { it.postUri }
                    emitted += fresh.size
                    st.copy(posts = st.posts + fresh)
                }
            }
        }
        val allDone = com.mediaviewer.platform.synchronizedCompat(hubListLock) { feeds.values.all { it.done && it.buffer.isEmpty() } }
        if (allDone) setHubList(uri) { it.copy(membersExhausted = true) }
    }

    /** Customize Hub → Add → one of your lists. */
    fun addHubList(uri: String, name: String) {
        com.mediaviewer.util.HubLayout.addList(uri, name)
        loadHubListIfNeeded(uri, force = true)
    }

    /** Customize Hub → Add → Other → a pasted list link. [onDone] gets null
     *  on success or an error message. */
    fun addHubListFromUrl(url: String, onDone: (String?) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val result = bskyRepo.resolveListUrl(url)
            withContext(Dispatchers.Main) {
                result.onSuccess { (uri, name) -> addHubList(uri, name); onDone(null) }
                    .onFailure { onDone(it.message ?: "Couldn't add that list") }
            }
        }
    }

    /** Customize Hub's list picker: makes sure your own lists are loaded. */
    fun ensureUserListsLoaded() {
        if (!_bskyLoggedIn.value || _userLists.value.isNotEmpty() || _userListsLoading.value) return
        viewModelScope.launch(ioDispatcher) {
            _userListsLoading.value = true
            bskyRepo.getUserLists(bskyToken, _bskyDid.value).onSuccess { _userLists.value = it }
            _userListsLoading.value = false
        }
    }

    /** Tapping a post in a Hub list row: opens that row's posts in the
     *  timeline at [index], titled with the list's name. */
    fun openHubListPost(listUri: String, name: String, index: Int) {
        val items = _hubLists.value[listUri]?.posts ?: return
        if (index !in items.indices) return
        val author = AuthorInfo(_bskyDid.value, HUB_LIST_FEED_HANDLE_PREFIX + listUri, name.ifBlank { "List" }, null)
        val cur = _authorFeedState.value
        _authorFeedState.value = cur?.copy(author = author) ?: AuthorFeedSavedState(
            author = author, items = _mediaItems.value, currentIndex = _currentIndex.value,
            cursor = feedCursor, feedUri = _selectedFeedUri.value
        )
        leaveFeedPages()
        feedCursor = null
        // Fully loaded up front — no paging (same as History).
        activeFeedMode = ActiveFeedMode.HISTORY
        activeFeedActorDid = null
        _mediaItems.value = items
        _currentIndex.value = index
        _navDirection.value = 0
        _screenState.value = ScreenState.FEED
    }

    // ── Item 8/19: Hub "Livestreams" section ─────────────────────────────────
    // Live status confirmed against the real place.stream.live.getLiveUsers
    // lexicon (see StreamplaceRepository.getLiveFriends) — unlike VODs, which
    // the user said are closed-beta/restrictive right now, live status is a
    // simple read-only platform-wide list this app just filters down to
    // accounts the user follows, so there's no beta-access gate to worry
    // about here.
    private val _liveFriends = MutableStateFlow<List<StreamplaceLiveStream>>(emptyList())
    val liveFriends: StateFlow<List<StreamplaceLiveStream>> = combine(_liveFriends, com.mediaviewer.util.BlockedAccounts.version) { list, _ ->
        list.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.authorDid) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _liveFriendsLoading = MutableStateFlow(false)
    val liveFriendsLoading: StateFlow<Boolean> = _liveFriendsLoading
    private var liveFriendsLoaded = false

    /** One follows read shared by both Live sources (Streamplace and Bluesky
     *  Live Now): the follows pages carry each account's Live Now status, so
     *  one 1-3 request read answers both, and whichever loader asks second
     *  gets the first's result instead of repeating it. Kept for 30s. */
    private val liveSnapshotMutex = kotlinx.coroutines.sync.Mutex()
    private var liveSnapshot: com.mediaviewer.repository.BlueskyRepository.FollowsSnapshot? = null
    private var liveSnapshotAt = 0L
    private suspend fun liveFollowsSnapshot(): Result<com.mediaviewer.repository.BlueskyRepository.FollowsSnapshot> =
        liveSnapshotMutex.withLock {
            val now = com.mediaviewer.platform.currentTimeMillis()
            liveSnapshot?.takeIf { now - liveSnapshotAt < 30_000L }?.let { return@withLock Result.success(it) }
            bskyRepo.getFollowsSnapshot(bskyToken, _bskyDid.value).onSuccess {
                liveSnapshot = it; liveSnapshotAt = com.mediaviewer.platform.currentTimeMillis()
            }
        }
    private fun invalidateLiveSnapshot() { liveSnapshotAt = 0L }

    fun loadLiveFriendsIfNeeded() {
        if (liveFriendsLoaded) return
        // Bug fix: same check-then-act race as loadFriendsReviewsIfNeeded's
        // own compareAndSet fix above — see that function's comment for the
        // full reasoning, which applies identically here now that this is
        // also called both from startLiveWarmup's retry loop (IO
        // dispatcher) and the Hub's own composition (Main dispatcher) at
        // essentially the same moment on a Hub-first cold start.
        if (!_liveFriendsLoading.compareAndSet(false, true)) return
        viewModelScope.launch(ioDispatcher) {
            try {
                // The platform-wide live list doesn't depend on who's followed,
                // so it's fetched at the same time as the follows list and
                // filtered once both are in (it used to wait for the follows).
                // Only latched as loaded on a genuine success of both.
                val (follows, allLive) = coroutineScope {
                    val f = async { liveFollowsSnapshot() }
                    val l = async { streamplaceRepo.getAllLive() }
                    f.await() to l.await()
                }
                if (follows.isSuccess) {
                    val dids = follows.getOrThrow().follows.map { it.did }.toSet()
                    // Everyone live on Streamplace, the people followed first.
                    // (A failed Streamplace read just means none shown, as before.)
                    val live = allLive.getOrDefault(emptyList())
                        .map { it.copy(followed = it.authorDid in dids) }
                        .sortedByDescending { it.followed }
                    _liveFriends.value = live
                    // Streamplace doesn't always say who the streamer is in
                    // full: their picture and name come from Bluesky.
                    val missing = live.filter { it.authorAvatarUrl.isNullOrBlank() }.map { it.authorDid }
                    if (missing.isNotEmpty()) {
                        val found = bskyRepo.getAuthorInfos(bskyToken, missing)
                        _liveFriends.value = live.map { s ->
                            found[s.authorDid]?.let { a -> s.copy(authorAvatarUrl = a.avatarUrl ?: s.authorAvatarUrl, authorDisplayName = s.authorDisplayName ?: a.displayName) } ?: s
                        }
                    }
                    liveFriendsLoaded = true
                }
            } finally {
                _liveFriendsLoading.value = false
            }
        }
    }

    // Bug fix/roadmap consistency: refreshing either of the two lazy Hub
    // fetches above (e.g. pull-to-refresh, or reopening after a while) is
    // just "forget what we loaded and load again" — exposed separately from
    // the *IfNeeded functions so a future refresh gesture has something to
    // call without duplicating the fetch logic.
    fun refreshFriendsReviews() = loadFriendsReviewsIfNeeded(force = true)
    fun refreshLiveFriends() { invalidateLiveSnapshot(); liveFriendsLoaded = false; loadLiveFriendsIfNeeded() }

    // Feature (this session): Bluesky's own native "Live Now" badge —
    // distinct from Streamplace above, this is an off-platform link (Twitch/
    // YouTube) a mutual set on their own profile via Bluesky's built-in
    // status feature. Rendered in the same Livestreams section as the
    // Streamplace cards (see SettingsSheet.kt), scoped the same way
    // (everyone followed, matching Streamplace's own scope in this section
    // rather than Mutuals-only, so the two sources stay visually/logically
    // consistent within one section) via the same getAllFollows() list.
    private val _blueskyLiveNow = MutableStateFlow<List<BlueskyLiveNowStream>>(emptyList())
    val blueskyLiveNow: StateFlow<List<BlueskyLiveNowStream>> = combine(_blueskyLiveNow, com.mediaviewer.util.BlockedAccounts.version) { list, _ ->
        list.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _blueskyLiveNowLoading = MutableStateFlow(false)
    val blueskyLiveNowLoading: StateFlow<Boolean> = _blueskyLiveNowLoading
    private var blueskyLiveNowLoaded = false

    fun loadBlueskyLiveNowIfNeeded() {
        if (blueskyLiveNowLoaded) return
        // Bug fix: same check-then-act race as loadFriendsReviewsIfNeeded's
        // own compareAndSet fix above — see that function's comment.
        if (!_blueskyLiveNowLoading.compareAndSet(false, true)) return
        viewModelScope.launch(ioDispatcher) {
            try {
                // Same "don't cache a transient failure as done" principle as
                // Reviews/Streamplace above — only latch loaded on genuine
                // success. Who's live comes straight off the follows pages
                // (see BlueskyRepository.getFollowsSnapshot).
                val snap = liveFollowsSnapshot()
                if (snap.isSuccess) {
                    val s = snap.getOrThrow()
                    val followed = s.follows.map { it.did }.toSet()
                    // The people followed straight away (their statuses came
                    // with the follows list)…
                    val mine = enrichLive(s.liveNow.map { it.copy(followed = true) })
                    _blueskyLiveNow.value = mine
                    blueskyLiveNowLoaded = true
                    // …then everyone else live across the network (see
                    // LiveDirectory), after them.
                    // Looked up a page at a time as the row is scrolled
                    // (loadMoreLiveNow), not all at once.
                    val others = runCatching { com.mediaviewer.util.LiveDirectory.candidates() }.getOrDefault(emptyList())
                        .filter { it !in followed && mine.none { m -> m.author.did == it } }
                    liveMoreMutex.withLock { liveCandidates = others; liveCandidatePos = 0 }
                    loadNextLivePage()
                }
            } finally {
                _blueskyLiveNowLoading.value = false
            }
        }
    }
    private val liveMoreMutex = kotlinx.coroutines.sync.Mutex()
    private var liveCandidates: List<String> = emptyList()
    private var liveCandidatePos = 0

    /** The Livestreams row was scrolled near its end: the next few live
     *  accounts from across the network. */
    fun loadMoreLiveNow() { viewModelScope.launch(ioDispatcher) { loadNextLivePage() } }

    /** A page of [loadMoreLiveNow] is being looked up (Search's
     *  Livestreams tab shows placeholder cards at its end meanwhile). */
    private val _liveMoreLoading = MutableStateFlow(false)
    val liveMoreLoading: StateFlow<Boolean> = _liveMoreLoading

    private suspend fun loadNextLivePage() {
        if (liveMoreMutex.isLocked) return
        liveMoreMutex.withLock {
            if (liveCandidatePos < liveCandidates.size) _liveMoreLoading.value = true
            try { loadNextLivePageLocked() } finally { _liveMoreLoading.value = false }
        }
    }

    private suspend fun loadNextLivePageLocked() {
        run {
            // (A page with nobody live after all goes straight on to the next.)
            while (liveCandidatePos < liveCandidates.size) {
                val batch = liveCandidates.subList(liveCandidatePos, minOf(liveCandidatePos + 25, liveCandidates.size))
                liveCandidatePos += batch.size
                val found = bskyRepo.getLiveNowStreams(bskyToken, batch).getOrDefault(emptyList())
                val order = batch.withIndex().associate { it.value to it.index }
                val shown = _blueskyLiveNow.value.map { it.author.did }.toSet()
                val more = enrichLive(found.filter { it.author.did !in shown }.sortedBy { order[it.author.did] ?: Int.MAX_VALUE })
                if (more.isNotEmpty()) { _blueskyLiveNow.value = _blueskyLiveNow.value + more; return@run }
            }
        }
    }

    /** Each stream's own picture and title where they can be found
     *  (LiveDirectory.enrich), a few at a time. */
    private suspend fun enrichLive(list: List<BlueskyLiveNowStream>): List<BlueskyLiveNowStream> = coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        list.map { s -> async { gate.withPermit { runCatching { com.mediaviewer.util.LiveDirectory.enrich(s) }.getOrDefault(s) } } }.awaitAll()
    }

    fun refreshBlueskyLiveNow() { invalidateLiveSnapshot(); blueskyLiveNowLoaded = false; loadBlueskyLiveNowIfNeeded() }

    /** A live stream currently expanded into the inline WebView player
     *  overlay (see LiveNowPlayerOverlay in SettingsSheet.kt) — generic over
     *  BOTH Live sources now (Streamplace and Bluesky Live Now both open the
     *  real stream link in an in-app WebView, per this session's change; the
     *  ViewModel doesn't need to know which source it came from, just the
     *  URL and label to show). Only one at a time, same pattern as
     *  sendPopupTarget. */
    data class PlayingLiveStream(val url: String, val title: String, val subtitle: String)
    private val _playingLive = MutableStateFlow<PlayingLiveStream?>(null)
    val playingLive: StateFlow<PlayingLiveStream?> = _playingLive
    fun openLivePlayer(url: String, title: String, subtitle: String) { _playingLive.value = PlayingLiveStream(url, title, subtitle) }
    fun closeLivePlayer() { _playingLive.value = null }

    fun sendDmThreadReply(text: String, replyToMessageId: String? = null) {
        val thread = _dmThread.value ?: return
        if (text.isBlank() || thread.convo.convoId.isBlank()) return
        // Item 8: haptic tap on sending a DM.
        tapHaptic()
        _dmThread.value = thread.copy(sending = true)
        viewModelScope.launch(ioDispatcher) {
            // Custom emoji go as an invisible character with a facet
            // pointing at the picture on your PDS (see EmojiCloud).
            val prepared = runCatching {
                com.mediaviewer.util.EmojiCloud.prepareMessage(com.mediaviewer.util.EmojiStore.get(platform.context), _bskyDid.value, text)
            }.getOrElse {
                val plain = com.mediaviewer.util.EmojiStore.get(platform.context).toShortcodes(text)
                com.mediaviewer.util.EmojiCloud.Prepared(plain, emptyList(), plain)
            }
            bskyRepo.sendMessage(
                bskyToken, _bskyDid.value, thread.convo.convoId, prepared.text, replyToMessageId = replyToMessageId,
                extraFacets = prepared.facets, fallbackText = prepared.fallback
            )
                .onSuccess {
                    // Re-fetch the thread so the new message shows up in the linear history.
                    val refreshed = bskyRepo.getConvoMessages(bskyToken, _bskyDid.value, thread.convo.convoId)
                    refreshed.onSuccess { (messages, cursor) ->
                        _dmThread.value = _dmThread.value?.copy(
                            messages = messages, embeddedPosts = buildEmbeddedPosts(messages),
                            cursor = cursor, sending = false
                        )
                    }.onFailure { _dmThread.value = _dmThread.value?.copy(sending = false) }
                }
                .onFailure {
                    _dmThread.value = _dmThread.value?.copy(sending = false)
                    showToast("Failed to send")
                }
        }
    }

    /** Long-press emoji reactions on a DM (Bluesky's own chat reactions):
     *  toggles the signed-in account's [emoji] on [messageId]. Shown
     *  immediately, then replaced by what the server returns (or undone if
     *  it refuses). */
    fun toggleDmReaction(messageId: String, emoji: String) {
        val thread = _dmThread.value ?: return
        val convoId = thread.convo.convoId
        if (convoId.isBlank() || emoji.isBlank()) return
        val me = _bskyDid.value
        val msg = thread.messages.firstOrNull { it.id == messageId } ?: return
        val mine = msg.reactions.orEmpty().any { it.value == emoji && it.sender?.did == me }
        val optimistic = msg.copy(
            reactions = if (mine) msg.reactions.orEmpty().filterNot { it.value == emoji && it.sender?.did == me }
            else msg.reactions.orEmpty() + BskyReactionView(emoji, BskyMessageSender(me), com.mediaviewer.platform.nowIsoString())
        )
        fun replace(m: BskyMessageView) {
            val cur = _dmThread.value ?: return
            if (cur.convo.convoId != convoId) return
            _dmThread.value = cur.copy(messages = cur.messages.map { if (it.id == m.id) m else it })
        }
        replace(optimistic)
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.setMessageReaction(bskyToken, me, convoId, messageId, emoji, add = !mine)
                .onSuccess { updated ->
                    // Keep whatever the message already knew it replied to if
                    // the server's copy leaves that out.
                    if (updated != null) replace(updated.copy(replyTo = updated.replyTo ?: msg.replyTo))
                }
                .onFailure {
                    replace(msg)
                    showToast(if (it.message?.contains("ReactionLimitReached") == true) "Reaction limit reached" else "Couldn't react")
                }
        }
    }

    // ── From Friends background preload ──────────────────────────────────────
    // Populated in the background on app open so opening the feed is instant.
    // Null = not loaded yet (or a background load is in flight); non-null = ready to use.
    private val _friendsFeedCache = MutableStateFlow<List<MediaItem>?>(null)
    private var friendsFeedPreloadStarted = false

    // Full-screen black "Loading From Friends feed…" overlay — only shown when the
    // user opens the feed before the background preload above has finished.
    private val _friendsFeedLoadingOverlay = MutableStateFlow(false)
    val friendsFeedLoadingOverlay: StateFlow<Boolean> = _friendsFeedLoadingOverlay

    // Send/Share popup
    private val _sendPopupTarget = MutableStateFlow<MediaItem?>(null)
    val sendPopupTarget: StateFlow<MediaItem?> = _sendPopupTarget

    private val _sendPopupSelected = MutableStateFlow<Set<String>>(emptySet())
    val sendPopupSelected: StateFlow<Set<String>> = _sendPopupSelected

    private val _sendPopupSending = MutableStateFlow(false)
    val sendPopupSending: StateFlow<Boolean> = _sendPopupSending

    // Quote repost popup (item 5)
    private val _quoteRepostTarget = MutableStateFlow<MediaItem?>(null)
    val quoteRepostTarget: StateFlow<MediaItem?> = _quoteRepostTarget

    private val _quoteRepostSubmitting = MutableStateFlow(false)
    val quoteRepostSubmitting: StateFlow<Boolean> = _quoteRepostSubmitting

    // Reply-to-DM popup (item 7)
    private val _replyToConvo = MutableStateFlow<DmConversation?>(null)
    val replyToConvo: StateFlow<DmConversation?> = _replyToConvo

    // Whether each "Sent by" message box is expanded — remembered globally, applies to all posts (item 7)
    private val _sentByExpanded = MutableStateFlow(false)
    val sentByExpanded: StateFlow<Boolean> = _sentByExpanded
    fun toggleSentByExpanded() { _sentByExpanded.value = !_sentByExpanded.value }

    // ── Derived ───────────────────────────────────────────────────────────────
    // currentItem dynamically reflects e621 follow state so the UI stays in sync
    val currentItem: StateFlow<MediaItem?> = combine(
        _mediaItems, _currentIndex, _e621FollowedArtists, _appMode
    ) { items, idx, e621Follows, _ ->
        val item = items.getOrNull(idx) ?: return@combine null
        if (isE621(item)) {
            item.copy(author = item.author.copy(isFollowing = e621Follows.contains(item.author.handle)))
        } else item
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // Item 9: "Show more/less like this" sends Bluesky's feed-personalization
    // interaction signal to whichever feed generator actually supplied the
    // current post (see sendFeedInteraction's own doc comment) — so it only
    // makes sense to offer the button while genuinely viewing a real,
    // feed-generator-backed feed. It's unsupported while: (a) viewing the
    // plain chronological Following timeline (`_selectedFeedUri` null — not
    // backed by any generator to proxy the signal to), or (b) temporarily
    // viewing an author's posts / search results / bookmarks / any other
    // override of the normal feed (`_authorFeedState` non-null — see its own
    // doc comment for what that flag means), regardless of what the
    // underlying selected feed happens to be. AT Protocol feed URIs for
    // actual custom feeds always live under the `app.bsky.feed.generator`
    // collection, which is what distinguishes them from e.g. list URIs.
    // Item 3 (rework): "Show more/less like this" only makes sense — and,
    // per the official app.bsky.feed lexicon, is only safe to actually send
    // — for a feed whose generator has explicitly declared
    // `acceptsInteractions: true` on its own app.bsky.feed.generator record.
    // Checking just "is this URI shaped like a feed generator" (the old
    // approach) let the buttons show up for plenty of feeds whose generator
    // never implements the endpoint at all, so tapping them just proxied a
    // request straight to that generator's own service and got a 501 back —
    // see BlueskyRepository.getFeedGeneratorInfo's doc comment. This cache
    // holds the real, per-feed answer once known — populated for every
    // pinned/saved feed as soon as loadAvailableFeeds() resolves them (see
    // its onSuccess below), and lazily filled in for any other feed the
    // person navigates to (search results, a feed opened from a profile,
    // etc.) by the resolver collector further down in this init block.
    // Deliberately defaults to "unknown" (no entry) rather than assuming
    // either true or false, so the button only ever appears once genuinely
    // confirmed — see supportsFeedInteractions below.
    private val _feedInteractionSupport = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    // Bug fix (round 2): sendFeedInteraction has to proxy to the feed
    // generator's own service DID — a value declared on the generator's
    // record (BskyFeedGeneratorView.did) that's often different from the
    // DID in the feed's own at:// URI — not the feed URI itself. This caches
    // that resolved service DID per feed URI, alongside (and populated at
    // the same time as) _feedInteractionSupport above, so
    // sendShowMoreLikeThisForCurrentItem/sendShowLessLikeThisForCurrentItem
    // can look up the right proxy target instead of guessing it from the
    // feed URI. See BlueskyRepository.sendFeedInteraction's doc comment.
    private val _feedGeneratorDid = MutableStateFlow<Map<String, String>>(emptyMap())

    val supportsFeedInteractions: StateFlow<Boolean> = combine(
        _selectedFeedUri, _authorFeedState, _appMode, _feedInteractionSupport
    ) { feedUri, authorState, mode, cache ->
        mode == AppMode.BLUESKY && authorState == null &&
            feedUri != null && feedUri.contains("app.bsky.feed.generator") &&
            cache[feedUri] == true
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Dev Tools → Repair Review Covers (see BlueskyRepository.repairReviewCovers):
     *  what to tell the person afterwards. */
    suspend fun repairReviewCovers(): String {
        val did = _bskyDid.value
        if (bskyToken.isBlank() || did.isBlank()) return "Sign in to Bluesky first"
        var result = bskyRepo.repairReviewCovers(bskyToken, did)
        if ((result.isFailure || (result.getOrNull()?.failed ?: 0) > 0) && refreshBskyTokenIfPossible()) {
            result = bskyRepo.repairReviewCovers(bskyToken, did)
        }
        val r = result.getOrElse { return "Couldn't read your reviews: ${it.message ?: "unknown error"}" }
        val parts = ArrayList<String>()
        if (r.fixed > 0) parts += "Restored ${r.fixed} cover${if (r.fixed == 1) "" else "s"}"
        if (r.failed > 0) parts += "${r.failed} couldn't be saved"
        if (r.logged > 0) parts += "Logged ${r.logged} review${if (r.logged == 1) "" else "s"} as watched"
        if (r.logFailed > 0) parts += "${r.logFailed} couldn't be logged"
        if (r.unmatched.isNotEmpty()) {
            val names = r.unmatched.take(3).joinToString(", ")
            parts += "No Backlog match for ${r.unmatched.size}: $names${if (r.unmatched.size > 3) "…" else ""}"
        }
        if (parts.isEmpty()) parts += if (r.alreadyOk > 0) "Every review already has its cover" else "No reviews found"
        return parts.joinToString(". ")
    }

    // ── Init ──────────────────────────────────────────────────────────────────
    init {
        // The app can be closed and opened again without its process ever
        // ending (the scrobbler's notification access keeps it alive), and
        // these are the process's: a page that was open then isn't now.
        com.mediaviewer.ui.Dock.startOver()
        com.mediaviewer.ui.LocalOverlays.showSavedStacks(false)
        com.mediaviewer.ui.LocalOverlays.profileMenuOpen = false
        com.mediaviewer.ui.LocalOverlays.othersMenu = null
        com.mediaviewer.util.UiToggles.devRepairReviewCovers = { repairReviewCovers() }
        com.mediaviewer.util.UiToggles.devPublishStellarFeed = { name, description, cover -> publishStellarFeed(name, description, cover) }
        com.mediaviewer.util.UiToggles.devStellarFeedNow = { stellarFeedNow() }
        // Feature (this session): a single collector, rather than touching
        // every one of this file's many `_screenState.value =
        // ScreenState.FEED` call sites individually (setScreen, login,
        // showHistory, showSaves, and others) — whichever path actually
        // lands the person on the feed, this reacts to the resulting state
        // change and flips hasVisitedFeed once, for good, for the rest of
        // the process's life (see hasVisitedFeed's own doc comment above).
        // Grid mode counts as "the feed" too (feeds now open straight into
        // it), and whichever of the two the person was last in is what the
        // Hub's Return to Feed goes back to — see returnToFeed().
        viewModelScope.launch {
            screenState.collect {
                if (it == ScreenState.FEED || it == ScreenState.GRID) {
                    _hasVisitedFeed.value = true
                    lastFeedView = it
                }
            }
        }
        // (The web: always, see Motion.still.)
        viewModelScope.launch { prefs.reducedAnimations.collect { _reducedAnimations.value = it || com.mediaviewer.ui.theme.Motion.still } }
        viewModelScope.launch { prefs.liquidGlass.collect { _liquidGlass.value = it } }
        viewModelScope.launch { prefs.classicProfileTabRow.collect { _classicProfileTabRow.value = it } }
        viewModelScope.launch { prefs.squareGridRounded.collect { _squareGridRounded.value = it } }
        viewModelScope.launch(ioDispatcher) { ensureProfileTabCacheHydrated() }
        viewModelScope.launch { prefs.pinterestThreeColumns.collect { _pinterestThreeColumns.value = it } }
        viewModelScope.launch { prefs.hateFunBlurNsfw.collect { _hateFunBlurNsfw.value = it } }
        viewModelScope.launch { prefs.followerScanCompleted.collect { _followerScanCompletedOnce.value = it } }
        viewModelScope.launch { prefs.liquidGlassIntensity.collect { _liquidGlassIntensity.value = it } }
        viewModelScope.launch { prefs.glassRimIntensity.collect { _glassRimIntensity.value = it } }
        viewModelScope.launch { prefs.glassRimVibrantSecondary.collect { _glassRimVibrantSecondary.value = it } }
        viewModelScope.launch { prefs.downloadOnLike.collect { _downloadOnLike.value = it } }
        readTitleReviews()
        viewModelScope.launch { prefs.e621FollowedArtists.collect { _e621FollowedArtists.value = it } }
        viewModelScope.launch { prefs.hideTextOnlyPosts.collect { _hideTextOnlyPosts.value = it } }
        viewModelScope.launch { prefs.translateEnabled.collect { _translationEnabled.value = it } }
        viewModelScope.launch { prefs.translateTargetLang.collect { _translationTargetLang.value = it } }
        viewModelScope.launch { prefs.customFontPath.collect { _customFontPath.value = it } }
        viewModelScope.launch { prefs.customFontName.collect { _customFontName.value = it } }
        viewModelScope.launch { prefs.subscribedReviewDids.collect { _subscribedReviewDids.value = it } }
        viewModelScope.launch { prefs.subscribedBlogDids.collect { _subscribedBlogDids.value = it } }
        // Bug fix (per feedback — Reviews/Blogs show their cached content
        // instantly on cold start, but Mutuals sits blank/reloads every
        // time): Reviews/Blogs' "instant snapshot from disk" step
        // (loadFriendsReviewsIfNeeded) is reached the moment the Hub page
        // itself composes — cheap, and effectively immediate. Mutuals'
        // equivalent snapshot step, inside loadDmConversationsBlocking, was
        // only ever reachable through ensureDmConversationsLoadedSuspend —
        // which is itself only called from cold-start warmup/preload paths
        // that run alongside, and have to actually get scheduled amid, the
        // six-plus *other* concurrent network calls cold start also kicks
        // off (loadFeed, loadAvailableFeeds, prefetchUserLists,
        // preloadFriendsFeed, loadSelfProfile — see startHubBackgroundWarmup's
        // own doc comment on that exact pile-up). The on-disk cache read
        // itself is a handful of milliseconds, but it had no path to run
        // before all of that. Reading it here — its own tiny, standalone
        // coroutine, launched first, before any of those network calls even
        // get kicked off below — decouples "show what's on disk" from all
        // of that entirely, so it can never be starved out by unrelated
        // network traffic the way it apparently was.
        // Starts on Main so it only runs once the ViewModel has finished
        // constructing (dmCacheGson is declared further down this file).
        viewModelScope.launch(Dispatchers.Main) {
            withContext(ioDispatcher) {
                if (_dmConversations.value.isEmpty()) {
                    runCatching {
                        val cached: List<DmConversation> = decodeDmCache(prefs.hubMutualsCacheJson.first())
                        if (cached.isNotEmpty()) _dmConversations.value = cached
                    }
                }
            }
        }
        loadHistoryFromPrefs()
        trackHistoryAutomatically()
        // Item 3 (rework): fills in _feedInteractionSupport for any feed the
        // person navigates to that loadAvailableFeeds()'s pinned/saved-feeds
        // batch fetch didn't already resolve (a feed opened from search, a
        // profile's own custom feed, etc.) — see that flow's own doc
        // comment above. Only fetches for feeds not already known (either
        // way), so this never re-fetches the same feed twice.
        viewModelScope.launch {
            _selectedFeedUri.collect { uri ->
                if (uri != null && uri.contains("app.bsky.feed.generator") &&
                    !_feedInteractionSupport.value.containsKey(uri) && bskyToken.isNotBlank()
                ) {
                    val info = bskyRepo.getFeedGeneratorInfo(bskyToken, uri).getOrNull()
                    _feedInteractionSupport.value = _feedInteractionSupport.value + (uri to (info?.acceptsInteractions ?: false))
                    info?.did?.let { generatorDid -> _feedGeneratorDid.value = _feedGeneratorDid.value + (uri to generatorDid) }
                }
            }
        }
        // Crash fix: Dispatchers.Main (not the default Main.immediate) so
        // this startup work always begins *after* the ViewModel has finished
        // constructing. When the saved login was already in memory, the
        // reads below returned instantly and the warmups kicked off here
        // reached fields declared further down this file (the DM mutex)
        // before they existed, crashing on launch.
        viewModelScope.launch(Dispatchers.Main) {
            val accessJwt    = prefs.bskyAccessJwt.first()
            val refreshJwt   = prefs.bskyRefreshJwt.first()
            val did          = prefs.bskyDid.first()
            val handle       = prefs.bskyHandle.first()
            val e621User     = prefs.e621Username.first()
            val e621Key      = prefs.e621ApiKey.first()
            val lastFeedUri  = prefs.lastFeedUri.first()
            val lastE621Tags = prefs.lastE621Tags.first()

            if (!lastE621Tags.isNullOrBlank()) _e621SearchTags.value = lastE621Tags
            _selectedFeedUri.value   = lastFeedUri
            // Add To's last tab: the synchronously-saved copy wins (see
            // ListRecency.lastTab); the DataStore one only fills in when
            // there isn't one yet.
            if (com.mediaviewer.util.ListRecency.lastTab == null) _lastPickerTab.value = prefs.lastPickerTab.first()
            _combineListsAndPacks.value = prefs.combineListsAndPacks.first()
            _autoAddToOnFollow.value = prefs.autoAddToOnFollow.first()

            if (!e621User.isNullOrBlank() && !e621Key.isNullOrBlank()) {
                e621Username = e621User; e621ApiKey = e621Key; _e621LoggedIn.value = true
            }
            // (A session from before OAuth, an app password's, keeps working
            // for everything but private spaces: Data and Privacy offers to
            // sign in again for those. Nobody is signed out by the update.)
            if (!accessJwt.isNullOrBlank() && did != null && handle != null) {
                // (An account on its own PDS talks to that server.)
                bskyRepo.updateServiceUrl(com.mediaviewer.util.BskyServices.urlFor(did))
                bskyToken = accessJwt; bskyRefreshToken = refreshJwt ?: ""
                // (What the stacks showed last is on its way before Home asks.)
                if (com.mediaviewer.util.UiToggles.v3Ui) { feedStacksOf = did; restoreStacks(did) }
                _bskyDid.value = did; bskyHandle = handle; _bskyLoggedIn.value = true
                applyAccountSettings(did)
            }

            // Item 5: always default to the Hub in AT Protocol/Bluesky mode
            // on every cold start — regardless of which mode was last
            // active — rather than restoring lastMode's e621 session
            // automatically. This is also what was causing "closing the
            // app while in e621 mode, then reopening, loads forever": this
            // block used to auto-fire loadE621Posts() on cold start
            // whenever e621 was the last-used mode, and if the very first
            // e621 network call happens to fail without going through
            // Result.onFailure cleanly (or is otherwise slow), the person
            // is dropped into e621 mode with a spinner that has nothing
            // else queued to replace it — the Bluesky branch below, in
            // contrast, kicks off several independent warmup calls, so one
            // stalling doesn't leave the whole screen stuck. Not
            // auto-restoring e621 on launch sidesteps that entirely; e621
            // mode itself, once switched to manually via the Hub, is
            // unaffected — its credentials are still restored just above,
            // so that switch is still instant.
            //
            // lastMode/prefs.setLastMode still exist and still track
            // whichever mode is currently active (so mid-session mode
            // switches keep working the same as before) — this only
            // changes what happens on a *fresh app launch*.
            try {
                if (_bskyLoggedIn.value) {
                    _appMode.value = AppMode.BLUESKY
                    renewSessionIfExpired()
                    // (v3's homescreen reads its own stacks. One may have been opened
                    // from last time's posts by now, and this would read it all over again.)
                    if (!com.mediaviewer.util.UiToggles.v3Ui) loadFeed()
                    startLiveWarmup()     // Livestreams row first: a few small reads, in parallel with the rest
                    loadAvailableFeeds()
                    startHubBackgroundWarmup() // item 6/this session: Mutuals/Reviews/Livestreams, see its own comment
                    loadSelfProfile()     // Settings Update: warm the Profile button's avatar/banner preview
                    com.mediaviewer.util.StellarDeclaration.ensure(_bskyDid.value)
                    startDmLivePolling()
                    startInboxPolling()
                    startSessionKeeper()
                    // What nothing on the Hub shows (your lists for the
                    // picker, From Friends' posts — a read per chat) waits
                    // until the launch's own reads are in, so they don't
                    // queue behind it or, on the web, parse on the one
                    // thread while the Hub is first being drawn.
                    viewModelScope.launch {
                        delay(LAUNCH_SETTLE_MS)
                        prefetchUserLists()   // preload so list picker opens instantly
                        preloadFriendsFeed()  // item 7: warm the From Friends feed in the background too
                    }
                }
            } finally {
                // Stay on SETTINGS (the Hub) either way — and always flip
                // this, even if one of the warmup calls above threw
                // synchronously, so the app can never get stuck on a
                // permanent loading state at startup.
                _appInitialized.value = true
            }
        }
    }

    // ── Auth ──────────────────────────────────────────────────────────────────

    /**
     * Signs in with AT Protocol OAuth: [identifier] is any handle (on
     * Bluesky's servers or any other PDS) or a DID, or blank to pick the
     * account on Bluesky's own page. The account's server opens in the
     * browser (the password is typed there, never in Stellar); the app
     * opens on the account when it comes back (see [finishOAuth]).
     * [password] is unused: app passwords are gone.
     */
    @Suppress("UNUSED_PARAMETER")
    fun loginBluesky(identifier: String, password: String = "") {
        com.mediaviewer.util.LoginFlow.problem = null
        startOAuth(identifier, com.mediaviewer.util.oauth.AtprotoOAuth.Purpose.SIGN_IN) { it?.let { e -> com.mediaviewer.util.LoginFlow.problem = e } }
    }

    /** Opens [identifier]'s sign-in page; [onResult] gets null once it's
     *  open, or what went wrong. */
    private fun startOAuth(identifier: String, purpose: com.mediaviewer.util.oauth.AtprotoOAuth.Purpose, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            val result = runCatching { withContext(Dispatchers.Default) { com.mediaviewer.util.oauth.AtprotoOAuth.begin(identifier, purpose) } }
            _isLoading.value = false
            onResult(result.exceptionOrNull()?.let { it.message ?: "Sign in failed" })
        }
    }

    /** The browser came back from the account's server: tokens, then the
     *  app opens on the account (or adds it beside the current one). */
    private fun finishOAuth(callbackUrl: String) {
        viewModelScope.launch {
            _isLoading.value = true
            val result = runCatching { withContext(Dispatchers.Default) { com.mediaviewer.util.oauth.AtprotoOAuth.complete(callbackUrl) } }
            _isLoading.value = false
            val r = result.getOrElse {
                com.mediaviewer.util.LoginFlow.problem = it.message ?: "Sign in failed"
                if (_bskyLoggedIn.value) com.mediaviewer.ui.compat.showPlatformToast(it.message ?: "Sign in failed")
                return@launch
            }
            com.mediaviewer.util.LoginFlow.reset()
            // (Dev Tools' preview of the login page closes once it's used.)
            com.mediaviewer.util.UiToggles.devLoginPreview = false
            val session = BskySession(accessJwt = r.accessToken, refreshJwt = r.refreshToken, handle = r.handle, did = r.did)
            val signedInElsewhere = _bskyLoggedIn.value && _bskyDid.value.isNotBlank() && _bskyDid.value != r.did
            if (signedInElsewhere) {
                // Already signed in to another account: the new one is added
                // beside it (Settings › Integrations), or replaces its own
                // old entry there (an account signing in again).
                com.mediaviewer.util.BskyServices.set(r.did, r.pds)
                val profile = bskyRepo.getFullProfile(r.accessToken, r.did).getOrNull()
                prefs.removeOtherBskyAccount(r.did)
                val account = StoredBskyAccount(
                    did = r.did, handle = r.handle,
                    displayName = profile?.author?.displayName?.takeIf { it.isNotBlank() } ?: r.handle,
                    avatarUrl = profile?.author?.avatarUrl,
                    accessJwt = r.accessToken, refreshJwt = r.refreshToken
                )
                prefs.addOtherBskyAccount(account)
                if (r.purpose == com.mediaviewer.util.oauth.AtprotoOAuth.Purpose.SIGN_IN) switchBskyAccountInternal(account, keepOutgoing = true)
            } else {
                startSession(session, r.pds)
            }
        }
    }

    /** A fresh session (just signed in, or an account just created):
     *  remembered, and the app opens on it. */
    private suspend fun startSession(session: BskySession, service: String) {
        com.mediaviewer.util.BskyServices.set(session.did, service)
        bskyRepo.updateServiceUrl(service)
        bskyToken        = session.accessJwt
        bskyRefreshToken = session.refreshJwt
        _bskyDid.value   = session.did
        applyAccountSettings(session.did)
        bskyHandle       = session.handle
        prefs.saveBskySession(session.accessJwt, session.refreshJwt, session.did, session.handle)
        _bskyLoggedIn.value = true
        _appMode.value = AppMode.BLUESKY
        prefs.setLastMode("BLUESKY")
        _screenState.value = if (com.mediaviewer.util.UiToggles.v3Ui) ScreenState.SETTINGS else ScreenState.FEED
        loadFeed()
        startLiveWarmup()     // Livestreams row first: a few small reads, in parallel with the rest
        loadAvailableFeeds()
        prefetchUserLists()   // preload so list picker opens instantly
        startHubBackgroundWarmup()
        startDmLivePolling()
        startInboxPolling()
        startSessionKeeper()
        loadSelfProfile()
        com.mediaviewer.util.StellarDeclaration.ensure(session.did)
    }

    // ── Create Account ──────────────────────────────────────────────────
    /** The account made on the sign-in page, until its email is confirmed
     *  (or that's skipped) and the app opens on it. */
    private var pendingSignup: BskySession? = null

    private fun connectLoginFlow() {
        val flow = com.mediaviewer.util.LoginFlow
        // Sign-ins coming back from the account's server (one may already
        // be waiting: the app was restarted while the browser was open).
        com.mediaviewer.util.oauth.OAuthCallbacks.handler = { url -> finishOAuth(url) }
        flow.needsVerification = { bskyRepo.signupNeedsVerification() }
        flow.handleAvailable = { handle -> bskyRepo.isHandleAvailable(handle) }
        flow.createAccount = { email, handle, password, verificationCode, birthDate ->
            val created = bskyRepo.createAccount(email, handle, password, verificationCode)
            created.fold(
                onSuccess = { session ->
                    pendingSignup = session
                    // Best effort, both: the account exists either way.
                    if (birthDate.isNotBlank()) bskyRepo.setBirthDate(session.accessJwt, birthDate)
                    bskyRepo.requestEmailConfirmation(session.accessJwt)
                    null
                },
                onFailure = { it.message ?: "Couldn't create the account" }
            )
        }
        flow.resendEmail = {
            val session = pendingSignup
            if (session == null) "Your account is already made. Close this page and sign in." else bskyRepo.requestEmailConfirmation(session.accessJwt).exceptionOrNull()?.message
        }
        flow.confirmEmail = { email, code ->
            val session = pendingSignup
            if (session == null) "Your account is already made. Close this page and sign in." else bskyRepo.confirmEmail(session.accessJwt, email, code).exceptionOrNull()?.message
        }
        flow.finish = {
            val session = pendingSignup
            pendingSignup = null
            if (session != null) {
                // The account exists: it signs in the same way as any other
                // (its own server's page, with the password just chosen), so
                // its session can use Stellar's private space.
                loginBluesky(session.handle)
            }
        }
    }

    fun logoutBluesky() {
        // Signed in to more than one AT Protocol account: logging out of the
        // active one hands the session to the next account instead of
        // leaving the app signed out with accounts still sitting unused.
        val next = _otherBskyAccounts.value.firstOrNull()
        if (next != null) {
            switchBskyAccountInternal(next, keepOutgoing = false)
            return
        }
        viewModelScope.launch {
            val outgoingDid = _bskyDid.value
            if (outgoingDid.isNotBlank()) launch { runCatching { com.mediaviewer.util.oauth.AtprotoOAuth.revoke(outgoingDid) } }
            prefs.clearBskySession()
            bskyToken = ""; bskyRefreshToken = ""; _bskyDid.value = ""; bskyHandle = ""
            applyAccountSettings("")
            _bskyLoggedIn.value = false
            _selfProfile.value = null
            _profileOverlay.forget()
            // Bug fix (this session): none of this used to be reset on
            // logout, so a subsequent login within the same app process
            // (the ViewModel instance survives logout — it's only recreated
            // on a fresh process) would find reviewsBlogsLoaded/
            // liveFriendsLoaded/etc. still true from the PREVIOUS account and
            // treat the Hub as already warm, silently keeping the old
            // account's cached data around and never re-hydrating for the
            // new one. Also stops the DM polling loop rather than leaving it
            // running against a session that's no longer valid.
            reviewsBlogsLoaded = false
            _friendsReviewsLoading.value = false
            _friendsReviews.value = emptyList()
            _friendsBlogs.value = emptyList()
            _subscribedReviewDids.value = emptySet()
            _subscribedBlogDids.value = emptySet()
            liveFriendsLoaded = false
            _liveFriends.value = emptyList()
            blueskyLiveNowLoaded = false
            _blueskyLiveNow.value = emptyList()
            dmLivePollingJob?.cancel()
            dmLivePollingJob = null
            dmLogCursor = null
            inboxPollingJob?.cancel()
            inboxPollingJob = null
            sessionKeeperJob?.cancel()
            sessionKeeperJob = null
            forgetInbox()
            _dmConversations.value = emptyList(); dmFreshLoaded = false
            friendsJob?.cancel(); friends = SavedFriends()
            _blockedAccounts.value = emptyList()
            com.mediaviewer.util.BlockedAccounts.clear()
            if (_appMode.value == AppMode.BLUESKY) {
                _mediaItems.value = emptyList()
                _screenState.value = ScreenState.SETTINGS
            }
        }
    }

    // ── Multiple AT Protocol accounts ────────────────────────────────────────
    // The active account is everything above (bskyToken/_bskyDid/bskyHandle +
    // the BSKY_* prefs). Every other signed-in account is parked in
    // PreferencesManager's "other accounts" list with its own session, and
    // switching swaps one for the other — see PreferencesManager.
    // switchActiveBskyAccount and RestartActivity for why the switch ends in
    // a full app restart.

    private val _otherBskyAccounts = MutableStateFlow<List<StoredBskyAccount>>(emptyList())
    val otherBskyAccounts: StateFlow<List<StoredBskyAccount>> = _otherBskyAccounts

    private val _showSwitchAccountsRow = MutableStateFlow(true)
    val showSwitchAccountsRow: StateFlow<Boolean> = _showSwitchAccountsRow

    private val _accountSwitching = MutableStateFlow(false)
    val accountSwitching: StateFlow<Boolean> = _accountSwitching

    // Declared right after the flows they fill (rather than inside the big
    // init{} far above) so the collectors can never run before the backing
    // fields exist.
    init {
        viewModelScope.launch { prefs.otherBskyAccounts.collect { _otherBskyAccounts.value = it } }
        viewModelScope.launch { prefs.showSwitchAccountsRow.collect { _showSwitchAccountsRow.value = it } }
    }

    fun setShowSwitchAccountsRow(enabled: Boolean) {
        _showSwitchAccountsRow.value = enabled
        viewModelScope.launch { prefs.setShowSwitchAccountsRow(enabled) }
    }

    /** Signs in to another AT Protocol account WITHOUT making it the active
     *  one: its sign-in page opens, and it's added when it comes back (see
     *  [finishOAuth]). [onResult] gets null once the page is open, or a
     *  message to show under the row. [password] is unused. */
    @Suppress("UNUSED_PARAMETER")
    fun addBskyAccount(identifier: String, password: String, onResult: (String?) -> Unit) {
        val id = identifier.trim().removePrefix("@")
        if (id.isBlank()) { onResult("Enter a handle"); return }
        if (id.equals(bskyHandle, ignoreCase = true) || _otherBskyAccounts.value.any { it.handle.equals(id, ignoreCase = true) && com.mediaviewer.util.oauth.OAuthSessions.isOAuth(it.did) }) {
            onResult("@$id is already added")
            return
        }
        startOAuth(id, com.mediaviewer.util.oauth.AtprotoOAuth.Purpose.ADD_ACCOUNT, onResult)
    }

    /** Signs an inactive account out. Nothing else is connected to an
     *  inactive account (no polling, no background jobs), so removing its
     *  stored session and parked state is the whole disconnect. */
    fun removeBskyAccount(did: String) {
        viewModelScope.launch {
            prefs.removeOtherBskyAccount(did)
            runCatching { com.mediaviewer.util.oauth.AtprotoOAuth.revoke(did) }
        }
    }

    /** Makes [did] the active account and restarts the app. */
    /** Customize Hub's rows/order/list rows and Override App Colors are
     *  saved per account: points both at [did]'s own settings. */
    private fun applyAccountSettings(did: String) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            com.mediaviewer.util.HubLayout.setAccount(did)
            com.mediaviewer.util.UiToggles.setAccount(did)
            com.mediaviewer.util.LocalData.setAccount(did)
            com.mediaviewer.util.Moderation.setAccount(did)
            com.mediaviewer.util.TagCloud.setAccount(did)
        }
    }

    fun switchBskyAccount(did: String) {
        val target = _otherBskyAccounts.value.firstOrNull { it.did == did } ?: return
        switchBskyAccountInternal(target, keepOutgoing = true)
    }

    private fun switchBskyAccountInternal(target: StoredBskyAccount, keepOutgoing: Boolean) {
        if (_accountSwitching.value) return
        _accountSwitching.value = true
        viewModelScope.launch {
            // Refresh the target's session first: its access token has been
            // sitting unused and has almost certainly expired, and doing this
            // here means a dead session is reported now, instead of the app
            // restarting into a signed-out state.
            val refreshed = bskyRepo.refreshTokenAt(com.mediaviewer.util.BskyServices.urlFor(target.did), target.refreshJwt).getOrNull()
            if (refreshed == null) {
                _errorMessage.value = "Couldn't sign in to @${target.handle}. Remove it and add it again."
                _accountSwitching.value = false
                return@launch
            }
            val freshTarget = target.copy(
                handle = refreshed.handle.ifBlank { target.handle },
                accessJwt = refreshed.accessJwt,
                refreshJwt = refreshed.refreshJwt
            )
            val outgoing = if (_bskyLoggedIn.value && _bskyDid.value.isNotBlank()) {
                val author = _selfProfile.value?.author
                StoredBskyAccount(
                    did = _bskyDid.value,
                    handle = bskyHandle,
                    displayName = author?.displayName?.takeIf { it.isNotBlank() } ?: bskyHandle,
                    avatarUrl = author?.avatarUrl ?: prefs.selfAvatarUrlCache.first(),
                    accessJwt = bskyToken,
                    refreshJwt = bskyRefreshToken
                )
            } else null
            prefs.switchActiveBskyAccount(outgoing, freshTarget, keepOutgoing)
            prefs.setLastMode("BLUESKY")
            // So the restarted app opens straight onto this account's own
            // Hub layout and colors.
            applyAccountSettings(freshTarget.did)
            // Everything is persisted (DataStore's edit{} returns only once
            // the write is on disk) — now cold-start into the new account.
            com.mediaviewer.util.Onboarding.skipNextOpenCount()
            // (Back on the same tab of the dock, as the new account.)
            com.mediaviewer.util.Onboarding.reopenTabAfterRestart(dockTabHere().name)
            platform.restartApp()
            // Only reached if the relaunch couldn't be started.
            _accountSwitching.value = false
        }
    }

    fun saveE621Credentials(username: String, apiKey: String) {
        if (username.isBlank() || apiKey.isBlank()) return
        viewModelScope.launch {
            e621Username = username
            e621ApiKey   = apiKey
            prefs.saveE621Credentials(username, apiKey)
            _e621LoggedIn.value = true
            // Signing in only connects the account — it deliberately does
            // NOT switch modes or open the feed. The e621 login page closes
            // itself and drops the person back on Settings, where the row's
            // button now reads "Log out"; e621 is reached from the Hub's
            // quick-access buttons as before.
        }
    }

    fun logoutE621() {
        viewModelScope.launch {
            prefs.clearE621Credentials()
            e621Username = ""; e621ApiKey = ""
            _e621LoggedIn.value = false
            if (_appMode.value == AppMode.E621) {
                _mediaItems.value = emptyList()
                _screenState.value = ScreenState.SETTINGS
            }
        }
    }

    // ── Feed Loading ──────────────────────────────────────────────────────────

    /** Attempts to refresh the Bluesky access token. Returns true if successful. */
    // Bug fix (loading sometimes stuck until a restart): at launch the
    // saved access token has usually expired, and every load that fails
    // with it used to refresh it at the same time. Bluesky's refresh tokens
    // are single-use, so all but the first of those refreshes failed — and
    // a failed refresh could even sign the account out — leaving loads
    // (your profile, the feed) failing until the app was restarted. Now
    // refreshes happen one at a time, and one that finds the token already
    // renewed while it waited just uses that.
    private val tokenRefreshLock = kotlinx.coroutines.sync.Mutex()
    private suspend fun refreshBskyTokenIfPossible(): Boolean {
        val tokenBefore = bskyToken
        // (Never stopped halfway, though the page that needed it was left: the
        // old sign-in is used up as soon as the server has seen it, so without
        // its answer there was none left, and you were signed out.)
        return withContext(kotlinx.coroutines.NonCancellable) {
            tokenRefreshLock.withLock {
                if (bskyToken.isNotBlank() && bskyToken != tokenBefore) true
                else refreshBskyTokenLocked()
            }
        }
    }

    private suspend fun refreshBskyTokenLocked(): Boolean {
        if (bskyRefreshToken.isBlank()) return false
        val result = bskyRepo.refreshToken(bskyRefreshToken)
        return result.fold(
            onSuccess = { refreshed ->
                bskyToken        = refreshed.accessJwt
                bskyRefreshToken = refreshed.refreshJwt
                _bskyDid.value   = refreshed.did
                bskyHandle       = refreshed.handle
                prefs.saveBskySession(refreshed.accessJwt, refreshed.refreshJwt, refreshed.did, refreshed.handle)
                true
            },
            onFailure = { why ->
                // The background notification check may have renewed the
                // session since (see adoptSavedSessionIfNewer): if a newer
                // one is saved, that's the live one — use it.
                val savedRefresh = prefs.bskyRefreshJwt.first()
                val savedAccess = prefs.bskyAccessJwt.first()
                if (!savedRefresh.isNullOrBlank() && !savedAccess.isNullOrBlank() && savedRefresh != bskyRefreshToken && prefs.bskyDid.first() == _bskyDid.value) {
                    bskyToken = savedAccess
                    bskyRefreshToken = savedRefresh
                    return true
                }
                // No connection, or a server that's busy: it's tried again later.
                if (why !is com.mediaviewer.util.oauth.SignInOver) return false
                // Refresh token itself is dead — force re-login
                prefs.clearBskySession()
                _bskyLoggedIn.value = false
                _screenState.value = ScreenState.SETTINGS
                false
            }
        )
    }

    /**
     * At launch: when the saved sign-in has already run out (it lasts a
     * couple of hours), it's renewed once, before the launch's dozen reads
     * go out. Otherwise every one of them is refused first, waits for the
     * renewal, and is sent again: a whole extra round trip on the way to
     * the Hub. Anything unexpected (a sign-in that isn't a readable token,
     * no network) just leaves things as they were — the usual
     * renew-when-refused still covers it, and nobody is signed out here.
     */
    private suspend fun renewSessionIfExpired(marginSeconds: Long = 60) {
        val exp = tokenExpirySeconds(bskyToken) ?: return
        if (exp - com.mediaviewer.platform.currentTimeMillis() / 1000 > marginSeconds) return
        // (Not stopped halfway either: see refreshBskyTokenIfPossible.)
        withContext(kotlinx.coroutines.NonCancellable) { tokenRefreshLock.withLock {
            if (bskyRefreshToken.isBlank()) return@withContext
            val expNow = tokenExpirySeconds(bskyToken) ?: return@withContext
            if (expNow - com.mediaviewer.platform.currentTimeMillis() / 1000 > marginSeconds) return@withContext
            bskyRepo.refreshToken(bskyRefreshToken).onSuccess { refreshed ->
                bskyToken        = refreshed.accessJwt
                bskyRefreshToken = refreshed.refreshJwt
                _bskyDid.value   = refreshed.did
                bskyHandle       = refreshed.handle
                prefs.saveBskySession(refreshed.accessJwt, refreshed.refreshJwt, refreshed.did, refreshed.handle)
            }
        } }
    }

    /** When [token] runs out (seconds): its JWT "exp", or for an OAuth
     *  sign-in the expiry its server gave (those can last only minutes). */
    private fun tokenExpirySeconds(token: String): Long? =
        jwtExpirySeconds(token)
            ?: com.mediaviewer.util.oauth.OAuthSessions.byAccess(token)?.expiresAt?.takeIf { it > 0 }?.let { it / 1000 }

    /**
     * Keeps the sign-in renewed while the app is open. Sign-ins (OAuth ones
     * especially) run out after a few minutes, and only some reads renew it
     * when refused — scrolling an already-loaded timeline sends none of
     * those, so likes, reposts, follows and "Show more" started failing a
     * little way in, until something like opening a profile renewed it.
     * This checks every 30 seconds (no request unless it's about to run
     * out) and renews it two minutes early.
     */
    private var sessionKeeperJob: Job? = null
    private fun startSessionKeeper() {
        if (sessionKeeperJob?.isActive == true || !_bskyLoggedIn.value) return
        sessionKeeperJob = viewModelScope.launch(ioDispatcher) {
            while (_bskyLoggedIn.value) {
                awaitForeground()
                if (bskyToken.isNotBlank()) runCatching { renewSessionIfExpired(marginSeconds = 120) }
                delay(30_000)
            }
        }
    }

    /** A Bluesky write with a live sign-in: renewed first if it's about to
     *  run out, and sent once more after a renewal if it was refused for it. */
    private suspend fun <T> withBskySession(call: suspend (token: String) -> Result<T>): Result<T> {
        renewSessionIfExpired()
        val result = call(bskyToken)
        if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
            return call(bskyToken)
        }
        return result
    }

    /** A JWT's "exp" (seconds), or null when [token] isn't one. */
    private fun jwtExpirySeconds(token: String): Long? = runCatching {
        val parts = token.removePrefix("Bearer ").removePrefix("DPoP ").split('.')
        if (parts.size != 3) return null
        val body = parts[1]
        val padded = body + "=".repeat((4 - body.length % 4) % 4)
        val json = kotlin.io.encoding.Base64.UrlSafe.decode(padded).decodeToString()
        val obj = com.mediaviewer.json.StellarJson.default.parseToJsonElement(json) as? kotlinx.serialization.json.JsonObject
        (obj?.get("exp") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()
    }.getOrNull()

    private fun isAuthError(message: String?): Boolean {
        if (message == null) return false
        return message.contains("400") || message.contains("401") || message.contains("ExpiredToken", true) || message.contains("InvalidToken", true)
    }

    /** Bug fix (this session): rate limiting (HTTP 429) used to just show
     *  "Feed 429: ..." and leave the main feed empty/stuck until the user
     *  manually retried — the primary fix for that is not repeating the
     *  request storm that was causing it in the first place (see
     *  BlueskyRepository.getSubscribedReviews's doc comment on pacing), but
     *  this adds a safety net on top: a single short delayed retry
     *  specifically for 429s, since even a well-behaved client can
     *  occasionally get rate limited by something outside its control
     *  (another device on the same account, a shared IP, etc.) and
     *  shouldn't need a manual pull-to-refresh to recover.
     */
    private fun isRateLimitError(message: String?): Boolean = message?.contains("429") == true

    /** Re-reads the account's NSFW settings from Bluesky (they're changed
     *  on the website). The blur follows them straight away — it's worked
     *  out as posts are drawn — so a refresh is all it takes. */
    private var contentPrefsReadAt = 0L
    fun refreshContentPrefs(force: Boolean = false) {
        if (!_bskyLoggedIn.value || !com.mediaviewer.util.AdultContentPolicy.followsBluesky) return
        val now = com.mediaviewer.platform.currentTimeMillis()
        if (!force && now - contentPrefsReadAt < 5_000L) return
        contentPrefsReadAt = now
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.getAdultContentPrefs(bskyToken).onSuccess { (allowed, labels) ->
                // What's hidden changed: the feed is loaded again so it
                // follows (posts are filtered as they're read).
                if (com.mediaviewer.util.AdultContentPolicy.update(allowed, labels)) withContext(Dispatchers.Main) { loadFeed(reset = true) }
            }
        }
    }

    /** [picked]: somebody just chose this feed, so it's about to be shown. */
    fun loadFeed(reset: Boolean = true, picked: Boolean = false) {
        if (reset) refreshContentPrefs()
        // Bug fix (Outstanding Issue #1 — diagnostic, temporary): see
        // setMode()'s matching Log.d for why this is here. Logs a stack
        // trace too since loadFeed() has many call sites and knowing which
        // one fired during a repro is the whole point.
        Log.d("Stellar-FeedState", "loadFeed(reset=$reset)")
        if (_appMode.value == AppMode.E621) { loadE621Posts(reset); return }
        if (!_bskyLoggedIn.value) return
        // A feed opened from a profile's Lists/Feeds tab: Refresh reloads
        // THAT feed (it isn't the selected Hub feed).
        if (reset && isProfileFeedActive()) { loadExternalFeed(reset = true); return }
        // A Home row opened in Explore: Refresh reloads the row itself.
        if (reset && isHomeRowExploreActive()) {
            homeRowExploreKey?.let { key -> feedRowSpecs[key]?.let { loadFeedRow(key, it, more = false, force = true) } }
            return
        }
        // Saved Posts (and the folder open in it) / History: Refresh reloads
        // that page — it used to drop back to the Hub's feed.
        if (reset && activeFeedMode == ActiveFeedMode.SAVES) {
            val folder = _bookmarkFolderId.value
            if (folder != null) showBookmarkFolder(folder) else showSaves()
            return
        }
        if (reset && activeFeedMode == ActiveFeedMode.HISTORY) { showHistory(); return }
        if (reset && activeFeedMode == ActiveFeedMode.MY_LIKES) { showMyLikes(); return }
        if (reset && activeFeedMode == ActiveFeedMode.MY_REPOSTS) { showMyReposts(); return }
        // v3 has no Timeline or Explore Mode to show your own feed in, so
        // it isn't loaded behind the homescreen.
        if (reset && !picked && com.mediaviewer.util.UiToggles.v3Ui && _screenState.value == ScreenState.SETTINGS) return
        // Every reset starts a new "generation": a slower response for a
        // feed the person has already switched away from is dropped instead
        // of overwriting (or being appended to) the new feed.
        if (reset) feedLoadGeneration++
        else if (isLoadingMore || feedSorted != null) return
        val generation = feedLoadGeneration
        isLoadingMore = true
        viewModelScope.launch(ioDispatcher) {
            if (reset) {
                // (Another feed was opened before this even started: its place
                // in it would be lost.)
                if (generation != feedLoadGeneration) return@launch
                _isLoading.value = true; feedCursor = null; _currentIndex.value = 0
                activeFeedMode = ActiveFeedMode.NORMAL; activeFeedActorDid = null
                _authorFeedState.value = null   // clear any saved overlay state
            }

            val itemsBefore = _mediaItems.value.size
            val feedUri = _selectedFeedUri.value
            suspend fun attempt(): Result<Pair<List<MediaItem>, String?>> {
                // The pinned "Following" entry is a synthetic stand-in (it isn't a real
                // feed generator), so it's served by getTimeline just like the no-selection case.
                // A smaller first page comes back (and parses) noticeably
                // faster; the next page is fetched right behind it.
                val limit = if (reset) 30 else 50
                return if (feedUri == null || feedUri == BlueskyRepository.FOLLOWING_FEED_URI)
                    bskyRepo.getTimeline(bskyToken, feedCursor, limit)
                // A list pinned as a feed: its members' original posts only
                // (no reposts, no replies), newest first.
                else if (com.mediaviewer.util.LocalData.isLocalFeedUri(feedUri))
                    // A feed built on this device (Hub → + → Feed Builder).
                    loadLocalFeedPage(feedUri, feedCursor)
                else if (com.mediaviewer.util.StellarOfficial.isListUri(feedUri))
                    bskyRepo.getListFeedOriginals(bskyToken, _bskyDid.value, feedUri, feedCursor)
                else bskyRepo.getFeed(bskyToken, feedUri, feedCursor?.takeIf { it.isNotBlank() }, limit)
            }

            var result = attempt()
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = attempt()
            }
            if (result.isFailure && isRateLimitError(result.exceptionOrNull()?.message)) {
                delay(4000)
                result = attempt()
            }
            // A custom feed's server often fails or answers with nothing the
            // first time (cold start, slow generator): one more try before
            // showing an empty feed that only a restart would fix.
            if (reset && generation == feedLoadGeneration &&
                (result.isFailure || result.getOrNull()?.first?.isEmpty() == true)) {
                delay(2500)
                if (generation == feedLoadGeneration) {
                    var again = attempt()
                    if (again.isFailure && isAuthError(again.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) again = attempt()
                    if (again.isSuccess || result.isFailure) result = again
                }
            }
            if (generation != feedLoadGeneration) {
                // Superseded by something newer. Many of those (Saved Posts,
                // History, a shared feed…) never touch this flag, so leaving
                // it set here blocked "load more" for good.
                isLoadingMore = false
                return@launch
            }
            result.onSuccess { (items, cursor) ->
                val before = feedCursor
                _mediaItems.value = if (reset) filterHidden(items) else appendNew(_mediaItems.value, filterHidden(items))
                // A page whose posts were all hidden (text-only, blocked,
                // already shown) adds nothing, so nothing on screen moves
                // and nothing would ever ask for the next one: the feed
                // just stopped. Go straight on to the next page instead.
                val next = feedGoesOn(feedUri, before, cursor, broughtNew = _mediaItems.value.size != itemsBefore)
                feedCursor = next
                if (!reset && next != null && next != before && _mediaItems.value.size == itemsBefore) emptyPagesInARow++
                else emptyPagesInARow = 0
            }.onFailure {
                _errorMessage.value = it.message
                if (!reset && isLostPlace(it.message)) feedCursor = feedGoesOn(feedUri, feedCursor, null, broughtNew = false)
            }
            _isLoading.value = false
            isLoadingMore = false
            if (emptyPagesInARow in 1..5 && generation == feedLoadGeneration && activeFeedMode == ActiveFeedMode.NORMAL) {
                loadFeed(reset = false)
                return@launch
            }
            emptyPagesInARow = 0
            // Get the second page ready before it's needed.
            if (reset && result.isSuccess && feedCursor != null) {
                delay(600)
                if (generation == feedLoadGeneration && activeFeedMode == ActiveFeedMode.NORMAL) loadFeed(reset = false)
            }
        }
    }

    /** Settings Update: "Hide Text Only Posts" — universally drops posts with
     *  no image/video from every feed this app renders. Applied at each fetch
     *  site (rather than as a post-hoc filter on [_mediaItems]) so pagination
     *  cursors and currentIndex math never have to account for hidden items. */
    /** Pages in a row that came back with nothing left to show — see loadFeed. */
    private var emptyPagesInARow = 0

    private fun filterHidden(items: List<MediaItem>): List<MediaItem> {
        // Blocked either way: never in any feed (a post you block from while
        // viewing it stays on screen as "Blocked" so it can be undone — this
        // only drops them from what gets loaded).
        val unblocked = items.filterNot {
            com.mediaviewer.util.BlockedAccounts.isHidden(it.author.did) || com.mediaviewer.util.BlockedAccounts.isHidden(it.sentByAuthor?.did)
        }
        val shown = if (_hideTextOnlyPosts.value) unblocked.filterNot { it.isTextOnly } else unblocked
        // A post filed in a bookmark folder is saved, even when it isn't
        // in Bluesky's own Bookmarks (see placeBookmark).
        val filed = com.mediaviewer.util.LocalData.postsInBookmarkFolders()
        return if (filed.isEmpty()) shown else shown.map { if (!it.isBookmarked && it.postUri in filed) it.copy(isBookmarked = true) else it }
    }

    // ── Posts opened from another list (Tagged, Search, a profile) ──────
    // Swiping through them in Timeline mode used to just end at the last
    // loaded post: "load more" only knew about feeds. Now the pager
    // remembers where its posts came from, asks that list for its next
    // page near the end, and adds the new posts on as they arrive.
    private enum class PagerSource { FEED, TAGGED, SEARCH_POSTS, SEARCH_E621, PROFILE_TAB }
    private var pagerSource = PagerSource.FEED
    /** The pager's first post when the source was set: a different first
     *  post means the pager has since been given something else. */
    private var pagerSourceFirstId: String? = null
    private var pagerAppendJob: Job? = null
    /** Follows that list again (see followPagerSource). */
    private var pagerFollow: (() -> Unit)? = null

    private fun currentPagerSource(): PagerSource =
        if (pagerSource != PagerSource.FEED && _mediaItems.value.firstOrNull()?.id == pagerSourceFirstId) pagerSource else PagerSource.FEED

    /** Starts following [source]: whatever new posts [newPosts] lists later
     *  are added to the end of the pager (in its order, once each). */
    private fun followPagerSource(source: PagerSource, newPosts: Flow<List<MediaItem>>, prepare: suspend (List<MediaItem>) -> List<MediaItem> = { it }) {
        pagerSource = source
        pagerSourceFirstId = _mediaItems.value.firstOrNull()?.id
        pagerFollow = { followPagerSource(source, newPosts, prepare) }
        pagerAppendJob?.cancel()
        pagerAppendJob = viewModelScope.launch(ioDispatcher) {
            newPosts.takeWhile { currentPagerSource() == source }.collect { list ->
                val have = _mediaItems.value.mapTo(HashSet()) { it.id }
                val fresh = list.filter { it.id !in have }
                if (fresh.isEmpty()) return@collect
                val ready = prepare(fresh)
                withContext(Dispatchers.Main) {
                    if (currentPagerSource() == source) {
                        val now = _mediaItems.value
                        val ids = now.mapTo(HashSet()) { it.id }
                        _mediaItems.value = now + ready.filter { it.id !in ids }
                    }
                }
            }
        }
    }

    fun loadMore() {
        // Sorted, it goes on in that order.
        feedSorted?.takeIf { currentPagerSource() == PagerSource.FEED }?.let { sorted ->
            if (feedSortJob?.isActive == true || sorted.taken >= sorted.order.size) return
            feedSortJob = viewModelScope.launch { moreSorted(sorted) }
            return
        }
        // A Home row opened in Explore pages the row itself, not the main feed.
        homeRowExploreKey?.let { key ->
            feedRowSpecs[key]?.let { loadFeedRow(key, it, more = true) }
            return
        }
        when (currentPagerSource()) {
            PagerSource.TAGGED -> { loadMoreTagged(); return }
            PagerSource.SEARCH_POSTS -> { loadMoreSearchPosts(); return }
            PagerSource.SEARCH_E621 -> { loadMoreE621Search(); return }
            PagerSource.PROFILE_TAB -> { loadMoreProfileTab(); return }
            PagerSource.FEED -> Unit
        }
        if (feedCursor == null || isLoadingMore) return
        when (activeFeedMode) {
            ActiveFeedMode.NORMAL  -> loadFeed(reset = false)
            ActiveFeedMode.AUTHOR  -> loadMoreAuthorFeed()
            ActiveFeedMode.LIKES   -> loadMoreLikes()
            ActiveFeedMode.SAVES   -> loadMoreSaves()
            ActiveFeedMode.MY_LIKES -> loadMoreLikes()
            ActiveFeedMode.MY_REPOSTS -> loadMoreMyReposts()
            ActiveFeedMode.FRIENDS, ActiveFeedMode.HISTORY -> { /* fully loaded up front, no further pagination */ }
            ActiveFeedMode.EXTERNAL -> loadExternalFeed(reset = false)
        }
    }

    private fun loadMoreAuthorFeed() {
        val did = activeFeedActorDid ?: return
        loadNextPage { bskyRepo.getAuthorFeed(bskyToken, did, it) }
    }

    private fun loadMoreLikes() {
        val did = activeFeedActorDid ?: _bskyDid.value
        loadNextPage { bskyRepo.getActorLikes(bskyToken, did, it) }
    }

    fun loadAvailableFeeds() {
        if (!_bskyLoggedIn.value) return
        // This device's copy first: the Feeds row is there straight away.
        if (_availableFeeds.value.isEmpty()) {
            val cached = cachedFeeds(_bskyDid.value)
            if (cached.isNotEmpty()) {
                _availableFeeds.value = cached
                platform.preloadImages(cached.mapNotNull { it.avatarUrl })
                _feedsListReady.value = true
            }
        }
        // The newest call wins: an older one still waiting can't put back
        // an older list over it.
        feedsLoadJob?.cancel()
        feedsLoadJob = viewModelScope.launch(ioDispatcher) {
            // Adult content follows the account's own Bluesky moderation
            // settings (adult content on/off, and porn / sexual / nudity's
            // Show / Warn / Hide) — see AdultContentPolicy.
            contentPrefsReadAt = com.mediaviewer.platform.currentTimeMillis()
            if (com.mediaviewer.util.AdultContentPolicy.followsBluesky) bskyRepo.getAdultContentPrefs(bskyToken).onSuccess { (allowed, labels) ->
                // Changed since last time (on the website): load the feed
                // again, filtered the new way.
                if (com.mediaviewer.util.AdultContentPolicy.update(allowed, labels) && _mediaItems.value.isNotEmpty()) withContext(Dispatchers.Main) { loadFeed(reset = true) }
            }
            // A cold start often fails the first reads: keep trying, further
            // apart each time, rather than leaving the Feeds row empty until
            // a restart (and a Hub visit tries again after that, see
            // ensureFeedsLoaded).
            val did = _bskyDid.value
            // An answer with no feeds at all, when Bluesky has given this
            // account some before: far more likely a read that came back
            // short than every feed removed, so it's tried again like a
            // failure (and only believed if it keeps saying so).
            val hadFeeds = _availableFeeds.value.isNotEmpty()
            fun suspect(r: Result<List<BskyFeedInfo>>) = r.isFailure || (hadFeeds && r.getOrNull().isNullOrEmpty())
            var result = fetchSavedFeeds()
            var wait = 3000L
            var tries = 1
            while (suspect(result) && tries < 6 && _bskyLoggedIn.value && _bskyDid.value == did) {
                com.mediaviewer.platform.Log.w("Stellar", "Couldn't load your feeds (try $tries): ${result.exceptionOrNull()?.message}")
                // Let the launch screen lift meanwhile (whatever's on this
                // device is already showing).
                _feedsListReady.value = true
                delay(wait)
                wait = (wait * 2).coerceAtMost(30_000L)
                tries++
                result = fetchSavedFeeds()
            }
            // Superseded by a newer load (it cancelled this one): leave the
            // list to that one. A stopped load's half-done answer used to be
            // written here, emptying the list and this device's copy of it,
            // and marking it loaded so Hub visits stopped trying again.
            if (!isActive || _bskyDid.value != did) return@launch
            result.onFailure { com.mediaviewer.platform.Log.w("Stellar", "Couldn't load your feeds: ${it.message}"); _feedsListReady.value = true }
            result.onSuccess { feeds ->
                feedsLoadedFor = did
                if (feeds != _availableFeeds.value) platform.preloadImages(feeds.mapNotNull { it.avatarUrl })
                _availableFeeds.value = feeds
                _feedsListReady.value = true
                cacheFeeds(_bskyDid.value, feeds)
                _feedInteractionSupport.value = _feedInteractionSupport.value + feeds.associate { it.uri to it.acceptsInteractions }
                _feedGeneratorDid.value = _feedGeneratorDid.value + feeds.mapNotNull { f -> f.generatorDid?.let { f.uri to it } }
                // Bug fix (Outstanding Issue #1 — feed loses scroll position
                // navigating Hub pages): this auto-select-a-default-feed
                // fallback is only meant to cover the genuine "nothing has
                // ever been selected" case (fresh login, or a user who's
                // always been on the implicit null-URI "Following" timeline
                // and never explicitly picked a saved feed). But
                // loadAvailableFeeds() itself gets called again every single
                // time setMode() switches back into BLUESKY — including
                // right after it just restored a cached feed snapshot — and
                // a user sitting on that implicit null-URI "Following"
                // timeline (a legitimate, common, ongoing state — see
                // loadFeed()'s attempt(), which treats null the same as the
                // pinned Following entry) would have `_selectedFeedUri.value
                // == null` every single time this re-runs, so this branch
                // would fire selectFeed() -> loadFeed(reset = true) and blow
                // away the just-restored scroll position on every Hub
                // round-trip. That's confirmed as one real, concrete cause
                // of this bug (may not be the only one — see the
                // diagnostic Log.d calls in loadFeed()/loadE621Posts()/
                // setMode() below if this doesn't fully resolve it).
                // Guarded with hasAutoSelectedFeed so it can only ever fire
                // once per process, exactly like it already only mattered
                // once before this bug existed.
                if (!com.mediaviewer.util.UiToggles.v3Ui && !hasAutoSelectedFeed && _selectedFeedUri.value == null && _authorFeedState.value == null && feeds.isNotEmpty()) {
                    hasAutoSelectedFeed = true
                    selectFeed(feeds.first().uri)
                }
            }
            // Deliberately no onFailure -> _errorMessage here. This just populates the
            // feed-switcher chip row in the background; actual feed content is loaded
            // independently by loadFeed() and doesn't depend on this call succeeding.
            // Surfacing an error banner for a failed background prefetch — when
            // everything the user can actually see is working fine — does more harm than good.
        }
    }
    // Bug fix: see loadAvailableFeeds()'s doc comment above.
    private var hasAutoSelectedFeed = false
    private var feedsLoadJob: kotlinx.coroutines.Job? = null
    /** The account whose feed list Bluesky last gave us (this device's
     *  copy doesn't count). */
    @kotlin.concurrent.Volatile private var feedsLoadedFor: String? = null

    private suspend fun fetchSavedFeeds(): Result<List<BskyFeedInfo>> {
        var result = bskyRepo.getSavedFeeds(bskyToken, _bskyDid.value)
        if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
            result = bskyRepo.getSavedFeeds(bskyToken, _bskyDid.value)
        }
        return result
    }

    /** Each Hub visit: if your feed list never arrived from Bluesky (every
     *  launch try failed) or is showing empty, try again, so the Feeds row
     *  fills in without a restart. Does nothing while a load is already
     *  running. */
    fun ensureFeedsLoaded() {
        if (!_bskyLoggedIn.value) return
        if (feedsLoadedFor == _bskyDid.value && _availableFeeds.value.isNotEmpty()) return
        if (feedsLoadJob?.isActive == true) return
        loadAvailableFeeds()
    }

    /** Opens an author's posts as an overlay, saving current feed state to restore later. */
    fun showAuthorFeed(item: MediaItem) {
        if (isE621(item)) {
            if (com.mediaviewer.util.UiToggles.v3Ui) searchE621For(item.author.handle) else searchSingleTag(item.author.handle)
            return
        }
        if (!_bskyLoggedIn.value) return
        val did = item.author.did
        viewModelScope.launch(ioDispatcher) {
            _isLoading.value = true
            var result = bskyRepo.getAuthorFeed(bskyToken, did)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.getAuthorFeed(bskyToken, did)
            }
            result.onSuccess { (items, cursor) ->
                // Save what we were looking at before opening the author feed
                if (_authorFeedState.value == null) {
                    _authorFeedState.value = AuthorFeedSavedState(
                        author       = item.author,
                        items        = _mediaItems.value,
                        currentIndex = _currentIndex.value,
                        cursor       = feedCursor,
                        feedUri      = _selectedFeedUri.value
                    )
                } else {
                    // Already in an author feed — update author but keep original saved state
                    _authorFeedState.value = _authorFeedState.value!!.copy(author = item.author)
                }
                feedLoadGeneration++
                isLoadingMore = false
                feedCursor = cursor
                activeFeedMode = ActiveFeedMode.AUTHOR
                activeFeedActorDid = did
                _mediaItems.value = filterHidden(items)
                _currentIndex.value = 0
                _screenState.value = ScreenState.FEED
            }.onFailure { _errorMessage.value = it.message }
            _isLoading.value = false
        }
    }

    // ── Profile Overlay ───────────────────────────────────────────────────────

    /** Opens the full-screen Profile Overlay for [author]. Kicks off the full
     *  profile fetch, the default (Posts) tab, and background probes for
     *  Leaflet blogs / Popfeed reviews so those tabs only appear once we know
     *  the account actually has content in them. */
    // Feature (this session): lets a caller that already has a specific
    // review in hand (the Hub's Mutual Reviews cards) jump straight to that
    // review's detail overlay, layered on top of the profile it belongs to
    // — the exact same visual result as opening the profile normally,
    // going to its Reviews tab, and tapping that review, just in one step.
    /** [author]'s profile, from a page that [leave] closes: in v3, leaving
     *  the profile goes back to that page as it was. */
    fun openProfileFrom(author: AuthorInfo, leave: () -> Unit) {
        val from = if (com.mediaviewer.util.UiToggles.v3Ui) TabPlace() else null
        leave()
        openProfile(author, from = from)
    }

    fun openProfile(
        author: AuthorInfo, initialTab: ProfileTab = ProfileTab.POSTS, review: PopfeedReview? = null, blog: LeafletBlog? = null,
        title: TitleSearchResult? = null, preselectedReview: FriendPopfeedReview? = null, from: Any? = null
    ) {
        if (!_bskyLoggedIn.value) return
        // Item 8: haptic tap every time a profile actually opens, regardless
        // of which of the many screens (feed, search, DMs, notifications,
        // comments...) triggered it — centralized here instead of at every
        // individual call site.
        tapHaptic()
        // Add To on this profile opens with its + / − already known.
        if (author.did != _bskyDid.value) prefetchListMemberships(author.did)
        // Item 17: don't clobber a profile that's already open (visible or
        // hidden behind a post pager) — chain onto it via `parent` so
        // closeProfile() can unwind back through it instead of losing it.
        // Kept to the last few profiles: each one in the chain holds every
        // post its tabs loaded, so hopping profile to profile to profile
        // used to keep all of them in memory for good. Back still steps
        // through the most recent ones; past those it closes.
        val parent = _profileOverlay.value?.keepingParents(PROFILE_CHAIN_MAX - 1)
        val cameFrom = from ?: if (com.mediaviewer.util.UiToggles.v3Ui && parent?.hidden == true) TabPlace() else null
        // Feature request #4: seed instantly from whatever's cached on disk
        // for this exact profile (see cachedProfileTabsFor's doc comment) —
        // the network probes below still run unconditionally right after,
        // exactly as if nothing were cached, and will replace/correct
        // anything shown here once they resolve.
        val cached = cachedProfileTabsFor(author.did)
        cached?.let { com.mediaviewer.util.FreshAnswer.shown(com.mediaviewer.util.FreshAnswer.author(author.did), it.posts) }
        val seededAvailableTabs = setOf(ProfileTab.POSTS, ProfileTab.REPOSTS, ProfileTab.LIKES) +
            (cached?.availableTabs?.mapNotNull { name -> runCatching { ProfileTab.valueOf(name) }.getOrNull() } ?: emptyList())
        val seededTabStates = buildMap {
            if (cached != null) {
                if (cached.posts.isNotEmpty()) put(ProfileTab.POSTS, ProfileTabState(items = cached.posts, loaded = true, fromCache = true))
                if (cached.reposts.isNotEmpty()) put(ProfileTab.REPOSTS, ProfileTabState(items = cached.reposts, loaded = true, fromCache = true))
                if (cached.likes.isNotEmpty()) put(ProfileTab.LIKES, ProfileTabState(items = cached.likes, loaded = true, fromCache = true))
                if (cached.blogs.isNotEmpty()) put(ProfileTab.BLOGS, ProfileTabState(blogs = cached.blogs, loaded = true))
                if (cached.reviews.isNotEmpty()) put(ProfileTab.REVIEWS, ProfileTabState(reviews = cached.reviews, loaded = true))
                if (cached.backlog.isNotEmpty()) put(ProfileTab.BACKLOG, ProfileTabState(backlog = cached.backlog, loaded = true))
                if (cached.vods.isNotEmpty()) put(ProfileTab.VODS, ProfileTabState(vods = cached.vods, loaded = true))
                if (cached.music.isNotEmpty()) put(ProfileTab.MUSIC_HISTORY, ProfileTabState(musicHistory = cached.music, loaded = true))
            }
        }
        _profileOverlay.value = ProfileOverlayState(
            author = author, selectedTab = initialTab, postKindFilter = rememberedPostKind(),
            // (v4 has a profile's tabs, not stacks: what's picked is always all there.)
            stackOpen = initialTab != ProfileTab.POSTS || com.mediaviewer.util.UiToggles.v4Ui, parent = parent, cameFrom = cameFrom, openReview = review, openBlog = blog,
            openTitle = title, openTitlePreselectedReview = preselectedReview,
            availableTabs = seededAvailableTabs, tabStates = seededTabStates,
            // Lists/Feeds from the cache too (refreshed by its probe).
            musicYears = musicYearsCache[author.did]?.years ?: cached?.yearsWithMusic.orEmpty(),
            lists = if (cached != null && cached.lists.isNotEmpty()) ProfileListsState(loaded = true, entries = cached.lists) else ProfileListsState(),
            // Fix (per feedback): seed the sub-filter memory from the
            // on-disk cache so subtab strips render instantly.
            seededSubtabs = cached?.subtabs?.mapNotNull { (tabName, subNames) ->
                runCatching { ProfileTab.valueOf(tabName) }.getOrNull()?.let { it to subNames }
            }?.toMap() ?: emptyMap()
        )

        launchProfileLoads(author, initialTab)
    }

    /** Every network load a profile overlay needs — the full profile, the
     *  selected [tab]'s first page, and the Blogs/Reviews/Backlog/Vods/Music
     *  probes. Shared by [openProfile] (fresh open) and [refreshProfile]
     *  (reload in place). [isRefresh] skips the passive auto-subscribe, which
     *  only makes sense the first time a profile is opened; [onProfileFetched]
     *  fires once the full-profile request has settled either way. */
    private fun launchProfileLoads(
        author: AuthorInfo, tab: ProfileTab,
        isRefresh: Boolean = false, onProfileFetched: () -> Unit = {}
    ) {
        val me = _bskyDid.value.takeIf { it != author.did }
        if (me != null) {
            viewModelScope.launch(ioDispatcher) { bskyRepo.readySecondWay(bskyToken, me) }
            // Taking long: what anyone can see of it is there meanwhile.
            viewModelScope.launch(ioDispatcher) {
                delay(2_500)
                fun waiting() = _profileOverlay.value?.takeIf { it.author.did == author.did && it.profile == null }
                if (waiting() == null) return@launch
                val seen = bskyRepo.getPublicProfile(author.did).getOrNull() ?: return@launch
                withContext(Dispatchers.Main) {
                    waiting()?.let {
                        val who = seen.author.copy(isFollowing = it.author.isFollowing, followingUri = it.author.followingUri)
                        _profileOverlay.value = it.copy(profile = seen.copy(author = who), author = who)
                    }
                }
            }
        }
        viewModelScope.launch(ioDispatcher) {
            // (A request that never answers mustn't hold the loading screen
            // up: it's given 15 seconds, then tried once more.)
            suspend fun fetch() = kotlinx.coroutines.withTimeoutOrNull(15_000) { bskyRepo.getFullProfile(bskyToken, author.did, me) }
                ?: Result.failure(IllegalStateException("Profile timed out"))
            var result = fetch()
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = fetch()
            } else if (result.isFailure) result = fetch()
            // Guarded on the same did so a slow request can never stamp
            // this profile's data onto a different overlay that has since
            // replaced it.
            // (Read and written in one step on the main thread, so nothing
            // written meanwhile is lost.)
            suspend fun show() = withContext(Dispatchers.Main) {
                val curNow = _profileOverlay.value
                if (curNow != null && curNow.author.did == author.did) {
                    result.onSuccess { data ->
                        _profileOverlay.value = curNow.copy(profile = data, loadingProfile = false, author = data.author)
                    }.onFailure {
                        _profileOverlay.value = curNow.copy(loadingProfile = false)
                    }
                }
            }
            show()
            onProfileFetched()
            // It couldn't be read: asked for again for as long as it's open,
            // less and less often, so it never has to be opened again.
            var wait = 3_000L
            while (result.isFailure && wait <= 60_000L) {
                delay(wait)
                wait *= 2
                if (_profileOverlay.value?.author?.did != author.did || _profileOverlay.value?.profile?.viewerKnown == true) break
                result = fetch()
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) result = fetch()
                if (result.isSuccess) show()
            }
        }

        // (v3 opens on the stacks: only what they show is read.)
        if (com.mediaviewer.util.UiToggles.v3Ui && _profileOverlay.value?.stackOpen != true) loadProfileStack(ProfileTab.POSTS, again = isRefresh)
        else loadProfileTab(tab, reset = true)

        viewModelScope.launch(ioDispatcher) {
            val blogs = runCatching { bskyRepo.getLeafletBlogs(author.did, probeConcurrently = true) }.getOrDefault(emptyList())
            val cur = _profileOverlay.value?.takeIf { it.author.did == author.did } ?: return@launch
            if (blogs.isEmpty()) {
                // Feature request #4 (reconcile): drop a cached-but-now-empty
                // tab instead of leaving it stuck on stale cached content —
                // e.g. the account's one blog got deleted since it was last
                // cached.
                if (ProfileTab.BLOGS in cur.availableTabs) {
                    val updated = cur.copy(availableTabs = cur.availableTabs - ProfileTab.BLOGS, tabStates = cur.tabStates - ProfileTab.BLOGS)
                    _profileOverlay.value = updated
                    persistProfileTabCache(updated)
                }
                return@launch
            }
            val updated = cur.copy(
                availableTabs = cur.availableTabs + ProfileTab.BLOGS,
                tabStates = cur.tabStates + (ProfileTab.BLOGS to ProfileTabState(blogs = blogs, loaded = true))
            )
            _profileOverlay.value = updated
            persistProfileTabCache(updated)
            if (!isRefresh) maybeAutoSubscribeOnProfileOpen(cur.author, cur.author.isFollowing || cur.author.did == _bskyDid.value, hasReviews = false, hasBlogs = true)
        }
        viewModelScope.launch(ioDispatcher) {
            val reviews = runCatching { bskyRepo.getPopfeedReviews(author.did, probeConcurrently = true) }.getOrDefault(emptyList())
            val cur = _profileOverlay.value?.takeIf { it.author.did == author.did } ?: return@launch
            if (reviews.isEmpty()) {
                if (ProfileTab.REVIEWS in cur.availableTabs) {
                    val updated = cur.copy(availableTabs = cur.availableTabs - ProfileTab.REVIEWS, tabStates = cur.tabStates - ProfileTab.REVIEWS)
                    _profileOverlay.value = updated
                    persistProfileTabCache(updated)
                }
                return@launch
            }
            val updated = cur.copy(
                availableTabs = cur.availableTabs + ProfileTab.REVIEWS,
                tabStates = cur.tabStates + (ProfileTab.REVIEWS to ProfileTabState(reviews = reviews, loaded = true))
            )
            _profileOverlay.value = updated
            persistProfileTabCache(updated)
            if (!isRefresh) maybeAutoSubscribeOnProfileOpen(cur.author, cur.author.isFollowing || cur.author.did == _bskyDid.value, hasReviews = true, hasBlogs = false)
        }
        viewModelScope.launch(ioDispatcher) {
            val backlog = runCatching { bskyRepo.getPopfeedBacklog(author.did) }.getOrDefault(emptyList())
            val cur = _profileOverlay.value?.takeIf { it.author.did == author.did } ?: return@launch
            if (backlog.isEmpty()) {
                if (ProfileTab.BACKLOG in cur.availableTabs) {
                    val updated = cur.copy(availableTabs = cur.availableTabs - ProfileTab.BACKLOG, tabStates = cur.tabStates - ProfileTab.BACKLOG)
                    _profileOverlay.value = updated
                    persistProfileTabCache(updated)
                }
                return@launch
            }
            val updated = cur.copy(
                availableTabs = cur.availableTabs + ProfileTab.BACKLOG,
                tabStates = cur.tabStates + (ProfileTab.BACKLOG to ProfileTabState(backlog = backlog, loaded = true))
            )
            _profileOverlay.value = updated
            persistProfileTabCache(updated)
        }
        // Item 19: VODs tab, only shown once we actually find any — most
        // accounts won't have Streamplace VODs, and that's a normal empty
        // result, not an error, so we stay silent on failure/empty here.
        viewModelScope.launch(ioDispatcher) {
            val vods = streamplaceRepo.getVods(author.handle).getOrNull()?.first ?: emptyList()
            val cur = _profileOverlay.value?.takeIf { it.author.did == author.did } ?: return@launch
            if (vods.isEmpty()) {
                if (ProfileTab.VODS in cur.availableTabs) {
                    val updated = cur.copy(availableTabs = cur.availableTabs - ProfileTab.VODS, tabStates = cur.tabStates - ProfileTab.VODS)
                    _profileOverlay.value = updated
                    persistProfileTabCache(updated)
                }
                return@launch
            }
            val updated = cur.copy(
                availableTabs = cur.availableTabs + ProfileTab.VODS,
                tabStates = cur.tabStates + (ProfileTab.VODS to ProfileTabState(vods = vods, loaded = true))
            )
            _profileOverlay.value = updated
            persistProfileTabCache(updated)
        }
        // Lists/Feeds: its tab only exists when the account has any; the
        // cached ones (if any) show meanwhile.
        loadProfileLists(force = true)
        // Item 16/7: Rocksky "Music History" tab, only shown once we actually
        // find any scrobbles — most accounts won't have Rocksky connected,
        // and that's a normal empty result, not an error. Paged the same
        // way Posts/Reposts/Likes are — this seeds just the first chunk;
        // see loadMoreMusicHistory for how scrolling pages in the rest.
        viewModelScope.launch(ioDispatcher) {
            // Rocksky is slow or down now and then. That isn't the same as
            // having no music: it's asked again, and what's known stays.
            var tracks: List<com.mediaviewer.model.RockskyTrack>? = null
            for (attempt in 0..2) {
                if (attempt > 0) delay(attempt * 3_000L)
                tracks = rockskyRepo.getScrobbles(author.did, limit = MUSIC_HISTORY_PAGE_SIZE, offset = 0).getOrNull()
                    // (Nothing, from an account that did have some: only if its count says so too.)
                    ?.takeIf { found -> found.isNotEmpty() || !hadMusic(author.did) || rockskyRepo.hasScrobbles(author.did) == false }
                if (tracks != null) break
            }
            if (tracks == null) {
                // Nothing to show of it either: no empty place where it'd be.
                _profileOverlay.value?.takeIf { it.author.did == author.did && it.tabStates[ProfileTab.MUSIC_HISTORY] == null && !(it.stackOpen && it.selectedTab == ProfileTab.MUSIC_HISTORY) }
                    ?.let { _profileOverlay.value = it.copy(availableTabs = it.availableTabs - ProfileTab.MUSIC_HISTORY) }
                return@launch
            }
            val cur = _profileOverlay.value?.takeIf { it.author.did == author.did } ?: return@launch
            if (tracks.isEmpty()) {
                if (ProfileTab.MUSIC_HISTORY in cur.availableTabs) {
                    val updated = cur.copy(availableTabs = cur.availableTabs - ProfileTab.MUSIC_HISTORY, tabStates = cur.tabStates - ProfileTab.MUSIC_HISTORY)
                    _profileOverlay.value = updated
                    // Feature request #4 (reconcile): same pattern as the
                    // Blogs probe above — write the removal back to the
                    // on-disk cache, so a stale seeded MUSIC_HISTORY tab
                    // doesn't flicker back in on the next open before the
                    // fresh probe runs again.
                    persistProfileTabCache(updated)
                }
                return@launch
            }
            // Rocksky's actor endpoint doesn't hand back an explicit
            // "there's more" cursor of its own (see RockskyApi's doc
            // comment) — getting back fewer tracks than were actually
            // asked for is what signals we've reached the end of this
            // person's history; anything else means there's at least one
            // more page to page in.
            val nextCursor = if (tracks.size < MUSIC_HISTORY_PAGE_SIZE) null else MUSIC_HISTORY_PAGE_SIZE.toString()
            val updated = cur.copy(
                availableTabs = cur.availableTabs + ProfileTab.MUSIC_HISTORY,
                tabStates = cur.tabStates + (ProfileTab.MUSIC_HISTORY to ProfileTabState(musicHistory = tracks, cursor = nextCursor, loaded = true))
            )
            _profileOverlay.value = updated
            persistProfileTabCache(updated)
            // Which years there are, before the page is opened.
            loadMusicYearNames(author.did)
        }
        // Item 16: "Listening to ..." bio line — this profile's live
        // now-playing state, if any (most accounts have nothing playing, or
        // no Rocksky connection at all — both are a normal null result).
        nowPlayingJob?.cancel()
        nowPlayingJob = viewModelScope.launch(ioDispatcher) {
            // The official status first — what Rocksky's own players and
            // Stellar's built-in scrobbler publish the moment a song starts.
            // Only when there is none does the guess stand in: the latest
            // scrobble counts as "Listening to" for 5 minutes from when it
            // started (see RockskyRepository.inferNowPlaying). While the
            // profile stays open both are re-checked, so the official status
            // takes over from the guess as soon as it appears, a newer song
            // replaces an older one, and the status clears on time.
            var checks = 0
            while (true) {
                val official = rockskyRepo.getNowPlaying(author.did)
                val inferred = if (official == null) rockskyRepo.inferNowPlaying(author.did) else null
                val t = official ?: inferred?.track
                val cur = _profileOverlay.value?.takeIf { it.author.did == author.did } ?: return@launch
                if (cur.nowPlaying != t) {
                    // A new (guessed) song: show it at the top of the Music
                    // History tab too, from the scrobble we just read — no
                    // extra request.
                    val history = cur.tabStates[ProfileTab.MUSIC_HISTORY]
                    val newTabStates = if (official == null && t != null && history != null && history.loaded &&
                        history.musicHistory.none { it.uri.isNotBlank() && it.uri == t.uri }
                    ) {
                        cur.tabStates + (ProfileTab.MUSIC_HISTORY to history.copy(musicHistory = listOf(t.copy(endsAtMs = 0L)) + history.musicHistory))
                    } else cur.tabStates
                    _profileOverlay.value = cur.copy(nowPlaying = t, tabStates = newTabStates)
                }
                // No status and no Music History at all: nothing to keep watching.
                if ((official == null && inferred?.hasHistory != true) || ++checks > 480) return@launch
                val endsAt = t?.endsAtMs ?: 0L
                val longest = 15_000L
                val wait = if (endsAt > 0L) (endsAt - com.mediaviewer.platform.currentTimeMillis()).coerceIn(1_000L, longest) else longest
                delay(wait)
                // (Paused while Stellar is in the background — no point
                // checking a profile nobody can see.)
                awaitForeground()
                if (_profileOverlay.value?.author?.did != author.did) return@launch
            }
        }
    }

    /**
     * Your own Music History: deletes one listen — its `app.rocksky.scrobble`
     * record in your repo — and takes it off the open profile's list once
     * the server has agreed. Rocksky drops it from its own copy by itself.
     */
    fun deleteScrobble(track: RockskyTrack) {
        if (track.uri.isBlank()) return
        viewModelScope.launch(ioDispatcher) {
            val problem = com.mediaviewer.util.RockskyScrobbler.deleteScrobble(platform.context, track.uri)
            if (problem != null) { showToast(problem); return@launch }
            val cur = _profileOverlay.value ?: return@launch
            val history = cur.tabStates[ProfileTab.MUSIC_HISTORY]
            _profileOverlay.value = cur.copy(
                // (It may also be the song the "Listening to" guess was made from.)
                nowPlaying = cur.nowPlaying?.takeIf { it.uri != track.uri },
                tabStates = if (history == null) cur.tabStates
                else cur.tabStates + (ProfileTab.MUSIC_HISTORY to history.copy(musicHistory = history.musicHistory.filter { it.uri != track.uri }))
            )
            showToast("Listen deleted")
        }
    }

    /** The open profile's "Listening to" watcher (one at a time). */
    private var nowPlayingJob: kotlinx.coroutines.Job? = null

    /** Profile page "Refresh" button: re-fetches the open profile in place —
     *  header/counts, the selected tab, and the tab probes — without
     *  touching the overlay stack, the selected tab/sub-filter, or scroll
     *  position. Existing content stays on screen until fresh data replaces
     *  it (a failed reload keeps what was already there).
     *  [ProfileOverlayState.refreshing] drives the button's spinner and is
     *  cleared once the profile request and the current tab's first page
     *  have settled (or after a 20s safety timeout). */
    fun refreshProfile() {
        val cur = _profileOverlay.value ?: return
        if (cur.refreshing || cur.hidden) return
        refreshContentPrefs(force = true)
        tapHaptic()
        val did = cur.author.did
        // Their status and profile style are read again too.
        com.mediaviewer.util.ProfileStyles.refresh(did, force = true)
        _profileOverlay.value = cur.copy(refreshing = true)
        if (cur.selectedTab == ProfileTab.LISTS_FEEDS) loadProfileLists(force = true)
        // A sorted Posts tab re-reads the account's numbers too.
        if (cur.postSort.isIndexSort()) resetProfileIndex(did)
        val profileDone = kotlinx.coroutines.CompletableDeferred<Unit>()
        val v3 = com.mediaviewer.util.UiToggles.v3Ui
        if (v3) { musicYearsCache.remove(did); musicYearNames.remove(did) }
        launchProfileLoads(cur.author, cur.selectedTab, isRefresh = true) { profileDone.complete(Unit) }
        // (v3: every stack there is, not only the first one.)
        if (v3 && !com.mediaviewer.util.UiToggles.v4Ui) for (tab in listOf(ProfileTab.POSTS, ProfileTab.REPOSTS, ProfileTab.LIKES)) if (!cur.stackOpen || tab != cur.selectedTab) loadProfileStack(tab, again = true)
        viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(20_000) {
                if (v3 && !com.mediaviewer.util.UiToggles.v4Ui) {
                    // Their playlists, as they are now, and what's in them.
                    val keys = com.mediaviewer.util.ProfileHome.load(did, fresh = true).filter { it.showsPosts }.map { feed ->
                        if (feed.isProfiles) readPeopleAgain(feed)
                        "home:$did:${feed.id}".also { loadFeedRow(it, feed, force = true) }
                    }
                    _hubLists.first { lists -> keys.none { lists[it]?.loading == true } }
                    _profileOverlay.first { o -> o == null || o.author.did != did || o.tabStates.values.none { it.loading } }
                }
                profileDone.await()
                _profileOverlay.first { o -> o == null || o.author.did != did || o.tabStates[o.selectedTab]?.loading != true }
            }
            _profileOverlay.value?.takeIf { it.author.did == did }?.let { _profileOverlay.value = it.copy(refreshing = false) }
        }
    }

    // Item 24: the blog-detail popup and the profile it sits on top of are
    // both full-screen overlays with their own X button in roughly the same
    // top-left spot, so closeProfile() needs to step down one layer at a
    // time — close whatever sub-overlay (blog/review) is open first — rather
    // than always tearing down the whole profile in one shot.
    fun closeProfile() {
        val cur = _profileOverlay.value ?: return
        if (cur.standaloneDetail && (cur.openBlog != null || cur.openTitle != null || cur.openReview != null)) {
            closeStandaloneDetail(); return
        }
        when {
            cur.openBlog != null -> { _profileOverlay.value = cur.copy(openBlog = null); return }
            cur.openReview != null -> { _profileOverlay.value = cur.copy(openReview = null); return }
            cur.openTitle != null -> { _profileOverlay.value = cur.copy(openTitle = null, openTitlePreselectedReview = null); return }
        }
        // Item 17: walk past any *hidden* ancestors in the parent chain —
        // those only exist as scaffolding behind the post pager (see
        // openPostFromProfileTab) and were never meant to be resurfaced by
        // tapping X, only by pinching back in. If we pass through one, the
        // whole post-pager detour is stale, so restore the true saved main/
        // author feed underneath instead of stopping on a stray
        // intermediate layer. A plain profile-on-profile stack (no hidden
        // ancestor involved) just pops back one level normally.
        // v3: back to where it was opened from, be that a post opened from
        // another profile (that one waits, hidden, behind its post).
        val from = cur.cameFrom as? TabPlace
        if (from != null) {
            if (from.disturbed) from.comeBack() else showProfileAgain(cur.parent)
            return
        }
        var ancestor = cur.parent
        var passedHidden = false
        while (ancestor?.hidden == true) {
            passedHidden = true
            ancestor = ancestor.parent
        }
        showProfileAgain(ancestor)
        // Bug fix (item 5): passedHidden only catches a hidden *ancestor* in
        // the parent chain, so it missed the far more common case — open a
        // profile, tap into a post (openPostFromProfileTab hides this same
        // overlay and stashes the pre-profile main feed in
        // _authorFeedState), pinch back in (pinchInFromPost un-hides that
        // very overlay, so it's no longer "hidden" by the time closeProfile
        // runs), then close directly from there. `ancestor` in that case is
        // just this profile's own parent (often null/the real main feed
        // already), so passedHidden never trips — but the pager's
        // author-feed detour is still sitting underneath, unrestored, so
        // the person landed back on the single post they'd pinched back
        // from instead of the feed they were on before opening the profile
        // at all. Checking whether *this* profile (the one actually being
        // closed) is still the pager's target covers that case too.
        val stillHasPagerContext = activeFeedMode == ActiveFeedMode.AUTHOR && activeFeedActorDid == cur.author.did
        if (passedHidden || stillHasPagerContext) restoreSavedMainFeed()
    }

    /** Discards any post-pager context reached via a profile's grid (see
     *  openPostFromProfileTab) and restores the saved main/author feed
     *  exactly as it was — the same restore path selectFeedFromAnyContext()
     *  uses when the user picks the same feed they left. Used by
     *  closeProfile() when unwinding a profile stack rooted in a hidden
     *  profile — see item 17. */
    private fun restoreSavedMainFeed() {
        val saved = _authorFeedState.value ?: return
        leaveFeedPages()
        _authorFeedState.value = null
        activeFeedMode = ActiveFeedMode.NORMAL
        activeFeedActorDid = null
        _mediaItems.value = saved.items
        _currentIndex.value = saved.currentIndex
        feedCursor = saved.cursor
        _selectedFeedUri.value = saved.feedUri
    }

    fun selectProfileTab(tab: ProfileTab) {
        val cur = _profileOverlay.value ?: return
        if (tab !in cur.availableTabs) return
        // Adjustment #7: switching to a *new* main tab still starts that
        // tab's sub-filter fresh at ALL (matching the old always-reset
        // behavior) — it's only the parent-chain restore path (going back
        // to a profile that's already mid-browse) that's supposed to leave
        // postKindFilter/reviewKindFilter alone; see ProfileOverlayState's
        // own doc comment on these two fields.
        _profileOverlay.value = cur.copy(selectedTab = tab, postKindFilter = rememberedPostKind(), reviewKindFilter = ReviewKindFilter.ALL, musicYear = 0)
        val state = cur.tabStates[tab]
        if (state == null || (!state.loaded && !state.loading) || (state.fromCache && !state.loading)) loadProfileTab(tab, reset = true)
        if (tab == ProfileTab.MUSIC_HISTORY) loadMusicYears(cur.author.did)
        if (tab == ProfileTab.POSTS && state != null) setProfileSortKind(PostKindFilter.ALL)
    }

    /** v3: opens one of the profile's stacks, or (null) goes back to them. */
    fun openProfileStack(tab: ProfileTab?) {
        if (tab == null) {
            com.mediaviewer.ui.StackFlight.back(com.mediaviewer.ui.StackFlight.PROFILE) { _profileOverlay.value = _profileOverlay.value?.copy(stackOpen = false) }
            return
        }
        selectProfileTab(tab)
        _profileOverlay.value = _profileOverlay.value?.copy(stackOpen = true, scrollIndex = 0, scrollOffset = 0)
    }

    /** v3: a stack of posts is on the page, so its first ones are read (the
     *  other kinds always are, to know if there are any). */
    fun loadProfileStack(tab: ProfileTab, again: Boolean = false) {
        val state = _profileOverlay.value?.tabStates?.get(tab)
        if (state?.loading == true) return
        if (state != null && state.loaded && !state.fromCache) { if (again) loadProfileTab(tab, reset = true); return }
        if (state?.preview != true || again) loadProfileTab(tab, reset = true, preview = true)
    }

    /** Lists/Feeds → a sub-tab (null = All). */
    fun selectProfileListKind(kind: ProfileListKind?) {
        val cur = _profileOverlay.value ?: return
        _profileOverlay.value = cur.copy(listKindFilter = kind)
    }

    /** Music History → a sub-tab: 0 = Recent, else "Top <year>". */
    fun selectMusicYear(year: Int) {
        val cur = _profileOverlay.value ?: return
        _profileOverlay.value = cur.copy(musicYear = year)
        if (year != 0 && year !in cur.musicWrapped) loadMusicYear(cur.author.did, year)
    }

    /** Recently fetched Top-year data per DID, kept for half an hour (the
     *  same time Rocksky itself caches a Wrapped for), so reopening a
     *  profile shows its Top tabs instantly. */
    private data class MusicYearsCache(val years: List<Int>, val wrapped: Map<Int, com.mediaviewer.model.RockskyWrapped>, val at: Long)
    private val musicYearsCache = com.mediaviewer.platform.ConcurrentHashMap<String, MusicYearsCache>()
    private val musicYearsLoading = com.mediaviewer.platform.concurrentSetOf<String>()

    private fun applyMusicYears(did: String, transform: (ProfileOverlayState) -> ProfileOverlayState) {
        val cur = _profileOverlay.value?.takeIf { it.author.did == did } ?: return
        _profileOverlay.value = transform(cur)
    }

    /** Whether [did]'s open profile has a Music History already. */
    private fun hadMusic(did: String): Boolean =
        _profileOverlay.value?.takeIf { it.author.did == did }?.let { ProfileTab.MUSIC_HISTORY in it.availableTabs } == true

    /** Which years [did] has Music History in, one "Top <year>" sub-tab each.
     *  The tabs come straight from the years there are plays in:
     *  Rocksky takes seconds to put each year's Wrapped together, too long to
     *  wait for before showing that the year is there. The Wrappeds load
     *  behind them, a few at a time, newest first, and are kept, so opening a
     *  tab afterwards is instant; one that turns out empty loses its tab. */
    private val musicYearNames = com.mediaviewer.platform.ConcurrentHashMap<String, List<Int>>()
    private suspend fun loadMusicYearNames(did: String): List<Int>? {
        musicYearNames[did]?.let { known ->
            withContext(Dispatchers.Main) { applyMusicYears(did) { st -> st.copy(musicYears = known) } }
            return known
        }
        val years = rockskyRepo.getYears(did) ?: return null
        musicYearNames[did] = years
        withContext(Dispatchers.Main) {
            applyMusicYears(did) { st -> st.copy(musicYears = years) }
            _profileOverlay.value?.takeIf { it.author.did == did }?.let(::persistProfileTabCache)
        }
        return years
    }

    private fun loadMusicYears(did: String) {
        val cached = musicYearsCache[did]?.takeIf { com.mediaviewer.platform.currentTimeMillis() - it.at < 30 * 60_000L }
        if (cached != null) {
            applyMusicYears(did) { it.copy(musicYears = cached.years, musicWrapped = cached.wrapped + it.musicWrapped) }
            return
        }
        // (Known from last time, if only too long ago for their numbers.)
        musicYearsCache[did]?.let { old -> applyMusicYears(did) { it.copy(musicYears = old.years) } }
        if (!musicYearsLoading.add(did)) return
        viewModelScope.launch(ioDispatcher) {
            try {
                // (Not known: the last five are tried, and shown once there's something in them.)
                val thisYear = com.mediaviewer.platform.utcYearOf(com.mediaviewer.platform.currentTimeMillis())
                val candidates = loadMusicYearNames(did) ?: (thisYear downTo thisYear - 4).toList()
                val gate = Semaphore(3)
                val found = com.mediaviewer.platform.ConcurrentHashMap<Int, com.mediaviewer.model.RockskyWrapped>()
                coroutineScope {
                    candidates.map { year ->
                        async {
                            val w = gate.withPermit { rockskyRepo.getWrapped(did, year).getOrNull() } ?: return@async
                            if (w.totalScrobbles <= 0L) {
                                musicYearNames[did]?.let { musicYearNames[did] = it - year }
                                withContext(Dispatchers.Main) {
                                    // (Not the one being looked at: it says it's empty by itself.)
                                    applyMusicYears(did) { st -> if (st.musicYear == year) st else st.copy(musicYears = st.musicYears - year) }
                                }
                                return@async
                            }
                            found[year] = w
                            withContext(Dispatchers.Main) {
                                applyMusicYears(did) { st ->
                                    st.copy(
                                        musicYears = (st.musicYears + year).distinct().sortedDescending(),
                                        musicWrapped = st.musicWrapped + (year to w)
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                if (found.isNotEmpty()) {
                    musicYearsCache[did] = MusicYearsCache(found.keys.sortedDescending(), HashMap(found), com.mediaviewer.platform.currentTimeMillis())
                }
            } finally {
                musicYearsLoading.remove(did)
            }
        }
    }

    /** One Top-year tab's data, if it isn't loaded yet (e.g. it failed the
     *  first time round). */
    private fun loadMusicYear(did: String, year: Int) {
        viewModelScope.launch(ioDispatcher) {
            val w = rockskyRepo.getWrapped(did, year).getOrNull() ?: return@launch
            withContext(Dispatchers.Main) {
                applyMusicYears(did) { it.copy(musicWrapped = it.musicWrapped + (year to w)) }
            }
        }
    }

    // Adjustment #7: see ProfileOverlayState.postKindFilter/reviewKindFilter's
    // own doc comment — these used to live purely in ProfileOverlay's local
    // Compose state (reset every time selectedTab changed), which meant a
    // parent-chain restore (see ProfileOverlayState.parent) lost whichever
    // sub-tab had been active. Promoting them into the state object that
    // `parent` snapshots fixes that.
    /** v4: what a profile's posts open on, Timeline or Media, as last picked
     *  anywhere (see UiToggles.feedMedia). */
    private fun rememberedPostKind(): PostKindFilter =
        if (com.mediaviewer.util.UiToggles.v4Ui && com.mediaviewer.util.UiToggles.feedMedia) PostKindFilter.MEDIA else PostKindFilter.ALL

    fun selectPostKindFilter(filter: PostKindFilter) {
        val cur = _profileOverlay.value ?: return
        if (com.mediaviewer.util.UiToggles.v4Ui) com.mediaviewer.util.UiToggles.updateFeedMedia(filter.profileParent() == PostKindFilter.MEDIA)
        _profileOverlay.value = cur.copy(postKindFilter = filter)
        if (cur.selectedTab == ProfileTab.POSTS) setProfileSortKind(filter)
    }

    fun selectReviewKindFilter(filter: ReviewKindFilter) {
        val cur = _profileOverlay.value ?: return
        _profileOverlay.value = cur.copy(reviewKindFilter = filter)
    }

    fun loadMoreProfileTab() {
        val cur = _profileOverlay.value ?: return
        val state = cur.tabStates[cur.selectedTab] ?: return
        if (state.loading) return
        // Still only the cached first batch: load the real thing.
        if (state.fromCache) { loadProfileTab(cur.selectedTab, reset = true); return }
        if (state.cursor == null) return
        // Item 7: Music History pages RockskyTrack, not MediaItem, so it
        // can't share loadProfileTab's fetchPage below (which is typed
        // around MediaItem) — same cursor-in-ProfileTabState mechanism,
        // just its own fetch.
        if (cur.selectedTab == ProfileTab.MUSIC_HISTORY) loadMoreMusicHistory(cur.author.did, state.cursor)
        else loadProfileTab(cur.selectedTab, reset = false)
    }

    /** Item 7: Music History's own "load the next chunk" — see the doc
     *  comment on the initial-page probe in openProfile() for why
     *  [offsetStr] (stashed in ProfileTabState.cursor, same field every
     *  other paged tab uses for its own cursor) is really just the next
     *  offset rather than an opaque server-issued cursor. */
    private fun loadMoreMusicHistory(did: String, offsetStr: String?) {
        val offset = offsetStr?.toIntOrNull() ?: return
        val cur = _profileOverlay.value?.takeIf { it.author.did == did } ?: return
        val existing = cur.tabStates[ProfileTab.MUSIC_HISTORY] ?: return
        if (existing.loading) return
        _profileOverlay.value = cur.copy(tabStates = cur.tabStates + (ProfileTab.MUSIC_HISTORY to existing.copy(loading = true)))
        viewModelScope.launch(ioDispatcher) {
            val page = rockskyRepo.getScrobbles(did, limit = MUSIC_HISTORY_PAGE_SIZE, offset = offset).getOrNull()
            val cur2 = _profileOverlay.value?.takeIf { it.author.did == did } ?: return@launch
            val existing2 = cur2.tabStates[ProfileTab.MUSIC_HISTORY] ?: return@launch
            if (page == null) {
                // A failed page: stop loading, but keep the same cursor so
                // the next scroll-triggered attempt just retries it rather
                // than silently giving up on the rest of the history.
                _profileOverlay.value = cur2.copy(tabStates = cur2.tabStates + (ProfileTab.MUSIC_HISTORY to existing2.copy(loading = false)))
                return@launch
            }
            val nextCursor = if (page.size < MUSIC_HISTORY_PAGE_SIZE) null else (offset + MUSIC_HISTORY_PAGE_SIZE).toString()
            _profileOverlay.value = cur2.copy(
                tabStates = cur2.tabStates + (ProfileTab.MUSIC_HISTORY to existing2.copy(
                    musicHistory = existing2.musicHistory + page, cursor = nextCursor, loading = false, loaded = true
                ))
            )
        }
    }

    // ── Profile post index (for Sort) ──────────────────────────────────
    // Bluesky can only list an account's posts newest-first, so to sort by
    // likes etc. Stellar keeps its own list of every post's numbers — the
    // index — built by reading the account 100 posts at a time:
    //  • It's started the first time a profile is sorted, and saved to app
    //    storage (ProfileSortStore) as it goes.
    //  • Closing the profile stops the read; what's read is kept, and the
    //    next open carries on from where it stopped until the whole account
    //    has been read once.
    //  • Each later open (once a session) quietly reads just the posts made
    //    since — usually one request — so sorting is instant.
    //  • Posts that load anywhere on that profile bring live numbers, which
    //    replace the saved ones. Nothing is ever re-read on a timer.
    //  • Refresh on a sorted profile rebuilds its index from scratch.
    private class ProfileIndex(
        val entries: ArrayList<ProfileEntry>,
        var complete: Boolean,
        var cursor: String?,
        /** The posts made since the last time have been read this session. */
        var caughtUp: Boolean = false
    )
    private val profileIndexes = LinkedHashMap<String, ProfileIndex>()  // the 6 most recent, in memory
    // (Saving uses a coroutine Mutex, not a lock: on iOS every
    // synchronizedCompat shares one app-wide lock, which must never be held
    // across file reads or writes.)
    private val profileIndexSaveMutex = kotlinx.coroutines.sync.Mutex()
    private var profileIndexJob: Job? = null
    private var profileIndexJobDid: String? = null

    /** [did]'s index from memory, or from storage; null if never started. */
    private fun profileIndexFor(did: String): ProfileIndex? {
        com.mediaviewer.platform.synchronizedCompat(profileIndexes) { profileIndexes[did] }?.let { return it }
        val stored = com.mediaviewer.util.ProfileSortStore.load(platform.context, did) ?: return null
        val idx = ProfileIndex(ArrayList(stored.entries), stored.complete, stored.cursor)
        rememberProfileIndex(did, idx)
        return idx
    }

    private fun rememberProfileIndex(did: String, idx: ProfileIndex) {
        com.mediaviewer.platform.synchronizedCompat(profileIndexes) {
            profileIndexes.remove(did)
            profileIndexes[did] = idx
            while (profileIndexes.size > 6) profileIndexes.remove(profileIndexes.keys.first())
        }
    }

    private suspend fun saveProfileIndex(did: String, idx: ProfileIndex) {
        val (list, complete, cursor) = com.mediaviewer.platform.synchronizedCompat(idx) { Triple(idx.entries.toList(), idx.complete, idx.cursor) }
        profileIndexSaveMutex.withLock {
            com.mediaviewer.util.ProfileSortStore.save(platform.context, did, list, complete, cursor)
        }
    }

    /**
     * Brings [did]'s index up to date in the background: the posts made
     * since last time (once a session), then the rest of the first full
     * read if it isn't finished. Does nothing for an account that's never
     * been sorted, unless [start]. Only one account is indexed at a time;
     * a different one stops the last (keeping what it read).
     */
    private fun runProfileIndex(did: String, start: Boolean): Job? {
        // (Read from storage before taking the lock.)
        val loaded = profileIndexFor(did)
        return com.mediaviewer.platform.synchronizedCompat(profileIndexes) { startProfileIndexLocked(did, start, loaded) }
    }

    private fun startProfileIndexLocked(did: String, start: Boolean, loaded: ProfileIndex?): Job? {
        if (profileIndexJobDid == did && profileIndexJob?.isActive == true) return profileIndexJob
        profileIndexJob?.cancel()
        profileIndexJob = null
        profileIndexJobDid = null
        val idx = profileIndexes[did] ?: loaded ?: if (start) ProfileIndex(ArrayList(), false, null).also { rememberProfileIndex(did, it) } else null
        if (idx == null) return null
        if (idx.entries.isEmpty()) idx.caughtUp = true // a read from the top gets the newest anyway
        if (idx.complete && idx.caughtUp) return null
        profileIndexJobDid = did
        val job = viewModelScope.launch(ioDispatcher) {
            fun showProgress() {
                val o = _profileOverlay.value ?: return
                if (o.author.did == did && o.postSort.isIndexSort() && o.sortProgress != null) {
                    _profileOverlay.value = o.copy(sortProgress = com.mediaviewer.platform.synchronizedCompat(idx) { idx.entries.size })
                }
            }
            try {
                // 1. Posts made since last time.
                if (!idx.caughtUp) {
                    val known = com.mediaviewer.platform.synchronizedCompat(idx) { idx.entries.mapTo(HashSet()) { it.uri } }
                    val fresh = ArrayList<ProfileEntry>()
                    var cursor: String? = null
                    var reached = false
                    for (pageNo in 0 until 50) {
                        if (pageNo > 0) delay(250)
                        val (posts, next) = bskyRepo.getOwnPostEntriesPage(bskyToken, did, cursor) ?: break
                        val newOnes = posts.takeWhile { it.uri !in known }
                        fresh += newOnes
                        if (newOnes.size < posts.size || next == null) { reached = true; break }
                        cursor = next
                    }
                    if (reached) {
                        com.mediaviewer.platform.synchronizedCompat(idx) {
                            idx.entries.addAll(0, fresh)
                            idx.caughtUp = true
                        }
                        if (fresh.isNotEmpty()) saveProfileIndex(did, idx)
                    }
                }
                // 2. The rest of the full read, from where it stopped.
                if (!idx.complete) {
                    val seen = com.mediaviewer.platform.synchronizedCompat(idx) { idx.entries.mapTo(HashSet()) { it.uri } }
                    var sinceSave = 0
                    while (!idx.complete) {
                        val (posts, next) = bskyRepo.getOwnPostEntriesPage(bskyToken, did, idx.cursor) ?: break
                        com.mediaviewer.platform.synchronizedCompat(idx) {
                            posts.forEach { if (seen.add(it.uri)) idx.entries.add(it) }
                            idx.cursor = next
                            if (next == null) idx.complete = true
                        }
                        showProgress()
                        if (++sinceSave >= 5) { saveProfileIndex(did, idx); sinceSave = 0 }
                        if (!idx.complete) delay(250)
                    }
                }
            } finally {
                // Closed part way, or done: keep what was read.
                withContext(kotlinx.coroutines.NonCancellable) { saveProfileIndex(did, idx) }
            }
        }
        profileIndexJob = job
        return job
    }

    /** Refresh on a sorted profile: its index is rebuilt from scratch. */
    private fun resetProfileIndex(did: String) {
        com.mediaviewer.platform.synchronizedCompat(profileIndexes) {
            if (profileIndexJobDid == did) { profileIndexJob?.cancel(); profileIndexJob = null; profileIndexJobDid = null }
            val fresh = ProfileIndex(ArrayList(), false, null, caughtUp = true)
            rememberProfileIndex(did, fresh)
        }
    }

    /** Posts of [did]'s that were just loaded (any way) carry live numbers:
     *  they replace the indexed ones. Does nothing if that account has no
     *  index. */
    private suspend fun writeBackProfileNumbers(did: String, loaded: List<MediaItem>) {
        val idx = profileIndexFor(did) ?: return
        val now = com.mediaviewer.platform.currentTimeMillis()
        val live = loaded.distinctBy { it.postUri }.associateBy { it.postUri }
        var changed = false
        com.mediaviewer.platform.synchronizedCompat(idx) {
            for (i in idx.entries.indices) {
                val e = idx.entries[i]
                val m = live[e.uri] ?: continue
                idx.entries[i] = e.withCounts(m.likeCount, m.repostCount, m.bookmarkCount, m.replyCount, now)
                changed = true
            }
        }
        if (changed) saveProfileIndex(did, idx)
    }

    init {
        // The index follows the profile that's open: opening one carries on
        // its index (if it has one); closing it — or opening another —
        // stops it, keeping what was read.
        viewModelScope.launch(ioDispatcher) {
            _profileOverlay.map { it?.author?.did }.distinctUntilChanged().collect { did ->
                if (did == null) {
                    com.mediaviewer.platform.synchronizedCompat(profileIndexes) {
                        profileIndexJob?.cancel(); profileIndexJob = null; profileIndexJobDid = null
                    }
                } else runProfileIndex(did, start = false)
            }
        }
    }

    private var profileSortKind = com.mediaviewer.ui.PostKindFilter.ALL
    private var profileSortedOrder: List<String> = emptyList()
    private var profileSortedShown = 0
    private val profileSortGen = com.mediaviewer.platform.AtomicInteger(0)
    private val PROFILE_SORT_PAGE = 30

    /** Profile › Sort. 4 (newest) is the normal, unsorted Posts tab. */
    fun setProfileSort(sort: Int) {
        val cur = _profileOverlay.value ?: return
        // (A new order is a new list: what was shown stays where it was
        // otherwise, so going back to Newest kept the posts in the order they
        // had been sorted in, and a sort that has to be worked out first
        // looked as if it hadn't been picked.)
        _profileOverlay.value = cur.copy(
            postSort = sort, selectedTab = ProfileTab.POSTS, sortProgress = null,
            tabStates = cur.tabStates + (ProfileTab.POSTS to ProfileTabState()),
            scrollIndex = 0, scrollOffset = 0
        )
        profileSortGen.incrementAndGet()
        loadProfileTab(ProfileTab.POSTS, reset = true)
    }

    /** The Posts tab's sub-tab (All / Images / videos / Text) changed: a
     *  sorted tab re-pages from that kind's own top posts. */
    private fun setProfileSortKind(kind: com.mediaviewer.ui.PostKindFilter) {
        if (kind == profileSortKind) return
        profileSortKind = kind
        val cur = _profileOverlay.value ?: return
        if (cur.postSort.isIndexSort()) loadSortedProfilePosts(reset = true)
    }

    private fun loadSortedProfilePosts(reset: Boolean) {
        val cur = _profileOverlay.value ?: return
        val did = cur.author.did
        val existing = cur.tabStates[ProfileTab.POSTS] ?: ProfileTabState()
        if (!reset && (existing.loading || existing.cursor == null)) return
        val gen = if (reset) profileSortGen.incrementAndGet() else profileSortGen.get()
        val sort = cur.postSort
        _profileOverlay.value = cur.copy(tabStates = cur.tabStates + (ProfileTab.POSTS to
            (if (reset) existing.copy(items = if (com.mediaviewer.util.UiToggles.v3Ui) existing.items else emptyList(), cursor = null) else existing).copy(loading = true)))
        viewModelScope.launch(ioDispatcher) {
            fun still() = gen == profileSortGen.get() && _profileOverlay.value?.author?.did == did
            if (reset) {
                // Index first (instant if it's already complete and caught
                // up; otherwise wait for it, showing how far it's got).
                val job = runProfileIndex(did, start = true)
                if (job != null) {
                    val have = profileIndexFor(did)?.let { com.mediaviewer.platform.synchronizedCompat(it) { it.entries.size } } ?: 0
                    _profileOverlay.value?.takeIf { it.author.did == did }?.let { _profileOverlay.value = it.copy(sortProgress = have) }
                    job.join()
                }
                if (!still()) return@launch
                val idx = profileIndexFor(did)
                val entries = idx?.let { com.mediaviewer.platform.synchronizedCompat(it) { it.entries.toList() } }
                if (entries.isNullOrEmpty()) {
                    _profileOverlay.value?.let { o ->
                        _profileOverlay.value = o.copy(sortProgress = null, tabStates = o.tabStates + (ProfileTab.POSTS to ProfileTabState(loaded = true)))
                    }
                    return@launch
                }
                profileSortKind = _profileOverlay.value?.postKindFilter ?: com.mediaviewer.ui.PostKindFilter.ALL
                val kind = profileSortKind
                val matching = entries.filter { kind.matchesBits(it.kinds) }
                profileSortedOrder = when (sort) {
                    0 -> matching.sortedByDescending { it.likes }
                    1 -> matching.sortedByDescending { it.reposts }
                    2 -> matching.sortedByDescending { it.saves }
                    3 -> matching.sortedByDescending { it.replies }
                    // Oldest first: the account's posts from the very first.
                    else -> matching.sortedBy { if (it.createdMs > 0) it.createdMs else Long.MAX_VALUE }
                }.map { it.uri }
                profileSortedShown = 0
            }
            val from = profileSortedShown
            val to = minOf(profileSortedOrder.size, from + PROFILE_SORT_PAGE)
            val page = profileSortedOrder.subList(from, to).toList()
            profileSortedShown = to
            val fetched = if (page.isEmpty()) emptyList() else bskyRepo.getPostsByUris(bskyToken, page).getOrDefault(emptyList())
            val rank = page.withIndex().associate { it.value to it.index }
            val items = filterHidden(fetched.filter { it.postUri in rank }.sortedBy { rank[it.postUri] ?: 0 })
            // The posts just loaded came with live numbers: keep them.
            if (fetched.isNotEmpty()) writeBackProfileNumbers(did, fetched)
            if (!still()) return@launch
            val o = _profileOverlay.value ?: return@launch
            val prev = if (reset) emptyList() else (o.tabStates[ProfileTab.POSTS]?.items ?: emptyList())
            // "more" while there's more of the order left; any non-null
            // cursor makes the list ask for the next page.
            val more = if (to < profileSortedOrder.size) "sorted:$to" else null
            _profileOverlay.value = o.copy(
                sortProgress = null,
                tabStates = o.tabStates + (ProfileTab.POSTS to ProfileTabState(items = prev + items, cursor = more, loading = false, loaded = true))
            )
        }
    }

    /** Posts that were [shown] at the top and aren't in what was just [read],
     *  though they're still there: that answer came from a server that's behind.
     *  Without this, opening a page could take its newest posts away. */
    private suspend fun stillNewest(shown: List<MediaItem>, read: List<MediaItem>, likes: Boolean = false): List<MediaItem> {
        if (shown.isEmpty() || read.isEmpty()) return emptyList()
        val there = read.mapTo(HashSet()) { it.id }
        // (Likes are in the order they were liked, which their posts don't say.)
        val ahead = if (likes) shown.takeWhile { it.id !in there }.takeIf { it.size < shown.size }.orEmpty().filter { it.isLiked }.take(25)
            else com.mediaviewer.util.FreshAnswer.ahead(shown, read)
        if (ahead.isEmpty()) return emptyList()
        // (Asked about one by one, each says whether it's gone. No answer: it stays.)
        val now = bskyRepo.getPostsByUris(bskyToken, ahead.map { it.postUri }.distinct(), orFail = true).getOrNull() ?: return ahead
        val by = now.associateBy { it.postUri }
        return ahead.filter { old -> by[old.postUri]?.let { !likes || it.isLiked } == true }
    }

    /** v3: what a page shows never goes away or moves for what's read anew:
     *  the posts already in [shown] stay where they are, only with their new
     *  numbers, and [read]'s others join them at the end. ([whole]: [read] is
     *  all there is, so what isn't in it is gone. [fromTop]: [read] is the
     *  first page; otherwise it's a page further down, which says nothing
     *  about what's above it.) */
    private fun joinedTo(shown: List<MediaItem>, read: List<MediaItem>, whole: Boolean, asked: Boolean = false, fromTop: Boolean = true): List<MediaItem> {
        // (Asked to refresh: what's new is what they want to see, on top.)
        if (asked) {
            val seen = read.mapTo(HashSet()) { it.id }
            val last = if (whole) shown.lastIndex else shown.indexOfLast { it.id in seen }
            return (read + if (last < 0) emptyList() else shown.drop(last + 1)).distinctBy { it.id }
        }
        val fresh = read.associateBy { it.id }
        val last = if (whole) shown.lastIndex else shown.indexOfLast { it.id in fresh }
        // (A page further down only covers from its first post on. What's
        // above that was never in it: taken for deleted, the newest posts all
        // went, whenever the list still held older ones from before and the
        // next page overlapped them.)
        val first = if (fromTop) 0 else shown.indexOfFirst { it.id in fresh }.coerceAtLeast(0)
        // (Older than one that was read, but not read itself: deleted.)
        val kept = shown.filterIndexed { i, item -> item.id in fresh || i > last || i < first }.map { fresh[it.id] ?: it }
        return (kept + read).distinctBy { it.id }
    }

    private fun loadProfileTab(tab: ProfileTab, reset: Boolean, preview: Boolean = false) {
        // Blogs/Reviews/Backlog/Vods are fully loaded up-front by the probes
        // in openProfile() — there's no separate paged fetch for them at
        // all. Music History *does* page (see loadMoreMusicHistory), just
        // never through this function — it fetches RockskyTrack, not
        // MediaItem, so loadMoreProfileTab() routes it there instead before
        // this is ever reached; this guard just keeps it out of here too.
        if (tab == ProfileTab.BLOGS || tab == ProfileTab.REVIEWS || tab == ProfileTab.BACKLOG || tab == ProfileTab.VODS || tab == ProfileTab.MUSIC_HISTORY) return
        // Lists/Feeds has its own loader (not MediaItem pages either).
        if (tab == ProfileTab.LISTS_FEEDS) { loadProfileLists(force = false); return }
        if (!preview && tab == ProfileTab.POSTS && (_profileOverlay.value?.postSort ?: 4).isIndexSort()) { loadSortedProfilePosts(reset); return }
        val cur = _profileOverlay.value ?: return
        val did = cur.author.did
        val existing = cur.tabStates[tab] ?: ProfileTabState()
        if (existing.loading) return
        val cursorToUse = if (reset) null else existing.cursor
        val sortAtStart = cur.postSort
        _profileOverlay.value = cur.copy(tabStates = cur.tabStates + (tab to existing.copy(loading = true)))

        viewModelScope.launch(ioDispatcher) {
            // Profile "Posts" tab redesign: POSTS used to be two separate
            // tabs (Media/Text Posts) each filtering the same underlying
            // feed down to only the type it cared about. Now that they're
            // one tab with a client-side sub-filter row (see
            // ProfileOverlay's PostKindFilter), the fetch keeps everything
            // unfiltered, exactly like Reposts/Likes already did.
            val me = _bskyDid.value.takeIf { it != did }
            suspend fun fetchPage(cursor: String?) = when (tab) {
                ProfileTab.POSTS   -> bskyRepo.getProfilePosts(bskyToken, did, cursor, if (preview && cursor == null) 10 else 50, me)
                // (Mostly other posts, that the reposts are picked out of.)
                ProfileTab.REPOSTS -> bskyRepo.getProfileReposts(bskyToken, did, cursor, 50, me)
                ProfileTab.LIKES   -> bskyRepo.getProfileLikes(bskyToken, _bskyDid.value, did, cursor, if (preview && cursor == null) 6 else 50)
                else -> error("unreachable")
            }
            fun filterForTab(fetched: List<MediaItem>): List<MediaItem> = filterHidden(fetched)

            var cursorNow = cursorToUse
            val accumulated = mutableListOf<MediaItem>()
            var authRetried = false
            var succeeded = false
            // Bug fix: Reposts and Likes both filter a raw underlying feed
            // page down to just the items that actually qualify — reposts
            // out of a mixed posts+reposts author feed, or hidden/blocked
            // authors stripped back out — client-side, *after* fetching it
            // (see getProfileReposts/getProfileLikes above). It's entirely
            // normal for one raw page of 50 to contain zero reposts if the
            // account mostly just posts, which used to mean this loop (with
            // maxAutoPages pinned at 1) returned an "empty but succeeded"
            // page: accumulated stayed empty, the cursor still advanced,
            // and nothing was appended for the grid to show — so scrolling
            // to the bottom of a Reposts/Likes tab that had gone quiet for
            // a stretch just silently stopped loading more instead of
            // paging through to the next repost. Letting this loop keep
            // pulling further raw pages (bounded, so an account with
            // literally zero reposts/likes ever doesn't spin forever)
            // until it actually finds something — or runs out of pages —
            // fixes that; POSTS essentially never needs more than the one
            // page this bumped-up cap still allows for it, since it's rare
            // for a raw page to contain zero own-posts.
            val maxAutoPages = 6
            var pagesFetched = 0
            // (v3: posts kept from before a page was read don't count, or
            // the page would seem to have ended with them.)
            val known = if (com.mediaviewer.util.UiToggles.v3Ui && !preview && !reset) existing.items.mapTo(HashSet()) { it.id } else emptySet()
            while (pagesFetched < maxAutoPages) {
                pagesFetched++
                var result = fetchPage(cursorNow)
                if (result.isFailure && !authRetried && isAuthError(result.exceptionOrNull()?.message)) {
                    authRetried = true
                    if (refreshBskyTokenIfPossible()) result = fetchPage(cursorNow)
                }
                val page = result.getOrNull() ?: break
                succeeded = true
                val (fetchedItems, cursor) = page
                accumulated += filterForTab(
                    if (tab == ProfileTab.POSTS && reset && pagesFetched == 1 && did == _bskyDid.value) com.mediaviewer.util.JustPosted.joined(did, fetchedItems) else fetchedItems
                )
                cursorNow = cursor
                if (cursor == null || (if (preview) accumulated.size >= com.mediaviewer.ui.STACKED else accumulated.any { it.id !in known })) break
            }

            if (com.mediaviewer.util.UiToggles.v3Ui && reset && succeeded) {
                // (Somebody else's likes come from their own server, which is never behind.)
                if (tab != ProfileTab.LIKES || did == _bskyDid.value) accumulated.addAll(0, stillNewest(existing.items, accumulated, likes = tab == ProfileTab.LIKES))
            }

            if (preview) {
                // (What the stack shows stays there until the new ones can.)
                if (existing.items.isNotEmpty()) com.mediaviewer.ui.loadPictures(platform.context.coilContext, accumulated.take(com.mediaviewer.ui.STACKED))
                // (On the main thread, as several stacks are read at once.)
                withContext(Dispatchers.Main) {
                    val now = _profileOverlay.value?.takeIf { it.author.did == did } ?: return@withContext
                    val had = now.tabStates[tab]?.items.orEmpty()
                    // What's already there from last time stays under the new
                    // ones (they'd be gone for a moment, and back with the
                    // whole page), and an open stack waits for that page.
                    val reached = accumulated.lastOrNull()?.let { last -> had.indexOfFirst { it.id == last.id } } ?: -1
                    val items = when {
                        !succeeded || (now.stackOpen && now.selectedTab == tab && had.isNotEmpty()) -> had
                        reached >= 0 -> (accumulated + had.drop(reached + 1)).distinctBy { it.id }
                        else -> accumulated.toList()
                    }
                    val updated = now.copy(tabStates = now.tabStates + (tab to ProfileTabState(preview = true, items = items, loaded = true, fromCache = true)))
                    _profileOverlay.value = updated
                    if (succeeded) persistProfileTabCache(updated)
                    // (Opened while this was still being read.)
                    if (updated.stackOpen && updated.selectedTab == tab) loadProfileTab(tab, reset = true)
                }
                return@launch
            }
            val cur2 = _profileOverlay.value?.takeIf { it.author.did == did } ?: return@launch
            // (Sorted some other way since: these are for an order that's gone.)
            if (tab == ProfileTab.POSTS && cur2.postSort != sortAtStart) return@launch
            if (succeeded) {
                val shown = cur2.tabStates[tab]?.items ?: emptyList()
                val prevItems = if (reset) emptyList() else shown
                val updated = cur2.copy(
                    tabStates = cur2.tabStates + (tab to ProfileTabState(
                        // (What's there only from the copy kept from last time isn't a page
                        // anyone has looked at yet: the first page read replaces it, newest
                        // on top. Joined to it as to a page being read, the new posts went
                        // under all of the old, till a refresh.)
                        items = if (com.mediaviewer.util.UiToggles.v3Ui) joinedTo(shown, accumulated, whole = reset && cursorNow == null, asked = reset && (cur2.refreshing || cur2.tabStates[tab]?.fromCache == true), fromTop = reset) else (prevItems + accumulated).distinctBy { it.id },
                        cursor = cursorNow, loading = false, loaded = true
                    ))
                )
                // Browsing their posts normally keeps a saved sort list's
                // numbers current too — no extra requests.
                if (tab == ProfileTab.POSTS && accumulated.isNotEmpty()) writeBackProfileNumbers(did, accumulated)
                _profileOverlay.value = updated
                // Feature request #4: keep the on-disk cache in step with
                // Posts/Reposts/Likes too, not just Blogs/Reviews/Backlog/
                // Vods — only worth writing on a `reset` load (a fresh
                // first page, or a tab switch) rather than on every
                // load-more page, since the cache only ever keeps a
                // trimmed first batch anyway (see PROFILE_TAB_CACHE_ITEM_LIMIT).
                if (reset) persistProfileTabCache(updated)
            } else {
                _profileOverlay.value = cur2.copy(tabStates = cur2.tabStates + (tab to existing.copy(loading = false, loaded = true)))
            }
        }
    }

    /** Tapping a tile in one of the profile's post grids pushes that tab's
     *  items into the main pager (same save/restore mechanism as [showAuthorFeed])
     *  so the post opens full-screen with normal swipe/like/comment behavior,
     *  and dismisses the Profile Overlay. */
    /** Bug fix (see ProfileOverlayState.scrollIndex/scrollOffset doc comment
     *  above): called by ProfileOverlay right before it's about to be hidden
     *  (tapping a post, or pinching out to one) so the exact scroll position
     *  is captured from a source of truth outside Compose's own LazyListState,
     *  to be force-restored when the profile is revealed again. */
    fun saveProfileScrollPosition(index: Int, offset: Int) {
        val cur = _profileOverlay.value ?: return
        _profileOverlay.value = cur.copy(scrollIndex = index, scrollOffset = offset)
    }

    // Bug fix (per feedback): this used to always take an index into the
    // *entire* tab's unfiltered item list (cur.tabStates[...].items), no
    // matter which sub-filter — Images, Horizontal Videos, Reposts'
    // MediaKindFilter, etc. — was actually on screen. So tapping into, say,
    // the Vertical Videos sub-tab and swiping through the resulting pager
    // would eventually swipe onto images, text posts, and horizontal videos
    // that sub-tab never showed. Now the caller passes the exact list
    // currently rendered on screen (already filtered to that sub-tab) plus
    // the index within *that* list, so the pager can never contain more
    // than what the grid the user tapped from was actually showing.
    fun openPostFromProfileTab(items: List<MediaItem>, index: Int) {
        val item = items.getOrNull(index) ?: return
        com.mediaviewer.ui.StackFlight.openPost(item.id) { showProfilePost(items, index) }
    }

    private fun showProfilePost(items: List<MediaItem>, index: Int) {
        val cur = _profileOverlay.value ?: return
        if (index !in items.indices) return
        // What the profile was opened over (the Hub, say): where swiping
        // back to the profile and then leaving it should end up.
        if (_screenState.value != ScreenState.FEED || screenUnderProfilePost == null) screenUnderProfilePost = _screenState.value
        if (_authorFeedState.value == null) {
            _authorFeedState.value = AuthorFeedSavedState(
                author       = cur.author,
                items        = _mediaItems.value,
                currentIndex = _currentIndex.value,
                cursor       = feedCursor,
                feedUri      = _selectedFeedUri.value
            )
        } else {
            // Already showing another profile's (or list's) posts: keep the
            // original feed saved, but the Feeds row bubble must show THIS
            // profile's name and avatar — it used to keep the first one's.
            _authorFeedState.value = _authorFeedState.value!!.copy(author = cur.author)
        }
        leaveFeedPages()
        feedCursor = null
        activeFeedMode = ActiveFeedMode.AUTHOR
        activeFeedActorDid = cur.author.did
        _mediaItems.value = withProfileFollow(cur.author, filterHidden(items))
        _currentIndex.value = index
        // This is a context jump into an unrelated list (the profile's tab
        // items), not a swipe within the feed the user was already on — the
        // stale navDirection from whatever they last swiped was driving an
        // unwanted slide/"scroll" transition on the post that just appeared.
        _navDirection.value = 0
        _screenState.value = ScreenState.FEED
        // Pinch navigation: hide the profile instead of destroying it, so its
        // scroll position/tab/loaded content survive. Pinching in from this
        // post (see pinchInFromPost()) brings it right back exactly as it was.
        _profileOverlay.value = cur.copy(hidden = true)
        // More of that tab (just the sub-tab's kind of post) as it loads.
        val tab = cur.selectedTab
        val kind = cur.postKindFilter
        val did = cur.author.did
        followPagerSource(PagerSource.PROFILE_TAB,
            _profileOverlay.map { o -> if (o?.author?.did == did) o.tabStates[tab]?.items.orEmpty() else emptyList() }.distinctUntilChanged()
        ) { fresh -> withProfileFollow(_profileOverlay.value?.author ?: cur.author, filterHidden(fresh.filter { kind.matches(it) })) }
    }

    /** The profile's own posts wear whether you follow it now (followed or
     *  unfollowed from the profile after its posts were loaded), so the
     *  post's Follow button says Following straight away. */
    private fun withProfileFollow(author: AuthorInfo, items: List<MediaItem>): List<MediaItem> = items.map {
        if (it.author.did == author.did && (it.author.isFollowing != author.isFollowing || it.author.followingUri != author.followingUri || it.author.followedBy != author.followedBy))
            it.copy(author = it.author.copy(isFollowing = author.isFollowing, followingUri = author.followingUri, followedBy = author.followedBy))
        else it
    }

    /** Pinch-in on a post: if it was reached by tapping a grid item inside a
     *  still-alive (hidden) profile, bring that profile back exactly as it
     *  was left instead of falling through to the generic grid. Item 4:
     *  same check for a hidden search overlay now too — checked after
     *  profile so a post reached via a profile that was itself opened from
     *  within search still restores the (closer, more specific) profile
     *  first; pinching a second time from the grid would fall through to
     *  the search restore in that nested case. */
    /** Hub → "Return to Profile": back to the profile picked in the feed
     *  selector — un-hiding it if it's still open behind the feed, or
     *  opening it again if it was closed. */
    fun returnToProfile() {
        val author = _authorFeedState.value?.author ?: return
        val overlay = _profileOverlay.value
        if (overlay != null && overlay.author.did == author.did) {
            if (overlay.hidden) _profileOverlay.value = overlay.copy(hidden = false)
        } else {
            openProfile(author)
        }
    }

    fun pinchInFromPost() = leavePost { backFromPost() }

    /** v3: [go] leaves the post on screen for the grid it was opened from,
     *  which it moves back into. */
    private fun leavePost(go: () -> Unit) {
        val id = _mediaItems.value.getOrNull(_currentIndex.value)?.id
        if (id == null) go() else com.mediaviewer.ui.StackFlight.closePost(id, go)
    }

    /** Search, as it was left for a post: at the one that's open now. */
    private fun searchAgain() {
        val source = currentPagerSource()
        com.mediaviewer.ui.SearchReturn.from =
            if (source == PagerSource.TAGGED || source == PagerSource.SEARCH_E621 || source == PagerSource.SEARCH_POSTS) _mediaItems.value.getOrNull(_currentIndex.value)?.id else null
        _searchHiddenBehindPost.value = false
        _searchOpen.value = true
    }

    private fun backFromPost() {
        // A feed opened from a profile: pinching in on a post goes to that
        // feed's Explore grid (pinching in again there returns to the profile).
        if (isProfileFeedActive()) { _screenState.value = ScreenState.GRID; return }
        val overlay = _profileOverlay.value
        if (overlay != null && overlay.hidden) {
            _profileOverlay.value = overlay.copy(hidden = false)
            // (Leaving the profile then goes back to where it was opened from.)
            val under = screenUnderProfilePost
            screenUnderProfilePost = null
            if (under != null && under != ScreenState.FEED && under != ScreenState.COMMENTS) { _navDirection.value = 0; _screenState.value = under }
        } else if (_searchHiddenBehindPost.value) {
            searchAgain()
        } else {
            _screenState.value = ScreenState.GRID
        }
    }

    /** Pinch-out on a profile: the mirror of pinchInFromPost() above — only
     *  meaningful when this profile is the one currently hidden behind the
     *  post pager (i.e. it's exactly the profile openPostFromProfileTab()
     *  hid), so hiding it again reveals that same post right where it was.
     *  A profile opened by any other route (tapping an avatar, opening your
     *  own profile from Settings, etc.) has no post to pinch back out to. */
    fun pinchOutFromProfile() {
        val overlay = _profileOverlay.value ?: return
        if (overlay.hidden) return
        if (activeFeedMode == ActiveFeedMode.AUTHOR && activeFeedActorDid == overlay.author.did) {
            // (The profile was opened over the Hub, say: the post is in the
            // Timeline, so that's what comes back, and the Hub is remembered.)
            if (_screenState.value != ScreenState.FEED && _screenState.value != ScreenState.COMMENTS) {
                screenUnderProfilePost = _screenState.value
                _navDirection.value = 0
                _screenState.value = ScreenState.FEED
            }
            _profileOverlay.value = overlay.copy(hidden = true)
        }
    }

    fun openProfileBlog(blog: LeafletBlog) { _profileOverlay.value = _profileOverlay.value?.copy(openBlog = blog) }

    /** Builds the [TitleSearchResult] shape TitleDetailOverlay renders
     *  straight out of a review's own carried title fields — used whenever
     *  a title page is opened *from* a review (see openMutualReview/
     *  openProfileReview below) rather than from a Backlog card. Reviews
     *  carry the same confirmed real lexicon fields Backlog items do
     *  (releaseDate/genres/mainCredit/mainCreditRole/identifiers.imdbId —
     *  see PopfeedReview's own doc comment), so this is exactly the same
     *  synchronous, no-network-round-trip mapping openProfileTitle already
     *  does for Backlog items. */
    /** Patches a Wikipedia lookup into an open title page: the synopsis
     *  (with its article link for attribution) and, when the Popfeed record
     *  has no cover of its own, Wikipedia's lead image as the fallback. */
    private fun TitleSearchResult.withWikipedia(info: WikipediaRepository.WikiTitleInfo): TitleSearchResult {
        val hasOwnCover = com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(posterUrl) ||
            com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(backdropUrl)
        val cover = if (hasOwnCover) null else info.imageUrl
        return copy(
            overview = info.extract ?: overview,
            wikipediaArticleUrl = if (info.extract != null || cover != null) info.pageUrl else wikipediaArticleUrl,
            wikipediaCoverUrl = cover,
            wikipediaCoverWide = info.imageIsWide
        )
    }

    private fun titleFromReview(review: PopfeedReview): TitleSearchResult = TitleSearchResult(
        id = review.imdbId?.let { "imdb:$it" } ?: review.uri,
        title = review.mediaTitle, posterUrl = review.mediaImageUrl, backdropUrl = review.mediaBackdropUrl,
        releaseDate = review.releaseDate, creator = review.mainCredit, creatorRole = review.mainCreditRole,
        genres = review.genres, mediaCategory = review.mediaCategory,
        identifiersJson = review.identifiersJson
    ).let { title ->
        // (Wikipedia's cover at once, if its card had looked it up already.)
        val cover = WikipediaRepository.cachedCover(
            WikipediaRepository.coverKey(review.mediaTitle, review.mediaCategory, review.identifiersJson, review.releaseDate, review.imdbId)
        )?.getOrNull()
        if (cover == null) title else title.copy(wikipediaCoverUrl = cover.url, wikipediaCoverWide = cover.isWide)
    }

    /** Same "patch in a Wikipedia synopsis a moment after the page opens"
     *  step openProfileTitle does for Backlog cards, reused for the
     *  review-opened path below (openMutualReview/openProfileReview) — see
     *  that function's own doc comment for the full reasoning (no synopsis
     *  field on Popfeed's lexicon at all, Wikipedia is the one open,
     *  key-free source that has one). Also carries through the resolved
     *  Wikipedia article's own title/URL, needed for the CC BY-SA
     *  attribution TitleDetailOverlay's description bubble shows underneath
     *  the extract (see WikipediaRepository's class doc comment). */
    private fun fetchTitleOverviewFor(review: PopfeedReview) {
        viewModelScope.launch(ioDispatcher) {
            val result = runCatching {
                WikipediaRepository.lookup(
                    review.mediaTitle, review.mediaCategory, review.identifiersJson, review.releaseDate,
                    creator = review.mainCredit, imdbId = review.imdbId
                )
            }.getOrNull() ?: return@launch
            val cur = _profileOverlay.value ?: return@launch
            val open = cur.openTitle ?: return@launch
            if (open.title == review.mediaTitle) {
                _profileOverlay.value = cur.copy(openTitle = open.withWikipedia(result))
            }
        }
    }

    /** Feature (this session): the Hub's Mutual Reviews cards call this
     *  directly instead of onOpenProfile — opens the review's author's
     *  profile (Reviews tab), with that title's own full page open on top
     *  and this specific review pre-selected in its Summary/Reviews tab
     *  strip (item 12 — "tapping a user's review should open this title
     *  page with their specific review auto selected"), rather than the
     *  old standalone ReviewDetailOverlay popup. */
    fun openMutualReview(fr: FriendPopfeedReview) {
        openProfile(fr.author, initialTab = ProfileTab.REVIEWS, title = titleFromReview(fr.review), preselectedReview = fr)
        _profileOverlay.value = _profileOverlay.value?.copy(standaloneDetail = true)
        fetchTitleOverviewFor(fr.review)
    }

    /** Hub Blogs section equivalent of [openMutualReview] above. */
    fun openMutualBlog(fb: FriendLeafletBlog) {
        openProfile(fb.author, initialTab = ProfileTab.BLOGS, blog = fb.blog)
        _profileOverlay.value = _profileOverlay.value?.copy(standaloneDetail = true)
    }
    fun closeProfileBlog() {
        val cur = _profileOverlay.value ?: return
        if (cur.standaloneDetail) closeStandaloneDetail() else _profileOverlay.value = cur.copy(openBlog = null)
    }

    /** A Hub title/blog closes straight back to where it was opened from. */
    private fun closeStandaloneDetail() {
        val cur = _profileOverlay.value ?: return
        _profileOverlay.value = cur.copy(openBlog = null, openReview = null, openTitle = null, openTitlePreselectedReview = null, openTitleReviews = emptyList(), standaloneDetail = false)
        closeProfile()
    }

    /** Profile Reviews tab equivalent of [openMutualReview] — the profile
     *  overlay is already open here (we're tapping a row on it), so this
     *  just layers the title page on top of the *current* state instead of
     *  pushing a whole new profile stack entry. */
    fun openProfileReview(review: PopfeedReview) {
        val cur = _profileOverlay.value ?: return
        _profileOverlay.value = cur.copy(openTitle = titleFromReview(review), openTitlePreselectedReview = FriendPopfeedReview(cur.author, review))
        fetchTitleOverviewFor(review)
    }
    /** [found] the way a review of it says what it's of. */
    private fun reviewOf(found: com.mediaviewer.network.AppView.Title) = PopfeedReview(
        uri = "title:${found.id}", mediaTitle = found.title, mediaImageUrl = found.coverUrl, mediaCategory = found.kind, imdbId = found.ids["imdbId"],
        releaseDate = found.year?.toString().orEmpty(),
        identifiersJson = com.mediaviewer.json.StellarJson.default.encodeToString<Map<String, String>>(found.ids)
    )

    /** v3: a title found by Search opens on its own page. */
    fun openSearchedTitle(found: com.mediaviewer.network.AppView.Title) {
        val review = reviewOf(found)
        openProfile(AuthorInfo(did = _bskyDid.value), initialTab = ProfileTab.REVIEWS, title = titleFromReview(review))
        _profileOverlay.value = _profileOverlay.value?.copy(standaloneDetail = true)
        fetchTitleOverviewFor(review)
    }

    /** v3: whenever a title's page opens, everyone's reviews of it follow. */
    private fun readTitleReviews() = viewModelScope.launch(ioDispatcher) {
        _profileOverlay.map { it?.openTitle }.distinctUntilChanged { a, b -> a?.id == b?.id && a?.title == b?.title }.collectLatest { title ->
            // (Those of the title before this one.)
            _profileOverlay.value?.let { if (it.openTitleReviews.isNotEmpty()) _profileOverlay.value = it.copy(openTitleReviews = emptyList()) }
            if (title == null || !com.mediaviewer.util.UiToggles.v3Ui) return@collectLatest
            val answer = runCatching {
                appView.reviews(title.mediaCategory, title.identifiersJson, title.title, title.releaseDate.take(4).ifBlank { null }).body()
            }.getOrNull() ?: return@collectLatest
            // A title found by Search knows only its name, year and kind: what
            // else it is (the whole date, who made it, its network, its genres)
            // is in its reviews' records, so it's read off the first that has it.
            if (title.genres.isEmpty() && title.creator == null && bskyToken.isNotBlank()) launch {
                for (r in answer.reviews.take(3)) {
                    val full = bskyRepo.getReviewByUri(bskyToken, r.did, r.uri) ?: continue
                    if (full.genres.isEmpty() && full.mainCredit.isNullOrBlank() && full.releaseDate.length <= 4) continue
                    val now = _profileOverlay.value ?: return@launch
                    val open = now.openTitle?.takeIf { it.id == title.id } ?: return@launch
                    _profileOverlay.value = now.copy(openTitle = open.copy(
                        releaseDate = full.releaseDate.takeIf { it.length > open.releaseDate.length } ?: open.releaseDate,
                        creator = open.creator ?: full.mainCredit, creatorRole = open.creatorRole ?: full.mainCreditRole,
                        genres = open.genres.ifEmpty { full.genres },
                        backdropUrl = open.backdropUrl ?: full.mediaBackdropUrl
                    ))
                    break
                }
            }
            val people = bskyRepo.getAuthorInfos(bskyToken, answer.reviews.map { it.did })
            val me = _bskyDid.value
            var mutuals = _dmConversations.value.filter { it.isMutual }.mapTo(HashSet()) { it.member.did }
            if (mutuals.isEmpty() && bskyToken.isNotBlank() && me.isNotBlank()) {
                mutuals = bskyRepo.getMutuals(bskyToken, me).getOrDefault(emptyList()).mapTo(HashSet()) { it.did }
            }
            val reviews = answer.reviews.mapNotNull { r ->
                // (Someone who can't be looked up is gone, or was taken down.)
                val raw = people[r.did] ?: return@mapNotNull null
                if (com.mediaviewer.util.BlockedAccounts.isHidden(r.did)) return@mapNotNull null
                val author = if (raw.did in mutuals) raw.copy(isFollowing = true, followedBy = true) else raw
                FriendPopfeedReview(author, PopfeedReview(
                    uri = r.uri, mediaTitle = title.title, ratingOutOf5 = (r.rating ?: 0f) / 2f, reviewText = r.text.orEmpty(),
                    createdAt = com.mediaviewer.util.isoStringOf(r.at * 1000), mediaCategory = title.mediaCategory, identifiersJson = title.identifiersJson
                ))
            }
            val friendsOfFriends = HashSet<String>()
            fun show(list: List<FriendPopfeedReview>) {
                val now = _profileOverlay.value ?: return
                if (now.openTitle?.id == title.id) {
                    _profileOverlay.value = now.copy(
                        openTitleReviews = com.mediaviewer.util.TitleReviewOrder.sorted(list, me, mutuals, friendsOfFriends)
                    )
                }
            }
            show(reviews)
            // Friends of friends: asked of Bluesky, a few at a time, then the list is sorted again.
            val pending = reviews.map { it.author.did }.distinct().filter { did ->
                did != me && did !in mutuals && reviews.none { it.author.did == did && it.author.isMutual }
            }
            if (pending.isEmpty() || bskyToken.isBlank()) return@collectLatest
            val fofLock = Mutex()
            coroutineScope {
                pending.map { did ->
                    async {
                        if (!bskyRepo.isFriendOfFriend(bskyToken, did, mutuals)) return@async
                        fofLock.withLock {
                            friendsOfFriends += did
                            show(reviews)
                        }
                    }
                }.awaitAll()
            }
        }
    }

    fun closeProfileReview() { _profileOverlay.value = _profileOverlay.value?.copy(openReview = null) }

    // ── Title page: Reviews tab social actions (item 12) ────────────────────
    // Keyed by review URI rather than nested in ProfileOverlayState since
    // TitleDetailOverlay renders a whole scrollable strip of *other people's*
    // reviews at once (see the Summary/Reviews tab strip), each of which can
    // independently be liked/commented on — a flat map avoids needing a
    // parallel per-review slot inside ProfileOverlayState for every one of
    // them.
    data class ReviewSocialState(val loading: Boolean = false, val likeCount: Int = 0, val likedByMe: Boolean = false, val comments: List<PopfeedCommentRecord> = emptyList())
    private val _reviewSocial = MutableStateFlow<Map<String, ReviewSocialState>>(emptyMap())
    val reviewSocial: StateFlow<Map<String, ReviewSocialState>> = _reviewSocial

    /** Loads (or reloads) the like/comment state for one review — called the
     *  moment a review's bubble becomes the selected tab on TitleDetailOverlay. */
    fun loadReviewSocial(review: PopfeedReview) {
        val did = _bskyDid.value
        if (did.isBlank()) return
        _reviewSocial.value = _reviewSocial.value + (review.uri to (_reviewSocial.value[review.uri] ?: ReviewSocialState()).copy(loading = true))
        viewModelScope.launch(ioDispatcher) {
            val subs = _subscribedReviewDids.value.toList()
            val likes = runCatching { bskyRepo.getPopfeedLikeSummary(did, review.uri, subs) }.getOrDefault(PopfeedLikeSummary(0, false))
            val comments = runCatching { bskyRepo.getPopfeedComments(bskyToken, did, review.uri, subs) }.getOrDefault(emptyList())
            _reviewSocial.value = _reviewSocial.value + (review.uri to ReviewSocialState(loading = false, likeCount = likes.count, likedByMe = likes.likedByMe, comments = comments))
        }
    }

    fun toggleReviewLike(review: PopfeedReview) {
        val did = _bskyDid.value
        if (did.isBlank()) return
        val cur = _reviewSocial.value[review.uri] ?: ReviewSocialState()
        val nowLiked = !cur.likedByMe
        // Optimistic update — feels instant, same pattern used for
        // Bluesky's own like button elsewhere in this app.
        _reviewSocial.value = _reviewSocial.value + (review.uri to cur.copy(likedByMe = nowLiked, likeCount = (cur.likeCount + if (nowLiked) 1 else -1).coerceAtLeast(0)))
        viewModelScope.launch(ioDispatcher) {
            val result = if (nowLiked) bskyRepo.likePopfeedReview(bskyToken, did, review.uri)
                         else bskyRepo.unlikePopfeedReview(bskyToken, did, review.uri).map { review.uri }
            if (result.isFailure) {
                // Roll back on failure.
                _reviewSocial.value = _reviewSocial.value + (review.uri to cur)
            }
        }
    }

    fun postReviewComment(review: PopfeedReview, text: String) {
        val did = _bskyDid.value
        if (did.isBlank() || text.isBlank()) return
        viewModelScope.launch(ioDispatcher) {
            if (stoppedFrom(com.mediaviewer.util.ModLimit.COMMENTING)) return@launch
            bskyRepo.postPopfeedComment(bskyToken, did, review.uri, text).onSuccess {
                loadReviewSocial(review)
            }
        }
    }

    /** Item 9: deletes the current account's own review outright — the
     *  "Delete" segment on TitleDetailOverlay's LikeReviewCommentBar, only
     *  ever shown when the signed-in account is that review's own author
     *  (see ProfileOverlay's own selfDid check), so there's nothing to
     *  re-verify here. Drops it from the local friends/reviews cache right
     *  away so it disappears from every tab strip/list already showing it,
     *  and clears it as the title page's preselected review if that's the
     *  one being deleted, before firing the actual delete off. */
    fun deleteReview(review: PopfeedReview) {
        val did = _bskyDid.value
        if (did.isBlank()) return
        _friendsReviews.value = _friendsReviews.value.filterNot { it.review.uri == review.uri }
        _profileOverlay.value = _profileOverlay.value?.let { cur ->
            if (cur.openTitlePreselectedReview?.review?.uri == review.uri) cur.copy(openTitlePreselectedReview = null) else cur
        }
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.deleteReview(bskyToken, did, review.uri)
        }
    }

    /** Backlog cards' "full info menu" (Titles feature) — per feedback,
     *  this was meant to cover *every* title card, not just Search's
     *  Titles tab. Converts the tapped [PopfeedBacklogItem] into the same
     *  [TitleSearchResult] shape TitleDetailOverlay already renders.
     *
     *  Title/poster/backdrop/releaseDate/genres/mainCredit all come straight
     *  off the record now (confirmed real Popfeed lexicon fields — see
     *  BlueskyRepository.getPopfeedBacklog), so those show up immediately,
     *  synchronously, no network round trip needed. `overview` is the one
     *  field with no Popfeed source at all (their lexicon has no synopsis
     *  field, confirmed) — it starts null (TitleDetailOverlay shows its
     *  loading/placeholder state) and is patched in a moment later via
     *  [WikipediaRepository], the one open, key-free description source
     *  that exists. `tagline` still has nowhere to come from and stays null.
     *
     *  The `cur.openTitle?.id == item.uri` check below guards against a
     *  slow Wikipedia lookup finishing after the person has already closed
     *  this card or opened a different one — without it, a late response
     *  could overwrite whatever's open by then with the wrong movie's
     *  description. */
    fun openProfileTitle(item: PopfeedBacklogItem) {
        _profileOverlay.value = _profileOverlay.value?.copy(
            openTitle = TitleSearchResult(
                id = item.uri, title = item.title, posterUrl = item.imageUrl,
                backdropUrl = item.mediaBackdropUrl, mediaCategory = item.mediaCategory,
                releaseDate = item.releaseDate, creator = item.mainCredit,
                creatorRole = item.mainCreditRole, genres = item.genres,
                identifiersJson = item.identifiersJson ?: item.imdbId?.let { """{"imdbId":"$it"}""" }
            )
        )
        viewModelScope.launch(ioDispatcher) {
            val result = runCatching {
                WikipediaRepository.lookup(
                    item.title, item.mediaCategory, item.identifiersJson, item.releaseDate,
                    creator = item.mainCredit, imdbId = item.imdbId
                )
            }.getOrNull() ?: return@launch
            val cur = _profileOverlay.value ?: return@launch
            val open = cur.openTitle ?: return@launch
            if (open.id == item.uri) {
                _profileOverlay.value = cur.copy(openTitle = open.withWikipedia(result))
            }
        }
    }
    // ── Backlog button (review page + title page) ────────────────────────────
    /** Whether the open title is in the signed-in account's Popfeed backlog
     *  ([listItemUri] non-null = yes), for the Backlog/Remove button. */
    data class TitleBacklogState(
        val key: String,
        val checking: Boolean = true,
        val busy: Boolean = false,
        val listItemUri: String? = null
    )
    private val _titleBacklog = MutableStateFlow<TitleBacklogState?>(null)
    val titleBacklog: StateFlow<TitleBacklogState?> = _titleBacklog

    private fun backlogKey(title: TitleSearchResult) = title.id + "|" + title.title

    /** Looks up whether [title] is already in your backlog (so the button
     *  shows "Remove" instead of "Backlog"). */
    fun checkTitleBacklog(title: TitleSearchResult) {
        if (!_bskyLoggedIn.value) return
        val key = backlogKey(title)
        val cur = _titleBacklog.value
        if (cur != null && cur.key == key && (cur.checking || cur.busy)) return
        _titleBacklog.value = TitleBacklogState(key, checking = true, listItemUri = cur?.takeIf { it.key == key }?.listItemUri)
        viewModelScope.launch(ioDispatcher) {
            val uri = runCatching { bskyRepo.findPopfeedBacklogItem(_bskyDid.value, title) }.getOrNull()
            if (_titleBacklog.value?.key == key) _titleBacklog.value = TitleBacklogState(key, checking = false, listItemUri = uri)
        }
    }

    /** Backlog → adds [title] to your Popfeed backlog; Remove → takes it off. */
    fun toggleTitleBacklog(title: TitleSearchResult) {
        val key = backlogKey(title)
        val cur = _titleBacklog.value?.takeIf { it.key == key } ?: return
        if (cur.checking || cur.busy) return
        tapHaptic()
        _titleBacklog.value = cur.copy(busy = true)
        viewModelScope.launch(ioDispatcher) {
            val existing = cur.listItemUri
            if (existing != null) {
                bskyRepo.removeBacklogListItem(bskyToken, _bskyDid.value, existing)
                    .onSuccess {
                        if (_titleBacklog.value?.key == key) _titleBacklog.value = TitleBacklogState(key, checking = false, listItemUri = null)
                        showToast("Removed from your backlog")
                    }
                    .onFailure {
                        if (_titleBacklog.value?.key == key) _titleBacklog.value = cur.copy(busy = false)
                        _errorMessage.value = "Couldn't remove it: ${it.message}"
                    }
            } else {
                bskyRepo.addToPopfeedBacklog(bskyToken, _bskyDid.value, title)
                    .onSuccess { uri ->
                        if (_titleBacklog.value?.key == key) _titleBacklog.value = TitleBacklogState(key, checking = false, listItemUri = uri)
                        showToast("Added to your backlog")
                    }
                    .onFailure {
                        if (_titleBacklog.value?.key == key) _titleBacklog.value = cur.copy(busy = false)
                        _errorMessage.value = "Couldn't add it to your backlog: ${it.message}"
                    }
            }
        }
    }

    fun closeProfileTitle() {
        val cur = _profileOverlay.value ?: return
        if (cur.standaloneDetail) closeStandaloneDetail()
        else _profileOverlay.value = cur.copy(openTitle = null, openTitlePreselectedReview = null)
    }

    fun toggleProfileFollow() {
        val cur = _profileOverlay.value ?: return
        // (Not known yet if you follow them already.)
        val profile = cur.profile?.takeIf { it.viewerKnown } ?: return
        if (profile.blocksYou) { showToast("This user has you blocked"); return }
        val author = profile.author
        val willFollow = !author.isFollowing

        // Bug fix: the banner's FollowButton reads its isFollowing state from
        // ProfileOverlayState.author (the top-level field), not from
        // profile.author — those are two separate copies that only start out
        // in sync (set together when the profile finishes loading). This used
        // to update only profile.author, so the follow/unfollow API call
        // fired correctly but the button never visually changed. Both copies
        // need to be updated together everywhere below.
        val optimisticAuthor = author.copy(isFollowing = willFollow)
        _profileOverlay.value = cur.copy(author = optimisticAuthor, profile = profile.copy(author = optimisticAuthor))
        _mediaItems.value = _mediaItems.value.map {
            if (it.author.did == author.did) it.copy(author = it.author.copy(isFollowing = willFollow)) else it
        }

        viewModelScope.launch(ioDispatcher) {
            if (!willFollow) {
                val unfollowed = bskyRepo.unfollowUser(bskyToken, _bskyDid.value, author.followingUri ?: return@launch)
                    .onFailure {
                        val cur2 = _profileOverlay.value ?: return@onFailure
                        _profileOverlay.value = cur2.copy(author = author, profile = cur2.profile?.copy(author = author))
                    }
                if (unfollowed.isSuccess) unsubscribeOnUnfollow(author.did)
            } else {
                bskyRepo.followUser(bskyToken, _bskyDid.value, author.did)
                    .onSuccess { uri ->
                        val cur2 = _profileOverlay.value ?: return@onSuccess
                        val withUri = optimisticAuthor.copy(followingUri = uri)
                        _profileOverlay.value = cur2.copy(author = withUri, profile = cur2.profile?.copy(author = withUri))
                        // Same opt-in "Add To" auto-popup as following from the main
                        // feed (toggleFollow()) — this path just didn't call it before.
                        if (_autoAddToOnFollow.value) openListPicker(author.did)
                    }
                    .onFailure {
                        val cur2 = _profileOverlay.value ?: return@onFailure
                        val reverted = author.copy(isFollowing = false)
                        _profileOverlay.value = cur2.copy(author = reverted, profile = cur2.profile?.copy(author = reverted))
                    }
            }
        }
    }

    /** Select a feed from ANY context (normal, author overlay, likes overlay).
     *  If we're in an author/likes overlay and the user picks the same feed they
     *  were already on, we restore the exact saved scroll position instead of reloading. */
    fun selectFeedFromAnyContext(uri: String?) {
        clearHomeRowExplore()
        val saved = _authorFeedState.value
        if (saved != null) {
            _authorFeedState.value = null
            activeFeedMode = ActiveFeedMode.NORMAL
            activeFeedActorDid = null
            // A hidden profile (see openPostFromProfileTab/pinchInFromPost) has
            // no meaning once the user has backed all the way out to a
            // different feed entirely — drop it so a later pinch-in on an
            // unrelated post doesn't resurrect a stale profile.
            if (_profileOverlay.value?.hidden == true) _profileOverlay.value = null
            if (uri == saved.feedUri) {
                // Same feed — restore exactly
                leaveFeedPages()
                _mediaItems.value = saved.items
                _currentIndex.value = saved.currentIndex
                feedCursor = saved.cursor
                _selectedFeedUri.value = saved.feedUri
                return
            }
        }
        selectFeed(uri)
    }

    // ── v3's homescreen: your feeds as stacks ───────────────────────────

    /** A feed's first posts, and where the rest of it starts. */
    data class FeedStack(
        val posts: List<MediaItem> = emptyList(), val cursor: String? = null,
        val loading: Boolean = false, val failed: Boolean = false, val loadedAt: Long = 0L
    )
    /** Whose stacks they are: another account's are read afresh. */
    private var feedStacksOf = ""
    private val _feedStacks = MutableStateFlow<Map<String, FeedStack>>(emptyMap())
    val feedStacks: StateFlow<Map<String, FeedStack>> = _feedStacks
    /** The posts a built feed's stack has read (see loadFeedSpecPage). */
    private val feedStackSeen = com.mediaviewer.platform.ConcurrentHashMap<String, MutableSet<String>>()
    /** Saved Posts' stacks are kept with them: the bookmarks by this name, a
     *  folder by this and its id. */
    private val SAVED_STACK = com.mediaviewer.ui.SAVED_STACK
    /** The grid is a feed opened from its stack. */
    private var feedStackOpen = false

    /** Reads the few posts [uri]'s stack shows, unless it has them already.
     *  The rest of the feed is only read once it's opened. */
    // ── v4 Home: a feed you made shows its newest picture ─────────────────
    // One post with a picture is read for each, once a start (or again when
    // it's changed); what it was last time is kept, to be there at once.
    private val _feedCovers = MutableStateFlow<Map<String, String>>(emptyMap())
    val feedCovers: StateFlow<Map<String, String>> = _feedCovers
    private val coversAsked = HashSet<String>()
    private val coverPrefs by lazy { platform.context.sharedPreferences("feed_covers") }

    fun loadFeedCover(uri: String, again: Boolean = false) {
        if (!_bskyLoggedIn.value) return
        if (_feedCovers.value.isEmpty()) _feedCovers.value = coverPrefs.getAll().mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        if (!coversAsked.add(uri) && !again) return
        val feed = com.mediaviewer.util.LocalData.localFeed(uri)?.takeIf { !it.isProfiles } ?: return
        viewModelScope.launch(ioDispatcher) {
            val seen = HashSet<String>()
            var cursor: String? = null
            repeat(3) {
                val (items, next) = loadFeedSpecPage(feed, cursor, seen, want = 1, small = true).getOrNull() ?: return@launch
                val pic = filterHidden(items).firstOrNull { !it.isTextOnly && it.thumbUrl.ifBlank { it.mediaUrl }.isNotBlank() }
                if (pic != null) {
                    val url = pic.thumbUrl.ifBlank { pic.mediaUrl }
                    _feedCovers.update { it + (uri to url) }
                    coverPrefs.edit().putString(uri, url).apply()
                    return@launch
                }
                cursor = next?.takeIf { it.isNotBlank() } ?: return@launch
            }
        }
    }

    fun loadFeedStack(uri: String, again: Boolean = false) {
        if (!_bskyLoggedIn.value) return
        val me = _bskyDid.value
        if (feedStacksOf != me) { feedStacksOf = me; _feedStacks.value = emptyMap(); restoreStacks(me) }
        val had = _feedStacks.value[uri]
        if (had?.loading == true) return
        val keepFor = if (had?.failed == true) 10_000L else 5 * 60_000L
        if (!again && had != null && com.mediaviewer.platform.currentTimeMillis() - had.loadedAt < keepFor) return
        fun set(stack: FeedStack) { if (feedStacksOf == me) _feedStacks.update { it + (uri to stack) } }
        set((had ?: FeedStack()).copy(loading = true, failed = false))
        viewModelScope.launch(ioDispatcher) {
            val posts = ArrayList<MediaItem>()
            val seen = HashSet<String>()
            var cursor: String? = null
            var failed: Throwable? = null
            try {
                // (A few more pages where most posts are hidden ones.)
                for (page in 0 until 4) {
                    suspend fun read(): Result<Pair<List<MediaItem>, String?>> = when {
                        uri == BlueskyRepository.FOLLOWING_FEED_URI -> bskyRepo.getTimeline(bskyToken, cursor, 10)
                        uri == SAVED_STACK -> bskyRepo.getBookmarkedPosts(bskyToken, cursor).onSuccess { (items, _) ->
                            com.mediaviewer.util.LocalData.noteBlueskyBookmarks(items.map { it.postUri })
                        }
                        uri.startsWith(SAVED_STACK) -> {
                            // (A few more than it shows: some may be gone.)
                            val uris = com.mediaviewer.util.LocalData.bookmarkFolders.firstOrNull { it.id == uri.removePrefix(SAVED_STACK) }?.posts.orEmpty().take(9)
                            val place = uris.withIndex().associate { (i, u) -> u to i }
                            if (uris.isEmpty()) Result.success(emptyList<MediaItem>() to null)
                            else bskyRepo.getPostsByUris(bskyToken, uris).map { all -> all.distinctBy { it.postUri }.sortedBy { place[it.postUri] }.map { it.copy(isBookmarked = true) } to null }
                        }
                        com.mediaviewer.util.LocalData.isLocalFeedUri(uri) -> com.mediaviewer.util.LocalData.localFeed(uri)
                            ?.let { loadFeedSpecPage(it, cursor, seen, want = com.mediaviewer.ui.STACKED, small = true) }
                            ?: Result.failure(IllegalStateException("That feed was removed"))
                        com.mediaviewer.util.StellarOfficial.isListUri(uri) ->
                            bskyRepo.getListFeedOriginals(bskyToken, me, uri, cursor, limit = 20, want = com.mediaviewer.ui.STACKED)
                        else -> bskyRepo.getFeed(bskyToken, uri, cursor, 10)
                    }
                    var result = read()
                    if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) result = read()
                    // (A feed's own server often fails the first time.)
                    if (page == 0 && !uri.startsWith(SAVED_STACK) && (result.isFailure || result.getOrNull()?.first?.isEmpty() == true)) { delay(400); result = read() }
                    val (items, next) = result.getOrElse { failed = it; null } ?: break
                    posts += filterHidden(items)
                    cursor = next?.takeIf { it.isNotBlank() }
                    if (cursor == null || posts.distinctBy { it.postUri }.size >= com.mediaviewer.ui.STACKED) break
                }
                // (Not one you made, or one that was just changed: what it had may not belong in it anymore.)
                if (!again && !uri.startsWith(SAVED_STACK) && !com.mediaviewer.util.LocalData.isLocalFeedUri(uri)) posts.addAll(0, stillNewest(had?.posts.orEmpty(), posts))
                // (What the stack shows stays there until the new ones can.)
                if (!had?.posts.isNullOrEmpty()) com.mediaviewer.ui.loadPictures(platform.context.coilContext, posts.take(com.mediaviewer.ui.STACKED))
            } finally {
                val now = com.mediaviewer.platform.currentTimeMillis()
                // (Nothing new came: what was there stays.)
                if (posts.isEmpty() && failed != null || !isActive) set((_feedStacks.value[uri] ?: FeedStack()).copy(loading = false, failed = true, loadedAt = now))
                else { feedStackSeen[uri] = seen; set(FeedStack(posts.distinctBy { it.id }, cursor, loadedAt = now)); saveStacksSoon() }
            }
        }
    }

    /** What the stacks showed last time: those are up at once the next time
     *  the app starts, and the new ones take their place once they're read. */
    @kotlinx.serialization.Serializable
    private data class SavedStack(val posts: List<MediaItem> = emptyList(), val cursor: String? = null, val feed: com.mediaviewer.util.LocalFeed? = null)
    @kotlinx.serialization.Serializable
    private data class SavedStacks(
        val did: String = "", val feeds: Map<String, SavedStack> = emptyMap(),
        /** Your own profile's playlists. */
        val playlists: Map<String, SavedStack> = emptyMap(),
        /** All it's made of (see ProfileHome). */
        val home: List<com.mediaviewer.util.LocalFeed>? = null, val order: List<String> = emptyList(), val hidden: Set<String> = emptySet(),
        val dividers: List<com.mediaviewer.util.ProfileHome.Divider> = emptyList(),
        /** Whoever is at the front of your Profile Stacks. */
        val people: List<AuthorInfo> = emptyList()
    )
    private var saveStacksJob: Job? = null

    private fun restoreStacks(me: String) {
        if (!com.mediaviewer.util.UiToggles.v3Ui) return
        viewModelScope.launch(ioDispatcher) {
            val saved = runCatching { com.mediaviewer.json.StellarJson.default.decodeFromString<SavedStacks>(prefs.stacksJson.first()) }.getOrNull()
                ?.takeIf { it.did == me } ?: return@launch
            withContext(Dispatchers.Main) {
                if (feedStacksOf != me) return@withContext
                com.mediaviewer.util.People.seed(saved.people)
                saved.feeds.forEach { (uri, was) ->
                    com.mediaviewer.util.FreshAnswer.shown(if (com.mediaviewer.util.StellarOfficial.isListUri(uri)) com.mediaviewer.util.FreshAnswer.list(uri) else com.mediaviewer.util.FreshAnswer.feed(uri), was.posts)
                }
                saved.home?.let { com.mediaviewer.util.ProfileHome.seed(me, it, saved.order, saved.hidden, saved.dividers) }
                _feedStacks.update { now ->
                    now + saved.feeds.filter { (uri, was) -> was.posts.isNotEmpty() && now[uri]?.posts.isNullOrEmpty() }
                        .mapValues { (uri, was) -> (now[uri] ?: FeedStack()).copy(posts = filterHidden(was.posts), cursor = was.cursor) }
                }
                com.mediaviewer.platform.synchronizedCompat(hubListLock) {
                    saved.playlists.forEach { (key, was) ->
                        if (was.feed == null || _hubLists.value[key] != null) return@forEach
                        feedRowSpecs[key] = was.feed
                        _hubLists.value = _hubLists.value + (key to HubListState(posts = filterHidden(was.posts), postsCursor = was.cursor, membersExhausted = true))
                    }
                }
            }
        }
    }

    /** (Once, a moment after the last of them came in.) */
    private fun saveStacksSoon() {
        if (!com.mediaviewer.util.UiToggles.v3Ui) return
        saveStacksJob?.cancel()
        saveStacksJob = viewModelScope.launch(ioDispatcher) {
            delay(3_000)
            val me = feedStacksOf.ifBlank { return@launch }
            val saved = SavedStacks(
                me,
                // (With their cursor, so they're exactly the feed's first read.)
                _feedStacks.value.filterValues { it.posts.isNotEmpty() }.mapValues { SavedStack(it.value.posts.take(40), it.value.cursor) },
                _hubLists.value.filter { (key, row) -> key.startsWith("home:$me:") && row.posts.isNotEmpty() && row.posts.size <= 12 }
                    .mapValues { SavedStack(it.value.posts, it.value.postsCursor, feedRowSpecs[it.key]) },
                com.mediaviewer.util.ProfileHome.byAccount[me], com.mediaviewer.util.ProfileHome.orders[me].orEmpty(), com.mediaviewer.util.ProfileHome.hiddenKinds[me].orEmpty(),
                com.mediaviewer.util.ProfileHome.dividers[me].orEmpty(),
                com.mediaviewer.util.People.of((com.mediaviewer.util.LocalData.localFeeds + com.mediaviewer.util.ProfileHome.byAccount[me].orEmpty()).flatMap { it.people.take(com.mediaviewer.ui.STACKED) }.distinct())
            )
            runCatching { prefs.setStacksJson(com.mediaviewer.json.StellarJson.default.encodeToString(saved)) }
        }
    }

    /** [feed] has e621 posts in it that can't be shown without an account:
     *  its stack is still there, and opening it says so. */
    fun missesE621(feed: com.mediaviewer.util.LocalFeed?): Boolean =
        e621Repo.guestsRefused && !_e621LoggedIn.value && feed?.sources?.any { it.kind == "e621" } == true

    private fun noticeE621(feed: com.mediaviewer.util.LocalFeed?) {
        if (missesE621(feed)) com.mediaviewer.ui.LocalOverlays.e621Notice = true
    }

    /** Opens a feed from its stack: in Explore Mode, starting with the very
     *  posts the stack has, and going on from there. */
    fun openFeedStack(uri: String) {
        noticeE621(com.mediaviewer.util.LocalData.localFeed(uri))
        val people = com.mediaviewer.util.LocalData.localFeed(uri)?.isProfiles == true
        // (v4's Home has no stacks: nothing of the feed is read till it's opened,
        // so it opens empty and reads its first page. It waited for a stack's
        // posts before, and did nothing at all without them.)
        // (v4: never what a stack kept from before. Those are only read for
        // v3's Home, so in v4 they stayed as they were, and every time a feed
        // was opened, even after a refresh and a new start, the same old posts
        // came back. A feed is read fresh each time it's opened.)
        val had = if (people) FeedStack() else if (com.mediaviewer.util.UiToggles.v4Ui) null else _feedStacks.value[uri]?.takeIf { it.posts.isNotEmpty() }
        if (had == null && !com.mediaviewer.util.UiToggles.v4Ui) return
        val stack = had ?: FeedStack()
        clearHomeRowExplore()
        startFeedSort(com.mediaviewer.util.LocalData.localFeed(uri))
        _authorFeedState.value = null
        activeFeedMode = ActiveFeedMode.NORMAL
        activeFeedActorDid = null
        _exploreFeedStyle.value = com.mediaviewer.util.LocalData.localFeed(uri)?.videoLayout
        if (_profileOverlay.value?.hidden == true) _profileOverlay.value = null
        // (Whatever feed was still being read isn't wanted anymore.)
        feedLoadGeneration++
        isLoadingMore = false
        _isLoading.value = false
        hasAutoSelectedFeed = true
        _selectedFeedUri.value = uri
        viewModelScope.launch { prefs.setLastFeedUri(uri) }
        localFeedSeen.clear()
        feedStackSeen[uri]?.let { localFeedSeen += it }
        _mediaItems.value = stack.posts
        _currentIndex.value = 0
        feedCursor = if (people || had == null) null else feedGoesOn(uri, null, stack.cursor, broughtNew = true)
        pagerSource = PagerSource.FEED
        com.mediaviewer.ui.GridScrollMemory.forget()
        setScreen(ScreenState.GRID)
        feedStackOpen = true
        if (had == null && !people) loadFeed(reset = true)
        else if (feedCursor != null) loadFeed(reset = false)
    }

    fun selectFeed(uri: String?) {
        clearHomeRowExplore()
        startFeedSort(com.mediaviewer.util.LocalData.localFeed(uri))
        // Switching feeds: drop the old feed's posts immediately, so the
        // feed/grid (which opens instantly) shows placeholders rather than
        // the previous feed's content until the new one arrives.
        if (_bskyLoggedIn.value || _appMode.value == AppMode.E621) {
            _mediaItems.value = emptyList()
            _currentIndex.value = 0
            _isLoading.value = true
        }
        _selectedFeedUri.value = uri
        // Bug fix: any explicit selection — including picking the null-URI
        // "Following" entry on purpose — counts as "the user has made a
        // choice," so loadAvailableFeeds()'s one-time default-feed fallback
        // (see its doc comment) should never fire again after this, even
        // though _selectedFeedUri.value can legitimately be null again.
        hasAutoSelectedFeed = true
        viewModelScope.launch { prefs.setLastFeedUri(uri) }
        // (A feed picked from Saved Posts or History leaves them.)
        if (activeFeedMode.ownList) activeFeedMode = ActiveFeedMode.NORMAL
        loadFeed(reset = true, picked = true)
    }

    fun loadE621Posts(reset: Boolean = true) {
        if (!_e621LoggedIn.value) return
        // One page at a time: two at once asked for the same page and
        // added its posts twice.
        if (!reset && e621LoadingMore) return
        if (!reset) e621LoadingMore = true
        viewModelScope.launch(ioDispatcher) {
            if (reset) { e621Page = 1; _isLoading.value = true; _currentIndex.value = 0 }
            try {
                // Bug fix: guarantee this can never leave _isLoading stuck
                // at true (the app's "loads forever" symptom) even if the
                // network call hangs indefinitely or throws something that
                // isn't a normal Result.failure — a hard timeout plus a
                // try/finally around the whole call, instead of relying on
                // the repo call always resolving cleanly on its own.
                val result = kotlinx.coroutines.withTimeout(20_000) {
                    if (e621ShowingFavorites)
                        e621Repo.getFavorites(e621Username, e621ApiKey, e621Page)
                    else
                        e621Repo.searchPosts(e621Username, e621ApiKey, _e621SearchTags.value, e621Page)
                }
                result.onSuccess { items ->
                    val followed = _e621FollowedArtists.value
                    val stamped = items.map { it.copy(author = it.author.copy(isFollowing = followed.contains(it.author.handle))) }
                    _mediaItems.value = if (reset) stamped else appendNew(_mediaItems.value, stamped)
                    e621Page++
                }.onFailure { _errorMessage.value = it.message }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _errorMessage.value = e.message ?: "e621 request timed out"
            } finally {
                _isLoading.value = false
                if (!reset) e621LoadingMore = false
            }
        }
    }

    fun setE621SearchTags(tags: String) {
        _e621SearchTags.value = tags
        viewModelScope.launch { prefs.setLastE621Tags(tags) }
    }

    /** Replace search with a single tag and execute the search immediately (tag tap). */
    /** A tag tapped on a post's Tags page (Bluesky): Search opens on its
     *  Tagged tab, searching that tag, with the post closed behind it. */
    fun searchTagInTagged(tag: String) {
        if (isE621(currentItem.value)) { if (com.mediaviewer.util.UiToggles.v3Ui) searchE621For(tag) else searchSingleTag(tag); return }
        searchTagged(tag)
    }

    /** Search › Tagged, on [tag]. */
    fun searchTagged(tag: String) {
        tapHaptic()
        searchJob?.cancel()
        _tagSuggestions.value = emptyList()
        _searchState.value = SearchState(filter = SearchFilter.LIKED_TAGS, query = tag)
        _screenState.value = ScreenState.FEED
        _searchHiddenBehindPost.value = false
        _searchOpen.value = true
        viewModelScope.launch(ioDispatcher) { performLikedTagSearch(tag) }
    }

    fun searchSingleTag(tag: String) {
        e621ShowingFavorites = false
        _e621SearchTags.value = tag
        viewModelScope.launch { prefs.setLastE621Tags(tag) }
        loadE621Posts(reset = true)
        _screenState.value = ScreenState.FEED
    }

    /** Append (or exclude with -) a tag to the current search without executing it. */
    fun addTagToSearch(tag: String, exclude: Boolean) {
        val token = if (exclude) "-$tag" else tag
        val current = _e621SearchTags.value.trim()
        val parts = current.split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
        // Remove any existing occurrence (with or without the opposite sign) before adding
        parts.removeAll { it == tag || it == "-$tag" }
        parts.add(token)
        _e621SearchTags.value = parts.joinToString(" ")
        viewModelScope.launch { prefs.setLastE621Tags(_e621SearchTags.value) }
    }

    fun searchE621() {
        e621ShowingFavorites = false
        loadE621Posts(reset = true)
    }

    fun showE621Favorites() {
        e621ShowingFavorites = true
        loadE621Posts(reset = true)
    }

    fun toggleE621Follow() {
        val item   = currentItem.value ?: return
        val artist = item.author.handle.ifBlank { return }
        val isFollowing = _e621FollowedArtists.value.contains(artist)
        if (isFollowing) {
            _e621FollowedArtists.value = _e621FollowedArtists.value - artist
            viewModelScope.launch { prefs.unfollowE621Artist(artist) }
        } else {
            _e621FollowedArtists.value = _e621FollowedArtists.value + artist
            viewModelScope.launch { prefs.followE621Artist(artist) }
        }
        // The feed renders straight from _mediaItems (not the derived currentItem
        // overlay), so we need to actually write the new follow state onto every
        // loaded item by this artist for the button to visually update.
        updateItems({ it.e621PostId != null && it.author.handle == artist }) { it.copy(author = it.author.copy(isFollowing = !isFollowing)) }
    }

    fun searchFollowingE621() {
        val artists = _e621FollowedArtists.value
        if (artists.isEmpty()) {
            _errorMessage.value = "You're not following any artists yet"
            return
        }
        // ~tag syntax: e621 OR-searches, showing posts from ANY of the followed artists
        val tags = artists.joinToString(" ") { "~$it" }
        e621ShowingFavorites = false
        _e621SearchTags.value = tags
        viewModelScope.launch { prefs.setLastE621Tags(tags) }
        loadE621Posts(reset = true)
        _screenState.value = ScreenState.FEED
    }

    fun showBskyLikes() {
        if (!_bskyLoggedIn.value) return
        viewModelScope.launch(ioDispatcher) {
            _isLoading.value = true
            _currentIndex.value = 0
            // Save current state so user can restore
            if (_authorFeedState.value == null) {
                _authorFeedState.value = AuthorFeedSavedState(
                    author       = AuthorInfo(_bskyDid.value, bskyHandle, "Liked Posts", null),
                    items        = _mediaItems.value,
                    currentIndex = _currentIndex.value,
                    cursor       = feedCursor,
                    feedUri      = _selectedFeedUri.value
                )
            } else {
                _authorFeedState.value = _authorFeedState.value!!.copy(author = AuthorInfo(_bskyDid.value, bskyHandle, "Liked Posts", null))
            }
            var result = bskyRepo.getActorLikes(bskyToken, _bskyDid.value)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.getActorLikes(bskyToken, _bskyDid.value)
            }
            result.onSuccess { (items, cursor) ->
                feedLoadGeneration++
                isLoadingMore = false
                feedCursor = cursor
                activeFeedMode = ActiveFeedMode.LIKES
                activeFeedActorDid = _bskyDid.value
                _mediaItems.value = filterHidden(items)
                _screenState.value = ScreenState.FEED
            }.onFailure { _errorMessage.value = it.message }
            _isLoading.value = false
        }
    }

    // ── From Friends (item 7) ──────────────────────────────────────────────────

    /** Warms the From Friends feed in the background on app open so opening it
     *  from Settings is instant instead of waiting on a fresh DM scan every time. */
    private fun preloadFriendsFeed() {
        // (Opened from the Hub only: v3 loads it if it's ever asked for.)
        if (com.mediaviewer.util.UiToggles.v3Ui) return
        if (friendsFeedPreloadStarted || _friendsFeedCache.value != null) return
        friendsFeedPreloadStarted = true
        viewModelScope.launch(ioDispatcher) {
            ensureDmConversationsLoadedSuspend(silent = true)
            val realConvos = _dmConversations.value.filter { it.convoId.isNotBlank() }
            bskyRepo.getFriendsSharedPosts(bskyToken, _bskyDid.value, realConvos, maxChatsAtOnce = 4)
                .onSuccess { if (_friendsFeedCache.value == null) _friendsFeedCache.value = it }
            // On failure the cache just stays null — showFriendsFeed() below will
            // fall back to a live (loading-screen) fetch instead of silently failing.
        }
    }

    private fun openFriendsFeed(items: List<MediaItem>, problem: String? = null) {
        _currentIndex.value = 0
        enterSpecialFeed("From Friends")
        if (items.isEmpty()) {
            // Nothing to show — undo the overlay save and bounce back to Settings
            _authorFeedState.value = null
            _screenState.value = ScreenState.SETTINGS
            friendsFrom?.let { friendsFrom = null; it.comeBack() }
            if (problem != null) _errorMessage.value = problem else showToast("Feed Empty")
        } else {
            feedCursor = null
            activeFeedMode = ActiveFeedMode.FRIENDS
            activeFeedActorDid = null
            _mediaItems.value = filterHidden(items)
            // "From Friends" opens in Explore (grid) mode, each tile wearing
            // a little bubble with who sent it and what they said.
            _screenState.value = ScreenState.GRID
        }
        // A Saved Posts load that was still running is superseded.
        feedLoadGeneration++
        _isLoading.value = false
    }

    /** Opens the (still empty) From Friends grid straight away while its
     *  posts load — no loading screen, no old feed showing in the meantime. */
    private fun beginFriendsFeedLoad() {
        _currentIndex.value = 0
        enterSpecialFeed("From Friends")
        feedLoadGeneration++
        feedCursor = null
        activeFeedMode = ActiveFeedMode.FRIENDS
        activeFeedActorDid = null
        _mediaItems.value = emptyList()
        _isLoading.value = true
        _screenState.value = ScreenState.GRID
    }

    /** v3: the DMs page From Friends was opened from, to go back to. */
    private var friendsFrom: TabPlace? = null
    fun openFriendsFromDms() {
        friendsFrom = TabPlace()
        closeDmInbox()
        com.mediaviewer.ui.GridScrollMemory.forget()
        showFriendsFeed()
    }

    // v3 has no Hub to load these ahead for, and reading every chat back to
    // the start takes long. So what was read is kept, on the device too: it's
    // there at once, and only chats with something new in them are read again,
    // as soon as the DMs are opened.

    /** What friends sent you, newest first. */
    @kotlinx.serialization.Serializable
    private data class SavedFriends(
        val did: String = "", val shared: List<BlueskyRepository.SharedInChat> = emptyList(),
        /** By chat: how far it's been read, by when the last thing in it was. */
        val read: Map<String, String> = emptyMap(),
        /** The first of the posts themselves. */
        val posts: List<MediaItem> = emptyList()
    )
    @kotlin.concurrent.Volatile private var friends = SavedFriends()
    /** Which of its posts were asked for since they were last shown: the kept
     *  ones may have been liked or changed meanwhile. */
    @kotlin.concurrent.Volatile private var friendsFresh = emptySet<String>()
    private val friendsLock = Mutex()
    private var friendsJob: Job? = null
    /** From Friends was opened: which load of it is on screen, and since when. */
    private var friendsShown = -1
    private var friendsShownAt = 0L

    /** Reads what's new in the chats, if that isn't going on already. */
    private fun readFriends() {
        if (friendsJob?.isActive == true) return
        val me = _bskyDid.value.ifBlank { return }
        friendsJob = viewModelScope.launch(ioDispatcher) {
            restoreFriends(me)
            val (chats, blocked) = coroutineScope {
                val c = async {
                    val r = bskyRepo.listConvos(bskyToken, me)
                    if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) bskyRepo.listConvos(bskyToken, me) else r
                }
                val b = async { bskyRepo.getBlockedDids(bskyToken) }
                c.await() to b.await().getOrDefault(emptySet())
            }
            val waiting = chats.getOrDefault(_dmConversations.value).filter { it.convoId.isNotBlank() && it.member.did !in blocked }
                .filter { c -> friends.read[c.convoId].let { it == null || c.lastActivityAt > it } }
            // The newest messages of the chats that were busy last come first,
            // then everyone's, then what's further back.
            var problem = chats.exceptionOrNull()?.let { it.message ?: "unknown error" }
            val further = ArrayList<Pair<DmConversation, String>>()
            suspend fun read(some: List<Pair<DmConversation, String?>>, pages: Int) {
                val since = friends.read
                val got = coroutineScope {
                    some.map { (c, from) -> async { c to bskyRepo.sharedInChat(bskyToken, me, c, pages, from, since[c.convoId].orEmpty()) } }.awaitAll()
                }
                if (me != _bskyDid.value) return
                val done = HashMap<String, String>()
                got.forEach { (c, r) ->
                    if (!r.ok) problem = problem ?: "unknown error"
                    else if (r.cursor != null && pages == 1) further += c to r.cursor
                    else done[c.convoId] = c.lastActivityAt
                }
                addFriends(me, got.flatMap { it.second.shared }, done)
                // (Closing the app halfway doesn't start all of it over.)
                if (pages > 1) saveFriends()
            }
            waiting.chunked(FRIENDS_AT_ONCE).forEach { some -> read(some.map { it to null }, 1) }
            further.toList().chunked(FRIENDS_AT_ONCE).forEach { some -> read(some, 9) }
            if (me != _bskyDid.value) return@launch
            if (friendsOnScreen && _mediaItems.value.isEmpty()) loadFriendsPosts(me)
            if (waiting.isNotEmpty()) saveFriends()
            withContext(Dispatchers.Main) {
                if (!friendsOnScreen || _mediaItems.value.isNotEmpty()) return@withContext
                openFriendsFeed(emptyList(), problem?.let { "Couldn't load DMs: $it" })
            }
        }
    }

    private suspend fun saveFriends() {
        val now = friends
        runCatching { prefs.setFriendsJson(com.mediaviewer.json.StellarJson.default.encodeToString(now.copy(posts = now.posts.take(40)))) }
    }

    private val friendsOnScreen: Boolean get() = activeFeedMode == ActiveFeedMode.FRIENDS && friendsShown == feedLoadGeneration

    private suspend fun restoreFriends(me: String) = friendsLock.withLock {
        if (friends.did == me) return@withLock
        friends = runCatching { com.mediaviewer.json.StellarJson.default.decodeFromString<SavedFriends>(prefs.friendsJson.first()) }.getOrNull()
            ?.takeIf { it.did == me } ?: SavedFriends(me)
    }

    /** [shared] was found, and the chats in [read] are read until then. */
    private suspend fun addFriends(me: String, shared: List<BlueskyRepository.SharedInChat>, read: Map<String, String>) {
        friendsLock.withLock {
            // (A post that two friends sent is there once, for who sent it last.)
            val all = (friends.shared + shared).sortedByDescending { it.sentAt }.distinctBy { it.uri }
            friends = friends.copy(shared = all, read = friends.read + read)
        }
        loadFriendsPosts(me)
    }

    /** Gets the posts that aren't here yet, and shows them if From Friends is
     *  open. (Until it is, no more than the first ones.) */
    private suspend fun loadFriendsPosts(me: String) {
        val have = friends.posts.associateBy { it.postUri }
        val shown = friendsOnScreen
        val missing = friends.shared.take(if (shown) Int.MAX_VALUE else 60).filter { s -> s.uri !in friendsFresh || have[s.uri].let { it == null || it.sentByConvoId != s.convoId || it.sentByMessage != s.text } }
        val got = if (missing.isEmpty()) emptyList() else bskyRepo.sharedPosts(bskyToken, missing)
        friendsLock.withLock {
            if (friends.did != me) return
            val byUri = (friends.posts + got).groupBy { it.postUri }.mapValues { (_, l) -> l.last() }
            friends = friends.copy(posts = friends.shared.mapNotNull { byUri[it.uri] })
            if (got.isNotEmpty()) friendsFresh = friendsFresh + missing.map { it.uri }
        }
        withContext(Dispatchers.Main) {
            if (friendsOnScreen) showFriends()
        }
    }

    private fun showFriends() {
        val all = filterHidden(friends.posts)
        val now = _mediaItems.value
        // In their order while it's only just opened. After that nothing
        // moves: what's new is after the rest until it's opened again.
        val settled = now.isNotEmpty() && (_screenState.value != ScreenState.GRID || com.mediaviewer.platform.currentTimeMillis() - friendsShownAt > 4_000)
        _mediaItems.value = if (!settled) all else { val there = now.mapTo(HashSet()) { it.id }; now + all.filter { it.id !in there } }
        if (all.isNotEmpty()) _isLoading.value = false
    }

    private fun openFriendsV3() {
        beginFriendsFeedLoad()
        friendsShown = feedLoadGeneration
        friendsShownAt = com.mediaviewer.platform.currentTimeMillis()
        friendsFresh = friendsFresh - friends.shared.take(50).mapTo(HashSet()) { it.uri }
        val me = _bskyDid.value
        // (In memory already, if the DMs were open for a moment.)
        if (friends.did == me) showFriends()
        viewModelScope.launch(ioDispatcher) {
            restoreFriends(me)
            withContext(Dispatchers.Main) { if (friendsOnScreen) showFriends() }
            readFriends()
            loadFriendsPosts(me)
        }
    }

    fun showFriendsFeed() {
        clearHomeRowExplore()
        if (!_bskyLoggedIn.value) return
        if (com.mediaviewer.util.UiToggles.v3Ui) { openFriendsV3(); return }
        val cached = _friendsFeedCache.value
        if (cached != null) {
            // Already warmed up in the background — opens instantly, no loading screen.
            openFriendsFeed(cached)
            // The cache could be from a while ago (e.g. app launch, if this is a
            // later visit in the same session) — check for anything shared since
            // then in the background and append it, rather than only ever
            // showing what was there the first time this session.
            refreshFriendsFeedInBackground()
            return
        }
        // Not ready yet: open the grid right away (showing placeholder
        // tiles) and fill it in once the fetch lands — feeds no longer get a
        // loading screen.
        beginFriendsFeedLoad()
        val generation = feedLoadGeneration
        viewModelScope.launch(ioDispatcher) {
            ensureDmConversationsLoadedSuspend(silent = true)
            val realConvos = _dmConversations.value.filter { it.convoId.isNotBlank() }
            val result = bskyRepo.getFriendsSharedPosts(bskyToken, _bskyDid.value, realConvos)
            // The person may have left for another feed while this loaded.
            val stillHere = generation == feedLoadGeneration && activeFeedMode == ActiveFeedMode.FRIENDS
            result.onSuccess { items ->
                _friendsFeedCache.value = items
                if (stillHere) openFriendsFeed(items)
            }.onFailure {
                if (stillHere) openFriendsFeed(emptyList())
            }
            if (stillHere) _isLoading.value = false
        }
    }

    /** Re-scans in the background and appends anything new to the end of both
     *  the cache and (if still on the From Friends feed) the visible list —
     *  appending rather than prepending/resorting so it doesn't shift the
     *  index of whatever the user is currently looking at. */
    private fun refreshFriendsFeedInBackground() {
        viewModelScope.launch(ioDispatcher) {
            val realConvos = _dmConversations.value.filter { it.convoId.isNotBlank() }
            bskyRepo.getFriendsSharedPosts(bskyToken, _bskyDid.value, realConvos)
                .onSuccess { fresh ->
                    val existingIds = _friendsFeedCache.value.orEmpty().map { it.id }.toSet()
                    val newOnes = fresh.filter { it.id !in existingIds }
                    if (newOnes.isNotEmpty()) {
                        val merged = _friendsFeedCache.value.orEmpty() + newOnes
                        _friendsFeedCache.value = merged
                        if (activeFeedMode == ActiveFeedMode.FRIENDS) {
                            _mediaItems.value = filterHidden(merged)
                        }
                    }
                }
        }
    }

    /** Opens the reply popup for the friend who sent the current post (item 7). */
    fun openReplyToSender() {
        val item = currentItem.value ?: return
        val convoId = item.sentByConvoId ?: return
        val convo = _dmConversations.value.firstOrNull { it.convoId == convoId }
            ?: item.sentByAuthor?.let { a -> DmConversation(convoId, a, "", "") }
            ?: return
        _replyToConvo.value = convo
    }

    fun dismissReplyPopup() { _replyToConvo.value = null }

    fun sendReply(text: String) {
        val convo = _replyToConvo.value ?: return
        if (text.isBlank()) return
        _replyToConvo.value = null
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.sendMessage(bskyToken, _bskyDid.value, convo.convoId, text)
                .onSuccess { showToast("Reply sent") }
                .onFailure { _errorMessage.value = "Reply failed: ${it.message}" }
        }
    }

    // ── Block account (item 3) ─────────────────────────────────────────────────

    // Settings → Data and Privacy → Blocked Accounts.
    private val _blockedAccounts = MutableStateFlow<List<BlockedAccount>>(emptyList())
    val blockedAccounts: StateFlow<List<BlockedAccount>> = _blockedAccounts
    private val _blockedAccountsLoading = MutableStateFlow(false)
    val blockedAccountsLoading: StateFlow<Boolean> = _blockedAccountsLoading
    private val _blockedAccountsOpen = MutableStateFlow(false)
    val blockedAccountsOpen: StateFlow<Boolean> = _blockedAccountsOpen
    /** DIDs with an unblock request in flight (their row shows a spinner). */
    private val _unblockingDids = MutableStateFlow<Set<String>>(emptySet())
    val unblockingDids: StateFlow<Set<String>> = _unblockingDids

    fun openBlockedAccounts() {
        if (!_bskyLoggedIn.value) return
        _blockedAccountsOpen.value = true
        loadBlockedAccounts()
    }
    fun closeBlockedAccounts() { _blockedAccountsOpen.value = false }

    private var blockedAccountsJob: Job? = null
    /** Fetches every account you're blocking (most recent first) and seeds
     *  [com.mediaviewer.util.BlockedAccounts], which the whole app filters by. */
    fun loadBlockedAccounts() {
        if (!_bskyLoggedIn.value || blockedAccountsJob?.isActive == true) return
        blockedAccountsJob = viewModelScope.launch(ioDispatcher) {
            if (_blockedAccounts.value.isEmpty()) _blockedAccountsLoading.value = true
            var result = bskyRepo.getBlockedAccounts(bskyToken)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.getBlockedAccounts(bskyToken)
            }
            result.onSuccess { list ->
                _blockedAccounts.value = list
                // Anything already on screen from these accounts goes too.
                val hidden = list.map { it.author.did }.toSet()
                if (hidden.isNotEmpty() && _mediaItems.value.any { it.author.did in hidden && !it.isBlocked }) {
                    val cur = currentItem.value
                    val kept = _mediaItems.value.filterNot { it.author.did in hidden && !it.isBlocked && it.id != cur?.id }
                    if (kept.size != _mediaItems.value.size) {
                        val newIdx = cur?.let { c -> kept.indexOfFirst { it.id == c.id } } ?: -1
                        _mediaItems.value = kept
                        _currentIndex.value = if (newIdx >= 0) newIdx else _currentIndex.value.coerceAtMost((kept.size - 1).coerceAtLeast(0))
                    }
                }
            }
            _blockedAccountsLoading.value = false
        }
    }

    /** Unblock from the Blocked Accounts list. */
    fun unblockAccount(did: String) {
        val entry = _blockedAccounts.value.firstOrNull { it.author.did == did } ?: return
        if (did in _unblockingDids.value) return
        _unblockingDids.value = _unblockingDids.value + did
        viewModelScope.launch(ioDispatcher) {
            val uri = entry.blockUri.ifBlank { com.mediaviewer.util.BlockedAccounts.blockUriFor(did).orEmpty() }
            val result = if (uri.isNotBlank()) bskyRepo.unblockUser(bskyToken, _bskyDid.value, uri)
                else Result.failure<Unit>(IllegalStateException("block record not found"))
            result.onSuccess {
                com.mediaviewer.util.BlockedAccounts.removeBlocking(did)
                _blockedAccounts.value = _blockedAccounts.value.filterNot { it.author.did == did }
                _mediaItems.value = _mediaItems.value.map {
                    if (it.author.did == did && it.isBlocked) it.copy(isBlocked = false, blockUri = null) else it
                }
                showToast("Unblocked @${entry.author.handle}")
            }.onFailure { _errorMessage.value = "Unblock failed: ${it.message}" }
            _unblockingDids.value = _unblockingDids.value - did
        }
    }

    fun toggleBlockCurrentAuthor(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) return
        val targetDid = item.author.did
        if (item.isBlocked) {
            // Unblock
            val uri = item.blockUri
            _mediaItems.value = _mediaItems.value.map {
                if (it.author.did == targetDid) it.copy(isBlocked = false, blockUri = null) else it
            }
            viewModelScope.launch(ioDispatcher) {
                if (uri != null) {
                    bskyRepo.unblockUser(bskyToken, _bskyDid.value, uri)
                        .onSuccess {
                            showToast("Unblocked @${item.author.handle}")
                            com.mediaviewer.util.BlockedAccounts.removeBlocking(targetDid)
                            _blockedAccounts.value = _blockedAccounts.value.filterNot { it.author.did == targetDid }
                        }
                        .onFailure {
                            // Revert on failure
                            _mediaItems.value = _mediaItems.value.map { m ->
                                if (m.author.did == targetDid) m.copy(isBlocked = true, blockUri = uri) else m
                            }
                            _errorMessage.value = "Unblock failed: ${it.message}"
                        }
                }
            }
        } else {
            // Block
            viewModelScope.launch(ioDispatcher) {
                bskyRepo.blockUser(bskyToken, _bskyDid.value, targetDid)
                    .onSuccess { uri ->
                        showToast("Blocked @${item.author.handle}")
                        com.mediaviewer.util.BlockedAccounts.addBlocking(targetDid, uri)
                        _blockedAccounts.value = listOf(BlockedAccount(item.author, uri)) +
                            _blockedAccounts.value.filterNot { it.author.did == targetDid }
                        _mediaItems.value = _mediaItems.value.map {
                            if (it.author.did == targetDid) it.copy(isBlocked = true, blockUri = uri) else it
                        }
                    }
                    .onFailure { _errorMessage.value = "Block failed: ${it.message}" }
            }
        }
    }

    /** A bsky.app/profile/<handle or DID> link opened with Stellar (see
     *  MainActivity's intent filter): looks the account up and opens its
     *  profile page. */
    private val profileCardCache = com.mediaviewer.util.LruMap<String, AuthorInfo>(300)

    /** A profile shared in a DM (its bsky.app link): who it is, for the
     *  message's profile card. Cached for the session. */
    suspend fun profileCard(actor: String): AuthorInfo? {
        if (actor.isBlank() || !_bskyLoggedIn.value) return null
        com.mediaviewer.platform.synchronizedCompat(profileCardCache) { profileCardCache[actor] }?.let { return it }
        return withContext(ioDispatcher) {
            var result = bskyRepo.getFullProfile(bskyToken, actor)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.getFullProfile(bskyToken, actor)
            }
            result.getOrNull()?.author?.also { a -> com.mediaviewer.platform.synchronizedCompat(profileCardCache) { profileCardCache[actor] = a } }
        }
    }

    fun openProfileFromLink(actor: String, postRkey: String? = null) {
        if (!_bskyLoggedIn.value || actor.isBlank()) return
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.getFullProfile(bskyToken, actor)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = bskyRepo.getFullProfile(bskyToken, actor)
            }
            result.onSuccess { p ->
                withContext(Dispatchers.Main) {
                    // Any popup/overlay that would sit on top of it is closed first.
                    _searchOpen.value = false
                    _dmInboxOpen.value = false
                    _inboxOpen.value = false
                    openProfile(p.author)
                }
                if (postRkey.isNullOrBlank()) return@onSuccess
                // A post link: once the poster's profile has loaded, open the
                // post on top of it — closing the post goes back to the
                // profile (see backFromFeed).
                val did = p.author.did
                withTimeoutOrNull(12_000) {
                    _profileOverlay.first { o -> o == null || o.author.did != did || !o.loadingProfile }
                }
                if (_profileOverlay.value?.author?.did != did) return@onSuccess
                val items = runCatching {
                    bskyRepo.getPostItems(bskyToken, _bskyDid.value, listOf("at://$did/app.bsky.feed.post/$postRkey"))
                }.getOrDefault(emptyList())
                if (items.isEmpty()) { showToast("Couldn't open that post"); return@onSuccess }
                // Let the profile's loading animation finish revealing it.
                delay(400)
                withContext(Dispatchers.Main) {
                    if (_profileOverlay.value?.author?.did == did) {
                        openPostFromProfileTab(items, 0)
                        linkPostReturnsToProfile = true
                    }
                }
            }.onFailure { showToast("Couldn't open @$actor") }
        }
    }

    /** A post opened from a bsky.app post link: Back returns to its poster's profile. */
    private var linkPostReturnsToProfile = false

    /** Back from the Timeline/Explore: normally the Hub; after opening a
     *  post from a link, back to that poster's profile instead. */
    fun backFromFeed() {
        val overlay = _profileOverlay.value
        if (linkPostReturnsToProfile && overlay != null && overlay.hidden) {
            linkPostReturnsToProfile = false
            pinchInFromPost()
            return
        }
        linkPostReturnsToProfile = false
        setScreen(ScreenState.SETTINGS)
    }

    /** Profile interaction bar → Block: the same block/unblock the
     *  timeline's Block does, for the profile's own account. */
    fun toggleBlockProfile(author: AuthorInfo) {
        if (!_bskyLoggedIn.value || author.did.isBlank() || author.did == _bskyDid.value) return
        tapHaptic()
        val targetDid = author.did
        fun markProfile(blocked: Boolean) {
            val cur = _profileOverlay.value
            if (cur != null && cur.author.did == targetDid) {
                _profileOverlay.value = cur.copy(profile = cur.profile?.let { p -> p.copy(blockedEitherWay = blocked || p.blocksYou) })
            }
        }
        viewModelScope.launch(ioDispatcher) {
            if (com.mediaviewer.util.BlockedAccounts.isBlocking(targetDid)) {
                val uri = com.mediaviewer.util.BlockedAccounts.blockUriFor(targetDid) ?: run {
                    // Not known yet: the profile view carries it.
                    bskyRepo.getFullProfile(bskyToken, targetDid)
                    com.mediaviewer.util.BlockedAccounts.blockUriFor(targetDid)
                }
                if (uri == null) { _errorMessage.value = "Couldn't unblock @${author.handle}"; return@launch }
                bskyRepo.unblockUser(bskyToken, _bskyDid.value, uri)
                    .onSuccess {
                        showToast("Unblocked @${author.handle}")
                        com.mediaviewer.util.BlockedAccounts.removeBlocking(targetDid)
                        _blockedAccounts.value = _blockedAccounts.value.filterNot { it.author.did == targetDid }
                        _mediaItems.value = _mediaItems.value.map {
                            if (it.author.did == targetDid) it.copy(isBlocked = false, blockUri = null) else it
                        }
                        markProfile(false)
                    }
                    .onFailure { _errorMessage.value = "Unblock failed: ${it.message}" }
            } else {
                bskyRepo.blockUser(bskyToken, _bskyDid.value, targetDid)
                    .onSuccess { uri ->
                        showToast("Blocked @${author.handle}")
                        com.mediaviewer.util.BlockedAccounts.addBlocking(targetDid, uri)
                        _blockedAccounts.value = listOf(BlockedAccount(author, uri)) +
                            _blockedAccounts.value.filterNot { it.author.did == targetDid }
                        _mediaItems.value = _mediaItems.value.map {
                            if (it.author.did == targetDid) it.copy(isBlocked = true, blockUri = uri) else it
                        }
                        markProfile(true)
                    }
                    .onFailure { _errorMessage.value = "Block failed: ${it.message}" }
            }
        }
    }

    /** More menu → Delete, on the signed-in account's own post. */
    fun deleteCurrentPost(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) return
        if (item.postUri.isBlank() || item.author.did != _bskyDid.value) return
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.deletePost(bskyToken, _bskyDid.value, item.postUri)
                .onSuccess {
                    showToast("Post deleted")
                    val remaining = _mediaItems.value.filterNot { it.postUri == item.postUri }
                    _mediaItems.value = remaining
                    _currentIndex.value = _currentIndex.value.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
                    // (Gone from a profile's lists too, where v4's Timeline can delete it.)
                    withContext(Dispatchers.Main) {
                        _profileOverlay.value?.let { o -> _profileOverlay.value = o.copy(tabStates = o.tabStates.mapValues { (_, t) -> t.copy(items = t.items.filterNot { it.postUri == item.postUri }) }) }
                    }
                }
                .onFailure { _errorMessage.value = "Couldn't delete the post: ${it.message}" }
        }
    }

    // ── Profile customizations (supporters) ─────────────────────────────
    /** Connects [com.mediaviewer.util.ProfileStyles] to the network. */
    private fun connectProfileStyles() {
        com.mediaviewer.util.ProfileStyles.init(platform.context)
        com.mediaviewer.util.ProfileStyles.fetcher = { did ->
            // Your own: through your signed-in server first (the same route
            // the save takes), then the public read everyone else gets.
            if (did == _bskyDid.value && _bskyLoggedIn.value) {
                runCatching { bskyRepo.getOwnProfileStyle(bskyToken, did) }.getOrElse { bskyRepo.getProfileStyle(did) }
            } else bskyRepo.getProfileStyle(did)
        }
        com.mediaviewer.util.ProfileStyles.saver = { style, onDone ->
            if (!_bskyLoggedIn.value) onDone("Not signed in")
            else viewModelScope.launch(ioDispatcher) {
                var result = bskyRepo.saveProfileStyle(bskyToken, _bskyDid.value, style)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    result = bskyRepo.saveProfileStyle(bskyToken, _bskyDid.value, style)
                }
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) com.mediaviewer.util.ProfileStyles.setOwn(_bskyDid.value, style)
                    onDone(result.exceptionOrNull()?.message)
                }
            }
        }
        com.mediaviewer.util.ProfileStyles.resumeOwnStatusClear()
        loadIconLooks()
        // Custom emoji live on your own PDS too (one record per emoji).
        com.mediaviewer.util.EmojiCloud.init(platform.context)
        com.mediaviewer.util.EmojiAccounts.init(platform.context)
        com.mediaviewer.ui.VideoVolume.init(platform.context)
        com.mediaviewer.util.MentionSuggest.account = { _bskyDid.value }
        com.mediaviewer.util.MentionSuggest.search = search@{ q ->
            if (!_bskyLoggedIn.value) return@search emptyList()
            bskyRepo.searchActorsTypeahead(bskyToken, _bskyDid.value, q).getOrNull().orEmpty()
                .filter { it.did != _bskyDid.value && it.viewer?.blocking == null && it.viewer?.blockedBy != true }
                .map {
                    com.mediaviewer.util.MentionSuggest.Candidate(
                        it.handle, mutual = it.viewer?.following != null && it.viewer.followedBy != null,
                        following = it.viewer?.following != null,
                        displayName = it.displayName.orEmpty()
                    )
                }
        }
        com.mediaviewer.util.EmojiCloud.remote = object : com.mediaviewer.util.EmojiCloud.Remote {
            private suspend fun <T> signedIn(call: suspend () -> T): T {
                if (!_bskyLoggedIn.value) error("Not signed in")
                return try { call() } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (isAuthError(e.message) && refreshBskyTokenIfPossible()) call() else throw e
                }
            }
            override suspend fun list(did: String) = signedIn { bskyRepo.listEmojiRecords(bskyToken, did) }
            override suspend fun create(did: String, name: String, png: ByteArray, hash: String, folder: String?) =
                signedIn { bskyRepo.createEmojiRecord(bskyToken, did, name, png, hash, folder) }
            override suspend fun delete(did: String, rkey: String, legacy: Boolean) = signedIn { bskyRepo.deleteEmojiRecord(bskyToken, did, rkey, legacy) }
            override suspend fun fetch(did: String, cid: String) = bskyRepo.fetchBlob(did, cid)
            override suspend fun getLayout(did: String) = signedIn { bskyRepo.getEmojiLayout(bskyToken, did) }
            override suspend fun putLayout(did: String, json: String) = signedIn { bskyRepo.putEmojiLayout(bskyToken, did, json) }
            override suspend fun records(did: String, collection: String) =
                signedIn { bskyRepo.syncListRecords(bskyToken, did, collection) }.map { it.rkey to it.value }
            override suspend fun putRecord(did: String, collection: String, rkey: String, record: Map<String, Any>) {
                signedIn { bskyRepo.syncPutRecord(bskyToken, did, collection, rkey, record, swap = null) }
            }
            override suspend fun deleteRecord(did: String, collection: String, rkey: String) =
                signedIn { bskyRepo.syncDeleteRecord(bskyToken, did, collection, rkey) }
            override suspend fun uploadBlob(did: String, png: ByteArray) = signedIn { bskyRepo.uploadEmojiBlob(bskyToken, png) }
            override suspend fun applyWrites(did: String, writes: List<Map<String, Any>>) =
                signedIn { bskyRepo.applyEmojiWrites(bskyToken, did, writes) }
        }
        com.mediaviewer.util.Moderation.init(platform.context)
        com.mediaviewer.util.Moderation.remote = moderationRemote()
        // This account uses Stellar (LEXICON.md section 11).
        com.mediaviewer.util.StellarDeclaration.init(platform.context)
        com.mediaviewer.util.StellarDeclaration.remote = object : com.mediaviewer.util.StellarDeclaration.Remote {
            override suspend fun has(did: String): Boolean? = try {
                bskyRepo.publicRecord(did, com.mediaviewer.util.StellarDeclaration.COLLECTION, com.mediaviewer.util.StellarDeclaration.RKEY); true
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                // (A PDS answers a record that isn't there with 400.)
                if (e.message == "Record 400") false else null
            }
            override suspend fun put(did: String, record: Map<String, Any>) {
                withBskySession { token -> runCatching { bskyRepo.syncPutRecord(token, did, com.mediaviewer.util.StellarDeclaration.COLLECTION, com.mediaviewer.util.StellarDeclaration.RKEY, record, swap = null) } }.getOrThrow()
            }
        }
        // Themes people publish.
        com.mediaviewer.util.ThemeCloud.remote = object : com.mediaviewer.util.ThemeCloud.Remote {
            override val did: String get() = if (_bskyLoggedIn.value) _bskyDid.value else ""
            private suspend fun <T> signedIn(call: suspend (String) -> T): T = withBskySession { token -> runCatching { call(token) } }.getOrThrow()
            override suspend fun put(rkey: String, record: Map<String, Any>) { signedIn { bskyRepo.syncPutRecord(it, did, com.mediaviewer.util.ThemeCloud.COLLECTION, rkey, record, swap = null) } }
            override suspend fun delete(rkey: String) { signedIn { bskyRepo.syncDeleteRecord(it, did, com.mediaviewer.util.ThemeCloud.COLLECTION, rkey) } }
            override suspend fun upload(bytes: ByteArray, mime: String) = signedIn { bskyRepo.syncUploadBlob(it, bytes, mime) }
            override suspend fun record(did: String, rkey: String) = bskyRepo.publicRecord(did, com.mediaviewer.util.ThemeCloud.COLLECTION, rkey)
            override suspend fun blob(did: String, cid: String) = bskyRepo.fetchBlob(did, cid)
            override suspend fun browse(cursor: String?, uri: String?) = withContext(ioDispatcher) { appView.themes(cursor, uri).let { it.body() ?: error("Couldn't reach Stellar (${it.code()})") } }
        }
        com.mediaviewer.util.ThemeCloud.say = { showToast(it) }
        // Everyone's tags, and this account's part of them.
        com.mediaviewer.util.TagCloud.init(platform.context)
        com.mediaviewer.util.TagCloud.remote = object : com.mediaviewer.util.TagCloud.Remote {
            override val did: String get() = _bskyDid.value
            private suspend fun <T> signedIn(call: suspend (String) -> T): T = withBskySession { token -> runCatching { call(token) } }.getOrThrow()
            override suspend fun get(rkey: String) = signedIn { bskyRepo.stellarRecord(it, did, com.mediaviewer.util.TagCloud.COLLECTION, rkey) }
            override suspend fun put(rkey: String, record: Map<String, Any>) { signedIn { bskyRepo.syncPutRecord(it, did, com.mediaviewer.util.TagCloud.COLLECTION, rkey, record, swap = null) } }
            override suspend fun delete(rkey: String) { signedIn { bskyRepo.syncDeleteRecord(it, did, com.mediaviewer.util.TagCloud.COLLECTION, rkey) } }
            private var ready = ""
            override suspend fun putPrivately(space: String, rkey: String, record: Map<String, Any>) {
                val of = did
                if (ready != space) { signedIn { bskyRepo.spaceEnsure(it, of, space) }; ready = space }
                signedIn { bskyRepo.spacePutRecord(it, space, of, com.mediaviewer.util.TagCloud.AI, rkey, record) }
            }
            override suspend fun count(key: String, posts: List<Map<String, Any>>) {
                com.mediaviewer.util.Moderation.remote?.send("aiTags") {
                    put("key", kotlinx.serialization.json.JsonPrimitive(key))
                    put("posts", com.mediaviewer.json.StellarJson.default.parseToJsonElement(com.mediaviewer.json.anyToJsonString(posts)))
                } ?: error("Not ready")
            }
            override suspend fun tags(uri: String) = withContext(ioDispatcher) { appView.tagged(uri).body() }
        }
        com.mediaviewer.util.AiTagDatasetImport.init(platform.context)
        com.mediaviewer.util.AiTagDatasetImport.remote = object : com.mediaviewer.util.AiTagDatasetImport.Remote {
            override val did: String get() = _bskyDid.value
            override suspend fun putPrivately(space: String, rkey: String, record: Map<String, Any>) {
                com.mediaviewer.util.TagCloud.remote?.putPrivately(space, rkey, record) ?: error("Not ready")
            }
            override suspend fun count(key: String, posts: List<Map<String, Any>>) {
                val token = withBskySession { bskyRepo.stellarToken(it, _bskyDid.value, "aiTags") }.getOrThrow()
                val body = kotlinx.serialization.json.buildJsonObject {
                    put("key", kotlinx.serialization.json.JsonPrimitive(key))
                    put("posts", com.mediaviewer.json.StellarJson.default.parseToJsonElement(com.mediaviewer.json.anyToJsonString(posts)))
                }
                val resp = withContext(ioDispatcher) { appView.mod("aiTags", token, body) }
                if (resp.isSuccessful) return
                val message = resp.errorBody()?.string()?.let { runCatching { com.mediaviewer.json.StellarJson.default.decodeFromString<com.mediaviewer.network.ModError>(it).error }.getOrNull() }?.ifBlank { null }
                    ?: "Couldn't reach Stellar (${resp.code()})"
                val retry = resp.headers()["Retry-After"]?.trim()?.toLongOrNull()?.times(1000)
                throw com.mediaviewer.util.AiTagDatasetImport.CallFailed(resp.code(), retry, message)
            }
            override fun read(uri: com.mediaviewer.platform.PlatformUri) = platform.readTextFromUri(uri)
        }
        com.mediaviewer.util.TagNames.ask = { start -> runCatching { withContext(ioDispatcher) { appView.tags(start).body() } }.getOrNull() }
        com.mediaviewer.util.TagCloud.onError = { showToast(it) }
        com.mediaviewer.tagging.AiTaggers.onTagged = { item, tags ->
            com.mediaviewer.util.TagCloud.found(item.postUri, tags).also { shared ->
                // (On the post straight away, though everyone else's search has it tomorrow.)
                if (shared) {
                    val found = tags.mapNotNull { com.mediaviewer.util.TagCloud.clean(it) }
                    fun Map<String, List<String>>.with(all: List<String>) = (this - item.postUri + (item.postUri to all)).entries.toList().takeLast(300).associate { it.key to it.value }
                    foundTags = foundTags.with(found)
                    cloudTags = cloudTags.with((cloudTags[item.postUri].orEmpty() + found).distinct())
                }
            }
        }
        // What's left of public bookmark folders (they're all private now).
        com.mediaviewer.util.PublicFolders.remote = object : com.mediaviewer.util.PublicFolders.Remote {
            override val did: String get() = _bskyDid.value
            private suspend fun signedIn(call: suspend () -> Result<Unit>) {
                if (!_bskyLoggedIn.value) error("Not signed in")
                val r = call()
                if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) call().getOrThrow() else r.getOrThrow()
            }
            override suspend fun delete(rkey: String) = signedIn { bskyRepo.deletePublicFolder(bskyToken, _bskyDid.value, rkey) }
            override suspend fun list(did: String): List<Pair<String, kotlinx.serialization.json.JsonObject>> {
                val token = bskyToken.takeIf { _bskyLoggedIn.value && it.isNotBlank() }
                return try { bskyRepo.listRecordValues(token, did, com.mediaviewer.util.PublicFolders.COLLECTION) } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (token != null && isAuthError(e.message) && refreshBskyTokenIfPossible()) bskyRepo.listRecordValues(bskyToken, did, com.mediaviewer.util.PublicFolders.COLLECTION)
                    else throw e
                }
            }
        }
        // A profile's Home tab: one plain record per feed on your own PDS.
        com.mediaviewer.util.ProfileHome.onError = { msg -> _errorMessage.value = msg }
        com.mediaviewer.util.ProfileHome.remote = object : com.mediaviewer.util.ProfileHome.Remote {
            override val did: String get() = _bskyDid.value
            private suspend fun signedIn(call: suspend () -> Result<Unit>) {
                if (!_bskyLoggedIn.value) error("Not signed in")
                val r = call()
                if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) call().getOrThrow() else r.getOrThrow()
            }
            override suspend fun put(rkey: String, record: Map<String, Any>) = signedIn { bskyRepo.putProfileHomeFeed(bskyToken, _bskyDid.value, rkey, record) }
            override suspend fun delete(rkey: String) = signedIn { bskyRepo.deleteProfileHomeFeed(bskyToken, _bskyDid.value, rkey) }
            override suspend fun list(did: String): List<Pair<String, kotlinx.serialization.json.JsonObject>> {
                val token = bskyToken.takeIf { _bskyLoggedIn.value && it.isNotBlank() }
                return try { bskyRepo.listRecordValues(token, did, com.mediaviewer.util.ProfileHome.COLLECTION) } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (token != null && isAuthError(e.message) && refreshBskyTokenIfPossible()) bskyRepo.listRecordValues(bskyToken, did, com.mediaviewer.util.ProfileHome.COLLECTION)
                    else throw e
                }
            }
        }
        // Status history lives on your own PDS (one record per status).
        com.mediaviewer.util.StatusHistory.remote = object : com.mediaviewer.util.StatusHistory.Remote {
            private suspend fun <T> signedIn(call: suspend () -> T): T {
                if (!_bskyLoggedIn.value) error("Not signed in")
                return try { call() } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (isAuthError(e.message) && refreshBskyTokenIfPossible()) call() else throw e
                }
            }
            override suspend fun list(did: String) = signedIn { bskyRepo.listStatusHistory(bskyToken, did) }
            override suspend fun add(did: String, entry: com.mediaviewer.util.StatusHistory.Entry) = signedIn { bskyRepo.addStatusHistory(bskyToken, did, entry) }
            override suspend fun delete(did: String, rkey: String) = signedIn { bskyRepo.deleteStatusHistory(bskyToken, did, rkey) }
        }
        // Private Sync: this device's private data, in a private space on your PDS.
        com.mediaviewer.util.PrivateSync.init(platform.context)
        com.mediaviewer.util.PrivateSync.remote = object : com.mediaviewer.util.PrivateSync.Remote {
            private suspend fun <T> signedIn(call: suspend () -> T): T {
                if (!_bskyLoggedIn.value) error("Not signed in")
                return try { call() } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException || e is com.mediaviewer.util.PrivateSync.SwapFailed) throw e
                    if (isAuthError(e.message) && refreshBskyTokenIfPossible()) call() else throw e
                }
            }
            override suspend fun get(did: String, collection: String, rkey: String) =
                signedIn { bskyRepo.syncGetRecord(bskyToken, did, collection, rkey) }
            override suspend fun put(did: String, collection: String, rkey: String, record: Map<String, Any>, swap: String?) =
                signedIn { bskyRepo.syncPutRecord(bskyToken, did, collection, rkey, record, swap) }
            override suspend fun list(did: String, collection: String) = signedIn { bskyRepo.syncListRecords(bskyToken, did, collection) }
            override suspend fun delete(did: String, collection: String, rkey: String) = signedIn { bskyRepo.syncDeleteRecord(bskyToken, did, collection, rkey) }
            override suspend fun upload(bytes: ByteArray) = signedIn { bskyRepo.syncUploadBlob(bskyToken, bytes) }
            override suspend fun blob(did: String, cid: String) = bskyRepo.fetchBlob(did, cid)
            override suspend fun spaceEnsure(did: String, space: String) = signedIn { bskyRepo.spaceEnsure(bskyToken, did, space) }
            override suspend fun spaceGet(space: String, did: String, collection: String, rkey: String) =
                signedIn { bskyRepo.spaceGetRecord(bskyToken, space, did, collection, rkey) }
            override suspend fun spacePut(space: String, did: String, collection: String, rkey: String, record: Map<String, Any>) =
                signedIn { bskyRepo.spacePutRecord(bskyToken, space, did, collection, rkey, record) }
            override suspend fun spaceBlob(space: String, did: String, cid: String) = signedIn { bskyRepo.spaceGetBlob(bskyToken, space, did, cid) }
        }
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(_bskyLoggedIn, _bskyDid) { inn, did -> if (inn) did else "" }
                .distinctUntilChanged()
                .collect { did ->
                    com.mediaviewer.util.PrivateSync.start(did)
                    // Each signed-in account has its own emoji library.
                    if (did.isNotBlank()) launch(ioDispatcher) {
                        runCatching { com.mediaviewer.util.EmojiStore.get(platform.context).useAccount(did) }
                        // Settle whose this device's pre-per-account data
                        // is (the folders, drafts, notes and the rest from
                        // before they were kept apart, or put under the
                        // wrong account's keys by the first version that
                        // kept them apart). By proof only: entry ids out
                        // of this account's own records — its public
                        // folders, listed off its PDS through the same
                        // signed-in path Private Sync itself uses (an
                        // earlier version of this read them through the
                        // public-folder reader, which came back empty on
                        // a real device and left the check with nothing
                        // to prove with) — or, when it's the only
                        // account this device has ever had, there's
                        // nobody else it could be. (The account's synced
                        // vault copy is deliberately not evidence: a
                        // vault written during a mix-up can itself hold
                        // another account's data, and two accounts
                        // "proving" the same set with it dragged the set
                        // back and forth between them.)
                        try {
                            val sole = (_otherBskyAccounts.value.map { it.did } + did).distinct().size <= 1
                            val published = runCatching {
                                com.mediaviewer.util.PrivateSync.remote?.list(did, com.mediaviewer.util.PublicFolders.COLLECTION)
                                    ?.mapTo(HashSet()) { it.rkey } ?: emptySet()
                            }.getOrDefault(emptySet())
                            val evidence = mapOf(
                                "your published folders" to published
                            )
                            if (_bskyDid.value == did) {
                                com.mediaviewer.util.LocalData.resolveLegacyData(did, evidence, sole)
                                // (Now its public folders can become private ones.)
                                com.mediaviewer.util.PublicFolders.settled = did
                            }
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            com.mediaviewer.util.LocalData.legacyCheckFailed(e.message ?: e.toString())
                        }
                    }
                }
        }
        com.mediaviewer.util.ProfileStyles.pronounsSaver = { pronouns, onDone ->
            if (!_bskyLoggedIn.value) onDone("Not signed in")
            else viewModelScope.launch(ioDispatcher) {
                var result = bskyRepo.setPronouns(bskyToken, _bskyDid.value, pronouns)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) result = bskyRepo.setPronouns(bskyToken, _bskyDid.value, pronouns)
                withContext(Dispatchers.Main) {
                    if (result.isSuccess) {
                        val p = pronouns.trim()
                        _selfProfile.value = _selfProfile.value?.copy(pronouns = p)
                        _profileOverlay.value?.takeIf { it.author.did == _bskyDid.value }?.let { o -> _profileOverlay.value = o.copy(profile = o.profile?.copy(pronouns = p)) }
                    }
                    onDone(result.exceptionOrNull()?.message)
                }
            }
        }
        com.mediaviewer.util.ProfileStyles.bannerUploader = { uri, onDone ->
            if (!_bskyLoggedIn.value) onDone(null, "Not signed in")
            else viewModelScope.launch(ioDispatcher) {
                var result = bskyRepo.uploadBannerVideo(bskyToken, platform.context, uri)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    result = bskyRepo.uploadBannerVideo(bskyToken, platform.context, uri)
                }
                withContext(Dispatchers.Main) { onDone(result.getOrNull(), result.exceptionOrNull()?.message) }
            }
        }
    }

    // ── Archive (supporters) ────────────────────────────────────────────
    /** True while a post is being archived or added back. */
    private val _archiveBusy = MutableStateFlow(false)
    val archiveBusy: StateFlow<Boolean> = _archiveBusy

    /** More → Archive: the post on screen leaves your profile and is kept
     *  on this device only (Launchpad → Archived). */
    fun archiveCurrentPost() {
        val item = currentItem.value ?: return
        if (isE621(item) || _archiveBusy.value) return
        if (item.postUri.isBlank() || item.author.did != _bskyDid.value) return
        if (!com.mediaviewer.util.Supporter.active) { com.mediaviewer.util.Supporter.openPage(); return }
        _archiveBusy.value = true
        showToast("Archiving…")
        viewModelScope.launch(ioDispatcher) {
            com.mediaviewer.util.PostArchive.init(platform.context)
            bskyRepo.archivePost(bskyToken, _bskyDid.value, platform.context, item)
                .onSuccess { archived ->
                    withContext(Dispatchers.Main) {
                        com.mediaviewer.util.PostArchive.add(archived)
                        // (Its own replies went with it.)
                        val gone = archived.thread.map { it.uri }.toSet() + item.postUri
                        val remaining = _mediaItems.value.filterNot { it.postUri in gone }
                        _mediaItems.value = remaining
                        _currentIndex.value = _currentIndex.value.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
                    }
                    showToast(if (archived.thread.isEmpty()) "Post archived" else "Post and ${archived.thread.size} replies archived")
                }
                .onFailure { _errorMessage.value = "Couldn't archive the post: ${it.message}" }
            _archiveBusy.value = false
        }
    }

    /** Launchpad → Archived: every archived post, in Explore's layout. The
     *  Hub stays underneath and comes back when the page is left. */
    fun openArchive() {
        if (!_bskyLoggedIn.value) return
        com.mediaviewer.util.PostArchive.init(platform.context)
        tapHaptic()
        if (profileFeedReturn == null || !isProfileFeedActive()) {
            profileFeedReturn = ProfileFeedReturn(
                _authorFeedState.value, _mediaItems.value, _currentIndex.value, feedCursor,
                activeFeedMode, activeFeedActorDid, _selectedFeedUri.value, _screenState.value
            )
        }
        val pseudo = AuthorInfo(_bskyDid.value, PROFILE_FEED_HANDLE_PREFIX + "stellar-archive://posts", "Archived", null)
        val cur = _authorFeedState.value
        _authorFeedState.value = cur?.copy(author = pseudo) ?: AuthorFeedSavedState(
            author = pseudo, items = _mediaItems.value, currentIndex = _currentIndex.value,
            cursor = feedCursor, feedUri = _selectedFeedUri.value
        )
        feedLoadGeneration++
        feedCursor = null
        isLoadingMore = false
        activeFeedMode = ActiveFeedMode.EXTERNAL
        activeFeedActorDid = null
        // (Nothing to page through: the archive is all on this device.)
        externalFeedUri = null
        _mediaItems.value = com.mediaviewer.util.PostArchive.itemsFor(_bskyDid.value)
        _currentIndex.value = 0
        _navDirection.value = 0
        _isLoading.value = false
        // Over the profile it was opened from (Back brings the profile back).
        _profileOverlay.value?.let { if (!it.hidden) _profileOverlay.value = it.copy(hidden = true) }
        _screenState.value = ScreenState.GRID
    }

    /** "Add to Profile" on an archived post: it goes back up as it was. */
    fun restoreArchivedCurrentPost() {
        val item = currentItem.value ?: return
        if (_archiveBusy.value) return
        com.mediaviewer.util.PostArchive.init(platform.context)
        val archived = com.mediaviewer.util.PostArchive.find(item)
        if (archived == null) { showToast("This archived post couldn't be found on this device"); return }
        if (!_bskyLoggedIn.value) { showToast("Sign in to add it back"); return }
        _archiveBusy.value = true
        showToast("Adding to Profile…")
        viewModelScope.launch(ioDispatcher) {
            var result = try {
                bskyRepo.restoreArchivedPost(bskyToken, _bskyDid.value, platform.context, archived)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Result.failure(e)
            }
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.restoreArchivedPost(bskyToken, _bskyDid.value, platform.context, archived)
            }
            _archiveBusy.value = false
            result.onSuccess {
                withContext(Dispatchers.Main) {
                    bskyRepo.discardArchivedPost(platform.context, archived)
                    val remaining = _mediaItems.value.filterNot { it.id == item.id }
                    _mediaItems.value = remaining
                    _currentIndex.value = _currentIndex.value.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
                    // Nothing left to look at: back to the grid (then the Hub).
                    if (remaining.isEmpty()) _screenState.value = ScreenState.GRID
                }
                showToast("Added back to your profile")
            }.onFailure {
                // (A toast as well: the error banner belongs to the feed page.)
                showToast("Couldn't add the post back: ${it.message}")
                _errorMessage.value = "Couldn't add the post back: ${it.message}"
            }
        }
    }

    /** Deletes the archived post on screen for good. */
    fun deleteArchivedCurrentPost() {
        val item = currentItem.value ?: return
        val archived = com.mediaviewer.util.PostArchive.find(item) ?: return
        bskyRepo.discardArchivedPost(platform.context, archived)
        val remaining = _mediaItems.value.filterNot { it.id == item.id }
        _mediaItems.value = remaining
        _currentIndex.value = _currentIndex.value.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
        if (remaining.isEmpty()) _screenState.value = ScreenState.GRID
        showToast("Archived post deleted")
    }

    // ── "Show more/less like this" (item 4) ─────────────────────────────────
    // Sends Bluesky's own feed-personalization interaction signal for
    // whichever post is currently on screen back to the AppView, which
    // forwards it on to the feed generator that actually supplied it.
    // Fire-and-forget from the UI's point of view — there's no per-post state
    // to reflect back (unlike like/repost/bookmark), so a failure here is
    // silent aside from the error banner; nothing needs reverting.
    fun sendShowMoreLikeThisForCurrentItem(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) return
        // (Asked for where the feed can't be told: the shortcuts wheel's and the
        // Timeline sub-tab's button is there all the same, dimmed.)
        if (!supportsFeedInteractions.value) { showToast(com.mediaviewer.i18n.tr("This feed doesn't support this feature")); return }
        val generatorDid = _selectedFeedUri.value?.let { _feedGeneratorDid.value[it] }
        viewModelScope.launch(ioDispatcher) {
            withBskySession { bskyRepo.sendFeedInteraction(it, _bskyDid.value, item.postUri, wantMore = true, feedContext = item.feedContext, generatorDid = generatorDid) }
                .onSuccess { showToast("Showing more like this") }
                .onFailure { _errorMessage.value = "Couldn't send feedback: ${it.message}" }
        }
    }

    fun sendShowLessLikeThisForCurrentItem(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) return
        // (Asked for where the feed can't be told: the shortcuts wheel's and the
        // Timeline sub-tab's button is there all the same, dimmed.)
        if (!supportsFeedInteractions.value) { showToast(com.mediaviewer.i18n.tr("This feed doesn't support this feature")); return }
        val generatorDid = _selectedFeedUri.value?.let { _feedGeneratorDid.value[it] }
        viewModelScope.launch(ioDispatcher) {
            withBskySession { bskyRepo.sendFeedInteraction(it, _bskyDid.value, item.postUri, wantMore = false, feedContext = item.feedContext, generatorDid = generatorDid) }
                .onSuccess { showToast("Showing less like this") }
                .onFailure { _errorMessage.value = "Couldn't send feedback: ${it.message}" }
        }
    }

    // ── "Add account to list" from the interaction bar's More menu (item 4) ──
    // Same underlying picker/flow as the existing auto-add-on-follow feature
    // (see openListPicker above) — just manually triggered for whichever
    // post's author is currently on screen, instead of automatically after a
    // follow.
    fun openListPickerForCurrentAuthor(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) return
        openListPicker(item.author.did)
    }

    /** Feature request #6: the profile page's "Add To" interaction-bar
     *  button — same list-picker sheet as [openListPickerForCurrentAuthor],
     *  just for whichever profile is currently open rather than the
     *  currently-open post's author. */
    fun openListPickerForProfile(did: String) {
        if (_appMode.value != AppMode.BLUESKY) return
        openListPicker(did)
    }

    // ── Stellar's own moderation (see util/Moderation) ─────────────────────────

    private fun moderationRemote() = object : com.mediaviewer.util.Moderation.Remote {
        private fun <T> com.mediaviewer.network.Response<T>.orSay(): T = body() ?: error(
            errorBody()?.string()?.let { runCatching { com.mediaviewer.json.StellarJson.default.decodeFromString<com.mediaviewer.network.ModError>(it).error }.getOrNull() }?.ifBlank { null } ?: "Couldn't reach Stellar (${code()})"
        )
        private suspend fun token(name: String): String =
            withBskySession { bskyRepo.stellarToken(it, _bskyDid.value, name) }.getOrThrow()
        private suspend fun ask(name: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
            withContext(ioDispatcher) { appView.mod(name, token(name), kotlinx.serialization.json.buildJsonObject(body)).orSay() }

        override suspend fun limits(did: String) = appView.limits(did).orSay().actions
        override suspend fun actions(cursor: Long?) = appView.modActions(cursor).orSay().let { it.actions to it.cursor }
        override suspend fun me() = withContext(ioDispatcher) { appView.modMe(token("me")).orSay() }
        override suspend fun history(cursor: Long?) = ask("history") { put("cursor", kotlinx.serialization.json.JsonPrimitive(cursor)) }.let { it.actions to it.cursor }
        override suspend fun reports() = ask("reports").reports
        override suspend fun appeals() = ask("appeals").appeals
        override suspend fun people() = ask("people").let { it.people to it.waiting }
        override suspend fun tagger(did: String) = ask("tagger") { put("did", kotlinx.serialization.json.JsonPrimitive(did)) }
        override suspend fun judged(post: String) = ask("judged") { put("post", kotlinx.serialization.json.JsonPrimitive(post)) }.decisions
        override suspend fun addedBy(post: String, tags: List<String>) = ask("addedBy") {
            put("post", kotlinx.serialization.json.JsonPrimitive(post)); put("tags", kotlinx.serialization.json.JsonArray(tags.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }.added
        override suspend fun votes(actions: List<Long>) =
            ask("voted") { put("actions", kotlinx.serialization.json.JsonArray(actions.map { kotlinx.serialization.json.JsonPrimitive(it) })) }.votes.associate { it.action to it.agree }
        override suspend fun send(name: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) { ask(name, body) }
        override suspend fun accounts(dids: List<String>) = withContext(ioDispatcher) { bskyRepo.fetchAuthorInfos(bskyToken, dids).values.toList() }
        override suspend fun search(name: String) = withContext(ioDispatcher) {
            bskyRepo.searchActorsTypeahead(bskyToken, _bskyDid.value, name).getOrThrow().map { AuthorInfo(did = it.did, handle = it.handle, displayName = it.displayName ?: it.handle, avatarUrl = it.avatar) }
        }
    }

    /** The same for tagging and voting on tags, which a new account can't yet either. */
    private suspend fun stoppedFromTags(limit: com.mediaviewer.util.ModLimit = com.mediaviewer.util.ModLimit.TAGGING): Boolean {
        val left = com.mediaviewer.util.Moderation.tagsInMs
        if (left <= 0) return stoppedFrom(limit)
        val days = left / 86_400_000L
        showToast(com.mediaviewer.i18n.tr(if (days < 1) "Accounts less than a week old can't tag yet. Yours can in less than a day." else "Accounts less than a week old can't tag yet. Yours can in ${days + 1} days."))
        return true
    }

    /** Says so, and is true, when this account may not do [limit] just now. */
    private suspend fun stoppedFrom(limit: com.mediaviewer.util.ModLimit): Boolean {
        if (!com.mediaviewer.util.Moderation.stops(limit)) return false
        showToast(com.mediaviewer.i18n.tr(when (limit) {
            com.mediaviewer.util.ModLimit.COMMENTING -> "Your account can't comment right now"
            com.mediaviewer.util.ModLimit.TAGGING -> "Your account can't tag right now"
            com.mediaviewer.util.ModLimit.VOTING -> "Your account can't vote right now"
            else -> "Your account can't post right now"
        }))
        return true
    }

    /** Settings › Transparency, a report: the post it's about, in front. */
    suspend fun postForModeration(uri: String): MediaItem? =
        withContext(ioDispatcher) { runCatching { bskyRepo.getPostItems(bskyToken, _bskyDid.value, listOf(uri)) }.getOrNull()?.firstOrNull() }

    /** The same for many of them, 25 to a request. */
    suspend fun postsForModeration(uris: List<String>): List<MediaItem> = withContext(ioDispatcher) {
        uris.chunked(25).flatMap { some -> runCatching { bskyRepo.getPostItems(bskyToken, _bskyDid.value, some) }.getOrDefault(emptyList()) }.distinctBy { it.id }
    }

    // ── Reporting (Bluesky moderation) ─────────────────────────────────────────

    private val _reportTarget = MutableStateFlow<com.mediaviewer.model.ReportTarget?>(null)
    /** What the Report popup is open for (null = closed). */
    val reportTarget: StateFlow<com.mediaviewer.model.ReportTarget?> = _reportTarget
    private val _reportSubmitting = MutableStateFlow(false)
    val reportSubmitting: StateFlow<Boolean> = _reportSubmitting

    /** The post on screen's More → Report. */
    fun openReportForCurrentPost(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item) || item.postUri.isBlank() || item.postCid.isBlank()) return
        _reportTarget.value = com.mediaviewer.model.ReportTarget(
            author = item.author, postUri = item.postUri, postCid = item.postCid,
            postThumbUrl = item.thumbUrl.ifBlank { item.mediaUrl.takeUnless { item.isVideo }.orEmpty() },
            postText = item.text
        )
    }

    /** A profile page's More → Report. */
    fun openReportForProfile(author: AuthorInfo) {
        if (author.did.isBlank()) return
        _reportTarget.value = com.mediaviewer.model.ReportTarget(author = author, fromProfile = true)
    }

    /** A theme in Browse Themes. (Only Stellar's admins can do something about one.) */
    fun openReportForTheme(author: AuthorInfo, uri: String) {
        _reportTarget.value = com.mediaviewer.model.ReportTarget(author = author, postUri = uri, fromProfile = true)
    }

    /** A tag under the post on screen, by each name it was given. */
    fun openReportForTag(tag: List<String>) {
        val item = currentItem.value ?: return
        if (isE621(item) || item.postUri.isBlank()) return
        _reportTarget.value = com.mediaviewer.model.ReportTarget(
            author = item.author, postUri = item.postUri, tag = tag, postThumbUrl = item.thumbUrl.ifBlank { item.mediaUrl.takeUnless { item.isVideo }.orEmpty() }
        )
    }

    fun dismissReport() {
        if (_reportSubmitting.value) return
        _reportTarget.value = null
    }

    /** [toStellar]: to Stellar's admins, and not to Bluesky's moderators. */
    fun submitReport(reason: com.mediaviewer.model.ReportReason, details: String, toStellar: Boolean = false) {
        val target = _reportTarget.value ?: return
        if (_reportSubmitting.value) return
        _reportSubmitting.value = true
        if (toStellar) {
            viewModelScope.launch {
                val words = listOf(reason.title, details).filter { it.isNotBlank() }.joinToString(": ").take(1000)
                val sent = runCatching {
                    if (target.tag.isNotEmpty()) com.mediaviewer.util.Moderation.reportTag(target.postUri.orEmpty(), target.tag, words)
                    else com.mediaviewer.util.Moderation.report(target.author.did, target.postUri?.takeIf { "/app.bsky.feed.post/" in it || target.isTheme }, words)
                }
                _reportSubmitting.value = false
                if (sent.isSuccess) { _reportTarget.value = null; tapHaptic(); showToast(com.mediaviewer.i18n.tr("Report sent to Stellar's admins")) }
                else showToast("Couldn't send the report: ${sent.exceptionOrNull()?.message}")
            }
            return
        }
        viewModelScope.launch(ioDispatcher) {
            suspend fun send(): Result<Unit> =
                if (target.postUri != null && target.postCid != null)
                    bskyRepo.reportPost(bskyToken, target.postUri, target.postCid, reason, details)
                else bskyRepo.reportAccount(bskyToken, target.author.did, reason, details)
            var result = send()
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message)) {
                if (refreshBskyTokenIfPossible()) result = send()
            }
            _reportSubmitting.value = false
            result.onSuccess {
                _reportTarget.value = null
                tapHaptic()
                showToast("Report sent to Bluesky's moderators. Thank you!")
            }.onFailure {
                showToast("Couldn't send the report: ${it.message}")
            }
        }
    }

    // ── Quote repost (item 5) ──────────────────────────────────────────────────

    fun openQuoteRepost(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) return
        if (!isE621(item) && blocksViewer(item)) { showToast("This user has you blocked"); return }
        _quoteRepostTarget.value = item
    }

    fun dismissQuoteRepost() {
        if (_quoteRepostSubmitting.value) return
        _quoteRepostTarget.value = null
    }

    fun submitQuoteRepost(text: String) {
        val item = _quoteRepostTarget.value ?: return
        if (_quoteRepostSubmitting.value) return
        viewModelScope.launch(ioDispatcher) {
            if (stoppedFrom(com.mediaviewer.util.ModLimit.POSTING)) return@launch
            _quoteRepostSubmitting.value = true
            val emojiStore = runCatching { val store = com.mediaviewer.util.EmojiStore.get(platform.context); store.useAccount(_bskyDid.value); store }.getOrNull()
            bskyRepo.quoteRepost(bskyToken, _bskyDid.value, text, item.postUri, item.postCid, emojiStore = emojiStore)
                .onSuccess {
                    _quoteRepostSubmitting.value = false
                    _quoteRepostTarget.value = null
                    updateItem(item) { it.copy(isQuoteReposted = true) }
                    showToast("Quote reposted")
                }
                .onFailure {
                    _quoteRepostSubmitting.value = false
                    _errorMessage.value = "Quote repost failed: ${it.message}"
                }
        }
    }

    // ── DMs / Send popup (item 6) ──────────────────────────────────────────────

    // Bug fix (this session): "Mutuals"/dmConversations autoloading was
    // reported as inconsistent — sometimes populated on cold start, often
    // not, only reliably fixed by manually opening the Send Post popup.
    // Root cause: at cold start, MainViewModel's init block fires off
    // loadDmConversations(silent=true) AND preloadFriendsFeed() (which
    // *also* independently loads dmConversations if empty) essentially
    // simultaneously, alongside loadFeed/loadAvailableFeeds/
    // prefetchUserLists/loadSelfProfile — six-plus concurrent network calls
    // at once, several of which (getMutuals) themselves fan out into
    // multiple paginated follows/followers requests. Any one of those
    // hitting a transient failure (timeout, 429, connection hiccup — much
    // more likely under this much simultaneous cold-start load) silently
    // resolved to an empty list via loadDmRecipients' getOrDefault, and
    // nothing ever retried afterward unless the user happened to trigger
    // openSendPopup(), which re-checked "isEmpty -> reload" and got a clean
    // shot at it (by then, the cold-start network storm had settled).
    // Two-part fix: (1) a mutex makes concurrent callers actually wait for
    // and share one in-flight load instead of racing duplicate requests
    // that make the congestion worse, and (2) the Hub's AT Protocol page
    // now also calls ensureDmConversationsLoaded() itself (see
    // AtProtocolPageContent's LaunchedEffect in SettingsSheet.kt) the same
    // way it already self-heals friendsReviews/liveFriends — so simply
    // opening the Hub is itself a retry, not just something that works if
    // you happen to open Send Post.
    // (dmConversationsMutex is declared near the top of the class, so it
    // exists before any init block can start work that uses it.)

    // Bug fix (see the init-block cache-hydration comment above): a plain
    // Gson().fromJson would throw — and, wrapped in runCatching, silently
    // discard the *entire* cached list — the moment any single cached
    // AuthorInfo/DmConversation object doesn't line up with the current
    // data class shape (a field renamed/added since that cache was written
    // by an older build). This lenient reader defaults every field instead
    // of leaving that to Gson's normal reflective (and much stricter about
    // matching the JSON exactly) deserialization, the same fix already
    // applied to LeafletBlog's own cache reader above.
    // Missing keys fall back to each field's default (AuthorInfo /
    // DmConversation declare defaults for every field), so older caches
    // still read — what the custom Gson deserializers used to do.
    private fun decodeDmCache(json: String?): List<DmConversation> =
        json?.takeIf { it.isNotBlank() }?.let { com.mediaviewer.json.StellarJson.default.decodeFromString<List<DmConversation>>(it) } ?: emptyList()

    /** True once this session's full chat + mutuals load has succeeded.
     *  (The list shown at launch can be the on-disk copy, which mustn't
     *  count as loaded — it stopped the Mutuals row ever refreshing.) */
    @kotlin.concurrent.Volatile private var dmFreshLoaded = false

    private suspend fun ensureDmConversationsLoadedSuspend(silent: Boolean) {
        if (dmFreshLoaded) return
        dmConversationsMutex.withLock {
            // Re-check inside the lock: another caller may have already
            // finished loading while we were waiting for the lock.
            if (dmFreshLoaded) return@withLock
            loadDmConversationsBlocking(silent)
        }
    }

    fun loadDmConversations(silent: Boolean = false) {
        if (!_bskyLoggedIn.value) return
        viewModelScope.launch(ioDispatcher) { ensureDmConversationsLoadedSuspend(silent) }
    }

    /** Public, fire-and-forget entry point for the Hub's AT Protocol page to
     *  call every time it composes — no-ops instantly if already loaded or
     *  already in flight (via the mutex + isNotEmpty check above), so it's
     *  cheap to call unconditionally and gives the Mutuals row a real chance
     *  to self-heal if the cold-start load happened to fail. */
    fun ensureDmConversationsLoaded() {
        if (!_bskyLoggedIn.value) return
        viewModelScope.launch(ioDispatcher) { ensureDmConversationsLoadedSuspend(silent = true) }
    }

    // Feature (this session): Mutuals/Latest Reviews/Livestreams used to
    // only get ONE chance to load automatically — the single attempt fired
    // at cold start/login — with the Hub's own AT Protocol page composing
    // being the only other thing that ever retried it (via
    // ensureDmConversationsLoaded/loadFriendsReviewsIfNeeded/
    // loadLiveFriendsIfNeeded above). If that one cold-start attempt lost
    // the race against the rest of the app-launch network storm and failed
    // silently, and the user never happened to open the Hub, it simply
    // never loaded — no matter how long the app stayed open on the feed or
    // anywhere else. This starts a small set of background retry loops the
    // moment the user's logged in, entirely on viewModelScope — the same
    // ViewModel-lifetime scope every other background load in this app
    // already uses, which lives for as long as the Activity does (this
    // ViewModel is obtained via `by viewModels()` at the Activity level in
    // MainActivity, not scoped to any individual screen/composable), so it
    // is NOT tied to, and does not get cancelled or paused by, navigating
    // between the feed, Grid, Comments, or Hub — it runs identically no
    // matter which screen is currently showing, exactly like loadFeed() or
    // any other existing background call already does. Each loop backs off
    // and stops retrying once its data has actually loaded (or the user's
    // logged out), so a healthy app isn't left doing pointless work forever.
    /** The Livestreams row's own warmup, started first (right after the
     *  main feed is requested, ahead of everything else the Hub warms): it's
     *  just a few small requests, run alongside the rest rather than before
     *  them. Safe to call twice (a login after a cold start). */
    private var liveWarmupJob: kotlinx.coroutines.Job? = null
    private fun startLiveWarmup() {
        if (com.mediaviewer.util.UiToggles.v3Ui) return
        if (liveWarmupJob?.isActive == true) return
        liveWarmupJob = viewModelScope.launch(ioDispatcher) {
            // Both sources share one follows read (see liveFollowsSnapshot),
            // so launching them together costs one read, not two.
            launch {
                retryWithBackoff(isDone = { liveFriendsLoaded || !_bskyLoggedIn.value }) {
                    loadLiveFriendsIfNeeded()
                    while (_liveFriendsLoading.value) delay(300)
                }
            }
            launch {
                retryWithBackoff(isDone = { blueskyLiveNowLoaded || !_bskyLoggedIn.value }) {
                    loadBlueskyLiveNowIfNeeded()
                    while (_blueskyLiveNowLoading.value) delay(300)
                }
            }
        }
    }

    private fun startHubBackgroundWarmup() {
        // Blocked accounts first: everything else filters by them.
        loadBlockedAccounts()
        // The Inbox's first page, a little after launch, so it opens instantly.
        viewModelScope.launch(ioDispatcher) { delay(2500); prefetchInbox() }
        startHubRowsWarmup()
        viewModelScope.launch(ioDispatcher) {
            retryWithBackoff(isDone = { _selfProfile.value != null || !_bskyLoggedIn.value }) {
                loadSelfProfileSuspend()
            }
        }
    }

    /** What the Hub's own rows show: chats and mutuals, reviews and blogs.
     *  v3 has no Hub, so there the chats load when Messages or Share is
     *  opened (or now, if they're needed for message notifications). */
    private fun startHubRowsWarmup() {
        val v3 = com.mediaviewer.util.UiToggles.v3Ui
        if (!v3 || dmLiveWanted()) viewModelScope.launch(ioDispatcher) {
            // Until a real load succeeds (the saved copy shown meanwhile
            // doesn't count, or a failed launch load was never retried).
            retryWithBackoff(isDone = { dmFreshLoaded || !_bskyLoggedIn.value }) {
                ensureDmConversationsLoadedSuspend(silent = true)
            }
        }
        if (!v3) viewModelScope.launch(ioDispatcher) {
            retryWithBackoff(isDone = { reviewsBlogsLoaded || !_bskyLoggedIn.value }) {
                // loadFriendsReviewsIfNeeded() launches its own coroutine and
                // returns immediately (it's the same public entry point the
                // Hub page's LaunchedEffect calls) — wait for that in-flight
                // attempt to actually finish before this loop re-checks
                // isDone and possibly retries, otherwise every backoff tick
                // would pile a new attempt on top of a still-running one.
                loadFriendsReviewsIfNeeded()
                while (_friendsReviewsLoading.value) delay(300)
            }
        }
    }

    /** Settings → UI Version switched while the app is running: v2 gets
     *  everything v3 never loaded. (The other way there's nothing to do:
     *  each of v2's loads and polls checks for itself.) */
    fun onUiVersionChanged() {
        loadIconLooks()
        // (v4: an open profile shows its tab whole, where v3 had stacks.)
        if (com.mediaviewer.util.UiToggles.v4Ui) _profileOverlay.value?.takeIf { !it.stackOpen }?.let { o ->
            _profileOverlay.value = o.copy(stackOpen = true)
            loadProfileTab(o.selectedTab, reset = true)
        }
        if (com.mediaviewer.util.UiToggles.v3Ui || !_bskyLoggedIn.value) return
        if (_mediaItems.value.isEmpty()) loadFeed()
        startLiveWarmup()
        startHubRowsWarmup()
        preloadFriendsFeed()
    }

    /** Whose profile icon is square or moves: v3 shows them that way
     *  everywhere. One small list from the AppView, once a start, so no
     *  account's own server is asked for it. */
    private fun loadIconLooks() {
        if (!com.mediaviewer.util.UiToggles.v3Ui || iconLooksRead) return
        iconLooksRead = true
        viewModelScope.launch(ioDispatcher) {
            val list = runCatching { appView.icons().body()?.icons }.getOrNull()
            if (list == null) { iconLooksRead = false; return@launch }
            withContext(Dispatchers.Main) {
                com.mediaviewer.util.ProfileStyles.keepIconLooks(list.associate { it.did to com.mediaviewer.util.IconLook(it.square, it.video) })
            }
        }
    }
    private var iconLooksRead = false

    /** The profile colors [dids] picked, from the AppView (see PickedColors).
     *  null: it couldn't be asked. */
    suspend fun pickedColors(dids: List<String>): Map<String, Int>? =
        runCatching { appView.colors(dids).body()?.colors }.getOrNull()?.mapNotNull { (did, hex) ->
            hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { did to (0xFF000000L or it).toInt() }
        }?.toMap()

    // ── Real-time DMs ─────────────────────────────────────────────────────────
    // Per the architecture note's §2 (Direct Messages): there's no public
    // chat firehose/WebSocket the way Jetstream exists for repo commits, so
    // "real-time" here means short-interval polling of chat.bsky.convo.
    // getLog — a delta endpoint across ALL convos at once, driven by a saved
    // cursor — rather than re-fetching every conversation's full message
    // list on a timer (what a naive polling implementation would do, and
    // exactly the slow approach being replaced elsewhere in this session).
    private var dmLogCursor: String? = null
    private var dmLivePollingJob: kotlinx.coroutines.Job? = null

    /** Whether new messages are needed the moment they arrive: v2's Hub
     *  counts them live, v3 only needs them with Messages open or message
     *  notifications on (its dock's count is read once a minute). */
    private fun dmLiveWanted(): Boolean =
        !com.mediaviewer.util.UiToggles.v3Ui || _dmInboxOpen.value || _dmThread.value != null || inAppNotifications(dm = true)

    private suspend fun awaitDmLiveWanted() {
        if (dmLiveWanted()) return
        kotlinx.coroutines.flow.merge(_dmInboxOpen, _dmThread, androidx.compose.runtime.snapshotFlow { dmLiveWanted() })
            .first { dmLiveWanted() }
    }

    fun startDmLivePolling() {
        if (dmLivePollingJob?.isActive == true || !_bskyLoggedIn.value) return
        dmLivePollingJob = viewModelScope.launch(ioDispatcher) {
            awaitDmLiveWanted()
            // Seed the cursor with one no-op call so the first real poll
            // only returns messages that arrive from here on, instead of
            // replaying recent history as if it just happened.
            bskyRepo.getConvoLog(bskyToken, _bskyDid.value, null).onSuccess { (_, cursor) -> dmLogCursor = cursor }
            while (_bskyLoggedIn.value) {
                // (v3, with Messages closed: only for a notification, so it
                // doesn't keep the phone's connection busy every 4 seconds.)
                val closed = com.mediaviewer.util.UiToggles.v3Ui && !_dmInboxOpen.value && _dmThread.value == null
                delay(if (com.mediaviewer.util.LocalData.batterySaverActive) 15_000 else if (closed) 10_000 else 4000)
                // Paused while the app isn't on screen (it catches up from
                // the same cursor when you come back).
                if (!appInForeground) { awaitForeground(); continue }
                if (!dmLiveWanted()) { awaitDmLiveWanted(); continue }
                val result = bskyRepo.getConvoLog(bskyToken, _bskyDid.value, dmLogCursor)
                result.onSuccess { (logs, cursor) ->
                    cursor?.let { dmLogCursor = it }
                    if (logs.isNotEmpty()) applyDmLogEntries(logs)
                }
            }
        }
    }

    private fun applyDmLogEntries(logs: List<BskyConvoLogEntry>) {
        // Read somewhere else (the Bluesky app, another device): clear it here too.
        val readConvos = logs.filter { (it.type?.endsWith("#logReadMessage") == true || it.type?.endsWith("#logReadConvo") == true) && it.convoId != null }
            .map { it.convoId!! }.toSet()
        if (readConvos.isNotEmpty()) {
            _dmConversations.value = _dmConversations.value.map { if (it.convoId in readConvos) it.copy(unreadCount = 0) else it }
        }
        val messageEntries = logs.filter { it.convoId != null && it.message != null }
        if (messageEntries.isEmpty()) return

        val knownConvoIds = _dmConversations.value.map { it.convoId }.toSet()
        val hasUnknownConvo = messageEntries.any { it.convoId !in knownConvoIds }

        // A message in a convo we don't have locally yet (a brand-new convo,
        // or the very first message from someone we've never messaged) needs
        // that convo's member/profile info we don't have from the log alone
        // — cheapest correct fix is a normal refresh, same call the DM inbox
        // itself already uses. Existing convos are just bumped in place.
        if (hasUnknownConvo) {
            refreshDmConvosQuick()
        } else {
            val byConvo = messageEntries.groupBy { it.convoId!! }
            _dmConversations.value = _dmConversations.value.map { convo ->
                val latest = byConvo[convo.convoId]?.maxByOrNull { it.message!!.sentAt } ?: return@map convo
                val msg = latest.message!!
                val mine = msg.sender?.did == _bskyDid.value
                val openHere = _dmThread.value?.convo?.convoId == convo.convoId
                val newIncoming = byConvo[convo.convoId].orEmpty().count {
                    it.type?.endsWith("#logCreateMessage") == true && it.message?.sender?.did != _bskyDid.value
                }
                if (openHere && newIncoming > 0) viewModelScope.launch(ioDispatcher) { bskyRepo.markConvoRead(bskyToken, _bskyDid.value, convo.convoId) }
                // In-app notification (supporters, DM Notifications on):
                // shown anywhere in the app except the DM pages themselves.
                if (!openHere && !mine && newIncoming > 0 && !_dmInboxOpen.value && inAppNotifications(dm = true)) {
                    val sender = if (convo.isGroup) (convo.groupMembers.firstOrNull { it.did == msg.sender?.did } ?: bskyRepo.chatProfiles[msg.sender?.did ?: ""]) else convo.member
                    val name = if (convo.isGroup) listOfNotNull(sender?.displayName?.ifBlank { null }, convo.member.displayName.ifBlank { null }).joinToString(" · ").ifBlank { "Group chat" }
                        else convo.member.displayName.ifBlank { convo.member.handle }
                    com.mediaviewer.util.InAppNotices.show(
                        title = name,
                        text = msg.text.ifBlank { if (msg.embed != null) "Shared a post" else "Sent you a message" },
                        avatarUrl = (sender ?: convo.member).avatarUrl,
                        link = "dm:" + convo.convoId, did = (sender ?: convo.member).did
                    )
                }
                convo.copy(
                    unreadCount = if (openHere) 0 else if (mine) 0 else convo.unreadCount + newIncoming,
                    lastActivityAt = msg.sentAt,
                    lastSentByUsAt = if (mine) msg.sentAt else convo.lastSentByUsAt,
                    // Group chats show the newest message under their name.
                    lastMessageText = if (!convo.isGroup) when {
                        msg.readableText.isNotBlank() -> if (mine) "You: ${msg.readableText}" else msg.readableText
                        msg.embed != null -> if (mine) "You shared a post" else "Shared a post"
                        else -> convo.lastMessageText
                    } else when {
                        msg.isSystem -> "Group updated"
                        msg.text.isNotBlank() -> {
                            val who = if (mine) "You" else (convo.groupMembers.firstOrNull { it.did == msg.sender?.did }
                                ?: bskyRepo.chatProfiles[msg.sender?.did ?: ""])?.displayName?.substringBefore(' ')
                            if (who != null) "$who: ${msg.readableText}" else msg.readableText
                        }
                        msg.embed != null -> "Shared a post"
                        else -> convo.lastMessageText
                    }
                )
            }.sortedByDescending { it.lastActivityAt.ifBlank { it.lastSentByUsAt } }
        }

        // Live-append into whichever thread is currently open, if any of
        // these messages belong to it — this is what makes an open DM
        // thread update in real time rather than only on next manual open.
        val openConvoId = _dmThread.value?.convo?.convoId ?: return
        val forOpenThread = messageEntries.filter { it.convoId == openConvoId }.mapNotNull { it.message }
        if (forOpenThread.isEmpty()) return
        val current = _dmThread.value ?: return
        val existingIds = current.messages.map { it.id }.toSet()
        val newOnes = forOpenThread.filterNot { it.id in existingIds }
        if (newOnes.isEmpty()) return
        val merged = (current.messages + newOnes).sortedBy { it.sentAt }
        _dmThread.value = current.copy(messages = merged, embeddedPosts = buildEmbeddedPosts(merged))
    }

    /** Retries [attempt] with exponential-ish backoff until [isDone] is true
     *  or [maxAttempts] is used up — bounded so a persistently broken case
     *  (e.g. genuinely no network) doesn't retry forever in the background. */
    private suspend fun retryWithBackoff(maxAttempts: Int = 6, isDone: () -> Boolean, attempt: suspend () -> Unit) {
        var delayMs = 3000L
        repeat(maxAttempts) {
            if (isDone()) return
            attempt()
            if (isDone()) return
            delay(delayMs)
            delayMs = (delayMs * 2).coerceAtMost(30_000L)
        }
    }

    /** Item (this session): the Mutuals row now has the same "instant from
     *  disk on cold start, live fetch replaces it" cache shape Reviews/Blogs
     *  already had (see loadFriendsReviewsIfNeeded's matching comment) —
     *  it used to just sit blank until this fetch resolved. `_dmConversations
     *  .value = it` on success is already a full replace (not a merge), so a
     *  mutual who's since been removed (unfollowed each other, blocked,
     *  etc.) already correctly drops out of both the in-memory state AND
     *  this cache the next time a fetch succeeds — nothing further needed
     *  for that half of the behavior. */
    private suspend fun loadDmConversationsBlocking(silent: Boolean = false) {
        _dmConversationsLoading.value = true
        if (_dmConversations.value.isEmpty()) {
            runCatching {
                val cached: List<DmConversation> = decodeDmCache(prefs.hubMutualsCacheJson.first())
                if (cached.isNotEmpty()) _dmConversations.value = cached
            }
        }
        var result = bskyRepo.loadDmRecipients(bskyToken, _bskyDid.value)
        // An expired sign-in (normal right after launch): renew and retry.
        if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
            result = bskyRepo.loadDmRecipients(bskyToken, _bskyDid.value)
        }
        result
            .onSuccess {
                _dmConversations.value = it
                dmFreshLoaded = true
                runCatching {
                    prefs.setHubMutualsCache(com.mediaviewer.json.StellarJson.default.encodeToString<List<DmConversation>>(it))
                }
            }
            .onFailure {
                // Only surface an error when the user is actively, visibly waiting on this
                // (opening the share sheet). Background warm-ups (app open, From Friends
                // preload) retry silently — the DM/From Friends UI itself retries live and
                // reports its own failure if that also doesn't pan out, so a banner here
                // would just be a confusing, non-actionable false alarm.
                com.mediaviewer.platform.Log.w("Stellar", "Couldn't load mutuals/DMs: ${it.message}")
                if (!silent) _errorMessage.value = "Couldn't load DMs: ${it.message}"
            }
        _dmConversationsLoading.value = false
    }

    /** Posts sent along after [_sendPopupTarget] (selection mode's Share:
     *  every selected post, in the order picked; the message goes with the
     *  first only). */
    private var sendPopupMore: List<MediaItem> = emptyList()

    /** Selection mode → Share: the "Share with" popup for all of [items]. */
    fun openSendPopupFor(items: List<MediaItem>) {
        val posts = items.filter { it.postUri.isNotBlank() }
        if (posts.isEmpty() || _appMode.value != AppMode.BLUESKY) return
        _sendPopupTarget.value = posts.first()
        sendPopupMore = posts.drop(1)
        _sendPopupSelected.value = emptySet()
        if (_dmConversations.value.isEmpty()) loadDmConversations()
    }

    fun openSendPopup() {
        val item = currentItem.value ?: return
        if (isE621(item)) return
        sendPopupMore = emptyList()
        _sendPopupTarget.value = item
        _sendPopupSelected.value = emptySet()
        if (_dmConversations.value.isEmpty()) loadDmConversations()
    }

    /** A profile page's Share button: the same "Share with" popup as posts,
     *  sending the profile's bsky.app link (the way Bluesky shares profiles
     *  in chats — a tappable link; chat embeds only carry posts). */
    fun openShareProfile(author: AuthorInfo) {
        if (author.did.isBlank()) return
        _sendPopupTarget.value = MediaItem(
            id = PROFILE_SHARE_PREFIX + author.did,
            author = author,
            thumbUrl = author.avatarUrl.orEmpty(),
            text = "https://bsky.app/profile/" + author.handle.ifBlank { author.did }
        )
        _sendPopupSelected.value = emptySet()
        if (_dmConversations.value.isEmpty()) loadDmConversations()
    }

    fun dismissSendPopup() {
        if (_sendPopupSending.value) return
        sendPopupMore = emptyList()
        _sendPopupTarget.value = null
        _sendPopupSelected.value = emptySet()
    }

    fun toggleSendRecipient(did: String) {
        _sendPopupSelected.value =
            if (_sendPopupSelected.value.contains(did)) _sendPopupSelected.value - did
            else _sendPopupSelected.value + did
    }

    fun sendToSelectedRecipients(message: String) {
        val item = _sendPopupTarget.value ?: return
        val more = sendPopupMore
        val recipients = _dmConversations.value.filter { _sendPopupSelected.value.contains(it.member.did) }
        if (recipients.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            _sendPopupSending.value = true
            // Custom emoji go as an invisible character with a facet
            // pointing at the picture on your PDS (see EmojiCloud) —
            // the same preparation as a DM thread reply, so emoji
            // picked in the Share with box arrive as pictures.
            // Trimmed first: the profile branch trims the prepared text
            // before appending the link, which would shift every facet
            // after leading whitespace.
            val prepared = runCatching {
                com.mediaviewer.util.EmojiCloud.prepareMessage(com.mediaviewer.util.EmojiStore.get(platform.context), _bskyDid.value, message.trim())
            }.getOrElse {
                val plain = com.mediaviewer.util.EmojiStore.get(platform.context).toShortcodes(message.trim())
                com.mediaviewer.util.EmojiCloud.Prepared(plain, emptyList(), plain)
            }
            var failures = 0
            var lastError: String? = null
            recipients.forEach { convo ->
                val convoId = convo.convoId.ifBlank {
                    bskyRepo.getOrCreateConvo(bskyToken, _bskyDid.value, listOf(convo.member.did))
                        .onFailure { lastError = it.message }
                        .getOrNull()
                }
                if (convoId.isNullOrBlank()) {
                    failures++
                } else {
                    if (item.id.startsWith(PROFILE_SHARE_PREFIX)) {
                        val text = listOf(prepared.text.trim(), item.text).filter { it.isNotBlank() }.joinToString("\n")
                        bskyRepo.sendMessage(bskyToken, _bskyDid.value, convoId, text,
                            extraFacets = prepared.facets,
                            fallbackText = listOf(prepared.fallback.trim(), item.text).filter { it.isNotBlank() }.joinToString("\n"))
                    } else {
                        bskyRepo.sendMessage(bskyToken, _bskyDid.value, convoId, prepared.text, item.postUri, item.postCid,
                            extraFacets = prepared.facets, fallbackText = prepared.fallback)
                    }
                        .onFailure { failures++; lastError = it.message }
                    // The rest of a selection, one message each, no words.
                    for (more in more) {
                        kotlinx.coroutines.delay(250)
                        bskyRepo.sendMessage(bskyToken, _bskyDid.value, convoId, "", more.postUri, more.postCid)
                            .onFailure { failures++; lastError = it.message }
                    }
                }
            }
            sendPopupMore = emptyList()
            _sendPopupSending.value = false
            _sendPopupTarget.value = null
            _sendPopupSelected.value = emptySet()
            if (failures == 0) showToast("Sent")
            else _errorMessage.value = "Send failed (${recipients.size - failures}/${recipients.size} sent): $lastError"
        }
    }



    // Bug fix (this session): switching to the e621/AT Protocol Hub pages
    // flips the active AppMode (see goToHubPage's onSwitchMode calls in
    // SettingsSheet.kt — viewing the e621 Hub page is, by design, meant to
    // make e621 the active mode so swiping back down to the feed shows e621
    // content matching the Hub page you were just on). The bug: swiping back
    // to the AT Protocol Hub page flips the mode back to Bluesky just as
    // legitimately, but `setMode` used to always call loadFeed()/
    // loadE621Posts() on every switch, which resets to page 1 and index 0
    // and re-fetches from the network — so a simple round trip through the
    // e621 Hub page and back (or Settings and back, if that also happens to
    // pass through a different mode) silently blew away exactly where the
    // user was in their feed. These two caches snapshot each mode's feed
    // (items, scroll index, and pagination cursor) the moment you switch
    // away from it, and restore that snapshot instead of re-fetching when
    // you switch back — network only happens the first time a mode is ever
    // activated. An explicit refresh (switching away and back on purpose to
    // force a reload, or tapping the already-open feed's own button) still
    // works exactly as before, since neither of those paths go through this
    // restore branch.
    private var cachedBlueskyFeed: FeedSnapshot? = null
    private var cachedE621Feed: FeedSnapshot? = null
    private data class FeedSnapshot(
        val items: List<MediaItem>, val index: Int, val cursor: String?,
        val activeMode: ActiveFeedMode, val activeActorDid: String?, val authorFeedState: AuthorFeedSavedState?
    )

    fun setMode(mode: AppMode) {
        // Bug fix (Outstanding Issue #1 — diagnostic, temporary): logs every
        // real call (the same-mode no-op above returns before this, so this
        // only fires on genuine switches) so a logcat capture during a
        // repro can show exactly when/how often this fires. Safe to leave
        // in — remove once the bug's fully confirmed fixed.
        Log.d("Stellar-FeedState", "setMode: ${_appMode.value} -> $mode")
        if (_appMode.value == mode) return // already there — nothing to switch, nothing to reload
        // Snapshot whichever mode we're leaving before touching anything.
        when (_appMode.value) {
            AppMode.BLUESKY -> cachedBlueskyFeed = FeedSnapshot(
                _mediaItems.value, _currentIndex.value, feedCursor, activeFeedMode, activeFeedActorDid, _authorFeedState.value
            )
            AppMode.E621 -> cachedE621Feed = FeedSnapshot(
                _mediaItems.value, _currentIndex.value, null, ActiveFeedMode.NORMAL, null, null
            )
        }
        _appMode.value = mode
        viewModelScope.launch { prefs.setLastMode(mode.name) }
        when (mode) {
            AppMode.E621 -> {
                if (!_e621LoggedIn.value) { _screenState.value = ScreenState.SETTINGS; return }
                val cached = cachedE621Feed
                if (cached != null) { _mediaItems.value = cached.items; _currentIndex.value = cached.index }
                else loadE621Posts()
            }
            AppMode.BLUESKY -> {
                if (!_bskyLoggedIn.value) { _screenState.value = ScreenState.SETTINGS; return }
                val cached = cachedBlueskyFeed
                if (cached != null) {
                    _mediaItems.value = cached.items; _currentIndex.value = cached.index; feedCursor = cached.cursor
                    activeFeedMode = cached.activeMode; activeFeedActorDid = cached.activeActorDid
                    _authorFeedState.value = cached.authorFeedState
                    // Bug fix: this used to unconditionally call
                    // loadAvailableFeeds() on every single restore, which
                    // (before the fix on loadAvailableFeeds() itself, above)
                    // could stomp the snapshot just restored one line above
                    // whenever the user was on the implicit null-URI
                    // "Following" timeline. Now skipped entirely once the
                    // feed-switcher chip row has already been populated —
                    // there's no need to keep re-fetching that list on every
                    // mode round-trip, only the very first time.
                    if (_availableFeeds.value.isEmpty()) loadAvailableFeeds()
                } else { loadFeed(); loadAvailableFeeds() }
            }
        }
    }

    /** See openPostFromProfileTab. */
    private var screenUnderProfilePost: ScreenState? = null

    /** The first post of the grid that the post on screen was opened from. */
    private var postFromGrid: String? = null

    fun setScreen(screen: ScreenState) {
        // (What [showScreen] does with these: the post was opened from a grid.)
        val overGrid = screen == ScreenState.SETTINGS && _screenState.value == ScreenState.FEED && (
            (postFromGrid != null && _mediaItems.value.firstOrNull()?.id == postFromGrid) || _searchHiddenBehindPost.value ||
                _profileOverlay.value.let { it != null && it.hidden && activeFeedMode == ActiveFeedMode.AUTHOR && activeFeedActorDid == it.author.did })
        if (overGrid) leavePost { showScreen(screen) } else showScreen(screen)
    }

    private fun showScreen(screen: ScreenState) {
        // v3: a post opened from a grid goes back to that grid, not past it.
        // (One step at a time, as every page there does; the dock's buttons
        // still leave it all at once.)
        if (com.mediaviewer.util.UiToggles.v3Ui && screen == ScreenState.SETTINGS && _screenState.value == ScreenState.FEED && !com.mediaviewer.ui.StackFlight.skipped) {
            val from = postFromGrid
            postFromGrid = null
            if (from != null && _mediaItems.value.firstOrNull()?.id == from) {
                _navDirection.value = 0
                _screenState.value = ScreenState.GRID
                return
            }
        }
        if (screen == ScreenState.SETTINGS && _screenState.value == ScreenState.GRID && overSavedStacks) {
            com.mediaviewer.ui.StackFlight.back(com.mediaviewer.ui.StackFlight.GRID) { showSavedStacks() }
            return
        }
        if (screen == ScreenState.SETTINGS && _screenState.value == ScreenState.GRID && leaveMenuPage()) return
        if (screen == ScreenState.SETTINGS && _screenState.value == ScreenState.GRID && activeFeedMode == ActiveFeedMode.FRIENDS) friendsFrom?.let {
            friendsFrom = null
            it.comeBack()
            return
        }
        // Leaving a feed that was opened from a profile's Lists/Feeds tab
        // (swipe down, Back) goes back to that profile, not the Hub.
        if (screen == ScreenState.SETTINGS && isProfileFeedActive()) { closeProfileFeed(); return }
        // Leaving a Home row opened in Explore (swipe down, Back) goes
        // back to that profile, not the Hub.
        if (screen == ScreenState.SETTINGS && isHomeRowExploreActive()) { closeHomeRowExplore(); return }
        // A feed opened from its stack on v3's homescreen: back onto it.
        if (screen == ScreenState.SETTINGS && feedStackOpen) {
            val showing = activeFeedMode == ActiveFeedMode.NORMAL && _screenState.value == ScreenState.GRID
            feedStackOpen = false
            if (showing) { com.mediaviewer.ui.StackFlight.back(com.mediaviewer.ui.StackFlight.GRID) { setScreen(ScreenState.SETTINGS) }; return }
        }
        // A post opened from a profile's tab (the profile waits, hidden,
        // behind it): swiping down goes back to that profile.
        if (screen == ScreenState.SETTINGS && _screenState.value == ScreenState.FEED) {
            val overlay = _profileOverlay.value
            if (overlay != null && overlay.hidden && activeFeedMode == ActiveFeedMode.AUTHOR && activeFeedActorDid == overlay.author.did) {
                _profileOverlay.value = overlay.copy(hidden = false)
                // Back on the profile: leaving it returns to where it was
                // opened from, not to its posts in the Timeline.
                val under = screenUnderProfilePost ?: ScreenState.SETTINGS
                screenUnderProfilePost = null
                if (under != ScreenState.FEED && under != ScreenState.COMMENTS) {
                    _navDirection.value = 0
                    _screenState.value = under
                }
                return
            }
        }
        // A post opened from search (the search page waits, hidden,
        // behind it): swiping down goes back to search, not the Hub.
        // The same restore pinchInFromPost() does for a search post.
        if (screen == ScreenState.SETTINGS && _screenState.value == ScreenState.FEED && _searchHiddenBehindPost.value) {
            searchAgain()
            return
        }
        // Back to the Hub from Saved Posts or History: they're left, and the
        // feed picked in the Hub is the Timeline's again (they're only ever
        // reached through their own buttons, never by swiping into the
        // Timeline).
        if (screen == ScreenState.SETTINGS && activeFeedMode.ownList) {
            com.mediaviewer.ui.LocalOverlays.showSavedStacks(false, leaving = com.mediaviewer.ui.LocalOverlays.savedStacks)
            feedLoadGeneration++
            _bookmarkFolderId.value = null
            val saved = _authorFeedState.value
            if (saved != null && saved.items.isNotEmpty()) restoreSavedMainFeed()
            else {
                _authorFeedState.value = null
                activeFeedMode = ActiveFeedMode.NORMAL
                activeFeedActorDid = null
                saved?.let { _selectedFeedUri.value = it.feedUri }
                if (com.mediaviewer.util.UiToggles.v3Ui) { _mediaItems.value = emptyList(); _isLoading.value = false }
                else loadFeed(reset = true)
            }
        }
        _navDirection.value = when {
            screen == ScreenState.COMMENTS -> 1
            screen == ScreenState.FEED && _screenState.value == ScreenState.COMMENTS -> -1
            screen == ScreenState.SETTINGS -> -1
            screen == ScreenState.FEED && _screenState.value == ScreenState.SETTINGS -> 1
            else -> 0
        }
        _screenState.value = screen
        if (screen == ScreenState.COMMENTS) {
            loadComments()
            attachAiTagsToCurrentItem()
        }
        // Item 3: the Settings "Profile" button was only ever populated by the
        // one loadSelfProfile() fired at app startup/login. If that request
        // hadn't finished (or had failed) by the time the person actually
        // opened Settings, the button was stuck grey for the rest of the
        // session with nothing to retry it. Re-check every time Settings
        // opens so a missed/failed load gets a fresh attempt.
        if (screen == ScreenState.SETTINGS && _bskyLoggedIn.value && _selfProfile.value == null) loadSelfProfile()
    }

    /** Every path that opens the comments sheet — main feed, grid, profile,
     *  DMs, wherever — funnels through [setScreen]\(COMMENTS\), so this is
     *  the one place a lazy local-DB lookup covers all of them, instead of
     *  only the Liked-tab search path ([openLikedPostFromSearch] below,
     *  which is now just the "tags are already known, skip the DB round
     *  trip" fast path for that one specific entry point). e621-mode posts
     *  already carry real API tags in `tags` and are skipped; only blank
     *  Bluesky-mode posts trigger a lookup. No-ops instead of racing if the
     *  person navigates away before the (local, near-instant, but still
     *  async) DB query resolves. */
    private fun attachAiTagsToCurrentItem() {
        // (Ask everyone for this post's tags, AI ones included: they aren't on
        // the Bluesky post itself, and cloudTags is empty until that's done.)
        loadCurrentPostTags()
    }

    /** A Bluesky post's tags come from the tagged dataset (the AI's plus
     *  any added by hand), so they're always re-read from it rather than
     *  only when the post has none yet — that used to leave a post that got
     *  a hand tag first showing only that tag, never the AI's added later.
     *  e621 posts keep e621's own tags. */
    private fun refreshPostTagsFromDataset(postUri: String) {
        if (postUri.isBlank() || _appMode.value != AppMode.BLUESKY) return
        viewModelScope.launch(ioDispatcher) {
            val tags = tagsShown(postUri).joinToString(" ")
            val byAi = foundTags[postUri].orEmpty().toSet()
            withContext(Dispatchers.Main) {
                com.mediaviewer.util.TagCloud.here[postUri] = byAi
                val list = _mediaItems.value
                if (list.none { it.postUri == postUri && it.e621PostId == null && it.tags != tags }) return@withContext
                _mediaItems.value = list.map { if (it.postUri == postUri && it.e621PostId == null && tags.isNotBlank()) it.copy(tags = tags) else it }
            }
        }
    }

    /** Everyone's tags of the posts whose Tags page was opened. */
    @kotlin.concurrent.Volatile private var cloudTags: Map<String, List<String>> = emptyMap()

    /** What the AI here just found, before it's everyone's. */
    @kotlin.concurrent.Volatile private var foundTags: Map<String, List<String>> = emptyMap()

    /** A post's tags, as far as they were asked for, but for the ones you took off. */
    private fun tagsShown(postUri: String): List<String> {
        val all = com.mediaviewer.util.TagCloud.everyones[postUri]
        return (cloudTags[postUri].orEmpty() + all?.tags.orEmpty() + all?.ai.orEmpty() + com.mediaviewer.util.TagCloud.here[postUri].orEmpty()).distinct() -
            com.mediaviewer.util.TagCloud.mine[postUri]?.down.orEmpty()
    }

    /** The Tags page of the post on screen was opened. */
    fun loadCurrentPostTags() {
        val item = _mediaItems.value.getOrNull(_currentIndex.value) ?: return
        if (_appMode.value != AppMode.BLUESKY || item.postUri.isBlank() || item.e621PostId != null) return
        loadRecentTags()
        viewModelScope.launch(ioDispatcher) {
            if (item.author.did == _bskyDid.value) tagsOfPost(item.postUri)?.let { own -> withContext(Dispatchers.Main) { com.mediaviewer.util.TagCloud.authored[item.postUri] = own.toSet() } }
            val all = com.mediaviewer.util.TagCloud.load(item.postUri)
            cloudTags = cloudTags + (item.postUri to (all + cloudTags[item.postUri].orEmpty()).distinct())
            refreshPostTagsFromDataset(item.postUri)
        }
    }

    /** The tags you gave posts before this device kept them, off your own
     *  records: once, while it knows of none. */
    private fun loadRecentTags() {
        val did = _bskyDid.value
        if (did.isBlank() || !com.mediaviewer.util.TagCloud.needsRecent()) return
        viewModelScope.launch(ioDispatcher) {
            fun kotlinx.serialization.json.JsonObject.list(k: String) = (this[k] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val given = listOf(com.mediaviewer.util.TagCloud.COLLECTION to "add", com.mediaviewer.util.PostTags.COLLECTION to "tags").flatMap { (collection, key) ->
                runCatching { bskyRepo.stellarRecords(did, collection) }.getOrNull().orEmpty().map { (it["createdAt"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() to it.list(key) }
            }
            if (did == _bskyDid.value) com.mediaviewer.util.TagCloud.seedRecent(did, given.sortedByDescending { it.first }.flatMap { it.second })
        }
    }

    /** A tag's own page: what it's linked to. Null: it couldn't be asked. */
    suspend fun tagPage(tag: String): com.mediaviewer.network.AppView.TagAnswer? =
        withContext(ioDispatcher) { runCatching { appView.tag(tag).body() }.getOrNull() }

    /** The newest [n] posts with [tag]. */
    suspend fun postsTagged(tag: String, n: Int): List<MediaItem> = withContext(ioDispatcher) {
        val uris = runCatching { appView.posts(listOf(tag)).body()?.posts }.getOrNull().orEmpty().take(25)
        if (uris.isEmpty()) return@withContext emptyList()
        val order = uris.withIndex().associate { it.value to it.index }
        filterHidden(bskyRepo.getPostsByUris(bskyToken, uris).getOrNull().orEmpty()).sortedBy { order[it.postUri] }.take(n)
    }

    /** Which tags each of [items] has, for all of them at once, and whether only
     *  an AI found it: just what was said, not what that adds. */
    suspend fun tagsOfAll(items: List<MediaItem>): Map<String, Map<String, Boolean>> = withContext(ioDispatcher) {
        val found = items.map { it.postUri }.chunked(100).flatMap { some -> runCatching { appView.taggedAll(some).body()?.posts }.getOrNull().orEmpty() }
            .associate { it.uri to com.mediaviewer.util.TagCloud.withJudged(it.uri, it) }
        items.associate { item ->
            item.postUri to com.mediaviewer.util.TagCloud.tagsForEditor(
                found[item.postUri],
                com.mediaviewer.util.TagCloud.mine[item.postUri],
                foundTags[item.postUri].orEmpty().toSet(),
                tagsShown(item.postUri),
                com.mediaviewer.util.TagCloud.authored[item.postUri].orEmpty(),
            )
        }
    }

    /** The last posts [did] tagged, by their own records, for who has to say
     *  whether they're a trusted tagger. */
    suspend fun lastTagged(did: String): List<Pair<String, List<String>>> = withContext(ioDispatcher) {
        runCatching { bskyRepo.stellarRecords(did, com.mediaviewer.util.TagCloud.COLLECTION) }.getOrNull().orEmpty().mapNotNull { v ->
            fun text(k: String) = (v[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val tags = (v["add"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val post = text("post")
            if (post == null || tags.isEmpty()) null else Triple(text("createdAt").orEmpty(), post, tags)
        }.sortedByDescending { it.first }.take(20).map { it.second to it.third }
    }

    /** Takes back a tag you added yourself. It's gone from here at once; when
     *  others added it too, it's back with the next count. */
    fun deleteOwnPostTag(tag: String) {
        val uri = currentItem.value?.postUri ?: return
        com.mediaviewer.util.TagCloud.deleted[uri] = com.mediaviewer.util.TagCloud.deleted[uri].orEmpty() + tag
        editCurrentPostTag(tag, null)
    }

    /** The other account of yours on this device that had its say on any of
     *  [words] on this post already, unless it's your own tag now. */
    private suspend fun saidByAnother(uri: String, words: Collection<String>): StoredBskyAccount? {
        val new = words.filter { it !in com.mediaviewer.util.TagCloud.mine[uri]?.add.orEmpty() && it !in com.mediaviewer.util.TagCloud.authored[uri].orEmpty() }
        if (new.isEmpty()) return null
        return _otherBskyAccounts.value.firstOrNull { other ->
            other.did != _bskyDid.value && (com.mediaviewer.util.TagCloud.saidHere(other.did, uri, new) ||
                // (What it posted it with counts too.)
                uri.startsWith("at://${other.did}/") && runCatching { tagsOfPost(uri) }.getOrNull().orEmpty().any { it in new })
        }
    }
    private fun sayAnother(other: StoredBskyAccount) = showToast(com.mediaviewer.i18n.tr("@${other.handle} already voted on this tag"))

    /** Your vote on one of its tags. (One only this device has isn't there to
     *  be voted on yet: agreeing puts it there.) */
    fun voteCurrentPostTag(tag: String, good: Boolean?) {
        val uri = _mediaItems.value.getOrNull(_currentIndex.value)?.postUri?.ifBlank { null } ?: return
        val clean = com.mediaviewer.util.TagCloud.clean(tag) ?: return
        if (uri.startsWith("https://e621.net/")) return
        // (By another name on this post: it's those words the vote is about.)
        val said = com.mediaviewer.util.TagCloud.everyones[uri]?.words?.get(clean)
        viewModelScope.launch(ioDispatcher) {
            if (stoppedFromTags(com.mediaviewer.util.ModLimit.VOTING)) return@launch
            if (good != null) saidByAnother(uri, (said.orEmpty() + clean).distinct())?.let { sayAnother(it); return@launch }
            if (said != null) {
                com.mediaviewer.util.TagCloud.change(uri) { s -> said.fold(s) { a, w -> if (good == false) a.removing(w).voting(w, false) else if (good == null && w in a.add) a.removing(w) else a.voting(w, good) } }
                return@launch
            }
            val there = clean in cloudTags[uri].orEmpty()
            if (good == true && !there && stoppedFrom(com.mediaviewer.util.ModLimit.TAGGING)) return@launch
            com.mediaviewer.util.TagCloud.change(uri) { if (good == true && !there) it.adding(clean) else if (clean in it.add) it.removing(clean).voting(clean, good) else it.voting(clean, good) }
        }
    }

    /** What you add to and take off a post, for everyone. On your own post
     *  it's also what you said of it when you posted it. */
    private suspend fun shareTags(postUri: String, adds: List<String>, removes: List<String>, many: Boolean = false) {
        val add = adds.mapNotNull { com.mediaviewer.util.TagCloud.clean(it) }
        val remove = removes.mapNotNull { com.mediaviewer.util.TagCloud.clean(it) } - add.toSet()
        if (add.isEmpty() && remove.isEmpty()) return
        // (Taken off by its real name, it goes by whatever it was put there as.)
        val words = remove.flatMap { com.mediaviewer.util.TagCloud.everyones[postUri]?.words?.get(it) ?: listOf(it) }
        com.mediaviewer.util.TagCloud.noteRecent(add)
        if (words.isNotEmpty()) withContext(Dispatchers.Main) { com.mediaviewer.util.TagCloud.authored[postUri]?.let { com.mediaviewer.util.TagCloud.authored[postUri] = it - words.toSet() } }
        // (Taken out of what you posted it with, there's nothing to vote against.)
        val own = if (remove.isEmpty() || !postUri.startsWith("at://${_bskyDid.value}/")) emptyList() else tagsOfPost(postUri).orEmpty()
        com.mediaviewer.util.TagCloud.change(postUri) { s ->
            words.filter { it in s.add || it !in own }.fold(add.fold(s) { a, t -> a.adding(t) }) { a, t -> a.removing(t) }.let { if (many) it.atOnce((add + words).toSet()) else it }
        }
        if (own.any { it in words }) withBskySession { bskyRepo.savePostRecord(it, _bskyDid.value, postUri, own - words.toSet()) }
    }

    /** The Tags page: adds ([oldTag] null), deletes ([newTag] null) or
     *  renames one of the on-screen post's tags, on this device and for
     *  everyone, and shows the result straight away. Bluesky posts only
     *  (e621's tags are e621's own). */
    fun editCurrentPostTag(oldTag: String?, newTag: String?) {
        if (_appMode.value != AppMode.BLUESKY) return
        val idx = _currentIndex.value
        val item = _mediaItems.value.getOrNull(idx) ?: return
        // (e621's posts are e621's to tag.)
        if (item.postUri.isBlank() || item.e621PostId != null) return
        val cleanNew = newTag?.let { com.mediaviewer.tagging.normalizeTypedTag(it) }?.takeIf { it.isNotBlank() }
        if (newTag != null && cleanNew == null) return
        if (oldTag == null && cleanNew == null) return
        val decided = com.mediaviewer.util.TagCloud.everyones[item.postUri]
        if (cleanNew != null && decided?.removed.orEmpty().any { it == cleanNew || cleanNew in decided?.words?.get(it).orEmpty() }) {
            showToast(com.mediaviewer.i18n.tr("This tag was removed from this post"))
            return
        }
        // Shown first, saved behind it.
        fun applyLocally(tags: List<String>) {
            val list = _mediaItems.value.toMutableList()
            val i = list.indexOfFirst { it.postUri == item.postUri }.takeIf { it >= 0 } ?: return
            list[i] = list[i].copy(tags = tags.joinToString(" "))
            _mediaItems.value = list
        }
        val now = item.tags.split(" ").filter { it.isNotBlank() }
        applyLocally(when {
            cleanNew == null -> now.filterNot { it == oldTag }
            oldTag == null -> now.filterNot { it == cleanNew } + cleanNew
            else -> now.map { if (it == oldTag) cleanNew else it }.distinct()
        })
        tapHaptic()
        viewModelScope.launch(ioDispatcher) {
            if (if (cleanNew != null) stoppedFromTags() else stoppedFrom(com.mediaviewer.util.ModLimit.TAGGING)) { withContext(Dispatchers.Main) { applyLocally(now) }; return@launch }
            val touched = listOfNotNull(cleanNew, oldTag).flatMap { listOf(it) + decided?.words?.get(it).orEmpty() }.distinct()
            saidByAnother(item.postUri, touched)?.let { other -> sayAnother(other); withContext(Dispatchers.Main) { applyLocally(now) }; return@launch }
            shareTags(item.postUri, listOfNotNull(cleanNew), listOfNotNull(oldTag))
            cloudTags = cloudTags + (item.postUri to (cloudTags[item.postUri].orEmpty() - setOfNotNull(oldTag) + listOfNotNull(cleanNew)))
        }
    }

    /** The selection bar's Tag button: adds one hand tag to every picked
     *  post — the same per-post save [editCurrentPostTag] does, looped.
     *  Bluesky posts only (e621's tags are e621's own, and a post with no
     *  URI can't be saved). Shown first where the post is on screen,
     *  saved behind it. */
    /** The selection Tag popup's multi-tag edit: adds [adds] and removes
     *  [removes] on every picked post, in one local pass and one save
     *  pass. A tag named in both is removed (the "-" wins). */
    fun editTags(items: List<MediaItem>, adds: List<String>, removes: List<String>) {
        if (_appMode.value != AppMode.BLUESKY) return
        val cleanAdds = adds.map { com.mediaviewer.tagging.normalizeTypedTag(it) }.filter { it.isNotBlank() }.distinct()
        val cleanRemoves = removes.map { com.mediaviewer.tagging.normalizeTypedTag(it) }.filter { it.isNotBlank() }.distinct()
        if (cleanAdds.isEmpty() && cleanRemoves.isEmpty()) return
        val picked = items.filter { it.postUri.isNotBlank() && it.e621PostId == null }
        if (picked.isEmpty()) return
        // Shown first, saved behind it.
        val list = _mediaItems.value.toMutableList()
        var changed = false
        picked.forEach { item ->
            val i = list.indexOfFirst { it.postUri == item.postUri }.takeIf { it >= 0 } ?: return@forEach
            val now = list[i].tags.split(" ").filter { it.isNotBlank() }
            val next = (now + cleanAdds.filterNot { it in now }) - cleanRemoves.toSet()
            if (next != now) { list[i] = list[i].copy(tags = next.joinToString(" ")); changed = true }
        }
        viewModelScope.launch(ioDispatcher) {
            if (stoppedFromTags()) return@launch
            if (changed) withContext(Dispatchers.Main) { _mediaItems.value = list }
            picked.forEach { item ->
                val adding = cleanAdds.filter { saidByAnother(item.postUri, listOf(it)) == null }; val removing = cleanRemoves.filter { saidByAnother(item.postUri, listOf(it)) == null }
                shareTags(item.postUri, adding, removing, many = picked.size > 1)
                cloudTags = cloudTags + (item.postUri to (cloudTags[item.postUri].orEmpty() - cleanRemoves.toSet() + cleanAdds).distinct())
            }
        }
    }

    fun navigateNext() {
        val next = _currentIndex.value + 1
        if (next < _mediaItems.value.size) {
            _navDirection.value = 1
            _currentIndex.value = next
            commentsFollowPost()
            // Fetch the next page well before the end is reached.
            if (next >= _mediaItems.value.size - 15) loadMore()
        } else {
            // At the very end (a page that failed, or arrived late): ask again.
            loadMore()
        }
    }

    fun navigatePrev() {
        val prev = _currentIndex.value - 1
        if (prev >= 0) {
            _navDirection.value = -1
            _currentIndex.value = prev
            commentsFollowPost()
        }
    }

    /** With the comments open beside the post (landscape), moving to another
     *  post shows that post's comments. */
    private fun commentsFollowPost() {
        if (_screenState.value != ScreenState.COMMENTS) return
        val id = _mediaItems.value.getOrNull(_currentIndex.value)?.id ?: return
        viewModelScope.launch {
            // (currentItem catches up with the new index a moment later.)
            kotlinx.coroutines.withTimeoutOrNull(2_000) { currentItem.first { it?.id == id } } ?: return@launch
            if (_screenState.value != ScreenState.COMMENTS) return@launch
            loadComments()
            attachAiTagsToCurrentItem()
        }
    }

    fun navigateTo(index: Int) {
        val item = _mediaItems.value.getOrNull(index) ?: return
        if (_screenState.value == ScreenState.GRID) com.mediaviewer.ui.StackFlight.openPost(item.id) { showPost(index) } else showPost(index)
    }

    private fun showPost(index: Int) {
        if (index in _mediaItems.value.indices) {
            if (_screenState.value == ScreenState.GRID) postFromGrid = _mediaItems.value.first().id
            _navDirection.value = if (index > _currentIndex.value) 1 else -1
            _currentIndex.value = index
            _screenState.value  = ScreenState.FEED
        }
    }

    // ── Social Actions (optimistic updates) ───────────────────────────────────

    /** Bluesky doesn't let you like, repost, quote or follow someone who's
     *  blocked you (its own app refuses too), so those are switched off. */
    /** From e621: by the post itself, as any feed can have some in it. */
    private fun isE621(item: MediaItem?): Boolean = item?.e621PostId != null || _appMode.value == AppMode.E621

    /** Something only an e621 account can do; says so without one. */
    private fun needsE621(): Boolean {
        if (_e621LoggedIn.value) return false
        showToast("Connect e621 in Settings first")
        return true
    }

    private fun blocksViewer(item: MediaItem): Boolean =
        item.authorBlocksViewer || com.mediaviewer.util.BlockedAccounts.isBlockedBy(item.author.did)

    /** Double tap on a post: like it (e621: favorite it) — never unlike. */
    fun likeFromDoubleTap() {
        val item = currentItem.value ?: return
        if (!isE621(item)) { if (!item.isLiked) toggleLike() }
        else if (!item.isBookmarked) toggleBookmark()
    }

    /** [target]: a post of a list (v4's Timeline sub-tab), not the one on screen. */
    fun toggleLike(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (!isE621(item) && blocksViewer(item)) { showToast("This user has you blocked"); return }
        if (!isE621(item)) {
            if (item.isLiked) {
                // Optimistic unlike
                updateItem(item) { it.copy(isLiked = false, likeUri = null, likeCount = (item.likeCount - 1).coerceAtLeast(0)) }
                viewModelScope.launch(ioDispatcher) {
                    val likeUri = item.likeUri ?: return@launch
                    withBskySession { bskyRepo.unlikePost(it, _bskyDid.value, likeUri) }
                        .onFailure { updateItem(item) { it.copy(isLiked = true, likeUri = item.likeUri, likeCount = item.likeCount) } }
                }
            } else {
                // Optimistic like
                updateItem(item) { it.copy(isLiked = true, likeCount = item.likeCount + 1) }
                viewModelScope.launch(ioDispatcher) {
                    withBskySession { bskyRepo.likePost(it, _bskyDid.value, item.postUri, item.postCid) }
                        .onSuccess { uri ->
                            updateItem(item) { it.copy(likeUri = uri) }
                            if (_downloadOnLike.value) {
                                enqueueDownload(item)
                                updateItem(item) { it.copy(isDownloaded = true) }
                            }
                            maybeTagOnLike(item)
                        }
                        .onFailure { updateItem(item) { it.copy(isLiked = false, likeCount = item.likeCount) } }
                }
            }
        }
    }

    fun toggleRepost(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) return
        if (!isE621(item) && blocksViewer(item)) { showToast("This user has you blocked"); return }
        if (item.isReposted) {
            updateItem(item) { it.copy(isReposted = false, repostUri = null, repostCount = (item.repostCount - 1).coerceAtLeast(0)) }
            viewModelScope.launch(ioDispatcher) {
                val repostUri = item.repostUri ?: return@launch
                withBskySession { bskyRepo.unrepost(it, _bskyDid.value, repostUri) }
                    .onFailure { updateItem(item) { it.copy(isReposted = true, repostUri = item.repostUri, repostCount = item.repostCount) } }
            }
        } else {
            updateItem(item) { it.copy(isReposted = true, repostCount = item.repostCount + 1) }
            viewModelScope.launch(ioDispatcher) {
                withBskySession { bskyRepo.repostPost(it, _bskyDid.value, item.postUri, item.postCid) }
                    .onSuccess { uri -> updateItem(item) { it.copy(repostUri = uri) } }
                    .onFailure { updateItem(item) { it.copy(isReposted = false, repostCount = item.repostCount) } }
            }
        }
    }

    fun toggleBookmark(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (isE621(item)) {
            val pid = item.e621PostId ?: return
            if (needsE621()) return
            if (item.isBookmarked) {
                updateItem(item) { it.copy(isBookmarked = false) }
                viewModelScope.launch(ioDispatcher) {
                    e621Repo.removeFavorite(e621Username, e621ApiKey, pid)
                        .onFailure { updateItem(item) { it.copy(isBookmarked = true) } }
                }
            } else {
                updateItem(item) { it.copy(isBookmarked = true) }
                viewModelScope.launch(ioDispatcher) {
                    e621Repo.addFavorite(e621Username, e621ApiKey, pid)
                        .onSuccess {
                            if (_downloadOnLike.value) {
                                enqueueDownload(item)
                                updateItem(item) { it.copy(isDownloaded = true) }
                            }
                            maybeTagOnLike(item)
                        }
                        .onFailure { updateItem(item) { it.copy(isBookmarked = false) } }
                }
            }
        } else {
            val wasBookmarked = item.isBookmarked
            // v3: tapping Save asks which folder, without saving first.
            if (com.mediaviewer.util.UiToggles.v3Ui && item.postUri.isNotBlank()) {
                com.mediaviewer.ui.LocalOverlays.bookmarkFolderFor = item
                return
            }
            // Tapping a saved post's bookmark opens its folders instead of
            // unsaving it: they may want it in another folder too, or out of
            // just one (unsaving is a tap away in there).
            if (wasBookmarked) { com.mediaviewer.ui.LocalOverlays.bookmarkFolderFor = item; return }
            updateItem(item) { it.copy(isBookmarked = !wasBookmarked, bookmarkCount = (item.bookmarkCount + if (wasBookmarked) -1 else 1).coerceAtLeast(0)) }
            // Saved only in folders: unsaving takes it out of them (it isn't
            // in Bluesky's Bookmarks to remove).
            if (wasBookmarked && com.mediaviewer.util.LocalData.isInAnyBookmarkFolder(item.postUri)) {
                com.mediaviewer.util.LocalData.removeFromAllBookmarkFolders(item.postUri)
                viewModelScope.launch(ioDispatcher) { withBskySession { bskyRepo.removeBookmark(it, item.postUri) } }
                return
            }
            viewModelScope.launch(ioDispatcher) {
                if (wasBookmarked) {
                    withBskySession { bskyRepo.removeBookmark(it, item.postUri) }
                        // No longer saved: it leaves any bookmark folder too.
                        .onSuccess { withContext(Dispatchers.Main) { com.mediaviewer.util.LocalData.removeFromAllBookmarkFolders(item.postUri) } }
                        .onFailure { updateItem(item) { it.copy(isBookmarked = true) } }
                } else {
                    withBskySession { bskyRepo.addBookmark(it, item.postUri, item.postCid) }
                        .onFailure { updateItem(item) { it.copy(isBookmarked = false) } }
                }
            }
        }
    }

    fun e621Vote(vote: Int) {
        val item = currentItem.value ?: return
        val pid  = item.e621PostId ?: return
        if (needsE621()) return
        val newVote = if (item.e621UserVote == vote) 0 else vote
        updateItem(item) { it.copy(e621UserVote = newVote) }
        viewModelScope.launch(ioDispatcher) {
            e621Repo.votePost(e621Username, e621ApiKey, pid, if (newVote == 0) (vote * -1) else newVote)
                .onFailure { updateItem(item) { it.copy(e621UserVote = item.e621UserVote) } }
        }
    }

    /** The Followers / Following popup: one page of [did]'s list. */
    suspend fun followListPage(did: String, followers: Boolean, cursor: String?): Result<Pair<List<AuthorInfo>, String?>> {
        if (!_bskyLoggedIn.value) return Result.failure(IllegalStateException("Not signed in"))
        var r = bskyRepo.getFollowListPage(bskyToken, did, followers, cursor)
        if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) r = bskyRepo.getFollowListPage(bskyToken, did, followers, cursor)
        return r
    }

    /** Follows (or unfollows) [author] from the Followers / Following popup;
     *  the new follow record's URI (null once unfollowed), or a failure. */
    suspend fun followFromList(author: AuthorInfo, follow: Boolean): Result<String?> = withContext(ioDispatcher) {
        if (follow) bskyRepo.followUser(bskyToken, _bskyDid.value, author.did).map { uri -> uri as String? }
            .also { if (it.isSuccess && _autoAddToOnFollow.value) openListPicker(author.did) }
        else {
            val uri = author.followingUri ?: return@withContext Result.failure(IllegalStateException("No follow to undo"))
            bskyRepo.unfollowUser(bskyToken, _bskyDid.value, uri).map { null as String? }
                .also { if (it.isSuccess) unsubscribeOnUnfollow(author.did) }
        }
    }

    fun toggleFollow(target: MediaItem? = null) {
        val item   = target ?: currentItem.value ?: return
        if (isE621(item)) { toggleE621Follow(); return }
        if (!isE621(item) && blocksViewer(item)) { showToast("This user has you blocked"); return }
        val author = item.author
        if (author.isFollowing) {
            updateAuthor(author) { it.copy(isFollowing = false, followingUri = null) }
            viewModelScope.launch(ioDispatcher) {
                val followUri = author.followingUri ?: return@launch
                val unfollowed = withBskySession { bskyRepo.unfollowUser(it, _bskyDid.value, followUri) }
                    .onFailure { updateAuthor(author) { it.copy(isFollowing = true, followingUri = followUri) } }
                if (unfollowed.isSuccess) unsubscribeOnUnfollow(author.did)
            }
        } else {
            updateAuthor(author) { it.copy(isFollowing = true) }
            viewModelScope.launch(ioDispatcher) {
                withBskySession { bskyRepo.followUser(it, _bskyDid.value, author.did) }
                    .onSuccess { uri ->
                        updateAuthor(author) { it.copy(followingUri = uri) }
                        // Item 2: only auto-open the "Add To" popup if the user opted in
                        if (_autoAddToOnFollow.value) openListPicker(author.did)
                    }
                    .onFailure { updateAuthor(author) { it.copy(isFollowing = false) } }
            }
        }
    }

    /** Warms Coil's cache for each list's custom icon in the background, so the
     *  Add To menu — including the merged List/Starter Pack view, which shows the
     *  real List icon rather than the generic one — opens with icons already
     *  loaded instead of popping in one by one. Starter packs have no custom
     *  icon of their own in this app (they show the generic icon), so only list
     *  avatars need prefetching. */
    private fun prefetchListAvatars(lists: List<BskyList>) {
        platform.preloadImages(lists.mapNotNull { it.avatar }.distinct())
    }

    /** Prefetch user's lists and starter packs in the background.
     *  Called right after login so the picker opens instantly. */
    private fun prefetchUserLists() {
        if (!_bskyLoggedIn.value || _bskyDid.value.isBlank()) return
        viewModelScope.launch(ioDispatcher) {
            val listJob = launch {
                bskyRepo.getUserLists(bskyToken, _bskyDid.value)
                    .onSuccess { _userLists.value = it; prefetchListAvatars(it) }
            }
            val packJob = launch {
                bskyRepo.getUserStarterPacks(bskyToken, _bskyDid.value)
                    .onSuccess { _userStarterPacks.value = it }
            }
            listJob.join(); packJob.join()
        }
    }

    // Add To's + / − buttons: which lists (by list URI) the picked account
    // is already on, with the list item to delete when removing them.
    private val _listMemberships = MutableStateFlow<Map<String, String>>(emptyMap())
    val listMemberships: StateFlow<Map<String, String>> = _listMemberships
    private val _listMembershipsLoading = MutableStateFlow(false)
    val listMembershipsLoading: StateFlow<Boolean> = _listMembershipsLoading
    /** List URIs with an add/remove in flight. */
    private val _listMembershipBusy = MutableStateFlow<Set<String>>(emptySet())
    val listMembershipBusy: StateFlow<Set<String>> = _listMembershipBusy
    private var listMembershipJob: Job? = null

    /** Memberships looked up recently, by account (did -> time, list URI -> item URI). */
    private val listMembershipCache = com.mediaviewer.platform.ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    private val listMembershipFetches = com.mediaviewer.platform.ConcurrentHashMap<String, Job>()

    /** Starts looking up which of your lists [did] is on before Add To is
     *  even opened (the More menu or a profile page opening), so the
     *  + / − buttons are already right the moment it appears. */
    fun prefetchListMemberships(did: String) {
        if (!_bskyLoggedIn.value || did.isBlank()) return
        val cached = listMembershipCache[did]
        if (cached != null && com.mediaviewer.platform.currentTimeMillis() - cached.first < 5 * 60_000L) return
        fetchListMemberships(did)
    }

    private fun fetchListMemberships(did: String): Job {
        listMembershipFetches[did]?.takeIf { it.isActive }?.let { return it }
        val job = viewModelScope.launch(ioDispatcher) {
            bskyRepo.getListMemberships(bskyToken, _bskyDid.value, did).onSuccess { map ->
                listMembershipCache[did] = com.mediaviewer.platform.currentTimeMillis() to map
                if (_listPickerTargetDid.value == did) _listMemberships.value = map
            }
            if (_listPickerTargetDid.value == did) _listMembershipsLoading.value = false
        }
        listMembershipFetches[did] = job
        return job
    }

    private fun loadListMemberships(targetDid: String) {
        val cached = listMembershipCache[targetDid]
        // Known already: shown straight away, refreshed quietly underneath.
        _listMemberships.value = cached?.second ?: emptyMap()
        _listMembershipsLoading.value = cached == null
        listMembershipJob = fetchListMemberships(targetDid)
    }

    /** Add To's + / − button: adds the account to [listUri] (and, merged
     *  with a same-named starter pack, to [additionalListUri] too), or takes
     *  them back off if they're already on it. The popup stays open. */
    fun toggleListMembership(listUri: String, additionalListUri: String? = null) {
        val targetDid = _listPickerTargetDid.value ?: return
        if (listUri in _listMembershipBusy.value) return
        val uris = listOfNotNull(listUri, additionalListUri)
        _listMembershipBusy.value = _listMembershipBusy.value + listUri
        tapHaptic()
        viewModelScope.launch(ioDispatcher) {
            // Tapped before the lookup finished: let it finish first, so an
            // account that's already on the list isn't added twice.
            if (_listMembershipsLoading.value) listMembershipJob?.join()
            val removing = _listMemberships.value.containsKey(listUri)
            var failed: String? = null
            for (uri in uris) {
                if (removing) {
                    val itemUri = _listMemberships.value[uri] ?: continue
                    bskyRepo.removeFromList(bskyToken, _bskyDid.value, itemUri)
                        .onSuccess { _listMemberships.value = _listMemberships.value - uri }
                        .onFailure { failed = "Couldn't remove them: ${it.message}" }
                } else {
                    if (_listMemberships.value.containsKey(uri)) continue
                    bskyRepo.addToList(bskyToken, _bskyDid.value, uri, targetDid)
                        .onSuccess { itemUri ->
                            _listMemberships.value = _listMemberships.value + (uri to itemUri)
                            // Add To sorts by most recently added-to (on-device only).
                            com.mediaviewer.util.ListRecency.noteAdded(uri)
                        }
                        .onFailure { failed = "Couldn't add them: ${it.message}" }
                }
            }
            failed?.let { _errorMessage.value = it }
            listMembershipCache[targetDid] = com.mediaviewer.platform.currentTimeMillis() to _listMemberships.value
            // Keep the member counts under each list honest.
            if (failed == null) {
                val delta = if (removing) -1 else 1
                _userLists.value = _userLists.value.map { l ->
                    if (l.uri in uris) l.copy(itemCount = ((l.itemCount ?: 0) + delta).coerceAtLeast(0)) else l
                }
                _userStarterPacks.value = _userStarterPacks.value.map { p ->
                    if (p.record?.list?.let { it in uris } == true) p.copy(listItemCount = ((p.listItemCount ?: 0) + delta).coerceAtLeast(0)) else p
                }
            }
            _listMembershipBusy.value = _listMembershipBusy.value - listUri
        }
    }

    /** Add To → double-tap a name → rename. [recordUris]: every record to
     *  rename (a list; a starter pack and its own list; or, from the Both
     *  tab, the list plus the starter pack and its list). [onDone] gets null
     *  on success or an error. */
    fun renamePickerEntry(recordUris: List<String>, newName: String, onDone: (String?) -> Unit) {
        val clean = newName.trim()
        if (clean.isBlank() || recordUris.isEmpty()) { onDone(null); return }
        viewModelScope.launch(ioDispatcher) {
            var error: String? = null
            for (uri in recordUris.distinct()) {
                bskyRepo.renameNamedRecord(bskyToken, _bskyDid.value, uri, clean).onFailure { error = it.message ?: "Couldn't rename it" }
            }
            val renamed = if (error == null) recordUris.toSet() else emptySet()
            _userLists.value = _userLists.value.map { if (it.uri in renamed) it.copy(name = clean) else it }
            _userStarterPacks.value = _userStarterPacks.value.map { p ->
                if (p.uri in renamed) p.copy(record = p.record?.copy(name = clean)) else p
            }
            withContext(Dispatchers.Main) {
                error?.let { _errorMessage.value = it }
                // A renamed list that's also a Hub row: the row takes the new
                // name, and reloads once Bluesky has re-indexed the list
                // (straight after a rename it can briefly fail to load).
                renamed.forEach { com.mediaviewer.util.HubLayout.renameList(it, clean) }
                onDone(error)
            }
            val hubRows = renamed.filter { u -> com.mediaviewer.util.HubLayout.rows.any { it.listUri == u } }
            if (hubRows.isNotEmpty()) {
                delay(4_000)
                hubRows.forEach { loadHubListIfNeeded(it, force = true) }
            }
        }
    }

    private val _creatingPickerList = MutableStateFlow(false)
    val creatingPickerList: StateFlow<Boolean> = _creatingPickerList

    /** Add To → "Create new …". [kind]: "LISTS", "MODLISTS", "STARTER_PACKS"
     *  or "BOTH" (a list and a starter pack under the same name, which Add
     *  To's Both tab then treats as one). The new entry appears at the top
     *  of its tab, ready for its + button. */
    fun createPickerList(kind: String, name: String, description: String, coverUri: com.mediaviewer.platform.PlatformUri?, onDone: (String?) -> Unit) {
        val clean = name.trim()
        if (clean.isBlank() || _creatingPickerList.value) return
        _creatingPickerList.value = true
        viewModelScope.launch(ioDispatcher) {
            val context = platform.context
            val me = _bskyDid.value
            val result = runCatching {
                if (kind == "LISTS" || kind == "MODLISTS" || kind == "BOTH") {
                    val purpose = if (kind == "MODLISTS") "modlist" else "curatelist"
                    val uri = bskyRepo.createList(bskyToken, me, clean, description.trim(), purpose, context, coverUri).getOrThrow()
                    val newList = BskyList(
                        uri = uri, cid = "", name = clean, purpose = "app.bsky.graph.defs#$purpose",
                        description = description.trim().ifBlank { null }, avatar = coverUri?.toString(), itemCount = 0
                    )
                    _userLists.value = listOf(newList) + _userLists.value
                }
                if (kind == "STARTER_PACKS" || kind == "BOTH") {
                    val (packUri, listUri) = bskyRepo.createStarterPack(bskyToken, me, clean, description.trim()).getOrThrow()
                    val pack = BskyStarterPackView(
                        uri = packUri, cid = "",
                        record = BskyStarterPackRecord(type = "app.bsky.graph.starterpack", name = clean, description = description.trim().ifBlank { null }, list = listUri),
                        listItemCount = 1
                    )
                    _userStarterPacks.value = listOf(pack) + _userStarterPacks.value
                }
            }
            _creatingPickerList.value = false
            withContext(Dispatchers.Main) {
                val err = result.exceptionOrNull()?.message
                if (err != null) _errorMessage.value = "Couldn't create it: $err" else showToast("Created \"$clean\"")
                onDone(err)
            }
        }
    }

    private fun openListPicker(targetDid: String) {
        _listPickerTargetDid.value = targetDid
        loadListMemberships(targetDid)
        // If lists are already cached from prefetch, show immediately
        if (_userLists.value.isNotEmpty() || _userStarterPacks.value.isNotEmpty()) {
            _userListsLoading.value = false
            return
        }
        // Otherwise fetch now (first login or cleared cache)
        viewModelScope.launch(ioDispatcher) {
            _userListsLoading.value = true
            val listJob = launch {
                bskyRepo.getUserLists(bskyToken, _bskyDid.value)
                    .onSuccess { _userLists.value = it; prefetchListAvatars(it) }
            }
            val packJob = launch {
                bskyRepo.getUserStarterPacks(bskyToken, _bskyDid.value)
                    .onSuccess { _userStarterPacks.value = it }
            }
            listJob.join(); packJob.join()
            _userListsLoading.value = false
        }
    }

    fun dismissListPicker() {
        _listPickerTargetDid.value = null
        _listMembershipsLoading.value = false
    }

    fun addAccountToList(listUri: String, additionalListUri: String? = null) {
        val targetDid = _listPickerTargetDid.value ?: return
        _listPickerTargetDid.value = null
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.addToList(bskyToken, _bskyDid.value, listUri, targetDid)
                .onSuccess { com.mediaviewer.util.ListRecency.noteAdded(listUri); showToast("Added to list") }
                .onFailure { _errorMessage.value = "Add to list failed: ${it.message}" }
            if (additionalListUri != null) {
                bskyRepo.addToList(bskyToken, _bskyDid.value, additionalListUri, targetDid)
                    .onSuccess { showToast("Added to starter pack") }
                    .onFailure { _errorMessage.value = "Add to starter pack failed: ${it.message}" }
            }
        }
    }

    /** The Timeline's Download, from its button and from the shortcuts wheel alike. */
    fun downloadCurrentItem(target: MediaItem? = null) {
        val item = target ?: currentItem.value ?: return
        if (item.isDownloaded) com.mediaviewer.util.PostDownloads.startedAgain(item.id)
        downloadItem(item)
        updateItem(item) { it.copy(isDownloaded = true) }
    }

    private fun downloadItem(item: MediaItem) {
        if (item.isTextOnly) return
        // One of several pictures open on its own: only that one.
        val open = com.mediaviewer.ui.OpenPicture.index.takeIf { com.mediaviewer.ui.OpenPicture.postId == item.id && item.mediaGroup.size > 1 }
        if (open != null) item.mediaGroup.getOrNull(open)?.let { img ->
            com.mediaviewer.util.PostDownloads.start(item.id, asGif = false, jobIds = listOf("${item.id}_$open"))
            enqueueDownload(img.mediaUrl, "${item.id}_$open")
            return
        }
        // The bubble at the top of the post (one job per picture).
        val jobs = if (item.mediaGroup.size > 1) item.mediaGroup.indices.map { "${item.id}_$it" } else listOf(item.id)
        com.mediaviewer.util.PostDownloads.start(item.id, asGif = false, jobIds = jobs)
        enqueueDownload(item)
    }

    /** Downloads the current post's media as a full-quality GIF (item 4). Images
     *  are saved losslessly (no re-encoding); only video is truly re-encoded into
     *  an animated GIF, since that's the only way to get a real multi-frame GIF. */
    fun downloadCurrentItemAsGif() {
        val item = currentItem.value ?: return
        downloadItemAsGif(item)
        updateItem(item) { it.copy(isGifDownloaded = true) }
    }

    private fun downloadItemAsGif(item: MediaItem) {
        if (item.isTextOnly) return
        val jobs = if (item.mediaGroup.size > 1) item.mediaGroup.indices.map { "gif_${item.id}_$it" } else listOf("gif_${item.id}")
        com.mediaviewer.util.PostDownloads.start(item.id, asGif = true, jobIds = jobs)
        if (item.mediaGroup.size > 1) {
            item.mediaGroup.forEachIndexed { i, img ->
                platform.enqueueGifDownload(img.mediaUrl, false, "gif_${item.id}_$i")
            }
        } else {
            val sourceUrl = if (item.isVideo) (item.videoPlaylistUrl.takeUnless { it.isNullOrBlank() } ?: item.mediaUrl) else item.mediaUrl
            val did = item.author.did.takeIf { item.isVideo && it.isNotBlank() }
            val cid = item.videoBlobCid.takeIf { item.isVideo }
            platform.enqueueGifDownload(sourceUrl, item.isVideo, "gif_${item.id}", blobDid = did, blobCid = cid)
        }
    }

    // ── Selection mode (several posts at once, in the order picked) ──

    /** Downloads each of [items] (as GIFs with [asGif]), in order. */
    fun downloadItems(items: List<MediaItem>, asGif: Boolean) {
        val media = items.filterNot { it.isTextOnly }
        if (media.isEmpty()) { showToast("Nothing to download"); return }
        media.forEach { if (asGif) downloadItemAsGif(it) else downloadItem(it) }
        showToast("Downloading ${media.size} post${if (media.size == 1) "" else "s"}")
    }

    /** Archives each of your own [items], one after another (each with its
     *  own self-thread, see archivePost), then reads the profile again. */
    fun archiveItems(items: List<MediaItem>) {
        val mine = items.filter { it.postUri.isNotBlank() && it.author.did == _bskyDid.value }
        if (mine.isEmpty() || _archiveBusy.value) return
        if (!com.mediaviewer.util.Supporter.active) { com.mediaviewer.util.Supporter.openPage(); return }
        _archiveBusy.value = true
        showToast("Archiving ${mine.size} post${if (mine.size == 1) "" else "s"}…")
        viewModelScope.launch(ioDispatcher) {
            com.mediaviewer.util.PostArchive.init(platform.context)
            var done = 0
            var replies = 0
            val gone = HashSet<String>()
            for (item in mine) {
                // (A reply already archived with its parent above is skipped.)
                if (item.postUri in gone) continue
                var r = bskyRepo.archivePost(bskyToken, _bskyDid.value, platform.context, item)
                if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    r = bskyRepo.archivePost(bskyToken, _bskyDid.value, platform.context, item)
                }
                r.onSuccess { archived ->
                    withContext(Dispatchers.Main) { com.mediaviewer.util.PostArchive.add(archived) }
                    gone += item.postUri; archived.thread.forEach { gone += it.uri }
                    done++; replies += archived.thread.size
                }.onFailure { _errorMessage.value = "Couldn't archive a post: ${it.message}" }
                // (Gently: each archive is several reads and writes on your PDS.)
                kotlinx.coroutines.delay(400)
            }
            withContext(Dispatchers.Main) { dropPosts(gone) }
            _archiveBusy.value = false
            // (Same wording as archiving one post, counting the replies that went with them.)
            showToast(when {
                done == 1 && replies == 0 -> "Post archived"
                done == 1 -> "Post and $replies replies archived"
                replies == 0 -> "$done posts archived"
                else -> "$done posts and $replies replies archived"
            })
            withContext(Dispatchers.Main) { refreshProfileAfterEdit() }
        }
    }

    /** Deletes each of your own [items] — in batches of writes, not one
     *  request per post, to stay well inside your PDS's limits — then
     *  reads the profile again. */
    fun deleteItems(items: List<MediaItem>) {
        val mine = items.filter { it.postUri.isNotBlank() && it.author.did == _bskyDid.value }
        if (mine.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            var r = bskyRepo.deletePosts(bskyToken, _bskyDid.value, mine.map { it.postUri })
            if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                r = bskyRepo.deletePosts(bskyToken, _bskyDid.value, mine.map { it.postUri })
            }
            r.onSuccess { deleted ->
                withContext(Dispatchers.Main) { dropPosts(deleted.toSet()) }
                showToast("${deleted.size} post${if (deleted.size == 1) "" else "s"} deleted")
            }.onFailure { _errorMessage.value = "Couldn't delete the posts: ${it.message}" }
            withContext(Dispatchers.Main) { refreshProfileAfterEdit() }
        }
    }

    /** Takes posts that are gone off the feed on screen. */
    private fun dropPosts(uris: Set<String>) {
        if (uris.isEmpty()) return
        val remaining = _mediaItems.value.filterNot { it.postUri in uris }
        _mediaItems.value = remaining
        _currentIndex.value = _currentIndex.value.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
    }

    /** The open profile (if any) read again after posts were taken off it. */
    private fun refreshProfileAfterEdit() {
        val cur = _profileOverlay.value ?: return
        if (cur.refreshing) return
        refreshProfile()
    }

    // ── Comments ──────────────────────────────────────────────────────────────

    // Comments are fetched as soon as a post settles on screen (not when the
    // sheet opens), so swiping up shows them straight away with no spinner.
    // A small per-post cache keeps swiping back and forth free.
    private class CachedComments(val atMs: Long, val list: List<CommentItem>)
    // Least-recently-used, at most 30 posts.
    private val commentsCache = com.mediaviewer.util.LruMap<String, CachedComments>(30)
    @kotlin.concurrent.Volatile private var commentsShownFor: String? = null
    private fun commentKey(item: MediaItem) = "${isE621(item)}:${item.id}"
    private fun cachedComments(key: String): CachedComments? = com.mediaviewer.platform.synchronizedCompat(commentsCache) { commentsCache[key] }
    private fun putCachedComments(key: String, list: List<CommentItem>) {
        com.mediaviewer.platform.synchronizedCompat(commentsCache) {
            commentsCache[key] = CachedComments(com.mediaviewer.platform.currentTimeMillis(), list)
        }
    }

    init {
        viewModelScope.launch {
            currentItem.distinctUntilChangedBy { it?.id }.collectLatest { item ->
                if (item == null) return@collectLatest
                showCommentsFor(item)
                // Right away — no waiting on the post first — so opening the
                // comments finds them ready.
                prefetchComments(item)
                // Then the posts either side — the next two and the one
                // before — so swiping on finds their comments already here.
                val items = _mediaItems.value
                val at = items.indexOfFirst { it.id == item.id }
                if (at >= 0) listOf(at + 1, at + 2, at - 1).forEach { i -> items.getOrNull(i)?.let { prefetchComments(it) } }
            }
        }
    }

    /** Fetches [item]'s comments into the cache if they aren't there yet (a
     *  post with no replies is known to have none without asking). */
    private fun prefetchComments(item: MediaItem) {
        val key = commentKey(item)
        if (cachedComments(key) != null) return
        if (!isE621(item) && item.replyCount == 0 && item.postUri.isNotBlank()) {
            putCachedComments(key, emptyList())
            if (commentsShownFor == key) { _comments.value = emptyList(); _commentsLoading.value = false }
        } else {
            fetchComments(item)
        }
    }

    /** Points the sheet at [item]'s comments (cached ones right away). */
    private fun showCommentsFor(item: MediaItem) {
        val key = commentKey(item)
        if (commentsShownFor == key) return
        commentsShownFor = key
        val cached = cachedComments(key)
        _comments.value = cached?.list ?: emptyList()
        _commentsLoading.value = cached == null
    }

    // Posts whose comments are being fetched right now (so one isn't asked
    // for twice at once — the prefetch and opening the sheet, say).
    private val commentsInFlight = mutableSetOf<String>()

    private fun fetchComments(item: MediaItem) {
        val key = commentKey(item)
        if (!com.mediaviewer.platform.synchronizedCompat(commentsInFlight) { commentsInFlight.add(key) }) {
            if (commentsShownFor == key && _comments.value.isEmpty()) _commentsLoading.value = true
            return
        }
        viewModelScope.launch(ioDispatcher) {
          try {
            if (commentsShownFor == key && _comments.value.isEmpty()) _commentsLoading.value = true
            val result: Result<List<CommentItem>>? = if (!isE621(item)) {
                if (item.postUri.isBlank()) null else bskyRepo.getPostThread(bskyToken, item.postUri)
            } else {
                item.e621PostId?.let { pid -> e621Repo.getComments(e621Username, e621ApiKey, pid) }
            }
            result?.onSuccess { list ->
                putCachedComments(key, list)
                if (commentsShownFor == key) _comments.value = list
            }?.onFailure {
                // A background prefetch failing stays quiet; only report it
                // when the sheet is actually open on this post.
                if (commentsShownFor == key && _screenState.value == ScreenState.COMMENTS) _errorMessage.value = it.message
            }
            if (commentsShownFor == key) _commentsLoading.value = false
          } finally {
            com.mediaviewer.platform.synchronizedCompat(commentsInFlight) { commentsInFlight.remove(key) }
          }
        }
    }

    /** Opening the sheet / after posting: show what's cached and refresh if
     *  it's missing, stale (2 min) or [force]d. */
    private fun loadComments(force: Boolean = false) {
        val item = currentItem.value ?: return
        showCommentsFor(item)
        val cached = cachedComments(commentKey(item))
        if (force || cached == null || com.mediaviewer.platform.currentTimeMillis() - cached.atMs > 120_000) fetchComments(item)
    }

    // Item 20: replying to a specific comment now actually threads the reply
    // under that comment (parent = the tapped comment's own uri/cid) instead
    // of always posting a fresh top-level reply to the post with just an
    // "@handle" tacked onto the text. The root stays the original post, same
    // as Bluesky's own reply-thread semantics.
    fun postComment(
        text: String, replyTo: CommentItem? = null, media: List<com.mediaviewer.platform.PlatformUri> = emptyList(),
        /** Content-warning self-labels for the attached media (Bluesky's). */
        selfLabels: List<String> = emptyList(),
        /** A GIF from the picker, posted as Bluesky's own GIF comments are. */
        gif: com.mediaviewer.repository.ColibriGif? = null
    ) {
        val item = currentItem.value ?: return
        // (A GIF that has to be uploaded counts as media; see below.)
        val uploadGif = gif != null && com.mediaviewer.repository.colibriBlobKey(gif.fileLink) != null
        if (media.isNotEmpty() || uploadGif) com.mediaviewer.util.CommentSend.sending = true
        // Item 8: haptic tap on sending a comment.
        tapHaptic()
        viewModelScope.launch(ioDispatcher) {
          // (The comment box is free again however this ends.)
          try {
            if (stoppedFrom(com.mediaviewer.util.ModLimit.COMMENTING)) return@launch
            // Custom emoji (see richTextWithEmoji): the comment box's
            // library for this account, as in runCatchingComposePost.
            val emojiStore = runCatching {
                val store = com.mediaviewer.util.EmojiStore.get(platform.context)
                store.useAccount(_bskyDid.value)
                store
            }.getOrNull()
            if (!isE621(item)) {
                val parentUri = replyTo?.uri?.takeIf { it.isNotBlank() } ?: item.postUri
                // Fix: the first comment of a session could silently fail —
                // the sign-in had usually lapsed while the app sat idle (and
                // nothing renewed it here), or the post's cid wasn't known
                // yet. Both are covered now, and a reply that the server
                // hasn't listed yet is looked for again a moment later.
                var postCid = item.postCid
                if (postCid.isBlank()) {
                    postCid = bskyRepo.getPostsByUris(bskyToken, listOf(item.postUri)).getOrNull()?.firstOrNull()?.postCid.orEmpty()
                }
                val parentCid = replyTo?.cid?.takeIf { it.isNotBlank() } ?: postCid
                // The post on screen may itself be a reply: then the root is
                // its thread's root, not the post.
                val root = bskyRepo.threadRootOf(item.postUri)
                // A GIF from the picker goes as Bluesky's own GIF picker sends
                // one: a link card to the GIF's file, which is instant. Only a
                // GIF uploaded to a Colibri message (its link runs out after a
                // few hours) is uploaded instead, as Bluesky's looping GIF video.
                var upload = media
                var gifLink = gif?.let { com.mediaviewer.repository.BlueskyRepository.GifLink(com.mediaviewer.ui.gifLinkWithSize(it.fileLink, it.width, it.height), it.title) }
                if (gif != null && uploadGif) {
                    com.mediaviewer.ui.gifForUpload(platform.context, gif)?.let { upload = listOf(it); gifLink = null }
                }
                suspend fun send() = if (upload.isEmpty()) bskyRepo.replyToPost(bskyToken, _bskyDid.value,
                    root?.uri ?: item.postUri, root?.cid?.takeIf { it.isNotBlank() } ?: postCid, parentUri, parentCid, text, emojiStore = emojiStore,
                    gif = gifLink)
                else bskyRepo.replyToPostWithMedia(bskyToken, _bskyDid.value, platform.context,
                    root?.uri ?: item.postUri, root?.cid?.takeIf { it.isNotBlank() } ?: postCid, parentUri, parentCid, text, upload, selfLabels, emojiStore = emojiStore)
                var result = send()
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) result = send()
                com.mediaviewer.util.CommentSend.sending = false
                result
                    .onSuccess {
                        loadComments(force = true)
                        delay(1800)
                        loadComments(force = true)
                    }
                    .onFailure { _errorMessage.value = "Couldn't post your comment: ${it.message}" }
            } else {
                if (needsE621()) return@launch
                e621Repo.createComment(e621Username, e621ApiKey, item.e621PostId ?: return@launch, text)
                    .onSuccess { loadComments(force = true) }
                    .onFailure { _errorMessage.value = it.message }
            }
          } finally {
            com.mediaviewer.util.CommentSend.sending = false
          }
        }
    }

    fun likeComment(comment: CommentItem) {
        if (isE621(currentItem.value)) return
        val newLiked = !comment.isLiked
        updateComment(comment.id) { it.copy(isLiked = newLiked, likeCount = if (newLiked) it.likeCount + 1 else (it.likeCount - 1).coerceAtLeast(0)) }
        viewModelScope.launch(ioDispatcher) {
            if (comment.isLiked) {
                val likeUri = comment.likeUri ?: return@launch
                withBskySession { bskyRepo.unlikeComment(it, _bskyDid.value, likeUri) }
                    .onFailure { updateComment(comment.id) { it.copy(isLiked = comment.isLiked, likeCount = comment.likeCount) } }
            } else {
                withBskySession { bskyRepo.likeComment(it, _bskyDid.value, comment.uri, comment.cid) }
                    .onSuccess { uri -> updateComment(comment.id) { it.copy(likeUri = uri) } }
                    .onFailure { updateComment(comment.id) { it.copy(isLiked = comment.isLiked, likeCount = comment.likeCount) } }
            }
        }
    }

    fun voteComment(comment: CommentItem, vote: Int) {
        if (!isE621(currentItem.value) || needsE621()) return
        val newVote = if (comment.e621UserVote == vote) 0 else vote
        updateComment(comment.id) { it.copy(e621UserVote = newVote) }
        viewModelScope.launch(ioDispatcher) {
            val id = comment.id.toIntOrNull() ?: return@launch
            e621Repo.voteComment(e621Username, e621ApiKey, id, if (newVote == 0) vote * -1 else newVote)
                .onFailure { updateComment(comment.id) { it.copy(e621UserVote = comment.e621UserVote) } }
        }
    }

    // ── Downloads ─────────────────────────────────────────────────────────────

    fun setDownloadOnLike(enabled: Boolean) {
        viewModelScope.launch { prefs.setDownloadOnLike(enabled) }
    }

    fun setReducedAnimations(enabled: Boolean) {
        _reducedAnimations.value = enabled
        viewModelScope.launch { prefs.setReducedAnimations(enabled) }
    }

    fun setCombineListsAndPacks(enabled: Boolean) {
        _combineListsAndPacks.value = enabled
        viewModelScope.launch { prefs.setCombineListsAndPacks(enabled) }
    }

    fun downloadAllLiked() {
        if (_downloadProgress.value?.isRunning == true) return
        cancelDownloadFlag = false
        if (_appMode.value == AppMode.BLUESKY) downloadAllBskyLiked()
        else downloadAllE621Favorites()
    }

    // Settings' Data section has one Download button per service, so each
    // one has to download from ITS service regardless of which mode the feed
    // happens to be in (downloadAllLiked above picks by mode, which is only
    // right when there's a single button).
    private val _downloadIsE621 = MutableStateFlow(false)
    val downloadIsE621: StateFlow<Boolean> = _downloadIsE621

    fun downloadAllBskyLikedMedia() {
        if (_downloadProgress.value?.isRunning == true) return
        cancelDownloadFlag = false
        _downloadIsE621.value = false
        downloadAllBskyLiked()
    }

    fun downloadAllE621SavedMedia() {
        if (_downloadProgress.value?.isRunning == true) return
        cancelDownloadFlag = false
        _downloadIsE621.value = true
        downloadAllE621Favorites()
    }

    fun cancelDownloadAll() {
        cancelDownloadFlag = true
        _downloadProgress.value = _downloadProgress.value?.copy(isRunning = false)
    }

    private fun downloadAllBskyLiked() {
        viewModelScope.launch(ioDispatcher) {
            _downloadProgress.value = DownloadProgress(0, true)
            var cursor: String? = null
            var total = 0
            do {
                if (cancelDownloadFlag) break
                bskyRepo.getActorLikes(bskyToken, _bskyDid.value, cursor)
                    .onSuccess { (items, nextCursor) ->
                        items.forEach { if (!cancelDownloadFlag) { enqueueDownload(it); total++ } }
                        _downloadProgress.value = DownloadProgress(total, !cancelDownloadFlag)
                        cursor = nextCursor
                    }
                    .onFailure { cursor = null }
            } while (cursor != null && !cancelDownloadFlag)
            _downloadProgress.value = DownloadProgress(total, false)
        }
    }

    private fun downloadAllE621Favorites() {
        viewModelScope.launch(ioDispatcher) {
            _downloadProgress.value = DownloadProgress(0, true)
            var page  = 1
            var total = 0
            while (!cancelDownloadFlag) {
                val items = e621Repo.getFavorites(e621Username, e621ApiKey, page)
                    .getOrNull() ?: break
                if (items.isEmpty()) break
                items.forEach { if (!cancelDownloadFlag) { enqueueDownload(it); total++ } }
                _downloadProgress.value = DownloadProgress(total, !cancelDownloadFlag)
                page++
            }
            _downloadProgress.value = DownloadProgress(total, false)
        }
    }

    /** A profile's picture or banner (full screen › Download): its video
     *  when it has one (the original file), else the full-size picture. */
    fun downloadProfileMedia(did: String, imageUrl: String?, videoCid: String?, kind: String) {
        val id = "profile_${kind}_${did.substringAfterLast(':')}_${com.mediaviewer.platform.currentTimeMillis()}"
        when {
            !videoCid.isNullOrBlank() -> platform.enqueueVideoBlobDownload(did, videoCid, id)
            !imageUrl.isNullOrBlank() -> viewModelScope.launch(ioDispatcher) {
                // The original file (the blob on their PDS), not the CDN's
                // re-encoded JPEG; its real format is read from its first bytes.
                val raw = com.mediaviewer.ui.rawProfileImageUrl(did, imageUrl)
                // (Only its first bytes: the download itself fetches the file once.)
                val bytes = raw?.let { runCatching { com.mediaviewer.network.PlainHttp.get(it, listOf("Range" to "bytes=0-15")) }.getOrNull() }
                    ?.takeIf { it.code in 200..299 }?.body
                if (raw == null || bytes == null) { withContext(Dispatchers.Main) { enqueueDownload(imageUrl, id) }; return@launch }
                val (ext, mime) = imageKindOf(bytes)
                withContext(Dispatchers.Main) { platform.enqueueDownload(raw, "Stellar_${id}.$ext", mime, id) }
            }
            else -> return
        }
        showToast("Downloading…")
    }

    /** A picture's file extension and type, from its first bytes. */
    private fun imageKindOf(b: ByteArray): Pair<String, String> {
        fun at(i: Int) = if (i < b.size) b[i].toInt() and 0xFF else -1
        return when {
            at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 -> "png" to "image/png"
            at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 -> "gif" to "image/gif"
            at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 && at(8) == 0x57 && at(9) == 0x45 -> "webp" to "image/webp"
            at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70 && at(8) == 0x61 && at(9) == 0x76 -> "avif" to "image/avif"
            at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70 -> "heic" to "image/heic"
            else -> "jpg" to "image/jpeg"
        }
    }

    private fun enqueueDownload(url: String, uniqueId: String, isVideo: Boolean = false) {
        val (finalUrl, filename, mimeType) = urlToDownloadInfo(url, uniqueId, isVideo)
        platform.enqueueDownload(finalUrl, filename, mimeType, uniqueId)
    }

    // Bug fix (item 5): for Bluesky videos, item.mediaUrl only ever holds the
    // poster-frame thumbnail (see BlueskyRepository.parseFeedItem) — the actual
    // playable video lives at item.videoPlaylistUrl. Downloading mediaUrl
    // unconditionally meant "download video" silently saved a single still
    // frame instead of the video. Route video posts to the real source and
    // force a video/mp4 filename+mimetype regardless of the source URL's
    // extension (the playlist URL may not end in .mp4).
    private fun enqueueDownload(item: MediaItem) {
        if (item.isTextOnly) return
        if (item.mediaGroup.size > 1) {
            item.mediaGroup.forEachIndexed { i, img -> enqueueDownload(img.mediaUrl, "${item.id}_$i") }
        } else if (item.isVideo) {
            val did = item.author.did
            val cid = item.videoBlobCid
            if (did.isNotBlank() && !cid.isNullOrBlank()) {
                // Real fix: fetch the original video blob directly, instead of
                // saving the HLS playlist manifest as a fake .mp4.
                platform.enqueueVideoBlobDownload(did, cid, item.id)
            } else {
                // Fallback for sources that don't have a resolvable blob (e.g.
                // e621, whose "playlist" URL already points at a real mp4 file).
                val videoUrl = item.videoPlaylistUrl.takeUnless { it.isNullOrBlank() } ?: item.mediaUrl
                enqueueDownload(videoUrl, item.id, isVideo = true)
            }
        } else {
            enqueueDownload(item.mediaUrl, item.id)
        }
    }

    // ── AI Tagging (local, on-device) ────────────────────────────────────────
    // See com.mediaviewer.tagging.* for the actual model/DB/pipeline code.
    // This section just exposes state for the Search page's "Liked" tab, the
    // full-screen tagging overlay, and the Settings "AI Tagging" section, and
    // routes their button taps into TaggingRepository.

    data class TaggingUiState(
        val scanned: Int = 0,
        val tagged: Int = 0,
        val isRunning: Boolean = false,
        val isComplete: Boolean = false,
        val modelState: TaggerState = TaggerState.NotDownloaded,
        val errorMessage: String? = null,
        // Tagging page redesign (item 3): the post currently being fetched/
        // tagged, straight from TaggingRepository.Progress — drives the
        // overlay's full-screen "now tagging" view.
        val currentItem: MediaItem? = null,
        val lastTaggedItem: MediaItem? = null,
        val lastTags: List<String> = emptyList()
    )

    private val _taggingOverlayOpen = MutableStateFlow(false)
    val taggingOverlayOpen: StateFlow<Boolean> = _taggingOverlayOpen

    /** The tagging page opened from the timeline's tagging status: it follows
     *  the posts being tagged as they're liked or viewed. */
    private val _taggingQueueView = MutableStateFlow(false)
    val taggingQueueView: StateFlow<Boolean> = _taggingQueueView

    fun openTaggingQueueView() {
        if (!_taggingUiState.value.isRunning) _taggingQueueView.value = true
        _taggingOverlayOpen.value = true
        closeQueueViewWhenDone()
    }

    /** The tagging page opened from the status closes by itself (back to
     *  where it was opened) once the queue has nothing left to tag — after
     *  a moment, so the last post's tags can be seen. */
    private var queueViewCloseJob: Job? = null
    private fun closeQueueViewWhenDone() {
        queueViewCloseJob?.cancel()
        queueViewCloseJob = viewModelScope.launch {
            delay(QUEUE_VIEW_LINGER_MS)
            if (_taggingQueueView.value && _likeTagPending.value == 0 && !_taggingUiState.value.isRunning) {
                _taggingOverlayOpen.value = false
                _taggingQueueView.value = false
            }
        }
    }
    private val QUEUE_VIEW_LINGER_MS = 1800L

    private val _taggingUiState = MutableStateFlow(TaggingUiState())
    val taggingUiState: StateFlow<TaggingUiState> = _taggingUiState
    /** Posts in this device's OWN tag dataset (Settings' "Your Dataset"
     *  row). Kept apart from TaggingUiState.scanned, which counts every
     *  dataset's posts together — showing that on the row made it mirror
     *  an imported dataset's size. */
    private val _ownDatasetCount = MutableStateFlow(0)
    val ownDatasetCount: StateFlow<Int> = _ownDatasetCount

    // True once at least one liked post has ever been scanned — this is what
    // gates the Search page's "Liked" tab between showing the "Start
    // Tagging" prompt vs. an actual search box, and it's derived straight
    // from the on-disk dataset (see TagDatabase) rather than a separate
    // "setup complete" flag, so it can never drift out of sync with it.

    val tagPostWhenLiked: StateFlow<Boolean> =
        prefs.tagPostWhenLiked.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // Item 2 (this session): the "posts tagged at once" slider was removed
    // from Settings — see TaggingRepository.tagAllLiked's own doc comment,
    // but in short it only ever controlled fetch/decode *prefetch* depth,
    // never simultaneous inference (that's always one at a time regardless).
    // 3 was already the slider's own default; hardcoding it here means the
    // prefetch pipeline keeps exactly the same shape/behavior it always had
    // at that setting, just without a control the person had to think about
    // for something that "really doesn't make much of a difference".
    private val taggingPrefetchDepth = 3

    // likedTagSearchQuery removed — the Liked tab now reads/writes
    // _searchState.query directly (see updateLikedQueryText/submitLikedSearch
    // below), the same field the other search tabs already use, so there's
    // one query string per tab instead of a second one that could drift out
    // of sync with what the text field actually shows.
    private val _likedTagSearchResults = MutableStateFlow<List<MediaItem>>(emptyList())
    val likedTagSearchResults: StateFlow<List<MediaItem>> = _likedTagSearchResults

    // Item 4: autocomplete/autocorrect suggestions for the word currently
    // being typed in the Liked tab's search bar.
    private val _tagSuggestions = MutableStateFlow<List<String>>(emptyList())
    val tagSuggestions: StateFlow<List<String>> = _tagSuggestions
    /** How many posts each of those has, and by which other name it was found. */
    private val _tagSuggestionFacts = MutableStateFlow<Map<String, com.mediaviewer.network.AppView.Tag>>(emptyMap())
    val tagSuggestionFacts: StateFlow<Map<String, com.mediaviewer.network.AppView.Tag>> = _tagSuggestionFacts

    // Item 4 (Import/Export): every dataset imported on this device, for
    // Settings' list under the Import/Export buttons — refreshed after
    // every import/delete (see refreshImportedDatasets below).
    private val _importedDatasets = MutableStateFlow<List<TagDatasetInfo>>(emptyList())
    val importedDatasets: StateFlow<List<TagDatasetInfo>> = _importedDatasets

    // Item 4 (Import/Export): human-readable status for the last
    // export/import attempt — surfaced as a small toast-style message
    // rather than a full error dialog, since a failure here (bad file, I/O
    // error) isn't as disruptive as e.g. a login failure. Reuses
    // _errorMessage's existing display path (see MainActivity's error
    // banner) rather than a brand new one.
    private fun reportDatasetError(message: String) { _errorMessage.value = message }

    // Whether the on-device tagging model is on disk — drives Settings'
    // "Download On-Device Tagging Model" button ("Download" vs a grayed-out
    // "Downloaded") and whether the tagging options beneath it appear.
    private val _taggerModelReady = MutableStateFlow(taggingRepo.isModelReady())
    val taggerModelReady: StateFlow<Boolean> = _taggerModelReady

    private val _taggerModelDownloading = MutableStateFlow(false)
    val taggerModelDownloading: StateFlow<Boolean> = _taggerModelDownloading

    private var modelDownloadJob: Job? = null

    init {
        refreshTaggingCounts()
        refreshImportedDatasets()
    }

    /** Settings' "Download On-Device Tagging Model" button. Opens the same
     *  progress page the model download has always used (the tagging
     *  overlay's "Downloading Tagging Model" card), and closes it by itself
     *  the moment the download finishes. Closing the page early cancels the
     *  download. A failure leaves the page open showing the error. */
    fun downloadTaggerModel() {
        if (com.mediaviewer.util.TagCloud.noSpace || _taggerModelDownloading.value || _taggerModelReady.value) return
        _taggerModelDownloading.value = true
        _taggingOverlayOpen.value = true
        _taggingUiState.value = TaggingUiState(
            scanned = _taggingUiState.value.scanned, tagged = _taggingUiState.value.tagged,
            isRunning = true, modelState = TaggerState.Downloading(0, 0)
        )
        modelDownloadJob = viewModelScope.launch(ioDispatcher) {
            try {
                taggingRepo.downloadModel { state ->
                    _taggingUiState.value = _taggingUiState.value.copy(
                        modelState = state,
                        isRunning = state is TaggerState.Downloading,
                        errorMessage = (state as? TaggerState.Failed)?.message
                    )
                    if (state is TaggerState.Ready) {
                        _taggerModelReady.value = true
                        _taggingOverlayOpen.value = false
                        _taggingUiState.value = _taggingUiState.value.copy(
                            isRunning = false, modelState = TaggerState.Ready, errorMessage = null
                        )
                    }
                }
            } finally {
                _taggerModelDownloading.value = false
            }
        }
    }

    private fun refreshTaggingCounts() {
        viewModelScope.launch(ioDispatcher) {
            val (scanned, tagged) = taggingRepo.currentCounts()
            // The search page's "Tagged" tab only exists once there's at
            // least one post that actually has tags to search — a dataset
            // made only of posts that came back with no tags (text-only
            // posts, say) would just be an empty tab.
            _ownDatasetCount.value = taggingRepo.ownDatasetCount()
            tagVocabularyCache = null
            _taggingUiState.value = _taggingUiState.value.copy(scanned = scanned, tagged = tagged)
        }
    }

    private fun refreshImportedDatasets() {
        viewModelScope.launch(ioDispatcher) {
            _importedDatasets.value = taggingRepo.listImportedDatasets()
        }
    }

    fun setTagPostWhenLiked(enabled: Boolean) {
        viewModelScope.launch { prefs.setTagPostWhenLiked(enabled) }
    }

    // ── Tag-on-like queue ────────────────────────────────────────────────
    // Liking several posts quickly used to launch one tagging job per like,
    // all at once: several model loads/inferences in parallel, which is
    // what made the app lag or crash. Likes now go into a queue that ONE
    // worker drains, one post at a time, in order. Its state also feeds the
    // debug overlay's "Activating tagger… / Tagging N posts" readout.
    enum class LikeTagPhase { IDLE, ACTIVATING, TAGGING }
    private val _likeTagPhase = MutableStateFlow(LikeTagPhase.IDLE)
    val likeTagPhase: StateFlow<LikeTagPhase> = _likeTagPhase
    private val _likeTagPending = MutableStateFlow(0)
    val likeTagPending: StateFlow<Int> = _likeTagPending
    private val likeTagQueue = kotlinx.coroutines.channels.Channel<MediaItem>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    private val likeTagQueued = com.mediaviewer.platform.concurrentSetOf<String>()
    private val likeTagWorker = viewModelScope.launch(ioDispatcher) {
        // Anything left over from the last run tags first, in order,
        // before anything new (see drainPersistedTagQueue).
        drainPersistedTagQueue()
        for (item in likeTagQueue) {
            // Never overlap the full "Tag all liked posts" pass either.
            while (_taggingUiState.value.isRunning) delay(500)
            // Fix: loading the model is its own step now, so the bubble
            // goes "Activating tagger…" → "Tagging…" (it used to show
            // Activating for the whole first post, then vanish).
            if (!taggingRepo.isTaggerLoaded()) {
                _likeTagPhase.value = LikeTagPhase.ACTIVATING
                runCatching { taggingRepo.warmUp() }
            }
            _likeTagPhase.value = LikeTagPhase.TAGGING
            // (The tagging page, when it's open from the status, shows it.)
            _taggingUiState.value = _taggingUiState.value.copy(currentItem = item)
            runCatching { taggingRepo.tagOnLike(item) }
                .onFailure { Log.e("MainViewModel", "Tag-on-like failed", it) }
            val newTags = runCatching { tagsShown(item.postUri) }.getOrDefault(emptyList())
            _taggingUiState.value = _taggingUiState.value.copy(currentItem = null, lastTaggedItem = item, lastTags = newTags)
            // Its new tags show straight away wherever the post is loaded
            // (alongside any added by hand).
            refreshPostTagsFromDataset(item.postUri)
            likeTagQueued.remove(item.postUri)
            // Done: forget it in the persisted queue too, so a restart
            // never re-queues a finished post.
            tagQueueMutex.withLock {
                if (persistedTagQueue.removeAll { it.postUri == item.postUri }) {
                    prefs.setTagQueueJson(com.mediaviewer.json.StellarJson.default.encodeToString<List<QueuedTagItem>>(persistedTagQueue))
                }
            }
            _likeTagPending.value = (_likeTagPending.value - 1).coerceAtLeast(0)
            _likeTagPhase.value = if (_likeTagPending.value > 0) LikeTagPhase.TAGGING else LikeTagPhase.IDLE
            if (_likeTagPending.value == 0) {
                refreshTaggingCounts()
                if (_taggingQueueView.value) closeQueueViewWhenDone()
            }
        }
    }

    private fun maybeTagOnLike(item: MediaItem) {
        if (!tagPostWhenLiked.value) return
        enqueueTagging(item)
    }

    /** The tag queue, persisted: posts still waiting when the app closes
     *  tag first on the next run, in their original order, instead of
     *  being lost with the in-memory channel. Written through on every
     *  enqueue and every completion, so the file always mirrors the live
     *  queue. Read back once per run (and once per first enqueue if the
     *  model wasn't ready at startup); items already tagged by the
     *  current model are pruned on read, never re-queued. */
    private val tagQueueMutex = Mutex()
    private val persistedTagQueue = mutableListOf<QueuedTagItem>()
    private var tagQueueResumed = false

    private fun QueuedTagItem.toMediaItem(): MediaItem = MediaItem(
        postUri = postUri, postCid = postCid, mediaUrl = mediaUrl, thumbUrl = thumbUrl, taggingUrl = taggingUrl, isVideo = isVideo
    )

    private suspend fun drainPersistedTagQueue() {
        if (tagQueueResumed || !taggingRepo.isModelReady() || com.mediaviewer.util.TagCloud.noSpace) return
        val json = prefs.tagQueueJson.first()
        val records = runCatching {
            com.mediaviewer.json.StellarJson.default.decodeFromString<List<QueuedTagItem>>(json)
        }.getOrDefault(emptyList())
        if (records.isEmpty()) { tagQueueResumed = true; return }
        tagQueueMutex.withLock {
            val kept = mutableListOf<QueuedTagItem>()
            for (record in records) {
                if (!record.postUri.startsWith("at://")) continue
                val item = record.toMediaItem()
                if (item.isTextOnly) continue
                if (!likeTagQueued.add(record.postUri)) { kept.add(record); continue }
                if (com.mediaviewer.util.TagCloud.wasLooked(record.postUri)) { likeTagQueued.remove(record.postUri); continue }
                kept.add(record)
                _likeTagPending.value = _likeTagPending.value + 1
                if (_likeTagPhase.value == LikeTagPhase.IDLE) {
                    _likeTagPhase.value = if (taggingRepo.isTaggerLoaded()) LikeTagPhase.TAGGING else LikeTagPhase.ACTIVATING
                }
                likeTagQueue.trySend(item)
            }
            persistedTagQueue.clear()
            persistedTagQueue.addAll(kept)
            prefs.setTagQueueJson(com.mediaviewer.json.StellarJson.default.encodeToString<List<QueuedTagItem>>(persistedTagQueue))
            tagQueueResumed = true
        }
    }

    /** One post into the tagging queue (liked or viewed). */
    private fun enqueueTagging(item: MediaItem) {
        if (!taggingRepo.isModelReady() || item.isTextOnly || com.mediaviewer.util.TagCloud.noSpace) return
        // (Not e621's own: those have e621's tags.)
        if (!item.postUri.startsWith("at://")) return
        if (!likeTagQueued.add(item.postUri)) return
        viewModelScope.launch(ioDispatcher) {
            // Anything left over from the last run goes first, in order,
            // before this one (see drainPersistedTagQueue).
            drainPersistedTagQueue()
            // Already tagged by this tagger: nothing to do (a post with only
            // hand-added tags still gets tagged).
            if (com.mediaviewer.util.TagCloud.wasLooked(item.postUri)) { likeTagQueued.remove(item.postUri); return@launch }
            queueViewCloseJob?.cancel()
            _likeTagPending.value = _likeTagPending.value + 1
            if (_likeTagPhase.value == LikeTagPhase.IDLE) {
                _likeTagPhase.value = if (taggingRepo.isTaggerLoaded()) LikeTagPhase.TAGGING else LikeTagPhase.ACTIVATING
            }
            // Remember it before it goes in, so a close mid-queue resumes
            // it; the worker forgets it on completion (above).
            tagQueueMutex.withLock {
                if (persistedTagQueue.none { it.postUri == item.postUri }) {
                    persistedTagQueue.add(
                        QueuedTagItem(
                            postUri = item.postUri, postCid = item.postCid, mediaUrl = item.mediaUrl,
                            thumbUrl = item.thumbUrl, taggingUrl = item.taggingUrl, isVideo = item.isVideo
                        )
                    )
                    prefs.setTagQueueJson(com.mediaviewer.json.StellarJson.default.encodeToString<List<QueuedTagItem>>(persistedTagQueue))
                }
            }
            likeTagQueue.trySend(item)
        }
    }

    /** Opens the full-screen tagging overlay and kicks off (or resumes) a
     *  full backlog pass over every liked post. Used both by the Search
     *  page's "Start Tagging" button and Settings' "Locally Tag All Liked
     *  Posts" row — they're the same underlying action. */
    fun startTaggingAllLiked() {
        if (_taggingUiState.value.isRunning || com.mediaviewer.util.TagCloud.noSpace) return
        _taggingOverlayOpen.value = true
        _taggingUiState.value = _taggingUiState.value.copy(isRunning = true, isComplete = false, errorMessage = null)
        viewModelScope.launch(ioDispatcher) {
            taggingRepo.tagAllLiked(
                isBlueskyMode = true,
                bskyToken = bskyToken,
                bskyDid = _bskyDid.value,
                e621Username = e621Username,
                e621ApiKey = e621ApiKey,
                concurrency = taggingPrefetchDepth
            ) { progress ->
                _taggingUiState.value = TaggingUiState(
                    scanned = progress.scanned,
                    tagged = progress.tagged,
                    isRunning = progress.isRunning,
                    isComplete = progress.isComplete,
                    modelState = shownModelState(progress.modelState),
                    errorMessage = (progress.modelState as? TaggerState.Failed)?.message,
                    currentItem = progress.currentItem,
                    lastTaggedItem = progress.lastTaggedItem,
                    lastTags = progress.lastTags
                )
                if (progress.modelState is TaggerState.Ready) _taggerModelReady.value = true
            }
        }
    }

    fun cancelTagging() {
        taggingRepo.cancel()
    }

    /** Settings → Start Tagging → Viewed Media: every post in History
     *  (newest first), skipping ones already tagged. */
    fun startTaggingViewed() {
        if (_taggingUiState.value.isRunning || com.mediaviewer.util.TagCloud.noSpace) return
        val items = _history.value.map { it.toMediaItem() }.filter { it.postUri.startsWith("at://") }
        if (items.isEmpty()) { showToast("No history yet"); return }
        _taggingOverlayOpen.value = true
        _taggingUiState.value = _taggingUiState.value.copy(isRunning = true, isComplete = false, errorMessage = null)
        viewModelScope.launch(ioDispatcher) {
            // (History keeps only what's needed to draw a post: read them
            // again for their pictures' full links, 25 a request.)
            val fresh = HashMap<String, MediaItem>()
            items.map { it.postUri }.filter { it.startsWith("at://") }.chunked(25).forEach { chunk ->
                bskyRepo.getPostsByUris(bskyToken, chunk).getOrNull()?.forEach { fresh[it.postUri] = it }
            }
            val toTag = items.map { fresh[it.postUri] ?: it }
            taggingRepo.tagPosts(toTag, concurrency = taggingPrefetchDepth) { progress -> onTaggingProgress(progress) }
        }
    }

    /** A run starts by saying "downloading" while it loads the model; once
     *  the model is on this device that's only loading, so the tagging page
     *  never shows the Downloading Tagging Model card for it. */
    private fun shownModelState(state: TaggerState): TaggerState =
        if (state is TaggerState.Downloading && (_taggerModelReady.value || taggingRepo.isModelReady())) TaggerState.Ready else state

    private fun onTaggingProgress(progress: com.mediaviewer.tagging.TaggingProgress) {
        _taggingUiState.value = TaggingUiState(
            scanned = progress.scanned,
            tagged = progress.tagged,
            isRunning = progress.isRunning,
            isComplete = progress.isComplete,
            modelState = shownModelState(progress.modelState),
            errorMessage = (progress.modelState as? TaggerState.Failed)?.message,
            currentItem = progress.currentItem,
            lastTaggedItem = progress.lastTaggedItem,
            lastTags = progress.lastTags
        )
        if (progress.modelState is TaggerState.Ready) _taggerModelReady.value = true
    }

    /** Settings' "Delete Tagged Post Database" button (item 5). Stops any
     *  in-flight tagging pass first (so it can't keep writing rows back in
     *  while/after the wipe), clears the dataset, then resets every piece
     *  of UI state that was derived from it — otherwise the Search page's
     *  Liked tab would still show stale "already tagged" results, and the
     *  Settings row would still show the old scanned/tagged counts, until
     *  the next unrelated refresh happened to overwrite them. */
    fun deleteTaggedDatabase() {
        if (_taggingUiState.value.isRunning) taggingRepo.cancel()
        viewModelScope.launch(ioDispatcher) {
            taggingRepo.deleteDatabase()
            _ownDatasetCount.value = 0
            _taggingUiState.value = TaggingUiState()
            _importedDatasets.value = emptyList() // clearAll() wipes the datasets table too
            performLikedTagSearch("")
        }
    }

    /** Settings → Your Dataset → Delete: this device's own tags (its AI's
     *  and hand ones) go; imported datasets stay. */
    fun deleteOwnTagDataset() {
        if (_taggingUiState.value.isRunning) taggingRepo.cancel()
        viewModelScope.launch(ioDispatcher) {
            taggingRepo.deleteOwnDataset()
            refreshImportedDatasets()
            refreshTaggingCounts()
            performLikedTagSearch("")
        }
    }

    // ── Import/Export (item 4) ──────────────────────────────────────────

    /** Plain JSON shape of an exported dataset file — kept intentionally
     *  simple/flat (no versioned wrapper classes, no binary format) so a
     *  friend's export is just a small readable JSON file that's easy to
     *  back up, email, or inspect. [name] is what the person typed into the
     *  "Export" naming dialog; it's what shows up in the *other* person's
     *  imported-datasets list after they import it. */
    @kotlinx.serialization.Serializable
    private data class DatasetFile(
        val formatVersion: Int = 1,
        val name: String,
        val exportedAt: Long,
        val posts: List<DatasetFilePost>
    )
    @kotlinx.serialization.Serializable
    private data class DatasetFilePost(
        val postUri: String,
        val cid: String,
        val mediaUrl: String,
        val tags: List<DatasetFileTag>
    )
    @kotlinx.serialization.Serializable
    private data class DatasetFileTag(val name: String, val confidence: Float)


    /** Settings' "Export" button, once the person has named the dataset and
     *  picked a save location via the system file picker (ActivityResult
     *  CreateDocument — see SettingsSheet's exportLauncher). Bundles
     *  *everything* currently tagged on the device — local + every imported
     *  dataset together — into one file, per the request that Export is a
     *  full backup/share of "their dataset" as a whole rather than picking
     *  one dataset to export. */
    /** Settings → Media Tagging → Export Dataset: what the row shows while
     *  the file is being written, and once it's finished. */
    sealed class DatasetExportState {
        object Idle : DatasetExportState()
        data class Working(val stage: String, val postCount: Int = 0) : DatasetExportState()
        data class Done(val postCount: Int) : DatasetExportState()
        data class Failed(val message: String) : DatasetExportState()
    }
    private val _datasetExportState = MutableStateFlow<DatasetExportState>(DatasetExportState.Idle)
    val datasetExportState: StateFlow<DatasetExportState> = _datasetExportState
    private var datasetExportResetJob: Job? = null

    /** Settings' Export beside a dataset: [datasetId] null = your own;
     *  [com.mediaviewer.tagging.ALL_DATASETS_EXPORT_ID] = all of them together. */
    fun exportDataset(datasetId: String?, name: String, uri: com.mediaviewer.platform.PlatformUri) {
        if (_datasetExportState.value is DatasetExportState.Working) return
        datasetExportResetJob?.cancel()
        _datasetExportState.value = DatasetExportState.Working("Gathering tagged posts…")
        viewModelScope.launch(ioDispatcher) {
            try {
                // Export All: every dataset (this device's, every imported one
                // and the shared one) as one, each post once with all its tags.
                // (Posts whose tags are in the cloud have none here.)
                val posts = (if (datasetId == com.mediaviewer.tagging.ALL_DATASETS_EXPORT_ID) taggingRepo.exportAllPosts()
                    else taggingRepo.exportDataset(datasetId)).filter { it.tags.isNotEmpty() }
                _datasetExportState.value = DatasetExportState.Working("Writing ${posts.size} posts…", posts.size)
                val file = DatasetFile(
                    name = name.ifBlank { "Untitled Dataset" },
                    exportedAt = com.mediaviewer.platform.currentTimeMillis(),
                    posts = posts.map { p ->
                        DatasetFilePost(p.postUri, p.cid, p.mediaUrl, p.tags.map { (tag, conf) -> DatasetFileTag(tag, conf) })
                    }
                )
                val json = com.mediaviewer.json.StellarJson.default.encodeToString(DatasetFile.serializer(), file)
                platform.writeTextToUri(uri, json)
                _datasetExportState.value = DatasetExportState.Done(posts.size)
                showToast("Dataset exported (${posts.size} posts)")
            } catch (e: Exception) {
                _datasetExportState.value = DatasetExportState.Failed(e.message ?: "unknown error")
                reportDatasetError("Export failed: ${e.message ?: "unknown error"}")
            }
            // The finished/failed line stays up for a few seconds, then clears.
            datasetExportResetJob = viewModelScope.launch {
                delay(6000)
                if (_datasetExportState.value !is DatasetExportState.Working) _datasetExportState.value = DatasetExportState.Idle
            }
        }
    }

    /** Per-row "X" in Settings' imported-datasets list. Only ever removes
     *  the one dataset picked — see TagDatabase.deleteDataset's own doc
     *  comment for why every other dataset (including the local one) is
     *  untouched. */
    fun deleteImportedDataset(id: String) {
        viewModelScope.launch(ioDispatcher) {
            taggingRepo.deleteDataset(id)
            refreshImportedDatasets()
            refreshTaggingCounts()
            performLikedTagSearch("")
        }
    }

    /** Closes the overlay after a completed (or cancelled) run — separate
     *  from cancelTagging() since the person can dismiss a *finished* run's
     *  "Tagging Complete" card without that meaning "stop", and dismissing
     *  mid-run should stop the in-flight pass. */
    fun dismissTaggingOverlay() {
        if (_taggerModelDownloading.value) {
            modelDownloadJob?.cancel()
            _taggingUiState.value = _taggingUiState.value.copy(isRunning = false, modelState = TaggerState.NotDownloaded, errorMessage = null)
        }
        if (_taggingUiState.value.isRunning) taggingRepo.cancel()
        _taggingOverlayOpen.value = false
        _taggingQueueView.value = false
        // Item 2: land back on the Liked tab's default "everything, most
        // recent first" browse rather than whatever stale search results
        // (or lack thereof) were showing before tagging started.
        viewModelScope.launch(ioDispatcher) { performLikedTagSearch("") }
    }

    /** Item 2: the query text field's live value updates on every
     *  keystroke (so the field visibly shows what's being typed and
     *  suggestions can react), but — unlike the other search tabs — does
     *  NOT re-run the actual dataset lookup. That only happens on
     *  [submitLikedSearch] (Enter/search-key) or [setSearchFilter] (tab
     *  switch), matching the request that results shouldn't change while
     *  typing. Also drives the item-4 autocomplete off the in-progress
     *  last word. */
    fun updateLikedQueryText(text: String) {
        _searchState.value = _searchState.value.copy(query = text)
        suggestTagsFor(text)
    }

    /** Search › All: it searches as you type, with the tags it could be under the bar. */
    fun setSearchQueryText(query: String) { runSearch(query); if (_searchState.value.filter == SearchFilter.ALL) suggestTagsFor(query) }

    /** The suggestions were put away, or what was typed is searched for. */
    fun closeTagSuggestions() { tagSuggestJob?.cancel(); _tagSuggestions.value = emptyList() }

    private fun suggestTagsFor(text: String) {
        tagSuggestJob?.cancel()
        val lastWord = text.substringAfterLast(' ')
        if (lastWord.isBlank()) {
            // Item 4: "tapping space should close this menu" — an empty
            // in-progress word (just typed a space, or field is empty)
            // means there's nothing to suggest completions for.
            _tagSuggestions.value = emptyList()
            return
        }
        val filter = _searchState.value.filter
        tagSuggestJob = viewModelScope.launch(ioDispatcher) {
            // "-tag" (leave out) / "~tag" (either): suggest for what's after it.
            val word = lastWord.trimStart('-', '~')
            if (word.startsWith("@")) {
                // "@" (as when tagging someone in a post): accounts.
                val typed = word.drop(1)
                if (typed.isBlank()) { _tagSuggestions.value = emptyList(); return@launch }
                delay(150)
                val actors = bskyRepo.searchActorsTypeahead(bskyToken, _bskyDid.value, typed).getOrNull().orEmpty()
                    .filter { it.viewer?.blocking == null && it.viewer?.blockedBy != true }
                    .sortedBy { if (it.viewer?.following != null && it.viewer.followedBy != null) 0 else if (it.viewer?.following != null) 1 else 2 }
                    .take(8)
                _tagSuggestionAccounts.value = _tagSuggestionAccounts.value + actors.associate {
                    "@${it.handle}" to com.mediaviewer.model.AuthorInfo(did = it.did, handle = it.handle, displayName = it.displayName.orEmpty(), avatarUrl = it.avatar)
                }
                _tagSuggestions.value = actors.map { "@${it.handle}" }
                return@launch
            }
            if (filter == SearchFilter.E621) {
                // e621's own tags: it's e621 that's searched.
                val vocabulary = tagVocabularyCache ?: taggingRepo.tagVocabulary()
                    .also { tagVocabularyCache = it }
                _tagSuggestionFacts.value = emptyMap()
                _tagSuggestions.value = if (word.isBlank()) emptyList() else TagSuggestionProvider.suggest(word, vocabulary)
                return@launch
            }
            if (word.isBlank()) { _tagSuggestions.value = emptyList(); return@launch }
            // (A letter typed right after this one asks instead.)
            delay(80)
            val found = LinkedHashMap<String, com.mediaviewer.network.AppView.Tag>()
            // Words with spaces between them, as All has them, can be one tag.
            if (filter == SearchFilter.ALL) for (n in 3 downTo 2) lastWords(text, n)?.let { words -> com.mediaviewer.util.TagNames.suggest(words).forEach { if (it.tag !in found) found[it.tag] = it } }
            com.mediaviewer.util.TagNames.suggest(word).forEach { if (it.tag !in found) found[it.tag] = it }
            _tagSuggestionFacts.value = found
            _tagSuggestions.value = found.keys.take(8)
        }
    }

    /** The last [n] words of [text] as one tag; null: it doesn't have that many. */
    private fun lastWords(text: String, n: Int): String? =
        text.trim().split(Regex("\\s+")).takeLast(n).takeIf { it.size == n && it.drop(1).none { w -> w[0] in "-~@" } }?.joinToString("_")?.trimStart('-', '~')

    private var tagSuggestJob: Job? = null
    /** The autocomplete's tags (rebuilt after tagging, importing or editing tags). */
    @kotlin.concurrent.Volatile private var tagVocabularyCache: List<String>? = null
    /** The accounts among the suggestions ("@handle" → who), for their pictures and names. */
    private val _tagSuggestionAccounts = MutableStateFlow<Map<String, com.mediaviewer.model.AuthorInfo>>(emptyMap())
    val tagSuggestionAccounts: StateFlow<Map<String, com.mediaviewer.model.AuthorInfo>> = _tagSuggestionAccounts

    /** Item 4: tapping a suggestion replaces the in-progress last word with
     *  it (keeping any earlier words untouched) and adds a trailing space,
     *  same as e621's own autocomplete, then continues as if the person had
     *  typed it — suggestions clear immediately since the new last word is
     *  now empty. */
    fun applyTagSuggestion(suggestion: String) {
        val current = _searchState.value.query
        val lastSpace = current.lastIndexOf(' ')
        // Its "-" (leave out) or "~" (either) stays.
        val lastWord = current.substring(lastSpace + 1)
        if (_searchState.value.filter == SearchFilter.ALL) {
            // As many words as it was found by become it, and it's searched for.
            val fact = _tagSuggestionFacts.value[suggestion]
            val names = listOf(suggestion) + fact?.names.orEmpty() + fact?.finds.orEmpty()
            val words = current.trim().split(Regex("\\s+"))
            val n = (3 downTo 1).firstOrNull { n -> lastWords(current, n)?.lowercase()?.let { typed -> names.any { it.startsWith(typed) } } == true } ?: 1
            val sign = words[words.size - n].takeWhile { it == '-' || it == '~' }
            _tagSuggestions.value = emptyList()
            runSearch((words.dropLast(n) + (sign + suggestion)).joinToString(" ") + " ")
            return
        }
        val minus = lastWord.takeWhile { it == '-' || it == '~' }
        val newQuery = (if (lastSpace >= 0) current.substring(0, lastSpace + 1) else "") + minus + suggestion + " "
        _searchState.value = _searchState.value.copy(query = newQuery)
        _tagSuggestions.value = emptyList()
    }

    fun submitLikedSearch() {
        _tagSuggestions.value = emptyList()
        viewModelScope.launch(ioDispatcher) { performLikedTagSearch(_searchState.value.query) }
    }

    /** Item 14: the search page's "e621" filter option (only shown once
     *  logged into e621 — see SearchOverlay's own gating) reuses the Tagged
     *  tab's text field/autocomplete verbatim (updateLikedQueryText above
     *  drives both), but submitting doesn't render inline results here at
     *  all — it closes Search and jumps straight to the e621 feed with
     *  those tags, the same self-contained pattern the Hub's own e621 Hot/
     *  Favorites/Following buttons use (see AtProtocolPageContent's
     *  onOpenE621* handlers). */
    fun submitE621SearchFromOverlay() {
        if (com.mediaviewer.util.UiToggles.v3Ui) { _tagSuggestions.value = emptyList(); searchE621Tab(); return }
        _tagSuggestions.value = emptyList()
        val tags = _searchState.value.query
        closeSearch()
        setE621SearchTags(tags)
        setMode(AppMode.E621)
        searchE621()
        setScreen(ScreenState.FEED)
    }

    /** Item 2: blank query browses everything tagged so far, most recent
     *  first, instead of an empty "type to search" state — a search query
     *  narrows that same list by tag. */
    private val likedSearchGeneration = com.mediaviewer.platform.AtomicInteger(0)
    private val TAGGED_PAGE = 30

    /** The current Tagged results' full order (every match, as uris) —
     *  only [TAGGED_PAGE] at a time are fetched and shown, more as the list
     *  is scrolled. */
    private var likedTagOrder: List<String> = emptyList()
    private var likedTagShown = 0
    /** What to ask for the rest of everyone's, when there is more. */
    private var likedTagMore: Pair<CloudSearch, Long>? = null
    private var likedTagQuery = ""
    private val likedTagPageLock = kotlinx.coroutines.sync.Mutex()
    private val _likedTagLoadingMore = MutableStateFlow(false)
    val likedTagLoadingMore: StateFlow<Boolean> = _likedTagLoadingMore
    private val _likedTagExhausted = MutableStateFlow(false)
    val likedTagExhausted: StateFlow<Boolean> = _likedTagExhausted
    /** While counts are being gathered for posts never sorted before:
     *  (done, total). */
    private val _likedTagStatsProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val likedTagStatsProgress: StateFlow<Pair<Int, Int>?> = _likedTagStatsProgress

    private suspend fun performLikedTagSearch(query: String) {
        // Only the most recently started search may publish results — an
        // older, slower one (a tab-switch refresh, a background refresh
        // after tagging) finishing later used to replace the results of
        // the search the person actually just ran.
        val generation = likedSearchGeneration.incrementAndGet()
        likedTagQuery = query
        _searchState.value = _searchState.value.copy(loading = true)
        val bluesky = _appMode.value == AppMode.BLUESKY
        val words = if (query.isBlank()) "" else withAccountsResolved(query)
        val cloud = if (bluesky && words.isNotBlank()) cloudSearch(words) else null
        val (everyones, more) = cloud?.let { taggedBy(it, null, CLOUD_PAGES) } ?: (emptyList<String>() to null)
        if (generation != likedSearchGeneration.get()) return
        val uris = everyones.distinct()
        val sort = com.mediaviewer.util.UiToggles.taggedSort
        com.mediaviewer.util.TaggedStats.init(platform.context)
        // (By date there's nothing to look up: the AppView has them in that
        // order.) It has no counts though, so a sort by those needs every
        // match's numbers: the ones never fetched are fetched once now (just the numbers, 25 a
        // request), and kept, so after the first time this is instant.
        if (bluesky && com.mediaviewer.util.TaggedStats.needed(sort)) {
            val missing = com.mediaviewer.util.TaggedStats.missing(uris)
            if (missing.isNotEmpty()) {
                var done = 0
                _likedTagStatsProgress.value = 0 to missing.size
                for (chunk in missing.chunked(300)) {
                    if (generation != likedSearchGeneration.get()) break
                    val stats = bskyRepo.getPostStats(bskyToken, chunk)
                    com.mediaviewer.util.TaggedStats.putAll(stats)
                    done += chunk.size
                    _likedTagStatsProgress.value = done to missing.size
                }
                com.mediaviewer.util.TaggedStats.save()
                _likedTagStatsProgress.value = null
            }
        }
        if (generation != likedSearchGeneration.get()) return
        val order = if (bluesky) com.mediaviewer.util.TaggedStats.order(uris, sort) else uris
        likedTagPageLock.withLock {
            likedTagOrder = order
            likedTagShown = 0
            likedTagMore = if (cloud != null && more != null) cloud to more else null
            _likedTagExhausted.value = order.isEmpty()
            _likedTagSearchResults.value = emptyList()
        }
        loadTaggedPage(generation)
        if (generation != likedSearchGeneration.get()) return
        _searchState.value = _searchState.value.copy(loading = false, hasSearched = true)
        // No separate refreshing: every page loaded brings live numbers,
        // which are saved as it goes (see loadTaggedPage).
        com.mediaviewer.util.TaggedStats.save()
    }

    /** A Tagged search as the AppView is asked it. */
    private class CloudSearch(val tags: List<String>, val not: List<String>, val by: String?, val notBy: List<String>)
    /** Pages of a hundred that are asked for before anything is sorted. */
    private val CLOUD_PAGES = 3

    /** [words], accounts resolved. Null when it can't be asked: only "-" words,
     *  or either of two accounts. */
    private fun cloudSearch(words: String): CloudSearch? {
        // (Which words mean the same is up to everyone's links there.)
        val q = com.mediaviewer.tagging.TagAliases.parse(words, asTyped = true)
        fun account(t: String) = com.mediaviewer.tagging.TagAliases.accountDid(t)
        val (people, tags) = q.include.partition { g -> g.any { account(it) != null } }
        if (people.size > 1 || people.any { it.size > 1 } || tags.isEmpty() && people.isEmpty()) return null
        val groups = tags.map { g -> g.mapNotNull { com.mediaviewer.util.TagCloud.clean(it) }.distinct().joinToString("|") }
        if (groups.any { it.isEmpty() }) return null
        return CloudSearch(groups, q.exclude.filter { account(it) == null }.mapNotNull { com.mediaviewer.util.TagCloud.clean(it) }, people.firstOrNull()?.let { account(it[0]) }, q.exclude.mapNotNull { account(it) })
    }

    /** Up to [pages] of everyone's posts for [search], and where the next one starts. */
    private suspend fun taggedBy(search: CloudSearch, cursor: Long?, pages: Int): Pair<List<String>, Long?> {
        val found = ArrayList<String>()
        var next = cursor
        for (page in 0 until pages) {
            val answer = runCatching { appView.posts(search.tags, search.not, search.by, next).body() }.getOrNull() ?: return found to next
            found += answer.posts.filter { uri -> search.notBy.none { com.mediaviewer.tagging.TagAliases.isPostBy(uri, it) } }
            next = answer.cursor ?: return found to null
        }
        return found to next
    }

    /** "@handle" words (with any "-" or "~" before them) become the
     *  account's "user:did" word the tagged search reads. */
    private suspend fun withAccountsResolved(query: String): String {
        val out = ArrayList<String>()
        for (word in query.trim().split(Regex("\\s+"))) {
            val prefix = word.takeWhile { it == '-' || it == '~' }
            val rest = word.drop(prefix.length)
            if (!rest.startsWith("@") || rest.length < 2) { out += word; continue }
            val handle = rest.drop(1).lowercase()
            val did = _tagSuggestionAccounts.value["@$handle"]?.did?.takeIf { it.isNotBlank() }
                ?: (if (handle.startsWith("did:")) handle else runCatching { bskyRepo.didForHandle(handle) }.getOrNull())
            out += if (did == null) word else prefix + com.mediaviewer.tagging.TagAliases.ACCOUNT_PREFIX + did
        }
        return out.joinToString(" ")
    }

    /** The next [TAGGED_PAGE] of the Tagged results, fetched in full. */
    private suspend fun loadTaggedPage(generation: Int = likedSearchGeneration.get()) {
        val next = likedTagPageLock.withLock {
            if (likedTagShown >= likedTagOrder.size) likedTagMore?.let { (search, cursor) ->
                // Everyone's older ones, in the same order among themselves.
                val (uris, more) = taggedBy(search, cursor, 1)
                if (generation != likedSearchGeneration.get()) return
                val known = likedTagOrder.toHashSet()
                val fresh = uris.filter { it !in known }
                if (com.mediaviewer.util.TaggedStats.needed(com.mediaviewer.util.UiToggles.taggedSort))
                    com.mediaviewer.util.TaggedStats.putAll(bskyRepo.getPostStats(bskyToken, com.mediaviewer.util.TaggedStats.missing(fresh)))
                likedTagOrder = likedTagOrder + com.mediaviewer.util.TaggedStats.order(fresh, com.mediaviewer.util.UiToggles.taggedSort)
                likedTagMore = more?.let { search to it }
            }
            if (likedTagShown >= likedTagOrder.size) { _likedTagExhausted.value = likedTagMore == null; return }
            val from = likedTagShown
            val to = minOf(likedTagOrder.size, from + TAGGED_PAGE)
            likedTagShown = to
            likedTagOrder.subList(from, to).toList()
        }
        _likedTagLoadingMore.value = true
        val hydrated = runCatching { hydrateLikedUris(next) }.getOrDefault(emptyList())
        _likedTagLoadingMore.value = false
        if (generation != likedSearchGeneration.get()) return
        // Fresh numbers for the index while we have them.
        if (_appMode.value == AppMode.BLUESKY) {
            val now = com.mediaviewer.platform.currentTimeMillis()
            com.mediaviewer.util.TaggedStats.putAll(hydrated.distinctBy { it.postUri }.associate { item ->
                item.postUri to com.mediaviewer.util.PostStat(
                    likes = item.likeCount, reposts = item.repostCount, saves = item.bookmarkCount, replies = item.replyCount,
                    createdMs = item.createdAt?.let { runCatching { com.mediaviewer.platform.parseIsoInstantMillis(it) }.getOrNull() }?.takeIf { it > 0L }
                        ?: com.mediaviewer.util.TaggedStats.get(item.postUri)?.createdMs ?: 0L,
                    fetchedMs = now
                )
            })
        }
        likedTagPageLock.withLock {
            _likedTagSearchResults.value = _likedTagSearchResults.value + hydrated
            _likedTagExhausted.value = likedTagShown >= likedTagOrder.size && likedTagMore == null
        }
    }

    /** The Tagged list was scrolled near its end: the next page. */
    fun loadMoreTagged() {
        if (_likedTagLoadingMore.value || _likedTagExhausted.value || _searchState.value.loading) return
        _likedTagLoadingMore.value = true
        viewModelScope.launch(ioDispatcher) {
            try { loadTaggedPage() } finally { _likedTagLoadingMore.value = false }
            com.mediaviewer.util.TaggedStats.save()
        }
    }

    /** Search › Tagged › Sort: re-orders the results now and remembers it. */
    fun setTaggedSort(sort: Int) {
        com.mediaviewer.util.UiToggles.updateTaggedSort(sort)
        viewModelScope.launch(ioDispatcher) { performLikedTagSearch(likedTagQuery) }
    }

    private suspend fun hydrateLikedUris(uris: List<String>): List<MediaItem> {
        if (uris.isEmpty()) return emptyList()
        // TaggingRepository's dataset only stores URIs/tags, never full
        // post content (see its storage note), so a hit's URI has to be
        // hydrated back into a real MediaItem before it can be rendered.
        val hydrated = if (_appMode.value == AppMode.BLUESKY) {
            bskyRepo.getPostsByUris(bskyToken, uris).getOrNull() ?: emptyList()
        } else {
            e621Repo.getPostsByUris(e621Username, e621ApiKey, uris).getOrNull() ?: emptyList()
        }
        val order = uris.withIndex().associate { (i, uri) -> uri to i }
        return hydrated.sortedBy { order[it.postUri] ?: Int.MAX_VALUE }
    }

    /** Item 3 bug fix: posts opened from the Liked tab weren't clickable at
     *  all — openPostFromSearch only ever looked at _searchState.value.posts
     *  (the POSTS tab's own result list), which is always empty for the
     *  Liked tab (its results live in _likedTagSearchResults, a separate
     *  pipeline — see performLikedTagSearch above), so the index bounds
     *  check silently failed and the tap did nothing. This is the Liked
     *  tab's own equivalent of openPostFromSearch, and also attaches each
     *  opened post's full AI tag list (item 3: "Tags mode needs to display
     *  ALL the tags on the post") via CommentsSheet's existing `tags` field
     *  — but only when the post doesn't already carry real tags of its own
     *  (e621-mode posts already have genuine e621 tags from the API; only
     *  Bluesky posts, which have no tags concept at all, need the AI ones
     *  substituted in). */
    /** Item 4: same hide-not-close treatment as openPostFromSearch — see its
     *  doc comment. The Liked tab's own results/query/tag-suggestion state
     *  all live outside _searchState (in _likedTagSearchResults etc.), so
     *  leaving _searchState/that state alone and just hiding the overlay is
     *  enough to bring the whole Liked tab view back intact on pinch-in. */
    fun openLikedPostFromSearch(index: Int) {
        val results = _likedTagSearchResults.value
        if (index !in results.indices) return
        // (Its tile grows into the post, as from the Posts tab.)
        com.mediaviewer.ui.StackFlight.openPost(results[index].id) { showLikedPost(results, index) }
    }

    private fun showLikedPost(results: List<MediaItem>, index: Int) {
        _mediaItems.value = results
        _currentIndex.value = index
        _navDirection.value = 0
        _authorFeedState.value = null
        activeFeedMode = ActiveFeedMode.NORMAL
        activeFeedActorDid = null
        _selectedFeedUri.value = null
        _searchOpen.value = false
        _searchHiddenBehindPost.value = true
        _screenState.value = ScreenState.FEED
        com.mediaviewer.ui.SearchReturn.opened = results[index].id
        followPagerSource(PagerSource.TAGGED, _likedTagSearchResults)
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** [item] wherever it's shown, not only the post on screen now: an answer
     *  can come back after you've scrolled on. */
    private fun updateItem(item: MediaItem, transform: (MediaItem) -> MediaItem) =
        updateItems({ it.id == item.id || (item.postUri.isNotBlank() && it.postUri == item.postUri) }, transform)

    /** Whether you follow [author], on all of their posts and their profile. */
    private fun updateAuthor(author: AuthorInfo, transform: (AuthorInfo) -> AuthorInfo) {
        if (author.did.isBlank()) return
        updateItems({ it.author.did == author.did }) { it.copy(author = transform(it.author)) }
        fun ProfileOverlayState.changed(): ProfileOverlayState {
            val theirs = this.author.did == author.did
            return copy(
                author = if (theirs) transform(this.author) else this.author,
                profile = if (theirs) profile?.let { it.copy(author = transform(it.author)) } else profile,
                parent = parent?.changed()
            )
        }
        viewModelScope.launch(Dispatchers.Main.immediate) { _profileOverlay.value?.let { _profileOverlay.value = it.changed() } }
    }

    /** The Timeline has its own copy of the list it was opened from (a
     *  profile's tab, a search, a feed's stack). What's done to a post there
     *  goes on that list's copy too, or opening it again showed the post as it
     *  was before: a like looked undone. */
    private fun updateItems(which: (MediaItem) -> Boolean, transform: (MediaItem) -> MediaItem) {
        // (The very same list when nothing in it changes, so nothing redraws.)
        fun List<MediaItem>.changed() = if (none(which)) this else map { if (which(it)) transform(it) else it }
        _mediaItems.update { it.changed() }
        _authorFeedState.update { it?.copy(items = it.items.changed()) }
        _searchState.update { it.copy(posts = it.posts.changed(), allTagged = it.allTagged.changed(), e621 = it.e621.changed()) }
        _likedTagSearchResults.update { it.changed() }
        _feedStacks.update { all -> all.mapValues { (_, stack) -> stack.copy(posts = stack.posts.changed()) } }
        com.mediaviewer.platform.synchronizedCompat(hubListLock) {
            _hubLists.value = _hubLists.value.mapValues { (_, row) -> row.copy(posts = row.posts.changed()) }
        }
        fun ProfileOverlayState.changed(): ProfileOverlayState = copy(
            tabStates = tabStates.mapValues { (_, tab) -> tab.copy(items = tab.items.changed()) },
            parent = parent?.changed()
        )
        // (Only ever changed in one step on the main thread, like its loads.)
        viewModelScope.launch(Dispatchers.Main.immediate) { _profileOverlay.value?.let { _profileOverlay.value = it.changed() } }
    }

    /** Deletes one of your own comments: gone from the list at once, then
     *  from Bluesky (put back if that fails). */
    fun deleteComment(comment: CommentItem) {
        if (isE621(currentItem.value) || comment.uri.isBlank()) return
        val before = _comments.value
        fun walk(list: List<CommentItem>): List<CommentItem> = list.filterNot { it.id == comment.id }
            .map { if (it.replies.isNotEmpty()) it.copy(replies = walk(it.replies)) else it }
        _comments.value = walk(before)
        commentsShownFor?.let { key -> if (cachedComments(key) != null) putCachedComments(key, _comments.value) }
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.deletePost(bskyToken, _bskyDid.value, comment.uri)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.deletePost(bskyToken, _bskyDid.value, comment.uri)
            }
            result.onSuccess { showToast("Comment deleted") }
                .onFailure {
                    _comments.value = before
                    commentsShownFor?.let { key -> if (cachedComments(key) != null) putCachedComments(key, before) }
                    _errorMessage.value = "Couldn't delete the comment: ${it.message}"
                }
        }
    }

    private fun updateComment(commentId: String, transform: (CommentItem) -> CommentItem) {
        // Fix: replies live inside their parent's `replies`, any number of
        // levels down — liking one used to change nothing on screen (only
        // top-level comments were looked at).
        fun walk(list: List<CommentItem>): List<CommentItem> = list.map {
            when {
                it.id == commentId -> transform(it)
                it.replies.isNotEmpty() -> it.copy(replies = walk(it.replies))
                else -> it
            }
        }
        _comments.value = walk(_comments.value)
        commentsShownFor?.let { key -> if (cachedComments(key) != null) putCachedComments(key, _comments.value) }
    }

    // ── Live Link widget feature ────────────────────────────────────────
    // Single bundled StateFlow (see LiveLinkState's doc comment in
    // Models.kt for why it's one flow, not three) — the Settings section,
    // the Hub's bottom row, and (indirectly, via the same
    // PreferencesManager the widget/worker also read) the widget itself all
    // observe this same underlying prefs data, so a toggle from any one of
    // those three surfaces is instantly reflected in the other two without
    // this ViewModel needing to manually push updates to each.
    val liveLinkState: StateFlow<com.mediaviewer.model.LiveLinkState> =
        prefs.liveLinkState.stateIn(viewModelScope, SharingStarted.Eagerly, com.mediaviewer.model.LiveLinkState())

    fun saveLiveTwitchUrl(url: String) = viewModelScope.launch { prefs.setLiveTwitchUrl(url) }
    fun saveLiveYoutubeUrl(url: String) = viewModelScope.launch { prefs.setLiveYoutubeUrl(url) }

    /** Turns a Live Link ON — used by both the Hub row and (for symmetry,
     *  though the widget itself calls LiveLinkManager directly since it has
     *  no ViewModel of its own) anything else in the UI layer that might
     *  want to. All the actual work (Bluesky status write, prefs, worker
     *  scheduling, widget refresh) lives in LiveLinkManager — see its own
     *  doc comment for why this is a shared standalone object rather than
     *  logic duplicated here. */
    fun toggleLiveLink(platform: com.mediaviewer.model.LiveNowPlatform) {
        viewModelScope.launch {
            val state = liveLinkState.value
            val url = if (platform == com.mediaviewer.model.LiveNowPlatform.TWITCH) state.twitchUrl else state.youtubeUrl
            if (url.isNullOrBlank()) return@launch
            this@MainViewModel.platform.goLive(platform, url)
                .onFailure { showToast("Couldn't start Live Link: ${it.message}") }
        }
    }

    fun endLiveLink() {
        viewModelScope.launch {
            platform.endLive()
                .onFailure { showToast("Couldn't end Live Link: ${it.message}") }
        }
    }

    /** Settings' "Create Widget" button — requests the launcher pin the
     *  Live Link widget directly, per the feature request ("should only be
     *  creatable from the app via a button next to the links in settings").
     *  Silently no-ops if the launcher doesn't support this (very old/
     *  unusual launchers) rather than crashing; there's no in-app fallback
     *  UI for "drag it from the widget picker yourself" since that picker
     *  entry point is intentionally what this feature avoids relying on. */
    fun createLiveLinkWidget() {
        if (!platform.requestPinLiveLinkWidget()) {
            showToast("Your launcher doesn't support pinning widgets from apps")
        }
    }

    // ═════════════════════════════════════════════════════════════════════
    // Lists as feeds · profile Lists/Feeds tab · Hub profile rows ·
    // Stellar Supporters · welcome / tutorial popups
    // ═════════════════════════════════════════════════════════════════════

    // ── Feeds list: add a feed / pin a list ──────────────────────────────

    /** Profile → Lists/Feeds → a feed's "Add": saves it to your feeds. */
    fun addFeedFromProfile(entry: ProfileListEntry) {
        if (!_bskyLoggedIn.value || _availableFeeds.value.any { it.uri == entry.uri }) return
        tapHaptic()
        // Shown in the Hub's Feeds row straight away; written in the background.
        _availableFeeds.value = _availableFeeds.value + BskyFeedInfo(entry.uri, entry.name, entry.avatarUrl, pinned = true)
        viewModelScope.launch(ioDispatcher) {
            feedPrefsMutex.withLock {
                var result = bskyRepo.addSavedFeed(bskyToken, entry.uri, pinned = true)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    result = bskyRepo.addSavedFeed(bskyToken, entry.uri, pinned = true)
                }
                result.onSuccess { showToast("Added \"${entry.name}\" to your feeds") }
                    .onFailure { _errorMessage.value = "Couldn't add that feed: ${it.message}" }
            }
            loadAvailableFeeds()
        }
    }

    /** Profile → Lists/Feeds → a list's "Pin to Feeds": the list becomes a
     *  feed in your feeds list (its cover beside its name), showing only
     *  its members' own posts — no reposts, no replies — newest first. It's
     *  saved the way Bluesky's own app pins a list, so it shows there too. */
    fun pinListAsFeed(listUri: String, name: String, avatarUrl: String?) {
        if (!_bskyLoggedIn.value || listUri.isBlank() || _availableFeeds.value.any { it.uri == listUri }) return
        tapHaptic()
        _availableFeeds.value = _availableFeeds.value + BskyFeedInfo(listUri, name.ifBlank { "List" }, avatarUrl)
        viewModelScope.launch(ioDispatcher) {
            feedPrefsMutex.withLock {
                var result = bskyRepo.addSavedFeed(bskyToken, listUri, type = "list", pinned = true)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    result = bskyRepo.addSavedFeed(bskyToken, listUri, type = "list", pinned = true)
                }
                result.onSuccess { showToast("Pinned \"${name.ifBlank { "List" }}\" to your feeds") }
                    .onFailure { _errorMessage.value = "Couldn't pin that list: ${it.message}" }
            }
            loadAvailableFeeds()
        }
    }

    // ── Profile → Lists/Feeds tab ────────────────────────────────────────

    private fun loadProfileLists(force: Boolean) {
        val cur = _profileOverlay.value ?: return
        val did = cur.author.did
        if (cur.lists.loading || (cur.lists.loaded && !force)) return
        _profileOverlay.value = cur.copy(lists = cur.lists.copy(loading = true, failed = false))
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.getProfileLists(bskyToken, did)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.getProfileLists(bskyToken, did)
            }
            val now = _profileOverlay.value?.takeIf { it.author.did == did } ?: return@launch
            val updated = result.fold(
                onSuccess = { entries ->
                    // The tab comes and goes with its content, like Blogs/Vods.
                    val none = entries.isEmpty()
                    val tabs = if (none) now.availableTabs - ProfileTab.LISTS_FEEDS else now.availableTabs + ProfileTab.LISTS_FEEDS
                    now.copy(
                        lists = ProfileListsState(loaded = true, entries = entries),
                        availableTabs = tabs,
                        selectedTab = if (now.selectedTab == ProfileTab.LISTS_FEEDS && none) ProfileTab.POSTS else now.selectedTab
                    )
                },
                // Couldn't check: whatever was cached stays.
                onFailure = { now.copy(lists = now.lists.copy(loading = false, loaded = true, failed = now.lists.entries.isEmpty())) }
            )
            _profileOverlay.value = updated
            if (result.isSuccess) persistProfileTabCache(updated)
        }
    }

    private fun updateProfileListEntry(uri: String, transform: (ProfileListEntry) -> ProfileListEntry) {
        val cur = _profileOverlay.value ?: return
        _profileOverlay.value = cur.copy(lists = cur.lists.copy(entries = cur.lists.entries.map { if (it.uri == uri) transform(it) else it }))
    }

    /** What a Lists/Feeds row's button is busy with / has finished, by the
     *  entry's URI: "3/20" while following, "Followed", "Blocking…" … */
    private val _listActions = MutableStateFlow<Map<String, String>>(emptyMap())
    val listActions: StateFlow<Map<String, String>> = _listActions
    private fun setListAction(uri: String, label: String?) {
        _listActions.value = if (label == null) _listActions.value - uri else _listActions.value + (uri to label)
    }

    /** A starter pack's "Follow All": follows everyone in it you don't
     *  follow yet (one after another, so Bluesky's rate limits are safe). */
    fun followAllInList(entry: ProfileListEntry) {
        val listUri = entry.listUri ?: return
        if (!_bskyLoggedIn.value || _listActions.value.containsKey(entry.uri)) return
        tapHaptic()
        val me = _bskyDid.value
        setListAction(entry.uri, "Following…")
        viewModelScope.launch(ioDispatcher) {
            var membersResult = bskyRepo.getListMembers(bskyToken, me, listUri)
            if (membersResult.isFailure && isAuthError(membersResult.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                membersResult = bskyRepo.getListMembers(bskyToken, me, listUri)
            }
            val members = membersResult.getOrNull()
            if (members == null) {
                setListAction(entry.uri, null)
                _errorMessage.value = "Couldn't read that starter pack: ${membersResult.exceptionOrNull()?.message}"
                return@launch
            }
            val todo = members.map { it.author }.filter {
                !it.isFollowing && it.did != me && !com.mediaviewer.util.BlockedAccounts.isHidden(it.did)
            }
            var done = 0
            var failed = 0
            for (a in todo) {
                setListAction(entry.uri, "${done + failed + 1}/${todo.size}")
                bskyRepo.followUser(bskyToken, me, a.did).onSuccess { done++ }.onFailure { failed++ }
                delay(140)
            }
            setListAction(entry.uri, "Followed")
            showToast(
                when {
                    todo.isEmpty() -> "You already follow everyone in \"${entry.name}\""
                    failed > 0 -> "Followed $done of ${todo.size} accounts"
                    else -> "Followed $done account${if (done == 1) "" else "s"}"
                }
            )
            // The open members popup (if it's this list) shows them as followed.
            _listMembers.value?.takeIf { it.entry.uri == entry.uri }?.let { st ->
                _listMembers.value = st.copy(members = st.members.map { m -> if (m.author.did != me) m.copy(author = m.author.copy(isFollowing = true)) else m })
            }
        }
    }

    /** Accounts hidden in-app because of a list block made here (list URI →
     *  their DIDs), so "Unblock All" can show them again straight away. */
    private val listBlockedDids = HashMap<String, Set<String>>()

    /** A moderation list's "Block All" / "Unblock All": Bluesky's list
     *  block, so everyone on the list is blocked (and people added to it
     *  later are too) until it's undone here. */
    fun toggleBlockList(entry: ProfileListEntry) {
        val listUri = entry.listUri ?: entry.uri
        if (!_bskyLoggedIn.value || _listActions.value.containsKey(entry.uri)) return
        tapHaptic()
        val me = _bskyDid.value
        val existing = entry.blockUri
        setListAction(entry.uri, if (existing != null) "Unblocking…" else "Blocking…")
        viewModelScope.launch(ioDispatcher) {
            if (existing != null) {
                bskyRepo.unblockList(bskyToken, me, existing)
                    .onSuccess {
                        updateProfileListEntry(entry.uri) { it.copy(blockUri = null) }
                        // Only the accounts hidden by this list block — an
                        // account you also blocked directly stays blocked.
                        listBlockedDids.remove(listUri)?.forEach { did ->
                            if (com.mediaviewer.util.BlockedAccounts.blockUriFor(did) == null) com.mediaviewer.util.BlockedAccounts.removeBlocking(did)
                        }
                        showToast("Unblocked \"${entry.name}\"")
                    }
                    .onFailure { _errorMessage.value = "Couldn't unblock that list: ${it.message}" }
            } else {
                bskyRepo.blockList(bskyToken, me, listUri)
                    .onSuccess { blockUri ->
                        updateProfileListEntry(entry.uri) { it.copy(blockUri = blockUri) }
                        // Hide them everywhere in the app right away.
                        val members = bskyRepo.getListMembers(bskyToken, me, listUri).getOrNull().orEmpty()
                        val newlyHidden = members.map { it.author.did }
                            .filter { it != me && !com.mediaviewer.util.BlockedAccounts.isBlocking(it) }.toSet()
                        newlyHidden.forEach { com.mediaviewer.util.BlockedAccounts.addBlocking(it, null) }
                        listBlockedDids[listUri] = newlyHidden
                        showToast("Blocked everyone on \"${entry.name}\"")
                    }
                    .onFailure { _errorMessage.value = "Couldn't block that list: ${it.message}" }
            }
            setListAction(entry.uri, null)
        }
    }

    // ── The members popup (tap a list / starter pack / moderation list) ──

    data class ListMembersState(
        val entry: ProfileListEntry,
        /** It's one of your own lists: each account gets an X to remove it. */
        val isOwn: Boolean,
        val loading: Boolean = true,
        val failed: Boolean = false,
        val members: List<ListMember> = emptyList(),
        /** DIDs with a removal in flight. */
        val removing: Set<String> = emptySet()
    )
    private val _listMembers = MutableStateFlow<ListMembersState?>(null)
    val listMembers: StateFlow<ListMembersState?> = _listMembers

    fun openListMembers(entry: ProfileListEntry) {
        val listUri = entry.listUri ?: return
        if (!_bskyLoggedIn.value) return
        tapHaptic()
        val ownerDid = entry.uri.removePrefix("at://").substringBefore('/')
        _listMembers.value = ListMembersState(entry, isOwn = ownerDid == _bskyDid.value)
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.getListMembers(bskyToken, _bskyDid.value, listUri)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.getListMembers(bskyToken, _bskyDid.value, listUri)
            }
            val cur = _listMembers.value?.takeIf { it.entry.uri == entry.uri } ?: return@launch
            _listMembers.value = result.fold(
                onSuccess = { cur.copy(loading = false, members = it) },
                onFailure = { cur.copy(loading = false, failed = true) }
            )
        }
    }

    fun closeListMembers() { _listMembers.value = null }

    /** The members popup's delete button (your own lists, starter packs
     *  and moderation lists): deletes the one that's open. */
    fun deleteOpenList(onDone: (String?) -> Unit) {
        val cur = _listMembers.value
        if (cur == null || !cur.isOwn) { onDone(null); return }
        val entry = cur.entry
        deletePickerEntry(listOfNotNull(entry.uri, entry.listUri)) { error ->
            if (error == null) {
                if (_listMembers.value?.entry?.uri == entry.uri) _listMembers.value = null
                _profileOverlay.value?.let { o ->
                    _profileOverlay.value = o.copy(lists = o.lists.copy(entries = o.lists.entries.filterNot { it.uri == entry.uri }))
                }
            }
            onDone(error)
        }
    }

    /** The X beside an account in one of your own lists: takes them off it. */
    fun removeListMember(member: ListMember) {
        val cur = _listMembers.value ?: return
        if (!cur.isOwn || member.itemUri.isBlank() || member.author.did in cur.removing) return
        tapHaptic()
        _listMembers.value = cur.copy(removing = cur.removing + member.author.did)
        viewModelScope.launch(ioDispatcher) {
            val result = bskyRepo.removeFromList(bskyToken, _bskyDid.value, member.itemUri)
            val now = _listMembers.value?.takeIf { it.entry.uri == cur.entry.uri } ?: return@launch
            result.onSuccess {
                _listMembers.value = now.copy(
                    members = now.members.filterNot { it.author.did == member.author.did },
                    removing = now.removing - member.author.did
                )
                updateProfileListEntry(cur.entry.uri) { e -> e.copy(itemCount = e.itemCount?.let { (it - 1).coerceAtLeast(0) }) }
                // Add To's + / − for that account is out of date now.
                listMembershipCache.remove(member.author.did)
                // A Hub row showing this list reloads.
                cur.entry.listUri?.let { uri ->
                    if (com.mediaviewer.util.HubLayout.rows.any { it.listUri == uri }) loadHubListIfNeeded(uri, force = true)
                }
            }.onFailure {
                _listMembers.value = now.copy(removing = now.removing - member.author.did)
                _errorMessage.value = "Couldn't remove them: ${it.message}"
            }
        }
    }

    /** Tapping an account in the members popup: closes it, opens them. */
    fun openProfileFromListMembers(author: AuthorInfo) {
        _listMembers.value = null
        openProfile(author)
    }

    // ── A feed opened from a profile's Lists/Feeds tab ───────────────────
    // It opens in Explore mode, titled with the feed's name where the Feeds
    // row normally is (like From Friends / Saved Posts). The profile stays
    // alive, hidden behind it; leaving the feed (swipe down, pinch in on the
    // grid, Back) puts everything back exactly as it was and shows the
    // profile again — never the Hub.

    private class ProfileFeedReturn(
        val authorFeedState: AuthorFeedSavedState?,
        val items: List<MediaItem>, val index: Int, val cursor: String?,
        val mode: ActiveFeedMode, val actorDid: String?,
        val feedUri: String?, val screen: ScreenState
    )
    private var profileFeedReturn: ProfileFeedReturn? = null
    /** A Home tab row opened in Explore (see openHomeRowExplore): the
     *  row's key, its saved return state, the mirror keeping the grid on
     *  the row's posts, and the feed style the grid lays out by. Leaving
     *  the grid (swipe down, Back, pinch in) or picking another feed
     *  clears it; the row's own paging and refresh keep it. */
    private var homeRowExploreKey: String? = null
    private var homeRowExploreReturn: ProfileFeedReturn? = null
    private var homeRowExploreMirrorJob: kotlinx.coroutines.Job? = null
    private val _exploreFeedStyle = MutableStateFlow<String?>(null)
    val exploreFeedStyle: StateFlow<String?> = _exploreFeedStyle
    /** The feed (or list) [ActiveFeedMode.EXTERNAL] is showing. */
    private var externalFeedUri: String? = null

    private fun isProfileFeedActive(): Boolean =
        profileFeedReturn != null && activeFeedMode == ActiveFeedMode.EXTERNAL &&
            _authorFeedState.value?.author?.isProfileFeed() == true

    fun openProfileFeed(entry: ProfileListEntry) {
        clearHomeRowExplore()
        val overlay = _profileOverlay.value ?: return
        if (!_bskyLoggedIn.value || entry.uri.isBlank()) return
        tapHaptic()
        if (profileFeedReturn == null || !isProfileFeedActive()) {
            profileFeedReturn = ProfileFeedReturn(
                _authorFeedState.value, _mediaItems.value, _currentIndex.value, feedCursor,
                activeFeedMode, activeFeedActorDid, _selectedFeedUri.value, _screenState.value
            )
        }
        val pseudo = AuthorInfo(_bskyDid.value, PROFILE_FEED_HANDLE_PREFIX + entry.uri, entry.name.ifBlank { "Feed" }, null)
        val cur = _authorFeedState.value
        _authorFeedState.value = cur?.copy(author = pseudo) ?: AuthorFeedSavedState(
            author = pseudo, items = _mediaItems.value, currentIndex = _currentIndex.value,
            cursor = feedCursor, feedUri = _selectedFeedUri.value
        )
        feedLoadGeneration++
        feedCursor = null
        activeFeedMode = ActiveFeedMode.EXTERNAL
        activeFeedActorDid = null
        externalFeedUri = entry.uri
        _mediaItems.value = emptyList()
        _currentIndex.value = 0
        _navDirection.value = 0
        _isLoading.value = true
        _profileOverlay.value = overlay.copy(hidden = true)
        _screenState.value = ScreenState.GRID
        loadExternalFeed(reset = true)
    }

    private fun loadExternalFeed(reset: Boolean) {
        val uri = externalFeedUri ?: return
        if (reset) { feedLoadGeneration++; _isLoading.value = true; feedCursor = null }
        else if (isLoadingMore) return
        val generation = feedLoadGeneration
        if (!reset) isLoadingMore = true
        viewModelScope.launch(ioDispatcher) {
            suspend fun attempt(): Result<Pair<List<MediaItem>, String?>> =
                if (com.mediaviewer.util.StellarOfficial.isListUri(uri)) bskyRepo.getListFeedOriginals(bskyToken, _bskyDid.value, uri, feedCursor)
                else bskyRepo.getFeed(bskyToken, uri, feedCursor?.takeIf { it.isNotBlank() }, if (reset) 30 else 50)
            var result = attempt()
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) result = attempt()
            // They've left this feed (or moved to another) meanwhile.
            if (generation != feedLoadGeneration || activeFeedMode != ActiveFeedMode.EXTERNAL || externalFeedUri != uri) {
                if (!reset) isLoadingMore = false
                return@launch
            }
            result.onSuccess { (items, cursor) ->
                val fresh = filterHidden(items)
                val had = _mediaItems.value
                _mediaItems.value = if (reset) fresh else appendNew(had, fresh)
                feedCursor = feedGoesOn(uri, feedCursor, cursor, broughtNew = reset || _mediaItems.value.size != had.size)
            }.onFailure {
                _errorMessage.value = it.message
                if (!reset && isLostPlace(it.message)) feedCursor = feedGoesOn(uri, feedCursor, null, broughtNew = false)
            }
            _isLoading.value = false
            isLoadingMore = false
        }
    }

    /** Leaves a feed opened from a profile: the feed underneath is put back
     *  exactly as it was and the profile is shown again. */
    fun closeProfileFeed() {
        val back = profileFeedReturn ?: return
        profileFeedReturn = null
        externalFeedUri = null
        feedLoadGeneration++
        isLoadingMore = false
        _isLoading.value = false
        _authorFeedState.value = back.authorFeedState
        activeFeedMode = back.mode
        activeFeedActorDid = back.actorDid
        _mediaItems.value = back.items
        _currentIndex.value = back.index
        feedCursor = back.cursor
        _selectedFeedUri.value = back.feedUri
        _navDirection.value = 0
        _profileOverlay.value?.let { if (it.hidden) _profileOverlay.value = it.copy(hidden = false) }
        _screenState.value = back.screen
        // A feed opened from a DM: the DM page comes back.
        _dmHiddenBehindFeed.value = false
        // …and one opened from Search: the search comes back.
        if (_searchHiddenBehindFeed.value) {
            _searchHiddenBehindFeed.value = false
            _searchOpen.value = true
        }
        tapHaptic()
    }

    /** A profile's "Supporter" label: closes every open profile and shows
     *  the Hub (which then turns to Settings → Support Stellar). */
    fun closeAllProfilesForSettings() {
        var guard = 0
        while (_profileOverlay.value != null && guard++ < 16) closeProfile()
        _profileOverlay.value = null
        setScreen(ScreenState.SETTINGS)
    }

    /** Explore mode's pinch-in: only does something on a feed opened from
     *  a profile, or a Home row opened in Explore (back to that profile). */
    /** A Home tab row's See All: the row opens in Explore (the grid),
     *  over the posts the row already loaded — nothing is refetched —
     *  laid out by the layout the feed creator picked for it (its style:
     *  tiktok -> tall videos, youtube -> wide videos, square -> square
     *  grid, natural -> masonry; avatars and anything else keep the grid's
     *  own layout). The profile waits hidden behind it, and leaving the
     *  grid (swipe down, Back, pinch in) puts everything back exactly as
     *  it was, like a feed opened from a profile (see openProfileFeed).
     *  The grid pages the row further as it scrolls (see loadMore). */
    fun openHomeRowExplore(key: String) {
        val row = _hubLists.value[key] ?: return
        val feed = feedRowSpecs[key] ?: return
        noticeE621(feed)
        if (row.posts.isEmpty() && !(com.mediaviewer.util.UiToggles.v3Ui && feed.isProfiles)) return
        tapHaptic()
        if (homeRowExploreReturn == null) {
            homeRowExploreReturn = ProfileFeedReturn(
                _authorFeedState.value, _mediaItems.value, _currentIndex.value, feedCursor,
                activeFeedMode, activeFeedActorDid, _selectedFeedUri.value, _screenState.value
            )
        }
        homeRowExploreKey = key
        startFeedSort(feed)
        if (isStackRow(key, feed)) com.mediaviewer.ui.GridScrollMemory.forget()
        _exploreFeedStyle.value = if (com.mediaviewer.util.UiToggles.v3Ui) feed.videoLayout else feed.style.takeIf { it == "tiktok" || it == "youtube" || it == "square" || it == "natural" }
        _mediaItems.value = row.posts
        _currentIndex.value = 0
        _navDirection.value = 0
        _authorFeedState.value = AuthorFeedSavedState(
            // A Hub-list author, like a Hub list opened in Explore: that
            // makes this page a special feed, so the grid shows the row's
            // name big at the top instead of the feed selector — the
            // Saved Posts / From Friends layout.
            author = AuthorInfo(_bskyDid.value, HUB_LIST_FEED_HANDLE_PREFIX + feed.uri, feed.name.ifBlank { if (com.mediaviewer.util.UiToggles.v3Ui) "" else "Feed" }, null),
            items = row.posts, currentIndex = 0, cursor = feedCursor, feedUri = _selectedFeedUri.value
        )
        _selectedFeedUri.value = feed.uri
        _profileOverlay.value?.let { if (!it.hidden) _profileOverlay.value = it.copy(hidden = true) }
        _screenState.value = ScreenState.GRID
        // (A stack only had its first few: the rest of a page follows now.)
        if (isStackRow(key, feed) && row.posts.size < 12) loadFeedRow(key, feed, more = true)
        followHomeRow(key)
    }

    /** The row keeps paging under the grid (see loadMore): its posts are
     *  mirrored into the grid as they arrive. */
    private fun followHomeRow(key: String) {
        homeRowExploreMirrorJob?.cancel()
        homeRowExploreMirrorJob = viewModelScope.launch(ioDispatcher) {
            _hubLists.map { it[key]?.posts.orEmpty() }.distinctUntilChanged()
                .takeWhile { homeRowExploreKey == key }
                .collect { posts ->
                    if (homeRowExploreKey == key && feedSorted == null && _mediaItems.value != posts) _mediaItems.value = posts
                }
        }
    }

    /** Leaves a Home row opened in Explore: everything is put back
     *  exactly as it was and the profile is shown again (see
     *  closeProfileFeed). */
    fun closeHomeRowExplore() {
        if (homeRowExploreReturn != null) com.mediaviewer.ui.StackFlight.back(com.mediaviewer.ui.StackFlight.GRID) { leaveHomeRowExplore() }
    }

    private fun leaveHomeRowExplore() {
        val back = homeRowExploreReturn ?: return
        clearHomeRowExplore()
        feedLoadGeneration++
        isLoadingMore = false
        _isLoading.value = false
        _authorFeedState.value = back.authorFeedState
        activeFeedMode = back.mode
        activeFeedActorDid = back.actorDid
        _mediaItems.value = back.items
        _currentIndex.value = back.index
        feedCursor = back.cursor
        _selectedFeedUri.value = back.feedUri
        _navDirection.value = 0
        _profileOverlay.value?.let { if (it.hidden) _profileOverlay.value = it.copy(hidden = false) }
        _screenState.value = back.screen
        tapHaptic()
    }

    /** Drops a Home-row Explore open without restoring (the user picked
     *  another feed, or Saved Posts / a profile feed superseded it). */
    private fun clearHomeRowExplore() {
        homeRowExploreMirrorJob?.cancel()
        homeRowExploreMirrorJob = null
        homeRowExploreKey = null
        homeRowExploreReturn = null
        startFeedSort(null)
        _exploreFeedStyle.value = null
    }

    private fun isHomeRowExploreActive(): Boolean = homeRowExploreReturn != null && homeRowExploreKey != null

    /** The grid's Layout button: drops the opened row's forced style so
     *  the button's cycle shows (the row itself stays open). */
    fun clearExploreFeedStyle() { _exploreFeedStyle.value = null }

    fun pinchInFromGrid() {
        if (isProfileFeedActive()) { closeProfileFeed(); return }
        if (isHomeRowExploreActive()) { closeHomeRowExplore(); return }
    }

    // ── Add To: delete a list / change its cover ─────────────────────────

    /** Add To → press and hold an entry → Delete: removes those records
     *  (a list; a starter pack and the list behind it; or all of a "Both"
     *  pair). [onDone] gets null on success or an error message. */
    fun deletePickerEntry(recordUris: List<String>, onDone: (String?) -> Unit) {
        val uris = recordUris.distinct().filter { it.isNotBlank() }
        if (uris.isEmpty() || !_bskyLoggedIn.value) { onDone(null); return }
        viewModelScope.launch(ioDispatcher) {
            val me = _bskyDid.value
            var error: String? = null
            val deleted = HashSet<String>()
            // Starter packs first, then the lists they point at.
            for (uri in uris.sortedBy { if (it.contains("app.bsky.graph.starterpack")) 0 else 1 }) {
                var result = bskyRepo.deleteOwnRecord(bskyToken, me, uri)
                if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    result = bskyRepo.deleteOwnRecord(bskyToken, me, uri)
                }
                result.onSuccess { deleted += uri }.onFailure { error = it.message ?: "Couldn't delete it" }
            }
            _userLists.value = _userLists.value.filterNot { it.uri in deleted }
            _userStarterPacks.value = _userStarterPacks.value.filterNot { it.uri in deleted || it.record?.list in deleted }
            _listMemberships.value = _listMemberships.value - deleted
            listMembershipCache.clear()
            withContext(Dispatchers.Main) {
                // A deleted list can't stay a Hub row or a pinned feed.
                deleted.forEach { uri ->
                    com.mediaviewer.util.HubLayout.remove(com.mediaviewer.util.HubLayout.listId(uri))
                    if (_availableFeeds.value.any { it.uri == uri }) removeFeed(uri)
                }
                if (error != null) _errorMessage.value = "Couldn't delete it: $error" else showToast("Deleted")
                onDone(error)
            }
            // Tidy up the list items that pointed at the deleted lists.
            deleted.filter { it.contains("app.bsky.graph.list/") }.forEach { bskyRepo.deleteListItemsOf(bskyToken, me, it) }
        }
    }

    /** Add To → double-tap a list's cover → pick a picture: that becomes
     *  the list's cover. (Lists only — starter packs draw their own card.) */
    fun setPickerListCover(listUri: String, image: com.mediaviewer.platform.PlatformUri, onDone: (String?) -> Unit) {
        if (!_bskyLoggedIn.value || listUri.isBlank()) { onDone(null); return }
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.setListCover(bskyToken, _bskyDid.value, platform.context, listUri, image)
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = bskyRepo.setListCover(bskyToken, _bskyDid.value, platform.context, listUri, image)
            }
            result.onSuccess {
                // Show the picked picture straight away; Bluesky's own CDN
                // link takes over the next time the lists are loaded.
                _userLists.value = _userLists.value.map { if (it.uri == listUri) it.copy(avatar = image.toString()) else it }
                showToast("Cover updated")
            }.onFailure { _errorMessage.value = "Couldn't change the cover: ${it.message}" }
            withContext(Dispatchers.Main) { onDone(result.exceptionOrNull()?.message) }
        }
    }

    // ── Customize Hub → Add → Profiles ───────────────────────────────────

    private val _hubProfileCandidates = MutableStateFlow<List<AuthorInfo>>(emptyList())
    val hubProfileCandidates: StateFlow<List<AuthorInfo>> = _hubProfileCandidates
    private val _hubProfileSearching = MutableStateFlow(false)
    val hubProfileSearching: StateFlow<Boolean> = _hubProfileSearching
    private var hubProfileSearchJob: Job? = null
    private var hubProfileSuggestJob: Job? = null
    private var hubProfileQuery = ""
    private var hubProfileSuggestions: List<AuthorInfo> = emptyList()
    private var hubProfileSuggestCursor: String? = null
    private var hubProfileSuggestLoaded = false

    /** Blank query: the accounts you follow (newest first); otherwise a
     *  search across all of Bluesky. */
    fun searchHubProfiles(query: String) {
        hubProfileSearchJob?.cancel()
        val q = query.trim()
        hubProfileQuery = q
        if (q.isEmpty()) {
            _hubProfileCandidates.value = hubProfileSuggestions
            if (!hubProfileSuggestLoaded) loadMoreHubProfileSuggestions()
            else _hubProfileSearching.value = false
            return
        }
        hubProfileSearchJob = viewModelScope.launch(ioDispatcher) {
            delay(250) // typing debounce
            _hubProfileSearching.value = true
            bskyRepo.searchActorsTypeahead(bskyToken, _bskyDid.value, q).onSuccess { actors ->
                if (hubProfileQuery == q) {
                    _hubProfileCandidates.value = actors.map { a ->
                        AuthorInfo(did = a.did, handle = a.handle, displayName = a.displayName?.takeIf { it.isNotBlank() } ?: a.handle, avatarUrl = a.avatar)
                    }
                }
            }
            _hubProfileSearching.value = false
        }
    }

    fun loadMoreHubProfileSuggestions() {
        if (hubProfileSuggestJob?.isActive == true) return
        if (hubProfileSuggestLoaded && hubProfileSuggestCursor == null) return
        hubProfileSuggestJob = viewModelScope.launch(ioDispatcher) {
            if (hubProfileSuggestions.isEmpty()) _hubProfileSearching.value = true
            bskyRepo.getFollowsForChat(bskyToken, _bskyDid.value, hubProfileSuggestCursor).onSuccess { (page, cursor) ->
                hubProfileSuggestLoaded = true
                hubProfileSuggestCursor = cursor
                hubProfileSuggestions = (hubProfileSuggestions + page.map { a ->
                    AuthorInfo(did = a.did, handle = a.handle, displayName = a.displayName?.takeIf { it.isNotBlank() } ?: a.handle, avatarUrl = a.avatar)
                }).distinctBy { it.did }
                if (hubProfileQuery.isEmpty()) _hubProfileCandidates.value = hubProfileSuggestions
            }
            if (hubProfileQuery.isEmpty()) _hubProfileSearching.value = false
        }
    }

    /** "Add to hub": a new Hub row of the picked accounts, kept on this
     *  device only (no Bluesky list is made). */
    fun addHubProfilesRow(name: String, members: List<AuthorInfo>) {
        if (members.isEmpty()) return
        tapHaptic()
        val id = com.mediaviewer.util.HubLayout.addProfiles(
            name, members.map { com.mediaviewer.util.HubLayout.Profile(it.did, it.handle, it.displayName, it.avatarUrl) }
        )
        loadHubListIfNeeded(id, force = true)
        showToast("Added \"${name.trim().ifBlank { "Profiles" }}\" to the Hub")
    }

    /** Customize Hub → a Profiles row's edit button → Save. */
    fun editHubProfilesRow(id: String, name: String, members: List<AuthorInfo>) {
        if (members.isEmpty()) return
        tapHaptic()
        com.mediaviewer.util.HubLayout.updateProfiles(
            id, name, members.map { com.mediaviewer.util.HubLayout.Profile(it.did, it.handle, it.displayName, it.avatarUrl) }
        )
        loadHubListIfNeeded(id, force = true)
    }

    // ── Stellar Supporters ───────────────────────────────────────────────

    /** Re-reads the Stellar Supporters list (every app start). */
    private fun refreshSupporters() {
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.getPublicListMemberDids(com.mediaviewer.util.StellarOfficial.SUPPORTERS_LIST_URI).onSuccess { dids ->
                withContext(Dispatchers.Main) { com.mediaviewer.util.StellarSupporters.update(dids) }
            }
        }
    }

    // ── Welcome popup → tutorial popup ───────────────────────────────────

    /** One row of the welcome popup. */
    data class WelcomeEntry(
        val key: String,
        val title: String,
        /** "@handle" under/after the title. */
        val by: String,
        val description: String,
        val imageUrl: String? = null,
        /** Accounts are round; feed/list covers are rounded squares. */
        val round: Boolean = false,
        /** A small gray note after the name ("18+"). */
        val badge: String? = null
    )
    data class WelcomeState(
        val feeds: List<WelcomeEntry>,
        val accounts: List<WelcomeEntry>,
        /** Colibri spaces to join (Stellar Space Station). */
        val spaces: List<WelcomeEntry> = emptyList(),
        /** "Continue" was pressed: adding/following in progress. */
        val applying: Boolean = false
    )

    private val _welcome = MutableStateFlow<WelcomeState?>(null)
    val welcome: StateFlow<WelcomeState?> = _welcome
    private val _tutorialOpen = MutableStateFlow(false)
    val tutorialOpen: StateFlow<Boolean> = _tutorialOpen

    /** The tutorial video, once its post has been looked up (null while
     *  there's no tutorial yet — the popup shows a placeholder card). */
    data class TutorialVideo(val playlistUrl: String, val thumbUrl: String, val aspectRatio: Float)
    private val _tutorialVideo = MutableStateFlow<TutorialVideo?>(null)
    val tutorialVideo: StateFlow<TutorialVideo?> = _tutorialVideo

    private val welcomeFeedForYou = "feed:for-you"
    private val welcomeFeedSupporters = "feed:supporters"
    private val welcomeFeedStellar = "feed:stellar"
    private val welcomeFollowRecho = "follow:recho"
    private val welcomeJoinRaccoonArmy = "space:raccoon-army"

    /** Dev Tools → Stellar Feed: what its record on this account has now
     *  (name, description, the cover's address); null when it isn't published. */
    suspend fun stellarFeedNow(): Triple<String, String, String?>? {
        val me = _bskyDid.value
        if (bskyToken.isBlank() || me.isBlank()) return null
        val record = runCatching { bskyRepo.stellarRecord(bskyToken, me, "app.bsky.feed.generator", "stellar") }.getOrNull() ?: return null
        fun text(k: String) = (record[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        val cover = bskyRepo.getFeedGeneratorInfo(bskyToken, "at://$me/app.bsky.feed.generator/stellar").getOrNull()?.avatar
        return Triple(text("displayName"), text("description"), cover)
    }

    /** Dev Tools → Stellar Feed → Publish: the feed's record on this (the
     *  owner's) account, pointing Bluesky at the AppView, which makes it,
     *  with [name], [description] and a cover: [cover] when one was picked,
     *  else the one it has, else Stellar's app icon. Written again, it only
     *  changes those. */
    suspend fun publishStellarFeed(name: String, description: String, cover: com.mediaviewer.platform.PlatformUri?): String {
        val me = _bskyDid.value
        if (bskyToken.isBlank() || me.isBlank()) return "Sign in to Bluesky first"
        val service = runCatching { appView.describeFeeds().body()?.did }.getOrNull()?.takeIf { it.startsWith("did:web:") }
            ?: return "The AppView didn't answer"
        fun blobMap(cid: String, mime: String, size: Long) = mapOf("\$type" to "blob", "ref" to mapOf("\$link" to cid), "mimeType" to mime, "size" to size)
        val avatar: Map<String, Any>? = if (cover != null) {
            val (bytes, mime) = runCatching { com.mediaviewer.platform.MediaBridge.prepareImageForUpload(platform.context, cover, 1_000_000, 1000) }.getOrNull()
                ?: return "Couldn't read that picture"
            val blob = bskyRepo.uploadRawBlob(bskyToken, bytes, mime).getOrElse { return "Couldn't upload the cover: ${it.message}" }
            blobMap(blob.ref.link, blob.mimeType.ifBlank { mime }, blob.size)
        } else {
            // (The one it has, as it is.)
            val had = runCatching { bskyRepo.stellarRecord(bskyToken, me, "app.bsky.feed.generator", "stellar") }.getOrNull()?.get("avatar") as? kotlinx.serialization.json.JsonObject
            val cid = ((had?.get("ref") as? kotlinx.serialization.json.JsonObject)?.get("\$link") as? kotlinx.serialization.json.JsonPrimitive)?.content
            if (had != null && cid != null) blobMap(cid, (had["mimeType"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "image/jpeg", (had["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L)
            else runCatching { com.mediaviewer.resources.Res.readBytes("files/stellar_feed_icon.jpg") }.getOrNull()
                ?.let { bskyRepo.uploadRawBlob(bskyToken, it, "image/jpeg").getOrNull() }?.let { blobMap(it.ref.link, it.mimeType.ifBlank { "image/jpeg" }, it.size) }
        }
        val record = buildMap<String, Any> {
            put("\$type", "app.bsky.feed.generator"); put("did", service); put("displayName", name.trim().ifBlank { "Stellar" }.take(24))
            description.trim().takeIf { it.isNotEmpty() }?.let { put("description", it.take(300)) }
            put("createdAt", com.mediaviewer.platform.nowIsoString())
            avatar?.let { put("avatar", it) }
        }
        var result = bskyRepo.putRepoRecord(bskyToken, me, "app.bsky.feed.generator", "stellar", record)
        if (result.isFailure && refreshBskyTokenIfPossible()) result = bskyRepo.putRepoRecord(bskyToken, me, "app.bsky.feed.generator", "stellar", record)
        return result.fold({ "Published the Stellar feed" }, { "Couldn't publish it: ${it.message}" })
    }

    /** The Stellar feed's at:// URI, as the AppView says it (it's on the
     *  owner's account, which the app doesn't know). null: not known. */
    private var stellarFeedUri: String? = null

    /** Opens the welcome popup (once per account — see Onboarding; Dev
     *  Tools can show it again). It offers only what this account isn't in
     *  yet (a feed it saved, someone it follows, the space it joined), and
     *  doesn't open at all when that's everything. */
    fun openWelcome() {
        if (_welcome.value != null || _tutorialOpen.value || !_bskyLoggedIn.value) return
        val official = com.mediaviewer.util.StellarOfficial
        val me = _bskyDid.value
        viewModelScope.launch(ioDispatcher) {
            val (saved, stellar, recho, inArmy) = coroutineScope {
                val saved = async { bskyRepo.getSavedFeeds(bskyToken, me).getOrNull()?.map { it.uri }?.toSet() ?: _availableFeeds.value.map { it.uri }.toSet() }
                val stellar = async {
                    runCatching { appView.describeFeeds().body()?.feeds?.firstOrNull()?.uri }.getOrNull()
                        ?.let { uri -> bskyRepo.getFeedGeneratorInfo(bskyToken, uri).getOrNull() }
                }
                val recho = async { bskyRepo.getProfileBasics(bskyToken, official.RECHO_HANDLE).getOrNull() }
                val inArmy = async { communities.inRaccoonArmy() == true }
                listOf(saved.await(), stellar.await(), recho.await(), inArmy.await())
            }
            @Suppress("UNCHECKED_CAST") val savedUris = saved as Set<String>
            val stellarFeed = stellar as com.mediaviewer.model.BskyFeedGeneratorView?
            val rechoProfile = recho as com.mediaviewer.model.AuthorInfo?
            stellarFeedUri = stellarFeed?.uri
            val feeds = listOfNotNull(
                WelcomeEntry(
                    welcomeFeedForYou, "For You", "@" + official.FOR_YOU_FEED_BY,
                    "Recommended feed for Stellar due to it's accurate, algorithmic results."
                ).takeIf { official.FOR_YOU_FEED_URI !in savedUris },
                stellarFeed?.takeIf { it.uri !in savedUris }?.let { f ->
                    WelcomeEntry(
                        welcomeFeedStellar, f.displayName.ifBlank { "Stellar" }, "@" + (f.creator?.handle ?: official.RECHO_HANDLE),
                        f.description?.takeIf { it.isNotBlank() } ?: "Posts from Stellar", imageUrl = f.avatar
                    )
                },
                // (Switched off with FeatureFlags.SUPPORTERS_FEED_ENABLED.)
                WelcomeEntry(
                    welcomeFeedSupporters, "Stellar Supporters", "@" + official.STELLAR_HANDLE,
                    "A feed of people who support Stellar financially!!"
                ).takeIf { com.mediaviewer.util.FeatureFlags.SUPPORTERS_FEED_ENABLED && official.SUPPORTERS_LIST_URI !in savedUris }
            )
            val accounts = listOfNotNull(
                WelcomeEntry(
                    welcomeFollowRecho, "Recho Raccoon", "@" + official.RECHO_HANDLE,
                    "The developer of Stellar!!", imageUrl = rechoProfile?.avatarUrl, round = true
                ).takeIf { rechoProfile == null || (!rechoProfile.isFollowing && rechoProfile.did != me) }
            )
            // (Colibri's own rule is 18+: shown, not checked.)
            val spaces = listOfNotNull(
                WelcomeEntry(
                    welcomeJoinRaccoonArmy, official.RACCOON_ARMY_NAME, "Colibri",
                    "A hub for the Stellar community", badge = "18+"
                ).takeIf { !(inArmy as Boolean) }
            )
            withContext(Dispatchers.Main) {
                // (In all of it already: nothing to offer.)
                if (feeds.isEmpty() && accounts.isEmpty() && spaces.isEmpty()) {
                    com.mediaviewer.util.Onboarding.markWelcomed(me)
                    com.mediaviewer.util.UiToggles.devWelcomePreview = false
                    return@withContext
                }
                if (_welcome.value == null && !_tutorialOpen.value) _welcome.value = WelcomeState(feeds, accounts, spaces)
            }
            fun setImage(key: String, url: String?) {
                if (url.isNullOrBlank()) return
                val cur = _welcome.value ?: return
                _welcome.value = cur.copy(
                    feeds = cur.feeds.map { if (it.key == key) it.copy(imageUrl = url) else it },
                    accounts = cur.accounts.map { if (it.key == key) it.copy(imageUrl = url) else it },
                    spaces = cur.spaces.map { if (it.key == key) it.copy(imageUrl = url) else it }
                )
            }
            if (feeds.any { it.key == welcomeFeedForYou }) launch { setImage(welcomeFeedForYou, bskyRepo.getFeedGeneratorInfo(bskyToken, official.FOR_YOU_FEED_URI).getOrNull()?.avatar) }
            if (feeds.any { it.key == welcomeFeedSupporters }) launch { setImage(welcomeFeedSupporters, bskyRepo.getListInfo(bskyToken, official.SUPPORTERS_LIST_URI).getOrNull()?.avatarUrl) }
            if (spaces.isNotEmpty()) launch {
                // The space's picture, from its invite (needs this sign-in's
                // Colibri permission; the row shows its initial without).
                val (space, code) = com.mediaviewer.repository.Colibri.parseInvite(official.RACCOON_ARMY_INVITE) ?: return@launch
                runCatching { com.mediaviewer.repository.ColibriRepository(bskyRepo).getInvite(bskyToken, _bskyDid.value, code, space) }
                    .getOrNull()?.space?.picture?.let { setImage(welcomeJoinRaccoonArmy, it) }
            }
        }
    }

    /** The welcome popup's "Continue": adds every feed and follows every
     *  account whose switch is on ([selected] = their keys), then moves on
     *  to the tutorial popup. */
    fun applyWelcome(selected: Set<String>) {
        val cur = _welcome.value ?: return
        if (cur.applying) return
        tapHaptic()
        _welcome.value = cur.copy(applying = true)
        val official = com.mediaviewer.util.StellarOfficial
        val me = _bskyDid.value
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                var feedsChanged = false
                // One preferences write at a time (they're read-modify-write).
                feedPrefsMutex.withLock {
                    // Both go to the top of the feeds list: For You first, then
                    // Stellar Supporters (so Supporters is put in first).
                    if (com.mediaviewer.util.FeatureFlags.SUPPORTERS_FEED_ENABLED && welcomeFeedSupporters in selected && _availableFeeds.value.none { it.uri == official.SUPPORTERS_LIST_URI }) {
                        bskyRepo.addSavedFeed(bskyToken, official.SUPPORTERS_LIST_URI, type = "list", pinned = true, atFront = true)
                            .onSuccess { feedsChanged = true }
                    }
                    // Added pinned — or, when it's already saved, pinned and
                    // moved to the top (addSavedFeed handles both).
                    // (The Stellar feed: under For You.)
                    val stellarUri = stellarFeedUri
                    if (stellarUri != null && welcomeFeedStellar in selected && _availableFeeds.value.none { it.uri == stellarUri && it.pinned }) {
                        bskyRepo.addSavedFeed(bskyToken, stellarUri, pinned = true, atFront = true)
                            .onSuccess { feedsChanged = true }
                    }
                    if (welcomeFeedForYou in selected && _availableFeeds.value.none { it.uri == official.FOR_YOU_FEED_URI && it.pinned }) {
                        bskyRepo.addSavedFeed(bskyToken, official.FOR_YOU_FEED_URI, pinned = true, atFront = true)
                            .onSuccess { feedsChanged = true }
                    }
                }
                suspend fun follow(actor: String) {
                    val profile = bskyRepo.getProfileBasics(bskyToken, actor).getOrNull() ?: return
                    if (profile.did == me || profile.isFollowing) return
                    bskyRepo.followUser(bskyToken, me, profile.did)
                }
                if (welcomeFollowRecho in selected) follow(official.RECHO_HANDLE)
                if (welcomeJoinRaccoonArmy in selected) communities.joinRaccoonArmy(openIfNeeded = false)
                if (feedsChanged) loadAvailableFeeds()
            }
            withContext(Dispatchers.Main) {
                com.mediaviewer.util.Onboarding.markWelcomed(me)
                com.mediaviewer.util.UiToggles.devWelcomePreview = false
                _welcome.value = null
                // Tutorial popup next — or, while it's switched off, straight
                // to the Hub.
                _tutorialOpen.value = com.mediaviewer.util.StellarOfficial.TUTORIAL_ENABLED
            }
            if (com.mediaviewer.util.StellarOfficial.TUTORIAL_ENABLED) loadTutorialVideo()
        }
    }

    /** "Go beyond the Atmosphere": closes the tutorial popup. */
    fun closeTutorial() { _tutorialOpen.value = false }

    private suspend fun loadTutorialVideo() {
        val link = com.mediaviewer.util.StellarOfficial.TUTORIAL_POST_URL
        if (link.isBlank() || _tutorialVideo.value != null) return
        runCatching {
            val m = Regex("""profile/([^/?#\s]+)/post/([^/?#\s]+)""").find(link) ?: return
            val actor = m.groupValues[1]
            val did = if (actor.startsWith("did:")) actor else bskyRepo.getProfileBasics(bskyToken, actor).getOrNull()?.did ?: return
            val item = bskyRepo.getPostItems(bskyToken, _bskyDid.value, listOf("at://$did/app.bsky.feed.post/${m.groupValues[2]}"))
                .firstOrNull { it.isVideo && !it.videoPlaylistUrl.isNullOrBlank() } ?: return
            _tutorialVideo.value = TutorialVideo(
                playlistUrl = item.videoPlaylistUrl!!, thumbUrl = item.thumbUrl.ifBlank { item.mediaUrl },
                aspectRatio = item.aspectRatio?.takeIf { it > 0f } ?: (16f / 9f)
            )
        }
    }

    init {
        // Declared last, so everything above exists by the time it runs.
        com.mediaviewer.util.StellarSupporters.init(platform.context)
        com.mediaviewer.util.BskyServices.init(platform.context)
        com.mediaviewer.util.PostArchive.init(platform.context)
        connectProfileStyles()
        connectLoginFlow()
        // The home-screen widgets (free for everyone): events and notes are
        // handed over once at launch, so a widget placed before anything
        // changed still has something to show…
        viewModelScope.launch {
            delay(2500)
            withContext(ioDispatcher) { runCatching { com.mediaviewer.platform.LocalPlatform.updateWidgets(platform.context, null) } }
        }
        // …and the DMs widget shows the chat list as the app has it, handed
        // over a moment after every change.
        viewModelScope.launch {
            _dmConversations.collectLatest { list ->
                delay(1500)
                if (!_bskyLoggedIn.value) return@collectLatest
                val chats = com.mediaviewer.platform.widgetChats(list)
                withContext(ioDispatcher) { runCatching { com.mediaviewer.platform.LocalPlatform.updateWidgets(platform.context, chats) } }
            }
        }
        com.mediaviewer.util.Onboarding.init(platform.context)
        refreshSupporters()
    }

    // ── Supporter features ──────────────────────────────────────────────

    /** Leaves whatever page is open for the Hub, ready for Settings →
     *  Support Stellar (a supporter-only button tapped by a non-supporter). */
    fun closeEverythingForSupportPage() {
        if (!_composePostSubmitting.value) resetComposeState()
        _searchOpen.value = false
        _dmInboxOpen.value = false
        _dmThread.value = null
        _inboxOpen.value = false
        closeAllProfilesForSettings()
    }

    // ── Polls ───────────────────────────────────────────────────────────
    /** The current count for a poll post (see BlueskyRepository.getPollVotes). */
    suspend fun pollTally(postUri: String): com.mediaviewer.ui.PollTally? {
        if (!_bskyLoggedIn.value) return null
        val item = _mediaItems.value.firstOrNull { it.postUri == postUri }
        val optionCount = item?.let { com.mediaviewer.ui.PollFormat.parse(it.text)?.second?.size } ?: com.mediaviewer.ui.PollFormat.MAX_OPTIONS
        val me = _bskyDid.value
        val votes = withContext(ioDispatcher) { bskyRepo.getPollVotes(bskyToken, me, postUri, optionCount).getOrNull() } ?: return null
        return com.mediaviewer.ui.PollTally(counts = votes.values.groupingBy { it }.eachCount(), myVote = votes[me])
    }

    /** Votes on a poll: a reply to it with just the answer's letter. */
    fun votePoll(item: MediaItem, letter: String, onDone: (Boolean) -> Unit) {
        if (!_bskyLoggedIn.value || item.postUri.isBlank()) { onDone(false); return }
        viewModelScope.launch(ioDispatcher) {
            // (A vote is a comment with one letter in it.)
            if (stoppedFrom(com.mediaviewer.util.ModLimit.COMMENTING)) { withContext(Dispatchers.Main) { onDone(false) }; return@launch }
            val root = bskyRepo.threadRootOf(item.postUri)
            suspend fun send() = bskyRepo.replyToPost(
                bskyToken, _bskyDid.value,
                root?.uri ?: item.postUri, root?.cid ?: item.postCid,
                item.postUri, item.postCid, letter
            )
            var result = send()
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) result = send()
            withContext(Dispatchers.Main) {
                if (result.isFailure) showToast("Couldn't send your vote")
                onDone(result.isSuccess)
            }
        }
    }

    // ── Feed Builder: feeds built and read on this device ───────────────
    /** Posts already handed out for the local feed being read (no repeats). */
    private val localFeedSeen = HashSet<String>()

    /** Cursor for a local feed: one entry per source, "\u0001"-separated;
     *  "-" = that source hasn't been read yet, "!" = it has run out. */
    private fun decodeLocalCursor(cursor: String?, n: Int): List<String> =
        cursor?.split('\u0001')?.takeIf { it.size == n } ?: List(n) { "-" }

    /**
     * One page of a locally built feed: the next page of each of its sources
     * (a list's original posts, an account's own posts, a hashtag search),
     * all read from Bluesky's AppView with service auth — never from the
     * PDS — then filtered by the feed's content types and merged newest
     * first. Nothing about the feed leaves the device.
     */
    private suspend fun loadLocalFeedPage(feedUri: String, cursor: String?): Result<Pair<List<MediaItem>, String?>> {
        val feed = com.mediaviewer.util.LocalData.localFeed(feedUri) ?: return Result.failure(IllegalStateException("That feed was removed"))
        if (cursor == null) localFeedSeen.clear()
        return loadFeedSpecPage(feed, cursor, localFeedSeen)
    }

    /** One page of any built feed ([feed] itself, not only one saved on
     *  this device — a profile's Home tab rows are someone else's),
     *  skipping posts already in [seen]. */
    private suspend fun loadFeedSpecPage(
        feed: com.mediaviewer.util.LocalFeed, cursor: String?, seen: MutableSet<String>,
        /** Reads on until there are this many (or it's looked far enough). */
        want: Int = 1,
        /** Only a stack's few posts are wanted: read little at first, and
         *  more at a time only if the feed's filters leave too few of them. */
        small: Boolean = false
    ): Result<Pair<List<MediaItem>, String?>> = runCatching {
        // (A stack of people has no posts to read.)
        if (com.mediaviewer.util.UiToggles.v3Ui && feed.isProfiles) return@runCatching Pair(emptyList<MediaItem>(), null)
        val sources = com.mediaviewer.util.FeedQuery.apart(feed.sources)
        if (sources.isEmpty()) return@runCatching Pair(emptyList<MediaItem>(), null)
        var cursors = decodeLocalCursor(cursor, sources.size)
        val me = _bskyDid.value
        val out = ArrayList<MediaItem>()
        var rounds = 0
        // Whether any source answered / failed outright: a feed whose every
        // read failed is a failed feed, not an empty one.
        var anySucceeded = false
        var anyFailed = false
        // Where a source that had been answering was when it failed: the next
        // page tries it again from there. (It used to count as run out, so one
        // lost request ended the feed.)
        val stoppedAt = arrayOfNulls<String>(sources.size)
        // A page can filter down to nothing (e.g. a videos-only feed): keep
        // reading a little further rather than showing an empty feed — but
        // as soon as a round has anything to show, it's shown (waiting for a
        // full page made rows take several round trips to appear).
        // A feed sorted by counts (or oldest first) needs a bigger pool than
        // one page to put the right posts first, so its first read goes a
        // few rounds deeper before sorting.
        val wantsPool = feed.sort != "recent" && cursor == null
        val maxRounds = if (want > 1) 6 else 4
        while ((out.isEmpty() || (rounds == 0) || (want > 1 && filterHidden(out).size < want) || (wantsPool && out.size < 60)) && rounds < maxRounds && cursors.any { it != "!" }) {
            rounds++
            val little = small && !wantsPool && rounds == 1
            val pages = coroutineScope {
                sources.mapIndexed { i, src ->
                    async {
                        val cur = cursors[i]
                        if (cur == "!") return@async Triple(emptyList<MediaItem>(), "!", false)
                        val c = cur.takeIf { it != "-" }
                        // One more try after a moment when a read fails.
                        suspend fun <T> twice(block: suspend () -> Result<T>): T? {
                            block().getOrNull()?.let { return it }
                            delay(if (small) 300 else 1200)
                            return block().getOrNull()
                        }
                        val page: Pair<List<MediaItem>, String?>? = when (src.kind) {
                            "list" -> twice { bskyRepo.getListFeedOriginals(bskyToken, me, src.value, c, includeReposts = feed.reposts, includeQuotes = feed.quotes, limit = if (little) 20 else 100, want = if (little) want else 12) }
                            "account" -> twice { bskyRepo.getHubListMemberPostsPage(bskyToken, me, src.value, c, if (little) 10 else 30, includeReposts = feed.reposts, includeQuotes = feed.quotes) }
                                ?.let { (posts, next) -> posts.map { it.second } to next }
                            // (Never shown without knowing which to leave out.)
                            com.mediaviewer.util.FeedQuery.ACCOUNT_BUT -> taggedOf(src.value, src.label)?.let { without ->
                                twice { bskyRepo.getHubListMemberPostsPage(bskyToken, me, src.value, c, if (little) 10 else 30, includeReposts = feed.reposts, includeQuotes = feed.quotes) }
                                    ?.let { (posts, next) -> posts.map { it.second }.filter { it.postUri !in without } to next }
                            }
                            "hashtag" -> twice { bskyRepo.searchPostsDirect(bskyToken, me, "#" + src.value.removePrefix("#"), c) }
                            // e621's own search; the cursor is the page.
                            "e621" -> if (!com.mediaviewer.util.FeatureFlags.E621_ENABLED) emptyList<MediaItem>() to null else {
                                val at = c?.toIntOrNull() ?: 1
                                // (Sorted by likes: from its best ones, not
                                // the best of its newest.)
                                val tags = src.value + if ("order:" in src.value || src.value.startsWith("id:")) "" else when (feed.sort) { "likes" -> " order:score"; "replies" -> " order:comment_count"; "oldest" -> " order:id"; else -> "" }
                                twice { e621Repo.searchPage(e621Username, e621ApiKey, tags, at, 40) }?.let { (posts, more) -> withArtistFollows(posts) to (at + 1).toString().takeIf { more } }
                            }
                            // Posts known by their links (a tag's matches, a
                            // folder's posts): read 25 at a time, in order;
                            // the cursor is how far along.
                            "tag", "folder", "publicFolder" -> {
                                val from = c?.toIntOrNull() ?: 0
                                // (A tag's posts go on for as long as there are any.)
                                val read = if (src.kind == "tag") taggedPosts(src.value, from + 26, first = from == 0) else null
                                val uris = read ?: feedSourceUris(src)
                                val chunk = uris.drop(from).take(if (little) 6 else 25)
                                if (chunk.isEmpty()) emptyList<MediaItem>() to null
                                else bskyRepo.getPostsByUris(bskyToken, chunk, orFail = true).getOrNull()?.let { posts ->
                                    val order = chunk.withIndex().associate { (n, u) -> u to n }
                                    posts.sortedBy { order[it.postUri] ?: Int.MAX_VALUE } to (from + chunk.size).takeIf { it < uris.size }?.toString()
                                }
                            }
                            else -> null
                        }
                        if (page == null) stoppedAt[i] = c
                        if (page == null) Triple(emptyList<MediaItem>(), "!", src.kind in setOf("list", "account", com.mediaviewer.util.FeedQuery.ACCOUNT_BUT, "hashtag", "tag", "folder", "publicFolder", "e621"))
                        else Triple(page.first, page.second?.takeIf { it.isNotBlank() } ?: "!", false)
                    }
                }.awaitAll()
            }
            if (pages.any { it.third }) anyFailed = true
            if (pages.any { !it.third && it.second != "!" || it.first.isNotEmpty() }) anySucceeded = true
            cursors = pages.map { it.second }
            for (item in pages.flatMap { it.first }) {
                if (feed.keeps(item) && item.postUri.isNotBlank() && seen.add(item.postUri)) out += item
            }
        }
        // (Only e621's, for someone it doesn't show them to: that's just empty.)
        if (out.isEmpty() && anyFailed && !anySucceeded && !missesE621(feed)) error("Couldn't read this feed's sources")
        // In the feed's own order (newest first unless it's sorted by counts).
        val sorted = feed.sorted(filterHidden(out))
        val places = cursors.mapIndexed { i, c -> stoppedAt[i] ?: c }
        Pair(sorted, if (places.all { it == "!" }) null else places.joinToString("\u0001"))
    }

    /** The posts a link-based source holds: a tag's matches in the tag
     *  database, one of your folders, or someone's that's still public. */
    private suspend fun feedSourceUris(src: com.mediaviewer.util.LocalFeedSource): List<String> {
        // (A tag search, or someone else's folder off their PDS, is read once
        // per 10 minutes, not again for every page. Your own folders are on
        // this device, and are read fresh so a post you just saved shows.)
        // (One of your own from when it was public is that same folder.)
        val own = if (src.kind == "publicFolder" && src.value.startsWith(_bskyDid.value + "/")) src.copy(kind = "folder", value = src.value.substringAfter('/')) else src
        if (own.kind == "folder") return readFeedSourceUris(own)
        val key = src.kind + ":" + src.value
        val now = com.mediaviewer.platform.currentTimeMillis()
        com.mediaviewer.platform.synchronizedCompat(sourceUriCache) { sourceUriCache[key] }?.takeIf { now - it.first < 10 * 60_000L }?.let { return it.second }
        val uris = readFeedSourceUris(src)
        com.mediaviewer.platform.synchronizedCompat(sourceUriCache) { sourceUriCache[key] = now to uris }
        return uris
    }
    private val sourceUriCache = HashMap<String, Pair<Long, List<String>>>()

    /** The posts of a tag search, as far as they've been read. [next]: where it goes on. */
    private class TagRead(val at: Long, val uris: List<String>, val next: Long?)
    private val tagReads = HashMap<String, TagRead>()

    /** The newest [many] posts [words] find, or all there are. */
    private suspend fun taggedPosts(words: String, many: Int, first: Boolean = false): List<String> {
        val search = cloudSearch(words) ?: return emptyList()
        val key = words + if (com.mediaviewer.util.UiToggles.aiTagResults) " ai" else ""
        val now = com.mediaviewer.platform.currentTimeMillis()
        // (A feed that's read from its start wants what was tagged since. One that
        // goes on wants the list it began with. No answer: what there was.)
        val had = com.mediaviewer.platform.synchronizedCompat(tagReads) { tagReads[key] }?.takeIf { now - it.at < 10 * 60_000L }
        var read = had?.takeIf { !first || now - it.at < 60_000L }
            ?: taggedBy(search, null, 1).let { (uris, next) -> TagRead(now, uris.distinct(), next) }.let { if (it.uris.isEmpty() && had != null) had else it }
        while (read.uris.size < many) {
            val from = read.next ?: break
            val (more, next) = taggedBy(search, from, 1)
            if (next == from) break
            read = TagRead(read.at, (read.uris + more).distinct(), next)
        }
        // (Nothing at all is asked for again next time: it may not have been answered.)
        if (read.uris.isNotEmpty()) com.mediaviewer.platform.synchronizedCompat(tagReads) { tagReads[key] = read }
        return read.uris
    }

    private val taggedOfCache = HashMap<String, Pair<Long, Set<String>>>()

    /** Which of [did]'s posts have any of [words]. Null: it couldn't be asked. */
    private suspend fun taggedOf(did: String, words: String): Set<String>? {
        val key = "$did $words"
        val now = com.mediaviewer.platform.currentTimeMillis()
        com.mediaviewer.platform.synchronizedCompat(taggedOfCache) { taggedOfCache[key] }?.takeIf { now - it.first < 10 * 60_000L }?.let { return it.second }
        val any = words.split(' ').mapNotNull { com.mediaviewer.util.TagCloud.clean(it) }.distinct().joinToString("|").ifEmpty { return emptySet() }
        val out = HashSet<String>()
        var next: Long? = null
        for (page in 0 until 10) {
            val answer = runCatching { appView.posts(listOf(any), by = did, cursor = next).body() }.getOrNull() ?: return null
            out += answer.posts
            next = answer.cursor ?: break
        }
        com.mediaviewer.platform.synchronizedCompat(taggedOfCache) { taggedOfCache[key] = now to out }
        return out
    }

    private suspend fun readFeedSourceUris(src: com.mediaviewer.util.LocalFeedSource): List<String> = when (src.kind) {
        "tag" -> cloudSearch(src.value)?.let { taggedBy(it, null, CLOUD_PAGES).first }.orEmpty().distinct()
        "folder" -> com.mediaviewer.util.LocalData.bookmarkFolders.firstOrNull { it.id == src.value }?.posts.orEmpty()
        "publicFolder" -> {
            val did = src.value.substringBefore('/')
            val id = src.value.substringAfter('/')
            com.mediaviewer.util.PublicFolders.load(did).firstOrNull { it.rkey == id }?.posts.orEmpty()
        }
        else -> emptyList()
    }

    // ── Built feeds as rows (Hub "feed:" rows, profile Home tab rows) ──

    /** Shown as a stack: a profile's playlist, in v3. */
    private fun isStackRow(key: String, feed: com.mediaviewer.util.LocalFeed): Boolean =
        com.mediaviewer.util.UiToggles.v3Ui && key.startsWith("home:") && feed.showsPosts

    private val feedRowSeen = HashMap<String, MutableSet<String>>()
    private val feedRowSpecs = HashMap<String, com.mediaviewer.util.LocalFeed>()

    /**
     * Fills the row [key] (in [hubLists], like a list row, so it opens and
     * pages the same way) with [feed]'s posts — its first page, or with
     * [more] the next one. "avatars" rows also get the accounts behind the
     * posts as members.
     */
    fun loadFeedRow(key: String, feed: com.mediaviewer.util.LocalFeed, more: Boolean = false, force: Boolean = false) {
        if (!_bskyLoggedIn.value || key.isBlank()) return
        val cursor: String? = com.mediaviewer.platform.synchronizedCompat(hubListLock) {
            val cur = _hubLists.value[key]
            val changed = feedRowSpecs[key] != feed
            if (!more) {
                if (cur?.loading == true) return
                // (Open: what's new would only end up under what's being looked at.)
                if (cur != null && !changed && !force && homeRowExploreKey == key) return
                // A failed read only holds for a moment (the row asks again
                // after 20 s — that retry used to be turned away as "fresh",
                // leaving the feed empty until the app was restarted).
                val keepFor = if (cur?.failed == true) 10_000L else 5 * 60_000L
                val fresh = cur != null && !changed && !force && com.mediaviewer.platform.currentTimeMillis() - cur.loadedAt < keepFor
                if (fresh) return
                feedRowSpecs[key] = feed
                feedRowSeen[key] = HashSet()
                // (v3: what a stack shows stays until the new posts are in.)
                _hubLists.value = _hubLists.value + (key to (if (changed && !isStackRow(key, feed)) HubListState() else cur ?: HubListState()).copy(loading = true))
                null
            } else {
                if (cur == null || cur.loading || cur.loadingMore || cur.postsCursor == null || changed) return
                _hubLists.value = _hubLists.value + (key to cur.copy(loadingMore = true))
                cur.postsCursor
            }
        }
        // (A first page takes its turn among the Hub's rows; more pages don't.)
        // (Nor do v3's stacks: each is there as soon as it's read.)
        val turn = if (more || isStackRow(key, feed)) null else hubTurn()
        viewModelScope.launch(ioDispatcher) {
            var settled = false
            try {
            val seen = com.mediaviewer.platform.synchronizedCompat(hubListLock) { feedRowSeen.getOrPut(key) { HashSet() } }
            // v3's profile: a playlist is a stack of its first few posts.
            // Only those are read until it's opened, and the blogs and
            // reviews the stack doesn't show not at all.
            val stack = isStackRow(key, feed)
            suspend fun page() = loadFeedSpecPage(feed, cursor, seen, want = if (!stack) 1 else if (more) 12 else com.mediaviewer.ui.STACKED, small = stack && !more)
            var result = if (feed.showsPosts) page() else Result.success(Pair(emptyList<MediaItem>(), null))
            if (result.isFailure && isAuthError(result.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                result = page()
            }
            turn?.let { awaitHubTurn(it) }
            settled = true
            result.onSuccess { (posts, next) ->
                // (What the stack shows stays there until the new ones can.)
                if (stack && !more && !_hubLists.value[key]?.posts.isNullOrEmpty()) com.mediaviewer.ui.loadPictures(platform.context.coilContext, posts.take(com.mediaviewer.ui.STACKED))
                setHubList(key) { cur ->
                    // (The whole row is put in the feed's order again each time
                    // a page joins it: sorting only each page on its own left
                    // "Most Liked" and the rest in page-sized runs. But for an
                    // open stack's: what's on screen stays where it is, and
                    // what's new only joins it.)
                    val open = stack && homeRowExploreKey == key
                    val all = when {
                        open -> (cur.posts + feed.sorted(posts)).distinctBy { it.id }
                        more -> feed.sorted(cur.posts + posts)
                        // (The page it opens starts with the very cards it shows.)
                        stack -> feed.sorted(posts)
                        else -> posts
                    }
                    cur.copy(
                        loading = false, loadingMore = false, failed = false,
                        posts = all, members = all.map { it.author }.distinctBy { it.did },
                        // (Read anew while it's open: it goes on from where it was.)
                        postsCursor = if (open && !more && cur.posts.isNotEmpty()) cur.postsCursor else next, membersExhausted = true,
                        loadedAt = if (more) cur.loadedAt else com.mediaviewer.platform.currentTimeMillis()
                    )
                }
                // (After the posts: a hashtag's accounts are whoever posted them.)
                if (stack && !more) saveStacksSoon()
                if (!more && !stack && (feed.blogs || feed.reviews || feed.livestreams)) loadFeedRowWritings(key, feed)
            }.onFailure {
                setHubList(key) { it.copy(loading = false, loadingMore = false, failed = true, loadedAt = com.mediaviewer.platform.currentTimeMillis()) }
            }
            } finally {
                // Cancelled or crashed before it could report: don't leave
                // the row "loading" for good (nothing would ever reload it).
                if (!settled) setHubList(key) { it.copy(loading = false, loadingMore = false, failed = true, loadedAt = com.mediaviewer.platform.currentTimeMillis()) }
                turn?.let { releaseHubTurn(it) }
            }
        }
    }

    /** A built feed's blogs and reviews: those of the accounts it reads from
     *  (its accounts, its lists' members, and whoever posted what its other
     *  sources hold), newest first. */
    private fun loadFeedRowWritings(key: String, feed: com.mediaviewer.util.LocalFeed) {
        viewModelScope.launch(ioDispatcher) {
            val me = _bskyDid.value
            val dids = LinkedHashSet<String>()
            for (src in com.mediaviewer.util.FeedQuery.apart(feed.sources)) {
                when (src.kind) {
                    "account", com.mediaviewer.util.FeedQuery.ACCOUNT_BUT -> dids += src.value
                    "list" -> bskyRepo.getListMembers(bskyToken, me, src.value, max = 100).getOrNull()?.forEach { dids += it.author.did }
                    "tag", "folder", "publicFolder" -> feedSourceUris(src).take(60).forEach { u ->
                        u.removePrefix("at://").substringBefore('/').takeIf { it.startsWith("did:") }?.let { dids += it }
                    }
                }
            }
            // (Hashtags have no fixed accounts: whoever's posts the row shows.)
            if (feed.sources.any { it.kind == "hashtag" }) _hubLists.value[key]?.posts?.forEach { dids += it.author.did }
            val pick = dids.filter { it.isNotBlank() && !com.mediaviewer.util.BlockedAccounts.isBlocking(it) }.take(20)
            if (pick.isEmpty()) return@launch
            // Livestreams: which of these accounts are live right now — one
            // small read each (Streamplace's live list, and a profile read
            // for the Live Now badges; at most 20 accounts, one batch).
            if (feed.livestreams) launch {
                val pickSet = pick.toSet()
                val (sp, bl) = coroutineScope {
                    val a = async { streamplaceRepo.getLiveFriends(pickSet).getOrDefault(emptyList()) }
                    val b = async { bskyRepo.getLiveNowStreams(bskyToken, pick).getOrDefault(emptyList()) }
                    a.await() to b.await()
                }
                setHubList(key) { it.copy(liveStreams = sp, liveNow = bl.map { com.mediaviewer.util.LiveDirectory.withPreview(it) }) }
            }
            if (!feed.blogs && !feed.reviews) return@launch
            // Each account's blogs and reviews live on its own PDS: they're
            // read once per half hour per account, however many rows (or
            // refreshes) want them, so rows never add up to a burst of reads.
            val now = com.mediaviewer.platform.currentTimeMillis()
            fun stale(m: HashMap<String, Long>, did: String) = now - (m[did] ?: 0L) > WRITINGS_TTL_MS
            if (feed.blogs) {
                // (Claimed before reading, so rows loading at once never read
                // the same account twice; within the budget below.)
                val need = com.mediaviewer.platform.synchronizedCompat(writingsLock) {
                    pick.filter { stale(blogsReadAt, it) }.let { takeWritingsBudget(it, now) }.onEach { blogsReadAt[it] = now }
                }
                if (need.isNotEmpty()) runCatching { bskyRepo.getSubscribedBlogs(bskyToken, need) }.onFailure {
                    // (Couldn't read: let them be tried again next time.)
                    com.mediaviewer.platform.synchronizedCompat(writingsLock) { need.forEach { blogsReadAt.remove(it) } }
                }.onSuccess { got ->
                    com.mediaviewer.platform.synchronizedCompat(writingsLock) {
                        need.forEach { blogsReadAt[it] = now; blogsByDid[it] = emptyList() }
                        got.groupBy { it.author.did }.forEach { (d, l) -> blogsByDid[d] = l }
                    }
                }
            }
            if (feed.reviews) {
                // (Claimed before reading, so rows loading at once never read
                // the same account twice; within the budget below.)
                val need = com.mediaviewer.platform.synchronizedCompat(writingsLock) {
                    pick.filter { stale(reviewsReadAt, it) }.let { takeWritingsBudget(it, now) }.onEach { reviewsReadAt[it] = now }
                }
                if (need.isNotEmpty()) runCatching { bskyRepo.getSubscribedReviews(bskyToken, need) }.onFailure {
                    // (Couldn't read: let them be tried again next time.)
                    com.mediaviewer.platform.synchronizedCompat(writingsLock) { need.forEach { reviewsReadAt.remove(it) } }
                }.onSuccess { got ->
                    com.mediaviewer.platform.synchronizedCompat(writingsLock) {
                        need.forEach { reviewsReadAt[it] = now; reviewsByDid[it] = emptyList() }
                        got.groupBy { it.author.did }.forEach { (d, l) -> reviewsByDid[d] = l }
                    }
                }
            }
            val (blogs, reviews) = com.mediaviewer.platform.synchronizedCompat(writingsLock) {
                (if (feed.blogs) pick.flatMap { blogsByDid[it].orEmpty() }.sortedByDescending { it.blog.createdAt }.take(30) else emptyList()) to
                    (if (feed.reviews) pick.flatMap { reviewsByDid[it].orEmpty() }.sortedByDescending { it.review.createdAt }.take(30) else emptyList())
            }
            setHubList(key) { it.copy(blogs = blogs, reviews = reviews) }
        }
    }
    private val writingsLock = Any()
    private val blogsByDid = HashMap<String, List<FriendLeafletBlog>>()
    private val reviewsByDid = HashMap<String, List<FriendPopfeedReview>>()
    private val blogsReadAt = HashMap<String, Long>()
    private val reviewsReadAt = HashMap<String, Long>()
    private val WRITINGS_TTL_MS = 30 * 60_000L
    /** Accounts' blogs/reviews read in the last 5 minutes, across every row:
     *  at most [WRITINGS_BUDGET] (each costs up to 2–3 small reads on that
     *  account's own PDS), so many rows of many accounts can't add up to a
     *  burst; the rest fill in on a later load. */
    private val writingsReads = ArrayDeque<Long>()
    private val WRITINGS_BUDGET = 60
    private fun takeWritingsBudget(dids: List<String>, now: Long): List<String> {
        while (writingsReads.isNotEmpty() && now - writingsReads.first() > 5 * 60_000L) writingsReads.removeFirst()
        val room = (WRITINGS_BUDGET - writingsReads.size).coerceAtLeast(0)
        return dids.take(room).also { picked -> repeat(picked.size) { writingsReads.addLast(now) } }
    }

    /** Feed Builder → Add list by link: resolves a bsky.app list link. */
    fun resolveListForBuilder(input: String, onDone: (com.mediaviewer.util.LocalFeedSource?, String?) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val r = bskyRepo.resolveListUrl(input)
            withContext(Dispatchers.Main) {
                r.onSuccess { (uri, name) -> onDone(com.mediaviewer.util.LocalFeedSource("list", uri, name), null) }
                    .onFailure { onDone(null, it.message ?: "Couldn't open that list") }
            }
        }
    }

    /** Feed Builder → Add account: resolves a handle (or DID). */
    fun resolveAccountForBuilder(input: String, onDone: (com.mediaviewer.util.LocalFeedSource?, String?) -> Unit) {
        val actor = input.trim().removePrefix("@").substringAfter("bsky.app/profile/").substringBefore('/').trim()
        if (actor.isBlank()) { onDone(null, "Type a handle"); return }
        viewModelScope.launch(ioDispatcher) {
            val r = bskyRepo.getProfileBasics(bskyToken, actor)
            withContext(Dispatchers.Main) {
                r.onSuccess { a -> onDone(com.mediaviewer.util.LocalFeedSource("account", a.did, "@" + a.handle), null) }
                    .onFailure { onDone(null, "Couldn't find @$actor") }
            }
        }
    }

    /** Feed Builder → Tags: tags from the tag database starting with (or
     *  close to) what's typed. */
    fun suggestTagsForBuilder(typed: String, onDone: (List<String>) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val ideas = com.mediaviewer.util.TagNames.suggest(typed).map { it.tag }
            withContext(Dispatchers.Main) { onDone(ideas) }
        }
    }

    /** v3's feed maker: who [typed] might be. */
    suspend fun peopleForBuilder(typed: String): List<AuthorInfo> = withContext(ioDispatcher) {
        if (!_bskyLoggedIn.value) return@withContext emptyList()
        bskyRepo.searchActorsTypeahead(bskyToken, _bskyDid.value, typed).getOrNull().orEmpty()
            .map { AuthorInfo(did = it.did, handle = it.handle, displayName = it.displayName.orEmpty(), avatarUrl = it.avatar) }
    }

    suspend fun didForBuilder(handle: String): String? = withContext(ioDispatcher) { runCatching { bskyRepo.didForHandle(handle) }.getOrNull()?.takeIf { it.startsWith("did:") } }

    suspend fun personForBuilder(did: String): AuthorInfo? = withContext(ioDispatcher) { bskyRepo.getProfileBasics(bskyToken, did).getOrNull() }

    /** Your own lists, for the Feed Builder's picker. */
    fun loadListsForBuilder() {
        if (_userLists.value.isNotEmpty() || !_bskyLoggedIn.value) return
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.getUserLists(bskyToken, _bskyDid.value).onSuccess { _userLists.value = it }
        }
    }

    // ── Bookmark folders (local) ────────────────────────────────────────

    /**
     * Bluesky's own Bookmarks, independent of folders: a post can be in
     * Bookmarks, in folders, or both. [toBookmarks] true adds it there;
     * false takes it out. Folders are left as they are. It's still saved
     * while it's in a folder.
     */
    fun placeBookmark(item: MediaItem, toBookmarks: Boolean) {
        if (!_bskyLoggedIn.value || item.postUri.isBlank()) return
        val local = com.mediaviewer.util.LocalData
        local.noteBlueskyBookmark(item.postUri, toBookmarks)
        val filed = local.isInAnyBookmarkFolder(item.postUri)
        val saved = toBookmarks || filed
        updateItem(item) { it.copy(isBookmarked = saved) }
        viewModelScope.launch(ioDispatcher) {
            if (toBookmarks) {
                var r = bskyRepo.addBookmark(bskyToken, item.postUri, item.postCid)
                if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) r = bskyRepo.addBookmark(bskyToken, item.postUri, item.postCid)
            } else {
                var r = bskyRepo.removeBookmark(bskyToken, item.postUri)
                if (r.isFailure && isAuthError(r.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) r = bskyRepo.removeBookmark(bskyToken, item.postUri)
            }
            // Showing Bookmarks: a post taken out of them leaves the list.
            if (activeFeedMode == ActiveFeedMode.SAVES && _bookmarkFolderId.value == null && !toBookmarks) withContext(Dispatchers.Main) {
                _mediaItems.value = _mediaItems.value.filterNot { it.postUri == item.postUri }
            }
        }
    }

    /** After a folder add or remove: still saved while it's in Bookmarks
     *  or any folder. Bookmarks themselves are left as they are. */
    fun refreshSaved(item: MediaItem) {
        if (item.postUri.isBlank()) return
        val local = com.mediaviewer.util.LocalData
        val saved = local.isBlueskyBookmarked(item.postUri) || local.isInAnyBookmarkFolder(item.postUri)
        updateItem(item) { it.copy(isBookmarked = saved) }
    }
    /** Saved Posts → the folder being shown (null = every saved post). */
    private val _bookmarkFolderId = MutableStateFlow<String?>(null)
    val bookmarkFolderId: StateFlow<String?> = _bookmarkFolderId

    // ── Saved Posts › Sort ──
    /** 0 most liked, 1 most reposted, 2 most saved, 3 most comments,
     *  4 newest saved (the folder's own order, the default), 5 oldest saved. */
    private val _savedSort = MutableStateFlow(4)
    val savedSort: StateFlow<Int> = _savedSort
    /** The posts' saved order, to go back to (ids, newest saved first). */
    private var savedOrder: List<String> = emptyList()

    /** Re-orders the Saved Posts on screen (and the Timeline behind them). */
    fun setSavedSort(sort: Int) {
        val cur = _mediaItems.value
        // (Posts loaded since the last sort keep their place after the rest.)
        if (_savedSort.value == 4 || savedOrder.isEmpty()) savedOrder = cur.map { it.id }
        else savedOrder = savedOrder + cur.map { it.id }.filterNot { it in savedOrder }
        _savedSort.value = sort
        val rank = savedOrder.withIndex().associate { it.value to it.index }
        _mediaItems.value = when (sort) {
            0 -> cur.sortedByDescending { it.likeCount }
            1 -> cur.sortedByDescending { it.repostCount }
            2 -> cur.sortedByDescending { it.bookmarkCount }
            3 -> cur.sortedByDescending { it.replyCount }
            5 -> cur.sortedByDescending { rank[it.id] ?: -1 }
            else -> cur.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
        }
        _currentIndex.value = 0
    }

    fun showBookmarkFolder(id: String?) = showBookmarkFolder(id, quiet = false)
    private fun showBookmarkFolder(id: String?, quiet: Boolean) {
        val folder = com.mediaviewer.util.LocalData.bookmarkFolders.firstOrNull { it.id == id }
        if (folder == null) { showSaves(); return }
        if (!_bskyLoggedIn.value) return
        if (!quiet) tapHaptic()
        _bookmarkFolderId.value = folder.id
        if (!quiet) startShown()
        feedLoadGeneration++
        val generation = feedLoadGeneration
        feedCursor = null
        activeFeedMode = ActiveFeedMode.SAVES
        _currentIndex.value = 0
        if (!quiet) { _mediaItems.value = emptyList(); _isLoading.value = true }
        viewModelScope.launch(ioDispatcher) {
            var result = bskyRepo.getPostsByUris(bskyToken, folder.posts)
            if (result.getOrNull().isNullOrEmpty() && folder.posts.isNotEmpty() && refreshBskyTokenIfPossible()) {
                result = bskyRepo.getPostsByUris(bskyToken, folder.posts)
            }
            if (generation != feedLoadGeneration || activeFeedMode != ActiveFeedMode.SAVES) return@launch
            val order = folder.posts.withIndex().associate { (i, u) -> u to i }
            // (Refreshed, but it couldn't be read: what's there stays.)
            if (!quiet || result.isSuccess) putShown(
                filterHidden(result.getOrNull().orEmpty()).distinctBy { it.postUri }
                    .sortedBy { order[it.postUri] ?: Int.MAX_VALUE }.map { it.copy(isBookmarked = true) }
            )
            _isLoading.value = false
            com.mediaviewer.ui.LocalOverlays.shownRefreshing = false
        }
    }

    // ── Feeds shared in DMs ─────────────────────────────────────────────
    /** A feed dragged onto the Hub's DMs button: the "Share with" popup,
     *  sending the feed's bsky.app link under whatever is typed. */
    fun openShareFeed(feed: BskyFeedInfo) {
        val parts = feed.uri.removePrefix("at://").split('/')
        val did = parts.getOrNull(0) ?: return
        val rkey = parts.getOrNull(2) ?: return
        val kind = if (com.mediaviewer.util.StellarOfficial.isListUri(feed.uri)) "lists" else "feed"
        _sendPopupTarget.value = MediaItem(
            id = PROFILE_SHARE_PREFIX + "feed:" + feed.uri,
            author = AuthorInfo(did = did, handle = feed.displayName, displayName = feed.displayName, avatarUrl = feed.avatarUrl),
            thumbUrl = feed.avatarUrl.orEmpty(),
            text = "https://bsky.app/profile/$did/$kind/$rkey"
        )
        _sendPopupSelected.value = emptySet()
        if (_dmConversations.value.isEmpty()) loadDmConversations()
    }

    private val sharedFeedCards = com.mediaviewer.platform.ConcurrentHashMap<String, ProfileListEntry>()

    /** A feed/list link in a DM → what its card shows. [kind] is "feed" or
     *  "lists" (the link's own path segment). Remembered per session. */
    suspend fun sharedFeedCard(actor: String, kind: String, rkey: String): ProfileListEntry? {
        val key = "$actor/$kind/$rkey"
        sharedFeedCards[key]?.let { return it }
        return withContext(ioDispatcher) {
            runCatching {
                val did = if (actor.startsWith("did:")) actor else bskyRepo.getProfileBasics(bskyToken, actor).getOrNull()?.did ?: return@runCatching null
                if (kind == "lists") {
                    val uri = "at://$did/app.bsky.graph.list/$rkey"
                    val info = bskyRepo.getListInfo(bskyToken, uri).getOrNull() ?: return@runCatching null
                    ProfileListEntry(ProfileListKind.LIST, info.uri, info.displayName, avatarUrl = info.avatarUrl, listUri = info.uri)
                } else {
                    val uri = "at://$did/app.bsky.feed.generator/$rkey"
                    val info = bskyRepo.getFeedGeneratorInfo(bskyToken, uri).getOrNull() ?: return@runCatching null
                    ProfileListEntry(ProfileListKind.FEED, info.uri.ifBlank { uri }, info.displayName, description = info.description, avatarUrl = info.avatar)
                }
            }.getOrNull()?.also { sharedFeedCards[key] = it }
        }
    }

    /** True while a feed opened from a DM is showing: the DM page is kept
     *  (hidden) underneath and comes back when the feed is left. */
    private val _dmHiddenBehindFeed = MutableStateFlow(false)
    val dmHiddenBehindFeed: StateFlow<Boolean> = _dmHiddenBehindFeed

    /** A trending topic tapped: Bluesky's Trending entries are feeds it
     *  curates for each topic (the title is only a summary, so searching it
     *  finds little) — this opens that feed. Topics without one fall back
     *  to a post search. */
    fun openTrendingTopic(topic: BlueskyRepository.TrendingTopic) {
        val m = Regex("""profile/([^/\s?#]+)/feed/([^/\s?#]+)""").find(topic.link)
        if (m == null) { runSearch(topic.query); return }
        tapHaptic()
        viewModelScope.launch(ioDispatcher) {
            val actor = m.groupValues[1]
            val did = if (actor.startsWith("did:")) actor else bskyRepo.getProfileBasics(bskyToken, actor).getOrNull()?.did
            withContext(Dispatchers.Main) {
                if (did == null) runSearch(topic.query)
                else {
                    closeSearch()
                    openFeedFromDm(ProfileListEntry(ProfileListKind.FEED, "at://$did/app.bsky.feed.generator/${m.groupValues[2]}", topic.title), fromDm = false)
                }
            }
        }
    }

    /** Opens a feed (or list) shared in a DM, in front of the DMs. */
    fun openFeedFromDm(entry: ProfileListEntry) = openFeedFromDm(entry, fromDm = true)

    /** True while a feed opened from Search is showing: leaving the feed
     *  brings the search (and its results) back. */
    private val _searchHiddenBehindFeed = MutableStateFlow(false)
    val searchHiddenBehindFeed: StateFlow<Boolean> = _searchHiddenBehindFeed

    private val bskyAppLink = Regex("""(?:https?://)?(?:www\.)?bsky\.app/profile/([^/\s?#]+)(?:/(post|feed)/([^/\s?#]+))?""", RegexOption.IGNORE_CASE)

    /** Search bar: a bsky.app profile, post or feed link opens that profile,
     *  post or feed in Stellar. Returns true when [text] was such a link
     *  (so the caller skips the normal search). */
    fun openBlueskyLink(text: String): Boolean {
        val m = bskyAppLink.matchEntire(text.trim()) ?: return false
        if (!_bskyLoggedIn.value) return false
        val actor = m.groupValues[1]
        val kind = m.groupValues[2].lowercase()
        val rkey = m.groupValues[3]
        if (kind == "feed" && rkey.isNotBlank()) {
            viewModelScope.launch(ioDispatcher) {
                var prof = bskyRepo.getFullProfile(bskyToken, actor)
                if (prof.isFailure && isAuthError(prof.exceptionOrNull()?.message) && refreshBskyTokenIfPossible()) {
                    prof = bskyRepo.getFullProfile(bskyToken, actor)
                }
                val did = prof.getOrNull()?.author?.did?.takeIf { it.isNotBlank() }
                    ?: if (actor.startsWith("did:")) actor else null
                if (did == null) { showToast("Couldn't open that feed"); return@launch }
                val uri = "at://$did/app.bsky.feed.generator/$rkey"
                val info = bskyRepo.getFeedGeneratorInfo(bskyToken, uri).getOrNull()
                withContext(Dispatchers.Main) {
                    openFeedFromSearch(ProfileListEntry(
                        kind = ProfileListKind.FEED, uri = uri,
                        name = info?.displayName.orEmpty().ifBlank { "Feed" },
                        description = info?.description, avatarUrl = info?.avatar
                    ))
                }
            }
            return true
        }
        if (kind == "post" && rkey.isNotBlank()) openProfileFromLink(actor, rkey)
        else if (kind.isBlank()) openProfileFromLink(actor, null)
        else return false
        return true
    }

    /** A feed tapped in Search → Feeds: opens like one on a profile. */
    fun openFeedFromSearch(entry: ProfileListEntry) {
        if (!_bskyLoggedIn.value || entry.uri.isBlank()) return
        _searchOpen.value = false
        openFeedFromDm(entry, fromDm = false)
        _searchHiddenBehindFeed.value = true
    }

    /** Went somewhere else (the Hub) instead of back: the search is over. */
    fun dropHiddenSearch() { _searchHiddenBehindFeed.value = false }

    private fun openFeedFromDm(entry: ProfileListEntry, fromDm: Boolean) {
        if (!_bskyLoggedIn.value || entry.uri.isBlank()) return
        tapHaptic()
        if (profileFeedReturn == null || !isProfileFeedActive()) {
            profileFeedReturn = ProfileFeedReturn(
                _authorFeedState.value, _mediaItems.value, _currentIndex.value, feedCursor,
                activeFeedMode, activeFeedActorDid, _selectedFeedUri.value, _screenState.value
            )
        }
        val pseudo = AuthorInfo(_bskyDid.value, PROFILE_FEED_HANDLE_PREFIX + entry.uri, entry.name.ifBlank { "Feed" }, null)
        val cur = _authorFeedState.value
        _authorFeedState.value = cur?.copy(author = pseudo) ?: AuthorFeedSavedState(
            author = pseudo, items = _mediaItems.value, currentIndex = _currentIndex.value,
            cursor = feedCursor, feedUri = _selectedFeedUri.value
        )
        feedLoadGeneration++
        feedCursor = null
        activeFeedMode = ActiveFeedMode.EXTERNAL
        activeFeedActorDid = null
        externalFeedUri = entry.uri
        _mediaItems.value = emptyList()
        _currentIndex.value = 0
        _navDirection.value = 0
        _isLoading.value = true
        _dmHiddenBehindFeed.value = fromDm
        _screenState.value = ScreenState.GRID
        loadExternalFeed(reset = true)
    }

    /** Tapping the quoted post inside a quote repost on the Timeline: that
     *  post opens in front of the feed (Back, or swiping it away, returns to
     *  the quote repost exactly where it was), the way a post shared in a DM
     *  does. */
    fun openQuotedPost(uri: String) {
        if (uri.isBlank() || !_bskyLoggedIn.value) return
        tapHaptic()
        viewModelScope.launch(ioDispatcher) {
            val items = filterHidden(runCatching { bskyRepo.getPostItems(bskyToken, _bskyDid.value, listOf(uri)) }.getOrNull().orEmpty())
            if (items.isEmpty()) { showToast("Post unavailable"); return@launch }
            withContext(Dispatchers.Main) {
                if (profileFeedReturn == null || !isProfileFeedActive()) {
                    profileFeedReturn = ProfileFeedReturn(
                        _authorFeedState.value, _mediaItems.value, _currentIndex.value, feedCursor,
                        activeFeedMode, activeFeedActorDid, _selectedFeedUri.value, _screenState.value
                    )
                }
                val pseudo = AuthorInfo(_bskyDid.value, PROFILE_FEED_HANDLE_PREFIX + "stellar-quote://" + uri, "Quoted Post", null)
                val cur = _authorFeedState.value
                _authorFeedState.value = cur?.copy(author = pseudo) ?: AuthorFeedSavedState(
                    author = pseudo, items = _mediaItems.value, currentIndex = _currentIndex.value,
                    cursor = feedCursor, feedUri = _selectedFeedUri.value
                )
                feedLoadGeneration++
                feedCursor = null
                isLoadingMore = false
                activeFeedMode = ActiveFeedMode.EXTERNAL
                activeFeedActorDid = null
                // (Just this one post: nothing to page through.)
                externalFeedUri = null
                _mediaItems.value = items
                _currentIndex.value = 0
                _navDirection.value = 0
                _isLoading.value = false
                _screenState.value = ScreenState.FEED
            }
        }
    }

    /** "Add" on a feed shared in a DM. */
    fun addSharedFeed(entry: ProfileListEntry) {
        if (entry.kind == ProfileListKind.FEED) addFeedFromProfile(entry)
        else pinListAsFeed(entry.uri, entry.name, entry.avatarUrl)
    }

    /** The DM page no longer has a feed in front of it to come back from. */
    fun dropHiddenDm() {
        if (!_dmHiddenBehindFeed.value) return
        _dmHiddenBehindFeed.value = false
        _dmInboxOpen.value = false
        _dmThread.value = null
    }

    // ── DM streaks (local) ──────────────────────────────────────────────
    /** Tapping a streak: re-counts it from the chat's history, reading
     *  older pages only until the streak's start is found. Chat service
     *  directly (service auth) — the PDS isn't involved. */
    fun scanDmStreak(convoId: String, onDone: () -> Unit) {
        if (convoId.isBlank() || !_bskyLoggedIn.value) { onDone(); return }
        viewModelScope.launch(ioDispatcher) {
            val me = _bskyDid.value
            val all = ArrayList<BskyMessageView>()
            var cursor: String? = null
            var pages = 0
            var last: com.mediaviewer.util.DmStreaks.Count? = null
            while (pages < 60) {
                val page = bskyRepo.getConvoMessages(bskyToken, me, convoId, cursor, 100).getOrNull() ?: break
                all += page.first
                cursor = page.second
                pages++
                val c = com.mediaviewer.util.DmStreaks.count(all, me)
                last = c
                if (c.settled || cursor.isNullOrBlank() || page.first.isEmpty()) break
            }
            withContext(Dispatchers.Main) {
                last?.let { com.mediaviewer.util.DmStreaks.save(convoId, it) }
                onDone()
            }
        }
    }

    // ── Trending (Search → Posts) ───────────────────────────────────────
    private val _trendingTopics = MutableStateFlow<List<BlueskyRepository.TrendingTopic>>(emptyList())
    val trendingTopics: StateFlow<List<BlueskyRepository.TrendingTopic>> = _trendingTopics
    private var trendingLoadedAt = 0L

    /** Bluesky's Trending list, re-read at most every 10 minutes. */
    fun loadTrendingTopics() {
        if (!_bskyLoggedIn.value) return
        val now = com.mediaviewer.platform.currentTimeMillis()
        if (_trendingTopics.value.isNotEmpty() && now - trendingLoadedAt < 10 * 60_000) return
        trendingLoadedAt = now
        viewModelScope.launch(ioDispatcher) {
            bskyRepo.getTrendingTopics(bskyToken, _bskyDid.value)
                .onSuccess { if (it.isNotEmpty()) _trendingTopics.value = it }
                .onFailure { trendingLoadedAt = 0L }
        }
    }

    fun clearError() { _errorMessage.value = null }

    private fun showToast(msg: String) {
        viewModelScope.launch(Dispatchers.Main) {
            platform.toast(msg)
        }
    }
}

/** How many new posts a Hub list row pulls in per batch. */
private const val HUB_LIST_BATCH = 12
/** How many of a list's (most recently active) members the Hub row reads
 *  one by one once Bluesky's list feed runs out. */
private const val HUB_LIST_MEMBER_CAP = 40

private typealias ProfileEntry = com.mediaviewer.repository.BlueskyRepository.ProfilePostEntry

/** A Posts tab order read from the account's post index (all but 4,
 *  newest, which is Bluesky's own order). */
internal fun Int.isIndexSort(): Boolean = this in 0..3 || this == 5
