package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.json.StellarJson
import com.mediaviewer.network.PlainHttp
import com.mediaviewer.network.bodyString
import com.mediaviewer.network.isSuccessful
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.sharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Settings → Check for Updates: the newest release on GitHub
 * (RechoRaccoon/Stellar), compared with [com.mediaviewer.AppVersion]. When
 * there's a newer one, a popup offers it — Android downloads the APK and
 * opens the system installer, Windows and macOS the installer for this
 * computer; iOS can only open the release page (a sideloaded app can't
 * update itself); the web version is always the newest already.
 */
object AppUpdates {
    const val REPO = "RechoRaccoon/Stellar"
    /** The release the shared tag dataset's exports are attached to (never an app release). */
    const val TAG_DATASETS_RELEASE = "tag-datasets"

    data class Release(val version: String, val title: String, val notes: String, val pageUrl: String, val assets: Map<String, String>)

    /** A newer release than this one (shown as a popup), or null. */
    var available by mutableStateOf<Release?>(null)
        private set
    /** Downloading: 0 to 1 (or -1 while the size isn't known); null when not. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Settings → Check for Updates. */
    var enabled by mutableStateOf(true)
        private set
    /** Settings → Opt-in to Alpha Releases: prereleases count as updates too. */
    var alphaEnabled by mutableStateOf(false)
        private set

    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + com.mediaviewer.platform.ioDispatcher)

    fun init(context: PlatformContext) {
        if (prefs != null) return
        val p = context.sharedPreferences("app_updates")
        prefs = p
        enabled = p.getBoolean("enabled", true)
        alphaEnabled = p.getBoolean("alpha", false)
    }

    fun updateEnabled(on: Boolean) {
        enabled = on
        prefs?.edit()?.putBoolean("enabled", on)?.apply()
    }

    fun updateAlphaEnabled(on: Boolean) {
        alphaEnabled = on
        prefs?.edit()?.putBoolean("alpha", on)?.apply()
    }

    /** Asked once per session when the app opens (the caller is a
     *  once-per-session effect), and any time via Check Now ([force],
     *  which also ignores a skipped version). One small GitHub API
     *  request per check — far inside its per-IP limit, and a failed
     *  check is silent (nothing shown, asked again next session).
     *  [onDone] gets whether an update was found, or an error. */
    fun check(context: PlatformContext, force: Boolean = false, onDone: (Boolean, String?) -> Unit = { _, _ -> }) {
        init(context)
        if (!PlatformUpdater.checks) return
        val p = prefs ?: return
        if (!enabled) return
        scope.launch {
            val result = runCatching { latest() }
            withContext(Dispatchers.Main) {
                result.onSuccess { release ->
                    val newer = release != null && isNewer(release.version, com.mediaviewer.AppVersion.FULL)
                    val skipped = release != null && !force && p.getString("skipped", null) == release.version
                    if (newer && !skipped) { available = release; error = null }
                    onDone(newer, null)
                }.onFailure { onDone(false, it.message ?: "Couldn't check for updates") }
            }
        }
    }

    /** "Later": hidden until the next check. */
    fun later() { available = null; error = null }

    /** "Skip This Version": not offered again (until a newer one). */
    fun skip(release: Release) {
        prefs?.edit()?.putString("skipped", release.version)?.apply()
        later()
    }

    /** "Update": downloads and installs (or opens the release page). */
    fun install(context: PlatformContext, release: Release) {
        if (progress != null) return
        val name = PlatformUpdater.pickAsset(release.assets.keys.toList())
        val url = name?.let { release.assets[it] }
        if (!PlatformUpdater.canInstall || name == null || url == null) {
            com.mediaviewer.ui.compat.openUrl(context, release.pageUrl)
            return
        }
        error = null
        progress = -1f
        scope.launch {
            val result = runCatching {
                PlatformUpdater.downloadAndInstall(context, url, name, release.version) { f ->
                    scope.launch(Dispatchers.Main) { progress = f }
                }
            }
            withContext(Dispatchers.Main) {
                progress = null
                result.onFailure { error = it.message ?: "The update couldn't be installed" }
            }
        }
    }

    private suspend fun latest(): Release? {
        // The newest published app release. (Not /releases/latest: the
        // shared tag dataset's "tag-datasets" release could be that one.)
        // With alpha opt-in, prereleases count too — and since a hotfix
        // can be published after an alpha started, the newest by version
        // wins rather than the newest published. Without it, the first
        // stable in the list, exactly as before.
        val resp = PlainHttp.get("https://api.github.com/repos/$REPO/releases?per_page=15", listOf("Accept" to "application/vnd.github+json"))
        if (!resp.isSuccessful) error("GitHub answered ${resp.code}")
        val list = StellarJson.default.parseToJsonElement(resp.bodyString()) as? JsonArray ?: return null
        fun tagOf(ro: JsonObject) = (ro["tag_name"] as? JsonPrimitive)?.content.orEmpty()
        val candidates = list.mapNotNull { it as? JsonObject }.filter { ro ->
            fun flag(k: String) = (ro[k] as? JsonPrimitive)?.content == "true"
            !flag("draft") && (alphaEnabled || !flag("prerelease")) && tagOf(ro) != TAG_DATASETS_RELEASE
        }
        val o = (if (alphaEnabled) {
            candidates.maxWithOrNull(Comparator { a, b ->
                val va = tagOf(a).trim().removePrefix("v").removePrefix("V")
                val vb = tagOf(b).trim().removePrefix("v").removePrefix("V")
                when {
                    isNewer(va, vb) -> 1
                    isNewer(vb, va) -> -1
                    else -> 0
                }
            })
        } else candidates.firstOrNull()) ?: return null
        fun text(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val tag = text("tag_name") ?: return null
        val assets = (o["assets"] as? JsonArray).orEmpty().mapNotNull { a ->
            val ao = a as? JsonObject ?: return@mapNotNull null
            val n = (ao["name"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val u = (ao["browser_download_url"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            n to u
        }.toMap()
        return Release(
            version = tag.trim().removePrefix("v").removePrefix("V"),
            title = text("name") ?: "Stellar $tag",
            notes = text("body").orEmpty().replace("\r\n", "\n").trim(),
            pageUrl = text("html_url") ?: "https://github.com/$REPO/releases/latest",
            assets = assets
        )
    }

    /** "2.10" is newer than "2.9", and "3.0.0.0-2" than "3.0.0.0-1" (the
     *  build, see AppVersion.BUILD); missing parts count as 0. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = candidate.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val b = current.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

/** Each platform's part of [AppUpdates]. */
expect object PlatformUpdater {
    /** Whether this version checks for updates at all (not the web). */
    val checks: Boolean
    /** Whether it can download and install one itself (Android, desktop). */
    val canInstall: Boolean
    /** Which of a release's files is for this device, or null. */
    fun pickAsset(names: List<String>): String?
    /** Downloads [url] and hands it to the system installer. Throws with a
     *  readable message if it can't. */
    suspend fun downloadAndInstall(context: PlatformContext, url: String, name: String, version: String, onProgress: (Float) -> Unit)
}
