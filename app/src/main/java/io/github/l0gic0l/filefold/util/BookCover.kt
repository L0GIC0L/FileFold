package io.github.l0gic0l.filefold.util

import android.util.Xml
import io.github.l0gic0l.filefold.core.FileTypes
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Finds the cover inside an e-book (EPUB) or a comic (CBZ), which are both ZIP files. */
object BookCover {
    private const val LARGEST_PICTURE = 32 * 1024 * 1024
    private const val LARGEST_TEXT = 4 * 1024 * 1024

    /** The cover's file as it lies in [book], or null if there is none to be found. */
    fun read(book: File): ByteArray? = ZipFile(book).use { zip ->
        val cover = if (FileTypes.extensionOf(book.name) == "cbz") firstPage(zip) else named(zip) ?: guessed(zip)
        cover?.let { zip.bytes(it, LARGEST_PICTURE) }
    }

    /** What the book itself calls its cover: EPUB 3 marks the picture, EPUB 2 points to it. */
    private fun named(zip: ZipFile): ZipEntry? {
        var packagePath: String? = null
        zip.tags("META-INF/container.xml") { if (packagePath == null && it.local == "rootfile") packagePath = it["full-path"] }
        val path = packagePath ?: return null
        val pictures = mutableMapOf<String, String>()
        var marked: String? = null
        var pointedTo: String? = null
        zip.tags(path) { tag ->
            val href = tag["href"]
            when {
                tag.local == "meta" && tag["name"] == "cover" -> pointedTo = tag["content"]
                tag.local == "item" && href != null && tag["media-type"].orEmpty().startsWith("image/") -> {
                    pictures[tag["id"].orEmpty()] = href
                    if ("cover-image" in tag["properties"].orEmpty().split(' ')) marked = href
                }
            }
        }
        // Some books point to the picture's file instead of its id.
        val href = marked ?: pointedTo?.let { to -> pictures[to] ?: pictures.values.firstOrNull { it == to } } ?: return null
        return zip.getEntry(resolve(path, href))
    }

    /** A book that does not say still tends to call the file "cover". */
    private fun guessed(zip: ZipFile): ZipEntry? = pictures(zip).filter { "cover" in it.name.substringAfterLast('/').lowercase() }.minByOrNull { it.name.length }

    /** The pages of a comic are in the order of their names, where page 2 comes before page 10. */
    private fun firstPage(zip: ZipFile): ZipEntry? = pictures(zip).minByOrNull { entry ->
        Regex("\\d+").replace(entry.name.lowercase()) { it.value.trimStart('0').padStart(12, '0') }
    }

    private fun pictures(zip: ZipFile) = zip.entries().asSequence()
        .filter { !it.isDirectory && FileTypes.isPreviewableImage(it.name) && !it.name.startsWith("__MACOSX/") && !it.name.substringAfterLast('/').startsWith(".") }

    /** The path in the ZIP that [href] means, seen from the file [from]. */
    internal fun resolve(from: String, href: String): String {
        val parts = from.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() }.toMutableList()
        for (part in android.net.Uri.decode(href.substringBefore('#')).split('/')) when (part) {
            "", "." -> Unit
            ".." -> parts.removeLastOrNull()
            else -> parts += part
        }
        return parts.joinToString("/")
    }

    private class Tag(val local: String, private val parser: XmlPullParser) {
        operator fun get(name: String): String? = parser.getAttributeValue(null, name)
    }

    private fun ZipFile.tags(path: String, onTag: (Tag) -> Unit) {
        val text = getEntry(path)?.let { bytes(it, LARGEST_TEXT) } ?: return
        val parser = Xml.newPullParser()
        parser.setInput(text.inputStream(), null)
        while (true) when (parser.next()) {
            XmlPullParser.END_DOCUMENT -> return
            XmlPullParser.START_TAG -> onTag(Tag(parser.name.substringAfter(':'), parser))
        }
    }

    /** What is in [entry], or null if that is more than [most] bytes, whatever the ZIP says about it. */
    private fun ZipFile.bytes(entry: ZipEntry, most: Int): ByteArray? =
        if (entry.size > most) null else getInputStream(entry).use { it.atMost(most + 1) }.takeIf { it.size <= most }

    private fun InputStream.atMost(most: Int): ByteArray = java.io.ByteArrayOutputStream().also { out ->
        val buffer = ByteArray(64 * 1024)
        while (out.size() < most) {
            val n = read(buffer, 0, minOf(buffer.size, most - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
    }.toByteArray()
}
