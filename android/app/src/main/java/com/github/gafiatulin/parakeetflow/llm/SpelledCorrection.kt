package com.github.gafiatulin.parakeetflow.llm

/**
 * Applies a spoken spelling correction ("the actual word is T-H-E-O") to the rest of the
 * message and drops the correction. Done in code because the cleanup model left every such
 * correction in the text. See docs/cleanup-rules.md.
 */
object SpelledCorrection {

    // What recognition writes for spelled letters: "T-H-E-O", "C A I T", "K, Y, A", "VERCEL".
    private const val LETTERS =
        """((?i:(?:\b[a-z](?:\s*[-,.]\s*|\s+)){2,}[a-z]\b)|\b[A-Z]{3,}\b)"""

    private const val COMPLAINT =
        """(?:(?:oh|no|sorry|wait|actually|hmm|correction)[,.!:]?\s+)*""" +
            """(?:(?:i see (?:that )?)?you (?:got|spelled|wrote|heard) """ +
            """(?:(?:this|that|the|his|her|my) )?(?:(?:word|name) |it |that )?wrong|""" +
            """that(?:'s|’s| is) (?:wrong|not right|incorrect))[.,!;]\s*"""

    private const val LEAD_IN = """(?:(?:oh|no|sorry|wait|actually|correction|by the way)[,.!:]\s*)*"""

    // Groups 1 to 3 are the word the speaker named as wrong, group 4 a phrasing so ordinary
    // ("it's ...") that it needs more proof than the others.
    private const val CUE =
        """(?:the (?:actual|correct|right) (?:word|name|spelling) is|the (?:word|name) is|""" +
            """spell (?:that|it)|""" +
            """(?:(?:(?:her|his|my|their|the) (?:name|word) is |([\p{L}'’]+) (?:is |should be )?)?""" +
            """(?:spelled|written)(?: with (?:an? )?[a-z],)?)|""" +
            """([\p{L}'’]+) with (?:an? ?)?[a-z],|""" +
            """not ([\p{L}'’]+), [\p{L}'’]+|""" +
            """(it(?:'s|’s| is| should be)|that should be))"""

    // Only from the start of a clause, so "he asked how it is spelled" is not a correction.
    private val CORRECTION = Regex(
        """(?:^|(?<=[.!?,;:]\s))(?i:(?:$COMPLAINT)*$LEAD_IN$CUE)[,:]?\s*$LETTERS(?=\s*(?:[.!?]|$))[.!?]?"""
    )

    private val WORD = Regex("""\p{L}+""")

    // Recognition can split an unknown name in two ("super base" for Supabase).
    private val WORD_PAIR = Regex("""(?<!\p{L})(?=(\p{L}+) (\p{L}+))""")

    private val COMPLAINED = Regex("""\b(?:wrong|incorrect|not right|correction)\b""", RegexOption.IGNORE_CASE)

    // Never the misheard word, though several are close to a short name ("the" and "Theo").
    private val COMMON = (
        "a an and are as at be but by can for from had has have he her his i if in is it its me my " +
            "name no not of oh on or our she so spell spelled that the their them then there they " +
            "this to was we were will with word you your"
        ).split(' ').toSet()

    /** The text after the spoken corrections, and each wrong spelling the speaker corrected. */
    data class Corrected(val text: String, val spellings: List<Pair<String, String>>)

    private class Fix(val text: String, val heard: String?, val write: String?)

    fun apply(text: String): String = correct(text).text

    /**
     * Like [apply], also returning each (heard, write) pair the speaker corrected, as the message
     * wrote the wrong word, so they can be remembered as a rule instead of fixing this one message.
     */
    fun correct(text: String): Corrected {
        var result = text
        var from = 0
        val spellings = mutableListOf<Pair<String, String>>()
        while (true) {
            val match = CORRECTION.find(result, from) ?: return Corrected(result, spellings)
            val fixed = fix(result, match)
            if (fixed == null) {
                from = match.range.first + 1
            } else {
                result = fixed.text
                if (fixed.heard != null && fixed.write != null) spellings += fixed.heard to fixed.write
                from = 0
            }
        }
    }

    // Null when nothing in the message resembles the spelled word: then it was not a correction.
    private fun fix(text: String, match: MatchResult): Fix? {
        val spelled = match.groupValues[5].filter { it.isLetter() }.lowercase()
        val before = text.substring(0, match.range.first)
        val after = text.substring(match.range.last + 1)
        val rest = "$before $after".lowercase()
        val words = WORD.findAll(rest).map { it.value }.toList()
        val pairs = WORD_PAIR.findAll(rest)
            .map { it.groupValues[1] to it.groupValues[2] }
            .filter { it.first !in COMMON && it.second !in COMMON }
            .filter { resembles(it.first + it.second, spelled, 0.7) }
            .map { "${it.first} ${it.second}" }
        val candidates = words.filter { it !in COMMON && it != spelled }
        val alreadyRight = spelled in words

        val named = match.groupValues.subList(1, 4).joinToString("").lowercase()
        // A less close word counts only if recognition capitalised it, as it does a name:
        // "any" is as near to "Anna" as "Tao" is to "Theo".
        val names = WORD.findAll("$before $after").map { it.value }
            .filter { it.first().isUpperCase() }.map { it.lowercase() }.toSet()
        val single = named.takeIf { it in candidates && similarity(it, spelled) >= 0.3 }
            ?: candidates
                .filter { resembles(it, spelled, if (it in names) 0.5 else 0.6) }
                // A word already spelled right means only a very close one is another mishearing.
                .filter { !alreadyRight || similarity(it, spelled) >= 0.7 }
                .maxByOrNull { similarity(it, spelled) }
        val pair = if (alreadyRight) null else pairs.firstOrNull()
        // "We checked the GPU. It's CPU." is not a correction, nor is "I work at NASA. It's NASA."
        val unproven = match.groupValues[4].isNotEmpty() && !COMPLAINED.containsMatchIn(match.value) &&
            match.groupValues[5].all { it.isLetter() }
        val wrong = pair ?: single.takeUnless { unproven }
        if (wrong == null && (unproven || !alreadyRight)) return null

        // The correction was cut out after a comma.
        var kept = listOf(before.trim().replace(Regex("[,;:]$"), "."), after.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        var heard: String? = null
        var write: String? = null
        if (wrong != null) {
            kept = Regex("""(?<!\p{L})$wrong(?!\p{L})""", RegexOption.IGNORE_CASE)
                .replace(kept) { word ->
                    cased(spelled, word.value).also {
                        if (heard == null) {
                            heard = word.value
                            write = it
                        }
                    }
                }
        }
        return Fix(kept, heard, write)
    }

    private fun resembles(word: String, spelled: String, atLeast: Double): Boolean {
        val score = similarity(word, spelled)
        return score >= atLeast && (word.first() == spelled.first() || score >= 0.6)
    }

    private fun cased(spelled: String, like: String): String = when {
        like.length > 1 && like.all { it.isUpperCase() } -> spelled.uppercase()
        like.first().isUpperCase() -> spelled.replaceFirstChar { it.uppercase() }
        else -> spelled
    }

    // 1 minus the edit distance over the longer length.
    private fun similarity(a: String, b: String): Double {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val substitute = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(substitute, previous[j] + 1, current[j - 1] + 1)
            }
            previous = current
        }
        return 1.0 - previous[b.length].toDouble() / maxOf(a.length, b.length)
    }
}
