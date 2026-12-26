package com.github.gafiatulin.parakeetflow.core.util

import java.util.Locale

/**
 * Numbers said as words written as digits: "twenty five" to 25, "three thirty" to 3:30,
 * "nineteen eighty four" to 1984, "five dollars" to $5. It runs in code on the text about to be
 * inserted, because the cleanup model cannot be trusted to keep every word. Rules, and what stays
 * a word: docs/cleanup-rules.md, section "Numbers".
 */
object SpokenNumbers {

    private enum class Kind { UNIT, TEEN, TENS, HUNDRED, SCALE }

    private class Num(val kind: Kind, val value: Long, val ordinal: Boolean = false)

    private val UNITS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
        .withIndex().associate { (i, w) -> w to i }
    private val TEENS = listOf(
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"
    ).withIndex().associate { (i, w) -> w to 10 + i }
    private val TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        .withIndex().associate { (i, w) -> w to 20 + i * 10 }
    private val SCALES = mapOf("thousand" to 1_000L, "million" to 1_000_000L, "billion" to 1_000_000_000L)
    private val ORDINALS: Map<String, Long> = buildMap {
        listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth")
            .forEachIndexed { i, w -> put(w, i + 1L) }
        listOf(
            "tenth", "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth",
            "seventeenth", "eighteenth", "nineteenth"
        ).forEachIndexed { i, w -> put(w, 10L + i) }
        listOf("twentieth", "thirtieth", "fortieth", "fiftieth", "sixtieth", "seventieth", "eightieth", "ninetieth")
            .forEachIndexed { i, w -> put(w, 20L + i * 10) }
        put("hundredth", 100L)
        put("thousandth", 1_000L)
        put("millionth", 1_000_000L)
    }

    private fun num(word: String): Num? {
        UNITS[word]?.let { return Num(Kind.UNIT, it.toLong()) }
        TEENS[word]?.let { return Num(Kind.TEEN, it.toLong()) }
        TENS[word]?.let { return Num(Kind.TENS, it.toLong()) }
        if (word == "hundred") return Num(Kind.HUNDRED, 100)
        SCALES[word]?.let { return Num(Kind.SCALE, it) }
        val ordinal = ORDINALS[word] ?: return null
        val kind = when {
            ordinal < 10 -> Kind.UNIT
            ordinal < 20 -> Kind.TEEN
            ordinal < 100 -> Kind.TENS
            ordinal == 100L -> Kind.HUNDRED
            else -> Kind.SCALE
        }
        return Num(kind, ordinal, ordinal = true)
    }

    // Only these lead a two-part year: 1800s, 1900s and 2000s. "Eleven fifteen" is a time.
    private val YEAR_HEADS = mapOf("eighteen" to 18, "nineteen" to 19, "twenty" to 20)

    private val HOURS = (UNITS.filterValues { it in 1..9 } + TEENS.filterValues { it in 10..12 })

    // A number before one of these is a measure, so even a single digit is written as one.
    private val MEASURES = setOf(
        "percent", "dollar", "dollars", "buck", "bucks", "euro", "euros", "cent", "cents", "pound", "pounds",
        "km", "kilometer", "kilometers", "kilometre", "kilometres", "mile", "miles", "meter", "meters",
        "metre", "metres", "cm", "centimeter", "centimeters", "centimetre", "centimetres", "mm",
        "kg", "kilo", "kilos", "kilogram", "kilograms", "gram", "grams", "liter", "liters", "litre", "litres",
        "ml", "degree", "degrees", "inch", "inches", "foot", "feet", "gb", "mb", "tb", "gigabyte",
        "gigabytes", "megabyte", "megabytes", "terabyte", "terabytes", "mph", "kph"
    )

    // After one of these a time reading is wrong: "two fifteen minute breaks" are not at 2:15.
    private val DURATIONS = setOf(
        "second", "seconds", "minute", "minutes", "hour", "hours", "day", "days", "week", "weeks",
        "month", "months", "year", "years"
    )

    // A single digit after one of these is a label: "page 5", "version 2". Not "number" or
    // "figure": "my number one fan" and "figure one out" are words.
    private val LABELS = setOf(
        "page", "pages", "chapter", "version", "step", "level", "room", "gate", "episode",
        "season", "section", "platform", "track", "verse", "grade", "channel", "floor"
    )

    private val MONTHS = setOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september",
        "october", "november", "december"
    )

    // "The nineteen nineties", "two hundreds": a number word in a plural stays words.
    private val PLURALS = setOf(
        "tens", "teens", "twenties", "thirties", "forties", "fifties", "sixties", "seventies",
        "eighties", "nineties", "hundreds", "thousands", "millions", "billions"
    )

    private val WORD = Regex("""[A-Za-z]+(?:['’][A-Za-z]+)*""")
    private val JOIN = Regex("""^(?: +|-)$""")
    private val SPACES = Regex("""^ +$""")
    private val AM_PM = Regex("""^ ?[ap]\.? ?m\.?(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val ROUND_THE_CLOCK = Regex("""\btwenty[- ]four[- ]seven\b""", RegexOption.IGNORE_CASE)

    // On the digits, whether they were spoken as words or the recognizer wrote them.
    private val MONEY = Regex(
        """(?<![\w$€£.,])(\d[\d,]*(?:\.\d+)?)((?: (?:million|billion))?) (dollars?|bucks?|euros?)(?![\w'’])""",
        RegexOption.IGNORE_CASE
    )
    private val CENTS = Regex("""([$€]\d+) and (\d{1,2}) cents?(?![\w'’])""", RegexOption.IGNORE_CASE)
    private val PERCENT = Regex("""(?<![\w.,])(\d[\d,]*(?:\.\d+)?) ?(?:percent|per cent)(?![\w'’])""", RegexOption.IGNORE_CASE)

    fun format(text: String): String {
        val round = ROUND_THE_CLOCK.replace(text, "24/7")
        val words = WORD.findAll(round)
            .map { Word(it.range.first, it.range.last + 1, it.value.lowercase().replace('’', '\'')) }
            .toList()
        val reader = Reader(round, words)
        val out = StringBuilder()
        var copied = 0
        var i = 0
        while (i < words.size) {
            val found = reader.match(i)
            if (found == null) {
                i++
                continue
            }
            out.append(round, copied, words[i].start).append(found.digits)
            copied = words[found.next - 1].end
            i = found.next
        }
        out.append(round, copied, round.length)
        return signs(out.toString())
    }

    private fun signs(text: String): String {
        val money = MONEY.replace(text) { m ->
            val sign = if (m.groupValues[3].lowercase().startsWith("euro")) "€" else "$"
            "$sign${m.groupValues[1]}${m.groupValues[2]}"
        }
        val cents = CENTS.replace(money) { m -> "${m.groupValues[1]}.${m.groupValues[2].padStart(2, '0')}" }
        return PERCENT.replace(cents) { m -> "${m.groupValues[1]}%" }
    }

    private class Word(val start: Int, val end: Int, val lower: String)

    /** [digits] replaces the words from the match's first up to, not including, word [next]. */
    private class Found(val digits: String, val next: Int)

    private class Two(val value: Int, val padded: Boolean, val next: Int)

    private class Reader(val text: String, val words: List<Word>) {
        val n = words.size

        fun lower(k: Int) = words[k].lower
        fun raw(k: Int) = text.substring(words[k].start, words[k].end)
        private fun gap(k: Int) = text.substring(words[k].end, words[k + 1].start)

        /** Word [k] and the next one belong to one number: only spaces or one hyphen between them. */
        fun joined(k: Int) = k + 1 < n && JOIN.matches(gap(k))
        fun spaced(k: Int) = k + 1 < n && SPACES.matches(gap(k))
        fun before(i: Int) = if (i > 0 && spaced(i - 1)) lower(i - 1) else null

        fun match(i: Int): Found? {
            val w = lower(i)
            if (w != "a" && num(w) == null) return null
            return year(i) ?: time(i) ?: digitRun(i) ?: cardinal(i)
        }

        /** A number word straight after word [k] would make the match part of a longer number. */
        private fun continues(k: Int) = joined(k) && (num(lower(k + 1)) != null || lower(k + 1) in PLURALS)

        /**
         * A measure follows word [k], and "am" or "pm" counts too. [asTime] checks a time or a year
         * instead: a hyphen links the measure as well ("three twenty-dollar bills"), and am or pm
         * belongs to the time.
         */
        private fun measured(k: Int, asTime: Boolean = false): Boolean {
            val linked = if (asTime) joined(k) else spaced(k)
            if (linked && (lower(k + 1) in MEASURES || lower(k + 1) == "per" && spaced(k + 1) && lower(k + 2) == "cent")) {
                return true
            }
            return !asTime && AM_PM.containsMatchIn(text.substring(words[k].end))
        }

        private fun unitAt(k: Int): Int? = if (k < n) UNITS[lower(k)]?.takeIf { it in 1..9 } else null

        /** 10 to 99 said as one or two words, or "oh five" for 05. */
        private fun twoDigits(j: Int): Two? {
            if (j >= n) return null
            val w = lower(j)
            TEENS[w]?.let { return Two(it, padded = false, next = j + 1) }
            TENS[w]?.let { tens ->
                val unit = if (joined(j)) unitAt(j + 1) else null
                return if (unit != null) Two(tens + unit, false, j + 2) else Two(tens, false, j + 1)
            }
            if ((w == "oh" || w == "o") && joined(j)) {
                unitAt(j + 1)?.let { return Two(it, padded = true, next = j + 2) }
            }
            return null
        }

        private fun year(i: Int): Found? {
            val head = YEAR_HEADS[lower(i)] ?: return null
            if (!joined(i)) return null
            // "Ten twenty thirty" is a list, not 10 and 2030; "May third nineteen ninety" is a date.
            if (i > 0 && joined(i - 1) && num(lower(i - 1))?.ordinal == false) return null
            val tail = twoDigits(i + 1) ?: return null
            val last = tail.next - 1
            if (continues(last) || measured(last, asTime = true)) return null
            return Found("$head${tail.value.toString().padStart(2, '0')}", tail.next)
        }

        private fun time(i: Int): Found? {
            val hour = HOURS[lower(i)] ?: return null
            if (!joined(i)) return null
            if (lower(i + 1) == "o'clock") return Found("$hour", i + 1)
            val minutes = twoDigits(i + 1) ?: return null
            if (!minutes.padded && minutes.value !in 10..59) return null
            val last = minutes.next - 1
            if (continues(last) || measured(last, asTime = true)) return null
            if (joined(last) && lower(last + 1) in DURATIONS) return null
            return Found("$hour:${minutes.value.toString().padStart(2, '0')}", minutes.next)
        }

        /** Three or more single digits in a row, like a phone number or a code: "nine one one". */
        private fun digitRun(i: Int): Found? {
            val digits = StringBuilder()
            var j = i
            while (j < n && (j == i || joined(j - 1))) {
                val w = lower(j)
                val digit = UNITS[w] ?: if (j > i && (w == "oh" || w == "o")) 0 else null
                if (digit == null || num(w)?.ordinal == true) break
                digits.append(digit)
                j++
            }
            if (j - i < 3 || continues(j - 1)) return null
            return Found(digits.toString(), j)
        }

        private fun cardinal(i: Int): Found? {
            var j = i
            var total = 0L
            var group = 0L
            var last: Kind? = null
            var lastScale = Long.MAX_VALUE
            var ordinal = false
            var ledByA = false
            if (lower(i) == "a") {
                if (!spaced(i) || !(lower(i + 1) == "hundred" || lower(i + 1) in SCALES)) return null
                group = 1
                last = Kind.UNIT
                ledByA = true
                j = i + 1
            }
            while (j < n) {
                if (j > i && !joined(j - 1)) break
                val w = lower(j)
                if (w == "and") {
                    val next = if (spaced(j)) num(lower(j + 1)) else null
                    val small = next != null && next.kind in setOf(Kind.UNIT, Kind.TEEN, Kind.TENS) && lower(j + 1) != "zero"
                    if ((last == Kind.HUNDRED || last == Kind.SCALE) && small) {
                        j++
                        continue
                    }
                    break
                }
                val word = num(w) ?: break
                if (w == "zero" && j > i) break
                val fits = when (word.kind) {
                    Kind.UNIT -> last == null || last == Kind.TENS || last == Kind.HUNDRED || last == Kind.SCALE
                    Kind.TEEN, Kind.TENS -> last == null || last == Kind.HUNDRED || last == Kind.SCALE
                    Kind.HUNDRED -> (last == Kind.UNIT || last == Kind.TEEN) && group in 1..99
                    Kind.SCALE -> last != null && last != Kind.SCALE && group > 0 && word.value < lastScale
                }
                if (!fits) break
                // "A thirty second clip" is 30 seconds long; "the twenty second" is a date.
                if (w == "second" && j > i && before(i) != "the" && before(i) !in MONTHS &&
                    !(spaced(j) && lower(j + 1) == "of")
                ) break
                when (word.kind) {
                    Kind.UNIT, Kind.TEEN, Kind.TENS -> group += word.value
                    Kind.HUNDRED -> group *= 100
                    Kind.SCALE -> {
                        total += group * word.value
                        group = 0
                        lastScale = word.value
                    }
                }
                last = word.kind
                j++
                if (word.ordinal) {
                    ordinal = true
                    break
                }
            }
            val used = j - i
            if (used == 0 || ledByA && used == 1) return null
            if (continues(j - 1) && lower(j) in PLURALS) return null
            val value = total + group

            if (!ordinal && spaced(j - 1) && lower(j) == "point") {
                val fraction = StringBuilder()
                var k = j + 1
                while (k < n && joined(k - 1)) {
                    val digit = UNITS[lower(k)] ?: if (lower(k) == "oh") 0 else null
                    if (digit == null || num(lower(k))?.ordinal == true) break
                    fraction.append(digit)
                    k++
                }
                if (fraction.isNotEmpty()) {
                    val decimal = "$value.$fraction"
                    if (spaced(k - 1) && (lower(k) == "million" || lower(k) == "billion")) {
                        return Found("$decimal ${raw(k)}", k + 1)
                    }
                    return Found(decimal, k)
                }
            }

            val single = used == 1
            if (ordinal) {
                val keep = ledByA ||
                    single && (value < 10 || before(i) != "the" && before(i) !in MONTHS)
                return if (keep) null else Found("$value${suffix(value)}", j)
            }
            val forced = measured(j - 1) || single && before(i) in LABELS
            if (!forced && (single && value < 10 || ledByA && used == 2)) return null
            // "Two million" reads better than 2,000,000.
            if (group == 0L && lastScale >= 1_000_000L && last == Kind.SCALE) {
                return Found("${total / lastScale} ${raw(j - 1)}", j)
            }
            return Found(grouped(value), j)
        }
    }

    private fun grouped(value: Long): String =
        if (value >= 10_000) String.format(Locale.US, "%,d", value) else value.toString()

    private fun suffix(value: Long): String = when {
        value % 100 in 11..13 -> "th"
        value % 10 == 1L -> "st"
        value % 10 == 2L -> "nd"
        value % 10 == 3L -> "rd"
        else -> "th"
    }
}
