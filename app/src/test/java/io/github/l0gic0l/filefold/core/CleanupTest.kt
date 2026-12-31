package io.github.l0gic0l.filefold.core

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CleanupTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_800_000_000_000L

    private fun put(path: String, size: Long, days: Int) = File(folder.root, path).apply {
        parentFile!!.mkdirs()
        RandomAccessFile(this, "rw").use { it.setLength(size) }
        setLastModified(now - days * 86_400_000L)
    }

    private fun find(showHidden: Boolean = false) = Cleanup.find(folder.root, File(folder.root, "Download"), showHidden, now)
    private fun Cleanup.Report.names(reason: Cleanup.Reason) = sections.firstOrNull { it.reason == reason }?.files.orEmpty().map { it.file.name }

    private val mb = 1024L * 1024

    @Test fun everyFileIsThereOnceForTheFirstReasonThatFits() {
        put("Download/Squall.apk", 9 * mb, 200)
        put("Download/film.mp4", 80 * mb, 200)
        put("Movies/longer.mp4", 90 * mb, 1)
        put("Download/old.pdf", mb, 91)
        put("Download/sub/older.pdf", 2 * mb, 400)
        put("Download/new.pdf", mb, 89)
        put("Documents/old.pdf", mb, 400)
        put("Downloads of mine/old.pdf", mb, 400)
        put("Download/empty.txt", 0, 400)
        val report = find()
        assertEquals(listOf("Squall.apk"), report.names(Cleanup.Reason.INSTALLERS))
        assertEquals("the largest first", listOf("longer.mp4", "film.mp4"), report.names(Cleanup.Reason.LARGE))
        assertEquals(listOf("older.pdf", "old.pdf"), report.names(Cleanup.Reason.OLD_DOWNLOADS))
        assertEquals(170 * mb, report.sections.first { it.reason == Cleanup.Reason.LARGE }.size)
    }

    @Test fun whatIsHiddenOrBelongsToAppsIsLeftAlone() {
        put(".cache/big.bin", 80 * mb, 1)
        put("Android/data/app/big.bin", 80 * mb, 1)
        put("Android/obb/app/big.obb", 80 * mb, 1)
        assertTrue(find().sections.isEmpty())
        assertEquals("only what is hidden can be shown", listOf("big.bin"), find(showHidden = true).names(Cleanup.Reason.LARGE))
        put("Android/media/chat/video.mp4", 80 * mb, 1)
        assertEquals(listOf("video.mp4"), find().names(Cleanup.Reason.LARGE))
    }

    @Test fun theTrashIsCountedButNotListed() {
        val film = put("Movies/film.mp4", 80 * mb, 1)
        put("Notes/a.txt", 10, 1)
        put("Notes/b.txt", 20, 1)
        Trash.moveToTrash(listOf(film, File(folder.root, "Notes")), { folder.root })
        val report = find(showHidden = true)
        assertTrue(report.sections.isEmpty())
        assertEquals(2, report.trashed)
        assertEquals(80 * mb + 30, report.trash)
    }

    @Test fun aFileThatChangedSinceStays() {
        val a = put("a.apk", 10, 1)
        val b = put("b.apk", 10, 1)
        val c = put("c.apk", 10, 1)
        val report = find()
        b.writeText("something else")
        c.delete()
        assertEquals(listOf(a), Cleanup.stillSame(report, setOf(a, b, c)))
        assertEquals(emptyList<File>(), Cleanup.stillSame(report, emptySet()))
    }
}
