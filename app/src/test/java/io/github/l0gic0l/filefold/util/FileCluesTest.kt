package io.github.l0gic0l.filefold.util

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FileCluesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun clue(name: String, bytes: ByteArray) = FileClues.of(ApplicationProvider.getApplicationContext(), File(temp.root, name).apply { writeBytes(bytes) })

    @Test fun readsTheBeginningOfTexts() {
        assertEquals("Shopping: milk", clue("a.txt", "Shopping: milk".toByteArray()))
        assertTrue(clue("b.md", "word ".repeat(50_000).toByteArray()).length <= 400)
        assertEquals("", clue("c.txt", ByteArray(100)))
    }

    @Test fun readsOfficeFiles() {
        val docx = File(temp.root, "x").apply {
            ZipOutputStream(outputStream()).use { it.putNextEntry(ZipEntry("word/document.xml")); it.write("<w:p><w:t>Rent &amp; bills</w:t></w:p>".toByteArray()) }
        }.readBytes()
        assertEquals("Rent & bills", clue("a.docx", docx))
    }

    @Test fun saysNothingOfWhatItCannotOrShouldNotRead() {
        assertEquals("", clue("broken.docx", "no zip".toByteArray()))
        assertEquals("", clue("broken.jpg", "no picture".toByteArray()))
        assertEquals("", clue("private.pem", "-----BEGIN KEY-----".toByteArray()))
    }
}
