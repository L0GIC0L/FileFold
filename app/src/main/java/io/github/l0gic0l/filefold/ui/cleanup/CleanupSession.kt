package io.github.l0gic0l.filefold.ui.cleanup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.l0gic0l.filefold.core.Cleanup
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

/** One look at what takes up the volume at [root], and which of it the user wants gone. It deletes nothing by itself. */
class CleanupSession(val root: File, downloads: File, showHidden: Boolean, scope: CoroutineScope, io: CoroutineDispatcher = Dispatchers.IO) {
    /** What was found, or null while still looking. */
    var report by mutableStateOf<Cleanup.Report?>(null)
        private set

    /** Nothing is ticked to begin with: large or old does not mean unwanted. */
    var chosen by mutableStateOf<Set<File>>(emptySet())
        private set
    var seen by mutableIntStateOf(0)
        private set

    private val job: Job = scope.launch {
        report = withContext(io) {
            val mine = coroutineContext.job
            try {
                Cleanup.find(root, downloads, showHidden, System.currentTimeMillis(), Progress({ mine.isActive })) { seen = it }
            } catch (_: IOException) {
                Cleanup.Report(emptyList(), 0, 0)
            }
        }
    }

    /** What choosing gives back once the trash is emptied. */
    val space: Long get() = report?.sections.orEmpty().sumOf { section -> section.files.filter { it.file in chosen }.sumOf { it.size } }

    fun choose(file: File, on: Boolean) { chosen = if (on) chosen + file else chosen - file }
    fun chooseAll(section: Cleanup.Section, on: Boolean) { section.files.map { it.file }.let { chosen = if (on) chosen + it else chosen - it.toSet() } }
    fun stop() = job.cancel()
}
