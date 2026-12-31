package io.github.l0gic0l.filefold.core

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** Finds files with the same contents, whatever they are called. It only reads. */
object Duplicates {

    /** A file as it was when it was compared. */
    data class Copy(val file: File, val size: Long, val modified: Long)

    /** Two or more files with the same contents, the one that looks like the original first. */
    data class Group(val copies: List<Copy>) {
        val size: Long get() = copies.first().size
    }

    /** How much of a file is read first. Most files of the same size already differ there. */
    private const val START = 64 * 1024

    /** "photo (1).jpg", "photo - Copy.jpg", "photo copy 2.jpg", "Copy of photo.jpg". */
    private val copyName = Regex("""( \(\d+\)|[ _-]+copy( ?\(?\d+\)?)?)$|^copy of """, RegexOption.IGNORE_CASE)

    /** Kinds that belong to something bigger, such as a program or a website, which needs every one of its files. */
    private val partOfMore = setOf(FileKind.CODE, FileKind.WEB, FileKind.DATA, FileKind.DATABASE, FileKind.EXECUTABLE, FileKind.KEY, FileKind.SUBTITLE, FileKind.FONT, FileKind.OTHER)

    /**
     * The files with the same contents below [root], those that take up the most first. The trash, links and empty files
     * are left out, hidden ones unless [showHidden]. [onSeen] hears how many files were looked at; [progress] counts the
     * bytes that are compared after that.
     */
    fun find(root: File, showHidden: Boolean, progress: Progress = Progress.None, onSeen: (Int) -> Unit = {}): List<Group> {
        val sameSize = walk(root, showHidden, progress, onSeen).groupBy { it.size }.values.filter { it.size > 1 }
        // The most there can be to read; most of it falls away below, so the share that is done only ever grows.
        progress.total = sameSize.sumOf { files -> files.size * files.first().size.let { if (it > START) it + START else it } }
        val sameStart = sameSize.flatMap { files -> files.split(progress) { digest(it, START.toLong(), progress) } }
        val (whole, longer) = sameStart.partition { it.first().size <= START }
        progress.total = progress.done + longer.sumOf { files -> files.size * files.first().size }
        val same = whole + longer.flatMap { files -> files.split(progress) { digest(it, Long.MAX_VALUE, progress) } }
        return same.map { Group(it.sortedWith(originalFirst)) }.sortedByDescending { it.size * (it.copies.size - 1) }
    }

    /** Whether a [copy] may be suggested for deletion, rather than only shown. */
    fun suggests(copy: Copy): Boolean = FileTypes.kindOf(copy.file.name) !in partOfMore && "/Android/" !in copy.file.path

    /**
     * Those of [chosen] that can go: they are still as they were when compared, and so is at least one copy that stays.
     * Files may have been changed or deleted since, by hand or by another app.
     */
    fun stillSafe(groups: List<Group>, chosen: Set<File>): List<File> = groups.flatMap { group ->
        val (going, staying) = group.copies.partition { it.file in chosen }
        if (staying.any(::unchanged)) going.filter(::unchanged).map { it.file } else emptyList()
    }

    private fun unchanged(copy: Copy) = copy.file.isFile && copy.file.length() == copy.size && copy.file.lastModified() == copy.modified

    /** Someone keeps the file they put away, not the download it came from, and not the one named as a copy. */
    private val originalFirst = compareBy<Copy>(
        { copyName.containsMatchIn(it.file.nameWithoutExtension) }, { "/Download/" in it.file.path }, { it.modified }, { it.file.path.length }, { it.file.path },
    )

    private fun walk(root: File, showHidden: Boolean, progress: Progress, onSeen: (Int) -> Unit): List<Copy> {
        val found = ArrayList<Copy>()
        Files.walkFileTree(root.toPath(), object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                progress.ensureActive()
                val name = dir.fileName?.toString().orEmpty()
                val skip = dir != root.toPath() && (name == Trash.DIR_NAME || !showHidden && name.startsWith("."))
                return if (skip) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (!attrs.isRegularFile || attrs.size() == 0L || !showHidden && file.fileName.toString().startsWith(".")) return FileVisitResult.CONTINUE
                val here = file.toFile()
                found += Copy(here, attrs.size(), here.lastModified())
                if (found.size % 100 == 0) onSeen(found.size)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
        })
        onSeen(found.size)
        return found
    }

    /** The files that share a [key] with another one. Those that cannot be read have none. */
    private fun List<Copy>.split(progress: Progress, key: (File) -> String?): List<List<Copy>> {
        progress.ensureActive()
        return groupBy { key(it.file) }.filterKeys { it != null }.values.filter { it.size > 1 }
    }

    private fun digest(file: File, most: Long, progress: Progress): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        progress.start(file.name)
        file.inputStream().use { input ->
            val buffer = ByteArray(START)
            var left = most
            while (left > 0) {
                progress.ensureActive()
                val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (read < 0) break
                digest.update(buffer, 0, read)
                left -= read
                progress.advance(read.toLong())
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: IOException) {
        null
    }
}
