package com.mediaviewer.util.oauth

import com.mediaviewer.network.HttpEngine
import com.mediaviewer.network.HttpProfile
import com.mediaviewer.network.HttpRequest
import com.mediaviewer.network.HttpResponseData
import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.bodyString
import com.mediaviewer.network.createHttpEngine
import com.mediaviewer.network.formRequestBody
import com.mediaviewer.network.isSuccessful
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.secureRandomBytes
import com.mediaviewer.platform.sharedPreferences
import com.mediaviewer.platform.urlEncode
import com.mediaviewer.util.crypto.P256
import com.mediaviewer.util.crypto.Sha256
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Signing in the way every AT Protocol app does now: AT Protocol OAuth.
 * The password is typed on the account's own server's page (in the
 * system browser), never in Stellar; Stellar gets tokens bound to a key
 * only this device holds (DPoP), and asks for exactly what it uses.
 *
 * The steps (https://atproto.com/specs/oauth):
 *  1. [begin]: the handle → its DID → its PDS → the PDS's authorization
 *     server. The sign-in request is pushed there first (PAR, with PKCE),
 *     and the browser opens on the server's page.
 *  2. The server sends the browser back to Stellar's redirect address
 *     ([OAuthPlatform]), which hands it to [OAuthCallbacks].
 *  3. [complete]: the code is traded for tokens, and who signed in is
 *     checked against the server that answered.
 *
 * Tokens are refreshed with [refresh]; every request to the PDS carries a
 * fresh DPoP proof (see [DpopEngine]).
 */
@OptIn(ExperimentalEncodingApi::class)
object AtprotoOAuth {
    /** Where Stellar's client documents are published (the web app's site). */
    const val SITE = "https://rechoraccoon.github.io/Stellar/"
    const val CLIENT_ID_NATIVE = SITE + "oauth-client-metadata.json"
    const val CLIENT_ID_WEB = SITE + "oauth-client-metadata-web.json"
    const val NATIVE_REDIRECT = "io.github.rechoraccoon:/oauth/callback"

    /** Private data's space type (see PrivateSync). */
    const val PRIVATE_SPACE_TYPE = "com.rechoraccoon.stellar.private"

    /**
     * What Stellar asks for: the usual app access (posting, liking, lists,
     * blobs — what app passwords used to give), DMs, and its own private
     * space (read and write any of its records, and create it the first
     * time), and Colibri (the Communities page: see Colibri.SCOPE). Every
     * scope here is also in both client documents.
     */
    const val SCOPE = "atproto transition:generic transition:chat.bsky " +
        "space:$PRIVATE_SPACE_TYPE?collection=*&manage=create&manage=update " +
        com.mediaviewer.repository.Colibri.SCOPE

    /** [SCOPE] without Colibri's part: asked for instead when a sign-in
     *  server won't take Colibri's (its permission sets couldn't be read,
     *  or the published client documents don't list them yet), so signing
     *  in never fails over Communities. */
    private val SCOPE_WITHOUT_COLIBRI = SCOPE.removeSuffix(" " + com.mediaviewer.repository.Colibri.SCOPE)

    /** Bluesky's own server: where a sign-in starts when no handle is typed. */
    private const val DEFAULT_ENTRYWAY = "https://bsky.social"

    /** Why a sign-in was started, so the callback knows what to do with it. */
    enum class Purpose { SIGN_IN, ADD_ACCOUNT }

    class Result(
        val did: String, val handle: String, val pds: String,
        val accessToken: String, val refreshToken: String, val purpose: Purpose
    )

    class OAuthException(message: String) : Exception(message)

    private val json = Json { ignoreUnknownKeys = true }
    private val engine: HttpEngine by lazy { createHttpEngine(HttpProfile.BLUESKY) }
    private var prefs: SharedPreferences? = null

    fun init(context: PlatformContext) {
        if (prefs == null) prefs = context.sharedPreferences("oauth_pending")
        OAuthSessions.init(context)
    }

    // ── 1. Starting ───────────────────────────────────────────────────────

    /**
     * Prepares a sign-in for [handle] (blank: pick the account on Bluesky's
     * own page) and opens the server's page. Returns once the page is open;
     * the rest comes through [complete].
     */
    suspend fun begin(handle: String, purpose: Purpose = Purpose.SIGN_IN) {
        val typed = handle.trim().removePrefix("@").lowercase()
        var expectedDid: String? = null
        val issuerMeta: JsonObject
        if (typed.isBlank()) {
            issuerMeta = authServerMetadata(authServerFor(DEFAULT_ENTRYWAY))
        } else {
            val did = if (typed.startsWith("did:")) typed else resolveHandle(typed)
                ?: throw OAuthException("Couldn't find that handle")
            expectedDid = did
            val pds = com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(did)
            issuerMeta = authServerMetadata(authServerFor(pds))
        }
        val issuer = issuerMeta.str("issuer") ?: throw OAuthException("The sign-in server didn't answer properly")
        val parEndpoint = issuerMeta.str("pushed_authorization_request_endpoint") ?: throw OAuthException("The sign-in server didn't answer properly")
        val authEndpoint = issuerMeta.str("authorization_endpoint") ?: throw OAuthException("The sign-in server didn't answer properly")
        val tokenEndpoint = issuerMeta.str("token_endpoint") ?: throw OAuthException("The sign-in server didn't answer properly")

        val key = P256.generate()
        val verifier = b64url(secureRandomBytes(32))
        val challenge = b64url(Sha256.hash(verifier.encodeToByteArray()))
        val state = b64url(secureRandomBytes(16))
        val redirect = OAuthPlatform.redirectUri()
        val clientId = OAuthPlatform.clientId

        fun form(scope: String) = buildList {
            add("client_id" to clientId)
            add("response_type" to "code")
            add("code_challenge" to challenge)
            add("code_challenge_method" to "S256")
            add("state" to state)
            add("redirect_uri" to redirect)
            add("scope" to scope)
            if (typed.isNotBlank()) add("login_hint" to typed)
        }
        val dpop = DpopKey(key.d, key.x, key.y)
        var par = postForm(parEndpoint, form(SCOPE), dpop, issuer)
        if (!par.isSuccessful && par.bodyString().contains("scope", ignoreCase = true)) {
            par = postForm(parEndpoint, form(SCOPE_WITHOUT_COLIBRI), dpop, issuer)
        }
        if (!par.isSuccessful) throw OAuthException(errorText(par, "The sign-in server refused the request"))
        val requestUri = json.parseToJsonElement(par.bodyString()).let { it as? JsonObject }?.str("request_uri")
            ?: throw OAuthException("The sign-in server didn't answer properly")

        // Kept until the browser comes back (the app may even be restarted
        // in between, and on the web the page reloads).
        val pending = buildJsonObject {
            put("state", state)
            put("verifier", verifier)
            put("redirect", redirect)
            put("clientId", clientId)
            put("issuer", issuer)
            put("tokenEndpoint", tokenEndpoint)
            issuerMeta.str("revocation_endpoint")?.let { put("revocationEndpoint", it) }
            put("d", b64url(key.d)); put("x", b64url(key.x)); put("y", b64url(key.y))
            expectedDid?.let { put("did", it) }
            put("purpose", purpose.name)
            put("startedAt", currentTimeMillis())
        }
        prefs?.edit()?.putString("pending", pending.toString())?.commit()
        OAuthPlatform.open(authEndpoint + "?client_id=" + urlEncode(clientId) + "&request_uri=" + urlEncode(requestUri))
    }

    /** True when [url] is a sign-in coming back (what the platforms check). */
    fun isCallback(url: String): Boolean =
        (url.startsWith(NATIVE_REDIRECT) || url.contains("/oauth/callback") || url.startsWith(SITE)) &&
            url.contains("state=") && (url.contains("code=") || url.contains("error="))

    // ── 3. Finishing ──────────────────────────────────────────────────────

    /** The browser came back to [callbackUrl]: trades the code for tokens. */
    suspend fun complete(callbackUrl: String): Result {
        val raw = prefs?.getString("pending", null) ?: throw OAuthException("That sign-in has expired. Try again.")
        val pending = json.parseToJsonElement(raw) as JsonObject
        val params = queryOf(callbackUrl)
        if (params["state"] != pending.str("state")) throw OAuthException("That sign-in has expired. Try again.")
        // (One use only, whatever happens next.)
        prefs?.edit()?.remove("pending")?.commit()
        params["error"]?.let { err ->
            if (err == "access_denied") throw OAuthException("Sign in was cancelled")
            throw OAuthException(params["error_description"] ?: "Sign in failed")
        }
        val code = params["code"] ?: throw OAuthException("Sign in failed")
        val issuer = pending.str("issuer")!!
        params["iss"]?.let { if (it != issuer) throw OAuthException("Sign in failed (wrong server)") }
        val dpop = DpopKey(unb64url(pending.str("d")!!), unb64url(pending.str("x")!!), unb64url(pending.str("y")!!))
        val tokenEndpoint = pending.str("tokenEndpoint")!!
        val clientId = pending.str("clientId")!!
        val resp = postForm(
            tokenEndpoint,
            listOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to pending.str("redirect")!!,
                "code_verifier" to pending.str("verifier")!!,
                "client_id" to clientId
            ),
            dpop, issuer
        )
        if (!resp.isSuccessful) throw OAuthException(errorText(resp, "Sign in failed"))
        val tokens = json.parseToJsonElement(resp.bodyString()) as JsonObject
        val sub = tokens.str("sub") ?: throw OAuthException("Sign in failed")
        val scope = tokens.str("scope").orEmpty()
        if ("atproto" !in scope.split(' ')) throw OAuthException("Sign in failed")
        pending.str("did")?.let { if (it != sub) throw OAuthException("You signed in to a different account than the one typed") }
        // The account's own PDS must name this same server as its sign-in
        // server, or the tokens can't be trusted for it.
        val pds = com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(sub)
        if (authServerFor(pds).trimEnd('/') != issuer.trimEnd('/')) throw OAuthException("Sign in failed (server mismatch)")
        val handle = handleOf(sub) ?: sub
        val session = OAuthSessions.Session(
            did = sub, handle = handle, pds = pds.trimEnd('/'), issuer = issuer,
            tokenEndpoint = tokenEndpoint, revocationEndpoint = pending.str("revocationEndpoint"),
            clientId = clientId, d = dpop.d, x = dpop.x, y = dpop.y,
            access = tokens.str("access_token") ?: throw OAuthException("Sign in failed"),
            refresh = tokens.str("refresh_token").orEmpty(),
            expiresAt = currentTimeMillis() + ((tokens["expires_in"] as? JsonPrimitive)?.longOrNull ?: 300L) * 1000L,
            scope = scope
        )
        OAuthSessions.put(session)
        val purpose = pending.str("purpose")?.let { p -> Purpose.entries.firstOrNull { it.name == p } } ?: Purpose.SIGN_IN
        return Result(sub, handle, session.pds + "/", session.access, session.refresh, purpose)
    }

    // ── Refreshing ────────────────────────────────────────────────────────

    private val refreshLock = Mutex()

    /** New tokens for the session whose refresh token is [refreshToken];
     *  null when it isn't an OAuth session. Throws when the server said no. */
    suspend fun refresh(refreshToken: String): OAuthSessions.Session? = refreshLock.withLock {
        val s = OAuthSessions.byRefresh(refreshToken)
            // Already renewed by another caller while this one waited.
            ?: OAuthSessions.renewedFrom(refreshToken)?.let { return@withLock it }
            ?: return@withLock null
        val dpop = DpopKey(s.d, s.x, s.y)
        val resp = postForm(
            s.tokenEndpoint,
            listOf("grant_type" to "refresh_token", "refresh_token" to s.refresh, "client_id" to s.clientId),
            dpop, s.issuer
        )
        if (!resp.isSuccessful) {
            val why = errorText(resp, "Your sign-in has expired")
            // (Anything else is the server's trouble, or the way to it: the sign-in is still good.)
            throw if ("invalid_grant" in resp.bodyString()) SignInOver(why) else OAuthException(why)
        }
        val tokens = json.parseToJsonElement(resp.bodyString()) as JsonObject
        if (tokens.str("sub") != s.did) throw OAuthException("Your sign-in has expired")
        val fresh = s.copy(
            access = tokens.str("access_token") ?: throw OAuthException("Your sign-in has expired"),
            refresh = tokens.str("refresh_token") ?: s.refresh,
            expiresAt = currentTimeMillis() + ((tokens["expires_in"] as? JsonPrimitive)?.longOrNull ?: 300L) * 1000L,
            scope = tokens.str("scope") ?: s.scope
        )
        OAuthSessions.put(fresh, replacing = s)
        fresh
    }

    /** Signing out: tells the server the tokens are done with (best effort). */
    suspend fun revoke(did: String) {
        val s = OAuthSessions.get(did) ?: return
        OAuthSessions.remove(did)
        val endpoint = s.revocationEndpoint ?: return
        runCatching {
            postForm(endpoint, listOf("token" to s.refresh, "client_id" to s.clientId), DpopKey(s.d, s.x, s.y), s.issuer)
        }
    }

    // ── HTTP with DPoP ────────────────────────────────────────────────────

    /** A POST to the authorization server, with a DPoP proof (and its nonce
     *  dance: the first answer may ask for a nonce, then it's sent again). */
    private suspend fun postForm(url: String, form: List<Pair<String, String>>, key: DpopKey, issuer: String): HttpResponseData {
        var attempt = 0
        while (true) {
            val nonce = DpopNonces.get(url)
            val proof = Dpop.proof(key, "POST", url, nonce, null)
            val resp = engine.execute(
                HttpRequest("POST", url, emptyList(), listOf("DPoP" to proof, "Accept" to "application/json"), formRequestBody(form))
            )
            DpopNonces.remember(url, resp)
            if (attempt == 0 && resp.code == 400 && resp.bodyString().contains("use_dpop_nonce")) { attempt++; continue }
            return resp
        }
    }

    // ── Discovery ─────────────────────────────────────────────────────────

    /** The authorization server a PDS (or entryway) uses. */
    private suspend fun authServerFor(pdsUrl: String): String {
        val r = PlainHttp.get(pdsUrl.trimEnd('/') + "/.well-known/oauth-protected-resource", headers = listOf("Accept" to "application/json"))
        if (!r.isSuccessful) throw OAuthException("That account's server doesn't support signing in this way yet")
        val o = json.parseToJsonElement(r.bodyString()) as? JsonObject ?: throw OAuthException("That account's server didn't answer properly")
        val server = ((o["authorization_servers"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull
            ?: throw OAuthException("That account's server didn't answer properly")
        if (!server.startsWith("https://")) throw OAuthException("That account's server doesn't use a secure connection")
        return server
    }

    private suspend fun authServerMetadata(server: String): JsonObject {
        val r = PlainHttp.get(server.trimEnd('/') + "/.well-known/oauth-authorization-server", headers = listOf("Accept" to "application/json"))
        if (!r.isSuccessful) throw OAuthException("The sign-in server didn't answer")
        val o = json.parseToJsonElement(r.bodyString()) as? JsonObject ?: throw OAuthException("The sign-in server didn't answer properly")
        if (o.str("issuer")?.trimEnd('/') != server.trimEnd('/')) throw OAuthException("The sign-in server didn't answer properly")
        return o
    }

    private suspend fun resolveHandle(handle: String): String? {
        fun didIn(text: String?): String? = text?.let { Regex("""did:(?:plc|web):[A-Za-z0-9._:%-]+""").find(it)?.value }
        runCatching {
            val r = PlainHttp.get("https://public.api.bsky.app/xrpc/com.atproto.identity.resolveHandle", query = listOf("handle" to handle))
            if (r.isSuccessful) didIn(r.bodyString())?.let { return it }
        }
        runCatching {
            val r = PlainHttp.get("https://$handle/.well-known/atproto-did")
            if (r.isSuccessful) didIn(r.bodyString().take(200))?.let { return it }
        }
        runCatching {
            val r = PlainHttp.get(
                "https://cloudflare-dns.com/dns-query", query = listOf("name" to "_atproto.$handle", "type" to "TXT"),
                headers = listOf("Accept" to "application/dns-json")
            )
            if (r.isSuccessful) didIn(r.bodyString())?.let { return it }
        }
        return null
    }

    /** The handle in [did]'s DID document. */
    private suspend fun handleOf(did: String): String? = runCatching {
        val url = when {
            did.startsWith("did:plc:") -> "https://plc.directory/$did"
            did.startsWith("did:web:") -> "https://" + did.removePrefix("did:web:").substringBefore(':') + "/.well-known/did.json"
            else -> return null
        }
        val r = PlainHttp.get(url)
        if (!r.isSuccessful) return null
        val doc = json.parseToJsonElement(r.bodyString()) as? JsonObject ?: return null
        (doc["alsoKnownAs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.firstOrNull { it.startsWith("at://") }?.removePrefix("at://")
    }.getOrNull()

    // ── Small helpers ─────────────────────────────────────────────────────

    internal fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

    private fun errorText(r: HttpResponseData, fallback: String): String = runCatching {
        val o = json.parseToJsonElement(r.bodyString()) as? JsonObject
        o?.str("error_description") ?: o?.str("message") ?: o?.str("error")
    }.getOrNull() ?: "$fallback (${r.code})"

    private fun queryOf(url: String): Map<String, String> {
        val q = url.substringAfter('?', "").substringBefore('#').ifEmpty { url.substringAfter('#', "") }
        return q.split('&').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i) to (runCatching { com.mediaviewer.platform.urlDecode(part.substring(i + 1)) }.getOrNull() ?: part.substring(i + 1))
        }.toMap()
    }

    internal fun b64url(b: ByteArray): String = Base64.UrlSafe.encode(b).trimEnd('=')
    internal fun unb64url(s: String): ByteArray {
        val pad = (4 - s.length % 4) % 4
        return Base64.UrlSafe.decode(s + "=".repeat(pad))
    }
}

/** This device's DPoP key for one session (P-256). */
class DpopKey(val d: ByteArray, val x: ByteArray, val y: ByteArray)

/** DPoP proofs (RFC 9449): a small JWT per request, signed with the
 *  session's own key, naming the method and address (and, toward the PDS,
 *  a hash of the access token). */
@OptIn(ExperimentalEncodingApi::class)
object Dpop {
    fun proof(key: DpopKey, method: String, url: String, nonce: String?, accessToken: String?): String {
        val header = buildJsonObject {
            put("typ", "dpop+jwt")
            put("alg", "ES256")
            put("jwk", buildJsonObject {
                put("kty", "EC"); put("crv", "P-256")
                put("x", AtprotoOAuth.b64url(key.x)); put("y", AtprotoOAuth.b64url(key.y))
            })
        }
        val payload = buildJsonObject {
            put("jti", AtprotoOAuth.b64url(secureRandomBytes(16)))
            put("htm", method.uppercase())
            put("htu", url.substringBefore('?').substringBefore('#'))
            put("iat", currentTimeMillis() / 1000L)
            if (nonce != null) put("nonce", nonce)
            if (accessToken != null) put("ath", AtprotoOAuth.b64url(Sha256.hash(accessToken.encodeToByteArray())))
        }
        val signingInput = AtprotoOAuth.b64url(header.toString().encodeToByteArray()) + "." +
            AtprotoOAuth.b64url(payload.toString().encodeToByteArray())
        val sig = P256.sign(key.d, signingInput.encodeToByteArray())
        return signingInput + "." + AtprotoOAuth.b64url(sig)
    }
}

/** The latest DPoP nonce each server handed out (they rotate them). */
object DpopNonces {
    private val nonces = HashMap<String, String>()

    private fun origin(url: String): String {
        val rest = url.substringAfter("://", url)
        return url.substringBefore("://") + "://" + rest.substringBefore('/')
    }

    fun get(url: String): String? = com.mediaviewer.platform.synchronizedCompat(this) { nonces[origin(url)] }

    fun remember(url: String, resp: HttpResponseData) {
        val n = resp.headers.lastOrNull { it.first.equals("DPoP-Nonce", ignoreCase = true) }?.second ?: return
        com.mediaviewer.platform.synchronizedCompat(this) { nonces[origin(url)] = n }
    }
}

/**
 * The OAuth sessions on this device, by DID (the active account and any
 * others signed in beside it): the DPoP key, the server's endpoints and
 * the current tokens. Kept in the app's private storage, like the old
 * sign-in tokens were.
 */
@OptIn(ExperimentalEncodingApi::class)
object OAuthSessions {
    data class Session(
        val did: String, val handle: String, val pds: String, val issuer: String,
        val tokenEndpoint: String, val revocationEndpoint: String?, val clientId: String,
        val d: ByteArray, val x: ByteArray, val y: ByteArray,
        val access: String, val refresh: String, val expiresAt: Long, val scope: String
    ) {
        val key get() = DpopKey(d, x, y)
        /** Whether this session may use Stellar's private space. */
        val hasSpaces get() = scope.split(' ').any { it.startsWith("space:") }
    }

    private var prefs: SharedPreferences? = null
    private val byDid = HashMap<String, Session>()
    private val accessIndex = HashMap<String, String>()
    private val refreshIndex = HashMap<String, String>()
    /** Old refresh token → DID, for a caller still holding one that was just used. */
    private val renewed = HashMap<String, String>()

    fun init(context: PlatformContext) {
        if (prefs != null) return
        val p = context.sharedPreferences("oauth_sessions")
        prefs = p
        for ((k, v) in p.getAll()) {
            if (!k.startsWith("did:")) continue
            val s = runCatching { decode(v as String) }.getOrNull() ?: continue
            index(s)
        }
    }

    private fun index(s: Session) = com.mediaviewer.platform.synchronizedCompat(this) {
        byDid[s.did]?.let { old -> accessIndex.remove(old.access); refreshIndex.remove(old.refresh) }
        byDid[s.did] = s
        accessIndex[s.access] = s.did
        if (s.refresh.isNotBlank()) refreshIndex[s.refresh] = s.did
    }

    fun put(s: Session, replacing: Session? = null) {
        if (replacing != null) com.mediaviewer.platform.synchronizedCompat(this) { renewed[replacing.refresh] = s.did }
        index(s)
        prefs?.edit()?.putString(s.did, encode(s))?.commit()
    }

    fun get(did: String): Session? = com.mediaviewer.platform.synchronizedCompat(this) { byDid[did] }
    fun byAccess(token: String): Session? = com.mediaviewer.platform.synchronizedCompat(this) { accessIndex[token]?.let { byDid[it] } }
    fun byRefresh(token: String): Session? = com.mediaviewer.platform.synchronizedCompat(this) { refreshIndex[token]?.let { byDid[it] } }
    fun renewedFrom(oldRefresh: String): Session? = com.mediaviewer.platform.synchronizedCompat(this) { renewed[oldRefresh]?.let { byDid[it] } }

    fun remove(did: String) {
        com.mediaviewer.platform.synchronizedCompat(this) {
            byDid.remove(did)?.let { accessIndex.remove(it.access); refreshIndex.remove(it.refresh) }
        }
        prefs?.edit()?.remove(did)?.commit()
    }

    /** True when [did] signed in with OAuth (not an old password session). */
    fun isOAuth(did: String) = get(did) != null

    private fun encode(s: Session): String = buildJsonObject {
        put("did", s.did); put("handle", s.handle); put("pds", s.pds); put("issuer", s.issuer)
        put("tokenEndpoint", s.tokenEndpoint); s.revocationEndpoint?.let { put("revocationEndpoint", it) }
        put("clientId", s.clientId)
        put("d", AtprotoOAuth.b64url(s.d)); put("x", AtprotoOAuth.b64url(s.x)); put("y", AtprotoOAuth.b64url(s.y))
        put("access", s.access); put("refresh", s.refresh); put("expiresAt", s.expiresAt); put("scope", s.scope)
    }.toString()

    private fun decode(raw: String): Session {
        val o = Json.parseToJsonElement(raw) as JsonObject
        fun s(n: String) = (o[n] as? JsonPrimitive)?.contentOrNull
        return Session(
            did = s("did")!!, handle = s("handle").orEmpty(), pds = s("pds")!!, issuer = s("issuer")!!,
            tokenEndpoint = s("tokenEndpoint")!!, revocationEndpoint = s("revocationEndpoint"), clientId = s("clientId")!!,
            d = AtprotoOAuth.unb64url(s("d")!!), x = AtprotoOAuth.unb64url(s("x")!!), y = AtprotoOAuth.unb64url(s("y")!!),
            access = s("access")!!, refresh = s("refresh").orEmpty(),
            expiresAt = (o["expiresAt"] as? JsonPrimitive)?.longOrNull ?: 0L, scope = s("scope").orEmpty()
        )
    }
}

/**
 * Where a sign-in comes back. Each platform's redirect (an app link on
 * Android, the iOS sign-in sheet, a local address on a computer, the page
 * itself on the web) calls [deliver]; the app's [handler] takes it from
 * there. One that arrives before the app is ready (Android restarted the
 * app, the web page just loaded) waits in [orphan].
 */
object OAuthCallbacks {
    var handler: ((String) -> Unit)? = null
        set(value) {
            field = value
            if (value != null) orphan?.let { orphan = null; value(it) }
        }
    private var orphan: String? = null

    fun deliver(url: String) {
        if (!AtprotoOAuth.isCallback(url)) return
        val h = handler
        if (h != null) h(url) else orphan = url
    }
}

/**
 * The platform's half of signing in: which client document this build is,
 * where the server sends the browser back to, and opening the server's
 * page (the system browser, as AT Protocol apps do; iOS's sign-in sheet).
 */
expect object OAuthPlatform {
    val clientId: String
    /** The redirect address for the next sign-in (a computer starts
     *  listening on a local port for it here). */
    fun redirectUri(): String
    /** Opens the server's sign-in page. The redirect comes back through
     *  [OAuthCallbacks.deliver]. */
    fun open(url: String)
}

/** The account's server said its sign-in is over: only then is anyone signed out. */
class SignInOver(message: String) : Exception(message)
