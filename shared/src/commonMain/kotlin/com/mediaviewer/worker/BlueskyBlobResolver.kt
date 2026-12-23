package com.mediaviewer.worker

import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.bodyString
import com.mediaviewer.network.isSuccessful
import com.mediaviewer.json.JSONObject
import kotlinx.coroutines.sync.withLock

/**
 * Bug fix: downloading a Bluesky video by saving the bytes at its HLS
 * `playlist.m3u8` URL under a `.mp4` filename produced a "video" that was
 * actually just a small text manifest — hence it showing up in the gallery
 * as 0 seconds long / corrupted.
 *
 * The real, original video file a person uploaded lives as a content-addressed
 * blob on *their own* PDS (Personal Data Server), referenced by the video
 * embed's `cid`. This resolves the correct PDS for a DID (most accounts are
 * NOT hosted on bsky.social itself) and builds the direct
 * `com.atproto.sync.getBlob` URL, which returns the real playable video.
 */
object BlueskyBlobResolver {

    suspend fun resolveBlobUrl(did: String, cid: String): String {
        val pds = pdsEndpoint(did)
        return "$pds/xrpc/com.atproto.sync.getBlob?did=$did&cid=$cid"
    }

    /** Each account's PDS, remembered for the session once looked up. */
    private val pdsCache = com.mediaviewer.platform.ConcurrentHashMap<String, String>()

    /** The PDS [did]'s repository lives on (e.g. "https://x.host.bsky.network"). */
    suspend fun pdsEndpoint(did: String): String =
        pdsCache[did] ?: lock(did).withLock {
            pdsCache[did] ?: run {
                // (Couldn't be found a moment ago: everything that wanted it
                // asking again, one after the other, won't find it either.)
                val failed = failures[did]
                if (failed != null && com.mediaviewer.platform.currentTimeMillis() - failed.first < ASK_AGAIN_MS) throw failed.second
                try { resolvePds(did).also { pdsCache[did] = it; failures.remove(did) } }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { failures[did] = com.mediaviewer.platform.currentTimeMillis() to e; throw e }
            }
        }

    /** Each account is looked up once, however many ask at the same time. (A
     *  profile's icon, banner, status and lists all do, as it opens.) */
    private val locks = Array(32) { kotlinx.coroutines.sync.Mutex() }
    private fun lock(did: String) = locks[(did.hashCode() and Int.MAX_VALUE) % locks.size]
    private val failures = com.mediaviewer.platform.ConcurrentHashMap<String, Pair<Long, Exception>>()
    private const val ASK_AGAIN_MS = 5_000L

    private suspend fun resolvePds(did: String): String {
        val docUrl = when {
            did.startsWith("did:plc:") -> "https://plc.directory/$did"
            did.startsWith("did:web:") -> {
                // did:web:example.com  ->  https://example.com/.well-known/did.json
                // (a %3A-encoded port, if any, is preserved as part of the host)
                val host = did.removePrefix("did:web:").substringBefore(':').replace("%3A", ":")
                "https://$host/.well-known/did.json"
            }
            else -> error("Unsupported DID method: $did")
        }
        val response = PlainHttp.get(docUrl)
        if (!response.isSuccessful) error("DID resolution failed: HTTP ${response.code}")
        val body = response.bodyString()
        val services = JSONObject(body).optJSONArray("service") ?: error("No service entries in DID document")
        for (i in 0 until services.length()) {
            val svc = services.getJSONObject(i)
            if (svc.optString("id") == "#atproto_pds") return svc.getString("serviceEndpoint").trimEnd('/')
        }
        error("No PDS service found in DID document")
    }
}
