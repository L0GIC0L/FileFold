package io.github.l0gic0l.filefold.remote

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import io.github.l0gic0l.filefold.core.Progress
import io.github.l0gic0l.filefold.core.copyTo
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException
import java.io.OutputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** A shared folder on a Windows PC or NAS, over SMB 2 or 3 (smbj). */
internal class SmbFs(private val server: RemoteServer) : RemoteFs {

    private val sockets = TrackedSockets(CONNECT_TIMEOUT_MS)
    private val client = SMBClient(
        SmbConfig.builder()
            // Each request gives up after 30 s. No socket read timeout: smbj reads on a background
            // thread, and one would close the connection whenever it sat idle that long.
            .withTimeout(30, TimeUnit.SECONDS)
            .withSocketFactory(sockets)
            // Android's own crypto lacks MD4, which the NTLM login needs; Bouncy Castle has it.
            .withSecurityProvider(BCSecurityProvider())
            .build(),
    )
    private val connection: Connection
    private val session: Session
    private val share: DiskShare

    override val home: String = RemotePath.normalize(server.startPath)
    override val fingerprint: String = ""

    init {
        if (server.share.isBlank()) throw RemoteException("Enter the name of the shared folder.")
        try {
            connection = client.connect(server.host, server.port)
            val auth = if (server.user.isBlank()) {
                AuthenticationContext.guest()
            } else {
                AuthenticationContext(server.user, server.password.toCharArray(), server.domain.ifBlank { null })
            }
            session = connection.authenticate(auth)
            share = session.connectShare(server.share.trim('/', '\\')) as? DiskShare
                ?: throw RemoteException("\"${server.share}\" is not a shared folder.")
        } catch (e: Exception) {
            client.close()
            throw describe(server, e)
        }
    }

    /** SMB separates folders with backslashes. */
    private fun smb(path: String) = RemotePath.normalize(path).replace('/', '\\')

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        // A cancelled transfer is not a server problem; let it unwind as a cancel.
        throw e
    } catch (e: Exception) {
        throw describe(server, e)
    }

    override fun list(dir: String): List<RemoteEntry> = call {
        share.list(smb(dir))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map { info ->
                val isDirectory = EnumWithValue.EnumUtils.isSet(info.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY)
                RemoteEntry(
                    name = info.fileName,
                    path = RemotePath.join(dir, info.fileName),
                    isDirectory = isDirectory,
                    size = if (isDirectory) 0 else info.endOfFile,
                    modified = info.lastWriteTime.toEpochMillis(),
                )
            }
    }

    override fun stat(path: String): RemoteEntry? = call {
        val normal = RemotePath.normalize(path)
        if (normal.isEmpty()) return@call RemoteEntry(server.share, "", isDirectory = true, size = 0, modified = 0)
        try {
            val info = share.getFileInformation(smb(normal))
            RemoteEntry(
                name = RemotePath.name(normal),
                path = normal,
                isDirectory = info.standardInformation.isDirectory,
                size = if (info.standardInformation.isDirectory) 0 else info.standardInformation.endOfFile,
                modified = info.basicInformation.lastWriteTime.toEpochMillis(),
            )
        } catch (e: SMBApiException) {
            // Nothing there is an answer, not a failure; anything else is put into words by call.
            if (e.status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND || e.status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND) null
            else throw e
        }
    }

    override fun abort() = sockets.abort()

    override fun isAlive(): Boolean = connection.isConnected && runCatching { share.folderExists("") }.getOrDefault(false)

    override fun read(path: String, out: OutputStream, progress: Progress, offset: Long) = call {
        share.openFile(
            smb(path), EnumSet.of(AccessMask.GENERIC_READ), null,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
        ).use { file ->
            file.inputStream.use {
                // smbj only moves its read position here; nothing is fetched and thrown away.
                if (offset > 0) it.skip(offset)
                it.copyTo(out, progress)
            }
        }
        Unit
    }

    override fun write(path: String, input: InputStream, progress: Progress, offset: Long) = call {
        val resume = offset > 0
        share.openFile(
            smb(path), if (resume) EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.FILE_READ_ATTRIBUTES) else EnumSet.of(AccessMask.GENERIC_WRITE), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL, if (resume) SMB2CreateDisposition.FILE_OPEN else SMB2CreateDisposition.FILE_OVERWRITE_IF, null,
        ).use { file -> file.getOutputStream(resume).use { input.copyTo(it, progress) } }
        Unit
    }

    override fun mkdir(path: String) = call { share.mkdir(smb(path)) }

    override fun delete(entry: RemoteEntry) = call {
        if (entry.isDirectory) share.rmdir(smb(entry.path), false) else share.rm(smb(entry.path))
    }

    override fun rename(from: String, to: String) = call {
        share.open(
            smb(from), EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), null,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
        ).use { it.rename(smb(to), false) }
    }

    override fun close() {
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
    }
}
