package io.github.l0gic0l.filefold.core

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Finds what could go when storage runs out. It only looks; what goes is up to the user. */
object Cleanup {

    /** Why a file is on the list. A file is there once, for the first reason that fits. */
    enum class Reason(val label: String, val note: String) {
        INSTALLERS("App installers", "An app that is installed no longer needs its installer"),
        LARGE("Large files", "${FileSearch.LARGE_BYTES / (1024 * 1024)} MB or more"),
        OLD_DOWNLOADS("Old downloads", "Not changed for three months"),
    }

    data class Found(val file: File, val size: Long, val modified: Long)
    data class Section(val reason: Reason, val files: List<Found>) {
        val size: Long get() = files.sumOf { it.size }
    }

    /** What there is on a volume. [trash] is what emptying its trash gives back at once. */
    data class Report(val sections: List<Section>, val trash: Long, val trashed: Int)

    const val OLD_DAYS = 90

    /**
     * Goes through [root] once. Hidden files are left out unless [showHidden], and so are the private folders of apps.
     * [downloads] is the folder whose files get old. [onSeen] hears how many files were looked at.
     */
    fun find(root: File, downloads: File, showHidden: Boolean, now: Long, progress: Progress = Progress.None, onSeen: (Int) -> Unit = {}): Report {
        val found = Reason.entries.associateWith { ArrayList<Found>() }
        val private = setOf(File(root, "Android/data"), File(root, "Android/obb"))
        val trash = Trash.dirFor(root)
        val old = now - OLD_DAYS * 86_400_000L
        var seen = 0
        Files.walkFileTree(root.toPath(), object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                progress.ensureActive()
                val here = dir.toFile()
                val skip = here != root && (here == trash || here in private || !showHidden && here.name.startsWith("."))
                return if (skip) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (!attrs.isRegularFile || attrs.size() == 0L || !showHidden && file.fileName.toString().startsWith(".")) return FileVisitResult.CONTINUE
                val here = file.toFile()
                val modified = here.lastModified()
                val reason = when {
                    FileTypes.kindOf(here.name) == FileKind.APK -> Reason.INSTALLERS
                    attrs.size() >= FileSearch.LARGE_BYTES -> Reason.LARGE
                    modified < old && here.startsWith(downloads) -> Reason.OLD_DOWNLOADS
                    else -> null
                }
                if (reason != null) found.getValue(reason) += Found(here, attrs.size(), modified)
                if (++seen % 100 == 0) onSeen(seen)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
        })
        onSeen(seen)
        val entries = Trash.list(listOf(root))
        val sections = found.filterValues { it.isNotEmpty() }.map { (reason, files) -> Section(reason, files.sortedByDescending { it.size }) }
        return Report(sections, entries.sumOf { e -> e.file.walkTopDown().filter { it.isFile }.sumOf { it.length() } }, entries.size)
    }

    /** Those of [chosen] that are still what the user saw on the list. */
    fun stillSame(report: Report, chosen: Set<File>): List<File> =
        report.sections.flatMap { it.files }.filter { it.file in chosen && it.file.isFile && it.file.length() == it.size && it.file.lastModified() == it.modified }.map { it.file }
}
