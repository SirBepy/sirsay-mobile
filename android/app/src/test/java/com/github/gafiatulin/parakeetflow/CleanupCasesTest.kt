package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.util.CustomWords
import com.github.gafiatulin.parakeetflow.core.util.DashFilter
import com.github.gafiatulin.parakeetflow.core.util.FillerWordFilter
import com.github.gafiatulin.parakeetflow.core.util.WordRule
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
import com.github.gafiatulin.parakeetflow.llm.SpelledCorrection
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Runs docs/cleanup-cases.json, shared with SirSay Desktop. Rules: docs/cleanup-rules.md. */
class CleanupCasesTest {

    private val promptBuilder = PromptBuilder()

    // Gradle runs unit tests from the module folder, android/app.
    private val cases = Json.parseToJsonElement(File("../../docs/cleanup-cases.json").readText())
        .jsonObject.getValue("cases").jsonArray.map { it.jsonObject }

    private fun casesFor(check: String) =
        cases.filter { it.string("check") == check }.also { assertTrue(check, it.isNotEmpty()) }

    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.words() = this["words"]?.jsonArray.orEmpty().map { pair ->
        val (heard, write) = pair.jsonArray.map { it.jsonPrimitive.content }
        WordRule(heard, write)
    }

    @Test
    fun `user words survive being stored`() {
        val rules = listOf(WordRule("a, b", "C++"), WordRule("d", "E"))
        assertEquals(rules, CustomWords.decode(CustomWords.encode(rules)))
        assertEquals(emptyList<WordRule>(), CustomWords.decode(""))
    }

    // Mirrors the order in DictationOrchestrator.
    private fun skips(input: String): Boolean {
        val raw = CustomWords.apply(input)
        return FillerWordFilter.filter(raw) == raw && promptBuilder.canSkipCleanup(raw)
    }

    @Test
    fun `every case has a known check`() {
        assertTrue(cases.all { it.string("check") in setOf("text", "skip", "model", "final", "spelled") })
    }

    @Test
    fun `text cases`() = casesFor("text").forEach {
        assertEquals(
            it.string("id"),
            it.string("expected"),
            FillerWordFilter.filter(CustomWords.apply(it.string("input"), it.words()))
        )
    }

    @Test
    fun `spelled correction cases`() = casesFor("spelled").forEach {
        assertEquals(it.string("id"), it.string("expected"), SpelledCorrection.apply(it.string("input")))
    }

    @Test
    fun `final cases`() = casesFor("final").forEach {
        assertEquals(it.string("id"), it.string("expected"), DashFilter.filter(it.string("input")))
    }

    @Test
    fun `skip cases`() = casesFor("skip").forEach {
        assertEquals(it.string("id"), it.getValue("expected").jsonPrimitive.boolean, skips(it.string("input")))
    }

    // The model's wording cannot be unit tested; that it is asked, and its target accepted, can.
    @Test
    fun `model cases reach the model and their target is accepted`() = casesFor("model").forEach {
        val input = it.string("input")
        assertFalse(it.string("id"), skips(input))
        assertFalse(it.string("id"), promptBuilder.looksLikeAnswer(input, it.string("expected")))
    }
}
