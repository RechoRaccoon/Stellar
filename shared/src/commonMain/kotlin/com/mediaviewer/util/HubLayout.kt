package com.mediaviewer.util

import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.sharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.json.JsonArray
import com.mediaviewer.json.JsonObject
import com.mediaviewer.json.JsonParser

/**
 * Settings → Customize Hub: which rows the Hub shows, in what order, plus any
 * rows added on top of the defaults — Bluesky lists, and "Profiles" rows
 * (a hand-picked set of accounts that lives only on this device). Stored in
 * the "hub_layout" SharedPreferences (included in Settings → Export/Import
 * App Data — see AppBackup.SHARED_PREFS) and readable anywhere as Compose
 * state.
 *
 * Every row can be removed, the default ones included; Customize Hub's
 * Add → Default puts a removed default row back (see [addDefault]).
 *
 * Saved per signed-in account: each account's layout lives under its own
 * key ("rows_json@<did>"), and [setAccount] (called whenever the signed-in
 * account changes) swaps in that account's layout. The last active account
 * is remembered so the right layout shows from the very first frame of a
 * cold start. A layout saved before this was per-account is handed to the
 * first account that opens the app afterwards; other accounts start fresh.
 */
object HubLayout {
    const val FEEDS = "feeds"
    const val BUTTONS = "buttons"
    const val MUTUALS = "mutuals"
    const val LIVESTREAMS = "live"
    const val BLOGS = "blogs"
    const val REVIEWS = "reviews"
    /** "Stellar Supporters": a default row backed by the Stellar
     *  Supporters list, in Posts mode unless switched to Profiles. */
    const val SUPPORTERS = "supporters"
    const val SWITCH_ACCOUNTS = "switch"
    /** Customize Hub → Add → Widgets (supporters). */
    const val WIDGET_EVENTS = "widget:events"
    private const val WIDGET_PREFIX = "widget:"
    /** Every widget row there is: id → name. */
    val WIDGET_LABELS = linkedMapOf(WIDGET_EVENTS to "Upcoming Events")
    private const val LIST_PREFIX = "list:"
    private const val PROFILES_PREFIX = "profiles:"
    /** A feed made with the Feed Builder (LocalData.localFeeds), by id. */
    const val FEED_PREFIX = "feed:"

    private const val PREFS = "hub_layout"
    /** The old, shared (pre per-account) layout. */
    private const val KEY_ROWS = "rows_json"
    private const val KEY_ACTIVE_DID = "active_did"
    private const val KEY_LEGACY_CLAIMED = "legacy_claimed"
    private fun keyFor(did: String) = "$KEY_ROWS@" + did.ifBlank { "signed_out" }
    private fun separateKeyFor(did: String) = "separate_orientations@" + did.ifBlank { "signed_out" }
    /** Default rows the account has removed (so they aren't put back). */
    private fun removedKeyFor(did: String) = "removed_defaults@" + did.ifBlank { "signed_out" }

    /** One account in a Profiles row (kept on-device with the row). */
    data class Profile(val did: String, val handle: String, val displayName: String, val avatarUrl: String?)

    /** One Hub row. Built-in rows only use [id] and [enabled]; a list row
     *  also carries its list's [listUri], [name] and whether it shows the
     *  members' latest posts ([showPosts]) or just their icons; a Profiles
     *  row carries its [profiles] instead of a list. */
    data class Row(
        val id: String,
        val enabled: Boolean = true,
        val listUri: String? = null,
        val name: String = "",
        val showPosts: Boolean = false,
        val profiles: List<Profile> = emptyList()
    ) {
        /** One of the default rows (Add → Default). */
        val isBuiltIn: Boolean get() = BUILT_IN_LABELS.containsKey(id)
        /** Backed by a Bluesky list (Stellar Supporters included). */
        val isList: Boolean get() = listUri != null
        /** A local, private set of accounts. */
        val isProfiles: Boolean get() = id.startsWith(PROFILES_PREFIX)
        /** A widget row (Add → Widgets), e.g. Upcoming Events. */
        val isWidget: Boolean get() = id.startsWith(WIDGET_PREFIX)
        /** A Feed Builder feed (Add → Create Feed). */
        val isFeed: Boolean get() = id.startsWith(FEED_PREFIX)
        /** The built feed's id (for a [isFeed] row). */
        val feedId: String get() = id.removePrefix(FEED_PREFIX)
        /** Has members and their posts: gets the Profiles/Posts button. */
        val hasMembers: Boolean get() = isList || isProfiles
        /** What its loaded content is stored under (MainViewModel.hubLists). */
        val contentKey: String get() = listUri ?: id
        val label: String get() = BUILT_IN_LABELS[id] ?: WIDGET_LABELS[id] ?: name.ifBlank { if (isProfiles) "Profiles" else if (isFeed) "Feed" else "List" }
    }

    val BUILT_IN_LABELS = linkedMapOf(
        FEEDS to "Feeds",
        BUTTONS to "Launchpad",
        MUTUALS to "Mutuals",
        LIVESTREAMS to "Livestreams",
        BLOGS to "Blogs",
        REVIEWS to "Reviews",
        SUPPORTERS to "Stellar Supporters",
        SWITCH_ACCOUNTS to "Switch Accounts"
    ).apply {
        // The Stellar Supporters row is switched off (its code is kept):
        // not offered in Add → Default, and taken out of saved layouts.
        if (!FeatureFlags.SUPPORTERS_FEED_ENABLED) remove(SUPPORTERS)
    }

    /** The default rows, in their default order (Add → Default's list). */
    val defaultRowIds: List<String> get() = BUILT_IN_LABELS.keys.toList()

    private fun defaultRow(id: String): Row =
        if (id == SUPPORTERS) Row(id, listUri = StellarOfficial.SUPPORTERS_LIST_URI, name = "Stellar Supporters", showPosts = true)
        else Row(id)

    private fun defaultRows(): List<Row> = BUILT_IN_LABELS.keys.map { defaultRow(it) }

    var rows by mutableStateOf(defaultRows())
        private set

    // ── Layouts per orientation ──────────────────────────────────────────
    // Customize Hub → "Custom Hub Layouts per Orientation". Off (the
    // default): one layout, used by the Hub both ways up ("synced"). On:
    // portrait and landscape each keep their own (both start as a copy of
    // the synced one), and Customize Hub edits whichever one the screen is
    // in. Turning it off goes back to the synced layout; all three stay
    // saved (in this same file, so App Data Export carries them).
    /** Separate portrait and landscape layouts are on. */
    var separateOrientations by mutableStateOf(false)
        private set
    /** Which way up the screen is (set by the Hub). */
    var landscapeNow by mutableStateOf(false)
        private set
    private val suffix: String get() = if (!separateOrientations) "" else if (landscapeNow) "#landscape" else "#portrait"
    private fun rowsKey(did: String) = keyFor(did) + suffix
    private fun removedKey(did: String) = removedKeyFor(did) + suffix

    fun useSeparateOrientations(on: Boolean) {
        val p = prefs ?: return
        if (on == separateOrientations) return
        separateOrientations = on
        p.edit().putBoolean(separateKeyFor(accountDid), on).apply()
        reloadRows(p)
    }

    /** The Hub tells which way up the screen is; with separate layouts on,
     *  that's the one shown (and edited). */
    fun setOrientation(landscape: Boolean) {
        if (landscape == landscapeNow) return
        landscapeNow = landscape
        val p = prefs ?: return
        if (separateOrientations) reloadRows(p)
    }

    private fun reloadRows(p: SharedPreferences) = loadRows(p, accountDid)

    /** Reads [did]'s rows. Rows can't be switched off any more (only
     *  removed): one saved switched off is taken out — a default or widget
     *  can be added back from Add Default — and any other is shown again. */
    private fun loadRows(p: SharedPreferences, did: String) {
        removedDefaults = readRemoved(p, did)
        val parsed = parse(readFor(p, did))
        val off = parsed.filter { !it.enabled && (it.isBuiltIn || it.isWidget) }
        if (off.isNotEmpty()) {
            removedDefaults = removedDefaults + off.filter { it.isBuiltIn }.map { it.id }
            p.edit().putString(removedKey(did), removedDefaults.joinToString(",")).apply()
        }
        rows = normalize(parsed.filterNot { it in off }.map { if (it.enabled) it else it.copy(enabled = true) })
        if (parsed.any { !it.enabled }) p.edit().putString(rowsKey(did), serialize(rows)).apply()
    }

    private var prefs: SharedPreferences? = null
    /** Whose layout [rows] currently is. */
    private var accountDid: String = ""
    private var removedDefaults: Set<String> = emptySet()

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
        accountDid = p.getString(KEY_ACTIVE_DID, null) ?: ""
        separateOrientations = p.getBoolean(separateKeyFor(accountDid), false)
        loadRows(p, accountDid)
        stored = readLaunchpad(p, accountDid)
    }

    // ── Launchpad order ──────────────────────────────────────────────────
    // The Launchpad's buttons, page by page (two pages, rows of three, as
    // many rows as a page has buttons for), rearranged by holding a button and dragging it. Kept
    // per account on this device, in this same file (so App Data Export
    // carries it along with the rest of Customize Hub).

    const val LP_INBOX = "inbox"
    const val LP_PROFILE = "profile"
    const val LP_DMS = "dms"
    /** One button split four ways: Likes, Reposts, Saved Posts, History. */
    const val LP_LISTS = "lists"
    /** Communities: Colibri spaces (the id stays "server" so saved orders keep its place). */
    const val LP_SERVER = "server"
    // (Older saved orders: Saved Posts' place is the Server's, History's the
    // lists' — so the old default order becomes the new default.)
    private const val OLD_SAVED = "saved"
    private const val OLD_HISTORY = "history"
    const val LP_FRIENDS = "friends"
    const val LP_CALENDAR = "calendar"
    const val LP_NOTES = "notes"
    const val LP_CALCULATOR = "calculator"
    const val LP_TIMER = "timer"
    const val LAUNCHPAD_PAGES = 2
    /** Off for now: the Launchpad is one page (its saved second page shows
     *  after the first). Turning this on brings the second page, and its
     *  dots, back. */
    const val LAUNCHPAD_SECOND_PAGE = false
    const val LAUNCHPAD_PER_ROW = 3
    /** No limit: a page grows a row whenever it needs one. */
    const val LAUNCHPAD_PER_PAGE = Int.MAX_VALUE

    val DEFAULT_LAUNCHPAD: List<List<String>> = listOf(
        listOf(LP_INBOX, LP_PROFILE, LP_DMS, LP_SERVER, LP_LISTS, LP_FRIENDS),
        listOf(LP_CALENDAR, LP_NOTES, LP_CALCULATOR, LP_TIMER)
    )
    /** Shown only with Settings → App Functionality → Enable Utilities.
     *  (Archived is gone: the profile has it.) */
    val UTILITIES = setOf(LP_CALENDAR, LP_NOTES, LP_CALCULATOR, LP_TIMER)
    private val ALL_LAUNCHPAD = DEFAULT_LAUNCHPAD.flatten()
    private fun launchpadKeyFor(did: String) = "launchpad@" + did.ifBlank { "signed_out" }

    /** Every button's saved place, the hidden ones included. */
    private var stored by mutableStateOf(DEFAULT_LAUNCHPAD)

    private fun hidden(): Set<String> = if (UiToggles.utilitiesEnabled) emptySet() else UTILITIES

    /** The saved pages that have something to show (at least one page). */
    private fun shownPages(): List<Int> =
        if (!LAUNCHPAD_SECOND_PAGE) listOf(0)
        else stored.indices.filter { i -> stored[i].any { it !in hidden() } }.ifEmpty { listOf(0) }

    /** The Launchpad as shown: its pages, each a list of button ids in
     *  order, without the hidden buttons or a page left empty by them. */
    val launchpad: List<List<String>>
        get() {
            val hide = hidden()
            if (!LAUNCHPAD_SECOND_PAGE) return listOf(stored.flatten().filter { it !in hide })
            return shownPages().map { i -> stored[i].filter { it !in hide } }
        }

    private fun readLaunchpad(p: SharedPreferences, did: String): List<List<String>> {
        val raw = p.getString(launchpadKeyFor(did), null) ?: return DEFAULT_LAUNCHPAD
        val pages = raw.split('|').map { page ->
            page.split(',').map { when (it) { OLD_SAVED -> LP_SERVER; OLD_HISTORY -> LP_LISTS; else -> it } }.filter { it in ALL_LAUNCHPAD }
        }
        return normalizeLaunchpad(pages)
    }

    /** Every button exactly once, at most [LAUNCHPAD_PER_PAGE] a page, and
     *  any button new since the order was saved put where it is by default. */
    private fun normalizeLaunchpad(input: List<List<String>>): List<List<String>> {
        val seen = HashSet<String>()
        val pages = MutableList(LAUNCHPAD_PAGES) { i ->
            (input.getOrNull(i) ?: emptyList()).filter { seen.add(it) }.toMutableList()
        }
        // (Overflow from a full page moves on to the next one with room.)
        for (i in pages.indices) while (pages[i].size > LAUNCHPAD_PER_PAGE) {
            val extra = pages[i].removeAt(pages[i].lastIndex)
            pages.firstOrNull { it.size < LAUNCHPAD_PER_PAGE }?.add(extra)
        }
        DEFAULT_LAUNCHPAD.forEachIndexed { i, defaults ->
            defaults.filter { it !in seen }.forEach { id ->
                (pages.getOrNull(i)?.takeIf { it.size < LAUNCHPAD_PER_PAGE } ?: pages.first { it.size < LAUNCHPAD_PER_PAGE }).add(id)
                seen.add(id)
            }
        }
        return pages.map { it.toList() }
    }

    /** Moves button [id] to shown page [page] at [index] (clamped to that
     *  page). Hidden buttons keep their pages, at the end. */
    fun moveLaunchpadButton(id: String, page: Int, index: Int) {
        val shown = shownPages()
        val pages = launchpad.map { it.toMutableList() }
        if (page !in pages.indices) return
        val fromPage = pages.indexOfFirst { id in it }
        if (fromPage < 0) return
        if (fromPage != page && pages[page].size >= LAUNCHPAD_PER_PAGE) return
        pages[fromPage].remove(id)
        pages[page].add(index.coerceIn(0, pages[page].size), id)
        val hide = hidden()
        val full = if (!LAUNCHPAD_SECOND_PAGE) {
            // (One page: everything is kept on the first, hidden ones last.)
            listOf(pages[0] + stored.flatten().filter { it in hide }) + List(LAUNCHPAD_PAGES - 1) { emptyList<String>() }
        } else stored.indices.map { i ->
            val at = shown.indexOf(i)
            (if (at >= 0) pages[at] else emptyList<String>()) + stored[i].filter { it in hide }
        }
        val next = normalizeLaunchpad(full)
        if (next == stored) return
        stored = next
        prefs?.edit()?.putString(launchpadKeyFor(accountDid), next.joinToString("|") { it.joinToString(",") })?.apply()
    }

    /** Back to the default arrangement. */
    fun resetLaunchpad() {
        stored = DEFAULT_LAUNCHPAD
        prefs?.edit()?.remove(launchpadKeyFor(accountDid))?.apply()
    }

    /** The signed-in account changed (or became known): show its layout. */
    fun setAccount(did: String) {
        val p = prefs ?: return
        if (did == accountDid && p.contains(keyFor(did))) return
        accountDid = did
        p.edit().putString(KEY_ACTIVE_DID, did).commit()
        separateOrientations = p.getBoolean(separateKeyFor(did), false)
        loadRows(p, did)
        stored = readLaunchpad(p, did)
    }



    private fun readRemoved(p: SharedPreferences, did: String): Set<String> =
        (p.getString(removedKey(did), null) ?: p.getString(removedKeyFor(did), null))
            ?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()

    /** [did]'s saved layout, claiming the old shared one for the first
     *  signed-in account that asks (so an existing setup isn't lost). */
    private fun readFor(p: SharedPreferences, did: String): String? {
        // (A portrait/landscape layout not edited yet is the synced one.)
        if (suffix.isNotEmpty()) p.getString(rowsKey(did), null)?.let { return it }
        p.getString(keyFor(did), null)?.let { return it }
        if (p.getBoolean(KEY_LEGACY_CLAIMED, false)) return null
        val legacy = p.getString(KEY_ROWS, null)
        // Not signed in yet (e.g. the first launch after this update, before
        // the account is known): show the old layout without claiming it.
        if (did.isBlank()) return legacy
        val editor = p.edit().putBoolean(KEY_LEGACY_CLAIMED, true)
        if (legacy != null) editor.putString(keyFor(did), legacy)
        editor.apply()
        return legacy
    }

    fun listId(uri: String) = LIST_PREFIX + uri

    fun isEnabled(id: String): Boolean = rows.firstOrNull { it.id == id }?.enabled ?: true

    /** Moves the row at [from] to [to] (indices into [rows]). */
    fun move(from: Int, to: Int) {
        val list = rows.toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        val item = list.removeAt(from)
        list.add(to, item)
        update(list)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        // Only supporters can switch the Stellar Supporters row off.
        if (id == SUPPORTERS && !enabled && !Supporter.active) return
        update(rows.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    /** The Stellar Supporters row stays in the Hub (and on) for everyone who
     *  isn't a supporter — hiding it is one of the supporter benefits. It can
     *  still be dragged anywhere. */
    fun enforceSupportersRow() {
        if (Supporter.active) return
        if (rows.none { it.id == SUPPORTERS }) addDefault(SUPPORTERS)
        if (rows.any { it.id == SUPPORTERS && !it.enabled }) update(rows.map { if (it.id == SUPPORTERS) it.copy(enabled = true) else it })
    }

    fun setShowPosts(id: String, showPosts: Boolean) = update(rows.map { if (it.id == id) it.copy(showPosts = showPosts) else it })

    /** Adds a list as a new row at the bottom (or re-enables it if it's
     *  already there). Returns false when it was already added. */
    fun addList(uri: String, name: String): Boolean {
        val id = listId(uri)
        if (rows.any { it.id == id }) {
            update(rows.map { if (it.id == id) it.copy(enabled = true, name = name.ifBlank { it.name }) else it })
            return false
        }
        update(rows + Row(id = id, listUri = uri, name = name))
        return true
    }

    /** Add → Create Feed: a built feed as a new row at the bottom (or, for
     *  one already there, its new name). */
    fun addFeed(feedId: String, name: String) {
        val id = FEED_PREFIX + feedId
        if (rows.any { it.id == id }) update(rows.map { if (it.id == id) it.copy(name = name, enabled = true) else it })
        else update(rows + Row(id = id, name = name))
    }

    /** Adds a widget row at the bottom (or switches it back on). Returns
     *  false when it was already there. */
    fun addWidget(id: String): Boolean {
        if (!WIDGET_LABELS.containsKey(id)) return false
        if (rows.any { it.id == id }) {
            update(rows.map { if (it.id == id) it.copy(enabled = true) else it })
            return false
        }
        update(rows + Row(id = id))
        return true
    }

    /** Adds a Profiles row (accounts picked in Customize Hub → Add →
     *  Profiles) at the bottom. Private and on-device: no Bluesky list is
     *  made. Returns the new row's id. */
    fun addProfiles(name: String, profiles: List<Profile>): String {
        val id = PROFILES_PREFIX + com.mediaviewer.platform.randomUuidString()
        update(rows + Row(id = id, name = name.trim().ifBlank { "Profiles" }, profiles = profiles.distinctBy { it.did }))
        return id
    }

    /** Customize Hub → a Profiles row's edit button: its new name and
     *  accounts. Its place, on/off and Posts/Profiles choice are kept. */
    fun updateProfiles(id: String, name: String, profiles: List<Profile>) {
        if (rows.none { it.id == id && it.isProfiles }) return
        update(rows.map {
            if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }, profiles = profiles.distinctBy { p -> p.did }) else it
        })
    }

    /** Keeps a list row's name in step with the list's real name (it was
     *  renamed in Add To or in another app). The row itself — its place,
     *  on/off and Posts/Profiles choice — is untouched. */
    fun renameList(uri: String, name: String) {
        val id = listId(uri)
        if (name.isBlank() || rows.none { it.id == id && it.name != name }) return
        update(rows.map { if (it.id == id) it.copy(name = name) else it })
    }

    /** Removes a row. A default row can be added back from Add → Default. */
    fun remove(id: String) {
        if (rows.none { it.id == id }) return
        if (id == SUPPORTERS && !Supporter.active) return
        if (BUILT_IN_LABELS.containsKey(id)) {
            removedDefaults = removedDefaults + id
            saveRemoved()
        }
        update(rows.filterNot { it.id == id })
    }

    /** Add → Default: puts a removed default row back, where it sits in the
     *  default order (right after the nearest default row before it). */
    fun addDefault(id: String) {
        if (!BUILT_IN_LABELS.containsKey(id) || rows.any { it.id == id }) return
        removedDefaults = removedDefaults - id
        saveRemoved()
        update(rows)
    }

    private fun saveRemoved() {
        prefs?.edit()?.putString(removedKey(accountDid), removedDefaults.joinToString(","))?.apply()
    }

    /** Re-reads the saved layout (after an App Data import). */
    fun reload() {
        val p = prefs ?: return
        separateOrientations = p.getBoolean(separateKeyFor(accountDid), false)
        loadRows(p, accountDid)
        stored = readLaunchpad(p, accountDid)
    }

    private fun update(newRows: List<Row>) {
        rows = normalize(newRows)
        prefs?.edit()?.putString(rowsKey(accountDid), serialize(rows))?.apply()
    }

    /** Every default row exactly once (new ones added in, removed ones left
     *  out), no duplicate lists. */
    private fun normalize(input: List<Row>): List<Row> {
        val seen = HashSet<String>()
        val out = ArrayList<Row>()
        for (r in input) {
            if (!seen.add(r.id)) continue
            if (r.id == SUPPORTERS && !FeatureFlags.SUPPORTERS_FEED_ENABLED) continue
            val builtIn = BUILT_IN_LABELS.containsKey(r.id)
            if (!builtIn && !r.isList && !r.isProfiles && !r.isFeed && !(r.isWidget && WIDGET_LABELS.containsKey(r.id))) continue
            if (builtIn && r.id in removedDefaults) continue
            // Stellar Supporters always points at the real list.
            out += if (r.id == SUPPORTERS) r.copy(listUri = StellarOfficial.SUPPORTERS_LIST_URI, name = "Stellar Supporters") else r
        }
        // A default row that's new since the layout was saved (or was just
        // added back) goes right after the one before it in the default
        // order (e.g. Stellar Supporters after Reviews), not at the very
        // bottom.
        val defaults = BUILT_IN_LABELS.keys.toList()
        for ((i, id) in defaults.withIndex()) {
            if (id in seen || id in removedDefaults) continue
            val prev = defaults.subList(0, i).lastOrNull { p -> out.any { it.id == p } }
            val at = if (prev == null) 0 else out.indexOfFirst { it.id == prev } + 1
            out.add(at, defaultRow(id))
            seen += id
        }
        return out
    }

    private fun serialize(list: List<Row>): String {
        val arr = JsonArray()
        for (r in list) {
            val o = JsonObject()
            o.addProperty("id", r.id)
            o.addProperty("enabled", r.enabled)
            if (r.listUri != null) o.addProperty("listUri", r.listUri)
            if (r.hasMembers) {
                o.addProperty("name", r.name)
                o.addProperty("showPosts", r.showPosts)
            } else if (r.isFeed) o.addProperty("name", r.name)
            if (r.isProfiles) {
                val ps = JsonArray()
                for (p in r.profiles) {
                    val po = JsonObject()
                    po.addProperty("did", p.did)
                    po.addProperty("handle", p.handle)
                    po.addProperty("displayName", p.displayName)
                    if (p.avatarUrl != null) po.addProperty("avatarUrl", p.avatarUrl)
                    ps.add(po)
                }
                o.add("profiles", ps)
            }
            arr.add(o)
        }
        return arr.toString()
    }

    private fun parse(json: String?): List<Row> {
        if (json.isNullOrBlank()) return defaultRows()
        return runCatching {
            JsonParser.parseString(json).asJsonArray.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val id = o.get("id")?.asString ?: return@mapNotNull null
                val profiles = runCatching {
                    o.get("profiles")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull member@{ pe ->
                        val po = pe.takeIf { it.isJsonObject }?.asJsonObject ?: return@member null
                        val did = po.get("did")?.takeIf { !it.isJsonNull }?.asString ?: return@member null
                        val handle = po.get("handle")?.takeIf { !it.isJsonNull }?.asString ?: did
                        Profile(
                            did = did, handle = handle,
                            displayName = po.get("displayName")?.takeIf { !it.isJsonNull }?.asString?.ifBlank { null } ?: handle,
                            avatarUrl = po.get("avatarUrl")?.takeIf { !it.isJsonNull }?.asString
                        )
                    }
                }.getOrNull() ?: emptyList()
                Row(
                    id = id,
                    enabled = o.get("enabled")?.asBoolean ?: true,
                    listUri = o.get("listUri")?.takeIf { !it.isJsonNull }?.asString,
                    name = o.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "",
                    // Stellar Supporters starts out in Posts mode.
                    showPosts = o.get("showPosts")?.asBoolean ?: (id == SUPPORTERS),
                    profiles = profiles
                )
            }
        }.getOrElse { defaultRows() }
    }
}
