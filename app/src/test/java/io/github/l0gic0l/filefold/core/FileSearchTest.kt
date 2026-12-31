package io.github.l0gic0l.filefold.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileSearchTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun write(path: String, bytes: Int = 4, ageDays: Int = 100): File = File(tmp.root, path).apply {
        parentFile!!.mkdirs()
        writeBytes(ByteArray(bytes))
        setLastModified(now - ageDays * day)
    }

    private fun find(query: SearchQuery, showHidden: Boolean = false, root: File = tmp.root): List<String> {
        val found = ArrayList<FileItem>()
        FileSearch.search(root, query, showHidden, now) { found += it }
        return found.map { it.path.removePrefix(tmp.root.path + "/") }.sorted()
    }

    @Test
    fun `finds names at any depth, ignoring case`() {
        write("Report.pdf")
        write("work/2026/annual report final.docx")
        write("work/notes.txt")
        assertEquals(listOf("Report.pdf", "work/2026/annual report final.docx"), find(SearchQuery("report")))
    }

    @Test
    fun `every word must appear, in any order`() {
        write("annual report final.docx")
        write("report draft.docx")
        assertEquals(listOf("annual report final.docx"), find(SearchQuery("final  REPORT")))
    }

    @Test
    fun `folders match by name too`() {
        write("Holiday photos/a.jpg")
        write("other/holiday.txt")
        assertEquals(listOf("Holiday photos", "other/holiday.txt"), find(SearchQuery("holiday")))
    }

    @Test
    fun `wildcards match the whole name`() {
        write("IMG_001.jpg")
        write("IMG_002.jpeg")
        write("my IMG_003.jpg")
        write("IMG_004.png")
        // A question mark stands for exactly one character.
        assertEquals(listOf("IMG_002.jpeg"), find(SearchQuery("img_*.jp?g")))
        assertEquals(listOf("IMG_001.jpg", "IMG_002.jpeg"), find(SearchQuery("IMG_*.jp*")))
        // Characters that mean something in a regular expression are taken literally.
        write("a+b (1).txt")
        assertEquals(listOf("a+b (1).txt"), find(SearchQuery("a+b (?).*")))
    }

    @Test
    fun `type filter lists a kind of file everywhere, without any text`() {
        write("a.jpg")
        write("deep/er/b.PNG")
        write("deep/c.mp4")
        write("deep/images/readme.txt")
        assertEquals(listOf("a.jpg", "deep/er/b.PNG"), find(SearchQuery(group = SortGroup.IMAGES)))
        assertEquals(listOf("deep/c.mp4"), find(SearchQuery(group = SortGroup.VIDEOS)))
    }

    @Test
    fun `recent and large filters`() {
        write("old.txt", ageDays = 30)
        write("new.txt", ageDays = 2)
        write("docs/fresh.pdf", ageDays = 0)
        // Only files: the folder "docs" was changed just now too, but is not listed.
        assertEquals(listOf("docs/fresh.pdf", "new.txt"), find(SearchQuery(recent = true)))

        val big = write("big.bin")
        java.io.RandomAccessFile(big, "rw").use { it.setLength(FileSearch.LARGE_BYTES) }
        assertEquals(listOf("big.bin"), find(SearchQuery(large = true)))
        assertEquals(emptyList<String>(), find(SearchQuery("old", large = true)))
    }

    @Test
    fun `hidden items and the trash are left out`() {
        write(".secret/match.txt")
        write(".match.txt")
        write("match.txt")
        write("${Trash.DIR_NAME}/1-0/match.txt")
        assertEquals(listOf("match.txt"), find(SearchQuery("match")))
        assertEquals(listOf(".match.txt", ".secret/match.txt", "match.txt"), find(SearchQuery("match"), showHidden = true))
    }

    @Test
    fun `the folder being searched is not a result`() {
        write("notes/notes.txt")
        assertEquals(listOf("notes/notes.txt"), find(SearchQuery("notes"), root = File(tmp.root, "notes")))
    }

    @Test
    fun `stops at the limit and says so`() {
        repeat(FileSearch.MAX_RESULTS + 50) { write("many/f$it.txt") }
        var count = 0
        val truncated = FileSearch.search(tmp.root, SearchQuery("f"), false, now) { count += it.size }
        assertTrue(truncated)
        assertEquals(FileSearch.MAX_RESULTS, count)
        assertFalse(FileSearch.search(tmp.root, SearchQuery("f1.txt"), false, now) { })
    }

    @Test
    fun `can be cancelled`() {
        write("a/b/c.txt")
        assertThrows(CancellationException::class.java) {
            FileSearch.search(tmp.root, SearchQuery("c"), false, now, Progress(isActive = { false })) { }
        }
    }

    @Test
    fun `an empty query is not active`() {
        assertFalse(SearchQuery("   ").isActive)
        assertTrue(SearchQuery("x").isActive)
        assertTrue(SearchQuery(group = SortGroup.AUDIO).isActive)
        assertTrue(SearchQuery(recent = true).isActive)
    }

    @Test
    fun `folder size adds up everything below`() {
        write("a/one.bin", bytes = 100)
        write("a/b/two.bin", bytes = 250)
        write("a/b/c/.hidden", bytes = 50)
        assertEquals(400L, FileSearch.folderSize(File(tmp.root, "a")))
        assertEquals(0L, FileSearch.folderSize(File(tmp.root, "missing")))
    }

    private fun inside(text: String, group: SortGroup? = null): Map<String, String?> {
        val found = ArrayList<FileItem>()
        FileSearch.search(tmp.root, SearchQuery(text, group = group, inside = true), false, now) { found += it }
        return found.associate { it.name to it.excerpt }
    }

    private fun zip(name: String, vararg entries: Pair<String, String>) = ZipOutputStream(write(name).outputStream()).use { out ->
        for ((path, text) in entries) { out.putNextEntry(ZipEntry(path)); out.write(text.toByteArray()) }
    }

    @Test
    fun `finds words inside files after those in names`() {
        write("a/notes.txt").writeText("Shopping\nThe Rent is due\ton Friday")
        write("z rent.txt")
        write("photo.jpg").writeText("rent")
        write(".hidden.txt").writeText("rent")
        assertEquals(listOf("z rent.txt" to null, "notes.txt" to "Shopping The Rent is due on Friday"), inside("rent").toList())
        assertEquals("only when asked", listOf("z rent.txt"), find(SearchQuery("rent")))
        assertEquals("some words in the name, others inside", setOf("notes.txt"), inside("notes friday").keys)
        assertEquals("every word must be there", emptySet<String>(), inside("rent monday").keys)
        assertEquals("a pattern is about names", setOf("z rent.txt"), inside("z*").keys)
        assertEquals(emptySet<String>(), inside("friday", SortGroup.CODE).keys)
    }

    @Test
    fun `finds words in documents`() {
        zip("word.docx", "word/document.xml" to "<w:p><w:r><w:t>The ten</w:t></w:r><w:r><w:t>ancy &amp; more</w:t></w:r></w:p><w:p><w:t>Next</w:t></w:p>", "word/styles.xml" to "<w:style w:name=\"tenancy\"/>")
        zip("sheet.xlsx", "xl/sharedStrings.xml" to "<sst><si><t>Tenancy</t></si><si><t>Costs</t></si></sst>")
        zip("slides.pptx", "ppt/slides/slide10.xml" to "<a:p><a:t>last tenancy</a:t></a:p>", "ppt/slides/slide2.xml" to "<a:p><a:t>first</a:t></a:p>")
        zip("open.odt", "content.xml" to "<text:p>Our<text:s/>tenancy&#8217;s end</text:p>")
        zip("book.epub", "OEBPS/one.xhtml" to "<html><style>p { x: tenancy }</style><p>A <i>ten</i>ancy</p></html>")
        write("page.html").writeText("<p class=\"tenancy\">nothing</p>")
        write("broken.docx").writeText("tenancy")
        assertEquals(
            mapOf("word.docx" to "The tenancy & more Next", "sheet.xlsx" to "Tenancy Costs", "slides.pptx" to "first last tenancy", "open.odt" to "Our tenancy’s end", "book.epub" to "A tenancy"),
            inside("tenancy"),
        )
    }

    @Test
    fun `an excerpt is cut at words`() {
        val text = "one two three four five six seven eight nine ten " + "word ".repeat(60)
        val cut = Contents.excerpt(text, listOf("TEN"))!!
        assertTrue(cut, cut.startsWith("…") && " ten word" in cut && cut.endsWith("…") && cut.length < 130)
        assertTrue(cut, cut.drop(1).substringBefore(' ') in text.split(' '))
        assertEquals("…needle", Contents.excerpt("x".repeat(100) + " needle", listOf("needle")))
        assertEquals("a < b & c &x", Contents.words("a &lt; b &amp; c &x"))
    }
}
