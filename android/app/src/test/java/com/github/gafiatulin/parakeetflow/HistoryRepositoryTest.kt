package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import com.github.gafiatulin.parakeetflow.history.HistoryRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HistoryRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file get() = File(folder.root, "history.json")

    private fun record(id: Int) = TranscriptionRecord("$id", "a", "a", "a", "App", id.toLong(), 1000)

    private fun reread() = HistoryRepository(file).let { repo ->
        runBlocking { repo.load() }
        repo.records.value
    }

    @Test
    fun addBeforeAnyLoadKeepsEarlierRecords() = runBlocking {
        HistoryRepository(file).add(record(1))
        HistoryRepository(file).add(record(2))
        assertEquals(listOf("2", "1"), reread().map { it.id })
    }

    @Test
    fun concurrentLoadsAndAddsLoseNothing() {
        val repo = HistoryRepository(file)
        runBlocking {
            repeat(30) { i ->
                launch { repo.add(record(i)) }
                launch { repo.load() }
            }
        }
        assertEquals(30, reread().size)
    }

    @Test
    fun deletingOneKeepsTheOthers() = runBlocking {
        repeat(3) { HistoryRepository(file).add(record(it)) }
        HistoryRepository(file).delete("1")
        assertEquals(listOf("2", "0"), reread().map { it.id })
    }

    @Test
    fun editingKeepsTheFirstTextAsWhatTheModelWrote() = runBlocking {
        val repo = HistoryRepository(file)
        repo.add(record(1).copy(cleanedText = "Cersei is here"))
        val first = repo.edit("1", "SirSay is here")!!
        assertEquals("Cersei is here", first.editedFrom)
        // A second edit still points to the text before the first.
        assertEquals("Cersei is here", repo.edit("1", "SirSay is there")!!.editedFrom)
        val saved = reread().single()
        assertEquals("SirSay is there", saved.cleanedText)
        assertEquals("Cersei is here", saved.editedFrom)
        assertEquals(null, repo.edit("missing", "x"))
    }

    @Test
    fun corruptFileIsKeptAside() = runBlocking {
        file.writeText("[{\"id\":")
        HistoryRepository(file).add(record(1))
        assertEquals("[{\"id\":", File(file.path + ".bad").readText())
        assertEquals(1, reread().size)
    }
}
