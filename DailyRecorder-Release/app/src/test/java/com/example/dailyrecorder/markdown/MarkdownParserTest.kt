package com.example.dailyrecorder.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun `headings paragraphs and rules become blocks`() {
        val blocks = MarkdownParser.parse("# 标题\n\n第一段 **加粗**\n\n---")

        assertEquals(3, blocks.size)

        val heading = blocks[0] as MarkdownBlock.Heading
        assertEquals(1, heading.level)
        assertEquals(listOf(MarkdownInline.Text("标题")), heading.content)

        val paragraph = blocks[1] as MarkdownBlock.Paragraph
        assertEquals(2, paragraph.content.size)
        assertEquals(MarkdownInline.Text("第一段 "), paragraph.content[0])
        val strong = paragraph.content[1] as MarkdownInline.Strong
        assertEquals(listOf(MarkdownInline.Text("加粗")), strong.content)

        assertTrue(blocks[2] is MarkdownBlock.Rule)
    }

    @Test
    fun `inline styles are parsed`() {
        val nodes = MarkdownParser.parseInline("**粗体** *斜体* ~~删除~~ `code`")

        assertEquals(7, nodes.size)
        assertTrue(nodes[0] is MarkdownInline.Strong)
        assertTrue(nodes[2] is MarkdownInline.Emphasis)
        assertTrue(nodes[4] is MarkdownInline.Strikethrough)
        assertEquals(MarkdownInline.Code("code"), nodes[6])
    }

    @Test
    fun `links and inline images are parsed`() {
        val nodes = MarkdownParser.parseInline("看 [这里](https://example.com) 和 ![图](a.jpg)")

        val link = nodes.filterIsInstance<MarkdownInline.Link>().single()
        assertEquals("https://example.com", link.url)
        assertEquals(listOf(MarkdownInline.Text("这里")), link.content)

        val image = nodes.filterIsInstance<MarkdownInline.Image>().single()
        assertEquals("图", image.alt)
        assertEquals("a.jpg", image.target)
    }

    @Test
    fun `image only lines become image blocks`() {
        val blocks = MarkdownParser.parse("![风景](2026-10-23-001.jpg)")

        val image = blocks.single() as MarkdownBlock.Image
        assertEquals("风景", image.alt)
        assertEquals("2026-10-23-001.jpg", image.target)
        assertTrue(MarkdownParser.isImageLine("![风景](2026-10-23-001.jpg)"))
        assertTrue(!MarkdownParser.isImageLine("看图 ![风景](2026-10-23-001.jpg)"))
        assertEquals(
            listOf("2026-10-23-001.jpg", "2026-10-23-002.png"),
            MarkdownParser.imageTargets(
                "![a](2026-10-23-001.jpg)\n\n![b](2026-10-23-002.png)\n![a](2026-10-23-001.jpg)"
            )
        )
    }

    @Test
    fun `lists and quotes are parsed`() {
        val blocks = MarkdownParser.parse("- 第一项\n  - 嵌套项\n1. 有序项\n\n> 引用一\n> 引用二")

        val first = blocks[0] as MarkdownBlock.ListItem
        assertEquals(false, first.ordered)
        assertEquals(0, first.indent)
        assertEquals(listOf(MarkdownInline.Text("第一项")), first.content)

        val nested = blocks[1] as MarkdownBlock.ListItem
        assertEquals(1, nested.indent)

        val ordered = blocks[2] as MarkdownBlock.ListItem
        assertEquals(true, ordered.ordered)
        assertEquals(1, ordered.number)

        val quote = blocks[3] as MarkdownBlock.Quote
        assertEquals(listOf(MarkdownInline.Text("引用一\n引用二")), quote.content)
    }

    @Test
    fun `fenced code keeps raw text`() {
        val blocks = MarkdownParser.parse("```kotlin\nval a = **1**\n```")
        val code = blocks.single() as MarkdownBlock.Code

        assertEquals("kotlin", code.language)
        assertEquals("val a = **1**", code.text)
    }

    @Test
    fun `plain text strips formatting and images`() {
        val plain = MarkdownParser.plainText(
            "# 标题\n\n**正文** 和 [链接](https://example.com)\n\n![图](a.jpg)"
        )

        assertEquals("标题\n正文 和 链接\n", plain)
    }

    @Test
    fun `title line drops block markers`() {
        assertEquals("标题 加粗", MarkdownParser.plainTextLine("# 标题 **加粗**"))
        assertEquals("项目", MarkdownParser.plainTextLine("- 项目"))
        assertEquals("引用", MarkdownParser.plainTextLine("> 引用"))
    }

    @Test
    fun `escaped markers stay literal`() {
        assertEquals(
            listOf(MarkdownInline.Text("*不是斜体*")),
            MarkdownParser.parseInline("\\*不是斜体\\*")
        )
    }

    @Test
    fun `removing an image drops its line and keeps surrounding text`() {
        val source = "标题\n\n![图片](2026-10-23-001.jpg)\n\n正文\n再来一张 ![图](2026-10-23-002.jpg) 结尾"

        val withoutFirst = MarkdownParser.removeImageReferences(source, "2026-10-23-001.jpg")
        assertEquals("标题\n\n正文\n再来一张 ![图](2026-10-23-002.jpg) 结尾", withoutFirst)

        val withoutSecond = MarkdownParser.removeImageReferences(source, "2026-10-23-002.jpg")
        assertEquals("标题\n\n![图片](2026-10-23-001.jpg)\n\n正文\n再来一张  结尾", withoutSecond)
    }

    @Test
    fun `crlf input is normalized`() {
        val blocks = MarkdownParser.parse("# 标题\r\n\r\n正文")

        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertTrue(blocks[1] is MarkdownBlock.Paragraph)
    }

    @Test
    fun `headings get anchor ids that drop punctuation`() {
        val anchors = MarkdownParser.parse(
            "# 标题 加粗\n\n## 1. 主页与入口\n\n### 目录"
        )
            .filterIsInstance<MarkdownBlock.Heading>()
            .map { heading -> heading.anchor }

        assertEquals(listOf("标题-加粗", "1-主页与入口", "目录"), anchors)
    }

    @Test
    fun `repeated headings get unique anchors`() {
        val anchors = MarkdownParser.parse("# 标题\n\n# 标题\n\n# 标题")
            .filterIsInstance<MarkdownBlock.Heading>()
            .map { heading -> heading.anchor }

        assertEquals(listOf("标题", "标题-1", "标题-2"), anchors)
    }

    @Test
    fun `anchor links keep the hash target`() {
        val blocks = MarkdownParser.parse("- [目录](#目录)")
        val item = blocks.single() as MarkdownBlock.ListItem
        val link = item.content.single() as MarkdownInline.Link

        assertEquals("#目录", link.url)
        assertEquals(listOf(MarkdownInline.Text("目录")), link.content)
    }
}
