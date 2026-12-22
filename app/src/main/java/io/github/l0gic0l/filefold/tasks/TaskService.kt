package io.github.l0gic0l.filefold.tasks

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps FileFold running, and its notification up to date, while [FileTasks] has work to do. The
 * work itself is not in here; without this, Android would freeze the app soon after it leaves the
 * screen, and a server would drop the silent connection.
 */
class TaskService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStartId = 0
    private var updating = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL) {
            FileTasks.cancelAll()
        } else {
            try {
                ServiceCompat.startForeground(
                    this, TaskNotifications.PROGRESS_ID, TaskNotifications.progress(this, FileTasks.running.value),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } catch (_: IllegalStateException) {
                // Android does not allow it just now. The tasks go on while the app is open, and opening it tries again.
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (!updating) {
            updating = true
            scope.launch { keepUpdated() }
        }
        return START_NOT_STICKY
    }

    private suspend fun keepUpdated() {
        // The processor must not sleep half way through a file with the screen off.
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FileFold:tasks")
            .apply { acquire(MAX_RUN_MS) }
        val notifications = getSystemService(NotificationManager::class.java)
        while (true) {
            val tasks = FileTasks.running.value
            if (tasks.isEmpty()) {
                // False when another task has asked for the service in the meantime.
                if (stopSelfResult(lastStartId)) return
                delay(50)
            } else {
                notifications.notify(TaskNotifications.PROGRESS_ID, TaskNotifications.progress(this, tasks))
                withTimeoutOrNull(1_000) { FileTasks.running.first { it != tasks } }
            }
        }
    }

    /** Android gives this kind of background work six hours a day; more once the user opens the app. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        TaskNotifications.showTimeLimit(this)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
    }

    companion object {
        const val ACTION_CANCEL = "io.github.l0gic0l.filefold.CANCEL_TASKS"
        private const val MAX_RUN_MS = 6 * 60 * 60 * 1000L

        /** Call while FileFold is on screen: Android does not let an app in the background start this. */
        fun start(context: Context) {
            try {
                context.startService(Intent(context, TaskService::class.java))
            } catch (_: IllegalStateException) {
                // Already in the background; the task runs for as long as Android lets it.
            }
        }
    }
}
