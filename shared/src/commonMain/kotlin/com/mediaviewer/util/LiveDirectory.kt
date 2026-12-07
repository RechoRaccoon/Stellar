package com.mediaviewer.util

import com.mediaviewer.json.StellarJson
import com.mediaviewer.model.BlueskyLiveNowStream
import com.mediaviewer.model.LiveNowPlatform
import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.isSuccessful
import com.mediaviewer.network.webSocketTexts
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Who's live anywhere on the AT Protocol with Bluesky's Go Live (a profile
 * status linking a Twitch / YouTube / Streamplace / … stream), not only
 * people you follow.
 *
 * There's no "everyone who's live" list to ask for, so this reads the
 * network's own record of status changes: Jetstream, replayed from the
 * longest a Go Live lasts (4 hours) until now, keeping only status records.
 * Whoever's latest status hasn't run out yet is a candidate; their
 * profiles (read in batches by the caller) say for sure, with the link.
 */
object LiveDirectory {
    private const val JETSTREAM = "wss://jetstream2.us-east.bsky.network/subscribe"
    private const val COLLECTION = "app.bsky.actor.status"
    /** The longest Bluesky offers to stay live for. */
    private const val LONGEST_MS = 4 * 60 * 60_000L
    /** At most this many accounts are looked up. */
    private const val MAX_CANDIDATES = 400

    /** The accounts whose Go Live status may still be on, newest first. */
    suspend fun candidates(): List<String> = coroutineScope {
        val now = com.mediaviewer.platform.currentTimeMillis()
        val fromUs = (now - LONGEST_MS) * 1000L
        val url = "$JETSTREAM?wantedCollections=$COLLECTION&cursor=$fromUs"
        // did -> (until when it's live, when it was set); null = turned off.
        val latest = HashMap<String, Pair<Long, Long>?>()
        val messages: ReceiveChannel<String> = webSocketTexts(url).produceIn(this)
        try {
            withTimeoutOrNull(15_000L) {
                while (true) {
                    // Caught up once it goes quiet (only status changes come
                    // through, and they're rare next to the replay).
                    val text = withTimeoutOrNull(if (latest.isEmpty()) 6_000L else 2_000L) {
                        messages.receiveCatching().getOrNull()
                    } ?: break
                    val event = runCatching { StellarJson.default.parseToJsonElement(text).jsonObject }.getOrNull() ?: continue
                    val did = event["did"]?.jsonPrimitive?.contentOrNull ?: continue
                    val commit = event["commit"] as? JsonObject ?: continue
                    if (commit["collection"]?.jsonPrimitive?.contentOrNull != COLLECTION) continue
                    if (commit["rkey"]?.jsonPrimitive?.contentOrNull != "self") continue
                    when (commit["operation"]?.jsonPrimitive?.contentOrNull) {
                        "delete" -> latest[did] = null
                        "create", "update" -> {
                            val record = commit["record"] as? JsonObject ?: continue
                            if (record["status"]?.jsonPrimitive?.contentOrNull != "app.bsky.actor.status#live") { latest[did] = null; continue }
                            val at = record["createdAt"]?.jsonPrimitive?.contentOrNull
                                ?.let { runCatching { com.mediaviewer.platform.parseIsoInstantMillis(it) }.getOrNull() }
                                ?: ((event["time_us"]?.jsonPrimitive?.longOrNull ?: (now * 1000L)) / 1000L)
                            val minutes = record["durationMinutes"]?.jsonPrimitive?.intOrNull
                            val until = if (minutes != null && minutes > 0) at + minutes * 60_000L else at + LONGEST_MS
                            latest[did] = until to at
                        }
                    }
                    // Past the moment this started: it's live from here on.
                    val us = event["time_us"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (us >= now * 1000L) break
                }
            }
        } finally {
            messages.cancel()
        }
        latest.entries
            .mapNotNull { (did, v) -> v?.takeIf { it.first > now }?.let { did to it.second } }
            .sortedByDescending { it.second }
            .take(MAX_CANDIDATES)
            .map { it.first }
    }

    // ── Pictures and titles ───────────────────────────────────────────

    /** The stream's own picture and title where they can be had without an
     *  account with the platform: Twitch's public live preview, a YouTube
     *  video's thumbnail, and the page's own title / description (through
     *  Bluesky's link-preview service) when the link's title is just the
     *  channel's name. */
    suspend fun enrich(s: BlueskyLiveNowStream): BlueskyLiveNowStream {
        val title = if (looksGeneric(s)) pageTitle(s) ?: s.title else s.title
        // A Twitch Go Live's own picture is the channel's square profile
        // picture (Twitch's link preview), not the stream: the live preview
        // goes first and that picture is only the fallback. (The same for a
        // Go Live link to Streamplace.)
        if (s.platform == LiveNowPlatform.TWITCH || streamplaceUser(s.uri) != null) {
            val preview = previewFor(s.uri, s.platform)
            if (preview != null) return s.copy(thumbUrl = preview, fallbackThumbUrl = s.thumbUrl, title = title)
        }
        val thumb = s.thumbUrl ?: previewFor(s.uri, s.platform)
        return if (thumb == s.thumbUrl && title == s.title) s else s.copy(thumbUrl = thumb, title = title)
    }

    /** Just [enrich]'s picture, without the page-title read: for the
     *  small Livestreams rows of built feeds. */
    fun withPreview(s: BlueskyLiveNowStream): BlueskyLiveNowStream {
        if (s.platform != LiveNowPlatform.TWITCH && streamplaceUser(s.uri) == null) return if (s.thumbUrl != null) s else s.copy(thumbUrl = previewFor(s.uri, s.platform))
        val preview = previewFor(s.uri, s.platform) ?: return s
        return s.copy(thumbUrl = preview, fallbackThumbUrl = s.thumbUrl)
    }

    private fun twitchLogin(uri: String): String? =
        Regex("""twitch\.tv/([A-Za-z0-9_]{2,30})(?:[/?#]|$)""").find(uri)?.groupValues?.get(1)
            ?.lowercase()?.takeIf { it !in setOf("videos", "directory", "settings", "p") }

    private fun youtubeId(uri: String): String? =
        Regex("""(?:youtube\.com/(?:watch\?(?:.*&)?v=|live/|shorts/)|youtu\.be/)([A-Za-z0-9_-]{11})""").find(uri)?.groupValues?.get(1)

    private fun previewFor(uri: String, platform: LiveNowPlatform): String? = when (platform) {
        // (Twitch's preview is one address that's redrawn every few minutes,
        // and the picture cache keeps what it's given: the time, to five
        // minutes, makes each new frame its own address.)
        LiveNowPlatform.TWITCH -> twitchLogin(uri)?.let {
            val bucket = com.mediaviewer.platform.currentTimeMillis() / 300_000L
            "https://static-cdn.jtvnw.net/previews-ttv/live_user_$it-640x360.jpg?t=$bucket"
        }
        LiveNowPlatform.YOUTUBE -> youtubeId(uri)?.let { "https://i.ytimg.com/vi/$it/hqdefault_live.jpg" }
        LiveNowPlatform.OTHER -> streamplaceUser(uri)?.let { streamplaceFrame(it) }
    }

    /** The handle or DID in a stream.place link. */
    private fun streamplaceUser(uri: String): String? =
        Regex("""^https?://(?:www\.)?stream\.place/(?:embed/)?([A-Za-z0-9._:-]{3,253})/?(?:[?#].*)?$""").find(uri)?.groupValues?.get(1)
            ?.takeIf { it.contains('.') || it.startsWith("did:") }

    /** Streamplace's own still of [user]'s stream (a handle or DID), as it
     *  is now. Redrawn while they're live, so (like Twitch's) the time to
     *  five minutes makes each new frame its own address for the cache. */
    fun streamplaceFrame(user: String): String {
        val bucket = com.mediaviewer.platform.currentTimeMillis() / 300_000L
        return "https://stream.place/api/playback/$user/stream.jpg?t=$bucket"
    }

    /** A title that only names the channel ("name - Twitch", "Live now",
     *  the account's own name) rather than the stream. */
    private fun looksGeneric(s: BlueskyLiveNowStream): Boolean {
        val t = s.title.trim()
        if (t.isEmpty() || t.equals("Live now", ignoreCase = true)) return true
        if (t.endsWith(" - Twitch", ignoreCase = true) || t.endsWith(" - YouTube", ignoreCase = true)) return true
        return t.equals(s.author.displayName, ignoreCase = true) || t.equals(s.author.handle, ignoreCase = true)
    }

    private suspend fun pageTitle(s: BlueskyLiveNowStream): String? = runCatching {
        val resp = PlainHttp.get("https://cardyb.bsky.app/v1/extract", query = listOf("url" to s.uri))
        if (!resp.isSuccessful) return null
        val o = StellarJson.default.parseToJsonElement(resp.body.decodeToString()).jsonObject
        val title = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val description = o["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        when (s.platform) {
            // Twitch's page title is the channel; its description is what
            // the stream is called.
            LiveNowPlatform.TWITCH -> description.takeIf { it.isNotEmpty() }
            else -> title.takeIf { it.isNotEmpty() && !it.equals("YouTube", ignoreCase = true) }
        }
    }.getOrNull()
}
