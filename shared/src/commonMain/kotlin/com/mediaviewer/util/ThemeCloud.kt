package com.mediaviewer.util

import androidx.compose.ui.graphics.ImageBitmap
import com.mediaviewer.network.AppView
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.i18n.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToInt

/**
 * Themes that people publish. Each is a public record of its maker's own, with
 * its files next to it (LEXICON.md section 7); the AppView only knows which
 * there are and what their cards look like. Installing one copies all of it
 * to the device, so it stays when the published one is changed or gone.
 */
object ThemeCloud {
    const val COLLECTION = "com.rechoraccoon.stellar.theme"

    interface Remote {
        /** "" when nobody is signed in. */
        val did: String
        suspend fun put(rkey: String, record: Map<String, Any>)
        suspend fun delete(rkey: String)
        /** The blob, as a record holds it. */
        suspend fun upload(bytes: ByteArray, mime: String): Map<String, Any>
        suspend fun record(did: String, rkey: String): JsonObject
        suspend fun blob(did: String, cid: String): ByteArray
        suspend fun browse(cursor: String?, uri: String?): AppView.ThemesAnswer
    }

    var remote: Remote? = null
    var say: ((String) -> Unit)? = null
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    val canPublish: Boolean get() = remote?.did?.isNotBlank() == true
    /** Whether [uri] is in your own account. */
    fun mine(uri: String): Boolean = remote?.did.let { !it.isNullOrBlank() && uri.startsWith("at://$it/") }

    /** Publishes your theme [id], over what it was if it is already. It goes on
     *  by itself, and says how it went. (One that was installed from someone is
     *  published as one of your own.) */
    fun publish(id: String) {
        scope.launch {
            try {
                val r = remote ?: error("Not signed in")
                if (Moderation.stops(ModLimit.PUBLISHING)) { say?.invoke(tr("Your account can't publish themes right now")); return@launch }
                val theme = ThemeStore.made.firstOrNull { it.id == id } ?: return@launch
                val files = ThemeStore.filesOf(theme)
                val (icons, background) = ThemeStore.previewOf(theme, files)
                suspend fun up(bytes: ByteArray?): Map<String, Any>? = bytes?.let { r.upload(it, mimeOf(it)) }
                val record = linkedMapOf<String, Any>("\$type" to COLLECTION, "name" to theme.name)
                fun put(name: String, value: Any?) { if (value != null) record[name] = value }
                put("fill", shade(theme.fill)); put("page", shade(theme.page)); put("bar", shade(theme.bar))
                // (Where a photo was taken, and the like, isn't anybody's business.)
                put("background", up(files.background?.let(MetadataScrub::image)))
                if (theme.tiled) put("tiled", true)
                put("strength", thousandth(theme.strength))
                if (files.sheet != null) { put("icons", theme.icons); put("iconSheet", up(files.sheet)) }
                if (files.font != null) { put("font", up(files.font)); put("fontName", theme.fontName) }
                val preview = listOf("icons" to up(icons), "background" to up(background)).mapNotNull { (name, blob) -> blob?.let { name to it } }.toMap()
                if (preview.isNotEmpty()) put("preview", preview)
                put("updatedAt", com.mediaviewer.platform.nowIsoString())
                if (!PrivateSync.WriteBudget.take(1)) error("Too many writes this hour")
                val rkey = if (mine(theme.uri)) theme.uri.substringAfterLast('/') else EmojiCloud.newTid()
                r.put(rkey, record)
                withContext(Dispatchers.Main) { ThemeStore.published(id, "at://${r.did}/$COLLECTION/$rkey") }
                say?.invoke(tr("Published! It's in Browse Themes in about 10 minutes"))
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                say?.invoke(tr("Couldn't publish the theme") + ": ${e.message}")
            }
        }
    }

    /** Takes the one at [uri] back. Whoever installed it keeps it, and so do you. */
    suspend fun unpublish(uri: String): Boolean = try {
        if (!PrivateSync.WriteBudget.take(1)) error("Too many writes this hour")
        (remote ?: error("Not signed in")).delete(uri.substringAfterLast('/'))
        withContext(Dispatchers.Main) { ThemeStore.made.filter { it.uri == uri }.forEach { ThemeStore.published(it.id, "") } }
        true
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        say?.invoke(tr("Couldn't unpublish the theme") + ": ${e.message}")
        false
    }

    /** Gets all of the one at [uri] and wears it. */
    suspend fun install(uri: String): Boolean = try {
        val r = remote ?: error("Couldn't reach Stellar")
        val did = uri.split('/')[2]
        val record = r.record(did, uri.substringAfterLast('/'))
        suspend fun file(name: String) = cid(record[name])?.let { r.blob(did, it) }
        val files = coroutineScope {
            val sheet = async { file("iconSheet") }; val background = async { file("background") }; val font = async { file("font") }
            ThemeStore.Files(sheet.await(), background.await(), font.await())
        }
        val theme = AppTheme(
            "", text(record["name"]).trim().take(30), shade(record["fill"]), shade(record["page"]), shade(record["bar"]),
            tiled = (record["tiled"] as? JsonPrimitive)?.booleanOrNull == true, strength = thousandth(record["strength"]) ?: 1f,
            icons = (record["icons"] as? JsonArray)?.map(::text).orEmpty(), fontName = text(record["fontName"]).take(60), uri = uri
        )
        withContext(Dispatchers.Main) { ThemeStore.install(theme, files) }.also { if (!it) say?.invoke(tr("Couldn't install the theme")) }
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        say?.invoke(tr("Couldn't install the theme") + ": ${e.message}")
        false
    }

    // ── What a card shows ──

    class Look(val icons: ThemeStore.Icons?, val background: ImageBitmap?)
    private val looks = com.mediaviewer.platform.ConcurrentHashMap<String, Look>()

    fun lookAt(t: AppView.Theme): Look? = looks[key(t)]
    /** [t]'s small pictures; what can't be had is left out. */
    suspend fun look(t: AppView.Theme): Look = looks[key(t)] ?: coroutineScope {
        suspend fun picture(cid: String?) = cid?.let {
            try { remote?.blob(t.did, it)?.let { bytes -> withContext(Dispatchers.Default) { bytes.decodeToImageBitmap() } } }
            catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
        val icons = async { picture(t.icons) }; val background = async { picture(t.background) }
        Look(icons.await()?.let { ThemeStore.Icons(key(t), it, t.has, ThemeStore.previewAcross(t.count), ThemeStore.PREVIEW_CELL) }, background.await()).also { if ((it.icons != null || t.icons == null) && (it.background != null || t.background == null)) looks[key(t)] = it }
    }
    fun forgetLooks() = looks.clear()
    private fun key(t: AppView.Theme) = "${t.uri} ${t.icons} ${t.background}"

    /** [t] as far as its card goes. */
    fun themeOf(t: AppView.Theme): AppTheme {
        fun shade(s: List<Int>?) = s?.takeIf { it.size == 2 }?.let { ThemeShade(it[0] / 1000f, it[1] / 1000f) }
        return AppTheme("", t.name, shade(t.fill), shade(t.page), shade(t.bar), strength = (t.strength ?: 1000) / 1000f, uri = t.uri)
    }

    // ── As a record has it ── (There are no fractions in one: a thousandth is 1.)

    private fun thousandth(x: Float) = (x * 1000).roundToInt().coerceIn(0, 1000)
    private fun shade(s: ThemeShade?) = s?.let { mapOf("vivid" to thousandth(it.vivid), "light" to thousandth(it.light)) }
    private fun thousandth(x: JsonElement?): Float? = (x as? JsonPrimitive)?.intOrNull?.let { it.coerceIn(0, 1000) / 1000f }
    private fun shade(x: JsonElement?): ThemeShade? = (x as? JsonObject)?.let { ThemeShade(thousandth(it["vivid"]) ?: return null, thousandth(it["light"]) ?: return null) }
    private fun text(x: JsonElement?): String = (x as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun cid(x: JsonElement?): String? = ((x as? JsonObject)?.get("ref") as? JsonObject)?.let { text(it["\$link"]) }?.ifBlank { null }

    private fun mimeOf(b: ByteArray): String {
        fun starts(vararg x: Int) = b.size > x.size && x.indices.all { b[it].toInt() and 0xFF == x[it] }
        return when {
            starts(0x89, 0x50, 0x4E, 0x47) -> "image/png"
            starts(0xFF, 0xD8) -> "image/jpeg"
            GifInfo.isGif(b) -> "image/gif"
            starts(0x52, 0x49, 0x46, 0x46) -> "image/webp"
            starts(0x4F, 0x54, 0x54, 0x4F) -> "font/otf"
            starts(0, 1, 0, 0) -> "font/ttf"
            else -> "application/octet-stream"
        }
    }
}
