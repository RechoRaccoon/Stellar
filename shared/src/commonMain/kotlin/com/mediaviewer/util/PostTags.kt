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
 * ([Category]) is only how Stellar asks for them, and isn't written anywhere. See LEXICON.md.
 */
object PostTags {
    const val COLLECTION = "com.rechoraccoon.stellar.post"
    const val MAX_TAGS = 32
    /** A new post with media isn't posted with fewer (the owner's rule). */
    const val MIN_TAGS = 5
    const val MAX_LENGTH = 64

    /**
     * Some of the tags there are to pick from, under a name of their own.
     * Only how the page is laid out: which one a tag is in isn't written in
     * any post, and changing a tag here leaves the posts that have it alone.
     */
    @Serializable
    data class Category(val id: String, /** Empty: "My Tags". */ val name: String = "", val tags: List<String> = emptyList())

    /** What this was before there were categories: a community, and its styles. */
    @Serializable
    private data class Own(val tag: String, val styles: List<String> = emptyList())

    /** The one there always is. (Known by the same id on every device, so
     *  they add up when they sync.) */
    private const val MINE = "my"

    /** Private data, so the same on every device of the account (see
     *  LocalData.postTagCategories). */
    val categories: List<Category> get() = LocalData.postTagCategories ?: before
    private var before by mutableStateOf(listOf(Category(MINE)))
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val old = runCatching { Json.decodeFromString<List<Own>>(UiToggles.ownPostTags()) }.getOrNull().orEmpty()
        before = listOf(Category(MINE, tags = (old.map { it.tag } + old.flatMap { it.styles }).distinct()))
    }

    fun save(list: List<Category>) {
        LocalData.savePostTagCategories(list.ifEmpty { listOf(Category(MINE)) })
    }

    /** What's typed for a tag, as it's typed: small letters, and _ for spaces.
     *  (Letter for letter, so the cursor stays where it is.) */
    fun asTyped(text: String): String =
        text.map { if (it.isWhitespace()) '_' else it.lowercaseChar() }.joinToString("")

    /** One way of writing a tag, so the same one is always the same text:
     *  small letters, no #, and _ for spaces. */
    fun clean(typed: String): String =
        typed.trim().trimStart('#').lowercase().replace(Regex("\\s+"), "_").filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(MAX_LENGTH).trim('_', '-')
}
