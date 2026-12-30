package com.mediaviewer.util

import com.mediaviewer.json.StellarJson
import com.mediaviewer.platform.ioDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Folders used to be public if you wanted: one [COLLECTION] record each, on
 * your PDS, for anyone to see. They're private now, all of them. What's
 * left of the public ones is moved ([retire]): into your private folders first,
 * and only once those are known to be in your private space is the public copy
 * deleted. Nothing writes these records anymore.
 *
 * Somebody else's can still be there (they haven't updated), and a feed of
 * yours may have been made of one: those are still read ([load]).
 */
object PublicFolders {
    const val COLLECTION = "com.rechoraccoon.stellar.folder"

    /** One public folder, as read from someone's PDS. */
    data class Folder(
        val rkey: String, val did: String, val name: String, val posts: List<String>, val cover: String?,
        val createdAt: Long, val updatedAt: Long
    )

    /** The PDS side (set by the ViewModel; null while signed out). */
    interface Remote {
        val did: String
        suspend fun delete(rkey: String)
        /** Every public folder record in [did]'s repo (its at:// URI and
         *  value), read the same way the app's other public records are. */
        suspend fun list(did: String): List<Pair<String, JsonObject>>
    }
    var remote: Remote? = null

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val byAccount = HashMap<String, List<Folder>>()

    /** Whose old data on this device has been sorted out. Not before: until then
     *  these records may be the only proof of whose it is (see
     *  LocalData.resolveLegacyData). */
    var settled: String? = null
    /** Whose public folders are all gone, this session. */
    private var retired: String? = null
    private var nextTry = 0L
    /** Deleted by you this session: not to be taken in again. */
    private val gone = com.mediaviewer.platform.concurrentSetOf<String>()

    /** You deleted a folder that may still have its public copy. */
    fun deleted(id: String) {
        val r = remote ?: return
        gone.add(id)
        scope.launch { if (PrivateSync.WriteBudget.take(1)) runCatching { r.delete(id) } }
    }

    /**
     * Your public folders become private ones. Called after each finished sync
     * of your private data; it does nothing once they're gone. [inSpace] is
     * what your private space has now: each folder's posts, by its id.
     */
    suspend fun retire(did: String, inSpace: () -> Map<String, Set<String>>) {
        val r = remote ?: return
        val now = com.mediaviewer.platform.currentTimeMillis()
        if (did.isBlank() || r.did != did || retired == did || settled != did || now < nextTry) return
        nextTry = now + 5 * 60_000L
        // (Not known what's there: nothing is touched, and it's asked again later.)
        val old = runCatching { r.list(did) }.getOrNull()?.map { (uri, value) -> folderOf(uri.substringAfterLast('/'), did, value) } ?: return
        withContext(Dispatchers.Main) { if (r.did == did) LocalData.takeInFolders(old.filterNot { it.rkey in gone }) }
        val safe = safeToDelete(old, inSpace(), gone.toSet())
        val done = HashSet<String>()
        for (id in safe) {
            if (!PrivateSync.WriteBudget.take(1)) break
            if (runCatching { r.delete(id) }.isSuccess) done += id
        }
        val left = old.map { it.rkey }.toSet() - done
        withContext(Dispatchers.Main) {
            if (r.did == did) LocalData.foldersArePrivate(LocalData.bookmarkFolders.map { it.id }.toSet() - left)
        }
        if (left.isEmpty()) retired = did
        // (The rest once the next sync has put them in the space.)
        else if (safe.size < old.size) nextTry = now + 20_000L
    }

    /** Which of [old] are all in the private space, every post of theirs. */
    internal fun safeToDelete(old: List<Folder>, inSpace: Map<String, Set<String>>, gone: Set<String>): List<String> =
        old.filter { it.rkey in gone || inSpace[it.rkey]?.containsAll(it.posts) == true }.map { it.rkey }

    /** Someone else's, from their PDS (remembered this session). */
    suspend fun load(did: String): List<Folder> {
        com.mediaviewer.platform.synchronizedCompat(byAccount) { byAccount[did] }?.let { return it }
        // (Through the app's own API client first; straight from their PDS
        // when that can't be used.)
        val list = remote?.let { r -> runCatching { r.list(did) }.getOrNull() }?.map { (uri, value) -> folderOf(uri.substringAfterLast('/'), did, value) }
            ?: runCatching { read(did) }.getOrNull()
            ?: return emptyList()
        com.mediaviewer.platform.synchronizedCompat(byAccount) { byAccount[did] = list }
        return list
    }

    /** One folder record's value as a [Folder]. */
    @OptIn(kotlin.time.ExperimentalTime::class)
    private fun folderOf(rkey: String, did: String, value: JsonObject): Folder {
        fun text(k: String) = (value[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun time(k: String) = text(k)?.let { runCatching { kotlin.time.Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: 0L
        val posts = (value["posts"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            ?.filter { it.startsWith("at://") }.orEmpty()
        return Folder(
            rkey = rkey,
            did = did, name = text("name").orEmpty().ifBlank { "Folder" }, posts = posts,
            cover = text("cover")?.takeIf { it.startsWith("https://") },
            createdAt = time("createdAt"), updatedAt = time("updatedAt")
        )
    }

    @OptIn(kotlin.time.ExperimentalTime::class)
    private suspend fun read(did: String): List<Folder> {
        val pds = com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(did)
        val out = ArrayList<Folder>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = com.mediaviewer.network.PlainHttp.get(
                "$pds/xrpc/com.atproto.repo.listRecords",
                query = listOfNotNull("repo" to did, "collection" to COLLECTION, "limit" to "100", cursor?.let { "cursor" to it })
            )
            if (resp.code !in 200..299) error("Folders ${resp.code}")
            val root = StellarJson.default.parseToJsonElement(resp.body.decodeToString()) as? JsonObject ?: break
            val records = root["records"] as? JsonArray ?: break
            for (r in records) {
                val o = r as? JsonObject ?: continue
                val value = o["value"] as? JsonObject ?: continue
                out += folderOf((o["uri"] as? JsonPrimitive)?.content.orEmpty().substringAfterLast('/'), did, value)
            }
            cursor = (root["cursor"] as? JsonPrimitive)?.content?.takeIf { records.isNotEmpty() }
        } while (cursor != null && ++pages < 10)
        return out.sortedByDescending { it.updatedAt }
    }
}
