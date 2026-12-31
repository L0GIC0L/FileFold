package io.github.l0gic0l.filefold.ui

import android.app.Application
import android.content.Intent
import android.os.Environment
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.l0gic0l.filefold.ai.Writer
import io.github.l0gic0l.filefold.ai.WriterState
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.data.ThemeMode
import io.github.l0gic0l.filefold.data.UiPrefs
import io.github.l0gic0l.filefold.ui.adaptive.Fold
import io.github.l0gic0l.filefold.ui.adaptive.LocalFold
import io.github.l0gic0l.filefold.ui.browser.BrowserViewModel
import io.github.l0gic0l.filefold.ui.theme.FileFoldTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Organizing a folder with a stand-in for the model. With -Proborazzi.test.record=true it leaves pictures in src/test/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class OrganizerScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class FakeWriter : Writer {
        override val state = MutableStateFlow(WriterState(installed = true, ready = true))
        var answer: suspend () -> String = {
            """
            1 | Acme invoice March 2026 | Invoices
            2 | - | Photos
            3 | Garden plan | Home
            4 | Train tickets Lyon | Travel
            """.trimIndent()
        }
        override suspend fun write(system: String, prompt: String, most: Int) = answer()
        override fun opening() = Intent(Intent.ACTION_VIEW)
    }

    private val writer = FakeWriter()
    private val dir = File(Environment.getExternalStorageDirectory(), "Download/Mixed")
    private val names = mapOf(
        "IMG_2231.jpg" to "", "doc(3).txt" to "Invoice from Acme, March 2026, 120 euros", "new 1.txt" to "Plan for the garden: beds, fence", "untitled-final2.txt" to "Your train tickets to Lyon",
    )

    @Before fun makeFiles() {
        writeSampleFiles()
        dir.deleteRecursively()
        dir.mkdirs()
        File(dir, "Invoices").mkdir()
        names.forEach { (name, text) -> File(dir, name).writeText(text) }
    }

    private fun onDisk() = dir.walkTopDown().filter { it != dir }.map { it.relativeTo(dir).path }.toSet()
    private val before = names.keys + "Invoices"

    private fun until(done: () -> Boolean) {
        compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); done() }
        compose.waitForIdle()
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun tap(text: String) = compose.onNodeWithText(text).performClick().also { compose.waitForIdle() }

    private fun picture(name: String) = captureScreenRoboImage("src/test/screenshots/$name.png")

    /** Opens the folder and asks for suggestions through the menu, as far as the first page. */
    private fun open(theme: ThemeMode = ThemeMode.LIGHT, fold: Fold? = null): BrowserViewModel {
        val prefs = UiPrefs(theme = theme, dynamicColor = false)
        val app = compose.activity.application
        runBlocking { SettingsRepository(app).run { reset(); setTabs(emptyList(), 0); changeLook { prefs } } }
        val model = ViewModelProvider(compose.activity, viewModelFactory { initializer { BrowserViewModel(app, writer) } })[BrowserViewModel::class.java]
        compose.setContent {
            CompositionLocalProvider(LocalFold provides fold) {
                FileFoldTheme(prefs) { Surface(color = MaterialTheme.colorScheme.background) { FileFoldApp(model) } }
            }
        }
        until { !model.recentFiles.isNullOrEmpty() }
        compose.runOnUiThread { model.openPlace(dir.path) }
        until { model.items.size == 5 }
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Organize with AI…")
        until { shows("4 files in Mixed") }
        return model
    }

    private fun suggest() {
        compose.onNodeWithText("Suggest").performClick()
        until { shows("4 of 4 chosen") }
    }

    private fun tour(name: String, theme: ThemeMode) {
        open(theme)
        picture("$name-organize-start")
        suggest()
        picture("$name-organize")
    }

    @Test fun lightTour() = tour("light", ThemeMode.LIGHT)

    @Test fun darkTour() = tour("dark", ThemeMode.DARK)

    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun unfoldedTour() = tour("unfolded", ThemeMode.LIGHT)

    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun halfOpenTheControlsStandBesideTheHinge() {
        val hinge = Rect(831f, 0f, 851f, 1402f)
        open(fold = Fold(book = true, hinge = hinge))
        suggest()
        assertTrue(compose.onNodeWithText("Change 4 files").fetchSemanticsNode().boundsInWindow.left >= hinge.right)
        assertTrue(compose.onNodeWithText("Garden plan.txt").fetchSemanticsNode().boundsInWindow.right <= hinge.left)
        picture("book-organize")
    }

    @Test
    @Config(qualifiers = "w320dp-h500dp-mdpi")
    fun theButtonIsInViewOnASmallScreenToo() {
        open()
        compose.onNodeWithText("Suggest").assertIsDisplayed()
    }

    @Test
    fun nothingChangesUntilItIsApprovedAndUndoTakesItAllBack() {
        val model = open()
        suggest()
        assertEquals(before, onDisk())
        // One stays as it is.
        compose.onNodeWithContentDescription("Change new 1.txt").performClick()
        compose.waitForIdle()
        tap("Change 3 files")
        until { shows("Organized 3 files.") }
        assertEquals(setOf("Photos", "Photos/IMG_2231.jpg", "Invoices", "Invoices/Acme invoice March 2026.txt", "new 1.txt", "Travel", "Travel/Train tickets Lyon.txt"), onDisk())
        assertEquals(names["doc(3).txt"], File(dir, "Invoices/Acme invoice March 2026.txt").readText())
        until { model.canUndoOrganize }
        picture("light-organized")
        tap("Undo")
        until { shows("Restored 3 files.") }
        assertEquals(before, onDisk())
        until { !model.canUndoOrganize }
    }

    @Test
    fun undoIsStillInTheMenuLater() {
        val model = open()
        suggest()
        tap("Change 4 files")
        until { model.canUndoOrganize }
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Undo organizing")
        until { shows("Restored 4 files.") }
        assertEquals(before, onDisk())
    }

    @Test
    fun closingThrowsTheSuggestionsAwayAndNothingElse() {
        val model = open()
        suggest()
        compose.onNodeWithContentDescription("Close").performClick()
        tap("Discard")
        until { model.organizer == null }
        assertEquals(before, onDisk())
    }

    @Test
    fun withoutTritomiteItSaysWhereToGetIt() {
        writer.state.value = WriterState(installed = false, ready = false)
        open()
        compose.onNodeWithText("Get Tritomite").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Suggest").fetchSemanticsNodes().isEmpty())
        picture("light-organize-without")
        writer.state.value = WriterState(installed = true, ready = false)
        until { shows("Open Tritomite") }
        writer.state.value = WriterState(installed = true, ready = true)
        until { compose.onAllNodesWithText("Suggest").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun itShowsThatItIsBusyAndCanBeStopped() {
        val never = CompletableDeferred<String>()
        writer.answer = { never.await() }
        open()
        compose.onNodeWithText("Suggest").performClick()
        until { shows("Reading the first files") }
        tap("Stop here")
        until { shows("What should it suggest?") }
        assertEquals(before, onDisk())
    }
}
