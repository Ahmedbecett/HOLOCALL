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
    internal const val PREFS_NAME = "holocall_appearance"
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


/**
 * Messenger-style accents. One selection re-tints every screen (buttons,
 * bubbles, badges) because [HolocallColors] reads this snapshot state.
 */
enum class AccentTheme(val label: String) {
    BLUE("Blue"),
    PURPLE("Purple"),
    TEAL("Teal"),
    ROSE("Rose"),
    AMBER("Amber"),
    GREEN("Green");

    companion object {
        fun fromStored(raw: String?): AccentTheme =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BLUE
    }
}

/**
 * Type personality. Android's families fall back per-script, so Arabic stays
 * legible in every option; only the Latin face and the tracking change.
 */
enum class AppFontStyle(val label: String) {
    SYSTEM("Default"),
    SERIF("Serif"),
    MONO("Mono"),
    WIDE("Wide tracking");

    companion object {
        fun fromStored(raw: String?): AppFontStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

/** Avatar silhouette used across lists, chat headers and contact rows. */
enum class AvatarShape(val label: String) {
    CIRCLE("Circle"),
    ROUNDED("Rounded square"),
    SQUIRCLE("Squircle");

    companion object {
        fun fromStored(raw: String?): AvatarShape =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CIRCLE
    }
}

/** Accent, font and avatar shape — the rest of the "make it mine" surface. */
object AppearancePreference {
    private const val KEY_ACCENT = "accent_theme"
    private const val KEY_FONT = "font_style"
    private const val KEY_AVATAR = "avatar_shape"

    var accent: AccentTheme by mutableStateOf(AccentTheme.BLUE)
        private set

    var fontStyle: AppFontStyle by mutableStateOf(AppFontStyle.SYSTEM)
        private set

    var avatarShape: AvatarShape by mutableStateOf(AvatarShape.CIRCLE)
        private set

    fun init(context: Context) {
        val prefs = context.applicationContext
            .getSharedPreferences(ThemePreference.PREFS_NAME, Context.MODE_PRIVATE)
        accent = AccentTheme.fromStored(prefs.getString(KEY_ACCENT, null))
        fontStyle = AppFontStyle.fromStored(prefs.getString(KEY_FONT, null))
        avatarShape = AvatarShape.fromStored(prefs.getString(KEY_AVATAR, null))
    }

    fun setAccent(context: Context, value: AccentTheme) {
        accent = value
        prefs(context).edit().putString(KEY_ACCENT, value.name).apply()
    }

    fun setFontStyle(context: Context, value: AppFontStyle) {
        fontStyle = value
        prefs(context).edit().putString(KEY_FONT, value.name).apply()
    }

    fun setAvatarShape(context: Context, value: AvatarShape) {
        avatarShape = value
        prefs(context).edit().putString(KEY_AVATAR, value.name).apply()
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(ThemePreference.PREFS_NAME, Context.MODE_PRIVATE)
}
