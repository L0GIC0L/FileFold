package io.github.l0gic0l.filefold.tasks

import android.content.Context
import android.os.SystemClock
import io.github.l0gic0l.filefold.core.Progress
import io.github.l0gic0l.filefold.remote.ReconnectingFs
import io.github.l0gic0l.filefold.ui.browser.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** One long job: a copy, transfer, delete, compress, extract or sort. */
class FileTask internal constructor(
    val id: Int,
    /** "Uploading", "Extracting"… */
    val title: String,
    /** Who started it. Its result may refer to that screen, so only that screen may act on it. */
    val owner: Any,
    counts: Boolean,
) {
    internal val mutableState = MutableStateFlow(TaskState(counts = counts))
    val state: StateFlow<TaskState> = mutableState
    internal val startedAt = SystemClock.elapsedRealtime()
    internal lateinit var job: Job

    fun cancel() {
        mutableState.update { it.copy(cancelling = true) }
        job.cancel()
    }
}

/** How a task ended: with a [message], or with an [error] (a [CancellationException] when the user cancelled it). */
class TaskOutcome(val task: FileTask, val message: UiMessage?, val error: Throwable?) {
    val text: String
        get() = message?.text ?: if (error is CancellationException) "${task.title} cancelled" else error?.message ?: "${task.title} failed"
}

/**
 * Runs long jobs for the whole app rather than for one screen, so closing FileFold does not stop
 * them. While any are running, [TaskService] tells Android to keep the app going and shows them
 * in a notification.
 */
object FileTasks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Enough to keep a small job from waiting behind a big upload, few enough not to choke the network. */
    private val slots = Semaphore(3)
    private var lastId = 0

    private val _running = MutableStateFlow<List<FileTask>>(emptyList())
    val running: StateFlow<List<FileTask>> = _running

    /** Results, kept until a screen is there to show them. */
    val outcomes = Channel<TaskOutcome>(Channel.UNLIMITED)

    /** True while FileFold is on screen; results are announced in a notification when it is not. */
    var appVisible = false
        private set

    /** Starts [block], which returns what to tell the user when it is done. Call on the main thread. */
    fun start(
        context: Context,
        owner: Any,
        title: String,
        counts: Boolean = false,
        block: suspend (Progress) -> UiMessage,
    ): FileTask {
        val app = context.applicationContext
        val task = FileTask(++lastId, title, owner, counts)
        task.job = scope.launch(start = CoroutineStart.LAZY) {
            val outcome = try {
                if (slots.availablePermits == 0) task.mutableState.update { it.copy(current = TaskState.WAITING) }
                TaskOutcome(task, slots.withPermit { withContext(Dispatchers.IO) { block(progressFor(task)) } }, null)
            } catch (e: CancellationException) {
                TaskOutcome(task, null, e)
            } catch (e: Exception) {
                TaskOutcome(task, null, e)
            } catch (e: OutOfMemoryError) {
                TaskOutcome(task, null, java.io.IOException("${task.title} needs more memory than this phone allows an app"))
            }
            _running.update { it - task }
            outcomes.trySend(outcome)
            if (!appVisible) TaskNotifications.showResult(app, outcome, SystemClock.elapsedRealtime() - task.startedAt)
        }
        _running.update { it + task }
        TaskService.start(app)
        task.job.start()
        return task
    }

    private suspend fun progressFor(task: FileTask): Progress {
        val job = kotlin.coroutines.coroutineContext.job
        val meter = RateMeter()
        return Progress(isActive = { job.isActive }) { done, total, current ->
            if (current == ReconnectingFs.RECONNECTING) meter.reset()
            val speed = meter.update(done, SystemClock.elapsedRealtime())
            task.mutableState.update { it.copy(done = done, total = total, current = current, speed = speed) }
        }
    }

    fun cancelAll() = running.value.forEach { it.cancel() }

    /** Called as FileFold comes to the front and leaves it. */
    fun onVisibleChanged(context: Context, visible: Boolean) {
        appVisible = visible
        if (visible) TaskNotifications.clearResults(context)
        // Android stops the service after six hours in the background. Opening the app earns it more time.
        if (visible && running.value.isNotEmpty()) TaskService.start(context.applicationContext)
    }
}
