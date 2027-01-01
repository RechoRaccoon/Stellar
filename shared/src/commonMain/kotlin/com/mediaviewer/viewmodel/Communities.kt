package com.mediaviewer.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.repository.Colibri
import com.mediaviewer.repository.ColibriCategory
import com.mediaviewer.repository.ColibriChannel
import com.mediaviewer.repository.ColibriException
import com.mediaviewer.repository.ColibriMessage
import com.mediaviewer.repository.ColibriRepository
import com.mediaviewer.repository.ColibriSpace
import com.mediaviewer.util.EmojiCloud
import com.mediaviewer.util.EmojiStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * The Communities page (the Launchpad's Communities button): Colibri spaces,
 * their channels and messages, read and written from inside Stellar (see
 * [Colibri]). Plain Compose state, read straight by the page.
 *
 * New messages arrive by asking every few seconds while a channel is open
 * (Colibri's live socket is a later step).
 */
class CommunitiesController(
    private val repo: ColibriRepository,
    private val scope: CoroutineScope,
    private val token: () -> String,
    private val did: () -> String,
    /** Renews the sign-in; false when it couldn't. */
    private val refresh: suspend () -> Boolean,
    /** Waits until the app is on screen (straight away when it is). */
    private val onScreen: suspend () -> Unit = {}
) {
    var open by mutableStateOf(false)
        private set
    var spaces by mutableStateOf<List<ColibriSpace>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    /** Loaded once, so an empty list means "none" rather than "not yet". */
    var loaded by mutableStateOf(false)
        private set
    /** This sign-in can't use Colibri yet: signing in again asks for it. */
    var needsSignIn by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    var selectedSpace by mutableStateOf<String?>(null)
        private set
    var categories by mutableStateOf<List<ColibriCategory>>(emptyList())
        private set
    var channels by mutableStateOf<List<ColibriChannel>>(emptyList())
        private set
    var channelsLoading by mutableStateOf(false)
        private set

    var channel by mutableStateOf<ColibriChannel?>(null)
        private set
    /** Newest first. */
    var messages by mutableStateOf<List<ColibriMessage>>(emptyList())
        private set
    var messagesLoading by mutableStateOf(false)
        private set
    private var olderCursor: String? = null
    private var loadingOlder = false
    var sending by mutableStateOf(false)
        private set
    var replyTo by mutableStateOf<ColibriMessage?>(null)

    /** Your own message being edited in the field (swipe it further than
     *  a reply); Send then saves the change instead of sending. */
    var editing by mutableStateOf<ColibriMessage?>(null)
    /** Reactions made on this device: (message, emoji) to their record
     *  key, so taking one back needn't look for it. */
    private val reactionKeys = HashMap<String, String>()

    /** Joining from an invite link (the + in the spaces rail). */
    var joining by mutableStateOf(false)
        private set

    /** Goes up whenever someone's emoji library arrives, so messages
     *  using their emoji are drawn again with the pictures. */
    var emojiVersion by mutableStateOf(0)
        private set

    private var accountReadyFor: String? = null
    private var poll: Job? = null

    private var lastDid: String? = null

    /** The page is wide enough to show a channel beside the list (set by
     *  the app); then a channel is always open, the first one to start. */
    var wide by mutableStateOf(false)

    /** Just opened and its first results aren't in yet: the loading
     *  animation stays up until this goes false. */
    var opening by mutableStateOf(false)
        private set

    // ── v3: the spaces are a row at the top of the DMs page ──

    /** Part of the DMs page (v3) instead of a page of its own (v2). */
    private var inDms = false
    /** A space is picked in that row, and shown where the chats were. */
    var spaceOpen by mutableStateOf(false)
        private set
    /** v3: opens the DMs page, for whatever used to open Communities. */
    var openDms: (() -> Unit)? = null

    /** The DMs page is up: its row needs your spaces, and nothing more of
     *  them until one is picked. */
    fun showInDms() {
        if (lastDid != null && lastDid != did()) { val space = spaceOpen; reset(); spaceOpen = space }
        lastDid = did()
        inDms = true
        open = true
        restoreSaved()
        reload()
        // (Back with a channel still open: its new messages again, which
        // stopped being asked for when the page was left.)
        if (channel != null && poll?.isActive != true) startPolling()
    }

    // ── What was read last time, shown at once while it's read again ──

    @kotlinx.serialization.Serializable
    private class SavedSpace(val did: String, val name: String, val description: String = "", val picture: String? = null, val banner: String? = null, val memberCount: Int = 0, val isMember: Boolean = true)
    @kotlinx.serialization.Serializable
    private class SavedChannels(val categories: List<Pair<String, String>>, val channels: List<SavedChannel>)
    @kotlinx.serialization.Serializable
    private class SavedChannel(val name: String, val description: String = "", val voice: Boolean = false, val category: String? = null, val space: String)

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    /** A space's channels as last read: shown the moment it's picked. */
    private val channelCache = HashMap<String, Pair<List<ColibriCategory>, List<ColibriChannel>>>()

    private fun restoreSaved() {
        if (spaces.isNotEmpty() || loaded) return
        val saved = com.mediaviewer.util.Onboarding.savedSpaces(did()) ?: return
        runCatching { json.decodeFromString<List<SavedSpace>>(saved) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { list ->
            spaces = list.map { ColibriSpace(it.did, it.name, it.description, it.picture, it.banner, it.memberCount, it.isMember) }
        }
    }

    private fun saveSpaces(list: List<ColibriSpace>) = runCatching {
        com.mediaviewer.util.Onboarding.saveSpaces(did(), json.encodeToString(list.map { SavedSpace(it.did, it.name, it.description, it.picture, it.banner, it.memberCount, it.isMember) }))
    }

    private fun cachedChannels(space: String): Pair<List<ColibriCategory>, List<ColibriChannel>>? =
        channelCache[space] ?: com.mediaviewer.util.Onboarding.savedChannels(space)?.let { saved ->
            runCatching { json.decodeFromString<SavedChannels>(saved) }.getOrNull()?.let { c ->
                (c.categories.map { ColibriCategory(it.first, it.second) } to c.channels.map { ColibriChannel(it.space, it.name, it.description, it.voice, it.category) })
                    .also { channelCache[space] = it }
            }
        }

    private fun keepChannels(space: String, cats: List<ColibriCategory>, chans: List<ColibriChannel>) {
        if (channelCache[space] == (cats to chans)) return
        channelCache[space] = cats to chans
        runCatching {
            com.mediaviewer.util.Onboarding.saveChannels(space, json.encodeToString(SavedChannels(cats.map { it.rkey to it.name }, chans.map { SavedChannel(it.name, it.description, it.voice, it.category, it.space) })))
        }
    }

    /** The DMs page is gone, or hidden behind a feed opened from it. */
    fun leaveDms() {
        inDms = false
        open = false
        poll?.cancel()
    }

    /** The row's first item: your chats again. */
    fun showDms() {
        spaceOpen = false
        closeChannel()
    }

    /** Before this sign-in has Colibri's permission there are no spaces to
     *  pick, only the button that asks for it. */
    fun showSignIn() { spaceOpen = true }

    /** Back on the DMs page with the space (and channel) it was left on. */
    fun showSpace() { spaceOpen = true }

    fun openPage() {
        openDms?.takeIf { com.mediaviewer.util.UiToggles.v3Ui }?.let { spaceOpen = true; it(); return }
        // (Another account since last time: nothing of the last one stays.)
        if (lastDid != null && lastDid != did()) reset()
        lastDid = did()
        open = true
        restoreSaved()
        opening = spaces.isEmpty()
        reload()
    }

    fun close() {
        open = false
        spaceOpen = false
        opening = false
        poll?.cancel()
    }

    /** The first channel, in the order the list shows them (uncategorized
     *  first, then each category's), skipping voice channels. */
    private fun firstChannel(): ColibriChannel? {
        val known = categories.map { it.rkey }.toSet()
        val loose = channels.filter { it.category == null || it.category !in known }
        val ordered = loose + categories.flatMap { cat -> channels.filter { it.category == cat.rkey } }
        return ordered.firstOrNull { !it.voice }
    }

    /** Wide pages open the first channel when none is open yet. */
    fun openFirstChannelIfWide() {
        if (!open || !wide || channel != null || joinArmyShowing || (inDms && !spaceOpen)) return
        firstChannel()?.let { selectChannel(it) }
    }

    /** Signed out, or another account: nothing of the last one stays. */
    fun reset() {
        close()
        spaces = emptyList(); loaded = false; needsSignIn = false; problem = null
        selectedSpace = null; categories = emptyList(); channels = emptyList()
        channel = null; messages = emptyList(); replyTo = null; editing = null
        accountReadyFor = null
        gifs = null; gifQuery = ""; gifCategories = null; gifFavorites = null
        gifFavoritesNeedSignIn = false; settings = null; viewer = null
        channelCache.clear()
    }

    private suspend fun <T> authed(block: suspend (String, String) -> T): T = try {
        block(token(), did())
    } catch (e: ColibriException) {
        val expired = e.status == 401 || e.error == "ExpiredToken" || e.error == "InvalidToken"
        if (expired && refresh()) block(token(), did()) else throw e
    }

    private fun failed(e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        if (e is ColibriException && e.needsPermission) { needsSignIn = true; return }
        problem = "Couldn't reach Colibri"
    }

    /** A Colibri profile and server record the first time (see
     *  [ColibriRepository.ensureAccount]); once per account and session. */
    private suspend fun ensureAccount() {
        val me = did()
        if (accountReadyFor == me) return
        authed { t, d -> repo.ensureAccount(t, d) }
        accountReadyFor = me
    }

    fun reload() {
        if (did().isBlank()) { opening = false; return }
        scope.launch(ioDispatcher) {
            loading = true; problem = null
            try {
                // (Looking at your DMs makes no Colibri account: that waits
                // until a space is picked, see selectSpace.)
                if (!inDms || spaceOpen) runCatching { ensureAccount() }.onFailure { if (it is ColibriException && it.needsPermission) throw it }
                // (Your Colibri settings alongside: the order you keep your spaces in.)
                val settingsRead = async { runCatching { authed { t, d -> repo.settings(t, d) } }.getOrNull() }
                val list = authed { t, d -> repo.listSpaces(t, d) }
                // A Stellar Space Station yes from before Communities was allowed.
                val army = Colibri.parseInvite(com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_INVITE)?.first
                if (com.mediaviewer.util.Onboarding.armyJoinPending(did()) && list.none { it.did == army }) {
                    if (joinInvite(com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_INVITE) == null) {
                        com.mediaviewer.util.Onboarding.setArmyJoinPending(did(), false)
                        return@launch reload()
                    }
                } else com.mediaviewer.util.Onboarding.setArmyJoinPending(did(), false)
                // Stellar Space Station always comes first, joined or not (not
                // joined: a stand-in from its invite, offering to join).
                val read = settingsRead.await()
                if (read != null) settings = read
                val order = read?.let(repo::communityOrder).orEmpty()
                val shown = if (order.isEmpty()) {
                    list.filter { it.did == army }.ifEmpty { listOfNotNull(armyStandIn()) } + list.filter { it.did != army }
                } else {
                    // The order you dragged them into (here or in Colibri),
                    // as Colibri lays it out: spaces it doesn't name yet
                    // (newest first) above the rest. Stellar Space Station,
                    // before you've joined, still comes first.
                    val rank = order.withIndex().associate { it.value to it.index }
                    val sorted = list.filter { it.did !in rank }.reversed() + list.filter { it.did in rank }.sortedBy { rank[it.did] }
                    (if (list.none { it.did == army }) listOfNotNull(armyStandIn()) else emptyList()) + sorted
                }
                spaces = shown
                saveSpaces(shown)
                savedOrder = shown.filter { it.isMember }.map { it.did }
                // (The channels of the first few spaces you're in, read ahead:
                // picking one shows them at once.)
                shown.filter { it.isMember && it.did !in channelCache }.take(6).forEach { sp ->
                    launch { runCatching { authed { t, d -> repo.listChannels(t, d, sp.did) } }.getOrNull()?.let { (c, ch) -> keepChannels(sp.did, c, ch) } }
                }
                needsSignIn = false
                loaded = true
                val keep = selectedSpace?.takeIf { s -> shown.any { it.did == s } }
                // Opens on the space you last picked; until you've picked
                // one, on Stellar Space Station (joined or not).
                val last = com.mediaviewer.util.Onboarding.lastSpace(did())?.takeIf { s -> shown.any { it.did == s } }
                val pick = keep ?: last ?: shown.firstOrNull { it.did == army }?.did
                    ?: (shown.firstOrNull { it.isMember } ?: shown.firstOrNull())?.did
                if (inDms && !spaceOpen) opening = false
                else if (pick != null && (pick != selectedSpace || channels.isEmpty())) selectSpace(pick)
                else if (channel != null) { startPolling(); opening = false }
                else { openFirstChannelIfWide(); if (channel == null) opening = false }
            } catch (e: Throwable) {
                failed(e)
                opening = false
            } finally {
                loading = false
            }
        }
    }

    private var orderSave: Job? = null
    /** The order last read or saved (a drag that ends where it began saves nothing). */
    private var savedOrder: List<String>? = null

    /** A space dragged in the rail from [from] to [to] (spaces you're in
     *  only: a space you haven't joined stays where it is). */
    fun moveSpace(from: Int, to: Int) {
        val list = spaces
        if (from !in list.indices || to !in list.indices || from == to) return
        if (!list[from].isMember || !list[to].isMember) return
        spaces = list.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** The drag let go: the new order saved to your Colibri settings (as
     *  Colibri saves it, so Colibri shows the same order), once. */
    fun saveSpaceOrder() {
        val order = spaces.filter { it.isMember }.map { it.did }
        if (order == savedOrder) return
        savedOrder = order
        orderSave?.cancel()
        orderSave = scope.launch(ioDispatcher) {
            delay(400)
            try {
                val s = settings ?: authed { t, d -> repo.settings(t, d) }
                settings = authed { t, d -> repo.saveCommunityOrder(t, d, s, order) }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                withContext(kotlinx.coroutines.Dispatchers.Main) { com.mediaviewer.ui.compat.showPlatformToast("Couldn't save") }
            }
        }
    }

    /** The selected space is Stellar Space Station and you're not in it yet. */
    val joinArmyShowing: Boolean
        get() = spaces.firstOrNull { it.did == selectedSpace }?.isMember == false

    private var armyCache: ColibriSpace? = null

    /** Stellar Space Station as its invite describes it (null if that can't be read). */
    private suspend fun armyStandIn(): ColibriSpace? {
        armyCache?.let { return it }
        val (hint, code) = Colibri.parseInvite(com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_INVITE) ?: return null
        val invite = runCatching { authed { t, d -> repo.getInvite(t, d, code, hint) } }.getOrNull()
        val did = invite?.space?.did ?: hint ?: return null
        return (invite?.space ?: ColibriSpace(did, com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_NAME))
            .copy(isMember = false).also { armyCache = it }
    }

    /**
     * Whether you're in Stellar Space Station, asked of Colibri itself (you may
     * have joined from Colibri or another app). Null when it can't tell
     * (no Colibri permission yet, or no connection).
     */
    suspend fun inRaccoonArmy(): Boolean? = runCatching {
        val army = Colibri.parseInvite(com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_INVITE)?.first ?: return null
        authed { t, d -> repo.listSpaces(t, d) }.any { it.did == army }
    }.getOrNull()

    /** A space tapped in the rail: opened, and remembered for next time. */
    fun pickSpace(space: String) {
        com.mediaviewer.util.Onboarding.setLastSpace(did(), space)
        if (inDms) spaceOpen = true
        selectSpace(space)
    }

    fun selectSpace(space: String) {
        if (space != selectedSpace) {
            selectedSpace = space
            // (As last read, at once: read again just below.)
            val cached = cachedChannels(space)
            categories = cached?.first.orEmpty(); channels = cached?.second.orEmpty()
            channel = null; messages = emptyList(); replyTo = null
            poll?.cancel()
        }
        // (Not joined yet: nothing to list, the page offers to join.)
        if (spaces.firstOrNull { it.did == space }?.isMember == false) { opening = false; return }
        scope.launch(ioDispatcher) {
            channelsLoading = true
            try {
                if (inDms) runCatching { ensureAccount() }
                val (cats, chans) = authed { t, d -> repo.listChannels(t, d, space) }
                keepChannels(space, cats, chans)
                if (selectedSpace != space) return@launch
                if (categories != cats) categories = cats
                if (channels != chans) channels = chans
                // (When a channel opens, the animation waits for its messages too.)
                openFirstChannelIfWide()
                if (channel == null) opening = false
            } catch (e: Throwable) {
                failed(e)
                opening = false
            } finally {
                channelsLoading = false
            }
        }
    }

    fun selectChannel(c: ColibriChannel) {
        if (c.voice) return
        if (channel?.space != c.space) {
            channel = c
            messages = emptyList(); olderCursor = null; replyTo = null
        }
        startPolling()
    }

    /** Back from a channel to the channel list (phones). */
    fun closeChannel() {
        poll?.cancel()
        channel = null
        messages = emptyList()
        replyTo = null
    }

    private fun startPolling() {
        poll?.cancel()
        val c = channel ?: return
        poll = scope.launch(ioDispatcher) {
            messagesLoading = messages.isEmpty()
            var first = true
            while (isActive && open && channel?.space == c.space) {
                // (An open channel kept asking with the phone in a pocket.)
                onScreen()
                try {
                    val page = authed { t, d -> repo.listMessages(t, d, c.space, limit = if (first) 50 else 30) }
                    if (channel?.space != c.space) break
                    if (first) preloadEmoji(page.messages)
                    merge(page.messages)
                    if (first) olderCursor = page.cursor
                    first = false
                    problem = null
                } catch (e: Throwable) {
                    failed(e)
                } finally {
                    messagesLoading = false
                    opening = false
                }
                delay(if (problem != null) 15_000 else 4_000)
            }
        }
    }

    /** Puts fetched messages in (newest first), replacing what they
     *  confirm: a sent message waiting for its echo, or an older copy. */
    private fun merge(fetched: List<ColibriMessage>) {
        if (fetched.isEmpty()) return
        val byKey = LinkedHashMap<String, ColibriMessage>()
        for (m in messages) byKey[m.author.did + "/" + m.rkey] = m
        for (m in fetched) byKey[m.author.did + "/" + m.rkey] = m
        messages = byKey.values.sortedWith(compareByDescending<ColibriMessage> { it.createdAt }.thenByDescending { it.rkey })
        loadEmoji(fetched)
    }

    fun loadOlder() {
        val c = channel ?: return
        val cursor = olderCursor ?: return
        if (loadingOlder) return
        loadingOlder = true
        scope.launch(ioDispatcher) {
            try {
                val page = authed { t, d -> repo.listMessages(t, d, c.space, cursor = cursor) }
                if (channel?.space != c.space) return@launch
                olderCursor = page.cursor?.takeIf { page.messages.isNotEmpty() }
                preloadEmoji(page.messages)
                merge(page.messages)
            } catch (e: Throwable) {
                failed(e)
            } finally {
                loadingOlder = false
            }
        }
    }

    /**
     * Sends [text] from the message field: custom emoji (one private-use
     * character each) go as ":alias:" with a Colibri custom-emoji facet
     * naming the sender's Bluemoji record — the same emoji Colibri itself
     * uses. The message shows straight away and is confirmed by the next
     * fetch.
     */
    fun send(
        text: String, store: EmojiStore, onSent: () -> Unit,
        pictures: List<com.mediaviewer.platform.PlatformUri> = emptyList(),
        context: com.mediaviewer.platform.PlatformContext? = null
    ) {
        val c = channel ?: return
        if ((text.isBlank() && pictures.isEmpty()) || sending) return
        val reply = replyTo
        sending = true
        scope.launch(ioDispatcher) {
            try {
                val me = did()
                val prepared = EmojiCloud.prepareMessage(store, me, text.trim())
                val facets = colibriFacets(prepared, me)
                ensureAccount()
                // Pictures and videos first (up to three at a time, kept in
                // order), as Colibri's own app sends them: uploaded, then the
                // message naming them.
                val uploads = if (pictures.isEmpty() || context == null) emptyList() else {
                    val gate = kotlinx.coroutines.sync.Semaphore(3)
                    kotlinx.coroutines.coroutineScope {
                        pictures.map { uri ->
                            val video = com.mediaviewer.platform.MediaBridge.mimeTypeOf(context, uri)?.lowercase()?.startsWith("video/") == true
                            async {
                                gate.withPermit {
                                    authed { t, d ->
                                        if (video) repo.uploadVideo(t, d, c.space, context, uri)
                                        else repo.uploadPicture(t, d, c.space, context, uri)
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }
                val rkey = authed { t, d -> repo.sendMessage(t, d, c.space, prepared.text, facets, reply, uploads) }
                val echo = ColibriMessage(
                    rkey = rkey, uri = "", pending = true,
                    author = messages.firstOrNull { it.author.did == me && !it.pending }?.author
                        ?: com.mediaviewer.repository.ColibriAuthor(me, "", "", null),
                    text = prepared.text,
                    // (Shown with Stellar's own emoji facets until the real one arrives.)
                    facets = prepared.facets.map { com.mediaviewer.json.anyToKxJson(it) },
                    createdAt = com.mediaviewer.platform.nowIsoString(), edited = false, replyTo = reply,
                    attachments = uploads.mapIndexed { i, u ->
                        com.mediaviewer.repository.ColibriAttachment("", null, u.mimeType, u.width, u.height, u.name, local = pictures[i])
                    }
                )
                if (channel?.space == c.space) messages = listOf(echo) + messages
                replyTo = null
                withContext(kotlinx.coroutines.Dispatchers.Main) { onSent() }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is ColibriException && e.needsPermission) needsSignIn = true
                else withContext(kotlinx.coroutines.Dispatchers.Main) {
                    if (e is ColibriException && e.tooLarge) com.mediaviewer.ui.compat.showPlatformToast("That video is too big to send")
                    else com.mediaviewer.ui.compat.showPlatformToast("Couldn't send that message")
                }
            } finally {
                sending = false
            }
        }
    }

    // ── GIFs: Colibri's picker, and your favorites from your Colibri settings ──

    /** Trending (blank) or a search's GIFs; null while loading. */
    var gifs by mutableStateOf<List<com.mediaviewer.repository.ColibriGif>?>(null)
        private set
    var gifQuery by mutableStateOf("")
        private set
    var gifCategories by mutableStateOf<List<com.mediaviewer.repository.ColibriGifCategory>?>(null)
        private set
    /** Null until read (or when they couldn't be). */
    var gifFavorites by mutableStateOf<List<com.mediaviewer.repository.ColibriGif>?>(null)
        private set
    /** This sign-in can't read your favorites yet (sign in again). */
    var gifFavoritesNeedSignIn by mutableStateOf(false)
        private set
    var gifsFailed by mutableStateOf(false)
        private set
    private var gifSearch: Job? = null
    private var settings: JsonObject? = null
    private var favoritesSave: Job? = null
    private var favoritesLoading = false

    /** The picker opened: trending, categories and favorites, once each. */
    fun openGifs() {
        if (gifs == null || gifsFailed) searchGifs(gifQuery, debounce = false)
        if (gifCategories == null) scope.launch(ioDispatcher) {
            runCatching { authed { t, d -> repo.gifCategories(t, d) } }.onSuccess { gifCategories = it }
        }
        loadGifFavorites()
    }

    /** Your Colibri favorite GIFs, once (the picker's Favorites, and the
     *  stars on GIFs in messages). */
    fun loadGifFavorites() {
        if (gifFavorites != null || favoritesLoading) return
        favoritesLoading = true
        scope.launch(ioDispatcher) {
            try {
                val s = authed { t, d -> repo.settings(t, d) }
                settings = s
                gifFavorites = repo.gifFavorites(s)
                gifFavoritesNeedSignIn = false
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is ColibriException && e.needsPermission) gifFavoritesNeedSignIn = true
            } finally {
                favoritesLoading = false
            }
        }
    }

    /** A picture, video or GIF opened full screen: the message's media and which. */
    var viewer by mutableStateOf<Pair<List<com.mediaviewer.model.CommentMedia>, Int>?>(null)

    /** Typing in the GIF search: asks once the typing pauses. */
    fun searchGifs(query: String, debounce: Boolean = true) {
        gifQuery = query
        gifSearch?.cancel()
        gifSearch = scope.launch(ioDispatcher) {
            if (debounce) delay(350)
            gifs = null; gifsFailed = false
            try {
                gifs = authed { t, d -> repo.gifs(t, d, query.ifBlank { null }) }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                gifsFailed = true
            }
        }
    }

    // (Compared by what the GIF is, not its link: an uploaded GIF's link is
    // signed afresh on every read, so the same GIF never had the same link
    // twice and its star went out.)
    fun isFavorite(gif: com.mediaviewer.repository.ColibriGif): Boolean {
        val id = com.mediaviewer.repository.gifIdentity(gif.url)
        return gifFavorites.orEmpty().any { com.mediaviewer.repository.gifIdentity(it.url) == id }
    }

    /**
     * A working link for [url]: an uploaded GIF's signed link runs out after
     * a few hours, so one from a message on screen (signed just now) is used
     * when there is one.
     */
    fun freshLink(url: String): String {
        val key = com.mediaviewer.repository.colibriBlobKey(url) ?: return url
        for (m in messages) {
            m.attachments.firstOrNull { com.mediaviewer.repository.colibriBlobKey(it.url) == key }?.let { return it.url }
            m.embeds.forEach { e -> e.media.firstOrNull { com.mediaviewer.repository.colibriBlobKey(it.url) == key }?.let { return it.url } }
        }
        return url
    }

    /** Stars or unstars [gif] (added at the end, as Colibri does); saved
     *  once the taps settle. */
    fun toggleFavorite(gif: com.mediaviewer.repository.ColibriGif) {
        val current = gifFavorites ?: return
        val id = com.mediaviewer.repository.gifIdentity(gif.url)
        gifFavorites = if (current.any { com.mediaviewer.repository.gifIdentity(it.url) == id })
            current.filterNot { com.mediaviewer.repository.gifIdentity(it.url) == id } else current + gif
        favoritesSave?.cancel()
        favoritesSave = scope.launch(ioDispatcher) {
            delay(800)
            val list = gifFavorites ?: return@launch
            try {
                val s = settings ?: authed { t, d -> repo.settings(t, d) }.also { settings = it }
                settings = authed { t, d -> repo.saveGifFavorites(t, d, s, list) }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is ColibriException && e.needsPermission) gifFavoritesNeedSignIn = true
                else withContext(kotlinx.coroutines.Dispatchers.Main) { com.mediaviewer.ui.compat.showPlatformToast("Couldn't save") }
            }
        }
    }

    /** Sends [gif] the way Colibri does: its link as the message, which
     *  Colibri (and Communities) show as the GIF itself. */
    fun sendGif(picked: com.mediaviewer.repository.ColibriGif) {
        // The GIF's file itself, so it shows as the GIF here and in Colibri
        // even before (or without) the server's link preview.
        val gif = picked.copy(url = freshLink(picked.fileLink))
        val c = channel ?: return
        if (sending) return
        val reply = replyTo
        sending = true
        scope.launch(ioDispatcher) {
            try {
                val me = did()
                val facets = listOf(mapOf<String, Any?>(
                    "index" to mapOf("byteStart" to 0, "byteEnd" to gif.url.encodeToByteArray().size),
                    "features" to listOf(mapOf("\$type" to "social.colibri.beta.richtext.facet#link", "uri" to gif.url))
                ))
                ensureAccount()
                val rkey = authed { t, d -> repo.sendMessage(t, d, c.space, gif.url, facets, reply) }
                val echo = ColibriMessage(
                    rkey = rkey, uri = "", pending = true,
                    author = messages.firstOrNull { it.author.did == me && !it.pending }?.author
                        ?: com.mediaviewer.repository.ColibriAuthor(me, "", "", null),
                    text = gif.url, facets = emptyList(),
                    createdAt = com.mediaviewer.platform.nowIsoString(), edited = false, replyTo = reply,
                    embeds = listOf(com.mediaviewer.repository.ColibriEmbed(
                        gif.url, gif.url, gif.width, gif.height, null,
                        media = listOf(com.mediaviewer.repository.ColibriEmbedMedia("image", gif.url, null, gif.width, gif.height, null, "image/gif"))
                    ))
                )
                if (channel?.space == c.space) messages = listOf(echo) + messages
                replyTo = null
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is ColibriException && e.needsPermission) needsSignIn = true
                else withContext(kotlinx.coroutines.Dispatchers.Main) { com.mediaviewer.ui.compat.showPlatformToast("Couldn't send that message") }
            } finally {
                sending = false
            }
        }
    }

    /**
     * Saves [text] as the new wording of the message being [editing]. Custom
     * emoji it already had (":alias:" with their facet) keep their facets;
     * new ones from the emoji menu are added the way [send] adds them.
     */
    fun saveEdit(text: String, store: EmojiStore, onSaved: () -> Unit) {
        val c = channel ?: return
        val m = editing ?: return
        if (text.isBlank() || sending) return
        if (text.trim() == m.text) { editing = null; onSaved(); return }
        sending = true
        scope.launch(ioDispatcher) {
            try {
                val me = did()
                val prepared = EmojiCloud.prepareMessage(store, me, text.trim())
                val facets = colibriFacets(prepared, me) + keptFacets(m, prepared.text)
                val ok = authed { t, d -> repo.editMessage(t, d, c.space, m, prepared.text, facets) }
                if (!ok) throw IllegalStateException("can't keep attachments")
                messages = messages.map {
                    if (it.rkey == m.rkey && it.author.did == m.author.did)
                        it.copy(text = prepared.text, edited = true, facets = facets.map { f -> com.mediaviewer.json.anyToKxJson(f) })
                    else it
                }
                editing = null
                withContext(kotlinx.coroutines.Dispatchers.Main) { onSaved() }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is ColibriException && e.needsPermission) needsSignIn = true
                else withContext(kotlinx.coroutines.Dispatchers.Main) { com.mediaviewer.ui.compat.showPlatformToast("Couldn't edit that message") }
            } finally {
                sending = false
            }
        }
    }

    /** Colibri's custom-emoji facets for the emoji [prepared] turned into ":alias:". */
    private fun colibriFacets(prepared: EmojiCloud.Prepared, me: String): List<Map<String, Any?>> =
        prepared.facets.mapIndexedNotNull { i, f ->
            val key = prepared.mojiKeys.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            mapOf(
                "\$type" to "social.colibri.beta.richtext.facet",
                "index" to f["index"],
                "features" to listOf(mapOf(
                    "\$type" to Colibri.CUSTOM_EMOJI,
                    "uri" to "at://$me/${EmojiCloud.MOJI_COLLECTION}/$key"
                ))
            )
        }

    /** [m]'s custom-emoji facets, moved to where their ":alias:" now sits
     *  in [text] (in order; one no longer there is dropped). */
    private fun keptFacets(m: ColibriMessage, text: String): List<Map<String, Any?>> {
        val oldBytes = m.text.encodeToByteArray()
        val newBytes = text.encodeToByteArray()
        var from = 0
        return m.facets.mapNotNull { f ->
            val o = f as? JsonObject ?: return@mapNotNull null
            val emoji = (o["features"] as? JsonArray)?.any {
                ((it as? JsonObject)?.get("\$type") as? JsonPrimitive)?.content == Colibri.CUSTOM_EMOJI
            } ?: false
            if (!emoji) return@mapNotNull null
            val index = o["index"] as? JsonObject ?: return@mapNotNull null
            val start = (index["byteStart"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            val end = (index["byteEnd"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            if (start < 0 || end > oldBytes.size || start >= end) return@mapNotNull null
            val token = oldBytes.copyOfRange(start, end)
            val at = indexOf(newBytes, token, from).takeIf { it >= 0 } ?: return@mapNotNull null
            from = at + token.size
            @Suppress("UNCHECKED_CAST")
            val whole = com.mediaviewer.json.kxJsonToAny(o) as Map<String, Any?>
            whole + ("index" to mapOf("byteStart" to at, "byteEnd" to at + token.size))
        }
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return -1
        for (i in from..(hay.size - needle.size)) {
            var j = 0
            while (j < needle.size && hay[i + j] == needle[j]) j++
            if (j == needle.size) return i
        }
        return -1
    }

    /** Deletes your own message [m] (gone from the list straight away). */
    fun delete(m: ColibriMessage) {
        val c = channel ?: return
        val before = messages
        messages = messages.filterNot { it.rkey == m.rkey && it.author.did == m.author.did }
        if (replyTo?.rkey == m.rkey) replyTo = null
        if (editing?.rkey == m.rkey) editing = null
        scope.launch(ioDispatcher) {
            try {
                authed { t, d -> repo.deleteMessage(t, d, c.space, m.rkey) }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (channel?.space == c.space) messages = before
                if (e is ColibriException && e.needsPermission) needsSignIn = true
                else withContext(kotlinx.coroutines.Dispatchers.Main) { com.mediaviewer.ui.compat.showPlatformToast("Couldn't delete that message") }
            }
        }
    }

    /** Adds your [emoji] reaction to [m], or takes it back if it's there. */
    fun toggleReaction(m: ColibriMessage, emoji: String, emojiUri: String? = null) {
        val c = channel ?: return
        if (m.pending) return
        val had = m.reactions.any { it.emoji == emoji && it.mine }
        val key = c.space + "\n" + m.author.did + "/" + m.rkey + "\n" + emoji
        fun withReaction(add: Boolean) {
            messages = messages.map { x ->
                if (x.rkey != m.rkey || x.author.did != m.author.did) return@map x
                val rest = x.reactions.filterNot { it.emoji == emoji }
                val cur = x.reactions.firstOrNull { it.emoji == emoji }
                val count = (cur?.count ?: 0) + if (add) 1 else -1
                val next = if (count > 0) (cur ?: com.mediaviewer.repository.ColibriReaction(emoji, 0, false, emojiUri)).copy(count = count, mine = add) else null
                // (Stays where it was in the row; a new one goes last.)
                x.copy(reactions = if (cur != null) x.reactions.mapNotNull { if (it.emoji == emoji) next else it } else rest + listOfNotNull(next))
            }
        }
        withReaction(!had)
        scope.launch(ioDispatcher) {
            try {
                if (had) {
                    val ok = authed { t, d -> repo.removeReaction(t, d, c.space, m, emoji, reactionKeys[key]) }
                    if (!ok) throw IllegalStateException("reaction not found")
                    reactionKeys.remove(key)
                } else {
                    reactionKeys[key] = authed { t, d -> repo.addReaction(t, d, c.space, m, emoji, emojiUri) }
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (channel?.space == c.space) withReaction(had)
                if (e is ColibriException && e.needsPermission) needsSignIn = true
                else withContext(kotlinx.coroutines.Dispatchers.Main) { com.mediaviewer.ui.compat.showPlatformToast("Couldn't change that reaction") }
            }
        }
    }

    /** Reacts to [m] with one of your own custom emoji (or takes it back):
     *  its ":alias:", naming its Bluemoji record so everyone sees it. */
    fun toggleCustomReaction(m: ColibriMessage, store: EmojiStore, entry: com.mediaviewer.util.EmojiEntry) {
        if (channel == null || m.pending) return
        scope.launch(ioDispatcher) {
            val me = did()
            val (code, uri) = EmojiCloud.reactionFor(store, me, entry)
            // (The message as it is now: another reaction may have landed meanwhile.)
            val now = messages.firstOrNull { it.rkey == m.rkey && it.author.did == m.author.did } ?: m
            withContext(kotlinx.coroutines.Dispatchers.Main) { toggleReaction(now, code, uri) }
            // Your own library, read again if it doesn't have this one yet,
            // so the reaction shows its picture rather than its name.
            val ref = uri?.let { mojiRef(it) } ?: return@launch
            if (EmojiCloud.cachedLibraryOf(ref.first)?.any { it.rkey == ref.second } != true) {
                runCatching { EmojiCloud.libraryOf(ref.first, fresh = true) }
                emojiVersion++
            }
        }
    }

    /**
     * Joins the space behind an invite link (from the + in the rail, or the
     * welcome popup). Null when it worked, otherwise what went wrong.
     */
    suspend fun joinInvite(link: String): String? {
        val (spaceHint, code) = Colibri.parseInvite(link) ?: return "That isn't an invite link"
        joining = true
        return try {
            ensureAccount()
            val invite = authed { t, d -> repo.getInvite(t, d, code, spaceHint) }
            if (!invite.active) return "That invite link has expired"
            val status = authed { t, d -> repo.join(t, d, invite.space.did, code) }
            selectedSpace = invite.space.did
            channels = emptyList()
            if (open) reload()
            if (status == "pending") "Your request to join was sent" else null
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            when {
                e is ColibriException && e.needsPermission -> { needsSignIn = true; "Allow Communities first" }
                e is ColibriException && e.error == "InvitationNotFound" -> "That invite link isn't valid"
                e is ColibriException && e.error == "Banned" -> "You can't join this space"
                else -> "Couldn't join that space"
            }
        } finally {
            joining = false
        }
    }

    /**
     * Joins Stellar Space Station (the welcome popup, or the one-time prompt).
     * Before this sign-in has Colibri's permission, the yes is remembered
     * and carried out once Communities is allowed; [openIfNeeded] then
     * opens Communities, where that's one tap.
     */
    suspend fun joinRaccoonArmy(openIfNeeded: Boolean) {
        val me = did()
        // (Already in it, from any app: nothing to do.)
        if (inRaccoonArmy() == true) { com.mediaviewer.util.Onboarding.setArmyJoinPending(me, false); return }
        com.mediaviewer.util.Onboarding.setArmyJoinPending(me, true)
        val problem = joinInvite(com.mediaviewer.util.StellarOfficial.RACCOON_ARMY_INVITE)
        when {
            problem == null || problem == "Your request to join was sent" ->
                com.mediaviewer.util.Onboarding.setArmyJoinPending(me, false)
            needsSignIn && openIfNeeded -> withContext(kotlinx.coroutines.Dispatchers.Main) { openPage() }
        }
    }

    fun joinFromField(link: String, onDone: (String?) -> Unit) {
        scope.launch(ioDispatcher) {
            val result = joinInvite(link)
            withContext(kotlinx.coroutines.Dispatchers.Main) { onDone(result) }
        }
    }

    // ── Custom emoji in messages ──

    private val emojiAsked = HashSet<String>()

    /** Reads the emoji library of everyone whose emoji appear in [list]
     *  (once a session each), then redraws. */
    private fun loadEmoji(list: List<ColibriMessage>) {
        val owners = newEmojiOwners(list)
        if (owners.isEmpty()) return
        scope.launch(ioDispatcher) { readLibraries(owners) }
    }

    /** Whose emoji in [list] haven't been asked for yet (marked asked). */
    private fun newEmojiOwners(list: List<ColibriMessage>): List<String> =
        list.flatMap { m ->
            (m.facets + m.replyTo?.facets.orEmpty()).mapNotNull { emojiRef(it)?.first } +
                m.reactions.flatMap { reactionEmojiOwners(it) }
        }
            .distinct()
            .filter { com.mediaviewer.platform.synchronizedCompat(emojiAsked) { emojiAsked.add(it) } }

    /** Reads [owners]' libraries all at once (not one after another), then redraws. */
    private suspend fun readLibraries(owners: List<String>) {
        kotlinx.coroutines.coroutineScope {
            owners.map { o -> async { runCatching { EmojiCloud.libraryOf(o) } } }.forEach { it.await() }
        }
        emojiVersion++
    }

    /** Before messages first show: their emoji's libraries, so they come in
     *  with their pictures rather than their names. (Capped, so a slow
     *  library never holds the messages back for long.) */
    private suspend fun preloadEmoji(list: List<ColibriMessage>) {
        val owners = newEmojiOwners(list)
        if (owners.isEmpty()) return
        val done = kotlinx.coroutines.withTimeoutOrNull(2_500) { readLibraries(owners) }
        if (done == null) scope.launch(ioDispatcher) { readLibraries(owners) }
    }

    /** A custom emoji reaction's ":name:" (without the colons); null for a
     *  plain emoji. */
    private fun shortcodeOf(emoji: String): String? =
        emoji.takeIf { it.length > 2 && it.startsWith(':') && it.endsWith(':') }
            ?.substring(1, emoji.length - 1)?.takeIf { n -> n.none { it == ':' || it.isWhitespace() } }

    /** (owner, record key) of a Bluemoji record's at:// URI; null for anything else. */
    private fun mojiRef(uri: String): Pair<String, String>? {
        val parts = uri.removePrefix("at://").split('/')
        if (parts.size != 3 || parts[1] != EmojiCloud.MOJI_COLLECTION) return null
        return parts[0] to parts[2]
    }

    /** Whose libraries could hold a reaction's custom emoji: its record's
     *  owner, or (when the reaction doesn't name one) the people who used it. */
    private fun reactionEmojiOwners(r: com.mediaviewer.repository.ColibriReaction): List<String> {
        if (shortcodeOf(r.emoji) == null) return emptyList()
        r.emojiUri?.let { u -> mojiRef(u)?.let { return listOf(it.first) } }
        return r.reactors.take(5)
    }

    /** A reaction's custom emoji picture as (owner, emoji), from the libraries
     *  already read; null for a plain emoji or one not found (yet). */
    fun reactionEmoji(r: com.mediaviewer.repository.ColibriReaction): Pair<String, EmojiCloud.RemoteEmoji>? {
        val name = shortcodeOf(r.emoji) ?: return null
        r.emojiUri?.let { u ->
            val (owner, key) = mojiRef(u) ?: return null
            val e = EmojiCloud.cachedLibraryOf(owner)?.firstOrNull { it.rkey == key } ?: return null
            return owner to e
        }
        // (No record named: the first of its users' emoji by that name.)
        val alias = EmojiCloud.aliasOf(name)
        for (owner in r.reactors.take(5)) {
            val e = EmojiCloud.cachedLibraryOf(owner)?.firstOrNull { it.name == name || it.rkey == alias || EmojiCloud.aliasOf(it.name) == alias }
            if (e != null) return owner to e
        }
        return null
    }

    /** (owner, record key) of a Colibri custom-emoji facet pointing at a
     *  Bluemoji record; null for anything else. */
    private fun emojiRef(facet: JsonElement): Pair<String, String>? {
        val features = (facet as? JsonObject)?.get("features") as? JsonArray ?: return null
        val f = features.firstOrNull { ((it as? JsonObject)?.get("\$type") as? JsonPrimitive)?.content == Colibri.CUSTOM_EMOJI } as? JsonObject
            ?: return null
        val uri = (f["uri"] as? JsonPrimitive)?.content ?: return null
        val parts = uri.removePrefix("at://").split('/')
        if (parts.size != 3 || parts[1] != EmojiCloud.MOJI_COLLECTION) return null
        return parts[0] to parts[2]
    }

    /**
     * [m]'s facets as Stellar draws them: each Colibri custom emoji whose
     * picture is known becomes Stellar's own emoji facet (see
     * [EmojiCloud.emojiSpans]); the rest are left out, so they read as
     * their ":name:" text.
     */
    suspend fun displayFacets(m: ColibriMessage): List<JsonElement> = withContext(ioDispatcher) {
        if (m.pending) return@withContext m.facets
        m.facets.mapNotNull { emojiRef(it)?.first }.distinct().forEach { EmojiCloud.libraryOf(it) }
        displayFacetsNow(m)
    }

    /** [displayFacets] from the emoji libraries already read, at once (so
     *  a message whose emoji are known never shows their names first). */
    fun displayFacetsNow(m: ColibriMessage): List<JsonElement> {
        if (m.pending) return m.facets
        return m.facets.mapNotNull { f ->
            val (owner, key) = emojiRef(f) ?: return@mapNotNull null
            val lib = EmojiCloud.cachedLibraryOf(owner) ?: return@mapNotNull null
            val e = lib.firstOrNull { it.rkey == key } ?: return@mapNotNull null
            val index = (f as JsonObject)["index"] as? JsonObject ?: return@mapNotNull null
            buildJsonObject {
                put("index", buildJsonObject {
                    put("byteStart", (index["byteStart"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null)
                    put("byteEnd", (index["byteEnd"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null)
                })
                put("features", buildJsonArray {
                    add(buildJsonObject {
                        put("\$type", EmojiCloud.FACET_TYPE)
                        put("did", owner); put("cid", e.cid); put("name", e.name)
                        put("animated", if (e.animated) "true" else "false")
                    })
                })
            }
        }
    }
}
