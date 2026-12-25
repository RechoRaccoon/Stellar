package com.mediaviewer.util

import com.mediaviewer.model.FriendPopfeedReview

/** Title-page reviews: mutuals (and you), then friends of friends, then everyone else; newest first in each. */
object TitleReviewOrder {
    const val FRIENDS = 0
    const val FRIENDS_OF_FRIENDS = 1
    const val EVERYONE = 2

    fun tier(review: FriendPopfeedReview, me: String, mutuals: Set<String>, friendsOfFriends: Set<String>): Int {
        val author = review.author
        if (author.did == me || author.isMutual || author.did in mutuals) return FRIENDS
        if (author.did in friendsOfFriends) return FRIENDS_OF_FRIENDS
        return EVERYONE
    }

    fun sorted(
        reviews: List<FriendPopfeedReview>,
        me: String,
        mutuals: Set<String>,
        friendsOfFriends: Set<String> = emptySet()
    ): List<FriendPopfeedReview> = reviews.sortedWith(
        compareBy<FriendPopfeedReview> { tier(it, me, mutuals, friendsOfFriends) }
            .thenByDescending { it.review.createdAt }
    )
}
