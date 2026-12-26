package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WordCountTest {

    @Test
    fun `every chinese character counts as one`() {
        assertEquals(4, WordCount.count("今天很好"))
    }

    @Test
    fun `every english character counts as one`() {
        assertEquals(10, WordCount.count("hello world"))
    }

    @Test
    fun `punctuation and whitespace are ignored`() {
        assertEquals(7, WordCount.count("Hi, there!"))
        assertEquals(4, WordCount.count("你好，世界！"))
    }

    @Test
    fun `digits count as characters`() {
        assertEquals(5, WordCount.count("2026年"))
    }

    @Test
    fun `ideographic zero counts as a chinese character`() {
        assertEquals(4, WordCount.count("二〇二六"))
    }

    @Test
    fun `markdown markers and image targets are ignored`() {
        assertEquals(4, WordCount.countMarkdown("**粗体** `代码`"))
        assertEquals(0, WordCount.countMarkdown("![图](2026-10-23-001.jpg)"))
    }

    @Test
    fun `emoji is ignored`() {
        assertEquals(2, WordCount.count("哈哈😀"))
    }
}
