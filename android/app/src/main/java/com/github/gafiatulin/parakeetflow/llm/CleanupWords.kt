package com.github.gafiatulin.parakeetflow.llm

/** The words of docs/cleanup-rules.md section 4, shared by the skip check and the settled cleanup. */
internal object CleanupWords {
    val WORD = Regex("[\\p{L}\\p{N}']+")

    private val FILLERS = setOf("um", "uh", "erm", "ah", "er", "like", "know", "mean")
    private val SELF_CORRECTIONS = setOf("no", "actually", "wait", "sorry", "scratch", "rather", "instead")
    private val SPELLING = setOf("spell", "spelled", "wrong", "correction")
    private val LISTS = setOf(
        "first", "firstly", "second", "third", "list", "lists", "number", "following", "todo", "todos", "items"
    )
    private val CROATIAN = setOf("ovaj", "zapravo", "mislim", "ne", "prvo", "drugo")

    /** A message with one of these cannot skip the cleanup model. */
    val NEEDS_CLEANUP: Set<String> = FILLERS + SELF_CORRECTIONS + SPELLING + LISTS + CROATIAN

    /** Sentence openers that talk about the sentence before them, so the two must be cleaned together. */
    private val OPENS_ON_PREVIOUS: Set<String> = SELF_CORRECTIONS + SPELLING + LISTS + CROATIAN + setOf(
        "nope", "oops", "oh", "not", "secondly", "thirdly", "fourth", "fifth", "next", "finally", "lastly"
    )
    private val OPENS_ON_PREVIOUS_PAIRS = setOf(
        "i mean", "make that", "change that", "or rather", "that's", "that is", "it's", "it is",
        "the actual", "the correct", "the right", "the word", "the name", "her name", "his name"
    )

    fun words(text: CharSequence): List<String> = WORD.findAll(text).map { it.value.lowercase() }.toList()

    fun countWords(text: CharSequence): Int = WORD.findAll(text).count()

    /** True when the sentence at the start of [text] is a correction of, or a continuation of, the one before it. */
    fun opensOnPrevious(text: CharSequence): Boolean {
        val first = WORD.find(text) ?: return false
        val a = first.value.lowercase()
        if (a in OPENS_ON_PREVIOUS) return true
        val second = WORD.find(text, first.range.last + 1) ?: return false
        return "$a ${second.value.lowercase()}" in OPENS_ON_PREVIOUS_PAIRS
    }
}
