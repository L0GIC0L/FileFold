package io.github.l0gic0l.filefold.ui

import android.app.Application
import android.os.Environment
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.data.AccentColor
import io.github.l0gic0l.filefold.data.AppSettings
import io.github.l0gic0l.filefold.data.Corners
import io.github.l0gic0l.filefold.data.PaletteStyle
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.data.ThemeMode
import io.github.l0gic0l.filefold.data.UiPrefs
import io.github.l0gic0l.filefold.ui.adaptive.Fold
import io.github.l0gic0l.filefold.ui.adaptive.LocalFold
import io.github.l0gic0l.filefold.ui.browser.BrowserViewModel
import io.github.l0gic0l.filefold.ui.browser.Location
import io.github.l0gic0l.filefold.ui.detail.DetailTarget
import io.github.l0gic0l.filefold.ui.settings.FileFoldSettings
import io.github.l0gic0l.filefold.ui.theme.FileFoldTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The app on made-up files. With -Proborazzi.test.record=true it leaves pictures in src/test/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class AppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val repo by lazy { SettingsRepository(compose.activity.application) }
    private val saved: AppSettings get() = runBlocking { repo.settings.first() }

    private fun prepare(prefs: UiPrefs) = runBlocking {
        // The settings outlive a test, and with them its favourites and the folders it had open.
        repo.reset()
        repo.setTabs(emptyList(), 0)
        repo.setFavorites(emptyList())
        repo.changeLook { prefs }
    }

    private fun until(done: () -> Boolean) {
        compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); done() }
        compose.waitForIdle()
    }

    private fun openApp(prefs: UiPrefs = LIGHT): BrowserViewModel {
        writeSampleFiles()
        prepare(prefs)
        // A factory of its own: the usual one keeps the Application of the first test for all of them.
        val model = ViewModelProvider(compose.activity, viewModelFactory { initializer { BrowserViewModel(compose.activity.application) } })[BrowserViewModel::class.java]
        compose.setContent { FileFoldTheme(prefs) { Surface(color = MaterialTheme.colorScheme.background) { FileFoldApp(model) } } }
        until { !model.recentFiles.isNullOrEmpty() }
        return model
    }

    private fun openSettings(prefs: UiPrefs = LIGHT, fold: Fold = Fold()) {
        prepare(prefs)
        compose.setContent {
            val settings by repo.settings.collectAsState(AppSettings(look = prefs))
            CompositionLocalProvider(LocalFold provides fold) {
                FileFoldTheme(settings.look, settings.iconColors) { FileFoldSettings(settings, repo, onBack = {}) }
            }
        }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onAllNodesWithText(text).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }.also { compose.waitForIdle() }

    private fun picture(name: String) = captureScreenRoboImage("src/test/screenshots/$name.png")

    private fun tour(name: String, prefs: UiPrefs) {
        val model = openApp(prefs)
        picture("$name-home")
        compose.runOnUiThread { model.openPlace(File(Environment.getExternalStorageDirectory(), "Documents").path) }
        until { model.items.isNotEmpty() }
        picture("$name-folder")
    }

    private fun settingsTour(name: String, prefs: UiPrefs) {
        openSettings(prefs)
        picture("$name-settings")
        tap("Look")
        picture("$name-look")
        back()
        tap("Auto-sort")
        picture("$name-sort")
    }

    @Test fun lightFiles() = tour("light", LIGHT)

    @Test fun darkFiles() = tour("dark", DARK)

    @Test fun anotherFiles() = tour("another", ANOTHER)

    @Test fun lightSettings() = settingsTour("light", LIGHT)

    @Test fun darkSettings() = settingsTour("dark", DARK)

    private fun openDocuments(model: BrowserViewModel) {
        compose.runOnUiThread { model.openPlace(File(Environment.getExternalStorageDirectory(), "Documents").path) }
        until { model.items.isNotEmpty() }
    }

    @Test
    fun whatIsSelectedStandsOut() {
        val model = openApp()
        openDocuments(model)
        compose.runOnUiThread { model.items.slice(1..2).forEach(model::toggleSelection) }
        compose.waitForIdle()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        picture("light-selected")
        compose.runOnUiThread { model.setGridView(true) }
        until { model.settings.gridView }
        picture("light-grid")
        compose.runOnUiThread { model.setGridView(false) }
        until { !model.settings.gridView }
    }

    @Test
    fun anEmptyFolderSaysSo() {
        val model = openApp()
        val folder = File(Environment.getExternalStorageDirectory(), "Music/Empty").apply { mkdirs() }
        compose.runOnUiThread { model.openPlace(folder.path) }
        until { compose.onAllNodesWithText("This folder is empty").fetchSemanticsNodes().isNotEmpty() }
        picture("light-empty")
        folder.delete()
    }

    @Test
    fun settingsChangeTheLookAndAreKept() {
        openSettings()
        tap("Look")
        compose.onNodeWithText("Dark").performScrollTo().performClick()
        until { saved.look.theme == ThemeMode.DARK }
        compose.onNodeWithText("Sharp").performScrollTo().performClick()
        until { saved.look.corners == Corners.SHARP }
        assertEquals(LIGHT.copy(theme = ThemeMode.DARK, corners = Corners.SHARP), saved.look)
    }

    @Test
    fun accentsWaitForDynamicColorToGoOff() {
        openSettings(UiPrefs(theme = ThemeMode.LIGHT))
        tap("Look")
        compose.onNodeWithContentDescription("Teal").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Dynamic color").performScrollTo().performClick()
        until { !saved.look.dynamicColor }
        compose.onNodeWithContentDescription("Teal").performScrollTo().performClick()
        until { saved.look.accent == AccentColor.TEAL }
    }

    @Test
    fun aKindOfFileGetsAColorOfItsOwn() {
        openSettings()
        tap("Look")
        compose.onNodeWithText("Audio").performScrollTo().performClick()
        compose.onAllNodesWithText("Done").onFirst().assertIsDisplayed()
        picture("light-pick")
        compose.onNodeWithText("Default").assertIsDisplayed()
        compose.onAllNodes(hasContentDescription("Color ", substring = true)).onFirst().performClick()
        until { FileKind.AUDIO in saved.iconColors.custom }
        compose.onNodeWithText("Reset all to defaults").performScrollTo().performClick()
        until { saved.iconColors.custom.isEmpty() }
    }

    @Test
    fun splitViewFindsWhatTheOtherSideLacks() {
        val model = openApp()
        val storage = android.os.Environment.getExternalStorageDirectory()
        val left = File(storage, "Left").apply { deleteRecursively(); mkdirs() }
        val right = File(storage, "Right").apply { deleteRecursively(); mkdirs() }
        File(left, "Plan.txt").writeText("new"); File(left, "Photo.jpg").writeText("x"); File(left, "Song.mp3").writeText("x")
        File(right, "Plan.txt").writeText("old").also { File(right, "Plan.txt").setLastModified(1_000_000_000_000L) }
        File(right, "Song.mp3").writeText("x").also { File(right, "Song.mp3").setLastModified(File(left, "Song.mp3").lastModified()) }
        compose.runOnUiThread { model.navigate(Location.Disk(right.path)); model.openSplit(Location.Disk(left.path)) }
        until { model.panes.size == 2 && model.panes.none { it.loading } && model.items.size == 3 }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        tap("Select what the other side lacks")
        assertEquals(setOf("Plan.txt", "Photo.jpg"), model.selectedItems.map { it.name }.toSet())
        picture("light-compare")
        left.deleteRecursively(); right.deleteRecursively()
    }

    @Test
    fun foldersGoOnTheHomeScreen() {
        val model = openApp()
        val manager = compose.activity.getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        val storage = android.os.Environment.getExternalStorageDirectory()
        val folder = File(storage, "Plans").apply { mkdirs() }.path
        val folders = (1..5).map { File(storage, "Trip $it").apply { mkdirs() }.path }
        compose.runOnUiThread { model.navigate(Location.Disk(folder)) }
        until { !model.loading }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        picture("light-folder-menu")
        tap("Add to home screen")
        val pinned = manager.pinnedShortcuts.single()
        assertEquals("Plans", pinned.shortLabel)
        assertEquals(io.github.l0gic0l.filefold.util.Shortcuts.OPEN_FOLDER, pinned.intent!!.action)
        assertEquals(folder, pinned.intent!!.getStringExtra("path"))
        // Favourites are in the menu of the app's own icon, four at most, and leave it with their star.
        compose.runOnUiThread { model.setFavorites(folders, pinned = true) }
        until { manager.dynamicShortcuts.size == 4 }
        assertEquals(listOf("Trip 1", "Trip 2", "Trip 3", "Trip 4"), manager.dynamicShortcuts.sortedBy { it.rank }.map { it.shortLabel.toString() })
        compose.runOnUiThread { model.setFavorites(folders, pinned = false) }
        until { manager.dynamicShortcuts.isEmpty() }
        (folders + folder).forEach { File(it).deleteRecursively() }
    }

    @Test
    fun theSearchLooksInsideFiles() {
        val model = openApp()
        val storage = android.os.Environment.getExternalStorageDirectory()
        // PDFs can only be opened on a real phone.
        storage.walk().filter { it.extension == "pdf" }.toList().forEach { it.delete() }
        val file = File(storage, "Documents/Letter.txt").apply { parentFile!!.mkdirs(); writeText("Dear landlord,\nthe boiler makes a whistling sound since Monday.") }
        compose.runOnUiThread { model.openSearch(); model.updateSearch(model.search!!.copy(text = "whistling")) }
        until { !model.searching }
        assertEquals(emptyList<String>(), model.items.map { it.name })
        tap("Inside files")
        until { !model.searching }
        assertEquals(listOf("Letter.txt"), model.items.map { it.name })
        assertTrue(compose.onAllNodesWithText("makes a whistling sound", substring = true).fetchSemanticsNodes().isNotEmpty())
        picture("light-search-inside")
        file.delete()
    }

    @Test
    fun theSearchFindsASettingAndChangesIt() {
        openSettings()
        tap("Search settings")
        compose.onNode(hasSetTextAction()).performTextInput("hidden dot")
        compose.onNodeWithText("Show hidden files").performClick()
        until { saved.showHidden }
        picture("light-search")
    }

    @Test
    fun resetAsksFirstAndKeepsFavourites() {
        openSettings(ANOTHER)
        runBlocking {
            repo.setShowHidden(true)
            repo.setFavorites(listOf("/storage/emulated/0/Music"))
        }
        tap("About and reset")
        tap("Reset settings")
        assertTrue(saved.showHidden)
        compose.onNodeWithText("Reset").performClick()
        until { saved.look == UiPrefs() }
        assertFalse(saved.showHidden)
        assertEquals(listOf("/storage/emulated/0/Music"), saved.favorites)
    }

    @Test
    fun backGoesFromAPageToTheList() {
        openSettings()
        tap("Motion")
        picture("light-motion")
        back()
        compose.onNodeWithText("Search settings").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun unfoldedHomeIsWideAndFoldersHaveAPaneBesideThem() {
        val model = openApp()
        compose.onNodeWithText("Nothing open").assertDoesNotExist()
        val categories = compose.onNodeWithText("Categories").fetchSemanticsNode().boundsInWindow
        val drives = compose.onNodeWithText("Network drives").fetchSemanticsNode().boundsInWindow
        assertTrue("$categories $drives", drives.left > categories.right)
        picture("unfolded-home")
        openDocuments(model)
        compose.onNodeWithText("Nothing open").assertIsDisplayed()
        picture("unfolded-folder")
        // A file opened from the home page stands beside it.
        compose.runOnUiThread { model.openHome() }
        until { compose.onAllNodesWithText("Nothing open").fetchSemanticsNodes().isEmpty() }
        val file = File(Environment.getExternalStorageDirectory(), "Documents/Notes.md")
        compose.runOnUiThread { model.showDetail(DetailTarget.Disk(file.path)) }
        until { compose.onAllNodesWithText("Notes.md").fetchSemanticsNodes().any { it.boundsInWindow.left > 700 } }
        compose.onNodeWithText("Categories").assertIsDisplayed()
        picture("unfolded-file")
    }

    @Test
    @Config(qualifiers = "w701dp-h841dp-xhdpi")
    fun settingsKeepClearOfAHingeAcross() {
        // 841 dp at two pixels each, with a hinge of 20 pixels.
        val hinge = Rect(0f, 831f, 1402f, 851f)
        openSettings(fold = Fold(tabletop = true, hinge = hinge))
        tap("Look")
        val rows = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().maxOf { it.boundsInWindow.top }
        assertTrue("$rows", rows >= hinge.bottom)
        picture("tabletop-look")
    }

    private companion object {
        val LIGHT = UiPrefs(theme = ThemeMode.LIGHT, dynamicColor = false)
        val DARK = UiPrefs(theme = ThemeMode.DARK, dynamicColor = false)
        val ANOTHER = UiPrefs(theme = ThemeMode.DARK, dynamicColor = false, pureBlack = true, accent = AccentColor.RED, palette = PaletteStyle.PLAYFUL, corners = Corners.SHARP)
    }
}
