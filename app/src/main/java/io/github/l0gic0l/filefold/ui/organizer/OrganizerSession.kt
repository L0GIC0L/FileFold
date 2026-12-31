package io.github.l0gic0l.filefold.ui.organizer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.l0gic0l.filefold.core.BatchRename
import io.github.l0gic0l.filefold.core.Organizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * One go at organizing files: asking for suggestions, and what the user makes of them. It only
 * reads; carrying out [chosenMoves] is up to whoever holds it. [clue] tells what is known of a
 * file's contents, and [write] has the model answer a prompt.
 */
class OrganizerSession(
    all: List<File>,
    /** The folder the files were chosen in. */
    val folder: File,
    private val clue: (File) -> String,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val write: suspend (system: String, prompt: String, most: Int) -> String,
) {
    enum class Step { START, WORKING, REVIEW }

    /** A suggestion, where it would really put the file, and whether the user wants it. */
    data class Row(val suggestion: Organizer.Suggestion, val move: Organizer.Move, val chosen: Boolean) {
        val changes: Boolean get() = move.source != move.target
        /** The folder the file would go into, or null when it stays where it is. */
        val into: File? get() = move.target.parentFile.takeIf { it != move.source.parentFile }
    }

    val files = all.take(Organizer.MOST_FILES)

    /** How many files were too many for one go. */
    val leftOut = all.size - files.size

    var step by mutableStateOf(Step.START)
        private set
    var aim by mutableStateOf(Organizer.Aim.BOTH)
    var done by mutableIntStateOf(0)
        private set
    var rows by mutableStateOf<List<Row>>(emptyList())
        private set

    /** Why the suggestions stopped, for people. */
    var trouble by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null

    val chosenMoves: List<Organizer.Move> get() = rows.filter { it.chosen && it.changes }.map { it.move }

    fun start() {
        if (step == Step.WORKING) return
        step = Step.WORKING
        done = 0
        rows = emptyList()
        trouble = null
        job = scope.launch {
            try {
                suggest()
                step = Step.REVIEW
            } catch (e: IOException) {
                trouble = e.message ?: "The AI could not answer"
                step = if (rows.isEmpty()) Step.START else Step.REVIEW
            } finally {
                // Stopped: what is there already can still be used.
                if (step == Step.WORKING) step = if (rows.isEmpty()) Step.START else Step.REVIEW
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    internal suspend fun finished() = job?.join()

    private suspend fun suggest() {
        val asked = aim
        // Without regard to capitals, as the phone's storage has none for names.
        val folders = LinkedHashMap<String, String>()
        withContext(io) { folder.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.sortedBy { it.name } }
            .forEach { folders[it.name.lowercase()] = it.name }
        for (batch in files.chunked(Organizer.BATCH)) {
            val subjects = withContext(io) { batch.map { Organizer.Subject(it, clue(it)) } }
            val answer = write(Organizer.system(asked), Organizer.prompt(subjects, if (asked.folders) folders.values else emptyList(), asked), Organizer.ANSWER_TOKENS)
            val new = Organizer.read(answer, subjects, asked)
            new.forEach { s -> s.folder?.let { folders.putIfAbsent(it.lowercase(), it) } }
            val known = rows.map { it.suggestion } + new
            val moves = withContext(io) { Organizer.settle(known) }
            rows = known.mapIndexed { i, s -> Row(s, moves[i], chosen = true) }
            done += batch.size
        }
    }

    fun choose(row: Row, chosen: Boolean) {
        rows = rows.map { if (it.move.source == row.move.source) it.copy(chosen = chosen) else it }
    }

    fun chooseAll(chosen: Boolean) {
        rows = rows.map { it.copy(chosen = chosen) }
    }

    /** Takes the user's own [stem] and [into] for a row; an empty folder leaves the file where it is. */
    fun edit(row: Row, stem: String, into: String) {
        val old = row.move.source.name
        val mine = Organizer.Suggestion(row.move.source, stem.trim() + BatchRename.extension(old), into.trim().ifEmpty { null })
        val all = rows.map { if (it.move.source == mine.source) it.copy(suggestion = mine, chosen = true) else it }
        val moves = Organizer.settle(all.map { it.suggestion })
        rows = all.mapIndexed { i, r -> r.copy(move = moves[i]) }
    }
}
