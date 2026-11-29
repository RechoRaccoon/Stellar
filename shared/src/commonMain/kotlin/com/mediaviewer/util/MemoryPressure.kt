package com.mediaviewer.util

/**
 * What to let go of when the system says memory is short (Android's
 * onTrimMemory, iOS's memory warning). Nothing reacted to those before, so
 * a phone short on memory simply closed the app. Caches that can be
 * rebuilt register here; [release] empties them all.
 */
object MemoryPressure {
    private val releasers = ArrayList<() -> Unit>()

    fun register(release: () -> Unit) {
        com.mediaviewer.platform.synchronizedCompat(releasers) { releasers += release }
    }

    fun release() {
        val all = com.mediaviewer.platform.synchronizedCompat(releasers) { releasers.toList() }
        all.forEach { runCatching { it() } }
    }
}
