package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.sharedPreferences

/** Stellar's own accounts, feeds and lists on Bluesky. */
object StellarOfficial {
    /** @stellarsocial.bsky.social */
    const val STELLAR_DID = "did:plc:7wpz3mrznvkoqxndf2sqkmaa"
    const val STELLAR_HANDLE = "stellarsocial.bsky.social"
    const val RECHO_HANDLE = "rechoraccoon.bsky.social"
    /** Recho's clips account. */
    const val RECHO_CLIPS_HANDLE = "rechoraccoonclips.bsky.social"

    /** "Stellar Supporters" — the list of everyone supporting Stellar
     *  (https://bsky.app/profile/did:plc:7wpz3mrznvkoqxndf2sqkmaa/lists/3mwtjrwphcq2j). */
    const val SUPPORTERS_LIST_URI = "at://did:plc:7wpz3mrznvkoqxndf2sqkmaa/app.bsky.graph.list/3mwtjrwphcq2j"

    /** "For You" by @spacecowboy17.bsky.social
     *  (https://bsky.app/profile/did:plc:3guzzweuqraryl3rdkimjamk/feed/for-you). */
    const val FOR_YOU_FEED_URI = "at://did:plc:3guzzweuqraryl3rdkimjamk/app.bsky.feed.generator/for-you"
    const val FOR_YOU_FEED_BY = "spacecowboy17.bsky.social"

    /** Stellar Space Station: Stellar's space on Colibri (the welcome popup
     *  offers to join it; Communities offers it while you're in none).
     *  Never expires, no use limit. */
    const val RACCOON_ARMY_INVITE = "https://colibri.social/invite/did:plc:b5rc6kpthocosvok7ec5va4f/Bsz9nkMHfD"
    const val RACCOON_ARMY_NAME = "Stellar Space Station"

    /** The "Supporter" label's color (#FF4FA1). */
    const val SUPPORTER_COLOR = 0xFFFF4FA1L

    /**
     * The Stellar Tutorial video: a bsky.app post link
     * (https://bsky.app/profile/<handle>/post/<id>) whose video is shown in
     * the welcome flow's second popup. Blank until the tutorial is finished —
     * the popup then shows a "Placeholder" video card instead.
     */
    const val TUTORIAL_POST_URL = ""

    /**
     * The "Stellar Tutorial" popup after the welcome popup. Off: "Continue"
     * goes straight to the Hub (the popup fades as the Hub comes back into
     * focus). Set to true to bring the tutorial popup back — all of its
     * code is still in place.
     */
    const val TUTORIAL_ENABLED = false

    /** True for a list (not feed generator) at:// URI. */
    fun isListUri(uri: String?): Boolean = uri != null && uri.contains("/app.bsky.graph.list/")
}

/**
 * Everyone on the Stellar Supporters list. Re-read from Bluesky every time
 * the app opens (see MainViewModel.refreshSupporters) and remembered
 * on-device in between, so supporter profiles are recognised straight away
 * — even offline. Readable anywhere as Compose state.
 */
object StellarSupporters {
    private var prefs: SharedPreferences? = null

    var dids by mutableStateOf<Set<String>>(emptySet())
        private set

    fun init(context: PlatformContext) {
        if (prefs != null) return
        val p = context.sharedPreferences("stellar_supporters")
        prefs = p
        dids = p.getString("dids", null)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    }

    fun isSupporter(did: String?): Boolean = !did.isNullOrBlank() && did in dids

    fun update(newDids: Set<String>) {
        if (newDids == dids) return
        dids = newDids
        prefs?.edit()?.putString("dids", newDids.joinToString(","))?.apply()
    }
}

/**
 * First-run and "thanks for sticking around" bookkeeping, on-device only:
 * how many times Stellar has been opened, whether the Support Stellar popup
 * has had its turn, and which accounts have already seen the welcome popup.
 */
object Onboarding {
    /** The Support Stellar popup appears on the 10th open, the 25th, the
     *  50th, and every 25 opens after that. Returns the latest of those
     *  that [opens] has reached (0 before the first). */
    fun supportMilestone(opens: Int): Int = when {
        opens < 10 -> 0
        opens < 25 -> 10
        else -> opens / 25 * 25
    }

    private const val KEY_OPENS = "open_count"
    private const val KEY_SUPPORT_SHOWN = "support_popup_shown"
    private const val KEY_SUPPORT_MILESTONE = "support_popup_milestone"
    private const val KEY_SKIP_NEXT = "skip_next_open"
    private const val KEY_WELCOMED = "welcomed_dids"
    private const val KEY_ARMY_ASKED = "raccoon_army_asked_dids"
    private const val KEY_ARMY_PENDING = "raccoon_army_pending_dids"

    private var prefs: SharedPreferences? = null
    private var counted = false

    /** Times Stellar has been opened, this one included. */
    var openCount by mutableStateOf(0)
        private set

    /** True for the rest of this session once the Support popup is due. */
    var supportPopupDue by mutableStateOf(false)
        private set

    private var welcomed by mutableStateOf<Set<String>>(emptySet())

    fun init(context: PlatformContext) {
        if (prefs != null) return
        val p = context.sharedPreferences("stellar_onboarding")
        prefs = p
        welcomed = p.getStringSet(KEY_WELCOMED, null)?.toSet() ?: emptySet()
        var opens = p.getInt(KEY_OPENS, 0)
        if (!counted) {
            counted = true
            // An in-app restart (switching accounts) isn't a new "open".
            if (p.getBoolean(KEY_SKIP_NEXT, false)) {
                p.edit().putBoolean(KEY_SKIP_NEXT, false).apply()
            } else {
                opens += 1
                p.edit().putInt(KEY_OPENS, opens).apply()
            }
        }
        openCount = opens
        // (The earlier one-time flag counts as having seen the 10th-open one.)
        val seen = maxOf(p.getInt(KEY_SUPPORT_MILESTONE, 0), if (p.getBoolean(KEY_SUPPORT_SHOWN, false)) 10 else 0)
        supportPopupDue = supportMilestone(opens) > seen
    }

    /** Call right before the app restarts itself. */
    fun skipNextOpenCount() {
        prefs?.edit()?.putBoolean(KEY_SKIP_NEXT, true)?.commit()
    }

    /** The dock's tab to be on again once the app has restarted into another
     *  account (see MainViewModel.switchBskyAccount), once. */
    fun reopenTabAfterRestart(name: String) { prefs?.edit()?.putString("reopen_tab", name)?.commit() }
    fun takeReopenTab(): String? = prefs?.getString("reopen_tab", null)?.also { prefs?.edit()?.remove("reopen_tab")?.apply() }

    fun markSupportPopupShown() {
        supportPopupDue = false
        prefs?.edit()?.putBoolean(KEY_SUPPORT_SHOWN, true)?.putInt(KEY_SUPPORT_MILESTONE, supportMilestone(openCount))?.apply()
    }

    /** Whether [did] still has to see the welcome popup. */
    fun needsWelcome(did: String): Boolean = did.isNotBlank() && did !in welcomed

    fun markWelcomed(did: String) {
        // (The welcome popup asks about Stellar Space Station itself.)
        markArmyAsked(did)
        if (did.isBlank() || did in welcomed) return
        welcomed = welcomed + did
        prefs?.edit()?.putStringSet(KEY_WELCOMED, welcomed)?.apply()
    }

    // ── Stellar Space Station (Stellar's Colibri space) ──
    // Accounts welcomed before it was in the welcome popup are asked once,
    // on their own; a yes made before Communities was allowed is kept
    // ("pending") and carried out once it is.

    private fun set(key: String): Set<String> = prefs?.getStringSet(key, null)?.toSet() ?: emptySet()
    private fun put(key: String, v: Set<String>) { prefs?.edit()?.putStringSet(key, v)?.apply() }

    fun needsArmyPrompt(did: String): Boolean = did.isNotBlank() && did !in set(KEY_ARMY_ASKED)
    fun markArmyAsked(did: String) { if (did.isNotBlank()) put(KEY_ARMY_ASKED, set(KEY_ARMY_ASKED) + did) }
    fun armyJoinPending(did: String): Boolean = did in set(KEY_ARMY_PENDING)
    fun setArmyJoinPending(did: String, pending: Boolean) {
        if (did.isBlank()) return
        put(KEY_ARMY_PENDING, if (pending) set(KEY_ARMY_PENDING) + did else set(KEY_ARMY_PENDING) - did)
    }

    /** The Communities space [did] last picked (null: never picked one,
     *  so Communities opens on Stellar Space Station). */
    fun lastSpace(did: String): String? = prefs?.getString("last_space_$did", null)

    /** Communities: your spaces, and a space's channels, as last read (JSON),
     *  shown at once next time while they're read again. */
    fun savedSpaces(did: String): String? = prefs?.getString("spaces_$did", null)
    fun saveSpaces(did: String, json: String) { if (did.isNotBlank()) prefs?.edit()?.putString("spaces_$did", json)?.apply() }
    fun savedChannels(space: String): String? = prefs?.getString("channels_$space", null)
    fun saveChannels(space: String, json: String) { prefs?.edit()?.putString("channels_$space", json)?.apply() }
    fun setLastSpace(did: String, space: String) {
        if (did.isNotBlank()) prefs?.edit()?.putString("last_space_$did", space)?.apply()
    }

    /** Dev Tools: show the welcome popup again for [did]. */
    fun resetWelcome(did: String) {
        welcomed = welcomed - did
        prefs?.edit()?.putStringSet(KEY_WELCOMED, welcomed)?.apply()
    }
}
