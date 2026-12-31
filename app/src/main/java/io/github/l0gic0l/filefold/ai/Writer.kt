package io.github.l0gic0l.filefold.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.l0gic0l.tritomite.client.Jobs
import com.l0gic0l.tritomite.client.Tritomite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** What there is to write with: [installed] is whether Tritomite is on the phone, [ready] whether it has a model too. */
data class WriterState(val installed: Boolean, val ready: Boolean)

/** A language model that answers in text. Nothing in FileFold needs it but the organizer. */
interface Writer {
    /** Kept up to date as long as somebody looks. */
    val state: Flow<WriterState>

    /** Answers [prompt] in at most [most] tokens. Throws an [java.io.IOException] with a message for people. */
    suspend fun write(system: String, prompt: String, most: Int): String

    /** Opens Tritomite with the model on offer, or the page to get Tritomite from. */
    fun opening(): Intent
}

/** The model in Tritomite, an app of its own that all of the family share. It runs on the phone. */
class TritomiteWriter(context: Context) : Writer {
    private val line = Tritomite(context.applicationContext)

    override val state: Flow<WriterState> get() = line.watch().map { WriterState(it.here, it.writes) }

    override suspend fun write(system: String, prompt: String, most: Int): String {
        val ask = Bundle().apply {
            putString(Jobs.SYSTEM, system)
            putString(Jobs.PROMPT, prompt)
            putStringArray(Jobs.HISTORY, emptyArray())
            putDouble(Jobs.TEMPERATURE, 0.1)
            putInt(Jobs.MOST, most)
        }
        return line.work(Jobs.WRITE, ask).getString(Jobs.TEXT).orEmpty().replace(Regex("(?s)<think>.*?</think>"), "")
    }

    override fun opening(): Intent = line.opening(Jobs.PART_TEXT) ?: line.getting()
}
