@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.l0gic0l.filefold.ui.organizer

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.l0gic0l.filefold.ai.Writer
import io.github.l0gic0l.filefold.ai.WriterState
import io.github.l0gic0l.filefold.core.BatchRename
import io.github.l0gic0l.filefold.core.FileOps
import io.github.l0gic0l.filefold.core.Organizer
import io.github.l0gic0l.filefold.ui.adaptive.HingeSplit
import io.github.l0gic0l.filefold.ui.adaptive.currentFold
import io.github.l0gic0l.filefold.ui.components.FileIcon
import io.github.l0gic0l.filefold.ui.components.WavyProgress
import io.github.l0gic0l.filefold.ui.expressive.Badge
import io.github.l0gic0l.filefold.ui.expressive.ConnectedChoice
import io.github.l0gic0l.filefold.ui.expressive.ShapeBadge
import io.github.l0gic0l.filefold.ui.expressive.pressedStackShape
import io.github.l0gic0l.filefold.ui.organizer.OrganizerSession.Step
import io.github.l0gic0l.filefold.ui.theme.corner

/**
 * Suggestions from the AI over the whole window: what to ask for, the old and new names next to
 * each other, and one button that carries out what is ticked. Until then nothing changes.
 */
@Composable
fun OrganizerScreen(session: OrganizerSession, writer: Writer, onApply: () -> Unit, onClose: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    val back = {
        when {
            session.step == Step.WORKING -> session.stop()
            session.step == Step.REVIEW && session.rows.isNotEmpty() -> leaving = true
            else -> onClose()
        }
    }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Scaffold(
            Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text("Organize with AI") },
                    navigationIcon = { IconButton(onClick = back) { Icon(Icons.Default.Close, "Close") } },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), contentAlignment = Alignment.TopCenter) {
                if (session.step == Step.START) StartPage(session, writer) else Suggestions(session, onApply, onClose)
            }
        }
        if (leaving) {
            AlertDialog(
                onDismissRequest = { leaving = false },
                title = { Text("Discard the suggestions?") },
                text = { Text("Your files stay as they are.") },
                confirmButton = { TextButton(onClick = onClose) { Text("Discard") } },
                dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep") } },
            )
        }
    }
}

@Composable
private fun StartPage(session: OrganizerSession, writer: Writer) {
    val context = LocalContext.current
    val states = remember(writer) { writer.state }
    val state by states.collectAsStateWithLifecycle<WriterState?>(null)
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = 600.dp).fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp)) {
        // The button stays in view however little room there is.
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ShapeBadge(Icons.Default.AutoAwesome, Badge.PUFFY, scheme.primaryContainer, scheme.onPrimaryContainer, size = 88.dp)
            Text("${files(session.files.size)} in ${session.folder.name}", style = MaterialTheme.typography.titleLarge)
            if (session.leftOut > 0) {
                Text("That's the most in one go. ${files(session.leftOut)} more can follow in the next.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            session.trouble?.let { Text(it, color = scheme.error) }
            Card {
                Text("What should it suggest?", style = MaterialTheme.typography.titleMedium)
                ConnectedChoice(Organizer.Aim.entries.map { it.label }, session.aim.ordinal) { session.aim = Organizer.Aim.entries[it] }
            }
            Card {
                Fact(Icons.Default.Check, "You decide", "You see every old and new name first. Nothing changes until you say so.")
                Fact(Icons.AutoMirrored.Filled.Undo, "One tap undoes it all", "Files are never deleted or overwritten.")
                Fact(Icons.Default.PhoneAndroid, "Stays on this phone", "The AI reads names, dates and the beginning of documents. It can't see what is in a picture.")
            }
        }
        val now = state
        Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                now == null -> Spacer(Modifier.height(48.dp))
                now.ready -> Button(onClick = session::start, Modifier.fillMaxWidth()) { Text("Suggest") }
                else -> {
                    Text(
                        if (now.installed) "Tritomite has no AI model yet. Get one there, then come back." else "The AI lives in Tritomite, an app of its own that all your apps can share.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    Button(onClick = { runCatching { context.startActivity(writer.opening()) } }, Modifier.fillMaxWidth()) {
                        Text(if (now.installed) "Open Tritomite" else "Get Tritomite")
                    }
                }
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = corner(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
private fun Fact(icon: ImageVector, title: String, text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        ShapeBadge(icon, Badge.COOKIE, scheme.secondaryContainer, scheme.onSecondaryContainer, size = 42.dp)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** The suggestions with the controls under them, or either side of the hinge when the phone stands half open. */
@Composable
private fun Suggestions(session: OrganizerSession, onApply: () -> Unit, onClose: () -> Unit) {
    val fold = currentFold()
    if (fold.halfOpen) {
        HingeSplit(vertical = fold.book, hinge = fold.hinge, first = { Box(it) { RowList(session) } }) {
            Box(it, contentAlignment = Alignment.Center) { Controls(session, onApply, onClose) }
        }
    } else {
        Column(Modifier.widthIn(max = 1000.dp).fillMaxSize()) {
            Box(Modifier.weight(1f)) { RowList(session) }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = corner(24.dp)) { Controls(session, onApply, onClose) }
        }
    }
}

@Composable
private fun RowList(session: OrganizerSession) {
    var editing by remember { mutableStateOf<OrganizerSession.Row?>(null) }
    val rows = session.rows
    if (rows.isEmpty()) {
        if (session.step == Step.REVIEW) {
            val scheme = MaterialTheme.colorScheme
            Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                ShapeBadge(Icons.Default.Verified, Badge.PUFFY, scheme.secondaryContainer, scheme.onSecondaryContainer, size = 88.dp)
                Spacer(Modifier.height(20.dp))
                Text("Nothing to suggest", style = MaterialTheme.typography.titleLarge)
                Text("These files are named well already, or say too little about themselves.", color = scheme.onSurfaceVariant)
            }
        }
        return
    }
    BoxWithConstraints {
        val wide = maxWidth >= 600.dp
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(rows, key = { _, r -> r.move.source.path }) { i, row ->
                SuggestionRow(row, wide, pressedStackShape(i, rows.size, row.chosen && row.changes), onChoose = { session.choose(row, it) }) {
                    // While more come in, the row under the finger may still change.
                    if (session.step == Step.REVIEW) editing = row
                }
            }
        }
    }
    editing?.let { row -> EditDialog(row, onDismiss = { editing = null }) { stem, folder -> session.edit(row, stem, folder); editing = null } }
}

@Composable
private fun SuggestionRow(row: OrganizerSession.Row, wide: Boolean, shape: androidx.compose.ui.graphics.Shape, onChoose: (Boolean) -> Unit, onEdit: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val on = row.chosen && row.changes
    Surface(color = if (on) scheme.secondaryContainer else scheme.surfaceContainer, shape = shape) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Change the suggestion", onClick = onEdit).padding(end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(on, onChoose, enabled = row.changes, modifier = Modifier.semantics { contentDescription = "Change ${row.move.source.name}" })
            FileIcon(remember(row.move.source) { FileOps.toItem(row.move.source) }, 40.dp)
            Spacer(Modifier.width(12.dp))
            @Composable
            fun Old(modifier: Modifier) = Text(
                row.move.source.name, modifier, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.MiddleEllipsis,
            )
            @Composable
            fun New(modifier: Modifier) = Column(modifier) {
                Text(if (row.changes) row.move.target.name else "Stays as it is", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                row.into?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Folder, "Into the folder", Modifier.size(18.dp), tint = scheme.primary)
                        Text(it.name, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.primary)
                    }
                }
            }
            if (wide) {
                Old(Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 12.dp).size(20.dp), tint = scheme.onSurfaceVariant)
                New(Modifier.weight(1f))
            } else {
                Column { Old(Modifier); New(Modifier) }
            }
        }
    }
}

@Composable
private fun Controls(session: OrganizerSession, onApply: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().animateContentSize().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val total = session.files.size
        if (session.step == Step.WORKING) {
            Column(Modifier.keepScreenOn(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (session.done == 0) "Reading the first files. The AI takes a moment to wake up." else "${session.done} of ${files(total)} read")
                WavyProgress(if (session.done == 0) null else session.done / total.toFloat())
                OutlinedButton(onClick = session::stop, Modifier.fillMaxWidth()) { Text("Stop here") }
            }
            return@Column
        }
        session.trouble?.let { Text("Stopped early: $it", color = MaterialTheme.colorScheme.error) }
        val possible = session.rows.count { it.changes }
        if (possible == 0) {
            Button(onClick = onClose, Modifier.fillMaxWidth()) { Text("Close") }
            return@Column
        }
        val chosen = session.chosenMoves.size
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$chosen of $possible chosen", style = MaterialTheme.typography.titleMedium)
                Text("Tap a row to change it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { session.chooseAll(chosen < possible) }) { Text(if (chosen < possible) "Choose all" else "Choose none") }
        }
        Button(onClick = onApply, Modifier.fillMaxWidth(), enabled = chosen > 0) { Text("Change ${files(chosen)}") }
    }
}

@Composable
private fun EditDialog(row: OrganizerSession.Row, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    val old = row.move.source.name
    val extension = BatchRename.extension(old)
    var stem by remember { mutableStateOf(row.move.target.name.removeSuffix(extension)) }
    var folder by remember { mutableStateOf(row.into?.name.orEmpty()) }
    val nameError = FileOps.validateName(stem.trim() + extension) ?: "Name cannot be empty".takeIf { stem.isBlank() } ?: "A dot at the start would hide the file".takeIf { stem.trim().startsWith(".") }
    val folderError = folder.trim().takeIf { it.isNotEmpty() }?.let { FileOps.validateName(it) ?: "A dot at the start would hide the folder".takeIf { _ -> it.startsWith(".") } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change the suggestion") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(old, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    stem, { stem = it }, Modifier.fillMaxWidth(), label = { Text("New name") }, isError = nameError != null, singleLine = true,
                    suffix = { Text(extension) }, supportingText = nameError?.let { { Text(it) } },
                )
                OutlinedTextField(
                    folder, { folder = it }, Modifier.fillMaxWidth(), label = { Text("Folder") }, isError = folderError != null, singleLine = true,
                    supportingText = { Text(folderError ?: "Empty to leave it where it is") },
                )
                TextButton(onClick = { stem = old.removeSuffix(extension) }) { Text("Use the old name") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(stem, folder) }, enabled = nameError == null && folderError == null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun files(count: Int) = "$count ${if (count == 1) "file" else "files"}"
