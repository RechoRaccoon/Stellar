package com.mediaviewer.repository

import com.mediaviewer.model.RockskyTrack
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.model.RockskyWrapped
import com.mediaviewer.model.RockskyWrappedEntry
import com.mediaviewer.network.NetworkClient
import com.mediaviewer.network.RockskyNowPlayingDto
import com.mediaviewer.network.RockskyScrobbleDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Item 16: Rocksky (rocksky.app) music-scrobbling integration — powers the
 *  profile's "Music History" tab and the "Listening to ..." bio line. See
 *  RockskyApi's own doc comment for the endpoints/lexicon this is built
 *  from, and its own note on field names: the scrobble fields were verified
 *  against a live actor-endpoint response (2026-09-18), while the
 *  now-playing fields are reconstructed from public docs. Every parse here is
 *  best-effort: a track missing a title/artist is dropped rather than shown
 *  blank, and any network/parse failure degrades to an empty/null result
 *  (this is a nice-to-have overlay on someone's profile, never something
 *  worth surfacing an error for). */
class RockskyRepository {

    private val api = NetworkClient.buildRockskyApi()

    private fun RockskyScrobbleDto.toModel(): RockskyTrack? {
        val title = title ?: track?.title ?: return null
        val artist = artist ?: track?.artist ?: return null
        return RockskyTrack(
            title = title,
            artist = artist,
            album = album ?: track?.album ?: "",
            albumArtUrl = albumArt ?: cover ?: track?.albumArt,
            playedAt = date ?: createdAt ?: "",
            uri = uri ?: ""
        )
    }

    private fun RockskyNowPlayingDto.toModel(): RockskyTrack? {
        val playing = isPlaying ?: playing ?: true
        if (!playing) return null
        val title = title ?: track?.title ?: return null
        val artist = artist ?: track?.artist ?: return null
        return RockskyTrack(
            title = title,
            artist = artist,
            album = album ?: track?.album ?: "",
            albumArtUrl = albumArt ?: track?.albumArt
        )
    }

    /** [did]'s scrobble history, most recent first — the Music History tab. */
    suspend fun getScrobbles(did: String, limit: Int = 30, offset: Int = 0): Result<List<RockskyTrack>> =
        withContext(ioDispatcher) {
            runCatching {
                val resp = api.getScrobbles(did, limit, offset)
                val dtos = resp.body()?.scrobbles ?: error("getScrobbles ${resp.code()}")
                dtos
                    // Belt-and-braces: only ever surface the profile owner's
                    // own scrobbles. The actor endpoint returns
                    // {"scrobbles":[]} for DIDs with no Rocksky data, but if
                    // a response ever leaked entries from the global feed,
                    // their record URIs wouldn't live under this DID —
                    // drop any such stragglers so the tab can't show
                    // someone else's tracks.
                    .filter { dto ->
                        val uri = dto.uri ?: return@filter true
                        uri.startsWith("at://$did/")
                    }
                    .mapNotNull { it.toModel() }
            }
        }

    /** What [inferNowPlaying] found: whether the account has any Music
     *  History at all, and the inferred "Listening to" track (null = none). */
    data class InferredNowPlaying(val hasHistory: Boolean, val track: RockskyTrack?)

    /**
     * "Listening to" workaround: Rocksky's live now-playing endpoints rarely
     * answer, so the latest scrobble stands in for it. If that song started
     * less than [windowMs] (5 minutes) ago, it's shown as what the person is
     * listening to until 5 minutes after it started — i.e. whatever is left
     * of the 5 minutes once the time since it started is taken off. A newer
     * song showing up in the history replaces it (the caller re-checks).
     */
    suspend fun inferNowPlaying(did: String, windowMs: Long = 5 * 60_000L): InferredNowPlaying = withContext(ioDispatcher) {
        runCatching {
            val resp = api.getScrobbles(did, 1, 0)
            val dto = resp.body()?.scrobbles?.firstOrNull()
                ?.takeIf { d -> d.uri?.startsWith("at://$did/") != false }
                ?: return@runCatching InferredNowPlaying(false, null)
            val startMs = parseTimeMs(dto.date ?: dto.createdAt) ?: return@runCatching InferredNowPlaying(true, null)
            val now = com.mediaviewer.platform.currentTimeMillis()
            val endsAt = startMs + windowMs
            // A little tolerance for a scrobble clock slightly ahead of ours.
            if (now < startMs - 60_000L || now >= endsAt) return@runCatching InferredNowPlaying(true, null)
            InferredNowPlaying(true, dto.toModel()?.copy(endsAtMs = endsAt))
        }.getOrDefault(InferredNowPlaying(false, null))
    }

    private fun parseTimeMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        raw.toLongOrNull()?.let { n -> return if (n < 10_000_000_000L) n * 1000 else n }
        return runCatching { com.mediaviewer.platform.parseIsoInstantMillis(raw) }.getOrNull()
            ?: runCatching { com.mediaviewer.platform.parseIsoOffsetDateTimeMillis(raw) }.getOrNull()
            ?: runCatching { com.mediaviewer.platform.parseIsoLocalDateTimeUtcMillis(raw) }.getOrNull()
    }

    /** [did]'s live now-playing track, or null if nothing is currently
     *  playing (or the account has no scrobbler connected at all) — the
     *  "Listening to ..." bio line. Tries the general player endpoint
     *  first, then falls back to the Spotify-specific one, since not every
     *  scrobbler integration necessarily answers the general one. */
    suspend fun getNowPlaying(did: String): RockskyTrack? = withContext(ioDispatcher) {
        // (This phone's own scrobbler first: it knows before any server does.)
        com.mediaviewer.util.RockskyScrobbler.localNowPlaying(did) ?: getStatus(did) ?: runCatching {
            val resp = api.getCurrentlyPlaying(did)
            if (resp.isSuccessful) resp.body()?.toModel() else null
        }.getOrNull()
            ?: runCatching {
                val resp = api.getSpotifyCurrentlyPlaying(did)
                if (resp.isSuccessful) resp.body()?.toModel() else null
            }.getOrNull()
    }

    /**
     * [did]'s official "listening to" status: the `app.rocksky.actor.status`
     * record in their own repo, which Rocksky's server keeps for the players
     * it's connected to and Stellar's built-in scrobbler writes the moment a
     * song starts. Read straight from the account's PDS, so it's as live as
     * it gets. Null when there is none, or when it has run out — the record
     * says when (otherwise: the end of the song plus a little, or ten
     * minutes for a song of unknown length).
     */
    private suspend fun getStatus(did: String): RockskyTrack? = runCatching {
        val pds = com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(did)
        val response = com.mediaviewer.network.PlainHttp.get(
            "$pds/xrpc/com.atproto.repo.getRecord",
            query = listOf("repo" to did, "collection" to "app.rocksky.actor.status", "rkey" to "self")
        )
        if (response.code !in 200..299) return@runCatching null
        val value = com.mediaviewer.json.JSONObject(response.body.decodeToString()).optJSONObject("value") ?: return@runCatching null
        val track = value.optJSONObject("track") ?: return@runCatching null
        val title = track.optString("name").takeIf { it.isNotBlank() } ?: return@runCatching null
        val started = parseTimeMs(value.optString("startedAt")) ?: return@runCatching null
        val duration = track.optLong("durationMs")
        val endsAt = parseTimeMs(value.optString("expiresAt").takeIf { it.isNotBlank() })
            ?: if (duration > 0) started + duration + com.mediaviewer.util.RockskyScrobbler.NOW_PLAYING_GRACE_MS else started + 10 * 60_000L
        if (com.mediaviewer.platform.currentTimeMillis() >= endsAt) return@runCatching null
        RockskyTrack(
            title = title, artist = track.optString("artist"), album = track.optString("album"),
            albumArtUrl = track.optString("albumCoverUrl").takeIf { it.startsWith("http") },
            endsAtMs = endsAt
        )
    }.getOrNull()

    /** [did]'s Rocksky year in review for [year] (Rocksky "Wrapped"), or a
     *  failure. A year with no plays comes back with totalScrobbles 0. */
    suspend fun getWrapped(did: String, year: Int): Result<RockskyWrapped> = withContext(ioDispatcher) {
        runCatching {
            val resp = api.getWrapped(did, year)
            val w = resp.body() ?: error("getWrapped ${resp.code()}")
            RockskyWrapped(
                year = w.year ?: year,
                totalScrobbles = w.totalScrobbles ?: 0L,
                listeningMinutes = w.totalListeningTimeMinutes ?: 0L,
                newArtists = w.newArtistsCount ?: 0L,
                longestStreakDays = w.longestStreak ?: 0L,
                peakHourUtc = w.mostActiveHour?.takeIf { it in 0..23 },
                bestDayDate = w.mostActiveDay?.date,
                bestDayPlays = w.mostActiveDay?.count ?: 0L,
                topTracks = w.topTracks.orEmpty().mapIndexedNotNull { i, t ->
                    val title = t.title?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
                    RockskyWrappedEntry(t.id ?: t.uri ?: "t$i", title, t.artist.orEmpty(), t.albumArt?.takeIf { it.isNotBlank() }, t.playCount ?: 0L)
                },
                topArtists = w.topArtists.orEmpty().mapIndexedNotNull { i, a ->
                    val name = a.name?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
                    RockskyWrappedEntry(a.id ?: a.uri ?: "a$i", name, "", a.picture?.takeIf { it.isNotBlank() }, a.playCount ?: 0L)
                },
                topAlbums = w.topAlbums.orEmpty().mapIndexedNotNull { i, a ->
                    val title = a.title?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
                    RockskyWrappedEntry(a.id ?: a.uri ?: "l$i", title, a.artist.orEmpty(), a.albumArt?.takeIf { it.isNotBlank() }, a.playCount ?: 0L)
                },
                topGenres = w.topGenres.orEmpty().mapNotNull { g ->
                    val name = g.genre?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    name to (g.count ?: 0L)
                }
            )
        }
    }

    /** Every year [did] has scrobbles in, newest first, or null if that can't
     *  be told right now (it's never guessed: a year that's shown is one with
     *  something in it). Found by looking at a few single plays in the
     *  (newest-first) list instead of reading all of it: two plays from the
     *  same year, or from two years in a row, have no other year between them,
     *  so only a gap is looked into further. Years are calendar years in UTC,
     *  matching getWrapped. */
    suspend fun getYears(did: String): List<Int>? = withContext(ioDispatcher) {
        runCatching {
            val total = api.getStats(did).body()?.scrobbles ?: return@runCatching null
            if (total <= 0L) return@runCatching emptyList()
            suspend fun yearAt(offset: Int): Int {
                val play = api.getScrobbles(did, 1, offset).body()?.scrobbles?.firstOrNull() ?: error("no play at $offset")
                return com.mediaviewer.platform.utcYearOf(parseTimeMs(play.date ?: play.createdAt) ?: error("no date at $offset"))
            }
            val years = mutableSetOf<Int>()
            suspend fun look(newer: Int, newerYear: Int, older: Int, olderYear: Int) {
                years += newerYear; years += olderYear
                if (newerYear - olderYear < 2 || older - newer < 2) return
                val middle = newer + (older - newer) / 2
                val year = yearAt(middle)
                look(newer, newerYear, middle, year)
                look(middle, year, older, olderYear)
            }
            val last = (total - 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val newest = yearAt(0)
            look(0, newest, last, if (last == 0) newest else yearAt(last))
            years.sortedDescending()
        }.getOrNull()
    }

    /** Whether [did] has any scrobbles at all, or null if that can't be told. */
    suspend fun hasScrobbles(did: String): Boolean? = withContext(ioDispatcher) {
        runCatching { api.getStats(did).body()?.scrobbles }.getOrNull()?.let { it > 0L }
    }
}
