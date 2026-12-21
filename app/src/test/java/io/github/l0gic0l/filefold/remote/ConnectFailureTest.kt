package io.github.l0gic0l.filefold.remote

import io.github.l0gic0l.filefold.core.Progress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.UnknownHostException

/** How a drive fails when its server cannot be reached. Needs no real server, so it runs everywhere. */
class ConnectFailureTest {

    @Test
    fun `a server that never answers gives up within the time limit, for every kind of drive`() {
        // A socket that listens but never accepts. Once its queue is full, new connections hang the
        // way they do when a firewall, or Android's local network rule, silently drops them.
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { stuck ->
            val queued = List(3) { Socket().apply { runCatching { connect(stuck.localSocketAddress, 500) } } }
            try {
                for (protocol in Protocol.entries) {
                    val server = RemoteServer("t", "", protocol, "127.0.0.1", stuck.localPort, share = "s", user = "u", password = "p")
                    val started = System.nanoTime()
                    val error = runCatching { RemoteFs.open(server).close() }.exceptionOrNull()
                    val seconds = (System.nanoTime() - started) / 1e9
                    assertTrue("$protocol took $seconds s to give up", seconds < 25)
                    assertTrue("$protocol: $error", error is UnreachableException)
                    assertTrue("$protocol: ${error?.message}", error!!.message!!.contains("did not answer"))
                }
            } finally {
                queued.forEach { it.close() }
            }
        }
    }

    private val nas = RemoteServer("t", "", Protocol.SMB, "192.168.1.5", 445, share = "Public")

    @Test
    fun `a connection that timed out is not called refused`() {
        // How Android reports a connect that got no answer: a ConnectException, not a SocketTimeoutException.
        val error = describe(nas, ConnectException("failed to connect to /192.168.1.5 (port 445) from /:: (port 0) after 15000ms: isConnected failed: ETIMEDOUT (Connection timed out)"))
        assertTrue(error is UnreachableException)
        assertTrue(error.message!!, error.message!!.contains("did not answer"))
    }

    @Test
    fun `a refused connection says so`() {
        val error = describe(nas, ConnectException("failed to connect to /192.168.1.5 (port 445) from /:: (port 0): connect failed: ECONNREFUSED (Connection refused)"))
        assertTrue(error is UnreachableException)
        assertTrue(error.message!!, error.message!!.contains("refused"))
    }

    @Test
    fun `no route to the server is not called refused`() {
        val error = describe(nas, ConnectException("failed to connect to /192.168.1.5 (port 445): connect failed: EHOSTUNREACH (No route to host)"))
        assertTrue(error is UnreachableException)
        assertFalse(error.message!!, error.message!!.contains("refused"))
    }

    @Test
    fun `Android refusing the connection is put in words`() {
        val error = describe(nas, SocketException("connect failed: EPERM (Operation not permitted)"))
        assertTrue(error is UnreachableException)
        assertTrue(error.message!!, error.message!!.contains("Android"))
    }

    @Test
    fun `an unknown address is unreachable`() {
        val error = describe(nas, UnknownHostException("Unable to resolve host \"nas\""))
        assertTrue(error is UnreachableException)
        assertTrue(error.message!!, error.message!!.contains("Cannot find"))
    }

    @Test
    fun `a connection lost part way is put in words, however the library says it`() {
        val raw = listOf(
            java.io.IOException("Pipe closed"), SocketException("Broken pipe"), SocketException("Connection reset"),
            com.jcraft.jsch.JSchException("session is down"), java.io.IOException("inputstream is closed"), java.io.EOFException(),
        )
        for (e in raw) {
            val error = describe(nas, e)
            assertTrue("$e", error is UnreachableException)
            assertTrue(error.message!!, error.message!!.contains("was lost"))
        }
    }

    @Test
    fun `giving up on a lost connection happens once, not again while tidying up`() {
        var connects = 0
        val fs = ReconnectingFs(Progress(), giveUpAfterMs = 300, firstWaitMs = 50) {
            if (connects++ > 0) throw UnreachableException("still gone", null) else DeadFs()
        }
        assertTrue(runCatching { fs.stat("a") }.exceptionOrNull() is UnreachableException)
        val tried = connects
        assertTrue("tried again $tried times", tried > 1)
        assertTrue(runCatching { fs.mkdir("a") }.isFailure)
        assertTrue(connects == tried)
    }

    @Test
    fun `a wrong password is not an unreachable server`() {
        val error = describe(nas, Exception("Authentication failed: STATUS_LOGON_FAILURE"))
        assertFalse(error is UnreachableException)
        assertTrue(error.message!!, error.message!!.contains("not accepted"))
    }

    /** A drive whose connection has gone. */
    private class DeadFs : RemoteFs {
        private fun gone(): Nothing = throw UnreachableException("gone", null)
        override val home = ""
        override val fingerprint = ""
        override fun list(dir: String) = gone()
        override fun stat(path: String) = gone()
        override fun read(path: String, out: java.io.OutputStream, progress: Progress, offset: Long) = gone()
        override fun write(path: String, input: java.io.InputStream, progress: Progress, offset: Long) = gone()
        override fun isAlive() = false
        override fun abort() = Unit
        override fun mkdir(path: String) = gone()
        override fun delete(entry: RemoteEntry) = gone()
        override fun rename(from: String, to: String) = gone()
        override fun close() = Unit
    }
}
