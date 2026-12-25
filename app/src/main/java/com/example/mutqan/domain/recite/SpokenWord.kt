package com.example.mutqan.domain.recite

import kotlin.math.abs

/** A word of the Quran by its [sounds] as the listener writes them, and the ids of all the places where it stands. */
class SpokenWord(val sounds: String, val at: List<Int>)

/**
 * What was heard at a place, and what was [due] there, in the listener's own letters: one for each consonant and each vowel.
 *
 * It says so for less than half of the wrong words, and of a word read right it may hear a part or a few letters otherwise.
 * So a word is named only where what was heard is hardly another ([CLOSE]), is far from the word due ([APART]), and is long
 * enough to tell ([SHORTEST]). In the recordings of `ReciteReplayTest` that names 11 of 48 planted words, each of them the
 * one said, and none at the marks in faultless recitation.
 */
data class Sounds(val due: String, val heard: String) {

    /** The word of the Quran that was heard, the nearest to the place [near] where it stands more than once; 0 when that is not clear. */
    fun wordIn(words: List<SpokenWord>, near: Int): Int {
        val said = plain(heard)
        val asked = plain(due)
        if (said.length < SHORTEST || said in asked) return 0
        var least = minOf(CLOSE, apart(said, asked) - APART)
        var found = 0
        for (word in words) {
            val sounds = plain(word.sounds)
            // So different in length, it is no match whatever its letters.
            if (abs(sounds.length - said.length) > least * maxOf(sounds.length, said.length)) continue
            val off = apart(said, sounds)
            if (off > least) continue
            val at = word.at.minBy { abs(it - near) }
            if (off < least || found == 0 || abs(at - near) < abs(found - near)) found = at
            least = off
        }
        return found
    }

    private companion object {
        /** In parts of the longer of the two words. */
        const val CLOSE = 0.2
        const val APART = 0.3
        const val SHORTEST = 4

        /** Letters that sound otherwise beside some others; the word is the same. */
        val SAME = mapOf(
            '\u026B' to '\u0644', '\u0280' to '\u0631', '\u014B' to '\u0646', '\u0271' to '\u0645', 'Q' to '\u0642',
            'T' to '\u0637', 'B' to '\u0628', 'J' to '\u062C', 'D' to '\u062F'
        )

        fun plain(sounds: String): String = String(CharArray(sounds.length) { SAME[sounds[it]] ?: sounds[it] })

        /** How many letters must change to make one of the other, as a part of the longer: 0 when alike, 1 when nothing is. */
        fun apart(a: String, b: String): Double {
            var row = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val next = IntArray(b.length + 1)
                next[0] = i
                for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                row = next
            }
            return row[b.length].toDouble() / maxOf(a.length, b.length)
        }
    }
}
