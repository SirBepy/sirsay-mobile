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
    fun corruptFileIsKeptAside() = runBlocking {
        file.writeText("[{\"id\":")
        HistoryRepository(file).add(record(1))
        assertEquals("[{\"id\":", File(file.path + ".bad").readText())
        assertEquals(1, reread().size)
    }
}
