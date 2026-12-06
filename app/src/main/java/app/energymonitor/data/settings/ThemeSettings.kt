package app.energymonitor.data.settings

import android.content.Context
import app.energymonitor.domain.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Сховище вибраного режиму оформлення; у тестах підставляється простою реалізацією в пам'яті. */
interface ThemePreferences {
    fun load(): ThemeMode
    fun save(mode: ThemeMode)
}

class SharedPreferencesThemePreferences(context: Context) : ThemePreferences {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun load(): ThemeMode = ThemeMode.fromName(prefs.getString(KEY_MODE, null))

    override fun save(mode: ThemeMode) {
        // apply() пише на диск у фоні й не блокує інтерфейс; значення в пам'яті оновлюється одразу.
        prefs.edit().putString(KEY_MODE, mode.name).apply()
    }

    private companion object {
        const val FILE_NAME = "appearance"
        const val KEY_MODE = "theme_mode"
    }
}

/**
 * Поточний режим оформлення як потік: MainActivity підписана на нього, тож
 * перемикання на будь-якому екрані миттєво перефарбовує весь застосунок, а після
 * перезапуску режим читається з диска.
 */
class ThemeSettings(private val preferences: ThemePreferences) {
    private val _mode = MutableStateFlow(preferences.load())
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    fun set(mode: ThemeMode) {
        if (mode == _mode.value) return
        preferences.save(mode)
        _mode.value = mode
    }
}
