package com.mediaviewer.util

import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.sharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * An account's declaration that it uses Stellar (LEXICON.md section 11): one
 * record, key `self`, written the first time the account signs in to Stellar
 * and never changed after. The AppView counts them for the homescreen's
 * "users". It says nothing else about anyone.
 *
 * Each device looks for it once per account and remembers that it's there,
 * so after that it costs nothing.
 */
object StellarDeclaration {
    const val COLLECTION = "com.rechoraccoon.stellar.declaration"
    const val RKEY = "self"

    interface Remote {
        /** Whether [did] has one already; null when that couldn't be found out. */
        suspend fun has(did: String): Boolean?
        suspend fun put(did: String, record: Map<String, Any>)
    }

    var remote: Remote? = null
        set(value) { field = value; waiting?.let { waiting = null; ensure(it) } }
    /** Asked for before there was a [remote] to do it. */
    private var waiting: String? = null
    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val asking = HashSet<String>()

    fun init(context: PlatformContext) { if (prefs == null) prefs = context.sharedPreferences("stellar_declaration") }

    /** Makes sure [did] has its declaration. */
    fun ensure(did: String) {
        val r = remote ?: run { waiting = did; return }
        if (did.isBlank() || prefs?.getBoolean(did, false) == true || !asking.add(did)) return
        scope.launch {
            try {
                // (Only written when it's surely not there: one that couldn't
                // be looked for is looked for again next time.)
                val there = r.has(did) ?: return@launch
                if (!there) r.put(did, mapOf("\$type" to COLLECTION, "createdAt" to com.mediaviewer.platform.nowIsoString(), "version" to "1"))
                prefs?.edit()?.putBoolean(did, true)?.apply()
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
            } finally { asking.remove(did) }
        }
    }
}
