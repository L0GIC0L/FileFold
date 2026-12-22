package io.github.l0gic0l.filefold.remote

import io.github.l0gic0l.filefold.core.Progress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException

/**
 * What every kind of network drive must do. Each protocol's test runs these against a real
 * server, in a fresh folder [base] on it.
 */
abstract class RemoteFsContract {

    @get:Rule
    val tmp = TemporaryFolder()

    /** A server account that works. */
    abstract fun server(): RemoteServer

    /** An empty folder on the server for this test, relative to the drive's top. */
    open val base: String = "contract-${System.nanoTime()}"

    /**
     * Runs [block] with [base] ready, then removes [base] again, so a real shared folder used for
     * testing (see SmbFsTest) is left as it was found.
     */
    protected fun connected(server: RemoteServer = server(), block: (RemoteFs) -> Unit) =
        RemoteFs.open(server).use { fs ->
            if (fs.stat(base) == null) fs.mkdir(base)
            try {
                block(fs)
            } finally {
                fs.stat(base)?.let { RemoteTransfers.delete(fs, listOf(it), Progress.None) }
            }
        }

    private fun RemoteFs.writeText(path: String, text: String) = write(path, text.byteInputStream())
    private fun RemoteFs.readText(path: String) = ByteArrayOutputStream().also { read(path, it) }.toString(Charsets.UTF_8)

    @Test
    fun `files and folders can be made, listed, read, renamed and deleted`() = connected { fs ->
        fs.mkdir("$base/docs")
        fs.writeText("$base/docs/notes.txt", "hello over the network")
        fs.writeText("$base/top.txt", "top")

        val listed = fs.list(base).associateBy { it.name }
        assertEquals(setOf("docs", "top.txt"), listed.keys)
        assertTrue(listed.getValue("docs").isDirectory)
        assertEquals(3L, listed.getValue("top.txt").size)
        assertEquals("$base/top.txt", listed.getValue("top.txt").path)

        assertEquals("hello over the network", fs.readText("$base/docs/notes.txt"))
        val stat = fs.stat("$base/docs/notes.txt")
        assertNotNull(stat)
        assertFalse(stat!!.isDirectory)
        assertEquals(22L, stat.size)
        assertTrue(fs.stat("$base/docs")!!.isDirectory)
        assertNull(fs.stat("$base/nothing-here.txt"))

        fs.rename("$base/top.txt", "$base/docs/moved.txt")
        assertNull(fs.stat("$base/top.txt"))
        assertEquals("top", fs.readText("$base/docs/moved.txt"))

        // Writing again replaces the file.
        fs.writeText("$base/docs/moved.txt", "replaced")
        assertEquals("replaced", fs.readText("$base/docs/moved.txt"))

        fs.delete(fs.stat("$base/docs/moved.txt")!!)
        assertNull(fs.stat("$base/docs/moved.txt"))
    }

    @Test
    fun `whole folders go up and come back the same`() = connected { fs ->
        val local = tmp.newFolder("album")
        File(local, "a.txt").writeText("alpha")
        File(local, "deep/er").mkdirs()
        File(local, "deep/er/b.bin").writeBytes(ByteArray(200_000) { (it % 251).toByte() })

        val uploaded = RemoteTransfers.upload(fs, listOf(local), base, Progress())
        assertEquals(listOf("$base/album"), uploaded)
        // Uploading again picks a new name rather than overwriting.
        assertEquals(listOf("$base/album (1)"), RemoteTransfers.upload(fs, listOf(local), base, Progress()))
        assertEquals(200_005L, RemoteTransfers.totalSize(fs, listOf(fs.stat("$base/album")!!)))

        val back = tmp.newFolder("back")
        val downloaded = RemoteTransfers.download(fs, listOf(fs.stat("$base/album")!!), back, Progress())
        assertEquals(listOf(File(back, "album")), downloaded)
        assertEquals("alpha", File(back, "album/a.txt").readText())
        assertTrue(File(local, "deep/er/b.bin").readBytes().contentEquals(File(back, "album/deep/er/b.bin").readBytes()))

        RemoteTransfers.delete(fs, listOf(fs.stat("$base/album")!!, fs.stat("$base/album (1)")!!), Progress())
        assertEquals(emptyList<RemoteEntry>(), fs.list(base))
    }

    @Test
    fun `moving within the drive keeps names unique and refuses a folder into itself`() = connected { fs ->
        fs.mkdir("$base/src")
        fs.mkdir("$base/dest")
        fs.writeText("$base/src/a.txt", "1")
        fs.writeText("$base/dest/a.txt", "2")

        val moved = RemoteTransfers.move(fs, listOf(fs.stat("$base/src/a.txt")!!), "$base/dest", Progress())
        assertEquals(listOf("$base/dest/a (1).txt"), moved)
        assertEquals("1", fs.readText("$base/dest/a (1).txt"))
        assertThrows(java.io.IOException::class.java) {
            RemoteTransfers.move(fs, listOf(fs.stat("$base/src")!!), "$base/src", Progress())
        }
    }

    @Test
    fun `replacing works in every direction and leaves folders alone`() = connected { fs ->
        val local = tmp.newFolder("local")
        val a = File(local, "a.txt").apply { writeText("from phone") }
        val dir = File(local, "dir").apply { mkdir() }
        fs.mkdir("$base/src")
        fs.mkdir("$base/dest")
        fs.mkdir("$base/dest/dir")
        fs.writeText("$base/dest/a.txt", "old")
        fun names() = fs.list("$base/dest").map { it.name }.sorted()

        val up = RemoteTransfers.upload(fs, listOf(a, dir), "$base/dest", Progress(), setOf("a.txt", "dir"))
        assertEquals(listOf("$base/dest/a.txt", "$base/dest/dir (1)"), up)
        assertEquals("from phone", fs.readText("$base/dest/a.txt"))
        assertEquals(listOf("a.txt", "dir", "dir (1)"), names())

        fs.writeText("$base/src/a.txt", "from drive")
        val source = listOf(fs.stat("$base/src/a.txt")!!)
        RemoteTransfers.copyBetween(fs, source, fs, "$base/dest", tmp.root, Progress(), setOf("a.txt"))
        assertEquals("from drive", fs.readText("$base/dest/a.txt"))

        val replace = io.github.l0gic0l.filefold.core.FileOps.Replace(setOf("a.txt")) { it.delete() }
        assertEquals(listOf(a), RemoteTransfers.download(fs, source, local, Progress(), replace))
        assertEquals("from drive", a.readText())

        fs.writeText("$base/dest/a.txt", "old again")
        assertEquals(listOf("$base/dest/a.txt"), RemoteTransfers.move(fs, source, "$base/dest", Progress(), setOf("a.txt")))
        assertEquals("from drive", fs.readText("$base/dest/a.txt"))
        assertNull(fs.stat("$base/src/a.txt"))
        assertEquals(listOf("a.txt", "dir", "dir (1)"), names())
    }

    @Test
    fun `an edited file is saved back, but not over someone else's change unasked`() = connected { fs ->
        val path = "$base/notes.txt"
        val edited = tmp.newFile("notes.txt")
        fs.writeText(path, "a longer first version")
        val opened = fs.stat(path)!!

        edited.writeText("mine")
        val saved = RemoteTransfers.saveBack(fs, edited, path, opened)
        assertEquals("mine", fs.readText(path))
        assertEquals(fs.stat(path), saved)
        edited.writeText("mine, again")
        RemoteTransfers.saveBack(fs, edited, path, saved)
        assertEquals("mine, again", fs.readText(path))

        fs.writeText(path, "someone else was here")
        assertThrows(ChangedOnDriveException::class.java) { RemoteTransfers.saveBack(fs, edited, path, saved) }
        assertEquals("someone else was here", fs.readText(path))
        RemoteTransfers.saveBack(fs, edited, path, null)
        assertEquals("mine, again", fs.readText(path))

        fs.delete(fs.stat(path)!!)
        assertThrows(ChangedOnDriveException::class.java) { RemoteTransfers.saveBack(fs, edited, path, saved) }
    }

    @Test
    fun `a cancelled download leaves no partial file`() = connected { fs ->
        fs.writeText("$base/big.txt", "x".repeat(300_000))
        val dest = tmp.newFolder("dest")
        assertThrows(CancellationException::class.java) {
            RemoteTransfers.download(fs, listOf(fs.stat("$base/big.txt")!!), dest, Progress(isActive = { false }))
        }
        assertEquals(emptyList<String>(), dest.list()!!.toList())
    }

    @Test
    fun `a download cancelled part way through stops as a cancel`() = connected { fs ->
        fs.writeText("$base/big.txt", "x".repeat(300_000))
        val dest = tmp.newFolder("dest")
        // Still wanted while the transfer starts, then cancelled after the first chunk arrives.
        var checks = 0
        assertThrows(CancellationException::class.java) {
            RemoteTransfers.download(fs, listOf(fs.stat("$base/big.txt")!!), dest, Progress(isActive = { checks++ < 3 }))
        }
        assertEquals(emptyList<String>(), dest.list()!!.toList())
    }

    @Test
    fun `the connection still works after a download is cancelled part way through`() = connected { fs ->
        fs.writeText("$base/big.txt", "x".repeat(300_000))
        var checks = 0
        assertThrows(CancellationException::class.java) {
            fs.read("$base/big.txt", ByteArrayOutputStream(), Progress(isActive = { checks++ < 3 }))
        }
        // Give the server time to answer for the abandoned transfer. That late answer must not be
        // taken for the answer to the next command.
        Thread.sleep(500)
        assertEquals(300_000L, fs.stat("$base/big.txt")?.size)
        assertEquals(listOf("big.txt"), fs.list(base).map { it.name })
    }

    @Test
    fun `the connection still works after an upload is cancelled part way through`() = connected { fs ->
        var checks = 0
        assertThrows(CancellationException::class.java) {
            fs.write("$base/big.txt", ByteArray(300_000).inputStream(), Progress(isActive = { checks++ < 3 }))
        }
        Thread.sleep(500)
        fs.writeText("$base/small.txt", "after")
        assertEquals("after", fs.readText("$base/small.txt"))
        assertEquals(5L, fs.stat("$base/small.txt")?.size)
    }

    @Test
    fun `a dropped connection fails in plain words, never with a raw library error`() {
        // The app replaces a stale connection only when it fails with RemoteException;
        // anything else escaped as a crash.
        val fs = RemoteFs.open(server())
        fs.close()
        val calls = listOf<Pair<String, () -> Unit>>(
            "stat" to { fs.stat("$base/a.txt") },
            "list" to { fs.list("") },
            "read" to { fs.read("$base/a.txt", ByteArrayOutputStream()) },
            "write" to { fs.writeText("$base/a.txt", "x") },
            "mkdir" to { fs.mkdir("$base/d") },
            "rename" to { fs.rename("$base/a.txt", "$base/b.txt") },
            "delete" to { fs.delete(RemoteEntry("a.txt", "$base/a.txt", isDirectory = false, size = 1, modified = 0)) },
        )
        for ((name, call) in calls) {
            val error = runCatching(call).exceptionOrNull()
            assertTrue("$name on a closed connection threw $error", error is RemoteException)
        }
    }

    @Test
    fun `a wrong password is refused in plain words`() {
        val error = assertThrows(RemoteException::class.java) { RemoteFs.open(server().copy(password = "not-the-password")).close() }
        assertTrue(error.message, error.message!!.contains("not accepted"))
    }

    /** A drive whose connection is closed once, after [cutAfter] bytes have been moved. */
    private inner class Flaky(private val cutAfter: Long) {
        val progress = Progress()
        var connections = 0
        private var live: RemoteFs? = null
        val fs = ReconnectingFs(progress, firstWaitMs = 10) { RemoteFs.open(server()).also { live = it; connections++ } }

        fun maybeCut() {
            if (connections == 1 && progress.done >= cutAfter) live!!.close()
        }
    }

    private fun bigFile(name: String) = File(tmp.root, name).apply { writeBytes(java.util.Random(7).run { ByteArray(3_000_000).also(::nextBytes) }) }

    @Test
    fun `reading and writing can start part way through a file`() = connected { fs ->
        fs.writeText("$base/a.txt", "hello ")
        fs.write("$base/a.txt", "world".byteInputStream(), offset = 6)
        assertEquals("hello world", fs.readText("$base/a.txt"))
        val out = ByteArrayOutputStream()
        fs.read("$base/a.txt", out, offset = 6)
        assertEquals("world", out.toString())
        // An offset must not stick to the next transfer.
        assertEquals("hello world", fs.readText("$base/a.txt"))
        assertTrue(fs.isAlive())
    }

    @Test
    fun `a download carries on where it was when the connection drops`() = connected { fs ->
        val local = bigFile("big.bin")
        fs.write("$base/big.bin", local.inputStream())
        val flaky = Flaky(cutAfter = 1_000_000)
        val out = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                super.write(b, off, len)
                flaky.maybeCut()
            }
        }
        flaky.fs.use { it.read("$base/big.bin", out, flaky.progress) }
        assertEquals(2, flaky.connections)
        assertTrue(local.readBytes().contentEquals(out.toByteArray()))
        assertEquals(3_000_000L, flaky.progress.done)
    }

    @Test
    fun `an upload carries on where it was when the connection drops`() = connected { fs ->
        val local = bigFile("big.bin")
        val flaky = Flaky(cutAfter = 1_000_000)
        val input = object : java.io.FileInputStream(local) {
            override fun read(b: ByteArray): Int = super.read(b).also { flaky.maybeCut() }
        }
        flaky.fs.use { it.write("$base/big.bin", input, flaky.progress) }
        assertEquals(2, flaky.connections)
        val out = ByteArrayOutputStream().also { fs.read("$base/big.bin", it) }
        assertTrue(local.readBytes().contentEquals(out.toByteArray()))
        assertEquals(3_000_000L, flaky.progress.done)
    }

    @Test
    fun `refusals on a healthy connection are not retried`() = connected { _ ->
        val flaky = Flaky(cutAfter = Long.MAX_VALUE)
        flaky.fs.use { fs ->
            assertThrows(RemoteException::class.java) { fs.read("$base/missing.txt", ByteArrayOutputStream()) }
        }
        assertEquals(1, flaky.connections)
    }

    @Test
    fun `a file that turns up during a download is not overwritten, and long names still fit`() = connected { fs ->
        val long = "n".repeat(240) + ".txt"
        fs.writeText("$base/a.txt", "from the drive")
        fs.writeText("$base/$long", "long")
        val dest = tmp.newFolder("dest")
        var made = false
        val progress = Progress { _, _, current ->
            if (current == "a.txt" && !made) made = File(dest, "a.txt").apply { writeText("mine") }.exists()
        }
        val saved = RemoteTransfers.download(fs, listOf(fs.stat("$base/a.txt")!!, fs.stat("$base/$long")!!), dest, progress)
        assertEquals("mine", File(dest, "a.txt").readText())
        assertEquals(File(dest, "a (1).txt"), saved[0])
        assertEquals("from the drive", saved[0].readText())
        assertEquals("long", File(dest, long).readText())
        assertEquals(3, dest.list()!!.size)
    }

    @Test
    fun `a transfer can be cut off from another thread`() = connected { fs ->
        fs.write("$base/big.bin", bigFile("big.bin").inputStream())
        val other = RemoteFs.open(server())
        val out = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                super.write(b, off, len)
                Thread { other.abort() }.apply { start() }.join(5_000)
            }
        }
        val error = runCatching { other.read("$base/big.bin", out) }.exceptionOrNull()
        assertTrue("$error", error is UnreachableException)
        assertFalse(other.isAlive())
        other.close()
    }

    /** False for FTP, whose files travel over connections of their own, past the proxy. */
    open val oneConnection = true

    @Test
    fun `an upload into a network that silently vanished is resumed, not left hanging`() = connected { fs ->
        org.junit.Assume.assumeTrue(oneConnection)
        val local = File(tmp.root, "huge.bin").apply { writeBytes(java.util.Random(7).run { ByteArray(24_000_000).also(::nextBytes) }) }
        StallingProxy(server().port, stallAfter = 2_000_000).use { proxy ->
            val progress = Progress()
            var connections = 0
            ReconnectingFs(progress, firstWaitMs = 10, stalledAfterMs = 1_500) {
                connections++
                RemoteFs.open(server().copy(port = proxy.port))
            }.use { it.write("$base/huge.bin", local.inputStream(), progress) }
            assertEquals(2, connections)
            assertEquals(24_000_000L, progress.done)
        }
        val out = ByteArrayOutputStream().also { fs.read("$base/huge.bin", it) }
        assertTrue(local.readBytes().contentEquals(out.toByteArray()))
    }

    @Test
    fun `cancelling an upload stuck on a dead network ends it soon`() = connected { _ ->
        org.junit.Assume.assumeTrue(oneConnection)
        val local = File(tmp.root, "huge.bin").apply { writeBytes(ByteArray(24_000_000)) }
        StallingProxy(server().port, stallAfter = 2_000_000).use { proxy ->
            val cancelAt = System.nanoTime() + 1_500_000_000
            val progress = Progress(isActive = { System.nanoTime() < cancelAt })
            val fs = ReconnectingFs(progress) { RemoteFs.open(server().copy(port = proxy.port)) }
            assertThrows(CancellationException::class.java) { fs.write("$base/huge.bin", local.inputStream(), progress) }
            fs.close()
            val seconds = (System.nanoTime() - cancelAt) / 1e9
            assertTrue("took $seconds s", seconds < 12)
        }
    }
}
