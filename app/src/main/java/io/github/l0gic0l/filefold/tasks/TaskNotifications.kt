package io.github.l0gic0l.filefold.tasks

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.l0gic0l.filefold.MainActivity
import io.github.l0gic0l.filefold.R
import kotlin.coroutines.cancellation.CancellationException

/** The notifications for running and finished tasks. */
internal object TaskNotifications {

    const val PROGRESS_ID = 1
    private const val TIME_LIMIT_ID = 2
    private const val FIRST_RESULT_ID = 100

    private const val PROGRESS_CHANNEL = "progress"
    private const val RESULT_CHANNEL = "results"

    /** Work over this quickly is not worth an "all done". */
    private const val WORTH_TELLING_MS = 3_000L

    /** One notification for everything running: Android requires one, and one is enough. */
    fun progress(context: Context, tasks: List<FileTask>): Notification {
        val states = tasks.map { it.state.value }
        val builder = NotificationCompat.Builder(context, channel(context, PROGRESS_CHANNEL))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            // On Android 16 and newer: also shown as a chip in the status bar.
            .setRequestPromotedOngoing(true)
        if (tasks.isEmpty()) return builder.setContentTitle("Finishing").build()

        val single = tasks.singleOrNull()
        if (single != null) {
            val state = states.single()
            builder.setContentTitle(state.headline(single.title))
            builder.setContentText(listOfNotNull(state.amount, state.pace).joinToString(" · ").ifEmpty { "Preparing…" })
        } else {
            builder.setContentTitle("${tasks.size} tasks running")
            val lines = tasks.zip(states) { task, state -> listOfNotNull(state.headline(task.title), state.percent).joinToString(" · ") }
            builder.setContentText(lines.first())
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
        }
        val fractions = states.map { it.fraction }
        val known = fractions.filterNotNull()
        if (known.size == fractions.size) {
            val percent = (known.average() * 100).toInt()
            builder.setProgress(100, percent, false).setShortCriticalText("$percent%")
        } else {
            builder.setProgress(0, 0, true)
        }
        val cancel = Intent(context, TaskService::class.java).setAction(TaskService.ACTION_CANCEL)
        builder.addAction(0, if (single != null) "Cancel" else "Cancel all", PendingIntent.getService(context, 0, cancel, PendingIntent.FLAG_IMMUTABLE))
        return builder.build()
    }

    /** Says how a task ended while FileFold was not on screen. */
    fun showResult(context: Context, outcome: TaskOutcome, tookMs: Long) {
        // The user knows about a cancel; it was their own doing.
        if (outcome.error is CancellationException) return
        val failed = outcome.error != null
        if (!failed && tookMs < WORTH_TELLING_MS) return
        post(context, FIRST_RESULT_ID + outcome.task.id, if (failed) "${outcome.task.title} stopped" else "${outcome.task.title} finished", outcome.text)
    }

    fun showTimeLimit(context: Context) = post(
        context, TIME_LIMIT_ID, "Tasks paused",
        "Android limits how long an app may work in the background. Open FileFold to carry on.",
    )

    private fun post(context: Context, id: Int, title: String, text: String) {
        val notification = NotificationCompat.Builder(context, channel(context, RESULT_CHANNEL))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        // Without the notification permission Android quietly drops it.
        context.getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    /** Clears "finished" notifications once FileFold is on screen to show the results itself. */
    fun clearResults(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.id != PROGRESS_ID }.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        // The same as tapping the app's icon: brings the running FileFold back as it was.
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    /** Makes sure the channel exists, and returns its id. Making one that exists does nothing. */
    private fun channel(context: Context, id: String): String {
        val channel = if (id == PROGRESS_CHANNEL) {
            NotificationChannel(id, "Running tasks", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Progress of copies, transfers and other long jobs" }
        } else {
            NotificationChannel(id, "Finished tasks", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "When a long job ends while FileFold is not open" }
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return id
    }
}
