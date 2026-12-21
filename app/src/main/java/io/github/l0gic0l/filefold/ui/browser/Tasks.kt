package io.github.l0gic0l.filefold.ui.browser

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.l0gic0l.filefold.tasks.FileTask
import io.github.l0gic0l.filefold.tasks.TaskState
import kotlinx.coroutines.delay

/**
 * Progress of the task just started. "Run in background", back, or a tap outside puts it away
 * while the task goes on; it then shows in [TaskStrip] and in Android's notifications.
 */
@Composable
internal fun TaskDialog(vm: BrowserViewModel) {
    val task = vm.shownTask ?: return
    val askForNotifications = rememberNotificationPrompt(vm)
    // Most jobs are over in a blink; a dialog flashing up for those is only a distraction.
    var visible by remember(task) { mutableStateOf(false) }
    LaunchedEffect(task) {
        delay(300)
        visible = true
        // Going on this long, the user may well leave the app, where a notification takes over from this dialog.
        delay(3_000)
        askForNotifications()
    }
    if (!visible) return

    val state by task.state.collectAsStateWithLifecycle()
    val background = {
        askForNotifications()
        vm.shownTask = null
    }
    AlertDialog(
        onDismissRequest = background,
        title = { Text(task.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TaskProgressBar(state)
                Text(state.current.ifEmpty { "Preparing…" }, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Column {
                    val style = MaterialTheme.typography.bodySmall
                    val color = MaterialTheme.colorScheme.onSurfaceVariant
                    state.amount?.let { Text("${state.percent} · $it", style = style, color = color) }
                    state.pace?.let { Text(it, style = style, color = color) }
                }
            }
        },
        confirmButton = { TextButton(onClick = background) { Text("Run in background") } },
        dismissButton = {
            TextButton(onClick = task::cancel, enabled = !state.cancelling) { Text(if (state.cancelling) "Cancelling…" else "Cancel") }
        },
    )
}

/** The tasks running in the background, under the top bar. Tapping one brings its dialog back. */
@Composable
internal fun TaskStrip(vm: BrowserViewModel) {
    val running by vm.tasks.collectAsStateWithLifecycle()
    val background = running.filter { it !== vm.shownTask }
    // A few rows at most, so that a pile of tasks does not push the files off a folded phone.
    Column(Modifier.animateContentSize().heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
        background.forEach { task -> key(task.id) { TaskRow(task) { vm.shownTask = task } } }
    }
}

@Composable
private fun TaskRow(task: FileTask, onOpen: () -> Unit) {
    // Started this instant: it is about to be shown in the dialog, or already over.
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        visible = true
    }
    if (!visible) return
    val state by task.state.collectAsStateWithLifecycle()
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(onClickLabel = "Show progress", onClick = onOpen).padding(start = 16.dp, end = 4.dp),
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    state.headline(task.title),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                TaskProgressBar(state)
                Text(
                    listOfNotNull(state.percent, state.pace).joinToString(" · ").ifEmpty { "Preparing…" },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
            IconButton(onClick = task::cancel, enabled = !state.cancelling) { Icon(Icons.Default.Close, "Cancel ${task.title.lowercase()}") }
        }
    }
}

@Composable
private fun TaskProgressBar(state: TaskState) {
    if (state.fraction != null) {
        LinearProgressIndicator(progress = { state.fraction ?: 0f }, modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

/** Asks to show notifications, once each run of the app and only when it is not allowed yet. */
@Composable
private fun rememberNotificationPrompt(vm: BrowserViewModel): () -> Unit {
    val context = LocalContext.current
    // Tasks run either way; without the permission they are just not shown outside the app.
    val prompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !vm.askedForNotifications &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            vm.askedForNotifications = true
            prompt.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
