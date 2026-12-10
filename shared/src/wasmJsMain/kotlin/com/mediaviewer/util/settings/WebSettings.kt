package com.mediaviewer.util.settings

import com.mediaviewer.platform.WebPaths
import com.mediaviewer.platform.readLocalFile
import com.mediaviewer.platform.writeLocalFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The web version's settings file ("media_viewer_prefs"): one JSON file in
 * the browser's storage (WebFiles), every value with its type. Long text
 * values (History, profiles' posts, the Hub's caches) are kept in files of
 * their own beside it: the settings file stays small, and a change writes
 * only what changed instead of escaping every cache into one big JSON
 * file again — which, on the page's one thread, was a hitch after every
 * post looked at (History) and a slow read at every start.
 */
internal object WebSettings : SettingsStore {
    private const val PATH = "${WebPaths.FILES}/media_viewer_prefs.json"
    private const val BIG_DIR = "${WebPaths.FILES}/media_viewer_prefs"
    /** Text longer than this goes in a file of its own. */
    private const val BIG = 8 * 1024
    /** What each long value's file holds now (by key), so only changed ones are written. */
    private val written = HashMap<String, String>()

    private fun bigPath(name: String) = "$BIG_DIR/" + name.map { if (it.isLetterOrDigit() || it == '_' || it == '-') it else '_' }.joinToString("") + ".txt"
    private val mutex = Mutex()
    private val state = MutableStateFlow<Map<PreferenceKey<*>, Any>>(emptyMap())
    private var loaded = false

    override val data: Flow<Preferences>
        get() {
            ensureLoaded()
            return MapFlow
        }

    /** [state] as [Preferences] snapshots. */
    private object MapFlow : Flow<Preferences> {
        override suspend fun collect(collector: kotlinx.coroutines.flow.FlowCollector<Preferences>) {
            state.collect { collector.emit(MapPreferences(it)) }
        }
    }

    override suspend fun edit(transform: suspend (MutablePreferences) -> Unit): Preferences = mutex.withLock {
        ensureLoaded()
        val m = MutableMapPreferences(LinkedHashMap(state.value))
        transform(m)
        val now: Map<PreferenceKey<*>, Any> = m.map
        if (now != state.value) {
            state.value = now
            scheduleSave()
        }
        MapPreferences(now)
    }

    // The file holds the big caches too (History, profiles' posts, the
    // Hub's lists), so writing it out is a lot of text. Every setting change
    // used to rebuild all of it on the page's only thread; now changes made
    // close together are saved once, a moment later — and straight away
    // when the page is hidden or closed.
    private var saveScheduled = false
    private var hiddenHook = false

    private fun scheduleSave() {
        if (!hiddenHook) {
            hiddenHook = true
            com.mediaviewer.platform.onPageHidden { saveNow() }
        }
        if (saveScheduled) return
        saveScheduled = true
        com.mediaviewer.platform.setTimeoutMs(600) { saveNow() }
    }

    private fun saveNow() {
        if (!saveScheduled) return
        saveScheduled = false
        save(state.value)
        // (Hidden: the files go to the browser's storage now, not later.)
        com.mediaviewer.platform.WebFiles.flush()
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val text = readLocalFile(PATH)?.decodeToString() ?: return
        val root = runCatching { com.mediaviewer.json.StellarJson.default.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val out = LinkedHashMap<PreferenceKey<*>, Any>()
        for ((name, el) in root) {
            val o = el as? JsonObject ?: continue
            val t = o["t"]?.jsonPrimitive?.content ?: continue
            val v = o["v"] ?: continue
            runCatching {
                when (t) {
                    "s" -> out[stringPreferencesKey(name)] = v.jsonPrimitive.content
                    "sf" -> readLocalFile(bigPath(name))?.decodeToString()?.let {
                        out[stringPreferencesKey(name)] = it
                        written[name] = it
                    }
                    "b" -> v.jsonPrimitive.booleanOrNull?.let { out[booleanPreferencesKey(name)] = it }
                    "i" -> out[intPreferencesKey(name)] = v.jsonPrimitive.content.toInt()
                    "l" -> out[longPreferencesKey(name)] = v.jsonPrimitive.content.toLong()
                    "f" -> out[floatPreferencesKey(name)] = v.jsonPrimitive.content.toFloat()
                    "d" -> out[doublePreferencesKey(name)] = v.jsonPrimitive.content.toDouble()
                    "set" -> out[stringSetPreferencesKey(name)] = v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                }
            }
        }
        state.value = out
    }

    private fun save(values: Map<PreferenceKey<*>, Any>) {
        val big = HashSet<String>()
        val root = buildJsonObject {
            for ((k, v) in values) {
                put(k.name, buildJsonObject {
                    when (k.type) {
                        PreferenceType.STRING -> {
                            val text = v as String
                            if (text.length > BIG) {
                                big += k.name
                                val before = written[k.name]
                                if (before !== text && before != text) {
                                    writeLocalFile(bigPath(k.name), text.encodeToByteArray())
                                    written[k.name] = text
                                }
                                put("t", "sf"); put("v", k.name)
                            } else {
                                put("t", "s"); put("v", text)
                            }
                        }
                        PreferenceType.BOOLEAN -> { put("t", "b"); put("v", v as Boolean) }
                        PreferenceType.INT -> { put("t", "i"); put("v", v as Int) }
                        PreferenceType.LONG -> { put("t", "l"); put("v", v as Long) }
                        PreferenceType.FLOAT -> { put("t", "f"); put("v", v as Float) }
                        PreferenceType.DOUBLE -> { put("t", "d"); put("v", v as Double) }
                        PreferenceType.STRING_SET -> { put("t", "set"); put("v", JsonArray((v as Set<*>).map { JsonPrimitive(it.toString()) })) }
                    }
                })
            }
        }
        writeLocalFile(PATH, root.toString().encodeToByteArray())
        // (A value that's gone, or short again, no longer needs its file.)
        for (name in written.keys.filter { it !in big }) {
            written.remove(name)
            com.mediaviewer.platform.deleteLocalFile(bigPath(name))
        }
    }
}

private open class MapPreferences(open val map: Map<PreferenceKey<*>, Any>) : Preferences {
    @Suppress("UNCHECKED_CAST")
    override fun <T> get(key: PreferenceKey<T>): T? = map[key] as T?
    override fun contains(key: PreferenceKey<*>): Boolean = map.containsKey(key)
    override fun asMap(): Map<PreferenceKey<*>, Any> = map.toMap()
}

private class MutableMapPreferences(override val map: LinkedHashMap<PreferenceKey<*>, Any>) : MapPreferences(map), MutablePreferences {
    override fun <T> set(key: PreferenceKey<T>, value: T) {
        // (Sets are copied, as DataStore does: a later change to the
        // caller's set doesn't reach the settings.)
        map[key] = (if (value is Set<*>) value.toSet() else value) as Any
    }
    @Suppress("UNCHECKED_CAST")
    override fun <T> remove(key: PreferenceKey<T>): T? = map.remove(key) as T?
    override fun clear() = map.clear()
}
