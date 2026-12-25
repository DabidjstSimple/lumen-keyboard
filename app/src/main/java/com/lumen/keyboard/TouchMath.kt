package com.lumen.keyboard

import kotlin.math.sqrt

/** A key's touch area in view pixels, plus the lowercase letter it types (if any). */
data class HitBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val letter: Char = '\u0000'
) {
    val cx: Float get() = (left + right) / 2f
    val cy: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom

    fun centerDistance(x: Float, y: Float): Float {
        val dx = x - cx
        val dy = y - cy
        return sqrt(dx * dx + dy * dy)
    }
}

/** Pure multi-touch rules shared by the keyboard view and its JVM tests. */
object GestureRules {

    /**
     * Pointer IDs that must be settled/committed, in press order, when a new finger lands.
     * The active list is expected in press order (older fingers first).
     */
    fun finalizeOnNewFinger(activeInPressOrder: List<Int>): List<Int> = activeInPressOrder.toList()

    /** True while movement is still within the tap slop and must not cancel/switch the key. */
    fun withinTapSlop(movedPx: Float, slopPx: Float): Boolean = movedPx <= slopPx

    /** True once a finger has moved far enough past the slop to count as a swipe. */
    fun pastSwipeSlop(movedPx: Float, slopPx: Float): Boolean = movedPx > slopPx
}

/**
 * Pure key hit-resolution rules used by the keyboard. Kept free of Android types so the
 * edge-case behaviour can be unit tested on the JVM.
 *
 * - There are no dead gaps: a tap between keys resolves to the key with the nearest centre.
 * - An ambiguous tap near a key edge resolves to the nearest centre, and when two keys are
 *   almost equally close the key whose letter is likely to come next wins.
 */
object HitResolver {

    fun find(
        x: Float,
        y: Float,
        boxes: List<HitBox>,
        likelyLetters: Set<Char>,
        bandPx: Float,
        maxSnapPx: Float
    ): Int {
        if (boxes.isEmpty()) return -1

        var nearest = -1
        var nearestDist = Float.MAX_VALUE
        var exact = -1
        for (i in boxes.indices) {
            val b = boxes[i]
            val d = b.centerDistance(x, y)
            if (d < nearestDist) {
                nearestDist = d
                nearest = i
            }
            if (b.contains(x, y)) exact = i
        }

        // Far outside the key grid: do not invent a key press.
        if (exact < 0 && nearestDist > maxSnapPx) return -1

        val limit = nearestDist + bandPx
        var bestLikely = -1
        var bestLikelyDist = Float.MAX_VALUE
        var bestAny = -1
        var bestAnyDist = Float.MAX_VALUE
        for (i in boxes.indices) {
            val b = boxes[i]
            val d = b.centerDistance(x, y)
            if (exact >= 0 || d <= maxSnapPx) {
                if (d < bestAnyDist) {
                    bestAnyDist = d
                    bestAny = i
                }
                if (d <= limit && b.letter in likelyLetters && d < bestLikelyDist) {
                    bestLikelyDist = d
                    bestLikely = i
                }
            }
        }
        return when {
            bestLikely >= 0 -> bestLikely
            bestAny >= 0 -> bestAny
            else -> nearest
        }
    }
}
