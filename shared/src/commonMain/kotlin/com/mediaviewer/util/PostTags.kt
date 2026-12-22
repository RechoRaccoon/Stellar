package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The tags people put on their own posts by hand (the Tags page, after Next),
 * for feeds to be made from. Nothing to do with the on-device tagger's tags.
 *
 * Every post made in Stellar has one record in [COLLECTION] on its author's
 * PDS, under the post's own key, and its tags are in that. So one small write
 * says both that it's from Stellar and what it is, and an appview joins the
 * two by key alone. The tags are a plain list. How they're sorted on the page
 * (a community, then its styles) is only how Stellar asks for them, and isn't
 * written anywhere. See LEXICON.md.
 */
object PostTags {
    const val COLLECTION = "com.rechoraccoon.stellar.post"
    const val MAX_TAGS = 32
    const val MAX_LENGTH = 64

    val COMMUNITIES = listOf("furry", "babyfur")
    val STYLES = listOf("fursuit", "art", "virtual_reality")

    /** A community of one's own, with the styles made for it. */
    @Serializable
    data class Own(val tag: String, val styles: List<String> = emptyList())

    /** Kept on this device. */
    var own by mutableStateOf(emptyList<Own>())
        private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        own = runCatching { Json.decodeFromString<List<Own>>(UiToggles.ownPostTags()) }.getOrDefault(emptyList())
    }

    private fun save(list: List<Own>) {
        own = list
        UiToggles.saveOwnPostTags(Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Own.serializer()), list))
    }

    /** One way of writing a tag, so the same one is always the same text:
     *  small letters, no #, and _ for spaces. */
    fun clean(typed: String): String =
        typed.trim().trimStart('#').lowercase().replace(Regex("\\s+"), "_").filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(MAX_LENGTH).trim('_', '-')

    fun addCommunity(tag: String) {
        if (tag.isBlank() || tag in COMMUNITIES || own.any { it.tag == tag }) return
        save(own + Own(tag))
    }

    fun removeCommunity(tag: String) = save(own.filterNot { it.tag == tag })

    /** A new style belongs to every one of your communities picked now. */
    fun addStyle(style: String, communities: Set<String>) {
        if (style.isBlank()) return
        save(own.map { if (it.tag in communities && style !in it.styles) it.copy(styles = it.styles + style) else it })
    }

    fun removeStyle(style: String, communities: Set<String>) =
        save(own.map { if (it.tag in communities) it.copy(styles = it.styles - style) else it })

    /** The styles there are to pick from with [picked] communities. */
    fun stylesFor(picked: Set<String>): List<String> =
        ((if (COMMUNITIES.any { it in picked }) STYLES else emptyList()) + own.filter { it.tag in picked }.flatMap { it.styles }).distinct()
}
