package com.mediaviewer.network

import com.mediaviewer.util.oauth.Dpop
import com.mediaviewer.util.oauth.DpopNonces
import com.mediaviewer.util.oauth.OAuthSessions

/**
 * Sends requests as before, except those carrying an OAuth access token:
 * the rest of the app still writes "Authorization: Bearer <token>"
 * everywhere, and here such a request becomes "Authorization: DPoP
 * <token>" plus a fresh DPoP proof for exactly this method and address.
 * Old password sessions' tokens aren't known to [OAuthSessions] and pass
 * through untouched.
 *
 * A server that wants a new nonce answers 401 with one; the request is
 * then sent once more with it (unless its body is a one-pass stream).
 */
class DpopEngine(private val inner: HttpEngine) : HttpEngine {
    override suspend fun execute(request: HttpRequest): HttpResponseData {
        val authIndex = request.headers.indexOfFirst { it.first.equals("Authorization", ignoreCase = true) }
        val auth = if (authIndex >= 0) request.headers[authIndex].second else null
        val token = auth?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
        val session = token?.let { OAuthSessions.byAccess(it) } ?: return inner.execute(request)

        fun signed(): HttpRequest {
            val proof = Dpop.proof(session.key, request.method, request.url, DpopNonces.get(request.url), token)
            val headers = request.headers.filterIndexed { i, _ -> i != authIndex } +
                listOf("Authorization" to "DPoP $token", "DPoP" to proof)
            return HttpRequest(request.method, request.url, request.query, headers, request.body)
        }

        val first = inner.execute(signed())
        DpopNonces.remember(request.url, first)
        val wantsNonce = first.code == 401 && (
            first.headers.any { it.first.equals("WWW-Authenticate", true) && it.second.contains("use_dpop_nonce") } ||
                first.body.decodeToString().contains("use_dpop_nonce")
            )
        if (!wantsNonce || request.body?.stream != null) return first
        val second = inner.execute(signed())
        DpopNonces.remember(request.url, second)
        return second
    }
}
