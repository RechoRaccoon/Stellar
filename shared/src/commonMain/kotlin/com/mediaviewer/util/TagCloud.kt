package com.mediaviewer.util

import androidx.compose.runtime.mutableStateMapOf
import com.mediaviewer.json.StellarJson
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.sharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Tags that are everyone's: what people say is in a post, whoever's it is.
 *
 * What somebody adds, and votes on, is one record of theirs per post
 * ([COLLECTION]); what their AI tagger found is many posts in one ([AI]), so
 * tagging a thousand likes is a few writes. The AppView adds everybody's up
 * once a day (appview/src/tags.js), and search asks it. See LEXICON.md.
 */
object TagCloud {
    const val COLLECTION = "com.rechoraccoon.stellar.tags"
    const val AI = "com.rechoraccoon.stellar.aiTags"
    /** What's shared of posts that were only viewed: nothing (a like is
     *  public already, but who looked at what isn't). */
    private const val SHARE_VIEWED = false

    /** What this account says of one post. */
    data class Said(val add: Set<String> = emptySet(), val up: Set<String> = emptySet(), val down: Set<String> = emptySet()) {
        val nothing: Boolean get() = add.isEmpty() && up.isEmpty() && down.isEmpty()
        fun adding(tag: String) = Said(add + tag, up - tag, down - tag)
        /** A tag of your own is just gone; anyone else's gets your vote against it. */
        fun removing(tag: String) = if (tag in add) copy(add = add - tag) else voting(tag, false)
        fun voting(tag: String, good: Boolean?) = Said(add, if (good == true) up + tag else up - tag, if (good == false) down + tag else down - tag)
    }

    /** The server's side, set by the ViewModel. */
    interface Remote {
        val did: String
        /** Null: there's none. Throws when it couldn't be read. */
        suspend fun get(rkey: String): JsonObject?
        suspend fun put(collection: String, rkey: String, record: Map<String, Any>)
        suspend fun delete(rkey: String)
        /** What everyone's tags of [uri] make, most agreed on first. */
        suspend fun tags(uri: String): List<String>
    }

    var remote: Remote? = null
    var onError: ((String) -> Unit)? = null

    /** By post: what you said of it (Compose state, for the ones looked at). */
    val mine = mutableStateMapOf<String, Said>()

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val lock = Mutex()
    private val pending = HashMap<String, Job>()
    /** What the PDS has: nothing is written for a vote that was taken back. */
    private val written = HashMap<String, Said>()
    private var prefs: SharedPreferences? = null
    private var did = ""

    fun init(context: PlatformContext) { if (prefs == null) prefs = context.sharedPreferences("tag_cloud") }

    /** Another account is in use. */
    fun setAccount(now: String) {
        if (now == did) return
        did = now
        com.mediaviewer.platform.synchronizedCompat(pending) { pending.values.forEach { it.cancel() }; pending.clear() }
        scope.launch {
            lock.withLock { written.clear() }
            withContext(Dispatchers.Main) { mine.clear() }
            shareLater(FIRST_MS)
        }
    }

    /** A post's address as a record's key: "did_rkey". */
    private fun keyOf(uri: String): String? =
        uri.removePrefix("at://").split('/').takeIf { uri.startsWith("at://did:") && it.size == 3 && it[1] == "app.bsky.feed.post" }?.let { "${it[0]}_${it[2]}" }

    /** One way of writing a tag, the AppView's own (records.js, anyTag); null: it isn't one. */
    fun clean(typed: String): String? = typed.trim().removePrefix("#").lowercase().replace(Regex("\\s+"), "_")
        .takeIf { it.length in 1..64 && it[0] !in "-~@" && !it.startsWith("ai:") && !it.startsWith("user:") && it.none { c -> c.isISOControl() || c == '|' || c == '"' || c == '\\' } }

    // ── What you say ──

    private suspend fun known(uri: String): Said {
        mine[uri]?.let { return it }
        val r = remote ?: error("Not signed in")
        val v = r.get(keyOf(uri) ?: error("Not a post"))
        fun set(k: String) = (v?.get(k) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.orEmpty().toSet()
        return Said(set("add"), set("up"), set("down")).also { said ->
            written[uri] = said
            withContext(Dispatchers.Main) { mine[uri] = said }
        }
    }

    /** Everyone's tags of [uri], with what you just said already in it. */
    suspend fun load(uri: String): List<String> {
        if (remote == null || keyOf(uri) == null) return emptyList()
        val said = try { lock.withLock { known(uri) } } catch (e: CancellationException) { throw e } catch (_: Exception) { Said() }
        val all = try { remote?.tags(uri) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }.orEmpty()
        return (all + said.add).distinct() - said.down
    }

    /** Changes what you say of [uri]: there at once, written a moment later, so
     *  a few taps are one write. */
    fun change(uri: String, how: (Said) -> Said) {
        val key = keyOf(uri) ?: return
        val of = did
        scope.launch {
            try {
                lock.withLock { if (of == did) { val now = how(known(uri)); withContext(Dispatchers.Main) { mine[uri] = now } } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                onError?.invoke("Couldn't save the tag: ${e.message ?: "unknown error"}")
                return@launch
            }
            com.mediaviewer.platform.synchronizedCompat(pending) {
                if (of != did) return@synchronizedCompat
                pending.remove(uri)?.cancel()
                pending[uri] = scope.launch { delay(2_500); write(uri, key) }
            }
        }
    }

    private suspend fun write(uri: String, key: String) {
        val r = remote ?: return
        val said = mine[uri] ?: return
        val before = lock.withLock { written[uri] ?: Said() }
        if (said == before) return
        var last: Throwable? = null
        for (attempt in 0 until 3) {
            if (!PrivateSync.WriteBudget.take(1)) { last = IllegalStateException("Too many writes this hour"); break }
            last = try {
                if (said.nothing) r.delete(key) else r.put(COLLECTION, key, buildMap {
                    put("\$type", COLLECTION)
                    put("post", uri)
                    if (said.add.isNotEmpty()) put("add", said.add.toList())
                    if (said.up.isNotEmpty()) put("up", said.up.toList())
                    if (said.down.isNotEmpty()) put("down", said.down.toList())
                    put("createdAt", com.mediaviewer.platform.nowIsoString())
                })
                null
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e }
            if (last == null) break
            delay(4_000L * (attempt + 1))
        }
        if (last == null) lock.withLock { written[uri] = said } else onError?.invoke("Couldn't save the tag: ${last.message ?: "unknown error"}")
    }

    // ── What the AI tagger found ──

    /** [waiting]: to be written. [viewed]: found in a post that was only
     *  viewed; it's shared if that post is liked. */
    @Serializable
    private data class Found(val waiting: Map<String, List<String>> = emptyMap(), val viewed: Map<String, List<String>> = emptyMap())

    private const val POSTS = 100
    /** (A PDS takes 150 KB in one request.) */
    private const val LETTERS = 90_000
    private const val FIRST_MS = 60_000L
    private const val WAIT_MS = 10 * 60_000L
    private const val VIEWED_KEPT = 300
    private val foundLock = Mutex()
    private val shareLock = Mutex()
    private var sharing: Job? = null

    private fun read(): Found = runCatching { prefs?.getString("found:$did", null)?.let { StellarJson.default.decodeFromString<Found>(it) } }.getOrNull() ?: Found()
    private fun keep(f: Found) { prefs?.edit()?.putString("found:$did", StellarJson.default.encodeToString(Found.serializer(), f))?.apply() }

    /** The tagger looked at [uri] and found [tags], best first. */
    suspend fun found(uri: String, tags: List<String>, liked: Boolean) {
        if (keyOf(uri) == null || did.isBlank()) return
        val list = tags.mapNotNull { clean(it) }.distinct().take(200).ifEmpty { return }
        val many = foundLock.withLock {
            val f = read()
            val now = if (liked || SHARE_VIEWED) f.copy(waiting = f.waiting + (uri to list), viewed = f.viewed - uri)
                else f.copy(viewed = (f.viewed - uri + (uri to list)).entries.toList().takeLast(VIEWED_KEPT).associate { it.key to it.value })
            keep(now)
            now.waiting.size
        }
        if (many > 0) shareLater(if (many >= POSTS) 0 else WAIT_MS)
    }

    /** [uri] was liked: what was found in it before can be shared now. */
    suspend fun liked(uri: String) {
        val list = foundLock.withLock { read().viewed[uri] } ?: return
        found(uri, list, liked = true)
    }

    private fun shareLater(ms: Long) {
        if (ms == 0L) { scope.launch { share() }; return }
        com.mediaviewer.platform.synchronizedCompat(pending) {
            if (sharing?.isActive != true) sharing = scope.launch { delay(ms); share() }
        }
    }

    private suspend fun share() = shareLock.withLock {
        while (true) {
            val r = remote ?: return@withLock
            val of = did
            // (Who may not tag keeps what was found, for when they may again.)
            if (of.isBlank() || r.did != of || Moderation.stops(ModLimit.TAGGING)) return@withLock
            val some = LinkedHashMap<String, List<String>>()
            var letters = 0
            for ((uri, tags) in foundLock.withLock { read() }.waiting) {
                letters += uri.length + tags.sumOf { it.length + 3 } + 30
                if (some.size == POSTS || some.isNotEmpty() && letters > LETTERS) break
                some[uri] = tags
            }
            if (some.isEmpty() || !PrivateSync.WriteBudget.take(1)) return@withLock
            val ok = try {
                r.put(AI, newKey(), mapOf(
                    "\$type" to AI, "tagger" to com.mediaviewer.tagging.AiTaggers.CURRENT.removePrefix(com.mediaviewer.tagging.AiTaggers.PREFIX),
                    "posts" to some.map { (uri, tags) -> mapOf("uri" to uri, "tags" to tags) }, "createdAt" to com.mediaviewer.platform.nowIsoString()
                ))
                true
            } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            // (Tried again with the next one found, or the next start.)
            if (!ok || of != did) return@withLock
            foundLock.withLock { val f = read(); keep(f.copy(waiting = f.waiting.filterNot { some[it.key] == it.value })) }
        }
    }

    /** A record's key, by the time (atproto's TID). */
    private fun newKey(): String {
        var n = (currentTimeMillis() * 1000 shl 10) or kotlin.random.Random.nextLong(1024)
        val out = CharArray(13)
        for (i in 12 downTo 0) { out[i] = "234567abcdefghijklmnopqrstuvwxyz"[(n and 31).toInt()]; n = n shr 5 }
        return out.concatToString()
    }
}
