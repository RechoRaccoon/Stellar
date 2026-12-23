package com.mediaviewer.ui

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
    }
    val gif = cid?.let(MovingIcons::gif)
    // (The picture stays under it: there's something to see from the start.)
    Box(modifier) {
        AsyncImage(model = url, contentDescription = contentDescription, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        if (gif != null) AnimatedGifBytes("icon:$cid", { gif }, null, Modifier.matchParentSize(), ContentScale.Crop)
    }
}
