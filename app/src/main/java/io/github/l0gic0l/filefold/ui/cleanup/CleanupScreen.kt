@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.l0gic0l.filefold.ui.cleanup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.l0gic0l.filefold.core.Cleanup
import io.github.l0gic0l.filefold.core.Trash
import io.github.l0gic0l.filefold.ui.adaptive.HingeSplit
import io.github.l0gic0l.filefold.ui.adaptive.currentFold
import io.github.l0gic0l.filefold.ui.duplicates.ChoiceRow
import io.github.l0gic0l.filefold.ui.duplicates.Looking
import io.github.l0gic0l.filefold.ui.duplicates.count
import io.github.l0gic0l.filefold.ui.expressive.Badge
import io.github.l0gic0l.filefold.ui.expressive.ShapeBadge
import io.github.l0gic0l.filefold.ui.expressive.stackShape
import io.github.l0gic0l.filefold.ui.theme.corner
import io.github.l0gic0l.filefold.util.Format

/** Everything that could give back space, over the whole window: the trash, duplicates, installers, large files and old downloads. */
@Composable
fun CleanupScreen(session: CleanupSession, onTrash: () -> Unit, onDuplicates: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Scaffold(
            Modifier.fillMaxSize(),
            topBar = { TopAppBar(title = { Text("Free up space") }, navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") } }) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), contentAlignment = Alignment.TopCenter) {
                val report = session.report
                val fold = currentFold()
                when {
                    report == null -> Looking(Icons.Default.CleaningServices, session.seen, null)
                    // Either side of the hinge when the phone stands half open.
                    fold.halfOpen -> HingeSplit(vertical = fold.book, hinge = fold.hinge, first = { Box(it) { Sections(session, report, onTrash, onDuplicates) } }) {
                        Box(it, contentAlignment = Alignment.Center) { Controls(session, onDelete) }
                    }
                    else -> Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                        Box(Modifier.weight(1f)) { Sections(session, report, onTrash, onDuplicates) }
                        if (report.sections.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = corner(24.dp)) { Controls(session, onDelete) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Sections(session: CleanupSession, report: Cleanup.Report, onTrash: () -> Unit, onDuplicates: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item(key = "trash") {
            val text = if (report.trashed == 0) "Empty" else "${count(report.trashed, "item")}, ${Format.size(report.trash)}. Emptying it gives that back at once"
            Way(Icons.Default.Delete, "Trash", text, "Open".takeIf { report.trashed > 0 }, 0, onTrash)
        }
        item(key = "duplicates") { Way(Icons.Default.FileCopy, "Duplicates", "Files with the same contents", "Look", 1, onDuplicates) }
        for (section in report.sections) {
            val all = section.files.all { it.file in session.chosen }
            item(key = section.reason.name) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${section.reason.label} · ${Format.size(section.size)}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(section.reason.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { session.chooseAll(section, !all) }) { Text(if (all) "Choose none" else "Choose all") }
                }
            }
            itemsIndexed(section.files, key = { _, it -> it.file.path }) { i, found ->
                ChoiceRow(found.file, session.root, found.file in session.chosen, i, section.files.size, size = found.size) { session.choose(found.file, it) }
            }
        }
        if (report.sections.isEmpty()) item(key = "nothing") {
            Text("No installers, large files or old downloads.", Modifier.padding(start = 4.dp, top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One of the two ways on from here, to the trash and to the duplicates. */
@Composable
private fun Way(icon: ImageVector, title: String, text: String, action: String?, index: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(color = scheme.surfaceContainer, shape = stackShape(index, 2)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            ShapeBadge(icon, Badge.COOKIE, scheme.primaryContainer, scheme.onPrimaryContainer, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            if (action != null) TextButton(onClick = onClick) { Text(action) }
        }
    }
}

@Composable
private fun Controls(session: CleanupSession, onDelete: () -> Unit) {
    val chosen = session.chosen.size
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(if (chosen == 0) "Nothing chosen" else "${count(chosen, "file")}, ${Format.size(session.space)}", style = MaterialTheme.typography.titleMedium)
            Text(
                if (chosen == 0) "Tick what you no longer need" else "The space is free once the trash is emptied. That happens by itself after ${Trash.KEEP_DAYS} days",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onDelete, Modifier.fillMaxWidth(), enabled = chosen > 0) { Text("Move ${count(chosen, "file")} to the trash") }
    }
}
