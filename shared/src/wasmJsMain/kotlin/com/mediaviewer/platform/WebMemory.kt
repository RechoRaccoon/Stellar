package com.mediaviewer.platform

/**
 * Keeps the web version's picture memory from piling up until the tab
 * crashes.
 *
 * Every decoded picture lives in Skia's memory, and Skia frees one only
 * after the browser's garbage collector has found the small Kotlin object
 * that stands for it (a FinalizationRegistry). The browser decides when to
 * collect by how much *its own* heap grows — and Stellar's own objects are
 * small — so it hardly ever did, while each swipe decoded several more
 * pictures into Skia. The page got slower as that memory grew (a browser
 * page's memory never shrinks), then the browser closed it.
 *
 * So: what's decoded is counted ([allocated]), and after enough of it a
 * collection is brought on by briefly allocating throwaway memory the
 * browser does count ([collect]). If the memory gets large anyway, every
 * cache that can be rebuilt is emptied too ([MemoryPressure]).
 */
object WebMemory {
    /** Decoded since the last collection. */
    private var sinceCollect = 0L
    private var collectScheduled = false
    private var watching = false

    /** About how much new picture memory brings on a collection. */
    private const val COLLECT_EVERY = 96L * 1024 * 1024

    /** Skia's memory size past which caches are emptied as well. */
    private const val HIGH_WATER = 1_200L * 1024 * 1024

    /** [bytes] of pixels were just decoded into Skia's memory. */
    fun allocated(bytes: Long) {
        if (bytes <= 0) return
        sinceCollect += bytes
        if (sinceCollect >= COLLECT_EVERY) scheduleCollect()
        if (!watching) startWatching()
    }

    private fun scheduleCollect() {
        if (collectScheduled) return
        collectScheduled = true
        // (Not in the middle of a decode or a frame: on its own turn.)
        setTimeoutMs(0) {
            collectScheduled = false
            sinceCollect = 0
            collect()
        }
    }

    /** Holds the throwaway allocations so they can't be optimised away. */
    private var sink: Any? = null

    /** Brings on a full collection: 48 MB of short-lived arrays push the
     *  browser's heap past the point where it collects, and that collection
     *  is what lets Skia free every picture nothing uses any more. */
    fun collect() {
        repeat(48) { sink = ByteArray(1 shl 20) }
        sink = null
    }

    private var lastSize = 0L

    /** Every 15 s: if Skia's memory has grown past [HIGH_WATER] since the
     *  last look, let go of the caches (pictures come back from the
     *  browser's cache) and collect. (It never shrinks, so only growth
     *  counts — otherwise caches would be emptied every time.) */
    private fun startWatching() {
        watching = true
        fun tick() {
            val size = runCatching { skiaHeapBytes(loadedWasm).toLong() }.getOrDefault(0L)
            val grew = size > lastSize
            lastSize = size
            if (size > HIGH_WATER && grew) {
                com.mediaviewer.util.MemoryPressure.release()
                collect()
            }
            setTimeoutMs(15_000) { tick() }
        }
        setTimeoutMs(15_000) { tick() }
    }
}

private fun skiaHeapBytes(module: JsAny): Double = js("(module.HEAPU8 ? module.HEAPU8.length : 0)")
