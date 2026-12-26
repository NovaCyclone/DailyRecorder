package com.example.dailyrecorder.data

import com.example.dailyrecorder.markdown.MarkdownParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Japanese is stored exactly like Chinese: every repository writes and reads
 * UTF-8, so the same text must come back unchanged.
 */
class JapaneseTextTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File.createTempFile("daily-recorder-japanese", "").apply {
            delete()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `fortune prompts round trip Japanese`() {
        val store = FortuneStore(root)
        val prompts = listOf(
            "今日はいい天気ですね。",
            "明日も頑張りましょう！",
            "桜が咲いています"
        )

        assertTrue(store.writePrompts("main.txt", prompts))

        assertEquals(prompts, store.readPrompts("main.txt"))
    }

    @Test
    fun `diary round trips Japanese`() {
        val repository = DiaryRepository(root)
        val title = "日本語のタイトル"
        val body = "今日は日本語で日記を書きました。\nカタカナとひらがなと漢字。"

        assertTrue(repository.save("2026-11-27", title, body))

        val content = repository.readContent("2026-11-27")
        assertNotNull(content)
        assertEquals(title, content!!.title)
        assertEquals(body, content.body)
    }

    @Test
    fun `long note round trips Japanese`() {
        val repository = LongNoteRepository(root)

        assertTrue(repository.save(1, "長いノート", "日本語の本文です。"))

        val content = repository.readContent(1)
        assertEquals("長いノート", content?.title)
        assertEquals("日本語の本文です。", content?.body)
    }

    @Test
    fun `check in round trips Japanese`() {
        val repository = CheckInRepository(root)
        val id = "2026-11-27-1760000000000"

        assertTrue(
            repository.saveEntry(
                id,
                "東京・渋谷",
                "ここに来ました。",
                CheckInLocation(35.658034, 139.701636)
            )
        )

        val entry = repository.readEntry(id)
        assertEquals("東京・渋谷", entry?.placeName)
        assertEquals("ここに来ました。", entry?.body)
    }

    @Test
    fun `word count counts Japanese characters`() {
        assertEquals(5, WordCount.count("こんにちは"))
        assertEquals(4, WordCount.count("カタカナ"))
        assertEquals(2, WordCount.count("漢字"))
        assertEquals(5, WordCount.countMarkdown("**こんにちは**"))
        assertEquals("こんにちは", MarkdownParser.plainText("**こんにちは**"))
    }
}
