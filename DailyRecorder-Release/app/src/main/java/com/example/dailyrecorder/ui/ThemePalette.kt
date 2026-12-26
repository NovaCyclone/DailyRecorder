package com.example.dailyrecorder.ui

import android.graphics.Color
import java.util.Locale

/** Common toolbar colors and contrast helpers for the theme color setting. */
object ThemePalette {

    val COMMON_COLORS: List<Int> = listOf(
        0xFF5555BB.toInt(), // 靛紫（默认）
        0xFF3F5C54.toInt(), // 松柏绿
        0xFF2F5D8A.toInt(), // 靛蓝
        0xFF2F6F6A.toInt(), // 青绿
        0xFF3B6E8A.toInt(), // 钢蓝
        0xFF5B4B8A.toInt(), // 紫罗兰
        0xFF6A3F63.toInt(), // 梅子
        0xFF8A3B4A.toInt(), // 酒红
        0xFFA05A2C.toInt(), // 焦糖
        0xFF8A6D3B.toInt(), // 金棕
        0xFF26312C.toInt()  // 墨色
    )

    fun isLight(color: Int): Boolean = Color.luminance(color) > 0.5f

    fun contrastOn(color: Int): Int = if (isLight(color)) Color.BLACK else Color.WHITE

    fun hex(color: Int): String =
        String.format(Locale.US, "#%06X", color and 0xFFFFFF)
}
