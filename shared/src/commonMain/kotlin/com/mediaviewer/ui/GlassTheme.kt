package com.mediaviewer.ui

import com.mediaviewer.ui.theme.CircleShape

import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.ui.zIndex

import kotlinx.coroutines.launch

import com.mediaviewer.platform.sharedPreferences


import com.mediaviewer.ui.compat.Build
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.mediaviewer.ui.compat.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil3.request.ImageRequest
import kotlinx.coroutines.async
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.util.rememberHapticTap

/** Bug fix: top-of-screen interactive rows (the feed's AuthorRow, the Hub
 *  header, Search/DM overlays' headers, …) used to pad themselves down by
 *  `WindowInsets.statusBars` alone. That works fine on a device with a
 *  normal status bar showing, but this app hides the status bar entirely
 *  (see MainActivity.hideSystemStatusBar) — and with it hidden, several
 *  devices report `WindowInsets.statusBars` as 0 instead of still holding
 *  space for the physical camera cutout, so real UI ends up drawn underneath
 *  it and gets visually clipped/obscured. [ProfileOverlay] already worked
 *  around this same issue locally with its own `topClearance` calculation;
 *  this is that same fix pulled out into one shared helper so every other
 *  top-of-screen surface can use it too: take whichever is tallest of the
 *  status bar inset, the display cutout inset, and a sane minimum, so
 *  content clears the cutout on every device regardless of whether the
 *  hidden status bar's own inset happens to still be reported or not.
 *  Deliberately only ever used for *top* padding on specific interactive
 *  rows, never as a full-screen inset — the background/title art behind
 *  those rows is still meant to extend all the way up under the cutout. */
@Composable
fun rememberTopCutoutClearance(minimum: Dp = 32.dp): Dp {
    // A browser window has no camera cutout: just a small margin.
    if (com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.WEB) return minOf(minimum, 10.dp)
    val cutoutTop = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Landscape: the camera is at a side, so no gap at the top (every page).
    val screen = com.mediaviewer.ui.compat.rememberScreenSizeDp()
    if (screen.width > screen.height) return maxOf(cutoutTop, statusBarTop, minOf(minimum, 10.dp))
    return maxOf(cutoutTop, statusBarTop, minimum)
}

/** Landscape: the room a page leaves on its left and right — just the
 *  camera cutout's depth (whichever side it's on), used on BOTH sides so
 *  the page sits evenly. (No cutout, or the web: 0.) */
@Composable
fun rememberLandscapeSideInset(): Dp {
    if (com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.WEB) return 0.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    val cutout = WindowInsets.displayCutout
    val px = maxOf(cutout.getLeft(density, dir), cutout.getRight(density, dir))
    return with(density) { px.toDp() }
}

/** Landscape Settings and the composer: how far their content sits from
 *  the screen's left and right edges — just clear of the camera cutout
 *  (a small margin when there's none). */
@Composable
fun rememberLandscapeEdgePadding(): Dp = maxOf(rememberLandscapeSideInset(), 12.dp)

/** The actual color-sampling work behind [rememberDominantColor], factored
 *  out as a plain suspend function so non-composable call sites (the
 *  app-launch and feed-open pixel transition wiring in AppRoot, which need
 *  an explicit "done" signal to know when to reveal the real UI) can await
 *  the same real fetch+sample work directly instead of only being able to
 *  observe it asynchronously through composition. */
suspend fun fetchDominantColor(context: com.mediaviewer.platform.PlatformContext, url: String): Color {
    if (url.isBlank()) return Color(0xFF2C2C2C)
    val cached = cachedDominantColor(url)
    if (cached != null) return cached
    try {
        val c = com.mediaviewer.ui.compat.sampleAverageColor(context, url, 16)
        if (c != null) {
            putDominantColor(url, c)
            return c
        }
    } catch (_: Exception) { /* fall through to default below */ }
    return Color(0xFF2C2C2C)
}

/** Colors already sampled this session, by URL. Every glass surface, tint
 *  and transition asks for these over and over (the Hub, profiles and the
 *  notch all re-derive "your color" each time they appear); without this,
 *  each appearance started from a grey placeholder and re-ran the image
 *  fetch, then recomposed its whole subtree again once the real color
 *  arrived — a visible flash and extra work on every menu switch. */
// A plain access-ordered LinkedHashMap with manual eviction: subclassing it
// (to override removeEldestEntry) crashes the Kotlin compiler's IR backend in
// a multiplatform module ("No override for FUN ... name:get").
private val dominantColorCache = com.mediaviewer.util.LruMap<String, Color>(300)

private fun putDominantColor(url: String, color: Color) = com.mediaviewer.platform.synchronizedCompat(dominantColorCache) {
    dominantColorCache[url] = color
}

/** [url]'s color if it's already been worked out this session. */
fun knownDominantColor(url: String): Color? = cachedDominantColor(url)

private fun cachedDominantColor(url: String): Color? = com.mediaviewer.platform.synchronizedCompat(dominantColorCache) { dominantColorCache[url] }

/** The signed-in account, set from AppRoot, so every "your color" surface
 *  outside the profile page can use the exact same banner/avatar blend the
 *  profile page itself uses. [loaded] = the profile (and so its banner, or
 *  the lack of one) is actually known yet. */
object SelfProfileColors {
    var bannerUrl by mutableStateOf<String?>(null)
    var did by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false)

    /** The signed-in account's DID from the last run, read synchronously at
     *  launch. The live [did] only arrives once the saved login has loaded,
     *  a moment after the first frame — this lets "your color" come
     *  straight out of [ProfileColorStore] from the very first frame
     *  instead of starting grey and then shifting. */
    var savedDid by mutableStateOf<String?>(null)
        private set

    /** True once "your color" is the real one (or there's none to wait
     *  for). MainActivity holds the first frame until then, up to a short
     *  timeout, so the app opens already in your colors. */
    @kotlin.concurrent.Volatile var ready = false

    private var prefs: com.mediaviewer.platform.SharedPreferences? = null

    /** Call after [ProfileColorStore.init]. */
    fun init(context: com.mediaviewer.platform.PlatformContext) {
        if (prefs != null) return
        val p = context.sharedPreferences("self_profile_color")
        prefs = p
        savedDid = p.getString("did", null)?.takeIf { it.isNotBlank() }
        if (com.mediaviewer.util.UiToggles.overrideAppColors) ready = true
        savedDid?.let { if (ProfileColorStore.get(it) != null) ready = true }
    }

    fun rememberDid(value: String) {
        if (value.isBlank() || value == savedDid) return
        savedDid = value
        prefs?.edit()?.putString("did", value)?.apply()
    }
}

// Neutral (no hue): the old slightly-blue grey came out bright blue through
// vividAccent for the moment before a post's real color arrived.
private val PlaceholderGrey = Color(0xFF2C2C2C)

/** A profile's colors. Every profile now has ONE color (see
 *  [profileColorOf]), so [banner], [avatar] and [blended] are all that one
 *  color; the three names stay so every surface reading them keeps working. */
data class ProfileColors(val banner: Color, val avatar: Color) {
    constructor(single: Color) : this(single, single)

    /** (In v3 already the one shade it's drawn in: see [v3Fill].) */
    val blended: Color get() = own.let { if (com.mediaviewer.util.UiToggles.v3Ui) v3Fill(it) else it }

    /** The profile's color itself, whatever it's drawn in: the one that's kept. */
    val own: Color get() = Color(
        red = (banner.red + avatar.red) / 2f,
        green = (banner.green + avatar.green) / 2f,
        blue = (banner.blue + avatar.blue) / 2f,
        alpha = 1f
    )
}

/**
 * Every account's real profile colors, remembered by DID — in memory and on
 * disk — once they've been worked out from the real banner + avatar.
 *
 * Why: a profile's color needs its banner, and the banner only arrives with
 * the profile itself. Until then everything used to fall back to the avatar
 * alone (the old formula), so each profile opened in a slightly-off color
 * and then shifted to the real one; imageless blog cards never got the real
 * one at all. Now the last real color is used straight away, and accounts
 * seen for the first time get their banner looked up ([bannerResolver]).
 */
object ProfileColorStore {
    private var prefs: com.mediaviewer.platform.SharedPreferences? = null
    private val mem = HashMap<String, ProfileColors>()
    private val banners = HashMap<String, String?>()
    private val inFlight = HashMap<String, kotlinx.coroutines.CompletableDeferred<String?>>()

    /** Looks up accounts' banner URLs (null = it has none); one that's
     *  missing, or a failure, means "unknown". Set once from AppRoot. */
    @kotlin.concurrent.Volatile var bannerResolver: (suspend (dids: List<String>) -> Result<Map<String, String?>>)? = null

    fun init(context: com.mediaviewer.platform.PlatformContext) {
        if (prefs == null) prefs = context.sharedPreferences("profile_colors")
    }

    // ("c:" — the one color. The old "b:"/"a:" pairs are left unread, so
    // every account's color is worked out the new way once.)
    fun get(did: String): ProfileColors? {
        if (did.isBlank()) return null
        com.mediaviewer.platform.synchronizedCompat(mem) { mem[did]?.let { return it } }
        val p = prefs ?: return null
        // (What was worked out before the color leaned to the vivid ones shows
        // until it's worked out again: "v2:" isn't there for it, so it is.)
        val c = p.getInt("c3:$did", 0).takeIf { it != 0 } ?: p.getInt("c2:$did", 0).takeIf { it != 0 } ?: p.getInt("c:$did", 0)
        if (c == 0) return null
        return ProfileColors(Color(c)).also { com.mediaviewer.platform.synchronizedCompat(mem) { mem[did] = it } }
    }

    fun put(did: String, colors: ProfileColors) {
        if (did.isBlank()) return
        val old = com.mediaviewer.platform.synchronizedCompat(mem) { mem.put(did, colors) }
        if (old == colors) return
        prefs?.edit()?.putInt("c3:$did", colors.own.toArgb())?.apply()
    }

    /** The stored color, when it was worked out from this same [avatarUrl]
     *  within the last day: no need to look up the banner and sample both
     *  pictures again. (Every launch used to redo that for every avatar on
     *  screen: a profile read and a full-size banner download each.) */
    fun fresh(did: String, avatarUrl: String?): ProfileColors? {
        if (did.isBlank()) return null
        val p = prefs ?: return null
        val checked = p.getString("v3:$did", null) ?: return null
        val at = checked.substringAfterLast('|').toLongOrNull() ?: return null
        if (checked.substringBeforeLast('|') != avatarUrl.orEmpty()) return null
        val now = com.mediaviewer.platform.currentTimeMillis() / 1000
        if (now - at > FRESH_SECONDS || now < at) return null
        return get(did)
    }

    /** Notes that [did]'s stored color was just worked out from [avatarUrl]. */
    fun checked(did: String, avatarUrl: String?) {
        if (did.isBlank()) return
        val now = com.mediaviewer.platform.currentTimeMillis() / 1000
        prefs?.edit()?.putString("v3:$did", avatarUrl.orEmpty() + "|" + now)?.apply()
    }

    private const val FRESH_SECONDS = 24L * 60 * 60

    fun noteBanner(did: String, bannerUrl: String?) {
        if (did.isNotBlank()) com.mediaviewer.platform.synchronizedCompat(banners) { banners[did] = bannerUrl }
    }

    /** The account's banner: known already, or looked up once (shared by
     *  every card asking at the same time). Throws if it can't be found. */
    suspend fun banner(did: String): String? {
        com.mediaviewer.platform.synchronizedCompat(banners) { if (banners.containsKey(did)) return banners[did] }
        return ask(did).await()
    }

    /** The authors of a feed's posts (and their pictures), just loaded: their
     *  banners are asked for together, so a post's color never waits for a
     *  request of its own. Skips everyone whose color is known. */
    fun learnBanners(authors: List<Pair<String, String?>>) {
        // (And, all at once too, the colors they picked, from the AppView.)
        PickedColors.learn(authors.map { it.first })
        authors.distinctBy { it.first }.forEach { (did, avatarUrl) ->
            if (did.isBlank() || com.mediaviewer.platform.synchronizedCompat(banners) { banners.containsKey(did) }) return@forEach
            if (fresh(did, avatarUrl) == null) ask(did)
        }
    }

    // Whoever is asked for within the same moment goes in one request (25 at
    // most, Bluesky's limit). It used to be one request for each.
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + com.mediaviewer.platform.ioDispatcher)
    private val waiting = LinkedHashSet<String>()

    private fun ask(did: String): kotlinx.coroutines.Deferred<String?> = com.mediaviewer.platform.synchronizedCompat(inFlight) {
        inFlight[did]?.let { return@synchronizedCompat it }
        val answer = kotlinx.coroutines.CompletableDeferred<String?>()
        inFlight[did] = answer
        waiting += did
        if (waiting.size == 1) scope.launch {
            kotlinx.coroutines.delay(8)
            val all = com.mediaviewer.platform.synchronizedCompat(inFlight) { waiting.toList().also { waiting.clear() } }
            all.chunked(25).forEach { some -> launch { lookUp(some) } }
        }
        answer
    }

    private suspend fun lookUp(dids: List<String>) {
        val found = runCatching { (bannerResolver ?: error("no resolver"))(dids).getOrThrow() }
        found.getOrNull()?.forEach { (did, banner) -> noteBanner(did, banner) }
        dids.forEach { did ->
            val answer = com.mediaviewer.platform.synchronizedCompat(inFlight) { inFlight.remove(did) } ?: return@forEach
            val all = found.getOrNull()
            if (all != null && did in all) answer.complete(all[did])
            else answer.completeExceptionally(found.exceptionOrNull() ?: IllegalStateException("no such account"))
        }
    }
}

/** Works out (and remembers) a profile's real colors from its banner and
 *  avatar. [bannerKnown] false = the banner isn't known yet: it's looked
 *  up first (when [resolve]), and if it can't be, the remembered colors —
 *  or, for an account never seen before, the avatar alone — are returned
 *  without being stored. */
suspend fun fetchProfileColors(
    context: com.mediaviewer.platform.PlatformContext,
    did: String,
    avatarUrl: String?,
    bannerUrl: String?,
    bannerKnown: Boolean,
    resolve: Boolean = true
): ProfileColors {
    // A supporter who picked their own two profile colors: those, always.
    styledProfileColors(did)?.let { picked ->
        if (bannerKnown) ProfileColorStore.noteBanner(did, bannerUrl)
        ProfileColorStore.put(did, picked)
        return picked
    }
    if (!bannerKnown) ProfileColorStore.fresh(did, avatarUrl)?.let { return it }
    var banner = bannerUrl
    var known = bannerKnown
    if (known) ProfileColorStore.noteBanner(did, bannerUrl)
    else if (resolve && did.isNotBlank()) {
        runCatching { ProfileColorStore.banner(did) }.onSuccess { banner = it; known = true }
    }
    if (!known) return ProfileColorStore.get(did) ?: ProfileColors(fetchProfileColor(context, avatarUrl, null))
    // (A video banner or icon: its still, which is what's seen, rather than
    // the Bluesky picture, which can be another one altogether.)
    val style = com.mediaviewer.util.ProfileStyles.peek(did)
    suspend fun stillUrl(cid: String?) = cid?.let { runCatching { com.mediaviewer.worker.BlueskyBlobResolver.resolveBlobUrl(did, it) }.getOrNull() }
    val c = fetchProfileColor(context, stillUrl(style?.iconVideo?.still) ?: avatarUrl, stillUrl(style?.bannerVideo?.still) ?: banner)
    // (Grey means neither picture could be read: not worth keeping as checked.)
    return ProfileColors(c).also { ProfileColorStore.put(did, it); if (c != PlaceholderGrey) ProfileColorStore.checked(did, avatarUrl) }
}

/** One color per (avatar, banner) pair, worked out once a session. */
private val profileColorCache = com.mediaviewer.util.LruMap<String, Color>(300)

private fun profileColorKey(avatarUrl: String?, bannerUrl: String?) = avatarUrl.orEmpty() + "|" + bannerUrl.orEmpty()

/** The one color already worked out this session for this avatar and banner. */
fun knownProfileColor(avatarUrl: String?, bannerUrl: String?): Color? =
    com.mediaviewer.platform.synchronizedCompat(profileColorCache) { profileColorCache[profileColorKey(avatarUrl, bannerUrl)] }

/**
 * A profile's ONE color, from its picture and banner together (see
 * [profileColorOf]); grey when neither can be read.
 */
suspend fun fetchProfileColor(context: com.mediaviewer.platform.PlatformContext, avatarUrl: String?, bannerUrl: String?): Color {
    knownProfileColor(avatarUrl, bannerUrl)?.let { return it }
    // Shared by everything asking for it, and finished even if the post that
    // asked is swiped away: swiping back to it then has it.
    val key = profileColorKey(avatarUrl, bannerUrl)
    val job = com.mediaviewer.platform.synchronizedCompat(profileColorCache) {
        profileColorJobs.getOrPut(key) {
            profileColorScope.async {
                try { workOutProfileColor(context, avatarUrl, bannerUrl) }
                finally { com.mediaviewer.platform.synchronizedCompat(profileColorCache) { profileColorJobs.remove(key) } }
            }
        }
    }
    return job.await()
}

private val profileColorScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
private val profileColorJobs = HashMap<String, kotlinx.coroutines.Deferred<Color>>()

private suspend fun workOutProfileColor(context: com.mediaviewer.platform.PlatformContext, avatarUrl: String?, bannerUrl: String?): Color {
    // (Both at once, and the picture as Bluesky's own tiny one: 4 KB instead of
    // 60, and the same color. The banner has no small one that's any faster.)
    val pixels = kotlinx.coroutines.coroutineScope {
        listOf(avatarUrl?.replace("/img/avatar/", "/img/avatar_thumbnail/"), bannerUrl).filterNot { it.isNullOrBlank() }.map { url ->
            // (48 across: thin bright lines, like a name in a banner, aren't
            // blurred away into what's around them.)
            async { runCatching { com.mediaviewer.ui.compat.samplePixels(context, url!!, 48) }.getOrNull() }
        }.mapNotNull { it.await() }
    }
    if (pixels.isEmpty()) return PlaceholderGrey
    val c = profileColorOf(pixels) ?: PlaceholderGrey
    com.mediaviewer.platform.synchronizedCompat(profileColorCache) { profileColorCache[profileColorKey(avatarUrl, bannerUrl)] = c }
    return c
}

/**
 * The color a profile is drawn in: of all the colors in its picture and
 * banner (each counted equally, whatever its size), the one that is both
 * used the most and the most vivid. Colors are grouped by hue; each group
 * scores how much of the two images it covers times how vivid it is, so a
 * small splash of bright color can beat a big dull background, but not a
 * big bright one. Greys, blacks and whites only win when there's hardly any
 * color at all. The winner is the most vivid fifth of its group's pixels,
 * averaged (each counting by its vividness squared): the same color as the
 * picture's, as its brightest parts have it, not faded by its shadows.
 */
internal fun profileColorOf(images: List<IntArray>): Color? {
    val bins = 24
    val count = FloatArray(bins + 1); val vivid = FloatArray(bins + 1)
    val r = FloatArray(bins + 1); val g = FloatArray(bins + 1); val b = FloatArray(bins + 1)
    val lean = FloatArray(bins + 1); val lr = FloatArray(bins + 1); val lg = FloatArray(bins + 1); val lb = FloatArray(bins + 1)
    for (pixels in images) {
        if (pixels.isEmpty()) continue
        // (Each image weighs the same in total.)
        val w = 1f / pixels.size
        for (p in pixels) {
            if ((p ushr 24) < 128) continue
            val pr = (p shr 16) and 0xFF; val pg = (p shr 8) and 0xFF; val pb = p and 0xFF
            val max = maxOf(pr, pg, pb); val min = minOf(pr, pg, pb)
            val v = max / 255f
            val sat = if (max == 0) 0f else (max - min).toFloat() / max
            val bin = if (sat < 0.2f || v < 0.16f) bins else {
                val d = (max - min).toFloat()
                var h = when (max) {
                    pr -> ((pg - pb) / d) % 6f
                    pg -> (pb - pr) / d + 2f
                    else -> (pr - pg) / d + 4f
                } / 6f
                if (h < 0f) h += 1f
                (h * bins).toInt().coerceIn(0, bins - 1)
            }
            count[bin] += w; vivid[bin] += w * sat * v
            r[bin] += w * pr; g[bin] += w * pg; b[bin] += w * pb
            val sv = sat * v
            val k = w * sv * sv * sv
            lean[bin] += k; lr[bin] += k * pr; lg[bin] += k * pg; lb[bin] += k * pb
        }
    }
    var best = -1; var bestScore = 0f
    for (i in 0..bins) {
        if (count[i] <= 0f) continue
        val vividness = vivid[i] / count[i]
        // (Neutrals count for a fifth: only a nearly colorless profile is grey.)
        val score = count[i] * (if (i == bins) 0.2f * 0.3f else 0.3f + vividness)
        if (score > bestScore) { bestScore = score; best = i }
    }
    if (best < 0) return null
    if (best != bins && lean[best] > 0f) {
        // The most vivid fifth of the winner's pixels (by how much of the
        // images they cover), each counted by its vividness squared.
        val mine = ArrayList<FloatArray>()
        for (pixels in images) {
            if (pixels.isEmpty()) continue
            val w = 1f / pixels.size
            for (p in pixels) {
                if ((p ushr 24) < 128) continue
                val pr = (p shr 16) and 0xFF; val pg = (p shr 8) and 0xFF; val pb = p and 0xFF
                val max = maxOf(pr, pg, pb); val min = minOf(pr, pg, pb)
                val v = max / 255f
                val sat = if (max == 0) 0f else (max - min).toFloat() / max
                if (sat < 0.2f || v < 0.16f) continue
                val d = (max - min).toFloat()
                var h = when (max) { pr -> ((pg - pb) / d) % 6f; pg -> (pb - pr) / d + 2f; else -> (pr - pg) / d + 4f } / 6f
                if (h < 0f) h += 1f
                if ((h * bins).toInt().coerceIn(0, bins - 1) == best) mine += floatArrayOf(sat * v, w, pr.toFloat(), pg.toFloat(), pb.toFloat())
            }
        }
        mine.sortByDescending { it[0] }
        val goal = count[best] * 0.2f
        var seen = 0f; var m = 0f; var cr = 0f; var cg = 0f; var cb = 0f
        for (px in mine) {
            val k = px[1] * px[0] * px[0]
            m += k; cr += k * px[2]; cg += k * px[3]; cb += k * px[4]
            seen += px[1]
            if (seen >= goal) break
        }
        if (m > 0f) return Color(red = (cr / m / 255f).coerceIn(0f, 1f), green = (cg / m / 255f).coerceIn(0f, 1f), blue = (cb / m / 255f).coerceIn(0f, 1f), alpha = 1f)
    }
    val n = count[best]
    return Color(red = r[best] / n / 255f, green = g[best] / n / 255f, blue = b[best] / n / 255f, alpha = 1f)
}

/** Composable form of [fetchProfileColors]: starts on the remembered real
 *  colors (or, if both images were already sampled this session, the exact
 *  ones), never on the avatar-only guess when anything better is known. */
@Composable
fun rememberProfileColors(
    did: String,
    avatarUrl: String?,
    bannerUrl: String? = null,
    bannerKnown: Boolean = false,
    resolve: Boolean = true
): ProfileColors {
    val context = LocalContext.current
    var colors by remember(did) {
        mutableStateOf(run {
            val exact = if (bannerKnown) knownProfileColor(avatarUrl, bannerUrl)?.let { ProfileColors(it) } else null
            exact ?: ProfileColorStore.get(did) ?: ProfileColors(knownProfileColor(avatarUrl, null) ?: PlaceholderGrey)
        })
    }
    // (Read here as Compose state: the color switches the moment a
    // supporter's customization record arrives, or is edited.)
    // (Their own record, once it's read, wins over what the AppView said.)
    val style = com.mediaviewer.util.ProfileStyles.of(did)
    val picked = (style?.colorA ?: if (style == null) PickedColors.of(did) else null)?.let { ProfileColors(Color(it)) }
    LaunchedEffect(did, avatarUrl, bannerUrl, bannerKnown, picked) {
        colors = fetchProfileColors(context, did, avatarUrl, bannerUrl, bannerKnown, resolve)
    }
    // (v3: with Override App Colors on, your own page and posts are in that
    // color too, like the rest of the app. Everybody else sees your real one.)
    if (com.mediaviewer.util.UiToggles.v3Ui && com.mediaviewer.util.UiToggles.overrideAppColors && did.isNotBlank() && did == SelfProfileColors.did)
        return ProfileColors(Color(com.mediaviewer.util.UiToggles.overrideColor))
    ColorPreview.color?.let { if (did.isNotBlank() && did == ColorPreview.did) return ProfileColors(it) }
    return picked ?: colors
}

/**
 * The color being picked for your profile while it's edited, worn at once
 * everywhere your color is, before it's saved: one state read, nothing
 * looked up or written while the wheel turns. Cleared when editing ends,
 * and put back to what was picked before on Cancel.
 */
object ColorPreview {
    var did by mutableStateOf<String?>(null)
    var color by mutableStateOf<Color?>(null)
}

/**
 * v3: the profile colors people picked, from the AppView (which reads them
 * from their profile records), so they're worn in every feed without
 * opening the profile. Whoever a list of posts is by is asked for together,
 * by key, 100 at a time, once a start each; so however many people use
 * Stellar, a page costs one small request.
 */
object PickedColors {
    @kotlin.concurrent.Volatile var resolver: (suspend (dids: List<String>) -> Map<String, Int>?)? = null
    private val known = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    private val asked = HashSet<String>()
    private val waiting = LinkedHashSet<String>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + com.mediaviewer.platform.ioDispatcher)

    /** What's known for [did] (Compose state: it's worn the moment it comes). */
    fun of(did: String?): Int? = did?.let { known[it] }

    fun learn(dids: List<String>) {
        if (!com.mediaviewer.util.UiToggles.v3Ui || resolver == null) return
        val start = com.mediaviewer.platform.synchronizedCompat(asked) {
            val fresh = dids.filter { it.startsWith("did:") && asked.add(it) }
            val first = waiting.isEmpty() && fresh.isNotEmpty()
            waiting += fresh
            first
        }
        if (start) scope.launch {
            kotlinx.coroutines.delay(8)
            val all = com.mediaviewer.platform.synchronizedCompat(asked) { waiting.toList().also { waiting.clear() } }
            all.chunked(100).forEach { some ->
                launch {
                    val found = runCatching { resolver?.invoke(some) }.getOrNull()
                    // (Asked again next time, if it couldn't be.)
                    if (found == null) { com.mediaviewer.platform.synchronizedCompat(asked) { asked.removeAll(some.toSet()) }; return@launch }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { known.putAll(found) }
                }
            }
        }
    }
}

/** The profile color a supporter chose for themselves, if any (what's
 *  known right now — nothing is looked up from here). Older records hold a
 *  second color too; only the first is used now. */
fun styledProfileColors(did: String?): ProfileColors? {
    val s = com.mediaviewer.util.ProfileStyles.peek(did) ?: return PickedColors.of(did)?.let { ProfileColors(Color(it)) }
    val a = s.colorA ?: return null
    return ProfileColors(Color(a))
}

/** A profile icon's outline: round even with Squared-Off Corners on, or — for a
 *  supporter who switched it in Edit Profile — square (see SquareIconShape). */
@Composable
fun profileIconShape(did: String?): Shape =
    if (com.mediaviewer.util.ProfileStyles.iconOf(did)?.square == true) com.mediaviewer.ui.theme.SquareIconShape else com.mediaviewer.ui.theme.AvatarShape

/** [shape]'s corner on something [side] wide, as a part of its size: videos
 *  are rounded by the phone's own player and only take that. */
@Composable
fun cornerPercentOf(shape: Shape, side: Dp): Int = with(androidx.compose.ui.platform.LocalDensity.current) {
    val px = side.toPx()
    val corner = (shape as? androidx.compose.foundation.shape.CornerBasedShape)?.topStart ?: return 0
    kotlin.math.round(corner.toPx(androidx.compose.ui.geometry.Size(px, px), this) / px * 100f).toInt()
}

/** What's inside a frame [edge] thick of this [shape], so the frame is as
 *  thick at the corners as along the sides. (v3 only; round stays round.) */
fun insideFrame(shape: Shape, edge: Dp): Shape =
    if (com.mediaviewer.util.UiToggles.v3Ui && !com.mediaviewer.util.UiToggles.squareCorners && shape != com.mediaviewer.ui.theme.AvatarShape)
        androidx.compose.foundation.shape.RoundedCornerShape((12.dp - edge).coerceAtLeast(0.dp))
    else shape

/** A profile's UI color — identical to ProfileOverlay's own: its one color
 *  from the picture and banner together (see [profileColorOf]). Prefer
 *  [rememberProfileColors] when the DID is known. */
@Composable
fun rememberProfileTint(bannerUrl: String?, avatarUrl: String?): Color {
    val context = LocalContext.current
    var color by remember(bannerUrl, avatarUrl) { mutableStateOf(knownProfileColor(avatarUrl, bannerUrl) ?: PlaceholderGrey) }
    LaunchedEffect(bannerUrl, avatarUrl) { color = fetchProfileColor(context, avatarUrl, bannerUrl) }
    return color
}

/** Any account's UI color from just its DID + avatar (a blog or review
 *  card, say): its real banner/avatar blend, looked up if needed. */
@Composable
fun rememberAuthorProfileTint(did: String, avatarUrl: String?): Color =
    rememberProfileColors(did, avatarUrl).blended

/** True when "your color" is already known without waiting for your
 *  profile to load: Override App Colors is on, or your account's real
 *  colors are remembered from an earlier run. */
fun selfProfileColorKnown(): Boolean {
    if (com.mediaviewer.util.UiToggles.overrideAppColors) return true
    val did = SelfProfileColors.did?.takeIf { it.isNotBlank() } ?: SelfProfileColors.savedDid
    return !did.isNullOrBlank() && ProfileColorStore.get(did) != null
}

/** "Your color" for any screen: the real one as soon as it's known —
 *  straight away on launch when it's remembered, before your profile (and
 *  avatar) have even loaded — else [fallback] (signed out, or a very first
 *  launch before your profile has ever loaded). */
@Composable
fun rememberSelfTint(selfAvatarUrl: String?, fallback: Color): Color =
    if (!selfAvatarUrl.isNullOrBlank() || selfProfileColorKnown()) rememberSelfProfileTint(selfAvatarUrl ?: "")
    else fallback

/** Your color before a theme's shade: what the shades of another are worked
 *  out from. ([shown]: what's on screen, until it's known.) */
fun ownSelfTint(shown: Color): Color {
    if (com.mediaviewer.util.UiToggles.overrideAppColors) return Color(com.mediaviewer.util.UiToggles.overrideColor)
    val did = SelfProfileColors.did?.takeIf { it.isNotBlank() } ?: SelfProfileColors.savedDid ?: return shown
    return (styledProfileColors(did) ?: ProfileColorStore.get(did))?.own ?: shown
}

/** The signed-in user's own color, matching their profile page exactly. */
@Composable
fun rememberSelfProfileTint(selfAvatarUrl: String): Color {
    // Settings → "Override App Colors": the picked color everywhere "your
    // color" is used (your actual profile page computes its own colors and
    // is never routed through here, so it keeps its real ones).
    if (com.mediaviewer.util.UiToggles.overrideAppColors) return Color(com.mediaviewer.util.UiToggles.overrideColor).let { if (com.mediaviewer.util.UiToggles.v3Ui) v3Fill(it) else it }
    // Until the saved login has loaded, use last run's account, so its
    // remembered colors show from the very first frame.
    val did = SelfProfileColors.did?.takeIf { it.isNotBlank() } ?: SelfProfileColors.savedDid
    val color = if (!did.isNullOrBlank()) {
        rememberProfileColors(
            did, selfAvatarUrl, SelfProfileColors.bannerUrl,
            // Only "known" with the avatar in hand too — otherwise a
            // blank avatar would be sampled as grey and remembered.
            bannerKnown = SelfProfileColors.loaded && SelfProfileColors.did == did && selfAvatarUrl.isNotBlank(),
            resolve = false
        ).blended
    } else rememberProfileTint(SelfProfileColors.bannerUrl, selfAvatarUrl)
    val liveDid = SelfProfileColors.did
    LaunchedEffect(liveDid) { if (!liveDid.isNullOrBlank()) SelfProfileColors.rememberDid(liveDid) }
    // The real color is in: let the first frame through (see MainActivity).
    LaunchedEffect(color, did) {
        if (!SelfProfileColors.ready && did != null && color != PlaceholderGrey &&
            (ProfileColorStore.get(did) != null || SelfProfileColors.loaded)) SelfProfileColors.ready = true
    }
    return color
}

/** Samples a low-res copy of the given media URL and returns its average
 *  color. This is the "color of the post" used to tint that post's
 *  background, its glass panels' rims, and to decide whether panel content
 *  needs a legibility scrim. */
@Composable
fun rememberDominantColor(url: String): Color {
    val context = LocalContext.current
    // Already known: use it from the very first frame, no fetch.
    var color by remember(url) { mutableStateOf(cachedDominantColor(url) ?: Color(0xFF2C2C2C)) }
    LaunchedEffect(url) {
        if (url.isBlank()) return@LaunchedEffect
        color = cachedDominantColor(url) ?: fetchDominantColor(context, url)
    }
    return color
}

/** Big Update #8: the full-screen background behind a post — a dark vignette
 *  tinted with that post's own dominant color, instead of flat black — so the
 *  clear glass panels have real, post-specific color to show through to. */
fun postBackgroundBrush(dominantColor: Color): Brush =
    // A flat, dimmer version of the color (no black band through the
    // middle any more) — the same fill SpaceSky puts its stars on.
    SolidColor(dimSpaceColor(dominantColor))

/** Item 11: a DM thread's own two-tone version of [postBackgroundBrush] —
 *  [bottomColor] (the logged-in user's own dominant color) deep-tints the
 *  bottom of the screen, fading through black in the middle, up into
 *  [topColor] (the other person's dominant color) at the top — instead of
 *  one flat color reflected symmetrically top and bottom like every other
 *  page in the app. Mirrors how each side's chat bubbles are already tinted
 *  to that same person's own color (see DmThreadView's myTint/theirTint). */
fun dmThreadBackgroundBrush(bottomColor: Color, topColor: Color): Brush {
    return Brush.verticalGradient(listOf(dimSpaceColor(topColor), dimSpaceColor(bottomColor)))
}

/** Bug fix: blocks taps/drags from passing through a full-screen overlay to
 *  whatever is still composed underneath it (the feed pager, a Hub page's
 *  own swipe gestures, etc.). Full-screen overlays built from a plain
 *  Column (Search, DM inbox) have plenty of "dead space" — Spacers,
 *  dividers, plain Text with no click handler — that never register any
 *  pointer input of their own. Compose's hit-testing doesn't stop at an
 *  occluding node just because it's drawn on top; it only stops if that
 *  node (or an ancestor) actually claims the pointer input for that screen
 *  region. A `Box(Modifier.fillMaxSize().background(...))` alone does NOT
 *  claim it, so a tap on any of that dead space can silently reach the
 *  sibling composable still rendered behind the overlay — including, in
 *  one observed case, this exact bug: tapping the overlay's own close
 *  button landed on the same screen position as a button on the page
 *  behind it, and both fired. Applying this to the overlay's outermost
 *  Box claims the whole area; nested interactive children (close buttons,
 *  text fields, list rows) still win over this no-op handler for the exact
 *  pixels they cover, so nothing inside the overlay is affected — this
 *  only catches the gaps. */
fun Modifier.blockClicksBehind(): Modifier = composed {
    this.clickable(
        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
        indication = null
    ) { /* no-op — exists purely to claim pointer input over this region */ }
}

/** Neutral glass tint for surfaces that aren't tied to a specific post's
 *  media (Settings, Comments, Share, Add To, the quick-action radial menu). */
val NeutralGlassTint = Color(0xFF7A7AA6)

/** True on devices that can actually run [android.graphics.RenderEffect]-backed
 *  blur (Compose's [Modifier.blur] is a no-op below API 31). Backdrop panels
 *  fall back to a plain tinted glass look on older devices instead of showing
 *  an unblurred capture poking through. */
// Item: Hub "Profile" button now also uses this to gate its own blur.
internal val CAN_BLUR: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LiteGlass.LIVE

/**
 * The web version's lighter glass (also Performance Mode's, everywhere). A browser draws the whole app on one
 * canvas, on one thread: re-recording a page into a layer every frame and
 * blurring crops of it (what the other versions' glass does) is the
 * slowest thing it can be asked to do. So on the web nothing is recorded
 * or blurred: glass panels are a solid frosted fill of their own color
 * with a flat rim, and page backgrounds hold still. Everything keeps its
 * profile/post color; Android, iOS and desktop are unchanged.
 */
object LiteGlass {
    /** False on the web, in v3 (its surfaces are solid; v4's are glass), and everywhere with
     *  Performance Mode on (as it was when the app started): no live
     *  backdrops, no backdrop blur. */
    val LIVE: Boolean get() = com.mediaviewer.platform.currentPlatform != com.mediaviewer.platform.PlatformKind.WEB &&
        !com.mediaviewer.util.UiToggles.performanceModeAtStart && com.mediaviewer.util.UiToggles.glassLook

    /** The solid "frosted" fill a glass panel gets instead of a blurred
     *  backdrop: the panel's color, deepened, nearly opaque. */
    fun frostedFill(tint: Color, intensity: Float): Color =
        androidx.compose.ui.graphics.lerp(Color(0xFF0B0B10), tint, 0.30f).copy(alpha = 0.40f + 0.45f * intensity)
}

/**
 * UI Customization → Gradient Buttons: glass buttons, tabs, bars and
 * bubbles are filled with the filled popups' gradient instead of blurring.
 * The comments keep their glass (their Tags page aside): [LocalKeepGlass].
 */
object GradientGlass {
    val on: Boolean get() = com.mediaviewer.util.UiToggles.devGradientButtons && !com.mediaviewer.util.UiToggles.v3Ui
    /** The comments are open over a post (their glass blurs the post, so
     *  it keeps being recorded). */
    var commentsShowing by mutableStateOf(false)
    /** Whether a page records its backdrop for glass right now: no one sees
     *  it with Gradient Buttons on, so that work stops — unless the
     *  comments are showing. */
    val recording: Boolean get() = LiteGlass.LIVE && com.mediaviewer.util.UiToggles.glassLook &&
        // (v4 has no Gradient Buttons: its glass is always glass. Off, the post
        // under the comments wasn't recorded till the page was put together
        // again, so they were solid at first.)
        (com.mediaviewer.util.UiToggles.v4Ui || !on || commentsShowing)
}

/** True inside the comments, which stay glass with Gradient Buttons on. */
val LocalKeepGlass = compositionLocalOf { false }

/** Whether glass here is drawn as Gradient Buttons' fill. */
@Composable
@androidx.compose.runtime.ReadOnlyComposable
fun gradientGlassHere(): Boolean = GradientGlass.on && !LocalKeepGlass.current

/** Records this node into [layer] (a [GlassBackdrop]'s source) while it
 *  draws — only where glass blurs live ([LiteGlass.LIVE]), and (with
 *  [followsGradient]) not while Gradient Buttons hides every blur
 *  ([GradientGlass.recording]); elsewhere it's drawn exactly as before,
 *  with nothing recorded. */
fun Modifier.recordBackdrop(layer: GraphicsLayer, enabled: Boolean = true, followsGradient: Boolean = true): Modifier =
    if (!enabled || !LiteGlass.LIVE || !com.mediaviewer.util.UiToggles.glassLook || (followsGradient && !GradientGlass.recording)) this
    // (A layer of its own: recorded only when what's in it changes. Without
    // it, glass beside it that was drawn again, because this was recorded,
    // had it recorded again with it, and the two set each other off on every
    // frame for as long as the page was open.)
    else this.graphicsLayer { }.drawWithContent {
        LiquidGlass.recording.add(layer)
        try { layer.record { this@drawWithContent.drawContent() } } finally { LiquidGlass.recording.remove(layer) }
        // (v4: glass drawn apart from it is drawn again too.)
        if (com.mediaviewer.util.UiToggles.v4Ui) LiquidGlass.recorded(layer)
        // (v4: what was just recorded is drawn, not the page a second time.)
        if (com.mediaviewer.util.UiToggles.v4Ui) drawLayer(layer) else drawContent()
    }

/** Blurs a whole page behind a popup — in v3, and on the web, where a
 *  full-page blur is very slow, the page is dimmed instead. */
fun Modifier.pageBlur(radius: Dp): Modifier =
    if (radius <= 0.dp) this
    else if (LiteGlass.LIVE) this.blur(radius)
    else this.drawWithContent {
        drawContent()
        drawRect(Color.Black.copy(alpha = (radius.value / 30f).coerceIn(0f, 0.55f)))
    }

/**
 * Big Update #4: a live, real-time source for backdrop-blurred glass —
 * [layer] is a [GraphicsLayer] that some ancestor re-records every frame with
 * `graphicsLayer.record { drawContent() }` (so it always holds *this frame's*
 * actual rendered pixels — video playing, sub-image swipes, animations, all
 * of it — never a separate static snapshot), and [originInRoot] reports where
 * that recorded content starts in window/root coordinates, so a glass panel
 * anywhere else on screen can figure out exactly which pixels of it are
 * "directly underneath" itself.
 */
class GlassBackdrop(val layer: GraphicsLayer, val originInRoot: () -> Offset)
// (Every glass panel checks layer.isReleased before drawing it: a backdrop is
// handed around the app, and the page that records it can go away first —
// opening a profile's post swaps the whole post pager — while a panel still
// holds it for a frame. Drawing a released layer is skipped on Android, but on
// the web it reads freed memory and crashes ("index out of bounds" in skiko).)

/**
 * Video pictures that Compose can't record into a [GlassBackdrop] itself.
 * On iOS a video plays in a system layer underneath the Compose canvas, so
 * the glass over it had nothing to blur; the player hands a small copy of
 * its current frame here (with where it is on screen) and every glass panel
 * draws it into its own blurred crop, right on top of the recorded page.
 * Empty on Android, where the video is part of the recording already.
 */
object NativeVideoBackdrop {
    class Frame(val image: androidx.compose.ui.graphics.ImageBitmap, val rectInRoot: androidx.compose.ui.geometry.Rect)
    val frames = androidx.compose.runtime.mutableStateMapOf<Any, Frame>()
}

/** Item 26: how strong the blur/magnify/background-tint effect is right now,
 *  0f (flat, fully transparent — no blur, no magnify, no background tint) to
 *  1f (the full look). Provided once near the composition root from the
 *  "Background" slider in Settings, and read by every glass surface below
 *  instead of threading a Float through every single composable's parameter
 *  list. */
val LocalGlassIntensity = compositionLocalOf { 1f }

/** Bug fix (Hub bubble split): the rim/outline is now controlled by its own
 *  independent dial rather than sharing [LocalGlassIntensity] — a panel's
 *  background blur/tint can be turned down without also washing out its
 *  colored border, and vice versa. Provided from the "Outline" slider in
 *  Settings, alongside [LocalGlassIntensity]. 0f = no rim at all, 1f = the
 *  full strongly-tinted rim. */
val LocalGlassRimIntensity = compositionLocalOf { 1f }

/** Item 7: whether every glass rim's gradient uses a brighter/more-saturated
 *  version of its own tint as the middle stop (true, the default) or
 *  collapses to a single flat reflected color with no gradient at all
 *  (false) — the Settings toggle next to the rim intensity slider. */
val LocalGlassRimVibrantSecondary = compositionLocalOf { true }

/** Item 7: a brighter, more saturated version of [c] at the same hue —
 *  every rim gradient's middle stop uses this instead of a neutral
 *  grey/white, so the outline reads as "this panel's own color, lit up"
 *  rather than a generic highlight unrelated to whatever it's tinted with. */
private fun vibrantRimHighlight(c: Color): Color {
    val hsv = FloatArray(3)
    com.mediaviewer.ui.compat.PlatformColor.colorToHSV(c.toArgb(), hsv)
    hsv[1] = (hsv[1] * 0.85f + 0.15f).coerceIn(0f, 1f)
    hsv[2] = hsv[2].coerceAtLeast(0.92f)
    return Color(com.mediaviewer.ui.compat.PlatformColor.HSVToColor(hsv))
}

/** Item 7: every glass rim's border brush goes through this — a
 *  tint → brighter-tint → tint gradient when [vibrantSecondary] is on, or a
 *  single flat tint (at [edgeAlpha] strength) with no gradient at all when
 *  the person's turned that off in Settings. */
fun glassRimBrush(tint: Color, rimIntensity: Float, vibrantSecondary: Boolean, edgeAlpha: Float, midAlpha: Float): Brush =
    if (vibrantSecondary && LiteGlass.LIVE && com.mediaviewer.util.UiToggles.glassLook) {
        Brush.linearGradient(listOf(
            tint.copy(alpha = edgeAlpha * rimIntensity),
            vibrantRimHighlight(tint).copy(alpha = midAlpha * rimIntensity),
            tint.copy(alpha = edgeAlpha * rimIntensity)
        ))
    } else {
        androidx.compose.ui.graphics.SolidColor(tint.copy(alpha = edgeAlpha * rimIntensity))
    }

/**
 * A lighter-weight liquid-glass look expressed as a plain [Modifier] (rather
 * than the panel-composable above) so existing rows/buttons/chips across
 * Settings, Comments, Share, and Add To (item 5) can opt into the same
 * clear, seamless glass treatment with a single call, without restructuring
 * their layout into a Box wrapper. These surfaces aren't tied to a specific
 * patch of media, so they use a still tint rather than the live backdrop.
 *
 * Big Update #8: no more animated glare sweep — it looked broken/disorienting
 * on some buttons (a hard flash to white then a cut to transparent). The glass
 * is now just a still, clear tinted surface with a bright rim.
 */
/**
 * A text post's card off the Timeline (Explore's grids, Hub rows, Search):
 * filled with its author's color the way the Timeline's text card reads —
 * the glass panel alone is so faint over black that those cards looked
 * plain black — with the glass rim.
 */
fun Modifier.textPostFill(color: Color, shape: Shape): Modifier = composed {
    // (A very dark color is lifted first: mixed into black as it is, it was
    // black, and the post looked like it had no bubble at all.)
    if (com.mediaviewer.util.UiToggles.v3Ui) return@composed this.clip(shape).v3PostFill(color)
    val tint = remember(color) { liftedForFill(color) }
    this.clip(shape)
        .background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(com.mediaviewer.ui.theme.OledBlack, tint, 0.34f), androidx.compose.ui.graphics.lerp(com.mediaviewer.ui.theme.OledBlack, tint, 0.22f))))
        .border(1.dp, glassRimBrush(tint, LocalGlassRimIntensity.current, LocalGlassRimVibrantSecondary.current, edgeAlpha = 0.85f, midAlpha = 0.5f), shape)
}

/** [c] at least fairly bright (its hue and saturation kept). */
private fun liftedForFill(c: Color): Color {
    val hsv = FloatArray(3)
    com.mediaviewer.ui.compat.PlatformColor.colorToHSV(c.toArgb(), hsv)
    if (hsv[2] >= 0.6f) return c
    hsv[2] = 0.6f
    return Color(com.mediaviewer.ui.compat.PlatformColor.HSVToColor(hsv)).copy(alpha = c.alpha)
}

/** v4's glass is colored by the theme's shade of [tint] ([v3Fill]), at the
 *  see-through it was asked for. */
fun glassTint(tint: Color): Color = v3Fill(tint).copy(alpha = tint.alpha)

fun Modifier.glassPanel(
    liquidGlass: Boolean,
    tint: Color = NeutralGlassTint,
    shape: Shape = RoundedCornerShape(12.dp),
    /** False: no rim (the caller draws its own, e.g. to match a neighbour's). */
    rim: Boolean = true
): Modifier = composed {
    // (v4: v2's glass, in v3's shapes, in the theme's shade of the color.)
    if (!com.mediaviewer.util.UiToggles.glassLook) return@composed this.v3Panel(tint, shape)
    if (com.mediaviewer.util.UiToggles.v4Ui) return@composed this.clip(shape).glassSheen(glassTint(tint), shape, rim)
    // (Gradient Buttons: the filled popups' gradient, glass or not.)
    if (gradientGlassHere()) return@composed this.popupButtonFill(tint, shape)
    this.glassPanelIn(liquidGlass, tint, shape, rim)
}

/** v2's glass panel itself. */
private fun Modifier.glassPanelIn(liquidGlass: Boolean, tint: Color, shape: Shape, rim: Boolean): Modifier = composed {
    if (!liquidGlass) return@composed this.clip(shape).background(Color.White.copy(alpha = 0.08f))

    // Item 26: fade the background tint/scrim toward nothing as background
    // intensity drops to 0, so 0 reads as plain and fully transparent rather
    // than just "less blurry". Bug fix: the rim/border now fades with its
    // own separate rimIntensity dial instead of sharing the background one —
    // previously the single "Glass Intensity" slider affected button rims
    // too, which wasn't supposed to happen.
    val intensity = LocalGlassIntensity.current
    val rimIntensity = LocalGlassRimIntensity.current
    val rimVibrantSecondary = LocalGlassRimVibrantSecondary.current
    val scrimAlpha = scrimAlphaFor(tint) * intensity

    this
        .clip(shape)
        .then(
            // (Web: one flat fill of the same color — see LiteGlass.)
            if (!LiteGlass.LIVE) Modifier.background(tint.copy(alpha = 0.17f * intensity))
            else Modifier.background(
                Brush.linearGradient(
                    listOf(tint.copy(alpha = 0.20f * intensity), Color.White.copy(alpha = 0.07f * intensity), tint.copy(alpha = 0.15f * intensity))
                )
            )
        )
        .then(if (scrimAlpha > 0f) Modifier.background(Color.Black.copy(alpha = scrimAlpha)) else Modifier)
        .then(if (!rim) Modifier else Modifier.border(
            width = 1.dp,
            brush = glassRimBrush(tint, rimIntensity, rimVibrantSecondary, edgeAlpha = 0.85f, midAlpha = 0.5f),
            shape = shape
        ))
}

/**
 * An opaque "masked" surface for cases that need to sit *over* other UI and
 * fully hide it — search autocomplete expanding over results, a popped-open
 * menu over page content — the opposite of [glassPanel]/[LiquidGlassSurface]
 * which are deliberately see-through.
 *
 * Bug fix: this used to just paint a fresh `postBackgroundBrush(tint)` fill.
 * That brush is a 3-stop vertical gradient with no fixed start/end — Compose
 * resolves it against *whatever bounds it's drawn into*, so painting it into
 * a full-screen Box (its original, only use) and painting it again into a
 * small ~44-80dp search bubble somewhere in the upper third of the screen
 * produce two completely different-looking gradients: the small bubble
 * squashes the same deep→black→deep progression into a fraction of the
 * height, reading as a flatly darker tint instead of "a window onto the
 * matching slice of the real background". A masked surface needs to show
 * the *actual* background pixels that would be behind it, sampled at its
 * real position — which is exactly what [LiquidGlassSurface]'s live
 * backdrop crop already does, just with blur and a translucent tint over
 * top. Reusing that same crop with neither gives a true, always-pixel-
 * accurate "hole punched through to the background" instead of an
 * approximation, and fixes both at once.
 */
fun Modifier.opaqueMaskPanel(
    backdrop: GlassBackdrop? = null,
    tint: Color = NeutralGlassTint,
    shape: Shape = RoundedCornerShape(20.dp),
    rim: Boolean = true
): Modifier = composed {
    val rimIntensity = LocalGlassRimIntensity.current
    val rimVibrantSecondary = LocalGlassRimVibrantSecondary.current
    var trackedOrigin by remember { mutableStateOf(Offset.Zero) }
    this
        .clip(shape)
        .onGloballyPositioned { coords -> trackedOrigin = coords.positionInRoot() }
        // Always paint a solid, opaque fallback first — even if the live
        // backdrop crop below fails/mis-times for any reason (wrong geometry
        // on the first frame before trackedOrigin settles, a size/offset
        // mismatch, etc.), the panel is still opaque instead of fully
        // see-through. Mirrors LiquidGlassSurface's proven-working structure:
        // base fill first, live crop layered on top as a separate step.
        .background(postBackgroundBrush(tint))
        .then(
            // Bug fix: this used to also gate on CAN_BLUR (API 31+), copied
            // from LiquidGlassSurface — but CAN_BLUR exists purely because
            // *.blur()*'s RenderEffect needs API 31, and this panel
            // deliberately never calls .blur() (see the comment below).
            // Plain GraphicsLayer recording/drawLayer has no such
            // requirement, so gating on CAN_BLUR here was disabling the
            // live crop on every device below API 31 for no reason — those
            // devices always fell straight to the flat, squashed-gradient
            // fallback above, which is exactly the "mask has its own
            // gradient instead of the real background" symptom.
            if (backdrop != null && LiteGlass.LIVE) {
                // No .blur()/magnify/tint scrim here on purpose, unlike
                // LiquidGlassSurface's version of this same crop — this is
                // meant to read as plain, sharp background, not glass.
                Modifier.drawWithContent {
                    val delta = trackedOrigin - backdrop.originInRoot()
                    translate(-delta.x, -delta.y) {
                        if (!backdrop.layer.isReleased) drawLayer(backdrop.layer)
                    }
                    drawContent()
                }
            } else Modifier
        )
        .then(
            if (rim) Modifier.border(
                width = 1.dp,
                brush = glassRimBrush(tint, rimIntensity, rimVibrantSecondary, edgeAlpha = 0.85f, midAlpha = 0.5f),
                shape = shape
            ) else Modifier
        )
}

/** How strong a dark legibility scrim a glass panel needs, given the color
 *  it's sitting against — keeps white icons/text readable over light posts
 *  without dulling the glass over already-dark ones. */
fun scrimAlphaFor(color: Color): Float {
    val l = color.luminance()
    return ((l - 0.35f) * 0.9f).coerceIn(0f, 0.42f)
}

/**
 * A clear "liquid glass" panel (Big Update #1 / #8 / #9): mostly transparent
 * so whatever is really behind it shows through, an adaptive dark scrim so
 * white content stays legible over light backgrounds, and a rim that's
 * strongly colored with the post's own palette — visible even from a
 * distance, like light catching the edge of real glass.
 *
 * Big Update #4/#9: when [backdrop] is given, the panel doesn't draw a fixed
 * picture behind itself — it samples the *live* [GraphicsLayer] the post is
 * already re-recording every frame, cropped to exactly the region under this
 * panel's own on-screen position, then magnifies and blurs that. Because it
 * reads the same layer the real content is drawn from, it updates in
 * real time right along with it (playing video, swiped sub-images, etc.)
 * instead of showing a separate static snapshot. Falls back to the plain
 * tint on API < 31, where draw-time blur isn't available.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    tint: Color = Color.White,
    backdrop: GlassBackdrop? = null,
    // Item 4 (Phase 3) fix: when a caller already knows its exact root-relative
    // screen position analytically (the quick-action radial menu computes each
    // button's position itself from a center point + fixed radius), it can pass
    // that position directly instead of relying on onGloballyPositioned. That
    // callback is a *layout*-phase signal, but the radial menu's pop-in/hover
    // "bounce" is an animated Modifier.scale() — a value that changes every
    // animation frame without necessarily forcing a fresh layout/placement
    // pass, so the tracked origin could go stale mid-animation and the live
    // backdrop crop would drift out of alignment with the (still correctly
    // scaled) visible panel — reading as "static" or "misaligned" until the
    // animation settled back to a state where the last-tracked origin happened
    // to be correct again. Passing the analytic, scale-independent position
    // directly sidesteps that timing dependency entirely.
    staticOrigin: Offset? = null,
    // Item 9: centering the panel's inner content is opt-in per caller.
    // This Box used to default to TopStart, then was changed globally to
    // Center so a stretched review-page pill (sized to
    // Modifier.fillMaxHeight() to match a sibling row's height) would sit
    // its text in its middle instead of pinning it to the top — but that
    // bled into every other caller (e.g. the feed's image-post AuthorRow
    // pill started centering usernames/post text instead of start-aligning
    // them). So the default is back to TopStart, and review-page pills
    // pass Alignment.Center through ProfileGlassPill/StarRatingPill's own
    // centerContent flag instead. Every decorative layer above
    // (backdrop/tint/scrim/rim) already uses matchParentSize(), so this
    // only affects content that doesn't already fill the panel itself.
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit
) {
    if (!com.mediaviewer.util.UiToggles.glassLook) {
        Box(modifier.v3Panel(tint, shape), contentAlignment = contentAlignment, content = content)
        return
    }
    // v4: bent glass over what's under it, or on a plain page its sheen (see
    // LiquidGlass), in the theme's shade of the color.
    if (com.mediaviewer.util.UiToggles.v4Ui) {
        val glass = glassTint(tint)
        if (backdrop == null) { Box(modifier.clip(shape).glassSheen(glass, shape), contentAlignment = contentAlignment, content = content); return }
        Box(modifier.clip(shape), contentAlignment = contentAlignment) {
            // (Its own layer underneath: the effect bends what's under the
            // panel, never the words and icons on it.)
            Box(Modifier.matchParentSize().liquidGlass(backdrop, glass, shape))
            Box(Modifier.matchParentSize().border(1.dp, glass.copy(alpha = 0.85f * glass.alpha.coerceAtLeast(0.6f)), shape))
            content()
        }
        return
    }
    // Gradient Buttons: every glass surface (buttons, tabs, bars,
    // bubbles) is filled with the filled popups' gradient instead.
    if (gradientGlassHere()) {
        Box(modifier.popupButtonFill(tint, shape), contentAlignment = contentAlignment, content = content)
        return
    }
    // Item 26: same fade-to-flat behavior as glassPanel above, plus scaling
    // down the blur radius and magnify amount themselves — at 0 there's no
    // blur box at all and the panel is just its (now-invisible) tint/rim.
    // Bug fix: rim/border alpha now follows its own rimIntensity dial,
    // independent of the background blur/tint intensity — see glassPanel.
    val intensity = LocalGlassIntensity.current
    val rimIntensity = LocalGlassRimIntensity.current
    val rimVibrantSecondary = LocalGlassRimVibrantSecondary.current
    val scrimAlpha = scrimAlphaFor(tint) * intensity
    var trackedOrigin by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier
            .clip(shape)
            .then(
                if (staticOrigin == null)
                    Modifier.onGloballyPositioned { coords -> trackedOrigin = coords.positionInRoot() }
                else Modifier
            )
            // (Shooting stars pass behind the glass, not through it.)
            .skyOccluder(),
        // Every decorative layer above (backdrop/tint/scrim/rim) already
        // uses matchParentSize(), so centering the actual content here only
        // affects content that doesn't already fill the panel itself — see
        // the [contentAlignment] parameter's own doc comment for why the
        // default is TopStart rather than Center.
        contentAlignment = contentAlignment
    ) {
        // Big Update #4: the live backdrop — a magnified, blurred crop of
        // whatever is actually rendered directly under this panel right now,
        // sampled from the post's own shared, continuously-updated layer.
        if (CAN_BLUR && backdrop != null && intensity > 0.01f) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { scaleX = 1f + 0.3f * intensity; scaleY = 1f + 0.3f * intensity }
                    .blur(22.dp * intensity)
                    .drawWithContent {
                        val panelOrigin = staticOrigin ?: trackedOrigin
                        val delta = panelOrigin - backdrop.originInRoot()
                        translate(-delta.x, -delta.y) {
                            if (!backdrop.layer.isReleased) drawLayer(backdrop.layer)
                            // (iOS) the playing video's picture, where it sits.
                            if (NativeVideoBackdrop.frames.isNotEmpty()) {
                                val o = backdrop.originInRoot()
                                NativeVideoBackdrop.frames.values.forEach { f ->
                                    val r = f.rectInRoot
                                    if (r.width >= 1f && r.height >= 1f) drawImage(
                                        image = f.image,
                                        dstOffset = androidx.compose.ui.unit.IntOffset((r.left - o.x).toInt(), (r.top - o.y).toInt()),
                                        dstSize = androidx.compose.ui.unit.IntSize(r.width.toInt(), r.height.toInt()),
                                        filterQuality = androidx.compose.ui.graphics.FilterQuality.Low
                                    )
                                }
                            }
                        }
                    }
            )
        }
        // Base frosted tint — deliberately light on alpha so the live/colored
        // backdrop behind the panel actually reads through the "glass".
        // (Web: no blurred backdrop, so a solid frosted fill of the same
        // color stands in for it — see LiteGlass.)
        if (!LiteGlass.LIVE) {
            if (backdrop != null && intensity > 0.01f) Box(Modifier.matchParentSize().background(LiteGlass.frostedFill(tint, intensity)))
            else Box(Modifier.matchParentSize().background(tint.copy(alpha = 0.14f * intensity)))
        } else Box(
            Modifier.matchParentSize().background(
                Brush.linearGradient(
                    listOf(tint.copy(alpha = 0.16f * intensity), Color.White.copy(alpha = 0.06f * intensity), tint.copy(alpha = 0.12f * intensity))
                )
            )
        )
        if (scrimAlpha > 0f) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = scrimAlpha)))
        }
        // The rim — strongly tinted with the post's own color so it reads as
        // "this post's glass" even at a glance from across the screen.
        Box(
            Modifier.matchParentSize().border(
                width = 1.2.dp,
                brush = glassRimBrush(tint, rimIntensity, rimVibrantSecondary, edgeAlpha = 0.95f, midAlpha = 0.55f),
                shape = shape
            )
        )
        content()
    }
}

/**
 * The single shared Follow/Following button — used in the main feed's
 * [AuthorRow] and on profile pages, so both are pixel-identical in look and
 * behavior (same shape, sizing, colors, and the fixed-width label trick that
 * keeps the button from resizing when it switches between "Follow" and
 * "Following").
 */
@Composable
fun FollowButton(
    isFollowing: Boolean,
    liquidGlass: Boolean,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: GlassBackdrop? = null,
    /** You follow them and they follow you: reads "Mutuals" instead of
     *  "Following" (profile pages). */
    isMutual: Boolean = false,
    /** false: greyed out (they've blocked you) — a tap still reaches
     *  [onClick], which explains why nothing happens. */
    enabled: Boolean = true,
    /** false: greyed out and doesn't react at all (your own post). */
    clickable: Boolean = true
) {
    val shape = RoundedCornerShape(14.dp)
    // Fix 9: one shared light tap on every press, via the shared helper.
    val tap = rememberHapticTap()
    val clickableModifier = modifier.graphicsLayer { alpha = if (enabled && clickable) 1f else 0.4f }
        .clip(shape).then(if (clickable) Modifier.clickable(onClick = { tap(); onClick() }) else Modifier)

    @Composable
    fun FollowLabel() {
        // Fixed-width label: "Following" (the longer word) is laid out
        // invisibly to reserve the button's width, and the real label is
        // drawn centered on top — so switching between "Follow" and
        // "Following" never resizes the button.
        Box(contentAlignment = Alignment.Center) {
            Text("Following", color = Color.Transparent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(
                if (isFollowing && isMutual) "Mutuals" else if (isFollowing) "Following" else "Follow",
                color = if (liquidGlass) Color.White.copy(alpha = if (isFollowing) 0.65f else 1f)
                        else if (isFollowing) DimGray else Color.White,
                fontSize = 11.sp, fontWeight = FontWeight.Medium
            )
        }
    }

    // Centered, so a caller stretching the button (the feed's author row
    // matches its height to the author bubble beside it) keeps the label
    // in the middle.
    if (liquidGlass) {
        LiquidGlassSurface(modifier = clickableModifier, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) { FollowLabel() }
        }
    } else {
        Box(
            clickableModifier
                .background(if (isFollowing) Color.White.copy(0.07f) else Color.White.copy(0.14f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) { FollowLabel() }
    }
}

/**
 * Own-profile counterpart to [FollowButton] — same shape/sizing/position so
 * the banner layout doesn't shift between viewing your own profile and
 * someone else's, but reads "Edit" instead of "Follow"/"Following" since
 * following yourself makes no sense. Placeholder only for now — no editing
 * flow exists yet, so the click is intentionally a no-op.
 */
@Composable
fun EditProfileButton(
    liquidGlass: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    backdrop: GlassBackdrop? = null
) {
    val shape = RoundedCornerShape(14.dp)
    val clickableModifier = modifier.clip(shape).clickable { /* placeholder — no edit flow yet */ }

    @Composable
    fun EditLabel() {
        Text("Edit", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }

    if (liquidGlass) {
        LiquidGlassSurface(modifier = clickableModifier, shape = shape, tint = tint, backdrop = backdrop) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) { EditLabel() }
        }
    } else {
        Box(
            clickableModifier
                .background(Color.White.copy(0.14f))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) { EditLabel() }
    }
}

/** TikTok-style upload placeholder — no functionality yet, per spec.
 *  Big Update #10: in Glass mode this is just a [LiquidGlassSurface] like every
 *  other button on the post, so its rim picks up the post's own dominant color
 *  and (when a backdrop is supplied) the same live, real-time reflection —
 *  instead of a flat white rim that never matched the post it sat on. */
@Composable
fun UploadPlaceholderButton(
    liquidGlass: Boolean,
    modifier: Modifier = Modifier,
    dominantColor: Color = NeutralGlassTint,
    backdrop: GlassBackdrop? = null
) {
    val shape = RoundedCornerShape(9.dp)
    if (liquidGlass) {
        LiquidGlassSurface(
            modifier = modifier.size(width = 42.dp, height = 28.dp),
            shape = shape, tint = dominantColor, backdrop = backdrop
        ) {
            Box(Modifier.matchParentSize().clickable(onClick = { /* placeholder — no functionality yet */ }), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, contentDescription = "Upload", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    } else {
        Box(
            modifier = modifier
                .size(width = 42.dp, height = 28.dp)
                .clip(shape)
                .background(Color.White.copy(alpha = 0.14f))
                .border(1.dp, Color.White.copy(alpha = 0.20f), shape)
                .clickable(onClick = { /* placeholder — no functionality yet */ }),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Add, contentDescription = "Upload", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/** One row in a [GlassDropdownMenu]. [destructive] tints the label red
 *  (used for "Block") — everything else stays plain white. */
data class GlassMenuItem(
    val label: String,
    val destructive: Boolean = false,
    /** Tapping it runs [onClick] without closing the menu. */
    val keepOpen: Boolean = false,
    val onClick: () -> Unit
)

/** A small right-aligned, text-only popup menu with dividers between rows —
 *  shared by the feed interaction bar's "More" button (item 4: Show more/
 *  less like this, Add account to list, Block) and the Hub's upload button
 *  (item 5: Post/Blog/Review/Record/Go Live). Renders via [Popup] so it
 *  floats in its own layer above everything else — it never has to worry
 *  about the crash-prone "reading a GraphicsLayer while it's mid-recording"
 *  restriction the rest of this file's live-backdrop panels are subject to
 *  (see the comments on QuickActionMenu/video controls in MainFeedScreen),
 *  since it's not a descendant of whatever Box is doing that recording.
 *
 *  Positioned with its TopEnd corner pinned to the anchor's TopEnd corner,
 *  then nudged up by its own height plus a small gap — so it always opens
 *  *above* the anchor (the interaction bar / upload button it belongs to),
 *  right-aligned to it, regardless of where on screen that anchor sits.
 *  Uses [glassPanel] (a still tint, not a live backdrop) since a floating
 *  overlay like this isn't tied to any one patch of underlying media. */
@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<GlassMenuItem>,
    liquidGlass: Boolean,
    tint: Color = NeutralGlassTint,
    modifier: Modifier = Modifier
) {
    if (!expanded) return
    // Fix 9: one shared light tap on every menu-item press.
    val tap = rememberHapticTap()
    val density = LocalDensity.current
    val itemHeightDp = 40.dp
    val gapDp = 8.dp
    val menuHeightPx = with(density) { (itemHeightDp * items.size + gapDp).roundToPx() }
    val shape = RoundedCornerShape(14.dp)
    Popup(
        alignment = Alignment.TopEnd,
        offset = IntOffset(0, -menuHeightPx),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true)
    ) {
        Column(
            modifier
                .width(190.dp)
                .then(
                    if (liquidGlass) Modifier.glassPanel(true, tint = tint, shape = shape)
                    else Modifier.clip(shape).background(Color(0xE6161616)).border(1.dp, Color.White.copy(0.12f), shape)
                )
        ) {
            items.forEachIndexed { index, item ->
                Box(
                    Modifier.fillMaxWidth().height(itemHeightDp)
                        .clickable { tap(); onDismissRequest(); item.onClick() },
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        item.label,
                        color = if (item.destructive && !com.mediaviewer.util.UiToggles.v3Ui) Color(0xFFE0245E) else Color.White,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End,
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                }
                if (index != items.lastIndex) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(1.dp).background(Color.White.copy(alpha = 0.12f)))
                }
            }
        }
    }
}


/** The round "back to top" arrow (profiles and the feed's grid mode): real
 *  glass that blurs whatever is scrolling behind it (via [backdrop]). */
@Composable
fun ScrollToTopGlassBubble(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onClick: () -> Unit) {
    val tap = com.mediaviewer.util.rememberHapticTap()
    val shape = com.mediaviewer.ui.theme.CircleShape
    val base = Modifier.size(38.dp).clip(shape).clickable { tap(); onClick() }
    val icon: @Composable () -> Unit = {
        com.mediaviewer.ui.theme.Icon(
            Icons.Filled.ArrowUpward,
            contentDescription = "Scroll to top", tint = Color.White, modifier = Modifier.size(18.dp)
        )
    }
    if (liquidGlass) {
        LiquidGlassSurface(modifier = base, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) { icon() }
    } else {
        Box(base.background(Color.Black.copy(0.6f)), contentAlignment = Alignment.Center) { icon() }
    }
}

/** A profile color turned into an "on" accent that reads clearly on its
 *  own glass: full enough and bright enough to stand apart from white
 *  (toggled-on Like / Repost / Bookmark / Download, the More menu…). */
fun vividAccent(c: Color): Color {
    if (com.mediaviewer.util.UiToggles.v3Ui) return v3Fill(c)
    val hsv = FloatArray(3)
    com.mediaviewer.ui.compat.PlatformColor.colorToHSV(c.toArgb(), hsv)
    // Near-grey colors keep their hue-less look but still get brighter.
    if (hsv[1] > 0.08f) hsv[1] = hsv[1].coerceIn(0.55f, 0.9f)
    hsv[2] = hsv[2].coerceAtLeast(0.9f)
    return Color(com.mediaviewer.ui.compat.PlatformColor.HSVToColor(hsv))
}

/** One round button in a [BubbleActionStack]: an icon ([icon], or custom
 *  [iconContent] such as the Bluesky butterfly), [label] for accessibility. */
class BubbleAction(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val iconContent: (@Composable (Modifier, Color) -> Unit)? = null,
    /** Icon color override (e.g. red for a "tap again to delete" state). */
    val iconTint: Color? = null,
    /** Tapping it runs [onClick] without closing the menu. */
    val keepOpen: Boolean = false,
    val onClick: () -> Unit
)

/**
 * The "More" menu on posts and profiles: a column of round glass icon
 * bubbles standing on the More button. Opening, the bubbles pop out one at
 * a time from the bottom up — each grows and slides up out of the bar with
 * a small haptic tick, so you feel every bubble arrive; closing plays it
 * in reverse (top first). Stays composed while animating out: pass
 * [visible] rather than adding/removing this composable.
 *
 * Positioned in its container's own coordinate space from the More
 * button's root-relative bounds ([anchorOriginRoot]/[anchorSize]) and the
 * container's root origin, so the glass blur lines up with the backdrop.
 */
@Composable
fun BubbleActionStack(
    visible: Boolean,
    anchorOriginRoot: Offset,
    anchorSize: androidx.compose.ui.unit.IntSize,
    containerRootOrigin: Offset,
    /** Top to bottom. */
    actions: List<BubbleAction>,
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    onDismissRequest: () -> Unit,
    /** Where the stack's bottom sits: this far above the anchor's top. */
    gapAboveAnchor: Dp = 8.dp,
) {
    val n = actions.size
    val progress = remember(n) { List(n) { androidx.compose.animation.core.Animatable(0f) } }
    var present by remember { mutableStateOf(visible) }
    if (visible) present = true
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val tap = com.mediaviewer.util.rememberHapticTap()
    LaunchedEffect(visible, n) {
        if (visible) {
            // Bottom bubble first (index n-1 is the bottom one).
            kotlinx.coroutines.coroutineScope {
                for (k in 0 until n) {
                    val i = n - 1 - k
                    launch {
                        kotlinx.coroutines.delay(k * 55L)
                        runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.VIRTUAL_KEY) }
                        progress[i].animateTo(
                            1f,
                            com.mediaviewer.ui.theme.spring(dampingRatio = 0.62f, stiffness = 520f)
                        )
                    }
                }
            }
        } else if (present) {
            // Top bubble first on the way back in.
            kotlinx.coroutines.coroutineScope {
                for (k in 0 until n) {
                    launch {
                        kotlinx.coroutines.delay(k * 40L)
                        runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK) }
                        progress[k].animateTo(
                            0f,
                            com.mediaviewer.ui.theme.tween(150, easing = androidx.compose.animation.core.FastOutLinearInEasing)
                        )
                    }
                }
            }
            present = false
        }
    }
    if (!present || n == 0) return

    val density = LocalDensity.current
    val bubble = 46.dp
    val gap = 8.dp
    val bubblePx = with(density) { bubble.toPx() }
    val gapPx = with(density) { gap.toPx() }
    val stackHeightPx = bubblePx * n + gapPx * (n - 1)
    val centerX = anchorOriginRoot.x + anchorSize.width / 2f - containerRootOrigin.x
    val bottomY = anchorOriginRoot.y - containerRootOrigin.y - with(density) { gapAboveAnchor.toPx() }
    val left = centerX - bubblePx / 2f
    val top = bottomY - stackHeightPx

    Column(
        modifier = Modifier
            .offset { IntOffset(left.toInt(), top.toInt()) }
            .zIndex(6f)
            // Taps in the gaps between bubbles don't fall through.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        verticalArrangement = Arrangement.spacedBy(gap),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        actions.forEachIndexed { i, action ->
            val p = progress[i]
            // Distance from this bubble down to the anchor: it rises out of the bar.
            val rise = (n - i) * (bubblePx + gapPx) * 0.55f
            val shape = com.mediaviewer.ui.theme.CircleShape
            val m = Modifier
                .size(bubble)
                .graphicsLayer {
                    val v = p.value
                    alpha = v.coerceIn(0f, 1f)
                    val sc = 0.35f + 0.65f * v
                    scaleX = sc; scaleY = sc
                    translationY = (1f - v) * rise
                }
                .clip(shape)
                .clickable(enabled = visible) {
                    tap()
                    if (!action.keepOpen) onDismissRequest()
                    action.onClick()
                }
            val iconColor = v3LitIcon(action.iconTint ?: Color.White)
            val iconModifier = Modifier.size(22.dp)
            val icon: @Composable () -> Unit = {
                when {
                    action.iconContent != null -> action.iconContent.invoke(iconModifier, iconColor)
                    action.icon != null -> Icon(action.icon, contentDescription = action.label, tint = iconColor, modifier = iconModifier)
                }
            }
            if (liquidGlass) {
                // (v3: a black edge, or a bubble over the post's own text panel,
                // the same solid color, would melt into it.)
                val edge = if (com.mediaviewer.util.UiToggles.v3Ui) Modifier.border(2.dp, Color.Black, shape) else Modifier
                LiquidGlassSurface(modifier = m, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize().v3LitCell(action.iconTint ?: Color.White).then(edge), contentAlignment = Alignment.Center) { icon() }
                }
            } else {
                Box(m.background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) { icon() }
            }
        }
    }
}
