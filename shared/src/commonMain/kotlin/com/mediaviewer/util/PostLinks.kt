package com.mediaviewer.util

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** A link in a post's words: [start] to [end] in the text, going to [url]. */
data class PostLink(val start: Int, val end: Int, val url: String)

/**
 * The links in a post's [text]: its link facets (Bluesky's, which say where a
 * shortened link really goes), and any web address written out that no facet
 * covers.
 */
object PostLinks {
    private const val LINK_FACET = "app.bsky.richtext.facet#link"
    private val BARE = Regex("""https?://[^\s<>"]+[^\s<>".,;:!?)\]}'”’]""")

    fun of(text: String, facets: List<JsonElement>?): List<PostLink> {
        val found = ArrayList<PostLink>()
        if (!facets.isNullOrEmpty()) {
            // UTF-8 byte offset → UTF-16 index.
            val byteToChar = HashMap<Int, Int>()
            var b = 0
            var i = 0
            while (i < text.length) {
                byteToChar[b] = i
                val cp = if (text[i].isHighSurrogate() && i + 1 < text.length) 2 else 1
                b += text.substring(i, i + cp).encodeToByteArray().size
                i += cp
            }
            byteToChar[b] = text.length
            facets.forEach { f ->
                val o = f as? JsonObject ?: return@forEach
                val idx = o["index"] as? JsonObject ?: return@forEach
                val link = (o["features"] as? JsonArray)?.firstOrNull {
                    ((it as? JsonObject)?.get("\$type") as? JsonPrimitive)?.content == LINK_FACET
                } as? JsonObject ?: return@forEach
                val url = (link["uri"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return@forEach
                val start = byteToChar[(idx["byteStart"] as? JsonPrimitive)?.intOrNull ?: return@forEach] ?: return@forEach
                val end = byteToChar[(idx["byteEnd"] as? JsonPrimitive)?.intOrNull ?: return@forEach] ?: return@forEach
                if (end > start) found += PostLink(start, end, url)
            }
        }
        BARE.findAll(text).forEach { m ->
            if (found.none { m.range.first < it.end && m.range.last + 1 > it.start }) found += PostLink(m.range.first, m.range.last + 1, m.value)
        }
        return found.sortedBy { it.start }
    }
}
