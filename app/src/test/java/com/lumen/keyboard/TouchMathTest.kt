package com.lumen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchMathTest {

    // A 3x3 grid of 100x100 px keys with 10 px gaps: rows at y 0..100, 110..210, 220..320.
    private fun grid(): List<HitBox> {
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val out = ArrayList<HitBox>()
        for ((r, row) in rows.withIndex()) {
            for ((c, ch) in row.withIndex()) {
                val left = c * 110f
                val top = r * 110f
                out.add(HitBox(left, top, left + 100f, top + 100f, ch))
            }
        }
        return out
    }

    @Test
    fun gapBetweenKeysResolvesToNearestCentre_notDeadSpace() {
        val boxes = grid()
        // x=105 sits in the 10 px gap between q (centre 50) and w (centre 160); closer to q.
        val hit = HitResolver.find(104f, 50f, boxes, emptySet(), bandPx = 7f, maxSnapPx = 72f)
        assertEquals('q', boxes[hit].letter)

        val hit2 = HitResolver.find(106f, 50f, boxes, emptySet(), bandPx = 7f, maxSnapPx = 72f)
        assertEquals('w', boxes[hit2].letter)
    }

    @Test
    fun gapBetweenRowsResolvesToNearestCentre() {
        val boxes = grid()
        // y=104 is in the row gap, closer to the top row (centre 50) than row 2 (centre 160).
        val hit = HitResolver.find(50f, 104f, boxes, emptySet(), bandPx = 7f, maxSnapPx = 72f)
        assertEquals('q', boxes[hit].letter)
    }

    @Test
    fun edgeTapPrefersLikelyNextLetterWithinBand() {
        val boxes = listOf(
            HitBox(0f, 0f, 100f, 100f, 'q'),
            HitBox(100f, 0f, 200f, 100f, 'w')
        )
        // Tap right on the shared edge: equal distance to both centres.
        assertEquals('w', boxes[HitResolver.find(100f, 50f, boxes, setOf('w'), 7f, 72f)].letter)
        assertEquals('q', boxes[HitResolver.find(100f, 50f, boxes, setOf('q'), 7f, 72f)].letter)
        // With no hint, the exact-containing key (second box) wins the tie.
        val plain = HitResolver.find(99.5f, 50f, boxes, emptySet(), 7f, 72f)
        assertEquals('q', boxes[plain].letter)
    }

    @Test
    fun keyCentreIsStableEvenWithLikelyNeighbour() {
        val boxes = listOf(
            HitBox(0f, 0f, 100f, 100f, 'q'),
            HitBox(100f, 0f, 200f, 100f, 'w')
        )
        val hit = HitResolver.find(50f, 50f, boxes, setOf('w'), 7f, 72f)
        assertEquals('q', boxes[hit].letter)
    }

    @Test
    fun tapFarOutsideKeyboardDoesNotRegisterAKey() {
        val boxes = grid()
        val hit = HitResolver.find(5000f, 5000f, boxes, emptySet(), bandPx = 7f, maxSnapPx = 72f)
        assertEquals(-1, hit)
    }

    @Test
    fun slopIgnoresJitter() {
        assertTrue(GestureRules.withinTapSlop(4f, 8f))
        assertTrue(GestureRules.withinTapSlop(8f, 8f))
        assertFalse(GestureRules.withinTapSlop(9f, 8f))
        assertFalse(GestureRules.pastSwipeSlop(8f, 8f))
        assertTrue(GestureRules.pastSwipeSlop(9f, 8f))
    }

    /**
     * Rapid overlapping taps with two thumbs. Pointer IDs are deliberately not indexes
     * (ids 7, 2, 9), mirroring Android's pointer-ID behaviour after a finger lifts.
     * Every tap must register exactly once, in press order, and a new finger landing must
     * settle any still-held pending key before it starts its own action.
     */
    @Test
    fun rapidOverlappingTaps_commitOnceInPressOrder_byPointerId() {
        val registered = mutableListOf<String>()
        val active = LinkedHashMap<Int, String>() // pointer id -> pending (hold-to-commit) key

        fun down(id: Int, key: String) {
            for (older in GestureRules.finalizeOnNewFinger(active.keys.toList())) {
                registered.add(active.remove(older)!!)
            }
            active[id] = key
        }
        fun up(id: Int) {
            // Commit-on-down keys have already fired; a still-pending key commits on release.
            active.remove(id)?.let { registered.add(it) }
        }

        // h (id 7) then e (id 2) overlap; h's pending key commits when e lands, e commits on up.
        down(7, "h")
        down(2, "e")
        up(7)
        up(2)
        // l (id 9) lands while e (id 2) is held; fast overlapping sequence.
        down(2, "l")
        down(9, "o")
        up(9)
        up(2)
        // id 7 reused after lift.
        down(7, "!")
        up(7)

        assertEquals(listOf("h", "e", "l", "o", "!"), registered)
        assertTrue(active.isEmpty())
    }

    @Test
    fun secondFingerLanding_finalizesAllOlderPointersInPressOrder() {
        assertEquals(listOf(7, 2), GestureRules.finalizeOnNewFinger(listOf(7, 2)))
        assertEquals(emptyList<Int>(), GestureRules.finalizeOnNewFinger(emptyList()))
    }
}
