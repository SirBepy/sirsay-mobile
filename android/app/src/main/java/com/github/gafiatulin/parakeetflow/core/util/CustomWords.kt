package com.github.gafiatulin.parakeetflow.core.util

import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryEntry
import com.github.gafiatulin.parakeetflow.core.glossary.heardOf

/** A rule of the old Words tab; [heard] may list several spellings separated by commas. */
data class WordRule(val heard: String, val write: String)

/** Words speech recognition gets wrong every time. See docs/cleanup-rules.md. */
object CustomWords {

    // Exact aliases, not fuzzy matching: "Circe" is too far from "SirSay" in spelling for that.
    val BUILT_IN = GlossaryEntry("SirSay", heardOf("Circe, Cersei"))

    /** The user's glossary first, so it wins over the built-in rule. */
    fun apply(text: String, glossary: Glossary = Glossary()): String = glossary.apply(text, listOf(BUILT_IN))

    /** The old Words tab kept its rules in one settings string, one rule a line. */
    fun decode(stored: String): List<WordRule> = stored.lines().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size == 2) WordRule(parts[0], parts[1]) else null
    }
}
