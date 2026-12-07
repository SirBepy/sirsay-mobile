package com.github.gafiatulin.parakeetflow.bubble

/**
 * The card window, placed so one corner of the card sits exactly on the bubble. All values in px.
 * [margin] is the room around the card for its shadow.
 */
data class CardPlacement(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val onRight: Boolean,
    val growsUp: Boolean
) {
    companion object {
        fun around(
            circleLeft: Int,
            circleTop: Int,
            circleSize: Int,
            screenWidth: Int,
            cardHeight: Int,
            margin: Int,
            minEdge: Int
        ): CardPlacement {
            val circleRight = circleLeft + circleSize
            val circleBottom = circleTop + circleSize
            val onRight = circleLeft + circleSize / 2 >= screenWidth / 2
            val growsUp = circleBottom >= cardHeight
            // The card keeps the bubble's distance from its screen edge on both sides.
            val edge = (if (onRight) screenWidth - circleRight else circleLeft).coerceAtLeast(minEdge)
            val cardWidth = screenWidth - edge * 2
            return CardPlacement(
                x = if (onRight) circleRight - cardWidth - margin else circleLeft - margin,
                y = if (growsUp) circleBottom - cardHeight - margin else circleTop - margin,
                width = cardWidth + margin * 2,
                height = cardHeight + margin * 2,
                onRight = onRight,
                growsUp = growsUp
            )
        }
    }
}
