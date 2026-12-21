package io.github.l0gic0l.filefold.remote

import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.impl.DefaultFtpServer
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.usermanager.PropertiesUserManagerFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/** FTP against a real FTP server (Apache FtpServer) running inside the test, storing files on disk. */
class FtpFsTest : RemoteFsContract() {

    override val oneConnection = false

    private lateinit var ftp: FtpServer
    private var port = 0

    @Before
    fun startServer() {
        val root = Files.createTempDirectory("ftp-root").toFile()
        val users = PropertiesUserManagerFactory().createUserManager()
        users.save(
            BaseUser().apply {
                name = "bob"
                password = "pw"
                homeDirectory = root.absolutePath
                authorities = listOf(WritePermission())
            },
        )
        val factory = FtpServerFactory().apply {
            userManager = users
            addListener("default", ListenerFactory().apply { port = 0 }.createListener())
        }
        ftp = factory.createServer().apply { start() }
        port = (ftp as DefaultFtpServer).getListener("default").port
    }

    @After
    fun stopServer() = ftp.stop()

    override fun server() = RemoteServer(
        id = "ftp", name = "Test", protocol = Protocol.FTP, host = "127.0.0.1", port = port, user = "bob", password = "pw",
    )

    @Test
    fun `the home folder is the login folder`() {
        assertEquals("", RemoteFs.open(server()).use { it.home })
        assertEquals("docs", RemoteFs.open(server().copy(startPath = "docs")).use { it.home })
    }
}
