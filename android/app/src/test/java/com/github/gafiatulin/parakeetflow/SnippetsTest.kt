package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.snippets.Snippet
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetError
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetOutcome
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetSet
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SnippetsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file get() = File(folder.root, "snippets.json")

    private fun set(vararg pairs: Pair<String, String>) =
        SnippetSet(snippets = pairs.map { Snippet(it.first, it.second) })

    @Test
    fun `none are set by default`() {
        assertTrue(SnippetSet().snippets.isEmpty())
        assertEquals("anything at all", SnippetSet().expand("anything at all"))
    }

    @Test
    fun `a trigger expands as whole words in any case`() {
        val snippets = set("my email" to "joe@example.com")
        assertEquals("Write to joe@example.com.", snippets.expand("Write to My Email."))
        assertEquals("joe@example.com", snippets.expand("my   email"))
    }

    @Test
    fun `a trigger inside a longer word does not expand`() {
        val snippets = set("sig" to "Best regards")
        assertEquals("the signal is weak", snippets.expand("the signal is weak"))
        assertEquals("a design sigs", snippets.expand("a design sigs"))
        assertEquals("Best regards", snippets.expand("sig"))
    }

    @Test
    fun `accented letters match in any case`() {
        assertEquals("Hot tea", set("čaj" to "Hot tea").expand("ČAJ"))
    }

    @Test
    fun `a blank trigger from a hand-edited file never expands`() {
        assertEquals("two words", SnippetSet(snippets = listOf(Snippet("", "X"), Snippet("  ", "Y"))).expand("two words"))
    }

    @Test
    fun `a multi-line expansion is kept as it is`() {
        val snippets = set("address" to "1 Main Street\nTown\nCountry")
        assertEquals("Ship to 1 Main Street\nTown\nCountry please", snippets.expand("Ship to address please"))
    }

    @Test
    fun `the longest trigger wins and an expansion is not expanded again`() {
        val snippets = set("work" to "WORK", "my work email" to "me@work.example", "loop" to "loop loop")
        assertEquals("me@work.example", snippets.expand("my work email"))
        assertEquals("WORK", snippets.expand("work"))
        assertEquals("loop loop", snippets.expand("loop"))
    }

    @Test
    fun `characters that mean something in a pattern are plain text`() {
        val snippets = set("a.b (c)" to "hit")
        assertEquals("hit", snippets.expand("A.B (C)"))
        assertEquals("axb (c)", snippets.expand("axb (c)"))
    }

    @Test
    fun `a trigger with a number word matches it written as digits`() {
        val snippets = set("room twenty" to "Room 20, second floor", "sig" to "Joe")
        assertEquals("Meet in Room 20, second floor.", snippets.expand("Meet in room 20."))
        assertEquals("Meet in Room 20, second floor.", snippets.expand("Meet in room twenty."))
    }

    @Test
    fun `a dollar sign in an expansion is typed as it is`() {
        assertEquals("costs \$5 and \\1", set("price" to "costs \$5 and \\1").expand("price"))
    }

    @Test
    fun `saving checks the entry`() {
        val base = set("hello" to "Hi there")
        assertEquals(SnippetError.EMPTY_TRIGGER, (base.save(null, Snippet("  ", "x")) as SnippetOutcome.Rejected).error)
        assertEquals(SnippetError.EMPTY_EXPANSION, (base.save(null, Snippet("a", " \n")) as SnippetOutcome.Rejected).error)
        assertEquals(SnippetError.DUPLICATE, (base.save(null, Snippet("HELLO", "x")) as SnippetOutcome.Rejected).error)
        assertEquals(SnippetError.NOT_FOUND, (base.save("nope", Snippet("a", "x")) as SnippetOutcome.Rejected).error)
        val renamed = (base.save("hello", Snippet("hello", "Hi")) as SnippetOutcome.Saved).snippets
        assertEquals("Hi", renamed.snippets.single().expansion)
    }

    @Test
    fun `they live in their own snippets file and survive a restart`() = runBlocking {
        val store = SnippetStore(file)
        assertNull(store.save(null, Snippet("my email", "joe@example.com")))
        assertTrue(file.exists())
        assertEquals("snippets.json", file.name)
        assertEquals(listOf("my email"), SnippetStore(file).current().snippets.map { it.trigger })
        store.delete("My Email")
        assertFalse(SnippetStore(file).current().snippets.isNotEmpty())
    }

    @Test
    fun `an unreadable file is kept aside and not overwritten blindly`() = runBlocking {
        file.writeText("{ not json")
        assertTrue(SnippetStore(file).current().snippets.isEmpty())
        assertTrue(File(file.path + ".bad").exists())
    }
}
