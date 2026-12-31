package io.github.l0gic0l.filefold.core

/** What one folder has that another does not, by path. */
data class Comparison(val missing: Set<String>, val newer: Set<String>) {
    val all get() = missing + newer
}

object Compare {
    /** Memory cards store times in steps of two seconds, so copies there are off by a little. */
    private const val SLACK = 2_000L

    /**
     * Which of the items [here] are not [there], and which files are newer here. Names are what counts, whatever their
     * capitals, as on Android's own storage. A folder that both have is not looked into. Servers can be off with their
     * times, so with [sameClock] false a file only counts as newer if its size is another one too.
     */
    fun folders(here: List<FileItem>, there: List<FileItem>, sameClock: Boolean = true): Comparison {
        val others = there.associateBy { it.name.lowercase() }
        val missing = here.filter { it.name.lowercase() !in others }
        val newer = here.filter { item ->
            val other = others[item.name.lowercase()]
            other != null && !item.isDirectory && !other.isDirectory && other.modified > 0 && item.modified > other.modified + SLACK && (sameClock || item.size != other.size)
        }
        return Comparison(missing.mapTo(HashSet()) { it.path }, newer.mapTo(HashSet()) { it.path })
    }

    /** "3 items are only here and 1 file is newer here", or null when there is nothing to say. */
    fun words(c: Comparison): String? = listOfNotNull(
        c.missing.size.takeIf { it > 0 }?.let { if (it == 1) "1 item is only here" else "$it items are only here" },
        c.newer.size.takeIf { it > 0 }?.let { if (it == 1) "1 file is newer here" else "$it files are newer here" },
    ).joinToString(" and ").ifEmpty { null }
}
