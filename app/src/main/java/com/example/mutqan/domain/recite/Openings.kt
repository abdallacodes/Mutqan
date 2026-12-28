package com.example.mutqan.domain.recite

/**
 * How far two verses begin alike, as 67:16 «ءأمنتم من في السماء أن يخسف» and 67:17 «أم أمنتم من في السماء أن يرسل»: until they
 * part, nobody can tell by ear which of them was begun. [letters]: the words of a verse, by its id, without the signs.
 */
class Openings(private val letters: (ayahId: Int) -> List<String>) {
    /** So many of the first [words] of a verse; [odd]: which of these is not quite the same in the other one, 0 when all are. */
    data class Shared(val words: Int, val odd: Int = 0)

    /** The first words of verse [ayahId] with which [other] begins too. */
    fun shared(ayahId: Int, other: Int): Shared {
        val words = letters(ayahId).take(LONGEST)
        val others = letters(other).take(LONGEST)
        val mine = words.joinToString("")
        val theirs = others.joinToString("")
        val ends = others.runningFold(0) { end, word -> end + word.length }.drop(1).toSet()
        /** How many words end within the letters up to [to], where one ends in the other verse too, [by] letters further on. */
        fun upTo(to: Int, by: Int): Int {
            var end = 0
            var last = 0
            for ((i, word) in words.withIndex()) {
                end += word.length
                if (end > to) break
                if (end + by in ends) last = i + 1
            }
            return last
        }
        val same = alike(mine, 0, theirs, 0)
        val exact = Shared(upTo(same, by = 0))
        val oddWord = words.runningFold(0) { end, word -> end + word.length }.drop(1).indexOfFirst { it > same } + 1
        val almost = (0..ODD).flatMap { i -> (0..ODD).map { i to it } }.filter { it != 0 to 0 }.maxOfOrNull { (i, j) ->
            val more = alike(mine, same + i, theirs, same + j)
            if (more < SURELY) 0 else upTo(same + i + more, by = j - i)
        } ?: 0
        return if (oddWord != 0 && almost > maxOf(exact.words, oddWord)) Shared(almost, oddWord) else exact
    }

    private fun alike(a: String, from: Int, b: String, at: Int): Int {
        var n = 0
        while (from + n < a.length && at + n < b.length && a[from + n] == b[at + n]) n++
        return n
    }

    companion object {
        /** So many words are looked at: two verses that go on alike for longer are as good as the same. */
        const val LONGEST = 12
        /** So many letters more, less or others in one place are easily missed, when at least so many after them are the same. */
        private const val ODD = 2
        private const val SURELY = 6
    }
}
