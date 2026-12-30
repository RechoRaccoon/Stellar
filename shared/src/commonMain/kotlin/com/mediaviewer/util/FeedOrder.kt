package com.mediaviewer.util

/**
 * Sort on a feed you made: all of it, not only what's been read. That takes a
 * list of every post in it, which there is for tags (the AppView's) and for
 * people (their own posts), and for folders. A feed with anything else in it has no
 * Sort ([sortable]). It's only how the feed is looked at: the feed itself, and
 * everyone else's view of it, stay as they are.
 */
object FeedOrder {
    /** The number in the Sort menu (0 most liked, 1 most reposted, 2 most
     *  saved, 3 most comments, 4 newest, 5 oldest) a feed starts with. (Those
     *  from before the feed creator was a popup can have one of their own.) */
    fun of(sort: String?): Int = when (sort) { "likes" -> 0; "reposts" -> 1; "replies" -> 3; "oldest" -> 5; else -> 4 }

    /** What there's a whole list of. */
    private val WHOLE = setOf("tag", "account", FeedQuery.ACCOUNT_BUT, "folder", "publicFolder")

    fun sortable(feed: LocalFeed?): Boolean =
        feed != null && !feed.reposts && FeedQuery.apart(feed.sources).let { all -> all.isNotEmpty() && all.all { it.kind in WHOLE } }

    /** When a post was made, by its link: its key counts up with time. */
    private fun keyOf(uri: String): String = uri.substringAfterLast('/')

    /** Every one of [uris], in [sort]'s order. [count]: that number of a post. */
    fun order(uris: Collection<String>, sort: Int, count: (String) -> Int): List<String> {
        val newest = uris.distinct().sortedByDescending(::keyOf)
        return when (sort) { 4 -> newest; 5 -> newest.reversed(); else -> newest.map { it to count(it) }.sortedByDescending { it.second }.map { it.first } }
    }
}
