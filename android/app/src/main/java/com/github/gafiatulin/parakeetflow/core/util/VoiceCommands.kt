package com.github.gafiatulin.parakeetflow.core.util

import com.github.gafiatulin.parakeetflow.core.snippets.SnippetSet

/** A key press asked for by the last words of a dictation. */
enum class TrailingAction { NONE, ENTER, SEND }

/** [text] is what gets typed; [action] is what to do once it is in. */
data class SpokenCommands(val text: String, val action: TrailingAction = TrailingAction.NONE)

/** Which spoken commands the user has on. */
data class CommandOptions(
    val send: Boolean = false,
    val enter: Boolean = false,
    val lineBreaks: Boolean = true
)

/**
 * Spoken commands in the cleaned text. They run on the cleanup's output, so what is matched is what
 * the user would see typed: any case, with the punctuation the cleanup puts around it.
 *
 * A command that ends a dictation (press send, press enter) only counts as the very last words.
 * In the middle of a sentence it is just words, so "please press send the report" types as it is said.
 */
object VoiceCommands {
    const val SEND_PHRASE = "press send"
    const val ENTER_PHRASE = "press enter"

    // Not after a letter ("compress send") or an opening quote ("say 'press send'"), and only
    // sentence punctuation after it: a closing quote or more words mean it is being talked about.
    private val TAIL = Regex(
        """(?<![\p{L}\p{N}'"“‘])(press\s+send|press\s+enter)[\s.,!?;:…]*$""",
        RegexOption.IGNORE_CASE
    )
    private val BREAK = Regex(
        """(?<![\p{L}\p{N}'])new\s+(line|paragraph)(?![\p{L}\p{N}'])""",
        RegexOption.IGNORE_CASE
    )
    private const val CLAUSE_EDGE = ".,!?;:…\n"
    private const val SENTENCE_END = ".!?…"

    fun process(text: String, options: CommandOptions, snippets: SnippetSet): SpokenCommands {
        val trailing = trailingCommand(text, options)
        val broken = if (options.lineBreaks) lineBreaks(trailing.text) else trailing.text
        return trailing.copy(text = snippets.expand(broken))
    }

    /** Takes "press send" or "press enter" off the very end, when that command is on. */
    fun trailingCommand(text: String, options: CommandOptions): SpokenCommands {
        val match = TAIL.find(text) ?: return SpokenCommands(text)
        val send = match.groupValues[1].contains("send", ignoreCase = true)
        if (send && !options.send || !send && !options.enter) return SpokenCommands(text)
        val before = text.substring(0, match.range.first).trimEnd()
        // The sentence keeps the stop the cleanup gave it: "Ok thanks, press send." types "Ok thanks."
        val stop = match.value.lastOrNull { it in SENTENCE_END }
        val kept = before.trimEnd(',', ';', ':', '-', '–', ' ')
        val typed = if (stop != null && kept.isNotEmpty() && kept.last() !in SENTENCE_END) kept + stop else kept
        return SpokenCommands(typed, if (send) TrailingAction.SEND else TrailingAction.ENTER)
    }

    /**
     * "New line" and "new paragraph" become a line break and a blank line, but only as a clause of
     * their own (a sentence, or between commas): "I added a new line to the file" is left alone.
     */
    fun lineBreaks(text: String): String = cutAtBreaks(text).joinToString("") { it.text + it.breakAfter }

    /** [text] up to a spoken line break, and the break ([breakAfter] is empty for the last stretch). */
    class Stretch(val text: String, val breakAfter: String)

    /** [text] cut where a line break is spoken (see [lineBreaks]); one stretch when there is none. */
    fun cutAtBreaks(text: String): List<Stretch> {
        val stretches = mutableListOf<Stretch>()
        var cursor = 0
        for (match in BREAK.findAll(text)) {
            if (match.range.first < cursor) continue
            val before = text.substring(0, match.range.first).trimEnd(' ', '\t')
            var after = match.range.last + 1
            while (after < text.length && text[after] in " \t") after++
            val startsClause = before.isEmpty() || before.last() in CLAUSE_EDGE
            val endsClause = after >= text.length || text[after] in CLAUSE_EDGE
            if (!startsClause || !endsClause) continue
            val left = text.substring(cursor, match.range.first).trimEnd(' ', '\t').trimEnd(',', ';', ':')
            val breakAfter = if (match.groupValues[1].equals("line", ignoreCase = true)) "\n" else "\n\n"
            stretches += Stretch(left, breakAfter)
            // The stop that followed the command went with it.
            if (after < text.length && text[after] in CLAUSE_EDGE && text[after] != '\n') after++
            while (after < text.length && text[after] in " \t") after++
            cursor = after
        }
        return stretches + Stretch(text.substring(cursor), "")
    }

    /** The very last words "press send" or "press enter" as heard ([phrase]), and [body] before them. */
    class Tail(val body: String, val phrase: String)

    fun tail(text: String): Tail? {
        val match = TAIL.find(text) ?: return null
        return Tail(text.substring(0, match.range.first).trimEnd(), text.substring(match.range.first).trim())
    }
}
