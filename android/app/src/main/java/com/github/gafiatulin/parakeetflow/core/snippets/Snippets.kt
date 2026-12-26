package com.github.gafiatulin.parakeetflow.core.snippets

import com.github.gafiatulin.parakeetflow.core.util.SpokenNumbers

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Saying [trigger] types [expansion], which can run over several lines. */
@Serializable
data class Snippet(val trigger: String, val expansion: String)

/** Why a snippet could not be saved. */
enum class SnippetError { EMPTY_TRIGGER, EMPTY_EXPANSION, TOO_LONG, DUPLICATE, NOT_FOUND }

sealed interface SnippetOutcome {
    data class Saved(val snippets: SnippetSet) : SnippetOutcome
    data class Rejected(val error: SnippetError) : SnippetOutcome
}

/**
 * The user's snippets, kept as snippets.json. It is its own file and never part of the glossary:
 * a glossary spelling fixes how a word is written, a snippet replaces it with something else.
 */
@Serializable
data class SnippetSet(
    val version: Int = VERSION,
    val snippets: List<Snippet> = emptyList()
) {
    companion object {
        const val VERSION = 1
        const val MAX_TRIGGER_CHARS = 60
        const val MAX_EXPANSION_CHARS = 4000

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        fun fromJson(text: String): SnippetSet = json.decodeFromString(serializer(), text)

        /** Case and the spaces between words do not tell two triggers apart. */
        internal fun key(trigger: String): String =
            trigger.trim().split(Regex("""\s+""")).joinToString(" ") { it.lowercase() }
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    /** Adds [snippet], or replaces the one called [original]. */
    fun save(original: String?, snippet: Snippet): SnippetOutcome {
        val trigger = snippet.trigger.trim().split(Regex("""\s+""")).joinToString(" ")
        val cleaned = snippet.copy(trigger = trigger, expansion = snippet.expansion.trim('\n'))
        when {
            trigger.isEmpty() -> return SnippetOutcome.Rejected(SnippetError.EMPTY_TRIGGER)
            cleaned.expansion.isBlank() -> return SnippetOutcome.Rejected(SnippetError.EMPTY_EXPANSION)
            trigger.length > MAX_TRIGGER_CHARS || cleaned.expansion.length > MAX_EXPANSION_CHARS ->
                return SnippetOutcome.Rejected(SnippetError.TOO_LONG)
        }
        val index = if (original == null) -1 else snippets.indexOfFirst { key(it.trigger) == key(original) }
        if (original != null && index < 0) return SnippetOutcome.Rejected(SnippetError.NOT_FOUND)
        val clash = snippets.indexOfFirst { key(it.trigger) == key(trigger) }
        if (clash >= 0 && clash != index) return SnippetOutcome.Rejected(SnippetError.DUPLICATE)
        val next = if (index < 0) snippets + cleaned else snippets.toMutableList().also { it[index] = cleaned }
        return SnippetOutcome.Saved(copy(snippets = next))
    }

    fun delete(trigger: String): SnippetSet = copy(snippets = snippets.filterNot { key(it.trigger) == key(trigger) })

    /**
     * Replaces each trigger with its expansion. A trigger counts as a whole word (or words) in any
     * case, so "sig" does not match inside "signal". One pass: an expansion is never searched again.
     */
    fun expand(text: String): String {
        // A blank trigger (a hand-edited file) would match between every two words.
        val usable = snippets.filter { key(it.trigger).isNotEmpty() }
        if (usable.isEmpty() || text.isEmpty()) return text
        val written = usable.associateBy { key(it.trigger) }
        // Spoken numbers are digits by the time snippets run, so "room twenty" is matched as "room 20".
        val byKey = written + usable.associateBy { key(SpokenNumbers.format(it.trigger)) }.filterKeys { it !in written }
        // Longest first, so "my work email" wins over "my work".
        val alternatives = byKey.keys
            .sortedByDescending { it.length }
            .joinToString("|") { k -> k.split(" ").joinToString("""\s+""") { Regex.escape(it) } }
        // Kotlin's IGNORE_CASE also folds non-ASCII letters, so "Čaj" matches "čaj".
        val pattern = Regex(
            """(?<![\p{L}\p{N}])(?:$alternatives)(?![\p{L}\p{N}])""",
            RegexOption.IGNORE_CASE
        )
        return pattern.replace(text) { match -> byKey[key(match.value)]?.expansion ?: match.value }
    }
}
