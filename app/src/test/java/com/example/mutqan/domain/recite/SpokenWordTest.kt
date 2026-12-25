package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpokenWordTest {
    // As the listener writes them: يسمعون، الإيمان، أولئك، من، رزقهم، رزقكم.
    private val words = listOf(
        SpokenWord("يaسمaعūنa", listOf(100, 900)),
        SpokenWord("وaلءīمāنa", listOf(300)),
        SpokenWord("ءuلāءiكa", listOf(400)),
        SpokenWord("مiن", listOf(10, 20, 30)),
        SpokenWord("رaزaقaهuم", listOf(500)),
        SpokenWord("رaزaقaكuم", listOf(600))
    )

    private fun word(due: String, heard: String, near: Int = 1) = Sounds(due, heard).wordIn(words, near)

    @Test
    fun `the word heard is found, also with a sound too many`() {
        assertEquals(300, word("وaرiضوāنa", "وaلءīمāنa"))
        assertEquals(100, word("فaهuم", "aيaسمaعūنa"))
        assertEquals(400, word("لaيuوaلuنa", "مءuلāءiكa"))
    }

    @Test
    fun `of the places where it stands the nearest is taken`() {
        assertEquals(900, word("فaهuم", "يaسمaعūنa", near = 700))
        assertEquals(100, word("فaهuم", "يaسمaعūنa", near = 300))
    }

    @Test
    fun `letters that only sound otherwise beside others are the same`() {
        assertEquals(500, word("لaذīنa", "ʀaزaقaهuɱ"))
    }

    @Test
    fun `what is like no word, or more like the word due, names none`() {
        assertEquals(0, word("ʀaبiكuم", "ʀaزaقaول"))
        assertEquals(0, word("رaزaقaهuم", "رaزaقaكuم"))
        assertEquals(0, word("تaختaصiمū", "aقaصiمu"))
    }

    @Test
    fun `a part of the word due, or a sound or two, names none`() {
        assertEquals("the word was cut short", 0, word("مiنكa", "مiن"))
        assertEquals("too short to tell", 0, word("قaBلu", "مiن"))
        assertEquals(0, Sounds("قaBلu", "يaسمaعūنa").wordIn(emptyList(), 1))
    }

    // One surah of one verse with five words.
    private val ids = WordIds(surahOf = intArrayOf(0, 1), firstWord = intArrayOf(0, 1, 7))

    private fun doubt(state: String, heard: String?, errorClass: String = "wrong_word", id: String = "a") =
        Heard.Doubt.of(id, WordAt(1, 1, 3), errorClass, state, isDue = false, due = "قaBلu", heard = heard)!!

    private fun soundsAt(kind: ReviewKind, vararg doubts: Heard.Doubt): String? {
        val log = ReciteLog(ids)
        doubts.forEach(log::hear)
        return log.soundsAt(ReviewItem(kind, 3, 3))?.heard
    }

    @Test
    fun `what was heard is kept with its place and its kind`() {
        assertEquals("مiن", soundsAt(ReviewKind.OTHER, doubt("suspected", "مiن")))
        assertNull(soundsAt(ReviewKind.EXTRA, doubt("suspected", "مiن")))
        assertNull(soundsAt(ReviewKind.OTHER, doubt("suspected", null)))
        assertNull("of a word passed over nothing was heard", soundsAt(ReviewKind.MISSED, doubt("confirmed", "مiن", "omitted_word")))
    }

    @Test
    fun `the latest counts, but none after what was confirmed`() {
        assertEquals("عaن", soundsAt(ReviewKind.OTHER, doubt("suspected", "مiن"), doubt("suspected", "عaن", id = "b")))
        assertEquals("مiن", soundsAt(ReviewKind.OTHER, doubt("confirmed", "مiن"), doubt("resolved", "عaن", id = "b")))
    }
}
