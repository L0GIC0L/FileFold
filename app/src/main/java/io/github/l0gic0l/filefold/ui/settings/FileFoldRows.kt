@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.l0gic0l.filefold.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.l0gic0l.filefold.core.AutoSortConfig
import io.github.l0gic0l.filefold.core.AutoSorter
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.core.GroupRule
import io.github.l0gic0l.filefold.core.SortGroup
import io.github.l0gic0l.filefold.data.IconColorSettings
import io.github.l0gic0l.filefold.ui.components.KindBadge
import io.github.l0gic0l.filefold.ui.expressive.rememberMorphingShape
import io.github.l0gic0l.filefold.ui.motion.pressScale
import io.github.l0gic0l.filefold.ui.theme.FileColors
import io.github.l0gic0l.filefold.ui.theme.corner

/*
 * The rows of Settings that only FileFold has: colors for the kinds of files, the editor's text size and the folders of auto-sort.
 */

/** Every kind of file with its tile, so the colors can be judged together. */
@Composable
internal fun KindColorsRow(colors: IconColorSettings, onPick: (FileKind) -> Unit, onReset: () -> Unit) {
    Column {
        RowFrame("Colors by type", "Tap a type to choose its color", Icons.Rounded.Category)
        KindGrid(colors, onPick)
        if (colors.custom.isNotEmpty()) TextButton(onReset, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(horizontal = 14.dp)) { Text("Reset all to defaults") }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun KindGrid(colors: IconColorSettings, onEdit: (FileKind) -> Unit) {
    // An even grid: as many columns as fit, every tile the same width, the last row padded out.
    BoxWithConstraints(Modifier.padding(horizontal = 14.dp)) {
        val columns = ((maxWidth + 6.dp) / (150.dp + 6.dp)).toInt().coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (kinds in FileKind.entries.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (kind in kinds) KindTile(kind, custom = kind in colors.custom, Modifier.weight(1f)) { onEdit(kind) }
                    repeat(columns - kinds.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun KindTile(kind: FileKind, custom: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = corner(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier.pressScale(interaction),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            KindBadge(kind, size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(kind.label, style = MaterialTheme.typography.labelLarge)
                if (custom) Text("Custom", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** The colors a kind of file can take. The chosen one changes shape and has a tick. */
@Composable
internal fun ColorPickerDialog(title: String, current: Int?, onDismiss: () -> Unit, onReset: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (argb in FileColors.swatches) {
                    val chosen = argb == current
                    Box(
                        Modifier
                            .size(48.dp)
                            .padding(3.dp)
                            .background(Color(argb), rememberMorphingShape(if (chosen) MaterialShapes.Cookie9Sided else MaterialShapes.Circle))
                            .clip(CircleShape)
                            .selectable(chosen, role = Role.RadioButton) { onPick(argb) }
                            .semantics { contentDescription = "Color ${Integer.toHexString(argb).drop(2).uppercase()}" },
                        contentAlignment = Alignment.Center,
                    ) { if (chosen) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White) }
                }
            }
        },
        confirmButton = { TextButton(onDismiss, shapes = ButtonDefaults.shapes()) { Text("Done") } },
        dismissButton = { TextButton(onReset, shapes = ButtonDefaults.shapes()) { Text("Default") } },
    )
}

@Composable
internal fun TextSizeRow(size: Float, onChange: (Float) -> Unit) {
    Column {
        RowFrame("Text size", "${size.toInt()} sp", Icons.Rounded.FormatSize)
        Slider(
            value = size,
            onValueChange = onChange,
            valueRange = 10f..24f,
            steps = 13,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp).semantics { contentDescription = "Text size" },
        )
    }
}

/** Whether auto-sort moves folders, and the one it moves them into. */
@Composable
internal fun MoveFoldersRow(config: AutoSortConfig, onChange: (AutoSortConfig) -> Unit) {
    Column {
        SwitchRow(
            "Move folders too", "Tidy sub-folders into one folder. The folders files are sorted into are never moved.",
            Icons.Rounded.FolderCopy, config.moveFolders,
        ) { onChange(config.copy(moveFolders = it)) }
        AnimatedVisibility(config.moveFolders) {
            FolderNameField(config.foldersTarget, "Folder for folders", enabled = true, Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) { onChange(config.copy(foldersTarget = it)) }
        }
    }
}

/** What auto-sort sorts, and where to. */
@Composable
internal fun SortFoldersRow(config: AutoSortConfig, onChange: (AutoSortConfig) -> Unit) {
    Column(Modifier.padding(bottom = 14.dp)) {
        RowFrame(
            "Folder names", "Untick a type to leave those files where they are. A name can be a path, like Sorted/Images, and two types can share a folder.",
            Icons.Rounded.Folder,
        )
        for (group in SortGroup.entries) {
            val rule = config.rule(group)
            val label = group.kinds.joinToString(", ") { it.label }
            fun save(changed: GroupRule) = onChange(config.copy(groups = config.groups + (group to changed)))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 4.dp, bottom = 4.dp)) {
                Checkbox(rule.enabled, onCheckedChange = { save(rule.copy(enabled = it)) }, modifier = Modifier.semantics { contentDescription = label })
                FolderNameField(rule.folder, label, rule.enabled, Modifier.weight(1f)) { save(rule.copy(folder = it)) }
            }
        }
    }
}

/**
 * A folder-name field that flags names a phone cannot store. It keeps its own text while you
 * type and saves each change, so the saved value catching up never moves the cursor.
 */
@Composable
private fun FolderNameField(value: String, label: String, enabled: Boolean, modifier: Modifier, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    val invalid = enabled && AutoSorter.cleanPath(text) == null
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        enabled = enabled,
        isError = invalid,
        supportingText = if (invalid) { { Text("Not a valid folder name; the default is used") } } else null,
        modifier = modifier,
    )
}
