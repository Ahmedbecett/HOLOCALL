package com.holocall.design.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * User-selectable appearance: follow the phone, or force light / dark.
 *
 * Before this existed the app was hard-wired to dark (`HolocallTheme()` default
 * `useDarkTheme = true`) while the chat screen picked its own palette from the
 * system setting — the "some pages black, chat white" mix reported from the
 * device. Everything now reads one preference.
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromStored(raw: String?): ThemeMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

object ThemePreference {
    private const val PREFS_NAME = "holocall_appearance"
    private const val KEY_MODE = "theme_mode"

    /** Compose-observable current mode: changing it re-themes every screen live. */
    var mode: ThemeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    private var appContext: Context? = null

    /** Call once from the Application/Activity before composing. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val stored = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MODE, ThemeMode.SYSTEM.name)
        mode = ThemeMode.fromStored(stored)
    }

    fun setMode(context: Context, newMode: ThemeMode) {
        mode = newMode
        val ctx = context.applicationContext.also { appContext = it }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, newMode.name)
            .apply()
    }

    /** Resolves the actual rendering mode for the current system setting. */
    fun isDark(mode: ThemeMode, systemInDark: Boolean): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemInDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
}
