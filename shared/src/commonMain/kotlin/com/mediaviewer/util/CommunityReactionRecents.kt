package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.json.JSONArray
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.sharedPreferences

/**
 * The Communities message menu's top row: the reactions you used last,
 * newest first, per account (custom emoji are numbered per account's
 * library). An emoji is itself; one of your custom emoji is "custom:<id>".
 */
object CommunityReactionRecents {
    private const val PREFS = "community_reaction_recents"
    private const val MAX = 6
    private const val CUSTOM = "custom:"

    private var prefs: SharedPreferences? = null
    private var loadedFor: String? = null

    /** Newest first — Compose state. */
    var recents by mutableStateOf<List<String>>(emptyList())
        private set

    fun ensureLoaded(context: PlatformContext, did: String) {
        if (prefs != null && loadedFor == did) return
        val p = prefs ?: context.sharedPreferences(PREFS).also { prefs = it }
        loadedFor = did
        recents = runCatching {
            val arr = JSONArray(p.getString(did, "[]") ?: "[]")
            (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun customKey(entry: EmojiEntry): String = CUSTOM + entry.id

    /** The custom emoji's id in [key]; null for a plain emoji. */
    fun customId(key: String): Int? = key.takeIf { it.startsWith(CUSTOM) }?.removePrefix(CUSTOM)?.toIntOrNull()

    fun record(key: String) {
        val did = loadedFor ?: return
        recents = (listOf(key) + recents.filterNot { it == key }).take(MAX)
        val arr = JSONArray()
        recents.forEach { arr.put(it) }
        prefs?.edit()?.putString(did, arr.toString())?.apply()
    }
}
