package com.mediaviewer.util

import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.bodyString
import com.mediaviewer.network.isSuccessful
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The sign-in page's suggestions: accounts whose handle or name starts
 *  with what's typed, from Bluesky's public directory (no sign-in needed). */
object LoginTypeahead {
    class Account(val handle: String, val name: String, val avatar: String?)

    private val cache = HashMap<String, List<Account>>()

    suspend fun search(query: String): List<Account> {
        val q = query.trim().removePrefix("@").lowercase()
        if (q.length < 2) return emptyList()
        cache[q]?.let { return it }
        val found = runCatching {
            val r = PlainHttp.get(
                "https://public.api.bsky.app/xrpc/app.bsky.actor.searchActorsTypeahead",
                query = listOf("q" to q, "limit" to "4")
            )
            if (!r.isSuccessful) return@runCatching emptyList()
            val actors = (Json.parseToJsonElement(r.bodyString()) as? JsonObject)?.get("actors") as? JsonArray
            actors.orEmpty().mapNotNull { a ->
                val o = a as? JsonObject ?: return@mapNotNull null
                fun s(n: String) = (o[n] as? JsonPrimitive)?.contentOrNull
                val handle = s("handle")?.takeIf { it.isNotBlank() && it != "handle.invalid" } ?: return@mapNotNull null
                Account(handle, s("displayName").orEmpty().trim(), s("avatar"))
            }
        }.getOrDefault(emptyList())
        if (found.isNotEmpty()) cache[q] = found
        return found
    }
}
