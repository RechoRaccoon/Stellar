package com.mediaviewer.util

import com.mediaviewer.tagging.TagAliases

/**
 * What a feed shows, as it's typed in the feed creator: tags and people, a
 * space between them, the way e621 does it.
 *
 *   wolf snow      posts with both
 *   -cat           none with that
 *   ~dog ~bear     either of them is enough
 *   @someone       only theirs ("-" and "~" work the same)
 *
 * Nobody posts another's post, so two people without a mark mean either one.
 *
 * It's kept with people by their DID ([TagAliases.ACCOUNT_PREFIX]), so a new
 * handle doesn't break a feed. One question to the AppView can't be all of
 * this (someone's posts, tagged or not, for one), so it's taken apart into
 * [Part]s, each something that can be read by itself, and a feed is all of them.
 */
object FeedQuery {
    /** One word: its [mark] ('-', '~' or none), and the rest. */
    data class Word(val mark: Char?, val text: String) {
        val person: Boolean get() = text.startsWith("@") || isHandle(text)
        override fun toString() = (mark?.toString() ?: "") + text
    }

    // (A whole handle is one without its @ too: no tag has a dot between two names.)
    private val HANDLE = Regex("[a-z0-9][a-z0-9-]*(\\.[a-z0-9][a-z0-9-]*)*\\.[a-z][a-z0-9-]+")
    fun isHandle(text: String): Boolean = HANDLE.matches(text)

    fun word(typed: String): Word {
        val mark = typed.firstOrNull()?.takeIf { it == '-' || it == '~' }
        return Word(mark, if (mark == null) typed else typed.drop(1))
    }

    fun words(typed: String): List<Word> = typed.trim().lowercase().split(Regex("\\s+")).map(::word).filter { it.text.isNotEmpty() && it.text != "@" }

    /** Whether there's anything to look for: only leaving things out isn't enough. */
    fun finds(words: List<Word>): Boolean = words.any { it.mark != '-' }

    /** Posts [by] someone (or by anyone) with [all] of these, [any] of those if
     *  there are some, and [none] of the last. */
    data class Part(val by: String?, val all: List<String>, val any: List<String>, val none: List<String>, val notBy: List<String>)

    /** [kept] (people by DID) as what has to be read for it. */
    fun parts(kept: String): List<Part> {
        val words = words(kept)
        fun did(w: Word) = TagAliases.accountDid(w.text)
        fun tags(mark: Char?) = words.filter { it.mark == mark && did(it) == null }.map { it.text }.distinct()
        fun people(mark: Char?) = words.filter { it.mark == mark }.mapNotNull(::did).distinct()
        val all = tags(null); val any = tags('~'); val none = tags('-')
        val by = people(null); val byAny = people('~'); val notBy = people('-')
        val out = ArrayList<Part>()
        // One of the "~" is someone: all of theirs fit, and so does whatever has one of the "~" tags.
        for (did in if (by.isEmpty()) byAny else byAny.filter { it in by }) out += Part(did, all, emptyList(), none, notBy)
        if (byAny.isEmpty() || any.isNotEmpty()) for (did in by.ifEmpty { listOf(null) }) out += Part(did, all, any, none, notBy)
        return out.filter { p -> if (p.by != null) p.by !in p.notBy else p.all.isNotEmpty() || p.any.isNotEmpty() }
            .map { if (it.by == null) it else it.copy(notBy = emptyList()) }.distinct()
    }

    /** Someone's posts but for those with a tag: only made here, never kept. */
    const val ACCOUNT_BUT = "accountBut"

    /** One part as a source of its own. */
    private fun source(p: Part): LocalFeedSource = when {
        p.all.isNotEmpty() || p.any.isNotEmpty() -> LocalFeedSource("tag", (
            p.all + p.any.map { "~$it" } + p.none.map { "-$it" } +
                listOfNotNull(p.by?.let { TagAliases.ACCOUNT_PREFIX + it }) + p.notBy.map { "-" + TagAliases.ACCOUNT_PREFIX + it }
            ).joinToString(" "))
        p.none.isEmpty() -> LocalFeedSource("account", p.by!!)
        else -> LocalFeedSource(ACCOUNT_BUT, p.by!!, p.none.joinToString(" "))
    }

    /** [sources] with every search taken apart into what it's read from. */
    fun apart(sources: List<LocalFeedSource>): List<LocalFeedSource> =
        sources.flatMap { if (it.kind == "search") parts(it.value).map(::source) else listOf(it) }.distinctBy { it.kind + it.value + it.label.takeIf { _ -> it.kind == ACCOUNT_BUT } }

    /** What's kept of [kept], shown as [label]. (As a tag or an account when
     *  that's all it is: versions before this know those.) */
    fun toSource(kept: String, label: String): LocalFeedSource? {
        val parts = parts(kept)
        val one = parts.singleOrNull()?.let(::source)?.takeIf { it.kind != ACCOUNT_BUT }
        return if (parts.isEmpty()) null else one?.copy(label = label) ?: LocalFeedSource("search", kept, label)
    }

    /** A feed's [sources] as [words] (people by DID), and what can't be
     *  written as any ([rest]: a list, a hashtag, a folder, from before). */
    class Written(val words: String, val rest: List<LocalFeedSource>)

    private fun keptAs(s: LocalFeedSource): String? = when (s.kind) {
        "search", "tag" -> s.value
        "account" -> TagAliases.ACCOUNT_PREFIX + s.value
        else -> null
    }

    fun written(sources: List<LocalFeedSource>): Written {
        val (can, rest) = sources.partition { keptAs(it) != null }
        val each = can.map { keptAs(it)!!.trim() }.filter { it.isNotEmpty() }
        if (each.size <= 1) return Written(each.firstOrNull().orEmpty(), rest)
        // (Several were always any of them. Only single words can be said that way.)
        val simple = each.filter { ' ' !in it && word(it).mark == null }
        if (simple.size < each.size) return Written(each.first(), can.drop(1) + rest)
        return Written(simple.joinToString(" ") { "~$it" }, rest)
    }

    /** Everyone [sources] name (their DIDs), in order. */
    fun people(sources: List<LocalFeedSource>): List<String> =
        sources.flatMap { words(keptAs(it).orEmpty()) }.filter { it.mark != '-' }.mapNotNull { TagAliases.accountDid(it.text) }.distinct()

    /** The people in [sources], in the order of [dids]. */
    fun arranged(sources: List<LocalFeedSource>, dids: List<String>): List<LocalFeedSource> {
        val names = handles(sources)
        return listOfNotNull(toSource(dids.joinToString(" ") { TagAliases.ACCOUNT_PREFIX + it }, dids.joinToString(" ") { "@" + (names[it] ?: it) }))
    }

    /** Whose handle is whose, out of what a source was shown as last time. */
    fun handles(sources: List<LocalFeedSource>): Map<String, String> {
        val out = HashMap<String, String>()
        for (s in sources) {
            val kept = words(keptAs(s) ?: continue); val shown = words(s.label)
            if (kept.size != shown.size) continue
            kept.zip(shown).forEach { (k, l) -> TagAliases.accountDid(k.text)?.let { did -> if (l.text.startsWith("@")) out[did] = l.text.drop(1) } }
        }
        return out
    }
}
