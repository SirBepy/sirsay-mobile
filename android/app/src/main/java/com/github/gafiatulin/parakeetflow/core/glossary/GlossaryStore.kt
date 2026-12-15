package com.github.gafiatulin.parakeetflow.core.glossary

import android.content.Context
import android.util.Log
import com.github.gafiatulin.parakeetflow.core.preferences.PreferencesDataStore
import com.github.gafiatulin.parakeetflow.core.util.CustomWords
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

/**
 * The one place the glossary is kept: glossary.json in the app's files, in the shape of
 * [Glossary.toJson], so a later sync step can copy the file as it is. The screens, the service
 * and the History edit all go through here.
 *
 * The first time there is no file, the words of the old Words tab (kept in settings) move in.
 */
@Singleton
class GlossaryStore internal constructor(
    private val file: File,
    private val readOldWords: suspend () -> String?,
    private val forgetOldWords: suspend () -> Unit
) {

    @Inject
    constructor(@ApplicationContext context: Context, preferences: PreferencesDataStore) : this(
        File(context.filesDir, FILE_NAME),
        { preferences.legacyCustomWords() },
        { preferences.clearLegacyCustomWords() }
    )

    companion object {
        private const val TAG = "GlossaryStore"
        private const val FILE_NAME = "glossary.json"
    }

    private val _glossary = MutableStateFlow(Glossary())
    val glossary: StateFlow<Glossary> = _glossary

    // The service and the screens both read and write the one file.
    private val mutex = Mutex()

    @Volatile
    private var loaded = false

    suspend fun load() {
        locked { read() }
    }

    /** The glossary as it is now, read from disk the first time. */
    suspend fun current(): Glossary {
        if (!loaded) load()
        return _glossary.value
    }

    suspend fun saveEntry(originalWrite: String?, entry: GlossaryEntry): EntryError? =
        update { glossary ->
            when (val outcome = glossary.saveEntry(originalWrite, entry)) {
                is SaveOutcome.Saved -> outcome.glossary to null
                is SaveOutcome.Rejected -> glossary to outcome.error
            }
        }

    suspend fun deleteEntry(write: String) {
        update { it.deleteEntry(write) to Unit }
    }

    suspend fun learnFromEdit(before: String, after: String): List<LearnedWord> =
        update { glossary -> glossary.learnFromEdit(before, after).let { it.glossary to it.learned } }

    suspend fun learnPairs(pairs: List<Pair<String, String>>): List<LearnedWord> =
        update { glossary -> glossary.learnPairs(pairs).let { it.glossary to it.learned } }

    suspend fun undoLearned(learned: List<LearnedWord>) {
        update { it.undoLearned(learned) to Unit }
    }

    private suspend fun <T> update(change: (Glossary) -> Pair<Glossary, T>): T = locked {
        read()
        val (next, result) = change(_glossary.value)
        if (next != _glossary.value) {
            _glossary.value = next
            // An unreadable file is left alone rather than replaced by this one change.
            if (loaded) save(next)
        }
        result
    }

    private suspend fun <T> locked(block: suspend () -> T): T =
        withContext(Dispatchers.IO) { mutex.withLock { block() } }

    private suspend fun read() {
        if (loaded) return
        try {
            if (file.exists()) {
                try {
                    _glossary.value = Glossary.fromJson(file.readText())
                } catch (e: SerializationException) {
                    keepUnreadable()
                } catch (e: IllegalArgumentException) {
                    keepUnreadable()
                }
            } else {
                moveOldWords()
            }
            loaded = true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to load the glossary", e)
        }
    }

    // Corrupt: keep it for recovery and start a new one.
    private fun keepUnreadable() {
        file.copyTo(File(file.path + ".bad"), overwrite = true)
        file.delete()
    }

    private suspend fun moveOldWords() {
        val old = readOldWords()?.takeIf { it.isNotBlank() } ?: return
        val imported = Glossary().importRules(CustomWords.decode(old).map { it.heard to it.write })
        _glossary.value = imported
        // The old words are forgotten only once the file holds them.
        if (save(imported)) forgetOldWords()
    }

    private fun save(glossary: Glossary): Boolean = try {
        // Written aside first, so a killed process cannot leave half a file.
        val temp = File(file.path + ".tmp")
        temp.writeText(glossary.toJson())
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        true
    } catch (e: IOException) {
        Log.e(TAG, "Failed to save the glossary", e)
        false
    }
}
