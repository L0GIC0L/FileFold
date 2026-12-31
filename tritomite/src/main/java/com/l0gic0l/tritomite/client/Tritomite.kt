package com.l0gic0l.tritomite.client

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Something that Tritomite could not do. The message is for people. */
class TritomiteTrouble(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * The way to Tritomite, the app that holds the models all apps share. Make one of it for the whole app.
 *
 * Apps carry a copy of this folder. It is kept in the repository of Tritomite, so change it there.
 */
class Tritomite(private val context: Context, private val linger: Long = 120_000) {
    /** [here] is false without Tritomite, and then everything else is empty. [parts] are those that can work now. */
    data class State(
        val here: Boolean = false, val version: Int = 0, val parts: Set<String> = emptySet(), val model: String? = null,
        val runsOn: String? = null, val loading: Boolean = false,
    ) {
        /** Whether it can write. */
        val writes: Boolean get() = Jobs.PART_TEXT in parts || Jobs.PART_OWN_TEXT in parts
    }

    private class Link(val connection: ServiceConnection, val service: ITritomite) {
        /** What to end when Tritomite goes away. */
        val waiting = HashSet<CompletableDeferred<Bundle>>()
        var dead = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val kept = context.getSharedPreferences("tritomite", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var link: Link? = null
    private var users = 0
    private var goodbye: Job? = null

    private val now = MutableStateFlow(remembered())
    /** What was known last. It is remembered, so that it is there at once when the app starts; [refresh] asks again. */
    val state: StateFlow<State> = now.asStateFlow()

    /** The installed Tritomite that was signed by the same hand as this app. A test build of the app finds the test build. */
    private fun home(): String? = PACKAGES.firstOrNull { context.packageManager.checkSignatures(context.packageName, it) == PackageManager.SIGNATURE_MATCH }

    /** Whether Tritomite is on the phone. */
    val installed: Boolean get() = home() != null

    /** Opens Tritomite, which then offers to fetch [parts]. Null without it. */
    fun opening(vararg parts: String): Intent? = home()?.let { p -> context.packageManager.getLaunchIntentForPackage(p)?.putExtra(Jobs.PART, parts) }

    /** Opens the page to get Tritomite from. */
    fun getting(): Intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/L0GIC0L/Tritomite/releases/latest"))

    /** Asks Tritomite what it can do now. */
    suspend fun refresh(): State {
        val s = if (!installed) State() else try {
            linked { l -> read(withContext(Dispatchers.IO) { l.service.state() }) }
        } catch (_: RemoteException) {
            State(here = true)
        } catch (_: SecurityException) {
            State()
        } catch (_: TritomiteTrouble) {
            State(here = true)
        }
        now.value = s
        kept.edit().putStringSet(Jobs.READY, s.parts).putString(Jobs.MODEL, s.model).putInt(Jobs.VERSION_KEY, s.version).apply()
        return s
    }

    /** The state, asked for again every second as long as somebody looks. */
    fun watch(): Flow<State> = flow { while (true) { emit(refresh()); delay(1000) } }

    private fun remembered(): State = if (!installed) State() else State(true, kept.getInt(Jobs.VERSION_KEY, 0), kept.getStringSet(Jobs.READY, null).orEmpty().toSet(), kept.getString(Jobs.MODEL, null))

    private fun read(b: Bundle) = State(true, b.getInt(Jobs.VERSION_KEY), b.getStringArray(Jobs.READY).orEmpty().toSet(), b.getString(Jobs.MODEL), b.getString(Jobs.RUNS_ON), b.getBoolean(Jobs.LOADING))

    /**
     * Has Tritomite do a job of [Jobs]. [input] writes what it needs, and [output] reads what it makes, each on a thread of its
     * own. [onPiece] and [onFar] are called on any thread. Cancelling ends the job over there too.
     */
    suspend fun work(
        job: String, settings: Bundle = Bundle(), input: ((OutputStream) -> Unit)? = null, output: ((InputStream) -> Unit)? = null,
        onFar: (Long, Long) -> Unit = { _, _ -> }, onPiece: (String) -> Unit = {},
    ): Bundle = linked { l ->
        val end = CompletableDeferred<Bundle>()
        val answer = object : IAnswer.Stub() {
            override fun piece(text: String) = onPiece(text)
            override fun far(done: Long, total: Long) = onFar(done, total)
            override fun done(result: Bundle?) { end.complete(result ?: Bundle()) }
            override fun failed(why: String?) { end.completeExceptionally(TritomiteTrouble(why ?: "Tritomite could not do that")) }
        }
        val there = if (input != null) ParcelFileDescriptor.createPipe() else null
        val back = if (output != null) ParcelFileDescriptor.createPipe() else null
        synchronized(l) { if (l.dead) end.completeExceptionally(gone()) else l.waiting += end }
        try {
            // Tritomite gets copies of its two ends. Ours have to close, or nobody would notice when it hangs up.
            try {
                withContext(Dispatchers.IO) { l.service.work(job, settings, there?.get(0), back?.get(1), answer) }
            } finally {
                there?.get(0)?.close()
                back?.get(1)?.close()
            }
            val writing = there?.let { p -> scope.launch(Dispatchers.IO) { try { ParcelFileDescriptor.AutoCloseOutputStream(p[1]).buffered(1 shl 16).use(input!!) } catch (_: IOException) { /* It wants no more, and says why. */ } } }
            val reading = back?.let { p -> scope.async(Dispatchers.IO) { ParcelFileDescriptor.AutoCloseInputStream(p[0]).buffered(1 shl 16).use(output!!) } }
            val result = end.await()
            writing?.join()
            reading?.await()
            result
        } catch (e: RemoteException) {
            throw TritomiteTrouble(GONE, e)
        } catch (e: SecurityException) {
            throw TritomiteTrouble("Tritomite does not know this app", e)
        } finally {
            synchronized(l) { l.waiting -= end }
            if (!end.isCompleted || end.isCancelled) try { l.service.stop(answer) } catch (_: RemoteException) { }
        }
    }

    /** Hands [file] over as [name] of [part]. It stays here too. */
    suspend fun give(part: String, file: File, name: String = file.name, label: String? = null, onFar: (Long, Long) -> Unit = { _, _ -> }) {
        val size = file.length()
        work(Jobs.GIVE, Bundle().apply { putString(Jobs.PART, part); putString(Jobs.FILE, name); putLong(Jobs.SIZE, size); putString(Jobs.NAME, label) }, { to -> file.inputStream().use { it.copyTo(to, 1 shl 18) } }, onFar = onFar)
    }

    /**
     * Hands over all [files] of [part] that this app has had for itself, unless Tritomite has them already, and then deletes them
     * here. They stay where they are if that fails.
     */
    suspend fun move(part: String, files: List<File>, label: String? = null, onFar: (Long, Long) -> Unit = { _, _ -> }) {
        if (part !in refresh().parts) {
            val total = files.sumOf { it.length() }
            var before = 0L
            for (f in files) { give(part, f, label = label) { n, _ -> onFar(before + n, total) }; before += f.length() }
            if (part !in refresh().parts) throw TritomiteTrouble("Tritomite could not take the model")
        }
        withContext(Dispatchers.IO) { files.forEach { it.delete() } }
    }

    /** Lets go of Tritomite at once, so that it can give its memory back. Jobs that run go on. */
    suspend fun rest() = lock.withLock { if (users == 0) drop() }

    /** Does [block] with Tritomite on the line, and hangs up only a while after the last one, as models take long to load. */
    private suspend fun <T> linked(block: suspend (Link) -> T): T {
        val l = lock.withLock {
            goodbye?.cancel()
            val l = link?.takeIf { !it.dead } ?: run { drop(); connect().also { link = it } }
            users++
            l
        }
        try {
            return block(l)
        } finally {
            withContext(NonCancellable) {
                lock.withLock { if (--users == 0) goodbye = scope.launch { delay(linger); lock.withLock { if (users == 0) drop() } } }
            }
        }
    }

    private fun drop() {
        link?.let { l -> try { context.unbindService(l.connection) } catch (_: IllegalArgumentException) { } }
        link = null
    }

    private suspend fun connect(): Link {
        val home = home() ?: throw TritomiteTrouble("Tritomite is not installed")
        val came = CompletableDeferred<Link>()
        val connection = object : ServiceConnection {
            private var made: Link? = null
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                // After a crash Android brings it back by itself. The next job makes a line of its own all the same.
                if (made == null) made = Link(this, ITritomite.Stub.asInterface(service)).also(came::complete)
            }
            override fun onServiceDisconnected(name: ComponentName) = hangUp()
            override fun onBindingDied(name: ComponentName) = hangUp()
            override fun onNullBinding(name: ComponentName) { came.completeExceptionally(gone()) }
            private fun hangUp() {
                val l = made ?: return
                val all = synchronized(l) { l.dead = true; l.waiting.toList() }
                all.forEach { it.completeExceptionally(gone()) }
            }
        }
        val asked = try { context.bindService(Intent().setComponent(ComponentName(home, SERVICE)), connection, Context.BIND_AUTO_CREATE) } catch (e: SecurityException) { throw TritomiteTrouble("Tritomite does not know this app", e) }
        try {
            if (!asked) throw TritomiteTrouble(SILENT)
            return withTimeoutOrNull(15_000) { came.await() } ?: throw TritomiteTrouble(SILENT)
        } catch (e: Throwable) {
            context.unbindService(connection)
            throw e
        }
    }

    companion object {
        const val PACKAGE = "io.github.l0gic0l.tritomite"
        private val PACKAGES = listOf(PACKAGE, "$PACKAGE.test")
        private const val SERVICE = "com.l0gic0l.tritomite.work.TritomiteService"
        private const val GONE = "Tritomite stopped. Its model may need more memory than the phone has free."
        private const val SILENT = "Tritomite does not answer. Open it once, then try again."
        private fun gone() = TritomiteTrouble(GONE)
    }
}
