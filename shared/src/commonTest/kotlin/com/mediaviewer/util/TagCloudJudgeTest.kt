package com.mediaviewer.util

import com.mediaviewer.network.AppView
import com.mediaviewer.platform.currentTimeMillis
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TagCloudJudgeTest {
    private val uri = "at://did:plc:abcdefghijklmnopqrstuvwx/app.bsky.feed.post/3mabcdefghi2x"

    @AfterTest
    fun clear() {
        TagCloud.everyones.clear()
        TagCloud.clearJudged()
    }

    @Test
    fun staleTaggedAnswerKeepsAFreshApprove() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(uri = uri, tags = listOf("wolf"))
        TagCloud.noteJudged(uri, "wolf", true)
        val stale = AppView.TaggedAnswer(uri = uri, tags = listOf("wolf"))
        val shown = TagCloud.withJudged(uri, stale)
        assertTrue("wolf" in shown.approved)
        assertEquals(listOf("wolf"), shown.tags)
    }

    @Test
    fun matchingTaggedAnswerDropsTheOverride() {
        TagCloud.noteJudged(uri, "wolf", true)
        val fresh = AppView.TaggedAnswer(uri = uri, tags = listOf("wolf"), approved = listOf("wolf"))
        val shown = TagCloud.withJudged(uri, fresh)
        assertTrue("wolf" in shown.approved)
        // A later stale answer is no longer overridden.
        val stale = AppView.TaggedAnswer(uri = uri, tags = listOf("wolf"))
        assertFalse("wolf" in TagCloud.withJudged(uri, stale).approved)
    }

    @Test
    fun expiredOverrideLetsTheCachedAnswerThrough() {
        TagCloud.judgedAt(uri, "wolf", true, currentTimeMillis() - TagCloud.JUDGED_TTL_MS - 1)
        val stale = AppView.TaggedAnswer(uri = uri, tags = listOf("wolf"))
        assertFalse("wolf" in TagCloud.withJudged(uri, stale).approved)
    }

    @Test
    fun removeAndClearAreHeldTheSameWay() {
        TagCloud.noteJudged(uri, "wolf", false)
        val afterRemove = TagCloud.withJudged(uri, AppView.TaggedAnswer(uri = uri, tags = listOf("wolf")))
        assertTrue("wolf" in afterRemove.removed)
        assertFalse("wolf" in afterRemove.tags)

        TagCloud.noteJudged(uri, "wolf", null)
        val afterClear = TagCloud.withJudged(uri, AppView.TaggedAnswer(uri = uri, tags = emptyList(), removed = listOf("wolf")))
        assertFalse("wolf" in afterClear.removed)
        assertTrue("wolf" in afterClear.tags)
    }
}
