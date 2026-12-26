package com.example.dailyrecorder.data

/**
 * Fortune prompts are stored one per line in the txt files of the `fortune`
 * folder, so a single prompt can never hold a real line break: a new line
 * would become a second prompt. The two-character sequence backslash-n is
 * therefore used as an escape and expanded into a real line break wherever a
 * drawn fortune is displayed.
 *
 * The stored text keeps the escape, so a fortune drawn once always reads back
 * the same way and the prompt files stay one-prompt-per-line.
 */
object FortuneText {

    private const val LINE_BREAK_ESCAPE = "\\n"
    private const val LINE_BREAK = "\n"

    /** [text] with every `\n` escape replaced by a real line break. */
    fun withLineBreaks(text: String): String =
        text.replace(LINE_BREAK_ESCAPE, LINE_BREAK)
}
