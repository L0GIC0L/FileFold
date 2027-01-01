package io.github.l0gic0l.filefold.ui.settings

import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.l0gic0l.filefold.BuildConfig
import io.github.l0gic0l.filefold.core.AutoSortMode
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.core.SortGroup
import io.github.l0gic0l.filefold.core.Trash
import io.github.l0gic0l.filefold.data.AccentColor
import io.github.l0gic0l.filefold.data.AppSettings
import io.github.l0gic0l.filefold.data.Contrast
import io.github.l0gic0l.filefold.data.Corners
import io.github.l0gic0l.filefold.data.MotionSpeed
import io.github.l0gic0l.filefold.data.MotionStyle
import io.github.l0gic0l.filefold.data.PaletteStyle
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.data.ThemeMode
import io.github.l0gic0l.filefold.data.UiPrefs

/** One setting. The search looks through [title] and [words]. */
internal class SettingRow(val title: String, val words: String, val content: @Composable () -> Unit)

internal class SettingGroup(val title: String?, val rows: List<SettingRow>)

/**
 * One page of Settings: groups of rows, under a [preview] that shows what they do. [turn] is how far
 * round the color wheel the page's colors are from the theme's own.
 */
internal class SettingPage(
    val id: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val turn: Float,
    val preview: (@Composable () -> Unit)? = null,
    val groups: List<SettingGroup>,
)

/** What the rows ask of the screen they are on. */
internal class SettingsActions(
    /** Changes something in the saved settings. */
    val save: (suspend SettingsRepository.() -> Unit) -> Unit = {},
    /** Opens the colors to choose from for a kind of file. */
    val pickColor: (FileKind) -> Unit = {},
    val reset: () -> Unit = {},
)

private class Rows(private val act: SettingsActions) {
    val list = mutableListOf<SettingRow>()

    fun look(change: UiPrefs.() -> UiPrefs) = act.save { changeLook(change) }

    fun row(title: String, words: String = "", content: @Composable () -> Unit) {
        list += SettingRow(title, words, content)
    }

    fun switch(title: String, subtitle: String?, icon: ImageVector, on: Boolean, enabled: Boolean = true, set: suspend SettingsRepository.(Boolean) -> Unit) =
        row(title, subtitle.orEmpty()) { SwitchRow(title, subtitle, icon, on, enabled) { v -> act.save { set(v) } } }

    fun <T> choice(
        title: String, icon: ImageVector, options: List<T>, current: T, label: (T) -> String,
        subtitle: String? = null, icons: List<ImageVector>? = null, set: suspend SettingsRepository.(T) -> Unit,
    ) = row(title, subtitle.orEmpty() + " " + options.joinToString(" ", transform = label)) {
        ChoiceRow(title, subtitle, icon, options.map(label), options.indexOf(current), icons) { i -> act.save { set(options[i]) } }
    }

    fun action(title: String, subtitle: String?, icon: ImageVector, onClick: () -> Unit) = row(title, subtitle.orEmpty()) { ActionRow(title, subtitle, icon, onClick) }
}

/** Every page with the current values, built again whenever one of them changes. */
internal fun settingsPages(settings: AppSettings, act: SettingsActions): List<SettingPage> {
    fun group(title: String? = null, build: Rows.() -> Unit) = SettingGroup(title, Rows(act).apply(build).list)
    // Wallpaper colors came with Android 12.
    val hasWallpaper = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val p = settings.look
    val sorting = settings.autoSort
    return listOf(
        SettingPage(
            "look", "Look", "Theme, colors, contrast and corners", Icons.Rounded.Palette, 112f, { LookPreview() },
            listOf(
                group("Color") {
                    choice("Theme", Icons.Rounded.BrightnessMedium, ThemeMode.entries, p.theme, { it.name.lowercase().replaceFirstChar(Char::uppercase) },
                        icons = listOf(Icons.Rounded.BrightnessMedium, Icons.Rounded.LightMode, Icons.Rounded.DarkMode)) { changeLook { copy(theme = it) } }
                    if (hasWallpaper) switch("Dynamic color", "Colors from your wallpaper", Icons.Rounded.Wallpaper, p.dynamicColor) { changeLook { copy(dynamicColor = it) } }
                    row("Accent color", AccentColor.entries.joinToString(" ") { it.label } + " hue") {
                        AccentRow(p.accent, p.customHue, enabled = !(p.dynamicColor && hasWallpaper), onPick = { a -> look { copy(accent = a) } }, onHue = { h -> look { copy(customHue = h) } })
                    }
                    choice("Palette", Icons.Rounded.ColorLens, PaletteStyle.entries, p.palette, PaletteStyle::label, "How colorful everything is") { changeLook { copy(palette = it) } }
                    choice("Contrast", Icons.Rounded.Contrast, Contrast.entries, p.contrast, Contrast::label) { changeLook { copy(contrast = it) } }
                    switch("Pure black", "Black background in the dark theme", Icons.Rounded.InvertColors, p.pureBlack) { changeLook { copy(pureBlack = it) } }
                },
                group("Shapes") { choice("Corners", Icons.Rounded.RoundedCorner, Corners.entries, p.corners, Corners::label) { changeLook { copy(corners = it) } } },
                group("File icons") {
                    switch("Blend with theme", "Turns the color of every kind of file a little toward the theme's", Icons.Rounded.Colorize, settings.iconColors.harmonize) { setIconHarmonize(it) }
                    row("Colors by type", "Tap a type to choose its color " + FileKind.entries.joinToString(" ") { it.label }) {
                        KindColorsRow(settings.iconColors, onPick = act.pickColor, onReset = { act.save { resetIconColors() } })
                    }
                },
            ),
        ),
        SettingPage(
            "motion", "Motion", "Springs, their speed, and less of it all", Icons.Rounded.Animation, 45f, { MotionPreview(p) },
            listOf(
                group {
                    choice("Movement", Icons.Rounded.Gesture, MotionStyle.entries, p.motion, MotionStyle::label, "Springs that overshoot, or glide to a stop") { changeLook { copy(motion = it) } }
                    choice("Speed", Icons.Rounded.Speed, MotionSpeed.entries, p.motionSpeed, MotionSpeed::label) { changeLook { copy(motionSpeed = it) } }
                    switch("Reduce motion", "Turns off everything that moves only for its looks", Icons.Rounded.Animation, p.reduceMotion) { changeLook { copy(reduceMotion = it) } }
                },
            ),
        ),
        SettingPage(
            "files", "Files and folders", "What the lists show, and the trash", Icons.Rounded.Folder, 0f,
            groups = listOf(
                group("Lists") {
                    switch("Grid view", "Files as tiles instead of a list", Icons.Rounded.GridView, settings.gridView) { setGridView(it) }
                    switch("Thumbnails", "Pictures, video frames, PDF pages and covers of music and books instead of type icons", Icons.Rounded.Image, settings.showThumbnails) { setShowThumbnails(it) }
                    switch("Folders first", "Folders above files", Icons.Rounded.FolderCopy, settings.sort.foldersFirst) { setSort(settings.sort.copy(foldersFirst = it)) }
                    switch("Show hidden files", "Files and folders whose names start with a dot", Icons.Rounded.Visibility, settings.showHidden) { setShowHidden(it) }
                },
                group("Deleting") {
                    switch("Trash", "Keep deleted items for ${Trash.KEEP_DAYS} days so they can be restored", Icons.Rounded.Delete, settings.useTrash) { setUseTrash(it) }
                },
            ),
        ),
        SettingPage(
            "editor", "Text editor", "Line wrapping, line numbers and text size", Icons.Rounded.EditNote, -40f,
            groups = listOf(
                group {
                    switch("Word wrap", "Wrap long lines to fit the screen", Icons.AutoMirrored.Rounded.WrapText, settings.editorWordWrap) { setEditorWordWrap(it) }
                    switch("Line numbers", null, Icons.Rounded.FormatListNumbered, settings.editorLineNumbers) { setEditorLineNumbers(it) }
                    row("Text size", "font") { TextSizeRow(settings.editorFontSize) { size -> act.save { setEditorFontSize(size) } } }
                },
            ),
        ),
        SettingPage(
            "sort", "Auto-sort", "Which folders it sorts files into", Icons.AutoMirrored.Rounded.DriveFileMove, -90f,
            groups = listOf(
                group {
                    choice("Sort by", Icons.AutoMirrored.Rounded.Sort, AutoSortMode.entries, sorting.mode, AutoSortMode::label, sorting.mode.description) { setAutoSort(sorting.copy(mode = it)) }
                    switch("Include hidden files", null, Icons.Rounded.Visibility, sorting.includeHidden) { setAutoSort(sorting.copy(includeHidden = it)) }
                    row("Move folders too", "Tidy sub-folders into one folder. Folder for folders") { MoveFoldersRow(sorting) { act.save { setAutoSort(it) } } }
                },
                group("Folders by type") {
                    row("Folder names", SortGroup.entries.joinToString(" ") { g -> g.kinds.joinToString(" ") { it.label } }) { SortFoldersRow(sorting) { act.save { setAutoSort(it) } } }
                },
            ),
        ),
        SettingPage(
            "default", "Default file manager", "Open folders and files from other apps here", Icons.AutoMirrored.Rounded.OpenInNew, 160f,
            groups = listOf(
                group {
                    row("How it works", "default open with always") {
                        RowFrame("How it works", "Android has no single setting for this: each kind of item opens in the app you chose for it. Tap Set, then pick FileFold and tap “Always”.", Icons.Rounded.Info)
                    }
                    defaultAppKinds.forEach { kind -> row(kind.title, "default open with") { DefaultAppRow(kind) } }
                },
            ),
        ),
        SettingPage(
            "about", "About and reset", "The version, or start afresh", Icons.Rounded.Info, 20f,
            groups = listOf(
                group {
                    row("FileFold ${BuildConfig.VERSION_NAME}", "version about") { RowFrame("FileFold ${BuildConfig.VERSION_NAME}", "A Material You file explorer for foldables", Icons.Rounded.Info) }
                    action("Reset settings", "Everything in Settings back to its default. $STAYS", Icons.Rounded.SettingsBackupRestore, act.reset)
                },
            ),
        ),
    )
}

internal const val STAYS = "Your files, favourites, network drives and tabs stay."
