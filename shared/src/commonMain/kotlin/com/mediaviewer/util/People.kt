package com.mediaviewer.util

import androidx.compose.runtime.mutableStateMapOf
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.platform.currentTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Whoever is on a Profile Stack (see [LocalFeed.isProfiles]), as they are now:
 *  a stack only keeps who they are, not their picture or their names. */
object People {
    private val known = mutableStateMapOf<String, AuthorInfo>()
    /** Whether each was read the last time it was asked for. (One that was, but
     *  isn't in [known], is gone.) */
    private val answered = mutableStateMapOf<String, Boolean>()
    private val readAt = HashMap<String, Long>()
    private const val KEEP = 5 * 60_000L

    /** Asks Bluesky for them (set by the ViewModel); null: it couldn't be asked. */
    var read: (suspend (List<String>) -> List<AuthorInfo>?)? = null

    /** Those of [dids] there's something to show of, in their order. */
    fun of(dids: List<String>): List<AuthorInfo> = dids.mapNotNull { known[it] }
    fun loading(dids: List<String>): Boolean = dids.any { it !in known && it !in answered }
    fun failed(dids: List<String>): Boolean = dids.any { it !in known && answered[it] == false }

    /** What was there last time, until it's been read again. */
    fun seed(all: List<AuthorInfo>) = all.forEach { if (it.did !in known) known[it.did] = it }

    /** Reads those of [dids] that aren't, or not lately ([again]: all of them). On the main thread. */
    suspend fun load(dids: List<String>, again: Boolean = false) {
        val now = currentTimeMillis()
        val old = dids.filter { again || now - (readAt[it] ?: 0L) > KEEP }
        if (old.isEmpty()) return
        // (Asked for once, however many stacks they're on.)
        old.forEach { readAt[it] = now }
        var found: List<AuthorInfo>? = null
        try { found = read?.invoke(old) } finally { if (found == null) old.forEach { readAt.remove(it) } }
        withContext(Dispatchers.Main) {
            found?.forEach { known[it.did] = it }
            old.forEach { answered[it] = found != null }
        }
    }
}
