package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What he recites, and when he says something at a silence. How he judges what is said is in [LessonTest]. */
class SheikhTest {
    // One surah of four verses of 20 words, each with its number after it: 1..20 (21), 22..41 (42), 43..62 (63), 64..83 (84).
    private val ids = WordIds(surahOf = intArrayOf(0, 1, 1, 1, 1), firstWord = intArrayOf(0, 1, 22, 43, 64, 85))

    private fun sheikh(vararg stops: Int, wholeVerses: Boolean = false) = Sheikh(ids, { it in stops }, wholeVerses)

    @Test
    fun `he begins at the start of the verse when it is near`() {
        assertEquals(22..41, sheikh().part(due = 28, turn = 1))
    }

    @Test
    fun `he recites to the next stop, else to the verse's end`() {
        assertEquals(22..34, sheikh(34, 38).part(due = 28, turn = 1))
        assertEquals("the word itself is not all he says", 22..34, sheikh(28, 34).part(due = 28, turn = 1))
    }

    @Test
    fun `far into a verse he begins after a stop, else ten words before`() {
        assertEquals(35..41, sheikh(34).part(due = 39, turn = 1))
        assertEquals(29..41, sheikh().part(due = 39, turn = 1))
        assertEquals("a stop just before the word does not lead to it", 29..41, sheikh(37).part(due = 39, turn = 1))
    }

    @Test
    fun `at a verse's first words he begins in the one before, which leads there`() {
        assertEquals(32..41, sheikh().part(due = 43, turn = 1).let { it.first..41 })
        assertEquals(62, sheikh().part(due = 43, turn = 1).last)
        assertEquals("the first verse has none before it", 1..20, sheikh().part(due = 2, turn = 1))
    }

    @Test
    fun `the second time he begins a verse earlier`() {
        assertEquals(22..62, sheikh().part(due = 55, turn = 2))
        assertEquals(1..20, sheikh().part(due = 9, turn = 2))
    }

    @Test
    fun `a reciter with no times for the words recites whole verses`() {
        assertEquals(43..62, sheikh(57, wholeVerses = true).part(due = 55, turn = 1))
        assertEquals(22..62, sheikh(wholeVerses = true).part(due = 44, turn = 1))
    }

    private fun read(vararg verses: Pair<Int, Int>) = verses.fold(ReciteTake(ids, stays = true)) { t, (ayah, to) ->
        t.hear(Heard.Place(WordAt(1, ayah, 1), WordAt(1, ayah, to)))
    }

    /** What he does while the reader, who has recited [take], says nothing for [seconds]. */
    private fun silent(sheikh: Sheikh, take: ReciteTake, seconds: Int): List<Pair<Long, Sheikh.Act>> {
        sheikh.hear(ReciteTake(ids, stays = true), take, Heard.Time(1_000, 1_000, 0))
        return (1..seconds * 10).mapNotNull { i -> sheikh.hear(take, take, Heard.Time(1_000L + i * 100, 1_000, i * 100L))?.let { i * 100L to it } }
    }

    @Test
    fun `at a silence within a verse he knocks, then recites, and once more from further back`() {
        val said = silent(sheikh(), read(1 to 20, 2 to 8), 9)
        assertEquals(listOf(4_000L to Sheikh.Knock(1), 8_000L to Sheikh.Recite(22..41, due = 30)), said)
    }

    @Test
    fun `between two verses he waits longer`() {
        assertEquals(listOf(7_000L, 12_000L), silent(sheikh(), read(1 to 20), 13).map { it.first })
    }

    @Test
    fun `he says nothing before the reader has begun, nor after the end of the surah`() {
        assertEquals(emptyList<Any>(), silent(sheikh(), ReciteTake(ids, stays = true), 60))
        assertEquals(emptyList<Any>(), silent(sheikh(), read(1 to 20, 2 to 20, 3 to 20, 4 to 20), 60))
    }

    @Test
    fun `he leaves a place alone after he has recited it twice`() {
        val said = silent(sheikh(), read(1 to 20, 2 to 8), 60).map { it.second }
        assertEquals(2, said.count { it is Sheikh.Recite })
        assertEquals(1..41, (said.last() as Sheikh.Recite).words)
    }

    @Test
    fun `asked for the word he recites at once, but there is none after the last`() {
        val time = Heard.Time(1_000, 1_000)
        assertEquals(Sheikh.Recite(22..41, due = 30), sheikh().asked(30, time))
        assertNull(sheikh().asked(ids.end, time))
    }
}
