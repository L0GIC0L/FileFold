package io.github.l0gic0l.filefold.remote

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSchChangedHostKeyException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import io.github.l0gic0l.filefold.core.Progress
import io.github.l0gic0l.filefold.core.copyTo
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException
import java.io.OutputStream
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64

/** Files on a computer reachable over SSH (JSch). */
internal class SftpFs(private val server: RemoteServer) : RemoteFs {

    private val keys = HostKeyCheck(server.fingerprint, server.password)
    private val sockets = TrackedSockets(TIMEOUT_MS)
    private val session: Session
    private val sftp: ChannelSftp

    override val home: String
    override val fingerprint: String get() = keys.accepted

    init {
        try {
            val jsch = SshKeys.newJSch()
            jsch.hostKeyRepository = keys
            session = jsch.getSession(server.user.ifBlank { "anonymous" }, server.host, server.port)
            session.setSocketFactory(object : SocketFactory {
                override fun createSocket(host: String, port: Int): Socket = sockets.createSocket(host, port)
                override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
                override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
            })
            val withKey = server.privateKey.isNotBlank()
            if (withKey) {
                val info = SshKeys.inspect(server.privateKey, server.passphrase)
                    ?: throw RemoteException("The saved SSH key could not be read. Edit the drive and choose it again.")
                if (info.locked) throw RemoteException("The passphrase does not open this SSH key.")
                val passphrase = server.passphrase.takeIf { it.isNotEmpty() }?.toByteArray()
                jsch.addIdentity("filefold", SshKeys.normalize(server.privateKey).toByteArray(), null, passphrase)
            } else {
                session.setPassword(server.password)
            }
            // "ask" puts the decision to [keys]: a new server is remembered, a changed one refused.
            session.setConfig("StrictHostKeyChecking", "ask")
            session.setConfig("PreferredAuthentications", if (withKey) "publickey" else "password,keyboard-interactive")
            // Without this a transfer would wait for ever on a network that vanished silently.
            session.serverAliveInterval = TIMEOUT_MS
            session.serverAliveCountMax = 2
            session.userInfo = keys
            session.connect(TIMEOUT_MS)
            sftp = (session.openChannel("sftp") as ChannelSftp).apply { connect(TIMEOUT_MS) }
            home = RemotePath.normalize(server.startPath.ifBlank { sftp.pwd() })
        } catch (e: JSchChangedHostKeyException) {
            throw IdentityChangedException(keys.offered)
        } catch (e: Exception) {
            if (server.privateKey.isNotBlank() && e.message.orEmpty().contains("Auth fail", ignoreCase = true)) {
                throw RemoteException(
                    "The server did not accept this SSH key for \"${server.user}\". Add its public key to ~/.ssh/authorized_keys on the server.", e,
                )
            }
            throw describe(server, e)
        }
    }

    /** Drive paths are relative to the server's root folder. */
    private fun abs(path: String) = "/" + RemotePath.normalize(path)

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        // A cancelled transfer is not a server problem; let it unwind as a cancel.
        throw e
    } catch (e: Exception) {
        throw explain(e)
    }

    /**
     * Depending on the moment the connection goes, JSch may say no more than "error" or "4: ", so
     * whether it is still there decides, not the words.
     */
    private fun explain(e: Exception): RemoteException {
        val described = describe(server, e)
        val vague = e.message.isNullOrBlank() || e.message == "error"
        val lost = described !is UnreachableException && (!session.isConnected || (vague && !isAlive()))
        return if (lost) connectionLost(server, e) else described
    }

    private fun entry(path: String, attrs: SftpATTRS): RemoteEntry {
        // A link to a folder is shown as the folder it leads to.
        val isDirectory = attrs.isDir || (attrs.isLink && runCatching { sftp.stat(abs(path)).isDir }.getOrDefault(false))
        return RemoteEntry(
            name = RemotePath.name(path),
            path = RemotePath.normalize(path),
            isDirectory = isDirectory,
            size = if (isDirectory) 0 else attrs.size,
            modified = attrs.mTime * 1000L,
        )
    }

    override fun list(dir: String): List<RemoteEntry> = call {
        @Suppress("UNCHECKED_CAST")
        val rows = sftp.ls(abs(dir)) as java.util.Vector<ChannelSftp.LsEntry>
        rows.filter { it.filename != "." && it.filename != ".." }.map { entry(RemotePath.join(dir, it.filename), it.attrs) }
    }

    override fun stat(path: String): RemoteEntry? = try {
        entry(path, sftp.stat(abs(path)))
    } catch (e: SftpException) {
        if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw explain(e)
    }

    override fun abort() = sockets.abort()

    override fun isAlive(): Boolean = session.isConnected && runCatching { sftp.stat("/") }.isSuccess

    override fun read(path: String, out: OutputStream, progress: Progress, offset: Long) = call {
        sftp.get(abs(path), null, offset).use { it.copyTo(out, progress) }
        Unit
    }

    override fun write(path: String, input: InputStream, progress: Progress, offset: Long) = call {
        sftp.put(abs(path), if (offset > 0) ChannelSftp.RESUME else ChannelSftp.OVERWRITE).use { input.copyTo(it, progress) }
        Unit
    }

    override fun mkdir(path: String) = call { sftp.mkdir(abs(path)) }

    override fun delete(entry: RemoteEntry) = call {
        if (entry.isDirectory) sftp.rmdir(abs(entry.path)) else sftp.rm(abs(entry.path))
    }

    override fun rename(from: String, to: String) = call { sftp.rename(abs(from), abs(to)) }

    override fun close() {
        runCatching { sftp.disconnect() }
        runCatching { session.disconnect() }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}

/**
 * Trust on first use for SSH host keys, the way a first `ssh` to a machine works: the key seen
 * the first time is remembered (as its SHA-256 fingerprint), and a server later presenting a
 * different key is refused before the password is sent. Also answers keyboard-interactive
 * password prompts.
 */
internal class HostKeyCheck(private val known: String, private val password: String) :
    HostKeyRepository, UserInfo, UIKeyboardInteractive {

    /** The fingerprint the server presented. */
    var offered = ""
        private set

    /** The fingerprint accepted for this connection: the known one, or a new server's. */
    var accepted = ""
        private set

    private var lastCheck = HostKeyRepository.NOT_INCLUDED

    override fun check(host: String?, key: ByteArray): Int {
        offered = fingerprintOf(key)
        lastCheck = when {
            known.isEmpty() -> HostKeyRepository.NOT_INCLUDED
            known == offered -> HostKeyRepository.OK
            else -> HostKeyRepository.CHANGED
        }
        if (lastCheck == HostKeyRepository.OK) accepted = offered
        return lastCheck
    }

    // JSch asks before accepting a key it does not know: yes for a new server, never for a changed one.
    override fun promptYesNo(message: String?): Boolean = lastCheck == HostKeyRepository.NOT_INCLUDED

    override fun add(hostkey: HostKey?, ui: UserInfo?) {
        accepted = offered
    }

    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    override fun getKnownHostsRepositoryID(): String = "FileFold"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()

    override fun getPassphrase(): String? = null
    override fun getPassword(): String = password
    override fun promptPassword(message: String?): Boolean = true
    override fun promptPassphrase(message: String?): Boolean = false
    override fun showMessage(message: String?) = Unit

    override fun promptKeyboardInteractive(
        destination: String?, name: String?, instruction: String?, prompt: Array<out String>?, echo: BooleanArray?,
    ): Array<String> = Array(prompt?.size ?: 0) { password }

    companion object {
        /** "SHA256:…", as `ssh-keygen -l` prints it. */
        fun fingerprintOf(key: ByteArray): String =
            "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(key))
    }
}
