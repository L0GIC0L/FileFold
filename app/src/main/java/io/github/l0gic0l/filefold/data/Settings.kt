package io.github.l0gic0l.filefold.data

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.l0gic0l.filefold.core.AutoSortConfig
import io.github.l0gic0l.filefold.core.AutoSortMode
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.core.GroupRule
import io.github.l0gic0l.filefold.core.SortGroup
import io.github.l0gic0l.filefold.core.SortOptions
import io.github.l0gic0l.filefold.remote.RemoteServer
import io.github.l0gic0l.filefold.remote.ServerCodec
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark") }

/** Where the app's colours come from. */
enum class ColorSource(val label: String) { WALLPAPER("Wallpaper"), CUSTOM("Custom colour") }

/** How a custom colour is spread into a full Material scheme (the same styles Android offers for wallpapers). */
enum class PaletteStyle(val label: String) {
    TONAL_SPOT("Tonal"),
    VIBRANT("Vibrant"),
    EXPRESSIVE("Expressive"),
    FIDELITY("Faithful"),
    NEUTRAL("Neutral"),
    MONOCHROME("Monochrome"),
}

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val source: ColorSource = ColorSource.WALLPAPER,
    /** ARGB seed for [ColorSource.CUSTOM], and the fallback on devices without wallpaper colours. */
    val seed: Int = DEFAULT_SEED,
    val style: PaletteStyle = PaletteStyle.TONAL_SPOT,
    /** True black backgrounds in the dark theme, kind to OLED screens. */
    val pureBlack: Boolean = false,
) {
    companion object {
        const val DEFAULT_SEED: Int = 0xFF3A5BA9.toInt()
    }
}

data class IconColorSettings(
    /** Nudge every file colour toward the theme's, so they sit together (Material colour harmonisation). */
    val harmonize: Boolean = true,
    /** Colours chosen by the user, as ARGB, replacing the defaults for those kinds. */
    val custom: Map<FileKind, Int> = emptyMap(),
)

data class AppSettings(
    val sort: SortOptions = SortOptions(),
    val showHidden: Boolean = false,
    val gridView: Boolean = false,
    val editorWordWrap: Boolean = true,
    val editorLineNumbers: Boolean = true,
    val editorFontSize: Float = 14f,
    val theme: ThemeSettings = ThemeSettings(),
    val iconColors: IconColorSettings = IconColorSettings(),
    val autoSort: AutoSortConfig = AutoSortConfig(),
    /** Deleting moves items to the trash, where they stay for 30 days. */
    val useTrash: Boolean = true,
    /** Show pictures and video frames in place of type icons. */
    val showThumbnails: Boolean = true,
    /** Folders pinned to the navigation drawer, as absolute paths. */
    val favorites: List<String> = emptyList(),
)

/** One pane's open tabs as saved strings (see Location.encode) and which one was active. */
data class SavedPane(val tabs: List<String>, val active: Int)

/** The open panes (two in split view) and which one had focus. */
data class SavedTabs(val panes: List<SavedPane>, val focused: Int)

private val Context.dataStore by preferencesDataStore(name = "settings")

/** User preferences, persisted with DataStore so they survive restarts. */
class SettingsRepository(private val context: Context) {

    companion object {
        /** Split view shows at most two panes. */
        const val MAX_PANES = 2
    }

    private object Keys {
        val sortBy = stringPreferencesKey("sort_by")
        val sortAscending = booleanPreferencesKey("sort_ascending")
        val foldersFirst = booleanPreferencesKey("folders_first")
        val showHidden = booleanPreferencesKey("show_hidden")
        val gridView = booleanPreferencesKey("grid_view")
        val wordWrap = booleanPreferencesKey("editor_word_wrap")
        val lineNumbers = booleanPreferencesKey("editor_line_numbers")
        val fontSize = floatPreferencesKey("editor_font_size")
        val useTrash = booleanPreferencesKey("use_trash")
        val showThumbnails = booleanPreferencesKey("show_thumbnails")
        val favorites = stringPreferencesKey("favorites")
        // The first pane keeps the keys used before split view existed, so old tabs come back.
        fun tabs(pane: Int) = stringPreferencesKey(if (pane == 0) "tabs" else "tabs_${pane + 1}")
        fun activeTab(pane: Int) = intPreferencesKey(if (pane == 0) "active_tab" else "active_tab_${pane + 1}")
        val focusedPane = intPreferencesKey("focused_pane")
        val networkDrives = stringPreferencesKey("network_drives")

        val themeMode = stringPreferencesKey("theme_mode")
        val colorSource = stringPreferencesKey("color_source")
        val seed = intPreferencesKey("seed_color")
        val paletteStyle = stringPreferencesKey("palette_style")
        val pureBlack = booleanPreferencesKey("pure_black")

        val iconHarmonize = booleanPreferencesKey("icon_harmonize")
        fun iconColor(kind: FileKind) = intPreferencesKey("icon_color_${kind.name.lowercase()}")

        val sortMode = stringPreferencesKey("autosort_mode")
        val sortHidden = booleanPreferencesKey("autosort_hidden")
        val sortMoveFolders = booleanPreferencesKey("autosort_move_folders")
        val sortFoldersTarget = stringPreferencesKey("autosort_folders_target")
        fun groupEnabled(group: SortGroup) = booleanPreferencesKey("autosort_${group.name.lowercase()}_enabled")
        fun groupFolder(group: SortGroup) = stringPreferencesKey("autosort_${group.name.lowercase()}_folder")
    }

    private inline fun <reified T : Enum<T>> Preferences.enum(key: Preferences.Key<String>, default: T): T =
        this[key]?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val d = AppSettings()
        AppSettings(
            sort = SortOptions(
                by = prefs.enum(Keys.sortBy, d.sort.by),
                ascending = prefs[Keys.sortAscending] ?: d.sort.ascending,
                foldersFirst = prefs[Keys.foldersFirst] ?: d.sort.foldersFirst,
            ),
            showHidden = prefs[Keys.showHidden] ?: d.showHidden,
            gridView = prefs[Keys.gridView] ?: d.gridView,
            editorWordWrap = prefs[Keys.wordWrap] ?: d.editorWordWrap,
            editorLineNumbers = prefs[Keys.lineNumbers] ?: d.editorLineNumbers,
            editorFontSize = prefs[Keys.fontSize] ?: d.editorFontSize,
            theme = ThemeSettings(
                mode = prefs.enum(Keys.themeMode, d.theme.mode),
                source = prefs.enum(Keys.colorSource, d.theme.source),
                seed = prefs[Keys.seed] ?: d.theme.seed,
                style = prefs.enum(Keys.paletteStyle, d.theme.style),
                pureBlack = prefs[Keys.pureBlack] ?: d.theme.pureBlack,
            ),
            iconColors = IconColorSettings(
                harmonize = prefs[Keys.iconHarmonize] ?: d.iconColors.harmonize,
                custom = FileKind.entries.mapNotNull { kind -> prefs[Keys.iconColor(kind)]?.let { kind to it } }.toMap(),
            ),
            autoSort = AutoSortConfig(
                mode = prefs.enum(Keys.sortMode, d.autoSort.mode),
                groups = SortGroup.entries.associateWith { group ->
                    GroupRule(
                        enabled = prefs[Keys.groupEnabled(group)] ?: true,
                        folder = prefs[Keys.groupFolder(group)] ?: group.defaultFolder,
                    )
                },
                moveFolders = prefs[Keys.sortMoveFolders] ?: d.autoSort.moveFolders,
                foldersTarget = prefs[Keys.sortFoldersTarget] ?: d.autoSort.foldersTarget,
                includeHidden = prefs[Keys.sortHidden] ?: d.autoSort.includeHidden,
            ),
            useTrash = prefs[Keys.useTrash] ?: d.useTrash,
            showThumbnails = prefs[Keys.showThumbnails] ?: d.showThumbnails,
            favorites = prefs[Keys.favorites]?.split('\n')?.filter { it.isNotEmpty() }.orEmpty(),
        )
    }

    /** Kept apart from [settings] so that saving tabs on every navigation does not re-emit settings. */
    val savedTabs: Flow<SavedTabs> = context.dataStore.data.map { prefs ->
        val panes = (0 until MAX_PANES).map { pane ->
            SavedPane(prefs[Keys.tabs(pane)]?.split('\n')?.filter { it.isNotEmpty() }.orEmpty(), prefs[Keys.activeTab(pane)] ?: 0)
        }.filter { it.tabs.isNotEmpty() }
        SavedTabs(panes, prefs[Keys.focusedPane] ?: 0)
    }

    /** Saved network drives, passwords decrypted. Kept apart from [settings] like the tabs. */
    val networkDrives: Flow<List<RemoteServer>> = context.dataStore.data.map { prefs ->
        ServerCodec.decode(prefs[Keys.networkDrives].orEmpty(), SecretBox::open)
    }.flowOn(Dispatchers.IO) // Decrypting the passwords is a call into the system's key store.

    /** Adds [server], or replaces the saved drive with the same id. */
    suspend fun saveNetworkDrive(server: RemoteServer) = editDrives { drives ->
        if (drives.any { it.id == server.id }) drives.map { if (it.id == server.id) server else it } else drives + server
    }

    suspend fun removeNetworkDrive(id: String) = editDrives { drives -> drives.filterNot { it.id == id } }

    /** Remembers the identity a drive's server presented the first time (see [RemoteServer.fingerprint]). */
    suspend fun setDriveFingerprint(id: String, fingerprint: String) = editDrives { drives ->
        drives.map { if (it.id == id) it.copy(fingerprint = fingerprint) else it }
    }

    private suspend fun editDrives(change: (List<RemoteServer>) -> List<RemoteServer>) = edit { prefs ->
        val drives = ServerCodec.decode(prefs[Keys.networkDrives].orEmpty(), SecretBox::open)
        prefs[Keys.networkDrives] = ServerCodec.encode(change(drives), SecretBox::seal)
    }

    suspend fun setTabs(panes: List<SavedPane>, focused: Int) = edit {
        for (pane in 0 until MAX_PANES) {
            val saved = panes.getOrNull(pane)
            if (saved == null) {
                it.remove(Keys.tabs(pane))
                it.remove(Keys.activeTab(pane))
            } else {
                it[Keys.tabs(pane)] = saved.tabs.joinToString("\n")
                it[Keys.activeTab(pane)] = saved.active
            }
        }
        it[Keys.focusedPane] = focused
    }

    suspend fun setSort(sort: SortOptions) = edit {
        it[Keys.sortBy] = sort.by.name
        it[Keys.sortAscending] = sort.ascending
        it[Keys.foldersFirst] = sort.foldersFirst
    }

    suspend fun setShowHidden(value: Boolean) = edit { it[Keys.showHidden] = value }
    suspend fun setGridView(value: Boolean) = edit { it[Keys.gridView] = value }
    suspend fun setUseTrash(value: Boolean) = edit { it[Keys.useTrash] = value }
    suspend fun setShowThumbnails(value: Boolean) = edit { it[Keys.showThumbnails] = value }
    suspend fun setFavorites(paths: List<String>) = edit { it[Keys.favorites] = paths.distinct().joinToString("\n") }
    suspend fun setEditorWordWrap(value: Boolean) = edit { it[Keys.wordWrap] = value }
    suspend fun setEditorLineNumbers(value: Boolean) = edit { it[Keys.lineNumbers] = value }
    suspend fun setEditorFontSize(value: Float) = edit { it[Keys.fontSize] = value.coerceIn(8f, 32f) }

    suspend fun setTheme(theme: ThemeSettings) = edit {
        it[Keys.themeMode] = theme.mode.name
        it[Keys.colorSource] = theme.source.name
        it[Keys.seed] = theme.seed
        it[Keys.paletteStyle] = theme.style.name
        it[Keys.pureBlack] = theme.pureBlack
    }

    suspend fun setIconHarmonize(value: Boolean) = edit { it[Keys.iconHarmonize] = value }

    /** Sets a file kind's colour, or goes back to the default with null. */
    suspend fun setIconColor(kind: FileKind, argb: Int?) = edit {
        if (argb == null) it.remove(Keys.iconColor(kind)) else it[Keys.iconColor(kind)] = argb
    }

    suspend fun resetIconColors() = edit { prefs -> FileKind.entries.forEach { prefs.remove(Keys.iconColor(it)) } }

    suspend fun setAutoSort(config: AutoSortConfig) = edit {
        it[Keys.sortMode] = config.mode.name
        it[Keys.sortHidden] = config.includeHidden
        it[Keys.sortMoveFolders] = config.moveFolders
        it[Keys.sortFoldersTarget] = config.foldersTarget
        SortGroup.entries.forEach { group ->
            val rule = config.rule(group)
            it[Keys.groupEnabled(group)] = rule.enabled
            it[Keys.groupFolder(group)] = rule.folder
        }
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }
}

/** The saved settings, or null for the moment before they have been read. */
@Composable
fun rememberAppSettings(): AppSettings? {
    val context = LocalContext.current.applicationContext
    val settings = remember { SettingsRepository(context).settings }
    return settings.collectAsStateWithLifecycle<AppSettings?>(initialValue = null).value
}
