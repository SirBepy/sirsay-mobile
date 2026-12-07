package com.github.gafiatulin.parakeetflow.core.util

/** Takes em dashes out of the text about to be inserted. Rules: docs/cleanup-rules.md. */
object DashFilter {

    private const val SPACE = """[ \t\u00A0\u2009\u200A\u202F]"""
    private const val EM = """[\u2014\u2015\u2E3A\u2E3B]"""

    // "5 to 10" written with a dash, also with a currency sign or a percent.
    private val NUMBER_RANGE = Regex(
        """(?<=[\d%])$SPACE*(?:$EM|\u2013)$SPACE*(?=[$\u20AC\u00A3]?\d)"""
    )

    // An en dash counts only when it stands alone: "London\u2013Paris" is not used as an em dash.
    private const val LONE_EN =
        """(?<![^ \t\u00A0\u2009\u200A\u202F\n])\u2013(?![^ \t\u00A0\u2009\u200A\u202F\n])"""

    // Dashes separated only by spaces are replaced as one.
    private val DASHES = Regex("""(?:$SPACE*(?:$EM|$LONE_EN))+$SPACE*""")

    private const val PUNCTUATION = ",;:.!?"

    fun filter(text: String): String {
        val ranged = NUMBER_RANGE.replace(text, "-")
        return DASHES.replace(ranged) { match ->
            val start = match.range.first
            val end = match.range.last + 1
            val before = ranged.getOrNull(start - 1)
            val after = ranged.getOrNull(end)
            when {
                // A dash opening a line is a bullet.
                before == null || before == '\n' -> {
                    val indent = match.value.takeWhile { it.isSpace() }
                    if (after == null || after == '\n') "$indent-" else "$indent- "
                }
                opensAt(ranged, start - 1) -> ""
                // Cut-off speech: a comma would read as an unfinished list.
                after == null || after == '\n' || closesAt(ranged, end) -> when {
                    before in PUNCTUATION -> ""
                    match.value.first().isSpace() -> " -"
                    else -> "-"
                }
                // ".env" starts a word, so its dot is not punctuation.
                after in PUNCTUATION && endsWord(ranged, end + 1) -> ""
                before in PUNCTUATION -> " "
                else -> ", "
            }
        }
    }

    private fun Char.isSpace() = isWhitespace() || this == '\u00A0' || this == '\u202F'

    private fun endsWord(text: String, index: Int): Boolean {
        val next = text.getOrNull(index) ?: return true
        return !next.isLetterOrDigit()
    }

    // A straight quote opens or closes depending on what is on its other side.
    private fun opensAt(text: String, index: Int): Boolean = when (text[index]) {
        '(', '[', '{', '\u201C', '\u2018' -> true
        '"' -> text.getOrNull(index - 1).let { it == null || it.isWhitespace() || it in "([{" }
        else -> false
    }

    private fun closesAt(text: String, index: Int): Boolean = when (text[index]) {
        ')', ']', '}', '\u201D', '\u2019' -> true
        '"' -> endsWord(text, index + 1)
        else -> false
    }
}
