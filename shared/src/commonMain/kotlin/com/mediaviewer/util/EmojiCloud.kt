package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mediaviewer.json.StellarJson
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.sharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Custom emoji on the person's own PDS, so they follow them to every device
 * and can be shown to whoever they message — as Bluemoji (Moji.blue), so
 * other AT Protocol apps that know it show them too.
 *
 * - The library: each emoji is a [MOJI_COLLECTION] record (key: its alias;
 *   its picture as a blob, plus a hash of it so devices can tell pictures
 *   apart). Libraries from before are [COLLECTION] records: still read and
 *   shown, and converted on request ([convertToMoji]). [sync] uploads emoji
 *   added on this device, downloads ones added on another, and deletes the
 *   record of one deleted here (an emoji that was here at the last sync and
 *   isn't any more).
 * - In a message: each emoji is sent as its ":alias:" with a
 *   [MOJI_FACET] facet over it, pointing at the sender's picture. Stellar
 *   (and other Bluemoji apps) draw the picture there ([emojiSpans]); other
 *   apps show the ":alias:". Posts put the facet over one invisible
 *   character ([HIDDEN]) instead, so Bluesky shows nothing there. Older
 *   messages used that character with a [FACET_TYPE] facet: still drawn. (If the chat service ever refuses the facets, the
 *   message goes as ":name:" text instead — see [Prepared.fallback].)
 * - Other people's emoji: [libraryOf] reads anyone's library straight from
 *   their own PDS (no sign-in needed), for the emoji menu's account row.
 */
object EmojiCloud {
    const val COLLECTION = "com.rechoraccoon.stellar.emoji"
    const val FACET_TYPE = "com.rechoraccoon.stellar.richtext.facet#emoji"
    /** Bluemoji (moji.blue): one record per emoji, keyed by its alias. */
    const val MOJI_COLLECTION = "blue.moji.collection.item"
    const val MOJI_FACET = "blue.moji.richtext.facet"
    /** Bluemoji folders, as Moji.blue and Colibri keep them: a pack record
     *  (its name) and one pack item per emoji in it (the emoji's record
     *  and the pack's, as AT URIs). An emoji can be in any number. */
    const val MOJI_PACK = "blue.moji.packs.pack"
    const val MOJI_PACK_ITEM = "blue.moji.packs.packitem"

    /** The alias an emoji goes by in Bluemoji: lowercase, spaces as "_",
     *  only letters, digits, "_" and "-". */
    fun aliasOf(name: String): String {
        val a = name.trim().lowercase().replace(' ', '_').filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        return a.ifBlank { "emoji" }.take(60)
    }

    /** A Bluemoji record key for [alias]: itself when it's plain ASCII,
     *  otherwise its punycode with "xn--" (as Bluemoji does it). */
    fun mojiKey(alias: String): String =
        if (alias.all { it.code < 128 }) alias else "xn--" + Punycode.encode(alias)

    /** One of [did]'s libraries still holds emoji from before Bluemoji:
     *  the emoji menu offers to convert them (once per session). */
    var legacyFound by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set
    private val legacyAsked = HashSet<String>()

    /** True the first time the menu should ask about [did]'s old emoji. */
    fun shouldAskConvert(did: String): Boolean = did.isNotBlank() && legacyFound == did && legacyAsked.add(did)

    /** Stands in for an emoji in a sent message's text: U+2060 WORD JOINER,
     *  which every text engine draws as nothing (and isn't whitespace, so
     *  the message is never "empty"). */
    const val HIDDEN = "\u2060"

    /** The one record (key "self") holding how the library is arranged. */
    const val LAYOUT_COLLECTION = "com.rechoraccoon.stellar.emojiLayout"

    /**
     * How a library is arranged, by picture hash (the same on every device,
     * where emoji ids are not): the All tab's order, then the folders in
     * their order, each with its own emoji in its own order. An emoji can be
     * in any number of folders. The pictures themselves are the per-emoji
     * records (the "All" database); this only says where each one sits.
     */
    @Serializable
    data class Layout(val all: List<String> = emptyList(), val folders: List<LayoutFolder> = emptyList())

    @Serializable
    data class LayoutFolder(val name: String, val emoji: List<String> = emptyList())

    /** One emoji record on a PDS. [animated]: its picture is a GIF.
     *  [legacy]: a Stellar record from before Bluemoji. */
    data class RemoteEmoji(
        val rkey: String, val name: String, val cid: String, val hash: String, val folder: String?,
        val animated: Boolean = false, val legacy: Boolean = false, val mime: String = "",
        /** Every folder (Bluemoji pack) it's in, by name. */
        val folders: List<String> = listOfNotNull(folder?.takeIf { it.isNotBlank() })
    )

    /** A record's value as a [RemoteEmoji] (either kind); null if it isn't one. */
    fun parseRecord(rkey: String, value: JsonObject, legacy: Boolean): RemoteEmoji? {
        fun text(k: String) = (value[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun cidOf(o: JsonElement?) = (((o as? JsonObject)?.get("ref") as? JsonObject)?.get("\$link") as? JsonPrimitive)?.content
        fun mimeOf(o: JsonElement?) = ((o as? JsonObject)?.get("mimeType") as? JsonPrimitive)?.content.orEmpty()
        if (legacy) {
            val image = value["image"] ?: return null
            val cid = cidOf(image) ?: return null
            val mime = mimeOf(image)
            return RemoteEmoji(rkey, text("name").orEmpty().ifBlank { "emoji" }, cid, text("hash").orEmpty(), text("folder"),
                animated = mime == "image/gif" || mime == "image/webp", legacy = true, mime = mime)
        }
        val formats = value["formats"] as? JsonObject ?: return null
        val key = listOf("png_128", "webp_128", "gif_128", "apng_128", "original").firstOrNull { cidOf(formats[it]) != null } ?: return null
        val mime = mimeOf(formats[key])
        return RemoteEmoji(
            rkey, text("name").orEmpty().trim(':').ifBlank { "emoji" }, cidOf(formats[key])!!, text("hash").orEmpty(), text("folder"),
            animated = key == "gif_128" || key == "apng_128" || mime == "image/gif" || mime == "image/webp", mime = mime
        )
    }

    @Serializable
    private data class Uploaded(val rkey: String, val cid: String, val moji: Boolean = false, val alias: String = "")

    /** The PDS side. Set by the ViewModel. */
    interface Remote {
        suspend fun list(did: String): List<RemoteEmoji>
        /** Saves a Bluemoji record; returns (record key, blob cid, alias). */
        suspend fun create(did: String, name: String, png: ByteArray, hash: String, folder: String?): Triple<String, String, String>
        suspend fun delete(did: String, rkey: String, legacy: Boolean)
        suspend fun fetch(did: String, cid: String): ByteArray
        /** The saved [Layout] (as JSON text), or null when there isn't one yet. */
        suspend fun getLayout(did: String): String?
        suspend fun putLayout(did: String, json: String)
        /** Every record of [collection] in your own repository: (key, value). */
        suspend fun records(did: String, collection: String): List<Pair<String, JsonObject>>
        suspend fun putRecord(did: String, collection: String, rkey: String, record: Map<String, Any>)
        suspend fun deleteRecord(did: String, collection: String, rkey: String)
        /** Uploads one emoji's picture (for [mojiRecord]). */
        suspend fun uploadBlob(did: String, png: ByteArray): com.mediaviewer.model.BskyBlob
        /** Several writes as one commit (com.atproto.repo.applyWrites entries). */
        suspend fun applyWrites(did: String, writes: List<Map<String, Any>>)
    }

    /** The PDS asked to wait [waitMillis] before writing again (its hourly
     *  write limit). */
    class RateLimited(val waitMillis: Long) : Exception("Rate limited")

    /** A Bluemoji record for a picture already uploaded as [blob]. */
    fun mojiRecord(name: String, alias: String, blob: com.mediaviewer.model.BskyBlob, hash: String, folder: String?): Map<String, Any> {
        val formatKey = when (blob.mimeType) { "image/gif" -> "gif_128"; "image/webp" -> "webp_128"; else -> "png_128" }
        val record = linkedMapOf<String, Any>(
            "\$type" to MOJI_COLLECTION,
            "name" to ":$alias:",
            "alt" to name,
            "createdAt" to com.mediaviewer.platform.nowIsoString(),
            "adultOnly" to false,
            "formats" to mapOf(
                "\$type" to "$MOJI_COLLECTION#formats_v0",
                formatKey to blob,
                "original" to blob
            ),
            // (Stellar's own: tells devices' pictures apart, and the folder
            // for libraries without a saved arrangement. Other apps skip them.)
            "hash" to hash
        )
        if (!folder.isNullOrBlank()) record["folder"] = folder
        return record
    }
    var remote: Remote? = null

    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutex = Mutex()
    private var syncedThisSession: String? = null
    /** Picture hashes by stored file name (and its size). */
    private val hashCache = HashMap<String, String>()

    fun init(context: PlatformContext) {
        if (prefs == null) prefs = context.sharedPreferences("emoji_cloud")
    }

    /** FNV-1a (64-bit) of the picture: the same picture, the same hash, on
     *  every device. */
    fun hashOf(png: ByteArray): String {
        var h = -0x340d631b7bdddcdbL
        for (b in png) { h = h xor (b.toLong() and 0xFF); h *= 0x100000001b3L }
        return h.toULong().toString(16).padStart(16, '0')
    }

    private fun hashFor(store: EmojiStore, entry: EmojiEntry): String? {
        val png = store.pngBytes(entry) ?: return null
        val key = entry.file + ":" + png.size
        return hashCache.getOrPut(key) { hashOf(png) }
    }

    private fun uploaded(did: String): MutableMap<String, Uploaded> =
        prefs?.getString("uploaded_$did", null)?.let { raw ->
            runCatching { StellarJson.default.decodeFromString(MapSerializer(String.serializer(), Uploaded.serializer()), raw) }.getOrNull()
        }?.toMutableMap() ?: mutableMapOf()

    private fun saveUploaded(did: String, map: Map<String, Uploaded>) {
        prefs?.edit()?.putString("uploaded_$did", StellarJson.default.encodeToString(MapSerializer(String.serializer(), Uploaded.serializer()), map))?.apply()
    }

    private fun known(did: String): Set<String> =
        prefs?.getString("known_$did", null)?.let { raw ->
            runCatching { StellarJson.default.decodeFromString(ListSerializer(String.serializer()), raw) }.getOrNull()
        }?.toSet() ?: emptySet()

    private fun saveKnown(did: String, hashes: Set<String>) {
        prefs?.edit()?.putString("known_$did", StellarJson.default.encodeToString(ListSerializer(String.serializer()), hashes.toList()))?.apply()
    }

    /** Picture hashes of records that don't carry one (made by Colibri or
     *  Moji.blue, not Stellar), by blob cid: worked out once, not every sync. */
    private fun cidHashes(did: String): MutableMap<String, String> =
        prefs?.getString("cidhash_$did", null)?.let { raw ->
            runCatching { StellarJson.default.decodeFromString(MapSerializer(String.serializer(), String.serializer()), raw) }.getOrNull()
        }?.toMutableMap() ?: mutableMapOf()

    private fun saveCidHashes(did: String, map: Map<String, String>) {
        prefs?.edit()?.putString("cidhash_$did", StellarJson.default.encodeToString(MapSerializer(String.serializer(), String.serializer()), map))?.apply()
    }

    private fun lastLayout(did: String): Layout? =
        prefs?.getString("layout_$did", null)?.let { raw -> runCatching { StellarJson.default.decodeFromString(Layout.serializer(), raw) }.getOrNull() }

    private fun saveLastLayout(did: String, layout: Layout) {
        prefs?.edit()?.putString("layout_$did", StellarJson.default.encodeToString(Layout.serializer(), layout))?.apply()
    }

    /** This device's arrangement, by picture hash ([hashOfId]: emoji id → hash). */
    private fun layoutOf(index: EmojiIndex, hashOfId: Map<Int, String>) = Layout(
        all = index.emojis.mapNotNull { hashOfId[it.id] }.distinct(),
        folders = index.folders.map { f -> LayoutFolder(f.name, f.emojiIds.mapNotNull { hashOfId[it] }.distinct()) }
    )

    private fun hashesById(store: EmojiStore): Map<Int, String> =
        store.state.index.emojis.mapNotNull { e -> hashFor(store, e)?.let { e.id to it } }.toMap()

    /** First contact between a device that already has an arrangement and an
     *  account that has one saved: the saved one, plus whatever only this
     *  device had (folders, and emoji in folders), so nothing is lost. */
    private fun mergeLayouts(remote: Layout, local: Layout): Layout {
        val folders = remote.folders.map { LayoutFolder(it.name, it.emoji) }.toMutableList()
        for (lf in local.folders) {
            val at = folders.indexOfFirst { it.name == lf.name }
            if (at < 0) folders += lf else folders[at] = folders[at].copy(emoji = (folders[at].emoji + lf.emoji).distinct())
        }
        return Layout((remote.all + local.all).distinct(), folders)
    }

    /** Puts this device's folders, and the order of All and of each folder,
     *  as [layout] says. Folders match by name; one left over on each side
     *  is taken for a rename. An emoji this device doesn't have is skipped. */
    private fun applyLayout(store: EmojiStore, layout: Layout) {
        val local = store.state.index.folders
        val matched = HashMap<Int, Int>() // layout folder position → local folder id
        val used = HashSet<Int>()
        layout.folders.forEachIndexed { i, rf ->
            local.firstOrNull { it.id !in used && it.name == rf.name }?.let { matched[i] = it.id; used += it.id }
        }
        val spare = local.filter { it.id !in used }.toMutableList()
        for (i in layout.folders.indices) {
            if (i in matched) continue
            if (spare.isNotEmpty()) {
                val reuse = spare.removeAt(0)
                store.renameFolder(reuse.id, layout.folders[i].name)
                matched[i] = reuse.id
            } else matched[i] = store.createFolder(layout.folders[i].name)
        }
        // (Only the folder goes: its emoji stay in All.)
        spare.forEach { store.deleteFolder(it.id) }
        val index = store.state.index
        val idByHash = LinkedHashMap<String, Int>()
        for (e in index.emojis) hashFor(store, e)?.let { h -> if (h !in idByHash) idByHash[h] = e.id }
        val byId = index.emojis.associateBy { it.id }
        val ordered = layout.all.mapNotNull { idByHash[it] }.distinct()
        val inOrder = ordered.toHashSet()
        val emojis = ordered.mapNotNull { byId[it] } + index.emojis.filter { it.id !in inOrder }
        val folders = layout.folders.mapIndexed { i, rf ->
            EmojiFolder(matched.getValue(i), rf.name, rf.emoji.mapNotNull { idByHash[it] }.distinct())
        }
        store.setIndex(EmojiIndex(emojis, folders))
    }

    /** [sync] in the background, once a session (or again with [force],
     *  after the library changed). */
    fun requestSync(store: EmojiStore, did: String, force: Boolean = false) {
        if (did.isBlank() || remote == null) return
        if (!force && syncedThisSession == did) return
        syncedThisSession = did
        scope.launch {
            runCatching { sync(store, did) }.onFailure { if (syncedThisSession == did) syncedThisSession = null }
        }
    }

    /** Brings this device's library and [did]'s PDS together (see the class doc). */
    suspend fun sync(store: EmojiStore, did: String) = mutex.withLock {
        val r = remote ?: return@withLock
        // (Only ever [did]'s own library: each account keeps its own.)
        store.useAccount(did)
        store.load()
        // Oldest first (record keys are times): emoji brought in from another
        // device arrive in the order they were added there, not reversed (the
        // PDS lists newest first).
        // Bluemoji records made by Colibri or Moji.blue itself carry no
        // hash: theirs is worked out from the picture (fetched once, then
        // remembered by its cid), so they come in like Stellar's own.
        val listed = r.list(did).sortedBy { it.rkey }
        val cidHash = cidHashes(did)
        val fetched = HashMap<String, ByteArray>()
        val worked = HashSet<String>()
        // (Six pictures at a time: one by one, a big Colibri library held
        // the emoji menu, and a Convert waiting on it, for minutes.)
        val unknown = listed.filter { !it.legacy && it.hash.isBlank() && it.cid !in cidHash }.map { it.cid }.distinct()
        if (unknown.isNotEmpty()) {
            val gate = kotlinx.coroutines.sync.Semaphore(6)
            kotlinx.coroutines.coroutineScope {
                unknown.map { cid -> async { gate.withPermit { cid to runCatching { r.fetch(did, cid) }.getOrNull() } } }.awaitAll()
            }.forEach { (cid, png) -> if (png != null) { fetched[cid] = png; cidHash[cid] = hashOf(png) } }
        }
        val records = listed.map { rec ->
            if (rec.hash.isNotBlank() || rec.legacy) return@map rec
            val h = cidHash[rec.cid] ?: return@map rec
            worked += rec.rkey
            rec.copy(hash = h)
        }
        // Old records this sync deletes (so they don't count as still there).
        val gone = HashSet<String>()
        saveCidHashes(did, cidHash.filterKeys { cid -> listed.any { it.cid == cid } })
        val byHash = records.filter { it.hash.isNotBlank() }.groupBy { it.hash }
        val localByHash = LinkedHashMap<String, EmojiEntry>()
        for (e in store.state.index.emojis) hashFor(store, e)?.let { h -> if (h !in localByHash) localByHash[h] = e }
        val before = known(did)
        val up = uploaded(did)
        // How the library is arranged on the PDS. (A failed read isn't "none":
        // the arrangement is then left alone this time.)
        val layoutRead = runCatching { r.getLayout(did) }
        val layoutOk = layoutRead.isSuccess
        val remoteLayout = layoutRead.getOrNull()?.let { raw ->
            runCatching { StellarJson.default.decodeFromString(Layout.serializer(), raw) }.getOrNull()
        }

        // Here since the last sync but gone from the PDS: deleted from All on
        // another device → it goes here too. (Not when the PDS looks empty
        // but this device remembers a lot: more likely a failed read.)
        if (records.isNotEmpty() || before.size <= 2) {
            for ((hash, entry) in localByHash.toList()) {
                if (hash in before && !byHash.containsKey(hash)) {
                    store.state.index.emojis.filter { hashFor(store, it) == hash }.forEach { store.deleteEmoji(it.id) }
                    localByHash.remove(hash)
                    up.remove(hash)
                }
            }
        }
        // On the PDS but not here: deleted here since the last sync → its
        // record goes; otherwise it was added on another device → it comes in.
        for ((hash, recs) in byHash) {
            if (hash in localByHash) continue
            if (hash in before) {
                recs.forEach { if (runCatching { r.delete(did, it.rkey, it.legacy) }.isSuccess) gone += it.rkey }
                up.remove(hash)
            } else {
                // (Only Bluemoji ones: emoji from before Bluemoji show up
                // once converted, see [convertToMoji].)
                val rec = recs.firstOrNull { !it.legacy } ?: continue
                val png = fetched[rec.cid] ?: runCatching { r.fetch(did, rec.cid) }.getOrNull() ?: continue
                // (With a saved arrangement, it decides the folders; the
                // record's own folder name is only for libraries without one.)
                val added = store.addPng(rec.name, png, if (remoteLayout != null) null else rec.folder) ?: continue
                hashFor(store, added)?.let { localByHash[it] = added }
                up[hash] = rec.uploaded()
            }
        }
        // Duplicate records of one picture: one is kept, a Bluemoji one
        // before an old one. (Records Stellar didn't make are never deleted
        // for being a duplicate: Colibri messages may point at them.)
        for ((hash, recs) in byHash) {
            val keep = recs.firstOrNull { !it.legacy && it.rkey == up[hash]?.rkey }
                ?: recs.firstOrNull { !it.legacy }
                ?: recs.firstOrNull { it.rkey == up[hash]?.rkey }
                ?: recs.first()
            recs.filter { it.rkey != keep.rkey && it.rkey !in worked }.forEach {
                if (runCatching { r.delete(did, it.rkey, it.legacy) }.isSuccess) gone += it.rkey
            }
            if (hash in localByHash && up[hash]?.rkey != keep.rkey) up[hash] = keep.uploaded()
        }
        // Here but with no Bluemoji record: uploaded as one. (Not one that
        // still has its record from before Bluemoji: that's Convert's job,
        // which counts them as it goes. Done here, a big library kept
        // the sync busy for many minutes while Convert waited behind it.)
        val folders = store.state.index.folders
        for ((hash, entry) in localByHash) {
            if (byHash[hash]?.any { !it.legacy } == true && up[hash] != null) continue
            if (byHash[hash]?.any { it.legacy && it.rkey !in gone } == true) continue
            val png = store.pngBytes(entry) ?: continue
            val folder = folders.firstOrNull { entry.id in it.emojiIds }?.name
            val (rkey, cid, alias) = runCatching { r.create(did, entry.name, png, hash, folder) }.getOrNull() ?: continue
            up[hash] = Uploaded(rkey, cid, moji = true, alias = alias)
        }
        // (Only old records still there: ones this sync just deleted, as
        // copies of a Bluemoji one, kept the Convert question coming back.)
        legacyFound = if (records.any { it.legacy && it.rkey !in gone }) did else legacyFound?.takeIf { it != did }
        saveUploaded(did, up.filterKeys { it in localByHash })
        // (Only emoji that do have a record: one whose upload failed must not
        // later look like something another device deleted.)
        saveKnown(did, localByHash.keys.filter { it in up || byHash.containsKey(it) }.toSet())

        // The arrangement: folders, their order, and the order inside each
        // folder and All.
        if (layoutOk) {
            val lastSynced = lastLayout(did)
            val localNow = layoutOf(store.state.index, hashesById(store))
            suspend fun upload(l: Layout) { runCatching { r.putLayout(did, StellarJson.default.encodeToString(Layout.serializer(), l)) } }
            when {
                // Nothing saved yet: this device's arrangement becomes it.
                remoteLayout == null -> if (localNow.all.isNotEmpty() || localNow.folders.isNotEmpty()) upload(localNow)
                // First time this device meets a saved one: both are kept.
                lastSynced == null -> {
                    val merged = mergeLayouts(remoteLayout, localNow)
                    applyLayout(store, merged)
                    if (merged != remoteLayout) upload(merged)
                }
                // Changed on another device since: that arrangement is taken.
                remoteLayout != lastSynced -> applyLayout(store, remoteLayout)
                // Changed here: it's saved.
                localNow != remoteLayout -> upload(localNow)
            }
            saveLastLayout(did, layoutOf(store.state.index, hashesById(store)))
        }

        // The folders themselves, as Moji.blue and Colibri keep them.
        runCatching { syncPacks(store, did, r, records) }
    }

    // ── Folders as Bluemoji packs ──

    private fun lastPacks(did: String): List<LayoutFolder>? =
        prefs?.getString("packs_$did", null)?.let { raw ->
            runCatching { StellarJson.default.decodeFromString(ListSerializer(LayoutFolder.serializer()), raw) }.getOrNull()
        }

    private fun saveLastPacks(did: String, packs: List<LayoutFolder>) {
        prefs?.edit()?.putString("packs_$did", StellarJson.default.encodeToString(ListSerializer(LayoutFolder.serializer()), packs))?.apply()
    }

    /** A record key in the TID form createRecord would pick (packs and pack
     *  items are keyed by time, as Colibri makes them). */
    internal fun newTid(): String {
        val chars = "234567abcdefghijklmnopqrstuvwxyz"
        val micros = com.mediaviewer.platform.currentTimeMillis() * 1000 + (com.mediaviewer.platform.nanoTime() / 1000) % 1000
        var v = (micros shl 10) or kotlin.random.Random.nextLong(0, 1024)
        val out = CharArray(13)
        for (i in 12 downTo 0) { out[i] = chars[(v and 31).toInt()]; v = v ushr 5 }
        return out.concatToString()
    }

    /**
     * This device's folders and [did]'s Bluemoji packs brought together, so
     * a folder made (or filled, or deleted) in Stellar shows in Moji.blue
     * and Colibri, and one made there shows here. Three ways, by picture
     * hash, against how they were after the last sync: what either side
     * added stays, what either side took away goes. Folders match by name.
     */
    private suspend fun syncPacks(store: EmojiStore, did: String, r: Remote, records: List<RemoteEmoji>) {
        val packRecs = r.records(did, MOJI_PACK)
        val itemRecs = r.records(did, MOJI_PACK_ITEM)
        val packs = packsFrom(did, packRecs, itemRecs)
        val moji = records.filter { !it.legacy }
        val hashOfKey = moji.filter { it.hash.isNotBlank() }.associate { it.rkey to it.hash }
        val up = uploaded(did)
        val keyOfHash = HashMap<String, String>()
        moji.forEach { if (it.hash.isNotBlank() && it.hash !in keyOfHash) keyOfHash[it.hash] = it.rkey }
        up.forEach { (hash, u) -> if (u.moji) keyOfHash[hash] = u.rkey }

        // (Several packs with one name read as one folder.)
        val remoteByName = LinkedHashMap<String, MutableList<String>>()
        for (p in packs) {
            val list = remoteByName.getOrPut(p.name) { mutableListOf() }
            p.members.mapNotNull { hashOfKey[it.second] }.forEach { if (it !in list) list += it }
        }
        val hashOfId = hashesById(store)
        val localFolders = store.state.index.folders
        val localByName = LinkedHashMap<String, List<String>>()
        for (f in localFolders) if (f.name !in localByName) localByName[f.name] = f.emojiIds.mapNotNull { hashOfId[it] }.distinct()
        val last = lastPacks(did)?.associate { it.name to it.emoji }
        val lastNames = last?.keys ?: emptySet()

        // Which folders there are: both sides have it, or one side added it.
        val names = (localByName.keys + remoteByName.keys).distinct().filter { n ->
            val l = n in localByName; val rr = n in remoteByName
            (l && rr) || ((l || rr) && n !in lastNames)
        }
        // (An emoji one side can't know about yet, not here yet or not
        // uploaded yet, counts as where the other side has it: it isn't
        // taken out of a folder for that.)
        val here = hashOfId.values.toSet()
        val result = names.map { n ->
            val l0 = localByName[n].orEmpty(); val r0 = remoteByName[n].orEmpty(); val was = last?.get(n).orEmpty().toSet()
            val l = l0 + r0.filter { it !in here && it !in l0 }
            val rr = r0 + l0.filter { it !in keyOfHash && it !in r0 }
            val keep = l.filter { it in rr || it !in was } + rr.filter { it !in l && it !in was }
            LayoutFolder(n, keep.distinct())
        }

        // This device: folders made, filled and emptied to match (in their
        // own order; new ones at the end).
        if (result.map { it.name to it.emoji } != localByName.map { (n, e) -> n to e }) {
            val wanted = result.associateBy { it.name }
            localFolders.filter { it.name !in wanted }.forEach { store.deleteFolder(it.id) }
            val have = store.state.index.folders.map { it.name }.toSet()
            result.filter { it.name !in have }.forEach { store.createFolder(it.name) }
            val index = store.state.index
            val idByHash = LinkedHashMap<String, Int>()
            for (e in index.emojis) hashFor(store, e)?.let { h -> if (h !in idByHash) idByHash[h] = e.id }
            store.setIndex(index.copy(folders = index.folders.map { f ->
                val w = wanted[f.name] ?: return@map f
                f.copy(emojiIds = w.emoji.mapNotNull { idByHash[it] }.distinct())
            }))
        }

        // The PDS: packs made and deleted, and pack items added and removed.
        val now = com.mediaviewer.platform.nowIsoString()
        val wantedNames = result.map { it.name }.toSet()
        for (p in packs) if (p.name !in wantedNames) {
            p.members.forEach { (key, _) -> runCatching { r.deleteRecord(did, MOJI_PACK_ITEM, key) } }
            runCatching { r.deleteRecord(did, MOJI_PACK, p.rkey) }
        }
        for (f in result) {
            val pack = packs.firstOrNull { it.name == f.name } ?: run {
                val key = newTid()
                val ok = runCatching {
                    r.putRecord(did, MOJI_PACK, key, mapOf("\$type" to MOJI_PACK, "name" to f.name, "createdAt" to now))
                }.isSuccess
                if (!ok) null else Pack(key, f.name, emptyList())
            } ?: continue
            val packUri = "at://$did/$MOJI_PACK/${pack.rkey}"
            // (Across every pack of this name: an emoji in any of them is in.)
            val inPacks = packs.filter { it.name == f.name }.flatMap { it.members }
            val present = inPacks.mapNotNull { hashOfKey[it.second] }.toSet()
            for (hash in f.emoji) {
                if (hash in present) continue
                val emojiKey = keyOfHash[hash] ?: continue
                runCatching {
                    r.putRecord(did, MOJI_PACK_ITEM, newTid(), mapOf(
                        "\$type" to MOJI_PACK_ITEM,
                        "subject" to "at://$did/$MOJI_COLLECTION/$emojiKey",
                        "pack" to packUri, "createdAt" to now
                    ))
                }
            }
            val wantedHashes = f.emoji.toSet()
            // Taken out of the folder, or pointing at an emoji that's gone.
            for ((key, emojiKey) in inPacks) {
                val hash = hashOfKey[emojiKey]
                if (hash == null && moji.isNotEmpty() && moji.none { it.rkey == emojiKey }) runCatching { r.deleteRecord(did, MOJI_PACK_ITEM, key) }
                else if (hash != null && hash !in wantedHashes) runCatching { r.deleteRecord(did, MOJI_PACK_ITEM, key) }
            }
        }
        saveLastPacks(did, result)
    }

    /** [entry]'s record on [did]'s PDS, uploaded now if it isn't yet. */
    private suspend fun ensureUploaded(store: EmojiStore, did: String, entry: EmojiEntry): Uploaded? {
        val hash = hashFor(store, entry) ?: return null
        uploaded(did)[hash]?.let { return it }
        val r = remote ?: return null
        val png = store.pngBytes(entry) ?: return null
        val folder = store.state.index.folders.firstOrNull { entry.id in it.emojiIds }?.name
        val (rkey, cid, alias) = runCatching { r.create(did, entry.name, png, hash, folder) }.getOrNull() ?: return null
        val up = uploaded(did)
        val made = Uploaded(rkey, cid, moji = true, alias = alias)
        up[hash] = made
        saveUploaded(did, up)
        saveKnown(did, known(did) + hash)
        return made
    }

    /** A Communities reaction with one of your own emoji: its ":alias:"
     *  and its Bluemoji record (uploaded first if it isn't yet), so
     *  everyone sees the picture. Null record when it couldn't be uploaded. */
    suspend fun reactionFor(store: EmojiStore, did: String, entry: EmojiEntry): Pair<String, String?> {
        val up = ensureUploaded(store, did, entry)
        val alias = if (up != null && up.moji && up.alias.isNotBlank()) up.alias else aliasOf(entry.name)
        return ":$alias:" to up?.takeIf { it.moji }?.let { "at://$did/$MOJI_COLLECTION/${it.rkey}" }
    }

    private fun RemoteEmoji.uploaded() = Uploaded(rkey, cid, moji = !legacy, alias = if (legacy) "" else name)

    /** A running [convertToMoji]: (converted so far, how many in all). */
    var convertProgress by androidx.compose.runtime.mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** How a [convertToMoji] went: [converted] of [total] old emoji;
     *  [waitMinutes] > 0 when the PDS's hourly write limit stopped it. */
    data class Converted(val converted: Int, val total: Int, val waitMinutes: Int = 0)

    /**
     * "Convert legacy Stellar emoji to Moji.blue" (Settings, and the emoji
     * menu's question): every old Stellar emoji record of [did]'s becomes a
     * Bluemoji record (same picture, same name, same folder), and the old
     * record is deleted, with [convertProgress] counting up.
     *
     * In batches of [BATCH]: the pictures are read and uploaded side by side,
     * then each one's new record, its folder entry and the old record's
     * deletion are saved together in one write, so an emoji is never left
     * half-converted and a library of hundreds takes a few dozen writes, not
     * thousands. (One by one, with a lookup per name and a list of every
     * folder per emoji, a big library took well over an hour and ran into
     * the PDS's write limit, failing quietly.)
     */
    suspend fun convertToMoji(store: EmojiStore, did: String): Converted {
        if (convertProgress != null) return Converted(0, 0)
        convertProgress = 0 to 0
        return try {
            // (Counted before waiting for a sync that may still be running,
            // so the counter shows straight away.)
            runCatching { remote?.list(did) }.getOrNull()?.count { it.legacy }?.let { convertProgress = 0 to it }
            mutex.withLock { convertLocked(store, did) }
        } finally {
            convertProgress = null
        }
    }

    private const val BATCH = 25

    /** Thrown inside [convertLocked] to stop for the PDS's write limit. */
    private class StopForLimit(val waitMillis: Long) : Exception()

    private suspend fun convertLocked(store: EmojiStore, did: String): Converted {
        val r = remote ?: return Converted(0, 0)
        val records = r.list(did)
        val legacy = records.filter { it.legacy }.sortedBy { it.rkey }
        val total = legacy.size
        convertProgress = 0 to total
        if (total == 0) { legacyFound = null; return Converted(0, 0) }

        // Bluemoji records already there, by picture (Colibri's and
        // Moji.blue's carry no hash: theirs is the one the sync worked out).
        val cidHash = cidHashes(did)
        val keyOfHash = HashMap<String, String>()
        val taken = HashSet<String>()
        for (rec in records) if (!rec.legacy) {
            taken += rec.rkey
            val h = rec.hash.ifBlank { cidHash[rec.cid].orEmpty() }
            if (h.isNotBlank() && h !in keyOfHash) keyOfHash[h] = rec.rkey
        }
        val localByHash = HashMap<String, EmojiEntry>()
        for (e in store.state.index.emojis) hashFor(store, e)?.let { h -> if (h !in localByHash) localByHash[h] = e }
        val packKey = HashMap<String, String>()
        runCatching { packsFrom(did, r.records(did, MOJI_PACK), emptyList()) }.getOrNull()
            ?.forEach { if (it.name !in packKey) packKey[it.name] = it.rkey }
        val up = uploaded(did)
        var done = 0

        fun delete(collection: String, rkey: String) =
            mapOf<String, Any>("\$type" to "com.atproto.repo.applyWrites#delete", "collection" to collection, "rkey" to rkey)
        fun create(collection: String, rkey: String, value: Map<String, Any>) =
            mapOf("\$type" to "com.atproto.repo.applyWrites#create", "collection" to collection, "rkey" to rkey, "value" to value)

        // One commit; a short wait for the write limit is sat out, a long one
        // stops the conversion (what's done stays done). False if it failed.
        suspend fun commit(writes: List<Map<String, Any>>): Boolean {
            if (writes.isEmpty()) return true
            repeat(3) { attempt ->
                try { r.applyWrites(did, writes); return true } catch (e: RateLimited) {
                    if (e.waitMillis > 90_000L) throw StopForLimit(e.waitMillis)
                    kotlinx.coroutines.delay(e.waitMillis.coerceAtLeast(2_000L))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (attempt == 2) return false
                    kotlinx.coroutines.delay(1_500L)
                }
            }
            return false
        }

        // A converted emoji: its writes, and what to remember once saved.
        class Job(val writes: List<Map<String, Any>>, val hash: String, val made: Uploaded?)

        val gate = kotlinx.coroutines.sync.Semaphore(6)
        var waitMillis = 0L
        try {
            // 1. Already Bluemoji (the same picture has a record): the old
            // record only has to go.
            val (copies, rest) = legacy.partition { it.hash.isNotBlank() && it.hash in keyOfHash }
            for (chunk in copies.chunked(100)) {
                if (commit(chunk.map { delete(COLLECTION, it.rkey) })) { done += chunk.size; convertProgress = done to total }
            }
            // 2. The rest, a batch at a time.
            for (chunk in rest.chunked(BATCH)) {
                // Each picture: from this device when it has it, otherwise
                // from the PDS.
                val pictures = kotlinx.coroutines.coroutineScope {
                    chunk.map { rec -> async { gate.withPermit {
                        rec.hash.takeIf { it.isNotBlank() }?.let { localByHash[it] }?.let { store.pngBytes(it) }
                            ?: runCatching { r.fetch(did, rec.cid) }.getOrNull()
                    } } }.awaitAll()
                }
                // Each new one's record key: its alias, or "_2", "_3"… when a
                // different picture has it. (Worked out here from the list
                // already read, not asked of the PDS name by name.)
                val alias = arrayOfNulls<String>(chunk.size)
                val hashes = Array(chunk.size) { i -> pictures[i]?.let { chunk[i].hash.ifBlank { hashOf(it) } }.orEmpty() }
                for (i in chunk.indices) {
                    if (pictures[i] == null || hashes[i] in keyOfHash) continue
                    val base = aliasOf(chunk[i].name)
                    var a = base
                    var n = 1
                    while (mojiKey(a) in taken) a = "${base}_${++n}"
                    taken += mojiKey(a)
                    keyOfHash[hashes[i]] = mojiKey(a)
                    alias[i] = a
                }
                val blobs = kotlinx.coroutines.coroutineScope {
                    chunk.indices.map { i -> async { gate.withPermit {
                        val png = pictures[i] ?: return@withPermit null
                        if (alias[i] == null) return@withPermit null
                        try { r.uploadBlob(did, png) } catch (e: RateLimited) {
                            if (e.waitMillis > 90_000L) throw StopForLimit(e.waitMillis)
                            kotlinx.coroutines.delay(e.waitMillis.coerceAtLeast(2_000L))
                            runCatching { r.uploadBlob(did, png) }.getOrNull()
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException || e is StopForLimit) throw e
                            null
                        }
                    } } }.awaitAll()
                }
                // Folders (packs) first made in this batch: pack key → its write.
                val packsMade = LinkedHashMap<String, Map<String, Any>>()
                val jobs = chunk.indices.mapNotNull { i ->
                    val rec = chunk[i]
                    if (pictures[i] == null) return@mapNotNull null
                    val a = alias[i] ?: return@mapNotNull Job(listOf(delete(COLLECTION, rec.rkey)), hashes[i], null)
                    val blob = blobs[i] ?: return@mapNotNull null
                    val key = mojiKey(a)
                    val writes = ArrayList<Map<String, Any>>()
                    writes += create(MOJI_COLLECTION, key, mojiRecord(rec.name, a, blob, hashes[i], rec.folder))
                    // (Its folder comes along, as a Bluemoji pack.)
                    rec.folder?.takeIf { it.isNotBlank() }?.let { f ->
                        val pack = packKey[f] ?: newTid().also { k ->
                            packKey[f] = k
                            packsMade[k] = create(MOJI_PACK, k, mapOf("\$type" to MOJI_PACK, "name" to f, "createdAt" to com.mediaviewer.platform.nowIsoString()))
                        }
                        writes += create(MOJI_PACK_ITEM, newTid(), mapOf(
                            "\$type" to MOJI_PACK_ITEM,
                            "subject" to "at://$did/$MOJI_COLLECTION/$key",
                            "pack" to "at://$did/$MOJI_PACK/$pack", "createdAt" to com.mediaviewer.platform.nowIsoString()
                        ))
                    }
                    // (The old record goes in the same write as its copy.)
                    writes += delete(COLLECTION, rec.rkey)
                    Job(writes, hashes[i], Uploaded(key, blob.ref.link, moji = true, alias = a))
                }
                fun saved(js: List<Job>) {
                    js.forEach { j -> j.made?.let { up[j.hash] = it } }
                    done += js.size
                    convertProgress = done to total
                }
                if (commit(packsMade.values.toList() + jobs.flatMap { it.writes })) saved(jobs)
                else {
                    // One bad record fails the whole batch: each on its own,
                    // so only that one is left for next time. (A folder new
                    // in this batch is made along with its first emoji saved.)
                    for (j in jobs) {
                        val packs = j.writes.mapNotNull { w ->
                            val pack = ((w["value"] as? Map<*, *>)?.get("pack") as? String)?.substringAfterLast('/')
                            pack?.let { packsMade[it] }
                        }.distinct()
                        if (commit(packs + j.writes)) {
                            saved(listOf(j))
                            packs.forEach { w -> packsMade.remove(w["rkey"] as String) }
                        }
                    }
                    // (A folder none of them got into wasn't made after all.)
                    packKey.entries.removeAll { it.value in packsMade }
                }
            }
        } catch (e: StopForLimit) {
            waitMillis = e.waitMillis
        }
        saveUploaded(did, up)
        if (done == total) legacyFound = null
        com.mediaviewer.platform.synchronizedCompat(others) { others.remove(did) }
        // (Brings the converted ones into this device's menu.)
        requestSync(store, did, force = true)
        return Converted(done, total, if (waitMillis > 0) ((waitMillis + 59_999) / 60_000).toInt() else 0)
    }

    /** A message ready to send: [text] with [facets]; [fallback] is the
     *  same message with ":name:" for each emoji, sent instead if the chat
     *  service won't take the facets. */
    data class Prepared(
        val text: String, val facets: List<Map<String, Any>>, val fallback: String,
        /** Each emoji swapped in: (UTF-8 byte start in the text given, bytes
         *  there, bytes now), for moving other facets along ([shift]). */
        val edits: List<Triple<Int, Int, Int>> = emptyList(),
        /** Each facet's Bluemoji record key (same order as [facets]), so
         *  apps that point at the record (Colibri) can name it. */
        val mojiKeys: List<String> = emptyList()
    ) {
        /** A byte offset in the text given → the same place in [text]. */
        fun shift(byte: Int): Int = byte + edits.sumOf { (at, was, now) -> if (at < byte) now - was else 0 }
    }

    /**
     * A DM's text from the field: every emoji (one private-use character)
     * becomes its ":alias:", with a [MOJI_FACET] facet over it pointing at
     * the emoji's picture on [did]'s PDS (uploaded first if needed). An
     * emoji that can't be uploaded is sent as just its ":alias:".
     * With [invisible] (posts), an uploaded emoji is the one invisible
     * [HIDDEN] character under the same facet instead, so apps that don't
     * draw it (Bluesky itself) show nothing there rather than ":alias:".
     */
    suspend fun prepareMessage(store: EmojiStore, did: String, text: String, invisible: Boolean = false): Prepared {
        if (!store.containsEmoji(text)) return Prepared(text, emptyList(), text)
        val out = StringBuilder()
        val facets = ArrayList<Map<String, Any>>()
        val mojiKeys = ArrayList<String>()
        val edits = ArrayList<Triple<Int, Int, Int>>()
        var bytes = 0
        var oldBytes = 0
        // Plain text since the last emoji, measured in UTF-8 as a whole (so
        // characters outside the BMP count right; emoji tokens are never
        // surrogates).
        val plain = StringBuilder()
        fun flush() {
            val n = plain.toString().encodeToByteArray().size
            bytes += n; oldBytes += n
            out.append(plain); plain.clear()
        }
        for (c in text) {
            val entry = store.entryFor(c)
            if (entry == null) { plain.append(c); continue }
            flush()
            val up = ensureUploaded(store, did, entry)
            // Its ":alias:", with a Bluemoji facet over it when it's
            // uploaded (other apps that know Bluemoji draw it too).
            val alias = if (up != null && up.moji && up.alias.isNotBlank()) up.alias else aliasOf(entry.name)
            val code = if (invisible && up != null) HIDDEN else ":$alias:"
            val start = bytes
            out.append(code)
            bytes += code.encodeToByteArray().size
            val was = c.toString().encodeToByteArray().size
            edits += Triple(oldBytes, was, bytes - start)
            oldBytes += was
            if (up == null) continue
            val png = store.pngBytes(entry)
            val format = when {
                png != null && GifInfo.isGif(png) -> "gif_128"
                png != null && EmojiMedia.isAnimatedWebP(png) -> "webp_128"
                else -> "png_128"
            }
            val feature = linkedMapOf<String, Any>(
                "\$type" to MOJI_FACET,
                "did" to did, "name" to ":$alias:", "alt" to entry.name, "adultOnly" to false,
                "formats" to mapOf(
                    "\$type" to "$MOJI_FACET#formats_v0",
                    format to up.cid, "apng_128" to false, "lottie" to false
                )
            )
            facets += mapOf(
                "index" to mapOf("byteStart" to start, "byteEnd" to bytes),
                "features" to listOf(feature)
            )
            mojiKeys += if (up.moji) up.rkey else ""
        }
        flush()
        return Prepared(out.toString(), facets, store.toShortcodes(text), edits, mojiKeys)
    }

    // ── Statuses ──

    /** A status typed with emoji (private-use tokens) as it's saved: each
     *  emoji an invisible character with its place and picture beside it
     *  (uploaded to [did]'s PDS first if needed; one that can't be is kept
     *  as ":name:"). */
    suspend fun prepareStatus(
        store: EmojiStore, did: String, text: String,
        /** Each emoji's picture, by its id there. */
        onPicture: (cid: String, bytes: ByteArray) -> Unit = { _, _ -> }
    ): Pair<String, List<StatusEmoji>> {
        if (!store.containsEmoji(text)) return text to emptyList()
        val out = StringBuilder()
        val emoji = ArrayList<StatusEmoji>()
        for (c in text) {
            val entry = store.entryFor(c)
            if (entry == null) { out.append(c); continue }
            val up = ensureUploaded(store, did, entry)
            if (up == null) { out.append(':').append(entry.name).append(':'); continue }
            emoji += StatusEmoji(out.length, did, up.cid, entry.name, entry.animated)
            store.pngBytes(entry)?.let { onPicture(up.cid, it) }
            out.append(HIDDEN)
        }
        return out.toString() to emoji
    }

    /** A saved status back as it's typed: each of your own emoji that's
     *  still in your library as its token, any other as ":name:". */
    fun editableStatus(store: EmojiStore, did: String, text: String, emoji: List<StatusEmoji>): String {
        if (emoji.isEmpty()) return text.replace(HIDDEN, "")
        val byCid = uploaded(did).entries.associate { (hash, up) -> up.cid to hash }
        val at = emoji.associateBy { it.at }
        val out = StringBuilder()
        text.forEachIndexed { i, c ->
            val e = at[i]
            if (e == null || c.toString() != HIDDEN) { if (c.toString() != HIDDEN) out.append(c); return@forEachIndexed }
            val mine = e.did == did
            val hash = if (mine) byCid[e.cid] else null
            // By its picture when this device knows the upload; otherwise
            // (it was uploaded from another device, or this one's upload
            // list was never filled in) by its name in your own library, so
            // it comes back as the emoji and not as ":name:".
            val entry = hash?.let { h -> store.state.index.emojis.firstOrNull { hashFor(store, it) == h } }
                ?: if (mine && e.name.isNotBlank()) store.state.index.emojis.firstOrNull { it.name == e.name } else null
            if (entry != null) out.append(store.charFor(entry)) else out.append(':').append(e.name.ifBlank { "emoji" }).append(':')
        }
        return out.toString()
    }

    // ── Download Custom Emojis ──

    /**
     * Every one of [did]'s own emoji as a .zip: an "All" folder with each
     * emoji in the All tab's order, then one folder per emoji folder with
     * its own copies, in the menu's order. Each file is the picture exactly
     * as stored (the same bytes that are on the PDS; fetched from there if
     * this device lacks one), numbered so the order survives any file
     * manager's sorting. Then the legacy (before Moji.blue) Stellar emoji
     * still on the PDS, which Stellar no longer shows, in a "Legacy" folder
     * (and their own folders inside it). Null when there are none at all.
     */
    suspend fun exportZip(store: EmojiStore, did: String): ByteArray? {
        store.useAccount(did)
        store.load()
        val index = store.state.index
        val legacy = runCatching { remote?.list(did) }.getOrNull().orEmpty().filter { it.legacy }.sortedBy { it.rkey }
        if (index.emojis.isEmpty() && legacy.isEmpty()) return null
        val byCid = uploaded(did)
        val r = remote
        val bytesOf = HashMap<Int, ByteArray>()
        suspend fun bytes(e: EmojiEntry): ByteArray? = bytesOf[e.id] ?: (store.pngBytes(e) ?: run {
            val hash = hashFor(store, e)
            val up = hash?.let { byCid[it] }
            if (up != null && r != null) runCatching { r.fetch(did, up.cid) }.getOrNull() else null
        })?.also { bytesOf[e.id] = it }
        fun safe(name: String) = name.map { if (it in "/\\:*?\"<>|" || it.code < 32) '_' else it }.joinToString("").trim().ifBlank { "emoji" }
        fun fileName(i: Int, total: Int, e: EmojiEntry, data: ByteArray): String {
            val digits = total.toString().length
            val ext = if (GifInfo.isGif(data)) "gif" else if (EmojiMedia.isAnimatedWebP(data)) "webp" else "png"
            return (i + 1).toString().padStart(digits, '0') + " " + safe(e.name) + "." + ext
        }
        val zip = ZipWriter()
        val all = store.emojiFor(null)
        all.forEachIndexed { i, e -> bytes(e)?.let { zip.add("All/" + fileName(i, all.size, e, it), it) } }
        // (Folders keep their own names; one named like another, or "All",
        // gets a number so their copies never mix.)
        val dirs = HashSet<String>().apply { add("all") }
        for (folder in index.folders) {
            val inFolder = store.emojiFor(folder.id)
            var dir = safe(folder.name)
            if (dir.lowercase() in dirs) { var n = 2; while ("$dir ($n)".lowercase() in dirs) n++; dir = "$dir ($n)" }
            dirs += dir.lowercase()
            inFolder.forEachIndexed { i, e -> bytes(e)?.let { zip.add("$dir/" + fileName(i, inFolder.size, e, it), it) } }
        }
        if (legacy.isNotEmpty() && r != null) {
            // (Named like this so it can't meet a folder of yours called "Legacy".)
            var top = "Legacy"
            if (top.lowercase() in dirs) { var n = 2; while ("$top ($n)".lowercase() in dirs) n++; top = "$top ($n)" }
            val digits = legacy.size.toString().length
            legacy.forEachIndexed { i, rec ->
                val data = runCatching { r.fetch(did, rec.cid) }.getOrNull() ?: return@forEachIndexed
                val ext = if (GifInfo.isGif(data)) "gif" else if (EmojiMedia.isAnimatedWebP(data)) "webp" else "png"
                val sub = rec.folder?.takeIf { it.isNotBlank() }?.let { safe(it) + "/" }.orEmpty()
                zip.add("$top/$sub" + (i + 1).toString().padStart(digits, '0') + " " + safe(rec.name) + "." + ext, data)
            }
        }
        return zip.finish()
    }

    // ── Other people's emoji ──

    /** Libraries read this session, by account. */
    private val others = HashMap<String, List<RemoteEmoji>>()

    /** [did]'s emoji, from their own PDS (cached for the session; [fresh]
     *  reads again). Empty when they have none or it can't be read. */
    /** [did]'s library (remembered this session; [fresh] reads it again).
     *  Null when it couldn't be read. */
    suspend fun libraryOf(did: String, fresh: Boolean = false): List<RemoteEmoji>? = kotlinx.coroutines.coroutineScope {
        if (!fresh) cachedLibraryOf(did)?.let { return@coroutineScope it }
        // (Their packs are asked for alongside the emoji, not after, so a
        // message's emoji show up sooner.)
        val packsRead = async { runCatching { readPacks(did) }.getOrNull() }
        // Straight from their PDS; if that fails or finds nothing, the same
        // records read through your own signed-in server (which reaches
        // every PDS) — the route profile styles fall back to as well.
        // (Only Bluemoji: emoji from before it aren't shown any more, until
        // their owner converts them.)
        val direct = runCatching { readPublic(did) }.getOrNull()
        val list = direct?.takeIf { it.isNotEmpty() }
            ?: runCatching { remote?.list(did)?.filter { !it.legacy } }.getOrNull()?.takeIf { it.isNotEmpty() || direct == null }
            ?: direct
            ?: return@coroutineScope cachedLibraryOf(did).also { packsRead.cancel() }
        // Their folders: their Bluemoji packs (as Moji.blue and Colibri show
        // them). Only an owner without any packs yet falls back to the
        // folder Stellar used to write into each emoji's record.
        val packs = packsRead.await()
        val withFolders = if (packs.isNullOrEmpty()) list else list.map { e ->
            val names = packs.filter { e.rkey in it.second }.map { it.first }
            e.copy(folder = names.firstOrNull(), folders = names)
        }
        // Records come back newest first; their keys are times, so sorted
        // they're in the order they were added — the owner's own order
        // (emoji and folders), not the reverse of it.
        val ordered = withFolders.sortedBy { it.rkey }
        com.mediaviewer.platform.synchronizedCompat(others) { others[did] = ordered }
        ordered
    }

    /** [did]'s library if it was already read this session (no waiting). */
    fun cachedLibraryOf(did: String): List<RemoteEmoji>? =
        com.mediaviewer.platform.synchronizedCompat(others) { others[did] }

    private suspend fun readPublic(did: String): List<RemoteEmoji> {
        val pds = com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(did)
        return readPublic(pds, did, MOJI_COLLECTION, legacy = false)
    }

    /** [did]'s Bluemoji packs, oldest first: (name, its emoji's record keys
     *  in the order they were put in). Read from their own PDS, or through
     *  your own server when that's who it is. */
    private suspend fun readPacks(did: String): List<Pair<String, List<String>>> {
        val pds = com.mediaviewer.worker.BlueskyBlobResolver.pdsEndpoint(did)
        val packs = runCatching { readRaw(pds, did, MOJI_PACK) }.getOrNull()
            ?: remote?.records(did, MOJI_PACK) ?: return emptyList()
        val items = runCatching { readRaw(pds, did, MOJI_PACK_ITEM) }.getOrNull()
            ?: remote?.records(did, MOJI_PACK_ITEM) ?: emptyList()
        return packsFrom(did, packs, items).map { p -> p.name to p.members.map { it.second } }
    }

    /** A pack as it's stored: its key, name, and its items as (item key,
     *  emoji record key), in the order they were added. */
    private data class Pack(val rkey: String, val name: String, val members: List<Pair<String, String>>)

    private fun packsFrom(did: String, packs: List<Pair<String, JsonObject>>, items: List<Pair<String, JsonObject>>): List<Pack> {
        fun text(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val itemPrefix = "at://$did/$MOJI_COLLECTION/"
        val packPrefix = "at://$did/$MOJI_PACK/"
        val byPack = items.sortedBy { it.first }.mapNotNull { (key, v) ->
            val subject = text(v, "subject")?.takeIf { it.startsWith(itemPrefix) } ?: return@mapNotNull null
            val pack = text(v, "pack")?.takeIf { it.startsWith(packPrefix) } ?: return@mapNotNull null
            Triple(pack.removePrefix(packPrefix), key, subject.removePrefix(itemPrefix))
        }.groupBy { it.first }
        return packs.sortedBy { it.first }.mapNotNull { (key, v) ->
            val name = text(v, "name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Pack(key, name, byPack[key].orEmpty().map { it.second to it.third })
        }
    }

    /** Every record of [collection] in [did]'s repository, from [pds]. */
    private suspend fun readRaw(pds: String, did: String, collection: String): List<Pair<String, JsonObject>> {
        val out = ArrayList<Pair<String, JsonObject>>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = com.mediaviewer.network.PlainHttp.get(
                "$pds/xrpc/com.atproto.repo.listRecords",
                query = listOfNotNull("repo" to did, "collection" to collection, "limit" to "100", cursor?.let { "cursor" to it })
            )
            if (resp.code !in 200..299) error("Emoji ${resp.code}")
            val root = StellarJson.default.parseToJsonElement(resp.body.decodeToString()) as? JsonObject ?: break
            val records = root["records"] as? JsonArray ?: break
            for (r in records) {
                val o = r as? JsonObject ?: continue
                val value = o["value"] as? JsonObject ?: continue
                out += (o["uri"] as? JsonPrimitive)?.content.orEmpty().substringAfterLast('/') to value
            }
            cursor = (root["cursor"] as? JsonPrimitive)?.content?.takeIf { records.isNotEmpty() }
        } while (cursor != null && ++pages < 30)
        return out
    }

    private suspend fun readPublic(pds: String, did: String, collection: String, legacy: Boolean): List<RemoteEmoji> {
        val out = ArrayList<RemoteEmoji>()
        var cursor: String? = null
        var pages = 0
        do {
            val resp = com.mediaviewer.network.PlainHttp.get(
                "$pds/xrpc/com.atproto.repo.listRecords",
                query = listOfNotNull("repo" to did, "collection" to collection, "limit" to "100", cursor?.let { "cursor" to it })
            )
            if (resp.code !in 200..299) error("Emoji ${resp.code}")
            val root = StellarJson.default.parseToJsonElement(resp.body.decodeToString()) as? JsonObject ?: break
            val records = root["records"] as? JsonArray ?: break
            for (r in records) {
                val o = r as? JsonObject ?: continue
                val value = o["value"] as? JsonObject ?: continue
                val uri = (o["uri"] as? JsonPrimitive)?.content.orEmpty()
                out += parseRecord(uri.substringAfterLast('/'), value, legacy) ?: continue
            }
            cursor = (root["cursor"] as? JsonPrimitive)?.content?.takeIf { records.isNotEmpty() }
        } while (cursor != null && ++pages < 30)
        return out
    }

    /**
     * Saves someone else's emoji into your own library ("All", and on to
     * your PDS with the next sync). Null if it couldn't be fetched; an emoji
     * you already have (the same picture) is not added twice.
     */
    suspend fun saveOthers(
        store: EmojiStore, myDid: String, ownerDid: String, cid: String, name: String,
        folder: String? = null, sync: Boolean = true
    ): EmojiEntry? {
        val bytes = runCatching { remote?.fetch(ownerDid, cid) }.getOrNull() ?: return null
        store.load()
        val hash = hashOf(bytes)
        store.state.index.emojis.firstOrNull { hashFor(store, it) == hash }?.let { return it }
        val added = store.addPng(name, bytes, folder) ?: return null
        if (sync) requestSync(store, myDid, force = true)
        return added
    }

    /** Several of someone's emoji saved at once (a folder of theirs, or all
     *  of them), into [folder] (a folder of that name; null: just All). How
     *  many were new. */
    suspend fun saveOthersFolder(store: EmojiStore, myDid: String, ownerDid: String, emoji: List<RemoteEmoji>, folder: String?): Int {
        store.load()
        val before = store.state.index.emojis.size
        for (e in emoji) saveOthers(store, myDid, ownerDid, e.cid, e.name, folder, sync = false)
        val added = store.state.index.emojis.size - before
        if (added > 0) requestSync(store, myDid, force = true)
        return added
    }

    /** One emoji in a received message: its place (UTF-16 indices into the
     *  text) and where its picture is. */
    data class EmojiSpan(val start: Int, val end: Int, val did: String, val cid: String, val name: String, val animated: Boolean = false)

    /** A message as words: each emoji as ":name:" (for copying, reply
     *  quotes and chat previews), never the invisible stand-in. */
    fun readableText(text: String, facets: List<JsonElement>?): String {
        val spans = emojiSpans(text, facets)
        var out = text
        spans.sortedByDescending { it.start }.forEach { out = out.replaceRange(it.start, it.end, ":${it.name.ifBlank { "emoji" }}:") }
        return out.replace(HIDDEN, "")
    }

    /** True when [text] is nothing but [spans] (and spaces). */
    fun isOnlyEmoji(text: String, spans: List<EmojiSpan>): Boolean {
        if (spans.isEmpty()) return false
        var rest = text
        spans.sortedByDescending { it.start }.forEach { rest = rest.removeRange(it.start, it.end) }
        return rest.isBlank()
    }

    /** The emoji in a message, from its facets (none for other apps' messages). */
    fun emojiSpans(text: String, facets: List<JsonElement>?): List<EmojiSpan> {
        if (facets.isNullOrEmpty()) return emptyList()
        // UTF-8 byte offset → UTF-16 index.
        val byteToChar = HashMap<Int, Int>()
        var b = 0
        var i = 0
        while (i < text.length) {
            byteToChar[b] = i
            val cp = if (text[i].isHighSurrogate() && i + 1 < text.length) 2 else 1
            b += text.substring(i, i + cp).encodeToByteArray().size
            i += cp
        }
        byteToChar[b] = text.length
        return facets.mapNotNull { f ->
            val o = f as? JsonObject ?: return@mapNotNull null
            val idx = o["index"] as? JsonObject ?: return@mapNotNull null
            fun typeOf(e: JsonElement) = ((e as? JsonObject)?.get("\$type") as? JsonPrimitive)?.content
            val feature = (o["features"] as? JsonArray)?.firstOrNull { typeOf(it) == FACET_TYPE || typeOf(it) == MOJI_FACET } as? JsonObject
                ?: return@mapNotNull null
            fun str(k: String) = (feature[k] as? JsonPrimitive)?.content.orEmpty()
            val start = byteToChar[(idx["byteStart"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null] ?: return@mapNotNull null
            val end = byteToChar[(idx["byteEnd"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null] ?: return@mapNotNull null
            if (end <= start || str("did").isBlank()) return@mapNotNull null
            if (typeOf(feature) == MOJI_FACET) {
                // Bluemoji: the picture's CID under its format.
                val formats = feature["formats"] as? JsonObject ?: return@mapNotNull null
                fun cid(k: String) = (formats[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
                val png = cid("png_128"); val webp = cid("webp_128"); val gif = cid("gif_128")
                val pick = gif ?: webp ?: png ?: return@mapNotNull null
                return@mapNotNull EmojiSpan(start, end, str("did"), pick, str("name").trim(':'), animated = pick == gif || pick == webp)
            }
            if (str("cid").isBlank()) return@mapNotNull null
            EmojiSpan(start, end, str("did"), str("cid"), str("name"), animated = str("animated") == "true")
        }.sortedBy { it.start }.fold(ArrayList()) { acc, s -> if (acc.isEmpty() || s.start >= acc.last().end) acc.add(s); acc }
    }
}
