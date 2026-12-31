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
 * tagging a thousand likes is a few writes, and private: see [share]. The AppView adds everybody's up
 * once a day (appview/src/tags.js), and search asks it. See LEXICON.md.
 */
object TagCloud {
    const val COLLECTION = "com.rechoraccoon.stellar.tags"
    const val AI = "com.rechoraccoon.stellar.aiTags"

    /** What this account says of one post. */
    data class Said(val add: Set<String> = emptySet(), val up: Set<String> = emptySet(), val down: Set<String> = emptySet(),
        /** Those of them that were said of many posts at once. */
        val many: Set<String> = emptySet()
    ) {
        val nothing: Boolean get() = add.isEmpty() && up.isEmpty() && down.isEmpty()
        fun adding(tag: String) = Said(add + tag, up - tag, down - tag, many - tag)
        /** A tag of your own is just gone; anyone else's gets your vote against it. */
        fun removing(tag: String) = if (tag in add) copy(add = add - tag, many = many - tag) else voting(tag, false)
        fun voting(tag: String, good: Boolean?) = Said(add, if (good == true) up + tag else up - tag, if (good == false) down + tag else down - tag, many - tag)
        fun atOnce(tags: Set<String>) = copy(many = many + tags.filter { it in add || it in down })
    }

    /** The server's side, set by the ViewModel. */
    interface Remote {
        val did: String
        /** Null: there's none. Throws when it couldn't be read. */
        suspend fun get(rkey: String): JsonObject?
        suspend fun put(rkey: String, record: Map<String, Any>)
        /** Into [space]. Throws when there's none. */
        suspend fun putPrivately(space: String, rkey: String, record: Map<String, Any>)
        /** Hands what an AI found to the AppView. */
        suspend fun count(key: String, posts: List<Map<String, Any>>)
        suspend fun delete(rkey: String)
        /** What everyone's tags of [uri] make, most agreed on first. */
        suspend fun tags(uri: String): com.mediaviewer.network.AppView.TaggedAnswer?
    }

    var remote: Remote? = null

    /** AI tags are only ever kept in a Space, so who has none can't have an AI
     *  tag anything. */
    val noSpace: Boolean get() = PrivateSync.state == PrivateSync.State.UNAVAILABLE
    /** It's only this sign-in, from before OAuth: a new one has Spaces. */
    val signInAgain: Boolean get() = noSpace && !com.mediaviewer.util.oauth.OAuthSessions.isOAuth(PrivateSync.account)
    var onError: ((String) -> Unit)? = null

    /** By post: what you said of it (Compose state, for the ones looked at). */
    val mine = mutableStateMapOf<String, Said>()

    /** By post: what everyone's tags make, for the ones looked at. */
    val everyones = mutableStateMapOf<String, com.mediaviewer.network.AppView.TaggedAnswer>()

    /** GET /tagged is cached at the edge for a minute, so a judge that just
     *  succeeded can come back as the old answer. These hold the decision
     *  until that cache catches up, or [JUDGED_TTL_MS] has passed. */
    internal const val JUDGED_TTL_MS = 75_000L
    private data class Judged(val ok: Boolean?, val at: Long)
    private val judged = HashMap<Pair<String, String>, Judged>()

    /** By post: what you'd said of it when it was looked at, which everyone's
     *  numbers have already. */
    val before = mutableStateMapOf<String, Said>()

    /** How many like and dislike [tag] of [uri] ([words]: each name it was
     *  given), with what you just said already in it. */
    fun votes(uri: String, tag: String, words: List<String>): Pair<Int, Int> {
        val all = everyones[uri]?.votes?.get(tag).orEmpty()
        val was = before[uri]; val now = mine[uri]
        fun up(s: Said?) = if (s != null && words.any { it in s.add || it in s.up }) 1 else 0
        fun down(s: Said?) = if (s != null && words.any { it in s.down }) 1 else 0
        return ((all.getOrNull(0) ?: 0) + up(now) - up(was)).coerceAtLeast(up(now)) to ((all.getOrNull(1) ?: 0) + down(now) - down(was)).coerceAtLeast(down(now))
    }

    /** By post of yours: the tags you posted it with. */
    val authored = mutableStateMapOf<String, Set<String>>()

    // ── The ones you used last ──

    /** Tags you gave posts, the last one first (above the box they're typed in). */
    val recent = androidx.compose.runtime.mutableStateListOf<String>()
    private const val RECENT = 30
    private var recentAsked = ""

    private fun keepRecent(list: List<String>) { recent.clear(); recent.addAll(list); prefs?.edit()?.putString("recent:$did", list.joinToString(" "))?.apply() }

    fun noteRecent(tags: Collection<String>) {
        val now = tags.mapNotNull { clean(it) }.distinct().ifEmpty { return }
        scope.launch(Dispatchers.Main) { keepRecent((now + recent).distinct().take(RECENT)) }
    }

    /** Whether none are known, and nobody looked for older ones yet. */
    fun needsRecent(): Boolean = did.isNotBlank() && recent.isEmpty() && recentAsked != did

    /** [tags] [of] gave posts before, the last one first. */
    suspend fun seedRecent(of: String, tags: List<String>) = withContext(Dispatchers.Main) {
        if (of != did) return@withContext
        recentAsked = of
        val before = tags.mapNotNull { clean(it) }.distinct()
        if (before.isNotEmpty()) keepRecent((recent + before).distinct().take(RECENT))
    }

    /** By post: tags of your own you just took back. */
    val deleted = mutableStateMapOf<String, Set<String>>()

    /** By post: what the AI on this device just found in it, before everyone has it. */
    val here = mutableStateMapOf<String, Set<String>>()

    /** The tags of [uri] nobody but an AI has said: labeled, and under the others.
     *  Includes ones voted out of search, ones taken off, and ones that only
     *  came with an AI-only tag. */
    fun onlyAi(uri: String): Set<String> {
        val all = everyones[uri]; val said = mine[uri]
        val ai = all?.ai.orEmpty().toSet()
        // (A person's word wins: what you added or agreed with, and what you posted it with.)
        val people = all?.tags.orEmpty().toSet() - ai + said?.add.orEmpty() + said?.up.orEmpty() + authored[uri].orEmpty() + approvedOn(uri)
        fun unspoken(t: String) = t !in people && all?.words?.get(t).orEmpty().none { it in people }
        val shown = (ai + here[uri].orEmpty()).filter(::unspoken)
        // (Voted down or taken off, they're not in [ai] any more: nobody liked
        // them, so they were only ever an AI's.)
        val aside = (all?.low.orEmpty() + all?.removed.orEmpty()).filter { t ->
            unspoken(t) && all?.votes?.get(t)?.getOrNull(0) == 0
        }
        return (shown + aside).toSet()
    }

    /** AI-only tags of [uri] that stay off the post's Tags page while
     *  Show AI Tag Result is off. */
    fun hiddenAi(uri: String): Set<String> = if (UiToggles.aiTagResults) emptySet() else onlyAi(uri)

    /** Tags to list under [uri]: everyone's, what only an AI found, what this
     *  device just found, and [itemTags]. AI-only ones stay off while Show AI
     *  Tag Result is off; a person's add of the same name still shows. */
    fun tagsOnPost(uri: String, itemTags: Collection<String> = emptyList()): List<String> {
        val all = everyones[uri]; val said = mine[uri]
        val hidden = hiddenAi(uri)
        val from = all?.from.orEmpty()
        val names = all?.words.orEmpty().entries.flatMap { (name, words) -> words.map { it to name } }.toMap()
        val own = (itemTags + (authored[uri].orEmpty() - deleted[uri].orEmpty()) + said?.add.orEmpty() + said?.down.orEmpty() + here[uri].orEmpty() + all?.ai.orEmpty())
            .filter { it.isNotBlank() && it !in from }.map { names[it] ?: it }
        return (all?.tags.orEmpty().filter { it !in from } + own).distinct().filter { it !in hidden }
    }

    /** One post's tags for the many-posts editor: true if only an AI found
     *  that one. A person's add or vote, and what the author posted it with,
     *  make it a person's even while everyone still has the AI's. */
    fun tagsForEditor(
        all: com.mediaviewer.network.AppView.TaggedAnswer?,
        said: Said?,
        localAi: Set<String> = emptySet(),
        shown: Collection<String> = emptyList(),
        authored: Set<String> = emptySet(),
    ): Map<String, Boolean> {
        val people = all?.tags.orEmpty().toSet() - all?.ai.orEmpty().toSet() + said?.add.orEmpty() + said?.up.orEmpty() + authored
        val byAi = all?.ai.orEmpty().toSet() + localAi - people
        val from = all?.from.orEmpty()
        val words = all?.words.orEmpty()
        return ((all?.tags.orEmpty().filter { it !in from } + all?.ai.orEmpty() + localAi + shown.filter { t -> t !in from && words.values.none { t in it } } + said?.add.orEmpty()).toSet() - said?.down.orEmpty())
            .associateWith { it in byAi }
    }

    /** How many of [on] (each post's [tagsForEditor]) have [tag] as a person's.
     *  An AI-only tag doesn't count: it can still be added by hand. */
    fun humanHave(on: Map<String, Map<String, Boolean>>, tag: String): Int =
        on.values.count { it[tag] == false }

    /** A person can still put [tag] on these [posts]: some don't have it as a
     *  person's yet, even if every one of them has it from an AI. */
    fun canAddHuman(on: Map<String, Map<String, Boolean>>, tag: String, posts: Int): Boolean =
        humanHave(on, tag) < posts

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
            withContext(Dispatchers.Main) { mine.clear(); everyones.clear(); here.clear(); authored.clear(); deleted.clear(); before.clear()
                recent.clear(); recent.addAll(prefs?.getString("recent:$now", null)?.split(' ')?.filter { it.isNotEmpty() }.orEmpty())
            }
            com.mediaviewer.platform.synchronizedCompat(judged) { judged.clear() }
            shareLater(FIRST_MS)
        }
    }

    /** A post's address as a record's key: "did_rkey". */
    private fun keyOf(uri: String): String? =
        uri.removePrefix("at://").split('/').takeIf { uri.startsWith("at://did:") && it.size == 3 && it[1] == "app.bsky.feed.post" }?.let { "${it[0]}_${it[2]}" }

    /** One way of writing a tag, the AppView's own (records.js, anyTag); null: it isn't one. */
    fun clean(typed: String): String? = typed.trim().removePrefix("#").lowercase().replace(Regex("\\s+"), "_")
        .takeIf { it.length in 1..64 && it[0] !in "-~@" && !it.startsWith("ai:") && !it.startsWith("user:") && it.none { c -> c.isISOControl() || c == '|' || c == '"' || c == '\\' } }

    // ── Your other accounts ──
    //
    // One person has one word on a tag, however many accounts they have here.
    // What each account on this device said is noted on it, as numbers, and
    // never leaves it: nobody else learns whose accounts belong together.

    private val heard = HashMap<String, HashSet<String>>()
    private fun heardFrom(who: String): HashSet<String> = heard.getOrPut(who) { prefs?.getString("said:$who", null)?.split(' ')?.filter { it.isNotEmpty() }.orEmpty().toHashSet() }

    private fun noteHere(uri: String, was: Said?, now: Said) = com.mediaviewer.platform.synchronizedCompat(heard) {
        val of = did.ifBlank { return@synchronizedCompat }
        fun numbers(s: Said?) = s?.let { it.add + it.up + it.down }.orEmpty().map { numberOf("$uri $it") }.toSet()
        val old = numbers(was); val new = numbers(now)
        val all = heardFrom(of)
        val changed = all.removeAll(old - new)
        if (all.addAll(new) || changed) prefs?.edit()?.putString("said:$of", all.joinToString(" "))?.apply()
    }

    /** Whether [who], another account here, added or voted on any of [words] on [uri]. */
    fun saidHere(who: String, uri: String, words: Collection<String>): Boolean =
        com.mediaviewer.platform.synchronizedCompat(heard) { val all = heardFrom(who); words.any { numberOf("$uri $it") in all } }

    // ── What you say ──

    private suspend fun known(uri: String): Said {
        mine[uri]?.let { return it }
        val r = remote ?: error("Not signed in")
        val key = keyOf(uri) ?: error("Not a post")
        // (Read under the lock every tag waits for: one that never answered
        // held up every tag after it, and nothing said so. A record that
        // isn't there reads as null at once; this is only for no answer.)
        val v = (kotlinx.coroutines.withTimeoutOrNull(12_000) { listOf(r.get(key)) } ?: error("No answer from your server")).first()
        fun set(k: String) = (v?.get(k) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.orEmpty().toSet()
        return Said(set("add"), set("up"), set("down"), set("many")).also { said ->
            written[uri] = said
            withContext(Dispatchers.Main) { mine[uri] = said; before[uri] = said }
            noteHere(uri, null, said)
        }
    }

    /** Tags of [uri] that are approved: what the AppView said, and while this
     *  account may decide on tags, ones it just added (or posted the post with)
     *  before the AppView has counted them. A removed tag stays removed. */
    fun approvedOn(uri: String, links: Boolean = Moderation.links): Set<String> {
        val all = everyones[uri]
        val approved = all?.approved.orEmpty().toMutableSet()
        if (links) {
            val removed = all?.removed.orEmpty().toSet()
            mine[uri]?.add.orEmpty().filter { it !in removed }.forEach { approved += it }
            authored[uri].orEmpty().filter { it !in removed }.forEach { approved += it }
        }
        return approved
    }

    /** Everyone's tags of [uri], with what you just said already in it. */
    suspend fun load(uri: String): List<String> {
        if (remote == null || keyOf(uri) == null) return emptyList()
        val said = try { lock.withLock { known(uri) } } catch (e: CancellationException) { throw e } catch (_: Exception) { Said() }
        val all = try { remote?.tags(uri) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (all != null) withContext(Dispatchers.Main) { everyones[uri] = withJudged(uri, all) }
        val shown = everyones[uri]
        // (AI tags are on the post too: /tagged always has them, and this
        // device's finds are in [here] before everyone else does.)
        return (shown?.tags.orEmpty() + shown?.ai.orEmpty() + here[uri].orEmpty() + said.add).distinct() - said.down
    }

    /** After POST /mod/judge succeeds: remember it, and put it on the cached answer. */
    fun noteJudged(post: String, tag: String, ok: Boolean?) {
        com.mediaviewer.platform.synchronizedCompat(judged) { judged[post to tag] = Judged(ok, currentTimeMillis()) }
        val all = everyones[post] ?: com.mediaviewer.network.AppView.TaggedAnswer(uri = post)
        everyones[post] = applyOne(all, tag, ok)
    }

    /** [answer] from GET /tagged, with any still-fresh local judge laid on top.
     *  An override goes once the answer already has it, or its time is up. */
    fun withJudged(uri: String, answer: com.mediaviewer.network.AppView.TaggedAnswer): com.mediaviewer.network.AppView.TaggedAnswer {
        val now = currentTimeMillis()
        val keep = ArrayList<Pair<String, Boolean?>>()
        com.mediaviewer.platform.synchronizedCompat(judged) {
            val mine = judged.entries.filter { it.key.first == uri }.map { it.key to it.value }
            for ((key, value) in mine) {
                if (now - value.at > JUDGED_TTL_MS || matches(answer, key.second, value.ok)) judged.remove(key)
                else keep += key.second to value.ok
            }
        }
        return keep.fold(answer) { acc, (tag, ok) -> applyOne(acc, tag, ok) }
    }

    private fun matches(answer: com.mediaviewer.network.AppView.TaggedAnswer, tag: String, ok: Boolean?) = when (ok) {
        true -> tag in answer.approved && tag !in answer.removed
        false -> tag in answer.removed
        null -> tag !in answer.approved && tag !in answer.removed
    }

    private fun applyOne(all: com.mediaviewer.network.AppView.TaggedAnswer, tag: String, ok: Boolean?): com.mediaviewer.network.AppView.TaggedAnswer {
        val now = all.copy(approved = all.approved - tag, removed = all.removed - tag)
        return when (ok) {
            true -> now.copy(approved = now.approved + tag, tags = (now.tags + tag).distinct(), low = now.low - tag)
            false -> now.copy(removed = now.removed + tag, tags = now.tags - tag, low = now.low - tag, from = now.from.filterValues { it != tag })
            null -> now.copy(tags = (now.tags + tag).distinct())
        }
    }

    internal fun clearJudged() = com.mediaviewer.platform.synchronizedCompat(judged) { judged.clear() }

    internal fun judgedAt(post: String, tag: String, ok: Boolean?, at: Long) =
        com.mediaviewer.platform.synchronizedCompat(judged) { judged[post to tag] = Judged(ok, at) }

    /** Changes what you say of [uri]: there at once, written a moment later, so
     *  a few taps are one write. */
    fun change(uri: String, how: (Said) -> Said) {
        val key = keyOf(uri) ?: return
        val of = did
        scope.launch {
            try {
                lock.withLock { if (of == did) { val was = known(uri); val now = how(was); noteHere(uri, was, now); withContext(Dispatchers.Main) { mine[uri] = now } } }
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
                if (said.nothing) r.delete(key) else r.put(key, buildMap {
                    put("\$type", COLLECTION)
                    put("post", uri)
                    if (said.add.isNotEmpty()) put("add", said.add.toList())
                    if (said.up.isNotEmpty()) put("up", said.up.toList())
                    if (said.down.isNotEmpty()) put("down", said.down.toList())
                    if (said.many.isNotEmpty()) put("many", said.many.toList())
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

    /** [waiting]: to be sent. [key]: the record the next of them go in, once
     *  it's written, so trying again doesn't write another. */
    @Serializable
    private data class Found(val waiting: Map<String, List<String>> = emptyMap(), val key: String = "")

    private const val POSTS = 100
    /** (A PDS takes 150 KB in one request.) */
    private const val LETTERS = 90_000
    private const val FIRST_MS = 60_000L
    private const val WAIT_MS = 10 * 60_000L
    private val foundLock = Mutex()
    private val shareLock = Mutex()
    private var sharing: Job? = null
    /** It didn't work: not again before this. */
    private var notBefore = 0L

    private fun read(): Found = runCatching { prefs?.getString("found:$did", null)?.let { StellarJson.default.decodeFromString<Found>(it) } }.getOrNull() ?: Found()
    private fun keep(f: Found) { prefs?.edit()?.putString("found:$did", StellarJson.default.encodeToString(Found.serializer(), f))?.apply() }

    /** The tagger looked at [uri] and found [tags], best first. True: they'll be
     *  everyone's (they wait here until they're sent). */
    suspend fun found(uri: String, tags: List<String>): Boolean {
        if (keyOf(uri) == null || did.isBlank()) return false
        val list = tags.mapNotNull { clean(it) }.distinct().take(200).ifEmpty { return true }
        val many = foundLock.withLock { val f = read(); keep(f.copy(waiting = f.waiting + (uri to list))); f.waiting.size + 1 }
        shareLater(if (many >= POSTS) 0 else WAIT_MS)
        return true
    }

    // ── What the tagger looked at ──
    //
    // Only which posts, as a number made from each one's address, so none is
    // looked at twice. "+" after it: something was found.

    private const val SEEN = "seen"
    private var seen: HashMap<String, Boolean>? = null
    private var seenLater: Job? = null
    private fun numberOf(uri: String): String {
        var h = -3750763034362895579L
        for (c in uri) h = (h xor c.code.toLong()) * 1099511628211L
        return h.toULong().toString(36)
    }
    private fun <T> seenHere(use: (HashMap<String, Boolean>) -> T): T = com.mediaviewer.platform.synchronizedCompat(pending) {
        use(seen ?: HashMap<String, Boolean>().also { all ->
            prefs?.getString(SEEN, null)?.split(' ')?.forEach { if (it.isNotEmpty()) all[it.removeSuffix("+")] = it.endsWith('+') }
            if (prefs != null) seen = all
        })
    }
    fun wasLooked(uri: String): Boolean = seenHere { numberOf(uri) in it }
    /** How many posts were looked at, and in how many something was found. */
    val lookedAt: Pair<Int, Int> get() = seenHere { all -> all.size to all.values.count { it } }
    fun looked(uri: String, found: Boolean) = seenHere { all ->
        all[numberOf(uri)] = found
        // (A few at once: it's one long line.)
        if (seenLater?.isActive != true) seenLater = scope.launch {
            delay(3000)
            val line = seenHere { now -> now.entries.joinToString(" ") { if (it.value) it.key + "+" else it.key } }
            prefs?.edit()?.putString(SEEN, line)?.apply()
        }
    }

    private fun shareLater(ms: Long) {
        if (ms == 0L) { scope.launch { share() }; return }
        com.mediaviewer.platform.synchronizedCompat(pending) {
            if (sharing?.isActive != true) sharing = scope.launch { delay(ms); share() }
        }
    }

    /** What was found goes into a Space only this account can read, and to the
     *  AppView, which counts it without keeping who it's from: nobody can see
     *  what somebody looked at. */
    private suspend fun share(): Unit = shareLock.withLock {
        while (true) {
            val r = remote ?: return@withLock
            val of = did
            // (Who may not tag keeps what was found, for when they may again.)
            if (of.isBlank() || r.did != of || currentTimeMillis() < notBefore || noSpace || Moderation.tagsInMs > 0 || Moderation.stops(ModLimit.TAGGING)) return@withLock
            val some = LinkedHashMap<String, List<String>>()
            var letters = 0
            val key = foundLock.withLock {
                val f = read()
                for ((uri, tags) in f.waiting) {
                    letters += uri.length + tags.sumOf { it.length + 3 } + 30
                    if (some.size == POSTS || some.isNotEmpty() && letters > LETTERS) break
                    some[uri] = tags
                }
                f.key.ifBlank { newKey().also { keep(f.copy(key = it)) } }
            }
            if (some.isEmpty() || !PrivateSync.WriteBudget.take(1)) return@withLock
            val posts = some.map { (uri, tags) -> mapOf("uri" to uri, "tags" to tags) }
            val ok = try {
                r.putPrivately(spaceOf(of), key, mapOf(
                    "\$type" to AI, "tagger" to com.mediaviewer.tagging.AiTaggers.CURRENT.removePrefix(com.mediaviewer.tagging.AiTaggers.PREFIX),
                    "posts" to posts, "createdAt" to com.mediaviewer.platform.nowIsoString()
                ))
                r.count(key, posts)
                true
            } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            if (!ok) { notBefore = currentTimeMillis() + WAIT_MS; scope.launch { delay(WAIT_MS + 5_000); share() }; return@withLock }
            if (of != did) return@withLock
            foundLock.withLock { val f = read(); keep(Found(f.waiting.filterNot { some[it.key] == it.value })) }
        }
    }

    /** The Space AI tags are kept in: beside the one Private Sync has, so the
     *  permission given for that is enough. */
    private fun spaceOf(did: String) = "at:space/$did/${PrivateSync.SPACE_TYPE}/tags"

    /** A record's key, by the time (atproto's TID). */
    private fun newKey(): String {
        var n = (currentTimeMillis() * 1000 shl 10) or kotlin.random.Random.nextLong(1024)
        val out = CharArray(13)
        for (i in 12 downTo 0) { out[i] = "234567abcdefghijklmnopqrstuvwxyz"[(n and 31).toInt()]; n = n shr 5 }
        return out.concatToString()
    }
}
