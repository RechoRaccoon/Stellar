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
        TagCloud.authored.clear()
        TagCloud.deleted.clear()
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

    @Test
    fun addingATagByHandOverridesTheAiOne() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(
            tags = listOf("male", "vrchat"),
            ai = listOf("male", "vrchat"),
        )
        assertEquals(setOf("male", "vrchat"), TagCloud.onlyAi(uri))
        TagCloud.mine[uri] = TagCloud.Said(add = setOf("male"))
        assertEquals(setOf("vrchat"), TagCloud.onlyAi(uri))
        assertFalse("male" in TagCloud.hiddenAi(uri))
        TagCloud.mine[uri] = TagCloud.Said()
        TagCloud.authored[uri] = setOf("male")
        assertEquals(setOf("vrchat"), TagCloud.onlyAi(uri))
    }

    @Test
    fun editorLetsAPersonAddATagThatIsOnlyAnAis() {
        val aiOnly = TagCloud.tagsForEditor(
            AppView.TaggedAnswer(tags = listOf("male", "vrchat"), ai = listOf("male")),
            said = null,
        )
        assertEquals(true, aiOnly["male"])
        assertEquals(false, aiOnly["vrchat"])
        val on = mapOf(uri to aiOnly)
        assertEquals(0, TagCloud.humanHave(on, "male"))
        assertTrue(TagCloud.canAddHuman(on, "male", 1))
        assertFalse(TagCloud.canAddHuman(on, "vrchat", 1))

        val promoted = TagCloud.tagsForEditor(
            AppView.TaggedAnswer(tags = listOf("male", "vrchat"), ai = listOf("male")),
            said = TagCloud.Said(add = setOf("male")),
        )
        assertEquals(false, promoted["male"])
        assertFalse(TagCloud.canAddHuman(mapOf(uri to promoted), "male", 1))

        val mixed = mapOf(
            uri to mapOf("male" to false),
            "at://did:plc:abcdefghijklmnopqrstuvwx/app.bsky.feed.post/3motherpostxx" to mapOf("male" to true),
        )
        assertEquals(1, TagCloud.humanHave(mixed, "male"))
        assertTrue(TagCloud.canAddHuman(mixed, "male", 2))
    }

    @Test
    fun aiTagsShowOnThePostWhenEnabledAndHideWhenDisabled() {
        TagCloud.everyones[uri] = AppView.TaggedAnswer(
            tags = listOf("vrchat"),
            ai = listOf("male"),
        )
        TagCloud.here[uri] = setOf("fox")
        UiToggles.updateAiTagResults(true)
        assertEquals(setOf("vrchat", "male", "fox"), TagCloud.tagsOnPost(uri).toSet())
        assertTrue("male" in TagCloud.onlyAi(uri))
        UiToggles.updateAiTagResults(false)
        assertEquals(listOf("vrchat"), TagCloud.tagsOnPost(uri))
        TagCloud.mine[uri] = TagCloud.Said(add = setOf("male"))
        assertTrue("male" in TagCloud.tagsOnPost(uri))
        assertFalse("male" in TagCloud.onlyAi(uri))
        assertFalse("male" in TagCloud.hiddenAi(uri))
        assertTrue("fox" in TagCloud.hiddenAi(uri))
    }
}
