package io.github.l0gic0l.filefold.remote

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/** SFTP against a real SSH server (Apache MINA SSHD) running inside the test. */
class SftpFsTest : RemoteFsContract() {

    private lateinit var sshd: SshServer

    /** Public keys that may sign in, as "type base64". */
    private val allowed = mutableSetOf<String>()

    @Before
    fun startServer() {
        val root = Files.createTempDirectory("sftp-root")
        sshd = SshServer.setUpDefaultServer().apply {
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider(Files.createTempFile("hostkey", ".ser").also(Files::delete))
            setPublickeyAuthenticator { user, key, _ -> user == "alice" && PublicKeyEntry.toString(key) in allowed }
            setPasswordAuthenticator { user, password, _ -> user == "alice" && password == "secret" }
            subsystemFactories = listOf(SftpSubsystemFactory())
            fileSystemFactory = VirtualFileSystemFactory(root)
            start()
        }
    }

    @After
    fun stopServer() = sshd.stop(true)

    override fun server() = RemoteServer(
        id = "sftp", name = "Test", protocol = Protocol.SFTP, host = "127.0.0.1", port = sshd.port, user = "alice", password = "secret",
    )

    @Test
    fun `the server's identity is remembered, and a changed one is refused`() {
        val first = RemoteFs.open(server()).use { it.fingerprint }
        assertTrue(first, first.startsWith("SHA256:"))
        // The same server again, with its identity known: accepted.
        assertEquals(first, RemoteFs.open(server().copy(fingerprint = first)).use { it.fingerprint })
        // A server whose key does not match the one remembered.
        val error = assertThrows(IdentityChangedException::class.java) {
            RemoteFs.open(server().copy(fingerprint = "SHA256:somethingElseEntirely")).close()
        }
        assertEquals(first, error.newFingerprint)
    }

    @Test
    fun `the home folder is where the server puts the user`() {
        assertEquals("", RemoteFs.open(server()).use { it.home })
        assertEquals("photos/2026", RemoteFs.open(server().copy(startPath = "/photos/2026/")).use { it.home })
    }

    private fun allow(publicLine: String) = allowed.add(publicLine.split(" ").take(2).joinToString(" "))

    private fun withKey(key: String, passphrase: String = "") = server().copy(password = "", privateKey = key, passphrase = passphrase)

    @Test
    fun `a key made by the app signs in once the server knows it`() {
        val key = SshKeys.generate()
        val info = SshKeys.inspect(key, "")!!
        assertEquals("ssh-ed25519", info.type)
        assertTrue(info.publicKey, info.publicKey.startsWith("ssh-ed25519 AAAA"))
        assertTrue(info.fingerprint.startsWith("SHA256:"))

        val refused = assertThrows(RemoteException::class.java) { RemoteFs.open(withKey(key)).close() }
        assertTrue(refused.message, refused.message!!.contains("did not accept this SSH key"))
        allow(info.publicKey)
        RemoteFs.open(withKey(key)).use { assertEquals("", it.home) }
    }

    @Test
    fun `keys made by ssh-keygen sign in, with and without a passphrase`() {
        val kinds = listOf(
            listOf("-t", "ed25519"), listOf("-t", "rsa", "-b", "2048"), listOf("-t", "rsa", "-b", "2048", "-m", "PEM"), listOf("-t", "ecdsa"),
        )
        assumeTrue("ssh-keygen is not installed", runCatching { ProcessBuilder("ssh-keygen", "-?").start().waitFor() }.isSuccess)
        for ((i, kind) in kinds.withIndex()) for (passphrase in listOf("", "correct horse")) {
            val file = java.io.File(tmp.root, "key-$i-${passphrase.length}")
            val made = ProcessBuilder(listOf("ssh-keygen", "-q", "-N", passphrase, "-f", file.path) + kind).inheritIO().start().waitFor()
            assertEquals(0, made)
            // As pasted from Windows, with the last line break lost.
            val text = file.readText().trim().replace("\n", "\r\n")
            allow(java.io.File(file.path + ".pub").readText())
            RemoteFs.open(withKey(text, passphrase)).use { assertEquals("$kind", "", it.home) }
            assertEquals(java.io.File(file.path + ".pub").readText().split(" ")[1], SshKeys.inspect(text, passphrase)!!.publicKey.split(" ")[1])
            assertEquals(false, SshKeys.inspect(text, passphrase)!!.locked)
            if (passphrase.isNotEmpty()) {
                assertTrue(SshKeys.inspect(text, "")!!.locked)
                assertTrue(SshKeys.inspect(text, "wrong")!!.locked)
                val error = assertThrows(RemoteException::class.java) { RemoteFs.open(withKey(text, "wrong")).close() }
                assertTrue(error.message, error.message!!.contains("passphrase"))
            }
        }
    }

    @Test
    fun `text that is not a private key is recognised as such`() {
        assertNull(SshKeys.inspect("hello", ""))
        assertNull(SshKeys.inspect("", ""))
        assertNull(SshKeys.inspect(SshKeys.inspect(SshKeys.generate(), "")!!.publicKey, ""))
    }
}
