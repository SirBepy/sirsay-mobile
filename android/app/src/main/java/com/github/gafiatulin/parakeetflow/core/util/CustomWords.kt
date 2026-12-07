package com.github.gafiatulin.parakeetflow.core.util

/** [heard] may list several spellings separated by commas. */
data class WordRule(val heard: String, val write: String)

/** Words speech recognition gets wrong every time. See docs/cleanup-rules.md. */
object CustomWords {

    // Exact aliases, not fuzzy matching: "Circe" is too far from "SirSay" in spelling for that.
    val BUILT_IN = WordRule("Circe, Cersei", "SirSay")

    fun apply(text: String, rules: List<WordRule> = emptyList()): String {
        // The user's rules come last, so they win over the built-in one.
        val targets = (listOf(BUILT_IN) + rules)
            .flatMap { rule -> rule.heard.split(',').map { it.trim() to rule.write } }
            .filter { it.first.isNotEmpty() }
            .associate { it.first.lowercase() to it.second }
        // One pass, so one rule's output is never rewritten by another. Longest first,
        // so "sir say app" beats "sir say".
        val spellings = targets.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val pattern = Regex("""(?<![\p{L}\p{N}_])(?:$spellings)(?![\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)
        return pattern.replace(text) { targets[it.value.lowercase()] ?: it.value }
    }

    fun encode(rules: List<WordRule>): String =
        rules.joinToString("\n") { "${it.heard.oneLine()}\t${it.write.oneLine()}" }

    fun decode(stored: String): List<WordRule> = stored.lines().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size == 2) WordRule(parts[0], parts[1]) else null
    }

    private fun String.oneLine() = replace('\t', ' ').replace('\n', ' ')
}
