package com.mediaviewer.repository

import com.mediaviewer.json.StellarJson
import com.mediaviewer.json.anyToJsonString
import com.mediaviewer.network.toMediaType
import com.mediaviewer.network.toRequestBody
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Colibri (colibri.social): group chat on the AT Protocol, in "spaces"
 * with channels, like a Discord server. Stellar's Communities page talks
 * to it directly, so nobody needs Colibri's own app.
 *
 * How it works (https://colibri.social/docs/developers):
 *  - Reading (your spaces, their channels, messages) and joining are
 *    calls to Colibri's server, made through your own PDS with the
 *    atproto-proxy header — the PDS signs each one for you.
 *  - A message you send is a record in your own repository, inside the
 *    channel's permissioned space. A PDS that can't hold space records
 *    yet has them kept on Colibri's server instead (its "polyfill"); the
 *    server says which applies to you (polyfill.getStatus).
 *  - Your Colibri profile is a public record; Stellar makes one that
 *    shows your Bluesky profile (syncBluesky), so there's no setup step.
 *
 * The method names are still "beta" on Colibri's side, so they may change.
 */
object Colibri {
    /** Colibri's hosted server, as the PDS addresses it. */
    const val APPVIEW_DID = "did:web:api.colibri.social"
    const val PROXY = "$APPVIEW_DID#colibri_appview"
    private const val NS = "social.colibri.beta"
    const val MESSAGE = "$NS.message"
    const val REACTION = "$NS.reaction"
    const val PROFILE = "$NS.actor.profile"
    const val APPVIEW_RECORD = "$NS.actor.appview"
    const val CUSTOM_EMOJI = "$NS.richtext.facet#customEmoji"
    /** The biggest file Colibri's app attaches to a message (75 MB). */
    const val MAX_ATTACHMENT_BYTES = 75L * 1024 * 1024

    /** What Stellar asks for at sign-in to use Colibri, and no more:
     *  Colibri's "messages and membership" set (read and post in spaces
     *  you're in, join and leave), plus the account methods
     *  Communities calls — your list of spaces, where your messages are
     *  kept and written, Colibri's server keeping the pictures you send
     *  when your PDS can't, and your Colibri settings (the one record that
     *  holds your favorite GIFs). Not Colibri's whole account set (which can
     *  also change settings or delete the Colibri account). */
    const val SCOPE = "include:$NS.permissionMessaging?aud=$PROXY " +
        "rpc:$NS.actor.listCommunities?aud=$PROXY " +
        "rpc:$NS.polyfill.getStatus?aud=$PROXY " +
        "rpc:$NS.polyfill.applyWrites?aud=$PROXY " +
        "rpc:$NS.polyfill.uploadBlob?aud=$PROXY " +
        "rpc:$NS.actor.getPreferences?aud=$PROXY " +
        "rpc:$NS.actor.putSettings?aud=$PROXY " +
        "space:$NS.actor.preferences?collection=$NS.actor.settings"

    /** An invite link: https://colibri.social/invite/<code> or
     *  …/invite/<space did>/<code>. (space, code), or null. */
    fun parseInvite(link: String): Pair<String?, String>? {
        val path = link.trim().substringAfter("/invite/", "").substringBefore('?').substringBefore('#').trim('/')
        if (path.isBlank()) return null
        val parts = path.split('/')
        return when (parts.size) {
            1 -> null to parts[0]
            2 -> parts[0].takeIf { it.startsWith("did:") } to parts[1]
            else -> null
        }
    }
}

class ColibriException(val status: Int, val error: String, message: String) : Exception(message) {
    /** The file is over Colibri's size limit. */
    val tooLarge get() = error == "FileTooLarge" || status == 413
    /** This sign-in wasn't given Colibri's permissions (sign in again). */
    val needsPermission get() = error == "ScopeMissingError" || error == "InsufficientScope" ||
        (status == 403 && error != "Forbidden" && error != "Banned") ||
        message.orEmpty().contains("scope", ignoreCase = true)
    /** The write went to the wrong place (PDS ↔ Colibri's server). */
    val hostMismatch get() = status == 501 || error in setOf("SpacesUnsupported", "RepoNotHosted", "MethodNotImplemented")
}

data class ColibriSpace(
    val did: String,
    val name: String,
    val description: String = "",
    val picture: String? = null,
    val banner: String? = null,
    val memberCount: Int = 0,
    val isMember: Boolean = true
)

data class ColibriChannel(
    /** The channel's space (its identity). */
    val space: String,
    val name: String,
    val description: String = "",
    val voice: Boolean = false,
    val category: String? = null
)

data class ColibriCategory(val rkey: String, val name: String)

data class ColibriAuthor(val did: String, val handle: String, val displayName: String, val avatar: String?)

data class ColibriAttachment(
    val url: String, val previewUrl: String?, val mimeType: String, val width: Int, val height: Int, val name: String,
    /** A picture still on this device (a message being sent): shown from here. */
    val local: com.mediaviewer.platform.PlatformUri? = null
) {
    /** A video (Colibri keeps these as attachments too, by their type). */
    val isVideo get() = mimeType.startsWith("video/", ignoreCase = true)
}

/** A GIF from Colibri's picker (its gifView). [raw] is the whole of it as
 *  Colibri gave it, so a favorite is saved back exactly. */
data class ColibriGif(
    val id: String, val url: String, val previewUrl: String,
    val width: Int, val height: Int, val title: String,
    val raw: Map<String, Any?>
) {
    /** The GIF's own file (a .gif, else a .webp), for sending it somewhere
     *  that shows a link to a picture as that picture. Colibri's [url] can
     *  be a GIF site's page rather than the file; then the preview, or any
     *  other file link Colibri gave, is used. */
    val fileLink: String get() {
        fun ext(u: String) = u.substringBefore('?').substringBefore('#').lowercase().substringAfterLast('.', "")
        val links = (listOf(url, previewUrl) + raw.values.filterIsInstance<String>())
            .filter { it.startsWith("https://") }.distinct()
        return links.firstOrNull { ext(it) == "gif" } ?: links.firstOrNull { ext(it) == "webp" } ?: url
    }
}

data class ColibriGifCategory(val name: String, val previewUrl: String?)

/**
 * A link preview on a message, as Colibri's server resolves it (its
 * linkEmbed): [imageUrl]/[width]/[height] and [gifvPoster] are what a GIF
 * message shows; the rest is the preview card Colibri draws for a link.
 */
data class ColibriEmbed(
    val uri: String, val imageUrl: String?, val width: Int, val height: Int, val gifvPoster: String?,
    val title: String? = null,
    val description: String? = null,
    val siteName: String? = null,
    /** "#rrggbb", the site's own color for the card's edge. */
    val themeColor: String? = null,
    /** "summary" (a small picture at the side), "largeImage" or "player". */
    val layout: String? = null,
    /** The picture's own size (0 when not given); [width]/[height] fall back to the media's. */
    val imageWidth: Int = 0, val imageHeight: Int = 0,
    val providerName: String? = null, val providerUrl: String? = null, val providerIcon: String? = null,
    val authorName: String? = null, val authorHandle: String? = null,
    val authorUrl: String? = null, val authorAvatar: String? = null,
    val videoUrl: String? = null,
    val media: List<ColibriEmbedMedia> = emptyList(),
    /** A social post (Bluesky, Mastodon…): its text, a paragraph each. */
    val postBody: List<String>? = null,
    val publishedAt: String? = null
)

/** A picture, video or GIF in a link preview. */
data class ColibriEmbedMedia(
    val kind: String, val url: String, val previewUrl: String?, val width: Int, val height: Int, val alt: String?,
    val mimeType: String? = null
)

/**
 * A picture uploaded to a message lives at Colibri's blob link, signed for a
 * few hours (its exp and sig change with every read). Its lasting identity is
 * the uploader's DID and the blob's CID: "did|cid", or null for any other link.
 */
fun colibriBlobKey(url: String): String? {
    if (!url.contains("social.colibri.beta.blob.get")) return null
    val query = url.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val did = query["did"]?.replace("%3A", ":")?.replace("%3a", ":") ?: return null
    val cid = query["cid"] ?: return null
    return "$did|$cid"
}

/** The same GIF whatever link it was saved with (see [colibriBlobKey]). */
fun gifIdentity(url: String): String = colibriBlobKey(url) ?: url

/** A picture uploaded for a message: the blob reference, as the server
 *  gave it, and its size in pixels. */
class ColibriUpload(val blob: Map<String, Any?>, val mimeType: String, val width: Int, val height: Int, val name: String)


/** One emoji's reactions on a message. [emoji] is the emoji itself, or a
 *  custom emoji's ":name:"; then [emojiUri] is its record when known, and
 *  [reactors] (whose libraries it may be in) help find it when it isn't. */
data class ColibriReaction(
    val emoji: String, val count: Int, val mine: Boolean,
    val emojiUri: String? = null, val reactors: List<String> = emptyList()
)

data class ColibriMessage(
    val rkey: String,
    val uri: String,
    val author: ColibriAuthor,
    val text: String,
    /** The message's own facets, as sent. */
    val facets: List<JsonElement>,
    val createdAt: String,
    val edited: Boolean,
    val replyTo: ColibriMessage? = null,
    val attachments: List<ColibriAttachment> = emptyList(),
    val reactions: List<ColibriReaction> = emptyList(),
    val embeds: List<ColibriEmbed> = emptyList(),
    /** Links whose preview the author chose not to show. */
    val suppressedEmbeds: List<String> = emptyList(),
    /** Sent from this device and not yet confirmed by Colibri's server. */
    val pending: Boolean = false
)

data class ColibriPage(val messages: List<ColibriMessage>, val cursor: String?)

data class ColibriInvite(val code: String, val space: ColibriSpace, val active: Boolean)

/** The calls themselves. [call] makes one request through the PDS. */
class ColibriRepository(private val bsky: BlueskyRepository) {

    private fun obj(text: String): JsonObject =
        runCatching { StellarJson.default.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())

    private suspend fun call(
        token: String, did: String, method: String, nsid: String, proxy: String? = Colibri.PROXY,
        query: List<Pair<String, Any?>> = emptyList(), body: Map<String, Any?>? = null
    ): JsonObject {
        val (code, text) = bsky.pdsCall(token, did, method, nsid, proxy, query, body?.let { anyToJsonString(it) })
        if (code !in 200..299) {
            val o = obj(text)
            throw ColibriException(code, o.str("error").orEmpty(), o.str("message") ?: "$nsid $code")
        }
        return obj(text)
    }

    // ── Reading ──

    suspend fun listSpaces(token: String, did: String): List<ColibriSpace> =
        call(token, did, "GET", "social.colibri.beta.actor.listCommunities")
            .arr("communities").mapNotNull { (it as? JsonObject)?.let(::space) }

    suspend fun listChannels(token: String, did: String, space: String): Pair<List<ColibriCategory>, List<ColibriChannel>> {
        val channels = call(token, did, "GET", "social.colibri.beta.community.listChannels", query = listOf("community" to space))
            .arr("channels").mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                ColibriChannel(
                    space = o.str("space") ?: return@mapNotNull null,
                    name = o.str("name").orEmpty(),
                    description = o.str("description").orEmpty(),
                    voice = o.str("type")?.endsWith(".voice") == true,
                    category = o.str("category")
                )
            }
        // (Categories are only names here: a space without them still works.)
        val categories = runCatching {
            call(token, did, "GET", "social.colibri.beta.community.listCategories", query = listOf("community" to space))
                .arr("categories").mapNotNull { e ->
                    val o = e as? JsonObject ?: return@mapNotNull null
                    ColibriCategory(o.str("rkey") ?: return@mapNotNull null, o.str("name").orEmpty())
                }
        }.getOrDefault(emptyList())
        return categories to channels
    }

    /** Newest first. */
    suspend fun listMessages(token: String, did: String, channel: String, cursor: String? = null, limit: Int = 50): ColibriPage {
        val o = call(
            token, did, "GET", "social.colibri.beta.channel.listMessages",
            query = listOf("channel" to channel, "limit" to limit, "cursor" to cursor)
        )
        return ColibriPage(o.arr("messages").mapNotNull { (it as? JsonObject)?.let { m -> message(m, did) } }, o.str("cursor"))
    }

    suspend fun getInvite(token: String, did: String, code: String, space: String?): ColibriInvite {
        val o = call(
            token, did, "GET", "social.colibri.beta.community.getInvitation",
            query = listOf("code" to code, "community" to space)
        )
        val inv = o["invitation"] as? JsonObject
        val sp = (o["community"] as? JsonObject)?.let(::space) ?: throw ColibriException(404, "InvitationNotFound", "Invite not found")
        return ColibriInvite(code, sp, inv?.bool("active") ?: true)
    }

    /** "joined", or "pending" when the space approves new members first. */
    suspend fun join(token: String, did: String, space: String, code: String?): String =
        try {
            call(token, did, "POST", "social.colibri.beta.community.join", body = mapOf("community" to space, "invitation" to code))
                .str("status") ?: "joined"
        } catch (e: ColibriException) {
            if (e.error == "AlreadyMember") "joined" else throw e
        }

    // ── First use: a Colibri profile, and Colibri's server named as yours ──

    /** Makes sure [did] has a Colibri profile (showing their Bluesky one)
     *  and lists Colibri's server as theirs. Both are public records in
     *  their own repository; nothing is changed when they already exist. */
    suspend fun ensureAccount(token: String, did: String) {
        suspend fun get(collection: String): JsonObject? = try {
            call(token, did, "GET", "com.atproto.repo.getRecord", proxy = null,
                query = listOf("repo" to did, "collection" to collection, "rkey" to "self"))["value"] as? JsonObject
        } catch (e: ColibriException) {
            if (e.status == 400 || e.status == 404) null else throw e
        }
        suspend fun put(collection: String, record: Map<String, Any?>) {
            call(token, did, "POST", "com.atproto.repo.putRecord", proxy = null, body = mapOf(
                "repo" to did, "collection" to collection, "rkey" to "self",
                "record" to mapOf("\$type" to collection) + record
            ))
        }
        val profile = get(Colibri.PROFILE)
        if (profile == null) put(Colibri.PROFILE, mapOf("syncBluesky" to true))
        val appviews = (get(Colibri.APPVIEW_RECORD)?.get("appviews") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        if (Colibri.APPVIEW_DID !in appviews) {
            put(Colibri.APPVIEW_RECORD, mapOf(
                "appviews" to (appviews + Colibri.APPVIEW_DID).take(8),
                "updatedAt" to com.mediaviewer.platform.nowIsoString()
            ))
        }
    }

    // ── Writing ──

    /** Where this account's space records live: true = its own PDS. */
    private var onPds: Boolean? = null
    private var onPdsFor: String? = null

    private suspend fun writesToPds(token: String, did: String, fresh: Boolean = false): Boolean {
        if (!fresh && onPdsFor == did) onPds?.let { return it }
        val o = runCatching { call(token, did, "GET", "social.colibri.beta.polyfill.getStatus") }.getOrNull()
        // (Unknown: try the PDS; a refusal there switches over.)
        val native = o == null || o.str("mode") == "native"
        onPds = native; onPdsFor = did
        return native
    }

    /**
     * Uploads a picture for a message in [channel]: to your PDS when it
     * holds your space records, otherwise to Colibri's server (as Colibri's
     * own app does), asking again which applies if the first place turns
     * it away.
     */
    suspend fun uploadPicture(token: String, did: String, channel: String, bytes: ByteArray, mimeType: String): Map<String, Any?> =
        uploadFile(token, did, channel, mimeType) { bytes.toRequestBody(mimeType.toMediaType()) }

    /** [uploadPicture] for any file: [body] makes a fresh copy of it for
     *  each try (a streamed video can only be read once). */
    private suspend fun uploadFile(
        token: String, did: String, channel: String, mimeType: String,
        body: () -> com.mediaviewer.network.RequestBody
    ): Map<String, Any?> {
        suspend fun once(pds: Boolean): Map<String, Any?> {
            val (code, text) = if (pds) bsky.pdsUpload(token, did, "com.atproto.repo.uploadBlob", null, emptyList(), mimeType, body())
                else bsky.pdsUpload(token, did, "social.colibri.beta.polyfill.uploadBlob", Colibri.PROXY, listOf("space" to channel), mimeType, body())
            val o = obj(text)
            if (code !in 200..299) throw ColibriException(code, o.str("error").orEmpty(), o.str("message") ?: "uploadBlob $code")
            val blob = o["blob"] as? JsonObject ?: throw ColibriException(code, "InvalidResponse", "uploadBlob: no blob")
            @Suppress("UNCHECKED_CAST")
            val ref = com.mediaviewer.json.kxJsonToAny(blob) as Map<String, Any?>
            return ref
        }
        val pds = writesToPds(token, did)
        return try {
            once(pds)
        } catch (e: ColibriException) {
            if (!e.hostMismatch) throw e
            val now = writesToPds(token, did, fresh = true)
            once(if (now != pds) now else !pds)
        }
    }

    /** A picture on this device, made ready (as for posts) and uploaded
     *  for a message in [channel]. */
    suspend fun uploadPicture(
        token: String, did: String, channel: String,
        context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri
    ): ColibriUpload {
        val (bytes, mime, size) = kotlinx.coroutines.withContext(com.mediaviewer.platform.ioDispatcher) { bsky.preparePicture(context, uri) }
        val blob = uploadPicture(token, did, channel, bytes, mime)
        val ext = mime.substringAfter('/').substringBefore('+').let { if (it == "jpeg") "jpg" else it }
        return ColibriUpload(blob, mime, size.first, size.second, "image.$ext")
    }

    /**
     * A video on this device, uploaded for a message in [channel] the way
     * Colibri's own app sends one: an attachment like a picture, with its
     * video type and size in pixels. Made ready as for posts first (a very
     * big one re-encoded to 1080p, personal metadata taken out); Colibri
     * takes files up to 75 MB.
     */
    suspend fun uploadVideo(
        token: String, did: String, channel: String,
        context: com.mediaviewer.platform.PlatformContext, uri: com.mediaviewer.platform.PlatformUri
    ): ColibriUpload {
        val bridge = com.mediaviewer.platform.MediaBridge
        val sized = runCatching { bridge.prepareVideoForUpload(context, uri) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(uri)
        val ready = runCatching { bridge.scrubVideoForUpload(context, sized) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(sized)
        // (Re-encoding always writes an mp4.)
        val mime = if (sized != uri) "video/mp4" else (bridge.mimeTypeOf(context, uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4")
        val (w, h) = runCatching { bridge.videoDimensions(context, ready) }.getOrDefault(0 to 0)
        // (Colibri's own limit, checked first as Colibri's app does, rather
        // than uploading most of a file only to have it turned away.)
        val bytes = bridge.videoUploadBody(context, ready, mime).let { it.stream?.contentLength ?: it.bytes?.size?.toLong() ?: -1L }
        if (bytes > Colibri.MAX_ATTACHMENT_BYTES) throw ColibriException(413, "FileTooLarge", "video is $bytes bytes")
        val blob = uploadFile(token, did, channel, mime) { bridge.videoUploadBody(context, ready, mime) }
        val ext = when (mime.substringAfter('/').substringBefore(';')) { "quicktime" -> "mov"; "x-matroska" -> "mkv"; else -> mime.substringAfter('/').substringBefore(';') }
        return ColibriUpload(blob, mime, w, h, "video.$ext")
    }

    // ── GIFs (Colibri's picker, and your favorites in your Colibri settings) ──

    private fun gif(o: JsonObject): ColibriGif? {
        val url = o.str("url") ?: return null
        @Suppress("UNCHECKED_CAST")
        val raw = com.mediaviewer.json.kxJsonToAny(o) as Map<String, Any?>
        return ColibriGif(
            id = o.str("id") ?: url, url = url, previewUrl = o.str("previewUrl") ?: url,
            width = (o["width"] as? JsonPrimitive)?.intOrNull ?: 0,
            height = (o["height"] as? JsonPrimitive)?.intOrNull ?: 0,
            title = o.str("title").orEmpty(), raw = raw
        )
    }

    /** Trending GIFs, or those matching [query]. */
    suspend fun gifs(token: String, did: String, query: String?): List<ColibriGif> {
        val o = if (query.isNullOrBlank()) call(token, did, "GET", "social.colibri.beta.embed.trendingGifs")
            else call(token, did, "GET", "social.colibri.beta.embed.searchGifs", query = listOf("q" to query.trim()))
        return o.arr("gifs").mapNotNull { (it as? JsonObject)?.let(::gif) }
    }

    suspend fun gifCategories(token: String, did: String): List<ColibriGifCategory> =
        call(token, did, "GET", "social.colibri.beta.embed.gifCategories").arr("categories").mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            ColibriGifCategory(o.str("name") ?: return@mapNotNull null, o.str("previewUrl"))
        }

    /** Your Colibri settings as Colibri's server holds them. */
    suspend fun settings(token: String, did: String): JsonObject =
        call(token, did, "GET", "social.colibri.beta.actor.getPreferences")["preferences"] as? JsonObject ?: JsonObject(emptyMap())

    fun gifFavorites(settings: JsonObject): List<ColibriGif> =
        settings.arr("gifFavorites").mapNotNull { (it as? JsonObject)?.let(::gif) }

    /** Your space order as Colibri keeps it (space DIDs; empty: none saved). */
    fun communityOrder(settings: JsonObject): List<String> =
        settings.arr("communityOrder").mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content }

    /**
     * Saves [favorites] as your favorite GIFs, the way Colibri's own app
     * does (see [saveSettings]).
     */
    suspend fun saveGifFavorites(token: String, did: String, settings: JsonObject, favorites: List<ColibriGif>): JsonObject =
        saveSettings(token, did, settings, "gifFavorites", favorites.map { it.raw })

    /** Saves the order your spaces are in (space DIDs), as Colibri does
     *  when you drag them (see [saveSettings]). */
    suspend fun saveCommunityOrder(token: String, did: String, settings: JsonObject, order: List<String>): JsonObject =
        saveSettings(token, did, settings, "communityOrder", order)

    /**
     * Changes one of your Colibri settings the way Colibri's own app does:
     * your settings record (in your private Colibri preferences space, its
     * other settings kept as they are), then Colibri's server told at once.
     * The record is best effort: the server's copy is what Colibri reads.
     * Returns [settings] with the change in, to save the next change from.
     */
    private suspend fun saveSettings(token: String, did: String, settings: JsonObject, key: String, value: Any?): JsonObject {
        val record = buildMap<String, Any?> {
            put("\$type", "social.colibri.beta.actor.settings")
            for (k in listOf("notificationLevel", "communityOrder", "shareActivity", "listeningSource", "gifFavorites")) {
                if (k == key) put(k, value)
                else settings[k]?.let { put(k, com.mediaviewer.json.kxJsonToAny(it)) }
            }
        }
        val space = "at:space/$did/social.colibri.beta.actor.preferences/self"
        runCatching {
            try {
                write(token, did, space, "update", "social.colibri.beta.actor.settings", "self", record)
            } catch (e: ColibriException) {
                if (!e.error.contains("NotFound")) throw e
                write(token, did, space, "create", "social.colibri.beta.actor.settings", "self", record)
            }
        }
        call(token, did, "POST", "social.colibri.beta.actor.putSettings", body = mapOf(key to value))
        return JsonObject(settings + (key to com.mediaviewer.json.anyToKxJson(value)))
    }

    /** Sends a message; its record key. [facets] in Colibri's own form;
     *  [pictures] already uploaded ([uploadPicture]). */
    suspend fun sendMessage(
        token: String, did: String, channel: String, text: String,
        facets: List<Map<String, Any?>>, replyTo: ColibriMessage?,
        pictures: List<ColibriUpload> = emptyList()
    ): String {
        val rkey = newTid()
        val record = buildMap<String, Any?> {
            put("\$type", Colibri.MESSAGE)
            put("text", text)
            put("createdAt", com.mediaviewer.platform.nowIsoString())
            if (facets.isNotEmpty()) put("facets", facets)
            if (pictures.isNotEmpty()) put("attachments", pictures.map { p ->
                buildMap<String, Any?> {
                    put("blob", p.blob)
                    if (p.name.isNotBlank()) put("name", p.name.take(256))
                    if (p.width > 0 && p.height > 0) { put("width", p.width); put("height", p.height) }
                }
            })
            if (replyTo != null) {
                put("parent", mapOf("did" to replyTo.author.did, "rkey" to replyTo.rkey))
                put("parentUri", replyTo.uri)
            }
        }
        write(token, did, channel, "create", Colibri.MESSAGE, rkey, record)
        return rkey
    }

    /**
     * One write of your own record in a channel's space: to your PDS when
     * it holds space records, otherwise to Colibri's server (its polyfill),
     * asking again which applies if the first place turns it away.
     * [kind] is create, update or delete ([record] unused for delete).
     */
    private suspend fun write(
        token: String, did: String, channel: String, kind: String,
        collection: String, rkey: String, record: Map<String, Any?>?
    ) {
        suspend fun toPds() {
            if (kind == "delete") call(token, did, "POST", "com.atproto.space.deleteRecord", proxy = null, body = mapOf(
                "space" to channel, "repo" to did, "collection" to collection, "rkey" to rkey
            ))
            else call(token, did, "POST", if (kind == "create") "com.atproto.space.createRecord" else "com.atproto.space.putRecord", proxy = null, body = mapOf(
                "space" to channel, "repo" to did, "collection" to collection, "rkey" to rkey, "record" to record
            ))
        }
        suspend fun toColibri() = call(token, did, "POST", "social.colibri.beta.polyfill.applyWrites", body = mapOf(
            "space" to channel,
            "writes" to listOf(buildMap<String, Any?> {
                put("\$type", "social.colibri.beta.polyfill.applyWrites#$kind")
                put("collection", collection); put("rkey", rkey)
                if (kind != "delete") put("value", record)
            })
        ))
        suspend fun once(pds: Boolean) { if (pds) toPds() else toColibri() }
        val pds = writesToPds(token, did)
        try {
            once(pds)
        } catch (e: ColibriException) {
            if (!e.hostMismatch) throw e
            // Asked again (a PDS may have just gained spaces, or lost them).
            val now = writesToPds(token, did, fresh = true)
            once(if (now != pds) now else !pds)
        }
    }

    /** Your own message as stored, when your PDS holds it (null otherwise:
     *  Colibri's server only lets Colibri read it back). */
    private suspend fun ownRecord(token: String, did: String, channel: String, rkey: String): JsonObject? {
        if (!writesToPds(token, did)) return null
        return runCatching {
            call(token, did, "GET", "com.atproto.space.getRecord", proxy = null, query = listOf(
                "space" to channel, "repo" to did, "collection" to Colibri.MESSAGE, "rkey" to rkey
            ))["value"] as? JsonObject
        }.getOrNull()
    }

    /**
     * Rewrites your own message with new [text] and [facets], keeping the
     * rest of it (reply, attachments, when it was sent). False when the rest
     * can't be kept: attachments on a message only Colibri's server holds.
     */
    suspend fun editMessage(
        token: String, did: String, channel: String, message: ColibriMessage,
        text: String, facets: List<Map<String, Any?>>
    ): Boolean {
        val stored = ownRecord(token, did, channel, message.rkey)
        if (stored == null && message.attachments.isNotEmpty()) return false
        val kept: Map<String, Any?> = stored?.filterKeys { it != "facets" && it != "text" && it != "updatedAt" }
            ?.mapValues { (_, v) -> com.mediaviewer.json.kxJsonToAny(v) }
            ?: buildMap {
                put("createdAt", message.createdAt)
                message.replyTo?.let { r ->
                    put("parent", mapOf("did" to r.author.did, "rkey" to r.rkey))
                    if (r.uri.isNotBlank()) put("parentUri", r.uri)
                }
            }
        val record = kept + buildMap<String, Any?> {
            put("\$type", Colibri.MESSAGE)
            put("text", text)
            if (facets.isNotEmpty()) put("facets", facets)
            put("updatedAt", com.mediaviewer.platform.nowIsoString())
        }
        write(token, did, channel, "update", Colibri.MESSAGE, message.rkey, record)
        return true
    }

    suspend fun deleteMessage(token: String, did: String, channel: String, rkey: String) =
        write(token, did, channel, "delete", Colibri.MESSAGE, rkey, null)

    /** Reacts to [message] with [emoji]; the reaction's record key. */
    suspend fun addReaction(token: String, did: String, channel: String, message: ColibriMessage, emoji: String, emojiUri: String? = null): String {
        val rkey = newTid()
        write(token, did, channel, "create", Colibri.REACTION, rkey, buildMap {
            put("\$type", Colibri.REACTION)
            put("emoji", emoji)
            // (A custom emoji names its record, so people without it still see it.)
            if (emojiUri != null) put("customEmoji", mapOf("uri" to emojiUri))
            put("target", mapOf("did" to message.author.did, "rkey" to message.rkey))
            if (message.uri.isNotBlank()) put("uri", message.uri)
        })
        return rkey
    }

    /**
     * Takes back your [emoji] reaction to [message]. [known] is its record
     * key when this device made it; otherwise it's looked up on your PDS
     * (where Colibri's server holds it instead, it can't be found: false).
     */
    suspend fun removeReaction(token: String, did: String, channel: String, message: ColibriMessage, emoji: String, known: String?): Boolean {
        val rkey = known ?: findReaction(token, did, channel, message, emoji) ?: return false
        write(token, did, channel, "delete", Colibri.REACTION, rkey, null)
        return true
    }

    private suspend fun findReaction(token: String, did: String, channel: String, message: ColibriMessage, emoji: String): String? {
        if (!writesToPds(token, did)) return null
        var cursor: String? = null
        repeat(10) {
            val page = call(token, did, "GET", "com.atproto.space.listRecords", proxy = null, query = listOfNotNull(
                "space" to channel, "repo" to did, "collection" to Colibri.REACTION, "limit" to 100,
                cursor?.let { "cursor" to it }
            ))
            page.arr("records").forEach { e ->
                val r = e as? JsonObject ?: return@forEach
                val v = r["value"] as? JsonObject ?: return@forEach
                if (v.str("emoji") != emoji) return@forEach
                val target = v["target"] as? JsonObject
                val hit = (v.str("uri") != null && v.str("uri") == message.uri && message.uri.isNotBlank()) ||
                    (target?.str("did") == message.author.did && target?.str("rkey") == message.rkey)
                if (hit) return r.str("rkey") ?: r.str("uri")?.substringAfterLast('/')
            }
            cursor = page.str("cursor") ?: return null
        }
        return null
    }

    // ── Reading the replies ──

    private fun space(o: JsonObject): ColibriSpace? {
        val did = o.str("did") ?: return null
        return ColibriSpace(
        did = did,
        name = o.str("name").orEmpty().ifBlank { "Space" },
        description = o.str("description").orEmpty(),
        picture = o.str("picture"),
        banner = o.str("banner"),
        memberCount = (o["memberCount"] as? JsonPrimitive)?.intOrNull ?: 0,
        isMember = ((o["viewer"] as? JsonObject)?.bool("isMember")) ?: true
        )
    }

    private fun author(o: JsonObject?): ColibriAuthor {
        val did = o?.str("did").orEmpty()
        val handle = o?.str("handle").orEmpty()
        return ColibriAuthor(did, handle, o?.str("displayName").orEmpty().ifBlank { handle.ifBlank { did } }, o?.str("avatar"))
    }

    private fun message(o: JsonObject, me: String, nested: Boolean = false): ColibriMessage? {
        // (A reply to a deleted message carries a stand-in without text.)
        val rkey = o.str("rkey") ?: return null
        return ColibriMessage(
            rkey = rkey,
            uri = o.str("uri").orEmpty(),
            author = author(o["author"] as? JsonObject),
            text = o.str("text").orEmpty(),
            facets = o.arr("facets"),
            createdAt = o.str("createdAt").orEmpty(),
            edited = o.str("updatedAt") != null,
            replyTo = if (nested) null else (o["parent"] as? JsonObject)?.let { message(it, me, nested = true) },
            attachments = o.arr("attachments").mapNotNull { e ->
                val a = e as? JsonObject ?: return@mapNotNull null
                ColibriAttachment(
                    url = a.str("url") ?: return@mapNotNull null, previewUrl = a.str("previewUrl"),
                    mimeType = a.str("mimeType").orEmpty(),
                    width = (a["width"] as? JsonPrimitive)?.intOrNull ?: 0,
                    height = (a["height"] as? JsonPrimitive)?.intOrNull ?: 0,
                    name = a.str("name").orEmpty()
                )
            },
            embeds = o.arr("embeds").mapNotNull { e ->
                val x = e as? JsonObject ?: return@mapNotNull null
                val image = x["image"] as? JsonObject
                val media = x.arr("media").singleOrNull() as? JsonObject
                val provider = x["provider"] as? JsonObject
                val writer = x["author"] as? JsonObject
                fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
                ColibriEmbed(
                    uri = x.str("uri") ?: return@mapNotNull null,
                    imageUrl = image?.str("url"),
                    width = image?.int("width") ?: media?.int("width") ?: 0,
                    height = image?.int("height") ?: media?.int("height") ?: 0,
                    gifvPoster = media?.takeIf { it.str("kind") == "gifv" }?.let { it.str("previewUrl") ?: image?.str("url") },
                    title = x.str("title")?.takeIf { it.isNotBlank() },
                    description = x.str("description")?.takeIf { it.isNotBlank() },
                    siteName = x.str("siteName")?.takeIf { it.isNotBlank() },
                    themeColor = x.str("themeColor"),
                    layout = x.str("layout"),
                    imageWidth = image?.int("width") ?: 0, imageHeight = image?.int("height") ?: 0,
                    providerName = provider?.str("name")?.takeIf { it.isNotBlank() },
                    providerUrl = provider?.str("url"), providerIcon = provider?.str("icon"),
                    authorName = writer?.str("name")?.takeIf { it.isNotBlank() }, authorHandle = writer?.str("handle"),
                    authorUrl = writer?.str("url"), authorAvatar = writer?.str("avatar"),
                    videoUrl = (x["video"] as? JsonObject)?.str("url"),
                    media = x.arr("media").mapNotNull { me ->
                        val mo = me as? JsonObject ?: return@mapNotNull null
                        ColibriEmbedMedia(
                            kind = mo.str("kind") ?: return@mapNotNull null, url = mo.str("url") ?: return@mapNotNull null,
                            previewUrl = mo.str("previewUrl"), width = mo.int("width") ?: 0, height = mo.int("height") ?: 0,
                            alt = mo.str("alt"), mimeType = mo.str("mimeType")
                        )
                    },
                    postBody = (x["post"] as? JsonObject)?.arr("body")?.mapNotNull { b ->
                        (b as? JsonObject)?.arr("spans")?.joinToString("") { sp -> (sp as? JsonObject)?.str("text").orEmpty() }
                    },
                    publishedAt = x.str("publishedAt")
                )
            },
            suppressedEmbeds = o.arr("suppressedEmbeds").mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content },
            reactions = o.arr("reactions").mapNotNull { e ->
                val r = e as? JsonObject ?: return@mapNotNull null
                ColibriReaction(
                    emoji = r.str("emoji") ?: return@mapNotNull null,
                    count = (r["count"] as? JsonPrimitive)?.intOrNull ?: 0,
                    mine = r.bool("viewerReacted") ?: (r.arr("reactors").any { (it as? JsonPrimitive)?.content == me }),
                    emojiUri = (r["customEmoji"] as? JsonObject)?.str("uri"),
                    reactors = r.arr("reactors").mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                )
            }
        )
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()

    /** A timestamp record key (TID), as createRecord would pick. */
    private fun newTid(): String {
        val chars = "234567abcdefghijklmnopqrstuvwxyz"
        val micros = com.mediaviewer.platform.currentTimeMillis() * 1000 + (com.mediaviewer.platform.nanoTime() / 1000) % 1000
        var v = (micros shl 10) or kotlin.random.Random.nextLong(0, 1024)
        val out = CharArray(13)
        for (i in 12 downTo 0) { out[i] = chars[(v and 31).toInt()]; v = v ushr 5 }
        return out.concatToString()
    }
}
