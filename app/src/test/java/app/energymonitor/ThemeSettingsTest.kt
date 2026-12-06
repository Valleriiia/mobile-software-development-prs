package app.energymonitor

import app.energymonitor.data.settings.ThemeSettings
import app.energymonitor.domain.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeSettingsTest {

    @Test
    fun `на першому запуску тема системна`() {
        assertEquals(ThemeMode.SYSTEM, ThemeSettings(InMemoryThemePreferences()).mode.value)
    }

    @Test
    fun `вибір зберігається і відновлюється після перезапуску`() {
        val prefs = InMemoryThemePreferences()
        ThemeSettings(prefs).set(ThemeMode.DARK)

        val afterRestart = ThemeSettings(prefs)

        assertEquals(ThemeMode.DARK, afterRestart.mode.value)
    }

    @Test
    fun `повторний вибір того самого режиму не пише на диск`() {
        val prefs = InMemoryThemePreferences(ThemeMode.LIGHT)
        val settings = ThemeSettings(prefs)

        settings.set(ThemeMode.LIGHT)
        settings.set(ThemeMode.DARK)
        settings.set(ThemeMode.DARK)

        assertEquals(1, prefs.saves)
        assertEquals(ThemeMode.DARK, settings.mode.value)
    }

    @Test
    fun `режим одразу видно підписникам потоку`() {
        val settings = ThemeSettings(InMemoryThemePreferences())
        settings.set(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, settings.mode.value)
    }
}
