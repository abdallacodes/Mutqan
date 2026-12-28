package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReciteTakeTest {
    // Surah 1 has verses of 3 and 2 words, surah 2 of 4, 3, 5 and 4. Each verse's number marker has an id too:
    // 1:1 = 1..3 (4), 1:2 = 5..6 (7), 2:1 = 8..11 (12), 2:2 = 13..15 (16), 2:3 = 17..21 (22), 2:4 = 23..26 (27).
    private val ids = WordIds(surahOf = intArrayOf(0, 1, 1, 2, 2, 2, 2), firstWord = intArrayOf(0, 1, 5, 8, 13, 17, 23, 28))

    private fun place(surah: Int, ayah: Int, from: Int, to: Int = from, withdrawn: List<WordAt> = emptyList()) =
        Heard.Place(WordAt(surah, ayah, from), WordAt(surah, ayah, to), withdrawn)

    private fun doubt(at: WordAt, kind: ReviewKind = ReviewKind.OTHER, sure: Boolean = true, over: Boolean = false, id: String = "a") =
        Heard.Doubt(id, kind, at, sure, over)

    private fun take(vararg heard: Heard) = heard.fold(ReciteTake(ids)) { t, h -> t.hear(h) }

    @Test
    fun `words have the Mushaf's own ids`() {
        assertEquals(1, ids.of(WordAt(1, 1, 1)))
        assertEquals(6, ids.of(WordAt(1, 2, 2)))
        assertEquals(8, ids.of(WordAt(2, 1, 1)))
        assertEquals(15, ids.of(WordAt(2, 2, 3)))
    }

    @Test
    fun `a word past the verse's end is its last word, and a verse that is not there is none`() {
        assertEquals(6, ids.of(WordAt(1, 2, 3)))
        assertEquals(0, ids.of(WordAt(1, 3, 1)))
        assertEquals(0, ids.of(WordAt(3, 1, 1)))
        assertEquals(0, ids.of(WordAt(1, 1, 0)))
    }

    @Test
    fun `a word belongs to its verse, and so does the number after it`() {
        assertEquals(listOf(1, 1, 1, 1, 2, 2, 2, 3), (1..8).map(ids::ayahOf))
        assertEquals(4, ids.ayahOf(16))
        assertEquals(listOf(4, 7, 12, 16), (1..16).filter(ids::isMarker))
    }

    @Test
    fun `what is recited is shown, and the number with the verse's last word`() {
        val t = take(place(1, 1, 1), place(1, 1, 1, 2))
        assertEquals(setOf(1, 2), t.read)
        assertEquals(2, t.at)
        val whole = t.hear(place(1, 1, 1, 3))
        assertEquals(setOf(1, 2, 3, 4), whole.read)
        assertEquals("the number is not a word recited", 3, whole.wordsRead)
    }

    @Test
    fun `a word taken back is covered again`() {
        val t = take(place(1, 1, 1, 3), place(1, 1, 2, 2, withdrawn = listOf(WordAt(1, 1, 3))))
        assertFalse(3 in t.read)
        assertTrue(2 in t.read)
    }

    @Test
    fun `a doubt counts only once it is sure`() {
        val heard = place(1, 1, 1, 3)
        val t = take(heard, doubt(WordAt(1, 1, 2), sure = false))
        assertTrue(t.review.isEmpty())
        val sure = t.hear(doubt(WordAt(1, 1, 2)))
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 2, 2)), sure.review)
        assertEquals(setOf(2), sure.reviewWords)
        assertEquals("said again without being sure, it still counts", sure.review, sure.hear(doubt(WordAt(1, 1, 2), sure = false)).review)
    }

    @Test
    fun `a doubt put right is gone`() {
        val t = take(place(1, 1, 1, 3), doubt(WordAt(1, 1, 2)), doubt(WordAt(1, 1, 2), sure = false, over = true))
        assertTrue(t.review.isEmpty())
        assertTrue(t.reviewWords.isEmpty())
    }

    /** The listener suspected something at [at], and then could not judge it. */
    private fun unjudged(at: WordAt, kind: ReviewKind = ReviewKind.OTHER) =
        arrayOf(doubt(at, kind, sure = false), doubt(at, kind, sure = false, over = true).copy(unjudged = true))

    @Test
    fun `what the listener cannot judge counts at a verse's last word`() {
        val before = take(place(2, 1, 1, 4), doubt(WordAt(2, 1, 4), sure = false), place(2, 2, 1, 2))
        assertTrue(before.review.isEmpty())
        val other = before.hear(unjudged(WordAt(2, 1, 4)).last())
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 11, 11)), other.review)
        assertEquals("the reader is told", other.review.single(), other.newsSince(before))
        val missed = take(place(2, 1, 1, 3), place(2, 2, 1, 2), *unjudged(WordAt(2, 1, 4), ReviewKind.MISSED))
        assertEquals(listOf(ReviewItem(ReviewKind.MISSED, 11, 11)), missed.review)
        assertTrue("put right after all", other.hear(doubt(WordAt(2, 1, 4), sure = false, over = true)).review.isEmpty())
    }

    @Test
    fun `what the listener cannot judge is no mistake elsewhere`() {
        val read = arrayOf(place(2, 1, 1, 4), place(2, 2, 1, 3))
        assertTrue("within a verse", take(*read, *unjudged(WordAt(2, 1, 3))).review.isEmpty())
        assertTrue("where one begins", take(*read, *unjudged(WordAt(2, 2, 1))).review.isEmpty())
        assertTrue("never suspected", take(*read, unjudged(WordAt(2, 1, 4)).last()).review.isEmpty())
        assertTrue("something added", take(*read, *unjudged(WordAt(2, 1, 4), ReviewKind.EXTRA)).review.isEmpty())
        assertTrue("before the first word heard", take(place(2, 2, 1, 3), *unjudged(WordAt(2, 1, 4))).review.isEmpty())
    }

    @Test
    fun `a verse passed over is one item, stays covered, and ends before its number`() {
        val t = take(place(1, 1, 1, 3), place(1, 2, 1), place(2, 1, 1, 2), doubt(WordAt(1, 2, 1), ReviewKind.MISSED))
        assertEquals(listOf(ReviewItem(ReviewKind.MISSED, 5, 6)), t.review)
        assertEquals("the sound of its first word had been taken for read", setOf(1, 2, 3, 4, 8, 9), t.read)
    }

    @Test
    fun `a gap keeps its end as the recitation goes on`() {
        val t = take(
            place(1, 1, 1, 3), doubt(WordAt(1, 2, 1), ReviewKind.MISSED), place(2, 1, 1, 2), place(2, 1, 1, 4),
            place(2, 2, 1, 3), doubt(WordAt(1, 2, 1), ReviewKind.MISSED)
        )
        assertEquals(listOf(ReviewItem(ReviewKind.MISSED, 5, 6)), t.review)
    }

    @Test
    fun `a wrong word that stands elsewhere is not shown there, and only the word it took the place of is marked`() {
        // As heard on 25 December 2026: one word of a later place said instead of the next one, then on in order.
        val start = take(place(1, 1, 1, 3), place(1, 2, 1, 2))
        val wrong = start.hear(place(2, 3, 5)).hear(doubt(WordAt(2, 1, 1), ReviewKind.MISSED))
        assertEquals("nothing new is shown", start.read, wrong.read)
        assertEquals("and the reader has not moved", start.at, wrong.at)
        assertEquals(listOf(ReviewItem(ReviewKind.MISSED, 8, 8)), wrong.review)
        val on = wrong.hear(doubt(WordAt(2, 1, 1))).hear(Heard.Place(WordAt(2, 1, 2), WordAt(2, 1, 4)))
        assertEquals(start.read + setOf(9, 10, 11, 12), on.read)
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 8, 8)), on.review)
    }

    @Test
    fun `a reader who goes on from another place is followed there`() {
        val start = take(place(1, 1, 1, 3))
        val four = start.hear(place(2, 2, 1, 3)).hear(Heard.Place(WordAt(2, 2, 1), WordAt(2, 3, 1)))
        assertEquals("four words are not enough", start.read, four.read)
        val five = four.hear(Heard.Place(WordAt(2, 3, 2), WordAt(2, 3, 2)))
        assertEquals("the fifth shows them all, also those the listener named before", start.read + (13..18), five.read)
        assertEquals(18, five.at)
        val gap = listOf(ReviewItem(ReviewKind.MISSED, 5, 11, Certainty.LIKELY))
        assertEquals("what was passed over on the way is noted", gap, five.hear(time(0)).hear(time(2500)).review)
        val unclear = four.hear(Heard.Place(WordAt(2, 2, 1), WordAt(2, 3, 2), off = 0.3))
        assertEquals("heard badly, it takes more", start.read, unclear.read)
    }

    /** Surah 1 has 4 verses and surah 2 has 60, each of 5 words, so verse v begins at (v - 1) * 6 + 1, counted through both. */
    private val long = WordIds(
        surahOf = IntArray(65) { if (it == 0) 0 else if (it <= 4) 1 else 2 },
        firstWord = IntArray(66) { if (it == 0) 0 else (it - 1) * 6 + 1 }
    )

    @Test
    fun `what the listener finds wrong where the reader never was is no mistake`() {
        // As heard on the emulator: from the second surah into the middle of the seventh, and all from its fourth verse on was "skipped".
        val before = ReciteTake(long).hear(place(2, 10, 1, 5)).hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 5)))
        val there = before.hear(Heard.Place(WordAt(2, 40, 1), WordAt(2, 41, 2)))
        assertEquals(long.of(WordAt(2, 41, 2)), there.at)
        val told = there.hear(doubt(WordAt(2, 3, 4), ReviewKind.MISSED)).hear(doubt(WordAt(2, 20, 2), id = "b"))
        assertTrue(told.review.isEmpty())
        assertEquals("nor is what was recited before taken back for it", there.read, told.read)
        val near = told.hear(doubt(WordAt(2, 41, 3), id = "c"))
        assertEquals(listOf(long.of(WordAt(2, 41, 3))), near.review.map { it.firstWordId })
    }

    @Test
    fun `who leaves for a place over a page further on is shown where they left, not all between`() {
        fun gone(to: Int) = ReciteTake(long).hear(Heard.Place(WordAt(2, 1, 1), WordAt(2, 2, 5)))
            .hear(Heard.Place(WordAt(2, to, 1), WordAt(2, to + 1, 1))).hear(doubt(WordAt(2, 3, 1), ReviewKind.MISSED))
        val third = long.of(WordAt(2, 3, 1))
        assertEquals("17 verses", listOf(ReviewItem(ReviewKind.MISSED, third, long.of(WordAt(2, 19, 5)))), gone(20).review)
        assertEquals("37 verses", listOf(ReviewItem(ReviewKind.MISSED, third, third)), gone(40).review)
        assertEquals("and all of them are one gap", gone(40).review, gone(40).hear(doubt(WordAt(2, 4, 2), ReviewKind.MISSED, id = "b")).review)
    }

    @Test
    fun `a word passed over needs the next two to be sure of`() {
        val start = take(place(1, 1, 1, 3), place(1, 2, 1, 2), place(2, 1, 1))
        val one = start.hear(place(2, 1, 3))
        assertEquals(start.read, one.read)
        assertEquals(start.read + setOf(10, 11, 12), one.hear(place(2, 1, 3, 4)).read)
    }

    @Test
    fun `a word the reader went past unheard is noted, though the listener says nothing sure of it`() {
        val start = take(place(1, 1, 1, 3), place(1, 2, 1, 2), place(2, 1, 1))
        val new = start.hear(place(2, 1, 3)).hear(place(2, 1, 3, 4)).hear(time(0))
        assertTrue("the listener may still say otherwise", new.hear(time(2400)).review.isEmpty())
        val missed = new.hear(time(2500))
        assertEquals(listOf(ReviewItem(ReviewKind.MISSED, 9, 9, Certainty.LIKELY)), missed.review)
        assertEquals("nobody is told", null, missed.newsSince(new))
        // Heard on the emulator: the listener suspects a wrong word there and drops it as uncertain.
        val other = start.hear(place(2, 4, 2)).hear(doubt(WordAt(2, 1, 2), sure = false))
            .hear(doubt(WordAt(2, 1, 2), sure = false, over = true)).hear(place(2, 1, 3, 4)).hear(time(0)).hear(time(2500))
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 9, 9, Certainty.LIKELY)), other.review)
        val confirmed = missed.hear(doubt(WordAt(2, 1, 2), ReviewKind.EXTRA))
        assertEquals("one place, one note", listOf(ReviewItem(ReviewKind.EXTRA, 9, 9)), confirmed.review)
        assertEquals("told now that the listener says so too", confirmed.review.single(), confirmed.newsSince(missed))
        assertTrue("said after all", missed.hear(place(2, 1, 2)).review.isEmpty())
    }

    @Test
    fun `a gap goes when the listener doubted it too and thinks better of it`() {
        val gap = take(place(1, 1, 1, 3), place(1, 2, 1, 2), place(2, 1, 1), place(2, 1, 3), place(2, 1, 3, 4), time(0), time(2500))
        fun dropped(at: WordAt, kind: ReviewKind = ReviewKind.MISSED) = gap.hear(doubt(at, kind, sure = false, over = true)).review
        assertTrue(dropped(WordAt(2, 1, 2)).isEmpty())
        assertTrue("it may place it a word or two aside", dropped(WordAt(2, 1, 4)).isEmpty())
        assertEquals("elsewhere", 1, dropped(WordAt(2, 2, 2)).size)
        assertEquals("of another kind", 1, dropped(WordAt(2, 1, 2), ReviewKind.EXTRA).size)
    }

    @Test
    fun `a missed word said after all stays shown when the listener speaks of it again`() {
        val t = take(
            place(1, 1, 1, 3), place(2, 1, 1, 2), doubt(WordAt(1, 2, 1), ReviewKind.MISSED), place(1, 2, 1, 2),
            doubt(WordAt(1, 2, 1), ReviewKind.MISSED)
        )
        assertTrue(t.read.containsAll(setOf(5, 6, 7)))
    }

    @Test
    fun `leaving for another surah shows nothing more of the one left`() {
        // As heard when al-Falaq is left after its second verse for al-Ikhlas: its third is stretched over what does not fit.
        val left = take(Heard.Place(WordAt(2, 1, 1), WordAt(2, 2, 3)))
        val before = left.hear(Heard.Place(WordAt(2, 1, 1), WordAt(2, 3, 1), off = 0.03))
            .hear(Heard.Place(WordAt(2, 1, 1), WordAt(2, 3, 1), off = 0.17))
            .hear(Heard.Place(WordAt(2, 1, 1), WordAt(2, 3, 2), off = 0.30))
        assertEquals(left.read, before.read)
        val gone = before.hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2)))
        assertEquals(left.read + (1..7), gone.read)
        assertEquals(6, gone.at)
        assertTrue("going back is a choice", gone.review.isEmpty())
    }

    @Test
    fun `a word that fits badly is shown once those after it fit`() {
        val t = take(Heard.Place(WordAt(2, 1, 1), WordAt(2, 1, 3)), Heard.Place(WordAt(2, 1, 1), WordAt(2, 1, 4), off = 0.09))
        assertFalse(11 in t.read)
        assertEquals((8..13).toSet(), t.hear(Heard.Place(WordAt(2, 1, 1), WordAt(2, 2, 1), off = 0.075)).read)
    }

    @Test
    fun `a word said over does not move the reader, a passage said over does`() {
        val t = take(place(1, 1, 1, 3), place(1, 2, 1, 2), place(2, 1, 1, 4))
        assertEquals(11, t.hear(place(1, 1, 2)).at)
        assertEquals(6, t.hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2))).at)
        assertEquals("and from there on in order", 13, t.hear(place(1, 1, 2)).hear(place(2, 2, 1)).at)
    }

    @Test
    fun `starting in the middle of a verse takes two words`() {
        assertTrue(take(place(2, 3, 2)).read.isEmpty())
        assertEquals(setOf(18, 19), take(place(2, 3, 2), place(2, 3, 2, 3)).read)
    }

    @Test
    fun `what comes before the first word recited is no mistake`() {
        val t = take(place(2, 1, 1, 2), doubt(WordAt(1, 1, 1), ReviewKind.MISSED))
        assertTrue(t.review.isEmpty())
        assertEquals(setOf(8, 9), t.read)
    }

    @Test
    fun `the same place noted twice is listed once, in the order of the Mushaf`() {
        val t = take(
            place(1, 1, 1, 3), place(1, 2, 1, 2), place(2, 1, 1, 4),
            doubt(WordAt(2, 1, 3), id = "x"), doubt(WordAt(1, 1, 2), id = "y"), doubt(WordAt(2, 1, 3), id = "z")
        )
        assertEquals(listOf(2, 10), t.review.map { it.firstWordId })
    }

    private fun time(ms: Long, voicedMs: Long = 0) = Heard.Time(ms, voicedMs)

    /** Two words of 2:1 read, then a word that stands elsewhere. */
    private val stuck = arrayOf(place(2, 1, 1), place(2, 1, 1, 2), place(1, 2, 2), time(1000))

    @Test
    fun `a reader who says another word and stops is shown the word due, still covered`() {
        assertTrue("the listener may think better of it", take(*stuck, time(1600)).review.isEmpty())
        val t = take(*stuck, time(1700))
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 10, 10, Certainty.PASSING)), t.review)
        assertEquals(setOf(8, 9), t.read)
        assertEquals("the page is drawn again only when something shows", t, t.hear(time(2900)))
        assertEquals("and nobody is told yet", null, t.newsSince(take(*stuck)))
        assertEquals(setOf(10), t.unsureWords)
        val sure = t.hear(time(3000))
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 10, 10)), sure.review)
        assertEquals(sure.review.single(), sure.newsSince(t))
        assertTrue(sure.unsureWords.isEmpty())
    }

    @Test
    fun `the mark goes when the word is said, and stays while the reader comes to it again`() {
        val marked = take(*stuck, time(1700), time(3000))
        assertTrue(marked.hear(place(2, 1, 1, 3)).review.isEmpty())
        assertEquals("the last word again", listOf(10), marked.hear(place(2, 1, 1, 2)).review.map { it.firstWordId })
        val later = take(place(2, 1, 1, 4), place(2, 2, 1), place(1, 2, 2), time(1000), time(1700))
        assertEquals(listOf(14), later.review.map { it.firstWordId })
        assertTrue("a passing one goes", later.hear(place(2, 1, 1, 4)).review.isEmpty())
        val again = later.hear(time(3000)).hear(place(2, 1, 1, 4))
        assertEquals(11, again.at)
        assertEquals(listOf(14), again.review.map { it.firstWordId })
        assertTrue(again.hear(Heard.Place(WordAt(2, 1, 1), WordAt(2, 2, 2))).review.isEmpty())
    }

    /** The words of 2:1 up to [word], of which so much ([off]) does not fit. */
    private fun first(word: Int, off: Double = 0.0) = place(2, 1, 1, word).copy(off = off)

    /** The voice has been silent for [ms]. */
    private fun silent(ms: Long) = time(10_000 + ms, 5_000).copy(quietMs = ms)

    @Test
    fun `a verse's last word that fits a little less is read once the voice stops`() {
        val last = take(first(3), first(4, off = 0.06))
        assertEquals("those after it may tell", setOf(8, 9, 10), last.hear(silent(400)).read)
        val stopped = last.hear(silent(500))
        assertEquals(setOf(8, 9, 10, 11, 12), stopped.shown)
        assertEquals(stopped.read, last.ended().read)
        assertTrue(stopped.hear(silent(3000)).review.isEmpty())
        assertEquals("a word within the verse waits on", setOf(8, 9), take(first(2), first(3, off = 0.08), silent(500)).read)
        assertEquals("one that does not fit is not read", setOf(8, 9, 10), take(first(3), first(4, off = 0.2), silent(500)).read)
    }

    @Test
    fun `who stops one word before a verse's end is shown it, and asked at the end`() {
        val read = take(first(3), silent(1900))
        assertTrue(read.review.isEmpty())
        val short = read.hear(silent(2000))
        val word = ReviewItem(ReviewKind.MISSED, 11, 11, Certainty.PASSING)
        assertEquals(listOf(word), short.review)
        assertEquals("they may be thinking", null, short.newsSince(read))
        assertSame("nor is it news later", short, short.hear(silent(5000)))
        assertEquals(listOf(word), short.ended().review)
        assertEquals("also when they end at once", listOf(word), take(first(3)).ended().review)
        assertTrue("it goes when the word is said", short.hear(first(4)).review.isEmpty())
        assertTrue("two words before it is no end", take(first(2), silent(5000)).ended().review.isEmpty())
        assertTrue("nor is a verse not begun", take(first(4), silent(5000)).ended().review.isEmpty())
        assertTrue("a word they asked for", take(first(3)).prompt(8).hear(silent(3000)).ended().review.isEmpty())
        assertTrue("they were shown the words before it", ReciteTake(ids, cue = 8..10).hear(silent(3000)).ended().review.isEmpty())
        assertTrue("or came back to them", take(first(3)).backAt(10).hear(silent(3000)).ended().review.isEmpty())
    }

    @Test
    fun `who stops there and then says something else is told`() {
        val short = take(first(3), silent(2000), place(1, 2, 2), time(13_000, 6_000))
        assertEquals(ReviewItem(ReviewKind.OTHER, 11, 11, Certainty.PASSING), short.review.single())
        val told = short.hear(time(15_000, 6_500))
        assertEquals(ReviewItem(ReviewKind.OTHER, 11, 11), told.newsSince(short))
    }

    @Test
    fun `the tint stays as the reader goes on past the word`() {
        val on = take(*stuck, time(1700), place(2, 1, 4), Heard.Place(WordAt(2, 1, 4), WordAt(2, 2, 1)))
        assertEquals(13, on.at)
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 10, 10, Certainty.PASSING)), on.review)
        assertEquals(listOf(Certainty.LIKELY), on.hear(time(2000)).hear(time(4500)).review.map { it.certainty })
    }

    @Test
    fun `where a verse begins the mark waits longer, and after a surah's end none comes`() {
        val verse = arrayOf(place(2, 1, 1, 4), place(1, 2, 2), time(1000))
        assertTrue(take(*verse, time(3900)).review.isEmpty())
        assertEquals(listOf(ReviewItem(ReviewKind.OTHER, 13, 13)), take(*verse, time(4000)).review)
        assertTrue(take(place(1, 1, 1, 3), place(1, 2, 1, 2), place(2, 3, 3), time(1000), time(9000, 9000)).review.isEmpty())
    }

    @Test
    fun `a long time of voice without a new word is marked, and silence is not`() {
        val t = take(place(2, 1, 1), place(2, 1, 1, 2), time(100, 100))
        assertTrue(t.hear(time(60_000, 5000)).review.isEmpty())
        assertEquals(listOf(10), t.hear(time(60_000, 5100)).review.map { it.firstWordId })
        val on = t.hear(place(2, 1, 1, 3)).hear(time(5000, 5000))
        assertTrue("counted from the last word", on.hear(time(9900, 9900)).review.isEmpty())
    }

    @Test
    fun `the last words said over are no mistake`() {
        val t = take(place(2, 1, 1, 3), place(2, 1, 2), time(1000, 1000), place(2, 1, 2, 3), time(2000, 2000), time(4000, 4000))
        assertTrue(t.review.isEmpty())
    }

    @Test
    fun `a word that does not fit is not shown for being heard twice, and is marked`() {
        val bad = place(2, 1, 1, 3).copy(off = 0.3)
        val t = take(place(2, 1, 1, 2), bad, bad, time(1000), time(1700))
        assertEquals(setOf(8, 9), t.read)
        assertEquals(listOf(10), t.review.map { it.firstWordId })
        assertEquals("heard better", setOf(8, 9, 10), t.hear(place(2, 1, 1, 3)).read)
    }

    @Test
    fun `a suspicion of the word due is enough, unless it is dropped at once`() {
        val word = WordAt(2, 1, 3)
        val t = take(place(2, 1, 1, 2), doubt(word, sure = false), time(1000))
        assertEquals(listOf(10), t.hear(time(1700)).review.map { it.firstWordId })
        assertTrue(t.hear(doubt(word, sure = false, over = true)).hear(time(1700)).review.isEmpty())
        val back = doubt(word, sure = false, over = true)
        val calmed = t.hear(time(1700)).hear(back)
        assertEquals("tinted, it stays, and nobody is told", listOf(Certainty.PASSING), calmed.hear(time(9000)).review.map { it.certainty })
        val again = calmed.hear(doubt(word, sure = false, id = "b")).hear(time(9000))
        assertEquals("unless something else is heard again", listOf(Certainty.SURE), again.hear(time(11_000)).review.map { it.certainty })
        assertEquals("once told it waits for the word", listOf(10), t.hear(time(1700)).hear(time(3000)).hear(back).review.map { it.firstWordId })
    }

    @Test
    fun `time alone changes nothing to look at`() {
        val t = take(place(2, 1, 1, 2), time(100, 100))
        assertSame(t, t.hear(time(200, 200)))
        val end = take(place(1, 1, 1, 3), place(1, 2, 1, 2), time(100, 100))
        assertSame("nothing is due after a surah's end", end, end.hear(time(6000, 6000)))
    }

    @Test
    fun `a voice is told from the room`() {
        val voice = FloatArray(1600) { if (it % 2 == 0) 0.1f else -0.1f }
        val room = FloatArray(1600) { if (it % 2 == 0) 0.01f else -0.01f }
        val meter = VoiceMeter()
        assertEquals(time(100, 100), meter.hear(voice).copy(quietMs = 0))
        repeat(899) { meter.hear(room) }
        assertEquals(time(90_100, 100), meter.hear(room).copy(quietMs = 0))
        assertEquals(time(90_200, 200), meter.hear(voice))
        assertEquals("a still room", time(100, 0), VoiceMeter().hear(FloatArray(1600) { 0.0002f }).copy(quietMs = 0))
    }

    @Test
    fun `going on elsewhere is a move, going on in order or a little ahead is none`() {
        assertEquals("where one starts", 1, take(place(2, 1, 1)).moves)
        val on = take(place(2, 1, 1), place(2, 1, 1, 4), Heard.Place(WordAt(2, 1, 1), WordAt(2, 2, 2)))
        assertEquals(1, on.moves)
        assertEquals("a word left out", 1, on.hear(Heard.Place(WordAt(2, 3, 1), WordAt(2, 3, 2))).moves)
        assertEquals(2, on.hear(place(1, 1, 1)).hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2))).moves)
    }

    @Test
    fun `the two verses a reader mixed up are the one due or left, and the one they went on in`() {
        assertEquals("in the middle of one", listOf(3 to 6), ids.mixUps(left = 9, went = 25))
        assertEquals("the one due first", listOf(4 to 6, 3 to 5, 3 to 6), ids.mixUps(left = 11, went = 23))
        assertEquals("into the middle of another", listOf(4 to 6, 3 to 6), ids.mixUps(left = 11, went = 24))
        assertEquals("within one verse there is nothing to mix up", emptyList<Pair<Int, Int>>(), ids.mixUps(left = 20, went = 18))
        assertEquals("after the last verse nothing is due", listOf(6 to 1), ids.mixUps(left = 26, went = 1))
    }

    @Test
    fun `the first word said elsewhere is kept, whether that place was recited before or not`() {
        val elsewhere = take(place(2, 4, 1, 4), Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2)))
        assertEquals(1, elsewhere.went)
        val back = elsewhere.hear(place(2, 4, 1, 4))
        assertEquals(23, back.went)
        assertEquals("going on is no move", 23, back.hear(place(2, 4, 1, 4)).went)
    }

    @Test
    fun `back where the reader was, the next word shows at once and what was said elsewhere stays`() {
        val elsewhere = Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2))
        val away = take(place(2, 2, 1, 3), elsewhere)
        assertEquals(6, away.at)
        val back = away.backAt(15)
        assertEquals(15, back.at)
        assertEquals(away.read, back.read)
        assertEquals(away.read, back.shown)
        val on = back.hear(place(2, 3, 1))
        assertEquals(17, on.at)
        assertTrue(17 in on.read)
        assertEquals("no move, and nothing noted", away.moves, on.moves)
        assertTrue(on.review.isEmpty())
        assertEquals("saying the verse over is no move", away.moves, on.hear(Heard.Place(WordAt(2, 2, 1), WordAt(2, 3, 1))).moves)

        val begun = back.hear(Heard.Time(0, 0, quietMs = 600)).hear(time(100))
        assertEquals("the same place again is a move again", away.moves + 1, begun.hear(elsewhere).moves)
        val wrong = begun.hear(place(1, 1, 2)).hear(time(1000)).hear(time(4000))
        assertEquals("and a word of it is a wrong one here", listOf(17), wrong.review.map { it.firstWordId })
        assertEquals(15, wrong.at)
    }

    @Test
    fun `back where the reader was, the end of what was said elsewhere is not held against them`() {
        val elsewhere = Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2))
        val back = take(place(2, 2, 1, 3), elsewhere).backAt(15).hear(time(0))
        val ending = back.hear(elsewhere).hear(place(1, 2, 3)).hear(doubt(WordAt(2, 3, 1), id = "b")).hear(time(3900, 3900))
        assertEquals("the page stays", 15, ending.at)
        assertTrue(ending.review.isEmpty())
        assertEquals("going on from here counts at once", 17, ending.hear(place(2, 3, 1)).at)

        val begun = ending.hear(Heard.Time(4500, 3900, quietMs = 600)).hear(time(6000, 4000))
        assertTrue("nor when the listener says it again", begun.hear(doubt(WordAt(2, 3, 1), id = "b")).review.isEmpty())
        assertEquals("a new doubt is one", 1, begun.hear(doubt(WordAt(2, 3, 1), id = "c")).review.size)
        val on = begun.hear(place(2, 3, 1, 2))
        assertTrue("what had been said there is not missed", on.hear(doubt(WordAt(2, 2, 2), ReviewKind.MISSED, id = "d")).review.isEmpty())
        assertEquals("what comes after it can be", 1, on.hear(doubt(WordAt(2, 3, 2), ReviewKind.MISSED, id = "e")).review.size)
        assertEquals("a loud room does not keep it so", 6, ending.hear(time(7000, 7000)).hear(elsewhere).at)
    }

    @Test
    fun `back where nothing had been said, a verse shows from its first word`() {
        val back = take(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2))).backAt(0)
        assertEquals(0, back.at)
        val on = back.hear(place(2, 2, 1))
        assertEquals(13, on.at)
        assertEquals("from within a verse it takes two words", 0, back.hear(place(2, 2, 2)).at)
    }

    /** «صدق الله العظيم» as the listener takes it, where it expects verse 2:2. */
    private val closing = doubt(WordAt(2, 2, 1), ReviewKind.EXTRA, sure = false, id = "c").copy(closing = true)

    @Test
    fun `closing words after a verse are no wrong start of the next`() {
        val closed = take(place(2, 1, 1, 4), time(100, 100), closing)
        val later = closed.hear(time(20_000, 9_000)).hear(doubt(WordAt(2, 2, 1), ReviewKind.MISSED, id = "b"))
        assertTrue(later.review.isEmpty())
        assertEquals(setOf(8, 9, 10, 11, 12), later.read)
        assertTrue("the listener speaks of it again", later.hear(closing.copy(sure = true)).hear(time(40_000)).review.isEmpty())
    }

    @Test
    fun `what the listener made of closing words was not recited`() {
        val stretched = Heard.Place(WordAt(2, 1, 1), WordAt(2, 2, 1), off = 0.02)
        val marked = take(place(2, 1, 1, 4), stretched, place(1, 2, 2), time(1000), time(1700))
        assertEquals(listOf(14), marked.review.map { it.firstWordId })
        val closed = marked.hear(closing)
        assertTrue(closed.review.isEmpty())
        assertEquals(setOf(8, 9, 10, 11, 12), closed.shown)
        assertEquals("nor when it says so again", closed.read, closed.hear(stretched).hear(Heard.Place(WordAt(2, 1, 1), WordAt(2, 2, 2), off = 0.25)).read)
    }

    @Test
    fun `who goes on after closing words is followed again`() {
        val closed = take(place(2, 1, 1, 4), closing)
        val on = closed.hear(place(2, 2, 1)).hear(place(2, 2, 1, 3))
        assertEquals((8..16).toSet(), on.read)
        assertEquals(listOf(17), on.hear(place(1, 2, 2)).hear(time(1000)).hear(time(4000)).review.map { it.firstWordId })
        assertEquals("elsewhere", (1..12).toSet(), closed.hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 2))).read)
    }

    @Test
    fun `in the middle of a verse the closing words are a word like others`() {
        val t = take(place(2, 3, 1, 4), closing.copy(at = WordAt(2, 3, 5), kind = ReviewKind.OTHER, sure = true))
        assertEquals(listOf(21), t.review.map { it.firstWordId })
        assertTrue("after the last verse of all there is none", take(place(2, 4, 1, 4), closing).review.isEmpty())
    }

    @Test
    fun `the closing words are known by their sounds, unless they were due`() {
        fun heard(heard: String?, due: String? = null, errorClass: String = "wrong_word", state: String = "suspected") =
            Heard.Doubt.of("a", WordAt(2, 2, 1), errorClass, state, isDue = false, due, heard)
        val sadaqa = "\u0635a\u062Fa\u0642a\u0644a\u0647u"
        assertTrue(heard(sadaqa)!!.closing)
        assertTrue("its first sounds alone", heard("\u0635a\u062Fa")!!.closing)
        assertFalse("a verse of these words", heard(sadaqa, due = "\u0635a\u062Fa\u0642a")!!.closing)
        assertFalse(heard("\u0645u\u0621\u0635a\u062Fa\u0647")!!.closing)
        assertFalse(heard(null)!!.closing)
        assertEquals(null, heard(sadaqa, errorClass = "vowel_other"))
        assertTrue(heard(null, state = "confirmed")!!.sure)
        assertTrue(heard(null, state = "uncertain")!!.over)
        assertEquals("only what it gives up on is not judged", listOf("uncertain"), listOf("suspected", "confirmed", "resolved", "uncertain").filter { heard(null, state = it)!!.unjudged })
    }

    private fun sound(loud: Float) = FloatArray(1600) { if (it % 2 == 0) loud else -loud }

    /** How long the voice has been silent after each tenth of a second of [loud]. */
    private fun VoiceMeter.quiet(vararg loud: Float) = loud.map { hear(sound(it)).quietMs }

    @Test
    fun `the voice is silent when it stops, not when it trails off or the room is loud`() {
        val still = VoiceMeter()
        still.quiet(0.001f, 0.1f, 0.12f)
        assertEquals("a madd that trails off", listOf(0L, 0L, 0L), still.quiet(0.06f, 0.03f, 0.015f))
        assertEquals(listOf(100L, 200L, 0L), still.quiet(0.008f, 0.004f, 0.1f))

        val loud = VoiceMeter()
        loud.quiet(0.03f, 0.031f, 0.1f, 0.12f)
        assertEquals("a fan or a street", listOf(100L, 200L, 300L), loud.quiet(0.03f, 0.036f, 0.032f))
        assertEquals(listOf(0L), loud.quiet(0.1f))
    }

    @Test
    fun `a word is shown once it is finished`() {
        val begun = take(place(1, 1, 1), time(100), time(3000))
        assertEquals("however long its madd", emptySet<Int>(), begun.shown)
        assertEquals(1, begun.saying)
        assertEquals("the record has it", setOf(1), begun.read)

        val next = begun.hear(place(1, 1, 1, 2))
        assertEquals("the next begins", setOf(1), next.shown)
        assertEquals(2, next.saying)
        assertEquals("a letter that stops the breath", setOf(1), next.hear(time(3300).copy(quietMs = 300)).shown)

        val paused = next.hear(time(3600).copy(quietMs = 500))
        assertEquals("the voice stops", setOf(1, 2), paused.shown)
        assertEquals(0, paused.saying)
        assertEquals("the end", setOf(1, 2), next.ended().shown)
    }

    @Test
    fun `a verse's number comes with its last word`() {
        val last = take(place(1, 1, 1, 3))
        assertEquals(setOf(1, 2), last.shown)
        assertEquals(setOf(1, 2, 3, 4), last.read)
        assertEquals(setOf(1, 2, 3, 4), last.hear(time(900).copy(quietMs = 600)).shown)
        assertEquals("the next verse", setOf(1, 2, 3, 4), last.hear(place(1, 1, 1, 3)).hear(Heard.Place(WordAt(1, 1, 1), WordAt(1, 2, 1))).shown)
    }

    @Test
    fun `a word that was shown stays when it is said again`() {
        val t = take(place(2, 1, 1, 4), time(100).copy(quietMs = 500))
        assertEquals(setOf(8, 9, 10, 11, 12), t.shown)
        assertEquals(t.shown, t.hear(place(2, 1, 1, 4)).shown)
        val again = take(place(2, 1, 1, 4), time(100).copy(quietMs = 500), place(2, 1, 1), place(2, 1, 1, 2), place(2, 1, 1, 4))
        assertEquals(setOf(8, 9, 10, 11, 12), again.shown)
    }

    @Test
    fun `where the room never falls silent a word is shown in the end`() {
        val t = take(place(1, 1, 1, 2), time(1000))
        assertEquals(setOf(1), t.hear(time(6900)).shown)
        assertEquals(setOf(1, 2), t.hear(time(7000)).shown)
        assertSame("nothing new", t, t.hear(time(1100)))
    }

    @Test
    fun `when something else is heard the word before it is finished`() {
        val t = take(place(1, 1, 1, 2), time(100, 100), doubt(WordAt(1, 1, 3), sure = false), time(200, 200))
        assertEquals(setOf(1), t.shown)
        assertEquals(setOf(1, 2), t.hear(time(900, 900)).shown)
        assertEquals(listOf(3), t.hear(time(900, 900)).review.map { it.firstWordId })
    }

    // With a sheikh: two surahs of ten verses of ten words, verse n begins with the word 11 * (n - 1) + 1.
    private val tens = WordIds(IntArray(21) { if (it == 0) 0 else if (it <= 10) 1 else 2 }, IntArray(22) { if (it == 0) 0 else 11 * (it - 1) + 1 })

    private fun held(vararg heard: Heard) = heard.fold(ReciteTake(tens, stays = true)) { t, h -> t.hear(h) }

    @Test
    fun `one who is held to the place is not followed elsewhere, only counted`() {
        val t = held(place(1, 1, 1, 8), place(1, 7, 3, 6), place(1, 7, 3, 8))
        assertEquals(8, t.at)
        assertEquals(9, t.due)
        assertEquals(1, t.strays)
        assertEquals("the word they began with there", 69, t.strayedTo)
        assertFalse(69 in t.read)
        assertEquals("nor in another surah", 2, t.hear(place(2, 3, 1, 5)).strays)
    }

    @Test
    fun `with a sheikh the place never moves on over words that were not said`() {
        val before = held(place(1, 1, 1, 5))
        for ((from, to) in listOf(WordAt(1, 1, 9) to WordAt(1, 2, 4), WordAt(1, 2, 3) to WordAt(1, 2, 8))) {
            val t = before.hear(Heard.Place(from, to))
            assertEquals("nor as they go on there", 5, t.hear(Heard.Place(from, WordAt(to.surah, to.ayah, to.word + 1))).at)
            assertEquals("$from", 5, t.at)
            assertEquals("$from", 6, t.due)
            assertEquals("$from", 1, t.strays)
            assertEquals("$from", tens.of(from), t.strayedTo)
            assertEquals("nothing there is shown", before.read, t.read)
        }
    }

    @Test
    fun `without a sheikh the reader is still followed over a gap, which is marked`() {
        val t = ReciteTake(tens).hear(place(1, 1, 1, 5)).hear(Heard.Place(WordAt(1, 1, 9), WordAt(1, 2, 4))).hear(Heard.Place(WordAt(1, 1, 9), WordAt(1, 2, 5)))
        assertEquals(16, t.at)
        assertEquals(0, t.strays)
        assertFalse(7 in t.read)
    }

    @Test
    fun `who says shown words again is followed there, and come to the word due they are at the place reached`() {
        for (stays in listOf(false, true)) {
            val t = ReciteTake(tens, stays = stays).hear(place(1, 1, 1, 8))
            assertEquals("nothing is said again yet", 0, t.here)
            assertEquals("one word alone may only sound like it", 0, t.hear(place(1, 1, 4)).here)
            assertEquals("a verse's first word is enough", 1, t.hear(place(1, 1, 1)).here)
            val again = t.hear(place(1, 1, 3, 4))
            assertEquals(4, again.here)
            assertEquals("all stays shown", t.read, again.read)
            assertTrue(again.review.isEmpty())
            assertEquals(6, again.hear(place(1, 1, 3, 6)).here)
            val on = again.hear(place(1, 1, 3, 6)).hear(place(1, 1, 3, 8)).hear(place(1, 1, 3, 9))
            assertEquals(0, on.here)
            assertEquals(9, on.at)
            assertEquals("they are not elsewhere", t.moves, on.moves)
            assertTrue(on.review.isEmpty())
        }
    }

    @Test
    fun `it knows that the reader has gone back before a word already`() {
        val t = held(place(1, 1, 1, 8))
        assertFalse(t.isBackBefore(7))
        assertTrue(t.hear(place(1, 1, 3, 4)).isBackBefore(7))
        assertFalse("they have come to it", t.hear(place(1, 1, 3, 6)).isBackBefore(7))
    }

    @Test
    fun `a word to be said again may be come to from up to three verses before it`() {
        // The words of the fifth verse are all that is known of them: 45 to 54.
        for (ayah in 2..5) {
            val t = ReciteTake(tens, cue = 45..48, stays = true).hear(place(1, 5, 1, 7)).backTo(49)
            val words = if (ayah == 5) 4 else 10
            val back = (2..words).fold(t) { b, word -> b.hear(place(1, ayah, 1, word)) }
            assertEquals("from verse $ayah", 0, back.strays)
            assertEquals("from verse $ayah", tens.of(WordAt(1, ayah, words)), back.at)
            assertEquals("the word is due still", 49, back.due)
            assertTrue("from verse $ayah", back.review.isEmpty())
        }
        // On the way there a word that is not heard does not matter, but the one due is not passed over.
        val way = ReciteTake(tens, cue = 45..48, stays = true).hear(place(1, 5, 1, 7)).backTo(49).hear(place(1, 4, 1, 4)).hear(place(1, 4, 6, 8))
        assertEquals(0, way.strays)
        assertEquals(tens.of(WordAt(1, 4, 8)), way.at)
        assertEquals(49, way.due)
        assertFalse(49 in way.hear(place(1, 5, 1, 4)).read)
        val over = way.hear(place(1, 5, 1, 4)).hear(place(1, 5, 6, 10))
        assertEquals("without it they have gone on", 1, over.strays)
        assertEquals(49, over.due)

        val far = ReciteTake(tens, cue = 45..48, stays = true).hear(place(1, 5, 1, 7)).backTo(49).hear(place(1, 1, 1, 6)).hear(place(1, 1, 1, 7))
        assertEquals("the first verse is too far", 48, far.at)
    }

    @Test
    fun `until some words in a row were heard the reader may still be found elsewhere`() {
        val t = held(place(1, 1, 1, 2), place(1, 7, 3, 9))
        assertEquals(0, t.strays)
        assertEquals(75, t.at)
    }

    @Test
    fun `a word to be said again is due, and may be come to from a little before`() {
        val t = held(place(1, 1, 1, 8)).backTo(6)
        assertEquals(5, t.at)
        assertEquals(6, t.due)
        assertFalse(7 in t.read)
        val again = t.hear(place(1, 1, 3, 4)).hear(place(1, 1, 3, 7))
        assertEquals(7, again.at)
        assertEquals(0, again.strays)
        assertEquals(8, again.due)
        assertTrue(again.review.isEmpty())
    }

    @Test
    fun `after words were recited to them the reader may go on after these, and that is no gap`() {
        val t = held(place(1, 1, 1, 5)).backTo(6, given = 10).hear(place(1, 2, 1, 3))
        assertEquals(14, t.at)
        assertEquals(0, t.strays)
        assertTrue(t.review.isEmpty())
    }

    @Test
    fun `who goes on after what was recited to them has not left it out, also when the listener takes their first word for it`() {
        val told = held(place(1, 1, 1, 5)).backTo(6, given = 10)
        val after = told.hear(place(1, 1, 1, 6)).hear(place(1, 2, 1, 3))
        assertTrue(after.hear(doubt(WordAt(1, 1, 6), ReviewKind.MISSED)).review.isEmpty())
        val within = told.hear(place(1, 1, 1, 6)).hear(place(1, 1, 9, 10)).hear(doubt(WordAt(1, 1, 6), ReviewKind.MISSED))
        assertEquals(0, within.strays)
        assertTrue(within.review.isEmpty())
        // Who begins before it, and comes to it without it, has left it out.
        val before = told.hear(place(1, 1, 3, 4)).hear(place(1, 1, 3, 6)).hear(place(1, 2, 1, 3))
        assertFalse(before.hear(doubt(WordAt(1, 1, 6), ReviewKind.MISSED)).review.isEmpty())
    }

    @Test
    fun `a verse's last word that was recited to them is not asked for once they go on in the next verse`() {
        val doubted = held(place(1, 1, 1, 9)).backTo(10, given = 10).hear(place(1, 1, 1, 9)).hear(place(1, 2, 1)).hear(doubt(WordAt(1, 1, 10), ReviewKind.MISSED, sure = false))
        val on = doubted.hear(place(1, 2, 1, 2)).hear(Heard.Time(3_000, 2_500)).hear(Heard.Time(6_000, 5_500))
        assertEquals(on.review.toString(), 0, on.review.size)
        assertEquals(0, on.hear(doubt(WordAt(1, 1, 10), ReviewKind.MISSED)).review.size)
    }

    @Test
    fun `what they said while it was still being recited to them is not held against them`() {
        val told = held(place(1, 1, 1, 5)).backTo(6, given = 10).begunAlready()
        assertTrue("of the word due only the end was heard", told.hear(place(1, 1, 1, 7)).hear(doubt(WordAt(1, 1, 6))).review.isEmpty())
        val on = told.hear(place(1, 2, 4, 6)).hear(doubt(WordAt(1, 1, 6), ReviewKind.MISSED))
        assertEquals("they were a little on already", 17, on.at)
        assertEquals(0, on.strays)
        assertTrue(on.review.isEmpty())
    }

    @Test
    fun `who begins before the word that was recited to them has to say it`() {
        val before = held(place(1, 1, 1, 5)).backTo(6, given = 10).hear(place(1, 1, 2, 3))
        assertEquals(6, before.due)
        assertEquals("they said it", 7, before.hear(place(1, 1, 2, 7)).at)
        val without = before.hear(place(1, 1, 2, 5)).hear(place(1, 1, 7, 8)).hear(Heard.Time(3_000, 2_500)).hear(Heard.Time(6_000, 5_500))
        assertEquals("it is due still", 6, without.due)
        assertEquals(6, without.review.single().firstWordId)
    }

    @Test
    fun `a word found to have been said after all is not doubted again`() {
        val t = held(place(1, 1, 1, 5)).backTo(6).saidAll(6, on = 9)
        assertEquals(8, t.at)
        assertTrue(t.read.containsAll((1..8).toList()))
        assertTrue(t.hear(doubt(WordAt(1, 1, 6), ReviewKind.MISSED)).review.isEmpty())
    }

    @Test
    fun `for want of a tanween alone no word is another`() {
        fun heard(due: String, heard: String) =
            Heard.Doubt.of("a", WordAt(1, 1, 6), "wrong_word", "confirmed", isDue = false, due = due, heard = heard)!!
        assertTrue(heard("شaيءiن", "شaيءi").over)
        assertFalse(heard("شaيءiن", "شaيءi").sure)
        assertTrue(heard("شaيءiن", "نaفسi").sure)
    }

    @Test
    fun `who has gone back and goes on through shown words after a breath is followed`() {
        for (stays in listOf(false, true)) {
            val back = ReciteTake(tens, stays = stays).hear(place(1, 1, 1, 10)).hear(place(1, 1, 1, 4))
            assertEquals(4, back.at)
            assertEquals("said over a word", 6, back.hear(place(1, 1, 4, 6)).at)
            assertEquals("or not", 6, back.hear(place(1, 1, 5, 6)).at)
        }
    }

    @Test
    fun `what the new listening is not sure of before the word due stays shown`() {
        val t = held(place(1, 1, 1, 8)).backTo(6).hear(place(1, 1, 3, 5, withdrawn = listOf(WordAt(1, 1, 2))))
        assertTrue(2 in t.read)
        assertEquals(6, t.due)
    }

    // As [tens], but the third verse and the fourth begin with the same four words.
    private val alike = WordIds(
        IntArray(21) { if (it == 0) 0 else if (it <= 10) 1 else 2 }, IntArray(22) { if (it == 0) 0 else 11 * (it - 1) + 1 },
        Openings { ayah -> (1..10).map { if (ayah in 3..4 && it <= 4) "same$it" else "${'a' + ayah}$it" } }
    )

    @Test
    fun `who says a verse again that begins as the next one has not begun the next one`() {
        for (stays in listOf(false, true)) {
            val said = (1..3).fold(ReciteTake(alike, stays = stays)) { t, ayah -> t.hear(place(1, ayah, 1, 10)) }
            val open = said.hear(place(1, 4, 1, 4))
            assertEquals("nobody can tell them apart yet", 37, open.at)
            val again = open.hear(place(1, 3, 1, 5))
            assertEquals("they are followed there", 27, again.at)
            assertEquals(28, again.due)
            assertEquals("nothing of the fourth is shown", said.read, again.read)
            assertTrue(again.review.isEmpty())
            assertEquals(said.moves, again.moves)
            assertEquals(0, again.strays)
        }
    }

    @Test
    fun `who leaves out a verse that begins as the next one is due where the two part`() {
        val said = (1..2).fold(ReciteTake(alike, stays = true)) { t, ayah -> t.hear(place(1, ayah, 1, 10)) }
        val t = said.hear(place(1, 3, 1, 5)).hear(place(1, 4, 1, 6))
        assertEquals(27, t.due)
        assertFalse(27 in t.read)
        assertEquals(1, t.strays)
    }
}
