@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.l0gic0l.filefold.ui.duplicates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.l0gic0l.filefold.core.Duplicates
import io.github.l0gic0l.filefold.core.FileOps
import io.github.l0gic0l.filefold.core.Trash
import io.github.l0gic0l.filefold.ui.adaptive.HingeSplit
import io.github.l0gic0l.filefold.ui.adaptive.currentFold
import io.github.l0gic0l.filefold.ui.components.FileIcon
import io.github.l0gic0l.filefold.ui.components.WavyProgress
import io.github.l0gic0l.filefold.ui.expressive.Badge
import io.github.l0gic0l.filefold.ui.expressive.ShapeBadge
import io.github.l0gic0l.filefold.ui.expressive.pressedStackShape
import io.github.l0gic0l.filefold.ui.theme.corner
import io.github.l0gic0l.filefold.util.Format
import java.io.File

/** Files with the same contents over the whole window, and one button that moves the ticked ones to the trash. */
@Composable
fun DuplicatesScreen(session: DuplicatesSession, onDelete: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Scaffold(
            Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text("Duplicates in ${session.folder.name.takeIf { it != "0" } ?: "internal storage"}", maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") } },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), contentAlignment = Alignment.TopCenter) {
                val groups = session.groups
                when {
                    groups == null -> Looking(Icons.Default.FileCopy, session.seen, session.compared)
                    groups.isEmpty() -> Note(Icons.Default.Verified, "No duplicates", "No two files here have the same contents.")
                    else -> Found(session, groups, onDelete)
                }
            }
        }
    }
}

/** While the files are gone through: how many there were, and how much of the comparing is done if there is any. */
@Composable
internal fun Looking(icon: ImageVector, seen: Int, compared: Float?) {
    Column(Modifier.keepScreenOn().widthIn(max = 480.dp).fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        val scheme = MaterialTheme.colorScheme
        ShapeBadge(icon, Badge.PUFFY, scheme.primaryContainer, scheme.onPrimaryContainer, size = 88.dp, active = true)
        Spacer(Modifier.height(20.dp))
        Text(if (compared == null) "Looking through your files" else "Comparing what is in them", style = MaterialTheme.typography.titleLarge)
        Text("${count(seen, "file")} so far".takeIf { compared == null } ?: count(seen, "file"), color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        WavyProgress(compared)
    }
}

@Composable
private fun Note(icon: ImageVector, title: String, text: String) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        ShapeBadge(icon, Badge.PUFFY, scheme.secondaryContainer, scheme.onSecondaryContainer, size = 88.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, color = scheme.onSurfaceVariant)
    }
}

/** The groups with the controls under them, or either side of the hinge when the phone stands half open. */
@Composable
private fun Found(session: DuplicatesSession, groups: List<Duplicates.Group>, onDelete: () -> Unit) {
    val fold = currentFold()
    if (fold.halfOpen) {
        HingeSplit(vertical = fold.book, hinge = fold.hinge, first = { Box(it) { Groups(session, groups) } }) {
            Box(it, contentAlignment = Alignment.Center) { Controls(session, groups, onDelete) }
        }
    } else {
        Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
            Box(Modifier.weight(1f)) { Groups(session, groups) }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = corner(24.dp)) { Controls(session, groups, onDelete) }
        }
    }
}

@Composable
private fun Groups(session: DuplicatesSession, groups: List<Duplicates.Group>) {
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (group in groups) {
            val first = group.copies.first().file.path
            item(key = "of $first") {
                Text(
                    "${group.copies.size} × ${Format.size(group.size)}",
                    Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                )
            }
            itemsIndexed(group.copies, key = { _, copy -> copy.file.path }) { i, copy -> CopyRow(session, group, copy.file, i) }
        }
    }
}

@Composable
private fun CopyRow(session: DuplicatesSession, group: Duplicates.Group, file: File, index: Int) {
    val going = file in session.chosen
    ChoiceRow(file, session.folder, going, index, group.copies.size, free = going || session.canChoose(group, file), staying = true) { session.choose(group, file, it) }
}

/** A file that may go: ticked when it does. One of [count] in its stack, with where it is below [folder]. With [staying] it says so when it is not ticked. */
@Composable
internal fun ChoiceRow(file: File, folder: File, going: Boolean, index: Int, count: Int, free: Boolean = true, staying: Boolean = false, size: Long? = null, onChoose: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(color = if (going) scheme.secondaryContainer else scheme.surfaceContainer, shape = pressedStackShape(index, count, going)) {
        Row(
            Modifier.fillMaxWidth().toggleable(going, enabled = free, role = Role.Checkbox, onValueChange = onChoose).padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileIcon(remember(file) { FileOps.toItem(file) }, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                val where = file.parentFile?.relativeToOrNull(folder)?.path.orEmpty()
                val place = if (where.isNotEmpty()) "in $where" else if (folder.name == "0") "in internal storage" else "in ${folder.name}"
                Text(
                    listOfNotNull(size?.let(Format::size), place, Format.shortDate(remember(file) { file.lastModified() })).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.MiddleEllipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (staying && !going) Text("Stays", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
            Checkbox(going, onCheckedChange = null, enabled = free, modifier = Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun Controls(session: DuplicatesSession, groups: List<Duplicates.Group>, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val chosen = session.chosen.size
        val possible = groups.sumOf { it.copies.size - 1 }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$chosen of ${count(possible, "copy", "copies")} chosen", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (chosen == 0) "One of each always stays" else "Frees ${Format.size(session.space)} once the trash is emptied. That happens by itself after ${Trash.KEEP_DAYS} days",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { session.chooseAll(chosen < possible) }) { Text(if (chosen < possible) "Choose all" else "Choose none") }
        }
        Button(onClick = onDelete, Modifier.fillMaxWidth(), enabled = chosen > 0) { Text("Move ${count(chosen, "copy", "copies")} to the trash") }
    }
}

internal fun count(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
