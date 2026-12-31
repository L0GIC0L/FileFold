package io.github.l0gic0l.filefold.ui.organizer

import io.github.l0gic0l.filefold.core.Organizer
import io.github.l0gic0l.filefold.ui.organizer.OrganizerSession.Step
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class OrganizerSessionTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var files: List<File>
    private val prompts = mutableListOf<String>()

    @Before fun setUp() {
        files = List(10) { temp.newFile("doc$it.txt") }
        temp.newFolder("Letters")
    }

    private fun session(answer: suspend (Int) -> String) = OrganizerSession(files, temp.root, clue = { "plan for the garden" }, scope = CoroutineScope(Dispatchers.Default + Job()), io = Dispatchers.Default) { _, prompt, _ ->
        prompts += prompt
        answer(prompts.size)
    }

    private fun run(s: OrganizerSession) = runBlocking { s.start(); withTimeout(10_000) { s.finished() } }
    private fun batch(size: Int, folder: String) = (1..size).joinToString("\n") { "$it | Garden plan | $folder" }

    @Test fun asksInBatchesAndTellsLaterOnesAboutNewFolders() {
        val s = session { batch(8, "Garden") }
        run(s)
        assertEquals(Step.REVIEW, s.step)
        assertEquals(10, s.done)
        assertEquals(listOf(8, 2), prompts.map { p -> p.lines().count { it.matches(Regex("\\d+\\. doc.*")) } })
        assertTrue("Letters" in prompts[0] && "Garden," !in prompts[0])
        assertTrue(prompts[1], prompts[1].lines().first().let { "Letters" in it && "Garden" in it })
        assertEquals(10, s.rows.map { it.move.target }.distinct().size)
        // Suggesting touches nothing.
        assertEquals(files.map { it.name }.toSet() + "Letters", temp.root.list()!!.toSet())
    }

    @Test fun whatIsTurnedOffIsNotMoved() {
        val s = session { batch(8, "Garden") }
        run(s)
        s.choose(s.rows[0], false)
        assertEquals(9, s.chosenMoves.size)
        assertTrue(s.chosenMoves.none { it.source == files[0] })
        s.chooseAll(false); assertEquals(0, s.chosenMoves.size)
        s.chooseAll(true); assertEquals(10, s.chosenMoves.size)
    }

    @Test fun anEditedRowKeepsItsExtensionAndTheOthersFollow() {
        val s = session { batch(8, "-") }
        run(s)
        s.edit(s.rows[1], "My plan", "Letters")
        assertEquals("Letters/My plan.txt", s.rows[1].move.target.relativeTo(temp.root).path)
        // Back to what it was is nothing to do.
        s.edit(s.rows[2], "doc2", "")
        assertTrue(s.chosenMoves.none { it.source == files[2] })
    }

    @Test fun stoppingKeepsWhatIsThere() {
        val never = CompletableDeferred<String>()
        val second = CompletableDeferred<Unit>()
        val s = session { n -> if (n == 1) batch(8, "Garden") else { second.complete(Unit); never.await() } }
        s.start()
        runBlocking { withTimeout(10_000) { second.await(); s.stop(); s.finished() } }
        assertEquals(Step.REVIEW, s.step)
        assertEquals(8, s.rows.size)
    }

    @Test fun aFailureHalfwayKeepsWhatIsThereAndSaysWhy() {
        val s = session { n -> if (n == 1) batch(8, "Garden") else throw IOException("Tritomite stopped") }
        run(s)
        assertEquals(Step.REVIEW, s.step); assertEquals(8, s.rows.size); assertEquals("Tritomite stopped", s.trouble)
    }

    @Test fun aFailureAtOnceGoesBackToTheStart() {
        val s = session { throw IOException("Tritomite stopped") }
        run(s)
        assertEquals(Step.START, s.step); assertEquals("Tritomite stopped", s.trouble)
    }

    @Test fun veryManyFilesAreTakenInParts() {
        val many = List(Organizer.MOST_FILES + 5) { File(temp.root, "x$it.txt") }
        val s = OrganizerSession(many, temp.root, { "" }, CoroutineScope(Job()), Dispatchers.Default) { _, _, _ -> "" }
        assertEquals(Organizer.MOST_FILES, s.files.size); assertEquals(5, s.leftOut)
    }
}
