package io.github.l0gic0l.filefold.remote

import io.github.l0gic0l.filefold.core.Progress
import io.github.l0gic0l.filefold.core.copyTo
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException
import java.io.OutputStream
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Duration
import java.util.Base64
import javax.net.ssl.X509TrustManager

/** Files on an FTP server, optionally over TLS (FTPS, explicit), with Apache Commons Net. */
internal class FtpFs(private val server: RemoteServer, secure: Boolean) : RemoteFs {

    private val pin = CertificatePin(server.fingerprint)

    /** The connection carrying the file being transferred; FTP uses a new one for each. */
    @Volatile
    private var data: Socket? = null
    private val control = TrackedSockets(TIMEOUT_MS)
    private val client: FTPClient = if (secure) {
        object : FTPSClient(false) {
            override fun _openDataConnection_(command: String?, arg: String?): Socket? = super._openDataConnection_(command, arg).also { data = it }
        }.apply { trustManager = pin }
    } else {
        object : FTPClient() {
            override fun _openDataConnection_(command: String?, arg: String?): Socket? = super._openDataConnection_(command, arg).also { data = it }
        }
    }
    private val useMlsd: Boolean

    override val home: String
    override val fingerprint: String get() = pin.accepted

    init {
        try {
            client.setSocketFactory(control)
            client.connectTimeout = TIMEOUT_MS
            client.setDefaultTimeout(TIMEOUT_MS)
            client.setDataTimeout(Duration.ofMillis(TIMEOUT_MS.toLong()))
            client.controlEncoding = "UTF-8"
            client.autodetectUTF8 = true
            client.connect(server.host, server.port)
            if (!FTPReply.isPositiveCompletion(client.replyCode)) {
                throw UnreachableException("${server.host} refused the FTP connection.", null)
            }
            val user = server.user.ifBlank { "anonymous" }
            val password = if (server.user.isBlank()) "filefold@" else server.password
            if (!client.login(user, password)) throw RemoteException("The user name or password was not accepted.")
            if (client is FTPSClient) {
                // Encrypt file transfers too, not only the commands.
                client.execPBSZ(0)
                client.execPROT("P")
            }
            client.enterLocalPassiveMode()
            client.setFileType(FTP.BINARY_FILE_TYPE)
            useMlsd = client.hasFeature("MLST")
            home = RemotePath.normalize(server.startPath.ifBlank { client.printWorkingDirectory() ?: "/" })
        } catch (e: Exception) {
            runCatching { client.disconnect() }
            if (pin.refused) throw IdentityChangedException(pin.offered)
            throw describe(server, e)
        }
    }

    private fun abs(path: String) = "/" + RemotePath.normalize(path)

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        // A cancelled transfer is not a server problem; let it unwind as a cancel.
        throw e
    } catch (e: Exception) {
        throw describe(server, e)
    }

    /** Throws with the server's own words when the last command failed. */
    private fun check(ok: Boolean) {
        if (!ok) throw RemoteException(client.replyString?.trim()?.ifBlank { null } ?: "The server refused that.")
    }

    private fun entry(dir: String, file: FTPFile) = RemoteEntry(
        name = file.name,
        path = RemotePath.join(dir, file.name),
        isDirectory = file.isDirectory,
        size = if (file.isDirectory) 0 else file.size.coerceAtLeast(0),
        modified = file.timestamp?.timeInMillis ?: 0,
    )

    override fun list(dir: String): List<RemoteEntry> = call {
        val files: Array<FTPFile> = if (useMlsd) client.mlistDir(abs(dir)) else client.listFiles(abs(dir))
        if (!FTPReply.isPositiveCompletion(client.replyCode)) check(false)
        files.filter { it.name != "." && it.name != ".." }.map { entry(dir, it) }
    }

    override fun stat(path: String): RemoteEntry? = call {
        val normal = RemotePath.normalize(path)
        if (normal.isEmpty()) return@call RemoteEntry("", "", isDirectory = true, size = 0, modified = 0)
        if (useMlsd) {
            client.mlistFile(abs(normal))?.let { entry(RemotePath.parent(normal), it).copy(name = RemotePath.name(normal)) }
        } else {
            // Servers without MLST: look the name up in its folder's listing.
            list(RemotePath.parent(normal)).firstOrNull { it.name == RemotePath.name(normal) }
        }
    }

    override fun abort() {
        // The control connection first: with it gone, nothing waits for the server's reply about the file.
        control.abort()
        runCatching { data?.close() }
    }

    override fun isAlive(): Boolean = runCatching { client.sendNoOp() }.getOrDefault(false)

    override fun read(path: String, out: OutputStream, progress: Progress, offset: Long) = call {
        client.restartOffset = offset
        val input = client.retrieveFileStream(abs(path)) ?: throw RemoteException(client.replyString?.trim() ?: "Could not read the file.")
        finishTransfer { input.use { it.copyTo(out, progress) } }
    }

    override fun write(path: String, input: InputStream, progress: Progress, offset: Long) = call {
        client.restartOffset = offset
        val output = client.storeFileStream(abs(path)) ?: throw RemoteException(client.replyString?.trim() ?: "Could not write the file.")
        finishTransfer { output.use { input.copyTo(it, progress) } }
    }

    /**
     * Runs a file transfer, then reads the server's reply to it. That reply is read even when the
     * transfer is cancelled or fails part way: left unread, it would be taken for the reply to the
     * next command on this connection.
     */
    private fun finishTransfer(transfer: () -> Unit) {
        try {
            transfer()
        } catch (e: Throwable) {
            runCatching { client.completePendingCommand() }
            throw e
        }
        check(client.completePendingCommand())
    }

    override fun mkdir(path: String) = call { check(client.makeDirectory(abs(path))) }

    override fun delete(entry: RemoteEntry) = call {
        check(if (entry.isDirectory) client.removeDirectory(abs(entry.path)) else client.deleteFile(abs(entry.path)))
    }

    override fun rename(from: String, to: String) = call { check(client.rename(abs(from), abs(to))) }

    override fun close() {
        runCatching { client.logout() }
        runCatching { client.disconnect() }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}

/**
 * Trust on first use for an FTPS server's certificate. Home servers mostly use self-made
 * certificates no authority has signed, so the one seen first is remembered (as its SHA-256
 * fingerprint) and a different one later is refused before the password is sent.
 */
internal class CertificatePin(private val known: String) : X509TrustManager {
    var offered = ""
        private set
    var accepted = ""
        private set
    var refused = false
        private set

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
        val certificate = chain.firstOrNull() ?: throw CertificateException("The server sent no certificate")
        offered = "SHA256:" + Base64.getEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))
        if (known.isNotEmpty() && known != offered) {
            refused = true
            throw CertificateException("The server's certificate has changed")
        }
        accepted = offered
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("Not used for client certificates")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
