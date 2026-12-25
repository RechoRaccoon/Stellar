package com.mediaviewer.util

import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.FriendPopfeedReview
import com.mediaviewer.model.PopfeedReview
import kotlin.test.Test
import kotlin.test.assertEquals

class TitleReviewOrderTest {
    private fun review(did: String, at: String, following: Boolean = false, followedBy: Boolean = false) =
        FriendPopfeedReview(
            AuthorInfo(did = did, isFollowing = following, followedBy = followedBy),
            PopfeedReview(uri = "at://$did/review", createdAt = at)
        )

    @Test
    fun friendsThenFriendsOfFriendsThenEveryoneNewestFirst() {
        val me = "did:me"
        val reviews = listOf(
            review("did:stranger-old", "2024-01-01"),
            review("did:fof-old", "2024-02-01"),
            review("did:friend-old", "2024-03-01", following = true, followedBy = true),
            review("did:stranger-new", "2025-01-01"),
            review(me, "2023-01-01"),
            review("did:fof-new", "2025-02-01"),
            review("did:friend-new", "2025-03-01", following = true, followedBy = true),
            review("did:follow-only", "2025-04-01", following = true, followedBy = false),
        )
        val ordered = TitleReviewOrder.sorted(
            reviews, me,
            mutuals = setOf("did:friend-old", "did:friend-new"),
            friendsOfFriends = setOf("did:fof-old", "did:fof-new")
        )
        assertEquals(
            listOf("did:friend-new", "did:friend-old", me, "did:fof-new", "did:fof-old", "did:follow-only", "did:stranger-new", "did:stranger-old"),
            ordered.map { it.author.did }
        )
    }
}
