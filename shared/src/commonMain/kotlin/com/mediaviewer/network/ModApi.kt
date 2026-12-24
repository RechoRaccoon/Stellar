package com.mediaviewer.network

import kotlinx.serialization.Serializable

/*
 * Moderation's part of the AppView (appview/src/mod.js). Times are in seconds.
 */

/** Something that was done to an account. The last four are only ever sent to
 *  admins; for everyone else they aren't in the answer at all. */
@Serializable
data class ModAction(
    val id: Long = 0, val did: String = "", val limits: List<String> = emptyList(), val reason: String = "",
    /** The posts it was for. */
    val posts: List<String> = emptyList(),
    val at: Long = 0,
    /** Null: until it's undone. */
    val until: Long? = null,
    val agree: Int = 0, val disagree: Int = 0,
    val undone: Undone? = null, val appeal: Appeal? = null,
    /** Your own appeal's words, or anyone's for an admin. */
    val appeal_text: String? = null,
    val by: String? = null, val undone_by: String? = null, val appeal_by: String? = null
) {
    @Serializable data class Undone(val at: Long = 0, val why: String? = null)
    /** [decided] null: still waiting. */
    @Serializable data class Appeal(val at: Long = 0, val decided: Long? = null, val accepted: Boolean? = null, val answer: String? = null)
}

@Serializable data class ModMe(val role: String? = null, /** May link tags. */ val links: Boolean = false, val invite: String? = null,
    /** Its account is too new: when it may tag (in seconds). */ val tagsFrom: Long? = null, val actions: List<ModAction> = emptyList())
@Serializable data class ModReport(val id: Long = 0, val did: String = "", val post: String? = null, val by: String = "", val text: String = "", val at: Long = 0)
/** [yours]: somebody else has to decide on it. */
@Serializable data class ModAppeal(val id: Long = 0, val action: ModAction = ModAction(), val yours: Boolean = false)
@Serializable data class ModPerson(val did: String = "", val role: String = "", val joined: Boolean = false, /** Their tags went bad: no linking until somebody looks. */ val paused: Boolean = false)
/** [ok]: approved or removed; null: taken back. */
@Serializable data class TagDecision(val tag: String = "", val ok: Boolean? = null, val by: String = "", val at: Long = 0)
@Serializable data class ModVote(val action: Long = 0, val agree: Boolean = false)
/** Whoever agreed with [tags] of someone's tags. */
@Serializable data class ModAgreed(val did: String = "", val tags: Int = 0)
/** Any of the answers: each has its own part. */
@Serializable data class ModAnswer(
    val actions: List<ModAction> = emptyList(), val cursor: Long? = null, val reports: List<ModReport> = emptyList(), val appeals: List<ModAppeal> = emptyList(),
    val people: List<ModPerson> = emptyList(), val votes: List<ModVote> = emptyList(),
    /** Who could be a trusted tagger. */
    val waiting: List<String> = emptyList(),
    val decisions: List<TagDecision> = emptyList(),
    /** Who added a tag. */
    val added: List<String> = emptyList(),
    // How someone's tags did.
    val good: Int = 0, val bad: Int = 0, val posts: Int = 0, val since: Long? = null, val agreed: List<ModAgreed> = emptyList(), val links: List<AppView.TagLink> = emptyList()
)
@Serializable data class ModError(val error: String = "")
