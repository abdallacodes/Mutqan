package com.example.mutqan.ui.mushaf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSpreadTest {

    // Pager page n shows Mushaf page n + 1; the two-page book rests on even pager pages: pages 3 and 4 are pager 2 and 3.

    @Test
    fun `at rest on a spread no page takes part in a turn`() {
        for (spread in listOf(0, 2, 4, 300)) {
            val scroll = LeafTurn.spreadScroll(spread.toFloat())
            for (page in spread - 2..spread + 3) assertNull(LeafTurn.partOf(page, scroll, from = spread, landing = true))
        }
    }

    @Test
    fun `going on from a spread turns its left-hand page over onto the right, the next spread's right-hand page on its back`() {
        // From pages 3 and 4 toward 5 and 6, three tenths of the way: 0.6 of the two pages.
        val scroll = LeafTurn.spreadScroll(2.6f)
        val part = { page: Int -> LeafTurn.partOf(page, scroll, from = 2, landing = true) }
        assertEquals(LeafTurn.Role.FRONT, part(3)?.role)
        assertEquals(LeafTurn.Role.BACK, part(4)?.role)
        assertEquals(LeafTurn.Role.BENEATH, part(5)?.role)
        assertEquals(LeafTurn.Role.LANDING, part(2)?.role)
        assertEquals(0.3f, part(3)!!.progress, 0.0001f)
        assertTrue(!part(3)!!.backward)
    }

    @Test
    fun `going back from a spread turns its right-hand page over onto the left`() {
        // From pages 3 and 4 back toward 1 and 2, three tenths of the way.
        val scroll = LeafTurn.spreadScroll(1.4f)
        val part = { page: Int -> LeafTurn.partOf(page, scroll, from = 2, landing = true) }
        assertEquals(LeafTurn.Role.FRONT, part(2)?.role)
        assertEquals(LeafTurn.Role.BACK, part(1)?.role)
        assertEquals(LeafTurn.Role.BENEATH, part(0)?.role)
        assertEquals(LeafTurn.Role.LANDING, part(3)?.role)
        assertEquals(0.3f, part(2)!!.progress, 0.0001f)
        assertTrue(part(2)!!.backward)
    }

    @Test
    fun `a turn let go settles on a spread, the way a fling sends it or else the nearer one`() {
        val fast = 1000f
        // Slow: the nearer spread.
        assertEquals(2, SpreadSnap.target(2.6f, 0f, fast, 603))
        assertEquals(4, SpreadSnap.target(3.2f, 0f, fast, 603))
        // A fling goes its way, even from early in the turn, and back again.
        assertEquals(4, SpreadSnap.target(2.3f, 5000f, fast, 603))
        assertEquals(2, SpreadSnap.target(3.6f, -5000f, fast, 603))
        // Always an even page, never past the last spread or before the first.
        for (i in 0..1206) assertEquals(0, SpreadSnap.target(i / 2f, (i % 3 - 1) * 5000f, fast, 603) % 2)
        assertEquals(602, SpreadSnap.target(602.9f, 5000f, fast, 603))
        assertEquals(0, SpreadSnap.target(0.2f, -5000f, fast, 603))
    }

    @Test
    fun `a leaf let go at the very end of its turn lands there, however fast, and turns no second one`() {
        val fast = 1000f
        // Forward from pager page 8 (Mushaf pages 9 and 10): all the way over the pager is at 10 already, or a hair to
        // either side of it.
        for (at in listOf(9.999f, 10f, 10.001f)) {
            assertEquals(10, SpreadSnap.target(at, 5000f, fast, 603, leaf = 8))
            assertEquals(10, SpreadSnap.target(at, 0f, fast, 603, leaf = 8))
        }
        // Back from 10 the leaf that turns is the same one, the one after spread 8.
        for (at in listOf(8.001f, 8f, 7.999f)) {
            assertEquals(8, SpreadSnap.target(at, -5000f, fast, 603, leaf = 8))
            assertEquals(8, SpreadSnap.target(at, 0f, fast, 603, leaf = 8))
        }
        // Put back where it was taken with a flick, it stays there: the leaf on the other side does not turn instead.
        assertEquals(8, SpreadSnap.target(7.999f, -5000f, fast, 603, leaf = 8))
        assertEquals(10, SpreadSnap.target(10f, 5000f, fast, 603, leaf = 8))
        // Let go slowly before halfway it falls back, past halfway it goes over; a flick goes its way from anywhere.
        assertEquals(8, SpreadSnap.target(8.9f, 0f, fast, 603, leaf = 8))
        assertEquals(10, SpreadSnap.target(9.1f, 0f, fast, 603, leaf = 8))
        assertEquals(10, SpreadSnap.target(8.3f, 5000f, fast, 603, leaf = 8))
        assertEquals(8, SpreadSnap.target(9.7f, -5000f, fast, 603, leaf = 8))
    }

    @Test
    fun `a held turn keeps the point taken under the finger, the whole turn within the book's width`() {
        // A phone held sideways: each half 1212 pixels, the page about 670 wide.
        val spine = 1212f
        val length = 670f
        val eye = LeafCurve.EYE * spine
        // A finger in the page's inner half holds it as if by its middle (see spreadTurnDrag), so from there out.
        for (u in listOf(1f, 0.75f, 0.5f)) {
            // Lying flat, the point is where the finger took it.
            assertEquals(spine - u * length, SpreadDrag.heldX(0f, u, spine, length, eye), 0.01f)
            // Wherever the turn has gone, the finger over the point gives back that turn. (At the very start a point near
            // the middle of the page seems to move out a little as it rises toward the eye, so there the first match is
            // taken; from a quarter of the way it moves only on.)
            for (t in listOf(0.3f, 0.5f, 0.7f)) {
                val x = SpreadDrag.heldX(t, u, spine, length, eye)
                assertEquals(t, SpreadDrag.progressAt(x, u, spine, length, eye), 0.01f)
            }
        }
        // The edge taken at the outer side of the left-hand page and carried across the book has turned it (the edge
        // lands first, the paper by the binding last), not a screen's width as with the pager's drag.
        assertTrue(SpreadDrag.progressAt(spine + length, 1f, spine, length, eye) > 0.75f)
        // A small move at the start already lifts the leaf (the edge hardly moves there, so the turn moves on quickly).
        assertTrue(SpreadDrag.progressAt(spine - length + 20f, 1f, spine, length, eye) > 0.05f)
    }
}
