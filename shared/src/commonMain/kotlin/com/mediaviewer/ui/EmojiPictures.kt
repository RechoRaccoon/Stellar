package com.mediaviewer.ui

import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.isSuccessful
import coil3.PlatformContext
import com.mediaviewer.platform.synchronizedCompat
import com.mediaviewer.util.MemoryPressure
import com.mediaviewer.worker.BlueskyBlobResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import com.mediaviewer.platform.ioDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * Everyone's emoji pictures, kept on the device by the id of their contents
 * (which never changes: another picture has another id). They come from their
 * owner's own server, which takes a lookup and a slow download for each, and a
 * moving one used to be downloaded again every time it came on screen. Now
 * that happens once.
 *
 * On the device they're in the pictures' own cache, so they go when that's
 * cleared and never take more room than it has.
 */
internal object EmojiPictures {
    /** At most this many bytes stay in memory: shown again, they're there from the first frame. */
    private const val KEPT_BYTES = 4_000_000
    private val memory = LinkedHashMap<String, ByteArray>()
    private var memoryBytes = 0
    /** Being read right now: the same emoji in many places is asked for once. */
    private val reading = HashMap<String, Deferred<ByteArray?>>()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    init { MemoryPressure.register { synchronizedCompat(memory) { memory.clear(); memoryBytes = 0 } } }

    /** The picture if it's in memory. */
    fun now(cid: String): ByteArray? = synchronizedCompat(memory) {
        memory.remove(cid)?.also { memory[cid] = it }
    }

    /** Your own, as it's uploaded: there's nothing to download then. */
    fun keep(context: PlatformContext, cid: String, bytes: ByteArray) {
        remember(cid, bytes)
        scope.async { store(context, cid, bytes) }
    }

    suspend fun load(context: PlatformContext, did: String, cid: String): ByteArray? {
        now(cid)?.let { return it }
        val job = synchronizedCompat(reading) {
            reading.getOrPut(cid) {
                scope.async {
                    try {
                        val bytes = stored(context, cid) ?: download(did, cid)?.also { store(context, cid, it) }
                        bytes?.also { remember(cid, it) }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    } finally {
                        synchronizedCompat(reading) { reading.remove(cid) }
                    }
                }
            }
        }
        return job.await()
    }

    private suspend fun download(did: String, cid: String): ByteArray? =
        PlainHttp.get(BlueskyBlobResolver.resolveBlobUrl(did, cid)).takeIf { it.isSuccessful }?.body?.takeIf { it.isNotEmpty() }

    private fun remember(cid: String, bytes: ByteArray) = synchronizedCompat(memory) {
        memory.remove(cid)?.let { memoryBytes -= it.size }
        memory[cid] = bytes
        memoryBytes += bytes.size
        while (memoryBytes > KEPT_BYTES && memory.size > 1) {
            val oldest = memory.keys.first()
            memory.remove(oldest)?.let { memoryBytes -= it.size }
        }
    }

    private fun keyOf(cid: String) = "emoji:$cid"

    private fun stored(context: PlatformContext, cid: String): ByteArray? = runCatching {
        val disk = coil3.SingletonImageLoader.get(context).diskCache ?: return null
        val found = disk.openSnapshot(keyOf(cid)) ?: return null
        try { disk.fileSystem.read(found.data) { readByteArray() }.takeIf { it.isNotEmpty() } } finally { found.close() }
    }.getOrNull()

    private fun store(context: PlatformContext, cid: String, bytes: ByteArray) {
        runCatching {
            val disk = coil3.SingletonImageLoader.get(context).diskCache ?: return
            val editor = disk.openEditor(keyOf(cid)) ?: return
            try {
                disk.fileSystem.write(editor.data) { write(bytes) }
                // (Both of an entry's files have to be there.)
                disk.fileSystem.write(editor.metadata) { }
                editor.commit()
            } catch (e: Exception) {
                runCatching { editor.abort() }
            }
        }
    }
}
