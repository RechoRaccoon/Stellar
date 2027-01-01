package com.mediaviewer.repository

import com.mediaviewer.ui.matches
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.Log
import com.mediaviewer.model.*
import com.mediaviewer.network.BlueskyApi
import com.mediaviewer.network.NetworkClient
import com.mediaviewer.worker.BlueskyBlobResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.mediaviewer.network.toMediaType
import com.mediaviewer.network.toRequestBody
import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.bodyString
import com.mediaviewer.network.isSuccessful
import com.mediaviewer.platform.MediaBridge
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.nowIsoString
import com.mediaviewer.json.StellarJson
import com.mediaviewer.json.toKx
import com.mediaviewer.json.toCompat
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class BlueskyRepository {

    private var api: BlueskyApi = NetworkClient.buildBlueskyApi()
    private var baseUrl: String = "https://bsky.social/"

    /** Clients for other accounts' own servers, by address. */
    private val pdsApis = com.mediaviewer.platform.ConcurrentHashMap<String, BlueskyApi>()

    /** Someone's public records ([did]'s repo), read from the server their
     *  repo lives on. The signed-in server only holds the repos it hosts:
     *  bsky.social (how app-password sign-ins connected) passes the rest
     *  on, but the server an OAuth sign-in talks to directly doesn't, so
     *  Blogs, Reviews and the like came back empty from it. */
    private suspend fun publicListRecords(did: String, collection: String, limit: Int, cursor: String?) =
        runCatching { com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(did) }.getOrNull()
            ?.let { pds -> pdsApis[pds] ?: NetworkClient.buildBlueskyApi("$pds/").also { pdsApis[pds] = it } }
            .let { (it ?: api).listRecords(null, did, collection, limit, cursor) }

    fun updateServiceUrl(url: String) {
        if (url == baseUrl) return
        baseUrl = url
        api = NetworkClient.buildBlueskyApi(url)
        // (The chat client follows the account: resolved again when needed.)
        chatApi = api
        chatPdsResolvedFor = null
        resolvedPdsEndpoint = null
    }

    /** The current account's PDS host (e.g. "bsky.social") — used to mint
     *  the service-auth token video.bsky.app upload requires. */
    private fun currentPdsHost(): String = runCatching { com.mediaviewer.platform.uriHost(baseUrl) }.getOrNull() ?: "bsky.social"

    // ── Chat PDS resolution ──────────────────────────────────────────────────
    // chat.bsky.* calls must be routed through the account's ACTUAL PDS host,
    // not necessarily bsky.social (many accounts are sharded onto other PDS
    // instances even when they log in via bsky.social). Regular repo writes
    // work fine through bsky.social directly, so this is scoped to chat only.
    private var chatApi: BlueskyApi = api
    /** The account's real PDS (from its DID document), once resolved. */
    @kotlin.concurrent.Volatile private var resolvedPdsEndpoint: String? = null
    private var chatPdsResolvedFor: String? = null
    // Bug fix ("From Friends works immediately, but says Feed Empty once the
    // background preload finishes"): ensureChatApi used to set
    // `chatPdsResolvedFor` *before* the network resolution below had actually
    // finished. At app launch, `loadDmConversations` and `preloadFriendsFeed`
    // both call into chat.bsky.* endpoints nearly simultaneously — whichever
    // got there first would mark the DID "resolved" immediately, so the other
    // one's call to ensureChatApi returned right away too, using `chatApi`
    // while it was still the default bsky.social-backed client (not yet
    // pointed at the account's real PDS). That silently returned zero
    // messages instead of erroring, and the empty result got cached as if it
    // were the real (empty) answer. A live fetch triggered later — well after
    // that first resolution had time to finish — always worked, which is
    // exactly the "works immediately, breaks once preloaded" symptom. This
    // mutex makes a second concurrent caller for the same DID actually wait
    // for the first one's resolution instead of racing past it.
    private val chatApiMutex = Mutex()

    private suspend fun ensureChatApi(myDid: String) {
        if (chatPdsResolvedFor == myDid) return
        chatApiMutex.withLock {
            // Re-check inside the lock: another caller may have already
            // finished resolving this exact DID while we were waiting.
            if (chatPdsResolvedFor == myDid) return@withLock
            runCatching {
                val resp = PlainHttp.get("https://plc.directory/$myDid")
                resp.let { r ->
                    if (!r.isSuccessful) return@runCatching
                    val body = r.bodyString()
                    val json = com.mediaviewer.json.JsonParser.parseString(body).asJsonObject
                    val services = json.getAsJsonArray("service") ?: return@runCatching
                    for (s in services) {
                        val obj = s.asJsonObject
                        if (obj.get("id")?.asString == "#atproto_pds") {
                            val endpoint = obj.get("serviceEndpoint")?.asString ?: continue
                            resolvedPdsEndpoint = endpoint.trimEnd('/')
                            chatApi = NetworkClient.buildBlueskyApi(endpoint.trimEnd('/') + "/")
                            return@runCatching
                        }
                    }
                }
            }
            // Only mark this DID "resolved" once the attempt has actually
            // finished (success or failure) — on failure chatApi silently
            // stays whatever it already was, same as before, it just no
            // longer lets a concurrent second caller skip ahead of it.
            chatPdsResolvedFor = myDid
        }
    }

    // ── Talking to Bluesky's services directly (not through the PDS) ─────────
    // Every app.bsky.* / chat.bsky.* call normally goes to the user's PDS,
    // which forwards it to the AppView or the chat service. Anything polled
    // (new DMs every few seconds, the Inbox's unread count) therefore counted
    // against the PDS's per-account rate limit, all day long — the classic
    // way a notifications feature gets an account rate-limited.
    //
    // Bluesky's own answer is service auth: the PDS signs a token for one
    // specific method (lxm) and one specific service (aud), valid for up to
    // an hour, and the app then calls that service directly with it. So each
    // polled method costs the PDS ONE call per hour instead of hundreds, and
    // the polling itself lands on the AppView / chat service. If a token
    // can't be minted (older PDS, restricted app password…), the call simply
    // goes through the PDS as before.
    private val appViewDirect by lazy { NetworkClient.buildDirectServiceApi("https://api.bsky.app/") }
    private val chatDirect by lazy { NetworkClient.buildDirectServiceApi("https://api.bsky.chat/") }
    private data class ServiceToken(val token: String, val expiresAtMs: Long)
    private val serviceTokens = com.mediaviewer.platform.ConcurrentHashMap<String, ServiceToken>()
    /** aud|lxm → when minting may be retried after a failure. */
    private val serviceTokenBackoff = com.mediaviewer.platform.ConcurrentHashMap<String, Long>()
    private val serviceTokenMutex = Mutex()

    private suspend fun serviceToken(pdsToken: String, myDid: String, aud: String, lxm: String): String? {
        // (Whose it is too: after switching accounts, the last one's would
        // answer as that account for up to an hour.)
        val key = "$myDid|$aud|$lxm"
        val now = com.mediaviewer.platform.currentTimeMillis()
        serviceTokens[key]?.takeIf { it.expiresAtMs - now > 2 * 60_000 }?.let { return it.token }
        if ((serviceTokenBackoff[key] ?: 0L) > now) return null
        return serviceTokenMutex.withLock {
            serviceTokens[key]?.takeIf { it.expiresAtMs - com.mediaviewer.platform.currentTimeMillis() > 2 * 60_000 }?.let { return@withLock it.token }
            runCatching {
                ensureChatApi(myDid)
                val expSec = com.mediaviewer.platform.currentTimeMillis() / 1000 + 59 * 60
                val resp = chatApi.getServiceAuth("Bearer $pdsToken", aud = aud, lxm = lxm, exp = expSec)
                resp.body()?.token?.also { serviceTokens[key] = ServiceToken(it, expSec * 1000) }
            }.getOrNull().also { t ->
                // Couldn't mint one: use the PDS route for a while, then try again.
                if (t == null) serviceTokenBackoff[key] = com.mediaviewer.platform.currentTimeMillis() + 15 * 60_000
            }
        }
    }

    private val stellarTokens = com.mediaviewer.platform.ConcurrentHashMap<String, Pair<String, Long>>()

    /** A token that proves to Stellar's AppView that it's this account asking,
     *  for its method [name] alone. One is good for a few minutes, so asking
     *  the same thing again doesn't wait for another. */
    suspend fun stellarToken(pdsToken: String, did: String, name: String): Result<String> = runCatching {
        val until = com.mediaviewer.platform.currentTimeMillis() / 1000 + 5 * 60
        stellarTokens["$did|$name"]?.let { (kept, exp) -> if (exp - 60 > until - 5 * 60) return@runCatching kept }
        ensureChatApi(did)
        val resp = chatApi.getServiceAuth(
            "Bearer $pdsToken", aud = com.mediaviewer.network.AppView.SERVICE, lxm = com.mediaviewer.network.AppView.METHOD + name,
            exp = until
        )
        resp.body()?.token?.also { stellarTokens["$did|$name"] = it to until } ?: error("Sign-in check ${resp.code()}: ${resp.errorBody()?.string()}")
    }

    /** Runs [call] straight against a Bluesky service with a service-auth
     *  token when possible, else through the PDS ([fallback]). */
    private suspend fun <T> viaService(
        pdsToken: String, myDid: String, aud: String, lxm: String,
        direct: BlueskyApi, fallback: BlueskyApi,
        call: suspend (BlueskyApi, String) -> com.mediaviewer.network.Response<T>
    ): com.mediaviewer.network.Response<T> {
        val st = if (myDid.isNotBlank()) serviceToken(pdsToken, myDid, aud, lxm) else null
        if (st != null) {
            val r = runCatching { call(direct, "Bearer $st") }.getOrNull()
            if (r != null && r.code() != 401 && r.code() != 403) return r
            // Rejected (expired/revoked): drop it; the PDS route answers now.
            serviceTokens.remove("$myDid|$aud|$lxm")
        }
        return call(fallback, "Bearer $pdsToken")
    }

    private suspend fun <T> viaAppView(pdsToken: String, myDid: String, lxm: String, call: suspend (BlueskyApi, String) -> com.mediaviewer.network.Response<T>) =
        viaService(pdsToken, myDid, "did:web:api.bsky.app", lxm, appViewDirect, api, call)

    /** Gets what a profile needs to be read without the PDS ready, so there's
     *  another way to it once the PDS is slow ([soonest]). One small request
     *  each, once an hour. */
    suspend fun readySecondWay(pdsToken: String, myDid: String) {
        for (lxm in listOf("app.bsky.actor.getProfile", "app.bsky.feed.getAuthorFeed", "app.bsky.feed.getPosts")) serviceToken(pdsToken, myDid, "did:web:api.bsky.app", lxm)
    }

    /**
     * What's on screen mustn't wait for one slow server. The PDS is asked, as
     * for everything; when it fails or hasn't answered in [SECOND_WAY_MS],
     * Bluesky's AppView is asked directly as well, and the first good answer
     * is taken. Without a token for that (see [readySecondWay]) it's the PDS
     * alone: getting one would mean waiting for that same server.
     */
    private suspend fun <T> soonest(
        pdsToken: String, myDid: String, lxm: String, call: suspend (BlueskyApi, String) -> com.mediaviewer.network.Response<T>
    ): com.mediaviewer.network.Response<T> = coroutineScope {
        val st = serviceTokens["$myDid|did:web:api.bsky.app|$lxm"]?.takeIf { it.expiresAtMs > com.mediaviewer.platform.currentTimeMillis() + 60_000 }?.token
            ?: return@coroutineScope call(api, "Bearer $pdsToken")
        val pds = async { runCatching { call(api, "Bearer $pdsToken") } }
        withTimeoutOrNull(SECOND_WAY_MS) { pds.await() }?.let { if (it.getOrNull()?.isSuccessful == true) return@coroutineScope it.getOrThrow() }
        val direct = async { runCatching { call(appViewDirect, "Bearer $st") } }
        val (first, other) = select {
            direct.onAwait { it to pds }
            // (Failed already: only the other one is worth waiting for.)
            if (!pds.isCompleted) pds.onAwait { it to direct }
        }
        val good = first.takeIf { it.getOrNull()?.isSuccessful == true } ?: other.await().takeIf { it.getOrNull()?.isSuccessful == true }
        // (Neither: what the PDS said, as an expired sign-in is told by it.)
        val answer = good ?: pds.await()
        pds.cancel(); direct.cancel()
        answer.getOrThrow()
    }

    private suspend fun <T> viaChat(pdsToken: String, myDid: String, lxm: String, call: suspend (BlueskyApi, String) -> com.mediaviewer.network.Response<T>): com.mediaviewer.network.Response<T> {
        ensureChatApi(myDid)
        return viaService(pdsToken, myDid, "did:web:api.bsky.chat", lxm, chatDirect, chatApi, call)
    }

    // ── Inbox (notifications) ────────────────────────────────────────────────

    suspend fun getNotificationUnreadCount(token: String, myDid: String): Result<Int> = runCatching {
        val resp = viaAppView(token, myDid, "app.bsky.notification.getUnreadCount") { a, auth -> a.getNotificationUnreadCount(auth) }
        resp.body()?.count ?: error("Unread count ${resp.code()}: ${errorBodyText(resp)}")
    }

    suspend fun listNotifications(token: String, myDid: String, cursor: String? = null, limit: Int = 30, reasons: List<String>? = null): Result<BskyListNotificationsResponse> = runCatching {
        val resp = viaAppView(token, myDid, "app.bsky.notification.listNotifications") { a, auth -> a.listNotifications(auth, limit, cursor, reasons) }
        resp.body() ?: error("Notifications ${resp.code()}: ${errorBodyText(resp)}")
    }

    suspend fun markNotificationsSeen(token: String, myDid: String): Result<Unit> = runCatching {
        val seenAt = com.mediaviewer.platform.nowIsoString()
        val resp = viaAppView(token, myDid, "app.bsky.notification.updateSeen") { a, auth -> a.updateNotificationsSeen(auth, BskyUpdateSeenRequest(seenAt)) }
        if (!resp.isSuccessful) error("updateSeen ${resp.code()}")
    }

    /** Posts by URI, for the Inbox's "liked your post: …" previews. */
    suspend fun getPostsByUri(token: String, myDid: String, uris: List<String>): Map<String, BskyPost> = coroutineScope {
        // Batches in parallel rather than one after another.
        uris.distinct().chunked(25).map { batch ->
            async {
                runCatching {
                    viaAppView(token, myDid, "app.bsky.feed.getPosts") { a, auth -> a.getPosts(auth, batch) }
                }.getOrNull()?.body()?.posts.orEmpty()
            }
        }.awaitAll().flatten().associateBy { it.uri }
    }

    // ── Starting chats ───────────────────────────────────────────────────────

    /** Someone's handle as it's searched for: Bluesky finds nobody by "@name". */
    private fun nameTyped(q: String) = q.trim().trimStart('@').trim()

    suspend fun searchActorsTypeahead(token: String, myDid: String, typed: String): Result<List<BskyActorBasic>> = runCatching {
        val q = nameTyped(typed).ifEmpty { return@runCatching emptyList() }
        val resp = viaAppView(token, myDid, "app.bsky.actor.searchActorsTypeahead") { a, auth -> a.searchActorsTypeahead(auth, q, 25) }
        val actors = resp.body()?.actors ?: error("Search ${resp.code()}: ${errorBodyText(resp)}")
        actors.forEach { com.mediaviewer.util.BlockedAccounts.noteViewer(it.did, it.viewer) }
        actors.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.did) }
    }

    /** The New chat popup's "Suggested" list, the way Bluesky's own app
     *  builds it: the accounts you follow, most recently followed first
     *  (getFollows' own order), one page at a time. Filtering by who can
     *  actually be messaged happens in MainViewModel. */
    suspend fun getFollowsForChat(token: String, myDid: String, cursor: String?): Result<Pair<List<BskyActorBasic>, String?>> = runCatching {
        val resp = api.getFollowsFull("Bearer $token", myDid, 100, cursor)
        if (!resp.isSuccessful) error("getFollows ${resp.code()}: ${resp.message()}")
        val body = resp.body() ?: error("getFollows: empty body")
        body.follows.forEach { com.mediaviewer.util.BlockedAccounts.noteViewer(it.did, it.viewer) }
        Pair(body.follows.filter { it.did != myDid && !com.mediaviewer.util.BlockedAccounts.isHidden(it.did) }, body.cursor)
    }

    /** Whether a 1:1 chat with [did] can be started (their "who can message
     *  me" setting, blocks, etc.), and the existing chat if there is one. */
    suspend fun getConvoAvailability(token: String, myDid: String, did: String): Result<BskyConvoAvailabilityResponse> = runCatching {
        val resp = viaChat(token, myDid, "chat.bsky.convo.getConvoAvailability") { a, auth -> a.getConvoAvailability(auth, listOf(did)) }
        resp.body() ?: error("Availability ${resp.code()}: ${errorBodyText(resp)}")
    }

    suspend fun createGroup(token: String, myDid: String, memberDids: List<String>, name: String): Result<BskyConvoView> = runCatching {
        ensureChatApi(myDid)
        val resp = viaChat(token, myDid, "chat.bsky.group.createGroup") { a, auth -> a.createGroup(auth, BskyCreateGroupRequest(memberDids, name)) }
        resp.body()?.convo ?: error("Couldn't create the group (${resp.code()}: ${errorBodyText(resp)})")
    }

    suspend fun markConvoRead(token: String, myDid: String, convoId: String): Result<Unit> = runCatching {
        val resp = viaChat(token, myDid, "chat.bsky.convo.updateRead") { a, auth -> a.updateConvoRead(auth, BskyUpdateReadRequest(convoId)) }
        if (!resp.isSuccessful) error("updateRead ${resp.code()}")
    }

    /** A group chat from createGroup/listConvos as a [DmConversation]. */
    fun conversationFor(convo: BskyConvoView, myDid: String): DmConversation =
        if (convo.isGroup) groupConversation(convo, myDid) else directConversation(convo, myDid)

    // ── Auth ──────────────────────────────────────────────────────────────────

    suspend fun login(identifier: String, password: String): Result<BskySession> = runCatching {
        val resp = api.createSession(BskyCreateSessionRequest(identifier, password))
        resp.body() ?: error("Login failed: ${resp.code()} ${resp.message()}")
    }

    suspend fun refreshToken(refreshJwt: String): Result<BskyRefreshResponse> = runCatching {
        oauthRefresh(refreshJwt)?.let { return@runCatching it }
        val resp = api.refreshSession("Bearer $refreshJwt")
        resp.body() ?: throw refreshRefused(resp)
    }

    /** Only the server saying the sign-in itself is no good means it's over.
     *  Busy, unreachable or anything else, and it's as good as before. */
    private fun refreshRefused(resp: com.mediaviewer.network.Response<*>): Exception =
        if (resp.code() == 400 || resp.code() == 401) com.mediaviewer.util.oauth.SignInOver("Refresh failed: ${resp.code()}")
        else IllegalStateException("Refresh failed: ${resp.code()}")

    /** Refreshes a session that lives on [serviceUrl] (an account that
     *  isn't the active one — it may be on another server). */
    suspend fun refreshTokenAt(serviceUrl: String, refreshJwt: String): Result<BskyRefreshResponse> = runCatching {
        oauthRefresh(refreshJwt)?.let { return@runCatching it }
        val client = if (serviceUrl == baseUrl) api else NetworkClient.buildBlueskyApi(serviceUrl)
        val resp = client.refreshSession("Bearer $refreshJwt")
        resp.body() ?: error("Refresh failed: ${resp.code()}")
    }

    /** An OAuth session's refresh (its server's token endpoint, not
     *  refreshSession); null when [refreshToken] isn't an OAuth one. */
    private suspend fun oauthRefresh(refreshToken: String): BskyRefreshResponse? {
        val s = com.mediaviewer.util.oauth.AtprotoOAuth.refresh(refreshToken) ?: return null
        return BskyRefreshResponse(accessJwt = s.access, refreshJwt = s.refresh, did = s.did, handle = s.handle)
    }

    /** The account has email two-factor sign-in on: Bluesky has just
     *  emailed a code, which has to be sent along with the password. */
    class SignInCodeRequired : Exception("Enter the code Bluesky just emailed you")

    /** What a server said went wrong, in its own words where it gave any. */
    private fun serverMessage(resp: com.mediaviewer.network.Response<*>, fallback: String): Pair<String, String> {
        val text = runCatching { resp.errorBody()?.string() }.getOrNull().orEmpty()
        val obj = runCatching { StellarJson.default.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject }.getOrNull()
        val code = (obj?.get("error") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        val message = (obj?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        return code to (message ?: "$fallback (${resp.code()})")
    }

    /**
     * Which server [identifier] signs in at. Any AT Protocol handle works:
     * the handle is resolved to its DID, and the DID's own document says
     * where the account's PDS is. Accounts hosted by Bluesky (and email
     * sign-ins) use bsky.social. Only HTTPS servers are ever used — the
     * password is sent to the account's own server and nowhere else.
     */
    suspend fun resolveLoginService(identifier: String): String = withContext(ioDispatcher) {
        val id = identifier.trim().removePrefix("@").lowercase()
        val default = com.mediaviewer.util.BskyServices.DEFAULT
        // An email address, or a Bluesky-hosted handle: nothing to look up.
        if (id.isBlank() || (id.contains('@') && !id.startsWith("did:")) || id.endsWith(".bsky.social")) return@withContext default
        val did = if (id.startsWith("did:")) id else resolveHandleToDid(id) ?: return@withContext default
        val endpoint = runCatching { BlueskyBlobResolver.pdsEndpoint(did) }.getOrNull() ?: return@withContext default
        val host = runCatching { com.mediaviewer.platform.uriHost(endpoint) }.getOrNull().orEmpty().lowercase()
        when {
            host.isBlank() || host == "bsky.social" || host.endsWith(".bsky.network") -> default
            !endpoint.startsWith("https://") -> error("That account's server doesn't use a secure connection")
            else -> endpoint.trimEnd('/') + "/"
        }
    }

    /** handle → DID (see resolveHandleToDid). */
    suspend fun didForHandle(handle: String): String? = resolveHandleToDid(handle)

    /** handle → DID, the three ways AT Protocol defines (first that answers). */
    private suspend fun resolveHandleToDid(handle: String): String? {
        fun didIn(text: String?): String? = text?.let { Regex("""did:(?:plc|web):[A-Za-z0-9._:%-]+""").find(it)?.value }
        // 1. Bluesky's public index (knows nearly every handle on the network).
        runCatching {
            val r = PlainHttp.get("https://public.api.bsky.app/xrpc/com.atproto.identity.resolveHandle", query = listOf("handle" to handle))
            if (r.isSuccessful) didIn(r.bodyString())?.let { return it }
        }
        // 2. The handle's own website.
        runCatching {
            val r = PlainHttp.get("https://$handle/.well-known/atproto-did")
            if (r.isSuccessful) didIn(r.bodyString().take(200))?.let { return it }
        }
        // 3. The handle's DNS record (read over HTTPS).
        runCatching {
            val r = PlainHttp.get(
                "https://cloudflare-dns.com/dns-query", listOf("name" to "_atproto.$handle", "type" to "TXT"),
                headers = listOf("Accept" to "application/dns-json")
            )
            if (r.isSuccessful) didIn(r.bodyString())?.let { return it }
        }
        return null
    }

    /** Signs in at [serviceUrl] with an app password or the account's own
     *  password. [authFactorToken] is the emailed code, when one is needed
     *  (the failure is then [SignInCodeRequired]). */
    suspend fun loginAt(serviceUrl: String, identifier: String, password: String, authFactorToken: String? = null): Result<BskySession> = runCatching {
        val client = if (serviceUrl == baseUrl) api else NetworkClient.buildBlueskyApi(serviceUrl)
        val resp = client.createSession(BskyCreateSessionRequest(identifier, password, authFactorToken?.trim()?.takeIf { it.isNotBlank() }))
        resp.body() ?: run {
            val (code, message) = serverMessage(resp, "Sign in failed")
            if (code == "AuthFactorTokenRequired") throw SignInCodeRequired()
            error(if (resp.code() == 401) "Wrong handle or password" else message)
        }
    }

    // ── Create Account (on Bluesky's own server) ────────────────────────

    private val signupApi by lazy { NetworkClient.buildBlueskyApi(com.mediaviewer.util.BskyServices.DEFAULT) }

    /** Whether Bluesky wants its "are you human" check before an account
     *  can be made (it does, as a rule). */
    suspend fun signupNeedsVerification(): Boolean = withContext(ioDispatcher) {
        runCatching {
            val body = signupApi.describeServer().body()
            body?.get("phoneVerificationRequired")?.takeIf { it.isJsonPrimitive }?.asBoolean
        }.getOrNull() ?: true
    }

    /** True = free, false = taken, null = couldn't tell. */
    suspend fun isHandleAvailable(handle: String): Boolean? = withContext(ioDispatcher) {
        runCatching {
            val resp = signupApi.resolveHandle(handle)
            when {
                resp.isSuccessful -> false
                resp.code() == 400 -> true
                else -> null
            }
        }.getOrNull()
    }

    suspend fun createAccount(email: String, handle: String, password: String, verificationCode: String?): Result<BskySession> = withContext(ioDispatcher) {
        runCatching {
            val body = LinkedHashMap<String, String>()
            body["email"] = email.trim()
            body["handle"] = handle
            body["password"] = password
            if (!verificationCode.isNullOrBlank()) body["verificationCode"] = verificationCode
            val resp = signupApi.createAccount(body)
            resp.body()?.takeIf { it.accessJwt.isNotBlank() && it.did.isNotBlank() } ?: error(serverMessage(resp, "Couldn't create the account").second)
        }
    }

    /** Asks Bluesky to email the confirmation code for a new account. */
    suspend fun requestEmailConfirmation(accessJwt: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val resp = signupApi.requestEmailConfirmation("Bearer $accessJwt")
            if (!resp.isSuccessful) error(serverMessage(resp, "Couldn't send the email").second)
        }
    }

    suspend fun confirmEmail(accessJwt: String, email: String, code: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val resp = signupApi.confirmEmail("Bearer $accessJwt", mapOf("email" to email.trim(), "token" to code.trim()))
            if (!resp.isSuccessful) {
                val (kind, message) = serverMessage(resp, "That code didn't work")
                error(if (kind == "InvalidToken" || kind == "ExpiredToken") "That code isn't right, or it has expired" else message)
            }
        }
    }

    /** Stores a new account's date of birth where Bluesky keeps it (its
     *  own preferences), as the official app does at sign-up. */
    suspend fun setBirthDate(accessJwt: String, isoDate: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val getResp = signupApi.getPreferences("Bearer $accessJwt")
            val preferences = (getResp.body()?.preferences ?: emptyList()).filterNot {
                it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("personalDetailsPref") == true
            }.toMutableList()
            preferences.add(com.mediaviewer.json.JsonObject().apply {
                addProperty("\$type", "app.bsky.actor.defs#personalDetailsPref")
                addProperty("birthDate", isoDate)
            })
            val putResp = signupApi.putPreferences("Bearer $accessJwt", BskyPreferencesResponse(preferences))
            if (!putResp.isSuccessful) error("Preferences ${putResp.code()}")
        }
    }

    // ── Feed ──────────────────────────────────────────────────────────────────

    /** A feed's page, its first one never older than what was there before
     *  (see [com.mediaviewer.util.FreshAnswer]). */
    private suspend fun fresh(
        key: String, cursor: String?, call: suspend () -> com.mediaviewer.network.Response<BskyTimelineResponse>
    ): com.mediaviewer.network.Response<BskyTimelineResponse> =
        if (!cursor.isNullOrBlank()) call()
        else com.mediaviewer.util.FreshAnswer.of(key, { r -> r.body()?.feed?.mapNotNull { com.mediaviewer.util.isoMs(it.reason?.indexedAt?.takeIf { t -> t.isNotBlank() } ?: it.post.indexedAt) } }, call)

    suspend fun getTimeline(token: String, cursor: String? = null, limit: Int = 50)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = fresh(com.mediaviewer.util.FreshAnswer.feed(FOLLOWING_FEED_URI), cursor) { api.getTimeline("Bearer $token", limit, cursor) }
        val body = resp.body() ?: error("Timeline ${resp.code()}: ${resp.message()}")
        Pair(body.feed.flatMap { withReposter(it, parseFeedItemSafe(it)) }, body.cursor)
    }

    suspend fun getFeed(token: String, feedUri: String, cursor: String? = null, limit: Int = 50)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = fresh(com.mediaviewer.util.FreshAnswer.feed(feedUri), cursor) { api.getFeed("Bearer $token", feedUri, limit, cursor) }
        val body = resp.body() ?: error("Feed ${resp.code()}: ${resp.message()}")
        Pair(body.feed.flatMap { withReposter(it, parseFeedItemSafe(it)) }, body.cursor)
    }

    suspend fun getActorLikes(token: String, did: String, cursor: String? = null)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = api.getActorLikes("Bearer $token", did, 100, cursor)
        val body = resp.body() ?: error("Likes ${resp.code()}")
        Pair(body.feed.flatMap { parseFeedItemSafe(it) }, body.cursor)
    }

    /** Batch-hydrates arbitrary post URIs into MediaItems — used by the AI
     *  Tagging feature's search (TaggingRepository only stores URIs/tags
     *  locally, not full post content, so a search hit's URI has to be
     *  turned back into something the feed UI can render). Reuses the same
     *  getPosts + parseFeedItemSafe pattern as the DM-shared-posts hydration
     *  above. [orFail]: fails if any of them couldn't be read, rather than
     *  leaving those out as if they were gone. */
    suspend fun getPostsByUris(token: String, uris: List<String>, orFail: Boolean = false): Result<List<MediaItem>> = runCatching {
        if (uris.isEmpty()) return@runCatching emptyList()
        // Batches of 25 (the API's most), six at a time — a whole tagged
        // dataset can be thousands of posts — and order is kept per batch.
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        coroutineScope {
            uris.chunked(25).map { batch ->
                async {
                    gate.withPermit {
                        var resp = runCatching { api.getPosts("Bearer $token", batch) }.getOrNull()
                        // One more try after a moment if the server was busy.
                        if (resp == null || resp.code() == 429 || resp.code() >= 500) {
                            delay(1500)
                            resp = runCatching { api.getPosts("Bearer $token", batch) }.getOrNull()
                        }
                        val body = resp?.takeIf { it.isSuccessful }?.body()
                        if (body == null && orFail) error("Posts ${resp?.code()}")
                        body?.posts?.flatMap { post -> parseFeedItemSafe(BskyFeedItem(post = post)) } ?: emptyList()
                    }
                }
            }.awaitAll().flatten()
        }
    }

    /**
     * Just the numbers of [uris] (likes, reposts, saves, comments, posted
     * date) — the Tagged search's index (util/TaggedStats). 25 a request,
     * six requests at a time. A post missing from a request that did
     * succeed no longer exists and comes back marked gone; a request that
     * failed leaves its posts out, to be tried again another time.
     */
    suspend fun getPostStats(token: String, uris: List<String>): Map<String, com.mediaviewer.util.PostStat> {
        if (uris.isEmpty()) return emptyMap()
        val now = com.mediaviewer.platform.currentTimeMillis()
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        return coroutineScope {
            uris.chunked(25).map { batch ->
                async {
                    gate.withPermit {
                        var resp = runCatching { api.getPosts("Bearer $token", batch) }.getOrNull()
                        if (resp == null || resp.code() == 429 || resp.code() >= 500) {
                            delay(1500)
                            resp = runCatching { api.getPosts("Bearer $token", batch) }.getOrNull()
                        }
                        val body = resp?.takeIf { it.isSuccessful }?.body() ?: return@withPermit emptyMap()
                        val found = body.posts.associate { post ->
                            post.uri to com.mediaviewer.util.PostStat(
                                likes = post.likeCount ?: 0, reposts = post.repostCount ?: 0,
                                saves = post.bookmarkCount ?: 0, replies = post.replyCount ?: 0,
                                createdMs = post.record.createdAt?.let { runCatching { com.mediaviewer.platform.parseIsoInstantMillis(it) }.getOrNull() } ?: 0L,
                                fetchedMs = now
                            )
                        }
                        batch.associateWith { uri -> found[uri] ?: com.mediaviewer.util.PostStat(0, 0, 0, 0, 0L, now, gone = true) }
                    }
                }
            }.awaitAll().fold(HashMap<String, com.mediaviewer.util.PostStat>()) { acc, m -> acc.putAll(m); acc }
        }
    }

    // ── Saved Feeds — robust JSON parsing ────────────────────────────────────

    // Slot kinds preserved from the raw preferences, in pin order, so the final
    // list can be reassembled in the order the user actually arranged them —
    // including the "Following" timeline, which isn't a feed generator at all
    // and so can't be resolved through getFeedGenerators.
    private data class PrefSlot(val isTimeline: Boolean, val uri: String, val isList: Boolean = false, val pinned: Boolean = false)

    /** The account's "Enable adult content" setting (app.bsky.actor.defs#
     *  adultContentPref) — off unless it was turned on at bsky.app. */
    suspend fun getAdultContentEnabled(token: String): Result<Boolean> = getAdultContentPrefs(token).map { it.first }

    /** The account's adult-content moderation settings: "Enable adult
     *  content", and Bluesky's own content labels' settings (label →
     *  "ignore" / "warn" / "hide"; only the global ones, not a labeler's). */
    suspend fun getAdultContentPrefs(token: String): Result<Pair<Boolean, Map<String, String>>> = runCatching {
        val resp = api.getPreferences("Bearer $token")
        if (!resp.isSuccessful) error("Prefs HTTP ${resp.code()}")
        val body = resp.body() ?: error("Prefs: empty body")
        var enabled = false
        val labels = HashMap<String, String>()
        for (p in body.preferences) {
            if (!p.isJsonObject) continue
            val o = p.asJsonObject
            val type = o.get("\$type")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            when {
                type.endsWith("adultContentPref") ->
                    enabled = o.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
                type.endsWith("contentLabelPref") -> {
                    val labeler = o.get("labelerDid")?.takeIf { it.isJsonPrimitive }?.asString
                    if (!labeler.isNullOrBlank()) continue
                    val label = o.get("label")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                    val vis = o.get("visibility")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                    labels[label] = vis
                }
            }
        }
        enabled to labels
    }

    suspend fun getSavedFeeds(token: String, did: String): Result<List<BskyFeedInfo>> = runCatching {
        val slots = mutableListOf<PrefSlot>()

        // Fetch the user's actual saved/pinned feed preferences.
        // Bluesky accounts use EITHER the V2 format OR the legacy V1 format — never both
        // meaningfully — so we use V2 if present, otherwise fall back to V1.
        var prefsError: String? = null
        runCatching {
            val resp = try { api.getPreferences("Bearer $token") } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // No connection yet (a cold start, waking up): a failure, not
                // "no saved feeds" — which used to come back as an empty list
                // that stuck in the Hub's Feeds row until a restart.
                prefsError = "Prefs: ${e.message ?: e::class.simpleName}"; return@runCatching
            }
            if (!resp.isSuccessful) { prefsError = "Prefs HTTP ${resp.code()}"; return@runCatching }
            val body = resp.body() ?: run { prefsError = "Prefs: empty body"; return@runCatching }

            val v2 = body.preferences.firstOrNull {
                it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPrefV2") == true
            }
            if (v2 != null) {
                val items = v2.asJsonObject.getAsJsonArray("items")
                items?.forEach { item ->
                    if (!item.isJsonObject) return@forEach
                    val itemObj = item.asJsonObject
                    // Known types per the app.bsky.actor.defs#savedFeed lexicon are
                    // "feed", "list", and "timeline" — the pinned "Following" home
                    // feed is a "timeline" slot with value "following", not an
                    // at:// feed generator URI, so it needs separate handling or it
                    // silently disappears from the saved-feeds list.
                    val pinned = runCatching { itemObj.get("pinned")?.asBoolean }.getOrNull() == true
                    when (itemObj.get("type")?.asString) {
                        "feed" -> itemObj.get("value")?.asString?.let { v ->
                            if (v.startsWith("at://")) slots.add(PrefSlot(isTimeline = false, uri = v, pinned = pinned))
                        }
                        "timeline" -> slots.add(PrefSlot(isTimeline = true, uri = FOLLOWING_FEED_URI, pinned = pinned))
                        // "list": a List pinned as a feed (Bluesky's own app
                        // does this too). Not a feed generator — its name and
                        // cover come from the list itself, see below.
                        "list" -> itemObj.get("value")?.asString?.let { v ->
                            if (v.startsWith("at://")) slots.add(PrefSlot(isTimeline = false, uri = v, isList = true, pinned = pinned))
                        }
                    }
                }
            } else {
                val v1 = body.preferences.firstOrNull {
                    it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPref") == true
                }
                if (v1 != null) {
                    val obj = v1.asJsonObject
                    val pinned = obj.getAsJsonArray("pinned")?.mapNotNull { it.asString } ?: emptyList()
                    val saved  = obj.getAsJsonArray("saved")?.mapNotNull { it.asString }  ?: emptyList()
                    (pinned + saved).filter { it.startsWith("at://") }.distinct().forEach {
                        slots.add(PrefSlot(isTimeline = false, uri = it, pinned = it in pinned))
                    }
                }
            }
        }

        val feedUris = slots.filter { !it.isTimeline && !it.isList }.map { it.uri }.distinct()
        val infoByUri = mutableMapOf<String, BskyFeedInfo>()
        // Lists pinned as feeds: name + cover straight from each list.
        val listUris = slots.filter { it.isList }.map { it.uri }.distinct()
        if (listUris.isNotEmpty()) {
            coroutineScope {
                listUris.map { uri -> async { uri to runCatching { getListInfo(token, uri).getOrNull() }.getOrNull() } }.awaitAll()
            }.forEach { (uri, info) -> if (info != null) infoByUri[uri] = info }
        }
        if (feedUris.isNotEmpty()) {
            feedUris.chunked(25).forEach { batch ->
                val batchResult = runCatching { api.getFeedGenerators("Bearer $token", batch) }
                val batchBody = batchResult.getOrNull()?.takeIf { it.isSuccessful }?.body()
                if (batchBody != null) {
                    batchBody.feeds.forEach { infoByUri[it.uri] = BskyFeedInfo(it.uri, it.displayName, it.avatar, it.acceptsInteractions, it.did) }
                } else {
                    // One bad URI shouldn't sink the whole batch — retry individually
                    batch.forEach { uri ->
                        runCatching { api.getFeedGenerators("Bearer $token", listOf(uri)) }
                            .getOrNull()?.body()?.feeds?.firstOrNull()?.let {
                                infoByUri[it.uri] = BskyFeedInfo(it.uri, it.displayName, it.avatar, it.acceptsInteractions, it.did)
                            }
                    }
                }
            }
        }

        // Reassemble in the user's original pin order, substituting the synthetic
        // "Following" entry for timeline slots.
        val allFeeds = mutableListOf<BskyFeedInfo>()
        val seen = mutableSetOf<String>()
        slots.forEach { slot ->
            val info = if (slot.isTimeline) BskyFeedInfo(FOLLOWING_FEED_URI, "Following", null) else infoByUri[slot.uri]
            if (info != null && seen.add(info.uri)) allFeeds.add(info.copy(pinned = slot.pinned))
        }

        // Couldn't read the saved list at all: a failure, never the
        // fallback below standing in for it.
        prefsError?.let { error(it) }

        // Fallback: feeds the user created themself (only if they have no saved feeds at all)
        if (allFeeds.isEmpty()) {
            runCatching { api.getActorFeeds("Bearer $token", did, 30) }
                .getOrNull()?.body()?.feeds?.forEach {
                    allFeeds.add(BskyFeedInfo(it.uri, it.displayName, it.avatar))
                }
        }

        // Saved feeds, but none of them could be looked up (the connection
        // dropped part way): a failure too, so it's tried again instead of
        // the row showing only "Following".
        if (feedUris.isNotEmpty() && feedUris.none { it in infoByUri }) error("Feeds: couldn't look up any saved feed")

        // Stopped part way (a newer load took over): the reads above swallow
        // that and come back with nothing, which must not pass for "you have
        // no feeds" — it used to empty the Feeds list, and this device's
        // copy of it, until a refresh.
        kotlinx.coroutines.currentCoroutineContext().ensureActive()

        allFeeds
    }

    companion object {
        // Item 10: the exact prefix createTextshotPost tags every Textshot
        // image's alt text with — kept as one shared constant so the
        // writer (createTextshotPost above) and every reader (profile-tab
        // classification, see parseAuthorFeed) can never drift out of sync
        // with each other.
        const val TEXTSHOT_ALT_PREFIX = "A textshot post reading: "
        /** Alt-text prefix for a Textshot that contains custom emoji (they appear
         *  in the alt text as `:name:` shortcodes). Deliberately NOT starting
         *  with TEXTSHOT_ALT_PREFIX, so an older RaccNet build that doesn't
         *  know about it just shows the post as a normal image. */
        const val TEXTSHOT_EMOJI_ALT_PREFIX = "A textshot post with emoji reading: "

        /** A link card pointing at a GIF (Tenor's GIF-picker links, or any .gif). */
        fun isGifLink(uri: String): Boolean {
            val path = uri.substringBefore('?').lowercase()
            return path.endsWith(".gif") && (path.startsWith("https://") || path.startsWith("http://"))
        }

        /**
         * A Tenor GIF link as the looping MP4 Bluesky's own app plays:
         * media.tenor.com/<id>AAAAC/<name>.gif → t.gifs.bsky.app/<id>AAAP1/<name>.mp4.
         * Null for any other GIF (it stays a picture).
         */
        fun tenorVideoUrl(uri: String): String? {
            val noQuery = uri.substringBefore('?')
            // Giphy keeps an MP4 beside every GIF.
            Regex("^https://(?:media\\d?|i)\\.giphy\\.com/media/([A-Za-z0-9]+)/(?:giphy|source)\\.gif$").find(noQuery)?.let {
                return "https://media.giphy.com/media/${it.groupValues[1]}/giphy.mp4"
            }
            if (!noQuery.startsWith("https://media.tenor.com/")) return null
            val parts = noQuery.removePrefix("https://media.tenor.com/").split('/')
            if (parts.size < 2) return null
            val id = parts[0]
            val name = parts[1]
            if (!name.lowercase().endsWith(".gif")) return null
            // A Tenor id ends in five letters naming the format ("AAAAC" for
            // the GIF Bluesky's picker posts, "AAAAM", "AAAAd"… from other
            // apps): any of them, as the MP4 format.
            if (id.length <= 5 || !id.takeLast(5).startsWith("AAA")) return null
            return "https://t.gifs.bsky.app/" + id.dropLast(5) + "AAAP1/" + name.dropLast(4) + ".mp4"
        }

        /** Sentinel URI standing in for the pinned "Following" home timeline, which
         *  (unlike every other saved feed) is served by getTimeline, not getFeed. */
        const val FOLLOWING_FEED_URI = "timeline://following"

        /** All known Popfeed review/Leaflet blog collection names — shared by
         *  the backfill paths below, so there's exactly one place that knows
         *  what these third-party lexicons are currently called. */
        val REVIEW_COLLECTIONS = listOf("social.popfeed.feed.review", "social.popfeed.review", "app.popsky.review")
        val LEAFLET_COLLECTIONS = listOf("site.standard.document", "pub.leaflet.document")

        // See getSubscribedReviews's doc comment for where these numbers come
        // from — deliberately well under the ~10 req/sec the documented
        // 3,000-per-5-min HTTP limit implies, since a subscribed list can hit
        // several different third-party PDSs at once, each with its own
        // unknown limit.
        private const val SUBSCRIBED_FETCH_CONCURRENCY = 3

        /** How long the PDS has to answer for what's on screen before the
         *  same is asked for another way too. */
        private const val SECOND_WAY_MS = 1_500L
        private const val SUBSCRIBED_FETCH_STAGGER_MS = 150L
    }

    suspend fun getAuthorFeed(token: String, actorDid: String, cursor: String? = null)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = authorFeed(token, actorDid, 50, cursor, null)
        val body = resp.body() ?: error("AuthorFeed ${resp.code()}")
        // Filter out reposts — items with a non-null reason are reposts by the author of someone else's post
        val ownPosts = body.feed.filter { it.reason == null }
        Pair(ownPosts.flatMap { parseFeedItemSafe(it) }, body.cursor)
    }

    // ── Profile Overhaul ──────────────────────────────────────────────────────

    /** [myDid]: given for someone else's profile that's on screen, which is
     *  then read whichever way is soonest ([soonest]). */
    suspend fun getFullProfile(token: String, did: String, myDid: String? = null): Result<ProfileData> = runCatching {
        val resp = if (myDid == null) api.getProfileDetailed("Bearer $token", did)
            else soonest(token, myDid, "app.bsky.actor.getProfile") { a, auth -> a.getProfileDetailed(auth, did) }
        val body = resp.body() ?: error("Profile ${resp.code()}: ${resp.message()}")
        profileOf(body).also { com.mediaviewer.util.BlockedAccounts.noteViewer(body.did, body.viewer) }
    }

    /** What anyone can see of a profile (its bio, banner, numbers), read
     *  without signing in, so without the PDS: something to show while that
     *  one is slow. Nothing in it says what you are to each other. */
    suspend fun getPublicProfile(did: String): Result<ProfileData> = runCatching {
        val resp = publicAppView.getProfileDetailed(null, did)
        profileOf(resp.body() ?: error("Profile ${resp.code()}: ${resp.message()}")).copy(viewerKnown = false)
    }

    private fun profileOf(body: BskyProfileDetailed): ProfileData =
        ProfileData(
            author = AuthorInfo(
                did = body.did, handle = body.handle,
                displayName = body.displayName?.takeIf { it.isNotBlank() } ?: body.handle,
                avatarUrl = body.avatar,
                followingUri = body.viewer?.following,
                isFollowing = body.viewer?.following != null,
                followedBy = body.viewer?.followedBy != null
            ),
            bannerUrl = body.banner,
            description = body.description ?: "",
            pronouns = body.pronouns?.trim().orEmpty(),
            followersCount = body.followersCount ?: 0,
            followsCount = body.followsCount ?: 0,
            postsCount = body.postsCount ?: 0,
            followedByMe = body.viewer?.followedBy != null,
            chatAllowIncoming = runCatching {
                body.associated?.asJsonObject?.getAsJsonObject("chat")?.get("allowIncoming")?.asString
            }.getOrNull() ?: "following",
            blockedEitherWay = body.viewer?.blockedBy == true || body.viewer?.blocking != null,
            blocksYou = body.viewer?.blockedBy == true,
            links = body.links?.filter { it.url.isNotBlank() }?.take(MAX_PROFILE_LINKS) ?: emptyList(),
            liveUrl = runCatching {
                val st = body.status ?: return@runCatching null
                if (st.isActive == false) return@runCatching null
                val expires = st.expiresAt?.let { com.mediaviewer.platform.parseIsoInstantMillis(it) }
                if (expires != null && expires <= com.mediaviewer.platform.currentTimeMillis()) return@runCatching null
                st.embed?.external?.uri?.takeIf { it.isNotBlank() }
            }.getOrNull()
        )

    /** Posts by URI as feed items (the Inbox opening the post it's about). */
    /** The post a reply belongs under (its thread's root), or null when
     *  [uri] isn't a reply. */
    suspend fun replyRootOf(token: String, myDid: String, uri: String): BskyRef? =
        getPostsByUri(token, myDid, listOf(uri))[uri]?.record?.reply?.root?.takeIf { it.uri.isNotBlank() && it.uri != uri }

    /** A post already fetched, as the tile the app draws for it (the Inbox's
     *  preview of a liked/reposted post): its first picture, or its text. */
    fun postPreviewItem(post: BskyPost): MediaItem? = parseFeedItemSafe(BskyFeedItem(post = post)).firstOrNull()

    suspend fun getPostItems(token: String, myDid: String, uris: List<String>): List<MediaItem> {
        val byUri = getPostsByUri(token, myDid, uris)
        return uris.mapNotNull { byUri[it] }.flatMap { parseFeedItemSafe(BskyFeedItem(post = it)) }
    }

    /** Profile "Posts" tab: the account's own original posts only — reposts,
     *  quote reposts, and replies/comments the account left under other posts
     *  are all excluded (posts_no_replies already drops replies; reason==null
     *  drops reposts; the embed-type check drops quote reposts). */
    suspend fun getProfilePosts(token: String, did: String, cursor: String? = null, limit: Int = 50, myDid: String? = null)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = authorFeed(token, did, limit, cursor, myDid)
        val body = resp.body() ?: error("AuthorFeed ${resp.code()}")
        val ownPosts = body.feed.filter { item ->
            item.reason == null && item.post.embed?.type?.contains("record") != true
        }
        Pair(ownPosts.flatMap { parseFeedItemSafe(it) }, body.cursor)
    }

    /** (With [myDid], whichever way is soonest: see [soonest].) */
    private suspend fun authorFeed(token: String, did: String, limit: Int, cursor: String?, myDid: String?) = fresh(com.mediaviewer.util.FreshAnswer.author(did), cursor) {
        if (myDid == null) api.getAuthorFeed("Bearer $token", did, limit, cursor, "posts_no_replies")
        else soonest(token, myDid, "app.bsky.feed.getAuthorFeed") { a, auth -> a.getAuthorFeed(auth, did, limit, cursor, "posts_no_replies") }
    }

    /** One of an account's own posts, as just its numbers and kind — what a
     *  sorted profile needs to know about every post without keeping them. */
    class ProfilePostEntry(
        val uri: String, val likes: Int, val reposts: Int, val saves: Int, val replies: Int,
        /** Bit per PostKindFilter ordinal the post shows under. */
        val kinds: Int,
        /** When it was posted, and when these numbers were read (ms). */
        val createdMs: Long = 0L,
        val fetchedMs: Long = 0L
    ) {
        fun withCounts(likes: Int, reposts: Int, saves: Int, replies: Int, fetchedMs: Long, createdMs: Long = this.createdMs) =
            ProfilePostEntry(uri, likes, reposts, saves, replies, kinds, createdMs, fetchedMs)
    }

    /**
     * One page (up to 100) of an account's own posts (the Posts tab's set:
     * no replies, reposts or quotes), newest first, as [ProfilePostEntry]s,
     * plus the cursor for the next, older page (null at the end). Bluesky
     * has no "sort by likes" for an account's posts, so Stellar builds that
     * list itself from these pages. Retries a couple of times (waiting
     * longer if told to slow down); null if the page couldn't be read.
     * [quotes]: those too.
     */
    suspend fun getOwnPostEntriesPage(token: String, did: String, cursor: String?, quotes: Boolean = false): Pair<List<ProfilePostEntry>, String?>? {
        var body: BskyTimelineResponse? = null
        for (attempt in 0..2) {
            val resp = runCatching { api.getAuthorFeed("Bearer $token", did, 100, cursor, "posts_no_replies") }.getOrNull()
            body = resp?.body()
            if (body != null) break
            kotlinx.coroutines.delay(if (resp?.code() == 429) 4000L else 800L)
        }
        val b = body ?: return null
        val now = com.mediaviewer.platform.currentTimeMillis()
        val out = ArrayList<ProfilePostEntry>()
        for (item in b.feed) {
            if (item.reason != null || !quotes && item.post.embed?.type?.contains("record") == true) continue
            val parsed = parseFeedItemSafe(item)
            if (parsed.isEmpty()) continue
            var kinds = 0
            for (k in com.mediaviewer.ui.PostKindFilter.entries) {
                if (parsed.any { m -> k.matches(m) }) kinds = kinds or (1 shl k.ordinal)
            }
            val createdMs = item.post.record.createdAt?.let { runCatching { com.mediaviewer.platform.parseIsoInstantMillis(it) }.getOrNull() } ?: 0L
            out += ProfilePostEntry(
                item.post.uri, item.post.likeCount ?: 0, item.post.repostCount ?: 0,
                item.post.bookmarkCount ?: 0, item.post.replyCount ?: 0, kinds, createdMs, now
            )
        }
        val next = b.cursor?.takeIf { it.isNotBlank() && b.feed.isNotEmpty() }
        return out to next
    }

    /** Profile "Reposts" tab: posts this account reposted — both plain
     *  reposts (reason == reasonRepost) and quote reposts (an own post,
     *  reason == null, whose embed wraps another record). Quote reposts used
     *  to be deliberately excluded here (mirroring how getProfilePosts
     *  excludes them from the Posts/Media tabs), but they belong in Reposts
     *  too — they just weren't being matched by the reason-only filter. */
    suspend fun getProfileReposts(token: String, did: String, cursor: String? = null, limit: Int = 50, myDid: String? = null)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = authorFeed(token, did, limit, cursor, myDid)
        val body = resp.body() ?: error("AuthorFeed ${resp.code()}")
        val reposted = body.feed.filter { item ->
            item.reason?.type?.contains("reasonRepost") == true ||
                (item.reason == null && item.post.embed?.type?.contains("record") == true)
        }
        Pair(reposted.flatMap { parseFeedItemSafe(it) }, body.cursor)
    }

    /** Profile "Likes" tab: works for the logged-in user's own account (via the
     *  authenticated getActorLikes endpoint) and, for anyone else, by reading
     *  their public app.bsky.feed.like records straight off their repo and
     *  hydrating the liked posts in batches — the same approach RaccNet uses,
     *  since getActorLikes itself only returns results for the caller's own DID. */
    suspend fun getProfileLikes(token: String, viewerDid: String, targetDid: String, cursor: String? = null, limit: Int = 50)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        if (viewerDid.isNotBlank() && targetDid == viewerDid) {
            val resp = api.getActorLikes("Bearer $token", targetDid, limit, cursor)
            val body = resp.body() ?: error("Likes ${resp.code()}")
            return@runCatching Pair(body.feed.flatMap { parseFeedItemSafe(it) }, body.cursor)
        }
        val authHeader = "Bearer $token".takeIf { token.isNotBlank() }
        // (From their own server: yours may not have their records.)
        val listResp = publicListRecords(targetDid, "app.bsky.feed.like", limit, cursor)
        val listBody = listResp.body() ?: error("ListRecords ${listResp.code()}")
        val uris = listBody.records.mapNotNull { rec ->
            rec.value?.takeIf { it.isJsonObject }?.asJsonObject
                ?.getAsJsonObject("subject")?.get("uri")?.takeIf { it.isJsonPrimitive }?.asString
        }
        if (uris.isEmpty()) return@runCatching Pair(emptyList(), listBody.cursor)
        val posts = mutableListOf<BskyPost>()
        uris.chunked(25).forEach { batch ->
            runCatching {
                if (authHeader == null || viewerDid.isBlank()) api.getPosts(authHeader ?: "", batch)
                else soonest(token, viewerDid, "app.bsky.feed.getPosts") { a, auth -> a.getPosts(auth, batch) }
            }.getOrNull()
                ?.takeIf { it.isSuccessful }?.body()?.posts?.let { posts.addAll(it) }
        }
        Pair(posts.flatMap { parseFeedItemSafe(BskyFeedItem(post = it)) }, listBody.cursor)
    }

    /** Profile "Blogs" tab (Leaflet, pub.leaflet.* — migrated to site.standard.*
     *  in mid-2026). Tries the current collection first, then falls back to the
     *  legacy one so older/un-migrated accounts still show their blogs. Returns
     *  an empty list (never an error) if the account has no Leaflet documents —
     *  callers use that to decide whether the Blogs tab appears at all. */
    @kotlin.concurrent.Volatile private var knownLeafletCollection: String? = null

    // Feature request #9: `probeConcurrently` lets a caller that only cares
    // about ONE account (openProfile's own Blogs-tab probe) race the
    // candidate collection names instead of trying them one at a time, so
    // that tab can appear after roughly one round trip's worth of latency
    // instead of paying for every earlier miss's full round trip first.
    // Defaults to false — and MUST stay false for getSubscribedBlogs' bulk,
    // many-accounts-at-once path below, which already paces its own
    // per-account concurrency against Bluesky's rate limits (see its own
    // doc comment); racing 2-3 requests per account on top of that would
    // multiply its carefully-sized burst size by 2-3x.
    suspend fun getLeafletBlogs(did: String, probeConcurrently: Boolean = false): List<LeafletBlog> {
        // Item 12: Stellar blogs are standard.site documents, which can sit
        // alongside someone's older pub.leaflet.document records — so both
        // collections are read and merged (one copy per blog when a Leaflet
        // migration left the same post in both).
        val merged = coroutineScope {
            LEAFLET_COLLECTIONS.map { c ->
                async {
                    val resp = runCatching { publicListRecords(did, c, 50, null) }.getOrNull()
                    val body = resp?.takeIf { it.isSuccessful }?.body() ?: return@async emptyList<LeafletBlog>()
                    body.records.mapNotNull { rec ->
                        val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                        parseLeafletBlogRecord(did, rec.uri, obj)
                    }
                }
            }.awaitAll()
        }
        val seen = HashSet<String>()
        val all = merged.flatten().filter { b -> seen.add(b.title.trim().lowercase() + "|" + b.createdAt.take(16)) }
        return all.sortedByDescending { it.createdAt }
    }

    @Suppress("unused")

    private suspend fun getLeafletBlogsLegacyProbe(did: String, probeConcurrently: Boolean): List<LeafletBlog> {
        // Same known-collection fast path as getPopfeedReviews below — once
        // any account's blogs are found under one of the two candidate
        // collection names, try that one first for every other account,
        // cutting the common case down to 1 request instead of up to 2.
        // Rate limiting is the whole reason this matters now: see
        // getSubscribedReviews/getSubscribedBlogs's doc comment on pacing.
        knownLeafletCollection?.let { known ->
            val resp = runCatching { publicListRecords(did, known, 50, null) }.getOrNull()
            val body = resp?.takeIf { it.isSuccessful }?.body()
            if (body != null && body.records.isNotEmpty()) {
                val blogs = body.records.mapNotNull { rec ->
                    val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    parseLeafletBlogRecord(did, rec.uri, obj)
                }
                if (blogs.isNotEmpty()) return blogs.sortedByDescending { it.createdAt }
            }
        }
        suspend fun tryCollection(collection: String): List<LeafletBlog>? {
            val resp = runCatching { publicListRecords(did, collection, 50, null) }.getOrNull()
            val body = resp?.takeIf { it.isSuccessful }?.body() ?: return null
            if (body.records.isEmpty()) return null
            val blogs = body.records.mapNotNull { rec ->
                val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                parseLeafletBlogRecord(did, rec.uri, obj)
            }
            return blogs.takeIf { it.isNotEmpty() }
        }
        val candidates = LEAFLET_COLLECTIONS.filterNot { it == knownLeafletCollection }
        if (probeConcurrently) {
            val hits = coroutineScope { candidates.map { c -> async { c to tryCollection(c) } }.awaitAll() }
            val (collection, blogs) = candidates.firstNotNullOfOrNull { c -> hits.find { it.first == c && it.second != null } }
                ?: return emptyList()
            knownLeafletCollection = collection
            return blogs!!.sortedByDescending { it.createdAt }
        }
        for (collection in candidates) {
            val hit = tryCollection(collection) ?: continue
            knownLeafletCollection = collection
            return hit.sortedByDescending { it.createdAt }
        }
        return emptyList()
    }

    /** Parses one raw Leaflet document record (whether read via listRecords
     *  during backfill, or pushed live off the Jetstream firehose — see
     *  getSubscribedBlogs) into a [LeafletBlog]. Pulled out of [getLeafletBlogs]
     *  so both paths share exactly one parsing implementation. Best-effort
     *  thumbnail/description extraction, same defensive style as
     *  getPopfeedReviews below — Leaflet's block schema isn't fully modeled,
     *  so these are just "the first image/text-ish field found under a
     *  handful of likely key names", not a guaranteed-correct parse. */
    suspend fun parseLeafletBlogRecord(did: String, uri: String, obj: com.mediaviewer.json.JsonObject): LeafletBlog? {
        val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            ?: return null
        val createdAt = obj.get("publishedAt")?.takeIf { it.isJsonPrimitive }?.asString
            ?: obj.get("createdAt")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
        val description = firstStringField(obj, "description", "subtitle", "summary")
        val thumbnailUrl = firstImageField(obj, did, "coverImage", "cover", "image", "thumb", "icon")
        val contentType = obj.getAsJsonObject("content")?.get("\$type")?.takeIf { it.isJsonPrimitive }?.asString
            ?: if (uri.contains("/pub.leaflet.document/")) "pub.leaflet.document" else null
        return LeafletBlog(
            uri = uri, title = title, bodyText = extractLeafletBodyText(obj), createdAt = createdAt,
            description = description, thumbnailUrl = thumbnailUrl,
            blocks = runCatching { parseLeafletBlocks(did, obj) }.getOrDefault(emptyList()),
            contentType = contentType
        )
    }

    /** Best-effort structural parse of a Leaflet document's block tree into
     *  [LeafletBlock]s — headers, bold runs, checklist items, and inline
     *  images all render as themselves now (item: blog rich formatting)
     *  instead of collapsing into [extractLeafletBodyText]'s flattened
     *  plain text. Leaflet's block schema keeps evolving and isn't fully
     *  published, so this walks the whole tree the same way
     *  [extractLeafletBodyText] already does (same root-resolution
     *  precedence, same text-key names) rather than assuming one fixed
     *  pages[].blocks[].block nesting — a node is recognized as a leaf
     *  block by its `$type` substring or by carrying a text/checked field
     *  directly, wherever in the tree it actually sits. */
    private suspend fun parseLeafletBlocks(did: String, root: com.mediaviewer.json.JsonObject): List<LeafletBlock> {
        val out = mutableListOf<LeafletBlock>()
        // Same text-carrying key names extractLeafletBodyText already
        // confirmed work against real records (including the camelCase
        // "plainText" variant) — kept in sync with that function rather
        // than re-guessing a separate set here.
        val textKeys = listOf("plaintext", "plainText", "text")

        fun rawTextOf(block: com.mediaviewer.json.JsonObject): String? {
            for (key in textKeys) {
                val v = block.get(key)
                if (v != null && v.isJsonPrimitive && v.asJsonPrimitive.isString) {
                    val s = v.asString
                    if (s.isNotBlank()) return s
                }
            }
            return null
        }

        // Splits one text-bearing block's plaintext into bold/non-bold runs
        // using its `facets` (byte-offset ranges + feature list), the same
        // richtext-facet shape Bluesky posts themselves use.
        fun textSpansOf(block: com.mediaviewer.json.JsonObject): List<LeafletTextSpan> {
            val plaintext = rawTextOf(block) ?: return emptyList()
            val bytes = plaintext.encodeToByteArray()
            val boldRanges = mutableListOf<IntRange>()
            val facets = block.getAsJsonArray("facets")
            if (facets != null) {
                for (facetEl in facets) {
                    val facet = facetEl.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val features = facet.getAsJsonArray("features") ?: continue
                    val isBold = features.any { f ->
                        f.isJsonObject && (f.asJsonObject.get("\$type")?.takeIf { it.isJsonPrimitive }?.asString
                            ?.contains("bold", ignoreCase = true) == true)
                    }
                    if (!isBold) continue
                    val idx = facet.getAsJsonObject("index") ?: continue
                    val start = idx.get("byteStart")?.takeIf { it.isJsonPrimitive }?.asInt ?: continue
                    val end = idx.get("byteEnd")?.takeIf { it.isJsonPrimitive }?.asInt ?: continue
                    if (start in 0..bytes.size && end in start..bytes.size && end > start) boldRanges += start until end
                }
            }
            if (boldRanges.isEmpty()) return listOf(LeafletTextSpan(plaintext, bold = false))
            val cuts = mutableSetOf(0, bytes.size)
            boldRanges.forEach { cuts.add(it.first); cuts.add(it.last + 1) }
            val sortedCuts = cuts.sorted()
            val spans = mutableListOf<LeafletTextSpan>()
            for (i in 0 until sortedCuts.size - 1) {
                val s = sortedCuts[i]; val e = sortedCuts[i + 1]
                if (s >= e) continue
                val runText = runCatching { bytes.decodeToString(s, e) }.getOrNull() ?: continue
                val isBold = boldRanges.any { s >= it.first && e <= it.last + 1 }
                if (runText.isNotEmpty()) spans += LeafletTextSpan(runText, isBold)
            }
            return spans.ifEmpty { listOf(LeafletTextSpan(plaintext, bold = false)) }
        }

        suspend fun parseLeaf(block: com.mediaviewer.json.JsonObject, alignment: LeafletAlign = LeafletAlign.START): LeafletBlock? {
            val type = block.get("\$type")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
            val checkedField = block.get("checked")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
            return when {
                type.contains("header", ignoreCase = true) -> {
                    val text = rawTextOf(block) ?: return null
                    val level = block.get("level")?.takeIf { it.isJsonPrimitive }?.asInt ?: 2
                    LeafletBlock.Header(text, level.coerceIn(1, 4), alignment)
                }
                type.contains("image", ignoreCase = true) -> {
                    // Full-size rendition: blog images are read large.
                    val url = firstImageField(block, did, "image", "src", "media", "thumb", wideOverride = true) ?: return null
                    val alt = firstStringField(block, "alt", "caption", "altText")
                    LeafletBlock.ImageBlock(url, alt, alignment)
                }
                checkedField != null && rawTextOf(block) != null -> {
                    val checked = checkedField.asBoolean
                    val text = textSpansOf(block).joinToString("") { it.text }
                    if (text.isBlank()) null else LeafletBlock.ChecklistItem(text, checked, alignment)
                }
                rawTextOf(block) != null -> {
                    val spans = textSpansOf(block)
                    if (spans.isEmpty()) null else LeafletBlock.Paragraph(spans, alignment)
                }
                else -> null
            }
        }

        // Bug fix (blogs not rendering rich formatting): this used to only
        // look under a rigid pages[].blocks[].block path, silently
        // returning nothing (and falling back to plain bodyText) for any
        // record shaped differently. extractLeafletBodyText — which does
        // demonstrably find real text in real records — resolves its root
        // as `content ?? pages ?? root itself` and then walks the *entire*
        // tree rather than assuming one fixed nesting; this now does the
        // same instead of assuming "pages" is the only valid root or that
        // blocks are strictly one level deep under it. A node is emitted
        // as a leaf block the moment it looks like one (recognized $type,
        // or a text/checked field); anything else is walked field-by-field
        // so content isn't lost just because it sits one level deeper (or
        // shallower) than expected.
        // Bug fix (blogs not honoring text alignment): Leaflet's block-list
        // schema (pub.leaflet.pages.linearDocument#block) wraps each real
        // block in a container shaped like { block: {...the actual block},
        // alignment?: "text-align-left" | "text-align-center" |
        // "text-align-right" } — alignment lives on this outer wrapper, a
        // sibling of "block", not inside the block object itself. The
        // generic walk below used to just recurse straight through this
        // wrapper's fields (since the wrapper itself never looks like a
        // leaf block to parseLeaf) — which does eventually find and parse
        // the nested block fine, but by the time it gets there the
        // wrapper's own "alignment" field is a sibling that's already been
        // stepped past, not an ancestor of anything walk() still has a
        // handle on. This wrapper shape is now detected explicitly so
        // alignment can be read here and carried into the parsed leaf,
        // before generic recursion ever has a chance to lose that context.
        fun alignmentOf(obj: com.mediaviewer.json.JsonObject): LeafletAlign {
            val raw = obj.get("alignment")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString ?: return LeafletAlign.START
            return when {
                raw.contains("center", ignoreCase = true) -> LeafletAlign.CENTER
                raw.contains("right", ignoreCase = true) || raw.contains("end", ignoreCase = true) -> LeafletAlign.END
                else -> LeafletAlign.START
            }
        }

        suspend fun walk(el: com.mediaviewer.json.JsonElement?) {
            if (el == null || el.isJsonNull) return
            if (el.isJsonArray) { el.asJsonArray.forEach { walk(it) }; return }
            if (!el.isJsonObject) return
            val obj = el.asJsonObject
            val wrappedBlock = obj.get("block")?.takeIf { it.isJsonObject }?.asJsonObject
            if (wrappedBlock != null) {
                val leaf = parseLeaf(wrappedBlock, alignmentOf(obj))
                if (leaf != null) { out.add(leaf); return }
            }
            val leaf = parseLeaf(obj)
            if (leaf != null) { out.add(leaf); return }
            for ((_, v) in obj.entrySet()) walk(v)
        }

        walk(root.get("content") ?: root.get("pages") ?: root)
        return out
    }

    /** Leaflet documents are block-based (pages -> blocks -> nested content),
     *  and the exact block schema keeps evolving, so rather than modeling every
     *  block type we defensively walk the whole JSON tree and concatenate any
     *  string found under a handful of known text-carrying keys. Good enough
     *  for a readable plain-text rendering of the blog body; block-level
     *  formatting (headers, lists, images) is intentionally not preserved. */
    private fun extractLeafletBodyText(root: com.mediaviewer.json.JsonObject): String {
        val textKeys = setOf("plaintext", "plainText", "text")
        val out = StringBuilder()
        fun walk(el: com.mediaviewer.json.JsonElement?) {
            if (el == null) return
            when {
                el.isJsonObject -> {
                    val o = el.asJsonObject
                    for (key in textKeys) {
                        val v = o.get(key)
                        if (v != null && v.isJsonPrimitive && v.asJsonPrimitive.isString) {
                            val s = v.asString
                            if (s.isNotBlank()) { out.append(s); out.append("\n\n") }
                        }
                    }
                    for ((k, v) in o.entrySet()) { if (k !in textKeys) walk(v) }
                }
                el.isJsonArray -> el.asJsonArray.forEach { walk(it) }
            }
        }
        walk(root.get("content") ?: root.get("pages") ?: root)
        return out.toString().trim()
    }

    // Speed fix (this session): getPopfeedReviews used to try 3 possible
    // Popfeed collection names SEQUENTIALLY — one full network round trip
    // each — before giving up on an account with no reviews under the
    // first name tried. With N accounts fanned out in parallel via
    // getFriendsPopfeedReviews, that's up to 3x the necessary round trips
    // for every account whose reviews live under whichever collection name
    // this app happens to check last — a very plausible explanation for
    // "loads reviews from one person but not another known to have some"
    // (a slow 2nd/3rd sequential attempt losing the race against
    // OkHttp's per-host concurrency cap under that much fan-out, or simply
    // taking long enough that it looked like it never happened). Two
    // fixes: (1) the 3 collection names are now tried in parallel per
    // account instead of sequentially — same total request count, far less
    // wall-clock time; (2) whichever collection name actually returns data
    // is remembered process-wide, and checked FIRST (alone, no fan-out at
    // all) for every subsequent account — in practice a given Popfeed
    // deployment uses one collection name for everyone, so only the very
    // first review lookup each app run pays the "try all 3" cost.
    @kotlin.concurrent.Volatile private var knownPopfeedCollection: String? = null

    /** Parses one raw Popfeed review record (backfill via listRecords, or a
     *  getSubscribedReviews) into a [PopfeedReview].
     *  Pulled out of [getPopfeedReviews] so both paths share one parser. */
    suspend fun parsePopfeedReviewRecord(did: String, uri: String, obj: com.mediaviewer.json.JsonObject): PopfeedReview? {
        val subject = obj.getAsJsonObject("subject") ?: obj.getAsJsonObject("item") ?: obj
        val title = firstStringField(subject, "title", "name") ?: firstStringField(obj, "title", "name")
            ?: return null
        val image = firstImageField(subject, did, "poster", "posterUrl", "coverUrl", "artworkUrl", "image", "coverImage", "thumb", titleCover = true)
            ?: firstImageField(obj, did, "poster", "posterUrl", "coverUrl", "artworkUrl", "image", "coverImage", "thumb", titleCover = true)
        // Distinct landscape/backdrop art (as opposed to the portrait
        // poster above) — used for the wide banner in the review
        // detail popup so it isn't a cropped portrait image.
        val backdrop = firstImageField(subject, did, "backdrop", "backdropUrl", "banner", "bannerUrl", "landscape", "landscapeUrl", "fanart", "heroImage", "wideImage", titleCover = true)
            ?: firstImageField(obj, did, "backdrop", "backdropUrl", "banner", "bannerUrl", "landscape", "landscapeUrl", "fanart", "heroImage", "wideImage", titleCover = true)
        val text = firstStringField(obj, "text", "review", "body", "content") ?: ""
        // Popfeed's rating field is on a fixed 0–10 scale (half-star
        // granularity — one point per half star), not a 0–5 scale.
        // Always dividing by 2 here is what matches that confirmed
        // 0–10 scale (see history for the previous, wrong heuristic).
        val rawRating = obj.get("rating")?.takeIf { it.isJsonPrimitive }?.asFloat
            ?: obj.get("stars")?.takeIf { it.isJsonPrimitive }?.asFloat
            ?: obj.get("score")?.takeIf { it.isJsonPrimitive }?.asFloat ?: 0f
        val rating5 = rawRating / 2f
        val createdAt = firstStringField(obj, "createdAt", "publishedAt") ?: ""
        val category = firstStringField(subject, "creativeWorkType", "mediaType", "type")
            ?: firstStringField(obj, "creativeWorkType", "mediaType", "type")
        // Confirmed real lexicon fields (social.popfeed.feed.review) — see
        // PopfeedReview's own doc comment for why these aren't surfaced in
        // the Reviews tab UI yet, just carried through for parity/future use.
        val releaseDate = firstStringField(subject, "releaseDate") ?: firstStringField(obj, "releaseDate") ?: ""
        val genres = stringArrayField(subject, "genres").ifEmpty { stringArrayField(obj, "genres") }
        val mainCredit = firstStringField(subject, "mainCredit") ?: firstStringField(obj, "mainCredit")
        val mainCreditRole = firstStringField(subject, "mainCreditRole") ?: firstStringField(obj, "mainCreditRole")
        val imdbId = imdbIdField(subject) ?: imdbIdField(obj)
        // The record's whole identifiers object (tmdb/igdb/isbn/… too), so a
        // title opened from this review can be added to the backlog with
        // the same identifiers Popfeed itself uses.
        com.mediaviewer.util.TitleCovers.note(image)
        com.mediaviewer.util.TitleCovers.note(backdrop)
        val identifiersJson = runCatching { subject.getAsJsonObject("identifiers") ?: obj.getAsJsonObject("identifiers") }
            .getOrNull()?.toString()
        return PopfeedReview(
            uri = uri, mediaTitle = title, mediaImageUrl = image, mediaBackdropUrl = backdrop,
            ratingOutOf5 = rating5.coerceIn(0f, 5f), reviewText = text, createdAt = createdAt,
            mediaCategory = category, releaseDate = releaseDate, genres = genres,
            mainCredit = mainCredit, mainCreditRole = mainCreditRole, imdbId = imdbId,
            identifiersJson = identifiersJson
        )
    }

    // `probeConcurrently` (feature request #9): only openProfile's
    // single-account Reviews-tab probe should pass true — see
    // getLeafletBlogs' matching doc comment for why getSubscribedReviews'
    // bulk, many-accounts-at-once path below must keep this false.
    suspend fun getPopfeedReviews(did: String, probeConcurrently: Boolean = false): List<PopfeedReview> {
        suspend fun tryCollection(collection: String): List<PopfeedReview>? {
            val resp = runCatching { publicListRecords(did, collection, 50, null) }.getOrNull()
            val body = resp?.takeIf { it.isSuccessful }?.body() ?: return null
            if (body.records.isEmpty()) return null
            val reviews = body.records.mapNotNull { rec ->
                val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                parsePopfeedReviewRecord(did, rec.uri, obj)
            }
            return reviews.takeIf { it.isNotEmpty() }
        }

        val allCollections = REVIEW_COLLECTIONS

        // Fast path: we already know which collection this Popfeed
        // deployment uses — a single request, no fan-out.
        knownPopfeedCollection?.let { known ->
            tryCollection(known)?.let { return it.sortedByDescending { r -> r.createdAt } }
        }

        val remaining = allCollections.filterNot { it == knownPopfeedCollection }
        if (probeConcurrently) {
            val hits = coroutineScope { remaining.map { c -> async { c to tryCollection(c) } }.awaitAll() }
            val (collection, reviews) = remaining.firstNotNullOfOrNull { c -> hits.find { it.first == c && it.second != null } }
                ?: return emptyList()
            knownPopfeedCollection = collection
            return reviews!!.sortedByDescending { it.createdAt }
        }

        // Otherwise (first lookup this session, or this specific account
        // just has no reviews under the known collection) check the rest
        // one at a time, not in parallel — this used to fire all of them
        // simultaneously, which meant every account still in "unknown
        // collection" state during a subscribed-accounts fetch (see getSubscribedReviews/getSubscribedBlogs)
        // was contributing up to 3 concurrent requests instead of 1, right
        // when the whole point was to keep that burst small enough not to
        // trip Bluesky's rate limiting. Once any account resolves this,
        // knownPopfeedCollection short-circuits every account after it back
        // down to a single request, so this sequential fallback path is
        // only ever actually slow for the very first few accounts of a
        // session, not the whole follow list.
        for (collection in remaining) {
            val hit = tryCollection(collection)
            if (hit != null) {
                knownPopfeedCollection = collection
                return hit.sortedByDescending { it.createdAt }
            }
        }
        return emptyList()
    }

    /** Reviews for a caller-chosen set of subscribed accounts (see the
     *  profile "Subscribe" button in the Reviews tab) — replaces the old
     *  Jetstream/firehose-backed "everyone you follow" pipeline entirely.
     *  There's genuinely no bulk "reviews for these N accounts" endpoint on
     *  Popfeed's side (confirmed — no public AppView for it), so one
     *  com.atproto.repo.listRecords call per subscribed account is
     *  unavoidable; what's controllable is how it's paced.
     *
     *  Pacing here is sized off Bluesky's actually-documented limits, not a
     *  guess: the write-quota "5,000 points/hour" limit some people cite
     *  doesn't apply at all (listRecords is a read, points are only charged
     *  for record creates/updates/deletes) — the real constraint for reads
     *  is the general HTTP API limit, published as 3,000 requests per 5
     *  minutes per IP (~10/sec sustained), plus each account's own PDS
     *  potentially applying its own, unknown limit if it's not
     *  bsky.social-hosted. A subscribed-accounts list is expected to be
     *  small (tens, not hundreds — it's an explicit opt-in per account, not
     *  "everyone followed"), so CONCURRENCY here is deliberately
     *  conservative relative to the ~10 req/sec headroom that limit implies,
     *  leaving comfortable margin for whatever a given third-party PDS's own
     *  limit turns out to be. */
    suspend fun getSubscribedReviews(token: String, dids: List<String>): List<FriendPopfeedReview> = coroutineScope {
        if (dids.isEmpty()) return@coroutineScope emptyList()
        val authors = fetchAuthorInfos(token, dids)
        // Bug fix (Hub Reviews flashing in then disappearing on app start):
        // fetchAuthorInfos can fail WHOLESALE (cold-start network storm, an
        // auth token that isn't ready yet, a rate limit) and, since it
        // swallows its own per-batch/per-account errors, returns an empty
        // (or near-empty) map with no exception at all. The mapNotNull
        // below used to treat every one of those as "this specific account
        // has nothing to show" and skip it — so a wholesale failure quietly
        // produced an empty-but-"successful" list, which
        // loadFriendsReviewsIfNeeded then happily wrote over perfectly good
        // cached data, and (since no exception means reviewsOk stays true)
        // permanently stopped the background retry loop from ever trying
        // again. A real "we asked for N accounts and resolved none of
        // them" is a failure, not an empty result, and must propagate as
        // one so the caller keeps the cache and keeps retrying instead.
        if (authors.isEmpty()) throw com.mediaviewer.platform.IOException("Couldn't resolve any subscribed author profiles")
        val gate = Semaphore(SUBSCRIBED_FETCH_CONCURRENCY)
        dids.distinct().mapNotNull { did ->
            // Bug fix (item 4): an account fetchAuthorInfos genuinely
            // couldn't resolve (even after its own individual-retry pass)
            // used to fall back to a placeholder AuthorInfo with the raw
            // DID as its displayName and no avatar — rendering as a
            // broken-looking card with no icon or real name. Skipping that
            // account's reviews entirely instead means the Hub only ever
            // shows cards it can actually put a name and icon on.
            val author = authors[did] ?: return@mapNotNull null
            async {
                delay((dids.indexOf(did) % SUBSCRIBED_FETCH_CONCURRENCY) * SUBSCRIBED_FETCH_STAGGER_MS)
                gate.withPermit {
                    runCatching { getPopfeedReviews(did) }.getOrDefault(emptyList())
                        .map { FriendPopfeedReview(author, it) }
                }
            }
        }.awaitAll().flatten().sortedByDescending { it.review.createdAt }
    }

    /** Blogs equivalent of [getSubscribedReviews] — same reasoning, same
     *  pacing, separate subscription list (an account can be subscribed for
     *  Reviews, Blogs, both, or neither). */
    suspend fun getSubscribedBlogs(token: String, dids: List<String>): List<FriendLeafletBlog> = coroutineScope {
        if (dids.isEmpty()) return@coroutineScope emptyList()
        val authors = fetchAuthorInfos(token, dids)
        // See getSubscribedReviews' matching comment just above — same
        // wholesale-failure-vs-genuinely-empty distinction applies here.
        if (authors.isEmpty()) throw com.mediaviewer.platform.IOException("Couldn't resolve any subscribed author profiles")
        val gate = Semaphore(SUBSCRIBED_FETCH_CONCURRENCY)
        dids.distinct().mapNotNull { did ->
            // See getSubscribedReviews' matching comment (item 4) — skip
            // rather than render a broken did-as-name/no-icon card.
            val author = authors[did] ?: return@mapNotNull null
            async {
                delay((dids.indexOf(did) % SUBSCRIBED_FETCH_CONCURRENCY) * SUBSCRIBED_FETCH_STAGGER_MS)
                gate.withPermit {
                    runCatching { getLeafletBlogs(did) }.getOrDefault(emptyList())
                        .map { FriendLeafletBlog(author, it) }
                }
            }
        }.awaitAll().flatten().sortedByDescending { it.blog.createdAt }
    }

    /** The banners of up to 25 accounts (null = it has none), in one request. */
    suspend fun getBanners(token: String, dids: List<String>): Result<Map<String, String?>> = runCatching {
        val resp = api.getProfiles("Bearer $token", dids)
        if (!resp.isSuccessful) error("getProfiles ${resp.code()}: ${resp.message()}")
        resp.body()?.profiles.orEmpty().associate { it.did to it.banner }
    }

    /** One batched app.bsky.actor.getProfiles call (groups of 25, same as
     *  [getLiveNowStreams]) for display info (avatar/name) on a set of
     *  DIDs — this part genuinely does have a real bulk AppView endpoint,
     *  unlike the review/blog records themselves. */
    /** Bug fix (item 4 — Hub Reviews/Blogs cards showing raw DIDs with no
     *  avatar instead of a real name/icon): this used to be a single
     *  getProfiles call per 25-account batch, with no recovery if that
     *  batch came back missing some (or all) of the accounts it asked for
     *  — a batch-level retryOnce covers a fully-failed request, but not a
     *  successful response that's just missing a handful of accounts (a
     *  deactivated account, a slow/unreachable third-party PDS, etc. can
     *  each drop just that one profile out of an otherwise-fine batch).
     *  Every gap like that silently fell through to getSubscribedReviews/
     *  getSubscribedBlogs' did-as-displayName placeholder, which is exactly
     *  the broken-looking card in the bug report. Now any dids still
     *  missing after the batched pass get one more individual-request pass
     *  each, so a single bad account in a batch doesn't take its healthy
     *  batch-mates down with it, and only genuinely unresolvable accounts
     *  still fall through to the caller's placeholder. */
    suspend fun fetchAuthorInfos(token: String, dids: List<String>): Map<String, AuthorInfo> = coroutineScope {
        val distinct = dids.distinct()
        val found = distinct.chunked(25).map { batch ->
            async {
                val resp = runCatching { retryOnce { api.getProfiles("Bearer $token", batch) } }.getOrNull()
                resp?.takeIf { it.isSuccessful }?.body()?.profiles.orEmpty().map { p ->
                    AuthorInfo(did = p.did, handle = p.handle, displayName = p.displayName ?: p.handle, avatarUrl = p.avatar)
                }
            }
        }.awaitAll().flatten().associateBy { it.did }

        val missing = distinct.filterNot { it in found }
        if (missing.isEmpty()) return@coroutineScope found

        // Bug fix (reviews/blogs going empty instead of just missing a few
        // cards): if the batched pass above failed wholesale (a network
        // blip affecting every batch, not just one bad account), `missing`
        // is every requested did — this recovery pass used to fire that
        // many individual requests with no concurrency limit at all, which
        // can itself trigger rate limiting that makes the recovery pass
        // fail too, leaving `authors` mostly empty and, in turn,
        // getSubscribedReviews/getSubscribedBlogs filtering nearly
        // everything out (see their own doc comments). Gating it behind
        // the same SUBSCRIBED_FETCH_CONCURRENCY the rest of this file's
        // per-account fan-outs already respect keeps this pass from being
        // the thing that causes the failure it's trying to recover from.
        val recoveryGate = Semaphore(SUBSCRIBED_FETCH_CONCURRENCY)
        val recovered = missing.map { did ->
            async {
                recoveryGate.withPermit {
                    val resp = runCatching { retryOnce { api.getProfiles("Bearer $token", listOf(did)) } }.getOrNull()
                    resp?.takeIf { it.isSuccessful }?.body()?.profiles.orEmpty().map { p ->
                        AuthorInfo(did = p.did, handle = p.handle, displayName = p.displayName ?: p.handle, avatarUrl = p.avatar)
                    }
                }
            }
        }.awaitAll().flatten().associateBy { it.did }

        found + recovered
    }

    /** Every account the user follows (not just mutuals/DM contacts) — used by
     *  item 8's Latest Reviews / Livestreams sections, which per Popfeed's own
     *  "Reviews from Friends" design (confirmed via their public writeups)
     *  pull from the full following list, not just people you actually talk
     *  to. Also filters out blocked accounts, same as getMutuals/
     *  getFriendsSharedPosts. Capped at `cap` follows to keep the resulting
     *  N-parallel-requests fan-out (one per follow, in getFriendsPopfeedReviews/
     *  getLiveFriends) reasonable for accounts following thousands of people. */
    suspend fun getAllFollows(token: String, myDid: String, cap: Int = 300): Result<List<AuthorInfo>> = runCatching {
        val blockedDids = getBlockedDids(token).getOrDefault(emptySet())
        val out = LinkedHashMap<String, AuthorInfo>()
        var cursor: String? = null
        do {
            val resp = api.getFollows("Bearer $token", myDid, 100, cursor)
            if (!resp.isSuccessful) error("getFollows ${resp.code()}: ${resp.message()}")
            val body = resp.body() ?: break
            body.follows.forEach {
                if (it.did != myDid && it.did !in blockedDids) {
                    out[it.did] = AuthorInfo(
                        did = it.did, handle = it.handle,
                        displayName = it.displayName?.takeIf { n -> n.isNotBlank() } ?: it.handle,
                        avatarUrl = it.avatar
                    )
                }
            }
            cursor = body.cursor
        } while (!cursor.isNullOrBlank() && out.size < cap)
        out.values.toList()
    }

    /** Everyone [myDid] follows, plus which of them are showing a Bluesky
     *  "Live Now" badge — read from the follows pages themselves (their
     *  profile views carry `status`), so finding live accounts costs the
     *  same 1-3 requests as the follows list instead of that plus a
     *  getProfiles call per 25 follows. The block list is read alongside
     *  the first page rather than before it. */
    class FollowsSnapshot(val follows: List<AuthorInfo>, val liveNow: List<BlueskyLiveNowStream>)

    suspend fun getFollowsSnapshot(token: String, myDid: String, cap: Int = 300): Result<FollowsSnapshot> = runCatching {
        coroutineScope {
            val blockedDeferred = async { getBlockedDids(token).getOrDefault(emptySet()) }
            val out = LinkedHashMap<String, AuthorInfo>()
            val live = ArrayList<BlueskyLiveNowStream>()
            val liveRaw = ArrayList<BskyProfileBasic>()
            var cursor: String? = null
            do {
                val resp = api.getFollows("Bearer $token", myDid, 100, cursor)
                if (!resp.isSuccessful) error("getFollows ${resp.code()}: ${resp.message()}")
                val body = resp.body() ?: break
                body.follows.forEach {
                    if (it.did != myDid) {
                        out[it.did] = AuthorInfo(
                            did = it.did, handle = it.handle,
                            displayName = it.displayName?.takeIf { n -> n.isNotBlank() } ?: it.handle,
                            avatarUrl = it.avatar
                        )
                        if (it.status != null) liveRaw += it
                    }
                }
                cursor = body.cursor
            } while (!cursor.isNullOrBlank() && out.size < cap)
            val blocked = blockedDeferred.await()
            blocked.forEach { out.remove(it) }
            for (p in liveRaw) {
                if (p.did in blocked) continue
                runCatching { liveNowFromStatus(p.did, p.handle, p.displayName, p.avatar, p.status) }.getOrNull()?.let { live += it }
            }
            FollowsSnapshot(out.values.toList(), live)
        }
    }

    /** A profile's `status` as a Live Now stream, or null when it isn't one
     *  (no status, expired, or no link). */
    private fun liveNowFromStatus(did: String, handle: String, displayName: String?, avatar: String?, status: BskyStatusView?): BlueskyLiveNowStream? {
        status ?: return null
        if (status.isActive == false) return null
        val external = status.embed?.external ?: return null
        if (external.uri.isBlank()) return null
        return BlueskyLiveNowStream(
            author = AuthorInfo(did = did, handle = handle, displayName = displayName ?: handle, avatarUrl = avatar),
            title = external.title?.takeIf { it.isNotBlank() } ?: "Live now",
            uri = external.uri,
            thumbUrl = external.thumb,
            platform = liveNowPlatformFor(external.uri)
        )
    }

    // getFriendsPopfeedReviews (the old N-parallel-requests-per-follow fan-out
    // for the Hub's "Latest Reviews" section) has been removed — it was dead
    // code with zero call sites (superseded by the Subscribe-list model, which fetches only
    // the same data with bounded/staggered per-account requests once, caches
    // it to disk, and keeps it live afterward via a single filtered Jetstream
    // subscription instead of ever re-running a full fan-out). Purged per the
    // architecture note's "remove legacy PDS-loop caches that run parallel to
    // the new pipeline" instruction — see getSubscribedReviews's doc comment
    // for why a literal single "batched" REST call isn't possible here (no
    // such bulk endpoint exists for third-party lexicons like Popfeed/Leaflet)
    // and why Jetstream is the correct replacement instead.

    /** Feature (this session): Bluesky's native "Live Now" badge — checks a
     *  set of accounts' profile `status` (app.bsky.actor.defs#statusView,
     *  confirmed against the real indigo/Go reference implementation — see
     *  BskyStatusView's comment in Models.kt) for an active status with an
     *  off-platform embed link, via app.bsky.actor.getProfiles (batched 25
     *  actors at a time, the lexicon's real cap, fetched in parallel).
     *  Wrapped per-batch and per-item in runCatching, per this file's
     *  established defensive-parsing pattern, so one bad batch/account can't
     *  take the others down with it. */
    /** [dids]' current profile pictures and names (25 a request, in
     *  parallel); accounts that can't be read are left out. */
    suspend fun getAuthorInfos(token: String, dids: List<String>): Map<String, AuthorInfo> = coroutineScope {
        dids.distinct().chunked(25).map { batch ->
            async {
                val resp = runCatching { retryOnce { api.getProfiles("Bearer $token", batch) } }.getOrNull()
                resp?.takeIf { it.isSuccessful }?.body()?.profiles.orEmpty().map {
                    it.did to AuthorInfo(
                        did = it.did, handle = it.handle, displayName = it.displayName?.takeIf { n -> n.isNotBlank() } ?: it.handle, avatarUrl = it.avatar,
                        followingUri = it.viewer?.following, isFollowing = it.viewer?.following != null,
                        followedBy = it.viewer?.followedBy != null
                    )
                }
            }
        }.awaitAll().flatten().toMap()
    }

    /** Session cache: whether [did] is a mutual of one of your mutuals. */
    private val friendOfFriend = com.mediaviewer.platform.ConcurrentHashMap<String, Boolean>()
    private val friendOfFriendGate = Semaphore(5)

    /**
     * True when [did] is a mutual of at least one of your [mutuals]: someone
     * you both follow who follows them, and whom they follow back.
     * Looked up once per DID for the session.
     */
    suspend fun isFriendOfFriend(token: String, did: String, mutuals: Set<String>): Boolean {
        friendOfFriend[did]?.let { return it }
        if (token.isBlank() || did.isBlank()) return false
        return friendOfFriendGate.withPermit {
            friendOfFriend[did]?.let { return@withPermit it }
            val found = lookupFriendOfFriend(token, did, mutuals)
            if (found != null) friendOfFriend[did] = found
            found == true
        }
    }

    /** null: the lookup failed, so it isn't cached. */
    private suspend fun lookupFriendOfFriend(token: String, did: String, mutuals: Set<String>): Boolean? {
        // People you follow who follow [did], kept when they are your mutuals.
        val mutualFollowers = LinkedHashSet<String>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = runCatching { retryOnce { api.getKnownFollowers("Bearer $token", did, 100, cursor) } }.getOrNull()
                ?: return null
            if (!resp.isSuccessful) return null
            val body = resp.body() ?: return null
            body.followers.forEach { person ->
                // Known followers are already people you follow; mutuals also follow you.
                if (person.did in mutuals || (mutuals.isEmpty() && person.viewer?.followedBy != null))
                    mutualFollowers += person.did
            }
            cursor = body.cursor
            pages++
        } while (!cursor.isNullOrBlank() && pages < 3 && mutualFollowers.size < 30)
        if (mutualFollowers.isEmpty()) return false
        val resp = runCatching { retryOnce { api.getRelationships("Bearer $token", did, mutualFollowers.take(30)) } }.getOrNull()
            ?: return null
        if (!resp.isSuccessful) return null
        val rels = resp.body()?.getAsJsonArray("relationships") ?: return null
        for (el in rels) {
            val o = runCatching { el.asJsonObject }.getOrNull() ?: continue
            val following = o.get("following")
            // actor is [did]: following means they follow that mutual back.
            if (following != null && !following.isJsonNull) return true
        }
        return false
    }

    suspend fun getLiveNowStreams(token: String, dids: List<String>): Result<List<BlueskyLiveNowStream>> = runCatching {
        coroutineScope {
            dids.distinct().chunked(25).map { batch ->
                async {
                    val resp = runCatching { retryOnce { api.getProfiles("Bearer $token", batch) } }.getOrNull()
                    val profiles = resp?.takeIf { it.isSuccessful }?.body()?.profiles ?: return@async emptyList()
                    profiles.mapNotNull { profile ->
                        runCatching {
                            val status = profile.status ?: return@runCatching null
                            if (status.isActive == false) return@runCatching null
                            val external = status.embed?.external ?: return@runCatching null
                            if (external.uri.isBlank()) return@runCatching null
                            BlueskyLiveNowStream(
                                author = AuthorInfo(
                                    did = profile.did, handle = profile.handle,
                                    displayName = profile.displayName ?: profile.handle, avatarUrl = profile.avatar
                                ),
                                title = external.title?.takeIf { it.isNotBlank() } ?: "Live now",
                                uri = external.uri,
                                thumbUrl = external.thumb,
                                platform = liveNowPlatformFor(external.uri)
                            )
                        }.getOrNull()
                    }
                }
            }.awaitAll().flatten()
        }
    }

    /** Live Link widget: turns ON this account's own Bluesky "Live Now"
     *  badge — writes app.bsky.actor.status (confirmed real lexicon: status
     *  record, key literal:"self", fields status/embed/durationMinutes/
     *  createdAt — see LiveLinkState's comment in Models.kt). Uses putRecord
     *  (upsert), not createRecord, since "self" already exists after the
     *  first time this is ever called and createRecord would then 400.
     *  durationMinutes is fixed at the max the real Bluesky client itself
     *  offers (4 hours) — see LiveLinkManager, which re-calls this on every
     *  periodic check while the stream is confirmed still up, "bumping" the
     *  expiry back out to the max rather than letting it run down, and lets
     *  it actually expire (or calls [clearLiveNowStatus]) once the stream's
     *  confirmed to have ended. Bluesky's own "Go Live" sheet (as of this
     *  session) lists Twitch, Streamplace, Bluecast, YouTube, Substack, and
     *  Beehiiv as enabled services for the badge, so both Twitch and
     *  YouTube links are expected to render the badge normally.
     */
    suspend fun setLiveNowStatus(
        token: String, did: String, streamUrl: String, title: String, durationMinutes: Int = 240
    ): Result<String> = runCatching {
        val record = mapOf(
            "\$type" to "app.bsky.actor.status",
            "status" to "app.bsky.actor.status#live",
            "createdAt" to com.mediaviewer.platform.nowIsoString(),
            "durationMinutes" to durationMinutes,
            "embed" to mapOf(
                "\$type" to "app.bsky.embed.external",
                // No inner "$type": "app.bsky.embed.external.external" isn't
                // a real type id (the def is app.bsky.embed.external#external,
                // which a plain ref doesn't need at all), and a PDS that
                // validates the record strictly could reject it.
                "external" to mapOf(
                    "uri" to streamUrl,
                    "title" to title,
                    "description" to ""
                )
            )
        )
        val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, "app.bsky.actor.status", "self", record))
        if (!resp.isSuccessful) {
            val body = resp.errorBody()?.string().orEmpty()
            // Pull the PDS's own explanation out of {"error":…,"message":…}
            // so the on-screen error says what actually went wrong.
            val detail = runCatching {
                val o = com.mediaviewer.json.JsonParser.parseString(body).asJsonObject
                listOfNotNull(o.get("error")?.asString, o.get("message")?.asString).joinToString(": ")
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: body.take(200)
            error("setLiveNowStatus failed: ${resp.code()} $detail")
        }
        resp.body()?.uri ?: ""
    }

    /** Live Link widget: turns the badge back OFF (either the person tapped
     *  "End ... Link", or the periodic check found the stream had already
     *  ended). Deleting a record that's already gone (e.g. it naturally
     *  expired on its own between checks) 404s — tolerated as success here
     *  rather than surfaced as a failure, since the end state ("no live
     *  status") is the same either way. */
    suspend fun clearLiveNowStatus(token: String, did: String): Result<Unit> = runCatching {
        val resp = api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, "app.bsky.actor.status", "self"))
        if (!resp.isSuccessful && resp.code() != 404) error("clearLiveNowStatus failed: ${resp.code()}")
    }

    /**
     * Writes one record of any collection into [did]'s own repo, under
     * [rkey] (com.atproto.repo.putRecord, without the PDS's lexicon check —
     * exactly how Rocksky's server writes app.rocksky.* records). Used by
     * util/RockskyScrobbler. A failure's message starts with the HTTP
     * status and carries the PDS's own error name ("ExpiredToken" …), so
     * the caller can tell "sign in again" from "this record is no good"
     * from "try later".
     */
    suspend fun putRepoRecord(
        token: String, did: String, collection: String, rkey: String, record: Map<String, Any>
    ): Result<String> = runCatching {
        val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, collection, rkey, record, validate = false))
        if (!resp.isSuccessful) {
            val body = resp.errorBody()?.string().orEmpty()
            error("putRecord failed: ${resp.code()} ${body.take(200)}")
        }
        resp.body()?.uri ?: ""
    }

    /** Uploads [bytes] as a blob to the signed-in account's repo (a cover
     *  picture for app.rocksky.* records). Failures read like putRepoRecord's. */
    suspend fun uploadRawBlob(token: String, bytes: ByteArray, mimeType: String): Result<BskyBlob> = withContext(ioDispatcher) {
        runCatching {
            val resp = api.uploadBlob("Bearer $token", mimeType, bytes.toRequestBody(mimeType.toMediaType()))
            resp.body()?.blob?.takeIf { resp.isSuccessful } ?: error("uploadBlob failed: ${resp.code()} ${errorBodyText(resp).take(200)}")
        }
    }

    /** One page (100) of [collection] in [did]'s own repo, read through the
     *  signed-in server. */
    suspend fun listRepoRecordsPage(token: String, did: String, collection: String, cursor: String?): Result<BskyListRecordsResponse> =
        withContext(ioDispatcher) {
            runCatching {
                val resp = api.listRecords("Bearer $token", did, collection, 100, cursor)
                if (!resp.isSuccessful) error("listRecords failed: ${resp.code()} ${errorBodyText(resp).take(200)}")
                resp.body() ?: BskyListRecordsResponse()
            }
        }

    /** Deletes one record from [did]'s repo, whatever its collection.
     *  (A record that's already gone counts as deleted.) */
    suspend fun deleteRepoRecord(token: String, did: String, collection: String, rkey: String): Result<Unit> = runCatching {
        val resp = api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, collection, rkey))
        if (!resp.isSuccessful) {
            val body = resp.errorBody()?.string().orEmpty()
            error("deleteRecord failed: ${resp.code()} ${body.take(200)}")
        }
    }

    private fun liveNowPlatformFor(uri: String): LiveNowPlatform {
        val host = runCatching { com.mediaviewer.platform.uriHost(uri)?.lowercase() }.getOrNull() ?: ""
        return when {
            host.contains("twitch.tv") -> LiveNowPlatform.TWITCH
            host.contains("youtube.com") || host.contains("youtu.be") -> LiveNowPlatform.YOUTUBE
            else -> LiveNowPlatform.OTHER
        }
    }

    private fun firstStringField(obj: com.mediaviewer.json.JsonObject?, vararg keys: String): String? {
        if (obj == null) return null
        for (k in keys) {
            val v = obj.get(k)
            if (v != null && v.isJsonPrimitive && v.asJsonPrimitive.isString && v.asString.isNotBlank()) return v.asString
        }
        return null
    }

    /** Same idea as [firstStringField] but for a JSON array of strings —
     *  used for Popfeed's `genres` field (confirmed real, see review.json/
     *  listItem.json in Popfeed's public lexicon repo). Returns an empty
     *  list, never null, so callers can use it directly without an
     *  elvis-default at every call site. */
    private fun stringArrayField(obj: com.mediaviewer.json.JsonObject?, key: String): List<String> {
        val arr = obj?.get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { it.takeIf { el -> el.isJsonPrimitive && el.asJsonPrimitive.isString }?.asString }
            .filter { it.isNotBlank() }
    }

    /** Popfeed's `identifiers` sub-object (confirmed real —
     *  social.popfeed.feed.review / listItem's `identifiers.imdbId`) — pulls
     *  out just the one identifier this app currently has a use for
     *  (WikipediaRepository's IMDb-ID-based lookup). `obj` is the *outer*
     *  record, not the identifiers object itself. */
    private fun imdbIdField(obj: com.mediaviewer.json.JsonObject?): String? {
        val identifiers = obj?.getAsJsonObject("identifiers") ?: return null
        return firstStringField(identifiers, "imdbId")
    }

    /** Bug fix: Popfeed reviews' posters weren't showing up because the poster
     *  field, when present, is very likely a blob reference (the standard
     *  AT-proto shape for an embedded image: `{"$type":"blob","ref":{"$link":
     *  cid},"mimeType":...}`) rather than a plain URL string — and
     *  [firstStringField] only matches string primitives, so it silently
     *  treated a present-but-blob field as absent. This checks both shapes:
     *  a direct URL string, or a blob to resolve via the account's own PDS
     *  (com.atproto.sync.getBlob), the same way this app already resolves
     *  video blobs (see BlueskyBlobResolver). */
    private suspend fun firstImageField(obj: com.mediaviewer.json.JsonObject?, ownerDid: String, vararg keys: String, wideOverride: Boolean? = null, titleCover: Boolean = false): String? {
        if (obj == null) return null
        // Backdrop/banner-style fields get the larger rendition; posters,
        // covers and inline images the lighter one (see ImageLoading).
        val wide = wideOverride ?: (keys.firstOrNull()?.let { it.startsWith("backdrop") || it.startsWith("banner") } == true)
        for (k in keys) {
            val v = obj.get(k) ?: continue
            if (v.isJsonPrimitive && v.asJsonPrimitive.isString && v.asString.isNotBlank()) {
                // TMDB links (Popfeed's legacy posterUrl/backdropUrl) are
                // never used — only images stored in the record itself.
                // Only covers stored on AT Protocol itself (or Wikipedia's)
                // — links to IGDB, Google Books, Spotify etc. are skipped
                // too (see BlockedHosts.isAllowedCoverUrl); the Wikipedia
                // fallback fills in for those titles instead.
                if (com.mediaviewer.util.BlockedHosts.isBlockedUrl(v.asString)) continue
                if (titleCover && !com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(v.asString)) continue
                return com.mediaviewer.util.ImageUrls.optimizeUrl(v.asString, wide)
            }
            if (v.isJsonObject) {
                val blob = v.asJsonObject
                val cid = blob.getAsJsonObject("ref")?.get("\$link")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: blob.get("cid")?.takeIf { it.isJsonPrimitive }?.asString
                val mime = blob.get("mimeType")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                // Speed fix: image blobs load through Bluesky's image CDN
                // (resized + edge-cached) instead of the owner's PDS getBlob
                // — no DID-document lookup first, a fraction of the bytes,
                // and cacheable. GIFs keep the original so they still animate.
                if (!cid.isNullOrBlank() && ownerDid.startsWith("did:") && mime != "image/gif" &&
                    (mime.isEmpty() || mime.startsWith("image/"))) {
                    return com.mediaviewer.util.ImageUrls.bskyCdnUrl(
                        ownerDid, cid, wide, keepAlpha = mime == "image/png" || mime == "image/webp"
                    )
                }
                if (!cid.isNullOrBlank()) {
                    val resolved = runCatching { withContext(ioDispatcher) { BlueskyBlobResolver.resolveBlobUrl(ownerDid, cid) } }.getOrNull()
                    if (resolved != null) return resolved
                }
            }
        }
        return null
    }

    /** Profile "Backlog" tab (Popfeed's backlog + watchlist — movies, TV
     *  shows, and games the account has logged to watch/play eventually).
     *
     *  Collection name and every field parsed below (`title`,
     *  `creativeWorkType`, `status`, `listType`, `poster`/`posterUrl`,
     *  `backdrop`/`backdropUrl`, `releaseDate`, `genres`, `mainCredit`,
     *  `mainCreditRole`, `identifiers.imdbId`) are now confirmed directly
     *  against Popfeed's own public lexicon repository
     *  (github.com/Popfeed-Social/Popfeed-Community, lexicons/listItem.json)
     *  — this used to be pieced together defensively from a third-party
     *  integration (paperbnd.koplugin) that only confirmed `title`/
     *  `creativeWorkType`/`listType` for books specifically. One real
     *  improvement now possible from the full lexicon: `status` has a fixed,
     *  known enum (`#finished`/`#in_progress`/`#backlog`/`#abandoned`), so a
     *  "Backlog" item is now recognized primarily by `status == "#backlog"`
     *  rather than guessing off the freeform `listType` string — the old
     *  `listType`-keyword match is kept only as a fallback, for items on a
     *  custom user list (e.g. one named "Watchlist") that never set `status`
     *  at all. */
    suspend fun getPopfeedBacklog(did: String): List<PopfeedBacklogItem> {
        val resp = runCatching { publicListRecords(did, "social.popfeed.feed.listItem", 100, null) }.getOrNull()
        val body = resp?.takeIf { it.isSuccessful }?.body() ?: return emptyList()

        // Kept as a fallback only now (see this function's doc comment) for
        // custom user lists that never set the real `status` field below —
        // listType follows a "{status}_{mediaTypePlural}" convention for
        // books (confirmed: "currently_reading_books").
        val backlogKeywords = listOf("backlog", "watchlist", "want_to", "towatch", "to_watch", "toplay", "to_play", "plan_to", "planning")
        // Broadened to include music (album/song/track) — profile tabs
        // sub-filter row (this session) needs Music as a real Backlog
        // bucket alongside Movies/TV/Games, not just the original three.
        val mediaTypeKeywords = listOf("movie", "film", "tv", "show", "game", "album", "music", "song", "track")

        val result = LinkedHashMap<String, PopfeedBacklogItem>()
        for (rec in body.records) {
            val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val creativeWorkType = firstStringField(obj, "creativeWorkType", "mediaType", "type")?.lowercase() ?: continue
            if (mediaTypeKeywords.none { creativeWorkType.contains(it) }) continue
            // Primary match: the lexicon's real `status` enum. Values are
            // written with a leading '#' (Lexicon "knownValues" convention,
            // e.g. "#backlog") — stripped here so both that and a bare
            // "backlog" compare cleanly.
            val status = firstStringField(obj, "status")?.lowercase()?.removePrefix("#") ?: ""
            val listType = firstStringField(obj, "listType")?.lowercase() ?: ""
            val isBacklog = status == "backlog" || (status.isEmpty() && backlogKeywords.any { listType.contains(it) })
            if (!isBacklog) continue
            val title = firstStringField(obj, "title") ?: continue
            // Blob checked before the legacy URL string — see
            // getPopfeedReviews' matching image lookup just above for why
            // (Popfeed is mid-migration from posterUrl/backdropUrl to
            // poster/backdrop blobs; preferring the blob when both a record
            // and this app's parsing happen to see both is the safer,
            // self-hosted-first default).
            val image = firstImageField(obj, did, "poster", "posterUrl", "coverUrl", "artworkUrl", "image", "coverImage", "thumb", titleCover = true)
            // Same landscape/backdrop keyword set getPopfeedReviews uses —
            // see PopfeedBacklogItem.mediaBackdropUrl's own doc comment.
            val backdrop = firstImageField(obj, did, "backdrop", "backdropUrl", "banner", "bannerUrl", "landscape", "landscapeUrl", "fanart", "heroImage", "wideImage", titleCover = true)
            com.mediaviewer.util.TitleCovers.note(image)
            com.mediaviewer.util.TitleCovers.note(backdrop)
            val createdAt = firstStringField(obj, "createdAt", "updatedAt") ?: ""
            // Confirmed real lexicon fields — see PopfeedBacklogItem's own
            // doc comment for how TitleDetailOverlay uses these.
            val releaseDate = firstStringField(obj, "releaseDate") ?: ""
            val genres = stringArrayField(obj, "genres")
            val mainCredit = firstStringField(obj, "mainCredit")
            val mainCreditRole = firstStringField(obj, "mainCreditRole")
            val imdbId = imdbIdField(obj)
            result[rec.uri] = PopfeedBacklogItem(
                identifiersJson = runCatching { obj.getAsJsonObject("identifiers") }.getOrNull()?.toString(),
                uri = rec.uri, title = title, imageUrl = image, mediaBackdropUrl = backdrop,
                createdAt = createdAt, mediaCategory = creativeWorkType, releaseDate = releaseDate,
                genres = genres, mainCredit = mainCredit, mainCreditRole = mainCreditRole, imdbId = imdbId
            )
        }
        return result.values.sortedByDescending { it.createdAt }
    }

    /** Item 10: posts a new review record to the confirmed real
     *  `social.popfeed.feed.review` collection (see review.json in
     *  Popfeed's public lexicon — required fields: identifiers,
     *  creativeWorkType, rating, createdAt). [ratingOutOf10] is Popfeed's
     *  native 0–10 half-star scale (see parsePopfeedReviewRecord's own
     *  comment on why rating is always /2'd back to a 0–5 scale for
     *  display) — ComposePostScreen's star picker already produces this
     *  directly, so no conversion happens here.
     *
     *  Shape confirmed against a real dump of Popfeed's own PDS records
     *  (a `com.atproto.repo.listRecords` pull of an actual account's
     *  `social.popfeed.feed.review` collection). Two corrections from an
     *  earlier pass at this function, now fixed:
     *
     *  - "poster"/"backdrop" are `blob`-typed fields (an uploaded image:
     *    `{"$type":"blob","ref":{"$link":cid},"mimeType":...,"size":...}`),
     *    not plain URL strings — every real image lives only in
     *    "posterUrl"/"backdropUrl" (plain strings, sometimes a raw TMDB
     *    URL, sometimes a bsky.app CDN URL derived from an uploaded blob).
     *    Several real records skip the "poster" blob entirely and *only*
     *    ever set "posterUrl", proving the blob half is optional and the
     *    plain string alone is a complete, valid cover. Writing a URL
     *    string into "poster"/"backdrop" themselves — what this function
     *    used to do — is a schema type mismatch on a `blob` field, exactly
     *    the kind of thing a lexicon-validating indexer would reject the
     *    whole record over. Fixed by just not setting those two keys at
     *    all and relying on "posterUrl"/"backdropUrl" alone, same as the
     *    real records that have no uploaded blob.
     *  - "tags": [], "facets": [], "containsSpoilers": false,
     *    "isRevisit": false are present on *every* real record, always,
     *    even trivially empty/false — strong evidence they're required
     *    fields rather than optional flourishes. A record missing a
     *    required field is precisely what a strict validator drops rather
     *    than erroring loudly on, which fits "shows up in this app's own
     *    unvalidated direct read, never shows up in Popfeed itself"
     *    exactly as well as the missing "$type" did. */
    /** Popfeed's mainCreditRole vocabulary: title sources sometimes carry
     *  the display label ("Directed by") instead of the lexicon value
     *  ("director"), and a display label in the posted record makes
     *  Popfeed's backend drop the review entirely (its page answers
     *  "Review not found"). Only the unambiguous labels are mapped back;
     *  anything else passes through untouched rather than guessed. */
    private fun popfeedCreditRole(raw: String?): String? {
        return when (raw?.lowercase()?.trim().orEmpty()) {
            "directed by" -> "director"
            "written by" -> "author"
            "developed by" -> "developer"
            "published by" -> "publisher"
            else -> raw
        }
    }

    /** What [repairReviewCovers] did. */
    data class CoverRepairReport(
        /** Reviews that got their cover back. */
        val fixed: Int = 0,
        /** Reviews with no cover of their own and no Backlog entry that has one. */
        val unmatched: List<String> = emptyList(),
        /** Reviews that already have their own poster blob. */
        val alreadyOk: Int = 0,
        /** Matches found whose rewrite failed. */
        val failed: Int = 0,
        /** Backlog entries that carry a poster blob (what a review can borrow). */
        val backlogWithCover: Int = 0,
        /** Reviews logged in their watched list by this run. */
        val logged: Int = 0,
        /** Reviews whose watched entry couldn't be created. */
        val logFailed: Int = 0
    )

    private fun blobOf(obj: com.mediaviewer.json.JsonObject?, key: String): Map<String, Any>? {
        val b = obj?.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val link = b.get("ref")?.takeIf { it.isJsonObject }?.asJsonObject?.let { firstStringField(it, "\$link") } ?: return null
        val mime = firstStringField(b, "mimeType") ?: return null
        val size = b.get("size")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: 0L
        return mapOf("\$type" to "blob", "ref" to mapOf("\$link" to link), "mimeType" to mime, "size" to size)
    }

    private fun jsonToPlain(e: com.mediaviewer.json.JsonElement?): Any? = when {
        e == null || e.isJsonNull -> null
        e.isJsonObject -> {
            val m = LinkedHashMap<String, Any>()
            for ((k, v) in e.asJsonObject.entrySet()) jsonToPlain(v)?.let { m[k] = it }
            m
        }
        e.isJsonArray -> e.asJsonArray.map { jsonToPlain(it) ?: "" }
        e.isJsonPrimitive -> {
            val p = e.asJsonPrimitive
            when {
                p.isBoolean -> p.asBoolean
                p.isNumber -> p.asDouble.let { d -> if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < 9.0e15) d.toLong() else d }
                else -> p.asString
            }
        }
        else -> null
    }

    /** The same work in two records (a review and a Backlog entry): a
     *  shared identifier decides; otherwise the same title and, when both
     *  say, the same kind of work. */
    private fun sameWorkRecords(a: com.mediaviewer.json.JsonObject, b: com.mediaviewer.json.JsonObject): Boolean {
        fun sub(o: com.mediaviewer.json.JsonObject) = o.get("subject")?.takeIf { it.isJsonObject }?.asJsonObject ?: o
        val ta = firstStringField(a, "creativeWorkType") ?: firstStringField(sub(a), "creativeWorkType")
        val tb = firstStringField(b, "creativeWorkType") ?: firstStringField(sub(b), "creativeWorkType")
        if (ta != null && tb != null && ta.lowercase() != tb.lowercase()) return false
        val ia = (a.get("identifiers") ?: sub(a).get("identifiers"))?.takeIf { it.isJsonObject }?.asJsonObject
        val ib = (b.get("identifiers") ?: sub(b).get("identifiers"))?.takeIf { it.isJsonObject }?.asJsonObject
        if (ia != null && ib != null) {
            for (k in identifierKeys) {
                val x = firstStringField(ia, k) ?: continue
                val y = firstStringField(ib, k) ?: continue
                return x == y
            }
        }
        val na = firstStringField(a, "title", "name") ?: firstStringField(sub(a), "title", "name") ?: return false
        val nb = firstStringField(b, "title", "name") ?: firstStringField(sub(b), "title", "name") ?: return false
        return na.equals(nb, ignoreCase = true)
    }

    /** Dev tool: gives the signed-in account's reviews that have no cover
     *  blob of their own (a review written before reviews uploaded their
     *  covers, whose picture was another record's blob that is gone) the
     *  poster (and backdrop, if they have none) blob of the same title's
     *  Backlog entry. The blob is then referenced by the review itself.
     *  Also logs every review in its watched list when it isn't there
     *  already, so reviews show up in Popfeed's Recent. */
    suspend fun repairReviewCovers(token: String, did: String): Result<CoverRepairReport> = withContext(ioDispatcher) {
        runCatching {
            val allItems = ownRecords(did, "social.popfeed.feed.listItem").mapNotNull { rec ->
                rec.value?.takeIf { it.isJsonObject }?.asJsonObject
            }.toMutableList()
            val backlog = allItems.filter { isBacklogRecord(it) && blobOf(it, "poster") != null }
            var fixed = 0
            var ok = 0
            var failed = 0
            var logged = 0
            var logFailed = 0
            val unmatched = ArrayList<String>()
            // Covers fixed this run, by review rkey — the logging pass below
            // reuses them so a review fixed here gets logged with its cover.
            val fixedCovers = HashMap<String, Map<String, Any>>()
            val fixedBackdrops = HashMap<String, Map<String, Any>>()
            val reviews = ownRecords(did, "social.popfeed.feed.review")
            for (rec in reviews) {
                val o = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                if (blobOf(o, "poster") != null) { ok++; continue }
                val item = backlog.firstOrNull { sameWorkRecords(o, it) }
                if (item == null) {
                    unmatched += firstStringField(o, "title", "name") ?: firstStringField(o.get("subject")?.takeIf { it.isJsonObject }?.asJsonObject, "title", "name") ?: "Untitled"
                    continue
                }
                @Suppress("UNCHECKED_CAST")
                val record = (jsonToPlain(o) as? MutableMap<String, Any>) ?: continue
                val poster = blobOf(item, "poster")!!
                record["poster"] = poster
                firstStringField(item, "posterUrl")
                    ?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }
                    ?.let { record["posterUrl"] = it }
                var backdrop: Map<String, Any>? = null
                if (blobOf(o, "backdrop") == null) {
                    backdrop = blobOf(item, "backdrop")
                    backdrop?.let { record["backdrop"] = it }
                    firstStringField(item, "backdropUrl")
                        ?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }
                        ?.let { record["backdropUrl"] = it }
                }
                val rkey = rec.uri.substringAfterLast('/')
                if (putRepoRecord(token, did, "social.popfeed.feed.review", rkey, record).isSuccess) {
                    fixed++
                    fixedCovers[rkey] = poster
                    backdrop?.let { fixedBackdrops[rkey] = it }
                } else failed++
            }
            // Logging pass: every review belongs in its watched list,
            // whether or not it needed a cover fix.
            for (rec in reviews) {
                val o = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val rkey = rec.uri.substringAfterLast('/')
                val title = firstStringField(o, "title", "name")
                    ?: firstStringField(o.get("subject")?.takeIf { it.isJsonObject }?.asJsonObject, "title", "name")
                    ?: continue
                val workType = popfeedWorkType(firstStringField(o, "creativeWorkType"))
                val ids = runCatching { o.getAsJsonObject("identifiers") }.getOrNull() ?: com.mediaviewer.json.JsonObject()
                val posterBlob = blobOf(o, "poster") ?: fixedCovers[rkey]
                val backdropBlob = blobOf(o, "backdrop") ?: fixedBackdrops[rkey]
                val genres = runCatching { o.getAsJsonArray("genres")?.mapNotNull { it.asString } ?: emptyList() }.getOrDefault(emptyList())
                runCatching {
                    addWatchedListItem(
                        token, did, title, workType, ids, posterBlob, backdropBlob,
                        firstStringField(o, "posterUrl"), firstStringField(o, "backdropUrl"),
                        firstStringField(o, "releaseDate") ?: "",
                        genres, firstStringField(o, "mainCredit"), firstStringField(o, "mainCreditRole"),
                        allItems
                    )
                }.onSuccess { if (it) logged++ }.onFailure { logFailed++ }
            }
            CoverRepairReport(fixed, unmatched, ok, failed, backlog.size, logged, logFailed)
        }
    }

    /** Downloads one of a review's cover pictures ([url] must already have
     *  passed the cover-URL filter) and uploads it to the signed-in account's
     *  repo. Returns the blob as a record holds it, or null when anything
     *  fails or the picture is too large (the review then keeps only the
     *  URL string). */
    private suspend fun uploadReviewCover(token: String, url: String): Map<String, Any>? = withContext(ioDispatcher) {
        try {
            val resp = PlainHttp.get(url)
            if (!resp.isSuccessful) return@withContext null
            val bytes = resp.body
            if (bytes.isEmpty() || bytes.size > 1_000_000) return@withContext null
            val mime = when {
                bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
                bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
                bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                    bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "image/webp"
                else -> return@withContext null
            }
            val up = api.uploadBlob("Bearer $token", mime, bytes.toRequestBody(mime.toMediaType()))
            val blob = up.body()?.blob?.takeIf { up.isSuccessful } ?: return@withContext null
            mapOf(
                "\$type" to "blob",
                "ref" to mapOf("\$link" to blob.ref.link),
                "mimeType" to blob.mimeType.ifBlank { mime },
                "size" to blob.size
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun postPopfeedReview(token: String, did: String, target: TitleSearchResult, ratingOutOf10: Int, text: String, containsSpoilers: Boolean = false): Result<String> {
        // Identifiers come ONLY from the review target itself, i.e. from the
        // Popfeed record on the user's own PDS via the Popfeed lexicon.
        // Stellar holds no TMDB API key and makes no TMDB calls, so nothing
        // here is fetched from TMDB and this adds no TMDB terms obligation.
        // (titleIdentifiers also fills imdbId from an "imdb:"-prefixed id.)
        val identifiers = LinkedHashMap<String, Any>()
        for ((k, v) in titleIdentifiers(target).entrySet()) {
            if (!v.isJsonPrimitive) continue
            val p = v.asJsonPrimitive
            when {
                p.isString -> if (p.asString.isNotBlank()) identifiers[k] = p.asString
                p.isNumber -> identifiers[k] = p.asLong
            }
        }
        val record = mutableMapOf<String, Any>(
            "\$type" to "social.popfeed.feed.review",
            "identifiers" to identifiers,
            "creativeWorkType" to (target.mediaCategory ?: "movie"),
            "rating" to ratingOutOf10.coerceIn(0, 10),
            "createdAt" to com.mediaviewer.platform.nowIsoString(),
            "title" to target.title,
            "tags" to emptyList<String>(),
            "facets" to emptyList<Any>(),
            // Item 12: wired to the composer's own "Mark as spoiler" toggle
            // instead of always being hardcoded false.
            "containsSpoilers" to containsSpoilers,
            "isRevisit" to false
        )
        if (text.isNotBlank()) record["text"] = text
        val posterUrl = target.posterUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }
        val backdropUrl = target.backdropUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }
        posterUrl?.let { record["posterUrl"] = it }
        backdropUrl?.let { record["backdropUrl"] = it }
        // The review owns its pictures: each is uploaded as a blob of the
        // account's own repo, so it cannot vanish with the record the URL
        // pointed at. (A failure leaves the URL strings alone, as before.)
        val posterBlob = posterUrl?.let { uploadReviewCover(token, it) }
        val backdropBlob = backdropUrl?.let { uploadReviewCover(token, it) }
        posterBlob?.let { record["poster"] = it }
        backdropBlob?.let { record["backdrop"] = it }
        if (target.releaseDate.isNotBlank()) record["releaseDate"] = target.releaseDate
        if (target.genres.isNotEmpty()) record["genres"] = target.genres
        target.creator?.let { record["mainCredit"] = it }
        popfeedCreditRole(target.creatorRole)?.let { record["mainCreditRole"] = it }
        val result = createRecord(token, did, "social.popfeed.feed.review", record)
        // A review is a watched work: log it in the watched list too, or
        // Popfeed's Recent (built from logged works) never shows it.
        // Best-effort: logging must not fail the review itself.
        if (result.isSuccess) {
            runCatching {
                addWatchedListItem(
                    token, did, target.title, popfeedWorkType(target.mediaCategory), titleIdentifiers(target),
                    posterBlob, backdropBlob, posterUrl, backdropUrl,
                    target.releaseDate, target.genres, target.creator, popfeedCreditRole(target.creatorRole)
                )
            }
        }
        return result
    }

    // ── Popfeed backlog: add / find (review page + title page "Backlog") ───
    // Written with Popfeed's own lexicon (social.popfeed.feed.list /
    // social.popfeed.feed.listItem — see Popfeed-Community/lexicons): a
    // backlog entry is a listItem with status "#backlog", pointing at one of
    // the account's own Popfeed lists. Everything here reads/writes only the
    // signed-in account's own repo.

    private val backlogListKeywords = listOf("backlog", "watchlist", "want_to", "towatch", "to_watch", "toplay", "to_play", "plan_to", "planning", "to_read", "toread")
    private val identifierKeys = listOf("imdbId", "tmdbId", "tmdbTvSeriesId", "igdbId", "isbn13", "isbn10", "asin", "mbReleaseId", "other")

    /** Every record in one of the signed-in account's own collections (paged). */
    private suspend fun ownRecords(did: String, collection: String, maxPages: Int = 10): List<BskyRecordEnvelope> {
        val out = ArrayList<BskyRecordEnvelope>()
        var cursor: String? = null
        var pages = 0
        do {
            val c = cursor
            val body = runCatching { publicListRecords(did, collection, 100, c) }.getOrNull()
                ?.takeIf { it.isSuccessful }?.body() ?: break
            out += body.records
            cursor = body.cursor
            pages++
        } while (!cursor.isNullOrBlank() && body.records.isNotEmpty() && pages < maxPages)
        return out
    }

    /** Popfeed's creativeWorkType enum value for a title's category. */
    private fun popfeedWorkType(raw: String?): String {
        val t = raw?.lowercase()?.trim().orEmpty()
        val known = setOf("movie", "tv_show", "video_game", "album", "book", "book_series", "episode", "ep", "tv_season", "tv_episode", "track")
        return when {
            t in known -> t
            t == "film" -> "movie"
            t.contains("season") -> "tv_season"
            t.contains("episode") -> "tv_episode"
            t.contains("tv") || t.contains("show") || t.contains("series") -> "tv_show"
            t.contains("game") -> "video_game"
            t.contains("book") -> "book"
            t.contains("song") || t.contains("track") -> "track"
            t.contains("album") || t.contains("music") -> "album"
            else -> "movie"
        }
    }

    private fun titleIdentifiers(target: TitleSearchResult): com.mediaviewer.json.JsonObject {
        val obj = runCatching {
            target.identifiersJson?.let { com.mediaviewer.json.JsonParser.parseString(it).asJsonObject }
        }.getOrNull() ?: com.mediaviewer.json.JsonObject()
        if (firstStringField(obj, "imdbId") == null && target.id.startsWith("imdb:")) obj.addProperty("imdbId", target.id.removePrefix("imdb:"))
        return obj
    }

    private fun isBacklogRecord(obj: com.mediaviewer.json.JsonObject): Boolean {
        val status = firstStringField(obj, "status")?.lowercase()?.removePrefix("#") ?: ""
        val listType = firstStringField(obj, "listType")?.lowercase() ?: ""
        return status == "backlog" || (status.isEmpty() && backlogListKeywords.any { listType.contains(it) })
    }

    private fun sameWork(obj: com.mediaviewer.json.JsonObject, target: TitleSearchResult, ids: com.mediaviewer.json.JsonObject): Boolean =
        sameWorkFields(obj, target.title, popfeedWorkType(target.mediaCategory), target.mediaCategory != null, ids)

    /** Same-work match on raw fields (see sameWork): the item's
     *  creativeWorkType must match when both sides have one, else any shared
     *  identifier decides, else the title. */
    private fun sameWorkFields(obj: com.mediaviewer.json.JsonObject, title: String, workType: String, hasCategory: Boolean, ids: com.mediaviewer.json.JsonObject): Boolean {
        val type = firstStringField(obj, "creativeWorkType")?.lowercase()
        if (type != null && hasCategory && type != workType) return false
        val recIds = runCatching { obj.getAsJsonObject("identifiers") }.getOrNull()
        if (recIds != null) {
            for (k in identifierKeys) {
                val a = firstStringField(ids, k) ?: continue
                val b = firstStringField(recIds, k) ?: continue
                return a == b
            }
        }
        val recTitle = firstStringField(obj, "title") ?: return false
        return recTitle.equals(title, ignoreCase = true)
    }

    /** The signed-in account's backlog entry (a listItem URI) for [target],
     *  or null if it isn't in their backlog. */
    suspend fun findPopfeedBacklogItem(did: String, target: TitleSearchResult): String? {
        val ids = titleIdentifiers(target)
        for (rec in ownRecords(did, "social.popfeed.feed.listItem")) {
            val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            if (isBacklogRecord(obj) && sameWork(obj, target, ids)) return rec.uri
        }
        return null
    }

    /** Adds [target] to the signed-in account's Popfeed backlog and returns
     *  the new listItem's URI. It goes on the list their existing backlog
     *  entries use (same kind of title first), else a Popfeed list that
     *  reads as a backlog/watchlist, else a new "Backlog" list. */
    suspend fun addToPopfeedBacklog(token: String, did: String, target: TitleSearchResult): Result<String> = runCatching {
        val workType = popfeedWorkType(target.mediaCategory)
        val items = ownRecords(did, "social.popfeed.feed.listItem")
            .mapNotNull { r -> r.value?.takeIf { it.isJsonObject }?.asJsonObject }
            .filter { isBacklogRecord(it) && firstStringField(it, "listUri") != null }
        val sameType = items.firstOrNull { firstStringField(it, "creativeWorkType")?.lowercase() == workType }
        val template = sameType ?: items.firstOrNull()
        var listUri = template?.let { firstStringField(it, "listUri") }
        var listType = template?.let { firstStringField(it, "listType") }
        if (listUri == null) {
            val lists = ownRecords(did, "social.popfeed.feed.list", maxPages = 3)
            val match = lists.firstOrNull { r ->
                val o = r.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@firstOrNull false
                val lt = firstStringField(o, "listType")?.lowercase() ?: ""
                val name = firstStringField(o, "name")?.lowercase() ?: ""
                backlogListKeywords.any { lt.contains(it) } || name.contains("backlog") || name.contains("watchlist")
            }
            if (match != null) {
                listUri = match.uri
                listType = match.value?.takeIf { it.isJsonObject }?.asJsonObject?.let { firstStringField(it, "listType") }
            } else {
                listType = "backlog"
                listUri = createRecord(token, did, "social.popfeed.feed.list", mapOf(
                    "\$type" to "social.popfeed.feed.list",
                    "name" to "Backlog",
                    "listType" to "backlog",
                    "ordered" to false,
                    "createdAt" to com.mediaviewer.platform.nowIsoString()
                )).getOrThrow()
            }
        }
        // Identifiers, typed the way the lexicon wants them (strings, plus
        // integer episode/season numbers).
        val identifiers = LinkedHashMap<String, Any>()
        for ((k, v) in titleIdentifiers(target).entrySet()) {
            if (!v.isJsonPrimitive) continue
            val p = v.asJsonPrimitive
            when {
                p.isString -> if (p.asString.isNotBlank()) identifiers[k] = p.asString
                p.isNumber -> identifiers[k] = p.asLong
            }
        }
        val record = mutableMapOf<String, Any>(
            "\$type" to "social.popfeed.feed.listItem",
            "identifiers" to identifiers,
            "creativeWorkType" to workType,
            "status" to "#backlog",
            "listUri" to listUri!!,
            "addedAt" to com.mediaviewer.platform.nowIsoString(),
            "title" to target.title
        )
        listType?.takeIf { it.isNotBlank() }?.let { record["listType"] = it }
        target.posterUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }?.let { record["posterUrl"] = it }
        target.backdropUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }?.let { record["backdropUrl"] = it }
        if (target.releaseDate.isNotBlank()) record["releaseDate"] = target.releaseDate
        if (target.genres.isNotEmpty()) record["genres"] = target.genres
        target.creator?.let { record["mainCredit"] = it }
        popfeedCreditRole(target.creatorRole)?.let { record["mainCreditRole"] = it }
        createRecord(token, did, "social.popfeed.feed.listItem", record).getOrThrow()
    }

    /** Logs a reviewed work in the signed-in account's watched list for its
     *  kind (Watched Movies / Watched Shows / Played Games) — what Popfeed's
     *  Recent is built from, so a review written here shows up there. Returns
     *  true when a new entry was created, false when one already exists or
     *  no watched list for the kind exists (other kinds are left alone, and
     *  no list is invented). [existingItems] lets a caller that already read
     *  the account's listItems pass them in (and gets the new entry appended,
     *  so a run over many reviews can't log the same work twice). Callers
     *  treat failures as best-effort: logging must never fail a review. */
    private suspend fun addWatchedListItem(
        token: String, did: String,
        title: String, workType: String, ids: com.mediaviewer.json.JsonObject,
        posterBlob: Map<String, Any>?, backdropBlob: Map<String, Any>?,
        posterUrl: String?, backdropUrl: String?,
        releaseDate: String, genres: List<String>, mainCredit: String?, mainCreditRole: String?,
        existingItems: MutableList<com.mediaviewer.json.JsonObject>? = null
    ): Boolean {
        val watchedType = when (workType) {
            "movie" -> "watched_movies"
            "tv_show", "tv_season", "tv_episode", "episode", "ep" -> "watched_tv_shows"
            "video_game" -> "played_video_games"
            else -> return false
        }
        val items = existingItems ?: ownRecords(did, "social.popfeed.feed.listItem")
            .mapNotNull { r -> r.value?.takeIf { it.isJsonObject }?.asJsonObject }
            .toMutableList()
        if (items.any { firstStringField(it, "listType")?.lowercase() == watchedType && sameWorkFields(it, title, workType, true, ids) }) return false
        var listUri = items.firstOrNull { firstStringField(it, "listType")?.lowercase() == watchedType && firstStringField(it, "listUri") != null }
            ?.let { firstStringField(it, "listUri") }
        if (listUri == null) {
            val lists = ownRecords(did, "social.popfeed.feed.list", maxPages = 3)
            listUri = lists.firstOrNull { r ->
                val o = r.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@firstOrNull false
                firstStringField(o, "listType")?.lowercase() == watchedType
            }?.uri
        }
        if (listUri == null) return false
        val identifiers = LinkedHashMap<String, Any>()
        for ((k, v) in ids.entrySet()) {
            if (!v.isJsonPrimitive) continue
            val p = v.asJsonPrimitive
            when {
                p.isString -> if (p.asString.isNotBlank()) identifiers[k] = p.asString
                p.isNumber -> identifiers[k] = p.asLong
            }
        }
        val record = mutableMapOf<String, Any>(
            "\$type" to "social.popfeed.feed.listItem",
            "identifiers" to identifiers,
            "creativeWorkType" to workType,
            "listUri" to listUri,
            "listType" to watchedType,
            "addedAt" to com.mediaviewer.platform.nowIsoString(),
            "title" to title
        )
        posterBlob?.let { record["poster"] = it }
        backdropBlob?.let { record["backdrop"] = it }
        posterUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }?.let { record["posterUrl"] = it }
        backdropUrl?.takeIf { com.mediaviewer.util.BlockedHosts.isAllowedCoverUrl(it) && !com.mediaviewer.util.BlockedHosts.isWikimediaUrl(it) }?.let { record["backdropUrl"] = it }
        if (releaseDate.isNotBlank()) record["releaseDate"] = releaseDate
        if (genres.isNotEmpty()) record["genres"] = genres
        mainCredit?.let { record["mainCredit"] = it }
        mainCreditRole?.let { record["mainCreditRole"] = it }
        createRecord(token, did, "social.popfeed.feed.listItem", record).getOrThrow()
        // So a multi-review run sees this one as already logged.
        val marker = com.mediaviewer.json.JsonObject()
        marker.addProperty("title", title)
        marker.addProperty("listType", watchedType)
        marker.addProperty("creativeWorkType", workType)
        marker.add("identifiers", ids)
        existingItems?.add(marker)
        return true
    }

    /** Item 10: "after posting the review it should remove it from the
     *  backlog/watchlist" — [listItemUri] is a social.popfeed.feed.listItem
     *  record's own AT-URI (see PopfeedBacklogItem.uri), deleted outright
     *  rather than status-flipped to #finished, since the lexicon's
     *  `status` enum has no dedicated "reviewed" value and Backlog/Watchlist
     *  is specifically what this needs to disappear from. */
    suspend fun removeBacklogListItem(token: String, did: String, listItemUri: String): Result<Unit> =
        deleteRecord(token, did, "social.popfeed.feed.listItem", listItemUri.rkey())

    /** Item 9: deletes a review outright — the "Delete" action on the
     *  reviewer's own review (TitleDetailOverlay's LikeReviewCommentBar
     *  only ever shows it when the signed-in account is that review's own
     *  author). Reads the collection straight off [reviewUri] itself via
     *  [collection] rather than hardcoding "social.popfeed.feed.review",
     *  since a review posted before that collection name settled could
     *  still live under one of the other names in REVIEW_COLLECTIONS. */
    suspend fun deleteReview(token: String, did: String, reviewUri: String): Result<Unit> =
        deleteRecord(token, did, reviewUri.collection(), reviewUri.rkey())

    // ── Popfeed likes/comments (item 12) ────────────────────────────────────
    // Popfeed has no dedicated AppView of its own that this app talks to —
    // every read here is a raw com.atproto.repo.listRecords call against
    // individual PDSes (same approach getPopfeedReviews/getPopfeedBacklog
    // already use), and there's no server-side aggregation endpoint that
    // could hand back "total like count across everyone" the way Bluesky's
    // own getPosts does for app.bsky.feed.post. So the like COUNT and
    // "who's liked this" surfaced here are honestly best-effort: they only
    // ever cover the current account plus whichever accounts it subscribes
    // to for Reviews (the same `dids` list the Hub's Mutual Reviews section
    // already uses) — not a true global count. Whether *I* (the signed-in
    // account) like something is always accurate, since that's just reading
    // my own repo.

    /** My own like record on [subjectUri], if any — its rkey is needed to
     *  unlike (delete) later. Null if I haven't liked it. */
    private suspend fun myPopfeedLike(did: String, subjectUri: String): BskyRecordRef? {
        val resp = runCatching { publicListRecords(did, "social.popfeed.feed.like", 100, null) }.getOrNull()
        val body = resp?.takeIf { it.isSuccessful }?.body() ?: return null
        for (rec in body.records) {
            val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            if (firstStringField(obj, "subjectUri") == subjectUri) return BskyRecordRef(rec.uri)
        }
        return null
    }

    /** Best-effort like summary for [subjectUri] (a review's own AT-URI) —
     *  see this section's class-level comment for why the count is scoped
     *  to `dids` rather than a true global tally. */
    suspend fun getPopfeedLikeSummary(myDid: String, subjectUri: String, subscribedDids: List<String>): PopfeedLikeSummary = coroutineScope {
        val allDids = (subscribedDids + myDid).distinct()
        val gate = Semaphore(SUBSCRIBED_FETCH_CONCURRENCY)
        var count = 0
        var likedByMe = false
        allDids.map { d ->
            async {
                gate.withPermit {
                    val ref = runCatching { myPopfeedLike(d, subjectUri) }.getOrNull()
                    if (ref != null) {
                        if (d == myDid) likedByMe = true
                        true
                    } else false
                }
            }
        }.awaitAll().forEach { if (it) count++ }
        PopfeedLikeSummary(count = count, likedByMe = likedByMe)
    }

    suspend fun likePopfeedReview(token: String, did: String, subjectUri: String): Result<String> =
        createRecord(token, did, "social.popfeed.feed.like", mapOf(
            "\$type" to "social.popfeed.feed.like",
            "subjectUri" to subjectUri, "subjectType" to "review", "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    suspend fun unlikePopfeedReview(token: String, did: String, subjectUri: String): Result<Unit> {
        val ref = myPopfeedLike(did, subjectUri) ?: return Result.success(Unit)
        return deleteRecord(token, did, "social.popfeed.feed.like", ref.uri.rkey())
    }

    /** Comments on [subjectUri] (a review's own AT-URI) — same best-effort
     *  scoping as likes above (self + subscribed accounts only), sorted
     *  oldest-first for a normal reading order. */
    suspend fun getPopfeedComments(token: String, myDid: String, subjectUri: String, subscribedDids: List<String>): List<PopfeedCommentRecord> = coroutineScope {
        val allDids = (subscribedDids + myDid).distinct()
        val authors = fetchAuthorInfos(token, allDids)
        val gate = Semaphore(SUBSCRIBED_FETCH_CONCURRENCY)
        allDids.map { d ->
            async {
                gate.withPermit {
                    val author = authors[d] ?: return@withPermit emptyList<PopfeedCommentRecord>()
                    val resp = runCatching { publicListRecords(d, "social.popfeed.feed.comment", 100, null) }.getOrNull()
                    val body = resp?.takeIf { it.isSuccessful }?.body() ?: return@withPermit emptyList<PopfeedCommentRecord>()
                    body.records.mapNotNull { rec ->
                        val obj = rec.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                        if (firstStringField(obj, "subjectUri") != subjectUri) return@mapNotNull null
                        val text = firstStringField(obj, "text") ?: return@mapNotNull null
                        val createdAt = firstStringField(obj, "createdAt") ?: ""
                        PopfeedCommentRecord(uri = rec.uri, author = author, text = text, createdAt = createdAt)
                    }
                }
            }
        }.awaitAll().flatten().sortedBy { it.createdAt }
    }

    suspend fun postPopfeedComment(token: String, did: String, subjectUri: String, text: String): Result<String> =
        createRecord(token, did, "social.popfeed.feed.comment", mapOf(
            "\$type" to "social.popfeed.feed.comment",
            "text" to text, "subjectUri" to subjectUri, "subjectType" to "review",
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    // ── Thread / Comments ─────────────────────────────────────────────────────

    /** A comment's attached pictures / video / GIF (inside a quote too). */
    private fun commentMediaOf(embed: BskyEmbed?): List<CommentMedia> {
        if (embed == null) return emptyList()
        val type = embed.type
        fun ratio(a: BskyAspectRatio?) = if (a != null && a.width > 0 && a.height > 0) a.width.toFloat() / a.height else 0f
        return when {
            type.contains("recordWithMedia") -> commentMediaOf(embed.media)
            type.contains("images") || type.contains("gallery") -> (embed.images ?: embed.items ?: emptyList()).mapNotNull { img ->
                val thumb = img.thumb.takeIf { !it.isNullOrBlank() } ?: img.thumbnail ?: img.fullsize
                val full = img.fullsize.takeIf { !it.isNullOrBlank() } ?: thumb
                if (full.isNullOrBlank()) null
                else CommentMedia(CommentMedia.Kind.IMAGE, thumb ?: full, full, null, ratio(img.aspectRatio), img.alt.orEmpty())
            }
            type.contains("video") && !embed.playlist.isNullOrBlank() -> listOf(
                CommentMedia(
                    // An uploaded GIF (presentation "gif") shows as a GIF.
                    if (embed.presentation == "gif") CommentMedia.Kind.GIF else CommentMedia.Kind.VIDEO,
                    embed.thumbnail.orEmpty(), embed.thumbnail.orEmpty(), embed.playlist, ratio(embed.aspectRatio)
                )
            )
            type.contains("external") -> {
                val ext = embed.external ?: return emptyList()
                val path = ext.uri.substringBefore('?').lowercase()
                // (.webp too: some GIF pickers hand out their GIFs as WebP.)
                if (!path.endsWith(".gif") && !path.endsWith(".webp")) emptyList()
                else {
                    // GIF-picker GIFs (Tenor) carry their size in the link.
                    val w = Regex("[?&]ww=(\\d+)").find(ext.uri)?.groupValues?.get(1)?.toFloatOrNull()
                    val h = Regex("[?&]hh=(\\d+)").find(ext.uri)?.groupValues?.get(1)?.toFloatOrNull()
                    val aspect = if (w != null && h != null && w > 0f && h > 0f) w / h else 0f
                    listOf(CommentMedia(CommentMedia.Kind.GIF, ext.thumb ?: ext.uri, ext.uri, null, aspect, ext.title.orEmpty()))
                }
            }
            else -> emptyList()
        }
    }

    suspend fun getPostThread(token: String, uri: String): Result<List<CommentItem>> = runCatching {
        val resp = api.getPostThread("Bearer $token", uri, 10)
        val body = resp.body() ?: error("Thread ${resp.code()}")

        // Recursively converts one ThreadView node (and everything under it, up
        // to the depth=10 the API call already fetched) into a CommentItem whose
        // own `replies` list is fully populated — the reply-chain UI can then
        // page down into it locally without any further network calls.
        fun toCommentItem(view: BskyThreadView): CommentItem? {
            val post = view.post ?: return null
            com.mediaviewer.util.BlockedAccounts.noteViewer(post.author.did, post.author.viewer)
            if (com.mediaviewer.util.BlockedAccounts.isHidden(post.author.did)) return null
            val childReplies = (view.replies ?: emptyList()).mapNotNull { toCommentItem(it) }
            return CommentItem(
                authorDid         = post.author.did,
                media             = commentMediaOf(post.embed),
                id                = post.cid,
                uri               = post.uri,
                cid               = post.cid,
                authorHandle      = post.author.handle,
                authorDisplayName = post.author.displayName ?: post.author.handle,
                authorAvatarUrl   = post.author.avatar,
                body              = post.record.text ?: "",
                createdAt         = post.record.createdAt ?: "",
                likeCount         = post.likeCount ?: 0,
                isLiked           = post.viewer?.like != null,
                likeUri           = post.viewer?.like,
                replyCount        = childReplies.size.takeIf { it > 0 } ?: (post.replyCount ?: 0),
                replies           = childReplies,
                facets            = post.record.facets
            )
        }

        // When the post on screen is itself a reply, a comment on it must
        // carry the ORIGINAL thread's root (not this post) or it lands in
        // the wrong thread — remembered here for replyToPost's callers.
        body.thread.post?.record?.reply?.root?.takeIf { it.uri.isNotBlank() && it.cid.isNotBlank() }?.let { root ->
            threadRoots = (threadRoots + (uri to root)).let { m -> if (m.size > 60) m.entries.drop(m.size - 60).associate { it.key to it.value } else m }
        }
        (body.thread.replies ?: emptyList()).mapNotNull { toCommentItem(it) }
    }

    /** Thread roots of posts that are themselves replies (see getPostThread). */
    private var threadRoots: Map<String, BskyRef> = emptyMap()
    /** The root of the thread [postUri] belongs to, if it's a reply whose
     *  thread has been loaded; null when the post is its own root. */
    fun threadRootOf(postUri: String): BskyRef? = threadRoots[postUri]

    // ── Search (item 7) ──────────────────────────────────────────────────────
    // Note: Lists have no search endpoint in Bluesky's public API — only
    // per-actor app.bsky.graph.getLists — so there's no getSearchLists here;
    // see SearchOverlay.kt for how that tab is handled in the UI.

    suspend fun searchPosts(token: String, query: String, cursor: String? = null)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = api.searchPosts("Bearer $token", query, cursor = cursor)
        val body = resp.body() ?: error("Search posts ${resp.code()}")
        // Same defensive per-item parsing as every other feed source — see
        // item 18's fix. Each result is a bare postView (no feed-item
        // envelope), so it's wrapped the same way list feeds already are.
        Pair(body.posts.flatMap { parseFeedItemSafe(BskyFeedItem(post = it)) }, body.cursor)
    }

    /** Posts search straight from the AppView (service auth) — used by the
     *  on-device Feed Builder's hashtag sources, so paging a built feed
     *  never counts against the PDS. */
    suspend fun searchPostsDirect(token: String, myDid: String, query: String, cursor: String? = null)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = viaAppView(token, myDid, "app.bsky.feed.searchPosts") { a, auth -> a.searchPosts(auth, query, cursor = cursor) }
        val body = resp.body() ?: error("Search posts ${resp.code()}")
        Pair(body.posts.flatMap { parseFeedItemSafe(BskyFeedItem(post = it)) }, body.cursor)
    }

    /** One of Bluesky's trending topics. */
    data class TrendingTopic(val title: String, val detail: String, val query: String,
        /** Bluesky's own feed for the topic ("/profile/trending.bsky.app/feed/…"), when it gives one. */
        val link: String = "")

    /** Bluesky's own Trending list (what the official app's Search page
     *  shows), from the AppView. */
    suspend fun getTrendingTopics(token: String, myDid: String): Result<List<TrendingTopic>> = runCatching {
        fun str(o: com.mediaviewer.json.JsonObject, key: String): String =
            runCatching { o.get(key)?.takeIf { !it.isJsonNull }?.asString }.getOrNull().orEmpty()
        val trends = runCatching {
            val resp = viaAppView(token, myDid, "app.bsky.unspecced.getTrends") { a, auth -> a.getUnspecced(auth, "getTrends", 10) }
            resp.body()?.getAsJsonArray("trends")?.mapNotNull { el ->
                val o = runCatching { el.asJsonObject }.getOrNull() ?: return@mapNotNull null
                val name = str(o, "displayName").ifBlank { str(o, "topic") }
                if (name.isBlank()) return@mapNotNull null
                val count = runCatching { o.get("postCount")?.asInt }.getOrNull() ?: 0
                val category = str(o, "category").replace('-', ' ').replaceFirstChar { it.uppercase() }
                val posts = when {
                    count >= 1_000_000 -> "${count / 100_000 / 10.0}M posts"
                    count >= 1_000 -> "${count / 100 / 10.0}K posts"
                    count > 0 -> "$count posts"
                    else -> ""
                }
                TrendingTopic(name, listOf(posts, category).filter { it.isNotBlank() }.joinToString(" · "), name, str(o, "link"))
            }
        }.getOrNull().orEmpty()
        if (trends.isNotEmpty()) return@runCatching trends
        val resp = viaAppView(token, myDid, "app.bsky.unspecced.getTrendingTopics") { a, auth -> a.getUnspecced(auth, "getTrendingTopics", 10) }
        val body = resp.body() ?: error("Trending ${resp.code()}")
        body.getAsJsonArray("topics")?.mapNotNull { el ->
            val o = runCatching { el.asJsonObject }.getOrNull() ?: return@mapNotNull null
            val name = str(o, "displayName").ifBlank { str(o, "topic") }
            if (name.isBlank()) null else TrendingTopic(name, str(o, "description"), name, str(o, "link"))
        } ?: emptyList()
    }

    suspend fun searchActors(token: String, typed: String, cursor: String? = null)
        : Result<Pair<List<SearchAccountResult>, String?>> = runCatching {
        val query = nameTyped(typed).ifEmpty { return@runCatching emptyList<SearchAccountResult>() to null }
        val resp = api.searchActors("Bearer $token", query, cursor = cursor)
        val body = resp.body() ?: error("Search actors ${resp.code()}")
        body.actors.forEach { com.mediaviewer.util.BlockedAccounts.noteViewer(it.did, it.viewer) }
        val results = body.actors.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.did) }.mapNotNull { a ->
            runCatching {
                SearchAccountResult(
                    author = AuthorInfo(did = a.did, handle = a.handle, displayName = a.displayName ?: a.handle, avatarUrl = a.avatar),
                    description = a.description,
                    isFollowing = a.viewer?.following != null
                )
            }.getOrNull()
        }
        Pair(results, body.cursor)
    }

    suspend fun searchStarterPacks(token: String, query: String, cursor: String? = null)
        : Result<Pair<List<SearchStarterPackResult>, String?>> = runCatching {
        val resp = api.searchStarterPacks("Bearer $token", query, cursor = cursor)
        val body = resp.body() ?: error("Search starter packs ${resp.code()}")
        val results = body.starterPacks.mapNotNull { sp ->
            runCatching {
                SearchStarterPackResult(
                    uri = sp.uri, cid = sp.cid,
                    name = sp.record?.name ?: "Starter Pack",
                    description = sp.record?.description,
                    creator = AuthorInfo(did = sp.creator.did, handle = sp.creator.handle, displayName = sp.creator.displayName ?: sp.creator.handle, avatarUrl = sp.creator.avatar),
                    joinedCount = sp.joinedAllTimeCount,
                    listUri = sp.record?.list?.takeIf { it.isNotBlank() }
                )
            }.getOrNull()
        }
        Pair(results, body.cursor)
    }

    /** Search page's Feeds filter — see BlueskyApi.searchFeedGenerators'
     *  doc comment for why this replaces the old (never-implemented)
     *  "Lists" filter: Bluesky's public API has a feed-search endpoint but
     *  no list-search one. */
    suspend fun searchFeeds(token: String, query: String): Result<List<SearchFeedResult>> = runCatching {
        val resp = api.searchFeedGenerators("Bearer $token", query)
        val body = resp.body() ?: error("Search feeds ${resp.code()}")
        body.feeds.map { f ->
            SearchFeedResult(
                uri = f.uri, displayName = f.displayName, description = f.description,
                avatarUrl = f.avatar, creatorHandle = f.creator?.handle ?: ""
            )
        }
    }

    /** Adds a feed generator to the user's saved feeds (unpinned — shows up
     *  in their feed picker, matching what tapping "Add" on a feed does in
     *  the official app). Preferences are read-modify-write: there's no
     *  delta endpoint, so this fetches the current preferences array,
     *  appends into (or creates) the savedFeedsPrefV2 entry, and writes the
     *  whole array back. See getSavedFeeds above for the matching read-side
     *  parsing this mirrors. */
    suspend fun addSavedFeed(
        token: String, feedUri: String, type: String = "feed", pinned: Boolean = false,
        /** Put it first in the feeds list instead of last. */
        atFront: Boolean = false
    ): Result<Unit> = runCatching {
        val getResp = api.getPreferences("Bearer $token")
        val body = getResp.body() ?: error("Prefs ${getResp.code()}")
        val preferences = body.preferences.toMutableList()

        val v2Index = preferences.indexOfFirst {
            it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPrefV2") == true
        }

        // [type] "feed" (a feed generator) or "list" (a List pinned as a
        // feed — the same savedFeed type Bluesky's own app writes).
        val newItem = com.mediaviewer.json.JsonObject().apply {
            addProperty("type", type)
            addProperty("value", feedUri)
            addProperty("pinned", pinned)
            addProperty("id", com.mediaviewer.platform.randomUuidString())
        }

        if (v2Index >= 0) {
            val v2Obj = preferences[v2Index].asJsonObject
            val items = v2Obj.getAsJsonArray("items") ?: com.mediaviewer.json.JsonArray().also { v2Obj.add("items", it) }
            // Don't add a duplicate if it's somehow already saved — but an
            // already-saved feed that should be pinned is pinned (and moved
            // to the front when asked).
            val existing = items.firstOrNull { it.isJsonObject && it.asJsonObject.get("value")?.asString == feedUri }
            if (existing != null) {
                if (pinned || atFront) {
                    val reordered = com.mediaviewer.json.JsonArray()
                    val copy = com.mediaviewer.json.JsonObject()
                    existing.asJsonObject.entrySet().forEach { (k, v) -> copy.add(k, v) }
                    if (pinned) copy.addProperty("pinned", true)
                    if (atFront) reordered.add(copy)
                    items.forEach { if (it !== existing) reordered.add(it) else if (!atFront) reordered.add(copy) }
                    v2Obj.add("items", reordered)
                }
            } else {
                if (atFront) {
                    val reordered = com.mediaviewer.json.JsonArray()
                    reordered.add(newItem)
                    items.forEach { reordered.add(it) }
                    v2Obj.add("items", reordered)
                } else items.add(newItem)
            }
        } else {
            // No v2 list yet: carry over a legacy v1 list (pinned first, then
            // saved) so adding a feed never makes the others disappear, and
            // keep the Following timeline that every new account has.
            val v1 = preferences.firstOrNull {
                it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPref") == true
            }?.asJsonObject
            val v1Pinned = v1?.getAsJsonArray("pinned")?.mapNotNull { runCatching { it.asString }.getOrNull() } ?: emptyList()
            val v1Saved = v1?.getAsJsonArray("saved")?.mapNotNull { runCatching { it.asString }.getOrNull() } ?: emptyList()
            val carried = (v1Pinned + v1Saved).distinct().filter { it.startsWith("at://") && it != feedUri }.map { uri ->
                com.mediaviewer.json.JsonObject().apply {
                    addProperty("type", if ("/app.bsky.graph.list/" in uri) "list" else "feed")
                    addProperty("value", uri)
                    addProperty("pinned", uri in v1Pinned)
                    addProperty("id", com.mediaviewer.platform.randomUuidString())
                }
            }
            val following = com.mediaviewer.json.JsonObject().apply {
                addProperty("type", "timeline")
                addProperty("value", "following")
                addProperty("pinned", true)
                addProperty("id", com.mediaviewer.platform.randomUuidString())
            }
            val newPref = com.mediaviewer.json.JsonObject().apply {
                addProperty("\$type", "app.bsky.actor.defs#savedFeedsPrefV2")
                add("items", com.mediaviewer.json.JsonArray().apply {
                    if (atFront) add(newItem)
                    add(following)
                    carried.forEach { add(it) }
                    if (!atFront) add(newItem)
                })
            }
            preferences.add(newPref)
        }

        val putResp = api.putPreferences("Bearer $token", BskyPreferencesResponse(preferences))
        if (!putResp.isSuccessful) error("Put prefs ${putResp.code()}: ${errorBodyText(putResp)}")
    }

    /**
     * Writes a new order for the user's saved feeds (and drops [removedUris])
     * into their Bluesky preferences, so the Hub's order is the order every
     * AT Protocol app shows. [orderedUris] is the Hub's list, top to bottom
     * (the "Following" timeline as [FOLLOWING_FEED_URI]). Entries the Hub
     * doesn't show (pinned lists, etc.) keep their exact positions: the
     * shown ones are re-dealt into the slots shown ones already occupied.
     */
    /** Pins or unpins a saved feed in the account's Bluesky preferences —
     *  the same "pinned" Bluesky's own app uses. (v2: the item's "pinned";
     *  v1: in or out of the "pinned" list, staying in "saved".) */
    suspend fun setFeedPinned(token: String, feedUri: String, pinned: Boolean): Result<Unit> = runCatching {
        val getResp = api.getPreferences("Bearer $token")
        val body = getResp.body() ?: error("Prefs ${getResp.code()}")
        val preferences = body.preferences.toMutableList()
        val v2Index = preferences.indexOfFirst {
            it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPrefV2") == true
        }
        if (v2Index >= 0) {
            val v2Obj = preferences[v2Index].asJsonObject.deepCopy()
            val items = v2Obj.getAsJsonArray("items") ?: com.mediaviewer.json.JsonArray()
            val out = com.mediaviewer.json.JsonArray()
            items.forEach { e ->
                if (e.isJsonObject) {
                    val o = e.asJsonObject
                    val key = when (o.get("type")?.asString) {
                        "timeline" -> FOLLOWING_FEED_URI
                        "feed", "list" -> o.get("value")?.asString
                        else -> null
                    }
                    if (key == feedUri) {
                        val copy = o.deepCopy()
                        copy.addProperty("pinned", pinned)
                        out.add(copy)
                        return@forEach
                    }
                }
                out.add(e)
            }
            v2Obj.add("items", out)
            preferences[v2Index] = v2Obj
        } else {
            val v1Index = preferences.indexOfFirst {
                it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPref") == true
            }
            if (v1Index < 0) return@runCatching
            val v1Obj = preferences[v1Index].asJsonObject.deepCopy()
            val pins = (v1Obj.getAsJsonArray("pinned")?.mapNotNull { runCatching { it.asString }.getOrNull() } ?: emptyList()).toMutableList()
            if (pinned && feedUri !in pins) pins.add(feedUri) else if (!pinned) pins.remove(feedUri)
            v1Obj.add("pinned", com.mediaviewer.json.JsonArray().apply { pins.forEach { add(it) } })
            preferences[v1Index] = v1Obj
        }
        val putResp = api.putPreferences("Bearer $token", BskyPreferencesResponse(preferences))
        if (!putResp.isSuccessful) error("Put prefs ${putResp.code()}: ${errorBodyText(putResp)}")
    }

    suspend fun saveFeedOrder(token: String, orderedUris: List<String>, removedUris: Set<String>): Result<Unit> = runCatching {
        val getResp = api.getPreferences("Bearer $token")
        val body = getResp.body() ?: error("Prefs ${getResp.code()}")
        val preferences = body.preferences.toMutableList()
        val rank = orderedUris.withIndex().associate { it.value to it.index }

        val v2Index = preferences.indexOfFirst {
            it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPrefV2") == true
        }
        if (v2Index >= 0) {
            val v2Obj = preferences[v2Index].asJsonObject.deepCopy()
            val items = v2Obj.getAsJsonArray("items") ?: com.mediaviewer.json.JsonArray()
            fun keyOf(e: com.mediaviewer.json.JsonElement): String? {
                if (!e.isJsonObject) return null
                val o = e.asJsonObject
                return when (o.get("type")?.asString) {
                    "timeline" -> FOLLOWING_FEED_URI
                    "feed", "list" -> o.get("value")?.asString
                    else -> null
                }
            }
            val kept = items.filter { e -> keyOf(e)?.let { it !in removedUris } ?: true }
            val shownSlots = kept.withIndex().filter { keyOf(it.value)?.let { k -> k in rank } == true }.map { it.index }
            val shownSorted = shownSlots.map { kept[it] }.sortedBy { rank[keyOf(it)] ?: Int.MAX_VALUE }
            val out = kept.toMutableList()
            shownSlots.forEachIndexed { i, slot -> out[slot] = shownSorted[i] }
            v2Obj.add("items", com.mediaviewer.json.JsonArray().apply { out.forEach { add(it) } })
            preferences[v2Index] = v2Obj
        } else {
            val v1Index = preferences.indexOfFirst {
                it.isJsonObject && it.asJsonObject.get("\$type")?.asString?.endsWith("savedFeedsPref") == true
            }
            if (v1Index < 0) return@runCatching
            val v1Obj = preferences[v1Index].asJsonObject.deepCopy()
            for (field in listOf("pinned", "saved")) {
                val arr = v1Obj.getAsJsonArray(field) ?: continue
                val uris = arr.mapNotNull { runCatching { it.asString }.getOrNull() }.filter { it !in removedUris }
                val shown = uris.withIndex().filter { it.value in rank }.map { it.index }
                val sorted = shown.map { uris[it] }.sortedBy { rank[it] ?: Int.MAX_VALUE }
                val out = uris.toMutableList()
                shown.forEachIndexed { i, slot -> out[slot] = sorted[i] }
                v1Obj.add(field, com.mediaviewer.json.JsonArray().apply { out.forEach { add(it) } })
            }
            preferences[v1Index] = v1Obj
        }

        val putResp = api.putPreferences("Bearer $token", BskyPreferencesResponse(preferences))
        if (!putResp.isSuccessful) error("Put prefs ${putResp.code()}: ${errorBodyText(putResp)}")
    }

    // ── Social Actions ────────────────────────────────────────────────────────

    suspend fun likePost(token: String, did: String, postUri: String, postCid: String): Result<String> =
        createRecord(token, did, "app.bsky.feed.like", mapOf(
            "\$type" to "app.bsky.feed.like",
            "subject" to mapOf("uri" to postUri, "cid" to postCid),
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    suspend fun unlikePost(token: String, did: String, likeUri: String): Result<Unit> =
        deleteRecord(token, did, "app.bsky.feed.like", likeUri.rkey())

    suspend fun repostPost(token: String, did: String, postUri: String, postCid: String): Result<String> =
        createRecord(token, did, "app.bsky.feed.repost", mapOf(
            "\$type" to "app.bsky.feed.repost",
            "subject" to mapOf("uri" to postUri, "cid" to postCid),
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    suspend fun unrepost(token: String, did: String, repostUri: String): Result<Unit> =
        deleteRecord(token, did, "app.bsky.feed.repost", repostUri.rkey())

    suspend fun followUser(token: String, did: String, targetDid: String): Result<String> =
        createRecord(token, did, "app.bsky.graph.follow", mapOf(
            "\$type" to "app.bsky.graph.follow",
            "subject" to targetDid,
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    /** One page (100) of [did]'s followers, or of the accounts they follow,
     *  with whether you follow each; and the cursor for the next page. */
    suspend fun getFollowListPage(token: String, did: String, followers: Boolean, cursor: String?): Result<Pair<List<AuthorInfo>, String?>> =
        withContext(ioDispatcher) {
            runCatching {
                val (people, next) = if (followers) {
                    val r = api.getFollowers("Bearer $token", did, 100, cursor)
                    if (!r.isSuccessful) error("getFollowers ${r.code()}: ${errorBodyText(r).take(120)}")
                    r.body().let { (it?.followers ?: emptyList()) to it?.cursor }
                } else {
                    val r = api.getFollows("Bearer $token", did, 100, cursor)
                    if (!r.isSuccessful) error("getFollows ${r.code()}: ${errorBodyText(r).take(120)}")
                    r.body().let { (it?.follows ?: emptyList()) to it?.cursor }
                }
                people.map { p ->
                    AuthorInfo(
                        did = p.did, handle = p.handle, displayName = p.displayName?.ifBlank { null } ?: p.handle,
                        avatarUrl = p.avatar, followingUri = p.viewer?.following, isFollowing = p.viewer?.following != null,
                        followedBy = p.viewer?.followedBy != null
                    )
                } to next?.takeIf { people.isNotEmpty() }
            }
        }

    suspend fun unfollowUser(token: String, did: String, followUri: String): Result<Unit> =
        deleteRecord(token, did, "app.bsky.graph.follow", followUri.rkey())

    // ── Block (item 3) ────────────────────────────────────────────────────────

    // ── Item 4: "Show more/less like this" ──────────────────────────────────
    // Sends Bluesky's own feed-personalization interaction event
    // (app.bsky.feed.defs#requestMore / #requestLess) for one post back to
    // whichever feed generator actually supplied that post (via the post's
    // own feedContext, if the generator set one) so it can fine-tune what it
    // serves this account next.
    //
    // Bug fix (round 2): the default AppView host doesn't implement this
    // endpoint itself for third-party feeds — it 501s ("Not Implemented") —
    // because sendInteractions has to be proxied to the feed generator's own
    // service, the same way chat.bsky.* calls are proxied to the chat
    // service (see BlueskyApi's static atproto-proxy header on those).
    //
    // The first attempt at this fix derived the proxy target from the
    // authority segment of the *feed's* at:// URI, e.g.
    // `at://did:plc:alice/app.bsky.feed.generator/foo` → `did:plc:alice`.
    // That's wrong: that DID only identifies whoever *published* the
    // app.bsky.feed.generator record, which is frequently a different
    // account than whoever actually *runs* the feed generator's server.
    // The record has its own explicit `did` field for that (required by the
    // app.bsky.feed.generator lexicon) — e.g. a generator record living at
    // `at://did:plc:alice/app.bsky.feed.generator/foo` can declare
    // `did: "did:web:somefeedhost.example"`, and it's that second DID whose
    // "#bsky_fg" service endpoint actually needs to receive this request.
    // Proxying to the *publisher's* DID instead (as before) sends the
    // request to whatever service that account happens to run — usually
    // nothing that implements sendInteractions at all — which is exactly
    // what was producing the 501.
    //
    // getFeedGenerators (the same batch call already used to resolve
    // acceptsInteractions) surfaces the correct value as generatorView.did,
    // which callers now thread through as [generatorDid] — see
    // BskyFeedInfo.generatorDid and MainViewModel's feed-interaction cache.
    // When [generatorDid] is null (feed generator lookup never resolved, or
    // there isn't one — e.g. the chronological Following timeline), the
    // request just goes straight to the default AppView unproxied, same as
    // before.
    //
    // Bug fix (round 3 — "Couldn't send feedback: sendInteractions 501"):
    // the proxy target was right, but the request still went to
    // bsky.social. That's the *entryway*, not the account's PDS, and it
    // doesn't act on atproto-proxy headers — it hands the call to the
    // AppView, which doesn't implement sendInteractions (501). It's the
    // same reason DMs have to go through the real PDS (see ensureChatApi),
    // so this now goes through that same resolved-PDS client.
    suspend fun sendFeedInteraction(token: String, myDid: String, postUri: String, wantMore: Boolean, feedContext: String?, generatorDid: String?): Result<Unit> = runCatching {
        val event = if (wantMore) "app.bsky.feed.defs#requestMore" else "app.bsky.feed.defs#requestLess"
        val proxy = generatorDid?.takeIf { it.startsWith("did:") }?.let { "$it#bsky_fg" }
        if (myDid.isNotBlank()) ensureChatApi(myDid)
        val resp = chatApi.sendInteractions(
            "Bearer $token",
            proxy,
            BskySendInteractionsRequest(listOf(BskyInteraction(item = postUri, event = event, feedContext = feedContext)))
        )
        if (!resp.isSuccessful) error("sendInteractions ${resp.code()}")
    }

    // ── Item 3 (rework): does the currently-viewed feed even support this? ──
    // The AppView's own sendInteractions is proxied straight through to the
    // feed generator's own service via the atproto-proxy header above — it's
    // the generator's service, not the AppView, that has to actually
    // implement handling for it. Most don't; a feed generator has to
    // explicitly opt in by setting `acceptsInteractions: true` on its own
    // app.bsky.feed.generator record for that to be safe to try (otherwise
    // the proxied request typically comes back 501 from the generator's own
    // service, exactly the failure this was hitting). This looks up that
    // declaration for one specific feed via the same getFeedGenerators
    // batch endpoint getSavedFeeds already uses, so MainViewModel can gate
    // the "Show more/less like this" menu items on it per-feed instead of
    // just on "is this a feed generator at all".
    suspend fun getFeedGeneratorInfo(token: String, feedUri: String): Result<BskyFeedGeneratorView> = runCatching {
        val resp = api.getFeedGenerators("Bearer $token", listOf(feedUri))
        if (!resp.isSuccessful) error("getFeedGenerators ${resp.code()}")
        val body = resp.body() ?: error("getFeedGenerators: empty body")
        body.feeds.firstOrNull { it.uri == feedUri } ?: error("Feed generator not found: $feedUri")
    }

    /** Deletes one of the signed-in account's own posts. */
    suspend fun deletePost(token: String, did: String, postUri: String): Result<Unit> =
        deleteRecord(token, did, "app.bsky.feed.post", postUri.rkey()).onSuccess { goneHere(did, listOf(postUri)); forgetPostRecords(token, did, listOf(postUri)) }

    /** Posts of yours that were just deleted: nothing keeps them on your profile. */
    private fun goneHere(did: String, uris: List<String>) {
        com.mediaviewer.util.JustPosted.forget(uris)
        com.mediaviewer.util.FreshAnswer.forget(com.mediaviewer.util.FreshAnswer.author(did))
    }

    /** Marks your post as made in Stellar, with [tags] on it (see PostTags):
     *  one record under the post's own key, replacing the one there was. */
    suspend fun savePostRecord(token: String, did: String, postUri: String, tags: List<String>): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val list = tags.map { com.mediaviewer.util.PostTags.clean(it) }.filter { it.isNotEmpty() }.distinct().take(com.mediaviewer.util.PostTags.MAX_TAGS)
            val collection = com.mediaviewer.util.PostTags.COLLECTION
            val record = mutableMapOf<String, Any>("\$type" to collection, "post" to postUri, "createdAt" to com.mediaviewer.platform.nowIsoString())
            if (list.isNotEmpty()) record["tags"] = list
            val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, collection, postUri.rkey(), record, validate = false))
            if (!resp.isSuccessful) error("Post record ${resp.code()}: ${errorBodyText(resp).take(120)}")
        }
    }

    /** One of your own records; null when there's none. */
    suspend fun stellarRecord(token: String, did: String, collection: String, rkey: String): kotlinx.serialization.json.JsonObject? = withContext(ioDispatcher) {
        val resp = api.getRecord("Bearer $token", did, collection, rkey)
        // (The PDS says 400, RecordNotFound, for one that isn't there.)
        if (!resp.isSuccessful) { val say = errorBodyText(resp); if ("RecordNotFound" in say) null else error("${resp.code()}: ${say.take(120)}") }
        else resp.body()?.value?.toKx() as? kotlinx.serialization.json.JsonObject
    }

    /** Up to a hundred of anyone's records in [collection]: they're public. */
    suspend fun stellarRecords(did: String, collection: String): List<kotlinx.serialization.json.JsonObject> = withContext(ioDispatcher) {
        publicListRecords(did, collection, 100, null).body()?.records.orEmpty().mapNotNull { it.value?.toKx() as? kotlinx.serialization.json.JsonObject }
    }

    /** The tags on your post; empty when it has none, null if that couldn't
     *  be read (then they mustn't be written over). */
    suspend fun postTags(token: String, did: String, postUri: String): List<String>? = withContext(ioDispatcher) {
        runCatching {
            val resp = api.getRecord("Bearer $token", did, com.mediaviewer.util.PostTags.COLLECTION, postUri.rkey())
            // (The PDS says 400, RecordNotFound, for one that isn't there.)
            if (!resp.isSuccessful) return@runCatching if ("RecordNotFound" in errorBodyText(resp)) emptyList<String>() else null
            resp.body()?.value?.asJsonObject?.getAsJsonArray("tags")?.mapNotNull { t -> t.takeIf { it.isJsonPrimitive }?.asString }.orEmpty()
        }.getOrNull()
    }

    /** Stellar's records of posts that are gone go too. Looked up first: a
     *  post made elsewhere has none, and a delete counts as a write even
     *  when there's nothing. */
    private suspend fun forgetPostRecords(token: String, did: String, postUris: List<String>) {
        if (postUris.isEmpty()) return
        val gone = postUris.map { it.rkey() }.toSet()
        val collection = com.mediaviewer.util.PostTags.COLLECTION
        val there = if (gone.size == 1) {
            val resp = runCatching { api.getRecord("Bearer $token", did, collection, gone.first()) }.getOrNull()
            if (resp?.isSuccessful == true) gone.toList() else emptyList()
        } else ownRecords(did, collection, maxPages = 100).map { it.uri.rkey() }.filter { it in gone }
        for (batch in there.chunked(50)) runCatching {
            api.applyWrites("Bearer $token", BskyApplyWritesRequest(did, batch.map { mapOf("\$type" to "com.atproto.repo.applyWrites#delete", "collection" to collection, "rkey" to it) }))
        }
    }

    /** Deletes several of your posts with as few writes as it takes (up to
     *  50 in each); the links of the ones that went. */
    suspend fun deletePosts(token: String, did: String, postUris: List<String>): Result<List<String>> = withContext(ioDispatcher) {
        runCatching {
            val done = ArrayList<String>()
            for (batch in postUris.distinct().chunked(50)) {
                val resp = api.applyWrites("Bearer $token", BskyApplyWritesRequest(did, batch.map { uri ->
                    mapOf("\$type" to "com.atproto.repo.applyWrites#delete", "collection" to "app.bsky.feed.post", "rkey" to uri.rkey())
                }))
                if (!resp.isSuccessful) {
                    if (done.isEmpty()) error("${resp.code()}: ${errorBodyText(resp).take(140)}")
                    break
                }
                done += batch
            }
            forgetPostRecords(token, did, done)
            done
        }
    }

    suspend fun blockUser(token: String, did: String, targetDid: String): Result<String> =
        createRecord(token, did, "app.bsky.graph.block", mapOf(
            "\$type" to "app.bsky.graph.block",
            "subject" to targetDid,
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    // ── Reporting (Bluesky moderation) ──────────────────────────────────────

    /** Reports a post ([postUri]/[postCid]) to Bluesky's moderators. */
    suspend fun reportPost(token: String, postUri: String, postCid: String, reason: ReportReason, details: String): Result<Unit> =
        createReport(token, reason, details, kotlinx.serialization.json.buildJsonObject {
            put("\$type", kotlinx.serialization.json.JsonPrimitive("com.atproto.repo.strongRef"))
            put("uri", kotlinx.serialization.json.JsonPrimitive(postUri))
            put("cid", kotlinx.serialization.json.JsonPrimitive(postCid))
        })

    /** Reports an account to Bluesky's moderators. */
    suspend fun reportAccount(token: String, targetDid: String, reason: ReportReason, details: String): Result<Unit> =
        createReport(token, reason, details, kotlinx.serialization.json.buildJsonObject {
            put("\$type", kotlinx.serialization.json.JsonPrimitive("com.atproto.admin.defs#repoRef"))
            put("did", kotlinx.serialization.json.JsonPrimitive(targetDid))
        })

    private suspend fun createReport(
        token: String, reason: ReportReason, details: String, subject: kotlinx.serialization.json.JsonObject
    ): Result<Unit> = runCatching {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("reasonType", kotlinx.serialization.json.JsonPrimitive(reason.lexicon))
            if (details.isNotBlank()) put("reason", kotlinx.serialization.json.JsonPrimitive(details.trim().take(2000)))
            put("subject", subject)
        }
        val resp = api.createReport("Bearer $token", body)
        if (!resp.isSuccessful) error("Report failed (${resp.code()})")
    }

    suspend fun unblockUser(token: String, did: String, blockUri: String): Result<Unit> =
        deleteRecord(token, did, "app.bsky.graph.block", blockUri.rkey())

    // ── Quote repost (item 5) ────────────────────────────────────────────────

    suspend fun quoteRepost(
        token: String, did: String, text: String,
        quotedUri: String, quotedCid: String,
        emojiStore: com.mediaviewer.util.EmojiStore? = null
    ): Result<String> {
        val (richWords, richFacets) = richTextWithEmoji(text, emojiStore, did)
        val record = mutableMapOf<String, Any>(
            "\$type" to "app.bsky.feed.post",
            "text" to richWords,
            "embed" to mapOf(
                "\$type" to "app.bsky.embed.record",
                "record" to mapOf("uri" to quotedUri, "cid" to quotedCid)
            ),
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        )
        richFacets.takeIf { it.isNotEmpty() }?.let { record["facets"] = it }
        return createRecord(token, did, "app.bsky.feed.post", record)
    }

    /** Handles already looked up (handle → DID), for mentions. */
    private val mentionDids = com.mediaviewer.platform.ConcurrentHashMap<String, String>()

    /**
     * A post's text as it's saved, with every facet Bluesky draws:
     *  - Markdown links: "[words](https://…)" become just "words", linked
     *    (Bluesky shows them but has no way to write them).
     *  - @handle mentions, tappable to the account (handles that don't
     *    resolve to an account stay plain text).
     *  - #hashtags, and bare https:// links.
     * Offsets are UTF-8 bytes into the returned text.
     */
    suspend fun richText(raw: String): Pair<String, List<Map<String, Any>>> {
        fun facet(byteStart: Int, byteEnd: Int, feature: Map<String, Any>) = mapOf(
            "index" to mapOf("byteStart" to byteStart, "byteEnd" to byteEnd),
            "features" to listOf(feature)
        )
        // 1. Markdown links out, remembering where their words land.
        val md = Regex("\\[([^\\]\\n]{1,300})\\]\\((https?://[^\\s)]+)\\)")
        val out = StringBuilder()
        val linked = ArrayList<Triple<Int, Int, String>>() // char start, char end, url (in the new text)
        var at = 0
        for (m in md.findAll(raw)) {
            out.append(raw, at, m.range.first)
            val start = out.length
            out.append(m.groupValues[1])
            linked += Triple(start, out.length, m.groupValues[2])
            at = m.range.last + 1
        }
        out.append(raw.substring(at))
        val text = out.toString()
        fun bytes(charIndex: Int) = text.substring(0, charIndex).encodeToByteArray().size
        val facets = ArrayList<Map<String, Any>>()
        val taken = ArrayList<IntRange>()
        fun free(r: IntRange) = taken.none { it.first <= r.last && r.first <= it.last }
        for ((a, b, url) in linked) {
            facets += facet(bytes(a), bytes(b), mapOf("\$type" to "app.bsky.richtext.facet#link", "uri" to url))
            taken += a until b
        }
        // 2. Bare links.
        for (m in Regex("https?://[^\\s]+").findAll(text)) {
            val url = m.value.trimEnd('.', ',', ')', '!', '?', ';', ':', '"', '\'')
            val r = m.range.first until m.range.first + url.length
            if (url.length <= 8 || !free(r)) continue
            facets += facet(bytes(r.first), bytes(r.last + 1), mapOf("\$type" to "app.bsky.richtext.facet#link", "uri" to url))
            taken += r
        }
        // 3. Mentions.
        for (m in Regex("(?<=^|[\\s(\\[\"'])@([a-zA-Z0-9][a-zA-Z0-9.-]*\\.[a-zA-Z][a-zA-Z0-9-]*)").findAll(text)) {
            val handle = m.groupValues[1].trimEnd('.', '-').lowercase()
            val r = m.range.first until m.range.first + 1 + handle.length
            if (!free(r)) continue
            val did = mentionDids[handle] ?: runCatching { resolveHandleToDid(handle) }.getOrNull()?.also { mentionDids[handle] = it } ?: continue
            facets += facet(bytes(r.first), bytes(r.last + 1), mapOf("\$type" to "app.bsky.richtext.facet#mention", "did" to did))
            taken += r
        }
        // 4. Hashtags.
        for (m in Regex("(?<=^|[\\s])#([a-zA-Z0-9_]+)").findAll(text)) {
            if (!free(m.range)) continue
            facets += facet(bytes(m.range.first), bytes(m.range.last + 1), mapOf("\$type" to "app.bsky.richtext.facet#tag", "tag" to m.groupValues[1]))
        }
        return text to facets.sortedBy { ((it["index"] as Map<*, *>)["byteStart"] as Int) }
    }

    /**
     * A post/comment's text as it's saved, with custom emoji as well as
     * Bluesky's own facets — the same mechanism DMs use, applied to posts:
     * [richText] runs first (links, mentions, tags — emoji token chars
     * pass through its patterns untouched), then
     * [EmojiCloud.prepareMessage] swaps each token for the invisible
     * marker with a facet over it. The swap is byte-size-preserving (a
     * BMP private-use char and U+2060 are both 3 UTF-8 bytes), so the
     * link/mention/tag facets' offsets stay valid, and the emoji facets
     * land on the final text. With no store the text goes through
     * [richText] alone, with any stray marker stripped first so one can
     * never be posted bare.
     */
    suspend fun richTextWithEmoji(raw: String, store: com.mediaviewer.util.EmojiStore?, did: String): Pair<String, List<Map<String, Any>>> {
        if (store == null) return richText(raw.replace("\u2060", ""))
        val (words, facets) = richText(raw)
        val prepared = com.mediaviewer.util.EmojiCloud.prepareMessage(store, did, words, invisible = true)
        // (An emoji that couldn't be uploaded goes as its ":alias:", longer
        // than the one character it was: the links, mentions and tags after
        // it move along with it.)
        val moved = if (prepared.edits.isEmpty()) facets else facets.map { f ->
            val idx = f["index"] as Map<*, *>
            f + ("index" to mapOf("byteStart" to prepared.shift(idx["byteStart"] as Int), "byteEnd" to prepared.shift(idx["byteEnd"] as Int)))
        }
        val all = (moved + prepared.facets).sortedBy { ((it["index"] as Map<*, *>)["byteStart"] as Int) }
        return prepared.text to all
    }

    /** Byte-offset link facets for every http(s) URL in [text], so links
     *  (e.g. a shared profile's bsky.app address) are tappable in Bluesky. */
    private fun buildLinkFacets(text: String): List<Map<String, Any>> {
        val regex = Regex("https?://[^\\s]+")
        return regex.findAll(text).map { m ->
            val url = m.value.trimEnd('.', ',', ')', '!', '?')
            val start = m.range.first
            val byteStart = text.substring(0, start).encodeToByteArray().size
            val byteEnd = byteStart + url.encodeToByteArray().size
            mapOf(
                "index" to mapOf("byteStart" to byteStart, "byteEnd" to byteEnd),
                "features" to listOf(mapOf("\$type" to "app.bsky.richtext.facet#link", "uri" to url))
            )
        }.toList()
    }

    /** Builds byte-offset facets so #hashtags render as tappable tags (item 5). */
    private fun buildHashtagFacets(text: String): List<Map<String, Any>> {
        val regex = Regex("(?<=^|[\\s])#([a-zA-Z0-9_]+)")
        return regex.findAll(text).map { m ->
            val tag = m.groupValues[1]
            val byteStart = text.substring(0, m.range.first).encodeToByteArray().size
            val byteEnd   = text.substring(0, m.range.last + 1).encodeToByteArray().size
            mapOf(
                "index" to mapOf("byteStart" to byteStart, "byteEnd" to byteEnd),
                "features" to listOf(mapOf("\$type" to "app.bsky.richtext.facet#tag", "tag" to tag))
            )
        }.toList()
    }

    // ── DMs / chat (item 6, item 7) ──────────────────────────────────────────

    /** One page of accounts the given user follows — used by the Hub's
     *  one-time follower scan (see MainViewModel.startFollowerScan) to walk
     *  a potentially thousands-strong follow list a page at a time instead
     *  of loading it all into memory up front. */
    suspend fun getFollowsPage(token: String, did: String, cursor: String?): Result<Pair<List<String>, String?>> = runCatching {
        val resp = retryOnce { api.getFollows("Bearer $token", did, 100, cursor) }
        if (!resp.isSuccessful) throw com.mediaviewer.platform.IOException("getFollows failed: ${resp.code()}")
        val body = resp.body() ?: throw com.mediaviewer.platform.IOException("getFollows: empty body")
        body.follows.map { it.did } to body.cursor
    }

    /** Bug fix: retries a single paginated page once before giving up on it —
     *  used by fetchAllFollows/fetchAllFollowers below so one transient
     *  network hiccup on, say, page 6 of 12 doesn't have to take down the
     *  whole fetch. */
    private suspend fun <T> retryOnce(block: suspend () -> T): T =
        runCatching { block() }.getOrElse { block() }

    /** All accounts that follow us AND we follow back — the set Bluesky allows DMs with by default.
     *  Bug fix: a single failed page used to throw and discard the entire
     *  accumulated list (even if e.g. 5 of 6 pages had already succeeded),
     *  which is what caused the Send Post popup and the Hub's Friends
     *  section to intermittently show only people with an existing DM
     *  thread instead of every mutual — one bad page on a paginated fetch
     *  silently fell back to a much smaller, convo-only list for the rest of
     *  that session (this only runs once per launch). Both loops now retry a
     *  failed page once, and if it still fails, stop and return whatever was
     *  already gathered instead of throwing away the whole result. */
    suspend fun getMutuals(token: String, myDid: String): Result<List<AuthorInfo>> = runCatching {
        suspend fun fetchAllFollows(): Map<String, BskyProfileBasic> {
            val out = LinkedHashMap<String, BskyProfileBasic>()
            var cursor: String? = null
            do {
                val resp = runCatching { retryOnce { api.getFollows("Bearer $token", myDid, 100, cursor) } }.getOrNull()
                // A failed page is a failure (it used to just stop, so an
                // expired sign-in at launch gave "no mutuals" as a success
                // and the Hub's Mutuals row vanished until a restart).
                if (resp == null || !resp.isSuccessful) error("Follows ${resp?.code() ?: "failed"}")
                val body = resp.body() ?: break
                body.follows.forEach { out[it.did] = it }
                cursor = body.cursor
            } while (!cursor.isNullOrBlank())
            return out
        }
        suspend fun fetchAllFollowers(): Set<String> {
            val out = HashSet<String>()
            var cursor: String? = null
            do {
                val resp = runCatching { retryOnce { api.getFollowers("Bearer $token", myDid, 100, cursor) } }.getOrNull()
                if (resp == null || !resp.isSuccessful) error("Followers ${resp?.code() ?: "failed"}")
                val body = resp.body() ?: break
                body.followers.forEach { out.add(it.did) }
                cursor = body.cursor
            } while (!cursor.isNullOrBlank())
            return out
        }
        // Each followed account comes with the viewer state, whose
        // "followedBy" says whether they follow back — so the follows alone
        // give the mutuals. (Paging through every follower as well doubled
        // the requests and, for big accounts, took most of the time.) Only
        // when the server leaves the viewer state out are the followers read.
        val follows = fetchAllFollows()
        val hasViewer = follows.values.any { it.viewer != null }
        val followerDids: Set<String>? = if (hasViewer) null else fetchAllFollowers()
        // Item 12 bugfix: never surface the current user's own account as a DM
        // recipient (can happen via odd follow-graph edge cases like a stale
        // self-follow record).
        follows.values.filter {
            it.did != myDid && (if (followerDids != null) it.did in followerDids else it.viewer?.followedBy != null)
        }.map {
            AuthorInfo(
                did = it.did, handle = it.handle,
                displayName = it.displayName?.takeIf { n -> n.isNotBlank() } ?: it.handle,
                avatarUrl = it.avatar
            )
        }
    }

    /** Every account the current user is currently blocking. Neither DMs nor the
     *  From Friends feed should ever surface a blocked account. */
    /** Settings → Data and Privacy → Blocked Accounts: every account the
     *  signed-in user is blocking, most recently blocked first (the order
     *  app.bsky.graph.getBlocks returns them in), with each block record's
     *  URI so it can be undone. Also refreshes [BlockedAccounts]. */
    suspend fun getBlockedAccounts(token: String): Result<List<BlockedAccount>> = runCatching {
        val out = LinkedHashMap<String, BlockedAccount>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = api.getBlocks("Bearer $token", 100, cursor)
            if (!resp.isSuccessful) error("getBlocks ${resp.code()}: ${resp.message()}")
            val body = resp.body() ?: break
            body.blocks.forEach { p ->
                if (!out.containsKey(p.did)) out[p.did] = BlockedAccount(
                    author = AuthorInfo(
                        did = p.did, handle = p.handle,
                        displayName = p.displayName?.takeIf { it.isNotBlank() } ?: p.handle,
                        avatarUrl = p.avatar
                    ),
                    blockUri = p.viewer?.blocking.orEmpty()
                )
            }
            cursor = body.cursor
            pages++
        } while (!cursor.isNullOrBlank() && pages < 100)
        com.mediaviewer.util.BlockedAccounts.setBlocking(out.values.associate { it.author.did to it.blockUri })
        out.values.toList()
    }

    suspend fun getBlockedDids(token: String): Result<Set<String>> = runCatching {
        val out = HashSet<String>()
        var cursor: String? = null
        do {
            val resp = api.getBlocks("Bearer $token", 100, cursor)
            if (!resp.isSuccessful) error("getBlocks ${resp.code()}: ${resp.message()}")
            val body = resp.body() ?: break
            body.blocks.forEach { out.add(it.did) }
            cursor = body.cursor
        } while (!cursor.isNullOrBlank())
        out
    }

    /** Full DM recipient list: every mutual (the set Bluesky allows DMs with by
     *  default) merged with existing conversations for sort/preview info. Falls
     *  back gracefully — if the chat service call fails, mutuals still populate
     *  the picker; if mutuals fail, existing convos still populate it. Blocked
     *  accounts are excluded even if an old conversation with them still exists. */
    suspend fun loadDmRecipients(token: String, myDid: String): Result<List<DmConversation>> = runCatching {
        val (convosResult, mutualsResult, blockedDids) = coroutineScope {
            val c = async { listConvos(token, myDid) }
            val m = async { getMutuals(token, myDid) }
            val b = async { getBlockedDids(token).getOrDefault(emptySet()) }
            Triple(c.await(), m.await(), b.await())
        }

        // Mutuals failing is a failure too: the list would otherwise be
        // saved and shown without any mutuals.
        if (mutualsResult.isFailure) {
            throw mutualsResult.exceptionOrNull() ?: Exception("Failed to load mutuals")
        }

        val mutuals = mutualsResult.getOrDefault(emptyList())
        val mutualDids = mutuals.mapTo(HashSet()) { it.did }
        val convos = convosResult.getOrDefault(emptyList()).filter { it.member.did !in blockedDids }
        val byDid = LinkedHashMap<String, DmConversation>()
        // (isMutual: the Hub's Mutuals row shows only these — a chat with
        // someone you don't both follow isn't a mutual.)
        convos.forEach { byDid[it.member.did] = if (!it.isGroup && it.member.did in mutualDids) it.copy(isMutual = true) else it }

        mutuals.forEach { mutual ->
            if (mutual.did !in blockedDids && !byDid.containsKey(mutual.did)) {
                // Mutual we can message but haven't started a conversation with yet —
                // convoId is resolved lazily (fetch-or-create) at send time.
                byDid[mutual.did] = DmConversation(convoId = "", member = mutual, lastSentByUsAt = "", lastActivityAt = "", isMutual = true)
            }
        }

        byDid.values.sortedByDescending { it.lastActivityAt.ifBlank { it.lastSentByUsAt } }
    }

    /** Existing conversations only, sorted by most recent interaction —
     *  whichever of us sent the last message, not just ones we sent
     *  (falling back to lastSentByUsAt only if lastActivityAt is somehow
     *  unavailable). Used by [loadDmRecipients] and to know which convos
     *  actually have history for the "From Friends" scan.
     *  Bug fix: this used to sort by "most recent message WE sent" first,
     *  falling back to overall activity only for convos we'd never sent
     *  anything in — which biased the order toward people you message a lot
     *  rather than genuine recency, and wasn't what "most recent
     *  interaction" should mean. */
    suspend fun listConvos(token: String, myDid: String, maxPages: Int = 3): Result<List<DmConversation>> = runCatching {
        // Speed fix: this used to also fetch 30 messages of history for
        // every single conversation (to find "the last one WE sent") — one
        // extra request per chat, every time the list loaded, which is what
        // made the DM list so slow to refresh. The list is sorted by latest
        // activity, which the convo list itself already carries. Up to 3
        // pages (150 chats).
        val all = mutableListOf<BskyConvoView>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = viaChat(token, myDid, "chat.bsky.convo.listConvos") { a, auth -> a.listConvos(auth, 50, cursor) }
            val body = resp.body() ?: error("ListConvos ${resp.code()}: ${errorBodyText(resp)}")
            all += body.convos
            cursor = body.cursor
            pages++
        } while (!cursor.isNullOrBlank() && pages < maxPages)
        all.map { conversationFor(it, myDid) }
            .sortedByDescending { it.lastActivityAt.ifBlank { it.lastSentByUsAt } }
    }

    /** A 1:1 chat as a [DmConversation]. */
    private fun directConversation(convo: BskyConvoView, myDid: String): DmConversation {
        val other = convo.members.firstOrNull { it.did != myDid }
        if (other != null) com.mediaviewer.util.BlockedAccounts.noteViewer(other.did, other.viewer)
        val author = AuthorInfo(
            did = other?.did ?: convo.id,
            handle = other?.handle ?: "unknown",
            displayName = other?.displayName?.takeIf { it.isNotBlank() } ?: other?.handle ?: "Unknown",
            avatarUrl = other?.avatar
        )
        val last = convo.lastMessage
        val mine = last?.sender?.did == myDid
        return DmConversation(
            convoId = convo.id,
            member = author,
            lastSentByUsAt = if (mine) last?.sentAt.orEmpty() else "",
            lastActivityAt = latestActivityAt(convo),
            lastMessageText = lastActivityText(convo, myDid) { did -> if (did == author.did) author.displayName.substringBefore(' ') else null },
            unreadCount = convo.unreadCount
        )
    }

    /** The newest of the last message and the last reaction. */
    private fun latestActivityAt(convo: BskyConvoView): String {
        val msgAt = convo.lastMessage?.sentAt.orEmpty()
        val reactAt = runCatching {
            convo.lastReaction?.asJsonObject?.getAsJsonObject("reaction")?.get("createdAt")?.asString
        }.getOrNull().orEmpty()
        return if (reactAt > msgAt) reactAt else msgAt
    }

    /** "You: see you then", "Sam reacted ❤️ to a message", … */
    private fun lastActivityText(convo: BskyConvoView, myDid: String, firstNameOf: (String) -> String?): String {
        val last = convo.lastMessage
        val reaction = runCatching { convo.lastReaction?.asJsonObject?.getAsJsonObject("reaction") }.getOrNull()
        val reactAt = runCatching { reaction?.get("createdAt")?.asString }.getOrNull().orEmpty()
        if (reaction != null && reactAt > last?.sentAt.orEmpty()) {
            val emoji = runCatching { reaction.get("value")!!.asString }.getOrNull().orEmpty()
            val by = runCatching { reaction.getAsJsonObject("sender")!!.get("did")!!.asString }.getOrNull()
            val who = if (by == myDid) "You" else by?.let(firstNameOf) ?: "Someone"
            return "$who reacted $emoji to a message"
        }
        return when {
            last == null -> ""
            last.isSystem -> "Group updated"
            last.type?.endsWith("#deletedMessageView") == true -> "Message deleted"
            last.readableText.isNotBlank() -> {
                val by = last.sender?.did
                val who = if (by == myDid) "You" else if (convo.isGroup) by?.let(firstNameOf) else null
                if (who != null) "$who: ${last.readableText}" else last.readableText
            }
            last.embed != null -> if (last.sender?.did == myDid) "You shared a post" else "Shared a post"
            else -> ""
        }
    }

    /** A Bluesky group chat as a [DmConversation]: its name stands in for a
     *  person's name, its members (minus you) for their avatar. */
    private fun groupConversation(convo: BskyConvoView, myDid: String): DmConversation {
        val others = convo.members.filter { it.did != myDid }.map { it.toAuthorInfo() }
        val name = convo.groupName.ifBlank {
            others.take(3).joinToString(", ") { it.displayName }.ifBlank { "Group chat" }
        }
        val last = convo.lastMessage
        val lastText = lastActivityText(convo, myDid) { did -> others.firstOrNull { it.did == did }?.displayName?.substringBefore(' ') }
        return DmConversation(
            convoId = convo.id,
            member = AuthorInfo(did = convo.id, handle = "", displayName = name, avatarUrl = others.firstOrNull()?.avatarUrl),
            lastSentByUsAt = if (last?.sender?.did == myDid) last?.sentAt.orEmpty() else "",
            lastActivityAt = latestActivityAt(convo),
            isGroup = true,
            groupMembers = others,
            memberCount = convo.groupMemberCount,
            lastMessageText = lastText,
            unreadCount = convo.unreadCount
        )
    }

    private fun BskyConvoMember.toAuthorInfo() = AuthorInfo(
        did = did, handle = handle,
        displayName = displayName?.takeIf { it.isNotBlank() } ?: handle,
        avatarUrl = avatar
    )

    /** Every member of a group chat (paged), you included. */
    suspend fun getConvoMembers(token: String, myDid: String, convoId: String): Result<List<AuthorInfo>> = runCatching {
        ensureChatApi(myDid)
        val out = mutableListOf<AuthorInfo>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = viaChat(token, myDid, "chat.bsky.convo.getConvoMembers") { a, auth -> a.getConvoMembers(auth, convoId, 100, cursor) }
            val body = resp.body() ?: error("GetConvoMembers ${resp.code()}: ${errorBodyText(resp)}")
            out += body.members.map { it.toAuthorInfo() }
            cursor = body.cursor
            pages++
        } while (!cursor.isNullOrBlank() && pages < 10)
        out.distinctBy { it.did }
    }

    /** Real-time-ish DM sync (see MainViewModel's DM polling
     *  loop): chat.bsky.convo.getLog is a delta/cursor endpoint — it returns
     *  only what changed across ALL of the user's conversations since the
     *  given cursor, so a short poll loop against this is cheap (one small
     *  request) instead of re-fetching every conversation's full message
     *  list on a timer. There's no public chat firehose/WebSocket the way
     *  there is for repo commits (Jetstream), so polling this delta endpoint
     *  is the standard approach for "real-time" DMs in an unofficial client —
     *  see the architecture note's §2 Catch-Up/Delta Fetching. Passing
     *  cursor = null returns recent history rather than everything, which is
     *  fine for the poll loop's first call (it just seeds the cursor). */
    suspend fun getConvoLog(token: String, myDid: String, cursor: String? = null)
        : Result<Pair<List<BskyConvoLogEntry>, String?>> = runCatching {
        val resp = viaChat(token, myDid, "chat.bsky.convo.getLog") { a, auth -> a.getConvoLog(auth, cursor) }
        val body = resp.body() ?: error("GetConvoLog ${resp.code()}: ${errorBodyText(resp)}")
        Pair(body.logs, body.cursor)
    }

    suspend fun getOrCreateConvo(token: String, myDid: String, memberDids: List<String>): Result<String> = runCatching {
        ensureChatApi(myDid)
        val resp = chatApi.getConvoForMembers("Bearer $token", memberDids)
        resp.body()?.convo?.id ?: error("GetConvo ${resp.code()}: ${errorBodyText(resp)}")
    }

    /** Full linear message history for one conversation — powers the DMs inbox
     *  thread view. Bluesky returns messages newest-first; reversed here so
     *  callers get them in normal reading order (oldest at index 0). */
    suspend fun getConvoMessages(token: String, myDid: String, convoId: String, cursor: String? = null, limit: Int = 40)
        : Result<Pair<List<BskyMessageView>, String?>> = runCatching {
        ensureChatApi(myDid)
        val resp = viaChat(token, myDid, "chat.bsky.convo.getMessages") { a, auth -> a.getMessages(auth, convoId, limit, cursor) }
        val body = resp.body() ?: error("GetMessages ${resp.code()}: ${errorBodyText(resp)}")
        body.relatedProfiles?.forEach { p -> chatProfiles[p.did] = p.toAuthorInfo() }
        Pair(body.messages.reversed(), body.cursor)
    }

    /** Names/avatars of everyone seen in any chat's messages so far (from
     *  getMessages' relatedProfiles) — how group chats know who sent what. */
    val chatProfiles: MutableMap<String, AuthorInfo> = com.mediaviewer.platform.ConcurrentHashMap()

    /** Sends [text], optionally with an embedded post (for sharing media via DM). */
    suspend fun sendMessage(
        token: String, myDid: String, convoId: String, text: String,
        embedPostUri: String? = null, embedPostCid: String? = null,
        /** Reply to this message (Bluesky's own DM replies). */
        replyToMessageId: String? = null,
        /** More facets (Stellar's custom emoji). If the chat service won't
         *  take them, [fallbackText] is sent without them instead. */
        extraFacets: List<Map<String, Any>> = emptyList(),
        /** The message with each custom emoji as ":name:" text. */
        fallbackText: String = text
    ): Result<Unit> = runCatching {
        ensureChatApi(myDid)
        if (extraFacets.isNotEmpty()) {
            val first = postMessage(token, convoId, text, embedPostUri, embedPostCid, replyToMessageId, extraFacets)
            if (first.isSuccess) return@runCatching
            val msg = first.exceptionOrNull()?.message.orEmpty()
            // Only a refusal of the message itself is retried without them.
            if (!msg.contains("400") && !msg.contains("Invalid", ignoreCase = true)) throw first.exceptionOrNull()!!
            postMessage(token, convoId, fallbackText, embedPostUri, embedPostCid, replyToMessageId, emptyList()).getOrThrow()
            return@runCatching
        }
        postMessage(token, convoId, text, embedPostUri, embedPostCid, replyToMessageId, emptyList()).getOrThrow()
    }

    private suspend fun postMessage(
        token: String, convoId: String, text: String,
        embedPostUri: String?, embedPostCid: String?, replyToMessageId: String?,
        extraFacets: List<Map<String, Any>>
    ): Result<Unit> = runCatching {
        val facets = (buildHashtagFacets(text) + buildLinkFacets(text) + extraFacets).takeIf { it.isNotEmpty() }
        val embed  = if (embedPostUri != null && embedPostCid != null) mapOf(
            "\$type" to "app.bsky.embed.record",
            "record" to mapOf("uri" to embedPostUri, "cid" to embedPostCid)
        ) else null
        val replyTo = replyToMessageId?.takeIf { it.isNotBlank() }?.let { mapOf("messageId" to it) }
        val resp = chatApi.sendMessage("Bearer $token", BskySendMessageRequest(convoId, BskySendMessageInput(text, facets, embed, replyTo)))
        if (!resp.isSuccessful) error("SendMessage ${resp.code()}: ${errorBodyText(resp)}")
    }

    /** Adds ([add]) or removes an emoji reaction on a DM; returns the
     *  message as the server now has it. */
    suspend fun setMessageReaction(
        token: String, myDid: String, convoId: String, messageId: String, emoji: String, add: Boolean
    ): Result<BskyMessageView?> = runCatching {
        ensureChatApi(myDid)
        val req = BskyReactionRequest(convoId, messageId, emoji)
        val resp = if (add) chatApi.addReaction("Bearer $token", req) else chatApi.removeReaction("Bearer $token", req)
        if (!resp.isSuccessful) error("${if (add) "AddReaction" else "RemoveReaction"} ${resp.code()}: ${errorBodyText(resp)}")
        resp.body()?.message
    }

    /** One call to the account's own PDS (passed on to [proxy] when set):
     *  its status and body text. Goes to the account's real PDS, like chat,
     *  since only that server can hand a request on in its name. */
    suspend fun pdsCall(
        token: String, myDid: String, method: String, nsid: String, proxy: String?,
        query: List<Pair<String, Any?>> = emptyList(), jsonText: String? = null
    ): Pair<Int, String> = withContext(ioDispatcher) {
        ensureChatApi(myDid)
        val resp = chatApi.xrpcVia("Bearer $token", method, nsid, proxy, query, jsonText)
        val text = if (resp.isSuccessful) resp.body()?.string().orEmpty() else errorBodyText(resp)
        resp.code() to text
    }

    /** [pdsCall] for a file: raw [bytes] posted to [nsid] through the PDS
     *  (on to [proxy] when given). */
    suspend fun pdsUpload(
        token: String, myDid: String, nsid: String, proxy: String?,
        query: List<Pair<String, Any?>>, mimeType: String, bytes: ByteArray
    ): Pair<Int, String> = pdsUpload(token, myDid, nsid, proxy, query, mimeType, bytes.toRequestBody(mimeType.toMediaType()))

    /** [pdsUpload] with a ready [body] (a video, streamed from disk). */
    suspend fun pdsUpload(
        token: String, myDid: String, nsid: String, proxy: String?,
        query: List<Pair<String, Any?>>, mimeType: String, body: com.mediaviewer.network.RequestBody
    ): Pair<Int, String> = withContext(ioDispatcher) {
        ensureChatApi(myDid)
        val resp = chatApi.xrpcRawVia("Bearer $token", nsid, proxy, query, mimeType, body)
        val text = if (resp.isSuccessful) resp.body()?.string().orEmpty() else errorBodyText(resp)
        resp.code() to text
    }

    /** A picture made ready to upload (as for posts: at most 2 MB and
     *  4000 px), with its size in pixels. */
    fun preparePicture(context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri): Triple<ByteArray, String, Pair<Int, Int>> {
        val (bytes, mime) = prepareImageForUpload(context, uri)
        return Triple(bytes, mime, MediaBridge.imageSize(bytes))
    }

    private fun errorBodyText(resp: com.mediaviewer.network.Response<*>): String =
        runCatching { resp.errorBody()?.string() }.getOrNull()?.takeIf { it.isNotBlank() } ?: resp.message()

    /** Scans recent history in each convo for posts friends have shared with us,
     *  then hydrates the underlying posts — powers the "From Friends" feed.
     *  Paginates back through each convo's history (not just the newest page)
     *  since a shared post could be from a while ago. */
    // Bug fix/item 12 follow-up: `includeSelfSent` lets the DM-thread "shared
    // posts" feed include posts *I* shared too, not just ones the other
    // person shared with me — the "From Friends" feed (default false) still
    // only wants what friends shared with you, unchanged.
    suspend fun getFriendsSharedPosts(token: String, myDid: String, convos: List<DmConversation>, includeSelfSent: Boolean = false, selfAuthor: AuthorInfo? = null, maxChatsAtOnce: Int = Int.MAX_VALUE): Result<List<MediaItem>> = runCatching {
        // (A background warmup reads a few chats at a time rather than every
        // chat's pages at once, so it never floods the network, or the web's
        // one thread, while someone is using the app.)
        val gate = if (maxChatsAtOnce < Int.MAX_VALUE) Semaphore(maxChatsAtOnce) else null
        ensureChatApi(myDid)
        // Never surface posts shared by an account the user has blocked.
        val blockedDids = getBlockedDids(token).getOrDefault(emptySet())
        val convos = convos.filter { it.member.did !in blockedDids }
        val raw = com.mediaviewer.platform.synchronizedMutableList<SharedInChat>()
        coroutineScope {
            convos.map { convo ->
                async {
                    gate?.acquire()
                    try {
                        // Cap at 10 pages (~500 messages) per convo so this can't run forever
                        // on a very long-lived conversation, while still reaching well back
                        // in time for posts shared a while ago.
                        raw += sharedInChat(token, myDid, convo, pages = 10, includeSelfSent = includeSelfSent, selfAuthor = selfAuthor).shared
                    } finally { gate?.release() }
                }
            }.awaitAll()
        }
        if (raw.isEmpty()) return@runCatching emptyList()
        sharedPosts(token, raw.sortedByDescending { it.sentAt })
    }

    /** A post somebody sent in a chat. */
    @kotlinx.serialization.Serializable
    data class SharedInChat(val uri: String = "", val text: String = "", val sentAt: String = "", val author: AuthorInfo = AuthorInfo(), val convoId: String = "")
    /** [cursor]: where the messages before these are; [ok]: it could all be read. */
    class ChatRead(val shared: List<SharedInChat>, val cursor: String?, val ok: Boolean)

    /** The posts sent in [convo], newest first: [pages] of 50 messages from
     *  [cursor] on, and none from before [since]. */
    suspend fun sharedInChat(
        token: String, myDid: String, convo: DmConversation, pages: Int, cursor: String? = null, since: String = "",
        includeSelfSent: Boolean = false, selfAuthor: AuthorInfo? = null
    ): ChatRead {
        val out = ArrayList<SharedInChat>()
        var next = cursor
        repeat(pages) {
            val body = runCatching { viaChat(token, myDid, "chat.bsky.convo.getMessages") { a, auth -> a.getMessages(auth, convo.convoId, 50, next) } }
                .getOrNull()?.takeIf { it.isSuccessful }?.body() ?: return ChatRead(out, next, ok = false)
            val related = body.relatedProfiles.orEmpty().associateBy { it.did }
            body.messages.forEach { msg ->
                val senderDid = msg.sender?.did
                if (senderDid == null || (senderDid == myDid && !includeSelfSent)) return@forEach
                val recordObj = msg.embed?.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonObject("record")
                val uri = recordObj?.get("uri")?.takeIf { it.isJsonPrimitive }?.asString
                val cid = recordObj?.get("cid")?.takeIf { it.isJsonPrimitive }?.asString
                if (uri == null || cid == null) return@forEach
                // "Sent by" names whoever actually sent the
                // message: the other person, or you (item 15 —
                // it used to always name the other person).
                val sender = if (senderDid == myDid) {
                    selfAuthor ?: AuthorInfo(did = myDid, handle = myDid, displayName = "You", avatarUrl = null)
                } else if (convo.isGroup) {
                    // Group chats: whoever in the group sent it.
                    related[senderDid]?.toAuthorInfo()
                        ?: convo.groupMembers.firstOrNull { it.did == senderDid }
                        ?: AuthorInfo(did = senderDid, handle = senderDid, displayName = convo.member.displayName, avatarUrl = null)
                } else convo.member
                out += SharedInChat(uri, msg.text, msg.sentAt, sender, convo.convoId)
            }
            next = body.cursor?.takeIf { c -> c.isNotBlank() && (since.isEmpty() || body.messages.none { it.sentAt.isNotEmpty() && it.sentAt <= since }) }
                ?: return ChatRead(out, null, ok = true)
        }
        return ChatRead(out, next, ok = true)
    }

    /** The posts themselves, as many at once as can be asked for. */
    suspend fun sharedPosts(token: String, shared: List<SharedInChat>): List<MediaItem> {
        val hydrated = coroutineScope {
            shared.map { it.uri }.distinct().chunked(25).map { batch ->
                async { runCatching { api.getPosts("Bearer $token", batch) }.getOrNull()?.takeIf { it.isSuccessful }?.body()?.posts.orEmpty() }
            }.awaitAll().flatten().associateBy { it.uri }
        }
        return shared.flatMap { r ->
            val post = hydrated[r.uri] ?: return@flatMap emptyList<MediaItem>()
            parseFeedItemSafe(BskyFeedItem(post = post)).map {
                // A shared quote post parses as "<quoter> reposted: …"; here
                // it was SENT by a friend, so it's a shared post like any
                // other ("Sent by …", with their message on the grid tile).
                it.copy(sentByAuthor = r.author, sentByMessage = r.text, sentByConvoId = r.convoId, sentByIsRepost = false)
            }
        }
    }

    suspend fun replyToPost(
        token: String, did: String,
        rootUri: String, rootCid: String,
        parentUri: String, parentCid: String,
        text: String,
        emojiStore: com.mediaviewer.util.EmojiStore? = null,
        gif: GifLink? = null
    ): Result<String> {
        // @mentions, links and #tags become real ones, as in a post —
        // plus custom emoji, when the comment was typed with the menu.
        val (words, facets) = richTextWithEmoji(text, emojiStore, did)
        val record = linkedMapOf<String, Any>(
            "\$type" to "app.bsky.feed.post",
            "text" to words,
            "reply" to mapOf(
                "root"   to mapOf("uri" to rootUri,   "cid" to rootCid),
                "parent" to mapOf("uri" to parentUri, "cid" to parentCid)
            ),
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        )
        if (facets.isNotEmpty()) record["facets"] = facets
        // A GIF goes as Bluesky's own GIF picker sends one: a link card to
        // the GIF (its size in the link), its title as the alt text.
        if (gif != null) record["embed"] = mapOf(
            "\$type" to "app.bsky.embed.external",
            "external" to mapOf(
                "uri" to gif.uri,
                "title" to gif.title,
                "description" to if (gif.title.isNotBlank()) "Alt: ${gif.title}" else ""
            )
        )
        return createRecord(token, did, "app.bsky.feed.post", record)
    }

    /** A GIF from the picker, for [replyToPost]. */
    class GifLink(val uri: String, val title: String)

    /**
     * A comment with pictures, a video or a GIF attached. The media goes
     * through exactly what posting uses: pictures are sized/compressed by
     * [uploadImageBlobs] (≤4, an images embed with aspect ratios); a video
     * through [uploadVideo] (re-encoded if too big, metadata scrubbed,
     * Bluesky's video service). An animated GIF goes up as a looping video
     * (see [uploadVideo]); a GIF with a single frame is just a picture.
     */
    suspend fun replyToPostWithMedia(
        token: String, did: String, context: PlatformContext,
        rootUri: String, rootCid: String,
        parentUri: String, parentCid: String,
        text: String, media: List<PlatformUri>,
        /** Content warnings on the media — the same self-labels a post gets. */
        selfLabels: List<String> = emptyList(),
        emojiStore: com.mediaviewer.util.EmojiStore? = null
    ): Result<String> = withContext(ioDispatcher) {
        runCatching {
            // A video, or an animated GIF (which goes up as a looping video,
            // never as a still picture), is posted on its own.
            val motion = media.firstOrNull { isMotionMedia(context, it) }
            val embed: Map<String, Any>? = when {
                motion != null -> {
                    val uploaded = try { uploadVideo(token, did, context, motion, null) }
                        finally { com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.IDLE) }
                    val v = mutableMapOf<String, Any>("\$type" to "app.bsky.embed.video", "video" to uploaded.blob)
                    if (uploaded.width > 0 && uploaded.height > 0) v["aspectRatio"] = mapOf("width" to uploaded.width, "height" to uploaded.height)
                    if (uploaded.isGif) v["presentation"] = "gif"
                    v
                }
                media.isNotEmpty() -> buildImagesEmbed(uploadImageBlobs(token, context, media.take(4)))
                else -> null
            }
            val (richWords, richFacets) = richTextWithEmoji(text, emojiStore, did)
            val record = mutableMapOf<String, Any>(
                "\$type" to "app.bsky.feed.post",
                "text" to richWords,
                "reply" to mapOf(
                    "root" to mapOf("uri" to rootUri, "cid" to rootCid),
                    "parent" to mapOf("uri" to parentUri, "cid" to parentCid)
                ),
                "createdAt" to com.mediaviewer.platform.nowIsoString()
            )
            embed?.let { record["embed"] = it }
            richFacets.takeIf { it.isNotEmpty() }?.let { record["facets"] = it }
            if (embed != null && selfLabels.isNotEmpty()) record["labels"] = selfLabelsField(selfLabels)
            createRecord(token, did, "app.bsky.feed.post", record).getOrThrow()
        }
    }

    /**
     * A poll's votes: every direct reply that is just one answer letter,
     * one per account (their first). Read straight from Bluesky's AppView
     * (service auth), so refreshing it every few seconds never touches the
     * PDS. Returns account DID → letter.
     */
    suspend fun getPollVotes(token: String, myDid: String, postUri: String, optionCount: Int): Result<Map<String, String>> = runCatching {
        val resp = viaAppView(token, myDid, "app.bsky.feed.getPostThread") { a, auth -> a.getPostThread(auth, postUri, 1) }
        val body = resp.body() ?: error("Poll ${resp.code()}")
        val letters = (0 until optionCount).map { com.mediaviewer.ui.PollFormat.letter(it) }.toSet()
        val votes = LinkedHashMap<String, Pair<String, String>>() // did → (createdAt, letter)
        for (reply in body.thread.replies ?: emptyList()) {
            val post = reply.post ?: continue
            val letter = post.record.text?.trim()?.removeSuffix(".")?.uppercase() ?: continue
            if (letter !in letters) continue
            val at = post.record.createdAt.orEmpty()
            val existing = votes[post.author.did]
            if (existing == null || at < existing.first) votes[post.author.did] = at to letter
        }
        votes.mapValues { it.value.second }
    }

    // ── Customize Hub: list rows ─────────────────────────────────────────────
    // Everything here goes to Bluesky's AppView (service-auth'd straight to
    // api.bsky.app, or the unauthenticated public AppView) — never to the
    // list members' own PDSs, so a big list can't trip anyone's rate limits.
    private val publicAppView by lazy { NetworkClient.buildDirectServiceApi("https://public.api.bsky.app/") }

    /** A Hub list row's content: its [name], its members (most recently
     *  active first) and their latest original posts (no reposts, no
     *  replies). Two AppView calls for the posts + one per 100 members. */
    data class HubListContent(val name: String?, val members: List<AuthorInfo>, val posts: List<MediaItem>, val postsCursor: String? = null)

    private fun hubListOriginalPosts(feed: List<BskyFeedItem>, includeQuotes: Boolean = false): List<MediaItem> = feed
        .filter { it.reason == null && it.reply == null && it.post.record.reply == null }
        // A plain quote post is shown as the post it quotes, under the
        // quoted person's name — someone who usually isn't on the list. Only
        // keep tiles that are the member's own post (a quote with the
        // member's own photo/video attached still counts).
        // (Feed Builder's Quotes keeps the member's quote posts, as quotes.)
        .flatMap { item -> parseFeedItemSafe(item).filter { it.author.did == item.post.author.did && (it.quoted == null || includeQuotes) } }
        .distinctBy { it.postUri }

    /** The posts [feed]'s accounts reposted (plain reposts only: a quote is
     *  someone's own post), each marked with who reposted it and when (see
     *  MediaItem.repostedAt). Replies are left out, as everywhere in feeds. */
    private fun hubListRepostedPosts(feed: List<BskyFeedItem>, onlyBy: String? = null): List<MediaItem> = feed
        .filter { item ->
            item.reason?.type?.contains("reasonRepost") == true && item.reply == null && item.post.record.reply == null &&
                (onlyBy == null || item.reason.by?.did == onlyBy)
        }
        .flatMap { item -> repostMarked(item, parseFeedItemSafe(item)) }
        .distinctBy { it.postUri }

    /** v3: a feed's post that's there because someone reposted it says who
     *  (at the top of the Timeline). It keeps its place: repostedAt is only
     *  for the lists that sort by it. */
    private fun withReposter(item: BskyFeedItem, media: List<MediaItem>): List<MediaItem> {
        if (!com.mediaviewer.util.UiToggles.v3Ui || item.reason?.type?.contains("reasonRepost") != true) return media
        return repostMarked(item, media).zip(media) { marked, own -> if (own.sentByAuthor != null) own else marked.copy(repostedAt = own.repostedAt) }
    }

    /** [media] (parsed from the repost [item]) tagged with its reposter. */
    private fun repostMarked(item: BskyFeedItem, media: List<MediaItem>): List<MediaItem> {
        val by = item.reason?.by ?: return media
        val reposter = AuthorInfo(
            did = by.did, handle = by.handle, displayName = by.displayName?.takeIf { it.isNotBlank() } ?: by.handle,
            avatarUrl = by.avatar, followingUri = by.viewer?.following, isFollowing = by.viewer?.following != null,
            followedBy = by.viewer?.followedBy != null
        )
        val at = item.reason.indexedAt?.takeIf { it.isNotBlank() } ?: item.post.indexedAt
        return media.map { it.copy(sentByAuthor = reposter, sentByMessage = "", sentByIsRepost = true, repostedAt = at) }
    }

    /** The next page of a Hub list row's posts (AppView), for scrolling on. */
    suspend fun getHubListPostsPage(token: String, myDid: String, listUri: String, cursor: String): Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = viaAppView(token, myDid, "app.bsky.feed.getListFeed") { a, auth -> a.getListFeed(auth, listUri, 100, cursor) }
        val body = resp.body() ?: error("List feed ${resp.code()}")
        // A page the AppView filtered down to nothing can still carry a
        // cursor; only a missing or unchanged cursor means the end.
        hubListOriginalPosts(body.feed).withoutRecho(listUri) to body.cursor?.takeIf { it.isNotBlank() && it != cursor }
    }

    /** Recho, Recho's clips account and Stellar's own account are on the Stellar Supporters list
     *  (so the supporter features work for them) but aren't shown in the
     *  Stellar Supporters row or feed. */
    private fun isHiddenSupporter(listUri: String, handle: String): Boolean =
        listUri == com.mediaviewer.util.StellarOfficial.SUPPORTERS_LIST_URI && (
            handle.equals(com.mediaviewer.util.StellarOfficial.RECHO_HANDLE, ignoreCase = true) ||
                handle.equals(com.mediaviewer.util.StellarOfficial.RECHO_CLIPS_HANDLE, ignoreCase = true) ||
                handle.equals(com.mediaviewer.util.StellarOfficial.STELLAR_HANDLE, ignoreCase = true)
            )
    private fun List<MediaItem>.withoutRecho(listUri: String): List<MediaItem> =
        if (listUri != com.mediaviewer.util.StellarOfficial.SUPPORTERS_LIST_URI) this
        else filterNot { isHiddenSupporter(listUri, it.author.handle) }

    /** One page of a single list member's own original posts (AppView
     *  author feed, no replies, no reposts, no pinned post), each with its
     *  createdAt time in ms so pages from several members can be merged
     *  newest-first. The second value is that member's next cursor (null =
     *  no more). Used by the Hub list rows once Bluesky's list feed itself
     *  stops handing back a cursor, which it does early for some lists
     *  (a new list, or one whose members are quiet), so the row can keep
     *  going further back. */
    suspend fun getHubListMemberPostsPage(
        token: String, myDid: String, memberDid: String, cursor: String?, limit: Int = 15,
        /** Also what the member reposted (Feed Builder's Reposts), marked
         *  as such and timed by the repost. */
        includeReposts: Boolean = false,
        /** Also their quote posts (Feed Builder's Quotes). */
        includeQuotes: Boolean = false
    ): Result<Pair<List<Pair<Long, MediaItem>>, String?>> = runCatching {
        val resp = fresh(com.mediaviewer.util.FreshAnswer.author(memberDid), cursor) {
            viaAppView(token, myDid, "app.bsky.feed.getAuthorFeed") { a, auth -> a.getAuthorFeed(auth, memberDid, limit, cursor, "posts_no_replies") }
        }
        val body = resp.body() ?: error("Author feed ${resp.code()}")
        val out = ArrayList<Pair<Long, MediaItem>>()
        val seen = HashSet<String>()
        for (item in body.feed) {
            if (includeReposts && item.reason?.type?.contains("reasonRepost") == true && item.reason.by?.did == memberDid &&
                item.reply == null && item.post.record.reply == null) {
                val media = repostMarked(item, parseFeedItemSafe(item)).firstOrNull() ?: continue
                if (!seen.add(media.postUri)) continue
                val at = item.reason.indexedAt?.takeIf { it.isNotBlank() } ?: item.post.indexedAt
                val t = at?.let { raw ->
                    runCatching { com.mediaviewer.platform.parseIsoInstantMillis(raw) }.getOrNull()
                        ?: runCatching { com.mediaviewer.platform.parseIsoOffsetDateTimeMillis(raw) }.getOrNull()
                } ?: 0L
                out += t to media
                continue
            }
            if (item.reason != null || item.reply != null || item.post.record.reply != null) continue
            if (item.post.author.did != memberDid) continue
            // Same rule as hubListOriginalPosts: no tiles under someone else's name.
            val media = parseFeedItemSafe(item).firstOrNull { it.author.did == memberDid && (it.quoted == null || includeQuotes) } ?: continue
            if (!seen.add(media.postUri)) continue
            val t = item.post.record.createdAt?.let { raw ->
                runCatching { com.mediaviewer.platform.parseIsoInstantMillis(raw) }.getOrNull()
                    ?: runCatching { com.mediaviewer.platform.parseIsoOffsetDateTimeMillis(raw) }.getOrNull()
            } ?: 0L
            out += t to media
        }
        out to body.cursor?.takeIf { it.isNotBlank() && body.feed.isNotEmpty() }
    }

    suspend fun getHubListContent(token: String, myDid: String, listUri: String, maxMembers: Int = 300): Result<HubListContent> = runCatching {
        coroutineScope {
            val feedJob = async {
                val resp = fresh(com.mediaviewer.util.FreshAnswer.list(listUri), null) { viaAppView(token, myDid, "app.bsky.feed.getListFeed") { a, auth -> a.getListFeed(auth, listUri, 100, null) } }
                // A failed call (e.g. an access token that expired while the
                // app sat in the background) must fail the load — it used
                // to read as an empty list and stick until a restart.
                if (!resp.isSuccessful) error("ListFeed ${resp.code()}: ${errorBodyText(resp)}")
                resp.body()
            }
            val membersJob = async {
                val members = ArrayList<AuthorInfo>()
                var name: String? = null
                var cursor: String? = null
                do {
                    val c = cursor
                    val resp = viaAppView(token, myDid, "app.bsky.graph.getList") { a, auth -> a.getList(auth, listUri, 100, c) }
                    if (!resp.isSuccessful && c == null) error("GetList ${resp.code()}: ${errorBodyText(resp)}")
                    val body = resp.body() ?: break
                    if (name == null) name = runCatching { body.getAsJsonObject("list")?.get("name")?.asString }.getOrNull()
                    body.getAsJsonArray("items")?.forEach { el ->
                        val subj = runCatching { el.asJsonObject.getAsJsonObject("subject") }.getOrNull() ?: return@forEach
                        val did = subj.get("did")?.asString ?: return@forEach
                        val handle = subj.get("handle")?.asString ?: did
                        val following = runCatching { subj.getAsJsonObject("viewer")?.get("following")?.asString }.getOrNull()
                        members += AuthorInfo(
                            did = did, handle = handle,
                            displayName = subj.get("displayName")?.takeIf { !it.isJsonNull }?.asString?.ifBlank { null } ?: handle,
                            avatarUrl = subj.get("avatar")?.takeIf { !it.isJsonNull }?.asString,
                            followingUri = following, isFollowing = following != null
                        )
                    }
                    cursor = body.get("cursor")?.takeIf { !it.isJsonNull }?.asString
                } while (cursor != null && members.size < maxMembers)
                name to members
            }
            val feedBody = feedJob.await()
            val feed = feedBody?.feed ?: emptyList()
            val (name, rawMembers) = membersJob.await()
            val members = rawMembers.distinctBy { it.did }.filterNot { com.mediaviewer.util.BlockedAccounts.isHidden(it.did) }
                .filterNot { isHiddenSupporter(listUri, it.handle) }
            // Most recent poster first: order of each member's first
            // appearance in the (newest-first) list feed; quiet members after.
            val recency = HashMap<String, Int>()
            feed.forEachIndexed { i, item ->
                if (item.reason == null && !recency.containsKey(item.post.author.did)) recency[item.post.author.did] = i
            }
            val sortedMembers = members.withIndex()
                .sortedWith(compareBy({ recency[it.value.did] ?: Int.MAX_VALUE }, { it.index }))
                .map { it.value }
            val posts = hubListOriginalPosts(feed).withoutRecho(listUri)
            HubListContent(name, sortedMembers, posts, feedBody?.cursor?.takeIf { it.isNotBlank() })
        }
    }

    /** Turns a Bluesky list link (https://bsky.app/profile/<handle or did>/lists/<id>)
     *  or an at:// list URI into (at:// URI, list name). Public AppView only. */
    suspend fun resolveListUrl(input: String): Result<Pair<String, String>> = runCatching {
        val text = input.trim()
        val atUri = if (text.startsWith("at://")) {
            text
        } else {
            val m = Regex("""profile/([^/?#\s]+)/lists/([^/?#\s]+)""").find(text)
                ?: error("That doesn't look like a Bluesky list link")
            val actor = com.mediaviewer.platform.urlDecode(m.groupValues[1])
            val rkey = m.groupValues[2]
            val did = if (actor.startsWith("did:")) actor else {
                val resp = publicAppView.resolveHandle(actor)
                resp.body()?.get("did")?.asString ?: error("Couldn't find @$actor")
            }
            "at://$did/app.bsky.graph.list/$rkey"
        }
        val resp = publicAppView.getList(null, atUri, 1, null)
        val body = resp.body() ?: error("Couldn't open that list (${resp.code()})")
        val name = runCatching { body.getAsJsonObject("list")?.get("name")?.asString }.getOrNull() ?: "List"
        val canonical = runCatching { body.getAsJsonObject("list")?.get("uri")?.asString }.getOrNull() ?: atUri
        canonical to name
    }

    // ── Lists as feeds, and the profile Lists/Feeds tab ─────────────────────

    /** A list's name and cover as a feed entry (a list pinned as a feed). */
    suspend fun getListInfo(token: String, listUri: String): Result<BskyFeedInfo> = runCatching {
        val resp = if (token.isNotBlank()) api.getList("Bearer $token", listUri, 1, null) else publicAppView.getList(null, listUri, 1, null)
        val list = resp.body()?.getAsJsonObject("list") ?: error("GetList ${resp.code()}")
        BskyFeedInfo(
            uri = list.get("uri")?.takeIf { !it.isJsonNull }?.asString ?: listUri,
            displayName = list.get("name")?.takeIf { !it.isJsonNull }?.asString?.ifBlank { null } ?: "List",
            avatarUrl = list.get("avatar")?.takeIf { !it.isJsonNull }?.asString
        )
    }

    /**
     * A list as a feed: its members' own ORIGINAL posts only — no reposts,
     * no replies — newest first (the order Bluesky's list feed already
     * comes in). A raw page can be mostly reposts/replies, so this keeps
     * reading (up to 5 pages) until there's a useful batch to show.
     */
    suspend fun getListFeedOriginals(token: String, myDid: String, listUri: String, cursor: String? = null, includeReposts: Boolean = false, includeQuotes: Boolean = false, limit: Int = 100, want: Int = 12)
        : Result<Pair<List<MediaItem>, String?>> = runCatching {
        var c = cursor
        val out = ArrayList<MediaItem>()
        var pages = 0
        while (true) {
            val cur = c
            val resp = fresh(com.mediaviewer.util.FreshAnswer.list(listUri), cur) { viaAppView(token, myDid, "app.bsky.feed.getListFeed") { a, auth -> a.getListFeed(auth, listUri, limit, cur) } }
            if (!resp.isSuccessful) error("ListFeed ${resp.code()}: ${errorBodyText(resp)}")
            val body = resp.body() ?: error("ListFeed ${resp.code()}")
            out += hubListOriginalPosts(body.feed, includeQuotes).withoutRecho(listUri)
            // (A list's feed carries its members' reposts too: kept, marked, when asked for.)
            if (includeReposts) out += hubListRepostedPosts(body.feed).withoutRecho(listUri)
            pages++
            c = body.cursor?.takeIf { it.isNotBlank() && it != cur }
            if (c == null || out.size >= want || pages >= 5) break
        }
        Pair(out.distinctBy { it.postUri }, c)
    }

    /** Every account on a list (public AppView, no sign-in needed) — the
     *  Stellar Supporters check on app start. */
    suspend fun getPublicListMemberDids(listUri: String, max: Int = 5000): Result<Set<String>> = runCatching {
        val out = LinkedHashSet<String>()
        var cursor: String? = null
        do {
            val c = cursor
            val resp = publicAppView.getList(null, listUri, 100, c)
            if (!resp.isSuccessful) error("GetList ${resp.code()}")
            val body = resp.body() ?: break
            body.getAsJsonArray("items")?.forEach { el ->
                runCatching { el.asJsonObject.getAsJsonObject("subject")?.get("did")?.asString }.getOrNull()?.let { out += it }
            }
            cursor = body.get("cursor")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() && it != c }
        } while (cursor != null && out.size < max)
        out
    }

    /** A list's members, each with the list item record that puts them on
     *  it (the popup opened from a profile's Lists/Feeds tab). */
    suspend fun getListMembers(token: String, myDid: String, listUri: String, max: Int = 1000): Result<List<ListMember>> = runCatching {
        val out = ArrayList<ListMember>()
        var cursor: String? = null
        do {
            val c = cursor
            val resp = viaAppView(token, myDid, "app.bsky.graph.getList") { a, auth -> a.getList(auth, listUri, 100, c) }
            if (!resp.isSuccessful) error("GetList ${resp.code()}: ${errorBodyText(resp)}")
            val body = resp.body() ?: break
            body.getAsJsonArray("items")?.forEach { el ->
                val item = runCatching { el.asJsonObject }.getOrNull() ?: return@forEach
                val subj = runCatching { item.getAsJsonObject("subject") }.getOrNull() ?: return@forEach
                val did = subj.get("did")?.takeIf { !it.isJsonNull }?.asString ?: return@forEach
                val handle = subj.get("handle")?.takeIf { !it.isJsonNull }?.asString ?: did
                val following = runCatching { subj.getAsJsonObject("viewer")?.get("following")?.takeIf { !it.isJsonNull }?.asString }.getOrNull()
                out += ListMember(
                    author = AuthorInfo(
                        did = did, handle = handle,
                        displayName = subj.get("displayName")?.takeIf { !it.isJsonNull }?.asString?.ifBlank { null } ?: handle,
                        avatarUrl = subj.get("avatar")?.takeIf { !it.isJsonNull }?.asString,
                        followingUri = following, isFollowing = following != null
                    ),
                    itemUri = item.get("uri")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                )
            }
            cursor = body.get("cursor")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() && it != c }
        } while (cursor != null && out.size < max)
        out.distinctBy { it.author.did }
    }

    /** Everything on a profile's Lists/Feeds tab: the feeds they made, their
     *  lists and moderation lists, and their starter packs. */
    suspend fun getProfileLists(token: String, did: String): Result<List<ProfileListEntry>> = runCatching {
        coroutineScope {
            val feedsJob = async { runCatching { api.getActorFeeds("Bearer $token", did, 100) }.getOrNull() }
            val listsJob = async { runCatching { api.getLists("Bearer $token", did, 100) }.getOrNull() }
            val packsJob = async { runCatching { api.getActorStarterPacks("Bearer $token", did, 100) }.getOrNull() }
            val feedsResp = feedsJob.await(); val listsResp = listsJob.await(); val packsResp = packsJob.await()
            if (feedsResp?.isSuccessful != true && listsResp?.isSuccessful != true && packsResp?.isSuccessful != true) {
                error("Couldn't load lists (${listsResp?.code() ?: feedsResp?.code() ?: 0})")
            }
            val out = ArrayList<ProfileListEntry>()
            feedsResp?.body()?.feeds?.forEach { f ->
                out += ProfileListEntry(ProfileListKind.FEED, f.uri, f.displayName.ifBlank { "Feed" }, f.description, f.avatar)
            }
            val lists = listsResp?.body()?.lists ?: emptyList()
            lists.filter { !it.purpose.contains("modlist") && !it.purpose.contains("referencelist") }.forEach { l ->
                out += ProfileListEntry(
                    ProfileListKind.LIST, l.uri, l.name.ifBlank { "List" }, l.description, l.avatar,
                    itemCount = l.listItemCount ?: l.itemCount, listUri = l.uri
                )
            }
            packsResp?.body()?.starterPacks?.forEach { p ->
                val rec = p.record ?: return@forEach
                out += ProfileListEntry(
                    ProfileListKind.STARTER_PACK, p.uri, rec.name.ifBlank { "Starter Pack" }, rec.description, null,
                    itemCount = p.listItemCount, listUri = rec.list.takeIf { it.isNotBlank() }
                )
            }
            lists.filter { it.purpose.contains("modlist") }.forEach { l ->
                out += ProfileListEntry(
                    ProfileListKind.MOD_LIST, l.uri, l.name.ifBlank { "Moderation List" }, l.description, l.avatar,
                    itemCount = l.listItemCount ?: l.itemCount, listUri = l.uri, blockUri = l.viewer?.blocked
                )
            }
            out
        }
    }

    /** "Block All" on a moderation list: Bluesky's list block — everyone on
     *  the list (now and later) is blocked until it's taken back off.
     *  Returns the block record's URI. */
    suspend fun blockList(token: String, did: String, listUri: String): Result<String> =
        createRecord(token, did, "app.bsky.graph.listblock", mapOf(
            "\$type" to "app.bsky.graph.listblock",
            "subject" to listUri,
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    suspend fun unblockList(token: String, did: String, listBlockUri: String): Result<Unit> =
        deleteRecord(token, did, "app.bsky.graph.listblock", listBlockUri.rkey())

    /** Deletes one of your own records by its at:// URI (a list, a starter
     *  pack, …). */
    suspend fun deleteOwnRecord(token: String, did: String, recordUri: String): Result<Unit> =
        deleteRecord(token, did, recordUri.collection(), recordUri.rkey())

    /** After deleting one of your lists: clears out the list items that
     *  pointed at it (they'd otherwise stay behind in your repo). Best
     *  effort — stops quietly on any error. */
    suspend fun deleteListItemsOf(token: String, did: String, listUri: String) {
        runCatching {
            var cursor: String? = null
            var pages = 0
            do {
                val resp = api.listRecords("Bearer $token", did, "app.bsky.graph.listitem", 100, cursor)
                val body = resp.body() ?: break
                for (rec in body.records) {
                    val list = runCatching { rec.value?.asJsonObject?.get("list")?.asString }.getOrNull()
                    if (list == listUri) deleteRecord(token, did, "app.bsky.graph.listitem", rec.uri.rkey())
                }
                cursor = body.cursor?.takeIf { it.isNotBlank() }
                pages++
            } while (cursor != null && pages < 30)
        }
    }

    /** Add To → double-tap a list's cover: uploads [imageUri] and sets it as
     *  that list's cover (everything else in the record is kept). Returns
     *  nothing — the new cover's CDN URL only exists once Bluesky has
     *  re-indexed the list, so callers reload their lists afterwards. */
    suspend fun setListCover(
        token: String, did: String, context: com.mediaviewer.platform.PlatformContext,
        listUri: String, imageUri: com.mediaviewer.platform.PlatformUri
    ): Result<Unit> = runCatching {
        val collection = listUri.collection()
        val rkey = listUri.rkey()
        val existing = api.getRecord("Bearer $token", did, collection, rkey)
        val obj = existing.body()?.value?.takeIf { it.isJsonObject }?.asJsonObject ?: error("Couldn't read the list (${existing.code()})")
        val record = LinkedHashMap<String, Any>()
        obj.entrySet().forEach { (k, v) -> record[k] = v }
        val up = uploadImageBlob(token, context, imageUri).getOrThrow()
        record["avatar"] = blobJson(up.blob)
        val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, collection, rkey, record))
        if (!resp.isSuccessful) error("Saving the cover failed (${resp.code()})")
    }

    /** A profile's did, avatar and whether you follow them — by handle or
     *  did (the welcome popup's suggested accounts). */
    suspend fun getProfileBasics(token: String, actor: String): Result<AuthorInfo> = runCatching {
        val resp = api.getProfileDetailed("Bearer $token", actor)
        val body = resp.body() ?: error("Profile ${resp.code()}")
        AuthorInfo(
            did = body.did, handle = body.handle,
            displayName = body.displayName?.takeIf { it.isNotBlank() } ?: body.handle,
            avatarUrl = body.avatar,
            followingUri = body.viewer?.following, isFollowing = body.viewer?.following != null,
            followedBy = body.viewer?.followedBy != null
        )
    }

    /** Add To → rename: changes the `name` of one of your own list /
     *  starter pack records (everything else in the record is kept). */
    suspend fun renameNamedRecord(token: String, did: String, recordUri: String, newName: String): Result<Unit> = runCatching {
        val collection = recordUri.collection()
        val rkey = recordUri.rkey()
        val existing = api.getRecord("Bearer $token", did, collection, rkey)
        val obj = existing.body()?.value?.takeIf { it.isJsonObject }?.asJsonObject ?: error("Couldn't read it (${existing.code()})")
        val record = LinkedHashMap<String, Any>()
        obj.entrySet().forEach { (k, v) -> record[k] = v }
        record["name"] = newName
        val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, collection, rkey, record))
        if (!resp.isSuccessful) error("Renaming failed (${resp.code()})")
    }

    suspend fun getUserLists(token: String, did: String): Result<List<BskyList>> = runCatching {
        val resp = api.getLists("Bearer $token", did, 100)
        val body = resp.body() ?: error("Lists ${resp.code()}: ${resp.message()}")
        body.lists
    }

    /** Returns the user's starter packs. To add a member, call addToList() using
     *  starterPack.record.list as the listUri — that's the underlying list. */
    suspend fun getUserStarterPacks(token: String, did: String): Result<List<BskyStarterPackView>> = runCatching {
        val resp = api.getActorStarterPacks("Bearer $token", did, 100)
        val body = resp.body() ?: error("StarterPacks ${resp.code()}: ${resp.message()}")
        body.starterPacks
    }

    /** Which of your lists / starter packs [actorDid] is already on: list
     *  URI (a starter pack's underlying list) -> that list item's URI, used to
     *  remove them again. Pages through both membership endpoints. */
    suspend fun getListMemberships(token: String, myDid: String, actorDid: String): Result<Map<String, String>> = runCatching {
        val out = HashMap<String, String>()
        fun obj(e: com.mediaviewer.json.JsonElement?): com.mediaviewer.json.JsonObject? = e?.takeIf { it.isJsonObject }?.asJsonObject
        fun str(o: com.mediaviewer.json.JsonObject?, key: String): String? =
            o?.get(key)?.takeIf { it.isJsonPrimitive }?.asString
        coroutineScope {
            val lists = async {
                runCatching {
                    var cursor: String? = null
                    var pages = 0
                    do {
                        val resp = viaAppView(token, myDid, "app.bsky.graph.getListsWithMembership") { a, auth ->
                            a.getListsWithMembership(auth, actorDid, 100, cursor)
                        }
                        val body = resp.body() ?: error("getListsWithMembership ${resp.code()}")
                        body.getAsJsonArray("listsWithMembership")?.forEach { e ->
                            val o = obj(e)
                            val listUri = str(obj(o?.get("list")), "uri")
                            val itemUri = str(obj(o?.get("listItem")), "uri")
                            if (listUri != null && itemUri != null) com.mediaviewer.platform.synchronizedCompat(out) { out[listUri] = itemUri }
                        }
                        cursor = str(body, "cursor")
                        pages++
                    } while (!cursor.isNullOrBlank() && pages < 10)
                }
            }
            val packs = async {
                runCatching {
                    var cursor: String? = null
                    var pages = 0
                    do {
                        val resp = viaAppView(token, myDid, "app.bsky.graph.getStarterPacksWithMembership") { a, auth ->
                            a.getStarterPacksWithMembership(auth, actorDid, 50, cursor)
                        }
                        val body = resp.body() ?: error("getStarterPacksWithMembership ${resp.code()}")
                        body.getAsJsonArray("starterPacksWithMembership")?.forEach { e ->
                            val o = obj(e)
                            val sp = obj(o?.get("starterPack"))
                            val listUri = str(obj(sp?.get("list")), "uri") ?: str(obj(sp?.get("record")), "list")
                            val itemUri = str(obj(o?.get("listItem")), "uri")
                            if (listUri != null && itemUri != null) com.mediaviewer.platform.synchronizedCompat(out) { out[listUri] = itemUri }
                        }
                        cursor = str(body, "cursor")
                        pages++
                    } while (!cursor.isNullOrBlank() && pages < 10)
                }
            }
            val r1 = lists.await(); val r2 = packs.await()
            if (r1.isFailure && r2.isFailure) throw (r1.exceptionOrNull() ?: Exception("membership lookup failed"))
        }
        out
    }

    /** Add To → "Create new …": makes one of your own lists. [purpose] is
     *  "curatelist" (a normal list), "modlist" (a moderation list) or
     *  "referencelist" (the list behind a starter pack). An optional cover
     *  image is uploaded the same way Bluesky's app does it (a blob on the
     *  list record's `avatar`). Returns the new list's URI. */
    suspend fun createList(
        token: String, did: String, name: String, description: String, purpose: String,
        context: com.mediaviewer.platform.PlatformContext? = null, avatarUri: com.mediaviewer.platform.PlatformUri? = null
    ): Result<String> = runCatching {
        val record = mutableMapOf<String, Any>(
            "\$type" to "app.bsky.graph.list",
            "purpose" to "app.bsky.graph.defs#$purpose",
            "name" to name.take(64),
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        )
        if (description.isNotBlank()) record["description"] = description.take(300)
        if (context != null && avatarUri != null) {
            val up = uploadImageBlob(token, context, avatarUri).getOrThrow()
            record["avatar"] = blobJson(up.blob)
        }
        createRecord(token, did, "app.bsky.graph.list", record).getOrThrow()
    }

    /** A new starter pack: its own (reference) list with you already on it —
     *  the way Bluesky's app starts one — plus the pack record pointing at
     *  it. Returns (pack URI, list URI). */
    suspend fun createStarterPack(token: String, did: String, name: String, description: String): Result<Pair<String, String>> = runCatching {
        val listUri = createList(token, did, name, "", "referencelist").getOrThrow()
        runCatching { addToList(token, did, listUri, did).getOrThrow() }
        val record = mutableMapOf<String, Any>(
            "\$type" to "app.bsky.graph.starterpack",
            "name" to name.take(50),
            "list" to listUri,
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        )
        if (description.isNotBlank()) record["description"] = description.take(300)
        val packUri = createRecord(token, did, "app.bsky.graph.starterpack", record).getOrThrow()
        packUri to listUri
    }

    /** Takes someone back off a list (or starter pack's list). */
    suspend fun removeFromList(token: String, repoDid: String, listItemUri: String): Result<Unit> =
        deleteRecord(token, repoDid, "app.bsky.graph.listitem", listItemUri.rkey())

    suspend fun addToList(token: String, repoDid: String, listUri: String, targetDid: String): Result<String> =
        createRecord(token, repoDid, "app.bsky.graph.listitem", mapOf(
            "\$type" to "app.bsky.graph.listitem",
            "subject" to targetDid,
            "list" to listUri,
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        ))

    suspend fun likeComment(token: String, did: String, commentUri: String, commentCid: String): Result<String> =
        likePost(token, did, commentUri, commentCid)

    suspend fun unlikeComment(token: String, did: String, likeUri: String): Result<Unit> =
        unlikePost(token, did, likeUri)

    // ── Bookmarks / Saves ─────────────────────────────────────────────────────

    suspend fun addBookmark(token: String, uri: String, cid: String): Result<Unit> = runCatching {
        val resp = api.createBookmark("Bearer $token", mapOf("uri" to uri, "cid" to cid))
        if (!resp.isSuccessful) error("Bookmark ${resp.code()}: ${errorBodyText(resp)}")
    }

    suspend fun removeBookmark(token: String, uri: String): Result<Unit> = runCatching {
        val resp = api.deleteBookmark("Bearer $token", mapOf("uri" to uri))
        if (!resp.isSuccessful) error("Unbookmark ${resp.code()}: ${errorBodyText(resp)}")
    }

    suspend fun getBookmarkedPosts(token: String, cursor: String? = null): Result<Pair<List<MediaItem>, String?>> = runCatching {
        val resp = api.getBookmarks("Bearer $token", 50, cursor)
        val body = resp.body() ?: error("Bookmarks ${resp.code()}: ${errorBodyText(resp)}")
        val posts = body.bookmarks.mapNotNull { it.item }
        // Gson bypasses Kotlin's constructor null-checks when a JSON field is
        // missing (e.g. a bookmarked post whose author was deleted/suspended),
        // so `post.author` can be null at runtime despite its non-null type.
        // That previously crashed the whole Saves screen with an NPE on
        // author.getDid(); skip just the malformed entry instead.
        val items = posts.flatMap { post ->
            runCatching {
                parseFeedItem(BskyFeedItem(post = post)).filterNot { com.mediaviewer.util.AdultContentPolicy.filters(it) }.map { media -> media.copy(isBookmarked = true, facets = post.record.facets) }
            }.getOrElse { emptyList() }
        }
        Pair(items, body.cursor)
    }

    // ── Compose Post (upload flow) ──────────────────────────────────────────
    // See ComposePostScreen.kt's header comment for the overall plan this
    // implements. Images/thread/textshot are wired end to end; video posts
    // (uploadVideoBlob below) follow Bluesky's documented service-auth flow
    // but haven't been exercised against the live API yet, and the custom-
    // thumbnail-as-first-frame trick RaccNet Legacy does with ffmpeg isn't
    // ported yet (see ComposePostScreen.kt) — a video post today uploads and
    // publishes fine, it just always gets Bluesky's own auto-generated
    // thumbnail (frame 0 of the real video) rather than a custom one.

    /** Reads an image at [uri], downscaling/re-encoding as needed to satisfy
     *  Bluesky's current app.bsky.embed.images limits (2,000,000 byte blob
     *  cap, images rendered at up to 4000×4000 — see the class doc comment
     *  in ComposePostScreen.kt for where these numbers come from), then
     *  uploads it via com.atproto.repo.uploadBlob. Returns the blob plus
     *  the final uploaded dimensions for embed aspect-ratio metadata. */
    suspend fun uploadImageBlob(
        token: String, context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri
    ): Result<UploadedImage> = withContext(ioDispatcher) {
        runCatching {
            // One picture decoded at a time (several big photos decoded at
            // once could run the phone out of memory); uploads overlap.
            val (bytes, mimeType) = imagePrepareLock.withLock { prepareImageForUpload(context, uri) }
            val body = bytes.toRequestBody(mimeType.toMediaType())
            // A dropped connection gets one more try before giving up.
            var resp = runCatching { api.uploadBlob("Bearer $token", mimeType, body) }.getOrNull()
            if (resp == null || (!resp.isSuccessful && resp.code() >= 500)) {
                delay(800)
                resp = api.uploadBlob("Bearer $token", mimeType, bytes.toRequestBody(mimeType.toMediaType()))
            }
            val blob = resp.body()?.blob ?: error("Picture upload failed (${resp.code()}): ${errorBodyText(resp).take(140)}")
            // Measure the exact bytes uploaded (they may have been
            // downscaled/re-encoded by prepareImageForUpload above) —
            // inJustDecodeBounds reads the dimensions without decoding the
            // full bitmap.
            val (outWidth, outHeight) = MediaBridge.imageSize(bytes)
            UploadedImage(blob, outWidth, outHeight)
        }
    }

    /**
     * Item 19: saves the signed-in user's profile (app.bsky.actor.profile,
     * rkey "self"). The existing record is read first and every field this
     * doesn't touch (pinned post, labels, …) is kept as-is. [avatarUri] /
     * [bannerUri] are new pictures picked on the phone (null = unchanged).
     * A changed [handle] goes through com.atproto.identity.updateHandle.
     */
    /** Your Bluesky pronouns ([pronouns] blank: none), the profile record
     *  read first and everything else in it kept as it is. */
    suspend fun setPronouns(token: String, did: String, pronouns: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val existing = api.getRecord("Bearer $token", did, "app.bsky.actor.profile", "self")
            val record = LinkedHashMap<String, Any>()
            existing.body()?.value?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) -> record[k] = v }
            record["\$type"] = "app.bsky.actor.profile"
            val p = pronouns.trim()
            if (p.isEmpty()) record.remove("pronouns") else record["pronouns"] = p.take(200)
            val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, "app.bsky.actor.profile", "self", record))
            if (!resp.isSuccessful) error("Saving your pronouns failed (${resp.code()}): ${resp.errorBody()?.string()?.take(160)}")
        }
    }

    suspend fun updateOwnProfile(
        token: String, context: com.mediaviewer.platform.PlatformContext, did: String,
        displayName: String, description: String,
        avatarUri: com.mediaviewer.platform.PlatformUri?, bannerUri: com.mediaviewer.platform.PlatformUri?,
        newHandle: String?,
        /** Null = leave the profile's links alone; a list (possibly empty)
         *  rewrites them (see writeProfileLinks). */
        links: List<ProfileLinkDraft>? = null
    ): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val existing = api.getRecord("Bearer $token", did, "app.bsky.actor.profile", "self")
            val record = LinkedHashMap<String, Any>()
            existing.body()?.value?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) -> record[k] = v }
            record["\$type"] = "app.bsky.actor.profile"
            record["displayName"] = displayName.take(64)
            record["description"] = description.take(256)
            if (avatarUri != null) record["avatar"] = uploadProfileImage(token, context, avatarUri, 1000, 1000)
            if (bannerUri != null) record["banner"] = uploadProfileImage(token, context, bannerUri, 3000, 1000)
            // Profile links: the ordered strong refs replace the record's
            // links field (absent when the editor handed over nothing).
            var removedLinkRkeys: List<String> = emptyList()
            if (links != null) {
                val (refs, removed) = writeProfileLinks(token, did, links)
                record["links"] = refs.map { (uri, cid) -> mapOf("uri" to uri, "cid" to cid) }
                removedLinkRkeys = removed
            }
            val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, "app.bsky.actor.profile", "self", record))
            if (!resp.isSuccessful) error("Saving the profile failed (${resp.code()}): ${resp.errorBody()?.string()?.take(160)}")
            // Link records the profile no longer points at are deleted only
            // now, after the put — and a failed delete never fails the save
            // (an orphaned record is simply not shown anywhere).
            removedLinkRkeys.forEach { rkey ->
                runCatching { deleteRecord(token, did, "app.bsky.actor.link", rkey) }
            }
            if (!newHandle.isNullOrBlank()) {
                val h = newHandle.trim().removePrefix("@")
                val r = api.updateHandle("Bearer $token", mapOf("handle" to h))
                if (!r.isSuccessful) error("Profile saved, but the handle couldn't change: ${r.errorBody()?.string()?.take(160) ?: r.code()}")
            }
        }
    }

    /**
     * Profile links, the way Bluesky's own app writes them (its
     * useWriteProfileLinks): unchanged links keep their record, edited ones
     * are rewritten in place, new ones are created, and the profile's
     * `links` field becomes the ordered strong refs. Returns the refs plus
     * the rkeys of records the profile no longer points at, for the caller
     * to delete after the profile put succeeds.
     */
    private suspend fun writeProfileLinks(
        token: String, did: String, drafts: List<ProfileLinkDraft>
    ): Pair<List<Pair<String, String>>, List<String>> {
        // The profile record's current links, in order.
        val profileObj = api.getRecord("Bearer $token", did, "app.bsky.actor.profile", "self")
            .body()?.value?.takeIf { it.isJsonObject }?.asJsonObject
        val currentRefs = profileObj?.get("links")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val uri = runCatching { o["uri"]?.asString }.getOrNull()
                val cid = runCatching { o["cid"]?.asString }.getOrNull()
                if (uri != null && cid != null) uri to cid else null
            } ?: emptyList()
        // Each current link record, read back: an edit needs its icon blob
        // and its rkey, and a profile view alone carries neither.
        class ExistingLink(val uri: String, val cid: String, val rkey: String, val url: String, val title: String?, val icon: BskyBlob?)
        val existing = currentRefs.mapNotNull { (uri, cid) ->
            val rkey = uri.substringAfterLast("/")
            if (rkey.isBlank()) return@mapNotNull null
            val value = api.getRecord("Bearer $token", did, "app.bsky.actor.link", rkey)
                .body()?.value?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val url = runCatching { value["url"]?.asString }.getOrNull() ?: return@mapNotNull null
            val title = runCatching { value["title"]?.asString }.getOrNull()
            val icon = value["icon"]?.takeIf { it.isJsonObject }
                ?.let { runCatching { StellarJson.default.decodeFromJsonElement(BskyBlob.serializer(), it.toKx()) }.getOrNull() }
            ExistingLink(uri, cid, rkey, url, title, icon)
        }
        val byUri = existing.associateBy { it.uri }
        val iconFailures = mutableListOf<String>()
        val refs = drafts.map { draft ->
            val before = draft.uri?.let { byUri[it] }
            val nextTitle = draft.title?.takeIf { it.isNotBlank() }
            if (before != null && before.url == draft.url && before.title == nextTitle && before.icon != null) {
                // Unchanged, and it already has an icon: the record stays
                // exactly as it is.
                before.uri to before.cid
            } else {
                // The icon refreshes on every rewrite (the official client
                // refetches on every non-support save): a fresh fetch,
                // falling back to the icon it had when the fetch fails.
                // A link with no icon gets its chance on save too —
                // before this, only brand-new URLs ever fetched, so a
                // re-saved link kept its missing icon forever. A real
                // fetch failure (not a by-design null) is recorded for
                // the caller to surface instead of silently globing.
                val fetched = fetchFaviconIcon(token, draft.url)
                val icon = fetched.blob
                    ?: if (before != null && before.url == draft.url) before.icon else null
                if (icon == null && fetched.failure != null) {
                    iconFailures += "${draft.title?.takeIf { it.isNotBlank() } ?: draft.url}: ${fetched.failure}"
                }
                if (before != null && before.url == draft.url && before.title == nextTitle && icon == null) {
                    // Still nothing to add: leave the record alone.
                    before.uri to before.cid
                } else {
                    val rec = mutableMapOf<String, Any>(
                        "\$type" to "app.bsky.actor.link",
                        "url" to draft.url,
                        "createdAt" to nowIsoString()
                    )
                    if (nextTitle != null) rec["title"] = nextTitle
                    if (icon != null) rec["icon"] = icon
                    if (before != null) {
                        val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, "app.bsky.actor.link", before.rkey, rec))
                        if (!resp.isSuccessful) error("Saving a link failed (${resp.code()})")
                        val body = resp.body()
                        (body?.uri?.takeIf { it.isNotBlank() } ?: before.uri) to (body?.cid?.takeIf { it.isNotBlank() } ?: before.cid)
                    } else {
                        val resp = api.createRecord("Bearer $token", BskyCreateRecordRequest(did, "app.bsky.actor.link", rec))
                        val body = resp.body() ?: error("Saving a link failed (${resp.code()})")
                        body.uri to body.cid
                    }
                }
            }
        }
        val kept = refs.map { it.first }.toSet()
        val removed = existing.filter { it.uri !in kept }.map { it.rkey }
        lastLinkIconFailures = iconFailures
        return refs to removed
    }

    /**
     * A site's favicon, for a link record's icon blob: fetched from
     * Bluesky's own link-preview service (cardyb) at
     * cardyb.bsky.app/v1/favicon, the same source the official client
     * uses for link favicons, and uploaded when it is a PNG, JPEG, or
     * WebP of 100 KB or less (the sizes and types Bluesky's link lexicon
     * accepts). Anything else — no favicon there, an SVG-only site, a
     * blocked host, a slow site — resolves to null, and the pill falls
     * back to a globe.
     */
    /** Failures from the last profile-links save that left a link without
     *  an icon for a real reason (network, service, upload) — not the
     *  by-design cases (blocked host, over the size cap, SVG-only or
     *  missing favicon), which resolve to null with no failure. The
     *  fetch used to swallow every reason, so a link that kept its
     *  globe was unexplainable; read this after a successful save. */
    var lastLinkIconFailures: List<String> = emptyList()
        private set

    /** A favicon fetch result: the blob, or why there is none.
     *  [failure] is null for the by-design nulls (blocked host, blank
     *  host, over the size cap, SVG-only or missing favicon). */
    private data class FaviconFetch(val blob: BskyBlob?, val failure: String?)

    /** One retry: a favicon fetch is a live network call (and, with
     *  fresh=true, a live scrape behind cardyb), so a single hiccup
     *  used to leave the link with a globe and no reason why. A second
     *  attempt costs nothing when the first failure was local (blocked
     *  host, blank host, wrong magic), and rescues a transient one. */
    private suspend fun fetchFaviconIcon(token: String, url: String): FaviconFetch {
        val first = fetchFaviconIconOnce(token, url)
        if (first.blob != null) return first
        return fetchFaviconIconOnce(token, url)
    }

    private suspend fun fetchFaviconIconOnce(token: String, url: String): FaviconFetch {
        if (com.mediaviewer.util.BlockedHosts.isBlockedUrl(url)) return FaviconFetch(null, null)
        val host = url.substringAfter("://").substringBefore("/").substringBefore(":").lowercase()
        if (host.isBlank() || host.contains(" ")) return FaviconFetch(null, null)
        val resp = try {
            // Named `query =` on purpose: PlainHttp.get has a (url, query,
            // headers) and a (url, headers) overload, and a positional
            // list binds to the headers one (it uses no default args),
            // which sent `url:` and `fresh:` as HTTP headers with no query
            // string — cardyb answered 400 for every link.
            PlainHttp.get("https://cardyb.bsky.app/v1/favicon", query = listOf("url" to url, "fresh" to "true"))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return FaviconFetch(null, "cardyb request failed: ${e.message}")
        }
        // Carry the refusal's own reason: prefer the body's "error"
        // field when it parses, else the raw body. The failure text
        // now goes in a popup (no toast limit), so the code stays in.
        if (!resp.isSuccessful) {
            val raw = resp.body.decodeToString().trim()
            val parsed = runCatching {
                StellarJson.default.parseToJsonElement(raw).jsonObject["error"]?.jsonPrimitive?.content
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (parsed != null) return FaviconFetch(null, "cardyb HTTP ${resp.code}: $parsed")
            val detail = raw.take(200).ifBlank { null }
            return FaviconFetch(null, "cardyb HTTP ${resp.code}" + (detail?.let { ": $it" } ?: ""))
        }
        val bytes = resp.body
        if (bytes.isEmpty()) return FaviconFetch(null, "cardyb returned nothing")
        if (bytes.size > 100_000) return FaviconFetch(null, null)
        val mime = when {
            bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
            bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "image/webp"
            else -> return FaviconFetch(null, null)
        }
        val up = try {
            api.uploadBlob("Bearer $token", mime, bytes.toRequestBody(mime.toMediaType()))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return FaviconFetch(null, "icon upload failed: ${e.message}")
        }
        if (!up.isSuccessful) return FaviconFetch(null, "icon upload HTTP ${up.code()}")
        val blob = up.body()?.blob ?: return FaviconFetch(null, "icon upload returned no blob")
        return FaviconFetch(blob, null)
    }

    /** Avatar/banner upload: Bluesky caps these at 1,000,000 bytes, so the
     *  picture is scaled to fit [maxW]×[maxH] and JPEG-compressed under that. */
    private suspend fun uploadProfileImage(
        token: String, context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri, maxW: Int, maxH: Int
    ): BskyBlob {
        val bytes = MediaBridge.scaledJpeg(context, uri, maxW, maxH, 950_000)
        val resp = api.uploadBlob("Bearer $token", "image/jpeg", bytes.toRequestBody("image/jpeg".toMediaType()))
        return resp.body()?.blob ?: error("Picture upload failed (${resp.code()})")
    }

    private val imagePrepareLock = kotlinx.coroutines.sync.Mutex()

    /** Uploads several pictures, up to three at a time, keeping their order. */
    suspend fun uploadImageBlobs(
        token: String, context: com.mediaviewer.platform.PlatformContext, uris: List<com.mediaviewer.platform.PlatformUri>
    ): List<UploadedImage> = coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        uris.map { uri -> async { gate.withPermit { uploadImageBlob(token, context, uri).getOrThrow() } } }.awaitAll()
    }

    /** An image blob that was just uploaded, plus the exact pixel dimensions
     *  of the bytes that were sent — so post embeds can carry the
     *  `aspectRatio` metadata Bluesky needs to render correct (non-square)
     *  feed previews. Without it, image/video posts show a square preview
     *  until the post is opened. */
    data class UploadedImage(val blob: BskyBlob, val width: Int, val height: Int)

    private val IMAGE_MAX_BLOB_BYTES = 2_000_000
    /** Alt text lengths, as Bluesky's own app allows (a video's is capped
     *  by its lexicon at 1000 graphemes). */
    private val IMAGE_ALT_MAX = 2000
    private val VIDEO_ALT_MAX = 1000
    private val IMAGE_MAX_DIMENSION = 4000

    private fun prepareImageForUpload(context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri): Pair<ByteArray, String> =
        MediaBridge.prepareImageForUpload(context, uri, IMAGE_MAX_BLOB_BYTES, IMAGE_MAX_DIMENSION)

    /** Builds an app.bsky.embed.images embed (≤4 images) or an
     *  app.bsky.embed.gallery embed (5-10 images) depending on count — the
     *  two are different lexicons; images tops out at 4 by schema, gallery
     *  covers 5-10 (soft-capped in authoring UIs; schema ceiling is 20). */
    private fun buildImagesEmbed(images: List<UploadedImage>, alts: List<String> = emptyList()): Map<String, Any> {
        return if (images.size <= 4) {
            val imageObjs = images.mapIndexed { i, img ->
                val obj = mutableMapOf<String, Any>("image" to img.blob, "alt" to (alts.getOrNull(i)?.take(IMAGE_ALT_MAX) ?: ""))
                // app.bsky.embed.images#image aspectRatio — without this,
                // feed previews render square until the post is opened.
                if (img.width > 0 && img.height > 0) {
                    obj["aspectRatio"] = mapOf("width" to img.width, "height" to img.height)
                }
                obj
            }
            mapOf("\$type" to "app.bsky.embed.images", "images" to imageObjs)
        } else {
            mapOf(
                "\$type" to "app.bsky.embed.gallery",
                // (aspectRatio is REQUIRED on a gallery image — without it
                // the post was refused, which is why 5+ pictures failed.)
                "items" to images.mapIndexed { i, img ->
                    mapOf(
                        "\$type" to "app.bsky.embed.gallery#image", "image" to img.blob, "alt" to (alts.getOrNull(i)?.take(IMAGE_ALT_MAX) ?: ""),
                        "aspectRatio" to (if (img.width > 0 && img.height > 0) mapOf("width" to img.width, "height" to img.height)
                            else mapOf("width" to 1, "height" to 1))
                    )
                }
            )
        }
    }

    /** Builds the `labels` field of an app.bsky.feed.post record — Bluesky's
     *  self-label object, the same one the official app writes when a person
     *  adds a content warning. Valid values: "sexual" (Suggestive), "nudity",
     *  "porn" (Adult), "graphic-media". */
    private fun selfLabelsField(values: List<String>): Map<String, Any> = mapOf(
        "\$type" to "com.atproto.label.defs#selfLabels",
        "values" to values.distinct().map { mapOf("val" to it) }
    )

    /** Creates a single post — optionally with up to 10 images attached —
     *  and optionally as a reply (used by [createThread] below for the
     *  self-reply chain). Returns the new post's (uri, cid). */
    suspend fun createPost(
        token: String, did: String, text: String,
        images: List<UploadedImage> = emptyList(),
        reply: BskyReplyRef? = null,
        // Item 10: per-image alt text, by index — used by createTextshotPost
        // below to tag Textshot images with "A textshot post reading: ..."
        // so RaccNet Pocket can detect and route them back into the Text
        // Post tab instead of Images when loading a profile (see
        // parseAuthorFeed's isTextshotAltText check).
        imageAlts: List<String> = emptyList(),
        // Bluesky self-labels (content warnings) — see selfLabelsField.
        selfLabels: List<String> = emptyList(),
        // Custom emoji (see richTextWithEmoji): the composer's / comment
        // box's emoji library, when the text being posted was typed with
        // it. Null posts exactly as before.
        emojiStore: com.mediaviewer.util.EmojiStore? = null,
        // A ready-made embed (a video's app.bsky.embed.video) used instead of
        // the pictures — how a thread post carries a video.
        embedOverride: Map<String, Any>? = null
    ): Result<BskyRef> = withContext(ioDispatcher) {
        runCatching {
        val (richWords, richFacets) = richTextWithEmoji(text, emojiStore, did)
        val record = mutableMapOf<String, Any>(
            "\$type" to "app.bsky.feed.post",
            "text" to richWords,
            "createdAt" to com.mediaviewer.platform.nowIsoString()
        )
        if (embedOverride != null) record["embed"] = embedOverride
        else if (images.isNotEmpty()) record["embed"] = buildImagesEmbed(images, imageAlts)
        if (reply != null) record["reply"] = mapOf(
            "root" to mapOf("uri" to reply.root.uri, "cid" to reply.root.cid),
            "parent" to mapOf("uri" to reply.parent.uri, "cid" to reply.parent.cid)
        )
        richFacets.takeIf { it.isNotEmpty() }?.let { record["facets"] = it }
        if (selfLabels.isNotEmpty()) record["labels"] = selfLabelsField(selfLabels)

        val resp = api.createRecord("Bearer $token", BskyCreateRecordRequest(did, "app.bsky.feed.post", record))
        val body = resp.body() ?: error("createPost ${resp.code()}: ${resp.errorBody()?.string()}")
        BskyRef(body.uri, body.cid)
    }
    }

    /** A poll: plain text any app can read — "Poll:" on the first line,
     *  then "Q. …" and one "A. …" line per answer. Stellar recognises that
     *  shape and draws tappable answers. */
    suspend fun createPollPost(
        token: String, did: String, question: String, options: List<String>, selfLabels: List<String> = emptyList(),
        emojiStore: com.mediaviewer.util.EmojiStore? = null
    ): Result<BskyRef> =
        createPost(token, did, com.mediaviewer.ui.PollFormat.postText(question, options), selfLabels = selfLabels, emojiStore = emojiStore)

    /**
     * Edits one of your own posts in place: the same record (same rkey) is
     * rewritten with putRecord, so the post keeps its link, its place in
     * your profile (createdAt is untouched) and — since likes, reposts and
     * replies point at the post's URI — its likes, reposts and comments.
     * Every Bluesky/AT Protocol app then shows the edited version.
     *
     * The previous version is appended to the record's own
     * "stellarEditHistory" field (and "stellarEditedAt" is set), so anyone
     * using Stellar can see that it was edited and read the earlier
     * versions without any extra request. One read + one write to the PDS
     * (plus one upload per newly added picture).
     *
     * [images] is the edited picture list in order: remote (http) entries
     * are pictures the post already had (matched against [existingImageUrls]
     * by position in that list), anything else is a new local picture.
     */
    suspend fun editPost(
        token: String, did: String, context: com.mediaviewer.platform.PlatformContext,
        postUri: String, newText: String,
        images: List<com.mediaviewer.platform.PlatformUri>, existingImageUrls: List<String>,
        imagesEditable: Boolean, selfLabels: List<String>,
        /** Alt text per picture (by index); null keeps what it had. */
        imageAlts: List<String?> = emptyList(),
        emojiStore: com.mediaviewer.util.EmojiStore? = null
    ): Result<BskyRef> = withContext(ioDispatcher) {
        runCatching {
            val rkey = postUri.substringAfterLast('/')
            val existing = api.getRecord("Bearer $token", did, "app.bsky.feed.post", rkey)
            val old = existing.body()?.value?.takeIf { it.isJsonObject }?.asJsonObject
                ?: error("Couldn't read the post (${existing.code()})")
            val record = LinkedHashMap<String, Any>()
            old.entrySet().forEach { (k, v) -> record[k] = v }

            val oldText = runCatching { old.get("text")?.asString }.getOrNull().orEmpty()
            val oldEmbed = runCatching { old.getAsJsonObject("embed") }.getOrNull()
            val oldEmbedType = runCatching { oldEmbed?.get("\$type")?.asString }.getOrNull().orEmpty()
            val oldImages: List<com.mediaviewer.json.JsonObject> = when {
                oldEmbedType.contains("embed.images") -> runCatching { oldEmbed?.getAsJsonArray("images")?.map { it.asJsonObject } }.getOrNull()
                oldEmbedType.contains("embed.gallery") -> runCatching { oldEmbed?.getAsJsonArray("items")?.map { it.asJsonObject } }.getOrNull()
                else -> null
            } ?: emptyList()

            // ── Pictures ──
            if (imagesEditable && (oldEmbed == null || oldEmbedType.contains("embed.images") || oldEmbedType.contains("embed.gallery"))) {
                val entries = ArrayList<Map<String, Any>>()
                for ((index, uri) in images.withIndex()) {
                    val text = uri.toString()
                    val newAlt = imageAlts.getOrNull(index)?.take(IMAGE_ALT_MAX)
                    if (text.startsWith("http://") || text.startsWith("https://")) {
                        val src = oldImages.getOrNull(existingImageUrls.indexOf(text)) ?: continue
                        val e = LinkedHashMap<String, Any>()
                        src.get("image")?.let { e["image"] = it }
                        e["alt"] = newAlt ?: runCatching { src.get("alt")?.asString }.getOrNull().orEmpty()
                        src.get("aspectRatio")?.takeIf { !it.isJsonNull }?.let { e["aspectRatio"] = it }
                        if (e.containsKey("image")) entries += e
                    } else {
                        val up = uploadImageBlob(token, context, uri).getOrElse { throw it }
                        val e = LinkedHashMap<String, Any>()
                        e["image"] = up.blob
                        e["alt"] = newAlt.orEmpty()
                        if (up.width > 0 && up.height > 0) e["aspectRatio"] = mapOf("width" to up.width, "height" to up.height)
                        entries += e
                    }
                }
                when {
                    entries.isEmpty() -> record.remove("embed")
                    entries.size <= 4 -> record["embed"] = mapOf("\$type" to "app.bsky.embed.images", "images" to entries)
                    else -> record["embed"] = mapOf(
                        "\$type" to "app.bsky.embed.gallery",
                        "items" to entries.map { e -> LinkedHashMap<String, Any>(e).also { it["\$type"] = "app.bsky.embed.gallery#image" } }
                    )
                }
            }

            // ── Text, tags, labels ──
            record["\$type"] = "app.bsky.feed.post"
            // Unchanged text keeps its tags/links/mentions exactly as they were.
            if (newText != oldText) {
                val (richWords, facets) = richTextWithEmoji(newText, emojiStore, did)
                record["text"] = richWords
                if (facets.isNotEmpty()) record["facets"] = facets else record.remove("facets")
            } else record["text"] = newText
            if (selfLabels.isNotEmpty()) record["labels"] = selfLabelsField(selfLabels) else record.remove("labels")

            // ── History ──
            val now = com.mediaviewer.platform.nowIsoString()
            val history = ArrayList<Map<String, Any>>()
            runCatching { old.getAsJsonArray("stellarEditHistory") }.getOrNull()?.forEach { el ->
                val o = runCatching { el.asJsonObject }.getOrNull() ?: return@forEach
                val entry = linkedMapOf<String, Any>(
                    "text" to (runCatching { o.get("text")?.asString }.getOrNull().orEmpty()),
                    "at" to (runCatching { o.get("at")?.asString }.getOrNull().orEmpty()),
                    "images" to (runCatching { o.get("images")?.asInt }.getOrNull() ?: 0)
                )
                runCatching { o.getAsJsonArray("imageBlobs") }.getOrNull()?.let { entry["imageBlobs"] = it }
                history += entry
            }
            val previousAt = runCatching { old.get("stellarEditedAt")?.asString }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: runCatching { old.get("createdAt")?.asString }.getOrNull().orEmpty()
            // The replaced version's pictures, as blob refs: kept in the
            // record, the PDS keeps them, so the history can show them.
            val oldBlobs = oldImages.mapNotNull { it.get("image")?.takeIf { b -> b.isJsonObject } }
            history += linkedMapOf<String, Any>("text" to oldText, "at" to previousAt, "images" to oldImages.size).also {
                if (oldBlobs.isNotEmpty()) it["imageBlobs"] = oldBlobs
            }
            // Keeps the record comfortably small however often it's edited.
            record["stellarEditHistory"] = history.takeLast(30)
            record["stellarEditedAt"] = now

            // Bluesky's AppView ignores an in-place update (putRecord) of a
            // post — the record changes but every app keeps showing the old
            // one. So the edit is written as "delete + create the same
            // record key" in ONE atomic commit: the post keeps its exact
            // link (same URI) and createdAt, and the AppView indexes the new
            // version like a fresh post at that address.
            val resp = api.applyWrites("Bearer $token", BskyApplyWritesRequest(did, listOf(
                mapOf("\$type" to "com.atproto.repo.applyWrites#delete", "collection" to "app.bsky.feed.post", "rkey" to rkey),
                mapOf("\$type" to "com.atproto.repo.applyWrites#create", "collection" to "app.bsky.feed.post", "rkey" to rkey, "value" to record)
            )))
            if (!resp.isSuccessful) error("Editing the post failed (${resp.code()}): ${resp.errorBody()?.string()?.take(160)}")
            val newCid = runCatching {
                resp.body()?.getAsJsonArray("results")?.mapNotNull { r -> runCatching { r.asJsonObject.get("cid")?.asString }.getOrNull() }?.lastOrNull()
            }.getOrNull().orEmpty()
            BskyRef(postUri, newCid)
        }
    }

    // ── Profile customizations (supporters) ─────────────────────────────
    // One record per account: com.rechoraccoon.stellar.profile / "self".

    private fun colorToHex(argb: Int): String {
        val hex = (argb and 0xFFFFFF).toString(16).uppercase()
        return "#" + "0".repeat(6 - hex.length) + hex
    }

    private fun hexToColor(text: String?): Int? {
        val hex = text?.trim()?.removePrefix("#")?.takeIf { it.length == 6 } ?: return null
        return hex.toIntOrNull(16)?.let { it or (0xFF shl 24) }
    }

    /**
     * Reads [did]'s profile customization record straight from their own
     * PDS, without signing in (records are public). Null = they have none.
     * Throws when the PDS can't be reached, so the caller can try again.
     */
    suspend fun getProfileStyle(did: String): com.mediaviewer.util.ProfileStyle? = withContext(ioDispatcher) {
        // Straight from their PDS first; if that route fails (DID lookup,
        // a PDS that refuses the call, a network hiccup) read the same
        // record through Bluesky's entryway — the route reviews and blogs
        // of other accounts already load through successfully.
        val direct = runCatching { getProfileStyleFromPds(did) }
        if (direct.isSuccess) return@withContext direct.getOrNull()
        val resp = publicListRecords(did, com.mediaviewer.util.ProfileStyles.COLLECTION, 10, null)
        if (!resp.isSuccessful) {
            val text = errorBodyText(resp)
            if (resp.code() == 404 || text.contains("RecordNotFound")) return@withContext null
            throw direct.exceptionOrNull() ?: IllegalStateException("Profile style ${resp.code()}")
        }
        val rec = resp.body()?.records.orEmpty().firstOrNull { it.uri.substringAfterLast('/') == com.mediaviewer.util.ProfileStyles.RKEY }
            ?: return@withContext null
        val value = rec.value?.takeIf { it.isJsonObject }?.toKx() as? kotlinx.serialization.json.JsonObject
            ?: return@withContext null
        parseProfileStyle(value)
    }

    private suspend fun getProfileStyleFromPds(did: String): com.mediaviewer.util.ProfileStyle? {
        val pds = BlueskyBlobResolver.pdsEndpoint(did)
        val resp = PlainHttp.get(
            "$pds/xrpc/com.atproto.repo.getRecord",
            query = listOf("repo" to did, "collection" to com.mediaviewer.util.ProfileStyles.COLLECTION, "rkey" to com.mediaviewer.util.ProfileStyles.RKEY)
        )
        val text = resp.bodyString()
        if (!resp.isSuccessful) {
            // Only "there is no such record" means they have none; anything
            // else (a busy server, a bad request) is a failure to retry.
            if (resp.code == 404 || text.contains("RecordNotFound") || text.contains("not locate record", ignoreCase = true)) return null
            error("Profile style ${resp.code}: ${text.take(120)}")
        }
        val value = (StellarJson.default.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject)
            ?.get("value") as? kotlinx.serialization.json.JsonObject ?: error("Profile style: unexpected answer")
        return parseProfileStyle(value)
    }

    /** Your own record, read through your own signed-in server. */
    // ── Custom emoji: one record per emoji (its picture as a blob), on your own PDS ──

    /** Every emoji record in [did]'s library: Bluemoji first, then any
     *  Stellar records from before it (until they're converted). */
    suspend fun listEmojiRecords(token: String, did: String): List<com.mediaviewer.util.EmojiCloud.RemoteEmoji> = withContext(ioDispatcher) {
        listEmojiCollection(token, did, com.mediaviewer.util.EmojiCloud.MOJI_COLLECTION, legacy = false) +
            listEmojiCollection(token, did, com.mediaviewer.util.EmojiCloud.COLLECTION, legacy = true)
    }

    private suspend fun listEmojiCollection(token: String, did: String, collection: String, legacy: Boolean): List<com.mediaviewer.util.EmojiCloud.RemoteEmoji> {
        val out = ArrayList<com.mediaviewer.util.EmojiCloud.RemoteEmoji>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = api.listRecords("Bearer $token", did, collection, 100, cursor)
            if (!resp.isSuccessful) error("Emoji ${resp.code()}: ${errorBodyText(resp).take(120)}")
            val body = resp.body() ?: break
            for (rec in body.records) {
                val value = rec.value?.takeIf { it.isJsonObject }?.toKx() as? kotlinx.serialization.json.JsonObject ?: continue
                out += com.mediaviewer.util.EmojiCloud.parseRecord(rec.uri.substringAfterLast('/'), value, legacy) ?: continue
            }
            cursor = body.cursor?.takeIf { body.records.isNotEmpty() }
        } while (cursor != null && ++pages < 70)
        return out
    }

    /**
     * Uploads one emoji's picture and saves it as a Bluemoji record (key:
     * its alias; a name already taken by a different picture gets "_2",
     * "_3"…). Returns (record key, blob cid, alias).
     */
    suspend fun createEmojiRecord(token: String, did: String, name: String, png: ByteArray, hash: String, folder: String?): Triple<String, String, String> = withContext(ioDispatcher) {
        val base = com.mediaviewer.util.EmojiCloud.aliasOf(name)
        var alias = base
        var n = 1
        // (The name is settled before the picture goes up: one already saved
        // with this picture needs no upload at all.)
        while (true) {
            val existing = syncGetRecord(token, did, com.mediaviewer.util.EmojiCloud.MOJI_COLLECTION, com.mediaviewer.util.EmojiCloud.mojiKey(alias))
                ?: break
            // The same picture already saved under this name: that's the one.
            val same = (existing.value["hash"] as? kotlinx.serialization.json.JsonPrimitive)?.content == hash
            if (same) {
                val parsed = com.mediaviewer.util.EmojiCloud.parseRecord(existing.rkey, existing.value, legacy = false)
                if (parsed != null) return@withContext Triple(existing.rkey, parsed.cid, alias)
            }
            if (++n > 50) error("Too many emoji named $base")
            alias = "${base}_$n"
        }
        val blob = uploadEmojiBlob(token, png)
        val rkey = com.mediaviewer.util.EmojiCloud.mojiKey(alias)
        syncPutRecord(token, did, com.mediaviewer.util.EmojiCloud.MOJI_COLLECTION, rkey,
            com.mediaviewer.util.EmojiCloud.mojiRecord(name, alias, blob, hash, folder), swap = null)
        Triple(rkey, blob.ref.link, alias)
    }

    /** Uploads one emoji's picture (a GIF or animated WebP stays one). */
    suspend fun uploadEmojiBlob(token: String, png: ByteArray): BskyBlob = withContext(ioDispatcher) {
        val gif = com.mediaviewer.util.GifInfo.isGif(png)
        val webp = !gif && com.mediaviewer.util.EmojiMedia.isAnimatedWebP(png)
        val mime = if (gif) "image/gif" else if (webp) "image/webp" else "image/png"
        val up = api.uploadBlob("Bearer $token", mime, png.toRequestBody(mime.toMediaType()))
        if (up.code() == 429) throw com.mediaviewer.util.EmojiCloud.RateLimited(rateLimitWait(up))
        up.body()?.blob?.takeIf { up.isSuccessful } ?: error("Emoji upload ${up.code()}: ${errorBodyText(up).take(120)}")
    }

    /** Several emoji record writes as one commit (applyWrites entries). */
    suspend fun applyEmojiWrites(token: String, did: String, writes: List<Map<String, Any>>) = withContext(ioDispatcher) {
        val resp = api.applyWrites("Bearer $token", BskyApplyWritesRequest(did, writes))
        if (resp.code() == 429) throw com.mediaviewer.util.EmojiCloud.RateLimited(rateLimitWait(resp))
        if (!resp.isSuccessful) error("Emoji ${resp.code()}: ${errorBodyText(resp).take(120)}")
    }

    /** How long the server asks to wait after a 429, in milliseconds (its
     *  reset time, or a minute when it doesn't say). */
    private fun rateLimitWait(resp: com.mediaviewer.network.Response<*>): Long {
        val h = resp.headers()
        h["retry-after"]?.trim()?.toLongOrNull()?.let { return it * 1000 }
        val reset = h["ratelimit-reset"]?.trim()?.toLongOrNull() ?: return 60_000L
        return (reset * 1000 - com.mediaviewer.platform.currentTimeMillis()).coerceIn(1_000L, 24 * 3_600_000L)
    }

    /** How the emoji library is arranged (EmojiCloud.Layout as JSON text), or null when none is saved. */
    suspend fun getEmojiLayout(token: String, did: String): String? =
        syncGetRecord(token, did, com.mediaviewer.util.EmojiCloud.LAYOUT_COLLECTION, "self")
            ?.value?.get("data")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content }

    suspend fun putEmojiLayout(token: String, did: String, json: String) {
        syncPutRecord(
            token, did, com.mediaviewer.util.EmojiCloud.LAYOUT_COLLECTION, "self",
            mapOf("\$type" to com.mediaviewer.util.EmojiCloud.LAYOUT_COLLECTION, "data" to json, "updatedAt" to com.mediaviewer.platform.nowIsoString()),
            swap = null
        )
    }

    suspend fun deleteEmojiRecord(token: String, did: String, rkey: String, legacy: Boolean) = withContext(ioDispatcher) {
        val collection = if (legacy) com.mediaviewer.util.EmojiCloud.COLLECTION else com.mediaviewer.util.EmojiCloud.MOJI_COLLECTION
        val resp = api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, collection, rkey))
        if (!resp.isSuccessful && resp.code() != 404) error("Emoji ${resp.code()}: ${errorBodyText(resp).take(120)}")
    }

    // ── Private Sync (util/PrivateSync.kt): encrypted records + blobs ──

    /** One record of your own, or null when there isn't one. */
    suspend fun syncGetRecord(token: String, did: String, collection: String, rkey: String): com.mediaviewer.util.PrivateSync.Rec? = withContext(ioDispatcher) {
        val resp = api.getRecord("Bearer $token", did, collection, rkey)
        if (!resp.isSuccessful) {
            val body = errorBodyText(resp)
            // (A missing record is a 400 "RecordNotFound".)
            if (resp.code() == 400 && body.contains("RecordNotFound") || resp.code() == 404) return@withContext null
            error("Sync read ${resp.code()}: ${body.take(120)}")
        }
        val env = resp.body() ?: error("Sync read: empty reply")
        val value = env.value?.toKx() as? kotlinx.serialization.json.JsonObject ?: error("Sync read: no record")
        com.mediaviewer.util.PrivateSync.Rec(env.uri.substringAfterLast('/'), env.cid.orEmpty(), value)
    }

    /** Writes a record; with [swap], only while its CID is still that one
     *  (otherwise [com.mediaviewer.util.PrivateSync.SwapFailed]). Its new CID. */
    suspend fun syncPutRecord(token: String, did: String, collection: String, rkey: String, record: Map<String, Any>, swap: String?): String = withContext(ioDispatcher) {
        val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, collection, rkey, record, swapRecord = swap))
        if (!resp.isSuccessful) {
            val body = errorBodyText(resp)
            if (body.contains("InvalidSwap")) throw com.mediaviewer.util.PrivateSync.SwapFailed()
            error("Sync write ${resp.code()}: ${body.take(120)}")
        }
        resp.body()?.cid ?: error("Sync write: empty reply")
    }

    suspend fun syncListRecords(token: String, did: String, collection: String): List<com.mediaviewer.util.PrivateSync.Rec> = withContext(ioDispatcher) {
        val out = mutableListOf<com.mediaviewer.util.PrivateSync.Rec>()
        var cursor: String? = null
        // (At most 50 pages: a runaway cursor can't loop forever.)
        repeat(50) {
            val resp = api.listRecords("Bearer $token", did, collection, 100, cursor)
            val body = resp.body() ?: error("Sync list ${resp.code()}: ${errorBodyText(resp).take(120)}")
            body.records.forEach { r ->
                val v = r.value?.toKx() as? kotlinx.serialization.json.JsonObject ?: return@forEach
                out += com.mediaviewer.util.PrivateSync.Rec(r.uri.substringAfterLast('/'), r.cid.orEmpty(), v)
            }
            cursor = body.cursor?.takeIf { it.isNotBlank() && body.records.isNotEmpty() } ?: return@withContext out
        }
        out
    }

    suspend fun syncDeleteRecord(token: String, did: String, collection: String, rkey: String) = withContext(ioDispatcher) {
        val resp = api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, collection, rkey))
        if (!resp.isSuccessful && resp.code() != 404) error("Sync delete ${resp.code()}: ${errorBodyText(resp).take(120)}")
    }

    /** Uploads already-encrypted bytes; the blob, as a record holds it. */
    suspend fun syncUploadBlob(token: String, bytes: ByteArray, mime: String = "application/octet-stream"): Map<String, Any> = withContext(ioDispatcher) {
        // Too many uploads too fast (429): wait as long as the PDS asks (or
        // a growing while) and try again, a few times, before giving up.
        var up = api.uploadBlob("Bearer $token", mime, bytes.toRequestBody(mime.toMediaType()))
        var tries = 0
        while (up.code() == 429 && tries < 4) {
            tries++
            val now = com.mediaviewer.platform.currentTimeMillis()
            val reset = up.headers()["ratelimit-reset"]?.toLongOrNull()?.let { it * 1000L - now }
            val after = up.headers()["retry-after"]?.toLongOrNull()?.let { it * 1000L }
            val wait = (after ?: reset ?: (2_000L shl tries)).coerceIn(1_000L, 60_000L)
            delay(wait)
            up = api.uploadBlob("Bearer $token", mime, bytes.toRequestBody(mime.toMediaType()))
        }
        if (up.code() == 429) throw com.mediaviewer.util.PrivateSync.RateLimited()
        val blob = up.body()?.blob ?: error("Sync upload ${up.code()}: ${errorBodyText(up).take(120)}")
        mapOf(
            "\$type" to "blob",
            "ref" to mapOf("\$link" to blob.ref.link),
            "mimeType" to blob.mimeType.ifBlank { mime },
            "size" to blob.size
        )
    }

    // ── Spaces: Private Sync's home (only your own sessions can read it) ──

    /** A space call that failed: the PDS doesn't have spaces, or this
     *  sign-in wasn't given them, reads as "unavailable" (not a retry). */
    private fun spaceError(what: String, code: Int, body: String): Nothing {
        val missing = code == 501 || code == 404 && body.contains("MethodNotImplemented") ||
            body.contains("MethodNotImplemented") || body.contains("InsufficientScope") ||
            body.contains("ScopeMissing") || code == 403
        if (missing) throw com.mediaviewer.util.PrivateSync.SpacesUnavailable("Your PDS doesn't offer private spaces yet")
        error("$what $code: ${body.take(120)}")
    }

    /** Makes [space] (yours) when it doesn't exist yet. */
    suspend fun spaceEnsure(token: String, did: String, space: String) = withContext(ioDispatcher) {
        val get = api.xrpcGet("Bearer $token", "com.atproto.space.getSpace", listOf("space" to space))
        if (get.isSuccessful) return@withContext
        val getBody = errorBodyText(get)
        if (get.code() != 400 && get.code() != 404) spaceError("Space", get.code(), getBody)
        val parts = space.removePrefix("at:space/").split('/')
        val body = com.mediaviewer.json.anyToJsonString(mapOf(
            "spaceType" to parts.getOrElse(1) { "" },
            "skey" to parts.getOrElse(2) { "self" },
            "policy" to mapOf("\$type" to "com.atproto.personalspace.policy")
        ))
        val made = api.xrpcPost("Bearer $token", "com.atproto.space.createSpace", body)
        if (!made.isSuccessful) {
            val text = errorBodyText(made)
            if (!text.contains("SpaceAlreadyExists")) spaceError("Space", made.code(), text)
        }
    }

    suspend fun spaceGetRecord(token: String, space: String, did: String, collection: String, rkey: String): com.mediaviewer.util.PrivateSync.Rec? = withContext(ioDispatcher) {
        val resp = api.xrpcGet("Bearer $token", "com.atproto.space.getRecord",
            listOf("space" to space, "repo" to did, "collection" to collection, "rkey" to rkey))
        if (!resp.isSuccessful) {
            val body = errorBodyText(resp)
            if (resp.code() == 404 || resp.code() == 400 && body.contains("RecordNotFound")) return@withContext null
            spaceError("Private read", resp.code(), body)
        }
        val env = kotlinx.serialization.json.Json.parseToJsonElement(resp.body()?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject
            ?: error("Private read: empty reply")
        val value = env["value"] as? kotlinx.serialization.json.JsonObject ?: error("Private read: no record")
        val cid = (env["cid"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        com.mediaviewer.util.PrivateSync.Rec(rkey, cid, value)
    }

    /** Writes a record into [space]; its new CID. */
    suspend fun spacePutRecord(token: String, space: String, did: String, collection: String, rkey: String, record: Map<String, Any>): String = withContext(ioDispatcher) {
        val body = com.mediaviewer.json.anyToJsonString(mapOf(
            "space" to space, "repo" to did, "collection" to collection, "rkey" to rkey,
            "validate" to false, "record" to record
        ))
        val resp = api.xrpcPost("Bearer $token", "com.atproto.space.putRecord", body)
        if (!resp.isSuccessful) spaceError("Private write", resp.code(), errorBodyText(resp))
        val out = kotlinx.serialization.json.Json.parseToJsonElement(resp.body()?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject
        (out?.get("cid") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: error("Private write: empty reply")
    }

    /** A blob a record in [space] holds (signed in: the public blob
     *  address won't hand these out). */
    suspend fun spaceGetBlob(token: String, space: String, did: String, cid: String): ByteArray = withContext(ioDispatcher) {
        val resp = api.xrpcGet("Bearer $token", "com.atproto.space.getBlob", listOf("space" to space, "repo" to did, "cid" to cid))
        if (!resp.isSuccessful) spaceError("Private file", resp.code(), errorBodyText(resp))
        resp.body()?.bytes()?.takeIf { it.isNotEmpty() } ?: error("Private file: empty")
    }

    /** An account's blob (an emoji's picture), from its PDS. */
    /** Anyone's public record, read from their own server. */
    suspend fun publicRecord(did: String, collection: String, rkey: String): kotlinx.serialization.json.JsonObject = withContext(ioDispatcher) {
        val resp = PlainHttp.get("${BlueskyBlobResolver.pdsEndpoint(did)}/xrpc/com.atproto.repo.getRecord", query = listOf("repo" to did, "collection" to collection, "rkey" to rkey))
        if (!resp.isSuccessful) error("Record ${resp.code}")
        (com.mediaviewer.json.StellarJson.default.parseToJsonElement(resp.bodyString()) as kotlinx.serialization.json.JsonObject)["value"] as kotlinx.serialization.json.JsonObject
    }

    suspend fun fetchBlob(did: String, cid: String): ByteArray = withContext(ioDispatcher) {
        val resp = PlainHttp.get(BlueskyBlobResolver.resolveBlobUrl(did, cid))
        if (!resp.isSuccessful || resp.body.isEmpty()) error("Blob ${resp.code}")
        resp.body
    }

    // ── Custom emoji in a status (the status itself, and its history) ──

    private fun statusEmojiRecord(list: List<com.mediaviewer.util.StatusEmoji>): List<Map<String, Any>> = list.map { e ->
        buildMap {
            put("at", e.at); put("did", e.did); put("cid", e.cid); put("name", e.name)
            if (e.animated) put("animated", true)
        }
    }

    private fun parseStatusEmoji(el: kotlinx.serialization.json.JsonElement?): List<com.mediaviewer.util.StatusEmoji> =
        (el as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { item ->
            val o = item as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun f(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val at = f("at")?.toIntOrNull() ?: return@mapNotNull null
            val did = f("did")?.takeIf { it.startsWith("did:") } ?: return@mapNotNull null
            val cid = f("cid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            com.mediaviewer.util.StatusEmoji(at, did, cid, f("name").orEmpty(), f("animated") == "true")
        }

    // ── Status history: one record per status posted, on your own PDS ──

    /** Every status in [did]'s history (newest first), with each record's key. */
    suspend fun listStatusHistory(token: String, did: String): List<com.mediaviewer.util.StatusHistory.Entry> = withContext(ioDispatcher) {
        val out = ArrayList<com.mediaviewer.util.StatusHistory.Entry>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = api.listRecords("Bearer $token", did, com.mediaviewer.util.StatusHistory.COLLECTION, 100, cursor)
            if (!resp.isSuccessful) error("Status history ${resp.code()}: ${errorBodyText(resp).take(120)}")
            val body = resp.body() ?: break
            for (rec in body.records) {
                val value = rec.value?.takeIf { it.isJsonObject }?.toKx() as? kotlinx.serialization.json.JsonObject ?: continue
                fun text(key: String) = (value[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
                val words = text("text")?.takeIf { it.isNotBlank() } ?: continue
                out += com.mediaviewer.util.StatusHistory.Entry(
                    text = words, createdAt = text("createdAt").orEmpty(), expiresAt = text("expiresAt"),
                    rkey = rec.uri.substringAfterLast('/'), emoji = parseStatusEmoji(value["emoji"])
                )
            }
            cursor = body.cursor?.takeIf { body.records.isNotEmpty() }
        } while (cursor != null && ++pages < 50)
        out.sortedByDescending { it.createdAt }
    }

    /** Every record of [collection] in [did]'s repo (up to [maxPages] pages):
     *  each one's at:// URI and value. */
    suspend fun listRecordValues(token: String?, did: String, collection: String, maxPages: Int = 5): List<Pair<String, kotlinx.serialization.json.JsonObject>> = withContext(ioDispatcher) {
        val out = ArrayList<Pair<String, kotlinx.serialization.json.JsonObject>>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = if (token == null) publicListRecords(did, collection, 100, cursor) else api.listRecords("Bearer $token", did, collection, 100, cursor)
            if (!resp.isSuccessful) error("$collection ${resp.code()}: ${errorBodyText(resp).take(120)}")
            val body = resp.body() ?: break
            for (rec in body.records) {
                val value = rec.value?.takeIf { it.isJsonObject }?.toKx() as? kotlinx.serialization.json.JsonObject ?: continue
                out += rec.uri to value
            }
            cursor = body.cursor?.takeIf { body.records.isNotEmpty() }
        } while (cursor != null && ++pages < maxPages)
        out
    }

    /** Saves one status to [did]'s history; returns its record key. */
    suspend fun addStatusHistory(token: String, did: String, entry: com.mediaviewer.util.StatusHistory.Entry): String = withContext(ioDispatcher) {
        val record = linkedMapOf<String, Any>(
            "\$type" to com.mediaviewer.util.StatusHistory.COLLECTION,
            "text" to entry.text,
            "createdAt" to entry.createdAt.ifBlank { com.mediaviewer.platform.nowIsoString() }
        )
        entry.expiresAt?.let { record["expiresAt"] = it }
        if (entry.emoji.isNotEmpty()) record["emoji"] = statusEmojiRecord(entry.emoji)
        val resp = api.createRecord("Bearer $token", BskyCreateRecordRequest(did, com.mediaviewer.util.StatusHistory.COLLECTION, record))
        val body = resp.body() ?: error("Status history ${resp.code()}: ${errorBodyText(resp).take(120)}")
        body.uri.substringAfterLast('/')
    }

    /** Deletes one status from [did]'s history (gone already counts as done). */
    suspend fun deleteStatusHistory(token: String, did: String, rkey: String) = withContext(ioDispatcher) {
        val resp = api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, com.mediaviewer.util.StatusHistory.COLLECTION, rkey))
        if (!resp.isSuccessful && resp.code() != 404) error("Status history ${resp.code()}: ${errorBodyText(resp).take(120)}")
    }

    suspend fun getOwnProfileStyle(token: String, did: String): com.mediaviewer.util.ProfileStyle? = withContext(ioDispatcher) {
        val resp = api.getRecord("Bearer $token", did, com.mediaviewer.util.ProfileStyles.COLLECTION, com.mediaviewer.util.ProfileStyles.RKEY)
        if (!resp.isSuccessful) {
            val text = errorBodyText(resp)
            if (resp.code() == 404 || text.contains("RecordNotFound") || text.contains("not locate record", ignoreCase = true)) return@withContext null
            error("Profile style ${resp.code()}: ${text.take(120)}")
        }
        val value = resp.body()?.value?.takeIf { it.isJsonObject }?.toKx() as? kotlinx.serialization.json.JsonObject
            ?: error("Profile style: unexpected answer")
        parseProfileStyle(value)
    }

    private fun parseProfileStyle(value: kotlinx.serialization.json.JsonObject): com.mediaviewer.util.ProfileStyle {
        fun text(key: String): String? = (value[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        val colors = (value["colors"] as? kotlinx.serialization.json.JsonArray)
            ?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
        // Confetti used to be every supporter's default, and records always
        // carried it — so before styleVersion 2 a "confetti" just means
        // "nothing picked" and reads as "none" (the default now). Any other
        // effect someone picked is kept; confetti picked since is version 2.
        val version = (value["styleVersion"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 1
        val effect = text("effect")
            ?.takeIf { id -> com.mediaviewer.util.ProfileStyles.EFFECTS.any { it.first == id } }
            ?.takeUnless { it == "confetti" && version < 2 } ?: "none"
        // The video banner and icon: ordinary blob refs ({$type: blob, ref: {$link}}).
        fun videoBlob(key: String) = (value[key] as? kotlinx.serialization.json.JsonObject)?.let { blob ->
            val cid = ((blob["ref"] as? kotlinx.serialization.json.JsonObject)?.get("\$link") as? kotlinx.serialization.json.JsonPrimitive)?.content
            val mime = (blob["mimeType"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "video/mp4"
            val size = (blob["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            cid?.takeIf { it.isNotBlank() }?.let { com.mediaviewer.util.BannerVideo(it, mime, size) }
        }
        fun stillOf(key: String) = (value[key] as? kotlinx.serialization.json.JsonObject)?.let { blob ->
            val cid = ((blob["ref"] as? kotlinx.serialization.json.JsonObject)?.get("\$link") as? kotlinx.serialization.json.JsonPrimitive)?.content
            val mime = (blob["mimeType"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            val size = (blob["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            cid?.takeIf { it.isNotBlank() && mime.startsWith("image/") }?.let { it to size }
        }
        val video = videoBlob("bannerVideo")?.let { v -> stillOf("bannerStill")?.let { (c, n) -> v.copy(still = c, stillSize = n) } ?: v }
        val iconVideo = videoBlob("iconVideo")?.let { v -> stillOf("iconStill")?.let { (c, n) -> v.copy(still = c, stillSize = n) } ?: v }
        val status = (value["status"] as? kotlinx.serialization.json.JsonObject)?.let { st ->
            fun field(k: String) = (st[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
            field("text")?.takeIf { it.isNotBlank() }?.let {
                com.mediaviewer.util.ProfileStatus(
                    it.take(com.mediaviewer.ui.STATUS_MAX_LENGTH), field("createdAt").orEmpty(), field("expiresAt"),
                    emoji = parseStatusEmoji(st["emoji"])
                )
            }
        }
        return com.mediaviewer.util.ProfileStyle(
            squareIcon = text("iconShape") == "square",
            effect = effect,
            colorA = hexToColor(colors.getOrNull(0)),
            colorB = hexToColor(colors.getOrNull(1)),
            bannerVideo = video,
            status = status,
            iconVideo = iconVideo
        )
    }

    /**
     * A video banner, uploaded straight to your own PDS (no video service:
     * it's only ever played back from the blob, muted and looping). Resized
     * to at most 1080p and stripped of personal metadata first, like posts.
     * Referenced from the profile-style record, so the PDS keeps it.
     */
    suspend fun uploadBannerVideo(token: String, context: PlatformContext, uri: PlatformUri): Result<com.mediaviewer.util.BannerVideo> = withContext(ioDispatcher) {
        runCatching {
            val sized = runCatching { MediaBridge.prepareVideoForUpload(context, uri) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(uri)
            val clean = runCatching { MediaBridge.scrubVideoForUpload(context, sized) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(sized)
            val mime = if (sized != uri) "video/mp4" else (MediaBridge.mimeTypeOf(context, uri) ?: "video/mp4")
            val resp = api.uploadBlob("Bearer $token", mime, MediaBridge.videoUploadBody(context, clean, mime))
            if (!resp.isSuccessful) error("Upload failed (${resp.code()}): ${errorBodyText(resp).take(140)}")
            val blob = resp.body()?.blob ?: error("Upload failed: no blob")
            if (blob.size > com.mediaviewer.ui.BANNER_VIDEO_MAX_BYTES) error("That video is too big for your profile (max ${com.mediaviewer.ui.BANNER_VIDEO_MAX_BYTES / 1_000_000} MB). Try a shorter one.")
            // Its first frame, small, as a still shown until the video draws.
            // (Without one, it's as before.)
            val still = runCatching {
                val frames = MediaBridge.videoFrames(context, clean, 640, 1, 0.2)
                val first = frames.frames.firstOrNull() ?: return@runCatching null
                val png = com.mediaviewer.ui.theme.encodePng(com.mediaviewer.ui.theme.imageBitmapOf(first, frames.width, frames.height))
                val up = api.uploadBlob("Bearer $token", "image/png", png.toRequestBody("image/png".toMediaType()))
                up.body()?.blob?.takeIf { up.isSuccessful }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            com.mediaviewer.util.BannerVideo(blob.ref.link, blob.mimeType.ifBlank { mime }, blob.size, still = still?.ref?.link, stillSize = still?.size ?: 0L)
        }
    }

    /** Writes (or, when everything is back to default, removes) your own. */
    suspend fun saveProfileStyle(token: String, did: String, style: com.mediaviewer.util.ProfileStyle): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            if (style.isDefault) {
                // Nothing customized: no record needed at all.
                api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, com.mediaviewer.util.ProfileStyles.COLLECTION, com.mediaviewer.util.ProfileStyles.RKEY))
                return@runCatching
            }
            val record = LinkedHashMap<String, Any>()
            record["\$type"] = com.mediaviewer.util.ProfileStyles.COLLECTION
            record["iconShape"] = if (style.squareIcon) "square" else "circle"
            record["effect"] = style.effect
            record["styleVersion"] = 2
            val a = style.colorA
            val b = style.colorB
            if (a != null && b != null) record["colors"] = listOf(colorToHex(a), colorToHex(b))
            style.bannerVideo?.let { v ->
                record["bannerVideo"] = mapOf("\$type" to "blob", "ref" to mapOf("\$link" to v.cid), "mimeType" to v.mimeType, "size" to v.size)
                v.still?.let { record["bannerStill"] = mapOf("\$type" to "blob", "ref" to mapOf("\$link" to it), "mimeType" to "image/png", "size" to v.stillSize) }
            }
            style.iconVideo?.let { v ->
                v.still?.let { record["iconStill"] = mapOf("\$type" to "blob", "ref" to mapOf("\$link" to it), "mimeType" to "image/png", "size" to v.stillSize) }
                record["iconVideo"] = mapOf("\$type" to "blob", "ref" to mapOf("\$link" to v.cid), "mimeType" to v.mimeType, "size" to v.size)
            }
            style.status?.let { st ->
                record["status"] = buildMap<String, Any> {
                    put("text", st.text)
                    put("createdAt", st.createdAt.ifBlank { com.mediaviewer.platform.nowIsoString() })
                    st.expiresAt?.let { put("expiresAt", it) }
                    if (st.emoji.isNotEmpty()) put("emoji", statusEmojiRecord(st.emoji))
                }
            }
            record["updatedAt"] = com.mediaviewer.platform.nowIsoString()
            val resp = api.putRecord(
                "Bearer $token",
                BskyPutRecordRequest(did, com.mediaviewer.util.ProfileStyles.COLLECTION, com.mediaviewer.util.ProfileStyles.RKEY, record, validate = false)
            )
            if (!resp.isSuccessful) error("Saving failed (${resp.code()}): ${errorBodyText(resp).take(140)}")
            // Read straight back, so a save that didn't stick says so.
            val check = runCatching { getOwnProfileStyle(token, did) }
            if (check.isSuccess && check.getOrNull() == null) error("Saved, but the server doesn't have it. Try again.")
        }
    }

    // ── Archive (supporters) ────────────────────────────────────────────
    // Archiving copies a post's record and every file it has into the
    // app's private storage and then deletes it from the PDS; nothing about
    // an archived post is kept online. "Add to Profile" uploads the files
    // again and writes the very same record back under the same record key,
    // so the post returns with its link, its date and its place in the
    // profile.

    private fun blobExtension(mimeType: String): String = when {
        mimeType.contains("jpeg") || mimeType.contains("jpg") -> "jpg"
        mimeType.contains("png") -> "png"
        mimeType.contains("webp") -> "webp"
        mimeType.contains("gif") -> "gif"
        mimeType.contains("quicktime") -> "mov"
        mimeType.contains("webm") -> "webm"
        mimeType.startsWith("video/") -> "mp4"
        else -> "bin"
    }

    /** Every blob [el] points at, in the order they appear. */
    private fun collectBlobs(el: kotlinx.serialization.json.JsonElement, into: MutableList<com.mediaviewer.util.ArchivedBlob>) {
        when (el) {
            is kotlinx.serialization.json.JsonObject -> {
                val type = (el["\$type"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                val link = ((el["ref"] as? kotlinx.serialization.json.JsonObject)?.get("\$link") as? kotlinx.serialization.json.JsonPrimitive)?.content
                if (type == "blob" && !link.isNullOrBlank()) {
                    into += com.mediaviewer.util.ArchivedBlob(
                        cid = link,
                        mimeType = (el["mimeType"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty(),
                        size = (el["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                    )
                } else el.values.forEach { collectBlobs(it, into) }
            }
            is kotlinx.serialization.json.JsonArray -> el.forEach { collectBlobs(it, into) }
            else -> {}
        }
    }

    /** [el] with every blob in [replacements] (by CID) swapped for the
     *  blob the PDS just handed back for the same file. */
    private fun replaceBlobs(
        el: kotlinx.serialization.json.JsonElement, replacements: Map<String, kotlinx.serialization.json.JsonElement>
    ): kotlinx.serialization.json.JsonElement = when (el) {
        is kotlinx.serialization.json.JsonObject -> {
            val type = (el["\$type"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            val link = ((el["ref"] as? kotlinx.serialization.json.JsonObject)?.get("\$link") as? kotlinx.serialization.json.JsonPrimitive)?.content
            if (type == "blob" && link != null && replacements.containsKey(link)) replacements.getValue(link)
            else kotlinx.serialization.json.JsonObject(el.mapValues { replaceBlobs(it.value, replacements) })
        }
        is kotlinx.serialization.json.JsonArray -> kotlinx.serialization.json.JsonArray(el.map { replaceBlobs(it, replacements) })
        else -> el
    }

    /** One post's record and every file it points at, saved under [folder]
     *  on this device (nothing is deleted from the PDS here). */
    private suspend fun saveRecordForArchive(
        token: String, did: String, context: PlatformContext, rkey: String, folder: String
    ): Pair<kotlinx.serialization.json.JsonElement, List<com.mediaviewer.util.ArchivedBlob>> {
        val existing = api.getRecord("Bearer $token", did, "app.bsky.feed.post", rkey)
        val value = existing.body()?.value?.takeIf { it.isJsonObject }?.toKx()
            ?: error("Couldn't read the post (${existing.code()})")
        val refs = ArrayList<com.mediaviewer.util.ArchivedBlob>()
        collectBlobs(value, refs)
        val saved = ArrayList<com.mediaviewer.util.ArchivedBlob>()
        for (ref in refs.distinctBy { it.cid }) {
            val url = BlueskyBlobResolver.resolveBlobUrl(did, ref.cid)
            val file = com.mediaviewer.platform.PrivateFiles.download(context, url, folder, ref.cid + "." + blobExtension(ref.mimeType))
                ?: error("Couldn't save the post's media to this device")
            saved += ref.copy(file = file)
        }
        return value to saved
    }

    /** Your own replies under [uri], and yours under those, all the way
     *  down (a reply by someone else ends that branch): the self-thread
     *  chains hanging off the post. Parents before their replies. */
    private suspend fun ownRepliesUnder(token: String, did: String, uri: String): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        // A thread read only reaches so deep (the AppView cuts a long chain
        // short — a 40-post chain came back as 10), so wherever one of your
        // replies has replies the read didn't include, it's read again from
        // there, until the whole chain is in.
        val pending = ArrayDeque<String>().apply { add(uri) }
        var reads = 0
        while (pending.isNotEmpty() && reads < 60) {
            val from = pending.removeFirst()
            reads++
            val root = runCatching { api.getPostThread("Bearer $token", from, 1000).body()?.thread }.getOrNull() ?: continue
            fun walk(view: BskyThreadView) {
                val replies = view.replies.orEmpty()
                val mine = replies.mapNotNull { r -> r.post?.takeIf { it.author.did == did && it.uri.isNotBlank() }?.let { r to it } }
                for ((r, post) in mine) {
                    if (!seen.add(post.uri)) continue
                    out += post.uri
                    if (r.replies.isNullOrEmpty() && (post.replyCount ?: 0) > 0) pending.addLast(post.uri) else walk(r)
                }
            }
            walk(root)
        }
        return out
    }

    /**
     * Archives [item] (one of your own posts) together with your own replies
     * under it and theirs (see [ownRepliesUnder]), all kept under the one
     * post, so adding it back brings the whole chain back as it was. Posts
     * are only deleted from the PDS after every record and every file has
     * been saved on the device — if anything can't be saved, nothing is
     * deleted. The deletes go in batches, replies first.
     *
     * (Likes, reposts and other people's replies are records in their own
     * accounts, pointing at the post's address. Deleting the post doesn't
     * delete them, and the post goes back at the same address, so they
     * count for it again once it's back.)
     */
    suspend fun archivePost(
        token: String, did: String, context: PlatformContext, item: MediaItem
    ): Result<com.mediaviewer.util.ArchivedPost> = withContext(ioDispatcher) {
        runCatching {
            val rkey = item.postUri.substringAfterLast('/')
            val folder = com.mediaviewer.util.PostArchive.FOLDER + "/" + did.replace(':', '_') + "/" + rkey
            val value: kotlinx.serialization.json.JsonElement
            val saved: List<com.mediaviewer.util.ArchivedBlob>
            var poster: String? = null
            val thread = ArrayList<com.mediaviewer.util.ArchivedPost>()
            try {
                val (v, b) = saveRecordForArchive(token, did, context, rkey, folder)
                value = v; saved = b
                // A video's cover picture isn't part of the post itself;
                // a copy is kept so the archived post still has one.
                if (item.isVideo && item.thumbUrl.startsWith("http")) {
                    poster = com.mediaviewer.platform.PrivateFiles.download(context, item.thumbUrl, folder, "poster.jpg")
                }
                // (If the thread can't be read, the post alone is archived.)
                val replies = runCatching { ownRepliesUnder(token, did, item.postUri) }.getOrDefault(emptyList())
                for (uri in replies) {
                    val childKey = uri.substringAfterLast('/')
                    val (cv, cb) = saveRecordForArchive(token, did, context, childKey, "$folder/$childKey")
                    thread += com.mediaviewer.util.ArchivedPost(
                        rkey = childKey, did = did, uri = uri,
                        archivedAt = com.mediaviewer.platform.currentTimeMillis(),
                        record = cv.toString(), blobs = cb
                    )
                }
            } catch (e: Throwable) {
                com.mediaviewer.platform.PrivateFiles.deleteFolder(context, folder)
                throw e
            }

            val images = saved.filter { it.mimeType.startsWith("image/") }
            val video = saved.firstOrNull { it.mimeType.startsWith("video/") }
            var local = item.copy(
                id = com.mediaviewer.util.PostArchive.ID_PREFIX + did + "/" + rkey,
                feedContext = null, likeUri = null, repostUri = null, bookmarkUri = null,
                isLiked = false, isReposted = false, isBookmarked = false,
                sentByAuthor = null, sentByMessage = "", sentByConvoId = null, sentByIsRepost = false
            )
            when {
                video != null -> local = local.copy(
                    videoPlaylistUrl = video.file, mediaUrl = poster ?: "", thumbUrl = poster ?: "", taggingUrl = ""
                )
                local.textshotImageUrl.isNotBlank() && images.isNotEmpty() -> local = local.copy(textshotImageUrl = images[0].file)
                local.mediaGroup.isNotEmpty() && images.size >= local.mediaGroup.size -> local = local.copy(
                    mediaUrl = images[0].file, thumbUrl = images[0].file, taggingUrl = "",
                    mediaGroup = local.mediaGroup.mapIndexed { i, g -> g.copy(mediaUrl = images[i].file, thumbUrl = images[i].file) }
                )
                images.isNotEmpty() && local.mediaUrl.isNotBlank() && !local.isVideo -> local = local.copy(
                    mediaUrl = images[0].file, thumbUrl = images[0].file, taggingUrl = ""
                )
            }

            // Everything is on the device: now it can leave the PDS — the
            // deepest replies first, the post itself last.
            val keys = thread.map { it.rkey }.reversed() + rkey
            for ((i, batch) in keys.chunked(50).withIndex()) {
                val del = api.applyWrites("Bearer $token", BskyApplyWritesRequest(did, batch.map { k ->
                    mapOf("\$type" to "com.atproto.repo.applyWrites#delete", "collection" to "app.bsky.feed.post", "rkey" to k)
                }))
                if (!del.isSuccessful) {
                    // Nothing deleted yet: the device copy goes too, and
                    // nothing changed. Part-way through, the archive is
                    // kept (it's the only copy of what did go); what's
                    // still up is skipped when it's added back.
                    if (i == 0) {
                        com.mediaviewer.platform.PrivateFiles.deleteFolder(context, folder)
                        error("Couldn't remove the post from your profile (${del.code()})")
                    }
                    break
                }
            }
            com.mediaviewer.util.ArchivedPost(
                rkey = rkey, did = did, uri = item.postUri,
                archivedAt = com.mediaviewer.platform.currentTimeMillis(),
                record = value.toString(), blobs = saved, item = local, thread = thread
            )
        }
    }

    /**
     * "Add to Profile": uploads an archived post's files again and writes
     * its record back under the same record key. The same bytes give the
     * same blobs, so the record goes back exactly as it was.
     */
    suspend fun restoreArchivedPost(
        token: String, did: String, context: PlatformContext, post: com.mediaviewer.util.ArchivedPost
    ): Result<BskyRef> = withContext(ioDispatcher) {
        runCatching {
            // The post first, then its own replies (parents before replies),
            // so the chain goes back exactly as it was.
            val ref = restoreOne(token, did, context, post)
            for (reply in post.thread) restoreOne(token, did, context, reply)
            ref
        }
    }

    /** One archived record back up (see [restoreArchivedPost]). One that's
     *  already there (an archive that only partly came down, or a retry)
     *  is left as it is. */
    private suspend fun restoreOne(
        token: String, did: String, context: PlatformContext, post: com.mediaviewer.util.ArchivedPost
    ): BskyRef {
        run {
            val there = runCatching { api.getRecord("Bearer $token", did, "app.bsky.feed.post", post.rkey) }.getOrNull()
            val cid = there?.takeIf { it.isSuccessful }?.body()?.cid
            if (!cid.isNullOrBlank()) return BskyRef(post.uri, cid)
        }
        return run {
            val record = StellarJson.default.parseToJsonElement(post.record) as? kotlinx.serialization.json.JsonObject
                ?: error("This archived post can't be read")
            val replacements = HashMap<String, kotlinx.serialization.json.JsonElement>()
            for (blob in post.blobs) {
                if (com.mediaviewer.platform.PrivateFiles.size(context, blob.file) <= 0L) error("One of this post's files is missing from this device")
                val mime = blob.mimeType.ifBlank { "application/octet-stream" }
                // Sent from memory when it fits (pictures always do): the
                // length is known up front, which every PDS wants.
                // Personal metadata comes out on the way back up too
                // (MetadataScrub) — the record is pointed at whatever the
                // new upload gives, so the bytes may change.
                val isVideo = mime.startsWith("video/")
                val size = com.mediaviewer.platform.PrivateFiles.size(context, blob.file)
                val bytes = if (!isVideo && size <= 64L * 1024 * 1024)
                    com.mediaviewer.platform.PrivateFiles.read(context, blob.file)?.let { com.mediaviewer.util.MetadataScrub.image(it) } else null
                val body = bytes?.toRequestBody(mime.toMediaType()) ?: run {
                    val original = com.mediaviewer.platform.LocalPlatform.parseUri(blob.file)
                    val clean = if (isVideo) runCatching { MediaBridge.scrubVideoForUpload(context, original) }.getOrDefault(original) else original
                    MediaBridge.videoUploadBody(context, clean, mime)
                }
                val resp = kotlinx.coroutines.withTimeoutOrNull(if (mime.startsWith("video/")) 600_000L else 120_000L) {
                    api.uploadBlob("Bearer $token", mime, body)
                } ?: error("Uploading took too long. Check your connection and try again.")
                val uploaded = resp.body()?.blob ?: error("Upload failed (${resp.code()}): ${errorBodyText(resp).take(140)}")
                replacements[blob.cid] = StellarJson.default.encodeToJsonElement(BskyBlob.serializer(), uploaded)
            }
            val restored = replaceBlobs(record, replacements)
            val resp = api.applyWrites("Bearer $token", BskyApplyWritesRequest(did, listOf(
                mapOf("\$type" to "com.atproto.repo.applyWrites#create", "collection" to "app.bsky.feed.post", "rkey" to post.rkey, "value" to restored)
            )))
            if (!resp.isSuccessful) error("Couldn't add the post back (${resp.code()}): ${errorBodyText(resp).take(160)}")
            val cid = runCatching {
                resp.body()?.getAsJsonArray("results")?.mapNotNull { r -> runCatching { r.asJsonObject.get("cid")?.asString }.getOrNull() }?.lastOrNull()
            }.getOrNull().orEmpty()
            BskyRef(post.uri, cid)
        }
    }

    /** Deletes an archived post for good (its files and its entry). */
    fun discardArchivedPost(context: PlatformContext, post: com.mediaviewer.util.ArchivedPost) {
        com.mediaviewer.platform.PrivateFiles.deleteFolder(context, com.mediaviewer.util.PostArchive.FOLDER + "/" + post.did.replace(':', '_') + "/" + post.rkey)
        com.mediaviewer.util.PostArchive.remove(post)
    }

    /** Posts a self-thread: each entry's images are uploaded and attached to
     *  that entry, and each post after the first replies to the previous one
     *  (root always the first post) — a standard Bluesky self-thread. Stops
     *  and returns whatever succeeded so far if any step fails, since partial
     *  threads still need to be visible to the caller/person rather than
     *  silently vanishing. */
    suspend fun createThread(
        token: String, did: String, context: com.mediaviewer.platform.PlatformContext,
        posts: List<ThreadPostToSend>,
        selfLabels: List<String> = emptyList(),
        emojiStore: com.mediaviewer.util.EmojiStore? = null
    ): Result<List<BskyRef>> = withContext(ioDispatcher) {
        runCatching {
        val created = mutableListOf<BskyRef>()
        var root: BskyRef? = null
        try {
            for (post in posts) {
                val reply = root?.let { r -> BskyReplyRef(root = r, parent = created.last()) }
                val ref = if (post.video != null) {
                    // A video post inside the thread goes through the very
                    // same upload + embed path as a stand-alone video post
                    // (thumbnail splice, alt text, aspect ratio, GIF handling).
                    val uploaded = uploadedVideoFor(token, did, context, post.video, post.videoThumbnail)
                    createPost(
                        token, did, post.text, emptyList(), reply, selfLabels = selfLabels, emojiStore = emojiStore,
                        embedOverride = buildVideoEmbed(uploaded, post.videoAlt)
                    ).getOrElse { throw it }
                } else {
                    val images = uploadImageBlobs(token, context, post.images)
                    createPost(token, did, post.text, images, reply, imageAlts = post.imageAlts, selfLabels = selfLabels, emojiStore = emojiStore).getOrElse { throw it }
                }
                if (root == null) root = ref
                created += ref
            }
        } finally {
            if (posts.any { it.video != null }) {
                pendingVideo = null
                com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.IDLE)
            }
        }
        created
    }
    }

    /** One post's worth of content + already-resolved local media, ready to
     *  send — the network-layer counterpart of ComposePostScreen's
     *  ThreadPostDraft (which carries raw content:// Uris instead). */
    data class ThreadPostToSend(
        val text: String, val images: List<com.mediaviewer.platform.PlatformUri> = emptyList(),
        /** Alt text per picture, by index. */
        val imageAlts: List<String> = emptyList(),
        /** A video on this post (instead of pictures), with its optional
         *  custom thumbnail and alt text. */
        val video: com.mediaviewer.platform.PlatformUri? = null,
        val videoThumbnail: com.mediaviewer.platform.PlatformUri? = null,
        val videoAlt: String = ""
    )

    /** Renders [text] to a transparent-background/white-text square PNG
     *  (same fit-to-frame layout ComposePostScreen's live preview uses),
     *  uploads it, and posts it as a single-image post — the network side of
     *  Textshot mode. Item 10: tagged with a recognizable alt-text prefix
     *  ("A textshot post reading: ...") so RaccNet Pocket can tell a
     *  Textshot image apart from a regular attached image when loading a
     *  profile, and show it in the Text Post tab instead of Images — see
     *  isTextshotAltText/textshotTextFromAlt below. */
    suspend fun createTextshotPost(token: String, did: String, textshotBitmap: com.mediaviewer.platform.PlatformBitmap, textshotText: String, selfLabels: List<String> = emptyList(), hasEmoji: Boolean = false, postText: String = "", emojiStore: com.mediaviewer.util.EmojiStore? = null): Result<BskyRef> =
        withContext(ioDispatcher) {
            runCatching {
                val bytes = MediaBridge.encodePng(textshotBitmap)
                val body = bytes.toRequestBody("image/png".toMediaType())
                val resp = api.uploadBlob("Bearer $token", "image/png", body)
                val blob = resp.body()?.blob ?: error("uploadBlob ${resp.code()}: ${resp.errorBody()?.string()}")
                val alt = (if (hasEmoji) TEXTSHOT_EMOJI_ALT_PREFIX else TEXTSHOT_ALT_PREFIX) + textshotText
                // postText: the separate text typed above the Textshot (hashtags, a caption…).
                createPost(token, did, postText, listOf(UploadedImage(blob, MediaBridge.bitmapWidth(textshotBitmap), MediaBridge.bitmapHeight(textshotBitmap))), imageAlts = listOf(alt), selfLabels = selfLabels, emojiStore = emojiStore).getOrElse { throw it }
            }
        }

    // ── Video posts ─────────────────────────────────────────────────────
    // The upload starts the moment a video is attached in the composer
    // (prepareVideoUpload), the way Bluesky's own app does it, so by the
    // time Post is tapped the video is usually uploaded and processed
    // already and posting is just writing the record.

    /** A video on its way to (or already on) Bluesky. */
    private class PendingVideo(val key: String) {
        lateinit var job: kotlinx.coroutines.Deferred<UploadedVideo>
        @kotlin.concurrent.Volatile var failed = false
    }
    /** [isGif]: it was a GIF — posted with presentation "gif", which is how
     *  Bluesky marks an uploaded GIF so every app plays it like one
     *  (looping, silent, no controls). */
    private class UploadedVideo(val blob: BskyBlob, val width: Int, val height: Int, val isGif: Boolean = false)

    private val videoScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + ioDispatcher)
    @kotlin.concurrent.Volatile private var pendingVideo: PendingVideo? = null

    private fun videoKey(did: String, video: PlatformUri, thumbnail: PlatformUri?): String = "$did|$video|${thumbnail ?: ""}"

    /** Starts uploading [videoUri] now. Calling it again for the same video
     *  and thumbnail does nothing; a different one replaces the upload. */
    fun prepareVideoUpload(token: String, did: String, context: PlatformContext, videoUri: PlatformUri, thumbnailUri: PlatformUri?) {
        val key = videoKey(did, videoUri, thumbnailUri)
        val current = pendingVideo
        if (current != null && current.key == key && !current.failed) return
        current?.job?.cancel()
        com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.UPLOADING)
        val pending = PendingVideo(key)
        pending.job = videoScope.async {
            try {
                uploadVideo(token, did, context, videoUri, thumbnailUri).also {
                    if (pendingVideo === pending) com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.READY)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                pending.failed = true
                if (pendingVideo === pending) com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.FAILED, e.message ?: "Upload failed")
                throw e
            }
        }
        pendingVideo = pending
    }

    /** The composer closed without posting (or the video was removed). */
    fun cancelVideoUpload() {
        pendingVideo?.job?.cancel()
        pendingVideo = null
        com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.IDLE)
    }

    /**
     * Gets one video onto Bluesky and returns its blob.
     *
     * First choice is Bluesky's video service (video.bsky.app): it takes the
     * file, transcodes it straight away and hands back a blob that plays
     * the moment the post is up. If that route fails for any reason, the
     * file is uploaded directly to the account's own PDS instead — the same
     * blob upload pictures use — and Bluesky processes it when the post is
     * first viewed. Either way the post goes through.
     */
    private suspend fun uploadVideo(
        token: String, did: String, context: PlatformContext, videoUri: PlatformUri, thumbnailUri: PlatformUri?
    ): UploadedVideo {
        animatedGif(context, videoUri)?.let { gif -> return uploadGif(token, did, context, gif, thumbnailUri) }
        val fromGif = com.mediaviewer.util.GifPick.wasGif(videoUri)
        // See VideoThumbnailStitcher's header comment — this is the only
        // way a custom thumbnail actually shows up on Bluesky, since the
        // platform always shows frame 0 as the thumbnail. Falls back to the
        // original video untouched if splicing fails for any reason (a
        // missing thumbnail beats a failed post).
        // First, within Bluesky's limits: a 4K or very large video is
        // re-encoded to 1080p H.264 (see VideoCompressor) — it was the big,
        // high-quality videos that failed to upload.
        com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.PREPARING)
        com.mediaviewer.util.VideoUpload.thumbnailFailed = false
        val sizedUri = runCatching { MediaBridge.prepareVideoForUpload(context, videoUri) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .getOrDefault(videoUri)
        val stitchedUri = if (thumbnailUri != null) {
            runCatching { MediaBridge.stitchVideoThumbnail(context, sizedUri, thumbnailUri) }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    com.mediaviewer.platform.Log.e("BlueskyRepository", "Custom thumbnail couldn't be added — posting without it", it)
                    com.mediaviewer.util.VideoUpload.thumbnailFailed = true
                }
                .getOrDefault(sizedUri)
        } else sizedUri
        // Last: personal metadata out (location, phone, dates — see
        // MetadataScrub), whatever the steps above did or didn't do.
        val uploadUri = runCatching { MediaBridge.scrubVideoForUpload(context, stitchedUri) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .getOrDefault(stitchedUri)
        // Re-encoding/stitching always writes an mp4, so the original URI's
        // declared type (mov, etc.) no longer applies then.
        val mimeType = if (stitchedUri != videoUri) "video/mp4" else (MediaBridge.mimeTypeOf(context, videoUri) ?: "video/mp4")
        val (videoW, videoH) = runCatching { videoDimensions(context, uploadUri) }.getOrDefault(0 to 0)
        com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.UPLOADING)

        val viaService = runCatching { uploadVideoThroughService(token, did, context, uploadUri, mimeType) }
        viaService.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        val blob = viaService.getOrNull() ?: run {
            com.mediaviewer.platform.Log.e("BlueskyRepository", "Video service upload failed — uploading to the PDS instead", viaService.exceptionOrNull())
            com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.UPLOADING)
            val resp = api.uploadBlob("Bearer $token", mimeType, MediaBridge.videoUploadBody(context, uploadUri, mimeType))
            resp.body()?.blob ?: error(
                "Video upload failed (${viaService.exceptionOrNull()?.message ?: "video service"}; PDS ${resp.code()}: ${errorBodyText(resp).take(140)})"
            )
        }
        return UploadedVideo(blob, videoW, videoH, isGif = fromGif)
    }

    /** True for a video, or a GIF that moves (more than one frame). */
    suspend fun isMotionMedia(context: PlatformContext, uri: PlatformUri): Boolean {
        val type = MediaBridge.mimeTypeOf(context, uri)?.lowercase().orEmpty()
        if (type.startsWith("video/")) return true
        return animatedGif(context, uri) != null
    }

    /** The file's bytes when it's an animated GIF (going by its contents,
     *  not its name or reported type); null otherwise. */
    private suspend fun animatedGif(context: PlatformContext, uri: PlatformUri): ByteArray? = withContext(ioDispatcher) {
        val type = MediaBridge.mimeTypeOf(context, uri)?.lowercase().orEmpty()
        if (type.startsWith("video/")) return@withContext null
        val bytes = runCatching { MediaBridge.readBytes(context, uri) }.getOrNull() ?: return@withContext null
        bytes.takeIf { com.mediaviewer.util.GifInfo.isAnimated(it) }
    }

    /**
     * An animated GIF, the way Bluesky takes GIFs: as a looping video. It's
     * turned into an mp4 here first (same frames and timing — see
     * util/GifVideo) and uploaded like any video, so it never depends on
     * the video service accepting GIF files. Only if that conversion can't
     * be done on this phone is the GIF itself sent to the video service
     * (which converts GIFs too). It's never posted as a still picture.
     * The post keeps the GIF's exact shape.
     */
    private suspend fun uploadGif(
        token: String, did: String, context: PlatformContext, gif: ByteArray, thumbnailUri: PlatformUri?
    ): UploadedVideo {
        val (gw, gh) = com.mediaviewer.util.GifInfo.size(gif)
        com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.PREPARING)
        val converted = runCatching { MediaBridge.videoFromGif(context, gif) }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                com.mediaviewer.platform.Log.e("BlueskyRepository", "GIF → video failed; sending the GIF to the video service", it)
            }
            .getOrNull()
        val uploaded = if (converted != null) {
            uploadVideo(token, did, context, converted, thumbnailUri)
        } else {
            com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.UPLOADING)
            val blob = runCatching {
                val file = com.mediaviewer.platform.PrivateFiles.write(context, "gif_upload", "upload.gif", gif) ?: error("Couldn't read the GIF")
                uploadVideoThroughService(token, did, context, com.mediaviewer.platform.LocalPlatform.parseUri(file), "image/gif")
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrElse { error("This GIF couldn't be uploaded (${it.message})") }
            UploadedVideo(blob, gw, gh, isGif = true)
        }
        return if (gw > 0 && gh > 0) UploadedVideo(uploaded.blob, gw, gh, isGif = true)
        else UploadedVideo(uploaded.blob, uploaded.width, uploaded.height, isGif = true)
    }

    private suspend fun uploadVideoThroughService(
        token: String, did: String, context: PlatformContext, uploadUri: PlatformUri, mimeType: String
    ): BskyBlob {
        // The service-auth token has to be minted FOR the account's real
        // PDS (video.bsky.app uses it to put the finished blob there), not
        // the bsky.social entryway — resolve it from the DID document (the
        // same lookup DMs use) and ask that PDS directly.
        ensureChatApi(did)
        val realPdsHost = resolvedPdsEndpoint?.let { runCatching { com.mediaviewer.platform.uriHost(it) }.getOrNull() } ?: currentPdsHost()
        val authResp = chatApi.getServiceAuth(
            "Bearer $token",
            aud = "did:web:$realPdsHost",
            lxm = "com.atproto.repo.uploadBlob",
            exp = (com.mediaviewer.platform.currentTimeMillis() / 1000) + 60 * 30
        )
        val serviceToken = authResp.body()?.token
            ?: error("Couldn't authorize the upload (${authResp.code()}: ${errorBodyText(authResp)})")

        val fileName = "stellar-${com.mediaviewer.platform.currentTimeMillis()}.mp4"
        // Streamed from disk instead of read into one byte array — a long
        // video no longer has to fit in memory at once.
        val body = MediaBridge.videoUploadBody(context, uploadUri, mimeType)
        val uploadResp = videoApi.uploadVideo("Bearer $serviceToken", mimeType, did, fileName, body)
        val uploadJson = runCatching {
            (if (uploadResp.isSuccessful) uploadResp.body()?.string() else uploadResp.errorBody()?.string())
                ?.let { com.mediaviewer.json.JsonParser.parseString(it).asJsonObject }
        }.getOrNull()
        // The service answers with { jobStatus: {...} } (the lexicon's
        // shape; older builds sent the job status bare), and with 409
        // "already_exists" + the existing jobId when this exact video was
        // uploaded before — which is fine, that job's blob is reusable.
        val jobJson = uploadJson?.getAsJsonObject("jobStatus") ?: uploadJson
        val jobId = jobJson?.get("jobId")?.takeIf { it.isJsonPrimitive }?.asString
        if (jobId.isNullOrBlank()) {
            val msg = uploadJson?.get("message")?.takeIf { it.isJsonPrimitive }?.asString
                ?: uploadJson?.get("error")?.takeIf { it.isJsonPrimitive }?.asString
            error("${uploadResp.code()}${if (msg != null) ": $msg" else ""}")
        }
        com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.PROCESSING)
        var jobStatus: BskyJobStatus? = runCatching {
            jobJson?.let { StellarJson.default.decodeFromJsonElement(BskyJobStatus.serializer(), it.toKx()) }
        }.getOrNull()
        val deadline = com.mediaviewer.platform.currentTimeMillis() + 10 * 60 * 1000L
        var misses = 0
        while (jobStatus?.blob == null) {
            if (jobStatus?.state == "JOB_STATE_FAILED") error("Processing failed: ${jobStatus?.error ?: jobStatus?.message ?: "unknown error"}")
            if (com.mediaviewer.platform.currentTimeMillis() > deadline) error("Processing timed out")
            // Quick checks at first (short clips finish in a second or two).
            delay(if (misses < 6) 700 else 1500)
            val next = runCatching { videoApi.getJobStatus(jobId).body()?.jobStatus }.getOrNull()
            if (next == null) {
                // The status can't be read at all: don't wait ten minutes on it.
                if (++misses > 20) error("Couldn't read the processing status")
            } else {
                jobStatus = next
                next.progress?.let { com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.PROCESSING, progress = it) }
                if (next.state == "JOB_STATE_COMPLETED" && next.blob == null) error("Processing finished with no video")
            }
        }
        return jobStatus?.blob ?: error("Processing finished with no video")
    }

    /** The uploaded video for [videoUri]: the upload [prepareVideoUpload]
     *  started when there is one for this exact video + thumbnail (waiting
     *  for it if it's still going), otherwise one fresh upload now. Shared by
     *  stand-alone video posts and video posts inside a thread. */
    private suspend fun uploadedVideoFor(
        token: String, did: String, context: PlatformContext, videoUri: PlatformUri, thumbnailUri: PlatformUri?
    ): UploadedVideo {
        val key = videoKey(did, videoUri, thumbnailUri)
        val prepared = pendingVideo?.takeIf { it.key == key && !it.failed }
        return prepared?.let { p -> runCatching { p.job.await() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() }
            // Nothing prepared (or it failed): one fresh try now.
            ?: uploadVideo(token, did, context, videoUri, thumbnailUri)
    }

    /** The app.bsky.embed.video embed for [uploaded]. The aspectRatio is what
     *  makes feed previews render at the right shape instead of square;
     *  unknown dimensions are just left out. */
    private fun buildVideoEmbed(uploaded: UploadedVideo, alt: String): Map<String, Any> {
        val videoEmbed = mutableMapOf<String, Any>("\$type" to "app.bsky.embed.video", "video" to uploaded.blob)
        if (uploaded.width > 0 && uploaded.height > 0) {
            videoEmbed["aspectRatio"] = mapOf("width" to uploaded.width, "height" to uploaded.height)
        }
        if (uploaded.isGif) videoEmbed["presentation"] = "gif"
        alt.trim().take(VIDEO_ALT_MAX).takeIf { it.isNotEmpty() }?.let { videoEmbed["alt"] = it }
        return videoEmbed
    }

    /** Posts a video. Uses the upload started by [prepareVideoUpload] when
     *  there is one for this video (waiting for it if it's still going),
     *  otherwise uploads now. */
    suspend fun createVideoPost(
        token: String, did: String, context: com.mediaviewer.platform.PlatformContext,
        videoUri: com.mediaviewer.platform.PlatformUri, thumbnailUri: com.mediaviewer.platform.PlatformUri? = null,
        title: String, description: String,
        selfLabels: List<String> = emptyList(),
        // Custom emoji (see richTextWithEmoji): the composer's / comment
        // box's emoji library, when the text being posted was typed with
        // it. Null posts exactly as before.
        emojiStore: com.mediaviewer.util.EmojiStore? = null,
        /** The video's alt text (Bluesky's own, on the video embed). */
        alt: String = ""
    ): Result<BskyRef> = withContext(ioDispatcher) {
        runCatching {
            val uploaded = uploadedVideoFor(token, did, context, videoUri, thumbnailUri)

            val text = if (description.isBlank()) title else "$title\n\n$description"
            val videoEmbed = buildVideoEmbed(uploaded, alt)
            val (richWords, richFacets) = richTextWithEmoji(text, emojiStore, did)
            val record = mutableMapOf<String, Any>(
                "\$type" to "app.bsky.feed.post",
                "text" to richWords,
                "embed" to videoEmbed,
                "createdAt" to com.mediaviewer.platform.nowIsoString()
            )
            richFacets.takeIf { it.isNotEmpty() }?.let { record["facets"] = it }
            if (selfLabels.isNotEmpty()) record["labels"] = selfLabelsField(selfLabels)
            val resp = api.createRecord("Bearer $token", BskyCreateRecordRequest(did, "app.bsky.feed.post", record))
            val respBody = resp.body() ?: error("Posting the video failed (${resp.code()}): ${errorBodyText(resp).take(160)}")
            pendingVideo = null
            com.mediaviewer.util.VideoUpload.set(com.mediaviewer.util.VideoUpload.Stage.IDLE)
            BskyRef(respBody.uri, respBody.cid)
        }
    }

    private val videoApi: com.mediaviewer.network.BlueskyVideoApi by lazy { NetworkClient.buildBlueskyVideoApi() }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Returns the (width, height) of the video at [uri], swapping the axes
     *  when rotation metadata says the frame is displayed turned 90/270° so
     *  the ratio describes the displayed frame. Returns (0, 0) when probing
     *  fails — callers treat that as "unknown" and omit aspectRatio. */
    private fun videoDimensions(context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri): Pair<Int, Int> =
        MediaBridge.videoDimensions(context, uri)

    private suspend fun createRecord(token: String, did: String, collection: String, record: Map<String, Any>): Result<String> = runCatching {
        val resp = api.createRecord("Bearer $token", BskyCreateRecordRequest(did, collection, record))
        resp.body()?.uri ?: error("CreateRecord ${resp.code()}")
    }

    /** What's left of a folder that was public (see PublicFolders). */
    suspend fun deletePublicFolder(token: String, did: String, rkey: String): Result<Unit> = withContext(ioDispatcher) {
        deleteRecord(token, did, com.mediaviewer.util.PublicFolders.COLLECTION, rkey)
    }

    /** A profile Home tab feed (see ProfileHome): one plain record each. */
    suspend fun putProfileHomeFeed(token: String, did: String, rkey: String, record: Map<String, Any>): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, com.mediaviewer.util.ProfileHome.COLLECTION, rkey, record, validate = false))
            if (!resp.isSuccessful) error("Home ${resp.code()}: ${errorBodyText(resp).take(120)}")
        }
    }

    suspend fun deleteProfileHomeFeed(token: String, did: String, rkey: String): Result<Unit> = withContext(ioDispatcher) {
        deleteRecord(token, did, com.mediaviewer.util.ProfileHome.COLLECTION, rkey)
    }

    private suspend fun deleteRecord(token: String, did: String, collection: String, rkey: String): Result<Unit> = runCatching {
        val resp = api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, collection, rkey))
        if (!resp.isSuccessful) error("DeleteRecord ${resp.code()}")
    }


    /** Item 12: parses a DM message's raw embed JSON into a lightweight
     *  preview the DM thread can render inline. Only app.bsky.embed.record
     *  (a shared/quoted post — the same shape quote-reposts use elsewhere in
     *  the app) is rendered; other embed kinds (e.g. a shared feed or list)
     *  return null and the bubble just shows plain text. */
    fun parseMessageEmbed(embed: com.mediaviewer.json.JsonElement?): DmEmbeddedPost? {
        if (embed == null || embed.isJsonNull) return null
        return runCatching {
            val parsed = StellarJson.default.decodeFromJsonElement(BskyEmbed.serializer(), embed.toKx())
            if (!parsed.type.contains("record")) return@runCatching null
            val record = parsed.record?.record ?: parsed.record ?: return@runCatching null
            val rawAuthor = record.author ?: return@runCatching null
            val uri = record.uri ?: return@runCatching null
            val quotedEmbed = record.embeds?.firstOrNull()
            // Bug fix: same gallery/carousel handling as parseFeedItem below —
            // a quoted/embedded carousel post's images live under `items`,
            // not `images`, on an app.bsky.embed.gallery#view embed, and
            // each item's thumbnail comes back under "thumbnail" instead of
            // "thumb" (see BskyImageView's comment in Models.kt for the
            // confirmed root cause).
            val quotedImage = quotedEmbed?.takeIf { it.type.contains("images") || it.type.contains("gallery") }
                ?.let { it.images?.firstOrNull() ?: it.items?.firstOrNull() }
            val quotedImageThumb = quotedImage?.let { img ->
                val t = img.thumb
                if (!t.isNullOrBlank()) t else img.thumbnail?.takeIf { it.isNotBlank() } ?: img.fullsize
            }
            val quotedVideo = quotedEmbed?.takeIf { it.type.contains("video") }
            DmEmbeddedPost(
                postUri = uri,
                postCid = record.cid ?: "",
                author = AuthorInfo(
                    did = rawAuthor.did, handle = rawAuthor.handle,
                    displayName = rawAuthor.displayName ?: rawAuthor.handle,
                    avatarUrl = rawAuthor.avatar
                ),
                text = record.value?.text ?: "",
                thumbUrl = quotedVideo?.thumbnail ?: quotedImageThumb,
                isVideo = quotedVideo != null
            )
        }.getOrNull()
    }

    /**
     * A post shared in a DM, as feed items — built only from what the
     * message itself already carries (the shared post's full view rides
     * along in the message embed), so opening it needs no request at all.
     */
    fun sharedPostItems(embed: com.mediaviewer.json.JsonElement?): List<MediaItem> {
        if (embed == null || embed.isJsonNull) return emptyList()
        return runCatching {
            val parsed = StellarJson.default.decodeFromJsonElement(BskyEmbed.serializer(), embed.toKx())
            if (!parsed.type.contains("record")) return@runCatching emptyList()
            val record = parsed.record?.record ?: parsed.record ?: return@runCatching emptyList()
            val author = record.author ?: return@runCatching emptyList()
            val uri = record.uri ?: return@runCatching emptyList()
            val post = BskyPost(
                uri = uri, cid = record.cid ?: "", author = author,
                record = record.value ?: BskyRecord(),
                embed = record.embeds?.firstOrNull(),
                labels = record.labels
            )
            parseFeedItemSafe(BskyFeedItem(post = post))
        }.getOrDefault(emptyList())
    }

    private fun String.rkey() = this.substringAfterLast('/')

    /** The collection segment of an AT-URI (`at://did/collection/rkey`) —
     *  used by [deleteReview] to delete from whichever of REVIEW_COLLECTIONS
     *  a given review record actually lives under. */
    private fun String.collection() = this.removePrefix("at://").split("/").getOrNull(1).orEmpty()

    // Item 18 fix: parseFeedItem() can throw for a single malformed post —
    // most likely a "non-null" String field (e.g. BskyImageView.thumb/
    // fullsize) that Gson actually left null at runtime because the JSON
    // was missing it (Gson bypasses the constructor via Unsafe, so Kotlin's
    // non-null guarantee doesn't actually hold — see item 13's fix for the
    // same class of bug). Every call site below used to run parseFeedItem
    // directly inside .flatMap with no per-item isolation, so one bad post
    // anywhere in a page of ~50 would throw, propagate up through the
    // page's own outer runCatching, and silently fail the ENTIRE page —
    // not just the one bad post. New multi-image (5-10 image) posts are
    // exactly the kind of post most likely to hit an edge case like this,
    // which is why they were disappearing from feeds entirely instead of
    // just being capped/mis-rendered. This wraps each post individually so
    // one bad post is skipped instead of taking its whole page down with it.
    private fun parseFeedItemSafe(item: BskyFeedItem): List<MediaItem> =
        runCatching { parseFeedItem(item) }.getOrDefault(emptyList()).let { list ->
            // Their posts still show; they're just flagged (see MediaItem.authorBlocksViewer).
            if (item.post.author.viewer?.blockedBy == true) list.map { it.copy(authorBlocksViewer = true) } else list
        }.filterNot { com.mediaviewer.util.AdultContentPolicy.filters(it) }.let { list ->
            // Edited in Stellar: carry the edit time and earlier versions.
            val rec = item.post.record
            val edited = rec.stellarEditedAt?.takeIf { it.isNotBlank() }
            list.map { it.copy(editedAt = edited ?: it.editedAt, editHistory = if (edited != null) rec.stellarEditHistory else it.editHistory, createdAt = rec.createdAt, bookmarkCount = item.post.bookmarkCount ?: 0,
                // Custom emoji: the post's facets ride along so the feed
                // can draw the pictures inline. The text stays as posted
                // (with its invisible markers) — surfaces that don't draw
                // emoji show it the way every other Bluesky app does.
                facets = rec.facets) }
        }

    private fun parseFeedItem(item: BskyFeedItem): List<MediaItem> {
        val post   = item.post
        // Blocked either way (you block them, or they block you): never shown
        // anywhere — not as the post's author, and not as whoever reposted it.
        com.mediaviewer.util.BlockedAccounts.noteViewer(post.author.did, post.author.viewer)
        item.reason?.by?.let { com.mediaviewer.util.BlockedAccounts.noteViewer(it.did, it.viewer) }
        if (com.mediaviewer.util.BlockedAccounts.isHidden(post.author.did) ||
            com.mediaviewer.util.BlockedAccounts.isHidden(item.reason?.by?.did)) return emptyList()
        val author = AuthorInfo(
            did          = post.author.did,
            handle       = post.author.handle,
            displayName  = post.author.displayName ?: post.author.handle,
            avatarUrl    = post.author.avatar,
            followingUri = post.author.viewer?.following,
            isFollowing  = post.author.viewer?.following != null,
            followedBy   = post.author.viewer?.followedBy != null
        )
        val text = post.record.text ?: ""
        // Feature request #8: shared across every MediaItem this post
        // produces below (multi-image posts flatten to several MediaItems
        // per post) — labels are a property of the post as a whole.
        val nsfwLabels = post.labels?.mapNotNull { it.value.takeIf(String::isNotBlank) } ?: emptyList()

        // A text-only post (no embed at all, or an embed type we don't render
        // as media, e.g. a link card or a bare quote-post) still deserves a
        // spot in the feed — Big Update #3 — as long as it actually has text.
        fun textOnlyItem(): List<MediaItem> =
            if (text.isBlank()) emptyList() else listOf(
                MediaItem(
                    id = post.cid, mediaUrl = "", thumbUrl = "", isVideo = false,
                    postUri = post.uri, postCid = post.cid, feedContext = item.feedContext,
                    author = author, likeUri = post.viewer?.like, repostUri = post.viewer?.repost,
                    isLiked = post.viewer?.like != null, isReposted = post.viewer?.repost != null,
                    likeCount = post.likeCount ?: 0, replyCount = post.replyCount ?: 0,
                    repostCount = post.repostCount ?: 0, text = text, labels = nsfwLabels,
                    // A Stellar poll: "Poll:" then Q. / A. / B. lines.
                    isPoll = com.mediaviewer.ui.PollFormat.parse(text) != null
                )
            )

        return when (val embed = post.embed) {
            null -> textOnlyItem()
            else -> when {
                // A GIF post: Bluesky sends a GIF as a link card to the GIF
                // (Tenor's, from its GIF picker), not as media. An animated
                // GIF plays as a looping video (Bluesky's own GIF service
                // serves Tenor's as MP4); a plain .gif link is a picture.
                embed.type.contains("external") && embed.external?.uri?.let { isGifLink(it) } == true -> {
                    val ext = embed.external!!
                    val w = Regex("[?&]ww=(\\d+)").find(ext.uri)?.groupValues?.get(1)?.toFloatOrNull()
                    val h = Regex("[?&]hh=(\\d+)").find(ext.uri)?.groupValues?.get(1)?.toFloatOrNull()
                    val ratio = if (w != null && h != null && w > 0f && h > 0f) w / h else null
                    val video = tenorVideoUrl(ext.uri)
                    val still = ext.thumb?.takeIf { it.isNotBlank() } ?: ext.uri
                    listOf(
                        MediaItem(
                            id = post.cid, mediaUrl = if (video != null) still else ext.uri, thumbUrl = still,
                            isVideo = video != null, videoPlaylistUrl = video,
                            postUri = post.uri, postCid = post.cid, feedContext = item.feedContext,
                            author = author, likeUri = post.viewer?.like, repostUri = post.viewer?.repost,
                            isLiked = post.viewer?.like != null, isReposted = post.viewer?.repost != null,
                            likeCount = post.likeCount ?: 0, replyCount = post.replyCount ?: 0,
                            repostCount = post.repostCount ?: 0, text = text, altText = ext.title.orEmpty(),
                            aspectRatio = ratio, labels = nsfwLabels
                        )
                    )
                }
                // Bug fix: Bluesky's 5-10 image "photo carousel" posts (added
                // mid-2026) were falling through to textOnlyItem() below and
                // rendering as text-only, image-less posts. This block used
                // to gate purely on `embed.type.contains("images")`, which
                // assumed every image embed reports a $type string containing
                // that substring. If the carousel's hydrated view ever comes
                // back under a different/new $type while still populating the
                // same `images: [ViewImage]` shape the classic 1-4 image
                // embed uses (the actual on-the-wire failure mode wasn't
                // directly observable without a live carousel post to trace),
                // Bug fix (root cause CONFIRMED this session against a real
                // live app.bsky.feed.getPostThread response for an actual
                // 5-10 image post — see BskyImageView's comment in
                // Models.kt): these posts use a real, distinct
                // "app.bsky.embed.gallery#view" embed (not a soft-raised
                // app.bsky.embed.images#view as previously guessed), with
                // photos under `items` (not `images`) — so the detection
                // logic below (checking type/images/items) was already
                // correct. The actual bug was one level deeper: each
                // gallery photo's thumbnail URL comes back under a DIFFERENT
                // JSON key — "thumbnail" — than the "thumb" key
                // app.bsky.embed.images#view uses for the exact same thing.
                // BskyImageView.thumb is a non-null Kotlin String, so Gson
                // silently left it null for every gallery photo (this app's
                // documented "Gson bypasses constructors" bug class), which
                // the crash-safety filter added earlier this session (to
                // stop that null from throwing when passed into MediaItem's
                // constructor) correctly treated as "unusable" — for EVERY
                // photo in EVERY gallery post, since none of them ever have
                // `thumb` populated. That's why `images` always ended up
                // empty after filtering and the post fell through to
                // text-only: not a crash, not a detection miss, just every
                // single photo failing the same too-strict check. resolvedThumb()
                // below now checks both keys (falling back to the fullsize
                // URL itself as a last resort — still a valid, just
                // unscaled-down, image), and the filter accepts an image as
                // long as EITHER key is present.
                embed.type.contains("images") || embed.type.contains("gallery") ||
                    !embed.images.isNullOrEmpty() || !embed.items.isNullOrEmpty() -> {
                    fun resolvedThumb(img: BskyImageView): String {
                        // Bug fix: must use the null-safe isNullOrBlank()
                        // here, not isNotBlank() — img.thumb is statically
                        // typed as non-null String, but for a gallery photo
                        // it's genuinely null at runtime (see comment
                        // above), and isNotBlank() dereferences its receiver
                        // without a null check, which would throw exactly
                        // the crash this whole fix exists to prevent.
                        val t = img.thumb
                        return if (!t.isNullOrBlank()) t else img.thumbnail?.takeIf { it.isNotBlank() } ?: img.fullsize
                    }
                    // Profile "Posts" tab redesign: width/height ratio, when
                    // Bluesky's embed view reported one, for the Pinterest-
                    // style grid to size tiles to their true proportions.
                    fun resolvedRatio(img: BskyImageView): Float? =
                        img.aspectRatio?.takeIf { it.height > 0 }?.let { it.width.toFloat() / it.height.toFloat() }
                    // Transparent pictures (PNG/WebP) as "@png", not "@jpeg"
                    // (which turned their see-through parts black).
                    val alphaCids = runCatching { post.record.alphaImageCids }.getOrDefault(emptySet())
                    fun keepAlpha(url: String?): String? {
                        if (url == null || alphaCids.isEmpty() || !url.endsWith("@jpeg")) return url
                        return if (alphaCids.any { url.contains("/$it@") }) url.removeSuffix("@jpeg") + "@png" else url
                    }
                    val images = (embed.images?.takeIf { it.isNotEmpty() } ?: embed.items ?: emptyList())
                        .filter { !it.fullsize.isNullOrBlank() && (!it.thumb.isNullOrBlank() || !it.thumbnail.isNullOrBlank()) }
                        .map { if (alphaCids.isEmpty()) it else it.copy(fullsize = keepAlpha(it.fullsize) ?: it.fullsize, thumb = keepAlpha(it.thumb) ?: it.thumb, thumbnail = keepAlpha(it.thumbnail)) }
                    if (images.isEmpty()) textOnlyItem() else {
                        val first = images.first()
                        val firstAlt = first.alt
                        if (images.size == 1 && firstAlt != null && firstAlt.startsWith(TEXTSHOT_ALT_PREFIX)) {
                            // Item 10: on the wire, a Textshot post is just a
                            // single image whose alt text is tagged with
                            // TEXTSHOT_ALT_PREFIX (see createTextshotPost).
                            // Reconstructed here as a text-only MediaItem —
                            // blank mediaUrl/thumbUrl makes isTextOnly true,
                            // which is exactly what routes it into the Text
                            // Post tab (PostKindFilter.TEXT_POSTS) instead of
                            // Images — using the original message recovered
                            // from the alt text, since the post's own
                            // top-level `text` is empty for Textshot posts.
                            listOf(
                                MediaItem(
                                    id = post.cid, mediaUrl = "", thumbUrl = "", isVideo = false,
                                    postUri = post.uri, postCid = post.cid, feedContext = item.feedContext,
                                    author = author, likeUri = post.viewer?.like, repostUri = post.viewer?.repost,
                                    isLiked = post.viewer?.like != null, isReposted = post.viewer?.repost != null,
                                    likeCount = post.likeCount ?: 0, replyCount = post.replyCount ?: 0,
                                    repostCount = post.repostCount ?: 0,
                                    text = firstAlt.removePrefix(TEXTSHOT_ALT_PREFIX),
                                    captionText = text.takeIf { it.isNotBlank() },
                                    labels = nsfwLabels, isTextshot = true
                                )
                            )
                        } else if (images.size == 1 && firstAlt != null && firstAlt.startsWith(TEXTSHOT_EMOJI_ALT_PREFIX)) {
                            // A Textshot containing custom emoji. Same idea as
                            // above — blank mediaUrl/thumbUrl keeps it text-only
                            // so it lands in the Text Posts tab — but the emoji
                            // can't be rebuilt from text, so the posted picture
                            // rides along in textshotImageUrl (with its aspect
                            // ratio) for the text bubble to display instead.
                            listOf(
                                MediaItem(
                                    id = post.cid, mediaUrl = "", thumbUrl = "", isVideo = false,
                                    postUri = post.uri, postCid = post.cid, feedContext = item.feedContext,
                                    author = author, likeUri = post.viewer?.like, repostUri = post.viewer?.repost,
                                    isLiked = post.viewer?.like != null, isReposted = post.viewer?.repost != null,
                                    likeCount = post.likeCount ?: 0, replyCount = post.replyCount ?: 0,
                                    repostCount = post.repostCount ?: 0,
                                    text = firstAlt.removePrefix(TEXTSHOT_EMOJI_ALT_PREFIX),
                                    aspectRatio = resolvedRatio(first) ?: 1f,
                                    textshotImageUrl = first.fullsize ?: "",
                                    captionText = text.takeIf { it.isNotBlank() },
                                    labels = nsfwLabels, isTextshot = true
                                )
                            )
                        } else listOf(
                            MediaItem(
                                id = post.cid, mediaUrl = first.fullsize,
                                thumbUrl = resolvedThumb(first),
                                // Tagging-speed fix: same reasoning as
                                // E621Repository's taggingUrl — reuse the
                                // CDN-served thumbnail (already sized well
                                // above the tagger's 448px input) instead of
                                // fetching the full, uncapped `fullsize` blob
                                // just to tag it.
                                taggingUrl = resolvedThumb(first),
                                isVideo = false, postUri = post.uri, postCid = post.cid, feedContext = item.feedContext,
                                author = author, likeUri = post.viewer?.like, repostUri = post.viewer?.repost,
                                isLiked = post.viewer?.like != null, isReposted = post.viewer?.repost != null,
                                likeCount = post.likeCount ?: 0, replyCount = post.replyCount ?: 0,
                                repostCount = post.repostCount ?: 0, altText = first.alt ?: "",
                                mediaGroup = if (images.size > 1) images.map {
                                    MediaGroupItem(mediaUrl = it.fullsize, thumbUrl = resolvedThumb(it), altText = it.alt ?: "", aspectRatio = resolvedRatio(it))
                                } else emptyList(),
                                text = text,
                                aspectRatio = resolvedRatio(first),
                                labels = nsfwLabels
                            )
                        )
                    }
                }
                embed.type.contains("video") -> listOf(
                    MediaItem(
                        id = post.cid, mediaUrl = embed.thumbnail ?: "", thumbUrl = embed.thumbnail ?: "",
                        isVideo = true, videoPlaylistUrl = embed.playlist, videoBlobCid = embed.cid,
                        postUri = post.uri, postCid = post.cid, feedContext = item.feedContext,
                        author = author, likeUri = post.viewer?.like, repostUri = post.viewer?.repost,
                        isLiked = post.viewer?.like != null, isReposted = post.viewer?.repost != null,
                        likeCount = post.likeCount ?: 0, replyCount = post.replyCount ?: 0,
                        repostCount = post.repostCount ?: 0, text = text,
                        // Profile "Posts" tab redesign: lets the Horizontal
                        // Videos / Vertical Videos sub-tabs classify this
                        // video without decoding it.
                        aspectRatio = embed.aspectRatio?.takeIf { it.height > 0 }?.let { it.width.toFloat() / it.height.toFloat() },
                        labels = nsfwLabels
                    )
                )
                embed.type.contains("recordWithMedia") ->
                    embed.media?.let { parseFeedItem(item.copy(post = post.copy(embed = it))) } ?: textOnlyItem()
                // A quote repost: the profile owner's own post record is just
                // their commentary wrapping a reference to someone else's post.
                // Show the ORIGINAL (quoted) post's actual content as the card
                // — not the quoting commentary, which used to be all that
                // rendered here — and surface the commentary via the same
                // "sentBy" attribution header the From-Friends feed uses,
                // reworded to "<name> reposted: ..." (see sentByIsRepost).
                embed.type.contains("record") -> {
                    val quoted = embed.record?.record ?: embed.record
                    val quotedAuthorRaw = quoted?.author
                    if (quoted == null || quotedAuthorRaw == null ||
                        com.mediaviewer.util.BlockedAccounts.isHidden(quotedAuthorRaw.did)) {
                        textOnlyItem()
                    } else {
                        val quotedAuthor = AuthorInfo(
                            did = quotedAuthorRaw.did, handle = quotedAuthorRaw.handle,
                            displayName = quotedAuthorRaw.displayName ?: quotedAuthorRaw.handle,
                            avatarUrl = quotedAuthorRaw.avatar,
                            followingUri = quotedAuthorRaw.viewer?.following,
                            isFollowing = quotedAuthorRaw.viewer?.following != null,
                            followedBy = quotedAuthorRaw.viewer?.followedBy != null
                        )
                        val quotedEmbed = quoted.embeds?.firstOrNull()
                        // Bug fix (root cause confirmed this session — see
                        // BskyImageView's comment in Models.kt): gallery
                        // (5-10 image) photos use a "thumbnail" key instead
                        // of "thumb" for the exact same value, which the
                        // filter here was treating as "unusable" for every
                        // single gallery photo. goodImage() now accepts
                        // either key, and quotedImageThumb resolves whichever
                        // one is actually present (falling back to the
                        // fullsize URL as a last resort).
                        val quotedImage = quotedEmbed?.takeIf {
                            it.type.contains("images") || it.type.contains("gallery") ||
                                !it.images.isNullOrEmpty() || !it.items.isNullOrEmpty()
                        }?.let { qe ->
                            fun goodImage(list: List<BskyImageView>?) =
                                list?.firstOrNull { !it.fullsize.isNullOrBlank() && (!it.thumb.isNullOrBlank() || !it.thumbnail.isNullOrBlank()) }
                            goodImage(qe.images) ?: goodImage(qe.items)
                        }
                        val quotedImageThumb = quotedImage?.let { img ->
                            val t = img.thumb
                            if (!t.isNullOrBlank()) t else img.thumbnail?.takeIf { it.isNotBlank() } ?: img.fullsize
                        }
                        val quotedVideo = quotedEmbed?.takeIf { it.type.contains("video") }
                        val quotedCount = quotedEmbed?.let { qe -> maxOf(qe.images?.size ?: 0, qe.items?.size ?: 0) } ?: 0
                        val quotedAspect = (quotedVideo?.aspectRatio ?: quotedImage?.aspectRatio)
                            ?.takeIf { it.height > 0 }?.let { it.width.toFloat() / it.height.toFloat() }
                        listOf(
                            MediaItem(
                                id = post.cid,
                                mediaUrl = quotedVideo?.thumbnail ?: quotedImage?.fullsize ?: "",
                                thumbUrl = quotedVideo?.thumbnail ?: quotedImageThumb ?: "",
                                isVideo = quotedVideo != null,
                                videoPlaylistUrl = quotedVideo?.playlist, videoBlobCid = quotedVideo?.cid,
                                // The quote post is the item: its author, its own
                                // words and its own like / repost / reply counts and
                                // actions (as in the real Bluesky app). The post it
                                // quotes rides along in [quoted]; the picture above
                                // stays the quoted post's, which is what grids show.
                                postUri = post.uri, postCid = post.cid, feedContext = item.feedContext,
                                author = author,
                                likeUri = post.viewer?.like, repostUri = post.viewer?.repost,
                                isLiked = post.viewer?.like != null, isReposted = post.viewer?.repost != null,
                                likeCount = post.likeCount ?: 0, replyCount = post.replyCount ?: 0,
                                repostCount = post.repostCount ?: 0,
                                altText = quotedImage?.alt ?: "",
                                text = text,
                                sentByAuthor = author, sentByMessage = text, sentByIsRepost = true,
                                aspectRatio = quotedAspect,
                                quoted = QuotedPost(
                                    uri = quoted.uri.orEmpty(), cid = quoted.cid.orEmpty(), author = quotedAuthor,
                                    text = quoted.value?.text ?: "",
                                    mediaUrl = quotedVideo?.thumbnail ?: quotedImage?.fullsize ?: "",
                                    thumbUrl = quotedVideo?.thumbnail ?: quotedImageThumb ?: "",
                                    isVideo = quotedVideo != null, aspectRatio = quotedAspect,
                                    mediaCount = quotedCount, altText = quotedImage?.alt ?: ""
                                ),
                                // Feature request #8: union of the outer
                                // quote-repost post's own labels and the
                                // quoted post's labels — either one being
                                // NSFW-labeled should count, since the
                                // quoted post's actual content is what's
                                // rendered here.
                                labels = (nsfwLabels + (quoted.labels?.mapNotNull { it.value.takeIf(String::isNotBlank) } ?: emptyList())).distinct()
                            )
                        )
                    }
                }
                else -> {
                    // Diagnostic logging (this session): despite broadening
                    // detection to trust `items` regardless of the `$type`
                    // string, and despite live-checking Bluesky's own
                    // lexicon repo (still shows maxLength: 4 on
                    // app.bsky.embed.images as of this fix, no separate
                    // published "gallery" type exists), 5-10 image posts are
                    // still falling through to this catch-all — meaning the
                    // real embed shape genuinely doesn't match any of
                    // "images"/"gallery" in its $type AND has nothing usable
                    // in `images` or `items`. Rather than guess a third
                    // time, this logs the actual $type string and which
                    // fields Gson did/didn't populate whenever an embed
                    // exists but isn't recognized, specifically flagging the
                    // 5+ media items case bsky.app's own carousel targets.
                    // Filtering logcat for "Stellar-Embed" on a real 5-10
                    // image post will show the literal wire shape instead of
                    // another guess — that's the fastest way to get this
                    // right on the next round.
                    if (post.embed != null) {
                        Log.w("Stellar-Embed", "Unrecognized embed on ${post.uri}: type='${embed.type}' " +
                            "images=${embed.images?.size ?: -1} items=${embed.items?.size ?: -1} " +
                            "hasMedia=${embed.media != null} hasRecord=${embed.record != null} " +
                            "textLen=${text.length}")
                    }
                    textOnlyItem()
                }
            }
        }
    }

    // ── Item 12: Stellar blogs ───────────────────────────────────────────
    //
    // A Stellar blog is a standard.site document (site.standard.document —
    // the shared long-form lexicon Leaflet and other apps use), so every
    // standard.site reader can list it, with Stellar's own content type
    // inside: com.rechoraccoon.stellar.blog.content. Its blocks deliberately
    // use the same wrapper/field shapes Leaflet does ({block, alignment},
    // plaintext, level, image blob) so parseLeafletBlocks reads both.
    //
    // Every document points at a site.standard.publication: Stellar keeps
    // one per account at rkey "stellar", created on first publish.

    private fun blogRkey(uri: String) = uri.substringAfterLast('/')
    private fun blogCollection(uri: String) = uri.removePrefix("at://").split('/').getOrNull(1) ?: "site.standard.document"

    /** Timestamp id (TID) record key — the same sortable key format
     *  createRecord would pick, generated here so the document's `path`
     *  can name its own key. */
    private fun newTid(): String {
        val chars = "234567abcdefghijklmnopqrstuvwxyz"
        val micros = com.mediaviewer.platform.currentTimeMillis() * 1000 + (com.mediaviewer.platform.nanoTime() / 1000) % 1000
        var v = (micros shl 10) or kotlin.random.Random.nextLong(0, 1024)
        val out = CharArray(13)
        for (i in 12 downTo 0) { out[i] = chars[(v and 31).toInt()]; v = v ushr 5 }
        return out.concatToString()
    }

    private fun alignValue(a: LeafletAlign) = when (a) {
        LeafletAlign.START -> "text-align-left"
        LeafletAlign.CENTER -> "text-align-center"
        LeafletAlign.END -> "text-align-right"
    }

    private suspend fun ensureStellarPublication(token: String, did: String, handle: String, displayName: String): String {
        val uri = "at://$did/site.standard.publication/stellar"
        val existing = runCatching { api.getRecord("Bearer $token", did, "site.standard.publication", "stellar") }.getOrNull()
        if (existing?.isSuccessful == true && existing.body()?.value != null) return uri
        val name = displayName.ifBlank { handle }.let { "$it's blog" }
        val record = mapOf(
            "\$type" to "site.standard.publication",
            "url" to "https://bsky.app/profile/$did",
            "name" to name,
            "description" to "Written with Stellar"
        )
        val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, "site.standard.publication", "stellar", record, validate = false))
        if (!resp.isSuccessful) error("Couldn't set up your blog (${resp.code()}): ${resp.errorBody()?.string()?.take(160)}")
        return uri
    }

    /** Uploads a blog image. PNG/WebP keep their format (transparency);
     *  everything else goes through the normal post-image path. */
    private suspend fun uploadBlogImage(token: String, context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri): Triple<BskyBlob, Int, Int> {
        val type = MediaBridge.mimeTypeOf(context, uri).orEmpty()
        // (A GIF goes as it is, or it would stop moving.)
        if (type == "image/png" || type == "image/webp" || type == "image/gif") {
            // (Its text/EXIF/XMP metadata taken out first — MetadataScrub.)
            val bytes = MediaBridge.readBytes(context, uri)?.let { com.mediaviewer.util.MetadataScrub.image(it) } ?: error("Couldn't read an image")
            if (bytes.size <= 1_000_000) {
                val (outWidth, outHeight) = MediaBridge.imageSize(bytes)
                val resp = api.uploadBlob("Bearer $token", type, bytes.toRequestBody(type.toMediaType()))
                val blob = resp.body()?.blob ?: error("Image upload failed (${resp.code()})")
                return Triple(blob, outWidth, outHeight)
            }
        }
        val up = uploadImageBlob(token, context, uri).getOrThrow()
        return Triple(up.blob, up.width, up.height)
    }

    private fun blobJson(blob: BskyBlob): com.mediaviewer.json.JsonObject = StellarJson.default.encodeToJsonElement(BskyBlob.serializer(), blob).toCompat().asJsonObject

    private fun stringList(o: com.mediaviewer.json.JsonObject?, key: String): List<String> =
        o?.get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { t -> t.takeIf { it.isJsonPrimitive }?.asString }.orEmpty()

    /**
     * Publishes [draft] as a new Stellar blog, or — with [BlogDraft.editingUri]
     * — saves the changes over an existing blog. An existing Leaflet blog is
     * written back in Leaflet's own block format (so Leaflet still renders
     * it); Stellar blogs and new ones use Stellar's content type.
     */
    suspend fun publishBlog(
        token: String, did: String, handle: String, displayName: String,
        context: com.mediaviewer.platform.PlatformContext, draft: BlogDraft, selfLabels: List<String>
    ): Result<String> = withContext(ioDispatcher) {
        runCatching {
            // Existing record (editing): keep everything we don't manage.
            val editing = draft.editingUri
            val collection = editing?.let { blogCollection(it) } ?: "site.standard.document"
            val rkey = editing?.let { blogRkey(it) } ?: newTid()
            val existing: com.mediaviewer.json.JsonObject? = if (editing != null) {
                api.getRecord("Bearer $token", did, collection, rkey).body()?.value?.takeIf { it.isJsonObject }?.asJsonObject
                    ?: error("Couldn't load that blog to update it")
            } else null
            val existingContentType = existing?.getAsJsonObject("content")?.get("\$type")?.takeIf { it.isJsonPrimitive }?.asString
            val leafletFormat = collection == "pub.leaflet.document" || existingContentType?.startsWith("pub.leaflet") == true

            // Images first.
            data class Img(val blob: com.mediaviewer.json.JsonObject, val w: Int, val h: Int)
            val images = HashMap<Int, Img>()
            draft.rows.forEachIndexed { i, row ->
                if (row.kind != BlogRowKind.IMAGE) return@forEachIndexed
                val img = when {
                    row.imageUri != null -> uploadBlogImage(token, context, row.imageUri).let { (b, w, h) -> Img(blobJson(b), w, h) }
                    row.existingBlob != null -> Img(row.existingBlob, row.imageWidth, row.imageHeight)
                    else -> null
                }
                if (img != null) images[i] = img
            }

            // Blocks.
            val nsid = LeafletBlog.STELLAR_BLOG_NSID
            val blocks = com.mediaviewer.json.JsonArray()
            val plain = StringBuilder()
            draft.rows.forEachIndexed { i, row ->
                val inner = com.mediaviewer.json.JsonObject()
                when (row.kind) {
                    BlogRowKind.IMAGE -> {
                        val img = images[i] ?: return@forEachIndexed
                        inner.addProperty("\$type", if (leafletFormat) "pub.leaflet.blocks.image" else "$nsid.content#image")
                        inner.add("image", img.blob)
                        if (img.w > 0 && img.h > 0) {
                            inner.add("aspectRatio", com.mediaviewer.json.JsonObject().apply { addProperty("width", img.w); addProperty("height", img.h) })
                        }
                        inner.addProperty("alt", row.alt)
                    }
                    BlogRowKind.TEXT -> {
                        if (row.text.isBlank()) return@forEachIndexed
                        inner.addProperty("\$type", if (leafletFormat) "pub.leaflet.blocks.text" else "$nsid.content#text")
                        inner.addProperty("plaintext", row.text)
                        inner.add("facets", com.mediaviewer.json.JsonArray())
                        plain.append(row.text).append("\n\n")
                    }
                    else -> {
                        if (row.text.isBlank()) return@forEachIndexed
                        val level = when (row.kind) { BlogRowKind.H1 -> 1; BlogRowKind.H2 -> 2; else -> 3 }
                        inner.addProperty("\$type", if (leafletFormat) "pub.leaflet.blocks.header" else "$nsid.content#header")
                        inner.addProperty("plaintext", row.text)
                        inner.addProperty("level", level)
                        inner.add("facets", com.mediaviewer.json.JsonArray())
                        plain.append(row.text).append("\n\n")
                    }
                }
                val wrapper = com.mediaviewer.json.JsonObject()
                wrapper.addProperty("\$type", if (leafletFormat) "pub.leaflet.pages.linearDocument#block" else "$nsid.content#block")
                wrapper.add("block", inner)
                if (row.align != LeafletAlign.START) wrapper.addProperty("alignment", alignValue(row.align))
                blocks.add(wrapper)
            }

            val now = com.mediaviewer.platform.nowIsoString()
            val record = LinkedHashMap<String, Any>()
            existing?.entrySet()?.forEach { (k, v) -> record[k] = v }
            record["title"] = draft.title.trim().take(300)
            if (draft.description.isNotBlank()) record["description"] = draft.description.trim().take(3000) else record.remove("description")
            if (editing != null) record["updatedAt"] = now

            if (leafletFormat) {
                val page = com.mediaviewer.json.JsonObject().apply {
                    addProperty("\$type", "pub.leaflet.pages.linearDocument")
                    add("blocks", blocks)
                }
                if (collection == "pub.leaflet.document") {
                    record["pages"] = com.mediaviewer.json.JsonArray().apply { add(page) }
                } else {
                    record["content"] = com.mediaviewer.json.JsonObject().apply {
                        addProperty("\$type", existingContentType ?: "pub.leaflet.content")
                        add("pages", com.mediaviewer.json.JsonArray().apply { add(page) })
                    }
                    record["textContent"] = plain.toString().trim()
                }
            } else {
                record["\$type"] = "site.standard.document"
                record["site"] = (existing?.get("site")?.takeIf { it.isJsonPrimitive }?.asString)
                    ?: ensureStellarPublication(token, did, handle, displayName)
                record["path"] = existing?.get("path")?.takeIf { it.isJsonPrimitive }?.asString ?: "/$rkey"
                record["content"] = com.mediaviewer.json.JsonObject().apply {
                    addProperty("\$type", "$nsid.content")
                    add("blocks", blocks)
                }
                record["textContent"] = plain.toString().trim()
                if (existing == null) record["publishedAt"] = now
                // The first image is the blog's cover (what cards and the
                // reader's banner show).
                val cover = images.entries.minByOrNull { it.key }?.value?.blob
                if (cover != null) record["coverImage"] = cover else record.remove("coverImage")
            }
            // The document's own field for them, which other apps read too. (One
            // that another app wrote its own way stays as it is.)
            draft.tags?.let { picked ->
                val had = stringList(existing, "tags").toSet()
                val list = picked.map { if (it in had) it else com.mediaviewer.util.PostTags.clean(it).take(50) }
                    .filter { it.isNotEmpty() }.distinct().take(maxOf(com.mediaviewer.util.PostTags.MAX_TAGS, had.size))
                if (list.isNotEmpty()) record["tags"] = list else record.remove("tags")
            }
            // Content warnings: the standard atproto self-label shape.
            if (selfLabels.isNotEmpty()) {
                record["labels"] = mapOf(
                    "\$type" to "com.atproto.label.defs#selfLabels",
                    "values" to selfLabels.map { mapOf("val" to it) }
                )
            } else record.remove("labels")

            // validate = false: standard.site is a third-party lexicon. A PDS
            // that resolves it may hold a different revision than the one
            // this record was written against, and Stellar's own content
            // union member isn't published anywhere — so strict validation
            // could reject an otherwise perfectly readable blog.
            val resp = api.putRecord("Bearer $token", BskyPutRecordRequest(did, collection, rkey, record, validate = false))
            if (!resp.isSuccessful) error("Publishing the blog failed (${resp.code()}): ${resp.errorBody()?.string()?.take(200)}")
            val uri = "at://$did/$collection/$rkey"
            // What the AppView hears of a blog made in Stellar: it only listens
            // to Stellar's own records. (The blog is up either way.)
            if (!leafletFormat) runCatching {
                val tags = if (draft.tags == null) stringList(existing, "tags") else (record["tags"] as? List<*>).orEmpty().map { it.toString() }
                val own = mutableMapOf<String, Any>(
                    "\$type" to nsid, "document" to uri, "title" to record["title"].toString(),
                    "createdAt" to (existing?.get("publishedAt")?.takeIf { it.isJsonPrimitive }?.asString ?: now)
                )
                val clean = tags.map { com.mediaviewer.util.PostTags.clean(it) }.filter { it.isNotEmpty() }.distinct().take(com.mediaviewer.util.PostTags.MAX_TAGS)
                if (clean.isNotEmpty()) own["tags"] = clean
                api.putRecord("Bearer $token", BskyPutRecordRequest(did, nsid, rkey, own, validate = false))
            }
            uri
        }
    }

    /** Reads one blog record straight from the author's repo (no AppView
     *  involved, so a blog that was published a moment ago is already
     *  there) and parses it like the Blogs tab does. Null if it can't. */
    suspend fun getBlogByUri(token: String, did: String, uri: String): LeafletBlog? = withContext(ioDispatcher) {
        runCatching {
            val obj = api.getRecord("Bearer $token", did, blogCollection(uri), blogRkey(uri)).body()?.value
                ?.takeIf { it.isJsonObject }?.asJsonObject ?: return@runCatching null
            parseLeafletBlogRecord(did, uri, obj)
        }.getOrNull()
    }

    /** Same idea for a Popfeed review just posted. */
    suspend fun getReviewByUri(token: String, did: String, uri: String): PopfeedReview? = withContext(ioDispatcher) {
        runCatching {
            val collection = uri.removePrefix("at://").split('/').getOrNull(1) ?: return@runCatching null
            val obj = api.getRecord("Bearer $token", did, collection, uri.substringAfterLast('/')).body()?.value
                ?.takeIf { it.isJsonObject }?.asJsonObject ?: return@runCatching null
            parsePopfeedReviewRecord(did, uri, obj)
        }.getOrNull()
    }

    /** Item 12: reads one of your blogs back into editor rows (pen icon in
     *  the reader). Works for Stellar and Leaflet blogs alike. */
    suspend fun loadBlogForEditing(token: String, did: String, uri: String): Result<Pair<BlogDraft, List<String>>> = withContext(ioDispatcher) {
        runCatching {
            val collection = blogCollection(uri)
            val obj = api.getRecord("Bearer $token", did, collection, blogRkey(uri)).body()?.value
                ?.takeIf { it.isJsonObject }?.asJsonObject ?: error("Couldn't load that blog")
            val rows = ArrayList<BlogRowDraft>()
            fun alignOf(o: com.mediaviewer.json.JsonObject): LeafletAlign {
                val raw = o.get("alignment")?.takeIf { it.isJsonPrimitive }?.asString ?: return LeafletAlign.START
                return when {
                    raw.contains("center", true) -> LeafletAlign.CENTER
                    raw.contains("right", true) || raw.contains("end", true) -> LeafletAlign.END
                    else -> LeafletAlign.START
                }
            }
            fun textOf(o: com.mediaviewer.json.JsonObject): String? =
                listOf("plaintext", "plainText", "text").firstNotNullOfOrNull { k ->
                    o.get(k)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                }
            suspend fun leaf(o: com.mediaviewer.json.JsonObject, align: LeafletAlign): Boolean {
                val type = o.get("\$type")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                when {
                    type.contains("image", true) -> {
                        val blob = o.get("image")?.takeIf { it.isJsonObject }?.asJsonObject ?: return false
                        val ar = o.getAsJsonObject("aspectRatio")
                        rows += BlogRowDraft(
                            kind = BlogRowKind.IMAGE, align = align, existingBlob = blob,
                            existingUrl = firstImageField(o, did, "image", wideOverride = true),
                            imageWidth = ar?.get("width")?.asInt ?: 0, imageHeight = ar?.get("height")?.asInt ?: 0,
                            alt = o.get("alt")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                        )
                    }
                    type.contains("header", true) -> {
                        val t = textOf(o) ?: return false
                        val kind = when (o.get("level")?.takeIf { it.isJsonPrimitive }?.asInt ?: 2) { 1 -> BlogRowKind.H1; 2 -> BlogRowKind.H2; else -> BlogRowKind.H3 }
                        rows += BlogRowDraft(kind = kind, text = t, align = align)
                    }
                    else -> {
                        val t = textOf(o) ?: return false
                        rows += BlogRowDraft(kind = BlogRowKind.TEXT, text = t, align = align)
                    }
                }
                return true
            }
            suspend fun walk(el: com.mediaviewer.json.JsonElement?) {
                if (el == null || el.isJsonNull) return
                if (el.isJsonArray) { for (e in el.asJsonArray) walk(e); return }
                if (!el.isJsonObject) return
                val o = el.asJsonObject
                val wrapped = o.get("block")?.takeIf { it.isJsonObject }?.asJsonObject
                if (wrapped != null && leaf(wrapped, alignOf(o))) return
                val type = o.get("\$type")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                if ((type.contains("image", true) || type.contains("header", true) || textOf(o) != null) && leaf(o, LeafletAlign.START)) return
                for ((_, v) in o.entrySet()) walk(v)
            }
            walk(obj.get("content") ?: obj.get("pages"))
            val labels = obj.getAsJsonObject("labels")?.getAsJsonArray("values")
                ?.mapNotNull { it.takeIf { v -> v.isJsonObject }?.asJsonObject?.get("val")?.asString } ?: emptyList()
            BlogDraft(
                title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                description = firstStringField(obj, "description", "subtitle", "summary") ?: "",
                rows = rows.ifEmpty { listOf(BlogRowDraft()) },
                editingUri = uri, tags = stringList(obj, "tags")
            ) to labels
        }
    }

    /**
     * Item 12: deletes one of your blogs. A Stellar blog is one document
     * record. A Leaflet blog can exist twice — the standard.site document
     * and the older pub.leaflet.document it was migrated from — so the
     * matching record under the other collection (same key, same title)
     * goes too, otherwise the "deleted" blog would reappear from it.
     */
    suspend fun deleteBlog(token: String, did: String, blog: LeafletBlog): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val collection = blogCollection(blog.uri)
            val rkey = blogRkey(blog.uri)
            val resp = api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, collection, rkey))
            if (!resp.isSuccessful && resp.code() != 404) error("Couldn't delete the blog (${resp.code()})")
            if (blog.isStellar) {
                runCatching { api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, LeafletBlog.STELLAR_BLOG_NSID, rkey)) }
            } else {
                for (other in LEAFLET_COLLECTIONS.filter { it != collection }) {
                    val twin = runCatching { api.getRecord("Bearer $token", did, other, rkey) }.getOrNull()
                    val twinTitle = twin?.body()?.value?.takeIf { it.isJsonObject }?.asJsonObject?.get("title")?.takeIf { it.isJsonPrimitive }?.asString
                    if (twin?.isSuccessful == true && twinTitle?.trim() == blog.title.trim()) {
                        runCatching { api.deleteRecord("Bearer $token", BskyDeleteRecordRequest(did, other, rkey)) }
                    }
                }
            }
            Unit
        }
    }
}
