package com.mediaviewer.util

import com.mediaviewer.network.AppView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TagCloudApproveTest {
    private val uri = "at://did:plc:abcdefghijklmnopqrstuvwx/app.bsky.feed.post/3mabcdefghi2x"

    @AfterTest
    fun clear() {
        TagCloud.everyones.clear()
        TagCloud.mine.clear()
        TagCloud.authored.clear()
        TagCloud.clearJudged()
    }

    @Test
    fun ownAddsAreApprovedWhileThisAccountMayDecide() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(uri = uri, tags = listOf("wolf", "tree"))
        TagCloud.mine[uri] = TagCloud.Said(add = setOf("wolf"))
        TagCloud.authored[uri] = setOf("sky")
        assertFalse("wolf" in TagCloud.approvedOn(uri, links = false))
        assertTrue("wolf" in TagCloud.approvedOn(uri, links = true))
        assertTrue("sky" in TagCloud.approvedOn(uri, links = true))
        assertFalse("tree" in TagCloud.approvedOn(uri, links = true))
    }

    @Test
    fun aRemovedTagStaysRemovedEvenIfThisAccountAddedIt() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(uri = uri, tags = emptyList(), removed = listOf("wolf"))
        TagCloud.mine[uri] = TagCloud.Said(add = setOf("wolf"))
        assertFalse("wolf" in TagCloud.approvedOn(uri, links = true))
    }

    @Test
    fun serverApprovedTagsStayApproved() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(uri = uri, tags = listOf("wolf"), approved = listOf("wolf"))
        assertTrue("wolf" in TagCloud.approvedOn(uri, links = false))
    }
}
