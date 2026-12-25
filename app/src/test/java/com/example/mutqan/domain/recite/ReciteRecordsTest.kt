package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReciteRecordsTest {
    // As in ReciteTakeTest: 1:1 = 1..3 (4), 1:2 = 5..6 (7), 2:1 = 8..11 (12), 2:2 = 13..15 (16), 2:3 = 17..21 (22), 2:4 = 23..26 (27).
    private val ids = WordIds(surahOf = intArrayOf(0, 1, 1, 2, 2, 2, 2), firstWord = intArrayOf(0, 1, 5, 8, 13, 17, 23, 28))

    private fun place(surah: Int, ayah: Int, from: Int, to: Int = from) = Heard.Place(WordAt(surah, ayah, from), WordAt(surah, ayah, to))

    private fun doubt(at: WordAt, over: Boolean = false, kind: ReviewKind = ReviewKind.OTHER) =
        Heard.Doubt("a$at", kind, at, sure = !over, over = over)

    private fun log(vararg heard: Heard) = ReciteLog(ids).also { log ->
        heard.fold(ReciteTake(ids)) { t, h -> t.hear(h).also(log::follow) }
    }

    private fun noted(first: Int, last: Int = first, kind: ReviewKind = ReviewKind.OTHER, putRight: Boolean = false) =
        NotedPlace(ReviewItem(kind, first, last), putRight)

    private fun mistake(first: Int, last: Int = first, times: Int = 1, correctedAt: Long = 0, id: Int = first) =
        Mistake(ReviewKind.OTHER, first, last, times, firstAt = 100, lastAt = 100, correctedAt = correctedAt, id = id)

    @Test
    fun `a mark put right on the way is kept, and said to be so`() {
        val log = log(place(1, 1, 1, 3), doubt(WordAt(1, 1, 2)), doubt(WordAt(1, 1, 2), over = true))
        assertEquals(listOf(noted(2, putRight = true)), log.places())
    }

    @Test
    fun `a mark that stays is not put right`() {
        assertEquals(listOf(noted(2)), log(place(1, 1, 1, 3), doubt(WordAt(1, 1, 2))).places())
    }

    @Test
    fun `a mark that went without its word being said was none`() {
        val at = WordAt(1, 2, 1)
        assertEquals(emptyList<NotedPlace>(), log(place(1, 1, 1, 3), doubt(at), doubt(at, over = true)).places())
    }

    @Test
    fun `the verses recited are passages, a verse or two passed over not parting them`() {
        assertEquals(listOf(1..1), log(place(1, 1, 1, 3)).passages())
        assertEquals(listOf(1..3), log(place(1, 1, 1, 3), place(2, 1, 1), place(2, 1, 1, 2)).passages())
    }

    @Test
    fun `a verse uncovered by hand is not said from memory`() {
        val log = log(place(1, 1, 1, 3), place(1, 2, 1, 2))
        log.shownByHand(1)
        assertFalse(log.saidFromMemory(2))
        assertTrue("another verse is", log.saidFromMemory(5))
        assertTrue("a verse's number always is", log.saidFromMemory(4))
        assertFalse("a word not heard is not", log.saidFromMemory(8))
    }

    @Test
    fun `a new mistake is open and counted once`() {
        assertEquals(
            listOf(Mistake(ReviewKind.MISSED, 5, 6, times = 1, firstAt = 200, lastAt = 200)),
            MistakeBook.after(emptyList(), listOf(noted(5, 6, ReviewKind.MISSED)), 200) { true }
        )
    }

    @Test
    fun `a mistake whose words are said without it is corrected`() {
        val kept = listOf(mistake(2), mistake(9))
        assertEquals(listOf(mistake(2).copy(correctedAt = 200)), MistakeBook.after(kept, emptyList(), 200) { it < 5 })
    }

    @Test
    fun `a passage is corrected only once all of it is said`() {
        val kept = listOf(mistake(5, 9))
        assertTrue(MistakeBook.after(kept, emptyList(), 200) { it < 9 }.isEmpty())
        assertEquals(200L, MistakeBook.after(kept, emptyList(), 200) { it < 10 }.single().correctedAt)
    }

    @Test
    fun `made again it counts once more, also when put right at once, and one corrected is open again`() {
        val again = MistakeBook.after(listOf(mistake(2, correctedAt = 150)), listOf(noted(2, putRight = true)), 200) { true }.single()
        assertEquals(mistake(2, times = 2).copy(lastAt = 200), again)
        assertFalse(again.isCorrected)
    }

    @Test
    fun `the same slip marked a word late is the same mistake`() {
        val after = MistakeBook.after(listOf(mistake(2)), listOf(noted(3)), 200) { true }
        assertEquals(listOf(mistake(3, times = 2, id = 2).copy(lastAt = 200)), after)
    }

    @Test
    fun `two mistakes side by side stay two`() {
        val after = MistakeBook.after(listOf(mistake(2), mistake(3)), listOf(noted(2), noted(3)), 200) { true }
        assertEquals(listOf(2 to 2, 3 to 2), after.map { it.firstWordId to it.times })
    }

    @Test
    fun `a mistake within a passage left out is not corrected`() {
        val after = MistakeBook.after(listOf(mistake(9)), listOf(noted(8, 11, ReviewKind.MISSED)), 200) { true }
        assertEquals("only the passage is new", listOf(8), after.map { it.firstWordId })
    }

    @Test
    fun `one corrected before stays as it was`() {
        assertTrue(MistakeBook.after(listOf(mistake(2, correctedAt = 150)), emptyList(), 200) { true }.isEmpty())
    }

    @Test
    fun `what is stored is read back, and what cannot be read is left out`() {
        val passages = listOf(1..7, 20..20)
        assertEquals(passages, ReciteCodec.passages(ReciteCodec.passages(passages)))
        val places = listOf(noted(5, 6, ReviewKind.MISSED), noted(9, putRight = true), noted(12, kind = ReviewKind.EXTRA))
        assertEquals(places, ReciteCodec.places(ReciteCodec.places(places)))
        assertTrue(ReciteCodec.passages("").isEmpty())
        assertTrue(ReciteCodec.places("").isEmpty())
        assertEquals(listOf(3..4), ReciteCodec.passages("x,9-2,3-4,0-5"))
        assertEquals(listOf(noted(9)), ReciteCodec.places("7:1:1:0,1:9:9:0,1:9"))
    }

    /** What is in the history once [place], noted in the recitation begun at 200, has been settled. */
    private fun settled(before: List<Mistake>, place: NotedPlace, slip: Boolean?, isKept: Boolean = true): List<Mistake> {
        val after = if (isKept) MistakeBook.after(before, listOf(place), 200) { false } else emptyList()
        val kept = before.map { m -> after.firstOrNull { it.id == m.id } ?: m } + after.filter { it.id == 0 }.map { it.copy(id = 50) }
        val change = MistakeBook.settled(kept, before, place.item, 200, slip)
        return kept.filter { it != change.gone && it.id != change.put?.id } + listOfNotNull(change.put)
    }

    @Test
    fun `a place read right after all is no mistake`() {
        assertEquals("a new one goes", emptyList<Mistake>(), settled(emptyList(), noted(9), slip = false))
        val open = mistake(9, id = 3)
        assertEquals("an old one was corrected", listOf(open.copy(correctedAt = 200)), settled(listOf(open), noted(9), slip = false))
        assertEquals("also marked a word aside", listOf(open.copy(correctedAt = 200)), settled(listOf(open), noted(10), slip = false))
        val corrected = open.copy(correctedAt = 150)
        assertEquals("and one corrected before is so again", listOf(corrected), settled(listOf(corrected), noted(9), slip = false))
        assertEquals("others stay", listOf(mistake(20)), settled(listOf(mistake(20)), noted(9), slip = false))
    }

    @Test
    fun `a place that was a slip counts once, however often that is said`() {
        val new = Mistake(ReviewKind.OTHER, 9, 9, times = 1, firstAt = 200, lastAt = 200)
        assertEquals(listOf(new.copy(id = 50)), settled(emptyList(), noted(9), slip = true))
        assertEquals("one that was not kept yet", listOf(new), settled(emptyList(), noted(9), slip = true, isKept = false))
        val open = mistake(9, times = 2, id = 3)
        assertEquals(listOf(open.copy(times = 3, lastAt = 200)), settled(listOf(open), noted(9), slip = true))
    }

    @Test
    fun `a place not kept is as before once the reader takes their word back`() {
        val open = mistake(9, id = 3)
        assertEquals(listOf(open), settled(listOf(open), noted(9), slip = null, isKept = false))
        assertEquals(emptyList<Mistake>(), settled(emptyList(), noted(9), slip = null, isKept = false))
    }

    @Test
    fun `a mistake taken out of the history meanwhile does not come back for being read right`() {
        val change = MistakeBook.settled(emptyList(), listOf(mistake(9)), ReviewItem(ReviewKind.OTHER, 9, 9), 200, slip = false)
        assertEquals(null, change.put)
        assertEquals(null, change.gone)
    }
}
