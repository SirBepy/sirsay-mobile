package com.github.gafiatulin.parakeetflow.bubble

/** The dictation card sits above the bubble, or below it when there is no room above. In px. */
data class CardPlacement(val top: Int, val growsUp: Boolean) {
    companion object {
        /**
         * [tallest] is the most the card will grow to; it picks the side, so a card that
         * grows after recording stops does not jump across the bubble.
         */
        fun around(
            circleTop: Int,
            circleBottom: Int,
            height: Int,
            tallest: Int,
            gap: Int,
            minTop: Int
        ): CardPlacement =
            if (circleTop - gap - tallest >= minTop) {
                CardPlacement(circleTop - gap - height, growsUp = true)
            } else {
                CardPlacement(circleBottom + gap, growsUp = false)
            }
    }
}
