package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.glossary.BlockedLearning
import com.github.gafiatulin.parakeetflow.core.glossary.EntryError
import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryEntry
import com.github.gafiatulin.parakeetflow.core.glossary.GlossarySource
import com.github.gafiatulin.parakeetflow.core.glossary.LearnedWord
import com.github.gafiatulin.parakeetflow.core.glossary.SaveOutcome
import com.github.gafiatulin.parakeetflow.core.glossary.learnedMessage
import com.github.gafiatulin.parakeetflow.core.glossary.namesLine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The glossary rules of docs/cleanup-rules.md, written to give the same results as SirSay Desktop. */
class GlossaryTest {

    private fun entry(write: String, heard: List<String>, source: GlossarySource = GlossarySource.MANUAL) =
        GlossaryEntry(write, heard, source)

    private fun glossary(vararg entries: GlossaryEntry) = Glossary(entries = entries.toList())

    private fun Glossary.learn(before: String, after: String) = learnFromEdit(before, after).glossary

    private fun Glossary.learned(before: String, after: String) = learnFromEdit(before, after).learned

    // ---- migration ----

    @Test
    fun `old word rules become manual entries and importing twice adds nothing`() {
        val rules = listOf("Circle, circle he" to "Kercel", "ky" to "Kai", "kai ky" to "kai")
        val once = Glossary().importRules(rules)
        assertEquals(
            listOf(
                entry("Kercel", listOf("Circle", "circle he")),
                entry("Kai", listOf("ky", "kai ky"))
            ),
            once.entries
        )
        assertEquals(once, once.importRules(rules))
    }

    // ---- replace ----

    @Test
    fun `heard spellings are replaced whatever the case`() {
        val g = glossary(entry("SirSay", listOf("Cersei", "sir say")))
        assertEquals("open SirSay now", g.apply("open cersei now"))
        assertEquals("SirSay works", g.apply("Sir  Say works"))
    }

    @Test
    fun `only whole words are replaced`() {
        assertEquals("sky and Kai and kyle", glossary(entry("Kai", listOf("ky"))).apply("sky and ky and kyle"))
    }

    @Test
    fun `a plural or possessive ending is kept`() {
        val g = glossary(entry("SirSay", listOf("Cersei")))
        assertEquals("two SirSays", g.apply("two Cerseis"))
        assertEquals("SirSay's app", g.apply("Cersei's app"))
        assertEquals("SirSay’s app", g.apply("Cersei’s app"))
    }

    @Test
    fun `a contraction is not cut`() {
        assertEquals("don't stop, Don", glossary(entry("Don", listOf("don"))).apply("don't stop, don"))
    }

    @Test
    fun `the longer spelling wins and replaced text is never scanned again`() {
        val g = glossary(
            entry("Foo", listOf("bar")),
            entry("Bar Baz", listOf("bar baz")),
            entry("Qux", listOf("Foo"))
        )
        assertEquals("Bar Baz", g.apply("bar baz"))
        assertEquals("Foo", g.apply("bar"))
    }

    @Test
    fun `applying twice gives the same text`() {
        val g = glossary(entry("Handy Pro", listOf("handy")))
        val once = g.apply("I use handy, and Handy Pro too")
        assertEquals("I use Handy Pro, and Handy Pro too", once)
        assertEquals(once, g.apply(once))
    }

    @Test
    fun `a shorter spelling still replaces a longer heard one`() {
        val g = glossary(entry("Cersei", listOf("cersei lannister")))
        assertEquals("Cersei spoke", g.apply("Cersei Lannister spoke"))
        assertEquals("Cersei spoke", g.apply(g.apply("cersei lannister spoke")))
    }

    @Test
    fun `an already written spelling in another case is not doubled`() {
        val g = glossary(entry("Handy Pro", listOf("handy")))
        assertEquals("Handy Pro", g.apply("handy Pro"))
        assertEquals("Handy Pro", g.apply("HANDY PRO"))
    }

    @Test
    fun `an entry without heard spellings changes nothing`() {
        assertEquals("handy", glossary(entry("Handy", emptyList())).apply("handy"))
    }

    @Test
    fun `text in other scripts is kept`() {
        assertEquals("Привет, Zoë! 你好", glossary(entry("Zoë", listOf("zoe"))).apply("Привет, zoe! 你好"))
    }

    @Test
    fun `the built in rules come after the user's`() {
        val builtIn = listOf(entry("SirSay", listOf("Circe")))
        val g = glossary(entry("Circe", listOf("circe")))
        assertEquals("Circe wrote it", g.apply("circe wrote it", builtIn))
        assertEquals("SirSay wrote it", Glossary().apply("circe wrote it", builtIn))
    }

    // ---- learning ----

    @Test
    fun `a misspelled name is learned from an edit`() {
        val learning = Glossary().learnFromEdit("I told Cersei about the plan", "I told SirSay about the plan")
        assertEquals(listOf(LearnedWord(write = "SirSay", heard = "Cersei")), learning.learned)
        assertEquals(listOf(entry("SirSay", listOf("Cersei"), GlossarySource.LEARNED)), learning.glossary.entries)
    }

    @Test
    fun `a multi word name is learned both ways`() {
        val g = Glossary()
            .learn("we shipped side say today", "we shipped SirSay today")
            .learn("we shipped Sirsay today", "we shipped Sir Say Desktop today")
        assertTrue(g.entries.any { it.write == "SirSay" && it.heard == listOf("side say") })
        assertTrue(g.entries.any { it.write == "Sir Say Desktop" && it.heard == listOf("Sirsay") })
    }

    @Test
    fun `each changed span of one edit is learned`() {
        val learned = Glossary().learned("Cersei talks to hand he often", "SirSay talks to Handy often")
        assertEquals(2, learned.size)
    }

    @Test
    fun `a plural edit learns the singular spelling`() {
        val g = Glossary().learn("two Cerseis here", "two SirSays here")
        assertEquals(listOf(entry("SirSay", listOf("Cersei"), GlossarySource.LEARNED)), g.entries)
        assertEquals("SirSays", g.apply("Cerseis"))
    }

    @Test
    fun `a shared possessive is not learned with its apostrophe`() {
        val learning = Glossary().learnFromEdit("Cersei's roadmap", "SirSay's roadmap")
        assertEquals(listOf(LearnedWord("SirSay", "Cersei")), learning.learned)
        assertEquals("SirSay's idea", learning.glossary.apply("Cersei's idea"))
    }

    @Test
    fun `a second spelling joins the existing entry`() {
        val g = Glossary().learn("a Cersei b", "a SirSay b").learn("a Sersay b", "a SirSay b")
        assertEquals(1, g.entries.size)
        assertEquals(listOf("Cersei", "Sersay"), g.entries[0].heard)
    }

    @Test
    fun `a manual entry gains heard spellings but stays manual`() {
        val g = glossary(entry("SirSay", emptyList())).learn("a Cersei b", "a SirSay b")
        assertEquals(GlossarySource.MANUAL, g.entries[0].source)
        assertEquals(listOf("Cersei"), g.entries[0].heard)
    }

    @Test
    fun `junk edits learn nothing`() {
        val g = Glossary()
        // case only
        assertTrue(g.learned("i use iphone daily", "i use iPhone daily").isEmpty())
        // punctuation only
        assertTrue(g.learned("hello world", "hello, world.").isEmpty())
        // digits and punctuation, no letters
        assertTrue(g.learned("it costs 5", "it costs 6").isEmpty())
        // a changed common word
        assertTrue(g.learned("over their house", "over there house").isEmpty())
        // a rewritten sentence: spans longer than three words
        assertTrue(
            g.learned("we should meet on monday morning early", "let us talk tomorrow afternoon instead").isEmpty()
        )
        // only insertions and deletions
        assertTrue(g.learned("a b c", "a b c d e").isEmpty())
        assertTrue(g.learned("a b c d", "a b").isEmpty())
    }

    @Test
    fun `a common word phrase is learned only when the new spelling is a name`() {
        assertTrue(Glossary().learned("quite a lot of it", "quite alot of it").isEmpty())
        assertFalse(Glossary().learned("we use sir say a lot", "we use SirSay a lot").isEmpty())
    }

    @Test
    fun `a huge edit is not diffed`() {
        val before = (0 until 1000).joinToString(" ") { "w${it}x" }
        val after = (0 until 1000).joinToString(" ") { "z${it}y" }
        assertTrue(Glossary().learned(before, after).isEmpty())
    }

    @Test
    fun `a spelling that has a rule is not learned twice`() {
        val g = glossary(entry("SirSay", listOf("Cersei")))
        assertTrue(g.learned("a Cersei b", "a Sirsay2 b").isEmpty())
    }

    @Test
    fun `a spoken correction is learned the same way`() {
        val learning = Glossary().learnPairs(listOf("Tao" to "Theo", "the" to "a", "x" to "x"))
        assertEquals(listOf(LearnedWord("Theo", "Tao")), learning.learned)
    }

    // ---- blocklist and undo ----

    @Test
    fun `deleting a learned entry blocks it from being learned again`() {
        val g = Glossary().learn("a Cersei b", "a SirSay b").deleteEntry("sirsay")
        assertTrue(g.entries.isEmpty())
        assertTrue(g.learned("a Cersei b", "a SirSay b").isEmpty())
        // another correction of the same word is still learned
        assertFalse(g.learned("a Cersei b", "a SirSays b").isEmpty())
    }

    @Test
    fun `deleting a manual entry blocks nothing`() {
        val g = glossary(entry("SirSay", listOf("Cersei"))).deleteEntry("SirSay")
        assertTrue(g.blocked.isEmpty())
        assertFalse(g.learned("a Cersei b", "a SirSay b").isEmpty())
    }

    @Test
    fun `removing one heard spelling of a learned entry blocks that spelling`() {
        val g = Glossary().learn("a Cersei b", "a SirSay b").learn("a Sersay b", "a SirSay b")
        val edited = g.entries[0].copy(heard = g.entries[0].heard.filter { it != "Cersei" })
        val saved = (g.saveEntry("SirSay", edited) as SaveOutcome.Saved).glossary
        assertEquals(listOf(BlockedLearning("Cersei", "SirSay")), saved.blocked)
    }

    @Test
    fun `undo removes what the edit added and blocks it`() {
        val g = glossary(entry("Handy", listOf("hand he")))
        val learning = g.learnFromEdit("a Cersei b hand", "a SirSay b Handy")
        val sirsay = learning.learned.filter { it.write == "SirSay" }
        assertEquals(1, sirsay.size)
        val undone = learning.glossary.undoLearned(sirsay)
        assertTrue(undone.entries.none { it.write == "SirSay" })
        assertTrue(undone.learned("a Cersei b", "a SirSay b").isEmpty())
    }

    @Test
    fun `undo keeps a manual entry and its older spellings`() {
        val g = glossary(entry("SirSay", listOf("Sersay")))
        val learning = g.learnFromEdit("a Cersei b", "a SirSay b")
        assertEquals(g.entries, learning.glossary.undoLearned(learning.learned).entries)
    }

    // ---- entries ----

    @Test
    fun `entries are added, edited and refused when they clash`() {
        val first = Glossary().saveEntry(
            null,
            entry("SirSay", listOf("Cersei", "cersei", "SirSay"))
        ) as SaveOutcome.Saved
        assertEquals(listOf("Cersei"), first.glossary.entries[0].heard)
        val g = first.glossary
        assertEquals(SaveOutcome.Rejected(EntryError.DUPLICATE), g.saveEntry(null, entry("sirsay", emptyList())))
        assertEquals(SaveOutcome.Rejected(EntryError.EMPTY), g.saveEntry(null, entry("  ", emptyList())))
        assertEquals(SaveOutcome.Rejected(EntryError.NOT_FOUND), g.saveEntry("Nope", entry("X", emptyList())))
        assertEquals(
            SaveOutcome.Rejected(EntryError.TOO_LONG),
            g.saveEntry(null, entry("x".repeat(81), emptyList()))
        )
        val edited = g.saveEntry("SirSay", entry("SirSay", listOf("Sersay"))) as SaveOutcome.Saved
        assertEquals(listOf("Sersay"), edited.glossary.entries[0].heard)
    }

    // ---- names line ----

    @Test
    fun `the names line lists fifteen names, corrected ones first`() {
        val plain = (0 until 20).map { entry("Plain$it", emptyList()) }
        val g = Glossary(entries = plain + entry("SirSay", listOf("Cersei"), GlossarySource.LEARNED))
        val names = g.names()
        assertEquals(Glossary.NAMES_LINE_MAX, names.size)
        assertEquals("SirSay", names[0])
        val line = namesLine(names)!!
        assertTrue(line, line.contains("SirSay, Plain19"))
        assertFalse(line, line.contains("Plain0,"))
    }

    @Test
    fun `there is no names line without names`() {
        assertEquals(null, namesLine(Glossary().names()))
    }

    @Test
    fun `learned words are told in a short message`() {
        assertEquals(null, learnedMessage(emptyList()))
        assertEquals("Learned: Cersei → SirSay", learnedMessage(listOf(LearnedWord("SirSay", "Cersei"))))
        assertEquals("Learned 2 words", learnedMessage(listOf(LearnedWord("A", "a"), LearnedWord("B", "b"))))
    }

    // ---- stable JSON shape ----

    @Test
    fun `the JSON shape is stable and shared with the desktop app`() {
        val g = Glossary(
            entries = listOf(entry("SirSay", listOf("Cersei"), GlossarySource.LEARNED)),
            blocked = listOf(BlockedLearning("foo", "Bar"))
        )
        val expected: JsonObject = buildJsonObject {
            put("version", 1)
            putJsonArray("entries") {
                add(
                    buildJsonObject {
                        put("write", "SirSay")
                        put("heard", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("Cersei")) })
                        put("source", "learned")
                    }
                )
            }
            putJsonArray("blocked") {
                add(buildJsonObject {
                    put("heard", "foo")
                    put("write", "Bar")
                })
            }
        }
        assertEquals(expected, Json.parseToJsonElement(g.toJson()))
        assertEquals(g, Glossary.fromJson(g.toJson()))
        // A file with only entries (an older or hand-made one) still reads.
        val bare = Glossary.fromJson("""{"entries":[{"write":"X"}]}""")
        assertEquals(GlossarySource.MANUAL, bare.entries[0].source)
        assertEquals(1, bare.version)
        // A file the desktop app wrote reads, including a key this app does not know.
        val desktop = Glossary.fromJson(
            """{"version":1,"entries":[{"write":"Handy","heard":["hand he"],"source":"manual","extra":1}],"blocked":[]}"""
        )
        assertEquals(listOf("hand he"), desktop.entries[0].heard)
    }
}
