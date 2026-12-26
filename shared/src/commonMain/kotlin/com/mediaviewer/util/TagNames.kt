package com.mediaviewer.util

import com.mediaviewer.network.AppView
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.synchronizedCompat

/**
 * The tags there are, for what's suggested while typing: every tag anyone put
 * on a post, by any of its names. The AppView is asked once for each first two
 * letters, and what comes after them is looked up here, so typing a word is one
 * question, not one for every letter.
 */
object TagNames {
    /** Asks the AppView; null: it couldn't be. Set by the ViewModel. */
    var ask: (suspend (start: String) -> AppView.TagsAnswer?)? = null

    private const val FRESH_MS = 10 * 60_000L
    private class Known(val answer: AppView.TagsAnswer, val at: Long)
    private val known = HashMap<String, Known>()

    private fun of(start: String): AppView.TagsAnswer? =
        synchronizedCompat(known) { known[start]?.takeIf { currentTimeMillis() - it.at < FRESH_MS }?.answer }

    private suspend fun load(start: String): AppView.TagsAnswer? = of(start) ?: ask?.invoke(start)?.also {
        synchronizedCompat(known) { if (known.size > 200) known.clear(); known[start] = Known(it, currentTimeMillis()) }
    }

    /** What's known already for [word], or null when it has to be asked for. */
    private fun ready(word: String): AppView.TagsAnswer? {
        for (n in 1..word.length) { val a = of(word.take(n)) ?: continue; if (n == word.length || !a.more) return a }
        return null
    }

    /** A link was made or taken back. */
    fun forget() = synchronizedCompat(known) { known.clear() }

    /** The tags [typed] can be the start of, most used first (but the very
     *  word comes before all), each with only the names that it is. Those only
     *  an AI ever found are among them only while Show AI Tag Result is on. */
    suspend fun suggest(typed: String, most: Int = 8): List<AppView.Tag> {
        val word = TagCloud.clean(typed) ?: return emptyList()
        val answer = ready(word) ?: load(word.take(2))?.takeIf { !it.more || word.length <= 2 } ?: load(word) ?: return emptyList()
        return answer.tags.mapNotNull { t ->
            val names = t.names.filter { it.startsWith(word) }
            val finds = t.finds.filter { it.startsWith(word) }
            if (t.tag.startsWith(word)) t.copy(names = emptyList(), finds = emptyList())
            else if (names.isNotEmpty() || finds.isNotEmpty()) t.copy(names = names, finds = finds.takeIf { names.isEmpty() }.orEmpty()) else null
        }
            .let { found ->
                // (AI-only tags, and the extra posts only an AI found, stay out
                // of every suggestion while that setting is off.)
                if (UiToggles.aiTagResults) found.map { it.copy(posts = it.posts + it.ai) }.sortedByDescending { it.posts }
                else found.filter { it.posts > 0 || it.ai == 0 }.map { it.copy(ai = 0) }
            }
            .sortedByDescending { it.tag == word || word in it.names }.take(most)
    }

    /** What [tag] is really called, when it's another name of something. */
    suspend fun official(tag: String): AppView.Tag? = suggest(tag, 20).firstOrNull { it.tag == tag || tag in it.names }

    /** The tag [words] most likely means: that very one, or the most used of
     *  those it could be the start of. */
    suspend fun guess(words: String): String? = suggest(words, 1).firstOrNull()?.tag

    /** What comes with [tag], as far as is known here. */
    fun addedBy(tag: String): List<String> = synchronizedCompat(known) { known.values.firstNotNullOfOrNull { k -> k.answer.tags.firstOrNull { it.tag == tag && it.adds.isNotEmpty() } } }?.adds.orEmpty()
}
