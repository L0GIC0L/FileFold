package io.github.l0gic0l.filefold.remote

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/** SFTP against a real SSH server (Apache MINA SSHD) running inside the test. */
class SftpFsTest : RemoteFsContract() {

    private lateinit var sshd: SshServer

    @Before
    fun startServer() {
        val root = Files.createTempDirectory("sftp-root")
        sshd = SshServer.setUpDefaultServer().apply {
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider(Files.createTempFile("hostkey", ".ser").also(Files::delete))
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
}
