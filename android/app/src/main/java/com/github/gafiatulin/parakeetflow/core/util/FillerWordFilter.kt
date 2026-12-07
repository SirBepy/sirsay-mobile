package com.github.gafiatulin.parakeetflow.core.util

object FillerWordFilter {

    // Only sounds that are never words. "like", "so" or "actually" often carry meaning,
    // so the cleanup model judges those in context.
    private val FILLER_PATTERN = Regex(
        // A hyphen joins a word here: "uh-huh" and "uh-oh" are answers, not fillers.
        """(?<![\p{L}\p{N}_-])(uh|um|erm|ah|er)(?![\p{L}\p{N}_-])""",
        RegexOption.IGNORE_CASE
    )

    private val REPEATED_WORD_PATTERN = Regex(
        """\b(\w+)(?:\s+\1\b)+""",
        RegexOption.IGNORE_CASE
    )

    // Fillers are marked before punctuation cleanup, so only punctuation touching a mark is rewritten
    // and "e.g., adb" stays as dictated.
    private const val MARK = '\u0001'
    private const val CAPITALIZE = '\u0003'
    private val CAPITALIZE_PATTERN = Regex("""(?:\u0003\s*)+(\p{L})(?!\p{Lu})""")
    private val MARKED_PATTERN = Regex("""([,;:.!?]*)\s*\u0001\u0003?(?:[\s,]*\u0001\u0003?)*([,;:.!?]*)""")

    fun filter(text: String): String {
        // A capitalized filler keeps its flag right after its mark.
        val marked = FILLER_PATTERN.replace(text) {
            when {
                it.value == "ER" -> it.value // the emergency room
                it.value.first().isUpperCase() -> "$MARK$CAPITALIZE"
                else -> MARK.toString()
            }
        }
        val out = StringBuilder()
        var copied = 0
        for (match in MARKED_PATTERN.findAll(marked)) {
            out.append(marked, copied, match.range.first)
            copied = match.range.last + 1
            val (before, after) = match.destructured
            // The last real character: an earlier filler may have taken this one's sentence end.
            val previous = out.lastOrNull { !it.isWhitespace() && it != CAPITALIZE }
            val atStart = before.isEmpty() && previous == null
            val startsSentence = atStart || (before.lastOrNull() ?: previous)?.let { it in ".!?" } == true
            out.append(
                when {
                    atStart -> ""
                    startsSentence -> "$before "
                    before.isEmpty() -> after.ifEmpty { " " }
                    after.any { it in ".!?" } -> before.dropLast(1) + after
                    else -> before
                }
            )
            // A capitalized filler hands its capital to the word that now opens the sentence.
            if (startsSentence && CAPITALIZE in match.value) out.append(CAPITALIZE)
        }
        out.append(marked, copied, marked.length)

        // "iPhone" keeps its casing; flags with no word to raise are dropped.
        val cased = CAPITALIZE_PATTERN.replace(out) { it.groupValues[1].uppercase() }
            .replace(CAPITALIZE.toString(), "")
        var result = REPEATED_WORD_PATTERN.replace(cased, "$1")
        result = result.replace(Regex("""\s{2,}"""), " ").trim()
        result = result.replace(Regex("""\s+([.,!?;:])(?=\s|$)"""), "$1")
        // An utterance made only of fillers ("Um.") is an answer, not noise.
        return if (result.any { it.isLetterOrDigit() }) result else text
    }
}
