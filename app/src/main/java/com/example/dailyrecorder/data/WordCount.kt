package com.example.dailyrecorder.data

import com.example.dailyrecorder.markdown.MarkdownParser

/**
 * Counts the characters that carry content in a diary.
 *
 * Every Chinese character and every English character counts as one, as do
 * digits. Whitespace, punctuation, Markdown markers, emoji and other symbols
 * are ignored.
 */
object WordCount {

    /** Counts [text] code point by code point. */
    fun count(text: String): Int {
        var total = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            if (isCountable(codePoint)) {
                total++
            }
            index += Character.charCount(codePoint)
        }
        return total
    }

    /**
     * Letters (including Chinese characters) and numbers count. Whitespace,
     * punctuation and symbols such as emoji do not.
     */
    private fun isCountable(codePoint: Int): Boolean = when (Character.getType(codePoint)) {
        Character.UPPERCASE_LETTER.toInt(),
        Character.LOWERCASE_LETTER.toInt(),
        Character.TITLECASE_LETTER.toInt(),
        Character.MODIFIER_LETTER.toInt(),
        Character.OTHER_LETTER.toInt(),
        Character.DECIMAL_DIGIT_NUMBER.toInt(),
        Character.LETTER_NUMBER.toInt(),
        Character.OTHER_NUMBER.toInt() -> true

        else -> false
    }

    /**
     * Counts the text a reader sees in [markdown], so formatting markers, image
     * file names and link targets do not inflate the result.
     */
    fun countMarkdown(markdown: String): Int = count(MarkdownParser.plainText(markdown))
}
