package io.github.l0gic0l.filefold.core

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * What a search is looking for. Every part that is set must match: the words
 * in [text], the type [group], and the [recent] and [large] filters.
 */
data class SearchQuery(
    /** Words that must all appear in the name, or a pattern with * and ? such as "IMG_*.jpg". */
    val text: String = "",
    val group: SortGroup? = null,
    /** Only files changed in the last [FileSearch.RECENT_DAYS] days. */
    val recent: Boolean = false,
    /** Only files of [FileSearch.LARGE_BYTES] or more. */
    val large: Boolean = false,
    /** Also files with the words of [text] in their contents. */
    val inside: Boolean = false,
) {
    /** False while there is nothing to look for, in which case the folder is shown as usual. */
    val isActive: Boolean get() = text.isNotBlank() || group != null || recent || large

    private val terms = text.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    private val pattern: Regex? = text.trim().takeIf { '*' in it || '?' in it }?.let(FileSearch::globToRegex)

    fun matchesName(name: String): Boolean = when {
        pattern != null -> pattern.matches(name)
        else -> {
            val lower = name.lowercase()
            terms.all { it in lower }
        }
    }

    /** The words that are not in [name], which must then be in the file. A pattern is only ever about the name. */
    internal fun missingFrom(name: String): List<String> = if (pattern != null) emptyList() else name.lowercase().let { lower -> terms.filter { it !in lower } }

    /** Whether one file or folder matches. [now] is the current time in epoch milliseconds. */
    fun matches(name: String, isDirectory: Boolean, size: Long, modified: Long, now: Long): Boolean {
        return matchesFilters(name, isDirectory, size, modified, now) && matchesName(name)
    }

    internal fun matchesFilters(name: String, isDirectory: Boolean, size: Long, modified: Long, now: Long): Boolean {
        // The filters describe files, so folders only ever match a plain search by name.
        if (isDirectory && (group != null || large || recent)) return false
        if (group != null && FileTypes.kindOf(name) !in group.kinds) return false
        if (large && size < FileSearch.LARGE_BYTES) return false
        if (recent && modified < now - FileSearch.RECENT_DAYS * 86_400_000L) return false
        return true
    }
}

/** Finds files anywhere below a folder. */
object FileSearch {

    const val MAX_RESULTS = 2000
    const val RECENT_DAYS = 7
    const val LARGE_BYTES = 50L * 1024 * 1024

    /** Turns "IMG_*.jp?g" into a regular expression matching the whole name, ignoring case. */
    fun globToRegex(glob: String): Regex {
        val out = StringBuilder()
        val literal = StringBuilder()
        fun flush() {
            if (literal.isNotEmpty()) out.append(Regex.escape(literal.toString()))
            literal.clear()
        }
        for (c in glob) {
            when (c) {
                '*' -> { flush(); out.append(".*") }
                '?' -> { flush(); out.append('.') }
                else -> literal.append(c)
            }
        }
        flush()
        return Regex(out.toString(), RegexOption.IGNORE_CASE)
    }

    /**
     * Walks everything below [root] and hands matches to [onFound] in small batches as they
     * turn up, so results can be shown while the search is still running. Folders that cannot
     * be read are skipped, links are not followed, and the trash is never searched. Stops
     * after [MAX_RESULTS]. When the query asks for contents, those come after all matches by
     * name, because reading files takes longer. [read] gets the words of a file. Returns true when it stopped early because of that limit.
     */
    fun search(
        root: File,
        query: SearchQuery,
        showHidden: Boolean,
        now: Long = System.currentTimeMillis(),
        progress: Progress = Progress.None,
        read: (File) -> String = { Contents.of(it) },
        onFound: (List<FileItem>) -> Unit,
    ): Boolean {
        val batch = ArrayList<FileItem>()
        var found = 0
        var lastFlush = System.nanoTime()
        fun flush(force: Boolean) {
            val time = System.nanoTime()
            if (batch.isEmpty() || (!force && batch.size < 64 && time - lastFlush < 150_000_000L)) return
            onFound(ArrayList(batch))
            batch.clear()
            lastFlush = time
        }

        var reading = false

        /** Null when it does not match, and otherwise the words around the match, or "" when that is in the name. */
        fun match(path: Path, name: String, attrs: BasicFileAttributes): String? {
            val modified = attrs.lastModifiedTime().toMillis()
            if (!reading) return "".takeIf { query.matches(name, attrs.isDirectory, attrs.size(), modified, now) }
            if (!attrs.isRegularFile || !Contents.readable(name) || !query.matchesFilters(name, false, attrs.size(), modified, now)) return null
            val missing = query.missingFrom(name)
            return if (missing.isEmpty()) null else Contents.excerpt(read(path.toFile()), missing)
        }

        fun consider(path: Path, attrs: BasicFileAttributes): Boolean {
            val name = path.fileName?.toString() ?: return true
            val match = match(path, name, attrs)
            if (match != null) {
                batch += FileItem(
                    name = name,
                    path = path.toString(),
                    isDirectory = attrs.isDirectory,
                    size = if (attrs.isDirectory) 0 else attrs.size(),
                    modified = attrs.lastModifiedTime().toMillis(),
                    excerpt = match.ifEmpty { null },
                )
                found++
                flush(force = false)
            }
            return found < MAX_RESULTS
        }

        val rootPath = root.toPath()
        fun walk() = Files.walkFileTree(rootPath, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                progress.ensureActive()
                if (dir == rootPath) return FileVisitResult.CONTINUE
                val name = dir.fileName.toString()
                if (name == Trash.DIR_NAME || (!showHidden && name.startsWith("."))) return FileVisitResult.SKIP_SUBTREE
                return if (consider(dir, attrs)) FileVisitResult.CONTINUE else FileVisitResult.TERMINATE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (reading) progress.ensureActive()
                if (!showHidden && file.fileName.toString().startsWith(".")) return FileVisitResult.CONTINUE
                // Links are listed by the walk as "other" files; leave them out, like the copy code does.
                if (attrs.isSymbolicLink) return FileVisitResult.CONTINUE
                return if (consider(file, attrs)) FileVisitResult.CONTINUE else FileVisitResult.TERMINATE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
        })
        walk()
        if (query.inside && query.text.isNotBlank() && found < MAX_RESULTS) {
            flush(force = true)
            reading = true
            walk()
        }
        flush(force = true)
        return found >= MAX_RESULTS
    }

    /** Size in bytes of everything below [dir], skipping what cannot be read. */
    fun folderSize(dir: File, progress: Progress = Progress.None): Long {
        var total = 0L
        try {
            Files.walkFileTree(dir.toPath(), object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    progress.ensureActive()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            })
        } catch (_: IOException) {
            // A folder that vanished mid-walk simply counts for what was seen.
        }
        return total
    }
}
