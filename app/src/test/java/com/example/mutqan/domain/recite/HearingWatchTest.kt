package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Test

class HearingWatchTest {
    private val watch = HearingWatch()

    @Test
    fun `a page that hears nothing says so, unless the reader has been heard`() {
        assertEquals("they may be thinking", Hearing.FINE, watch.hear(7_900, 0, at = 0))
        assertEquals(Hearing.NO_VOICE, watch.hear(8_000, 200, at = 0))
        assertEquals(Hearing.FINE, watch.hear(9_000, 1_000, at = 0))
        assertEquals("a silence later on is theirs", Hearing.FINE, watch.hear(60_000, 1_000, at = 5))
    }

    @Test
    fun `a voice without a word that can be placed is told of, and a new word ends it`() {
        assertEquals(Hearing.FINE, watch.hear(9_000, 7_900, at = 0))
        assertEquals(Hearing.NO_PLACE, watch.hear(9_100, 8_000, at = 0))
        assertEquals(Hearing.FINE, watch.hear(9_200, 8_100, at = 13))
        assertEquals("a long madd", Hearing.FINE, watch.hear(21_000, 20_000, at = 13))
        assertEquals(Hearing.NO_PLACE, watch.hear(21_100, 20_100, at = 13))
        assertEquals(Hearing.FINE, watch.hear(21_200, 20_200, at = 14))
    }
}
