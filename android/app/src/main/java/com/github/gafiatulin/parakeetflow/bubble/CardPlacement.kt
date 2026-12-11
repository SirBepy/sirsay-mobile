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

        /** The full-width card above or below the bubble, as wide as the bubble is far from its edge. */
        fun fullSpan(circleLeft: Int, circleSize: Int, onRight: Boolean, screenWidth: Int, edge: Int): CardSpan {
            val side = (if (onRight) screenWidth - circleLeft - circleSize else circleLeft).coerceAtLeast(edge)
            return CardSpan(side, screenWidth - side * 2)
        }

        /**
         * The card in the bubble's row: from the screen edge to the bubble, or to its controls
         * when they sit beside it ([controlsInset] is their width). Never narrower than [minWidth].
         */
        fun beside(
            circleLeft: Int,
            circleSize: Int,
            onRight: Boolean,
            controlsInset: Int,
            gap: Int,
            screenWidth: Int,
            edge: Int,
            minWidth: Int
        ): CardSpan {
            val left: Int
            val right: Int
            if (onRight) {
                left = edge
                right = circleLeft - controlsInset - gap
            } else {
                left = circleLeft + circleSize + controlsInset + gap
                right = screenWidth - edge
            }
            val width = (right - left).coerceAtLeast(minWidth)
            return CardSpan(if (onRight) right - width else left, width)
        }

        /** Top of a card of [height] centred on the bubble's circle. */
        fun centredTop(circleTop: Int, circleSize: Int, height: Int): Int =
            circleTop + (circleSize - height) / 2
    }
}

/** Where the card sits across the screen: its left edge and width, in px. */
data class CardSpan(val left: Int, val width: Int)
