package com.example.dailyrecorder.markdown

/**
 * One block element of a diary body.
 *
 * The parser is intentionally small and dependency free: it covers the
 * Markdown that is useful in a journal (headings, emphasis, lists, quotes,
 * fenced code, links, images and horizontal rules) without pulling a full
 * Markdown engine into the app.
 */
sealed interface MarkdownBlock {

    data class Heading(
        val level: Int,
        val content: List<MarkdownInline>,
        val anchor: String = ""
    ) : MarkdownBlock

    data class Paragraph(
        val content: List<MarkdownInline>
    ) : MarkdownBlock

    data class Quote(
        val content: List<MarkdownInline>
    ) : MarkdownBlock

    data class ListItem(
        val ordered: Boolean,
        val number: Int,
        val indent: Int,
        val content: List<MarkdownInline>
    ) : MarkdownBlock

    data class Code(
        val text: String,
        val language: String?
    ) : MarkdownBlock

    data class Image(
        val alt: String,
        val target: String
    ) : MarkdownBlock

    object Rule : MarkdownBlock
}

/** Inline content inside a [MarkdownBlock]. */
sealed interface MarkdownInline {

    data class Text(val text: String) : MarkdownInline

    data class Strong(val content: List<MarkdownInline>) : MarkdownInline

    data class Emphasis(val content: List<MarkdownInline>) : MarkdownInline

    data class Strikethrough(val content: List<MarkdownInline>) : MarkdownInline

    data class Code(val text: String) : MarkdownInline

    data class Link(
        val content: List<MarkdownInline>,
        val url: String
    ) : MarkdownInline

    data class Image(
        val alt: String,
        val target: String
    ) : MarkdownInline
}

/**
 * Parses the subset of Markdown supported by the diary editor.
 *
 * A line containing only an image is turned into a block image so that the
 * reader can render it edge to edge. Images embedded in a sentence remain
 * inline and are represented by their alt text.
 */
object MarkdownParser {

    private val headingPattern = Regex("""^(#{1,6})\s+(.*)$""")
    private val unorderedListPattern = Regex("""^(\s*)([-+*])\s+(.*)$""")
    private val orderedListPattern = Regex("""^(\s*)(\d{1,4})[.)]\s+(.*)$""")
    private val imageLinePattern =
        Regex("""^!\[([^\]]*)\]\(\s*([^)\s]+)(?:\s+"[^"]*")?\s*\)$""")
    private val imageTargetPattern =
        Regex("""!\[[^\]]*\]\(\s*([^)\s]+)(?:\s+"[^"]*")?\s*\)""")

    private val headingPrefixPattern = Regex("""^#{1,6}\s+""")
    private val quotePrefixPattern = Regex("""^>\s?""")
    private val listPrefixPattern = Regex("""^([-+*]|\d{1,4}[.)])\s+""")
    private val whitespacePattern = Regex("""\s+""")

    /**
     * The id an in-page link such as `[返回目录](#目录)` points at for a heading.
     *
     * Matching is case insensitive, whitespace becomes `-` and punctuation is
     * dropped, so `## 1. 主页与入口` is reachable as `#1-主页与入口`.
     */
    fun anchor(headingText: String): String =
        headingText.lowercase()
            .trim()
            .replace(whitespacePattern, "-")
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .trim('-')
            .ifEmpty { "section" }

    /** Splits [markdown] into renderable blocks. */
    fun parse(markdown: String): List<MarkdownBlock> {
        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraph = mutableListOf<String>()
        // Headings with the same text get -1, -2 ... so every anchor stays unique.
        val usedAnchors = mutableMapOf<String, Int>()

        fun flushParagraph() {
            if (paragraph.isEmpty()) return
            val text = paragraph.joinToString("\n")
            paragraph.clear()
            if (text.isNotBlank()) {
                blocks += MarkdownBlock.Paragraph(parseInline(text))
            }
        }

        var index = 0
        while (index < lines.size) {
            val raw = lines[index]
            val trimmed = raw.trim()

            if (trimmed.startsWith("```")) {
                flushParagraph()
                val language = trimmed.removePrefix("```").trim()
                    .substringBefore(' ')
                    .takeIf { it.isNotEmpty() }
                index++
                val code = StringBuilder()
                while (index < lines.size) {
                    val candidate = lines[index]
                    if (candidate.trim().startsWith("```")) {
                        index++
                        break
                    }
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(candidate)
                    index++
                }
                blocks += MarkdownBlock.Code(code.toString(), language)
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                index++
                continue
            }

            if (isHorizontalRule(trimmed)) {
                flushParagraph()
                blocks += MarkdownBlock.Rule
                index++
                continue
            }

            val heading = headingPattern.matchEntire(trimmed)
            if (heading != null) {
                flushParagraph()
                val content = parseInline(heading.groupValues[2])
                blocks += MarkdownBlock.Heading(
                    level = heading.groupValues[1].length,
                    content = content,
                    anchor = uniqueAnchor(inlinePlainText(content), usedAnchors)
                )
                index++
                continue
            }

            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = mutableListOf<String>()
                while (index < lines.size && lines[index].trim().startsWith(">")) {
                    quoteLines += lines[index].trim().removePrefix(">").removePrefix(" ")
                    index++
                }
                blocks += MarkdownBlock.Quote(parseInline(quoteLines.joinToString("\n")))
                continue
            }

            val unordered = unorderedListPattern.matchEntire(raw)
            if (unordered != null) {
                flushParagraph()
                blocks += MarkdownBlock.ListItem(
                    ordered = false,
                    number = 0,
                    indent = unordered.groupValues[1].length / 2,
                    content = parseInline(unordered.groupValues[3])
                )
                index++
                continue
            }

            val ordered = orderedListPattern.matchEntire(raw)
            if (ordered != null) {
                flushParagraph()
                blocks += MarkdownBlock.ListItem(
                    ordered = true,
                    number = ordered.groupValues[2].toIntOrNull() ?: 1,
                    indent = ordered.groupValues[1].length / 2,
                    content = parseInline(ordered.groupValues[3])
                )
                index++
                continue
            }

            val image = imageLinePattern.matchEntire(trimmed)
            if (image != null) {
                flushParagraph()
                blocks += MarkdownBlock.Image(
                    alt = image.groupValues[1],
                    target = image.groupValues[2]
                )
                index++
                continue
            }

            paragraph += raw
            index++
        }

        flushParagraph()
        return blocks
    }

    /**
     * Parses a single line such as the diary title, removing block markers but
     * keeping inline formatting so the title can be rendered with spans.
     */
    fun parseLine(line: String): List<MarkdownInline> {
        var text = line.trim()
        text = headingPrefixPattern.replace(text, "")
        text = quotePrefixPattern.replace(text, "")
        text = listPrefixPattern.replace(text, "")
        return parseInline(text)
    }

    /** Plain text used by the entry list for titles and previews. */
    fun plainText(markdown: String): String =
        parse(markdown).joinToString("\n") { block ->
            when (block) {
                is MarkdownBlock.Heading -> inlinePlainText(block.content)
                is MarkdownBlock.Paragraph -> inlinePlainText(block.content)
                is MarkdownBlock.Quote -> inlinePlainText(block.content)
                is MarkdownBlock.ListItem -> inlinePlainText(block.content)
                is MarkdownBlock.Code -> block.text
                is MarkdownBlock.Image -> ""
                MarkdownBlock.Rule -> ""
            }
        }

    fun plainTextLine(line: String): String = inlinePlainText(parseLine(line))

    /** Image targets referenced by [markdown], in first-seen order. */
    fun imageTargets(markdown: String): List<String> =
        imageTargetPattern.findAll(markdown.replace("\r\n", "\n").replace('\r', '\n'))
            .map { match -> match.groupValues[1] }
            .distinct()
            .toList()

    /**
     * True when [line] contains only a Markdown image. Such a line is rendered
     * as a picture instead of being used as the diary title.
     */
    fun isImageLine(line: String): Boolean = imageLinePattern.matches(line.trim())

    /**
     * Removes every reference to [target] from [markdown]. A line that consists
     * of the image alone is removed completely, while an image embedded in a
     * sentence leaves the surrounding text intact.
     */
    fun removeImageReferences(markdown: String, target: String): String {
        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
        val escapedTarget = Regex.escape(target)
        val pattern = Regex(
            """!\[[^\]]*\]\(\s*$escapedTarget(?:\s+"[^"]*")?\s*\)"""
        )
        val remaining = normalized.split('\n').mapNotNull { line ->
            if (pattern.matches(line.trim())) {
                null
            } else {
                line.replace(pattern, "")
            }
        }
        return remaining.joinToString("\n").replace(Regex("\n{3,}"), "\n\n")
    }

    /** Parses inline Markdown such as `**bold**`, `[link](url)` and `` `code` ``. */
    fun parseInline(text: String): List<MarkdownInline> {
        if (text.isEmpty()) return emptyList()

        val result = mutableListOf<MarkdownInline>()
        val buffer = StringBuilder()
        var index = 0

        fun flushText() {
            if (buffer.isNotEmpty()) {
                result += MarkdownInline.Text(buffer.toString())
                buffer.clear()
            }
        }

        while (index < text.length) {
            val current = text[index]

            if (current == '\\' && index + 1 < text.length) {
                buffer.append(text[index + 1])
                index += 2
                continue
            }

            if (current == '`') {
                val end = text.indexOf('`', index + 1)
                if (end > index + 1) {
                    flushText()
                    result += MarkdownInline.Code(text.substring(index + 1, end))
                    index = end + 1
                    continue
                }
            }

            if (current == '!' && index + 1 < text.length && text[index + 1] == '[') {
                val parsed = tryParseBracket(text, index + 1)
                if (parsed != null) {
                    flushText()
                    result += MarkdownInline.Image(parsed.label, parsed.target)
                    index = parsed.end
                    continue
                }
            }

            if (current == '[') {
                val parsed = tryParseBracket(text, index)
                if (parsed != null) {
                    flushText()
                    result += MarkdownInline.Link(parseInline(parsed.label), parsed.target)
                    index = parsed.end
                    continue
                }
            }

            if (current == '*' || current == '_') {
                val parsed = tryParseEmphasis(text, index, current)
                if (parsed != null) {
                    flushText()
                    result += parsed.inline
                    index = parsed.end
                    continue
                }
            }

            if (current == '~' && index + 1 < text.length && text[index + 1] == '~') {
                val contentStart = index + 2
                val end = findClosing(text, "~~", contentStart)
                if (end > contentStart) {
                    flushText()
                    result += MarkdownInline.Strikethrough(
                        parseInline(text.substring(contentStart, end))
                    )
                    index = end + 2
                    continue
                }
            }

            buffer.append(current)
            index++
        }

        flushText()
        return result
    }

    private fun tryParseEmphasis(
        text: String,
        index: Int,
        marker: Char
    ): ParsedInline? {
        val markerText = marker.toString()

        // ***bold italic*** / ___bold italic___
        val triple = markerText.repeat(3)
        if (text.startsWith(triple, index)) {
            val contentStart = index + 3
            val end = findClosing(text, triple, contentStart)
            if (end >= contentStart && emphasisOpeningAllowed(text, index, marker, 3)) {
                val inner = parseInline(text.substring(contentStart, end))
                return ParsedInline(
                    MarkdownInline.Strong(listOf(MarkdownInline.Emphasis(inner))),
                    end + 3
                )
            }
        }

        // **bold** / __bold__
        val double = markerText.repeat(2)
        if (text.startsWith(double, index)) {
            val contentStart = index + 2
            val end = findClosing(text, double, contentStart)
            if (end >= contentStart && emphasisOpeningAllowed(text, index, marker, 2)) {
                return ParsedInline(
                    MarkdownInline.Strong(parseInline(text.substring(contentStart, end))),
                    end + 2
                )
            }
        }

        // *italic* / _italic_
        if (emphasisOpeningAllowed(text, index, marker, 1)) {
            val contentStart = index + 1
            val end = findClosing(text, markerText, contentStart)
            if (end > contentStart) {
                return ParsedInline(
                    MarkdownInline.Emphasis(parseInline(text.substring(contentStart, end))),
                    end + 1
                )
            }
        }

        return null
    }

    private fun emphasisOpeningAllowed(
        text: String,
        index: Int,
        marker: Char,
        markerLength: Int
    ): Boolean {
        val contentStart = index + markerLength
        if (contentStart >= text.length) return false
        if (text[contentStart].isWhitespace()) return false
        if (marker == '_') {
            val before = text.getOrNull(index - 1)
            if (before != null && before.isLetterOrDigit()) return false
        }
        return true
    }

    private fun findClosing(text: String, marker: String, from: Int): Int {
        var searchFrom = from
        while (true) {
            val found = text.indexOf(marker, searchFrom)
            if (found < 0) return -1
            var backslashes = 0
            var cursor = found - 1
            while (cursor >= 0 && text[cursor] == '\\') {
                backslashes++
                cursor--
            }
            if (backslashes % 2 == 0) return found
            searchFrom = found + marker.length
        }
    }

    private fun tryParseBracket(text: String, openBracket: Int): ParsedBracket? {
        if (openBracket >= text.length || text[openBracket] != '[') return null
        val closeBracket = text.indexOf("](", openBracket + 1)
        if (closeBracket < 0) return null
        val closeParen = text.indexOf(')', closeBracket + 2)
        if (closeParen < 0) return null

        val label = text.substring(openBracket + 1, closeBracket)
        val target = text.substring(closeBracket + 2, closeParen)
            .trim()
            .removeSurrounding("<", ">")
        if (target.isEmpty()) return null

        return ParsedBracket(label, target, closeParen + 1)
    }

    private fun inlinePlainText(nodes: List<MarkdownInline>): String = buildString {
        nodes.forEach { node ->
            when (node) {
                is MarkdownInline.Text -> append(node.text)
                is MarkdownInline.Strong -> append(inlinePlainText(node.content))
                is MarkdownInline.Emphasis -> append(inlinePlainText(node.content))
                is MarkdownInline.Strikethrough -> append(inlinePlainText(node.content))
                is MarkdownInline.Code -> append(node.text)
                is MarkdownInline.Link ->
                    append(inlinePlainText(node.content).ifBlank { node.url })
                is MarkdownInline.Image -> Unit
            }
        }
    }

    private fun isHorizontalRule(trimmed: String): Boolean {
        val compact = trimmed.filterNot { it.isWhitespace() }
        if (compact.length < 3) return false
        return compact.all { it == '-' } ||
            compact.all { it == '*' } ||
            compact.all { it == '_' }
    }

    private fun uniqueAnchor(
        headingText: String,
        used: MutableMap<String, Int>
    ): String {
        val base = anchor(headingText)
        val seen = used.getOrDefault(base, 0)
        used[base] = seen + 1
        return if (seen == 0) base else "$base-$seen"
    }

    private data class ParsedBracket(
        val label: String,
        val target: String,
        val end: Int
    )

    private data class ParsedInline(
        val inline: MarkdownInline,
        val end: Int
    )
}
