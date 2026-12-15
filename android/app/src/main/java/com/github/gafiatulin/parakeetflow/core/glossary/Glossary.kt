package com.github.gafiatulin.parakeetflow.core.glossary

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where an entry came from: typed in by the user, or learned from a correction. */
@Serializable
enum class GlossarySource {
    @SerialName("learned")
    LEARNED,

    @SerialName("manual")
    MANUAL
}

/**
 * "Write [write]; the speech model often hears it as [heard]." An entry with no heard spelling is
 * only a name for the cleanup prompt. The same shape is used by SirSay Desktop.
 */
@Serializable
data class GlossaryEntry(
    val write: String,
    val heard: List<String> = emptyList(),
    val source: GlossarySource = GlossarySource.MANUAL
)

/** A learned spelling the user threw away. It is never learned again. */
@Serializable
data class BlockedLearning(val heard: String, val write: String)

/** One spelling learned from an edit or a spoken correction, kept so it can be undone. */
@Serializable
data class LearnedWord(val write: String, val heard: String)

/** Why an entry could not be saved. */
enum class EntryError { EMPTY, TOO_LONG, DUPLICATE, NOT_FOUND }

sealed interface SaveOutcome {
    data class Saved(val glossary: Glossary) : SaveOutcome
    data class Rejected(val error: EntryError) : SaveOutcome
}

/** What a learning step did: the glossary after it, and what was added (for the Undo). */
data class Learning(val glossary: Glossary, val learned: List<LearnedWord>)

/**
 * The user's words: how SirSay spells what this person says. Everything about them lives here:
 * the data shape, the find-and-replace, the learning from a correction and the names line for the
 * cleanup prompt. [toJson] is the stable document a later sync step keeps as glossary.json.
 * The rules are in docs/cleanup-rules.md.
 */
@Serializable
data class Glossary(
    val version: Int = VERSION,
    val entries: List<GlossaryEntry> = emptyList(),
    val blocked: List<BlockedLearning> = emptyList()
) {
    companion object {
        const val VERSION = 1

        /** Spans longer than this many words are never learned: a rewritten sentence is an edit, not a spelling. */
        const val MAX_LEARNED_WORDS = 3
        private const val MAX_ENTRY_CHARS = 80

        /** The names line stays short: every name costs prompt tokens on each dictation. */
        const val NAMES_LINE_MAX = 15

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        fun fromJson(text: String): Glossary = json.decodeFromString(serializer(), text)
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    /**
     * Carries the old custom word rules over: "heard" may list several spellings separated by
     * commas. A rule for a word that has an entry adds its spellings to it, so running this twice
     * changes nothing.
     */
    fun importRules(rules: List<Pair<String, String>>): Glossary {
        val entries = entries.toMutableList()
        for ((heardList, writeRaw) in rules) {
            val write = clean(writeRaw)
            if (write.isEmpty()) continue
            val heard = heardOf(heardList)
            val index = entries.indexOfFirst { key(it.write) == key(write) }
            if (index < 0) {
                entries += GlossaryEntry(write, heard, GlossarySource.MANUAL)
            } else {
                val have = entries[index].heard
                val more = heard.filter { h -> have.none { key(it) == key(h) } }
                entries[index] = entries[index].copy(heard = have + more)
            }
        }
        return copy(entries = entries)
    }

    /** The spellings in the cleanup prompt: names the model has been getting wrong first, newest first. */
    fun names(): List<String> {
        val newestFirst = entries.asReversed()
        return (newestFirst.filter { it.heard.isNotEmpty() } + newestFirst.filter { it.heard.isEmpty() })
            .map { it.write }
            .filter { it.length <= MAX_ENTRY_CHARS }
            .take(NAMES_LINE_MAX)
    }

    /** Adds an entry, or replaces the one called [originalWrite] when editing. */
    fun saveEntry(originalWrite: String?, entry: GlossaryEntry): SaveOutcome {
        val write = clean(entry.write)
        if (write.isEmpty()) return SaveOutcome.Rejected(EntryError.EMPTY)
        val heard = mutableListOf<String>()
        for (raw in entry.heard) {
            val h = clean(raw)
            if (h.isEmpty() || key(h) == key(write)) continue
            if (h.length > MAX_ENTRY_CHARS) return SaveOutcome.Rejected(EntryError.TOO_LONG)
            if (heard.none { key(it) == key(h) }) heard += h
        }
        if (write.length > MAX_ENTRY_CHARS) return SaveOutcome.Rejected(EntryError.TOO_LONG)
        val next = GlossaryEntry(write, heard, entry.source)

        val existing = if (originalWrite == null) {
            null
        } else {
            entries.indexOfFirst { key(it.write) == key(originalWrite) }
                .takeIf { it >= 0 } ?: return SaveOutcome.Rejected(EntryError.NOT_FOUND)
        }
        val clash = entries.indexOfFirst { key(it.write) == key(next.write) }
        if (clash >= 0 && clash != existing) return SaveOutcome.Rejected(EntryError.DUPLICATE)

        val entries = entries.toMutableList()
        var blocked = blocked
        if (existing == null) {
            entries += next
        } else {
            val old = entries[existing]
            entries[existing] = next
            blocked = blockRemoved(blocked, old, next)
        }
        return SaveOutcome.Saved(copy(entries = entries, blocked = blocked))
    }

    /** Deletes the entry. A learned one is blocked so it is not learned again. */
    fun deleteEntry(write: String): Glossary {
        val index = entries.indexOfFirst { key(it.write) == key(write) }
        if (index < 0) return this
        val old = entries[index]
        return copy(entries = entries.filterIndexed { i, _ -> i != index }, blocked = blockRemoved(blocked, old, null))
    }

    // Blocks every spelling a learned entry had and the entry now in its place (if any) no longer holds.
    private fun blockRemoved(blocked: List<BlockedLearning>, old: GlossaryEntry, now: GlossaryEntry?): List<BlockedLearning> {
        if (old.source != GlossarySource.LEARNED) return blocked
        var result = blocked
        for (heard in old.heard) {
            val kept = now != null && key(now.write) == key(old.write) && now.heard.any { key(it) == key(heard) }
            if (!kept) result = block(result, heard, old.write)
        }
        return result
    }

    private fun block(blocked: List<BlockedLearning>, heard: String, write: String): List<BlockedLearning> =
        if (blocked.any { key(it.heard) == key(heard) && key(it.write) == key(write) }) {
            blocked
        } else {
            blocked + BlockedLearning(clean(heard), clean(write))
        }

    private fun isBlocked(heard: String, write: String) =
        blocked.any { key(it.heard) == key(heard) && key(it.write) == key(write) }

    /**
     * Takes back what a learning step added, and blocks it: the user looked at it and said no, so
     * the same correction must not come back.
     */
    fun undoLearned(learned: List<LearnedWord>): Glossary {
        var entries = entries
        var blocked = blocked
        for (word in learned) {
            val index = entries.indexOfFirst { key(it.write) == key(word.write) }
            if (index >= 0) {
                val entry = entries[index]
                val left = entry.heard.filter { key(it) != key(word.heard) }
                entries = if (entry.source == GlossarySource.LEARNED && left.isEmpty()) {
                    entries.filterIndexed { i, _ -> i != index }
                } else {
                    entries.mapIndexed { i, e -> if (i == index) e.copy(heard = left) else e }
                }
            }
            blocked = block(blocked, word.heard, word.write)
        }
        return copy(entries = entries, blocked = blocked)
    }

    /**
     * Replaces every heard spelling in [text] with what to write. Matches whole words without
     * regard to case, also with a plural "s" or "'s" on the end (kept), and a heard spelling of
     * several words matches across any run of spaces. Longer spellings win, a rule listed first
     * wins a tie, and replaced text is never scanned again. [builtIn] rules come after the user's.
     */
    fun apply(text: String, builtIn: List<GlossaryEntry> = emptyList()): String {
        val rules = ArrayList<Rule>()
        for (entry in entries + builtIn) {
            for (heard in entry.heard) {
                val chars = clean(heard).map(::lower).toCharArray()
                if (chars.isNotEmpty()) rules += Rule(chars, entry.write, entry.write.toCharArray())
            }
        }
        if (rules.isEmpty()) return text
        rules.sortByDescending { it.heard.size }

        val chars = text.toCharArray()
        val out = StringBuilder(text.length)
        var i = 0
        scan@ while (i < chars.size) {
            for (rule in rules) {
                val end = matchAt(chars, i, rule.heard) ?: continue
                // Already written this way (the cleanup pass runs apply a second time), so "Handy"
                // to "Handy Pro" stays "Handy Pro". Only when the new spelling is at least as long as
                // what matched: "Cersei Lannister" to "Cersei" must still be shortened.
                val written = rule.written
                if (written.size >= end.heardEnd - i && startsWithIgnoreCase(chars, i, written) &&
                    (i + written.size >= chars.size || !isWordChar(chars[i + written.size]))
                ) {
                    out.append(rule.write)
                    i += written.size
                    continue@scan
                }
                out.append(rule.write)
                out.append(chars, end.heardEnd, end.keptEnd - end.heardEnd)
                i = end.keptEnd
                continue@scan
            }
            out.append(chars[i])
            i++
        }
        return out.toString()
    }

    /**
     * Learns spellings from the user's correction of [before] into [after]: every changed run of
     * 1 to 3 words becomes an entry. Junk is left out (see [candidate]).
     */
    fun learnFromEdit(before: String, after: String): Learning = learnPairs(changedSpans(before, after))

    /** Learns (heard, write) pairs, for example from a spoken spelling correction. Junk is left out. */
    fun learnPairs(pairs: List<Pair<String, String>>): Learning {
        val entries = entries.toMutableList()
        val learned = mutableListOf<LearnedWord>()
        for ((rawHeard, rawWrite) in pairs) {
            val (heard, write) = candidate(rawHeard, rawWrite) ?: continue
            if (isBlocked(heard, write)) continue
            // A spelling that already has a rule is not learned a second time.
            if (entries.any { e -> e.heard.any { key(it) == key(heard) } }) continue
            val index = entries.indexOfFirst { key(it.write) == key(write) }
            if (index >= 0) {
                entries[index] = entries[index].copy(heard = entries[index].heard + heard)
            } else {
                entries += GlossaryEntry(write, listOf(heard), GlossarySource.LEARNED)
            }
            learned += LearnedWord(write, heard)
        }
        return Learning(copy(entries = entries), learned)
    }

    private class Rule(val heard: CharArray, val write: String, val written: CharArray)
}

/** The sentence added to the cleanup prompt, or null with no names. */
fun namesLine(names: List<String>): String? =
    if (names.isEmpty()) null
    else "Names and terms the speaker uses, spell them exactly like this when they come up: ${names.joinToString(", ")}."

/** What to tell the user a learning step added, or null when it added nothing. */
fun learnedMessage(learned: List<LearnedWord>): String? = when (learned.size) {
    0 -> null
    1 -> "Learned: ${learned[0].heard} → ${learned[0].write}"
    else -> "Learned ${learned.size} words"
}

/** Case and spacing differences never make two spellings different entries. */
private fun key(text: String): String = clean(text).lowercase()

private val WHITESPACE = Regex("\\s+")

private fun clean(text: String): String = text.trim().split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ")

/** The comma separated spellings of the "heard" box, trimmed, without repeats. */
fun heardOf(text: String): List<String> {
    val seen = mutableSetOf<String>()
    return text.split(',', ';', '\n').map(::clean).filter { it.isNotEmpty() && seen.add(key(it)) }
}

private fun lower(c: Char): Char = Character.toLowerCase(c)

private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

private fun isApostrophe(c: Char): Boolean = c == '\'' || c == '’'

private fun startsWith(chars: CharArray, at: Int, prefix: CharArray): Boolean {
    if (at + prefix.size > chars.size) return false
    for (k in prefix.indices) if (chars[at + k] != prefix[k]) return false
    return true
}

private fun startsWithIgnoreCase(chars: CharArray, at: Int, prefix: CharArray): Boolean {
    if (at + prefix.size > chars.size) return false
    for (k in prefix.indices) if (lower(chars[at + k]) != lower(prefix[k])) return false
    return true
}

private class Match(val heardEnd: Int, val keptEnd: Int)

/**
 * If [heard] (lowercase, single spaces) matches [chars] at [start] as a whole word: where the
 * heard text ends, and where a kept plural suffix ends.
 */
private fun matchAt(chars: CharArray, start: Int, heard: CharArray): Match? {
    if (isWordChar(heard[0]) && start > 0 && isWordChar(chars[start - 1])) return null
    var i = start
    for (h in heard) {
        if (h == ' ') {
            var run = 0
            while (i + run < chars.size && chars[i + run].isWhitespace()) run++
            if (run == 0) return null
            i += run
        } else {
            if (i >= chars.size || lower(chars[i]) != h) return null
            i++
        }
    }
    val end = i
    if (!isWordChar(heard[heard.size - 1])) return Match(end, end)
    fun at(k: Int): Char? = chars.getOrNull(k)
    fun endsWord(k: Int): Boolean = at(k)?.let { !isWordChar(it) && !joinsWord(chars, k) } ?: true
    if (endsWord(end)) return Match(end, end)
    // Plural or possessive: "Cerseis", "Cersei's".
    val a = at(end)
    val b = at(end + 1)
    return when {
        a != null && (a == 's' || a == 'S') && endsWord(end + 1) -> Match(end, end + 1)
        a != null && isApostrophe(a) && b != null && (b == 's' || b == 'S') && endsWord(end + 2) -> Match(end, end + 2)
        else -> null
    }
}

/** An apostrophe between letters ("don't") belongs to the word. */
private fun joinsWord(chars: CharArray, at: Int): Boolean =
    isApostrophe(chars[at]) && chars.getOrNull(at + 1)?.isLetter() == true

private fun normToken(token: String): String = token.trim { !it.isLetterOrDigit() }.lowercase()

/**
 * The (old words, new words) of each run of changed words between the two texts, as written.
 * Insertions and deletions alone are not spellings and are left out. Case-only and
 * punctuation-only differences are no change.
 */
internal fun changedSpans(before: String, after: String): List<Pair<String, String>> {
    val old = before.split(WHITESPACE).filter { it.isNotEmpty() }
    val new = after.split(WHITESPACE).filter { it.isNotEmpty() }
    val oldNorm = old.map(::normToken)
    val newNorm = new.map(::normToken)

    var head = 0
    while (head < old.size && head < new.size && oldNorm[head] == newNorm[head]) head++
    var tail = 0
    while (tail < old.size - head && tail < new.size - head &&
        oldNorm[old.size - 1 - tail] == newNorm[new.size - 1 - tail]
    ) tail++
    val n = old.size - head - tail
    val m = new.size - head - tail
    // Nothing to pair up, or too much changed to pair up honestly.
    if (n == 0 || m == 0 || n.toLong() * m > MAX_CELLS) return emptyList()

    val a = oldNorm.subList(head, head + n)
    val b = newNorm.subList(head, head + m)
    // Longest common subsequence table of the changed middle.
    val table = IntArray((n + 1) * (m + 1))
    fun at(i: Int, j: Int) = i * (m + 1) + j
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            table[at(i, j)] = if (a[i] == b[j]) table[at(i + 1, j + 1)] + 1
            else maxOf(table[at(i + 1, j)], table[at(i, j + 1)])
        }
    }

    val spans = mutableListOf<Pair<String, String>>()
    fun flush(fromI: Int, toI: Int, fromJ: Int, toJ: Int) {
        if (toI > fromI && toJ > fromJ) {
            spans += old.subList(head + fromI, head + toI).joinToString(" ") to
                new.subList(head + fromJ, head + toJ).joinToString(" ")
        }
    }
    var i = 0
    var j = 0
    var spanI = 0
    var spanJ = 0
    while (i < n && j < m) {
        if (a[i] == b[j]) {
            flush(spanI, i, spanJ, j)
            i++
            j++
            spanI = i
            spanJ = j
        } else if (table[at(i + 1, j)] >= table[at(i, j + 1)]) {
            i++
        } else {
            j++
        }
    }
    flush(spanI, n, spanJ, m)
    return spans
}

/** Edits whose changed middle is larger than this many word pairs are not diffed. */
private const val MAX_CELLS = 250_000L

private const val MAX_LEARNED_CHARS = 40

/**
 * Words so common that a rule on them would rewrite ordinary sentences. A correction involving
 * only these is grammar, not a spelling to remember.
 */
private val COMMON_WORDS = (
    "a about after again all also am an and any are as at back be because been before being but by can " +
        "could did do does done don't down even for from get go going got had has have he her here him his " +
        "how i i'm if in into is it it's its just know like make me more my new no not now of off on one " +
        "only or other our out over say see she should so some than that the their them then there these " +
        "they this to too up us use very was we well were what when where which who will with would yes " +
        "you your always ask both come day each every few find first give good last let little long look " +
        "lot many may might most much must need never own people really same such take tell thing things " +
        "think those through time try want way while work year years"
    ).split(' ').toSet()

private fun isCommon(word: String): Boolean = normToken(word).replace('’', '\'') in COMMON_WORDS

private fun stripEdges(text: String): String = clean(text.trim { !it.isLetterOrDigit() })

/**
 * Drops a plural "s" both spellings share, because matching already allows one: "Cerseis" to
 * "SirSays" is the word "Cersei" to "SirSay".
 */
private fun singularPair(heard: String, write: String): Pair<String, String> {
    // A shared possessive ("Cersei's" to "SirSay's") goes the same way.
    fun possessive(w: String): String? = listOf("'s", "’s")
        .firstNotNullOfOrNull { suffix -> if (w.endsWith(suffix)) w.removeSuffix(suffix) else null }
        ?.takeIf { it.isNotEmpty() && !it.contains(' ') }
    val ph = possessive(heard)
    val pw = possessive(write)
    if (ph != null && pw != null) return ph to pw
    fun plural(w: String) = w.length > 3 && w.endsWith('s') && !w.endsWith("ss") && !w.contains(' ')
    return if (plural(heard) && plural(write)) heard.dropLast(1) to write.dropLast(1) else heard to write
}

/**
 * The (heard, write) pair worth learning from one changed span, or null when it is junk: no
 * letters, case or spacing only, too long, or a change of common words.
 */
internal fun candidate(heardRaw: String, writeRaw: String): Pair<String, String>? {
    val heardClean = stripEdges(heardRaw)
    val writeClean = stripEdges(writeRaw)
    fun count(s: String) = s.split(' ').count { it.isNotEmpty() }
    if (heardClean.none { it.isLetter() } || writeClean.none { it.isLetter() }) return null
    val words = 1..Glossary.MAX_LEARNED_WORDS
    if (count(heardClean) !in words || count(writeClean) !in words ||
        heardClean.length > MAX_LEARNED_CHARS || writeClean.length > MAX_LEARNED_CHARS
    ) return null
    if (key(heardClean) == key(writeClean)) return null
    val (heard, write) = singularPair(heardClean, writeClean)
    if (key(heard) == key(write)) return null
    if (heard.split(' ').all(::isCommon)) {
        val single = count(heard) == 1
        // "side say" to "SirSay" is a name; "a lot" to "alot" is not.
        val looksLikeName = write.drop(1).any { it.isUpperCase() || it.isDigit() }
        if (single || !looksLikeName) return null
    }
    return heard to write
}
