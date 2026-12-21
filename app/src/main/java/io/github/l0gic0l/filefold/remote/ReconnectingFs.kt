package io.github.l0gic0l.filefold.remote

import io.github.l0gic0l.filefold.core.Progress
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * A drive connection for long transfers that survives the network dropping, as it does when the
 * phone changes Wi-Fi or the server restarts. When a call fails and the connection turns out to
 * be dead, it connects again (waiting longer between tries, for up to [giveUpAfterMs]) and carries
 * on, in the middle of a file if need be. Errors on a healthy connection are passed on as they are.
 */
class ReconnectingFs(
    private val progress: Progress,
    private val giveUpAfterMs: Long = 10 * 60_000L,
    private val firstWaitMs: Long = 1_000L,
    private val connect: () -> RemoteFs,
) : RemoteFs {

    private var fs: RemoteFs = connect()
    private var gaveUp = false

    override val home: String get() = fs.home
    override val fingerprint: String get() = fs.fingerprint
    override fun isAlive(): Boolean = fs.isAlive()

    override fun list(dir: String): List<RemoteEntry> = retrying { fs.list(dir) }
    override fun stat(path: String): RemoteEntry? = retrying { fs.stat(path) }

    // The server may have done these just before the connection dropped, so a repeat checks first.
    override fun mkdir(path: String) = retrying { again -> if (!again || fs.stat(path) == null) fs.mkdir(path) }
    override fun delete(entry: RemoteEntry) = retrying { again -> if (!again || fs.stat(entry.path) != null) fs.delete(entry) }
    override fun rename(from: String, to: String) = retrying { again ->
        if (!again || fs.stat(from) != null || fs.stat(to) == null) fs.rename(from, to)
    }

    override fun read(path: String, out: OutputStream, progress: Progress, offset: Long) {
        val counted = CountingOutput(out)
        retrying { again ->
            val at = offset + counted.count
            if (!again) return@retrying fs.read(path, counted, progress, at)
            val size = sizeOf(path)
            if (size < at) throw changed(path)
            if (size > at) fs.read(path, counted, progress, at)
            if (offset + counted.count != size) throw changed(path)
        }
    }

    override fun write(path: String, input: InputStream, progress: Progress, offset: Long) {
        // Carrying on needs the source wound back to where the server got to, so it must be a file.
        val channel = (input as? FileInputStream)?.channel ?: return fs.write(path, input, progress, offset)
        val start = channel.position()
        val doneBefore = progress.done
        retrying { again ->
            if (!again) return@retrying fs.write(path, input, progress, offset)
            val total = offset + channel.size() - start
            val at = fs.stat(path)?.size ?: 0
            if (at !in offset..total) throw changed(path)
            // What was sent but never arrived is sent again, so it is taken off the count.
            progress.advance(doneBefore + (at - offset) - progress.done)
            channel.position(start + at - offset)
            if (at < total) fs.write(path, input, progress, at)
            if (sizeOf(path) != total) throw changed(path)
        }
    }

    override fun close() = fs.close()

    companion object {
        /** Shown in place of the file name while the connection is down. */
        const val RECONNECTING = "Connection lost. Reconnecting…"
    }

    private fun sizeOf(path: String) = fs.stat(path)?.size ?: throw RemoteException("\"${RemotePath.name(path)}\" no longer exists")

    private fun changed(path: String) =
        RemoteException("\"${RemotePath.name(path)}\" changed while the connection was down, so it could not be finished.")

    /** Runs [block], again after reconnecting if the connection was lost; [block] is told when it is a repeat. */
    private fun <T> retrying(block: (again: Boolean) -> T): T {
        var again = false
        var lastDone = -1L
        var giveUpAt = 0L
        while (true) {
            try {
                return block(again)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RemoteException) {
                progress.ensureActive()
                // Once given up, say so at once: tidying up afterwards must not start the wait over.
                if (gaveUp) throw e
                if (e !is UnreachableException && runCatching { fs.isAlive() }.getOrDefault(false)) throw e
                // Each stretch of real progress earns a fresh allowance.
                if (progress.done != lastDone) giveUpAt = System.currentTimeMillis() + giveUpAfterMs
                lastDone = progress.done
                reconnect(giveUpAt, e)
                again = true
            }
        }
    }

    private fun reconnect(giveUpAt: Long, cause: RemoteException) {
        val name = progress.current
        progress.start(RECONNECTING)
        runCatching { fs.close() }
        var wait = firstWaitMs
        while (true) {
            val until = System.currentTimeMillis() + wait
            if (until > giveUpAt) {
                gaveUp = true
                throw cause
            }
            while (System.currentTimeMillis() < until) {
                progress.ensureActive()
                Thread.sleep(100)
            }
            try {
                fs = connect()
                break
            } catch (_: UnreachableException) {
                wait = (wait * 2).coerceAtMost(30_000L)
            }
        }
        progress.start(name)
    }

    private class CountingOutput(private val out: OutputStream) : OutputStream() {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }

        override fun flush() = out.flush()
    }
}
