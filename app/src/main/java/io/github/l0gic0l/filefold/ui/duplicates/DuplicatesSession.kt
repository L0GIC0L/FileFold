package io.github.l0gic0l.filefold.ui.duplicates

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.l0gic0l.filefold.core.Duplicates
import io.github.l0gic0l.filefold.core.Progress
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One look for duplicates below [folder], and which of them the user wants gone. It deletes nothing by itself. */
class DuplicatesSession(val folder: File, showHidden: Boolean, scope: CoroutineScope, io: CoroutineDispatcher = Dispatchers.IO) {
    /** The groups, or null while still looking. */
    var groups by mutableStateOf<List<Duplicates.Group>?>(null)
        private set

    /** The files that are to go. Of every group at least one is not among them. */
    var chosen by mutableStateOf<Set<File>>(emptySet())
        private set
    var seen by mutableIntStateOf(0)
        private set

    /** How much of the comparing is done, or null before that begins. */
    var compared by mutableStateOf<Float?>(null)
        private set

    private val job: Job = scope.launch {
        val found = withContext(io) {
            val mine = coroutineContext.job
            val progress = Progress({ mine.isActive }) { done, total, _ -> if (total > 0) compared = done.toFloat() / total }
            try {
                Duplicates.find(folder, showHidden, progress) { seen = it }
            } catch (_: IOException) {
                emptyList()
            }
        }
        chosen = found.flatMap { group -> group.copies.drop(1).filter(Duplicates::suggests).map { it.file } }.toSet()
        groups = found
    }

    /** What choosing gives back once the trash is emptied. */
    val space: Long get() = groups.orEmpty().sumOf { group -> group.size * group.copies.count { it.file in chosen } }

    /** Whether [file] can be chosen as well: one copy always stays. */
    fun canChoose(group: Duplicates.Group, file: File) = group.copies.any { it.file != file && it.file !in chosen }

    fun choose(group: Duplicates.Group, file: File, on: Boolean) {
        if (!on) chosen -= file else if (canChoose(group, file)) chosen += file
    }

    /** All copies but the first of each group, or none. */
    fun chooseAll(on: Boolean) {
        chosen = if (on) groups.orEmpty().flatMap { group -> group.copies.drop(1).map { it.file } }.toSet() else emptySet()
    }

    fun stop() = job.cancel()
}
