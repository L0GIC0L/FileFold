package io.github.l0gic0l.filefold.core

import java.io.File

/** How many files came into a folder or changed there lately, and the name of the latest. */
data class WhatIsNew(val count: Int, val latest: String?) {
    companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L

        /** A folder with more than this is not counted to the end. */
        private const val MOST = 10_000

        /** Looks in [folder] and the folders right inside it, as the camera keeps its pictures in one. Hidden files don't count. */
        fun lookIn(folder: File, now: Long = System.currentTimeMillis()): WhatIsNew {
            var count = 0
            var latest: File? = null
            var latestTime = 0L
            folder.walkTopDown().onEnter { it == folder || !it.name.startsWith(".") }.maxDepth(2).take(MOST).forEach { file ->
                val time = file.lastModified()
                if (time <= now - DAY_MS || file.name.startsWith(".") || !file.isFile) return@forEach
                count++
                if (time > latestTime) {
                    latest = file
                    latestTime = time
                }
            }
            return WhatIsNew(count, latest?.name)
        }
    }
}
