package io.github.l0gic0l.filefold.ui

import android.app.Application
import android.os.Environment
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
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
import io.github.l0gic0l.filefold.ui.browser.BrowserViewModel
import io.github.l0gic0l.filefold.ui.theme.FileFoldTheme
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class DuplicatesScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private object NoWriter : Writer {
        override val state = flowOf(WriterState(installed = false, ready = false))
        override suspend fun write(system: String, prompt: String, most: Int) = ""
        override fun opening() = android.content.Intent()
    }

    private val dir = File(Environment.getExternalStorageDirectory(), "Mixed")

    @Before fun makeFiles() {
        writeSampleFiles()
        dir.deleteRecursively()
        fun put(path: String, size: Int, day: Int) = File(dir, path).run { parentFile!!.mkdirs(); writeBytes(ByteArray(size) { (it % 7).toByte() }); setLastModified(day * 86_400_000L + 1_790_000_000_000L) }
        put("Trip/Beach.jpg", 900_000, 1)
        put("Beach (1).jpg", 900_000, 2)
        put("Lease.pdf", 300_000, 3)
        put("Papers/Lease signed.pdf", 300_000, 1)
        put("site/index.html", 400, 1)
        put("backup/index.html", 400, 2)
        put("Alone.txt", 77, 1)
    }

    private fun onDisk() = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path }.toSet()
    private fun until(done: () -> Boolean) {
        compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); done() }
        compose.waitForIdle()
    }
    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun tap(text: String) = compose.onNodeWithText(text).performClick().also { compose.waitForIdle() }
    private fun picture(name: String) = captureScreenRoboImage("src/test/screenshots/$name.png")

    private fun open(theme: ThemeMode = ThemeMode.LIGHT) {
        val prefs = UiPrefs(theme = theme, dynamicColor = false)
        val app = compose.activity.application
        runBlocking { SettingsRepository(app).run { reset(); setTabs(emptyList(), 0); changeLook { prefs } } }
        val model = ViewModelProvider(compose.activity, viewModelFactory { initializer { BrowserViewModel(app, NoWriter) } })[BrowserViewModel::class.java]
        compose.setContent { FileFoldTheme(prefs) { Surface(color = MaterialTheme.colorScheme.background) { FileFoldApp(model) } } }
        until { !model.recentFiles.isNullOrEmpty() }
        compose.runOnUiThread { model.openPlace(dir.path) }
        until { model.items.size == 7 }
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Find duplicates…")
        until { shows("2 of 3 copies chosen") }
    }

    @Test
    fun theTickedCopiesGoToTheTrashAndComeBack() {
        val before = dir.let { onDisk() }
        open()
        picture("light-duplicates")
        assertEquals(before, onDisk())
        tap("Move 2 copies to the trash")
        until { shows("Moved 2 items to the trash") }
        assertEquals(before - setOf("Beach (1).jpg", "Lease.pdf"), onDisk())
        tap("Undo")
        until { shows("Restored 2 items") }
        assertEquals(before, onDisk())
    }

    @Test
    fun oneOfEachAlwaysStays() {
        open(ThemeMode.DARK)
        fun row(name: String) = compose.onNode(isToggleable() and hasAnyDescendant(hasText(name)) or (isToggleable() and hasText(name)))
        row("Beach.jpg").assertIsNotEnabled()
        row("Beach (1).jpg").performClick()
        row("Beach.jpg").performClick()
        row("Beach (1).jpg").assertIsNotEnabled()
        tap("Choose all")
        compose.waitForIdle()
        until { shows("3 of 3 copies chosen") }
        picture("dark-duplicates")
        tap("Choose none")
        compose.onNodeWithText("Move 0 copies to the trash").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun unfolded() {
        open()
        picture("unfolded-duplicates")
        compose.onNodeWithContentDescription("Close").performClick()
        until { !shows("copies chosen") }
    }
}
