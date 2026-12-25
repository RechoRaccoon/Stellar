package com.mediaviewer.util

import com.mediaviewer.network.AppView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TagCloudAiTest {
    private val uri = "at://did:plc:abcdefghijklmnopqrstuvwx/app.bsky.feed.post/3mabcdefghi2x"

    @AfterTest
    fun clear() {
        TagCloud.everyones.clear()
        TagCloud.mine.clear()
        TagCloud.here.clear()
        TagCloud.clearJudged()
        UiToggles.updateAiTagResults(false)
    }

    @Test
    fun onlyAiKeepsImpliedVotedDownAndLocalFinds() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(
            tags = listOf("wolf", "fox", "canine"),
            from = mapOf("canine" to "fox"),
            ai = listOf("fox", "canine"),
            low = listOf("tree", "sky"),
            votes = mapOf("tree" to listOf(0, 1), "sky" to listOf(1, 2), "wolf" to listOf(1, 0)),
        )
        TagCloud.here[uri] = setOf("leaf")
        assertEquals(setOf("fox", "canine", "tree", "leaf"), TagCloud.onlyAi(uri))
        assertFalse("wolf" in TagCloud.onlyAi(uri))
        assertFalse("sky" in TagCloud.onlyAi(uri))
    }

    @Test
    fun hiddenAiFollowsTheSettingAndHumanPromotion() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(
            tags = listOf("fox", "art"),
            ai = listOf("fox"),
        )
        UiToggles.updateAiTagResults(false)
        assertEquals(setOf("fox"), TagCloud.hiddenAi(uri))
        UiToggles.updateAiTagResults(true)
        assertTrue(TagCloud.hiddenAi(uri).isEmpty())
        UiToggles.updateAiTagResults(false)
        TagCloud.mine[uri] = TagCloud.Said(up = setOf("fox"))
        assertTrue(TagCloud.hiddenAi(uri).isEmpty())
        TagCloud.mine[uri] = TagCloud.Said()
        TagCloud.everyones[uri] = AppView.TaggedAnswer(
            tags = listOf("fox"),
            approved = listOf("fox"),
        )
        assertTrue(TagCloud.hiddenAi(uri).isEmpty())
    }
}
