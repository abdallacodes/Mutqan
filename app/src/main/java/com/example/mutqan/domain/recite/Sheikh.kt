package com.example.mutqan.domain.recite

/**
 * What a sheikh does while someone recites to him from memory: nothing as long as it goes well. At a word that is wrong or left
 * out he knocks, and the same word stays due. When the reader falls silent he waits, knocks, waits once more. When they go on
 * from another place he knocks three times and stays where he is. After [CHANCES] tries he recites himself, from a little before
 * the word due up to the next stop, and the reader goes on. If they fail there again he recites once more from further back, and
 * then leaves the place alone.
 *
 * It decides only; the page knocks, recites and listens anew as it is told. [stops]: whether a word has a stop sign on it.
 * [wholeVerses]: he can only recite whole verses.
 */
class Sheikh(private val ids: WordIds, private val stops: (Int) -> Boolean, private val wholeVerses: Boolean = false) {

    sealed interface Act

    /** Knocks: once at a word, [AWAY] times when the reader went on elsewhere. [again]: the word to be said again, 0 when they were only silent. */
    data class Knock(val times: Int, val again: Int = 0) : Act

    /** Recites [words]; then [due], which is one of them, is to be said. */
    data class Recite(val words: IntRange, val due: Int) : Act

    /**
     * The reader goes on past the word [due] in spite of the knock, as one does who had said it. So what was heard there is to be
     * listened to once more, for [judged] to decide. [on]: where they are, 0 when that is known.
     */
    data class Prove(val due: Int, val on: Int = 0) : Act

    /** [again] went wrong, but the reader has gone back before it already: he lets them. */
    data class Let(val again: Int) : Act

    /** The word there is trouble with, 0 when there is none. */
    var place = 0
        private set
    /** Tries that failed there, and how many times he has recited it. */
    private var failed = 0
    private var turns = 0
    /** When he last did something or the reader went on, by [Heard.Time.ms]; and whether he has knocked at this silence. */
    private var since = 0L
    private var asked = false
    private var away = false

    /** After each piece of sound: [before] and [take], what had been recited before it and with it. */
    fun hear(before: ReciteTake, take: ReciteTake, time: Heard.Time): Act? {
        if (take.at == 0 || take.closed) return null
        if (take.at != before.at) {
            since = time.ms
            asked = false
            if (place != 0 && (place in take.read || turns > 0) && take.at > place && ids.count(place + 1..take.at) >= THROUGH) settle()
        }
        if (take.strays != before.strays) {
            val due = take.due
            val on = take.strayedTo
            if (isAt(due) && on in place + 1..place + READS_ON) return Prove(place, on)
            // Not far ahead: they left words out, or the listener did not hear them.
            if (on <= due || ids.count(due until on) > AHEAD) return failed(due, time, AWAY)
            settle()
            place = due
            return Prove(due, on)
        }
        val mark = take.newsSince(before)
        if (mark != null && mark.kind.isSlip) {
            val word = mark.firstWordId
            if (mark.kind != ReviewKind.EXTRA && take.isBackBefore(word)) {
                if (!isAt(word)) settle()
                place = word
                return Let(word)
            }
            // They go on from where they had stopped at the knock, without the word.
            if (mark.kind == ReviewKind.MISSED && isAt(word) && failed > 0) return Prove(place)
            return if (mark.kind == ReviewKind.EXTRA || word <= take.at && ids.count(word..take.at) > LATE) Knock(1) else failed(word, time, 1)
        }
        return silence(take, time)
    }

    /** What he did last sounded so much later than it was decided. */
    fun acted(lateMs: Long) { since += lateMs }

    /** The reader asks him for the word [due]. */
    fun asked(due: Int, time: Heard.Time): Act? = if (due >= ids.end) null else recite(due, time)

    /** The reader has not paused at his knock, but reads on. */
    fun readsOn(time: Heard.Time): Act? = if (away) failed(place, time, AWAY) else Prove(place)

    /** What came of [Prove]: whether the word had been said after all. */
    fun judged(said: Boolean, time: Heard.Time): Act? {
        if (!said) return failed(place, time, 1, proven = true)
        settle()
        since = time.ms
        return null
    }

    private fun settle() {
        place = 0
        failed = 0
        turns = 0
    }

    private fun failed(word: Int, time: Heard.Time, knocks: Int, proven: Boolean = false): Act? {
        if (!isAt(word)) {
            settle()
            place = word
        }
        away = knocks == AWAY
        // To knock at a word that was right does little harm, but to recite it to them is not to be done unless it is sure.
        if (turns < TURNS && (failed == CHANCES || turns > 0) && !away && !proven) return Prove(word)
        failed++
        return when {
            // He has recited it as often as he will: he only says that they are elsewhere.
            turns >= TURNS -> if (away) acted(time, Knock(knocks, word)) else null
            failed > CHANCES || turns > 0 -> recite(word, time)
            else -> acted(time, Knock(knocks, word))
        }
    }

    private fun silence(take: ReciteTake, time: Heard.Time): Act? {
        val due = take.due
        if (due >= ids.end || ids.endsSurah(ids.before(due)) || turns >= TURNS && isAt(due)) return null
        val first = ids.isFirst(due)
        val passed = time.ms - since
        if (!asked) {
            if (minOf(time.quietMs, passed) < (if (first) WAIT_VERSE_MS else WAIT_MS)) return null
            if (!isAt(due)) {
                settle()
                place = due
            }
            return acted(time, Knock(1)).also { asked = true }
        }
        val wait = if (first) MORE_VERSE_MS else MORE_MS
        // The microphone has heard the knock too.
        return if (passed >= wait && time.quietMs >= wait - KNOCK_MS) recite(due, time) else null
    }

    private fun recite(due: Int, time: Heard.Time): Act {
        if (!isAt(due)) settle()
        place = due
        turns++
        failed = 0
        return acted(time, Recite(part(due, turns), due))
    }

    private fun <T : Act> acted(time: Heard.Time, act: T): T {
        since = time.ms
        asked = false
        return act
    }

    /** The listener places the same slip a word or two aside from one time to the next. */
    private fun isAt(word: Int): Boolean = place != 0 && ids.count(minOf(place, word)..maxOf(place, word)) <= BESIDE + 1

    /** What he recites for the word [due] to come back to the reader, the [turn]th time. */
    internal fun part(due: Int, turn: Int): IntRange {
        val verse = ids.ayahOf(due)
        val first = ids.firstOf(verse)
        val before = ids.fromVerseBefore(due).let { if (it == first) 0 else it }
        val from = when {
            wholeVerses || turn > 1 -> if (before != 0 && (turn > 1 || due - first < OPENING)) before else first
            // Where a verse begins, the end of the one before it is what leads there.
            due - first < OPENING && before != 0 -> lead(before, first)
            else -> lead(first, due)
        }
        return from..end(due)
    }

    /** Where to begin between [first] and [due]: at a stop near enough, else at the beginning when that is, else some words before. */
    private fun lead(first: Int, due: Int): Int {
        val words = (first until due).filter { !ids.isMarker(it) }
        if (words.size <= LEAD) return first
        val near = words.takeLast(LEAD)
        return near.firstOrNull { it > first && stops(it - 1) && near.last() - it >= OPENING - 1 } ?: near.first()
    }

    /** The first stop from [due] on, or the verse's end. */
    private fun end(due: Int): Int {
        val last = ids.lastOf(ids.ayahOf(due))
        return if (wholeVerses) last else (due..last).firstOrNull { it == last || stops(it) && it - due >= 1 } ?: last
    }

    companion object {
        /** How many times the reader may try before he recites, and how many times he recites one place. */
        const val CHANCES = 2
        const val TURNS = 2
        /** Knocks for a reader who went on elsewhere. */
        const val AWAY = 3
        /**
         * How long he waits for a silent reader, and how much longer after the knock. In 77 minutes of good recitation the
         * longest silence within a verse was 4.2 seconds, and between two verses, where one breathes and thinks, 5.7.
         */
        const val WAIT_MS = 4_000L
        const val MORE_MS = 4_000L
        const val WAIT_VERSE_MS = 7_000L
        const val MORE_VERSE_MS = 5_000L
        private const val KNOCK_MS = 700L
        /** So many words after the place, it is behind the reader. The listener may take the word for said, and think better of it. */
        private const val THROUGH = 8
        private const val BESIDE = 2
        /** A slip that is told so many words late is not gone back to. */
        private const val LATE = 12
        /** So many words after the word due the reader is reading on, further away they are elsewhere. */
        private const val READS_ON = 60
        /** Up to so many words further on they have left words out, and are not elsewhere. */
        private const val AHEAD = 20
        /** Up to so many words of a verse are its opening; and so many words, at the most, lead to a word. */
        private const val OPENING = 3
        private const val LEAD = 10
    }
}
