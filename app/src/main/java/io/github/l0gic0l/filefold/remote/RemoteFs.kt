package io.github.l0gic0l.filefold.remote

import io.github.l0gic0l.filefold.core.Progress
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The ways FileFold can reach a network drive. */
enum class Protocol(val label: String, val defaultPort: Int) {
    SMB("SMB (Windows, NAS)", 445),
    SFTP("SFTP (SSH)", 22),
    FTP("FTP", 21),
    FTPS("FTPS (FTP over TLS)", 21),
}

/** A saved network drive. [password] is held in memory only; on disk it is encrypted. */
data class RemoteServer(
    val id: String,
    /** What the side panel calls it, e.g. "NAS". */
    val name: String,
    val protocol: Protocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    /** SMB only: the shared folder, e.g. "Public". */
    val share: String = "",
    /** Empty for a guest (SMB) or anonymous (FTP) login. */
    val user: String = "",
    val password: String = "",
    /** SMB only, optional: the Windows domain or workgroup. */
    val domain: String = "",
    /** The folder to open first; empty for the account's home folder (or the share's top). */
    val startPath: String = "",
    /**
     * SFTP and FTPS: the server's identity (its SSH host key, or its TLS certificate) as accepted
     * the first time. A server presenting a different one is refused before any password is sent.
     */
    val fingerprint: String = "",
    /** SFTP only: a private key to sign in with, as text; empty to sign in with [password]. Encrypted on disk too. */
    val privateKey: String = "",
    /** The passphrase protecting [privateKey], if it has one. */
    val passphrase: String = "",
) {
    /** "NAS", or "Public on 192.168.1.20" when no name was given. */
    val title: String
        get() = name.ifBlank { if (protocol == Protocol.SMB && share.isNotBlank()) "$share on $host" else host }
}

/** One file or folder on a network drive. [path] is relative to the drive's top, with "/" separators. */
data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    /** Epoch milliseconds, 0 when unknown. */
    val modified: Long,
)

/** A network drive failed in a way worth telling the user in words. */
open class RemoteException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * The server could not be reached at all: the address is wrong, nothing answered, nothing listens
 * on the port, or Android did not let the app connect.
 */
class UnreachableException(message: String, cause: Throwable? = null) : RemoteException(message, cause)

/** The server is not the one first connected to: its host key or certificate has changed. */
class IdentityChangedException(val newFingerprint: String) : RemoteException(
    "This server's identity has changed since FileFold first connected to it. Someone may be " +
        "intercepting the connection, or the server was reinstalled. Edit the drive to trust the new identity.",
)

/**
 * An open connection to a network drive. Paths are relative to the drive's top ("" is the top),
 * always with "/" separators whatever the server uses. Not safe to use from two threads at once.
 */
interface RemoteFs : Closeable {

    /** The folder to show first: the drive's start folder if one was set, else the account's home. */
    val home: String

    /** The server identity accepted on this connection (see [RemoteServer.fingerprint]); empty for SMB. */
    val fingerprint: String

    fun list(dir: String): List<RemoteEntry>

    /** The entry at [path], or null when there is nothing there. */
    fun stat(path: String): RemoteEntry?

    /** Copies the file at [path] into [out], leaving out its first [offset] bytes. */
    fun read(path: String, out: OutputStream, progress: Progress = Progress.None, offset: Long = 0)

    /**
     * Creates or replaces the file at [path] with [input]'s contents. With an [offset], which must
     * be the size the file has now, [input] is added after what is already there.
     */
    fun write(path: String, input: InputStream, progress: Progress = Progress.None, offset: Long = 0)

    /** Asks the server for a sign of life, to tell a lost connection from a request it refused. */
    fun isAlive(): Boolean

    /**
     * Cuts the connection at once, without telling the server. For use from another thread, to
     * free a transfer stuck on a network that has gone; [close] is still needed afterwards.
     */
    fun abort()

    fun mkdir(path: String)

    /** Removes a file, or an empty folder. */
    fun delete(entry: RemoteEntry)

    fun rename(from: String, to: String)

    companion object {
        /** Connects and logs in. Throws [RemoteException] with a readable message on failure. */
        fun open(server: RemoteServer): RemoteFs = when (server.protocol) {
            Protocol.SMB -> SmbFs(server)
            Protocol.SFTP -> SftpFs(server)
            Protocol.FTP -> FtpFs(server, secure = false)
            Protocol.FTPS -> FtpFs(server, secure = true)
        }
    }
}

/** Path arithmetic for drive paths: relative, "/"-separated, "" for the top. */
object RemotePath {
    fun normalize(path: String): String = path.split('/', '\\').filter { it.isNotEmpty() && it != "." }.joinToString("/")
    fun join(dir: String, name: String): String = normalize(if (dir.isEmpty()) name else "$dir/$name")
    fun parent(path: String): String = normalize(path).substringBeforeLast('/', "")
    fun name(path: String): String = normalize(path).substringAfterLast('/')

    /** True when [path] is [dir] itself or anywhere below it. */
    fun isWithin(path: String, dir: String): Boolean {
        val p = normalize(path)
        val d = normalize(dir)
        return d.isEmpty() || p == d || p.startsWith("$d/")
    }
}

/** How the libraries word a connection that went away; none of it means anything to a reader. */
private val LOST = listOf(
    "broken pipe", "pipe closed", "pipe broken", "connection reset", "connection abort", "connection closed", "connection is closed",
    "socket closed", "socket is closed", "session is down", "session is not", "channel is not open", "channel is down", "channel is closed",
    "end of io stream", "inputstream is closed", "already been closed", "transportexception", "connectionclosedexception",
)

internal fun connectionLost(server: RemoteServer, cause: Throwable) =
    UnreachableException("The connection to ${server.host} was lost.", cause)

/** Turns a low-level failure into a [RemoteException] whose message can be shown as it is. */
internal fun describe(server: RemoteServer, e: Throwable): RemoteException {
    if (e is RemoteException) return e
    val chain = generateSequence(e) { it.cause }.toList()
    val text = chain.joinToString(" ") { "${it.javaClass.simpleName} ${it.message.orEmpty()}" }.lowercase()
    fun unreachable(message: String) = UnreachableException(message, e)
    return when {
        chain.any { it is java.net.UnknownHostException } -> unreachable("Cannot find \"${server.host}\". Check the address.")
        // Before "refused": Android reports a connection that got no answer as a ConnectException too.
        chain.any { it is java.net.SocketTimeoutException } || "timed out" in text || "timeout" in text ->
            unreachable("${server.host} did not answer in time. Check that it is on and on the same network.")
        "eperm" in text || "operation not permitted" in text -> unreachable("Android did not let FileFold connect to ${server.host}.")
        "connection refused" in text || "econnrefused" in text ->
            unreachable("${server.host} refused the connection on port ${server.port}. Is ${server.protocol.name} turned on there?")
        chain.any { it is java.net.ConnectException || it is java.net.NoRouteToHostException } ->
            unreachable("Cannot reach ${server.host}. Check that it is on and on the same network.")
        "logon_failure" in text || "auth fail" in text || "login incorrect" in text || "530" in text || "authentication" in text ->
            RemoteException("The user name or password was not accepted.", e)
        "bad_network_name" in text -> RemoteException("There is no shared folder called \"${server.share}\" on ${server.host}.", e)
        "access_denied" in text || "permission denied" in text -> RemoteException("The server did not allow that.", e)
        chain.any { it is java.net.SocketException || it is java.io.EOFException } || LOST.any { it in text } ->
            connectionLost(server, e)
        else -> RemoteException(e.message?.takeIf { it.isNotBlank() } ?: "Could not reach ${server.host}.", e)
    }
}
