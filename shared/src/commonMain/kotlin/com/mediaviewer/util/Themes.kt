package com.mediaviewer.util

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.mediaviewer.json.JSONArray
import com.mediaviewer.json.JSONObject
import com.mediaviewer.platform.MediaBridge
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.PrivateFiles
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.sharedPreferences
import com.mediaviewer.ui.theme.encodePng
import com.mediaviewer.ui.theme.fontFamilyOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Settings → Appearance → Themes (v3 only).
 *
 * A theme is what anyone can make on the one page ThemeMaker is: a picture
 * for the background (moving or not), pictures for the icons, a font, and how
 * strong and how light everyone's color is on it. Others' are in Browse
 * (ThemeCloud), Babyfur too, which came with the app once.
 */

/** What a theme does to a profile's color: its hue stays, [vivid] and [light]
 *  (0 to 1) are the theme's. See v3Fill. */
data class ThemeShade(val vivid: Float, val light: Float)

data class AppTheme(
    val id: String,
    val name: String,
    /** Everything filled with the color; null: as v3 has it. */
    val fill: ThemeShade? = null,
    /** The pages behind it. */
    val page: ThemeShade? = null,
    /** What's black in v3: the dock, menus, popups, rows, whatever isn't picked. */
    val bar: ThemeShade? = null,
    /** The background's file, "" for the stars. */
    val background: String = "",
    /** The background is a pattern, repeated; or else one picture filling the screen. */
    val tiled: Boolean = false,
    /** How much of it shows over the page's color: words lie right on it. */
    val strength: Float = 1f,
    /** The icons it has, in the order they're in its sheet ([ThemeStore.SHEET]). */
    val icons: List<String> = emptyList(),
    /** The sheet's file: a new name each time, so a change is never missed. */
    val sheet: String = "",
    /** Its font's file, in place of the one picked in Settings; "" for that one. */
    val font: String = "",
    val fontName: String = "",
    /** Where it's published (at://…): by you, or by whoever it was installed from. */
    val uri: String = ""
) {
    val builtIn: Boolean get() = id == ThemeStore.PLAIN || id == ThemeStore.BABYFUR
}

/** An icon a theme can swap: [names] are the pictures of Material's it takes the place of. */
class ThemeSlot(val id: String, vararg val names: String)

object ThemeStore {
    const val PLAIN = "stellar"
    const val BABYFUR = "babyfur"
    /** Icons are kept as one picture, this many across, each this big. One
     *  picture is one thing to load and one for the graphics chip to hold,
     *  however many of them a page shows. */
    const val ACROSS = 8
    const val CELL = 144
    /** A background is never kept bigger than this. */
    private const val BACKGROUND_SIDE = 1600
    private const val VIDEO_SIDE = 800
    /** (Babyfur's stars: a pattern made smaller would have smaller things on it.) */
    private const val ANIMATED_PIXELS = 600 * 1200
    private const val VIDEO_FPS = 10
    private const val VIDEO_SECONDS = 5.0

    val SLOTS = listOf(
        ThemeSlot("home", "Home"), ThemeSlot("chat", "Chat", "ChatBubble"), ThemeSlot("add", "Add", "Upload", "AddPhotoAlternate", "AddCircleOutline"),
        ThemeSlot("mail", "Email", "Mail", "MarkEmailRead"), ThemeSlot("person", "Person"),
        ThemeSlot("like", "Favorite", "FavoriteBorder"), ThemeSlot("repeat", "Repeat"), ThemeSlot("save", "Bookmark", "BookmarkBorder"),
        ThemeSlot("send", "Send", "Share", "Forward"), ThemeSlot("reply", "Reply"), ThemeSlot("more", "MoreVert", "MoreHoriz"), ThemeSlot("menu", "Menu"),
        ThemeSlot("delete", "Delete", "DeleteForever"), ThemeSlot("download", "Download", "FileDownload"), ThemeSlot("block", "Block"),
        ThemeSlot("edit", "Edit"), ThemeSlot("search", "Search"), ThemeSlot("close", "Close"), ThemeSlot("check", "Check"), ThemeSlot("back", "ArrowBack"),
        ThemeSlot("settings", "Settings", "Tune"), ThemeSlot("star", "Star", "StarBorder", "AutoAwesome"), ThemeSlot("image", "Image", "Photo", "PhotoLibrary"),
        ThemeSlot("video", "Videocam", "Tv", "OndemandVideo", "CropLandscape"), ThemeSlot("play", "PlayArrow"), ThemeSlot("pause", "Pause"), ThemeSlot("music", "MusicNote"),
        ThemeSlot("bell", "Notifications", "NotificationsActive"), ThemeSlot("pin", "PushPin"), ThemeSlot("tag", "LocalOffer", "Label", "Tag"),
        ThemeSlot("link", "Link"), ThemeSlot("lock", "Lock"), ThemeSlot("hide", "VisibilityOff"), ThemeSlot("show", "Visibility"),
        ThemeSlot("time", "Schedule", "History", "WatchLater"), ThemeSlot("book", "MenuBook", "AutoStories", "Article"),
        ThemeSlot("list", "List", "ViewList", "FormatListBulleted"), ThemeSlot("folder", "Folder"), ThemeSlot("palette", "Palette", "FormatPaint"),
        ThemeSlot("world", "Public", "Language"), ThemeSlot("pets", "Pets"), ThemeSlot("cloud", "Cloud"), ThemeSlot("grid", "GridView", "Apps", "GridOn"), ThemeSlot("timeline", "ViewAgenda"),
        ThemeSlot("refresh", "Refresh", "Autorenew", "Sync", "Replay"),
        ThemeSlot("addto", "PlaylistAdd"), ThemeSlot("archive", "Inventory2", "Inventory", "Unarchive", "Archive"),
        ThemeSlot("note", "StickyNote2", "Notes", "EditNote"), ThemeSlot("quote", "FormatQuote"), ThemeSlot("up", "ArrowUpward", "KeyboardArrowUp"),
        ThemeSlot("down", "ArrowDownward"), ThemeSlot("next", "ArrowForward", "ArrowOutward"), ThemeSlot("right", "ChevronRight", "KeyboardArrowRight"),
        ThemeSlot("left", "ChevronLeft", "KeyboardArrowLeft"), ThemeSlot("drop", "KeyboardArrowDown", "ArrowDropDown"),
        ThemeSlot("follow", "PersonAdd", "GroupAdd"), ThemeSlot("following", "HowToReg"), ThemeSlot("mutual", "MutualFollow"), ThemeSlot("group", "Group", "Groups"),
        ThemeSlot("person_search", "PersonSearch"), ThemeSlot("open", "OpenInNew"), ThemeSlot("sound", "VolumeUp", "VolumeDown"), ThemeSlot("mute", "VolumeOff"),
        ThemeSlot("sort", "SwapVert"), ThemeSlot("storage", "Storage", "Memory"), ThemeSlot("halfstar", "StarHalf"), ThemeSlot("qr", "QrCode2"),
        ThemeSlot("info", "Info"), ThemeSlot("gif", "Gif"), ThemeSlot("align_left", "FormatAlignLeft"), ThemeSlot("align_center", "FormatAlignCenter"),
        ThemeSlot("align_right", "FormatAlignRight"), ThemeSlot("flag", "Flag"), ThemeSlot("calendar", "CalendarMonth", "CalendarToday"),
        ThemeSlot("at", "AlternateEmail"), ThemeSlot("text", "TextFields", "FontDownload"), ThemeSlot("phone", "Smartphone", "CropPortrait"),
        ThemeSlot("shield", "Shield"), ThemeSlot("back10", "Replay10"), ThemeSlot("forward10", "Forward10"), ThemeSlot("drag", "DragIndicator", "DragHandle"),
        ThemeSlot("copy", "ContentCopy"), ThemeSlot("paste", "ContentPaste"), ThemeSlot("buzz", "Vibration"), ThemeSlot("translate", "Translate"),
        ThemeSlot("timer", "Timer", "HourglassEmpty"), ThemeSlot("thumbup", "ThumbUp"), ThemeSlot("thumbdown", "ThumbDown"), ThemeSlot("film", "Theaters", "Movie"), ThemeSlot("cut", "ContentCut"),
        ThemeSlot("game", "SportsEsports"), ThemeSlot("speed", "Speed", "ShutterSpeed"), ThemeSlot("nochat", "SpeakerNotesOff"), ThemeSlot("review", "RateReview"),
        ThemeSlot("media", "PermMedia"), ThemeSlot("money", "AttachMoney", "Payments"), ThemeSlot("mic", "Mic"), ThemeSlot("fire", "LocalFireDepartment"),
        ThemeSlot("cup", "LocalCafe"), ThemeSlot("key", "Key"), ThemeSlot("headphones", "Headphones"), ThemeSlot("wave", "GraphicEq"),
        ThemeSlot("chart", "BarChart"), ThemeSlot("emoji", "EmojiEmotions"), ThemeSlot("react", "AddReaction"), ThemeSlot("code", "Code"),
        ThemeSlot("cake", "Cake"), ThemeSlot("bug", "BugReport"), ThemeSlot("bolt", "Bolt"), ThemeSlot("disc", "Album"), ThemeSlot("calc", "Calculate"),
        ThemeSlot("erase", "Backspace"), ThemeSlot("minus", "Remove"), ThemeSlot("verified", "Verified"), ThemeSlot("still", "MotionPhotosOff"),
        ThemeSlot("square", "CropSquare"), ThemeSlot("update", "SystemUpdate"), ThemeSlot("quill", "Quill"), ThemeSlot("textshot", "Textshot"),
        ThemeSlot("vrmcam", "VrmCam"), ThemeSlot("editor", "FilmRoll")
    )
    private val slotOf: Map<String, String> = HashMap<String, String>().also { map -> SLOTS.forEach { s -> s.names.forEach { map[it] = s.id } } }

    private val plain = AppTheme(PLAIN, "Stellar")
    private val babyfur = AppTheme(
        BABYFUR, "Babyfur", fill = ThemeShade(0.42f, 0.80f), page = ThemeShade(0.24f, 0.36f), bar = ThemeShade(0.14f, 0.95f),
        background = "background.gif", tiled = true, strength = 0.5f, icons = SLOTS.map { it.id }, sheet = "icons.webp",
        font = "font.ttf", fontName = "Darumadrop One"
    )

    private const val PREFS = "app_themes"
    private const val KEY_SELECTED = "selected"
    private const val KEY_MADE = "made"
    private var prefs: SharedPreferences? = null
    private var context: PlatformContext? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    var made by mutableStateOf<List<AppTheme>>(emptyList())
        private set
    val all: List<AppTheme> get() = listOf(plain) + made
    private var selected by mutableStateOf(PLAIN)

    /** The one being made: the whole app wears it meanwhile, so the page
     *  it's made on is its own preview. */
    var draft by mutableStateOf<ThemeDraft?>(null)

    /** The theme the app is wearing. (v2 has none.) */
    val current: AppTheme get() = wearing.value
    // (Asked for by every color there is: only worked out when it changes.)
    private val wearing = derivedStateOf { if (!UiToggles.v3Ui) plain else draft?.theme ?: worn() }
    val selectedId: String get() = worn().id
    // (Babyfur until there's a copy of it: see [init].)
    private fun worn(): AppTheme = all.firstOrNull { it.id == selected } ?: if (selected == BABYFUR) babyfur else plain

    /** The icons on screen, and where each is in them. */
    class Icons(val theme: String, val sheet: ImageBitmap, order: List<String>, val across: Int = ACROSS, val cell: Int = CELL) {
        private val at = HashMap<String, Int>().also { m -> order.forEachIndexed { i, id -> m[id] = i } }
        // (Somebody else's can say it has more than there are.)
        fun find(slot: String): IntOffset? = at[slot]?.let { IntOffset(it % across * cell, it / across * cell) }?.takeIf { it.x + cell <= sheet.width && it.y + cell <= sheet.height }
    }
    private var loaded by mutableStateOf<Icons?>(null)
    val icons: Icons?
        get() {
            if (!UiToggles.v3Ui) return null
            draft?.let { return it.icons }
            return loaded?.takeIf { it.theme == key(current) }
        }

    private var loadedFont by mutableStateOf<Pair<String, FontFamily>?>(null)

    /** The theme's own font; null: the one picked in Settings. */
    val font: FontFamily?
        get() {
            val t = current
            if (t.font.isBlank()) return null
            draft?.let { return it.family }
            return loadedFont?.takeIf { it.first == t.id + "/" + t.font }?.second
        }

    /** Which icon a theme can draw instead of Material's [vector] name ("Filled.Home"). */
    fun slot(vector: String): String? = slotOf[vector.substringAfterLast('.')]

    fun init(context: PlatformContext) {
        if (prefs != null) return
        this.context = context
        val p = context.sharedPreferences(PREFS)
        prefs = p
        made = runCatching {
            val list = JSONArray(p.getString(KEY_MADE, "[]") ?: "[]")
            (0 until list.length()).map { read(list.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        selected = p.getString(KEY_SELECTED, PLAIN) ?: PLAIN
        loadIcons()
        // Whoever wore Babyfur while it came with the app has it as their own now.
        if (selected == BABYFUR) scope.launch { withContext(Dispatchers.Main) { keepBabyfur() } }
    }

    fun select(id: String) {
        selected = id
        prefs?.edit()?.putString(KEY_SELECTED, id)?.apply()
        loadIcons()
    }

    private fun key(t: AppTheme) = t.id + "/" + t.sheet

    private fun loadIcons() {
        val t = worn()
        if (t.font.isBlank()) loadedFont = null
        else scope.launch {
            val family = fontOf(t)?.let { bytes -> withContext(Dispatchers.Main) { runCatching { fontFamilyOf(t.id + "/" + t.font, bytes) }.getOrNull() } } ?: return@launch
            withContext(Dispatchers.Main) { if (selected == t.id) loadedFont = (t.id + "/" + t.font) to family }
        }
        if (t.icons.isEmpty()) { loaded = null; return }
        scope.launch {
            val sheet = iconsOf(t) ?: return@launch
            withContext(Dispatchers.Main) { if (selected == t.id) loaded = sheet }
        }
    }

    /** [t]'s icons, read from its file. */
    suspend fun iconsOf(t: AppTheme): Icons? {
        if (t.icons.isEmpty()) return null
        loaded?.let { if (it.theme == key(t)) return it }
        return runCatching { fileOf(t, t.sheet)?.decodeToImageBitmap()?.let { Icons(key(t), it, t.icons) } }.getOrNull()
    }

    suspend fun backgroundOf(t: AppTheme): ByteArray? =
        draft?.takeIf { it.theme.background == t.background }?.background ?: if (t.background.isBlank()) null else fileOf(t, t.background)

    private suspend fun fontOf(t: AppTheme): ByteArray? = if (t.font.isBlank()) null else fileOf(t, t.font)

    private suspend fun fileOf(t: AppTheme, name: String): ByteArray? = withContext(ioDispatcher) {
        runCatching {
            if (t.builtIn) com.mediaviewer.resources.Res.readBytes("files/themes/${t.id}/$name")
            else context?.let { PrivateFiles.read(it, uri(it, t.id, name)) }
        }.getOrNull()
    }

    // (Built each time: on some phones the app's folder moves with an update.)
    private fun uri(context: PlatformContext, id: String, name: String) = PrivateFiles.rootUri(context) + "/" + folder(id) + "/" + name
    private fun folder(id: String) = "theme-$id"

    private fun save() {
        val list = JSONArray()
        made.forEach { list.put(write(it)) }
        prefs?.edit()?.putString(KEY_MADE, list.toString())?.apply()
    }

    private fun write(t: AppTheme) = JSONObject().put("id", t.id).put("name", t.name).put("background", t.background).put("tiled", t.tiled).put("strength", t.strength.toString())
        .put("sheet", t.sheet).put("icons", t.icons.joinToString(",")).put("fill", shade(t.fill)).put("page", shade(t.page))
        .put("bar", shade(t.bar)).put("font", t.font).put("fontName", t.fontName).put("uri", t.uri)
    private fun read(o: JSONObject) = AppTheme(
        o.optString("id"), o.optString("name"), shade(o.optString("fill")), shade(o.optString("page")), shade(o.optString("bar")), o.optString("background"),
        o.optBoolean("tiled"), o.optString("strength").toFloatOrNull() ?: 1f, o.optString("icons").split(',').filter { it.isNotBlank() }, o.optString("sheet"),
        font = o.optString("font"), fontName = o.optString("fontName"), uri = o.optString("uri")
    )
    private fun shade(s: ThemeShade?): String = if (s == null) "" else "${s.vivid},${s.light}"
    private fun shade(s: String): ThemeShade? = s.split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 2 }?.let { ThemeShade(it[0], it[1]) }

    /** Starts making one, or changing [t]. */
    suspend fun edit(t: AppTheme?) {
        val theme = t ?: AppTheme("", "")
        val font = fontOf(theme)
        val draft = ThemeDraft(theme, iconsOf(theme), backgroundOf(theme), font, font?.let { runCatching { fontFamilyOf(theme.id + "/" + theme.font, it) }.getOrNull() })
        withContext(Dispatchers.Main) { this@ThemeStore.draft = draft }
    }

    /** The one being made is a new one from here on, with all it has so far. */
    fun copyDraft() {
        draft = draft?.let { it.copy(theme = it.theme.copy(id = "", uri = ""), iconsChanged = it.icons != null, backgroundChanged = it.background != null, fontChanged = it.font != null) }
    }

    /** Keeps the one being made, and wears it. False if its files couldn't be written. */
    suspend fun keep(name: String): Boolean {
        val d = draft ?: return false
        val context = context ?: return false
        val now = com.mediaviewer.platform.currentTimeMillis().toString(36)
        val id = d.theme.id.ifBlank { now }
        val before = made.firstOrNull { it.id == id }
        // (It can have been taken back from Browse meanwhile.)
        var theme = d.theme.copy(id = id, name = name, uri = before?.uri.orEmpty())
        val ok = withContext(ioDispatcher) {
            runCatching {
                val icons = d.icons
                if (d.iconsChanged) {
                    theme = theme.copy(sheet = if (icons == null || theme.icons.isEmpty()) "" else "icons-$now.png")
                    if (icons != null && theme.sheet.isNotBlank()) PrivateFiles.write(context, folder(id), theme.sheet, encodePng(icons.sheet)) ?: return@runCatching false
                }
                val picture = d.background
                if (d.backgroundChanged) {
                    theme = theme.copy(background = if (picture == null) "" else "background-$now")
                    if (picture != null) PrivateFiles.write(context, folder(id), theme.background, picture) ?: return@runCatching false
                }
                val font = d.font
                if (d.fontChanged) {
                    theme = theme.copy(font = if (font == null) "" else "font-$now")
                    if (font != null) PrivateFiles.write(context, folder(id), theme.font, font) ?: return@runCatching false
                }
                true
            }.getOrDefault(false)
        }
        if (!ok) return false
        made = if (before == null) made + theme else made.map { if (it.id == id) theme else it }
        save()
        selected = id
        prefs?.edit()?.putString(KEY_SELECTED, id)?.apply()
        loaded = d.icons?.let { Icons(key(theme), it.sheet, theme.icons) }
        loadedFont = d.family?.let { (theme.id + "/" + theme.font) to it }
        draft = null
        // (What it had before, once nothing points to it.)
        if (before != null) listOf(before.sheet to theme.sheet, before.background to theme.background, before.font to theme.font).forEach { (old, new) ->
            if (old.isNotBlank() && old != new) scope.launch { runCatching { PrivateFiles.delete(context, uri(context, id, old)) } }
        }
        return true
    }

    fun delete(id: String) {
        made = made.filterNot { it.id == id }
        save()
        if (selected == id) select(PLAIN)
        draft = null
        scope.launch { runCatching { context?.let { PrivateFiles.deleteFolder(it, folder(id)) } } }
    }

    // ── Publishing and installing (ThemeCloud) ──

    /** What a theme is made of besides its numbers. */
    class Files(val sheet: ByteArray?, val background: ByteArray?, val font: ByteArray?)

    suspend fun filesOf(t: AppTheme): Files {
        suspend fun file(name: String) = if (name.isBlank()) null else fileOf(t, name) ?: error("Couldn't read that file")
        return Files(file(t.sheet), file(t.background), file(t.font))
    }

    /** [id] is at [uri] now ("": nowhere). */
    fun published(id: String, uri: String) {
        made = made.map { if (it.id == id) it.copy(uri = uri) else it }
        save()
    }

    /** What its card in Browse shows, small: every icon it has as one picture
     *  that's drawn in one go ([previewAcross]; those of the [DOCK] come first), and
     *  the background, standing still. The colors aren't in it: they're
     *  whoever's who looks at it. */
    suspend fun previewOf(t: AppTheme, files: Files): Pair<ByteArray?, ByteArray?> = withContext(Dispatchers.Default) {
        val icons = files.sheet?.let { Icons("", it.decodeToImageBitmap(), t.icons) }?.let { all ->
            val order = SLOTS.map { it.id }.filter { it in t.icons }
            if (order.isEmpty()) return@let null
            val across = previewAcross(order.size)
            val rows = (order.size + across - 1) / across
            val sheet = ImageBitmap(across * CELL, rows * CELL)
            val canvas = Canvas(sheet)
            order.forEachIndexed { i, id ->
                // (What's left for the last row is in the middle of it.)
                val aside = if (i / across == rows - 1) (rows * across - order.size) * CELL / 2 else 0
                all.find(id)?.let { canvas.drawImageRect(all.sheet, it, IntSize(CELL, CELL), IntOffset(i % across * CELL + aside, i / across * CELL), IntSize(CELL, CELL), Paint()) }
            }
            // (Halved on the way, or thin lines fall out.)
            encodePng(scaled(scaled(sheet, sheet.width / 2, sheet.height / 2), across * PREVIEW_CELL, rows * PREVIEW_CELL))
        }
        val background = files.background?.let { bytes ->
            val picture = if (!GifInfo.isAnimated(bytes)) bytes.decodeToImageBitmap()
                else GifDecoder.frames(bytes, background = 0).first().let { com.mediaviewer.ui.theme.imageBitmapOf(it.canvas, it.width, it.height) }
            // (A pattern as it is on a phone, not one piece of it blown up.)
            if (t.tiled) return@let encodePng(patternOf(picture))
            val s = PREVIEW_SIDE.toFloat() / max(picture.width, picture.height)
            encodePng(if (s >= 1f) picture else scaled(shrunk(picture, PREVIEW_SIDE), (picture.width * s).roundToInt().coerceAtLeast(1), (picture.height * s).roundToInt().coerceAtLeast(1)))
        }
        icons to background
    }

    private suspend fun keepBabyfur() {
        if (made.any { it.id == OWN_BABYFUR }) return select(OWN_BABYFUR)
        install(babyfur, runCatching { filesOf(babyfur) }.getOrNull() ?: return, OWN_BABYFUR)
    }
    private const val OWN_BABYFUR = "own-babyfur"

    /** Keeps somebody's theme as one of yours, and wears it. It stays whatever
     *  becomes of theirs. Each file is opened first: one that can't be would
     *  only be found out when it's worn. */
    suspend fun install(theme: AppTheme, files: Files, now: String = com.mediaviewer.platform.currentTimeMillis().toString(36)): Boolean {
        val context = context ?: return false
        val t = theme.copy(
            id = now, sheet = if (files.sheet == null) "" else "icons-$now.png", icons = if (files.sheet == null) emptyList() else theme.icons,
            background = if (files.background == null) "" else "background-$now", font = if (files.font == null) "" else "font-$now"
        )
        val ok = withContext(ioDispatcher) {
            runCatching {
                files.sheet?.let { it.decodeToImageBitmap(); PrivateFiles.write(context, folder(now), t.sheet, it) ?: return@runCatching false }
                files.background?.let { PrivateFiles.write(context, folder(now), t.background, backgroundFrom(it)) ?: return@runCatching false }
                files.font?.let { bytes ->
                    withContext(Dispatchers.Main) { fontFamilyOf(now + "/" + t.font, bytes) }
                    PrivateFiles.write(context, folder(now), t.font, bytes) ?: return@runCatching false
                }
                true
            }.getOrDefault(false)
        }
        if (!ok) { withContext(ioDispatcher) { runCatching { PrivateFiles.deleteFolder(context, folder(now)) } }; return false }
        made = made + t
        save()
        select(now)
        return true
    }

    private fun patternOf(piece: ImageBitmap): ImageBitmap {
        val field = ImageBitmap(PREVIEW_SIDE * 3 / 4, PREVIEW_SIDE)
        val s = com.mediaviewer.ui.ThemeBackground.TILE_SCALE * field.width / PHONE_WIDTH
        val w = (piece.width * s).roundToInt().coerceAtLeast(1); val h = (piece.height * s).roundToInt().coerceAtLeast(1)
        val small = scaled(shrunk(piece, max(w, h)), w, h)
        val canvas = Canvas(field)
        for (y in 0 until field.height step h) for (x in 0 until field.width step w)
            canvas.drawImageRect(small, dstOffset = IntOffset(x, y), dstSize = IntSize(w, h), paint = Paint())
        return field
    }
    /** In dp. */
    private const val PHONE_WIDTH = 412f

    /** The dock's icons, which are the first of [SLOTS]. */
    val DOCK = SLOTS.take(5).map { it.id }
    private const val PREVIEW_SIDE = 320
    const val PREVIEW_CELL = 48
    /** How many of [count] icons are next to each other in a preview. */
    fun previewAcross(count: Int) = if (count > 48) 12 else if (count > 12) 8 else count.coerceAtMost(6)

    // ── Pictures being picked ──

    /** The icon [slot] of the one being made is this picture now (null: Stellar's own again). */
    suspend fun setIcon(slot: String, uri: PlatformUri?): Boolean {
        val context = context ?: return false
        val picture = if (uri == null) null else withContext(ioDispatcher) { runCatching { MediaBridge.readBytes(context, uri)?.decodeToImageBitmap() }.getOrNull() } ?: return false
        val d = draft ?: return false
        val order = if (picture == null) d.theme.icons - slot else if (slot in d.theme.icons) d.theme.icons else d.theme.icons + slot
        val icons = withContext(Dispatchers.Default) {
            if (order.isEmpty()) return@withContext null
            val sheet = ImageBitmap(ACROSS * CELL, (order.size + ACROSS - 1) / ACROSS * CELL)
            val canvas = Canvas(sheet)
            val paint = Paint().apply { filterQuality = FilterQuality.High }
            order.forEachIndexed { i, id ->
                val cell = IntOffset(i % ACROSS * CELL, i / ACROSS * CELL)
                if (id == slot && picture != null) {
                    // All of it, as big as fits, in the middle.
                    val small = shrunk(picture, CELL)
                    val s = CELL.toFloat() / max(small.width, small.height)
                    val w = (small.width * s).roundToInt().coerceAtLeast(1); val h = (small.height * s).roundToInt().coerceAtLeast(1)
                    canvas.drawImageRect(small, dstOffset = IntOffset(cell.x + (CELL - w) / 2, cell.y + (CELL - h) / 2), dstSize = IntSize(w, h), paint = paint)
                } else d.icons?.let { old -> old.find(id)?.let { from -> canvas.drawImageRect(old.sheet, from, IntSize(CELL, CELL), cell, IntSize(CELL, CELL), paint) } }
            }
            Icons("draft", sheet, order)
        }
        draft = d.copy(theme = d.theme.copy(icons = order), icons = icons, iconsChanged = true)
        return true
    }

    /** Halved until it's near [side]: scaled down all at once, a big picture's thin lines fall out. */
    private fun shrunk(picture: ImageBitmap, side: Int): ImageBitmap {
        var p = picture
        while (max(p.width, p.height) >= side * 2) p = scaled(p, (p.width / 2).coerceAtLeast(1), (p.height / 2).coerceAtLeast(1))
        return p
    }

    private fun scaled(p: ImageBitmap, w: Int, h: Int): ImageBitmap = ImageBitmap(w, h).also {
        Canvas(it).drawImageRect(p, dstSize = IntSize(w, h), paint = Paint().apply { filterQuality = FilterQuality.High })
    }

    /** The background of the one being made: a picture, a GIF or a video
     *  (its first few seconds, which are kept as a GIF). */
    suspend fun setBackground(uri: PlatformUri?): Boolean {
        val context = context ?: return false
        val bytes = if (uri == null) null else withContext(ioDispatcher) { runCatching { backgroundFrom(context, uri) }.getOrNull() } ?: return false
        val d = draft ?: return false
        draft = d.copy(theme = d.theme.copy(background = if (bytes == null) "" else "draft-" + com.mediaviewer.platform.nanoTime()), background = bytes, backgroundChanged = true)
        return true
    }

    /** The font of the one being made (null: the one picked in Settings again). */
    suspend fun setFont(uri: PlatformUri?): Boolean {
        val context = context ?: return false
        if (uri == null) { draft = draft?.let { it.copy(theme = it.theme.copy(font = "", fontName = ""), font = null, family = null, fontChanged = true) }; return true }
        val bytes = withContext(ioDispatcher) { runCatching { MediaBridge.readBytes(context, uri) }.getOrNull() } ?: return false
        val id = "draft-" + com.mediaviewer.platform.nanoTime()
        val family = runCatching { fontFamilyOf(id, bytes) }.getOrNull() ?: return false
        val name = FontStore.prettyName(runCatching { PrivateFiles.displayName(context, uri) }.getOrNull().orEmpty())
        val d = draft ?: return false
        draft = d.copy(theme = d.theme.copy(font = id, fontName = name), font = bytes, family = family, fontChanged = true)
        return true
    }

    private suspend fun backgroundFrom(context: PlatformContext, uri: PlatformUri): ByteArray? {
        val video = MediaBridge.mimeTypeOf(context, uri)?.startsWith("video/") == true ||
            EmojiMedia.isVideoName(PrivateFiles.displayName(context, uri).orEmpty())
        if (video) {
            val v = MediaBridge.videoFrames(context, uri, VIDEO_SIDE, VIDEO_FPS, VIDEO_SECONDS)
            if (v.frames.isEmpty()) return null
            val gif = GifWriter(v.width, v.height)
            v.frames.forEach { gif.addFrame(it, v.frameMs) }
            return gif.finish()
        }
        return MediaBridge.readBytes(context, uri)?.let(::backgroundFrom)
    }

    private fun backgroundFrom(bytes: ByteArray): ByteArray {
        if (GifInfo.isAnimated(bytes)) {
            val (w, h) = GifInfo.size(bytes)
            if (w * h <= ANIMATED_PIXELS) return bytes
            // (It's decoded again and again while it plays: never bigger than it needs to be.)
            val (sw, sh) = EmojiMedia.fit(w, h, VIDEO_SIDE)
            val gif = GifWriter(sw, sh)
            GifDecoder.decode(bytes, background = 0) { canvas, cw, ch, delay -> gif.addFrame(EmojiMedia.scale(canvas, cw, ch, sw, sh), delay.toInt()) }
            return gif.finish()
        }
        val picture = bytes.decodeToImageBitmap()
        val longest = max(picture.width, picture.height)
        if (longest <= BACKGROUND_SIDE) return bytes
        val s = BACKGROUND_SIDE.toFloat() / longest
        return encodePng(scaled(shrunk(picture, BACKGROUND_SIDE), (picture.width * s).roundToInt().coerceAtLeast(1), (picture.height * s).roundToInt().coerceAtLeast(1)))
    }
}

/** A theme while it's being made: its pictures aren't files yet. */
data class ThemeDraft(
    val theme: AppTheme, val icons: ThemeStore.Icons?, val background: ByteArray?,
    val font: ByteArray? = null, val family: FontFamily? = null,
    val iconsChanged: Boolean = false, val backgroundChanged: Boolean = false, val fontChanged: Boolean = false
)
