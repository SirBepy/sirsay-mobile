package com.github.gafiatulin.parakeetflow.core.util

/** Words speech recognition gets wrong every time. See docs/cleanup-rules.md. */
object CustomWords {

    // Exact aliases, not fuzzy matching: "Circe" is too far from "SirSay" in spelling for that.
    private val SIRSAY = Regex("""\b(circe|cersei)\b""", RegexOption.IGNORE_CASE)

    fun apply(text: String): String = SIRSAY.replace(text, "SirSay")
}
