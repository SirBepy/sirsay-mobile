package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.util.SpokenNumbers
import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenNumbersTest {

    private fun check(vararg cases: Pair<String, String>) = cases.forEach { (spoken, written) ->
        assertEquals(spoken, written, SpokenNumbers.format(spoken))
    }

    @Test
    fun `numbers of ten and more are written as digits`() = check(
        "We need twenty five chairs." to "We need 25 chairs.",
        "Twenty-five people came." to "25 people came.",
        "one hundred and two" to "102",
        "It costs three hundred." to "It costs 300.",
        "I told you ten times" to "I told you 10 times",
        "eleven" to "11",
        "two thousand five hundred" to "2500",
        "twelve thousand" to "12,000",
        "one hundred twenty three thousand four hundred fifty six" to "123,456",
        "two million people" to "2 million people",
        "a hundred and fifty" to "150",
        "a hundred thousand" to "100,000",
        "nineteen hundred" to "1900"
    )

    @Test
    fun `times`() = check(
        "See you at three thirty." to "See you at 3:30.",
        "ten forty five pm" to "10:45 pm",
        "five oh five" to "5:05",
        "twelve fifteen" to "12:15",
        "at five o'clock" to "at 5 o'clock",
        "at five pm" to "at 5 pm",
        "at seven a.m." to "at 7 a.m.",
        "three-thirty" to "3:30"
    )

    @Test
    fun `years`() = check(
        "In nineteen eighty four." to "In 1984.",
        "twenty twenty five" to "2025",
        "twenty ten" to "2010",
        "nineteen oh five" to "1905",
        "two thousand and five" to "2005",
        "two thousand and twenty four" to "2024",
        "May third nineteen ninety" to "May third 1990"
    )

    @Test
    fun `prices and percentages`() = check(
        "twenty five dollars" to "$25",
        "five dollars" to "$5",
        "five dollars and fifty cents" to "$5.50",
        "twenty euros" to "€20",
        "fifty cents" to "50 cents",
        "fifty percent" to "50%",
        "a hundred percent sure" to "100% sure",
        "two million dollars" to "$2 million",
        "one point five million dollars" to "$1.5 million",
        "It was 25 dollars." to "It was $25.",
        "about 30 percent" to "about 30%"
    )

    @Test
    fun `decimals, ordinals, labels and digit runs`() = check(
        "three point one four" to "3.14",
        "version two point one" to "version 2.1",
        "on the twenty first" to "on the 21st",
        "May twenty fifth" to "May 25th",
        "the twenty second of May" to "the 22nd of May",
        "the twenty third" to "the 23rd",
        "May twenty second" to "May 22nd",
        "the eleventh" to "the 11th",
        "the twelfth" to "the 12th",
        "one hundred and first" to "101st",
        "page five" to "page 5",
        "five km" to "5 km",
        "call nine one one" to "call 911",
        "my code is four two seven nine" to "my code is 4279",
        "open twenty four seven" to "open 24/7"
    )

    @Test
    fun `small numbers and idioms stay words`() = check(
        "one of the best" to "one of the best",
        "a couple of things" to "a couple of things",
        "no one came" to "no one came",
        "I have two cats" to "I have two cats",
        "two or three" to "two or three",
        "at one point" to "at one point",
        "the first one" to "the first one",
        "first buy milk" to "first buy milk",
        "a hundred times" to "a hundred times",
        "a thousand thanks" to "a thousand thanks",
        "hundreds of people" to "hundreds of people",
        "the nineteen nineties" to "the nineteen nineties",
        "a tenth of it" to "a tenth of it",
        "one-on-one" to "one-on-one",
        "a five-year plan" to "a five-year plan",
        "someone and anyone" to "someone and anyone",
        "my number one fan" to "my number one fan",
        "I can't figure one out" to "I can't figure one out"
    )

    @Test
    fun `a punctuated list stays apart`() = check(
        "five, six, seven" to "five, six, seven",
        "ten, twenty, thirty" to "10, 20, 30",
        "ten twenty thirty" to "10 20 30"
    )

    @Test
    fun `a duration is not read as a time`() = check(
        "a thirty second clip" to "a 30 second clip",
        "two fifteen minute breaks" to "two 15 minute breaks",
        "two fifteen-minute breaks" to "two 15-minute breaks",
        "three twenty-dollar bills" to "three 20-dollar bills"
    )

    @Test
    fun `applying twice gives the same text`() {
        val once = SpokenNumbers.format("At three thirty I paid twenty five dollars, fifty percent off, in twenty twenty five.")
        assertEquals("At 3:30 I paid $25, 50% off, in 2025.", once)
        assertEquals(once, SpokenNumbers.format(once))
    }
}
