package io.github.l0gic0l.filefold.remote

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * SMB against a real Samba (or Windows) share. There is no SMB server that runs inside a Java
 * test, so these run only where one is set up, named by the environment variable
 * FILEFOLD_SMB_TEST as host:port:share:user:password, and are skipped elsewhere (such as CI).
 */
class SmbFsTest : RemoteFsContract() {

    private val settings: List<String>? = System.getenv("FILEFOLD_SMB_TEST")?.takeIf { it.isNotBlank() }?.split(':', limit = 5)

    @Before
    fun needsAShare() = assumeTrue("Set FILEFOLD_SMB_TEST to run the SMB tests", settings?.size == 5)

    override fun server(): RemoteServer {
        val (host, port, share, user, password) = settings!!
        return RemoteServer(id = "smb", name = "Test", protocol = Protocol.SMB, host = host, port = port.toInt(), share = share, user = user, password = password)
    }

    @Test
    fun `a connection left idle for a while still works`() = connected { fs ->
        // The app keeps one connection per drive open while the user browses, often idle for minutes.
        // A socket read timeout once made smbj drop such a connection after 30 seconds without traffic.
        Thread.sleep(35_000)
        assertNotNull(fs.stat(base))
        assertTrue(fs.list(base).isEmpty())
    }

    @Test
    fun `a share that does not exist is named in the error`() {
        val error = runCatching { RemoteFs.open(server().copy(share = "no-such-share")).close() }.exceptionOrNull()
        assertTrue(error?.message.orEmpty(), error?.message.orEmpty().contains("no-such-share"))
    }
}
