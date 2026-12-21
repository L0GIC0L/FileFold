package io.github.l0gic0l.filefold.remote

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.SocketFactory

/**
 * Makes a drive's network connections and remembers them, so that they can be cut from another
 * thread. The libraries' own ways to disconnect first say goodbye to the server, and on a network
 * that has silently gone they wait behind the very write that is stuck.
 */
internal class TrackedSockets(private val connectTimeoutMs: Int) : SocketFactory() {
    private val sockets = CopyOnWriteArrayList<Socket>()

    fun abort() = sockets.forEach { runCatching { it.close() } }

    override fun createSocket(): Socket = Socket().also { sockets += it }

    override fun createSocket(host: String, port: Int): Socket = connect(InetSocketAddress(host, port), null)
    override fun createSocket(host: InetAddress, port: Int): Socket = connect(InetSocketAddress(host, port), null)
    override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        connect(InetSocketAddress(host, port), InetSocketAddress(localHost, localPort))
    override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        connect(InetSocketAddress(host, port), InetSocketAddress(localHost, localPort))

    private fun connect(address: InetSocketAddress, local: InetSocketAddress?): Socket {
        val socket = createSocket()
        try {
            local?.let(socket::bind)
            socket.connect(address, connectTimeoutMs)
        } catch (e: Throwable) {
            runCatching { socket.close() }
            throw e
        }
        return socket
    }
}
