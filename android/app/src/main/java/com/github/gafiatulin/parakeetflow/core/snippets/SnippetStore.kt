package com.github.gafiatulin.parakeetflow.core.snippets

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

/** The one place snippets are kept: snippets.json in the app's files. Empty until the user adds some. */
@Singleton
class SnippetStore internal constructor(private val file: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, FILE_NAME))

    companion object {
        private const val TAG = "SnippetStore"
        private const val FILE_NAME = "snippets.json"
    }

    private val _snippets = MutableStateFlow(SnippetSet())
    val snippets: StateFlow<SnippetSet> = _snippets

    // The service and the screen both read and write the one file.
    private val mutex = Mutex()

    @Volatile
    private var loaded = false

    suspend fun load() {
        locked { read() }
    }

    /** The snippets as they are now, read from disk the first time. */
    suspend fun current(): SnippetSet {
        if (!loaded) load()
        return _snippets.value
    }

    suspend fun save(original: String?, snippet: Snippet): SnippetError? = update { set ->
        when (val outcome = set.save(original, snippet)) {
            is SnippetOutcome.Saved -> outcome.snippets to null
            is SnippetOutcome.Rejected -> set to outcome.error
        }
    }

    suspend fun delete(trigger: String) {
        update { it.delete(trigger) to Unit }
    }

    private suspend fun <T> update(change: (SnippetSet) -> Pair<SnippetSet, T>): T = locked {
        read()
        val (next, result) = change(_snippets.value)
        if (next != _snippets.value) {
            _snippets.value = next
            // An unreadable file is left alone rather than replaced by this one change.
            if (loaded) write(next)
        }
        result
    }

    private suspend fun <T> locked(block: suspend () -> T): T =
        withContext(Dispatchers.IO) { mutex.withLock { block() } }

    private fun read() {
        if (loaded) return
        try {
            if (file.exists()) {
                try {
                    _snippets.value = SnippetSet.fromJson(file.readText())
                } catch (e: SerializationException) {
                    keepUnreadable()
                } catch (e: IllegalArgumentException) {
                    keepUnreadable()
                }
            }
            loaded = true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to load the snippets", e)
        }
    }

    // Corrupt: keep it for recovery and start a new one.
    private fun keepUnreadable() {
        file.copyTo(File(file.path + ".bad"), overwrite = true)
        file.delete()
    }

    private fun write(set: SnippetSet): Boolean = try {
        // Written aside first, so a killed process cannot leave half a file.
        val temp = File(file.path + ".tmp")
        temp.writeText(set.toJson())
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        true
    } catch (e: IOException) {
        Log.e(TAG, "Failed to save the snippets", e)
        false
    }
}
