package com.mediaviewer.util

import com.mediaviewer.json.StellarJson
import com.mediaviewer.util.crypto.Sha256
import kotlinx.serialization.Serializable

/**
 * An exported AI tag dataset (formatVersion 1), as Settings writes it.
 * Parsing walks the posts one at a time so a 40 MB file never becomes one
 * JSON tree, which is what would freeze or run out of memory on a phone.
 */
object AiTagDataset {
    const val FORMAT = 1
    const val TAGGER = "stellar_dataset_import_v1"
    /** Same limits as [TagCloud.share]: a PDS takes 150 KB in one request. */
    const val POSTS = 100
    const val LETTERS = 90_000
    const val TAGS = 200

    private val POST_URI = Regex("^at://(did:(?:plc:[a-z2-7]{24}|web:[a-zA-Z0-9.-]{1,200}))/app\\.bsky\\.feed\\.post/([A-Za-z0-9.~-]{1,100})$")

    @Serializable
    data class FileTag(val name: String = "", val confidence: Float = 0f)

    @Serializable
    data class FilePost(
        val postUri: String = "",
        val cid: String = "",
        val mediaUrl: String = "",
        val tags: List<FileTag> = emptyList()
    )

    data class Post(val uri: String, val tags: List<String>)

    data class Preview(
        val name: String,
        val fingerprint: String,
        val posts: List<Post>,
        val skipped: Int,
        val tags: Int,
        val batches: List<List<Post>>
    )

    /** SHA-256 of [text] as UTF-8, hex. The same file always has the same one. */
    fun fingerprint(text: String): String = hex(Sha256.hash(text.encodeToByteArray()))

    fun fingerprint(bytes: ByteArray): String = hex(Sha256.hash(bytes))

    /** Reads [text] into the posts that can be uploaded, and the batches
     *  [TagCloud] would have sent them in. */
    fun parse(text: String): Preview {
        val scan = JsonScan(text.removePrefix("\uFEFF"))
        scan.skip()
        scan.expect('{')
        var version: Int? = null
        var name = ""
        var posts: MutableList<Post>? = null
        var skipped = 0
        scan.skip()
        if (scan.peek() != '}') {
            while (true) {
                val key = scan.string()
                scan.expect(':')
                when (key) {
                    "formatVersion" -> version = scan.number()?.toInt()
                    "name" -> name = scan.stringOrSkip()
                    "posts" -> {
                        val read = readPosts(scan)
                        posts = read.first
                        skipped = read.second
                    }
                    else -> scan.skipValue()
                }
                scan.skip()
                when (scan.peek()) {
                    ',' -> { scan.i++; scan.skip() }
                    '}' -> break
                    else -> error("This isn't a dataset file")
                }
            }
        }
        scan.expect('}')
        if (version != FORMAT) error("This isn't a Stellar AI tag dataset")
        val kept = posts ?: error("This isn't a Stellar AI tag dataset")
        val tags = kept.sumOf { it.tags.size }
        return Preview(
            name = name.ifBlank { "Untitled Dataset" },
            fingerprint = fingerprint(text),
            posts = kept,
            skipped = skipped,
            tags = tags,
            batches = batches(kept)
        )
    }

    /** Same grouping as [TagCloud.share]: at most 100 posts, and about 90 KB. */
    fun batches(posts: List<Post>): List<List<Post>> {
        val out = ArrayList<List<Post>>()
        var some = ArrayList<Post>()
        var letters = 0
        for (post in posts) {
            letters += post.uri.length + post.tags.sumOf { it.length + 3 } + 30
            if (some.size == POSTS || some.isNotEmpty() && letters > LETTERS) {
                out += some
                some = ArrayList()
                letters = post.uri.length + post.tags.sumOf { it.length + 3 } + 30
            }
            some += post
        }
        if (some.isNotEmpty()) out += some
        return out
    }

    /** Surest first, then [TagCloud.clean], each name once, at most 200. */
    fun tagsOf(raw: List<FileTag>): List<String> =
        raw.sortedByDescending { it.confidence }.mapNotNull { TagCloud.clean(it.name) }.distinct().take(TAGS)

    fun validUri(uri: String): Boolean = POST_URI.matches(uri)

    /** The AppView key and Space record key of batch [index] of [fingerprint].
     *  The same pair every time, so a retry writes the same record. */
    fun batchKey(fingerprint: String, index: Int): String {
        val fp = fingerprint.take(40)
        return "dsi1_${fp}_$index"
    }

    private fun readPosts(scan: JsonScan): Pair<MutableList<Post>, Int> {
        scan.skip()
        scan.expect('[')
        val kept = ArrayList<Post>()
        var skipped = 0
        scan.skip()
        if (scan.peek() != ']') {
            while (true) {
                val slice = scan.sliceValue()
                val post = runCatching { StellarJson.default.decodeFromString(FilePost.serializer(), slice) }.getOrNull()
                val tags = post?.let { tagsOf(it.tags) }.orEmpty()
                if (post != null && validUri(post.postUri) && tags.isNotEmpty()) kept += Post(post.postUri, tags)
                else skipped++
                scan.skip()
                when (scan.peek()) {
                    ',' -> { scan.i++; scan.skip() }
                    ']' -> break
                    else -> error("This isn't a dataset file")
                }
            }
        }
        scan.expect(']')
        return kept to skipped
    }

    private fun hex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            out[i * 2] = digits[v ushr 4]
            out[i * 2 + 1] = digits[v and 0x0f]
        }
        return out.concatToString()
    }

    /** Walks JSON without building a tree of the whole file. */
    private class JsonScan(val s: String) {
        var i = 0
        fun peek(): Char? = s.getOrNull(i)
        fun skip() { while (i < s.length && s[i] <= ' ') i++ }
        fun expect(c: Char) {
            skip()
            if (peek() != c) error("This isn't a dataset file")
            i++
        }

        fun string(): String {
            skip()
            if (peek() != '"') error("This isn't a dataset file")
            i++
            val out = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (i >= s.length) error("This isn't a dataset file")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) error("This isn't a dataset file")
                                out.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> error("This isn't a dataset file")
                        }
                    }
                    else -> out.append(c)
                }
            }
            error("This isn't a dataset file")
        }

        fun stringOrSkip(): String {
            skip()
            return if (peek() == '"') string() else { skipValue(); "" }
        }

        fun number(): Double? {
            skip()
            val start = i
            if (peek() == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            return s.substring(start, i).toDoubleOrNull()
        }

        fun sliceValue(): String {
            skip()
            val start = i
            skipValue()
            return s.substring(start, i)
        }

        fun skipValue() {
            skip()
            when (peek()) {
                '{' -> skipObject()
                '[' -> skipArray()
                '"' -> string()
                else -> {
                    if (peek() == null) error("This isn't a dataset file")
                    while (i < s.length && s[i] !in ",]} \n\r\t") i++
                }
            }
        }

        private fun skipObject() {
            expect('{')
            skip()
            if (peek() == '}') { i++; return }
            while (true) {
                string()
                expect(':')
                skipValue()
                skip()
                when (peek()) {
                    ',' -> { i++; skip() }
                    '}' -> { i++; return }
                    else -> error("This isn't a dataset file")
                }
            }
        }

        private fun skipArray() {
            expect('[')
            skip()
            if (peek() == ']') { i++; return }
            while (true) {
                skipValue()
                skip()
                when (peek()) {
                    ',' -> { i++; skip() }
                    ']' -> { i++; return }
                    else -> error("This isn't a dataset file")
                }
            }
        }
    }
}
