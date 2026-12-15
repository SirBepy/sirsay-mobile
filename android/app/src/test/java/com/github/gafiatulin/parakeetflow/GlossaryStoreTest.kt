package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.glossary.EntryError
import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryEntry
import com.github.gafiatulin.parakeetflow.core.glossary.GlossarySource
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GlossaryStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file get() = File(folder.root, "glossary.json")

    // The old Words tab's settings string, and whether it was cleared.
    private var oldWords: String? = null

    private fun store() = GlossaryStore(file, { oldWords }, { oldWords = null })

    private fun reread() = runBlocking { store().current() }

    @Test
    fun `an entry survives a restart`() = runBlocking {
        assertNull(store().saveEntry(null, GlossaryEntry("SirSay", listOf("Cersei"))))
        assertEquals(listOf("SirSay"), reread().entries.map { it.write })
    }

    @Test
    fun `the file holds the shared JSON shape`() = runBlocking {
        store().saveEntry(null, GlossaryEntry("SirSay", listOf("Cersei"), GlossarySource.LEARNED))
        val text = file.readText()
        assertTrue(text, text.contains("\"source\": \"learned\""))
        assertEquals(Glossary.fromJson(text), reread())
    }

    @Test
    fun `the old Words tab moves in once and is forgotten`() = runBlocking {
        oldWords = "Circle, circle he\tKercel\nky\tKai"
        val words = store().current()
        assertEquals(listOf("Kercel", "Kai"), words.entries.map { it.write })
        assertEquals(listOf("Circle", "circle he"), words.entries[0].heard)
        assertEquals(GlossarySource.MANUAL, words.entries[0].source)
        assertNull(oldWords)
        assertTrue(file.exists())
        // Deleting everything later must not bring the old words back.
        val again = store()
        again.deleteEntry("Kercel")
        again.deleteEntry("Kai")
        oldWords = "ky\tKai"
        assertTrue(reread().entries.isEmpty())
    }

    @Test
    fun `a failed refusal says why and changes nothing`() = runBlocking {
        val store = store()
        store.saveEntry(null, GlossaryEntry("SirSay"))
        assertEquals(EntryError.DUPLICATE, store.saveEntry(null, GlossaryEntry("sirsay")))
        assertEquals(1, reread().entries.size)
    }

    @Test
    fun `learning, undoing and the blocklist persist`() = runBlocking {
        val store = store()
        val learned = store.learnFromEdit("a Cersei b", "a SirSay b")
        assertEquals(1, learned.size)
        assertEquals(1, reread().entries.size)
        store.undoLearned(learned)
        val after = reread()
        assertTrue(after.entries.isEmpty())
        assertEquals(1, after.blocked.size)
        assertTrue(store().learnFromEdit("a Cersei b", "a SirSay b").isEmpty())
    }

    @Test
    fun `a corrupt file is kept aside and a new one started`() = runBlocking {
        file.writeText("not json")
        assertTrue(store().current().entries.isEmpty())
        assertTrue(File(file.path + ".bad").exists())
    }

    @Test
    fun `concurrent changes lose nothing`() {
        val store = store()
        runBlocking {
            repeat(30) { i ->
                launch { store.saveEntry(null, GlossaryEntry("Word$i")) }
                launch { store.load() }
            }
        }
        assertEquals(30, reread().entries.size)
    }
}
