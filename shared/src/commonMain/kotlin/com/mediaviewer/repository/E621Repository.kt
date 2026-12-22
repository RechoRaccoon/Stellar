package com.mediaviewer.repository

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mediaviewer.model.*
import com.mediaviewer.network.NetworkClient

class E621Repository {

    private val api = NetworkClient.buildE621Api()

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun basicAuth(username: String, apiKey: String): String {
        val creds = "$username:$apiKey"
        return "Basic " + kotlin.io.encoding.Base64.Default.encode(creds.encodeToByteArray())
    }

    /** e621 didn't answer someone without an account: then posts of it only
     *  show once one is connected (see E621Notice). */
    var guestsRefused by androidx.compose.runtime.mutableStateOf(false)
        private set

    private fun authOrNull(username: String, apiKey: String): String? = if (username.isBlank() || apiKey.isBlank()) null else basicAuth(username, apiKey)

    suspend fun searchPosts(username: String, apiKey: String, tags: String, page: Int = 1)
        : Result<List<MediaItem>> = searchPage(username, apiKey, tags, page).map { it.first }

    /** One page of what [tags] finds, and whether there may be another (a
     *  page can come out shorter than it was, see toMediaItem). Works
     *  without an account. */
    suspend fun searchPage(username: String, apiKey: String, tags: String, page: Int = 1, limit: Int = 75)
        : Result<Pair<List<MediaItem>, Boolean>> = runCatching {
        val auth = authOrNull(username, apiKey)
        val resp = api.searchPosts(auth, tags.ifBlank { "order:hot" }, page, limit)
        if (auth == null) guestsRefused = resp.code() == 401 || resp.code() == 403
        val posts = resp.body() ?: error("e621 search failed (${resp.code()})")
        posts.mapNotNull { it.toMediaItem() } to (posts.size >= limit)
    }

    suspend fun getFavorites(username: String, apiKey: String, page: Int = 1)
        : Result<List<MediaItem>> = runCatching {
        val resp = api.getFavorites(basicAuth(username, apiKey), page)
        resp.body()?.mapNotNull { it.toMediaItem() } ?: error("Favorites failed: ${resp.code()}")
    }

    /** Batch-hydrates arbitrary e621 post URIs into MediaItems — used by
     *  the AI Tagging feature's search, mirroring
     *  BlueskyRepository.getPostsByUris. e621 has no dedicated
     *  get-posts-by-id endpoint, but its search endpoint accepts an `id:`
     *  tag filter that does the same job. */
    suspend fun getPostsByUris(username: String, apiKey: String, uris: List<String>): Result<List<MediaItem>> = runCatching {
        val ids = uris.mapNotNull { it.substringAfterLast('/').toIntOrNull() }
        if (ids.isEmpty()) return@runCatching emptyList()
        val items = mutableListOf<MediaItem>()
        ids.chunked(40).forEach { batch ->
            val resp = api.searchPosts(authOrNull(username, apiKey), "id:${batch.joinToString(",")}", 1)
            resp.body()?.mapNotNullTo(items) { it.toMediaItem() }
        }
        items
    }

    suspend fun getComments(username: String, apiKey: String, postId: Int)
        : Result<List<CommentItem>> = runCatching {
        val resp = api.getComments(authOrNull(username, apiKey), postId = postId)
        (resp.body() ?: error("Comments failed: ${resp.code()}")).map { c ->
            CommentItem(
                id                = c.id.toString(),
                authorHandle      = c.creator_name,
                authorDisplayName = c.creator_name,
                authorAvatarUrl   = null,
                body              = c.body,
                createdAt         = c.created_at,
                likeCount         = c.score
            )
        }
    }

    suspend fun createComment(username: String, apiKey: String, postId: Int, body: String)
        : Result<Unit> = runCatching {
        val resp = api.createComment(basicAuth(username, apiKey), postId, body)
        if (!resp.isSuccessful) error("Comment failed: ${resp.code()}")
    }

    suspend fun addFavorite(username: String, apiKey: String, postId: Int): Result<Unit> = runCatching {
        val resp = api.addFavorite(basicAuth(username, apiKey), postId)
        if (!resp.isSuccessful) error("Favorite failed: ${resp.code()}")
    }

    suspend fun removeFavorite(username: String, apiKey: String, postId: Int): Result<Unit> = runCatching {
        val resp = api.removeFavorite(basicAuth(username, apiKey), postId)
        if (!resp.isSuccessful) error("UnFavorite failed: ${resp.code()}")
    }

    suspend fun votePost(username: String, apiKey: String, postId: Int, vote: Int): Result<Unit> = runCatching {
        val resp = api.votePost(basicAuth(username, apiKey), postId, vote)
        if (!resp.isSuccessful) error("Vote failed: ${resp.code()}")
    }

    suspend fun voteComment(username: String, apiKey: String, commentId: Int, vote: Int): Result<Unit> = runCatching {
        val resp = api.voteComment(basicAuth(username, apiKey), commentId, vote)
        if (!resp.isSuccessful) error("CommentVote failed: ${resp.code()}")
    }

    private fun E621Post.toMediaItem(): MediaItem? {
        // Never shown, whatever the account's own settings are.
        if (rating != "s" && (tags.general + tags.species + tags.character + tags.meta).any { it == "young" }) return null
        val file  = files.original
        val url   = file.url ?: return null
        val thumb = files.preview.jpg ?: files.sample?.jpg ?: url
        val isVid = files.meta.ext in listOf("webm", "mp4")
        val artist = tags.artist.firstOrNull() ?: "unknown"
        // Profile "Posts" tab redesign: e621 always reports the original
        // file's pixel dimensions, so the ratio is exact (unlike Bluesky,
        // where it's only present when the poster's client bothered to
        // report one).
        val ratio = if (file.width > 0 && file.height > 0) file.width.toFloat() / file.height.toFloat() else null
        return MediaItem(
            id               = id.toString(),
            mediaUrl         = url,
            thumbUrl         = thumb,
            // Tagging-speed fix: e621's "sample" rendition (~850px longest
            // edge JPEG) instead of the full original file — which for
            // e621 posts is routinely a multi-MB, sometimes multi-ten-MB,
            // PNG. Only used by TaggingRepository; falls back to `url`
            // itself when a post has no sample (small originals below the
            // site's sample threshold don't get one).
            taggingUrl       = files.sample?.jpg ?: url,
            isVideo          = isVid,
            videoPlaylistUrl = if (isVid) url else null,
            postUri          = "https://e621.net/posts/$id",
            postCid          = id.toString(),
            author           = AuthorInfo(did = artist, handle = artist, displayName = artist, avatarUrl = null),
            isBookmarked     = stats.is_favorited,
            likeCount        = stats.score.total,
            replyCount       = stats.comment_count,
            e621PostId       = id,
            e621Score        = stats.score.total,
            tags             = (tags.general + tags.species + tags.character + tags.artist).take(20).joinToString(" "),
            aspectRatio      = ratio,
            // (As Bluesky's times are written, so the two sort together.)
            createdAt        = runCatching { com.mediaviewer.util.isoStringOf(com.mediaviewer.platform.parseIsoOffsetDateTimeMillis(created_at)) }.getOrNull(),
            // Its rating as Bluesky's label for the same thing, so Settings'
            // NSFW choice goes for it too.
            labels           = if (!com.mediaviewer.util.UiToggles.v3Ui) emptyList() else when (rating) { "e" -> listOf("porn"); "q" -> listOf("sexual"); else -> emptyList() }
        )
    }
}
