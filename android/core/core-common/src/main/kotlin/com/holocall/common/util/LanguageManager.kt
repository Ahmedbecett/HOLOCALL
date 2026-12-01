package com.holocall.common.util

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.LocaleList
import android.os.Build
import java.util.Locale

/**
 * Per-app language selection ("all the languages of the world"):
 *  - default: follow the DEVICE language ("" = system);
 *  - picking a language applies it immediately and persists it.
 *
 * Uses the platform per-app locale API on Android 13+, and a config
 * override (attachBaseContext wrap) on older versions — this is what the
 * three activities call in their attachBaseContext.
 */
object LanguageManager {

    private const val PREFS = "holocall_settings"
    private const val KEY_LANG = "app_language"

    /** UI languages shipped in the APK. "" = follow device (default). */
    val SUPPORTED: List<Pair<String, String>> = listOf(
        "" to "🌐 System",
        "ar" to "العربية",
        "en" to "English",
        "fr" to "Français",
        "es" to "Español",
        "de" to "Deutsch",
        "pt" to "Português",
        "it" to "Italiano",
        "ru" to "Русский",
        "tr" to "Türkçe",
        "zh" to "中文",
        "ja" to "日本語",
        "ko" to "한국어",
        "hi" to "हिन्दी",
        "id" to "Bahasa Indonesia",
        "ur" to "اردو",
        "fa" to "فارسی",
        "am" to "አማርኛ",
    )

    fun selected(context: Context): String =
        prefs(context).getString(KEY_LANG, "") ?: ""

    fun setSelected(context: Context, code: String) {
        prefs(context).edit().putString(KEY_LANG, code).apply()
    }

    /** Wrap any activity base context with the chosen locale. */
    fun wrap(context: Context): Context {
        val code = selected(context)
        if (code.isBlank()) return context
        return runCatching {
            val locale = Locale.forLanguageTag(code)
            Locale.setDefault(locale)
            val config = context.resources.configuration
            val newConfig = android.content.res.Configuration(config)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                newConfig.setLocales(LocaleList(locale))
            } else {
                @Suppress("DEPRECATION")
                newConfig.locale = locale
            }
            ContextWrapper(context.createConfigurationContext(newConfig))
        }.getOrElse { context }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
