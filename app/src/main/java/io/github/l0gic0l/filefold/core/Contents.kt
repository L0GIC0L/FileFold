package io.github.l0gic0l.filefold.core

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/** The words in a file, for the search to look through. */
object Contents {
    /** How much of a file is read. Text beyond this is not searched. */
    const val LIMIT = 5 * 1024 * 1024

    private val office = setOf("docx", "dotx", "odt", "xlsx", "xlsm", "ods", "pptx", "ppsx", "odp", "epub")

    /** Whether there are words to be had from a file with this [name]. */
    fun readable(name: String): Boolean = FileTypes.isText(name) || FileTypes.extensionOf(name) in office + setOf("csv", "tsv", "pdf", "fb2")

    /** Empty for a file that is damaged or locked, or has no words. [pdf] reads PDFs, which only Android itself can. */
    fun of(file: File, pdf: (File) -> String = { "" }): String = try {
        when (FileTypes.extensionOf(file.name)) {
            "pdf" -> pdf(file)
            in office -> zipped(file)
            "fb2", "html", "htm", "xhtml" -> words(text(file))
            else -> text(file)
        }
    } catch (_: IOException) {
        ""
    } catch (_: RuntimeException) {
        ""
    }

    private fun InputStream.start(most: Int): ByteArray = use {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (out.size() < most) out.write(buffer, 0, it.read(buffer, 0, minOf(buffer.size, most - out.size())).takeIf { n -> n > 0 } ?: break)
        out.toByteArray()
    }

    private fun text(file: File): String {
        val bytes = file.inputStream().start(LIMIT)
        return if (TextDocument.looksBinary(bytes)) "" else TextDocument.decode(bytes).text
    }

    /** Office files and e-books are ZIPs with their text in a few of the entries. */
    private fun zipped(file: File): String = ZipFile(file).use { zip ->
        var left = LIMIT
        buildString {
            for (entry in zip.entries().asSequence().filter { holdsText(it.name) }.sortedWith { a, b -> NaturalOrder.compare(a.name, b.name) }) {
                if (left <= 0) break
                val bytes = zip.getInputStream(entry).start(left)
                left -= bytes.size
                append(words(String(bytes))).append('\n')
            }
        }
    }

    private val parts = Regex("""word/(document|footnotes|endnotes|comments|header\d*|footer\d*)\.xml|content\.xml|xl/sharedStrings\.xml|ppt/(slides/slide|notesSlides/notesSlide)\d+\.xml|.*\.x?html?""")
    private fun holdsText(entry: String) = parts.matches(entry)

    /** Tags that end a word. All others can stand in the middle of one, because Word splits words wherever the spelling was checked. */
    private val breaks = setOf(
        "p", "br", "tab", "s", "si", "h", "h1", "h2", "h3", "h4", "h5", "h6", "li", "div", "td", "th", "tr", "title", "table-cell", "tc", "v", "section", "blockquote", "line-break", "body", "option",
    )

    /** The text between the tags of [xml]. */
    internal fun words(xml: String): String = buildString {
        var i = 0
        while (i < xml.length) {
            val c = xml[i]
            if (c == '<') {
                val end = xml.indexOf('>', i)
                if (end < 0) break
                var from = i + 1
                if (xml[from] == '/') from++
                var to = from
                while (to < end && !xml[to].isWhitespace() && xml[to] != '/') to++
                val tag = xml.substring(from, to).substringAfterLast(':').lowercase()
                if (tag in breaks) append(' ')
                // What stands in these is not for reading.
                val close = if (xml[i + 1] != '/' && xml[end - 1] != '/' && (tag == "script" || tag == "style")) xml.indexOf("</$tag", end, ignoreCase = true) else -1
                i = if (close >= 0) close else end + 1
            } else if (c == '&') {
                val end = xml.indexOf(';', i).takeIf { it in i + 2..i + 10 }
                val char = end?.let { entity(xml.substring(i + 1, it)) }
                append(char ?: "&")
                i = if (char != null) end + 1 else i + 1
            } else {
                append(c)
                i++
            }
        }
    }

    private fun entity(name: String): String? = when (name) {
        "amp" -> "&"
        "lt" -> "<"
        "gt" -> ">"
        "quot" -> "\""
        "apos" -> "'"
        "nbsp" -> " "
        else -> when {
            name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> null
        }?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }
    }

    /** The words around the first of [terms] in [text], on one line, or null unless all of them are in it. */
    fun excerpt(text: String, terms: List<String>): String? {
        val found = terms.map { text.indexOf(it, ignoreCase = true) }
        if (found.isEmpty() || found.any { it < 0 }) return null
        val at = found.min()
        // Starts at a word, close enough in front that the match is seen on a narrow phone.
        val from = if (at <= BEFORE) 0 else (text.indexOfAny(charArrayOf(' ', '\n', '\t'), at - BEFORE).takeIf { it in 0..<at } ?: (at - 1)) + 1
        val to = minOf(text.length, at + AFTER)
        val line = text.substring(from, to).replace(Regex("\\s+"), " ").trim()
        return (if (from > 0) "…" else "") + line + if (to < text.length) "…" else ""
    }

    private const val BEFORE = 24
    private const val AFTER = 90
}
