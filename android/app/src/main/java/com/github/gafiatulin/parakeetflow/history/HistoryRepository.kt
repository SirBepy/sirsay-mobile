package com.github.gafiatulin.parakeetflow.history

import android.content.Context
import android.util.Log
import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HistoryRepository internal constructor(private val file: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, FILE_NAME))

    companion object {
        private const val TAG = "HistoryRepository"
        private const val FILE_NAME = "history.json"
        private const val MAX_RECORDS = 500  // enough for the "today" totals
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val _records = MutableStateFlow<List<TranscriptionRecord>>(emptyList())
    val records: StateFlow<List<TranscriptionRecord>> = _records

    // The screen and the service both read and write the one file.
    private val mutex = Mutex()
    private var loaded = false

    suspend fun load() = locked { read() }

    suspend fun add(record: TranscriptionRecord) = locked {
        // The service can dictate before any screen has read the file.
        if (!loaded) read()
        val updated = (listOf(record) + _records.value).take(MAX_RECORDS)
        _records.value = updated
        // An unreadable file is left alone rather than replaced by one record.
        if (loaded) save(updated)
    }

    suspend fun delete(id: String) = locked {
        if (!loaded) read()
        val updated = _records.value.filterNot { it.id == id }
        _records.value = updated
        if (loaded) save(updated)
    }

    /** Replaces the entry's text with [text] (the user's correction), keeping what it first said. */
    suspend fun edit(id: String, text: String): TranscriptionRecord? {
        var edited: TranscriptionRecord? = null
        locked {
            if (!loaded) read()
            val old = _records.value.firstOrNull { it.id == id } ?: return@locked
            val record = old.copy(cleanedText = text, editedFrom = old.editedFrom ?: old.cleanedText)
            val updated = _records.value.map { if (it.id == id) record else it }
            _records.value = updated
            if (loaded) save(updated)
            edited = record
        }
        return edited
    }

    suspend fun clear() = locked {
        _records.value = emptyList()
        file.delete()
        loaded = true
    }

    private suspend fun locked(block: () -> Unit) =
        withContext(Dispatchers.IO) { mutex.withLock { block() } }

    private fun read() {
        try {
            val data = if (file.exists()) file.readText() else null
            if (data != null) {
                try {
                    _records.value = json.decodeFromString<List<TranscriptionRecord>>(data)
                } catch (e: IllegalArgumentException) {
                    // Corrupt: keep it for recovery and start a new one.
                    file.copyTo(File(file.path + ".bad"), overwrite = true)
                    file.delete()
                }
            }
            loaded = true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to load history", e)
        }
    }

    private fun save(records: List<TranscriptionRecord>) {
        try {
            // Written aside first, so a killed process cannot leave half a file.
            val temp = File(file.path + ".tmp")
            temp.writeText(json.encodeToString(records))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            Log.e(TAG, "Failed to save history", e)
        }
    }
}
