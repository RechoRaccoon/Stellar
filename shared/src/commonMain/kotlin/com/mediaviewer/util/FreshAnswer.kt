package com.mediaviewer.util

import com.mediaviewer.model.MediaItem
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.synchronizedCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** An ISO time in ms, however it's written; null if it isn't one. */
internal fun isoMs(text: String?): Long? {
    if (text.isNullOrBlank()) return null
    return runCatching { com.mediaviewer.platform.parseIsoInstantMillis(text) }.getOrNull()
        ?: runCatching { com.mediaviewer.platform.parseIsoOffsetDateTimeMillis(text) }.getOrNull()
}

/**
 * The same feed, asked for twice in a row, can be answered from two places, one
 * of them behind the other. Whichever answered last used to be shown, so
 * a refresh could go back in time: posts that were just there were gone, and the
 * next refresh brought them back.
 *
 * So the newest post each feed was seen with is remembered. A first page that's
 * older than that is asked for again, a few times, and the newest of the answers
 * is the one that's used.
 *
 * Only for feeds in the order of time. One that's put together some other way
 * (Discover, For You) has no newest post to go by.
 */
object FreshAnswer {
    /** How long to wait before asking again, each time. */
    private val WAITS = longArrayOf(150, 300, 600)
    private const val MOST = 400
    private val seen = HashMap<String, Long>()

    /** The newest of [times] (as the feed has them, first one first); null if
     *  they aren't in the order of time. */
    internal fun newest(times: List<Long>, now: Long): Long? {
        // (A repost or a pinned post may be out of its place.)
        if (times.size > 2 && times.zipWithNext().count { (a, b) -> a >= b } < (times.size - 1) * 0.8) return null
        // (A post can say it's from the future.)
        return times.maxOfOrNull { minOf(it, now) } ?: 0L
    }

    /**
     * Which of [shown] are newer than all of [read], another reading of the same
     * thing: either they were deleted, or the answer is from a server that's
     * behind. (Which of the two has to be asked about each: see
     * MainViewModel.stillNewest.) None if [read] isn't in the order of time.
     */
    fun ahead(shown: List<MediaItem>, read: List<MediaItem>, now: Long = currentTimeMillis()): List<MediaItem> {
        fun at(item: MediaItem) = isoMs(item.repostedAt ?: item.createdAt)?.let { minOf(it, now) }
        val times = read.mapNotNull(::at)
        if (times.isEmpty()) return emptyList()
        val newest = newest(times, now) ?: return emptyList()
        val there = read.mapTo(HashSet()) { it.id }
        return shown.filter { it.id !in there && (at(it) ?: 0L) > newest }.take(25)
    }

    /** What [read] answers for the first page of [key]. [timesOf]: when each
     *  post of an answer is from; null if it failed. */
    suspend fun <T> of(key: String, timesOf: (T) -> List<Long>?, read: suspend () -> T): T {
        var best = read()
        var at = timesOf(best)?.let { newest(it, currentTimeMillis()) } ?: return best
        val known = synchronizedCompat(seen) { seen[key] }
        if (known != null && at < known) for (wait in WAITS) {
            delay(wait)
            val again = try { read() } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
            val then = timesOf(again)?.let { newest(it, currentTimeMillis()) } ?: continue
            if (then > at) { best = again; at = then }
            if (at >= known) break
        }
        // (Older every time: that newest post is gone.)
        remember(key, at)
        return best
    }

    /** [posts] of [key] are on screen from the last time the app was open. */
    fun shown(key: String, posts: List<MediaItem>) {
        if (posts.isEmpty() || synchronizedCompat(seen) { key in seen }) return
        newest(posts.mapNotNull { isoMs(it.repostedAt ?: it.createdAt) }, currentTimeMillis())?.let { remember(key, it) }
    }

    /** One of its posts was just deleted here. */
    fun forget(key: String) { synchronizedCompat(seen) { seen.remove(key) } }

    private fun remember(key: String, at: Long) = synchronizedCompat(seen) {
        if (at <= 0L) seen.remove(key) else { if (seen.size > MOST) seen.clear(); seen[key] = at }
    }

    fun author(did: String) = "author|$did"
    fun list(uri: String) = "list|$uri"
    fun feed(uri: String) = "feed|$uri"
}

/**
 * Your own posts from the last few minutes. Bluesky can take a while to have a
 * new post everywhere, and until then your profile has it whatever is answered.
 */
object JustPosted {
    private const val KEPT_MS = 15 * 60_000L
    private val posts = ArrayList<Pair<Long, MediaItem>>()

    fun add(item: MediaItem) = synchronizedCompat(posts) {
        posts.removeAll { it.second.postUri == item.postUri }
        posts.add(currentTimeMillis() to item)
        Unit
    }

    fun forget(uris: Collection<String>) = synchronizedCompat(posts) { posts.removeAll { it.second.postUri in uris }; Unit }

    /** [read], [did]'s newest posts, with those that are missing in their place. */
    fun joined(did: String, read: List<MediaItem>): List<MediaItem> {
        val now = currentTimeMillis()
        val missing = synchronizedCompat(posts) {
            posts.removeAll { now - it.first > KEPT_MS }
            posts.map { it.second }.filter { p -> p.author.did == did && read.none { it.postUri == p.postUri } }
        }
        if (missing.isEmpty()) return read
        val out = ArrayList(read)
        for (post in missing) {
            val at = isoMs(post.createdAt) ?: now
            val place = out.indexOfFirst { (isoMs(it.createdAt) ?: 0L) < at }
            if (place < 0) out.add(post) else out.add(place, post)
        }
        return out
    }
}
