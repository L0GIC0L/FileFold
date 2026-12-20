package io.github.l0gic0l.filefold.remote

import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.impl.DefaultFtpServer
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.ssl.SslConfigurationFactory
import org.apache.ftpserver.usermanager.PropertiesUserManagerFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/**
 * FTP over TLS, against Apache FtpServer with a self-made certificate, as most home servers
 * have: the certificate is remembered on first use and a different one is refused.
 */
class FtpsFsTest {

    private lateinit var ftp: FtpServer
    private var port = 0

    @Before
    fun startServer() {
        val dir = Files.createTempDirectory("ftps").toFile()
        val keystore = File(dir, "server.p12")
        // A throwaway self-signed certificate, made with the JDK's own keytool.
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val made = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "ftp", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
            "-dname", "CN=test", "-storetype", "PKCS12", "-keystore", keystore.path, "-storepass", "changeit", "-keypass", "changeit",
        ).redirectErrorStream(true).start().waitFor()
        check(made == 0) { "keytool failed" }

        val root = File(dir, "root").apply { mkdirs() }
        val users = PropertiesUserManagerFactory().createUserManager()
        users.save(BaseUser().apply { name = "bob"; password = "pw"; homeDirectory = root.path; authorities = listOf(WritePermission()) })
        val ssl = SslConfigurationFactory().apply {
            keystoreFile = keystore
            keystorePassword = "changeit"
            keystoreType = "PKCS12"
        }.createSslConfiguration()
        val factory = FtpServerFactory().apply {
            userManager = users
            addListener(
                "default",
                ListenerFactory().apply {
                    port = 0
                    sslConfiguration = ssl
                    isImplicitSsl = false
                }.createListener(),
            )
        }
        ftp = factory.createServer().apply { start() }
        port = (ftp as DefaultFtpServer).getListener("default").port
    }

    @After
    fun stopServer() = ftp.stop()

    private fun server() = RemoteServer(
        id = "ftps", name = "Test", protocol = Protocol.FTPS, host = "127.0.0.1", port = port, user = "bob", password = "pw",
    )

    @Test
    fun `files travel over TLS and the certificate is remembered`() {
        val first = RemoteFs.open(server()).use { fs ->
            fs.write("hello.txt", "over tls".byteInputStream())
            assertEquals("over tls", ByteArrayOutputStream().also { fs.read("hello.txt", it) }.toString(Charsets.UTF_8))
            assertEquals(listOf("hello.txt"), fs.list("").map { it.name })
            fs.fingerprint
        }
        assertTrue(first, first.startsWith("SHA256:"))
        assertEquals(first, RemoteFs.open(server().copy(fingerprint = first)).use { it.fingerprint })
    }

    @Test
    fun `a changed certificate is refused`() {
        val real = RemoteFs.open(server()).use { it.fingerprint }
        val error = assertThrows(IdentityChangedException::class.java) {
            RemoteFs.open(server().copy(fingerprint = "SHA256:notThisServersCertificate")).close()
        }
        assertEquals(real, error.newFingerprint)
    }
}
