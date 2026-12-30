package com.mediaviewer.util

import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PrivateFiles
import com.mediaviewer.platform.sharedPreferences
import com.mediaviewer.util.settings.PreferenceType
import com.mediaviewer.util.settings.booleanPreferencesKey
import com.mediaviewer.util.settings.doublePreferencesKey
import com.mediaviewer.util.settings.floatPreferencesKey
import com.mediaviewer.util.settings.intPreferencesKey
import com.mediaviewer.util.settings.longPreferencesKey
import com.mediaviewer.util.settings.stringPreferencesKey
import com.mediaviewer.util.settings.stringSetPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * What Private Sync carries, one named section per store. Each saved value
 * becomes {"type": value}: "s" text, "j" text that is itself JSON (so
 * lists of drafts, notes and the like merge entry by entry), "b", "i",
 * "l", "f", "ss" (a set of texts).
 *
 * Paths to this device's own files are written as stellar-sync://private/…
 * and stellar-sync://media/… so they mean the same file on every device.
 *
 * Left out on purpose: every app setting (each device keeps its own; the
 * Hub's layout and row names, Add To's order and Add To after a follow are the
 * exceptions), sign-ins and tokens, caches, where you last were in the app
 * and viewing history (Search's recents, asked for, being the exception). The tag database itself
 * (tagged posts, datasets) is a separate on-device database that's never
 * read here.
 */
internal object Sections {
    const val PRIVATE_TOKEN = "stellar-sync://private"
    const val MEDIA_TOKEN = "stellar-sync://media"

    /** Sections older versions synced that now stay on each device (the
     *  look-and-feel toggles): dropped from the vault on the next sync. */
    val RETIRED = setOf("ui")

    /** Sections whose values are only ever changed, never taken away. One
     *  that's missing is from an older version, which doesn't know it and
     *  leaves it out: that's no delete (see PrivateSync.merge). */
    val LASTING = setOf("postTags")

    /** App settings that stay on their device. */
    private val SETTINGS_EXCLUDED = setOf(
        "bsky_access_jwt", "bsky_refresh_jwt", "bsky_did", "bsky_handle", "bsky_service_url",
        "e621_username", "e621_api_key", "bsky_other_accounts_json",
        "hub_reviews_cache_json", "hub_blogs_cache_json", "hub_cache_hydrated_at", "hub_mutuals_cache_json",
        "profile_tab_cache_json_v2", "self_avatar_url_cache", "history_json",
        "follower_scan_completed", "follower_scan_last_run_ms", "follower_scan_cursor",
        "live_active_platform", "live_expires_at_ms", "vrm_avatar_uri", "custom_font_path", "custom_font_name",
        "last_mode", "last_feed_uri", "last_e621_tags", "last_picker_tab"
    )

    /**
     * What you've looked at never leaves this device: no viewing history,
     * recently viewed or recent searches, whatever store it's in. A second
     * line of defence behind the lists above, so a new setting named like
     * one can't slip into the vault. (Status history is the one "history"
     * that syncs: the statuses you posted, listed by its exact key.)
     */
    private fun isViewingData(name: String): Boolean {
        val n = name.lowercase()
        return "history" in n || "viewed" in n || "recent" in n || "seen" in n
    }

    /** Settings each device keeps for itself: its loading animation,
     *  everything about tagging (the tagger runs on this device's own model
     *  and dataset) and Download When Liked. */
    private fun deviceOnly(name: String): Boolean {
        val n = name.lowercase()
        return n == "loading_animation" || n == "download_on_like" || "tag" in n
    }

    /** From the app's settings file only these travel: they're lists you
     *  built (Blogs/Reviews subscriptions, followed e621 artists), not
     *  settings. Everything else in it stays on its device. */
    private val SETTINGS_DATA = setOf(
        "subscribed_review_dids", "subscribed_blog_dids", "e621_followed_artists",
        // (Asked to travel: Add To opening after a follow.)
        "auto_add_to_on_follow"
    )

    private fun settingSynced(name: String) =
        name in SETTINGS_DATA && name !in SETTINGS_EXCLUDED && !name.startsWith(PrefKeys.BSKY_ACCOUNT_STATE_PREFIX) &&
            !name.contains("cache") && !isViewingData(name) && !deviceOnly(name)

    /** The supporter file's settings (the rest of it is your drafts, notes,
     *  folders and the like, which do travel). */
    private val LOCAL_SETTINGS = setOf(
        "browser_last_url", "battery_saver", "notify_dms", "notify_inbox", "dm_effects_played",
        "holidays_major", "holidays_minor", "search_engine"
    )

    /** The Hub's row-name settings in UiToggles' file. */
    private val HUB_LOOK = setOf("hub_left_titles", "hub_header_align", "hub_divider_headers", "hub_header_lines")

    private class Prefs(val section: String, val file: String, private val rule: (key: String, did: String) -> Boolean) {
        fun keep(key: String, did: String) = rule(key, did) &&
            (section == "status" || section == "recentSearches" || section == "postTags" || (!isViewingData(key) && !deviceOnly(key)))
    }

    private val PREFS = listOf(
        // The Hub's layout is kept per account; only this one's travels.
        Prefs("hub", "hub_layout") { key, did -> key != "active_did" && key != "legacy_claimed" && (!key.contains('@') || key.contains("@$did")) },
        // Asked to travel with the layout: how the Hub's row names look.
        // (Its size stays: it's set for each screen.)
        Prefs("hubLook", "ui_toggles") { key, _ -> key in HUB_LOOK },
        // The supporter file's account data is kept per account on the
        // device too (see LocalData.setAccount): a key naming an account
        // travels only for that account, and the file's own note of whose
        // data is loaded stays on the device.
        Prefs("local", LocalData.PREFS) { key, did -> key !in LOCAL_SETTINGS && key != "local_active_did" && key != "local_slots_claimed" && key != "local_reclaimed_sources" && (!key.contains('@') || key.contains("@$did")) },
        // Create's tags and their categories. (On their own: [deviceOnly] is about
        // the tagger, and would keep them here for having "tag" in their name.)
        Prefs("postTags", LocalData.PREFS) { key, did -> key == "post_tag_categories@$did" },
        Prefs("status", "status_history") { key, did -> key == "entries_$did" },
        Prefs("emojiAccounts", "emoji_accounts") { key, did -> key == "saved_$did" },
        // Asked to travel: Search's recent accounts and searches, and Add
        // To's order (when each list was last added to).
        Prefs("recentSearches", "recent_account_searches") { _, _ -> true },
        Prefs("listRecency", "list_recency") { _, _ -> true }
    )

    suspend fun collect(ctx: PlatformContext, did: String): JsonObject {
        val roots = roots(ctx)
        val out = linkedMapOf<String, JsonElement>()
        // App settings (Blogs/Reviews lists among them).
        val settings = linkedMapOf<String, JsonElement>()
        for ((key, value) in ctx.appSettings.data.first().asMap()) {
            val name = key.name
            if (!settingSynced(name)) continue
            encode(value, roots)?.let { settings[name] = it }
        }
        out["settings"] = JsonObject(settings)
        for (p in PREFS) {
            val values = linkedMapOf<String, JsonElement>()
            for ((k, v) in ctx.sharedPreferences(p.file).getAll()) {
                if (v == null || !p.keep(k, did)) continue
                // (The local file's account slots under their old shared
                // names aren't gathered: a shared name sitting in the file
                // is a leftover, not this account's to claim. The vault's
                // own copy of it is what counts — apply puts that under
                // this account's key. See apply.)
                if (p.section == "local" && k in LocalData.accountSlotKeys) continue
                encode(v, roots)?.let { values[k] = it }
            }
            out[p.section] = JsonObject(values)
        }
        // Archived posts: only this account's.
        PostArchive.init(ctx)
        val archived = ctx.sharedPreferences("post_archive").getString("posts", null)
            ?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }.orEmpty()
            .filter { ((it as? JsonObject)?.get("did") as? JsonPrimitive)?.contentOrNull == did }
        out["archive"] = tokenize(JsonArray(archived), roots)
        return JsonObject(out)
    }

    /** Writes [changed] sections into their stores and has them read it.
     *  Called on the main thread. */
    suspend fun apply(ctx: PlatformContext, did: String, changed: Map<String, JsonElement>) {
        val roots = roots(ctx)
        (changed["settings"] as? JsonObject)?.let { incoming ->
            ctx.appSettings.edit { prefs ->
                // (A setting dropped elsewhere goes back to its default here.)
                for (key in prefs.asMap().keys.toList()) {
                    val name = key.name
                    if (!settingSynced(name)) continue
                    if (name !in incoming) prefs.remove(key)
                }
                for ((name, el) in incoming) {
                    if (!settingSynced(name)) continue
                    val o = el as? JsonObject ?: continue
                    val (t, v) = o.entries.firstOrNull() ?: continue
                    runCatching {
                        when (t) {
                            "s" -> prefs[stringPreferencesKey(name)] = untokenize(v.jsonPrimitive.content, roots)
                            "j" -> prefs[stringPreferencesKey(name)] = untokenize(v, roots).toString()
                            "b" -> prefs[booleanPreferencesKey(name)] = v.jsonPrimitive.booleanOrNull ?: return@runCatching
                            "i" -> prefs[intPreferencesKey(name)] = v.jsonPrimitive.intOrNull ?: return@runCatching
                            "l" -> prefs[longPreferencesKey(name)] = v.jsonPrimitive.longOrNull ?: return@runCatching
                            "f" -> prefs[floatPreferencesKey(name)] = v.jsonPrimitive.doubleOrNull?.toFloat() ?: return@runCatching
                            "d" -> prefs[doublePreferencesKey(name)] = v.jsonPrimitive.doubleOrNull ?: return@runCatching
                            "ss" -> prefs[stringSetPreferencesKey(name)] = (v as JsonArray).map { untokenize(it.jsonPrimitive.content, roots) }.toSet()
                        }
                    }
                }
            }
        }
        for (p in PREFS) {
            val incoming = changed[p.section] as? JsonObject ?: continue
            val sp = ctx.sharedPreferences(p.file)
            // The local file's account slots are kept per account on the
            // device, under "name@did" keys (see LocalData) — but a vault
            // written before that holds them under their old shared
            // names. The vault being applied is this account's own, so a
            // shared name in it is this account's data: it lands under
            // this account's key. (Without this, the apply wrote it
            // under the shared name — where nothing reads it anymore —
            // and deleted the live per-account copy as "not in the
            // vault", which is how the per-account update emptied
            // people's folders, drafts and notes on its first sync.)
            fun storedName(k: String): String =
                if (p.section == "local" && k in LocalData.accountSlotKeys) "$k@$did" else k
            val present = incoming.keys.mapTo(HashSet()) { storedName(it) }
            val edit = sp.edit()
            for (k in sp.getAll().keys) if (p.keep(k, did) && k !in present) edit.remove(k)
            // (Shared names first, so if a vault somehow holds both
            // copies, the one under the account's own key sticks.)
            val ordered = incoming.entries.sortedBy { if (storedName(it.key) == it.key) 1 else 0 }
            for ((k, el) in ordered) {
                val sk = storedName(k)
                if (!p.keep(sk, did)) continue
                val o = el as? JsonObject ?: continue
                val (t, v) = o.entries.firstOrNull() ?: continue
                runCatching {
                    when (t) {
                        "s" -> edit.putString(sk, untokenize(v.jsonPrimitive.content, roots))
                        "j" -> edit.putString(sk, untokenize(v, roots).toString())
                        "b" -> edit.putBoolean(sk, v.jsonPrimitive.booleanOrNull ?: return@runCatching)
                        "i" -> edit.putInt(sk, v.jsonPrimitive.intOrNull ?: return@runCatching)
                        "l" -> edit.putLong(sk, v.jsonPrimitive.longOrNull ?: return@runCatching)
                        "f", "d" -> edit.putFloat(sk, v.jsonPrimitive.doubleOrNull?.toFloat() ?: return@runCatching)
                        "ss" -> edit.putStringSet(sk, (v as JsonArray).map { untokenize(it.jsonPrimitive.content, roots) }.toSet())
                    }
                }
            }
            edit.commit()
            when (p.section) {
                "hub" -> HubLayout.reload(ctx)
                "hubLook" -> UiToggles.reload(ctx)
                "local", "postTags" -> LocalData.reload(ctx)
                "status" -> StatusHistory.reload(did)
                "emojiAccounts" -> EmojiAccounts.reload()
                "recentSearches" -> RecentAccountSearches.reload(ctx)
            }
        }
        (changed["archive"] as? JsonArray)?.let { incoming ->
            val sp = ctx.sharedPreferences("post_archive")
            val all = sp.getString("posts", null)?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }.orEmpty()
            val others = all.filter { ((it as? JsonObject)?.get("did") as? JsonPrimitive)?.contentOrNull != did }
            val mine = (untokenize(incoming, roots) as? JsonArray).orEmpty()
            val merged = (mine + others).sortedByDescending { ((it as? JsonObject)?.get("archivedAt") as? JsonPrimitive)?.longOrNull ?: 0L }
            sp.edit().putString("posts", JsonArray(merged).toString()).commit()
            PostArchive.reload(ctx)
        }
    }

    // ── Values ─────────────────────────────────────────────────────────

    private fun encode(v: Any, roots: List<Pair<String, String>>): JsonElement? = when (v) {
        is String -> {
            val t = v.trimStart()
            val asJson = if (t.startsWith("{") || t.startsWith("[")) runCatching { Json.parseToJsonElement(v) }.getOrNull() else null
            if (asJson != null && (asJson is JsonObject || asJson is JsonArray)) JsonObject(mapOf("j" to tokenize(asJson, roots)))
            else JsonObject(mapOf("s" to JsonPrimitive(tokenize(v, roots))))
        }
        is Boolean -> JsonObject(mapOf("b" to JsonPrimitive(v)))
        is Int -> JsonObject(mapOf("i" to JsonPrimitive(v)))
        is Long -> JsonObject(mapOf("l" to JsonPrimitive(v)))
        is Float -> JsonObject(mapOf("f" to JsonPrimitive(v)))
        is Double -> JsonObject(mapOf("d" to JsonPrimitive(v)))
        is Set<*> -> JsonObject(mapOf("ss" to JsonArray(v.map { JsonPrimitive(tokenize(it.toString(), roots)) }.sortedBy { it.content })))
        else -> null
    }

    /** (local prefix, token) for this device's two file folders. */
    private fun roots(ctx: PlatformContext): List<Pair<String, String>> = listOfNotNull(
        runCatching { PrivateFiles.rootUri(ctx) }.getOrNull()?.trimEnd('/')?.takeIf { it.length > 8 }?.let { it to PRIVATE_TOKEN },
        runCatching { PrivateFiles.mediaRootUri(ctx) }.getOrNull()?.trimEnd('/')?.takeIf { it.length > 8 }?.let { it to MEDIA_TOKEN }
    )

    private fun tokenize(s: String, roots: List<Pair<String, String>>): String {
        var out = s
        for ((local, token) in roots) if (out.contains(local)) out = out.replace("$local/", "$token/")
        return out
    }

    private fun untokenize(s: String, roots: List<Pair<String, String>>): String {
        var out = s
        for ((local, token) in roots) if (out.contains(token)) out = out.replace("$token/", "$local/")
        return out
    }

    private fun tokenize(e: JsonElement, roots: List<Pair<String, String>>): JsonElement = mapStrings(e) { tokenize(it, roots) }
    private fun untokenize(e: JsonElement, roots: List<Pair<String, String>>): JsonElement = mapStrings(e) { untokenize(it, roots) }

    private fun mapStrings(e: JsonElement, f: (String) -> String): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { mapStrings(it.value, f) })
        is JsonArray -> JsonArray(e.map { mapStrings(it, f) })
        is JsonPrimitive -> if (e.isString) JsonPrimitive(f(e.content)) else e
        else -> e
    }
}
