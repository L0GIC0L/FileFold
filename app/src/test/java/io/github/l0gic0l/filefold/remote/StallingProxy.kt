package io.github.l0gic0l.filefold.remote

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Stands between a drive and its server. After [stallAfter] bytes sent by the drive over the first
 * connection it stops passing anything on, without closing: what walking out of Wi-Fi range looks
 * like. Later connections work.
 */
internal class StallingProxy(private val serverPort: Int, private val stallAfter: Long) : AutoCloseable {
    private val listener = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val sockets = CopyOnWriteArrayList<Socket>()
    val port: Int get() = listener.localPort

    init {
        thread(isDaemon = true) {
            var first = true
            while (true) {
                val client = runCatching { listener.accept() }.getOrNull() ?: break
                val server = Socket(InetAddress.getLoopbackAddress(), serverPort)
                sockets += listOf(client, server)
                val left = AtomicLong(if (first) stallAfter else Long.MAX_VALUE)
                first = false
                pump(client, server, left, counted = true)
                pump(server, client, left, counted = false)
            }
        }
    }

    private fun pump(from: Socket, to: Socket, left: AtomicLong, counted: Boolean) = thread(isDaemon = true) {
        runCatching {
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = from.getInputStream().read(buffer)
                if (read < 0) break
                if ((if (counted) left.addAndGet(-read.toLong()) else left.get()) < 0) return@runCatching
                to.getOutputStream().write(buffer, 0, read)
            }
            to.shutdownOutput()
        }
    }

    override fun close() {
        listener.close()
        sockets.forEach { runCatching { it.close() } }
    }
}
