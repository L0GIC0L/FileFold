package io.github.l0gic0l.filefold.remote

import io.github.l0gic0l.filefold.core.FileOps
import io.github.l0gic0l.filefold.core.Progress
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** A file on a drive is no longer the one that was opened: someone else changed or removed it meanwhile. */
class ChangedOnDriveException(name: String) : IOException("\"$name\" has changed on the drive since you opened it")

/** Copying between the phone and a network drive, and work on whole folders of a drive. */
object RemoteTransfers {

    /** Added to the name of a file still being downloaded. */
    const val PART = ".part"

    /** Bytes in [entries], descending into folders. */
    fun totalSize(fs: RemoteFs, entries: List<RemoteEntry>, progress: Progress = Progress.None): Long {
        var total = 0L
        for (entry in entries) {
            progress.ensureActive()
            total += if (entry.isDirectory) totalSize(fs, fs.list(entry.path), progress) else entry.size
        }
        return total
    }

    /** Copies [entries] from the drive into [destDir], replacing only what [replace] allows. Returns what was created there. */
    fun download(
        fs: RemoteFs, entries: List<RemoteEntry>, destDir: File, progress: Progress, replace: FileOps.Replace = FileOps.Replace.None,
    ): List<File> {
        if (!destDir.isDirectory) throw IOException("Destination folder no longer exists")
        if (progress.total == 0L) progress.total = totalSize(fs, entries, progress)
        return entries.map { entry ->
            val target = FileOps.uniqueTarget(destDir, entry.name)
            replace.settle(entry.name, downloadInto(fs, entry, target, progress))
        }
    }

    private fun downloadInto(fs: RemoteFs, entry: RemoteEntry, target: File, progress: Progress): File {
        progress.ensureActive()
        var saved = target
        if (entry.isDirectory) {
            if (!target.mkdirs() && !target.isDirectory) throw IOException("Could not create \"${target.name}\"")
            for (child in fs.list(entry.path)) downloadInto(fs, child, File(target, child.name), progress)
        } else {
            progress.start(entry.name)
            // Under a name of its own until it is whole: if Android kills the app part way, what is
            // left behind cannot be mistaken for the finished file.
            // The name is cut short so that adding to it cannot make it too long for the phone's storage.
            val part = FileOps.uniqueTarget(target.parentFile!!, target.name.take(60) + PART)
            try {
                part.outputStream().use { fs.read(entry.path, it, progress) }
                // Another transfer may have taken the name while this one ran.
                if (target.exists()) saved = FileOps.uniqueTarget(target.parentFile!!, target.name)
                if (!part.renameTo(saved)) throw IOException("Could not create \"${target.name}\"")
            } catch (e: Throwable) {
                part.delete()
                throw e
            }
        }
        if (entry.modified > 0) saved.setLastModified(entry.modified)
        return saved
    }

    /**
     * Copies [files] from the phone into the drive folder [destDir]. Files there called one of
     * [replace] are replaced, anything else gets a number. Returns the new paths.
     */
    fun upload(fs: RemoteFs, files: List<File>, destDir: String, progress: Progress, replace: Set<String> = emptySet()): List<String> {
        // What is already done was another step of the same job, such as extracting these files.
        progress.total = maxOf(progress.total, progress.done + FileOps.totalSize(files, progress))
        return files.map { file ->
            if (!file.exists()) throw IOException("\"${file.name}\" no longer exists")
            val target = uniquePath(fs, destDir, file.name)
            uploadInto(fs, file, target, progress)
            settle(fs, destDir, file.name, target, replace)
        }
    }

    /**
     * Gives the finished file at [arrived] the [name] it was meant to have, deleting the old file
     * of that name if it is in [replace]. Folders are never replaced.
     */
    private fun settle(fs: RemoteFs, dir: String, name: String, arrived: String, replace: Set<String>): String {
        val wanted = RemotePath.join(dir, name)
        if (name !in replace || arrived == wanted) return arrived
        val old = fs.stat(wanted)
        if (old != null && old.isDirectory || fs.stat(arrived)?.isDirectory != false) return arrived
        if (old != null) fs.delete(old)
        fs.rename(arrived, wanted)
        return wanted
    }

    private fun uploadInto(fs: RemoteFs, file: File, target: String, progress: Progress) {
        progress.ensureActive()
        if (Files.isSymbolicLink(file.toPath())) return
        if (file.isDirectory) {
            fs.mkdir(target)
            for (child in file.listFiles().orEmpty()) uploadInto(fs, child, RemotePath.join(target, child.name), progress)
        } else {
            progress.start(file.name)
            try {
                file.inputStream().use { fs.write(target, it, progress) }
            } catch (e: Throwable) {
                runCatching { fs.delete(RemoteEntry(file.name, target, isDirectory = false, size = 0, modified = 0)) }
                throw e
            }
        }
    }

    /**
     * Puts an edited file back at [path], where [opened] is the entry it was read from; null to
     * save whatever is there now. The file is rewritten in place rather than swapped for a new
     * one, so that it keeps its owner and permissions on the server. [onWriting] is called just
     * before the old contents go. Returns its new entry.
     */
    fun saveBack(fs: RemoteFs, edited: File, path: String, opened: RemoteEntry?, onWriting: () -> Unit = {}): RemoteEntry {
        val name = RemotePath.name(path)
        if (opened != null) {
            val now = fs.stat(path)
            if (now == null || now.size != opened.size || now.modified != opened.modified) throw ChangedOnDriveException(name)
        }
        onWriting()
        edited.inputStream().use { fs.write(path, it) }
        val saved = fs.stat(path)
        if (saved?.size != edited.length()) throw IOException("\"$name\" did not arrive whole on the drive")
        return saved
    }

    /** A name in [dir] that is free: "report.pdf", else "report (1).pdf", "report (2).pdf"… */
    fun uniquePath(fs: RemoteFs, dir: String, name: String): String {
        var candidate = RemotePath.join(dir, name)
        if (fs.stat(candidate) == null) return candidate
        val lower = name.lowercase()
        val compound = listOf(".tar.gz", ".tar.bz2", ".tar.xz").firstOrNull { lower.endsWith(it) && lower.length > it.length }
        val dot = if (compound != null) name.length - compound.length else name.lastIndexOf('.')
        val (stem, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        var counter = 1
        while (fs.stat(candidate) != null) {
            candidate = RemotePath.join(dir, "$stem ($counter)$ext")
            counter++
        }
        return candidate
    }

    /** Deletes files and folders from the drive, folders with everything inside them. */
    fun delete(fs: RemoteFs, entries: List<RemoteEntry>, progress: Progress) {
        for (entry in entries) {
            progress.start(entry.name)
            deleteRecursively(fs, entry, progress)
        }
    }

    private fun deleteRecursively(fs: RemoteFs, entry: RemoteEntry, progress: Progress) {
        progress.ensureActive()
        if (entry.isDirectory) for (child in fs.list(entry.path)) deleteRecursively(fs, child, progress)
        fs.delete(entry)
    }

    /**
     * Moves [entries] into [destDir] on the same drive. Moving a folder into itself is refused,
     * and names already taken get a number unless they are in [replace]. Returns the new paths.
     */
    fun move(
        fs: RemoteFs, entries: List<RemoteEntry>, destDir: String, progress: Progress, replace: Set<String> = emptySet(),
    ): List<String> = entries.map { entry ->
        progress.ensureActive()
        progress.start(entry.name)
        if (entry.isDirectory && RemotePath.isWithin(destDir, entry.path)) throw IOException("Cannot put \"${entry.name}\" inside itself")
        if (RemotePath.parent(entry.path) == RemotePath.normalize(destDir)) return@map entry.path
        val target = uniquePath(fs, destDir, entry.name)
        fs.rename(entry.path, target)
        settle(fs, destDir, entry.name, target, replace)
    }

    /**
     * Copies [entries] from one drive (or one place on it) to another, through a temporary
     * folder on the phone. Returns the new paths.
     */
    fun copyBetween(
        from: RemoteFs, entries: List<RemoteEntry>, to: RemoteFs, destDir: String, tempDir: File, progress: Progress,
        replace: Set<String> = emptySet(),
    ): List<String> {
        val staging = File(tempDir, "transfer-${System.nanoTime()}").apply { mkdirs() }
        try {
            // Every byte travels twice: down to the phone, then up.
            progress.total = totalSize(from, entries, progress) * 2
            val local = download(from, entries, staging, progress)
            return upload(to, local, destDir, progress, replace)
        } finally {
            staging.deleteRecursively()
        }
    }
}
