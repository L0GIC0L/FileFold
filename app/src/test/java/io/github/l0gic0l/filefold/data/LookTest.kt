package io.github.l0gic0l.filefold.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Test

class LookTest {
    /** What FileFold 1.5 saved. */
    private fun old(mode: String, source: String, seed: Int, style: String, black: Boolean): MutablePreferences = mutablePreferencesOf(
        stringPreferencesKey("theme_mode") to mode, stringPreferencesKey("color_source") to source, intPreferencesKey("seed_color") to seed,
        stringPreferencesKey("palette_style") to style, booleanPreferencesKey("pure_black") to black,
    )

    @Test
    fun startsWithWallpaperColors() {
        assertEquals(UiPrefs(), mutablePreferencesOf().look())
        assertEquals(true, UiPrefs().dynamicColor)
    }

    @Test
    fun remembersEverySetting() {
        val chosen = UiPrefs(
            theme = ThemeMode.DARK, dynamicColor = false, pureBlack = true, accent = AccentColor.CUSTOM, customHue = 75f, palette = PaletteStyle.MONO,
            contrast = Contrast.HIGH, corners = Corners.SHARP, motion = MotionStyle.SMOOTH, motionSpeed = MotionSpeed.FAST, reduceMotion = true,
        )
        assertEquals(chosen, mutablePreferencesOf().apply { setLook(chosen) }.look())
    }

    @Test
    fun replacesWhatItDoesNotKnow() {
        val saved = mutablePreferencesOf().apply { setLook(UiPrefs(corners = Corners.SHARP)) }
        saved[stringPreferencesKey("look_palette")] = "NEON"
        assertEquals(UiPrefs(corners = Corners.SHARP), saved.look())
    }

    @Test
    fun keepsTheThemeOfAnOlderVersion() {
        val look = old("DARK", "WALLPAPER", 0xFF3A5BA9.toInt(), "TONAL_SPOT", black = true).look()
        assertEquals(UiPrefs(theme = ThemeMode.DARK, pureBlack = true), look)
    }

    @Test
    fun turnsAnOlderColorIntoTheAccentOfTheSameHue() {
        val look = old("LIGHT", "CUSTOM", 0xFFFF0000.toInt(), "EXPRESSIVE", black = false).look()
        assertEquals(UiPrefs(theme = ThemeMode.LIGHT, dynamicColor = false, accent = AccentColor.CUSTOM, customHue = look.customHue, palette = PaletteStyle.PLAYFUL), look)
        // From the blue at 222 degrees back to red at 0.
        assertEquals(-222f, look.customHue, 1f)
    }

    @Test
    fun aNewChoiceWinsOverAnOlderOne() {
        val saved = old("DARK", "CUSTOM", 0xFFFF0000.toInt(), "MONOCHROME", black = true)
        saved.setLook(UiPrefs(theme = ThemeMode.LIGHT))
        assertEquals(UiPrefs(theme = ThemeMode.LIGHT), saved.look())
    }
}
