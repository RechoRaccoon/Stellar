package com.mediaviewer.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AiTagDatasetTest {
    @Test
    fun parseSortsCleansAndSkips() {
        val json = """
            {"formatVersion":1,"name":"Sample","exportedAt":1,"posts":[
              {"postUri":"at://did:plc:abcdefghijklmnopqrstuvwx/app.bsky.feed.post/3mabcdefghi2x","cid":"bafy","mediaUrl":"https://x","tags":[
                {"name":"Low","confidence":0.1},
                {"name":"high tag","confidence":0.9},
                {"name":"high tag","confidence":0.8},
                {"name":"-nope","confidence":1.0}
              ]},
              {"postUri":"not-a-post","cid":"","mediaUrl":"","tags":[{"name":"ok","confidence":1}]},
              {"postUri":"at://did:plc:abcdefghijklmnopqrstuvwx/app.bsky.feed.post/3mabcdefghi2y","cid":"","mediaUrl":"","tags":[{"name":"~no","confidence":1}]}
            ]}
        """.trimIndent()
        val preview = AiTagDataset.parse(json)
        assertEquals("Sample", preview.name)
        assertEquals(1, preview.posts.size)
        assertEquals(2, preview.skipped)
        assertEquals(listOf("high_tag", "low"), preview.posts[0].tags)
        assertEquals(1, preview.batches.size)
        assertTrue(preview.fingerprint.length == 64)
        assertEquals(preview.fingerprint, AiTagDataset.parse(json).fingerprint)
    }

    @Test
    fun batchesMatchTheOnDeviceTagger() {
        val posts = (1..101).map { AiTagDataset.Post("at://did:plc:abcdefghijklmnopqrstuvwx/app.bsky.feed.post/3mabcdefghi${it.toString().padStart(2, '0')}", listOf("a")) }
        val batches = AiTagDataset.batches(posts)
        assertEquals(2, batches.size)
        assertEquals(100, batches[0].size)
        assertEquals(1, batches[1].size)
        assertEquals("dsi1_${AiTagDataset.fingerprint("x").take(40)}_0", AiTagDataset.batchKey(AiTagDataset.fingerprint("x"), 0))
    }
}
