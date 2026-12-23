package com.mediaviewer.ui

import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitCancellation
import com.mediaviewer.util.GifDecoder
import com.mediaviewer.ui.theme.FramePictures
import androidx.compose.runtime.DisposableEffect
import com.mediaviewer.platform.currentTimeMillis
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.mediaviewer.platform.MediaBridge
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.PrivateFiles
import com.mediaviewer.ui.compat.LocalContext
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.util.GifWriter
import com.mediaviewer.util.ProfileStyles
import com.mediaviewer.util.UiToggles
import com.mediaviewer.worker.BlueskyBlobResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Moving profile icons as small as they are beside a post or a message. A
 * video player for each would be far too much there, and so would reading the
 * video again each time: it's fetched from its owner's server once, made into
 * a small GIF that stays on the device, and that's played from then on.
 */
internal object MovingIcons {
    private const val FOLDER = "icons"
    private const val SIDE = 128
    private const val FPS = 12
    private const val SECONDS = 15.0
    /** The ones that are ready, by the video's id. */
    private val ready = mutableStateMapOf<String, ByteArray>()
    private val tried = HashSet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** One after the other: making one is work. */
    private val one = Mutex()

    fun gif(cid: String): ByteArray? = ready[cid]

    /** How many places each is in, and the ones that are nowhere now, longest
     *  ago first: only the last few of those stay in memory (one takes a
     *  megabyte or two), the rest are read from the device again. */
    private val places = HashMap<String, Int>()
    private val idle = LinkedHashSet<String>()
    private const val KEPT_IDLE = 12

    /** (Both from the main thread.) */
    fun shown(cid: String) {
        places[cid] = (places[cid] ?: 0) + 1
        idle.remove(cid)
    }

    fun gone(cid: String) {
        val left = (places[cid] ?: 1) - 1
        if (left > 0) { places[cid] = left; return }
        places.remove(cid)
        idle.remove(cid); idle.add(cid)
        while (idle.size > KEPT_IDLE) {
            val oldest = idle.first()
            idle.remove(oldest)
            // (One that failed still waits for the next start.)
            if (ready.remove(oldest) != null) tried.remove(oldest)
            IconPlayer.forget(oldest)
        }
    }

    /** (Called from the main thread. One that failed waits for the next start.) */
    fun load(context: PlatformContext, did: String, cid: String) {
        if (cid in ready || !tried.add(cid)) return
        scope.launch {
            one.withLock {
                val gif = withContext(Dispatchers.Default) { runCatching { kept(context, cid) ?: make(context, did, cid) }.getOrNull() }
                if (gif != null) ready[cid] = gif
            }
        }
    }

    private fun kept(context: PlatformContext, cid: String): ByteArray? =
        PrivateFiles.read(context, "${PrivateFiles.rootUri(context)}/$FOLDER/$cid.gif")?.takeIf { it.isNotEmpty() }

    private suspend fun make(context: PlatformContext, did: String, cid: String): ByteArray? {
        val file = PrivateFiles.download(context, BlueskyBlobResolver.resolveBlobUrl(did, cid), FOLDER, "$cid.mp4") ?: return null
        try {
            val video = MediaBridge.videoFrames(context, com.mediaviewer.platform.LocalPlatform.parseUri(file), SIDE, FPS, SECONDS)
            if (video.frames.isEmpty()) return null
            val writer = GifWriter(video.width, video.height)
            video.frames.forEach { writer.addFrame(it, video.frameMs) }
            return writer.finish().also { PrivateFiles.write(context, FOLDER, "$cid.gif", it) }
        } finally {
            PrivateFiles.delete(context, file)
        }
    }
}

/**
 * One icon, playing. However many places it's in, it's decoded once, and all
 * the icons on screen change in the same moment: with a player each, a page
 * of them had the phone drawing nearly all the time.
 */
private class IconPlayer(private val gif: ByteArray) {
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    private val playing = Mutex()
    private val pictures = FramePictures()

    /** Whoever comes first plays it, the rest take over once it's gone. */
    suspend fun play() = playing.withLock {
        while (true) {
            val frames = GifDecoder.frames(gif, background = 0).iterator()
            var count = 0
            while (true) {
                val next = withContext(Dispatchers.Default) {
                    runCatching { if (frames.hasNext()) frames.next().let { pictures.next(it.canvas, it.width, it.height) to it.delayMs } else null }.getOrNull()
                } ?: break
                count++
                // (Waits for a frame of the app's own, so it stops with it
                // when the app isn't on screen. Changed in it, not after it:
                // that would take a second one.)
                withFrameNanos { frame = next.first }
                val steps = ((next.second + STEP_MS / 2) / STEP_MS).coerceAtLeast(1)
                delay(steps * STEP_MS - currentTimeMillis() % STEP_MS)
            }
            if (count <= 1) awaitCancellation()
        }
    }

    companion object {
        /** How long a frame of a moving icon is, about (12 a second). */
        private const val STEP_MS = 80L
        private val players = HashMap<String, IconPlayer>()
        fun of(cid: String, gif: ByteArray) = players.getOrPut(cid) { IconPlayer(gif) }
        fun forget(cid: String) { players.remove(cid) }
    }
}

@Composable
private fun PlayingIcon(cid: String, gif: ByteArray, modifier: Modifier) {
    val player = remember(cid) { IconPlayer.of(cid, gif) }
    val under = LocalPageUnder.current
    LaunchedEffect(player, under) { if (!under) player.play() }
    // (Its own layer, and read where it's drawn: a new frame is only this
    // small picture again.)
    Canvas(modifier.graphicsLayer { }) {
        val picture = player.frame ?: return@Canvas
        if (size.minDimension <= 0f) return@Canvas
        val side = minOf(picture.width * size.height, picture.height * size.width)
        val w = (side / size.height).roundToInt().coerceIn(1, picture.width)
        val h = (side / size.width).roundToInt().coerceIn(1, picture.height)
        drawImage(
            picture, srcOffset = IntOffset((picture.width - w) / 2, (picture.height - h) / 2), srcSize = IntSize(w, h),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium
        )
    }
}

/** The shape someone's icon has wherever it's shown: v3 has the square ones
 *  square everywhere, v2 only on their profile. */
@Composable
fun iconShape(did: String?): Shape = if (UiToggles.v3Ui) profileIconShape(did) else AvatarShape

/** Someone's profile icon wherever it's small, filling [modifier]: in v3 it
 *  moves if theirs does. (Its shape is the caller's to clip: [iconShape].) */
@Composable
fun IconPicture(did: String?, url: Any?, modifier: Modifier, contentDescription: String? = null) {
    val cid = if (UiToggles.v3Ui && !did.isNullOrBlank()) ProfileStyles.iconOf(did)?.video else null
    if (cid != null) {
        val context = LocalContext.current
        LaunchedEffect(cid) { MovingIcons.load(context, did!!, cid) }
        DisposableEffect(cid) { MovingIcons.shown(cid); onDispose { MovingIcons.gone(cid) } }
    }
    val gif = cid?.let(MovingIcons::gif)
    // (The picture stays under it: there's something to see from the start.)
    Box(modifier) {
        AsyncImage(model = url, contentDescription = contentDescription, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        // (Android only: elsewhere the frames are kept, fewer of them, and
        // already change together.)
        if (gif != null && com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.ANDROID) PlayingIcon(cid, gif, Modifier.matchParentSize())
        else if (gif != null) AnimatedGifBytes("icon:$cid", { gif }, null, Modifier.matchParentSize(), ContentScale.Crop)
    }
}
