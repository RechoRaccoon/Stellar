package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.network.ModAction
import com.mediaviewer.network.ModAppeal
import com.mediaviewer.network.ModMe
import com.mediaviewer.network.ModPerson
import com.mediaviewer.network.ModReport
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.sharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** What an account can be kept from (the AppView's LIMITS). [label] is its
 *  cell on the report page, [done] what the list says of it. */
enum class ModLimit(val id: String, val label: String, val done: String) {
    APP("app", "Ban Account", "Banned"),
    POSTING("posting", "Posting", "Can't post"),
    COMMENTING("commenting", "Commenting", "Can't comment"),
    TAGGING("tagging", "Tagging", "Can't tag"),
    VOTING("voting", "Voting", "Can't vote"),
    REPORTING("reporting", "Reporting", "Can't report"),
    PUBLISHING("publishing", "Publishing Themes", "Can't publish themes"),
    /** Only the theme the action is about: it's gone from Browse Themes. */
    THEME("theme", "Remove Theme", "Theme removed");

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

/**
 * Moderation, as the app sees it. Who may do what is decided by the AppView
 * for every single request (appview/src/mod.js), by who signed it. [role] only
 * says which buttons are worth showing: changing it here, or anywhere in the
 * app, gets nobody any further than an error.
 */
object Moderation {
    /** The AppView's side, set by the ViewModel. */
    interface Remote {
        suspend fun limits(did: String): List<ModAction>
        suspend fun actions(cursor: Long?): Pair<List<ModAction>, Long?>
        /** One of the signed ones; throws with what went wrong. */
        suspend fun me(): ModMe
        suspend fun history(cursor: Long?): Pair<List<ModAction>, Long?>
        suspend fun reports(): List<ModReport>
        suspend fun appeals(): List<ModAppeal>
        suspend fun people(): Pair<List<ModPerson>, List<String>>
        suspend fun tagger(did: String): com.mediaviewer.network.ModAnswer
        suspend fun judged(post: String): List<com.mediaviewer.network.TagDecision>
        suspend fun addedBy(post: String, tags: List<String>): List<String>
        suspend fun votes(actions: List<Long>): Map<Long, Boolean>
        suspend fun send(name: String, body: JsonObjectBuilder.() -> Unit)
        suspend fun accounts(dids: List<String>): List<AuthorInfo>
        suspend fun search(name: String): List<AuthorInfo>
    }

    var remote: Remote? = null
    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    /** For what has to be finished even if its page is left meanwhile. */
    val doing = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var did = ""
    private var checkedAt = 0L
    /** When [me] was last asked for, and last tried to be. */
    private var meAt = 0L
    private var meTriedAt = 0L

    /** What holds for this account now, newest first. */
    var mine by mutableStateOf<List<ModAction>>(emptyList())
        private set
    /** Who this account is there, once asked (see [learnMe]). */
    var me by mutableStateOf<ModMe?>(null)
        private set
    val role: String? get() = me?.role
    /** Whether it may link tags. */
    val links: Boolean get() = me?.links == true
    /** How long until this account is a week old and may tag; 0 once it may. */
    val tagsInMs: Long get() = ((me?.tagsFrom ?: 0) * 1000 - currentTimeMillis()).coerceAtLeast(0)
    val staff: Boolean get() = role == "owner" || role == "admin"

    // What the lists of the Moderation page last had: there at once when it's
    // opened, while they're asked for again. Null: never asked for yet.
    var people by mutableStateOf<List<ModPerson>?>(null)
    /** Whose tags say they could be trusted. */
    var waiting by mutableStateOf<List<String>>(emptyList())
        private set
    var reports by mutableStateOf<List<ModReport>?>(null)
    var appeals by mutableStateOf<List<ModAppeal>?>(null)

    private suspend fun <T : Any> ask(what: suspend (Remote) -> T, then: (T) -> Unit) {
        val of = did
        val found = what(remote ?: return)
        withContext(Dispatchers.Main) { if (of == did) then(found) }
    }
    suspend fun askPeople() = ask({ it.people() }) { (all, ready) ->
        people = all; waiting = ready
        prefs?.edit()?.putString("people:$did", com.mediaviewer.json.StellarJson.default.encodeToString(all))?.apply()
        learn(all.map { it.did } + ready)
    }
    suspend fun askReports() = ask({ it.reports() }) { all -> reports = all; learn(all.flatMap { listOf(it.did, it.by) }) }
    suspend fun askAppeals() = ask({ it.appeals() }) { all -> appeals = all; learn(all.flatMap { listOfNotNull(it.action.did, it.action.by) }) }

    /** An invitation that wasn't seen in the Inbox yet. */
    var inviteNew by mutableStateOf(false)
        private set
    /** Everything that was done about this account, newest first, also what
     *  was undone since: the Inbox's From Stellar. */
    var notes by mutableStateOf<List<ModAction>>(emptyList())
        private set
    /** The ones that weren't seen there yet, or not the way they are now. */
    var newNotes by mutableStateOf<Set<Long>>(emptySet())
        private set
    /** How many things of Stellar's own the Inbox has to say. */
    val unseen: Int get() = newNotes.size + if (inviteNew) 1 else 0
    private fun ModAction.asSeen() = "$id:${appeal?.decided ?: 0}:${undone?.at ?: 0}"
    /** All that's there was seen in the Inbox. */
    fun sawNotes() {
        if (newNotes.isNotEmpty()) { newNotes = emptySet(); prefs?.edit()?.putString("seen:$did", notes.joinToString(",") { it.asSeen() })?.apply() }
        val role = me?.invite ?: return
        inviteNew = false
        prefs?.edit()?.putString("invite:$did", role)?.apply()
    }
    private fun keepNotes(all: List<ModAction>, save: Boolean = true) {
        notes = all
        val seen = prefs?.getString("seen:$did", null).orEmpty().split(",").toSet()
        newNotes = all.filter { it.asSeen() !in seen }.map { it.id }.toSet()
        if (save) prefs?.edit()?.apply { if (all.isEmpty()) { remove("notes:$did"); remove("seen:$did") } else putString("notes:$did", com.mediaviewer.json.StellarJson.default.encodeToString(all)) }?.apply()
    }
    private fun keepMine(found: List<ModAction>) {
        mine = found
        checkedAt = currentTimeMillis()
        prefs?.edit()?.apply { if (found.isEmpty()) remove(did) else putString(did, com.mediaviewer.json.StellarJson.default.encodeToString(found)) }?.apply()
    }
    private fun noteInvite() {
        val role = me?.invite
        inviteNew = role != null && prefs?.getString("invite:$did", null) != role
        // (Asked again after a no, it's a new one.)
        if (role == null) prefs?.edit()?.remove("invite:$did")?.apply()
    }

    /** Who the lists are about, by DID. */
    val accounts = mutableStateMapOf<String, AuthorInfo>()

    fun init(context: PlatformContext) { if (prefs == null) prefs = context.sharedPreferences("moderation") }

    /** Another account is in use ("" for none). What was last known of it
     *  holds until the AppView has answered: being offline doesn't lift a ban. */
    fun setAccount(now: String) {
        if (now == did) return
        did = now
        checkedAt = 0L
        me = saved<ModMe>("me:$now")
        meAt = saved<Long>("meAt:$now") ?: 0L; meTriedAt = 0L
        people = if (staff) saved<List<ModPerson>>("people:$now") else null
        waiting = emptyList(); reports = null; appeals = null
        noteInvite()
        mine = if (now.isBlank()) emptyList() else saved<List<ModAction>>(now).orEmpty()
        keepNotes(saved<List<ModAction>>("notes:$now") ?: mine, save = false)
        if (now.isNotBlank()) scope.launch { check() }
        // (Only someone who was one last time: for everybody else it's asked
        // once Settings is opened.)
        if (me != null) learnMe(again = true)
    }

    private inline fun <reified T> saved(key: String): T? =
        runCatching { prefs?.getString(key, null)?.let { com.mediaviewer.json.StellarJson.default.decodeFromString<T>(it) } }.getOrNull()

    private const val FRESH_MS = 10 * 60_000L

    /** Asks what holds for this account, unless that was just done. */
    suspend fun check(force: Boolean = false) {
        val of = did
        if (of.isBlank() || !force && currentTimeMillis() - checkedAt < FRESH_MS) return
        val found = try { remote?.limits(of) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return
        withContext(Dispatchers.Main) {
            if (of != did) return@withContext
            keepMine(found)
            // (This one doesn't say what an appeal of yours said.)
            val holds = found.map { it.id }.toSet()
            val old = notes.associateBy { it.id }
            keepNotes((found.map { it.copy(appeal_text = it.appeal_text ?: old[it.id]?.appeal_text) } + notes.filter { it.id !in holds }).sortedByDescending { it.id })
            // One that held and doesn't now was undone: only this says why.
            val now = currentTimeMillis() / 1000
            if (notes.any { it.id !in holds && it.undone == null && (it.until == null || it.until > now) }) learnMe(again = true)
        }
    }

    fun holds(action: ModAction) = action.undone == null && (action.until == null || action.until > currentTimeMillis() / 1000)
    private fun holding() = mine.filter(::holds)

    /** The action that keeps this account from [limit], if there is one. (A
     *  ban is everything.) */
    fun against(limit: ModLimit): ModAction? = holding().firstOrNull { limit.id in it.limits || ModLimit.APP.id in it.limits }
    val ban: ModAction? get() = against(ModLimit.APP)

    /** The same, asking first if what's known is old. */
    suspend fun stops(limit: ModLimit): Boolean { check(); return against(limit) != null }

    /** Whether this account is an admin, was asked to be one, and what its
     *  appeals say. Everyone's app asks this one, so never more often than
     *  [every] unless something was just done ([again]): the AppView's day has
     *  only so many requests. An invitation is told nowhere else. */
    fun learnMe(again: Boolean = false, every: Long = FRESH_MS) {
        val of = did
        val now = currentTimeMillis()
        if (of.isBlank() || !again && (now - meAt < every || every > FRESH_MS && now - meTriedAt < 30 * 60_000L)) return
        meTriedAt = now
        scope.launch {
            val found = try { remote?.me() } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return@launch
            withContext(Dispatchers.Main) {
                if (of != did) return@withContext
                me = found
                meAt = now
                noteInvite()
                // It says what was done about this account as well.
                // (As far as it goes back: the AppView's page is 50.)
                if (found.actions.size < 50) keepMine(found.actions.filter(::holds))
                keepNotes(found.actions)
                if (!staff && people != null) { people = null; reports = null; appeals = null; prefs?.edit()?.remove("people:$of")?.apply() }
                prefs?.edit()?.putString("meAt:$of", "$now")?.apply()
                prefs?.edit()?.apply { if (found.role == null && found.invite == null && found.tagsFrom == null) remove("me:$of") else putString("me:$of", com.mediaviewer.json.StellarJson.default.encodeToString(found.copy(actions = emptyList()))) }?.apply()
            }
        }
    }

    /** Names and pictures for [dids], all at once. */
    fun learn(dids: Collection<String>) {
        val new = dids.distinct().filter { it !in accounts }
        if (new.isEmpty()) return
        scope.launch {
            val found = try { remote?.accounts(new) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }.orEmpty()
            withContext(Dispatchers.Main) { found.forEach { accounts[it.did] = it } }
            com.mediaviewer.ui.ProfileColorStore.learnBanners(found.map { it.did to it.avatarUrl })
        }
    }

    suspend fun act(did: String, limits: Set<ModLimit>, reason: String, posts: List<String>, until: Long?, report: Long?) = send("act") {
        put("did", did)
        putJsonArray("limits") { limits.forEach { add(it.id) } }
        put("reason", reason)
        if (posts.isNotEmpty()) putJsonArray("posts") { posts.forEach { add(it) } }
        if (until != null) put("until", until)
        if (report != null) put("report", report)
    }
    suspend fun undo(action: Long, why: String) = send("undo") { put("action", action); put("why", why) }
    suspend fun decide(appeal: Long, accept: Boolean, answer: String) = send("decide") { put("appeal", appeal); put("accept", accept); put("answer", answer) }
    suspend fun close(report: Long) = send("close") { put("report", report) }
    suspend fun invite(did: String, role: String?) = send("invite") { put("did", did); put("role", role) }
    /** A trusted tagger, or not (any more). [undo]: every link they made, and
     *  what they did to many posts at once, goes too. */
    suspend fun trust(did: String, yes: Boolean, undo: Boolean = false) = send("trust") { put("did", did); put("yes", yes); put("undo", undo) }
    /** [tag] [kind] ("is", "adds", "finds") [other], for everyone. */
    suspend fun link(kind: String, tag: String, other: String) = send("link") { put("kind", kind); put("tag", tag); put("other", other) }
    suspend fun unlink(id: Long) = send("unlink") { put("id", id) }
    suspend fun join(accept: Boolean) { send("join") { put("accept", accept) }; learnMe(again = true) }
    suspend fun vote(action: Long, agree: Boolean?) = send("vote") { put("action", action); put("agree", agree) }
    suspend fun appeal(action: Long, text: String) { send("appeal") { put("action", action); put("text", text) }; check(force = true); learnMe(again = true) }
    suspend fun report(did: String, post: String?, text: String) = send("report") { put("did", did); if (post != null) put("post", post); put("text", text) }
    /** A tag, by each name it was given: the AppView knows who by. */
    suspend fun reportTag(post: String, tags: List<String>, text: String) = send("report") { put("post", post); putJsonArray("tags") { tags.forEach { add(it) } }; put("text", text) }
    /** Approves a tag of [post], removes it, or takes that back ([links] only). */
    suspend fun judge(post: String, tags: List<String>, ok: Boolean?) = send("judge") { put("post", post); putJsonArray("tags") { tags.forEach { add(it) } }; put("ok", ok) }
    /** All of that about [post], newest first ([links] only). */
    suspend fun judged(post: String) = (remote ?: error("Not signed in")).judged(post).also { all -> learn(all.map { it.by }) }
    /** Who gave [post] a tag (admins only). */
    suspend fun addedBy(post: String, tags: List<String>): List<String> = (remote ?: error("Not signed in")).addedBy(post, tags)

    private suspend fun send(name: String, body: JsonObjectBuilder.() -> Unit) = (remote ?: error("Not signed in")).send(name, body)
}
