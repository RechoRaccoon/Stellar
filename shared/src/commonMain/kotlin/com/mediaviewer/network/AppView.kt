package com.mediaviewer.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Stellar's own AppView (the repo's appview/, on Cloudflare): what Bluesky
 * can't answer. Everyone's Popfeed reviews by title, and the tags people put
 * on posts.
 *
 * It's asked without saying who's asking (but for moderation), and has no pictures: only which
 * cover on Bluesky is a title's (one without is found by rememberTitleCover).
 */
class AppView(baseUrl: String = URL, profile: HttpProfile = HttpProfile.ROCKSKY) : ApiClient(baseUrl, profile) {
    suspend fun titles(words: String): Response<TitlesAnswer> = call("GET", "titles", query = listOf("q" to words))

    /** The reviews of what a Popfeed record calls [kind] and [ids]. */
    suspend fun reviews(kind: String?, ids: String?, name: String, year: String?): Response<ReviewsAnswer> =
        call("GET", "reviews", query = listOf("kind" to kind, "ids" to ids, "name" to name, "year" to year))

    /** Everyone's newest reviews, one of each title. */
    suspend fun newReviews(cursor: Long? = null): Response<NewReviewsAnswer> = call("GET", "reviews/new", query = listOf("cursor" to cursor))

    /** Whether what only an AI found counts for what's found: a setting. */
    private val ai: Int? get() = if (com.mediaviewer.util.UiToggles.aiTagResults) 1 else null

    /** Posts with every one of [tags] ("a|b": either of them), none of [not],
     *  and by [by], newest first. */
    suspend fun posts(tags: List<String>, not: List<String> = emptyList(), by: String? = null, cursor: Long? = null): Response<PostsAnswer> =
        call("GET", "posts", query = listOf("tag" to tags, "not" to not, "by" to by, "cursor" to cursor, "ai" to ai))

    /** What everyone's tags of a post make, most agreed on first. */
    suspend fun tagged(uri: String): Response<TaggedAnswer> = call("GET", "tagged", query = listOf("uri" to uri, "ai" to ai))

    /** The same for up to 100 posts at once, without how many posts each tag has. */
    suspend fun taggedAll(uris: List<String>): Response<TaggedAllAnswer> = call("POST", "tagged", body = json(mapOf("uris" to uris)))

    /** One tag, and what it's linked to. */
    suspend fun tag(tag: String): Response<TagAnswer> = call("GET", "tag", query = listOf("tag" to tag, "ai" to ai))

    /** Tags starting with [start], or that have another word that does. */
    suspend fun tags(start: String): Response<TagsAnswer> = call("GET", "tags", query = listOf("q" to start))

    /** The profile colors up to 100 people picked ("#RRGGBB"); whoever isn't
     *  in it picked none. */
    suspend fun colors(dids: List<String>): Response<ColorsAnswer> = call("POST", "colors", body = json(mapOf("dids" to dids)))

    /** The feeds this AppView makes (the Stellar feed), as Bluesky reads them. */
    suspend fun describeFeeds(): Response<FeedsAnswer> = call("GET", "xrpc/app.bsky.feed.describeFeedGenerator")

    /** Everyone whose profile icon is square or moves. */
    suspend fun icons(): Response<IconsAnswer> = call("GET", "icons")

    /** This app is open ([id]: its own random one): how many people have used
     *  Stellar, and how many have it open now. */
    suspend fun online(id: String): Response<OnlineAnswer> = call("POST", "online", body = json(mapOf("id" to id)))

    /** Themes people published, newest first; or the one at [uri]. */
    suspend fun themes(cursor: String? = null, uri: String? = null): Response<ThemesAnswer> = call("GET", "themes", query = listOf("cursor" to cursor, "uri" to uri))

    // ── Moderation ──

    /** What was done, newest first, as everyone may see it. */
    suspend fun modActions(cursor: Long?): Response<ModAnswer> = call("GET", "mod/actions", query = listOf("cursor" to cursor))
    /** What keeps [did] from something right now. */
    suspend fun limits(did: String): Response<ModAnswer> = call("GET", "limits", query = listOf("did" to did))
    /** One of the ones that have to know who's asking: [token] is made by their
     *  server for [name] alone (see BlueskyRepository.stellarToken). */
    suspend fun mod(name: String, token: String, body: kotlinx.serialization.json.JsonObject): Response<ModAnswer> =
        call("POST", "mod/$name", headers = listOf("Authorization" to "Bearer $token"), body = json(body))
    suspend fun modMe(token: String): Response<ModMe> =
        call("POST", "mod/me", headers = listOf("Authorization" to "Bearer $token"), body = json(kotlinx.serialization.json.JsonObject(emptyMap())))

    @Serializable data class Icon(
        val did: String = "", val square: Boolean = false,
        /** The moving one's id, in its owner's own repo. */
        val video: String? = null
    )
    /** What a theme's card shows. Shades are [vivid, light] of a thousand. */
    @Serializable data class Theme(
        val uri: String = "", val did: String = "", val name: String = "", val at: Long = 0,
        val fill: List<Int>? = null, val page: List<Int>? = null, val bar: List<Int>? = null, val strength: Int? = null,
        /** Its small pictures' ids, in its owner's own repo; [count]: how many icons
         *  there are, and [has]: which of the dock's, at the start. */
        val background: String? = null, val icons: String? = null, val has: List<String> = emptyList(), val count: Int = 0
    )
    @Serializable data class ThemesAnswer(val themes: List<Theme> = emptyList(), val cursor: String? = null)
    /** [every]: seconds to wait before saying so again (longer as more are
     *  open, so a day's stay under the free plan's limits). */
    @Serializable data class OnlineAnswer(val users: Int? = null, val online: Int? = null, val every: Int? = null)
    @Serializable data class IconsAnswer(val icons: List<Icon> = emptyList())
    @Serializable data class FeedsAnswer(val did: String = "", val feeds: List<Feed> = emptyList()) {
        @Serializable data class Feed(val uri: String = "")
    }
    @Serializable data class ColorsAnswer(val colors: Map<String, String> = emptyMap())
    @Serializable data class Title(
        val id: Long = 0, val kind: String = "", val title: String = "", val year: Int? = null,
        val ids: Map<String, String> = emptyMap(), val reviews: Int = 0,
        /** Out of 10. */
        val rating: Float? = null,
        /** Whose record holds its cover on Bluesky, and which (did/cid). */
        val cover: String? = null
    ) {
        val coverUrl: String? get() = cover?.split('/')?.takeIf { it.size == 2 }?.let { (did, cid) -> com.mediaviewer.util.ImageUrls.bskyCdnUrl(did, cid, wide = false) }
    }
    @Serializable data class Review(
        val uri: String = "", val did: String = "", val rating: Float? = null, val spoiler: Boolean = false, val text: String? = null,
        /** In seconds. */
        val at: Long = 0,
        /** What it's of (newReviews only). */
        val title: Title? = null
    )
    @Serializable data class Tag(
        val tag: String = "", val posts: Int = 0,
        /** How many more have it if what only an AI found counts. */
        val ai: Int = 0,
        /** Its other names, and words that only suggest it, that start with what was asked. */
        @SerialName("is") val names: List<String> = emptyList(), val finds: List<String> = emptyList(),
        /** What comes with it. */
        val adds: List<String> = emptyList()
    )
    /** [tag] [kind] ("is", "adds", "finds") [other]. */
    @Serializable data class TagLink(val id: Long = 0, val kind: String = "", val tag: String = "", val other: String = "", val at: Long = 0)
    @Serializable data class TagAnswer(val tag: String = "", val posts: Int = 0, val links: List<TagLink> = emptyList())
    @Serializable data class TitlesAnswer(val titles: List<Title> = emptyList())
    @Serializable data class ReviewsAnswer(val title: Title? = null, val reviews: List<Review> = emptyList(), val cursor: Long? = null)
    @Serializable data class NewReviewsAnswer(val reviews: List<Review> = emptyList(), val cursor: Long? = null)
    @Serializable data class PostsAnswer(val posts: List<String> = emptyList(), val cursor: Long? = null)
    @Serializable data class TaggedAnswer(
        val uri: String = "", val tags: List<String> = emptyList(),
        /** One that's there because of another → which. */
        val from: Map<String, String> = emptyMap(),
        /** What was really said, for one that's there by another name: votes are about that. */
        val words: Map<String, List<String>> = emptyMap(),
        /** Those of [tags] only an AI found; they're the last ones. */
        val ai: List<String> = emptyList(),
        /** Voted down: still listed, but in no search. */
        val low: List<String> = emptyList(),
        /** Decided by a trusted tagger or an admin: there whatever the votes are, or off the post. */
        val approved: List<String> = emptyList(),
        val removed: List<String> = emptyList(),
        /** How many people said or liked each, and how many disliked it. */
        val votes: Map<String, List<Int>> = emptyMap(),
        /** How many posts each has. */
        val posts: Map<String, Int> = emptyMap()
    )
    @Serializable data class TaggedAllAnswer(val posts: List<TaggedAnswer> = emptyList())
    @Serializable data class TagsAnswer(val tags: List<Tag> = emptyList(), val more: Boolean = false)

    companion object {
        const val URL = "https://stellar-appview.creatorharbor.workers.dev/"
        /** What a token for it is made out to, and what its methods start with. */
        const val SERVICE = "did:web:stellar-appview.creatorharbor.workers.dev"
        const val METHOD = "com.rechoraccoon.stellar.mod."
    }
}
