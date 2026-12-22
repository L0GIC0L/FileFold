package io.github.l0gic0l.filefold.util

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import io.github.l0gic0l.filefold.core.FileItem
import io.github.l0gic0l.filefold.core.Trash
import java.io.File

/** The files changed most recently on shared storage, from Android's media index. */
object RecentFiles {

    /**
     * Up to [limit] files changed since [since] (epoch milliseconds), newest first. The index
     * answers at once, where walking storage takes seconds. Items in the trash, and hidden ones
     * unless [showHidden], are left out; so is anything that has gone since it was indexed.
     */
    @Suppress("DEPRECATION") // DATA is the only way to get a path, and FileFold has access to all files.
    fun query(context: Context, since: Long, limit: Int, showHidden: Boolean): List<FileItem> {
        val columns = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_MODIFIED)
        val args = Bundle().apply {
            // Folders have no MIME type in the index.
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DATE_MODIFIED} >= ? AND ${MediaStore.MediaColumns.MIME_TYPE} IS NOT NULL")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf((since / 1000).toString()))
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
            // Room for rows filtered out below.
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit * 6)
        }
        val paths = ArrayList<String>()
        try {
            context.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, args, null)?.use { cursor ->
                while (cursor.moveToNext()) cursor.getString(0)?.let(paths::add)
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return paths.asSequence()
            .filter { path -> !Trash.isInTrash(path) && (showHidden || path.split('/').none { it.startsWith(".") }) }
            .map(::File)
            .filter { it.isFile }
            .map(io.github.l0gic0l.filefold.core.FileOps::toItem)
            .take(limit)
            .toList()
    }
}
