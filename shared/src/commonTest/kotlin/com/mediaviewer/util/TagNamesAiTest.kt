package com.mediaviewer.util

import com.mediaviewer.network.AppView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class TagNamesAiTest {
    @AfterTest
    fun clear() {
        TagNames.ask = null
        TagNames.forget()
        UiToggles.updateAiTagResults(false)
    }

    @Test
    fun aiOnlyTagsStayOutOfSuggestionsWhileAiResultsAreOff() = runBlocking {
        TagNames.ask = {
            AppView.TagsAnswer(
                tags = listOf(
                    AppView.Tag(tag = "fox", posts = 0, ai = 4),
                    AppView.Tag(tag = "forest", posts = 2, ai = 3),
                    AppView.Tag(tag = "fog", posts = 0, ai = 0),
                )
            )
        }
        UiToggles.updateAiTagResults(false)
        val off = TagNames.suggest("fo", most = 8)
        assertEquals(listOf("forest", "fog"), off.map { it.tag })
        assertEquals(2, off.first { it.tag == "forest" }.posts)
        assertTrue(off.all { it.ai == 0 })

        UiToggles.updateAiTagResults(true)
        val on = TagNames.suggest("fo", most = 8)
        assertEquals(listOf("forest", "fox", "fog"), on.map { it.tag })
        assertEquals(4, on.first { it.tag == "fox" }.posts)
        assertEquals(5, on.first { it.tag == "forest" }.posts)
    }
}
