package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReciteTakeTest {
    // Surah 1 has verses of 3 and 2 words, surah 2 one of 4 and one of 3. Each verse's number marker has an id too:
    // 1:1 = 1..3 (4), 1:2 = 5..6 (7), 2:1 = 8..11 (12), 2:2 = 13..15 (16).
    private val ids = WordIds(surahOf = intArrayOf(0, 1, 1, 2, 2), firstWord = intArrayOf(0, 1, 5, 8, 13, 17))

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

    @Test
    fun `a verse passed over is one item, stays covered, and ends before its number`() {
        val t = take(place(1, 1, 1, 3), place(1, 2, 1), place(2, 1, 1), doubt(WordAt(1, 2, 1), ReviewKind.MISSED))
        assertEquals(listOf(ReviewItem(ReviewKind.MISSED, 5, 6)), t.review)
        assertEquals("the sound of its first word had been taken for read", setOf(1, 2, 3, 4, 8), t.read)
    }

    @Test
    fun `a gap keeps its end as the recitation goes on`() {
        val t = take(
            place(1, 1, 1, 3), place(2, 1, 2), doubt(WordAt(1, 2, 1), ReviewKind.MISSED, sure = false),
            place(2, 2, 1, 3), doubt(WordAt(1, 2, 1), ReviewKind.MISSED)
        )
        assertEquals(listOf(ReviewItem(ReviewKind.MISSED, 5, 8)), t.review)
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
            place(1, 1, 1, 3), place(2, 1, 1, 4),
            doubt(WordAt(2, 1, 3), id = "x"), doubt(WordAt(1, 1, 2), id = "y"), doubt(WordAt(2, 1, 3), id = "z")
        )
        assertEquals(listOf(2, 10), t.review.map { it.firstWordId })
    }
}
