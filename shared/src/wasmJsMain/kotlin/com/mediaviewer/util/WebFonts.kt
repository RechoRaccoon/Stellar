package com.mediaviewer.util

import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.isSuccessful
import com.mediaviewer.platform.Log
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Typeface
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.TypefaceFontProviderWithFallback

/**
 * Fonts on the web. A browser doesn't let a page draw with the computer's
 * own fonts, so the text Compose's built-in font can't show — emoji,
 * Japanese, Korean, Chinese — needs fonts Stellar brings itself. They're
 * big (several MB each), so they come from the site's fonts/ folder only
 * when needed: emoji soon after starting, the CJK font right away when the
 * app is in Japanese, Korean or Chinese, otherwise a little later. The
 * browser keeps them cached after the first visit.
 */
object WebFonts {
    class WebFont(val name: String, val file: String)

    val LATIN = WebFont("Noto Sans", "NotoSans-Regular.ttf")
    val LATIN_BOLD = WebFont("Noto Sans Bold", "NotoSans-Bold.ttf")
    val EMOJI = WebFont("Noto Color Emoji", "NotoColorEmoji.ttf")
    /** Symbols people put in their names (★ ✮ ⛧ ♰ …) and the Bamum
     *  Supplement letters some use as decorations (𖤐), which Noto Sans
     *  itself doesn't have — small fonts, loaded with the rest. */
    val SYMBOLS = listOf(
        WebFont("Noto Sans Symbols", "NotoSansSymbols-Regular.ttf"),
        WebFont("Noto Sans Symbols 2", "NotoSansSymbols2-Regular.ttf"),
        WebFont("Noto Sans Bamum", "NotoSansBamum-Regular.ttf"),
    )
    private val CJK = mapOf(
        "ja" to WebFont("Noto Sans CJK JP", "NotoSansCJKjp-Regular.otf"),
        "ko" to WebFont("Noto Sans CJK KR", "NotoSansCJKkr-Regular.otf"),
        "zh" to WebFont("Noto Sans CJK SC", "NotoSansCJKsc-Regular.otf"),
    )

    /** The CJK font that suits [languageCode] (Japanese's when it's none of the three). */
    fun cjkFor(languageCode: String): WebFont = CJK[languageCode.substringBefore('-').lowercase()] ?: CJK.getValue("ja")

    fun isCjk(languageCode: String): Boolean = languageCode.substringBefore('-').lowercase() in CJK

    private val provider = TypefaceFontProviderWithFallback()
    private var loaded = LinkedHashMap<String, ByteArray>()
    private var fontCollection: FontCollection? = null

    /** Downloads [font] (once); its bytes, or null if it isn't there. */
    suspend fun fetch(font: WebFont): ByteArray? {
        loaded[font.file]?.let { return it }
        val bytes = runCatching {
            val resp = PlainHttp.get("fonts/" + font.file)
            if (resp.isSuccessful && resp.body.size > 1024) resp.body else null
        }.getOrNull()
        if (bytes == null) {
            Log.w("WebFonts", "Couldn't load fonts/${font.file}")
            return null
        }
        loaded[font.file] = bytes
        names[font.file] = font.name
        // A collection already in use takes the new font now; otherwise it's
        // added only once something draws outside Compose (see collection).
        if (fontCollection != null) register(font.file)
        return bytes
    }

    private val names = HashMap<String, String>()
    private val registered = HashSet<String>()

    /** Gives Skia its own copy of a loaded font (for its name and as a
     *  fallback for any text). Done only when needed: the emoji and CJK
     *  fonts are tens of MB each, and Compose already holds its own copy. */
    private fun register(file: String) {
        if (!registered.add(file)) return
        val bytes = loaded[file] ?: return
        runCatching {
            val face: Typeface? = FontMgr.default.makeFromData(Data.makeFromBytes(bytes))
            if (face != null) provider.registerTypeface(face, names[file] ?: file)
            fontCollection = null
        }
    }

    /** Every loaded font, for drawing outside Compose (Textshot). */
    fun collection(): FontCollection {
        loaded.keys.toList().forEach { register(it) }
        return fontCollection ?: FontCollection().apply {
            setDefaultFontManager(provider, LATIN.name)
            setEnableFallback(true)
        }.also { fontCollection = it }
    }
}
