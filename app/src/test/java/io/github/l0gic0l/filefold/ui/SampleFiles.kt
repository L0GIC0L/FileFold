package io.github.l0gic0l.filefold.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.robolectric.Robolectric
import java.io.File

/** Made-up files on the phone's storage, and the index of them that the recent files come from. */
fun writeSampleFiles() {
    val root = Environment.getExternalStorageDirectory()
    val now = System.currentTimeMillis()
    val names = listOf(
        "Documents/Budget.xlsx", "Pictures/Sunset.jpg", "Download/Manual.pdf", "Documents/Notes.md", "Music/Morning.flac", "Download/Backup.zip",
        "Documents/Letter.docx", "Documents/Talk.pptx", "Documents/Invoices/March.pdf", "Documents/Travel/Tickets.pdf", "Documents/app.kt", "Movies/Trip.mp4",
    )
    val files = names.mapIndexed { i, name ->
        File(root, name).apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(40_000 * (i + 1)))
            setLastModified(now - i * 3_600_000L)
        }
    }
    MediaIndex.files = files
    Robolectric.buildContentProvider(MediaIndex::class.java).create(MediaStore.AUTHORITY)
}

class MediaIndex : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor =
        MatrixCursor(arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_MODIFIED)).apply { files.forEach { addRow(arrayOf<Any>(it.path, it.lastModified() / 1000)) } }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        var files = emptyList<File>()
    }
}
