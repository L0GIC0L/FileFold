package io.github.l0gic0l.filefold.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/*
 * The choices behind the Look and Motion pages of Settings. Each has a label for its button and,
 * where it scales something, the factor.
 */

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How colorful the theme is. It works on the accent colors and on wallpaper colors alike. */
enum class PaletteStyle(val label: String) { SOFT("Soft"), VIBRANT("Vibrant"), PLAYFUL("Playful"), MONO("Mono") }

/** How far text and outlines stand out from what is behind them. */
enum class Contrast(val label: String, val amount: Float) { NORMAL("Normal", 0f), MEDIUM("Medium", 0.5f), HIGH("High", 1f) }

/** Rounding of cards, tiles and buttons relative to the default. */
enum class Corners(val label: String, val factor: Float) { SHARP("Sharp", 0.25f), SOFT("Soft", 0.6f), ROUND("Round", 1f), EXTRA("Extra", 1.35f) }

/** Material's two motion schemes: one overshoots and settles, the other glides to a stop. */
enum class MotionStyle(val label: String) { BOUNCY("Bouncy"), SMOOTH("Smooth") }

/** Length of every animation relative to the default. */
enum class MotionSpeed(val label: String, val factor: Float) { SLOW("Slow", 1.7f), NORMAL("Normal", 1f), FAST("Fast", 0.6f) }

/**
 * Theme color when wallpaper colors are off: the default blue palette turned round the color wheel.
 * [CUSTOM] turns it by [UiPrefs.customHue] instead.
 */
enum class AccentColor(val label: String, val hueShift: Float) {
    BLUE("Blue", 0f), TEAL("Teal", -48f), GREEN("Green", -92f), ORANGE("Orange", 168f), ROSE("Rose", 118f), PURPLE("Purple", 50f),
    CYAN("Cyan", -28f), LIME("Lime", -130f), AMBER("Amber", -176f), RED("Red", 138f), PINK("Pink", 92f), CUSTOM("Custom", 0f),
}

/** What is chosen in Settings. */
data class UiPrefs(
    // Look
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** Black backgrounds in the dark theme. */
    val pureBlack: Boolean = false,
    val accent: AccentColor = AccentColor.BLUE,
    /** Degrees the default palette is turned by when [accent] is CUSTOM. */
    val customHue: Float = 0f,
    val palette: PaletteStyle = PaletteStyle.VIBRANT,
    val contrast: Contrast = Contrast.NORMAL,
    val corners: Corners = Corners.ROUND,
    // Motion
    val motion: MotionStyle = MotionStyle.BOUNCY,
    val motionSpeed: MotionSpeed = MotionSpeed.NORMAL,
    /** Turns off everything that moves only for its looks. */
    val reduceMotion: Boolean = false,
) {
    val accentHue: Float get() = if (accent == AccentColor.CUSTOM) customHue else accent.hueShift
}

/** The look saved in [this]. Something it cannot read, as from a later version, goes back to the default. */
fun Preferences.look(): UiPrefs {
    val d = oldLook()
    return UiPrefs(
        theme = choice("theme", d.theme), dynamicColor = this[flag("dynamicColor")] ?: d.dynamicColor, pureBlack = this[flag("pureBlack")] ?: d.pureBlack,
        accent = choice("accent", d.accent), customHue = this[customHueKey] ?: d.customHue,
        palette = choice("palette", d.palette), contrast = choice("contrast", d.contrast), corners = choice("corners", d.corners),
        motion = choice("motion", d.motion), motionSpeed = choice("motionSpeed", d.motionSpeed), reduceMotion = this[flag("reduceMotion")] ?: d.reduceMotion,
    )
}

fun MutablePreferences.setLook(p: UiPrefs) {
    for ((name, value) in listOf("theme" to p.theme, "accent" to p.accent, "palette" to p.palette, "contrast" to p.contrast, "corners" to p.corners, "motion" to p.motion, "motionSpeed" to p.motionSpeed)) {
        this[stringPreferencesKey(KEY + name)] = value.name
    }
    this[flag("dynamicColor")] = p.dynamicColor
    this[flag("pureBlack")] = p.pureBlack
    this[flag("reduceMotion")] = p.reduceMotion
    this[customHueKey] = p.customHue
}

/**
 * The look as FileFold 1.5 and earlier saved it, for whoever comes from there: a color of any kind and six palettes. The
 * color turns into the custom accent of the same hue, and each palette into the nearest one there is now.
 */
private fun Preferences.oldLook(): UiPrefs {
    val d = UiPrefs()
    val mode = this[stringPreferencesKey("theme_mode")] ?: return d
    val seed = this[intPreferencesKey("seed_color")] ?: OLD_SEED
    val look = d.copy(
        theme = ThemeMode.entries.firstOrNull { it.name == mode } ?: d.theme, pureBlack = this[booleanPreferencesKey("pure_black")] ?: false,
        accent = if (seed == OLD_SEED) AccentColor.BLUE else AccentColor.CUSTOM, customHue = hueOf(seed) - hueOf(OLD_SEED),
    )
    // With wallpaper colors the palette was not on offer.
    if (this[stringPreferencesKey("color_source")] != "CUSTOM") return look
    return look.copy(
        dynamicColor = false,
        palette = when (this[stringPreferencesKey("palette_style")]) {
            "VIBRANT", "FIDELITY" -> PaletteStyle.VIBRANT
            "EXPRESSIVE" -> PaletteStyle.PLAYFUL
            "MONOCHROME" -> PaletteStyle.MONO
            else -> PaletteStyle.SOFT
        },
    )
}

/** Where an ARGB color is on the color wheel, in degrees. */
private fun hueOf(argb: Int): Float {
    val r = (argb shr 16 and 0xFF).toFloat()
    val g = (argb shr 8 and 0xFF).toFloat()
    val b = (argb and 0xFF).toFloat()
    val max = maxOf(r, g, b)
    val delta = max - minOf(r, g, b)
    return when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta + 6f) % 6f)
        max == g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
}

/** The blue both the old and the new colors start from. */
private const val OLD_SEED = 0xFF3A5BA9.toInt()
private const val KEY = "look_"
private val customHueKey = floatPreferencesKey(KEY + "customHue")

private fun flag(name: String) = booleanPreferencesKey(KEY + name)

private inline fun <reified T : Enum<T>> Preferences.choice(name: String, default: T): T =
    this[stringPreferencesKey(KEY + name)]?.let { saved -> enumValues<T>().firstOrNull { it.name == saved } } ?: default
