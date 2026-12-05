package com.mobiledabao.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemePreference(val label: String) {
    SYSTEM("System Default"),
    DARK("Dark"),
    LIGHT("Light")
}

data class AppSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val usbTimeoutMs: Int = 2000,
    val verboseLogging: Boolean = false
)

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("mobiledabao_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun setTheme(theme: ThemePreference) {
        prefs.edit().putString(KEY_THEME, theme.name).apply()
        _settings.value = load()
    }

    fun setUsbTimeoutMs(timeoutMs: Int) {
        val clamped = timeoutMs.coerceIn(500, 10_000)
        prefs.edit().putInt(KEY_USB_TIMEOUT, clamped).apply()
        _settings.value = load()
    }

    fun setVerboseLogging(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VERBOSE_LOGGING, enabled).apply()
        _settings.value = load()
    }

    private fun load(): AppSettings {
        val themeName = prefs.getString(KEY_THEME, ThemePreference.SYSTEM.name)
        val theme = ThemePreference.entries.firstOrNull { it.name == themeName } ?: ThemePreference.SYSTEM
        val timeout = prefs.getInt(KEY_USB_TIMEOUT, 2000)
        val verbose = prefs.getBoolean(KEY_VERBOSE_LOGGING, false)
        return AppSettings(
            themePreference = theme,
            usbTimeoutMs = timeout,
            verboseLogging = verbose
        )
    }

    companion object {
        private const val KEY_THEME = "theme_preference"
        private const val KEY_USB_TIMEOUT = "usb_timeout_ms"
        private const val KEY_VERBOSE_LOGGING = "verbose_logging"
    }
}
