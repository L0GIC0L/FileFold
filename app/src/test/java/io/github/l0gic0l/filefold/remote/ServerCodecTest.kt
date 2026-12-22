package io.github.l0gic0l.filefold.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerCodecTest {

    // Stands in for the Keystore: reversible, and visibly not the plain password.
    private val seal = { plain: String -> if (plain.isEmpty()) "" else "sealed:" + plain.reversed() }
    private val open = { sealed: String -> if (sealed.startsWith("sealed:")) sealed.removePrefix("sealed:").reversed() else "" }

    private val nas = RemoteServer(
        id = "a1", name = "NAS & backups", protocol = Protocol.SMB, host = "192.168.1.20", share = "Public",
        user = "sam", password = "p@ss=word&more\nlines", domain = "WORKGROUP", startPath = "Photos/2026",
    )
    private val box = RemoteServer(
        id = "b2", name = "", protocol = Protocol.SFTP, host = "pi.local", port = 2222, user = "pi", password = "",
        fingerprint = "SHA256:abc+/=", privateKey = "-----BEGIN KEY-----\nabc=\n-----END KEY-----\n", passphrase = "o&pen=1",
    )

    @Test
    fun `drives survive being saved and read back, whatever characters they hold`() {
        val text = ServerCodec.encode(listOf(nas, box), seal)
        assertEquals(listOf(nas, box), ServerCodec.decode(text, open))
    }

    @Test
    fun `passwords are never stored as they were typed`() {
        val text = ServerCodec.encode(listOf(nas), seal)
        assertFalse(text.contains("p@ss"))
        assertTrue(text.contains("sealed"))
        val withKey = ServerCodec.encode(listOf(box), seal)
        assertFalse(withKey.contains("BEGIN"))
        assertFalse(withKey.contains("pen"))
        assertEquals(1, text.lines().size)
    }

    @Test
    fun `a password that cannot be decrypted comes back empty, and damaged lines are skipped`() {
        val text = ServerCodec.encode(listOf(nas), seal) + "\ngarbage line\nprotocol=GOPHER&id=x&host=h\n"
        val read = ServerCodec.decode(text) { "" }
        assertEquals(1, read.size)
        assertEquals("", read.single().password)
        assertEquals("Public", read.single().share)
    }

    @Test
    fun `a drive without a name is titled by where it is`() {
        assertEquals("NAS & backups", nas.title)
        assertEquals("pi.local", box.title)
        assertEquals("Public on 192.168.1.20", nas.copy(name = "").title)
    }

    @Test
    fun `drive paths are tidied and compared by whole folders`() {
        assertEquals("a/b", RemotePath.normalize("/a//b/"))
        assertEquals("a/b", RemotePath.normalize("a\\b"))
        assertEquals("a/b/c", RemotePath.join("a/b", "c"))
        assertEquals("c", RemotePath.join("", "c"))
        assertEquals("a", RemotePath.parent("a/b"))
        assertEquals("", RemotePath.parent("a"))
        assertEquals("b", RemotePath.name("a/b"))
        assertTrue(RemotePath.isWithin("a/b/c", "a/b"))
        assertTrue(RemotePath.isWithin("a/b", ""))
        assertFalse(RemotePath.isWithin("a/bc", "a/b"))
    }
}
