package io.github.l0gic0l.filefold.core

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DuplicatesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(path: String, text: String, hour: Int = 1) = File(temp.root, path).apply { parentFile!!.mkdirs(); writeText(text); setLastModified(hour * 3_600_000L) }
    private fun find(showHidden: Boolean = false) = Duplicates.find(temp.root, showHidden).map { g -> g.copies.map { it.file.relativeTo(temp.root).path } }

    @Test
    fun findsTheSameContentsWhateverTheName() {
        file("a.txt", "one")
        file("deep/down/b.pdf", "one", 2)
        file("c.txt", "two")
        file("empty1", "")
        file("empty2", "")
        assertEquals(listOf(listOf("a.txt", "deep/down/b.pdf")), find())
    }

    @Test
    fun tellsFilesApartThatOnlyDifferAtTheEnd() {
        val long = "x".repeat(200_000)
        file("a", long + "1")
        file("b", long + "2")
        file("c", long + "1", 2)
        assertEquals(listOf(listOf("a", "c")), find())
        // Up to and just over what is read first.
        val start = "y".repeat(64 * 1024)
        file("d", start)
        file("e", start, 2)
        file("f", start + "1")
        file("g", start + "2")
        assertEquals(listOf(listOf("a", "c"), listOf("d", "e")), find())
    }

    @Test
    fun leavesOutTheTrashHiddenFilesAndLinks() {
        val original = file("a.txt", "one")
        file("${Trash.DIR_NAME}/1/a.txt", "one")
        file(".cache/a.txt", "one")
        Files.createSymbolicLink(File(temp.root, "link.txt").toPath(), original.toPath())
        assertTrue(find().isEmpty())
        assertEquals(listOf(listOf("a.txt", ".cache/a.txt").sorted()), find(showHidden = true).map { it.sorted() })
    }

    @Test
    fun putsWhatLooksLikeTheOriginalFirst() {
        file("Pictures/photo (1).jpg", "p", 1)
        file("Download/photo.jpg", "p", 2)
        file("Pictures/photo.jpg", "p", 4)
        file("Pictures/Trip/photo.jpg", "p", 3)
        file("Pictures/photo - Copy.jpg", "p", 1)
        assertEquals(listOf("Pictures/Trip/photo.jpg", "Pictures/photo.jpg", "Download/photo.jpg"), find().single().take(3))
    }

    @Test
    fun theMostSpaceComesFirst() {
        file("a1", "1234567890"); file("a2", "1234567890")
        file("b1", "12345"); file("b2", "12345"); file("b3", "12345"); file("b4", "12345")
        assertEquals(listOf("b1", "a1"), find().map { it.first() })
    }

    @Test
    fun filesOfProgramsAndOtherAppsAreOnlyShown() {
        fun suggests(path: String) = Duplicates.suggests(Duplicates.Copy(File(path), 1, 1))
        assertTrue(suggests("/storage/emulated/0/Pictures/a.jpg"))
        assertFalse(suggests("/storage/emulated/0/site/index.html"))
        assertFalse(suggests("/storage/emulated/0/Android/media/chat/a.jpg"))
    }

    /** Whatever happened since they were compared, one copy has to be left. */
    @Test
    fun checksAgainBeforeAnythingGoes() {
        val a = file("a", "same")
        val b = file("b", "same", 2)
        val c = file("c", "same", 3)
        val groups = Duplicates.find(temp.root, false)
        assertEquals(listOf(b, c), Duplicates.stillSafe(groups, setOf(b, c)))
        b.writeText("new!")
        assertEquals(listOf(c), Duplicates.stillSafe(groups, setOf(b, c)))
        a.delete()
        assertTrue(Duplicates.stillSafe(groups, setOf(b, c)).isEmpty())
        assertTrue(Duplicates.stillSafe(groups, setOf(a, b, c)).isEmpty())
    }

    @Test
    fun canBeStopped() {
        file("a", "one")
        assertThrows(CancellationException::class.java) { Duplicates.find(temp.root, false, Progress({ false })) }
    }
}
