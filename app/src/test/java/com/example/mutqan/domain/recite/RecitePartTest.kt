package com.example.mutqan.domain.recite

import com.example.mutqan.domain.MistakeTag
import com.example.mutqan.domain.RecallOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One place recited again on its own, and a recitation taken as a revision of its pages. */
class RecitePartTest {
    // As in ReciteTakeTest: 1:1 = 1..3 (4), 1:2 = 5..6 (7), 2:1 = 8..11 (12), 2:2 = 13..15 (16), 2:3 = 17..21 (22), 2:4 = 23..26 (27).
    private val ids = WordIds(surahOf = intArrayOf(0, 1, 1, 2, 2, 2, 2), firstWord = intArrayOf(0, 1, 5, 8, 13, 17, 23, 28))

    private fun item(first: Int, last: Int = first) = ReviewItem(ReviewKind.OTHER, first, last)

    private fun place(ayah: Int, from: Int, to: Int = from) = Heard.Place(WordAt(2, ayah, from), WordAt(2, ayah, to))

    private fun time(ms: Long, quietMs: Long = 0) = Heard.Time(ms, 0, quietMs)

    @Test
    fun `a place is recited again from four words before it, also of the verse before`() {
        assertEquals(RecitePart(17 until 21, 21, 21), RecitePart.around(item(21), ids))
        assertEquals("the number of the verse before is no word", RecitePart(13 until 18, 18, 19), RecitePart.around(item(18, 19), ids))
        assertEquals("not of the surah before", RecitePart(8 until 10, 10, 10), RecitePart.around(item(10), ids))
        assertTrue("the surah's first word", RecitePart.around(item(8), ids).cue.isEmpty())
        assertTrue("the first of all", RecitePart.around(item(1), ids).cue.isEmpty())
    }

    @Test
    fun `the words shown are not recited, and the next one is due`() {
        val cue = 13 until 18
        val take = ReciteTake(ids, cue)
        assertEquals(17, take.at)
        assertEquals("the word itself, and at once", 18, take.hear(place(3, 2)).at)
        assertEquals("nothing before it is missed", emptyList<ReviewItem>(), take.hear(Heard.Doubt("a", ReviewKind.MISSED, WordAt(2, 1, 2), sure = true, over = false)).review)
        assertEquals("said from the words shown on", 18, take.hear(place(3, 1)).hear(place(3, 1, 2)).at)
        val log = ReciteLog(ids, cue).also { it.follow(take.hear(place(3, 2))) }
        assertEquals(1, log.words)
        assertFalse(log.saidFromMemory(17))
        assertTrue(log.isRight(item(18)))
        assertFalse("not all of it", log.isRight(item(18, 19)))
        val wrong = take.hear(place(1, 2)).hear(time(1000)).hear(time(3000))
        assertEquals("another word said there", listOf(18), wrong.review.map { it.firstWordId })
        log.follow(wrong)
        log.follow(wrong.hear(place(3, 2)))
        assertFalse("put right a moment later is not right", log.isRight(item(18)))
    }

    @Test
    fun `it is over two words after the place, or at a pause`() {
        val part = RecitePart.around(item(18), ids)
        val at = ReciteTake(ids, part.cue).hear(place(3, 2)).hear(time(100))
        assertFalse("the word is not finished", part.isOver(at, ids, 0))
        val next = at.hear(place(3, 2, 4))
        assertFalse(part.isOver(next, ids, 0))
        assertTrue(part.isOver(next.hear(place(3, 2, 5)), ids, 0))
        assertFalse(part.isOver(next, ids, 1400))
        assertTrue(part.isOver(next, ids, 1500))
        val last = RecitePart.around(item(21), ids)
        assertTrue("a verse's last word, once finished", last.isOver(ReciteTake(ids, last.cue).hear(place(3, 5)).hear(time(600, quietMs = 600)), ids, 600))
    }

    @Test
    fun `it is over when the reader has gone on for long without the word`() {
        val part = RecitePart.around(item(9), ids)
        val past = ReciteTake(ids, part.cue).hear(Heard.Place(WordAt(2, 1, 3), WordAt(2, 3, 3)))
        assertFalse(part.isOver(past, ids, 5000))
        assertTrue(part.isOver(past.hear(Heard.Place(WordAt(2, 1, 3), WordAt(2, 4, 2))), ids, 0))
    }

    @Test
    fun `at the end a gap just seen is tinted, and a word never come to is not`() {
        val gap = ReciteTake(ids).hear(place(1, 1)).hear(place(1, 3)).hear(place(1, 3, 4))
        assertTrue(gap.review.isEmpty())
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 9, 9, Certainty.PASSING)), gap.ended().review.map { it.copy(kind = ReviewKind.OTHER) })
        val slip = ReciteTake(ids).hear(place(1, 1, 2)).hear(place(3, 4)).hear(time(1000)).hear(time(1700))
        assertEquals(1, slip.review.size)
        assertTrue(slip.ended().review.isEmpty())
        assertEquals("one that was told of stays", 1, slip.hear(time(3000)).ended().review.size)
    }

    @Test
    fun `what is suggested for a recitation`() {
        assertEquals(RecallOutcome.INDEPENDENT, ReciteOutcome.suggested(slips = 0, helped = false, pages = 1))
        assertEquals(RecallOutcome.SELF_CORRECTED, ReciteOutcome.suggested(slips = 2, helped = false, pages = 1))
        assertEquals(RecallOutcome.HINTED, ReciteOutcome.suggested(slips = 3, helped = false, pages = 1))
        assertEquals("on two pages", RecallOutcome.SELF_CORRECTED, ReciteOutcome.suggested(slips = 3, helped = false, pages = 2))
        assertEquals(RecallOutcome.HINTED, ReciteOutcome.suggested(slips = 0, helped = true, pages = 1))
        assertEquals(setOf(MistakeTag.OMISSION, MistakeTag.ADDITION), ReciteOutcome.tags(listOf(ReviewKind.MISSED, ReviewKind.EXTRA, ReviewKind.MISSED)))
    }

    @Test
    fun `a page counts once half of it was said, and pages in a row are one run`() {
        assertTrue(ReciteOutcome.isRecited(listOf(1, 2, 3, 4)) { it <= 2 })
        assertFalse(ReciteOutcome.isRecited(listOf(1, 2, 3, 4)) { it <= 1 })
        assertFalse(ReciteOutcome.isRecited(emptyList()) { true })
        assertEquals(listOf(3..5, 9..9), ReciteOutcome.runs(listOf(9, 4, 3, 5)))
    }
}
