package com.example.mutqan.domain.recite

import com.example.mutqan.domain.MistakeTag
import com.example.mutqan.domain.RecallOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
        assertEquals(RecitePart(17 until 21, 21, 21), RecitePart.around(listOf(item(21)), ids))
        assertEquals("the number of the verse before is no word", RecitePart(13 until 18, 18, 19), RecitePart.around(listOf(item(18, 19)), ids))
        assertEquals("not of the surah before", RecitePart(8 until 10, 10, 10), RecitePart.around(listOf(item(10)), ids))
        assertTrue("the surah's first word", RecitePart.around(listOf(item(8)), ids).cue.isEmpty())
        assertTrue("the first of all", RecitePart.around(listOf(item(1)), ids).cue.isEmpty())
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
    fun `the reader may begin a verse before the words shown`() {
        val cue = 17 until 21
        val take = ReciteTake(ids, cue).hear(place(2, 1)).hear(time(1000)).hear(time(3500))
        assertEquals(13, take.at)
        assertEquals("nothing is wrong at the word due", emptyList<ReviewItem>(), take.review)
        assertEquals("nor did they go elsewhere", 0, take.moves)
        val on = take.hear(place(2, 1, 3)).hear(place(2, 1, 3)).hear(place(3, 1)).hear(place(3, 1, 5)).hear(place(3, 1, 5))
        assertEquals(21, on.at)
        assertTrue(on.review.isEmpty())
        val log = ReciteLog(ids, cue).also { it.follow(on) }
        assertTrue(log.isRight(item(21)))
        val far = ReciteTake(ids, cue).hear(place(1, 1)).hear(time(1000)).hear(time(3500))
        assertEquals("two verses before is another place", listOf(21), far.review.map { it.firstWordId })
    }

    @Test
    fun `it is over two words after the place, or at a pause`() {
        val part = RecitePart.around(listOf(item(18)), ids)
        val at = ReciteTake(ids, part.cue).hear(place(3, 2)).hear(time(100))
        assertFalse("the word is not finished", part.isOver(at, ids, 0))
        val next = at.hear(place(3, 2, 4))
        assertFalse(part.isOver(next, ids, 0))
        assertTrue(part.isOver(next.hear(place(3, 2, 5)), ids, 0))
        assertFalse(part.isOver(next, ids, 1400))
        assertTrue(part.isOver(next, ids, 1500))
        val last = RecitePart.around(listOf(item(21)), ids)
        assertTrue("a verse's last word, once finished", last.isOver(ReciteTake(ids, last.cue).hear(place(3, 5)).hear(time(600, quietMs = 600)), ids, 600))
    }

    @Test
    fun `it is over when the reader has gone on for long without the word`() {
        val part = RecitePart.around(listOf(item(9)), ids)
        val past = ReciteTake(ids, part.cue).hear(Heard.Place(WordAt(2, 1, 3), WordAt(2, 3, 3)))
        assertFalse(part.isOver(past, ids, 2900))
        assertTrue("they stopped", part.isOver(past, ids, 3000))
        assertFalse("twelve words", part.isOver(past.hear(Heard.Place(WordAt(2, 1, 3), WordAt(2, 4, 2))), ids, 0))
        assertTrue("thirteen", part.isOver(past.hear(Heard.Place(WordAt(2, 1, 3), WordAt(2, 4, 3))), ids, 0))
    }

    @Test
    fun `places a few words apart are recited in one go`() {
        assertEquals("eight words between the first two, and one", listOf(listOf(item(8)), listOf(item(19, 20), item(23))), RecitePart.rounds(listOf(item(23), item(8), item(19, 20)), ids))
        assertEquals("not over the end of a surah", listOf(listOf(item(6)), listOf(item(8))), RecitePart.rounds(listOf(item(6), item(8)), ids))
        assertEquals(RecitePart(14 until 19, 19, 23), RecitePart.around(listOf(item(19, 20), item(23)), ids))
        assertEquals(emptyList<List<ReviewItem>>(), RecitePart.rounds(emptyList(), ids))
    }

    @Test
    fun `a portion is over with its last word`() {
        val part = RecitePart.of(1..2, ids)
        assertEquals(RecitePart(IntRange.EMPTY, 1, 6), part)
        val first = ReciteTake(ids).hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 1, 3)))
        assertFalse(part.isOver(first, ids, 5000))
        val last = first.hear(Heard.Place(WordAt(1, 2, 1), WordAt(1, 2, 2)))
        assertFalse("the word is not finished", part.isOver(last, ids, 0))
        assertTrue(part.isOver(last.hear(time(600, quietMs = 600)), ids, 600))
    }

    @Test
    fun `a portion is not over when the reader is led away from it, but is when they pass over its end`() {
        // Four verses of ten words: 1..10 (11), 12..21 (22), 23..32 (33), 34..43 (44).
        val long = WordIds(surahOf = intArrayOf(0, 1, 1, 1, 1), firstWord = intArrayOf(0, 1, 12, 23, 34, 45))
        val part = RecitePart.of(1..2, long)
        val begun = ReciteTake(long).hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 1, 3)))
        val away = begun.hear(Heard.Place(WordAt(1, 4, 1), WordAt(1, 4, 9)))
        assertEquals("they went on elsewhere", 34, away.went)
        assertFalse(part.isOver(away, long, 5000))
        val near = begun.hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 8)))
        val past = near.hear(Heard.Place(WordAt(1, 3, 1), WordAt(1, 3, 9)))
        assertEquals("not elsewhere", 1, past.went)
        assertFalse(part.isOver(past, long, 0))
        assertTrue("they stopped", part.isOver(past, long, 3000))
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
        assertEquals(setOf(MistakeTag.PROMPT_NEEDED, MistakeTag.HESITATION), ReciteOutcome.tags(listOf(ReviewKind.PROMPTED, ReviewKind.PAUSED)))
    }

    @Test
    fun `a page counts once half of it was said, and pages in a row are one run`() {
        assertTrue(ReciteOutcome.isRecited(listOf(1, 2, 3, 4)) { it <= 2 })
        assertFalse(ReciteOutcome.isRecited(listOf(1, 2, 3, 4)) { it <= 1 })
        assertFalse(ReciteOutcome.isRecited(emptyList()) { true })
        assertEquals(listOf(3..5, 9..9), ReciteOutcome.runs(listOf(9, 4, 3, 5)))
    }

    @Test
    fun `a word asked for is shown, one more each time, and none that was said`() {
        val take = ReciteTake(ids).hear(place(1, 1, 2))
        val once = take.prompt(0)
        assertEquals(setOf(10), once.prompted)
        assertTrue(once.isPrompted)
        assertEquals("it is not said yet", 9, once.at)
        assertFalse(10 in once.read)
        assertEquals("the second may be the next verse's first", listOf(10, 11, 13), once.prompt(0).prompt(0).prompted.toList())
        val on = once.hear(place(1, 2, 3))
        assertFalse(on.isPrompted)
        assertEquals("the next one due", listOf(10, 11), on.prompt(0).prompted.toList())
        assertEquals("before a word is heard, the first of the page", setOf(8), ReciteTake(ids).prompt(8).prompted)
        assertTrue(ReciteTake(ids).prompt(8).isPrompted)
        val last = ReciteTake(ids).hear(place(4, 1, 4))
        assertSame("after the last word of all there is none", last, last.prompt(0))
    }

    @Test
    fun `a word that was given is not marked, and what was said before stays noted`() {
        val stuck = ReciteTake(ids).hear(place(1, 1, 2)).prompt(0)
        val other = Heard.Doubt("a", ReviewKind.OTHER, WordAt(2, 1, 3), sure = true, over = false)
        assertTrue(stuck.hear(other).review.isEmpty())
        val gap = Heard.Doubt("b", ReviewKind.MISSED, WordAt(2, 1, 3), sure = true, over = false)
        assertEquals("a gap from the word after it", listOf(11 to 11), stuck.hear(gap).hear(place(2, 1, 2)).review.map { it.firstWordId to it.lastWordId })

        val log = ReciteLog(ids)
        var take = ReciteTake(ids).hear(place(1, 1, 2)).hear(other).also(log::follow)
        take = take.prompt(0).also(log::follow)
        take = take.hear(place(1, 3, 4)).also(log::follow)
        assertEquals(listOf(NotedPlace(ReviewItem(ReviewKind.OTHER, 10, 10), putRight = true)), log.places())
        assertTrue(log.isHelped)
    }

    @Test
    fun `words given are kept with the places, those in a row as one, and are not from memory`() {
        val log = ReciteLog(ids)
        val take = ReciteTake(ids).hear(place(1, 1, 2)).prompt(0).prompt(0).prompt(0).also(log::follow)
        take.hear(place(1, 3, 4)).hear(place(2, 1, 2)).also(log::follow)
        assertEquals(listOf(NotedPlace(ReviewItem(ReviewKind.PROMPTED, 10, 13), putRight = false)), log.places())
        assertFalse(log.saidFromMemory(10))
        assertTrue(log.saidFromMemory(14))
        assertFalse(log.isRight(item(10)))
        assertEquals("an old mistake there stays open", emptyList<Mistake>(), MistakeBook.after(listOf(Mistake(ReviewKind.OTHER, 10, 10, 1, 5, 5)), log.places(), 9, log::saidFromMemory))
    }

    @Test
    fun `a long silence within a verse is noted once the reader went on by themselves`() {
        val log = ReciteLog(ids)
        val still = ReciteTake(ids).hear(place(1, 1, 2)).hear(time(9000, quietMs = 5900))
        assertFalse(still.isStuck)
        val stuck = still.hear(time(9100, quietMs = 6000)).also(log::follow)
        assertTrue(stuck.isStuck)
        assertSame(stuck, stuck.hear(time(9200, quietMs = 6100)))
        assertEquals("nothing yet: they may be done", emptyList<NotedPlace>(), log.places())
        val on = stuck.hear(place(1, 2, 3)).also(log::follow)
        assertFalse(on.isStuck)
        assertEquals(listOf(NotedPlace(ReviewItem(ReviewKind.PAUSED, 10, 10), putRight = false)), log.places())
        assertTrue("it is no mistake", MistakeBook.after(emptyList(), log.places(), 9, log::saidFromMemory).isEmpty())
        assertTrue(log.isRight(item(10)))
        assertFalse("between two verses it is a pause like others", ReciteTake(ids).hear(place(1, 1, 4)).hear(time(9000, quietMs = 9000)).isStuck)
        assertEquals("asked for, it is a word given", listOf(ReviewKind.PROMPTED), ReciteLog(ids).also { it.follow(stuck.prompt(0).hear(place(1, 2, 3))) }.places().map { it.item.kind })
    }
}
