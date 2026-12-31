package io.github.l0gic0l.filefold.util

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.Build
import android.os.ParcelFileDescriptor
import io.github.l0gic0l.filefold.core.Contents
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.core.FileTypes
import io.github.l0gic0l.filefold.core.TextDocument
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** What a file says about itself, in a few words, for the organizer to name it by. */
object FileClues {
    private const val READ = 64 * 1024
    private const val LENGTH = 400

    /** Empty when there is nothing to tell, which includes files that are damaged or locked. */
    fun of(context: Context, file: File): String = try {
        when (FileTypes.kindOf(file.name)) {
            FileKind.TEXT -> text(file)
            FileKind.PDF -> pdf(file)
            FileKind.DOCUMENT, FileKind.SPREADSHEET, FileKind.PRESENTATION -> if (FileTypes.extensionOf(file.name) in setOf("csv", "tsv")) text(file) else office(file)
            FileKind.IMAGE -> ExifInterface(file.path).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { "taken " + it.take(10).replace(':', '-') }.orEmpty()
            FileKind.AUDIO, FileKind.VIDEO, FileKind.APK ->
                MediaInfo.rows(context, file).filter { it.label in setOf("Title", "Artist", "Album", "App name", "Version") }.joinToString(", ") { "${it.label}: ${it.value}" }
            else -> ""
        }.take(LENGTH)
    } catch (_: Exception) {
        ""
    }

    private fun InputStream.start(): ByteArray = use { it.readNBytesCompat(READ) }

    /** InputStream.readNBytes only came with Android 13. */
    private fun InputStream.readNBytesCompat(most: Int): ByteArray {
        val bytes = ByteArray(most)
        var got = 0
        while (got < most) got += read(bytes, got, most - got).takeIf { it > 0 } ?: break
        return bytes.copyOf(got)
    }

    private fun text(file: File): String {
        val bytes = file.inputStream().start()
        return if (TextDocument.looksBinary(bytes)) "" else TextDocument.decode(bytes).text.take(LENGTH)
    }

    /** Android reads the text of a PDF from version 15 on. A scan has none. */
    private fun pdf(file: File, pages: Int = 1): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return ""
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { from ->
            PdfRenderer(from).use { pdf ->
                return (0 until minOf(pages, pdf.pageCount)).joinToString("\n") { n -> pdf.openPage(n).use { page -> page.textContents.joinToString(" ") { it.text } } }
            }
        }
    }

    /** All of a file's words, for searching. Of a long PDF only the first [PAGES] pages. */
    fun words(file: File): String = Contents.of(file) { pdf(it, PAGES) }

    private const val PAGES = 300

    /** Office files are ZIPs with their text in one of these. */
    private fun office(file: File): String = ZipFile(file).use { zip ->
        val entry = listOf("word/document.xml", "content.xml", "ppt/slides/slide1.xml", "xl/sharedStrings.xml").firstNotNullOfOrNull(zip::getEntry) ?: return ""
        plain(String(zip.getInputStream(entry).start()))
    }

    internal fun plain(xml: String): String = xml
        .replace(Regex("<[^>]*>?"), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace(Regex("\\s+"), " ").trim()
}
