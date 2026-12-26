package com.example.dailyrecorder.ui

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * App-only language switching. The locale is stored by AppCompat (framework
 * LocaleManager on Android 13+, AppCompat preferences below that) and the
 * default JVM locale is kept in sync so date formatting follows the UI.
 */
object LanguageHelper {

    const val CHINESE = "zh"
    const val ENGLISH = "en"

    fun localeFor(language: String): Locale =
        if (language == ENGLISH) Locale.ENGLISH else Locale.SIMPLIFIED_CHINESE

    fun currentLanguage(context: Context): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (!locales.isEmpty) {
            val language = locales.get(0)?.language
            if (language == CHINESE || language == ENGLISH) {
                return language
            }
        }

        // AppCompat may have applied an app locale before the static API is
        // readable; the activity resources are a reliable second source.
        val configured = context.resources.configuration.locales.get(0)?.language
        if (configured == CHINESE || configured == ENGLISH) {
            return configured
        }

        return if (Locale.getDefault().language.equals("en", true)) {
            ENGLISH
        } else {
            CHINESE
        }
    }

    fun syncDefaultLocale(context: Context) {
        Locale.setDefault(localeFor(currentLanguage(context)))
    }

    /**
     * Applies the language to the app. AppCompat recreates live activities, so
     * no manual restart is needed.
     */
    fun applyLanguage(language: String) {
        Locale.setDefault(localeFor(language))
        AppCompatDelegate.setApplicationLocales(
            LocaleListCompat.forLanguageTags(language)
        )
    }
}
