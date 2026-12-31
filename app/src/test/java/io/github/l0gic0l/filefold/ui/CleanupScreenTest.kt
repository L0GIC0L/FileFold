package io.github.l0gic0l.filefold.ui

import android.app.Application
import android.os.Environment
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsNotEnabled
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
import io.github.l0gic0l.filefold.core.Trash
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.data.ThemeMode
import io.github.l0gic0l.filefold.data.UiPrefs
import io.github.l0gic0l.filefold.ui.browser.BrowserViewModel
import io.github.l0gic0l.filefold.ui.theme.FileFoldTheme
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
class CleanupScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private object NoWriter : Writer {
        override val state = flowOf(WriterState(installed = false, ready = false))
        override suspend fun write(system: String, prompt: String, most: Int) = ""
        override fun opening() = android.content.Intent()
    }

    private val root = Environment.getExternalStorageDirectory()

    @Before fun makeFiles() {
        root.listFiles()?.forEach { it.deleteRecursively() }
        writeSampleFiles()
        fun put(path: String, size: Long, days: Int) = File(root, path).run {
            parentFile!!.mkdirs()
            RandomAccessFile(this, "rw").use { it.setLength(size) }
            setLastModified(System.currentTimeMillis() - days * 86_400_000L)
        }
        put("Download/Squall-1.2.1.apk", 21_000_000, 9)
        put("Download/Larder-1.3.0.apk", 20_000_000, 3)
        put("Movies/Lake house.mp4", 734_000_000, 40)
        put("Android/media/chat/Birthday.mp4", 96_000_000, 12)
        put("Download/Boarding pass.pdf", 210_000, 160)
        Trash.moveToTrash(listOf(File(root, "Movies/Trip.mp4")), { root })
    }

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
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Free up space…")
        until { shows("App installers") }
    }

    private fun row(name: String) = compose.onNode(isToggleable() and hasText(name))

    @Test
    fun whatIsTickedGoesToTheTrashAndComesBack() {
        open()
        compose.onNodeWithText("Move 0 files to the trash").assertIsNotEnabled()
        row("Lake house.mp4").performClick()
        compose.onAllNodesWithText("Choose all")[0].performClick()
        until { shows("Move 3 files to the trash") }
        picture("light-cleanup")
        tap("Move 3 files to the trash")
        until { shows("Moved 3 items to the trash") }
        assertFalse(File(root, "Movies/Lake house.mp4").exists())
        assertFalse(File(root, "Download/Squall-1.2.1.apk").exists())
        assertTrue(File(root, "Android/media/chat/Birthday.mp4").exists())
        tap("Undo")
        until { shows("Restored 3 items") }
        assertTrue(File(root, "Movies/Lake house.mp4").exists())
    }

    @Test
    fun theWayToTheDuplicates() {
        open(ThemeMode.DARK)
        picture("dark-cleanup")
        tap("Look")
        until { shows("Duplicates in") }
        assertFalse(shows("App installers"))
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun unfolded() {
        open()
        picture("unfolded-cleanup")
        tap("Open")
        until { !shows("App installers") && shows("Trip.mp4") }
    }
}
