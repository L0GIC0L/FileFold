package io.github.l0gic0l.filefold.tasks

import io.github.l0gic0l.filefold.util.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskStateTest {

    private val mb = 1024L * 1024

    @Test
    fun `speed says nothing at first, then follows the last few seconds`() {
        val meter = RateMeter()
        assertEquals(0, meter.update(0, 0))
        assertEquals(0, meter.update(5 * mb, 500))
        // Ten seconds at 10 MB/s, then ten at 1 MB/s.
        var speed = 0L
        for (t in 1..10) speed = meter.update(t * 10 * mb, t * 1000L)
        assertEquals(10 * mb, speed)
        for (t in 1..10) speed = meter.update((100 + t) * mb, (10 + t) * 1000L)
        assertEquals(mb, speed)
    }

    @Test
    fun `stepping back after a reconnect starts the measurement afresh`() {
        val meter = RateMeter()
        meter.update(0, 0)
        assertTrue(meter.update(10 * mb, 2_000) > 0)
        assertEquals(0, meter.update(9 * mb, 2_500))
        assertEquals(mb, meter.update(11 * mb, 4_500))
    }

    @Test
    fun `progress is put in words`() {
        val state = TaskState(done = 50 * mb, total = 200 * mb, speed = 10 * mb)
        assertEquals("25%", state.percent)
        assertTrue(state.pace!!, state.pace!!.endsWith("/s · 15 s left"))
        assertNull(TaskState().percent)
        assertNull(TaskState().amount)
        assertNull(state.copy(speed = 0).pace)
        val sorting = TaskState(done = 3, total = 12, speed = 1, counts = true)
        assertEquals("3 of 12", sorting.amount)
        assertNull(sorting.pace)
        assertEquals("Uploading a.txt", TaskState(current = "a.txt").headline("Uploading"))
        assertEquals("Uploading", TaskState().headline("Uploading"))
        assertEquals(TaskState.WAITING, TaskState(current = TaskState.WAITING).headline("Uploading"))
    }

    @Test
    fun `durations are rounded to what is useful`() {
        assertEquals("a few seconds", Format.duration(2))
        assertEquals("45 s", Format.duration(45))
        assertEquals("3 min", Format.duration(170))
        assertEquals("2 h 10 min", Format.duration(2 * 3600 + 10 * 60 + 5))
    }
}
