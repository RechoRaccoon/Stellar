package com.mediaviewer.util

import androidx.compose.runtime.mutableStateMapOf
import com.mediaviewer.json.StellarJson
import com.mediaviewer.platform.ioDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The feeds an account made for its profile (v2's Home tab, v3's playlists).
 * Unlike the ones on your homescreen (private data) these are meant to be
 * seen, so each is a plain [COLLECTION] record on the account's own PDS. A
 * folder can't be a source (see FeedBuilderPopup's noFolders), so
 * nothing private ends up here. One more record, [SETTINGS_RKEY], has what
 * the profile looks like as a whole: the order of everything on it, and which
 * of its own kinds of things aren't shown.
 *
 * One that's hidden isn't there at all: it's moved to your private data
 * ([LocalData.hiddenStacks]) and its record is deleted.
 */
object ProfileHome {
    const val COLLECTION = "com.rechoraccoon.stellar.home"

    /** The PDS side (set by the ViewModel; null while signed out). */
    interface Remote {
        val did: String
        suspend fun put(rkey: String, record: Map<String, Any>)
        suspend fun delete(rkey: String)
        /** Every Home record in [did]'s repo (its at:// URI and value),
         *  read the same way the app's other public records are. */
        suspend fun list(did: String): List<Pair<String, JsonObject>>
    }
    var remote: Remote? = null

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val pending = HashMap<String, Job>()

    /** Read this session, by account, in the order they're shown (Compose
     *  state: the tab fills in once they arrive). */
    val byAccount = mutableStateMapOf<String, List<LocalFeed>>()

    /** What's on each account's profile, in order: its own kinds of things
     *  ("posts", "reviews"…) and its feeds' ids. Empty: never changed. */
    val orders = mutableStateMapOf<String, List<String>>()
    /** A band with a name on it, between the stacks. Its place is its [id]'s in [orders]. */
    @kotlinx.serialization.Serializable
    data class Divider(val id: String = "", val name: String = "")
    val dividers = mutableStateMapOf<String, List<Divider>>()

    /** Puts a new divider under everything on your profile ([names], as they are
     *  now), and says which it is. */
    fun addDivider(names: List<String>): String? {
        val r = remote ?: return null
        if (byAccount[r.did] == null) return null
        val id = "d" + com.mediaviewer.platform.currentTimeMillis().toString(36)
        dividers[r.did] = dividers[r.did].orEmpty() + Divider(id)
        arrange(names + id)
        return id
    }

    fun nameDivider(id: String, name: String) {
        val r = remote ?: return
        val had = dividers[r.did].orEmpty()
        if (had.none { it.id == id && it.name != name }) return
        dividers[r.did] = had.map { if (it.id == id) it.copy(name = name) else it }
        writeSettings()
    }

    fun removeDivider(id: String) {
        val r = remote ?: return
        dividers[r.did] = dividers[r.did].orEmpty().filterNot { it.id == id }
        orders[r.did] = orders[r.did].orEmpty() - id
        writeSettings()
    }

    /** Which of its own kinds of things an account doesn't show. */
    val hiddenKinds = mutableStateMapOf<String, Set<String>>()

    /** Saves [feed] into your own profile (a new one goes last) and
     *  returns it with its id. */
    fun save(feed: LocalFeed): LocalFeed {
        val r = remote ?: return feed
        // (Not until your profile's feeds have been read: this isn't one of
        // them only as far as is known.)
        if (byAccount[r.did] == null) return feed
        val saved = if (feed.id.isNotBlank()) feed else feed.copy(id = "h" + com.mediaviewer.platform.currentTimeMillis().toString(36))
        // (A hidden one that's edited stays hidden.)
        if (LocalData.hiddenStacks.any { it.id == saved.id }) {
            LocalData.saveHiddenStacks(LocalData.hiddenStacks.map { if (it.id == saved.id) it.copy(feed = saved) else it })
            return saved
        }
        val mine = byAccount[r.did].orEmpty()
        byAccount[r.did] = if (mine.any { it.id == saved.id }) mine.map { if (it.id == saved.id) saved else it } else mine + saved
        write(saved)
        return saved
    }

    fun delete(id: String) {
        val r = remote ?: return
        if (LocalData.hiddenStacks.any { it.id == id }) { LocalData.saveHiddenStacks(LocalData.hiddenStacks.filterNot { it.id == id }); return }
        byAccount[r.did]?.let { list -> byAccount[r.did] = list.filterNot { it.id == id } }
        later(id) { r.delete(id) }
    }

    /** Hides your feed [id] from everyone else: into your private data, then
     *  off your public repo. [at]: its place on the page. */
    fun hide(id: String, at: Int) {
        val r = remote ?: return
        val feed = byAccount[r.did]?.firstOrNull { it.id == id } ?: return
        LocalData.saveHiddenStacks(LocalData.hiddenStacks.filterNot { it.id == id } + HiddenStack(id, at, feed))
        byAccount[r.did] = byAccount[r.did].orEmpty().filterNot { it.id == id }
        later(id) { r.delete(id) }
    }

    /** ([unhide] is still putting these back.) */
    private val returning = com.mediaviewer.platform.concurrentSetOf<String>()

    /** Puts a hidden feed back on your public repo. It only leaves your
     *  private data once it's there, so it can't get lost in between. */
    fun unhide(id: String) {
        val r = remote ?: return
        val stack = LocalData.hiddenStacks.firstOrNull { it.id == id } ?: return
        if (!returning.add(id)) return
        com.mediaviewer.platform.synchronizedCompat(pending) { pending.remove(id)?.cancel() }
        scope.launch {
            val back = PrivateSync.WriteBudget.take(1) && runCatching { r.put(id, record(stack.feed)) }.isSuccess
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (back) {
                    byAccount[r.did] = byAccount[r.did].orEmpty().filterNot { it.id == id } + stack.feed
                    LocalData.saveHiddenStacks(LocalData.hiddenStacks.filterNot { it.id == id })
                } else onError?.invoke("Couldn't show it again")
                returning.remove(id)
            }
        }
    }
    var onError: ((String) -> Unit)? = null

    /** Shows or hides one of your profile's own kinds of things. (What's in
     *  it belongs to other apps, and stays where it is.) */
    fun showKind(kind: String, shown: Boolean) {
        val r = remote ?: return
        val now = hiddenKinds[r.did].orEmpty()
        hiddenKinds[r.did] = if (shown) now - kind else now + kind
        writeSettings()
    }

    /** [names] in the order [did]'s profile has them. What was never put
     *  anywhere comes after the last stack, and what's hidden where it was left. */
    fun arranged(did: String, names: List<String>): List<String> {
        val hidden = if (did == remote?.did) LocalData.hiddenStacks.filter { it.id in names }.sortedBy { it.at } else emptyList()
        val shown = names - hidden.map { it.id }.toSet()
        val order = orders[did].orEmpty().filter { it in shown }.distinct()
        val out = order.toMutableList()
        // (Over any dividers at the very end: a new stack is where the + was.)
        val bands = dividers[did].orEmpty().map { it.id }.toSet()
        out.addAll(BoardPlaces.end(order) { it in bands }, shown - order.toSet())
        hidden.forEach { out.add(it.at.coerceIn(0, out.size), it.id) }
        return out
    }

    /** Your profile's things, as they were just dragged. */
    fun arrange(names: List<String>) {
        val r = remote ?: return
        val hidden = LocalData.hiddenStacks.map { it.id }.toSet()
        LocalData.saveHiddenStacks(LocalData.hiddenStacks.map { it.copy(at = names.indexOf(it.id).takeIf { i -> i >= 0 } ?: it.at) })
        // (Nothing public says there's a hidden one.)
        orders[r.did] = names.filterNot { it in hidden }
        byAccount[r.did]?.let { byAccount[r.did] = inOrder(r.did, it) }
        writeSettings()
    }

    private fun inOrder(did: String, feeds: List<LocalFeed>): List<LocalFeed> {
        val order = orders[did].orEmpty()
        return feeds.sortedBy { order.indexOf(it.id).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
    }

    /** v2: moves your feed at [from] to [to] (dragged in Customize). */
    fun moveTo(from: Int, to: Int) {
        val r = remote ?: return
        val list = byAccount[r.did].orEmpty().toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        list.add(to, list.removeAt(from))
        // (The feeds trade places among themselves; v3's other things keep theirs.)
        val ids = list.map { it.id }
        val order = orders[r.did].orEmpty()
        val next = ids.iterator()
        val kept = order.map { if (it in ids) next.next() else it }
        orders[r.did] = kept + ids.filterNot { it in kept }
        byAccount[r.did] = list
        writeSettings()
    }

    /** How v2's Home tab names its rows (Home Settings; see RowHeaderStyle):
     *  [align] 0 left, 1 center, 2 right; [divider] small between lines;
     *  [lines] beside a big name. */
    data class Header(val align: Int = 0, val divider: Boolean = false, val lines: Boolean = false)
    const val SETTINGS_RKEY = "settings"
    val headers = mutableStateMapOf<String, Header>()

    fun setHeader(header: Header) {
        val r = remote ?: return
        headers[r.did] = header
        writeSettings()
    }

    private fun writeSettings() {
        val r = remote ?: return
        // (Not before it's been read, or what's there would be lost.)
        if (byAccount[r.did] == null) return
        val record = linkedMapOf<String, Any>("\$type" to COLLECTION)
        orders[r.did]?.takeIf { it.isNotEmpty() }?.let { record["order"] = it }
        dividers[r.did]?.takeIf { it.isNotEmpty() }?.let { all -> record["dividers"] = all.map { linkedMapOf("id" to it.id, "name" to it.name) } }
        hiddenKinds[r.did]?.takeIf { it.isNotEmpty() }?.let { record["hidden"] = it.sorted() }
        headers[r.did]?.takeIf { it != Header() }?.let {
            record["headerAlign"] = it.align
            record["dividerHeaders"] = it.divider
            record["headerLines"] = it.lines
        }
        record["createdAt"] = isoFromMillis(com.mediaviewer.platform.currentTimeMillis())
        later(SETTINGS_RKEY) { r.put(SETTINGS_RKEY, record) }
    }

    /** What a feed can show, by its name in the record. */
    private val KINDS: List<Triple<String, (LocalFeed) -> Boolean, (LocalFeed) -> LocalFeed>> = listOf(
        Triple("text", { it.textPosts }, { it.copy(textPosts = true) }),
        Triple("images", { it.images }, { it.copy(images = true) }),
        Triple("tallVideos", { it.verticalVideos }, { it.copy(verticalVideos = true) }),
        Triple("wideVideos", { it.horizontalVideos }, { it.copy(horizontalVideos = true) }),
        Triple("polls", { it.polls }, { it.copy(polls = true) }),
        Triple("quotes", { it.quotes }, { it.copy(quotes = true) }),
        Triple("reposts", { it.reposts }, { it.copy(reposts = true) }),
        Triple("blogs", { it.blogs }, { it.copy(blogs = true) }),
        Triple("reviews", { it.reviews }, { it.copy(reviews = true) }),
        Triple("livestreams", { it.livestreams }, { it.copy(livestreams = true) })
    )

    /** [feed] as its record: only what's set, so what isn't there is as usual. */
    private fun record(feed: LocalFeed): Map<String, Any> {
        val made = feed.id.takeIf { it.startsWith("h") }?.drop(1)?.toLongOrNull(36)?.takeIf { it in 1_600_000_000_000L..com.mediaviewer.platform.currentTimeMillis() }
        val out = linkedMapOf<String, Any>(
            "\$type" to COLLECTION,
            "name" to feed.name,
            // (A bookmark folder is private: only its random id goes in this
            // public record, which your own devices find it by. Its name
            // stays in your private space.)
            "sources" to feed.sources.map { s -> linkedMapOf("kind" to s.kind, "value" to s.value).also { if (s.label.isNotBlank() && s.kind != "folder") it["label"] = s.label } },
            "shows" to KINDS.filter { it.second(feed) }.map { it.first }
        )
        if (feed.sort != "recent") out["sort"] = feed.sort
        if (feed.style != "natural") out["style"] = feed.style
        if (feed.rows != 1) out["rows"] = feed.rows
        if (feed.hideWhenEmpty) out["hideWhenEmpty"] = true
        out["createdAt"] = isoFromMillis(made ?: com.mediaviewer.platform.currentTimeMillis())
        return out
    }

    private fun feedOf(id: String, value: JsonObject): LocalFeed? {
        fun text(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        // (Until 2.14 all of it was JSON inside a string.)
        text(value, "spec")?.let { return StellarJson.default.decodeFromString(LocalFeed.serializer(), it).copy(id = id) }
        val sources = (value["sources"] as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            LocalFeedSource(text(o, "kind") ?: return@mapNotNull null, text(o, "value") ?: return@mapNotNull null, text(o, "label").orEmpty())
        } ?: return null
        val shows = (value["shows"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        val none = LocalFeed(
            id = id, name = text(value, "name").orEmpty(), sources = sources,
            textPosts = false, images = false, horizontalVideos = false, verticalVideos = false, polls = false,
            sort = text(value, "sort") ?: "recent", style = text(value, "style") ?: "natural",
            rows = (value["rows"] as? JsonPrimitive)?.content?.toIntOrNull()?.coerceIn(1, 3) ?: 1,
            hideWhenEmpty = (value["hideWhenEmpty"] as? JsonPrimitive)?.content == "true"
        )
        return KINDS.fold(none) { feed, (name, _, on) -> if (name in shows) on(feed) else feed }
    }

    private fun write(feed: LocalFeed) {
        val r = remote ?: return
        later(feed.id) { r.put(feed.id, record(feed)) }
    }

    /** What your profile had last time, until it's been read again. */
    fun seed(did: String, feeds: List<LocalFeed>, order: List<String>, hidden: Set<String>, bands: List<Divider> = emptyList()) {
        if (byAccount[did] != null) return
        if (order.isNotEmpty()) orders[did] = order
        if (hidden.isNotEmpty()) hiddenKinds[did] = hidden
        if (bands.isNotEmpty()) dividers[did] = bands
        byAccount[did] = feeds
        seeded = did
    }
    private var seeded: String? = null

    private fun later(id: String, write: suspend () -> Unit) {
        com.mediaviewer.platform.synchronizedCompat(pending) {
            pending.remove(id)?.cancel()
            pending[id] = scope.launch {
                delay(1500)
                if (PrivateSync.WriteBudget.take(1)) runCatching { write() }
                com.mediaviewer.platform.synchronizedCompat(pending) { pending.remove(id) }
            }
        }
    }

    /** [did]'s Home tab feeds, straight from their own PDS (remembered this
     *  session; [fresh] reads again). */
    suspend fun load(did: String, fresh: Boolean = false): List<LocalFeed> {
        if (!fresh && seeded != did) byAccount[did]?.let { return it }
        if (seeded == did) seeded = null
        // (A read that fails is tried twice more before giving up — and
        // giving up says so, rather than showing the tab as if it were
        // empty: an empty-looking Home is easy to take for a lost one.)
        for (attempt in 0 until 3) {
            // (Off the main thread: the read and its parsing are network work.)
            val result = runCatching { kotlinx.coroutines.withContext(ioDispatcher) { read(did) } }
            result.getOrNull()?.let { list ->
                // (Something of yours changed while it was being read: that's
                // newer than what came.)
                val busy = did == remote?.did && com.mediaviewer.platform.synchronizedCompat(pending) { pending.isNotEmpty() }
                if (!busy || byAccount[did] == null) list.apply(did)
                failed.remove(did); errors.remove(did)
                return byAccount[did].orEmpty()
            }
            val why = result.exceptionOrNull()?.let { it.message ?: it::class.simpleName }.orEmpty()
            errors[did] = why
            com.mediaviewer.platform.Log.w("Stellar", "Home tab of $did: $why")
            if (attempt < 2) delay(800L * (attempt + 1))
        }
        failed[did] = true
        return byAccount[did].orEmpty()
    }

    /** Accounts whose Home tab couldn't be read (shown as such, with a
     *  way to try again — never as an empty tab). */
    val failed = mutableStateMapOf<String, Boolean>()

    /** Why each account's Home tab last failed to load (shown with Try Again). */
    val errors = mutableStateMapOf<String, String>()

    /** All an account's records say about its profile. */
    private class Read(val feeds: List<LocalFeed>, val order: List<String>, val hidden: Set<String>, val header: Header, val bands: List<Divider>) {
        fun apply(did: String) {
            orders[did] = order
            hiddenKinds[did] = hidden
            headers[did] = header
            dividers[did] = bands
            byAccount[did] = inOrder(did, feeds)
        }
    }

    private suspend fun read(did: String): Read {
        // (Through the app's own API client first — how status history and
        // the rest of the public records are read; straight from the
        // account's PDS when that can't be used.)
        val viaApi = remote?.let { r -> runCatching { r.list(did) } }
        val records = viaApi?.getOrNull() ?: try { readDirect(did) } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val first = viaApi?.exceptionOrNull()?.message
            throw IllegalStateException(listOfNotNull(first, e.message ?: e::class.simpleName).joinToString(" · "))
        }
        val out = ArrayList<Pair<Int, LocalFeed>>()
        var order = emptyList<String>()
        var hidden = emptySet<String>()
        var header = Header()
        var bands = emptyList<Divider>()
        val mine = if (did == remote?.did) LocalData.hiddenStacks.map { it.id }.toSet() else emptySet()
        for ((uri, value) in records) {
            // (One record that can't be read is skipped, never the whole tab.)
            runCatching {
                val rkey = uri.substringAfterLast('/')
                if (rkey == SETTINGS_RKEY) {
                    fun prim(k: String) = value[k] as? JsonPrimitive
                    fun names(k: String) = (value[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
                    order = names("order")
                    hidden = names("hidden").toSet()
                    bands = (value["dividers"] as? JsonArray)?.mapNotNull { el ->
                        fun word(k: String) = ((el as? JsonObject)?.get(k) as? JsonPrimitive)?.content
                        word("id")?.takeIf { it.isNotBlank() }?.let { Divider(it, word("name").orEmpty().take(60)) }
                    }.orEmpty().distinctBy { it.id }
                    header = Header(
                        align = prim("headerAlign")?.content?.toIntOrNull()?.coerceIn(0, 2) ?: 0,
                        divider = prim("dividerHeaders")?.content == "true",
                        lines = prim("headerLines")?.content == "true"
                    )
                    return@runCatching
                }
                // (Hidden, but its record couldn't be deleted then: now.)
                if (rkey in mine) { if (rkey !in returning) remote?.let { r -> later(rkey) { r.delete(rkey) } }; return@runCatching }
                val feed = feedOf(rkey, value) ?: return@runCatching
                // (What an older version put here says its place itself.)
                val position = (value["position"] as? JsonPrimitive)?.content?.toIntOrNull() ?: Int.MAX_VALUE
                // (Someone else's private folders can't be read anyway; only
                // public ones are kept as sources.)
                out += position to feed.copy(sources = feed.sources.filter { it.kind != "folder" })
            }
        }
        // (New ones' keys are when they were made, so those are in order too.)
        return Read(out.sortedWith(compareBy({ it.first }, { it.second.id })).map { it.second }, order, hidden, header, bands)
    }

    private suspend fun readDirect(did: String): List<Pair<String, JsonObject>> {
        val pds = com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(did)
        val resp = com.mediaviewer.network.PlainHttp.get(
            "$pds/xrpc/com.atproto.repo.listRecords",
            query = listOf("repo" to did, "collection" to COLLECTION, "limit" to "100")
        )
        if (resp.code !in 200..299) error("HTTP ${resp.code}")
        val root = StellarJson.default.parseToJsonElement(resp.body.decodeToString()) as? JsonObject ?: return emptyList()
        val records = root["records"] as? JsonArray ?: return emptyList()
        return records.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val value = o["value"] as? JsonObject ?: return@mapNotNull null
            (o["uri"] as? JsonPrimitive)?.content.orEmpty() to value
        }
    }
}
