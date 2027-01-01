package io.github.l0gic0l.filefold.util

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.core.FileTypes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.ByteArrayOutputStream
import java.io.File

/** Hands out the bytes of a "song" as its cover, as the phone would do with the picture inside one. */
@Implements(MediaMetadataRetriever::class)
class SongsAreTheirCover {
    private var file: File? = null
    @Implementation fun setDataSource(path: String) { file = File(path) }
    @Implementation fun getEmbeddedPicture(): ByteArray? = file!!.readBytes().takeIf { it.isNotEmpty() }
    @Implementation fun release() = Unit
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, shadows = [SongsAreTheirCover::class])
class CoversTest {
    @get:Rule val folder = TemporaryFolder()

    private fun song(name: String, size: Int) = folder.newFile(name).apply {
        val cover = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        writeBytes(ByteArrayOutputStream().also { cover.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
    }

    private fun load(file: File) = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        Covers.loader(context).execute(ImageRequest.Builder(context).data(file).size(100, 100).build())
    }

    @Test fun aSongShowsItsCover() {
        for (name in listOf("a.mp3", "b.flac", "c.m4a", "d.opus")) {
            val result = load(song(name, 800))
            assertTrue("$name: $result", result is SuccessResult)
            val picture = (result as SuccessResult).image.toBitmap()
            assertEquals(Color.RED, picture.getPixel(5, 5))
            // Read smaller than it is, but not smaller than the tile.
            assertTrue("${picture.width}", picture.width in 100..200)
        }
    }

    @Test fun aSongWithoutOneKeepsItsIcon() {
        val silent = folder.newFile("silent.mp3")
        assertNull(Covers.album(silent, 100))
        assertTrue(load(silent) is ErrorResult)
    }

    @Test fun aBrokenPdfKeepsItsIcon() {
        assertTrue(load(folder.newFile("broken.pdf").apply { writeText("no") }) is ErrorResult)
    }

    @Test fun pagesFitTheTile() {
        assertEquals(100 to 141, Covers.pageSize(595, 842, 100))
        assertEquals("a receipt is cut off", 100 to 300, Covers.pageSize(200, 9000, 100))
        assertEquals("a banner keeps a line", 100 to 1, Covers.pageSize(90_000, 10, 100))
        assertEquals(1024, Covers.pageSize(600, 600, 5000).first)
    }

    @Test fun coversAreReadNoLargerThanNeeded() {
        assertEquals(1, Covers.sample(100, 100))
        assertEquals(1, Covers.sample(199, 100))
        assertEquals(8, Covers.sample(800, 100))
        assertEquals(1, Covers.sample(-1, 100))
    }

    @Test fun whichFilesHaveOne() {
        fun has(name: String) = FileTypes.hasThumbnail(name, FileTypes.kindOf(name))
        assertTrue(listOf("a.pdf", "a.mp3", "a.jpg", "a.mp4").all(::has))
        assertFalse(listOf("a.txt", "a.zip", "a.tiff").any(::has))
        assertFalse(FileTypes.hasThumbnail("Songs.mp3", FileKind.FOLDER))
    }
}
