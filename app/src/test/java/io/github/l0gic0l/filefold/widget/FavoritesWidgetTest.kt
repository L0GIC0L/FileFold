package io.github.l0gic0l.filefold.widget

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.os.Environment
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.l0gic0l.filefold.R
import io.github.l0gic0l.filefold.core.WhatIsNew
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.util.Shortcuts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "xhdpi")
class FavoritesWidgetTest {
    private val app = RuntimeEnvironment.getApplication()
    private val folders = listOf(
        FavoritesWidget.Folder("/storage/Download", "Downloads", WhatIsNew(3, "Tickets for the ferry to the island.pdf")),
        FavoritesWidget.Folder("/storage/DCIM", "Camera", WhatIsNew(0, null)),
        FavoritesWidget.Folder("/storage/Plans", "Plans", WhatIsNew(1, "Garden.txt")),
    )

    private fun draw(folders: List<FavoritesWidget.Folder>, height: Int): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = FrameLayout(activity)
        parent.addView(FavoritesWidget.views(app, folders, height.toFloat()).apply(activity, parent))
        val density = app.resources.displayMetrics.density
        activity.setContentView(parent, ViewGroup.LayoutParams((250 * density).toInt(), (height * density).toInt()))
        shadowOf(Looper.getMainLooper()).idle()
        return parent
    }

    private fun texts(view: View): List<String> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        view is TextView -> listOf(view.text.toString())
        else -> emptyList()
    }

    @Test
    fun showsAsManyFoldersAsFit() {
        val all = draw(folders, 220)
        all.captureRoboImage("src/test/screenshots/widget-light.png")
        assertEquals(
            listOf("Favourites", "Downloads", "3 new · Tickets for the ferry to the island.pdf", "Camera", "Nothing new today", "Plans", "1 new · Garden.txt"),
            texts(all),
        )
        val rows = all.findViewById<ViewGroup>(R.id.folders)
        // Nothing is cut off at the bottom.
        assertEquals(true, rows.bottom <= all.height)
        assertEquals(listOf("Favourites", "Downloads"), texts(draw(folders, 115)).take(2))
        assertEquals(3, texts(draw(folders, 115)).size)
        rows.getChildAt(2).performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Shortcuts.OPEN_FOLDER, opened.action)
        assertEquals("/storage/Plans", opened.getStringExtra(Shortcuts.PATH))
    }

    @Test
    @Config(qualifiers = "night-xhdpi")
    fun inTheDark() {
        draw(folders, 220).captureRoboImage("src/test/screenshots/widget-dark.png")
    }

    @Test
    fun saysHowToFillIt() = assertEquals(listOf("Favourites", "Mark a folder as a favourite to see it here."), texts(draw(emptyList(), 110)))

    @Test
    fun aPlacedWidgetFollowsTheFavourites() = runBlocking {
        val folder = File(Environment.getExternalStorageDirectory(), "Widget plans").apply { mkdirs() }
        File(folder, "Garden.txt").writeText("roses")
        SettingsRepository(app).setFavorites(listOf(folder.path))
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        val id = manager.createWidget(FavoritesWidget::class.java, R.layout.widget_favorites)
        FavoritesWidget.refresh(app)
        assertEquals(listOf("Favourites", "Widget plans", "1 new · Garden.txt"), texts(manager.getViewFor(id)))
        SettingsRepository(app).setFavorites(emptyList())
        folder.deleteRecursively()
        Unit
    }

    @Test
    fun countsWhatCameInDuringTheLastDay() {
        val folder = File(app.cacheDir, "new").apply { deleteRecursively(); mkdirs() }
        val now = 1_800_000_000_000L
        fun file(name: String, hoursAgo: Int) = File(folder, name).apply { parentFile!!.mkdirs(); writeText("x"); setLastModified(now - hoursAgo * 3_600_000L) }
        file("old.txt", 30)
        file("today.txt", 5)
        file("Camera/photo.jpg", 1)
        file("Camera/deep/er.jpg", 1)
        file(".hidden", 1)
        file(".thumbnails/a.jpg", 1)
        assertEquals(WhatIsNew(2, "photo.jpg"), WhatIsNew.lookIn(folder, now))
        assertEquals(WhatIsNew(0, null), WhatIsNew.lookIn(File(folder, "gone"), now))
    }
}
