package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Test

class OpeningsTest {
    private val verses = mapOf(
        // 67:16 and 17, 67:23 and 24, and one like none of them, as they are without the signs.
        1 to "امنتم من في السما ان يخسف بكم الارض فاذا هي تمور",
        2 to "ام امنتم من في السما ان يرسل عليكم حاصبا فستعلمون كيف نذير",
        3 to "قل هو الذي انشاكم وجعل لكم السمع والابصر والافده",
        4 to "قل هو الذي ذراكم في الارض واليه تحشرون",
        5 to "تبرك الذي بيده الملك"
    )
    private val openings = Openings { verses.getValue(it).split(' ') }

    @Test
    fun `the first words that are the same are told`() {
        assertEquals(Openings.Shared(3), openings.shared(3, 4))
        assertEquals(Openings.Shared(3), openings.shared(4, 3))
    }

    @Test
    fun `a little that is odd in one place does not part them`() {
        assertEquals(Openings.Shared(5, odd = 1), openings.shared(1, 2))
        assertEquals("one word more", Openings.Shared(6, odd = 2), openings.shared(2, 1))
    }

    @Test
    fun `most verses share nothing`() {
        for (other in 1..4) assertEquals(Openings.Shared(0), openings.shared(5, other))
        assertEquals(Openings.Shared(0), openings.shared(3, 1))
    }
}
