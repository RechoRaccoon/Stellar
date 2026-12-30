package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PrivateFiles
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.nowIsoString
import com.mediaviewer.platform.secureRandomBytes
import com.mediaviewer.platform.sharedPreferences
import com.mediaviewer.util.crypto.Sha256
import com.mediaviewer.util.crypto.VaultDecryptException
import com.mediaviewer.util.crypto.XChaCha20Poly1305
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Private Sync: what Stellar keeps only for you — drafts, notes, the
 * calendar, bookmark folders, archived posts (with their pictures and videos), the Hub's
 * layout, Blogs/Reviews lists, saved emoji accounts, status history (never
 * app settings: each device keeps its own) — kept in your own private
 * **space** on your PDS (AT Protocol Spaces), so it follows you to every
 * device you sign in on, with nothing to type.
 *
 * ## Where it lives
 * A space is an access-controlled corner of your PDS that only you (and
 * apps you've signed in to with permission for it) can read: nothing in it
 * is public, nobody else's account can see it. Stellar's is
 * `at:space/<your DID>/com.rechoraccoon.stellar.private/self`, made the
 * first time it's needed (a personal-space policy: only the account
 * itself). In it is one record, [COLLECTION]/self, listing the bundle
 * (every section, as JSON) and every synced file (a draft's or note's
 * picture, an archived post's photo or video) as blobs of at most [CHUNK]
 * bytes. The record only lists the blobs (so the PDS keeps them); which
 * blob is which file is inside the bundle. A sync, however much it carries,
 * is that one record written once (2 points).
 *
 * ## Encryption (optional)
 * A space is access control, not encryption: the PDS itself can read what
 * it stores. Data and Privacy → Enable Private Data Encryption seals
 * everything in the space as well (the record's "mode" is then "sealed"):
 * a **Secret Key**, 160 random bits shown as 32 characters, never leaves
 * your devices; from it (and your DID) HKDF-SHA256 derives a key-encryption
 * key that seals a random 256-bit data key kept in the record. Every piece
 * is then XChaCha20-Poly1305 with its own nonce, bound to your DID, the
 * record, its place and the number of pieces. Another device then needs
 * the key once. Turning it off unseals everything again.
 *
 * ## Moving from the old vault
 * Older versions kept the (always sealed) vault as a public record,
 * com.rechoraccoon.stellar.vault/self, in the account's public repository.
 * A device that still has that vault's key merges it into the space and
 * then deletes the old record; one that doesn't just syncs what it has,
 * and leaves the old record for a device that can open it (or for the
 * key, typed under Data and Privacy). Nothing is deleted before it's safely
 * in the space.
 *
 * ## Staying under the PDS's limits
 * A write only happens when something changed (checked every [CHECK_MS]),
 * at most once per [MIN_PUSH_GAP_MS], and every write is counted against
 * [WriteBudget].
 *
 * ## Two devices at once
 * Each sync is pull → three-way merge (against what was last synced) →
 * push, so an edit on one device and another edit on a second device both
 * survive. (A space record has no compare-and-swap: the record's CID is
 * checked again right before writing, which leaves only a tiny window.)
 */
@OptIn(ExperimentalEncodingApi::class)
object PrivateSync {
    const val COLLECTION = "com.rechoraccoon.stellar.vault"
    private const val RKEY = "self"
    private const val VERSION = 2
    private const val LEGACY_VERSION = 1
    const val SPACE_TYPE = com.mediaviewer.util.oauth.AtprotoOAuth.PRIVATE_SPACE_TYPE
    private const val SPACE_KEY = "self"

    /** Plaintext bytes per piece (a sealed blob is this + 40). */
    const val CHUNK = 4_000_000
    /** Files larger than this stay on their own device. */
    private const val MAX_FILE = 300L * 1024 * 1024
    private const val CHECK_MS = 20_000L
    private const val PULL_MS = 5 * 60_000L
    private const val MIN_PUSH_GAP_MS = 15_000L
    /** First wait after the PDS slowed a sync down or couldn't be reached
     *  (doubling each time, up to [PULL_MS]). */
    private const val RETRY_MS = 30_000L
    /** About how much of the files one sync uploads before the record is
     *  written (at least one file, however big): what's up is then kept,
     *  so a big move goes in steps that survive closing the app, instead
     *  of one write at the very end. */
    private const val BATCH_BYTES = 40L * 1024 * 1024
    /** Files sent or fetched at the same time. */
    private const val PARALLEL = 4
    /** Blobs the record may list (about 2.8 GB of files). */
    private const val MAX_RECORD_BLOBS = 700

    fun spaceOf(did: String) = "at:space/$did/$SPACE_TYPE/$SPACE_KEY"

    class Rec(val rkey: String, val cid: String, val value: JsonObject)

    /** A write lost a race with another device: pull and merge again. */
    class SwapFailed : Exception("Your private data changed meanwhile")

    /** The PDS side (set by MainViewModel; null while signed out). */
    interface Remote {
        // The public repository (the old vault; public folders).
        suspend fun get(did: String, collection: String, rkey: String): Rec?
        suspend fun put(did: String, collection: String, rkey: String, record: Map<String, Any>, swap: String?): String
        suspend fun list(did: String, collection: String): List<Rec>
        suspend fun delete(did: String, collection: String, rkey: String)
        suspend fun upload(bytes: ByteArray): Map<String, Any>
        suspend fun blob(did: String, cid: String): ByteArray
        // The private space.
        /** Makes [space] (a personal space) unless it's there already. */
        suspend fun spaceEnsure(did: String, space: String)
        suspend fun spaceGet(space: String, did: String, collection: String, rkey: String): Rec?
        suspend fun spacePut(space: String, did: String, collection: String, rkey: String, record: Map<String, Any>): String
        suspend fun spaceBlob(space: String, did: String, cid: String): ByteArray
    }
    var remote: Remote? = null

    /** The account's server or sign-in can't use Spaces (yet). */
    class SpacesUnavailable(message: String) : Exception(message)

    enum class State {
        /** Signed out, or not started yet. */
        OFF,
        /** Looking for the space. */
        CHECKING,
        /** The space is sealed and this device doesn't have its key yet. */
        NEEDS_KEY,
        READY,
        /** Couldn't reach the PDS; tried again later. */
        OFFLINE,
        /** The account's server (or this sign-in) can't use Spaces: the
         *  data stays on this device until it can. */
        UNAVAILABLE
    }

    var state by mutableStateOf(State.OFF)
        private set
    var syncing by mutableStateOf(false)
        private set
    /** When this device last finished a sync (ms), 0 = never. */
    var lastSynced by mutableStateOf(0L)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    /** Whether the space is sealed (Enable Private Data Encryption). */
    var encrypted by mutableStateOf(false)
        private set
    /** True when the space was sealed with a different key elsewhere. */
    var keyChangedElsewhere by mutableStateOf(false)
        private set
    /** The old public vault is still there and this device can't open it. */
    var legacyWaiting by mutableStateOf(false)
        private set
    /** Moving the old public vault into the space, as the person sees it:
     *  null when there's nothing to tell. */
    enum class Move { MOVING, MOVED, FAILED }

    /** The PDS asked to slow down and kept asking: what's uploaded so far
     *  is kept, and the rest goes on a later sync. */
    class RateLimited : Exception("Your PDS asked Stellar to slow down")
    var legacyMove by mutableStateOf<Move?>(null)
    var legacyMoveError by mutableStateOf<String?>(null)
        private set
    /** After one failed try this run, later retries stay quiet until one works. */
    private var legacyMoveFailed = false
    /** The move was told once this run: a leftover old copy (its removal
     *  waits on the write budget) is merged again quietly. */
    private var legacyMoveTold = false
    /** Private spaces can't be used from this sign-in while the old vault
     *  is still on the PDS: nothing moves, and the person is told why. */
    var legacyBlocked by mutableStateOf(false)
        private set
    /** 0–1 while the old vault is moving: the bytes of its files brought
     *  down and sent up so far, out of all that have to. */
    var moveProgress by mutableStateOf(-1f)
        private set
    /** Files in the space so far, out of all that go, while moving (null
     *  until that's counted). */
    var moveFiles by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    /** The move is waiting on the PDS (it asked to slow down, or couldn't
     *  be reached) and goes on by itself. */
    var moveWaiting by mutableStateOf(false)
        private set
    /** Files that failed to upload this run: left out until the next one,
     *  so one bad file can't hold everything else up. */
    private val failedFiles = mutableSetOf<String>()
    /** 0–1 while the space is being sealed or unsealed (below 0: starting). */
    var progress by mutableStateOf(-1f)
        private set

    private var prefs: SharedPreferences? = null
    private var context: PlatformContext? = null
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val lock = Mutex()
    private var did = ""
    /** The account being synced ("" when none). */
    val account: String get() = did
    /** The data key while the space is sealed (null = plain). */
    private var dek: ByteArray? = null
    private var loop: Job? = null
    private var lastPush = 0L
    private var lastPull = 0L

    fun init(context: PlatformContext) {
        if (prefs != null) return
        this.context = context
        prefs = context.sharedPreferences("private_sync")
        WriteBudget.init(prefs!!)
    }

    private fun k(name: String) = "$name@$did"

    // ── Secret Keys ────────────────────────────────────────────────────

    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ" // Crockford base32

    fun formatSecret(bytes: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                sb.append(ALPHABET[(buffer ushr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return sb.chunked(4).joinToString("-")
    }

    /** The 20 bytes of a typed Secret Key; forgiving about case, spaces,
     *  dashes and the look-alikes O/0 and I/L/1. Null if it can't be one. */
    fun parseSecret(text: String): ByteArray? {
        val clean = text.uppercase().filter { it.isLetterOrDigit() }
            .map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }
        if (clean.size != 32) return null
        val out = ByteArray(20)
        var buffer = 0L
        var bits = 0
        var n = 0
        for (c in clean) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 5) or v.toLong()
            bits += 5
            if (bits >= 8) {
                out[n++] = (buffer ushr (bits - 8)).toByte()
                bits -= 8
            }
        }
        return out
    }

    /** This device's copy of the space's Secret Key (encryption on). */
    fun savedSecretKey(): String? = prefs?.getString(k("space_secret"), null)?.let { parseSecret(it) }?.let { formatSecret(it) }

    private fun spaceSecret(): ByteArray? = prefs?.getString(k("space_secret"), null)?.let { parseSecret(it) }
    /** The old public vault's key, while it's still to be brought in. */
    private fun legacySecret(): ByteArray? = prefs?.getString(k("secret"), null)?.let { parseSecret(it) }

    private fun kek(secret: ByteArray, did: String) =
        Sha256.hkdf(secret, "stellar-private-sync-v1".encodeToByteArray(), "kek|$did".encodeToByteArray(), 32)

    // ── Lifecycle ──────────────────────────────────────────────────────

    /** The account [account] is signed in (at launch, after signing in,
     *  after switching): find its space and keep it in sync. */
    fun start(account: String) {
        if (account.isBlank()) { stop(); return }
        if (account == did && state != State.OFF && state != State.OFFLINE) return
        stop()
        did = account
        state = State.CHECKING
        lastSynced = prefs?.getLong(k("synced_at"), 0L) ?: 0L
        scope.launch { open() }
    }

    fun stop() {
        loop?.cancel(); loop = null
        dek = null
        keyChangedElsewhere = false
        legacyWaiting = false
        legacyMove = null
        legacyMoveFailed = false
        legacyMoveTold = false
        legacyBlocked = false
        legacyCache = null
        failedFiles.clear()
        moveWaiting = false
        moveFiles = null
        moveProgress = -1f
        encrypted = false
        state = State.OFF
        did = ""
    }

    private fun failed(account: String, e: Exception) {
        lastError = e.message
        if (did != account) return
        if (e is SpacesUnavailable) { state = State.UNAVAILABLE; return }
        state = State.OFFLINE
        retryLater()
    }

    private suspend fun open() {
        val account = did
        val r = remote ?: run { state = State.OFF; return }
        val space = spaceOf(account)
        val rec = try {
            r.spaceEnsure(account, space)
            r.spaceGet(space, account, COLLECTION, RKEY)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // (Without a space nothing syncs and the old vault can't move:
            // that's said, instead of the move just never happening.)
            if (e is SpacesUnavailable && did == account)
                legacyBlocked = runCatching { r.get(account, COLLECTION, RKEY) }.getOrNull() != null
            failed(account, e); return
        }
        if (did != account) return
        legacyBlocked = false
        if (rec == null) {
            // A first sync into the space: this device's data (and the old
            // vault's, if this device can open it) goes in, unsealed.
            encrypted = false
            dek = null
            prefs?.edit()?.remove(k("base"))?.remove(k("cid"))?.remove(k("set"))?.commit()
            state = State.READY
            runLoop()
            return
        }
        encrypted = rec.value.isSealed()
        if (!encrypted) {
            dek = null
            state = State.READY
            runLoop()
            return
        }
        val key = spaceSecret()?.let { unwrap(rec.value, it, account) }
        if (key == null) {
            keyChangedElsewhere = spaceSecret() != null
            state = State.NEEDS_KEY
            return
        }
        dek = key
        state = State.READY
        runLoop()
    }

    private fun JsonObject.isSealed() = (this["mode"] as? JsonPrimitive)?.contentOrNull == "sealed" || this["key"] is JsonObject

    private fun retryLater() {
        loop?.cancel()
        val account = did
        loop = scope.launch {
            delay(60_000)
            if (did == account && state == State.OFFLINE) { state = State.CHECKING; open() }
        }
    }

    /** NEEDS_KEY: checks a typed Secret Key; null when it opened the space. */
    suspend fun unlock(typed: String): String? {
        val account = did
        val secret = parseSecret(typed) ?: return "A key is 32 letters and numbers"
        val r = remote ?: return "Not signed in"
        val rec = try { r.spaceGet(spaceOf(account), account, COLLECTION, RKEY) } catch (e: Exception) { return e.message ?: "Couldn't reach your PDS" }
            ?: return "Your private data is gone; reload Stellar to start syncing again"
        val key = unwrap(rec.value, secret, account) ?: return "That key doesn't match your private data"
        if (did != account) return null
        prefs?.edit()?.putString(k("space_secret"), formatSecret(secret))
            // (A first sync on this device: the merge keeps everything from both sides.)
            ?.remove(k("base"))?.remove(k("cid"))?.remove(k("set"))?.commit()
        dek = key
        encrypted = true
        keyChangedElsewhere = false
        state = State.READY
        runLoop()
        return null
    }

    /** Lost the key (encryption on): this device's data becomes the
     *  private data, unsealed. What only the sealed copy had is gone. */
    suspend fun startOver(): String? {
        val account = did
        val r = remote ?: return "Not signed in"
        val ctx = context ?: return "Not ready"
        return lock.withLock {
            try {
                prefs?.edit()?.remove(k("base"))?.remove(k("cid"))?.remove(k("set"))?.remove(k("space_secret"))?.commit()
                val bundle = withFiles(ctx, null, Sections.collect(ctx, account), null).bundle
                if (!WriteBudget.take(2)) return@withLock "Try again in a little while"
                val (cid, set) = writeSpace(account, null, null, bundle)
                prefs?.edit()?.putString(k("base"), bundle.toString())?.putString(k("cid"), cid)?.putString(k("set"), set)?.commit()
                dek = null; encrypted = false; keyChangedElsewhere = false
                markSynced()
                state = State.READY
                runLoop()
                null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                e.message ?: "Couldn't reach your PDS"
            }
        }
    }

    /** Settings → Private Sync → Sync Now. */
    fun syncNow() {
        if (state == State.OFFLINE || state == State.UNAVAILABLE) { state = State.CHECKING; scope.launch { open() }; return }
        if (state != State.READY) return
        scope.launch { sync() }
    }

    private fun runLoop() {
        loop?.cancel()
        val account = did
        loop = scope.launch {
            var pass = sync()
            var backoff = RETRY_MS
            while (isActive && did == account && state == State.READY) {
                delay(when (pass) {
                    // (The move goes straight on to its next step; other
                    // files left over keep the usual gap between writes.)
                    Pass.MORE -> if (legacyMove == Move.MOVING) 0L else MIN_PUSH_GAP_MS
                    Pass.RETRY -> backoff.also { backoff = (backoff * 2).coerceAtMost(PULL_MS) }
                    Pass.DONE -> CHECK_MS
                })
                val now = currentTimeMillis()
                val due = now - lastPull > PULL_MS
                pass = if (pass != Pass.DONE || due || (now - lastPush > MIN_PUSH_GAP_MS && changedLocally())) sync() else Pass.DONE
                if (pass != Pass.RETRY) backoff = RETRY_MS
                if (pass == Pass.DONE && lastError == null) PublicFolders.retire(account) { foldersInSpace(account) }
            }
        }
    }

    private suspend fun changedLocally(): Boolean {
        val ctx = context ?: return false
        val base = prefs?.getString(k("base"), null)?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
            ?: return true
        val local = runCatching { Sections.collect(ctx, did) }.getOrNull() ?: return false
        return sectionsOf(base) != local
    }

    /** The folders the space has, as last written there or read from it: each
     *  one's posts, by its id. (The [base] is only ever set to that.) */
    private fun foldersInSpace(account: String): Map<String, Set<String>> = runCatching {
        val base = Json.parseToJsonElement(prefs?.getString(k("base"), null) ?: return emptyMap()) as? JsonObject
        val slot = ((sectionsOf(base)["local"] as? JsonObject)?.get("bookmark_folders@$account") as? JsonObject)?.get("j") as? JsonArray
        slot.orEmpty().mapNotNull { it as? JsonObject }.associate { f ->
            (f["id"] as? JsonPrimitive)?.contentOrNull.orEmpty() to (f["posts"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        }
    }.getOrDefault(emptyMap())

    private fun markSynced() {
        lastSynced = currentTimeMillis()
        prefs?.edit()?.putLong(k("synced_at"), lastSynced)?.apply()
        lastError = null
    }

    // ── One sync ───────────────────────────────────────────────────────

    /** How a sync ended: all done, more files to send, or stopped by the
     *  PDS (slowed down, unreachable) to try again in a while. */
    private enum class Pass { DONE, MORE, RETRY }

    /** Passing trouble (slowed down, offline, a server hiccup): it fixes
     *  itself, so it's tried again rather than reported. */
    private fun isPassing(e: Exception) =
        e is RateLimited || e is SwapFailed || e is com.mediaviewer.platform.IOException ||
            e.message.orEmpty().let { it.contains("429") || it.contains("RateLimit") || Regex("""\b5\d\d\b""").containsMatchIn(it) }

    // The move's counts. Kept on the device, so closing the app mid-move
    // carries on from "120 of 340" rather than starting again at 0.
    private fun moveCount(name: String) = prefs?.getLong(k("move_$name"), 0L) ?: 0L
    private fun setMoveCount(name: String, v: Long) { prefs?.edit()?.putLong(k("move_$name"), v)?.apply() }

    /** A step of the move is starting with [bytes] still to bring down and
     *  send up and [files] still to send: the totals grow to fit. */
    private fun moveStep(bytes: Long, files: Int) {
        val doneBytes = moveCount("done_bytes")
        val doneFiles = moveCount("done_files")
        setMoveCount("total_bytes", maxOf(moveCount("total_bytes"), doneBytes + bytes))
        setMoveCount("total_files", maxOf(moveCount("total_files"), doneFiles + files))
        showMove()
    }

    private fun moveBytes(n: Long) {
        setMoveCount("done_bytes", moveCount("done_bytes") + n)
        moveWaiting = false
        showMove()
    }

    private fun moveFile() {
        setMoveCount("done_files", moveCount("done_files") + 1)
        showMove()
    }

    private fun showMove() {
        val total = moveCount("total_bytes")
        moveProgress = if (total <= 0L) -1f else (moveCount("done_bytes").toFloat() / total).coerceIn(0f, 1f)
        val files = moveCount("total_files").toInt()
        moveFiles = if (files > 0) minOf(moveCount("done_files").toInt(), files) to files else null
    }

    private fun moveFinished() {
        prefs?.edit()?.apply { listOf("done_bytes", "done_files", "total_bytes", "total_files").forEach { remove(k("move_$it")) } }?.apply()
        moveProgress = 1f
        moveWaiting = false
    }

    private suspend fun sync(): Pass {
        val account = did
        val r = remote ?: return Pass.DONE
        val ctx = context ?: return Pass.DONE
        return lock.withLock {
            if (did != account || state != State.READY) return@withLock Pass.DONE
            syncing = true
            try {
                repeat(3) { attempt ->
                    lastPull = currentTimeMillis()
                    val space = spaceOf(account)
                    val rec = r.spaceGet(space, account, COLLECTION, RKEY)
                    val key = dek
                    val base = prefs?.getString(k("base"), null)?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                    val knownCid = prefs?.getString(k("cid"), null)
                    val knownSet = prefs?.getString(k("set"), null)
                    val remoteBundle: JsonObject? = when {
                        rec == null -> null
                        // (Still this device's last write: nothing to read.)
                        base != null && (rec.cid == knownCid || knownSet != null && (rec.value["set"] as? JsonPrimitive)?.contentOrNull == knownSet) -> base
                        else -> {
                            // Sealed (or unsealed, or re-keyed) on another device.
                            val sealedNow = rec.value.isSealed()
                            if (sealedNow != (key != null) || (sealedNow && unwrap(rec.value, spaceSecret() ?: ByteArray(0), account)?.contentEquals(key) != true)) {
                                withContext(Dispatchers.Main) { loop?.cancel(); state = State.CHECKING }
                                prefs?.edit()?.remove(k("base"))?.remove(k("cid"))?.remove(k("set"))?.commit()
                                scope.launch { open() }
                                return@withLock Pass.DONE
                            }
                            readSpace(account, key, rec)
                        }
                    }
                    val collected = Sections.collect(ctx, account)
                    // The old public vault, when this device can open it:
                    // its data joins this device's (which wins where both
                    // changed the same thing — the vault is the older copy).
                    val legacy = legacyBundle(account)
                    val moving = legacy != null && !legacyMoveFailed && !legacyMoveTold
                    if (moving) legacyMove = Move.MOVING
                    val local = if (legacy != null) mergeInto(collected, sectionsOf(legacy.second)) else collected
                    val merged = merge(base, local, remoteBundle)
                    // This device takes in what changed elsewhere, and what
                    // only the old vault had (measured against what this
                    // device really has: otherwise the next sync would read
                    // the vault's items as deleted here, once it's gone).
                    val changedHere = sectionsOf(merged).filter { (name, v) -> collected[name] != v }
                    if (changedHere.isNotEmpty()) withContext(Dispatchers.Main) {
                        if (did == account) Sections.apply(ctx, account, changedHere)
                    }
                    val known = merged["files"] as? JsonObject
                    val oldVaultKey = legacyKey
                    if (moving) {
                        // What's really left: every byte still to come down,
                        // and every file (and its bytes) still to go up.
                        val down = missingFiles(ctx, legacy?.second, XChaCha20Poly1305.NONCE_BYTES + XChaCha20Poly1305.TAG_BYTES) +
                            missingFiles(ctx, merged, if (key != null) XChaCha20Poly1305.NONCE_BYTES + XChaCha20Poly1305.TAG_BYTES else 0)
                        val hints = (legacy?.second?.get("files") as? JsonObject).orEmpty().mapValues { (_, e) -> entryBlobs(e).sumOf { it.second } }
                        val refs = referencedFiles(sectionsOf(merged))
                        val up = uploadPlan(ctx, refs, keptFiles(refs, known), hints)
                        moveStep(down.values.sum() + up.values.sum(), up.size)
                    }
                    val onBytes: (Long) -> Unit = { if (moving) moveBytes(it) }
                    var legacyMissing = 0
                    if (legacy == null && moveCount("total_files") > 0L) moveFinished()
                    if (legacy != null && oldVaultKey != null) {
                        legacyMissing = fetchMissingFiles(ctx, legacy.second, onBytes) { cid, i, n, set ->
                            unpack(oldVaultKey, r.blob(account, cid), "stellar-sync-file|v1|$set|$i|$n")
                        }
                    }
                    fetchMissingFiles(ctx, merged, onBytes) { cid, i, n, set -> unpack(key, r.spaceBlob(space, account, cid), "stellar-sync-file|v1|$set|$i|$n") }
                    val packed = withFiles(ctx, key, sectionsOf(merged), known,
                        onBytes = onBytes, onFile = { if (moving) moveFile() })
                    val final = packed.bundle
                    val next = when {
                        packed.slowed -> Pass.RETRY
                        packed.pending > 0 -> Pass.MORE
                        else -> Pass.DONE
                    }
                    val unchanged = remoteBundle != null && final == remoteBundle
                    if (unchanged && legacy == null) {
                        prefs?.edit()?.putString(k("base"), final.toString())?.putString(k("cid"), rec!!.cid)?.commit()
                        markSynced()
                        return@withLock next
                    }
                    if (!WriteBudget.take(2)) {
                        lastError = "Waiting to stay within your PDS's limits"
                        // (Not a failure: the move carries on once there's
                        // room, and says it's waiting meanwhile.)
                        if (moving) moveWaiting = true
                        return@withLock Pass.RETRY
                    }
                    // (No compare-and-swap in a space: check nobody wrote
                    // since this sync read it.)
                    val now = r.spaceGet(space, account, COLLECTION, RKEY)
                    if (now?.cid != rec?.cid) { if (attempt == 2) throw SwapFailed(); return@repeat }
                    var bundleNow = final
                    var nextNow = next
                    while (true) {
                        val (cid, set) = writeSpace(account, key, rec?.value, bundleNow)
                        prefs?.edit()?.putString(k("base"), bundleNow.toString())?.putString(k("cid"), cid)?.putString(k("set"), set)?.commit()
                        lastPush = currentTimeMillis()
                        markSynced()
                        // During the move the next batch goes up straight
                        // from here: no pulling, merging and re-reading the
                        // old copy between batches (most of a move's time
                        // went there), and no reading back a just-written
                        // record that might still show the one before it.
                        if (!moving || nextNow != Pass.MORE) break
                        val more = withFiles(ctx, key, sectionsOf(merged), bundleNow["files"] as? JsonObject,
                            onBytes = onBytes, onFile = { moveFile() })
                        nextNow = when {
                            more.slowed -> Pass.RETRY
                            more.pending > 0 -> Pass.MORE
                            else -> Pass.DONE
                        }
                        // (Nothing new went up: whatever's left waits for a later sync.)
                        if (more.bundle == bundleNow) { if (nextNow == Pass.MORE) nextNow = Pass.DONE; break }
                        bundleNow = more.bundle
                        if (!WriteBudget.take(2)) { moveWaiting = true; return@withLock Pass.RETRY }
                    }
                    StatusHistory.retirePublic(account)
                    if (legacy != null && nextNow == Pass.DONE) {
                        // Every file is in the space now (or stays only here
                        // because it's too big): the old copy can go. Not
                        // before: until then it's the one other copy.
                        val stuck = failedFiles.size + legacyMissing
                        if (stuck > 0) {
                            if (moving) {
                                legacyMoveError = "Some files couldn't be moved yet. Your old private data is safe where it was, and Stellar will try again next time it opens."
                                legacyMove = Move.FAILED
                                legacyMoveFailed = true
                            }
                        } else {
                            retireLegacy(account, legacy.first)
                            legacyMoveError = null
                            if (!legacyMoveTold) { legacyMove = Move.MOVED; legacyMoveTold = true }
                            moveFinished()
                        }
                    } else if (moving && nextNow == Pass.RETRY) moveWaiting = true
                    return@withLock nextNow
                }
                Pass.DONE
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastError = e.message
                // Slowed down or offline: the old data stays where it is and
                // the move carries on by itself a little later (its popup
                // says it's waiting). Only something that won't fix itself
                // is told.
                val passing = isPassing(e)
                if (legacyMove == Move.MOVING) {
                    if (passing) moveWaiting = true
                    else { legacyMoveError = "Your old private data is safe where it was. Stellar will try again later."; legacyMove = Move.FAILED; legacyMoveFailed = true }
                }
                if (passing) Pass.RETRY else Pass.DONE
            } finally {
                syncing = false
            }
        }
    }

    // ── Encryption on / off ────────────────────────────────────────────

    /** A new Secret Key to show before sealing (not used until [seal]). */
    fun newSecret(): String = formatSecret(secureRandomBytes(20))

    /**
     * Seals ([secretText] non-null) or unseals (null) everything in the
     * space: the latest data from every device is merged in first, every
     * file is brought to this device, then all of it is written again in
     * the new form, replacing the old. [progress] moves along meanwhile.
     * Null when done.
     */
    suspend fun setEncryption(secretText: String?): String? {
        val account = did
        val r = remote ?: return "Not signed in"
        val ctx = context ?: return "Not ready"
        if (state != State.READY) return "Your private data isn't ready yet"
        val newSecret = secretText?.let { parseSecret(it) ?: return "That isn't a key" }
        progress = 0f
        return lock.withLock {
            syncing = true
            try {
                val space = spaceOf(account)
                val oldKey = dek
                val rec = r.spaceGet(space, account, COLLECTION, RKEY)
                val base = prefs?.getString(k("base"), null)?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
                val remoteBundle = rec?.let { readSpace(account, oldKey, it) }
                progress = 0.1f
                val local = Sections.collect(ctx, account)
                val merged = merge(base, local, remoteBundle)
                val changedHere = sectionsOf(merged).filter { (name, v) -> local[name] != v }
                if (changedHere.isNotEmpty()) withContext(Dispatchers.Main) { if (did == account) Sections.apply(ctx, account, changedHere) }
                fetchMissingFiles(ctx, merged) { cid, i, n, set -> unpack(oldKey, r.spaceBlob(space, account, cid), "stellar-sync-file|v1|$set|$i|$n") }
                progress = 0.3f
                if (did != account) return@withLock null
                val key = if (newSecret != null) secureRandomBytes(32) else null
                // (known = null: every file is uploaded again in the new form.)
                val bundle = withFiles(ctx, key, sectionsOf(merged), null, batchBytes = Long.MAX_VALUE, onProgress = { done, total ->
                    progress = 0.3f + 0.6f * (if (total == 0) 1f else done.toFloat() / total)
                }).bundle
                if (!WriteBudget.take(2)) return@withLock "Try again in a little while"
                val (cid, set) = writeSpace(account, key, null, bundle, kek = newSecret?.let { kek(it, account) })
                prefs?.edit()?.apply {
                    if (newSecret != null) putString(k("space_secret"), formatSecret(newSecret)) else remove(k("space_secret"))
                    putString(k("base"), bundle.toString()); putString(k("cid"), cid); putString(k("set"), set)
                }?.commit()
                oldKey?.fill(0)
                dek = key
                encrypted = key != null
                lastPush = currentTimeMillis()
                markSynced()
                progress = 1f
                null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastError = e.message
                e.message ?: "Couldn't reach your PDS"
            } finally {
                syncing = false
            }
        }
    }

    // ── The space record ───────────────────────────────────────────────

    private fun b64(b: ByteArray) = Base64.Default.encode(b)
    private fun unb64(s: String?): ByteArray? = s?.let { runCatching { Base64.Default.decode(it) }.getOrNull() }

    private fun unwrap(record: JsonObject, secret: ByteArray, account: String): ByteArray? {
        if (secret.size != 20) return null
        val keyObj = record["key"] as? JsonObject ?: return null
        val nonce = unb64(keyObj["nonce"]?.jsonPrimitive?.contentOrNull) ?: return null
        val wrapped = unb64(keyObj["wrapped"]?.jsonPrimitive?.contentOrNull) ?: return null
        if (nonce.size != XChaCha20Poly1305.NONCE_BYTES) return null
        return try {
            XChaCha20Poly1305.open(kek(secret, account), nonce, wrapped, "stellar-sync-key|v1|$account".encodeToByteArray())
                .takeIf { it.size == 32 }
        } catch (_: VaultDecryptException) {
            null
        }
    }

    /** Writes [bundle] into the space. Sealed when [key] is set: with
     *  [kek] a new data key is sealed into the record, otherwise the old
     *  record's ([keep]) sealed key stays as it is. The new record's CID
     *  and its "set" (random for every write, so a later read can tell
     *  it's still this device's own write, whatever CID the PDS reports). */
    private suspend fun writeSpace(account: String, key: ByteArray?, keep: JsonObject?, bundle: JsonObject, kek: ByteArray? = null): Pair<String, String> {
        val r = remote ?: error("Not signed in")
        val set = b64(secureRandomBytes(12))
        val chunks = packPieces(bundle.toString().encodeToByteArray(), key) { i, n -> "stellar-sync-data|v1|$account|$set|$i|$n" }
            .map { r.upload(it) }
        val record = linkedMapOf<String, Any>(
            "\$type" to COLLECTION,
            "v" to VERSION,
            "mode" to if (key != null) "sealed" else "plain",
            "set" to set,
            "chunks" to chunks,
            "files" to fileBlobs(bundle),
            "updatedAt" to nowIsoString()
        )
        if (key != null) {
            record["key"] = if (kek != null) {
                val n = secureRandomBytes(XChaCha20Poly1305.NONCE_BYTES)
                mapOf("nonce" to b64(n), "wrapped" to b64(XChaCha20Poly1305.seal(kek, n, key, "stellar-sync-key|v1|$account".encodeToByteArray())))
            } else {
                val o = keep?.get("key") as? JsonObject ?: error("The private data has no key")
                mapOf("nonce" to (o["nonce"]?.jsonPrimitive?.content ?: ""), "wrapped" to (o["wrapped"]?.jsonPrimitive?.content ?: ""))
            }
        }
        return r.spacePut(spaceOf(account), account, COLLECTION, RKEY, record) to set
    }

    private suspend fun readSpace(account: String, key: ByteArray?, rec: Rec): JsonObject {
        val r = remote ?: error("Not signed in")
        val set = rec.value["set"]?.jsonPrimitive?.contentOrNull ?: error("Your private data is incomplete")
        val cids = blobCids(rec.value)
        var out = ByteArray(0)
        cids.forEachIndexed { i, cid -> out += unpack(key, r.spaceBlob(spaceOf(account), account, cid), "stellar-sync-data|v1|$account|$set|$i|${cids.size}") }
        return Json.parseToJsonElement(out.decodeToString()) as? JsonObject ?: error("Your private data is unreadable")
    }

    private fun packPieces(plain: ByteArray, key: ByteArray?, aad: (Int, Int) -> String): List<ByteArray> {
        val n = maxOf(1, (plain.size + CHUNK - 1) / CHUNK)
        return (0 until n).map { i ->
            val part = plain.copyOfRange(i * CHUNK, minOf(plain.size, (i + 1) * CHUNK))
            pack(key, part, aad(i, n))
        }
    }

    /** One piece as stored: sealed with [key], or as it is when the space is plain. */
    private fun pack(key: ByteArray?, part: ByteArray, aad: String): ByteArray {
        if (key == null) return part
        val nonce = secureRandomBytes(XChaCha20Poly1305.NONCE_BYTES)
        return nonce + XChaCha20Poly1305.seal(key, nonce, part, aad.encodeToByteArray())
    }

    private fun unpack(key: ByteArray?, piece: ByteArray, aad: String): ByteArray {
        if (key == null) return piece
        if (piece.size < XChaCha20Poly1305.NONCE_BYTES + XChaCha20Poly1305.TAG_BYTES) throw VaultDecryptException()
        return XChaCha20Poly1305.open(
            key, piece.copyOfRange(0, XChaCha20Poly1305.NONCE_BYTES),
            piece.copyOfRange(XChaCha20Poly1305.NONCE_BYTES, piece.size), aad.encodeToByteArray()
        )
    }

    private fun blobCids(record: JsonObject): List<String> =
        (record["chunks"] as? JsonArray).orEmpty().map { c ->
            ((c as? JsonObject)?.get("ref") as? JsonObject)?.get("\$link")?.jsonPrimitive?.contentOrNull ?: error("A piece is missing")
        }

    // ── The old public vault ───────────────────────────────────────────

    /** The old vault's (record CID, bundle) when it's still there and this
     *  device has its key; null otherwise ([legacyWaiting] says which). */
    private suspend fun legacyBundle(account: String): Pair<String, JsonObject>? {
        val r = remote ?: return null
        val rec = runCatching { r.get(account, COLLECTION, RKEY) }.getOrNull()
        if (rec == null) { legacyWaiting = false; return null }
        val secret = legacySecret()
        val key = secret?.let { unwrap(rec.value, it, account) }
        if (key == null) { legacyWaiting = true; return null }
        legacyKey = key
        // (A big move takes many syncs: the same old copy is read once.)
        legacyCache?.let { if (it.first == rec.cid) return it }
        val set = rec.value["set"]?.jsonPrimitive?.contentOrNull ?: return null
        val cids = blobCids(rec.value)
        var out = ByteArray(0)
        cids.forEachIndexed { i, cid -> out += unpack(key, r.blob(account, cid), "stellar-sync-data|v1|$account|$set|$i|${cids.size}") }
        val bundle = Json.parseToJsonElement(out.decodeToString()) as? JsonObject ?: return null
        return (rec.cid to bundle).also { legacyCache = it }
    }

    private var legacyKey: ByteArray? = null
    private var legacyCache: Pair<String, JsonObject>? = null

    /** Everything the old vault had is in the space now: the public record
     *  goes (its pieces with it), and so does its key on this device. */
    private suspend fun retireLegacy(account: String, cid: String) {
        val r = remote ?: return
        // (Only the copy that was merged: a newer one waits for the next sync.)
        val now = runCatching { r.get(account, COLLECTION, RKEY) }.getOrNull() ?: return
        if (now.cid != cid) return
        if (!WriteBudget.take(1)) return
        runCatching { r.delete(account, COLLECTION, RKEY) }.onSuccess {
            prefs?.edit()?.remove(k("secret"))?.commit()
            legacyKey = null
            legacyCache = null
            legacyWaiting = false
        }
    }

    /** Data and Privacy → the old synced data's key, typed: it's brought in
     *  on the next sync. Null when the key opens it. */
    suspend fun importLegacy(typed: String): String? {
        val account = did
        val secret = parseSecret(typed) ?: return "A key is 32 letters and numbers"
        val rec = try { remote?.get(account, COLLECTION, RKEY) } catch (e: Exception) { return e.message ?: "Couldn't reach your PDS" }
            ?: run { legacyWaiting = false; return null }
        unwrap(rec.value, secret, account) ?: return "That key doesn't match your old synced data"
        prefs?.edit()?.putString(k("secret"), formatSecret(secret))?.commit()
        syncNow()
        return null
    }

    // ── Files ──────────────────────────────────────────────────────────

    private val TOKEN = Regex("stellar-sync://(private|media)/[^\\s)\"'<>\\]]+")

    private fun localUri(ctx: PlatformContext, token: String): String? = when {
        token.startsWith(Sections.PRIVATE_TOKEN + "/") -> PrivateFiles.rootUri(ctx) + token.removePrefix(Sections.PRIVATE_TOKEN)
        token.startsWith(Sections.MEDIA_TOKEN + "/") -> PrivateFiles.mediaRootUri(ctx) + token.removePrefix(Sections.MEDIA_TOKEN)
        else -> null
    }

    private fun referencedFiles(sections: JsonObject): Set<String> {
        val out = linkedSetOf<String>()
        fun walk(e: JsonElement) {
            when (e) {
                is JsonObject -> e.values.forEach { walk(it) }
                is JsonArray -> e.forEach { walk(it) }
                is JsonPrimitive -> if (e.isString && e.content.contains("stellar-sync://")) TOKEN.findAll(e.content).forEach { out += it.value }
                else -> {}
            }
        }
        walk(sections)
        return out
    }

    /** A file's blobs, from its bundle entry {"set", "blobs": [{"c": cid, "z": size}]}. */
    private fun entryBlobs(entry: JsonElement?): List<Pair<String, Long>> =
        ((entry as? JsonObject)?.get("blobs") as? JsonArray).orEmpty().mapNotNull { b ->
            val o = b as? JsonObject ?: return@mapNotNull null
            val cid = o["c"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            cid to (o["z"]?.jsonPrimitive?.longOrNull ?: 0L)
        }

    /** Every file blob the bundle uses, as the record lists them. Each
     *  with the type the PDS gave it on upload ("m"): it checks that a
     *  record names the same type, and an unsealed picture is stored as
     *  image/jpeg, not application/octet-stream (naming it wrong made the
     *  whole write fail, so the move from the old vault never finished). */
    private fun fileBlobs(bundle: JsonObject): List<Map<String, Any>> =
        (bundle["files"] as? JsonObject).orEmpty().values.flatMap { entry ->
            ((entry as? JsonObject)?.get("blobs") as? JsonArray).orEmpty().mapNotNull { b ->
                val o = b as? JsonObject ?: return@mapNotNull null
                val cid = o["c"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                mapOf(
                    "\$type" to "blob", "ref" to mapOf("\$link" to cid),
                    "mimeType" to (o["m"]?.jsonPrimitive?.contentOrNull ?: "application/octet-stream"),
                    "size" to (o["z"]?.jsonPrimitive?.longOrNull ?: 0L)
                )
            }
        }

    /** The entries of [known] that [refs] still use (what the space
     *  already holds), in order. */
    private fun keptFiles(refs: Set<String>, known: JsonObject?): LinkedHashMap<String, JsonElement> {
        val files = linkedMapOf<String, JsonElement>()
        known?.forEach { (token, entry) -> if (token in refs && entryBlobs(entry).isNotEmpty()) files[token] = entry }
        return files
    }

    /** Which of [refs] go up, with their sizes: not in the space yet
     *  ([kept]), on this device ([hints]: the size of one still coming
     *  down), not too big, not failed this run, and with room left in the
     *  record. The same list decides what's uploaded and what the move
     *  counts, so its bar can't promise what never comes. */
    private fun uploadPlan(
        ctx: PlatformContext, refs: Set<String>, kept: Map<String, JsonElement>, hints: Map<String, Long> = emptyMap()
    ): LinkedHashMap<String, Long> {
        var blobCount = kept.values.sumOf { entryBlobs(it).size }
        val out = linkedMapOf<String, Long>()
        for (token in refs) {
            if (token in kept || token in failedFiles) continue
            val uri = localUri(ctx, token) ?: continue
            val size = PrivateFiles.ownSize(ctx, uri).takeIf { it > 0L } ?: hints[token] ?: continue
            if (size <= 0L || size > MAX_FILE) continue
            val n = ((size + CHUNK - 1) / CHUNK).toInt()
            if (blobCount + n > MAX_RECORD_BLOBS) continue
            blobCount += n
            out[token] = size
        }
        return out
    }

    /** A bundle with its files: how many could still go up ([pending]),
     *  how many failed, and whether the PDS asked to slow down. */
    private class Packed(val bundle: JsonObject, val pending: Int, val failed: Int, val slowed: Boolean)

    /** The bundle for [sections]: files they point at that the space
     *  doesn't hold yet are uploaded, about [batchBytes] at a time (the
     *  rest go on the next sync), and ones nothing points at anymore
     *  leave the list. [onBytes] hears each piece sent, [onFile] each
     *  file finished. */
    private suspend fun withFiles(
        ctx: PlatformContext, key: ByteArray?, sections: JsonObject, known: JsonObject?,
        batchBytes: Long = BATCH_BYTES, onProgress: (Int, Int) -> Unit = { _, _ -> },
        onBytes: (Long) -> Unit = {}, onFile: () -> Unit = {}
    ): Packed {
        val r = remote ?: error("Not signed in")
        val refs = referencedFiles(sections)
        val files = keptFiles(refs, known)
        val plan = uploadPlan(ctx, refs, files)
        // This step's files: about [batchBytes] of them (at least one).
        val batch = mutableListOf<Pair<String, Long>>()
        var planned = 0L
        for ((token, size) in plan) {
            if (planned > 0L && planned + size > batchBytes) break
            batch += token to size
            planned += size
        }
        // A few files go up at once: most are small pictures, where the
        // wait for each answer, not the bytes, is what took the time.
        val guard = Mutex()
        val gate = Semaphore(PARALLEL)
        var done = 0
        var failed = 0
        var slowed = false
        onProgress(0, batch.size)
        coroutineScope {
            for ((token, size) in batch) launch {
                gate.withPermit {
                    if (guard.withLock { slowed }) return@withPermit
                    var passing = false
                    val entry = try {
                        uploadFile(ctx, r, key, token, size) { n -> guard.withLock { onBytes(n) } }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        // Slowed down or a passing hiccup: what's up so far
                        // is kept and the rest goes on a later sync.
                        // Anything else is this one file's trouble: it
                        // waits for the next run, and the others carry on.
                        passing = isPassing(e)
                        null
                    }
                    guard.withLock {
                        when {
                            entry != null -> { files[token] = entry; done++; onFile(); onProgress(done, batch.size) }
                            passing -> slowed = true
                            else -> { failedFiles += token; failed++ }
                        }
                    }
                }
            }
        }
        onProgress(batch.size, batch.size)
        return Packed(
            buildJsonObject {
                put("v", VERSION)
                put("s", sections)
                put("files", JsonObject(files))
            },
            pending = uploadPlan(ctx, refs, files).size, failed = failed, slowed = slowed
        )
    }

    /** Uploads one file, piece by piece: its bundle entry, or null when
     *  it can't be read whole. */
    private suspend fun uploadFile(
        ctx: PlatformContext, r: Remote, key: ByteArray?, token: String, size: Long, onBytes: suspend (Long) -> Unit
    ): JsonObject? {
        val uri = localUri(ctx, token) ?: return null
        val n = ((size + CHUNK - 1) / CHUNK).toInt()
        val set = b64(secureRandomBytes(12))
        val blobs = mutableListOf<JsonElement>()
        for (i in 0 until n) {
            val part = PrivateFiles.readRange(ctx, uri, i.toLong() * CHUNK, CHUNK)
            if (part == null || (part.size != CHUNK && i < n - 1)) return null
            val up = r.upload(pack(key, part, "stellar-sync-file|v1|$set|$i|$n"))
            val cid = (up["ref"] as? Map<*, *>)?.get("\$link") as? String ?: return null
            blobs += buildJsonObject {
                put("c", cid); put("z", (up["size"] as? Number)?.toLong() ?: 0L)
                (up["mimeType"] as? String)?.let { put("m", it) }
            }
            onBytes(part.size.toLong())
        }
        return buildJsonObject { put("set", set); put("blobs", JsonArray(blobs)) }
    }

    /** Files being brought down right now (one per line): one still listed
     *  at the next start was cut short when the app closed, and is fetched
     *  again. */
    private fun partialDownloads(): Set<String> =
        prefs?.getString(k("downloading"), null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    private fun setPartialDownloads(tokens: Set<String>) {
        prefs?.edit()?.apply { if (tokens.isEmpty()) remove(k("downloading")) else putString(k("downloading"), tokens.joinToString("\n")) }?.commit()
    }

    /** The files [bundle] lists that this device doesn't have, with the
     *  bytes to bring down (stored pieces, [overhead] each beyond the plain
     *  bytes when sealed: what was saved before counts). */
    private fun missingFiles(ctx: PlatformContext, bundle: JsonObject?, overhead: Int): Map<String, Long> {
        val files = bundle?.get("files") as? JsonObject ?: return emptyMap()
        val partial = partialDownloads()
        return files.mapNotNull { (token, entry) ->
            val uri = localUri(ctx, token) ?: return@mapNotNull null
            if (token !in partial && PrivateFiles.ownSize(ctx, uri) >= 0L) return@mapNotNull null
            val blobs = entryBlobs(entry).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            token to blobs.sumOf { (it.second - overhead).coerceAtLeast(0L) }
        }.toMap()
    }

    /** Brings to this device the files [bundle] lists that it doesn't
     *  have, a few at once; [read] gives one piece's plain bytes,
     *  [onBytes] hears each. How many couldn't be brought. */
    private suspend fun fetchMissingFiles(
        ctx: PlatformContext, bundle: JsonObject, onBytes: (Long) -> Unit = {},
        read: suspend (cid: String, i: Int, n: Int, set: String) -> ByteArray
    ): Int {
        val files = bundle["files"] as? JsonObject ?: return 0
        val partial = partialDownloads().toMutableSet()
        val todo = files.mapNotNull { (token, entry) ->
            val uri = localUri(ctx, token) ?: return@mapNotNull null
            if (token !in partial && PrivateFiles.ownSize(ctx, uri) >= 0L) return@mapNotNull null
            val set = ((entry as? JsonObject)?.get("set") as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val blobs = entryBlobs(entry).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Triple(token, uri, set to blobs)
        }
        if (todo.isEmpty()) return 0
        val guard = Mutex()
        val gate = Semaphore(PARALLEL)
        var missing = 0
        coroutineScope {
            for ((token, uri, sb) in todo) launch {
                val (set, blobs) = sb
                gate.withPermit {
                    guard.withLock { partial += token; setPartialDownloads(partial) }
                    var ok = true
                    try {
                        blobs.forEachIndexed { i, (cid, _) ->
                            val part = read(cid, i, blobs.size, set)
                            if (!PrivateFiles.appendBytes(ctx, uri, part, restart = i == 0)) ok = false
                            guard.withLock { onBytes(part.size.toLong()) }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        ok = false
                    }
                    if (!ok) runCatching { PrivateFiles.delete(ctx, uri) }
                    guard.withLock {
                        if (!ok) missing++
                        partial -= token; setPartialDownloads(partial)
                    }
                }
            }
        }
        return missing
    }

    // ── Merging ────────────────────────────────────────────────────────

    private fun sectionsOf(bundle: JsonObject?): JsonObject = bundle?.get("s") as? JsonObject ?: JsonObject(emptyMap())

    /** [extra]'s sections joined into [local] (no common base: each
     *  section is united, [local] winning where both have a value). */
    private fun mergeInto(local: JsonObject, extra: JsonObject): JsonObject {
        val out = linkedMapOf<String, JsonElement>()
        for (name in LinkedHashSet(local.keys + extra.keys)) {
            if (name in Sections.RETIRED) continue
            JsonMerge.merge3(null, local[name], extra[name], localWins = true)?.let { out[name] = it }
        }
        return JsonObject(out)
    }

    /** One of [Sections.LASTING]: what only one side has is kept, whatever
     *  was there before. */
    internal fun mergeLasting(base: JsonElement?, local: JsonElement?, remote: JsonElement?, localWins: Boolean): JsonObject {
        val b = (base as? JsonObject).orEmpty()
        val l = (local as? JsonObject).orEmpty()
        val r = (remote as? JsonObject).orEmpty()
        val out = linkedMapOf<String, JsonElement>()
        for (key in LinkedHashSet(l.keys + r.keys)) {
            val here = l[key]; val there = r[key]
            (if (here == null || there == null) here ?: there else JsonMerge.merge3(b[key], here, there, localWins))?.let { out[key] = it }
        }
        return JsonObject(out)
    }

    /** Three-way merge of whole bundles (sections and the file list). */
    private fun merge(base: JsonObject?, local: JsonObject, remoteBundle: JsonObject?): JsonObject {
        if (remoteBundle == null) return buildJsonObject { put("v", VERSION); put("s", local); put("files", base?.get("files") ?: JsonObject(emptyMap())) }
        val b = sectionsOf(base)
        val r = sectionsOf(remoteBundle)
        val names = LinkedHashSet(r.keys + local.keys)
        val s = linkedMapOf<String, JsonElement>()
        for (name in names) {
            if (name in Sections.RETIRED) continue
            if (name in Sections.LASTING) { s[name] = mergeLasting(b[name], local[name], r[name], localWins = base != null); continue }
            // The same thing changed here and elsewhere: this device's change
            // is the newer one (it's pushed within seconds), except on a
            // device joining for the first time, whose values are just its
            // defaults.
            JsonMerge.merge3(b[name], local[name], r[name], localWins = base != null)?.let { s[name] = it }
        }
        val files = remoteBundle["files"] ?: base?.get("files") ?: JsonObject(emptyMap())
        return buildJsonObject { put("v", VERSION); put("s", JsonObject(s)); put("files", files) }
    }

    // ── The write budget ───────────────────────────────────────────────

    /**
     * Counts this feature's PDS writes (create 3 points, update 2, delete
     * 1 — Bluesky's own accounting) over the last hour and day, and says no
     * well before the PDS would: 1,500 points an hour and 10,000 a day,
     * against limits of 5,000 and 35,000, so the rest of the app (posting,
     * liking, following) is never squeezed.
     */
    internal object WriteBudget {
        private const val HOUR_CAP = 1_500
        private const val DAY_CAP = 10_000
        private var prefs: SharedPreferences? = null
        private val log = ArrayDeque<Pair<Long, Int>>()

        fun init(p: SharedPreferences) {
            prefs = p
            p.getString("budget", null)?.split(',')?.forEach { e ->
                val (t, c) = e.split(':').takeIf { it.size == 2 } ?: return@forEach
                val time = t.toLongOrNull() ?: return@forEach
                log.addLast(time to (c.toIntOrNull() ?: 0))
            }
        }

        fun take(points: Int): Boolean = com.mediaviewer.platform.synchronizedCompat(this) {
            val now = currentTimeMillis()
            while (log.isNotEmpty() && now - log.first().first > 86_400_000L) log.removeFirst()
            val day = log.sumOf { it.second }
            val hour = log.filter { now - it.first < 3_600_000L }.sumOf { it.second }
            if (hour + points > HOUR_CAP || day + points > DAY_CAP) return@synchronizedCompat false
            log.addLast(now to points)
            prefs?.edit()?.putString("budget", log.joinToString(",") { "${it.first}:${it.second}" })?.apply()
            true
        }
    }
}
