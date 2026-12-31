package io.github.l0gic0l.filefold.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompareTest {
    private fun file(name: String, modified: Long = 100_000, size: Long = 10) = FileItem(name, "/a/$name", false, size, modified)
    private fun folder(name: String, modified: Long = 100_000) = FileItem(name, "/a/$name", true, 0, modified)

    @Test
    fun `finds what is missing and what is newer`() {
        val here = listOf(file("only.txt"), file("new.txt", 200_000), file("old.txt", 50_000), file("Same.txt"), folder("Trip"), folder("Both", 900_000))
        val there = listOf(file("new.txt"), file("old.txt"), file("same.TXT"), folder("Both"), file("theirs.txt"))
        val c = Compare.folders(here, there)
        assertEquals(setOf("/a/only.txt", "/a/Trip"), c.missing)
        assertEquals(setOf("/a/new.txt"), c.newer)
        assertEquals("2 items are only here and 1 file is newer here", Compare.words(c))
    }

    @Test
    fun `the rounding of a memory card is no difference`() {
        assertEquals(emptySet<String>(), Compare.folders(listOf(file("a", 101_999)), listOf(file("a", 100_000))).all)
    }

    @Test
    fun `the clock of a server is not trusted by itself`() {
        val there = listOf(file("a"), file("b"), file("c", modified = 0))
        val here = listOf(file("a", 9_000_000), file("b", 9_000_000, size = 11), file("c", 9_000_000, size = 12))
        assertEquals("a time that is not known says nothing", setOf("/a/b"), Compare.folders(here, there, sameClock = false).newer)
    }

    @Test
    fun `a file and a folder of one name are left alone`() {
        assertEquals(emptySet<String>(), Compare.folders(listOf(file("x", 900_000)), listOf(folder("x"))).all)
        assertNull(Compare.words(Compare.folders(emptyList(), listOf(file("a")))))
    }
}
