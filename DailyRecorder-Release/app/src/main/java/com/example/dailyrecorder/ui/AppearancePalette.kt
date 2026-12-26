package com.example.dailyrecorder.ui

import android.content.Context
import com.example.dailyrecorder.data.MonetPaletteStore

/**
 * The common color candidates shown in the appearance screen and in the event
 * editor. Before "一键莫奈取色" runs these are the built-in lists; afterwards
 * each role offers the colors extracted from the background picture.
 */
object AppearancePalette {

    val DEFAULT_BORDER_COLORS: List<Int> = listOf(
        0xFF5555BB.toInt(), // 靛紫（默认）
        0xFFE7E1D6.toInt(), // 米灰
        0xFFD9D2C5.toInt(), // 暖灰
        0xFFCBD8D2.toInt(), // 苔绿
        0xFFD2DFEA.toInt(), // 雾蓝
        0xFFE0D8EE.toInt(), // 淡紫
        0xFFEEDCE0.toInt(), // 藕粉
        0xFFEDE3C7.toInt(), // 麦色
        0xFFD6E6E2.toInt(), // 青瓷
        0xFFDCE1E4.toInt(), // 灰白
        0xFFA9A296.toInt()  // 深灰
    )

    val DEFAULT_SUBTITLE_COLORS: List<Int> = listOf(
        0xFF5555BB.toInt(), // 靛紫（默认）
        0xFFB97B4B.toInt(), // 陶土
        0xFF8A6D3B.toInt(), // 金棕
        0xFF6E7A74.toInt(), // 灰绿
        0xFF4E6E62.toInt(), // 松绿
        0xFF5B7A8A.toInt(), // 钢蓝
        0xFF806B8A.toInt(), // 紫灰
        0xFF8A5B62.toInt(), // 梅子
        0xFFA05A2C.toInt(), // 焦糖
        0xFF5C6B7A.toInt(), // 岩蓝
        0xFF7A6A4F.toInt()  // 卡其
    )

    val DEFAULT_LIGHT_COLORS: List<Int> = listOf(
        0xFF9999FF.toInt(), // 淡靛（默认）
        0xFFD8D8FF.toInt(), // 雾紫
        0xFFE3F2FD.toInt(), // 天蓝
        0xFFE8F5E9.toInt(), // 薄荷
        0xFFFFF3E0.toInt(), // 奶油
        0xFFF3E5F5.toInt(), // 淡紫
        0xFFFFEBEE.toInt(), // 淡粉
        0xFFFFF8E1.toInt(), // 淡黄
        0xFFE0F2F1.toInt(), // 青瓷
        0xFFECEFF1.toInt()  // 灰白
    )

    val DEFAULT_DARK_COLORS: List<Int> = listOf(
        0xFF5555BB.toInt(), // 靛紫（默认）
        0xFF333366.toInt(), // 深靛
        0xFF3F5C54.toInt(), // 松柏绿
        0xFF2F5D8A.toInt(), // 靛蓝
        0xFF4A3B6B.toInt(), // 深紫
        0xFF6A3F63.toInt(), // 梅子
        0xFF8A3B4A.toInt(), // 酒红
        0xFF2B4A5A.toInt(), // 深海蓝
        0xFF26312C.toInt(), // 墨色
        0xFF3A3A3A.toInt()  // 炭灰
    )

    fun themeColors(context: Context): List<Int> = MonetPaletteStore.colors(
        context,
        MonetPaletteStore.Role.THEME,
        ThemePalette.COMMON_COLORS
    )

    fun borderColors(context: Context): List<Int> = MonetPaletteStore.colors(
        context,
        MonetPaletteStore.Role.BORDER,
        DEFAULT_BORDER_COLORS
    )

    fun subtitleColors(context: Context): List<Int> = MonetPaletteStore.colors(
        context,
        MonetPaletteStore.Role.SUBTITLE,
        DEFAULT_SUBTITLE_COLORS
    )

    fun cardColors(context: Context): List<Int> = MonetPaletteStore.colors(
        context,
        MonetPaletteStore.Role.CARD,
        PreviewPalette.COMMON_COLORS
    )

    fun eventColors(context: Context): List<Int> = MonetPaletteStore.colors(
        context,
        MonetPaletteStore.Role.EVENT,
        ThemePalette.COMMON_COLORS
    )

    fun lightColors(context: Context): List<Int> = MonetPaletteStore.colors(
        context,
        MonetPaletteStore.Role.LIGHT,
        DEFAULT_LIGHT_COLORS
    )

    fun darkColors(context: Context): List<Int> = MonetPaletteStore.colors(
        context,
        MonetPaletteStore.Role.DARK,
        DEFAULT_DARK_COLORS
    )
}
