package com.example.dailyrecorder.ui

import android.graphics.Color
import com.example.dailyrecorder.R

/**
 * Seven mood levels.
 *
 * 1 deep red (worst), 2 red-orange, 3 amber, 4 white (calm),
 * 5 light green, 6 green, 7 deep green (best).
 */
object MoodPalette {

    val LEVELS: List<Int> = (1..7).toList()

    fun color(level: Int): Int = when (level) {
        1 -> 0xFFB3261E.toInt()
        2 -> 0xFFE05A2B.toInt()
        3 -> 0xFFF2B134.toInt()
        4 -> 0xFFFFFFFF.toInt()
        5 -> 0xFFB7DF8A.toInt()
        6 -> 0xFF4FAE55.toInt()
        7 -> 0xFF1B6B3A.toInt()
        else -> 0xFFFFFFFF.toInt()
    }

    fun textColor(level: Int): Int = when (level) {
        1, 2, 7 -> Color.WHITE
        else -> Color.BLACK
    }

    fun labelRes(level: Int): Int = when (level) {
        1 -> R.string.mood_1
        2 -> R.string.mood_2
        3 -> R.string.mood_3
        4 -> R.string.mood_4
        5 -> R.string.mood_5
        6 -> R.string.mood_6
        7 -> R.string.mood_7
        else -> R.string.mood_4
    }
}
