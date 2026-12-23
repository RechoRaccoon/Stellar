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
    /** The post it was for. */
    val post: String? = null,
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

@Serializable data class ModMe(val role: String? = null, val invite: String? = null, val actions: List<ModAction> = emptyList())
@Serializable data class ModReport(val id: Long = 0, val did: String = "", val post: String? = null, val by: String = "", val text: String = "", val at: Long = 0)
/** [yours]: somebody else has to decide on it. */
@Serializable data class ModAppeal(val id: Long = 0, val action: ModAction = ModAction(), val yours: Boolean = false)
@Serializable data class ModPerson(val did: String = "", val role: String = "", val joined: Boolean = false)
@Serializable data class ModVote(val action: Long = 0, val agree: Boolean = false)
/** Any of the answers: each has its own part. */
@Serializable data class ModAnswer(
    val actions: List<ModAction> = emptyList(), val cursor: Long? = null, val reports: List<ModReport> = emptyList(), val appeals: List<ModAppeal> = emptyList(),
    val people: List<ModPerson> = emptyList(), val votes: List<ModVote> = emptyList()
)
@Serializable data class ModError(val error: String = "")
