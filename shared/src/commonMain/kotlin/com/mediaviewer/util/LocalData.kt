package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.json.StellarJson
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.randomUuidString
import com.mediaviewer.platform.sharedPreferences
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Who is signed in, whether they're a Stellar Supporter, and how to send
 * someone who isn't to Settings → Support Stellar. Readable anywhere as
 * Compose state, so supporter-only buttons don't need plumbing.
 */
object Supporter {
    /** The signed-in account (kept current by AppRoot). */
    var selfDid by mutableStateOf("")

    /** True when supporter features are unlocked: for everyone while
     *  [FeatureFlags.ALL_FEATURES_FREE] is on, otherwise only while the
     *  signed-in account is on the Stellar Supporters list. (The profile
     *  badge reads [StellarSupporters.isSupporter] directly.) */
    val active: Boolean get() = FeatureFlags.ALL_FEATURES_FREE || StellarSupporters.isSupporter(selfDid)

    /** Set by AppRoot: closes whatever is open and shows the support page. */
    var openPageHook: (() -> Unit)? = null

    fun openPage() {
        val hook = openPageHook
        if (hook != null) hook() else UiToggles.supportPageRequest++
    }

    /** Runs [action] for supporters; everyone else lands on the support page. */
    inline fun gate(action: () -> Unit) {
        if (active) action() else openPage()
    }
}

// ── Models (all on-device only) ──────────────────────────────────────────

@Serializable
data class DraftThreadPost(
    val text: String = "", val images: List<String> = emptyList(), val video: String? = null,
    val videoThumb: String? = null, val videoAlt: String = ""
)

/** A saved, unposted post: everything the composer needs to rebuild it. */
@Serializable
data class PostDraftEntry(
    val id: String = "",
    val savedAt: Long = 0L,
    /** SINGLE, THREAD, TEXTSHOT, VIDEO or POLL. */
    val mode: String = "SINGLE",
    val posts: List<DraftThreadPost> = emptyList(),
    val textshotPostText: String = "",
    val videoTitle: String = "",
    val videoDescription: String = "",
    val videoUri: String? = null,
    val videoThumbUri: String? = null,
    val adultLabel: String? = null,
    val graphicMedia: Boolean = false,
    val pollOptions: List<String> = emptyList()
) {
    val preview: String get() = when (mode) {
        "VIDEO" -> videoTitle.ifBlank { videoDescription }.ifBlank { "Video" }
        "POLL" -> posts.firstOrNull()?.text?.ifBlank { null } ?: "Poll"
        else -> posts.firstOrNull { it.text.isNotBlank() }?.text ?: when {
            posts.any { it.images.isNotEmpty() } -> "Media post"
            else -> "Empty draft"
        }
    }
    val label: String get() = when (mode) {
        "VIDEO" -> "Video"
        "THREAD" -> "Thread"
        "TEXTSHOT" -> "Textshot"
        "POLL" -> "Poll"
        else -> if (posts.any { it.images.isNotEmpty() }) "Media Post" else "Text Post"
    }
    val firstImage: String? get() = posts.firstNotNullOfOrNull { it.images.firstOrNull() } ?: videoThumbUri
}

/** One calculation the Calculator kept: what was typed and what it came to. */
@Serializable
data class CalcEntry(val id: String = "", val expression: String = "", val result: String = "", val at: Long = 0L)

@Serializable
data class BookmarkFolder(
    val id: String = "",
    val name: String = "",
    /** Its first post's picture (v2 shows it). One picked by hand, from when
     *  that could be done, is a local file and isn't shown anymore. */
    val cover: String? = null,
    /** at:// URIs of the saved posts in it, newest first. */
    val posts: List<String> = emptyList(),
    val createdAt: Long = 0L,
    /** When a post was last added to it. */
    val updatedAt: Long = 0L,
    /** From when a folder could be public: its old public copy may still be
     *  on your PDS (see PublicFolders, which takes that down). */
    val public: Boolean = false,
    val autoCover: String? = null
) {
    val picture: String? get() = cover?.takeIf { it.startsWith("http") } ?: autoCover
}

@Serializable
data class LocalFeedSource(
    /** "list", "account", "hashtag", "tag" (a tag from the shared tag
     *  database), "folder" (one of your bookmark folders) or "publicFolder"
     *  (anyone's public folder), "e621" (a search there, see LEXICON.md) or
     *  "search" (tags and people together, see FeedQuery). */
    val kind: String = "",
    /** A list's at:// URI, an account's DID, a hashtag (no #), a tag, a
     *  folder's id, or a public folder's "did/id". */
    val value: String = "",
    val label: String = ""
)

/** A [LocalFeed]'s style when it's a Profile Stack. */
const val PROFILES = "profiles"

/**
 * A feed built with the Feed Builder: a mix of sources, what kinds of posts
 * it shows, their order, and how it's laid out as a Hub (or profile Home)
 * row. Hub feeds live in this device's encrypted data; a profile's Home
 * tab feeds are public records (see ProfileHome).
 */
@Serializable
data class LocalFeed(
    val id: String = "",
    val name: String = "",
    val sources: List<LocalFeedSource> = emptyList(),
    val textPosts: Boolean = true,
    val images: Boolean = true,
    val horizontalVideos: Boolean = true,
    val verticalVideos: Boolean = true,
    val polls: Boolean = true,
    /** "recent", "oldest", "likes", "reposts" or "replies" (most first). */
    val sort: String = "recent",
    /** As a row: "natural" (each post its own shape), "square", "tiktok"
     *  (tall 9:16 cards), "youtube" (wide 16:9 cards with their words
     *  under them) or "avatars" (just the accounts' pictures, like Mutuals).
     *  Or [PROFILES], which isn't a row at all. */
    val style: String = "natural",
    /** How many rows deep it is (1 to 3). */
    val rows: Int = 1,
    /** Also the blogs (Leaflet) and reviews (Popfeed) of the accounts it
     *  reads from — rows of their own under its posts. */
    val blogs: Boolean = false,
    val reviews: Boolean = false,
    /** Also what the accounts it reads from (its accounts, and its lists'
     *  members) have reposted, in with its posts. */
    val reposts: Boolean = false,
    /** Also the quote posts its accounts made, shown as quotes (their
     *  words with the post they quote). */
    val quotes: Boolean = false,
    /** Also whoever it reads from that is live right now (Streamplace, or a
     *  Twitch/YouTube \"Live Now\" badge) — a row of livestream cards under
     *  its posts. Off unless asked for. */
    val livestreams: Boolean = false,
    /** Functionality → Hide When Empty: while it has nothing to show (no
     *  posts, blogs, reviews or livestreams), its row is left out of the
     *  Hub or profile Home tab altogether. Part of the feed's own spec, so
     *  it syncs with the rest of it and, on a Home tab, reaches everyone
     *  who views it. */
    val hideWhenEmpty: Boolean = false
) {
    val uri: String get() = LocalData.LOCAL_FEED_PREFIX + id

    /** v3: a Profile Stack, a stack of [people] and not of their posts. (To
     *  v2, and versions before it, it's a feed of what they post.) */
    val isProfiles: Boolean get() = style == PROFILES
    /** Who's on it (DIDs), in the order they were put in. */
    val people: List<String> get() = if (isProfiles) FeedQuery.people(sources) else emptyList()

    /** v3 has no [style] to pick: a feed of only tall videos is laid out for
     *  those, one of only wide videos for those, and any other like every
     *  grid (null). */
    val videoLayout: String? get() = when {
        textPosts || images || quotes || horizontalVideos == verticalVideos -> null
        verticalVideos -> "tiktok"
        else -> "youtube"
    }

    /** Any kind of post at all (a feed can be just blogs and reviews). */
    val showsPosts: Boolean get() = textPosts || images || horizontalVideos || verticalVideos || polls || reposts || quotes

    /** Whether [item] is one of the kinds of posts this feed shows. */
    fun keeps(item: com.mediaviewer.model.MediaItem): Boolean {
        val kindOn = when {
            item.isPoll -> polls
            item.isTextOnly -> textPosts
            item.isVideo -> if (item.isHorizontalVideo) horizontalVideos else verticalVideos
            else -> images
        }
        // (Quotes are only read in when asked for; off, those that come in
        // another way, a tag's or a folder's, keep following the kinds.)
        if (item.quoted != null && item.repostedAt == null && quotes) return true
        // A repost follows the kinds that are on too; with none of them on
        // (a feed of just Reposts) every kind of repost is kept.
        if (item.repostedAt != null) return reposts && (kindOn || !(textPosts || images || horizontalVideos || verticalVideos || polls))
        return kindOn
    }

    /** What an item's place in the order goes by: for a repost, when it
     *  was reposted; otherwise when it was posted. */
    private fun timeOf(item: com.mediaviewer.model.MediaItem): String = (item.repostedAt ?: item.createdAt).orEmpty()

    /** [items] in this feed's order. */
    fun sorted(items: List<com.mediaviewer.model.MediaItem>): List<com.mediaviewer.model.MediaItem> = when (sort) {
        "likes" -> items.sortedByDescending { it.likeCount }
        "reposts" -> items.sortedByDescending { it.repostCount }
        "replies" -> items.sortedByDescending { it.replyCount }
        "oldest" -> items.sortedBy { timeOf(it).ifBlank { "~" } }
        else -> items.sortedByDescending { timeOf(it) }
    }
}

/** A feed of your profile that's hidden: all of it is here, in your private
 *  data, and nothing of it on your public repo. [at]: its place on the page. */
@Serializable
data class HiddenStack(val id: String, val at: Int, val feed: LocalFeed)

@Serializable
data class DmStreak(
    /** Days in a row both people messaged. */
    val count: Int = 0,
    /** Raw run of days, even below 3. */
    val run: Int = 0,
    /** The last local day (days since 1970) both people messaged. */
    val lastDay: Long = 0L,
    val checkedAt: Long = 0L
)

@Serializable
data class CalendarEvent(
    val id: String = "",
    /** yyyymmdd, e.g. 20261002. */
    val day: Int = 0,
    /** Minutes after midnight, or -1 for all day. */
    val minute: Int = -1,
    val title: String = "",
    /** One of the calendar's built-in days (see [Holidays]), not one of yours. */
    val holiday: Boolean = false
)

/** "Today", "In 1 Day", "In 12 Days". */
fun CalendarEvent.countdownLabel(today: Int = CalendarMath.todayKey()): String {
    val diff = CalendarMath.daysFromCivil(day / 10000, day / 100 % 100, day % 100) -
        CalendarMath.daysFromCivil(today / 10000, today / 100 % 100, today % 100)
    return when {
        diff <= 0L -> "Today"
        diff == 1L -> "In 1 Day"
        else -> "In $diff Days"
    }
}

/** "Today", "Tomorrow" or "Oct 12" for a calendar day (yyyymmdd). */
fun CalendarEvent.dayLabel(today: Int = CalendarMath.todayKey()): String {
    val y = day / 10000
    val m = day / 100 % 100
    val d = day % 100
    val diff = CalendarMath.daysFromCivil(y, m, d) - CalendarMath.daysFromCivil(today / 10000, today / 100 % 100, today % 100)
    return when (diff) {
        0L -> "Today"
        1L -> "Tomorrow"
        else -> CalendarMath.monthNames[(m - 1).coerceIn(0, 11)].take(3) + " " + d + if (y != today / 10000) ", $y" else ""
    }
}

/** "All day" or "3:05 PM". */
fun CalendarEvent.timeLabel(): String {
    if (minute < 0) return "All day"
    val h = minute / 60
    val mm = minute % 60
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "$h12:${if (mm < 10) "0$mm" else mm} ${if (h < 12) "AM" else "PM"}"
}

@Serializable
data class NoteFolder(val id: String = "", val name: String = "")

@Serializable
data class NoteEntry(
    val id: String = "",
    val folderId: String? = null,
    val title: String = "",
    /** Markdown. Pictures are written as ![](uri) lines. */
    val body: String = "",
    val updatedAt: Long = 0L
)

/** One earlier version of an edited post. [imageBlobs]: its pictures
 *  (kept in the post record's history, so the PDS keeps them even after
 *  an edit removed them; older edits only have the count). [imageUrls]:
 *  the same pictures as addresses, for a version made on this device. */
@Serializable
data class PostEditVersion(
    val text: String = "", val at: String = "", val images: Int = 0,
    val imageBlobs: List<com.mediaviewer.model.BskyBlob> = emptyList(),
    val imageUrls: List<String> = emptyList()
) {
    /** The pictures to show for this version, for the post by [did]. */
    fun pictures(did: String): List<String> =
        imageUrls.ifEmpty {
            imageBlobs.mapNotNull { b -> b.ref.link.takeIf { it.isNotBlank() }?.let { "https://cdn.bsky.app/img/feed_thumbnail/plain/$did/$it@jpeg" } }
        }
}

/**
 * Everything Stellar keeps only on this device for the supporter features
 * (drafts, bookmark folders, profile notes, built feeds, DM streaks and
 * pins, calendar, notes, supporter settings). One SharedPreferences file,
 * "supporter_local", which Settings → Export App Data includes.
 */
object LocalData {
    const val PREFS = "supporter_local"
    const val LOCAL_FEED_PREFIX = "stellar-local://feed/"

    const val KEY_NOTIFY_DMS = "notify_dms"
    const val KEY_NOTIFY_INBOX = "notify_inbox"
    const val KEY_HOLIDAYS_MAJOR = "holidays_major"
    const val KEY_HOLIDAYS_MINOR = "holidays_minor"
    private const val KEY_SEARCH_ENGINE = "search_engine"
    private const val KEY_BATTERY_SAVER = "battery_saver"
    private const val KEY_BROWSER_LAST = "browser_last_url"

    private var prefs: SharedPreferences? = null
    private val json get() = StellarJson.default
    private var appContext: PlatformContext? = null
    private var widgetPrefs: SharedPreferences? = null

    /** The note last sent to the home-screen Note widget from inside the
     *  app ("" = none). Each widget can also choose its own note itself —
     *  see StellarWidgets (Android) and StellarWidgets.swift (iOS). */
    var widgetNoteId by mutableStateOf("")
        private set

    fun updateWidgetNote(id: String) {
        widgetNoteId = id
        widgetPrefs?.edit()?.putString("note_id", id)?.commit()
        notifyWidgets()
    }

    /** Events or notes changed: the home-screen widgets redraw. */
    private fun notifyWidgets() {
        val c = appContext ?: return
        runCatching { com.mediaviewer.platform.LocalPlatform.updateWidgets(c, null) }
    }

    private class Slot<T>(val key: String, val serializer: KSerializer<T>, val default: T, val accountScoped: Boolean = false) {
        /** An account slot's storage-key ending ("@<did>", or
         *  "@signed_out"): kept current by [setAccount] and [init]. */
        var suffix: String = ""
        fun storageKey(): String = if (accountScoped) key + suffix else key
        var value by mutableStateOf(default)
        fun load(p: SharedPreferences) {
            val raw = p.getString(storageKey(), null)
            value = raw?.let { runCatching { StellarJson.default.decodeFromString(serializer, it) }.getOrNull() } ?: default
        }
        fun save(p: SharedPreferences?, v: T) {
            value = v
            // commit(): written before anything else can happen, so a draft
            // or note is never lost to a crash right after saving.
            runCatching { p?.edit()?.putString(storageKey(), StellarJson.default.encodeToString(serializer, v))?.commit() }
        }
    }

    private val draftSlot = Slot("drafts", ListSerializer(PostDraftEntry.serializer()), emptyList(), accountScoped = true)
    private val folderSlot = Slot("bookmark_folders", ListSerializer(BookmarkFolder.serializer()), emptyList(), accountScoped = true)
    private val folderOrderSlot = Slot("bookmark_folder_order", ListSerializer(String.serializer()), emptyList(), accountScoped = true)
    private val noteSlot = Slot("profile_notes", MapSerializer(String.serializer(), String.serializer()), emptyMap(), accountScoped = true)
    private val feedSlot = Slot("local_feeds", ListSerializer(LocalFeed.serializer()), emptyList(), accountScoped = true)
    private val feedOrderSlot = Slot("home_feed_order", ListSerializer(String.serializer()), emptyList(), accountScoped = true)
    private val hiddenStackSlot = Slot("hidden_stacks", ListSerializer(HiddenStack.serializer()), emptyList(), accountScoped = true)
    private val postTagSlot = Slot("post_tag_categories", ListSerializer(PostTags.Category.serializer()), emptyList(), accountScoped = true)
    private val streakSlot = Slot("dm_streaks", MapSerializer(String.serializer(), DmStreak.serializer()), emptyMap(), accountScoped = true)
    private val pinSlot = Slot("dm_pins", ListSerializer(String.serializer()), emptyList(), accountScoped = true)
    private val effectSlot = Slot("dm_effects_played", ListSerializer(String.serializer()), emptyList())
    private val eventSlot = Slot("calendar_events", ListSerializer(CalendarEvent.serializer()), emptyList(), accountScoped = true)
    private val noteFolderSlot = Slot("note_folders", ListSerializer(NoteFolder.serializer()), emptyList(), accountScoped = true)
    private val notesSlot = Slot("notes", ListSerializer(NoteEntry.serializer()), emptyList(), accountScoped = true)
    private val pollVoteSlot = Slot("poll_votes", MapSerializer(String.serializer(), String.serializer()), emptyMap(), accountScoped = true)
    // ("tape", not "history": anything named history stays on its device,
    // and this one is meant to sync, encrypted, with the rest.)
    private val calcSlot = Slot("calculator_tape", ListSerializer(CalcEntry.serializer()), emptyList(), accountScoped = true)

    private const val KEY_ACTIVE_DID = "local_active_did"
    /** "owner<US>source;;owner<US>source…": which unassigned sets each
     *  account has already reclaimed (see resolveLegacyData). Kept on
     *  this device only — never synced (PrivateSyncSections' "local"
     *  rule leaves it out). */
    private const val KEY_RECLAIMED = "local_reclaimed_sources"

    /** The account the account slots currently belong to ("" until one
     *  is known, and while signed out — those read the "@signed_out"
     *  bucket, so they show nothing of anyone's). */
    private var accountDid: String = ""

    /** The slots holding one account's own things: drafts, bookmark
     *  folders, profile notes, local feeds, DM streaks and pins, calendar
     *  events, notes, poll votes, the calculator tape. (Played DM effects
     *  are this device's alone, like the settings below.) */
    private val accountSlots: List<Slot<*>>
        get() = listOf(
            draftSlot, folderSlot, folderOrderSlot, noteSlot, feedSlot, feedOrderSlot, hiddenStackSlot, postTagSlot, streakSlot, pinSlot,
            eventSlot, noteFolderSlot, notesSlot, pollVoteSlot, calcSlot
        )

    /** The account slots' shared-file names, as sync written before the
     *  slots were kept per account calls them (see PrivateSyncSections,
     *  which puts a vault's copies under the account's own keys). */
    val accountSlotKeys: Set<String> get() = accountSlots.map { it.key }.toSet()

    /** The signed-in account changed (or became known): show ITS stored
     *  things. They're kept per account on this device — each account's
     *  copies live under its own keys — so one account's drafts, folders
     *  and the rest never show while another is signed in. (The encrypted
     *  vault used to be the only thing keeping them apart, and only once
     *  it had run: an account that hadn't set sync up, or hadn't unlocked
     *  it on this device, simply inherited whatever the last account had
     *  left stored here.)
     *
     *  Data written before they were kept apart sits under the old
     *  shared keys and is deliberately NOT assigned here: it doesn't
     *  record whose it is, so signing in proves nothing. An earlier
     *  version of this claimed it for whoever signed in first after the
     *  update — a guess, and it handed one account's folders, drafts
     *  and notes to another. [resolveLegacyData] settles whose it is,
     *  by proof, and runs when a session starts. */
    fun setAccount(did: String) {
        val p = prefs ?: return
        if (did == accountDid) return
        accountDid = did
        p.edit().putString(KEY_ACTIVE_DID, did).commit()
        val suffix = "@" + did.ifBlank { "signed_out" }
        for (slot in accountSlots) slot.suffix = suffix
        for (slot in accountSlots) slot.load(p)
    }

    /** The entry ids in a stored slot value: the "id" of each object in
     *  a list of entries (folders, drafts, notes and the like — each a
     *  random UUID the account's data was created with). Nothing weaker
     *  counts: no map keys, no names, no post links, which different
     *  accounts can share. One of these ids found in two copies means
     *  they're the same account's data — proof, not resemblance. */
    private fun entryIds(raw: String?): Set<String> {
        raw ?: return emptySet()
        val root = runCatching { StellarJson.default.parseToJsonElement(raw) }.getOrNull() ?: return emptySet()
        if (root !is JsonArray) return emptySet()
        val out = HashSet<String>()
        for (e in root) {
            val id = ((e as? JsonObject)?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (!id.isNullOrBlank()) out += id
        }
        return out
    }

    /** [candidate] merged into [own], own's entries winning: for lists,
     *  own's entries plus candidate's whose ids own doesn't have; for
     *  maps, candidate's entries under own's. Anything else keeps own. */
    private fun mergedJson(own: String?, candidate: String?): String? {
        if (candidate == null) return own
        if (own == null) return candidate
        val o = runCatching { StellarJson.default.parseToJsonElement(own) }.getOrNull() ?: return own
        val c = runCatching { StellarJson.default.parseToJsonElement(candidate) }.getOrNull() ?: return own
        fun identity(e: JsonElement): String =
            ((e as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull ?: e.toString()
        return when {
            o is JsonArray && c is JsonArray -> {
                val seen = o.mapTo(HashSet()) { identity(it) }
                JsonArray(o + c.filter { identity(it) !in seen }).toString()
            }
            o is JsonObject && c is JsonObject -> JsonObject(c + o).toString()
            else -> own
        }
    }

    /** The ownership check's latest word, shown in Settings → Data and
     *  Privacy: what [resolveLegacyData] found on this device and what
     *  it did — so a set that didn't move says why, in plain sight,
     *  instead of failing silently. Null until it has run this
     *  session. */
    var legacyReport by mutableStateOf<String?>(null)
        private set

    /** The session-start wiring couldn't even run the check: it says
     *  so, with the error, in the same place. */
    fun legacyCheckFailed(error: String) {
        legacyReport = "Ownership check couldn't run: $error"
    }

    /** Settles whose an unassigned set of the account slots is — the
     *  old shared set, or (from the first per-account version, which
     *  assigned by sign-in order) a set sitting under the wrong
     *  account's keys — and gives it to [did].
     *
     *  A set is [did]'s when the evidence — entry ids out of the
     *  account's OWN records, [evidenceBySource] naming where each
     *  batch came from: its public folders as published on its PDS —
     *  shares even one id with it. (A synced vault copy is NOT
     *  evidence: a vault written during a mix-up can itself hold
     *  another account's data, so trusting it lets two accounts keep
     *  "proving" the same set is theirs and drag it back and forth
     *  between them on every switch.) Or when the set is the shared
     *  one and [soleAccount] says this device has only ever had the
     *  one account, so there's nobody else it could belong to.
     *  Anything else stays where it is, unread by anyone: an unproven
     *  set is never handed over on a guess, and a proven owner's set
     *  moves even out from under another account's keys, which
     *  repairs a wrong assignment. Each source is reclaimed by an
     *  account at most once (see KEY_RECLAIMED): a set that turns up
     *  under another account's keys again afterwards — written back
     *  there by that account's own sync, from its own vault — is
     *  that account's to keep or delete, and is never dragged back.
     *
     *  Moved sets merge into what's already under [did]'s keys (its
     *  own entries win, nothing is overwritten) and the source keys
     *  are removed. Returns true when a set moved. */
    fun resolveLegacyData(did: String, evidenceBySource: Map<String, Set<String>>, soleAccount: Boolean): Boolean {
        val evidenceIds = evidenceBySource.values.fold(HashSet<String>()) { acc, ids -> acc += ids; acc }
        val evidenceNote = evidenceBySource.entries.joinToString(", ") { "${it.value.size} from ${it.key}" }
        val p = prefs ?: run {
            legacyReport = "Ownership check couldn't run: this device's storage isn't ready"
            return false
        }
        if (did.isBlank()) return false
        val ownSuffix = "@$did"
        // (Everywhere a set can be sitting: the shared keys themselves,
        // and under other accounts' keys — found by the key names
        // actually present in the file.)
        val sources = LinkedHashSet<String>()
        sources += ""
        for (k in p.getAll().keys) {
            val at = k.lastIndexOf('@')
            if (at <= 0) continue
            if (accountSlots.none { it.key == k.substring(0, at) }) continue
            val sfx = k.substring(at)
            if (sfx != ownSuffix && sfx != "@signed_out") sources += sfx
        }
        fun samples(ids: Set<String>) = ids.take(3).joinToString(", ") { it.take(8) }
        // (Sources this account has already reclaimed once: never again —
        // see the note above.)
        val reclaimed = p.getString(KEY_RECLAIMED, null).orEmpty().split(";;")
            .mapNotNull { e -> e.split('\u001F').takeIf { it.size == 2 } }
            .filter { it[0] == did }.map { it[1] }.toSet()
        val findings = ArrayList<String>()
        var moved = false
        for (source in sources) {
            if (source in reclaimed) continue
            val candidateIds = HashSet<String>()
            for (slot in accountSlots) candidateIds += entryIds(p.getString(slot.key + source, null))
            if (candidateIds.isEmpty()) continue
            val matched = candidateIds.intersect(evidenceIds)
            val where = if (source.isEmpty()) "the old shared set" else "a set under another account's keys"
            val proven = matched.isNotEmpty()
            if (!proven && !(soleAccount && source.isEmpty())) {
                findings += "$where holds ${candidateIds.size} entries (${samples(candidateIds)}); " +
                    "this account's own records hold ${evidenceIds.size} ids ($evidenceNote); none matched, so it stayed put"
                continue
            }
            val edit = p.edit()
            for (slot in accountSlots) {
                val from = slot.key + source
                val raw = p.getString(from, null) ?: continue
                mergedJson(p.getString(slot.key + ownSuffix, null), raw)?.let { edit.putString(slot.key + ownSuffix, it) }
                edit.remove(from)
            }
            // (This source, reclaimed by this account: remembered on
            // this device, so it's never reclaimed a second time.)
            val prior = p.getString(KEY_RECLAIMED, null).orEmpty()
            edit.putString(KEY_RECLAIMED, (if (prior.isEmpty()) "" else "$prior;;") + did + "\u001F" + source)
            edit.commit()
            moved = true
            findings += if (proven) "$where: ${matched.size} of its entries match this account's own records — moved to this account"
                else "$where moved to this account (it's the only account on this device)"
        }
        legacyReport = if (findings.isEmpty()) "Ownership check ran: no unassigned folders, drafts or notes found on this device"
            else "Ownership check ran. " + findings.joinToString(". ")
        if (moved && did == accountDid) for (slot in accountSlots) slot.load(p)
        return moved
    }

    /** Supporter Settings → Notifications (Android). */
    var notifyDms by mutableStateOf(false)
    /** The calendar's built-in days (Supporter Settings). */
    var majorHolidays by mutableStateOf(true)
    var minorHolidays by mutableStateOf(true)
        private set
    var notifyInbox by mutableStateOf(false)
        private set

    /** Supporter Settings → Web Browser → Search Engine. */
    var searchEngine by mutableStateOf(SearchEngine.DUCKDUCKGO)
        private set

    /** Settings → Dev Tools → Battery Saver. */
    var batterySaver by mutableStateOf(false)
        private set

    val batterySaverActive: Boolean get() = batterySaver

    enum class SearchEngine(val label: String, val home: String, private val query: String) {
        DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/", "https://duckduckgo.com/?q="),
        GOOGLE("Google", "https://www.google.com/", "https://www.google.com/search?q="),
        BING("Bing", "https://www.bing.com/", "https://www.bing.com/search?q="),
        BRAVE("Brave", "https://search.brave.com/", "https://search.brave.com/search?q="),
        STARTPAGE("Startpage", "https://www.startpage.com/", "https://www.startpage.com/sp/search?query="),
        ECOSIA("Ecosia", "https://www.ecosia.org/", "https://www.ecosia.org/search?q=");

        /** What the address bar opens for [input]: the address itself when
         *  it looks like one, otherwise a search for it. */
        fun urlFor(input: String): String {
            val t = input.trim()
            if (t.isEmpty()) return home
            if (t.startsWith("http://") || t.startsWith("https://")) return t
            val looksLikeHost = !t.contains(' ') && t.contains('.') && !t.endsWith(".")
            return if (looksLikeHost) "https://$t" else query + com.mediaviewer.platform.urlEncode(t)
        }
    }

    /** Reads everything again from storage. For the one time the saved
     *  file changes underneath the app while it's running: a backup being
     *  imported on iOS, which rebuilds the app in place instead of
     *  restarting it like Android does. */
    fun reload(context: PlatformContext) {
        prefs = null
        init(context)
    }

    fun init(context: PlatformContext) {
        if (prefs != null) return
        val p = context.sharedPreferences(PREFS)
        prefs = p
        appContext = context
        widgetPrefs = context.sharedPreferences("stellar_widgets").also { widgetNoteId = it.getString("note_id", null) ?: "" }
        // (Whose the account slots are, remembered from when the account
        // was last set, so they load as that account's from the start —
        // see setAccount.)
        accountDid = p.getString(KEY_ACTIVE_DID, null) ?: ""
        val suffix = "@" + accountDid.ifBlank { "signed_out" }
        for (slot in accountSlots) slot.suffix = suffix
        listOf(
            draftSlot, folderSlot, folderOrderSlot, noteSlot, feedSlot, feedOrderSlot, hiddenStackSlot, postTagSlot, streakSlot, pinSlot, effectSlot,
            eventSlot, noteFolderSlot, notesSlot, pollVoteSlot, calcSlot
        ).forEach { it.load(p) }
        notifyDms = p.getBoolean(KEY_NOTIFY_DMS, false)
        notifyInbox = p.getBoolean(KEY_NOTIFY_INBOX, false)
        majorHolidays = p.getBoolean(KEY_HOLIDAYS_MAJOR, true)
        minorHolidays = p.getBoolean(KEY_HOLIDAYS_MINOR, true)
        batterySaver = p.getBoolean(KEY_BATTERY_SAVER, false)
        searchEngine = p.getString(KEY_SEARCH_ENGINE, null)
            ?.let { name -> SearchEngine.values().firstOrNull { it.name == name } } ?: SearchEngine.DUCKDUCKGO
    }

    private fun newId(): String = randomUuidString()

    // ── Supporter settings ───────────────────────────────────────────────

    fun updateNotifyDms(on: Boolean) { notifyDms = on; prefs?.edit()?.putBoolean(KEY_NOTIFY_DMS, on)?.apply() }
    fun updateMajorHolidays(on: Boolean) {
        majorHolidays = on; prefs?.edit()?.putBoolean(KEY_HOLIDAYS_MAJOR, on)?.apply(); notifyWidgets()
    }
    fun updateMinorHolidays(on: Boolean) {
        minorHolidays = on; prefs?.edit()?.putBoolean(KEY_HOLIDAYS_MINOR, on)?.apply(); notifyWidgets()
    }
    fun updateNotifyInbox(on: Boolean) { notifyInbox = on; prefs?.edit()?.putBoolean(KEY_NOTIFY_INBOX, on)?.apply() }
    fun updateBatterySaver(on: Boolean) { batterySaver = on; prefs?.edit()?.putBoolean(KEY_BATTERY_SAVER, on)?.apply() }
    fun updateSearchEngine(engine: SearchEngine) { searchEngine = engine; prefs?.edit()?.putString(KEY_SEARCH_ENGINE, engine.name)?.apply() }

    var browserLastUrl: String
        get() = prefs?.getString(KEY_BROWSER_LAST, null) ?: ""
        set(value) { prefs?.edit()?.putString(KEY_BROWSER_LAST, value)?.apply() }

    // ── Drafts ───────────────────────────────────────────────────────────

    val drafts: List<PostDraftEntry> get() = draftSlot.value

    fun saveDraft(draft: PostDraftEntry): PostDraftEntry {
        val saved = draft.copy(id = draft.id.ifBlank { newId() }, savedAt = currentTimeMillis())
        draftSlot.save(prefs, listOf(saved) + draftSlot.value.filterNot { it.id == saved.id })
        return saved
    }

    fun deleteDraft(id: String) { draftSlot.save(prefs, draftSlot.value.filterNot { it.id == id }) }

    // ── Bookmark folders ─────────────────────────────────────────────────

    /** Your folders, as you dragged them; a new one is last. */
    val bookmarkFolders: List<BookmarkFolder> get() = foldersInOrder(folderSlot.value, folderOrderSlot.value)

    internal fun foldersInOrder(folders: List<BookmarkFolder>, order: List<String>): List<BookmarkFolder> {
        val place = order.withIndex().associate { (i, id) -> id to i }
        return folders.sortedWith(compareBy({ place[it.id] ?: Int.MAX_VALUE }, { it.createdAt }))
    }

    /** URIs known to be in Bluesky's own Bookmarks this session. Folders
     *  are kept separately, so a post can be in both. */
    private var blueskyBookmarks by mutableStateOf<Set<String>>(emptySet())

    fun isBlueskyBookmarked(postUri: String): Boolean = postUri.isNotBlank() && postUri in blueskyBookmarks

    fun noteBlueskyBookmark(postUri: String, on: Boolean) {
        if (postUri.isBlank()) return
        blueskyBookmarks = if (on) blueskyBookmarks + postUri else blueskyBookmarks - postUri
    }

    fun noteBlueskyBookmarks(uris: Collection<String>) {
        val add = uris.filter { it.isNotBlank() }
        if (add.isEmpty()) return
        blueskyBookmarks = blueskyBookmarks + add
    }

    /** Whether Save should show Bookmarks as picked: known Bluesky
     *  bookmarks, or a post saved only there (not filed in a folder). */
    fun shownInBookmarks(postUri: String, isBookmarked: Boolean): Boolean =
        isBlueskyBookmarked(postUri) || (isBookmarked && !isInAnyBookmarkFolder(postUri))

    /** [id]: the one its page has been showing it by while it was named. */
    fun createBookmarkFolder(name: String, id: String = newId()): BookmarkFolder {
        val folder = BookmarkFolder(id = id, name = name.trim().take(60), createdAt = currentTimeMillis())
        folderSlot.save(prefs, folderSlot.value + folder)
        return folder
    }
    fun newFolderId(): String = newId()

    fun renameBookmarkFolder(id: String, name: String) {
        val to = name.trim().take(60)
        if (to.isEmpty() || folderSlot.value.none { it.id == id && it.name != to }) return
        folderSlot.save(prefs, folderSlot.value.map { if (it.id == id) it.copy(name = to) else it })
    }

    fun deleteBookmarkFolder(id: String) {
        val was = folderSlot.value.firstOrNull { it.id == id }
        folderSlot.save(prefs, folderSlot.value.filterNot { it.id == id })
        if (was?.public == true) PublicFolders.deleted(id)
    }

    /** Your folders in the order you dragged them into. Bluesky's own
     *  Bookmarks is "" among them, wherever it was dragged to. */
    fun saveBookmarkFolderOrder(ids: List<String>) { if (ids != folderOrderSlot.value) folderOrderSlot.save(prefs, ids) }

    /** Where Bookmarks is among [bookmarkFolders]: how many of them come
     *  before it (0, first, until it's dragged). */
    val bookmarksPlace: Int get() {
        val order = folderOrderSlot.value
        val at = order.indexOf("").takeIf { it >= 0 } ?: return 0
        val known = folderSlot.value.mapTo(HashSet()) { it.id }
        return order.take(at).count { it in known }
    }

    /** What used to be public, taken into your private folders: a folder
     *  that isn't here comes back, and one that is gets the posts it's missing. */
    fun takeInFolders(old: List<PublicFolders.Folder>) {
        val now = foldersWith(folderSlot.value, old)
        if (now != folderSlot.value) folderSlot.save(prefs, now)
    }

    /** Their public copies are gone. */
    fun foldersArePrivate(ids: Set<String>) {
        if (folderSlot.value.any { it.public && it.id in ids }) folderSlot.save(prefs, folderSlot.value.map { if (it.id in ids) it.copy(public = false) else it })
    }

    internal fun foldersWith(mine: List<BookmarkFolder>, old: List<PublicFolders.Folder>): List<BookmarkFolder> {
        val byId = old.associateBy { it.rkey }
        return mine.map { f ->
            val missing = byId[f.id]?.posts.orEmpty().filterNot { it in f.posts }
            if (missing.isEmpty()) f else f.copy(posts = f.posts + missing)
        } + old.filter { o -> mine.none { it.id == o.rkey } }.map {
            BookmarkFolder(id = it.rkey, name = it.name.take(60), cover = it.cover, posts = it.posts, createdAt = it.createdAt, updatedAt = it.updatedAt, public = true, autoCover = it.cover)
        }
    }

    /** Adds or removes [postUri] in a folder. Returns true if it's now in it. */
    fun toggleInBookmarkFolder(id: String, postUri: String, thumb: String?): Boolean {
        var nowIn = false
        folderSlot.save(prefs, folderSlot.value.map { f ->
            if (f.id != id) f
            else if (postUri in f.posts) f.copy(posts = f.posts - postUri)
            else { nowIn = true; f.copy(
                posts = listOf(postUri) + f.posts, cover = f.picture ?: thumb?.takeIf { it.isNotBlank() },
                autoCover = f.autoCover ?: thumb?.takeIf { it.isNotBlank() }, updatedAt = currentTimeMillis()
            ) }
        })
        return nowIn
    }

    /** True when [postUri] is in at least one folder. */
    fun isInAnyBookmarkFolder(postUri: String): Boolean = postUri.isNotBlank() && folderSlot.value.any { postUri in it.posts }

    /** Every post filed in a folder (to show them as saved). */
    fun postsInBookmarkFolders(): Set<String> = folderSlot.value.flatMapTo(HashSet()) { it.posts }

    /** A post that's no longer saved leaves every folder. */
    fun removeFromAllBookmarkFolders(postUri: String) {
        if (folderSlot.value.none { postUri in it.posts }) return
        folderSlot.save(prefs, folderSlot.value.map { if (postUri in it.posts) it.copy(posts = it.posts - postUri) else it })
    }

    // ── Profile notes ────────────────────────────────────────────────────

    fun profileNote(did: String?): String = if (did.isNullOrBlank()) "" else noteSlot.value[did] ?: ""

    fun setProfileNote(did: String, text: String) {
        if (did.isBlank()) return
        val t = text.trim()
        noteSlot.save(prefs, if (t.isEmpty()) noteSlot.value - did else noteSlot.value + (did to t))
    }

    // ── Local feeds ──────────────────────────────────────────────────────

    val localFeeds: List<LocalFeed> get() = feedSlot.value
    fun isLocalFeedUri(uri: String?): Boolean = uri != null && uri.startsWith(LOCAL_FEED_PREFIX)
    fun localFeed(uri: String?): LocalFeed? = if (uri == null) null else feedSlot.value.firstOrNull { it.uri == uri }

    fun saveLocalFeed(feed: LocalFeed): LocalFeed {
        val saved = feed.copy(id = feed.id.ifBlank { newId() }, name = feed.name.trim().take(40))
        val existing = feedSlot.value
        feedSlot.save(prefs, if (existing.any { it.id == saved.id }) existing.map { if (it.id == saved.id) saved else it } else existing + saved)
        return saved
    }

    fun deleteLocalFeed(id: String) { feedSlot.save(prefs, feedSlot.value.filterNot { it.id == id }) }

    /** v3's homescreen: the feeds' URIs in the order they were dragged into
     *  (Bluesky's own order, and what it has pinned, stay as they are). */
    val homeFeedOrder: List<String> get() = feedOrderSlot.value
    fun saveHomeFeedOrder(order: List<String>) { if (order != feedOrderSlot.value) feedOrderSlot.save(prefs, order) }

    /** Your profile's own feeds that only you see (see ProfileHome.hide). */
    val hiddenStacks: List<HiddenStack> get() = hiddenStackSlot.value
    fun saveHiddenStacks(stacks: List<HiddenStack>) { if (stacks != hiddenStackSlot.value) hiddenStackSlot.save(prefs, stacks) }

    /** The tags you made to pick from for your posts, and how you've sorted
     *  them (see PostTags). Null: none were ever saved. */
    val postTagCategories: List<PostTags.Category>? get() = postTagSlot.value.ifEmpty { null }
    fun savePostTagCategories(list: List<PostTags.Category>) { if (list != postTagSlot.value) postTagSlot.save(prefs, list) }

    // ── DMs: streaks, pins, effects ──────────────────────────────────────

    fun dmStreak(convoId: String): DmStreak = streakSlot.value[convoId] ?: DmStreak()

    fun setDmStreak(convoId: String, streak: DmStreak) {
        if (convoId.isBlank() || streakSlot.value[convoId] == streak) return
        streakSlot.save(prefs, streakSlot.value + (convoId to streak))
    }

    val pinnedDms: List<String> get() = pinSlot.value
    fun isDmPinned(convoId: String): Boolean = convoId in pinSlot.value
    fun setDmPinned(convoId: String, pinned: Boolean) {
        if (convoId.isBlank()) return
        pinSlot.save(prefs, if (pinned) (pinSlot.value - convoId) + convoId else pinSlot.value - convoId)
    }

    fun dmEffectPlayed(messageId: String): Boolean = messageId in effectSlot.value
    fun markDmEffectsPlayed(messageIds: List<String>) {
        val fresh = messageIds.filter { it.isNotBlank() && it !in effectSlot.value }
        if (fresh.isEmpty()) return
        effectSlot.save(prefs, (effectSlot.value + fresh).takeLast(600))
    }

    // ── Polls ────────────────────────────────────────────────────────────

    /** The letter this device voted on a poll (post URI), if any. */
    fun pollVote(postUri: String): String? = pollVoteSlot.value[postUri]
    fun setPollVote(postUri: String, letter: String) {
        val m = pollVoteSlot.value + (postUri to letter)
        pollVoteSlot.save(prefs, if (m.size > 400) m.entries.drop(m.size - 400).associate { it.key to it.value } else m)
    }

    // ── Calculator ───────────────────────────────────────────────────────

    /** Past calculations, newest last. */
    val calculations: List<CalcEntry> get() = calcSlot.value
    fun addCalculation(expression: String, result: String) {
        if (expression.isBlank() || expression == result) return
        calcSlot.save(prefs, (calcSlot.value + CalcEntry(newId(), expression, result, currentTimeMillis())).takeLast(200))
    }
    fun deleteCalculation(id: String) { calcSlot.save(prefs, calcSlot.value.filterNot { it.id == id }) }
    fun clearCalculations() { calcSlot.save(prefs, emptyList()) }

    // ── Calendar ─────────────────────────────────────────────────────────

    val calendarEvents: List<CalendarEvent> get() = eventSlot.value
    fun addCalendarEvent(day: Int, minute: Int, title: String) {
        eventSlot.save(prefs, eventSlot.value + CalendarEvent(newId(), day, minute, title.trim()))
        notifyWidgets()
    }
    fun deleteCalendarEvent(id: String) {
        eventSlot.save(prefs, eventSlot.value.filterNot { it.id == id })
        notifyWidgets()
    }

    /** Your own events from today on, soonest first. */
    fun upcomingEvents(limit: Int = 50): List<CalendarEvent> {
        val today = CalendarMath.todayKey()
        return eventSlot.value.filter { it.day >= today }.sortedWith(compareBy({ it.day }, { it.minute })).take(limit)
    }

    /** The built-in days on [day] that are switched on — minus any you've
     *  added yourself under the same name. */
    fun holidaysOn(day: Int, own: List<CalendarEvent> = eventSlot.value): List<CalendarEvent> =
        Holidays.on(day, majorHolidays, minorHolidays)
            .filter { h -> own.none { it.day == day && it.title.trim().equals(h.title, ignoreCase = true) } }
            .map { CalendarEvent("holiday:${it.day}:${it.title}", it.day, -1, it.title, holiday = true) }

    /**
     * What the "Upcoming Events" lists show (the Hub's and the home
     * screen's): your events plus the holidays — the major ones and
     * the smaller days, each unless it's switched off in Supporter
     * Settings — soonest first.
     */
    fun upcomingAgenda(limit: Int = 50): List<CalendarEvent> {
        val today = CalendarMath.todayKey()
        val own = eventSlot.value.filter { it.day >= today }
        val holidays = Holidays.upcoming(today, majorHolidays, minorHolidays)
            .filter { h -> own.none { it.day == h.day && it.title.trim().equals(h.title, ignoreCase = true) } }
            .map { CalendarEvent("holiday:${it.day}:${it.title}", it.day, -1, it.title, holiday = true) }
        return (own + holidays).sortedWith(compareBy({ it.day }, { it.holiday }, { it.minute })).take(limit)
    }

    // ── Notes ────────────────────────────────────────────────────────────

    val noteFolders: List<NoteFolder> get() = noteFolderSlot.value
    val notes: List<NoteEntry> get() = notesSlot.value

    fun createNoteFolder(name: String): NoteFolder {
        val f = NoteFolder(newId(), name.trim().take(40))
        noteFolderSlot.save(prefs, noteFolderSlot.value + f)
        return f
    }

    /** Deleting a folder keeps its notes (they move to "All Notes"). */
    fun deleteNoteFolder(id: String) {
        noteFolderSlot.save(prefs, noteFolderSlot.value.filterNot { it.id == id })
        notesSlot.save(prefs, notesSlot.value.map { if (it.folderId == id) it.copy(folderId = null) else it })
    }

    fun saveNote(note: NoteEntry): NoteEntry {
        val saved = note.copy(id = note.id.ifBlank { newId() }, updatedAt = currentTimeMillis())
        notesSlot.save(prefs, listOf(saved) + notesSlot.value.filterNot { it.id == saved.id })
        notifyWidgets()
        return saved
    }

    fun deleteNote(id: String) {
        notesSlot.save(prefs, notesSlot.value.filterNot { it.id == id })
        if (widgetNoteId == id) updateWidgetNote("") else notifyWidgets()
    }
}
