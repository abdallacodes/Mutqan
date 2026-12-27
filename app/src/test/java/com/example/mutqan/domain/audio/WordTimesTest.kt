package com.example.mutqan.domain.audio

import com.example.mutqan.domain.recite.WordIds
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class WordTimesTest {
    // Two verses of four words, each with its number after it: 1..4 (5), 6..9 (10). A word every second; that of 8 is not known.
    private val ids = WordIds(surahOf = intArrayOf(0, 1, 1), firstWord = intArrayOf(0, 1, 6, 11))
    private val times = WordTimes(ids, shortArrayOf(10, 100, 200, 300, 10, 100, -1, 300))

    @Test
    fun `a whole verse is its whole recording`() {
        assertEquals(listOf(VersePart(1)), times.parts(1..4))
        assertEquals("with its number too", listOf(VersePart(1)), times.parts(1..5))
    }

    @Test
    fun `some words are cut out of it, to just before the next`() {
        assertEquals(listOf(VersePart(1, 1_000, 2_960)), times.parts(2..3))
    }

    @Test
    fun `words of two verses are the end of one and the beginning of the other`() {
        assertEquals(listOf(VersePart(1, 2_000, null), VersePart(2, 0, 960)), times.parts(3..6))
    }

    @Test
    fun `where a time is not known a little more is played`() {
        assertEquals(listOf(VersePart(2, 1_000, null)), times.parts(8..9))
        assertEquals(listOf(VersePart(2, 0, 2_960)), times.parts(6..7))
    }

    /** Made by `scripts/build_word_times.py`: they go by the order of the words, so one word too many would shift all after it. */
    @Test
    fun `the times in the app cover every word`() {
        val files = File("src/main/assets/recitation/words").listFiles().orEmpty()
        assertEquals(setOf("husary.bin", "husary_muallim.bin", "minshawi.bin", "shatri.bin"), files.map { it.name }.toSet())
        for (file in files) assertEquals(file.name, 77_432L * 2, file.length())
    }
}
