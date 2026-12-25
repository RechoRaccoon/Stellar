package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.i18n.tr
import com.mediaviewer.json.StellarJson
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.sharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Sends an exported AI tag dataset through the same private Space and
 * `POST /mod/aiTags` path as the on-device tagger, so the AppView cannot
 * tell the two apart except by the tagger name on the Space record.
 *
 * Checkpoints are kept by dataset fingerprint, so a pause, a closed app,
 * and picking the same file again continue at the next unfinished batch.
 */
object AiTagDatasetImport {
    /** The AppView's side of one batch, with the HTTP code kept for pacing. */
    class CallFailed(val code: Int, val retryAfterMs: Long?, message: String) : Exception(message)

    interface Remote {
        val did: String
        suspend fun putPrivately(space: String, rkey: String, record: Map<String, Any>)
        suspend fun count(key: String, posts: List<Map<String, Any>>)
        fun read(uri: PlatformUri): String?
    }

    enum class Phase { Idle, Reading, Ready, Running, Paused, Done }

    data class Ui(
        val phase: Phase = Phase.Idle,
        val name: String = "",
        val fingerprint: String = "",
        val valid: Int = 0,
        val skipped: Int = 0,
        val tags: Int = 0,
        val batches: Int = 0,
        val batchesDone: Int = 0,
        val postsDone: Int = 0,
        val status: String = "",
        val error: String = ""
    )

    @Serializable
    private data class Checkpoint(
        val fingerprint: String,
        val name: String,
        val nextBatch: Int,
        val postsDone: Int,
        val batchesTotal: Int,
        val postsTotal: Int
    )

    var remote: Remote? = null
    var ui by mutableStateOf(Ui())
        private set

    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var job: Job? = null
    private var preview: AiTagDataset.Preview? = null
    private var pauseWanted = false

    fun init(context: PlatformContext) { if (prefs == null) prefs = context.sharedPreferences("ai_tag_import") }

    /** Owner, admin, or a trusted tagger whose `/mod/me` still lets them link. */
    fun allowed(): Boolean {
        val role = Moderation.role
        return role == "owner" || role == "admin" || (role == "trusted" && Moderation.links)
    }

    fun pick(uri: PlatformUri) {
        if (!allowed()) return
        if (ui.phase == Phase.Running || ui.phase == Phase.Reading) return
        pauseWanted = false
        ui = Ui(phase = Phase.Reading, status = tr("Reading dataset…"))
        scope.launch {
            try {
                val text = remote?.read(uri) ?: error(tr("Couldn't read the chosen file"))
                val parsed = AiTagDataset.parse(text)
                preview = parsed
                val ckpt = checkpoint(parsed.fingerprint)
                val done = ckpt?.nextBatch ?: 0
                val postsDone = ckpt?.postsDone ?: 0
                withContext(Dispatchers.Main) {
                    ui = Ui(
                        phase = if (done > 0 && done < parsed.batches.size) Phase.Paused else Phase.Ready,
                        name = parsed.name,
                        fingerprint = parsed.fingerprint,
                        valid = parsed.posts.size,
                        skipped = parsed.skipped,
                        tags = parsed.tags,
                        batches = parsed.batches.size,
                        batchesDone = done.coerceAtMost(parsed.batches.size),
                        postsDone = postsDone.coerceAtMost(parsed.posts.size),
                        status = if (done > 0 && done < parsed.batches.size) tr("Checkpoint found") else tr("Ready")
                    )
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                preview = null
                withContext(Dispatchers.Main) {
                    ui = Ui(phase = Phase.Idle, error = e.message ?: tr("Couldn't read the chosen file"), status = tr("Couldn't read the chosen file"))
                }
            }
        }
    }

    fun start() {
        if (!allowed()) return
        val parsed = preview ?: return
        if (ui.phase == Phase.Running || ui.phase == Phase.Reading) return
        if (parsed.batches.isEmpty()) {
            ui = ui.copy(phase = Phase.Done, status = tr("Nothing to upload"))
            return
        }
        pauseWanted = false
        val from = checkpoint(parsed.fingerprint)?.nextBatch ?: 0
        run(parsed, from.coerceIn(0, parsed.batches.size))
    }

    fun pause() {
        if (ui.phase != Phase.Running) return
        pauseWanted = true
        ui = ui.copy(status = tr("Pausing…"))
    }

    fun resume() {
        if (!allowed()) return
        val parsed = preview ?: return
        if (ui.phase != Phase.Paused && ui.phase != Phase.Ready) return
        pauseWanted = false
        val from = checkpoint(parsed.fingerprint)?.nextBatch ?: ui.batchesDone
        run(parsed, from.coerceIn(0, parsed.batches.size))
    }

    fun resetCheckpoint() {
        val fp = preview?.fingerprint ?: ui.fingerprint
        if (fp.isBlank() || ui.phase == Phase.Running) return
        prefs?.edit()?.remove(ckptKey(fp))?.apply()
        val parsed = preview
        ui = if (parsed == null) Ui() else Ui(
            phase = Phase.Ready,
            name = parsed.name,
            fingerprint = parsed.fingerprint,
            valid = parsed.posts.size,
            skipped = parsed.skipped,
            tags = parsed.tags,
            batches = parsed.batches.size,
            status = tr("Ready")
        )
    }

    private fun run(parsed: AiTagDataset.Preview, from: Int) {
        job?.cancel()
        ui = ui.copy(phase = Phase.Running, error = "", status = tr("Uploading…"), batchesDone = from, postsDone = parsed.batches.take(from).sumOf { it.size })
        job = scope.launch {
            var batch = from
            var postsDone = parsed.batches.take(from).sumOf { it.size }
            try {
                while (batch < parsed.batches.size) {
                    if (pauseWanted) { pauseAt(parsed, batch, postsDone, tr("Paused")); return@launch }
                    val r = remote ?: error(tr("Not signed in"))
                    if (r.did.isBlank()) error(tr("Not signed in"))
                    if (TagCloud.noSpace) error(tr("AI tags need a private space. Sign in again."))
                    if (Moderation.stops(ModLimit.TAGGING) || Moderation.tagsInMs > 0) error(tr("Your account can't tag right now"))
                    if (!PrivateSync.WriteBudget.take(1)) {
                        pauseAt(parsed, batch, postsDone, tr("Too many writes this hour"))
                        return@launch
                    }
                    val some = parsed.batches[batch]
                    val key = AiTagDataset.batchKey(parsed.fingerprint, batch)
                    val posts = some.map { mapOf("uri" to it.uri, "tags" to it.tags) }
                    var attempt = 0
                    while (true) {
                        if (pauseWanted) { pauseAt(parsed, batch, postsDone, tr("Paused")); return@launch }
                        try {
                            setStatus(tr("Uploading…"))
                            r.putPrivately(spaceOf(r.did), key, mapOf(
                                "\$type" to TagCloud.AI,
                                "tagger" to AiTagDataset.TAGGER,
                                "posts" to posts,
                                "createdAt" to com.mediaviewer.platform.nowIsoString()
                            ))
                            r.count(key, posts)
                            break
                        } catch (e: CancellationException) { throw e } catch (e: Exception) {
                            val failed = e as? CallFailed ?: callFrom(e)
                            when {
                                failed != null && failed.code == 429 -> {
                                    val wait = failed.retryAfterMs ?: (2_000L shl attempt.coerceAtMost(5))
                                    setStatus(tr("Waiting to retry…") + " ${wait / 1000}s")
                                    var left = wait.coerceIn(1_000L, 120_000L)
                                    while (left > 0 && !pauseWanted) { delay(minOf(250L, left)); left -= 250L }
                                    attempt++
                                }
                                failed != null && (failed.code == 503 || failed.code == 0) -> {
                                    pauseAt(parsed, batch, postsDone, failed.message ?: tr("Paused"))
                                    return@launch
                                }
                                isNetwork(e) -> {
                                    pauseAt(parsed, batch, postsDone, tr("Network lost"))
                                    return@launch
                                }
                                else -> throw e
                            }
                        }
                    }
                    batch++
                    postsDone += some.size
                    keep(Checkpoint(parsed.fingerprint, parsed.name, batch, postsDone, parsed.batches.size, parsed.posts.size))
                    withContext(Dispatchers.Main) {
                        ui = ui.copy(batchesDone = batch, postsDone = postsDone, status = tr("Uploading…"))
                    }
                    // (A breath between batches, so a long import stays gentle on the PDS.)
                    delay(1_200)
                }
                prefs?.edit()?.remove(ckptKey(parsed.fingerprint))?.apply()
                withContext(Dispatchers.Main) {
                    ui = ui.copy(phase = Phase.Done, batchesDone = parsed.batches.size, postsDone = parsed.posts.size, status = tr("Done"))
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                keep(Checkpoint(parsed.fingerprint, parsed.name, batch, postsDone, parsed.batches.size, parsed.posts.size))
                withContext(Dispatchers.Main) {
                    ui = ui.copy(phase = Phase.Paused, batchesDone = batch, postsDone = postsDone, error = e.message.orEmpty(), status = e.message ?: tr("Paused"))
                }
            }
        }
    }

    private suspend fun pauseAt(parsed: AiTagDataset.Preview, batch: Int, postsDone: Int, status: String) {
        keep(Checkpoint(parsed.fingerprint, parsed.name, batch, postsDone, parsed.batches.size, parsed.posts.size))
        withContext(Dispatchers.Main) {
            ui = ui.copy(phase = Phase.Paused, batchesDone = batch, postsDone = postsDone, status = status)
        }
    }

    private suspend fun setStatus(status: String) = withContext(Dispatchers.Main) { ui = ui.copy(status = status) }

    private fun checkpoint(fingerprint: String): Checkpoint? =
        runCatching { prefs?.getString(ckptKey(fingerprint), null)?.let { StellarJson.default.decodeFromString(Checkpoint.serializer(), it) } }.getOrNull()

    private fun keep(c: Checkpoint) {
        prefs?.edit()?.putString(ckptKey(c.fingerprint), StellarJson.default.encodeToString(Checkpoint.serializer(), c))?.apply()
    }

    private fun ckptKey(fingerprint: String) = "ckpt:${remote?.did.orEmpty()}:$fingerprint"

    /** The Space AI tags are kept in, the same one [TagCloud] writes. */
    private fun spaceOf(did: String) = "at:space/$did/${PrivateSync.SPACE_TYPE}/tags"

    private fun callFrom(e: Exception): CallFailed? {
        val m = e.message.orEmpty()
        val code = Regex("""\b(429|503)\b""").find(m)?.value?.toIntOrNull() ?: return null
        return CallFailed(code, null, m)
    }

    private fun isNetwork(e: Exception): Boolean {
        val m = (e.message ?: "") + (e::class.simpleName ?: "")
        return e !is CallFailed && (m.contains("Unable to resolve", true) || m.contains("Failed to connect", true) ||
            m.contains("timeout", true) || m.contains("Network", true) || m.contains("unreachable", true) ||
            m.contains("Couldn't reach", true) || m.contains("UnknownHost", true) || m.contains("ConnectException", true))
    }
}
