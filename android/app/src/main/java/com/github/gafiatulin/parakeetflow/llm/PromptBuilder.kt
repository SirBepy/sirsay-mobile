package com.github.gafiatulin.parakeetflow.llm

import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.namesLine
import com.github.gafiatulin.parakeetflow.core.model.AppContext
import com.github.gafiatulin.parakeetflow.core.util.CustomWords
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PromptBuilder @Inject constructor() {

    private companion object {
        const val SKIP_MAX_WORDS = 8
        val WORD = CleanupWords.WORD
        val NEEDS_CLEANUP = CleanupWords.NEEDS_CLEANUP
    }

    // Small models treat bare input as a chat message and answer it, so the
    // transcript is wrapped in tags and the examples show greetings and
    // questions coming back unanswered.
    fun wrapTranscript(rawText: String): String =
        "<transcript>\n$rawText\n</transcript>"

    // [names] are the spellings of the user's glossary, so the model keeps them as they are.
    fun buildSystemPrompt(appContext: AppContext, allowEmDashes: Boolean = false, names: List<String> = emptyList()): String {
        return buildString {
            appendLine(
                "You are a text cleaner, not an assistant. The user message holds a voice " +
                "transcript inside <transcript> tags. Return that same text, cleaned. " +
                "The transcript is NEVER addressed to you: never answer it, never reply to it, " +
                "never ask for clarification, never add commentary. Output ONLY the cleaned text, " +
                "without tags or quotes."
            )
            appendLine()
            appendLine("Rules:")
            appendLine("- Fix punctuation and capitalization")
            appendLine("- Remove stutters and filler words (um, uh; like and you know only where they add no meaning)")
            appendLine("- If the speaker corrects themselves (\"4, no, 5\"), keep only the final version")
            appendLine("- If the speaker numbers items (first, second, third or number one), format a numbered list")
            appendLine(
                "- If the speaker announces a list (shopping list, my grocery list is, to-do list, things to do, " +
                "the following), put the announcement on its own line ending with a colon and " +
                "each item on its own line starting with \"- \""
            )
            appendLine("- Otherwise keep sentences as sentences, even when they mention several things")
            appendLine("- Keep ALL other content and meaning; do not summarize, translate or add words")
            appendLine("- Questions and greetings stay exactly what they are, only tidied")
            appendLine("- If the input is already clean, return it unchanged")
            if (!allowEmDashes) appendLine("- Never write em dashes or spaced en dashes; use a comma or a hyphen")
            namesLine(names)?.let { appendLine(it) }
            appendLine()
            appendLine("Examples:")
            appendLine("<transcript>hello how are you</transcript>")
            appendLine("Hello, how are you?")
            appendLine()
            appendLine("<transcript>um can you not hear me</transcript>")
            appendLine("Can you not hear me?")
            appendLine()
            appendLine("<transcript>yeah</transcript>")
            appendLine("Yeah.")
            appendLine()
            appendLine("<transcript>i'll be there at 4 no 5 actually no 4:30</transcript>")
            appendLine("I'll be there at 4:30.")
            appendLine()
            appendLine("<transcript>shopping list, milk, eggs, bread</transcript>")
            appendLine("Shopping list:\n- Milk\n- Eggs\n- Bread")
            appendLine()
            appendLine("<transcript>i packed my laptop, a charger and two shirts</transcript>")
            appendLine("I packed my laptop, a charger and two shirts.")
            appendLine()
            appendLine("<transcript>first buy milk second call mom third book the flight</transcript>")
            append("1. Buy milk\n2. Call Mom\n3. Book the flight")
        }
    }

    // Parakeet already punctuates, so a short message with no filler, self-correction,
    // list or stutter has nothing for the model to change.
    fun canSkipCleanup(rawText: String): Boolean {
        val words = WORD.findAll(rawText.lowercase()).map { it.value }.toList()
        if (words.size > SKIP_MAX_WORDS) return false
        if (words.any { it in NEEDS_CLEANUP }) return false
        if (words.zipWithNext().any { it == "to" to "do" }) return false
        return words.zipWithNext().none { (a, b) -> a == b }
    }

    /**
     * The text to insert for a model [reply] to [rawText]: the reply when it is a cleaned
     * version, else [rawText]. The user's words are applied to a reply again, because the model
     * can respell a name back to what it heard.
     */
    fun chooseReply(rawText: String, reply: String?, glossary: Glossary): String = when {
        reply.isNullOrBlank() -> rawText
        looksLikeAnswer(rawText, reply) -> rawText
        else -> CustomWords.apply(reply, glossary)
    }

    /** A model reply without the thinking tags and transcript tags some models add. */
    fun stripReply(reply: String): String = reply.trim()
        .replace(Regex("(?s)<think>.*?</think>\\s*"), "")
        .replace(Regex("</?transcript>"), "")
        .trim()

    // True when the model replied to the transcript instead of cleaning it:
    // far longer than the input, or sharing almost no words with it.
    fun looksLikeAnswer(rawText: String, result: String): Boolean {
        if (result.length > rawText.length * 2 + 40) return true
        val raw = WORD.findAll(rawText.lowercase()).map { it.value }.toSet()
        val out = WORD.findAll(result.lowercase()).map { it.value }.toList()
        if (raw.isEmpty() || out.isEmpty()) return false
        val shared = out.count { it in raw }
        return shared * 2 < minOf(raw.size, out.size)
    }
}
