package io.github.l0gic0l.filefold.tasks

import io.github.l0gic0l.filefold.remote.ReconnectingFs
import io.github.l0gic0l.filefold.util.Format

/** How far a running task has got, for the progress dialog, the strip above the files and the notification. */
data class TaskState(
    val done: Long = 0,
    val total: Long = 0,
    /** The file being worked on. */
    val current: String = "",
    /** Bytes a second, or 0 when not known. */
    val speed: Long = 0,
    /** True when [done] and [total] count files rather than bytes. */
    val counts: Boolean = false,
    val cancelling: Boolean = false,
) {
    /** One line for a task called [title]: "Uploading film.mkv", or what is holding it up. */
    fun headline(title: String): String = when {
        cancelling -> "Cancelling…"
        current == WAITING || current == ReconnectingFs.RECONNECTING -> current
        else -> "$title $current".trim()
    }

    /** From 0 to 1, or null while the total is not known. */
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null

    val percent: String? get() = fraction?.let { "${(it * 100).toInt()}%" }

    /** "1.2 GB of 3.0 GB" or "3 of 12". */
    val amount: String?
        get() = when {
            total <= 0 -> null
            counts -> "$done of $total"
            else -> "${Format.size(done.coerceIn(0, total))} of ${Format.size(total)}"
        }

    /** "12 MB/s · 3 min left", or null while it is too early to say. */
    val pace: String?
        get() = if (counts || speed <= 0) null else listOfNotNull(
            "${Format.size(speed)}/s",
            if (total > done) "${Format.duration((total - done) / speed)} left" else null,
        ).joinToString(" · ")

    companion object {
        /** Shown in place of the file name while other tasks have to finish first. */
        const val WAITING = "Waiting for other tasks to finish"
    }
}

/** Works out the speed of a transfer over the last few seconds, so it follows changes without jumping about. */
class RateMeter(private val windowMs: Long = 5_000) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    /** Records that [done] bytes were done at [nowMs]; returns bytes a second, or 0 while it is too early to say. */
    fun update(done: Long, nowMs: Long): Long {
        // A resumed upload may step back a little; what was measured before that no longer applies.
        if (samples.isNotEmpty() && done < samples.last().second) samples.clear()
        if (samples.isEmpty() || nowMs - samples.last().first >= 200) samples.addLast(nowMs to done)
        while (samples.size > 2 && nowMs - samples[1].first >= windowMs) samples.removeFirst()
        val (firstMs, firstDone) = samples.first()
        val elapsed = nowMs - firstMs
        return if (elapsed < 1_000) 0 else (done - firstDone) * 1000 / elapsed
    }

    /** Forgets the past, so time spent without a connection does not count as slowness. */
    fun reset() = samples.clear()
}
