package com.example.mutqan.domain.recite

/** One listening of the listener, from a verse on, to pieces of sound of the kind [P]. */
interface Ear<P> {
    /** What it reports on hearing [piece]. */
    suspend fun hear(piece: P): List<Heard>
    /** What it still has to say once nothing more comes. */
    suspend fun end(): List<Heard>
    suspend fun close()
}

/**
 * A recitation with a [Sheikh]: it hears the reader through an [Ear], and lets him decide after each piece of sound.
 *
 * To have a word said again, the listening begins anew as if the reader had only paused before that word: a new [Ear] is given
 * what they had recited well up to there ([Tape]), and nothing of what went wrong. A listener that begins in the middle of a
 * verse with no word before it finds its place late, or not at all.
 *
 * After a knock the voice still ends its word or two. Then the reader goes back, to the word itself or to where its sentence or
 * its verse begins, or further: some pause before that, others do not ([Waiting]). Who does neither takes themselves to be right:
 * then what they had said is listened to once more ([isSaid]).
 *
 * While he recites nothing is listened to. What is heard right after may be the last of his own voice, or a reader who had begun
 * already ([Ending]).
 */
class Lesson<P>(
    private val ids: WordIds,
    private val sheikh: Sheikh,
    take: ReciteTake,
    private var ear: Ear<P>,
    /** Begins a listening from a verse on, by its id. */
    private val listen: suspend (ayahId: Int) -> Ear<P>,
    private val log: ReciteLog
) {
    var take = take
        private set
    /** The surah [ear] listens to, by one of its words. */
    private var surah = 0
    private var tape = Tape<P>()
    private var waiting: Waiting? = null
    /** The verse a new [ear] is to listen from. It is given what was recited before only once he has made himself heard, since that takes a while. */
    private var opening = 0
    private var trouble: Trouble<P>? = null
    /** The words of which the listener is sure that something went wrong there, by the id of its doubt. */
    private val held = HashMap<String, Int>()
    /** Doubts about what a new ear was given of old. */
    private val old = HashSet<String>()
    private var ending: Ending<P>? = null
    /** The place last heard by the listening that goes on, or by the one before the knock. */
    private var place: Heard.Place? = null
    /** The last place in what a new listening was given of old. */
    private var ready: Heard.Place? = null

    /** The first try at a word that went wrong: what was [heard], and whether the listener was [sure] of it then. [told]: the word has been recited to them since. */
    private class Trouble<P>(val due: Int, val sure: Boolean, val told: Boolean = false) {
        var heard: List<P>? = null
    }

    /** [BACK]: the reader has gone back since, and is on the way to the word. */
    private enum class Verdict { SAID, WRONG, UNCLEAR, BACK }

    /** He has just recited. A [voice] from then on without a break is his echo, unless it goes on for longer than that. */
    private class Ending<P> {
        val voice = ArrayList<P>()
        var pieces = 0
    }

    /**
     * The recitation as it was before a knock, to go back to if the word had been said. Until the reader pauses the same [ear]
     * hears them on, since it is the one that can tell at once that they have gone back.
     */
    private inner class Waiting(val ear: Ear<P>, val take: ReciteTake, val tape: Tape<P>, var since: Long) {
        val pending = ArrayList<P>()
        /** What [ear] said to each of these. */
        val said = ArrayList<List<Heard>>()
        var turn = Turn(place)
        /** The new listening is given their words too, these ([seen]): it is not bound to the place where the old one takes them to be. */
        var looks = false
        val seen = ArrayList<Pair<P, List<Heard>>>()
        var turnSeen = Turn(null)
        /** The last of the silence once they have paused, in which the next word begins. */
        val beginning = ArrayDeque<P>()
        var paused = false
        /** What they read on with has been listened to, and was not enough to tell. */
        var unclear = false

        fun heard(due: Int): List<P> = tape.from(startOf(due)) + pending

        /** He has knocked once more. */
        fun again(time: Heard.Time) {
            since = time.ms
            turn = Turn(turn.last)
            looks = false
            seen.clear()
        }
    }

    /** What a listening says after the knock, where the last place before it was [last]: whether the reader goes on from there, or goes back. */
    private inner class Turn(last: Heard.Place?) {
        /** The place they have come to. */
        var last = last
            private set
        private var pieces = 0
        /** How many words they have gone on, and the piece in which the last of them was heard. */
        var on = 0
            private set
        var onAt = 0
            private set
        /** The word they may have gone back to, and the piece in which it was first heard. */
        private var back = 0
        var backAt = 0
            private set

        /** They have gone back to say [due] again: words before it, or it itself, are heard anew. */
        fun isBack(said: List<Heard>, due: Int): Boolean {
            pieces++
            for (place in said) {
                if (place !is Heard.Place) continue
                val from = ids.of(place.from)
                val to = ids.of(place.to)
                val before = last
                if (before != null && place.from == before.from && (to >= ids.of(before.to) - 1 || place.withdrawn.isNotEmpty())) {
                    val new = to - ids.of(before.to)
                    if (new <= 0 || place.off > CLEAR) continue
                    on += new
                    onAt = pieces
                    last = place
                    continue
                }
                if (from !in ids.versesBefore(due, BACK_VERSES)..due || !ids.isSameSurah(from, due)) continue
                if (from != back) {
                    back = from
                    backAt = pieces
                }
                if (ids.isFirst(from) || ids.count(from..to) >= 2) return true
            }
            return false
        }
    }

    /** The next [piece] of sound; [time] is what the meter says with it. Returns what the sheikh does aloud, if anything. */
    suspend fun hear(piece: P, time: Heard.Time): Sheikh.Act? {
        ready()
        val before = take
        val wait = waiting
        if (isEnding(piece, time)) step(time)
        else if (wait == null) {
            push(listOf(piece))
            step(time)
            intoNextSurah()
        } else {
            if (!wait.paused && isBack(wait, piece, time)) {
                step(time)
                return done(sheikh.hear(before, take, time), time)
            }
            wait.beginning += piece
            if (wait.beginning.size > BEGINNING) wait.beginning.removeFirst()
            // What the voice still says before that is not said at the word due: it does not count as something else said there.
            if (wait.paused) step(time)
            // The microphone has heard the knock too.
            if (!wait.paused && time.quietMs >= PAUSE_MS && time.ms - wait.since >= KNOCK_MS) {
                wait.paused = true
                if (wait.looks) renew(take.due)
            }
            else if (wait.paused && time.quietMs == 0L) {
                waiting = null
                wait.ear.close()
                keep(wait)
                push(wait.beginning)
            } else if (!wait.paused && time.quietMs == 0L && time.ms - wait.since >= (if (wait.turn.on >= READS_ON) READS_ON_MS else READS_ON_LONG_MS)) {
                return readsOn(wait, time)
            }
        }
        return done(sheikh.hear(before, take, time), time)
    }

    /** Whether with [piece] the reader is heard to have gone back since the knock; then the new listening goes on with what they said from there. */
    private suspend fun isBack(wait: Waiting, piece: P, time: Heard.Time): Boolean {
        val new = wait.ear.hear(piece)
        wait.pending += piece
        wait.said += new
        val due = take.due
        if (wait.turn.isBack(new, due)) {
            if (wait.looks) {
                renew(due)
                ready()
            }
            waiting = null
            wait.ear.close()
            keep(wait)
            push(wait.pending.drop((wait.turn.backAt - BEFORE).coerceAtLeast(0)))
            return true
        }
        val give = if (wait.looks) listOf(piece)
        else if (time.ms - wait.since >= READS_ON_MS && wait.turn.on < READS_ON) wait.pending.drop(wait.turn.onAt).takeLast(LOOKS).also {
            wait.looks = true
            wait.turnSeen = Turn(ready)
        } else return false
        var back = false
        for (one in give) {
            val seen = ear.hear(one)
            wait.seen += one to seen
            if (wait.turnSeen.isBack(seen, due)) back = true
        }
        if (!back) return false
        waiting = null
        wait.ear.close()
        keep(wait)
        for ((one, said) in wait.seen) {
            tape.add(one)
            said.forEach(::heard)
        }
        return true
    }

    /** What was said at the first try is needed if the word has to be proven. */
    private fun keep(wait: Waiting) { trouble?.let { if (!it.told && it.heard == null) it.heard = wait.heard(it.due) } }

    /** Whether [piece] is kept back, right after he has recited, until it is known whose voice it is. */
    private suspend fun isEnding(piece: P, time: Heard.Time): Boolean {
        val end = ending ?: return false
        end.pieces++
        if (time.quietMs == 0L && (end.voice.isNotEmpty() || end.pieces <= ENDING)) {
            end.voice += piece
            if (end.voice.size <= ECHO) return true
            ending = null
            take = take.begunAlready()
            push(end.voice)
            return true
        }
        if (end.voice.isNotEmpty() || end.pieces >= ENDING) ending = null
        return false
    }

    /** The reader asks for the word that is due, which is [first] when nothing was heard yet. */
    suspend fun ask(first: Int, time: Heard.Time): Sheikh.Act? = done(sheikh.asked(if (take.due == 0) first else take.due, time), time)

    /** What he did last sounded only [lateMs] of sound after what it was about. */
    fun acted(lateMs: Long) {
        waiting?.let { it.since += lateMs }
        sheikh.acted(lateMs)
    }

    /** Makes ready to listen again after what he did last, which can be done while he recites. Otherwise the next [hear] does it. */
    suspend fun ready() {
        if (opening == 0) return
        val new = listen(opening)
        ready = null
        for (piece in tape.from(opening)) for (heard in new.hear(piece)) when (heard) {
            is Heard.Doubt -> old += heard.id
            is Heard.Place -> ready = heard
            is Heard.Time -> Unit
        }
        ready?.let { take = take.afresh(it) }
        ear = new
        opening = 0
    }

    /** The word that is due is shown, where it could not be recited. */
    fun show() {
        take = take.prompt(take.due)
        log.follow(take)
    }

    /** Nothing more will be heard. */
    suspend fun end() {
        ready()
        waiting?.let { wait ->
            // They read on to the end, or stopped at the knock.
            if (!wait.paused) resume(wait) else wait.ear.close()
        }
        ear.end().forEach(::step)
    }

    suspend fun close() {
        waiting?.ear?.close()
        if (opening == 0) ear.close()
    }

    private suspend fun done(act: Sheikh.Act?, time: Heard.Time): Sheikh.Act? {
        if (sheikh.place == 0) trouble = null
        return when (act) {
            is Sheikh.Prove -> {
                val said = isSaid(act.due, act.on)
                val next = sheikh.judged(said, time)
                // He leaves the place alone, and the reader goes on without it.
                if (said) {
                    take = take.saidAll(act.due, act.on)
                    log.cleared(act.due)
                } else if (next == null) take = take.letGo()
                done(next, time)
            }
            is Sheikh.Knock -> {
                val wait = waiting
                if (act.again != 0) {
                    if (trouble?.due.let { it == null || !isNear(it, act.again) }) {
                        trouble = Trouble(act.again, sure = held.values.any { isNear(it, act.again) })
                    }
                    if (wait == null) waiting = Waiting(ear, take, tape, time.ms).also { anew(act.again) }
                    else {
                        if (wait.looks) renew(act.again)
                        wait.again(time)
                    }
                    take = take.backTo(act.again)
                    log.insisted(act.again)
                    log.follow(take)
                }
                act
            }
            is Sheikh.Recite -> {
                val wait = waiting
                waiting = null
                (wait?.ear ?: ear).close()
                if (wait == null) anew(act.due)
                trouble = Trouble(act.due, sure = trouble?.sure == true, told = true)
                take = take.backTo(act.due, given = act.words.last)
                ending = Ending()
                log.told(act.due, act.words.last)
                log.follow(take)
                act
            }
            is Sheikh.Let -> {
                take = take.backTo(act.again)
                log.insisted(act.again)
                log.follow(take)
                act
            }
            null -> null
        }
    }

    private suspend fun readsOn(wait: Waiting, time: Heard.Time): Sheikh.Act? {
        val act = sheikh.readsOn(time)
        if (act !is Sheikh.Prove) return done(act, time)
        val verdict = listenAgain(act.due, wait.heard(act.due))
        if ((verdict == Verdict.UNCLEAR || verdict == Verdict.BACK) && !wait.unclear) {
            wait.unclear = true
            wait.since = time.ms
            return null
        }
        val said = verdict == Verdict.SAID
        val next = sheikh.judged(said, time)
        if (said || next == null) resume(wait, act.due.takeIf { said })
        return done(next, time)
    }

    /**
     * Whether the reader had said the word [due], where there was trouble: in what they last recited, or at first, when they have
     * only gone on from there since. Where the listener itself was sure at first, only the latter can still speak for them.
     * [on]: where they went on, 0 when that is not known. A word or a few it may have missed, but not half a verse: so many are
     * said only if they are heard this time.
     */
    private suspend fun isSaid(due: Int, on: Int): Boolean {
        val trouble = trouble?.takeIf { isNear(it.due, due) }
        val through = on > due && ids.count(due until on) > MISSES
        if (trouble?.sure != true && listenAgain(due, tape.from(startOf(due)), through) == Verdict.SAID) return true
        return trouble?.heard?.let { listenAgain(due, it + tape.since(), through) } == Verdict.SAID
    }

    private fun isNear(word: Int, other: Int): Boolean = word in other - BESIDE..other + BESIDE

    /** As if he had not knocked. */
    private suspend fun resume(wait: Waiting, said: Int? = null) {
        ear.close()
        waiting = null
        ear = wait.ear
        take = if (said == null) wait.take else wait.take.saidAll(said, on = 0)
        if (said != null) log.cleared(said)
        log.follow(take)
        tape = wait.tape
        for ((piece, said) in wait.pending.zip(wait.said)) {
            tape.add(piece)
            said.forEach(::heard)
        }
    }

    /**
     * Whether the word [due] can be let pass, as far as the [pieces] tell when they are listened to on their own: the reader
     * went on from there, and the listener does not hold it to be left out or another. In good recitation it may miss a word,
     * but it seldom insists. [through]: that they went on is not enough, the word itself is to be heard.
     */
    private suspend fun listenAgain(due: Int, pieces: List<P>, through: Boolean = false): Verdict {
        val ear = listen(startOf(due))
        val held = HashSet<String>()
        var passed = false
        var back = false
        fun note(heard: Heard) {
            when (heard) {
                is Heard.Place -> {
                    val to = ids.of(heard.to)
                    if (to in due + 1..due + PASSED && (!through || ids.of(heard.from) <= due)) passed = true
                    back = passed && to < due && ids.of(heard.from) >= ids.versesBefore(due, BACK_VERSES) && heard.from != heard.to
                }
                is Heard.Doubt ->
                    if (heard.sure && isNear(ids.of(heard.at), due)) held += heard.id else held -= heard.id
                is Heard.Time -> Unit
            }
        }
        try {
            for (piece in pieces) ear.hear(piece).forEach(::note)
            ear.end().forEach(::note)
            return if (back) Verdict.BACK else if (held.isNotEmpty()) Verdict.WRONG else if (passed) Verdict.SAID else Verdict.UNCLEAR
        } finally {
            ear.close()
        }
    }

    /** The new listening has heard what is not to be gone on from. */
    private suspend fun renew(due: Int) {
        if (opening == 0) ear.close()
        anew(due)
    }

    /** Another [ear] is to be made [ready], which has heard what was recited well before [due]; the [tape] goes on from there. */
    private fun anew(due: Int) {
        tape = tape.until(ids.before(due))
        opening = startOf(due)
        surah = ids.firstOf(opening)
    }

    /** The verse to listen from for [due] to be heard: its own, or the one before where it is among the first words. */
    private fun startOf(due: Int): Int {
        val verse = ids.ayahOf(due)
        val first = ids.firstOf(verse)
        return if (due - first < OPENING && ids.before(first) in take.read) ids.ayahOf(ids.fromVerseBefore(due)) else verse
    }

    private suspend fun push(pieces: List<P>) {
        for (piece in pieces) {
            tape.add(piece)
            ear.hear(piece).forEach(::heard)
        }
    }

    private fun heard(heard: Heard) { if (heard !is Heard.Doubt || heard.id !in old) step(heard) }

    private fun step(heard: Heard) {
        if (heard is Heard.Doubt) {
            log.hear(heard)
            if (heard.sure) held[heard.id] = ids.of(heard.at) else held -= heard.id
        }
        if (heard is Heard.Place) place = heard
        val new = take.hear(heard)
        if (new === take && heard !is Heard.Doubt) return
        if (new.at != take.at) tape.mark(new.at)
        take = new
        log.follow(new)
    }

    /** An ear listens to one surah. The next one is given the last moments, so that its first words are not lost. */
    private suspend fun intoNextSurah() {
        val at = take.at
        if (at == 0) return
        if (surah == 0) surah = at
        if (ids.isSameSurah(at, surah)) return
        val went = take.went.takeIf { it in 1..at && ids.isSameSurah(it, at) } ?: at
        val last = ear
        val next = listen(ids.ayahOf(went))
        last.end().forEach(::step)
        last.close()
        ear = next
        surah = at
        for (piece in tape.last(NEXT_SURAH)) for (heard in ear.hear(piece)) step(heard)
    }

    /** The last moments that were recited, and when each word was reached. */
    private inner class Tape<P> {
        private var pieces = ArrayList<P>()
        private val marks = HashMap<Int, Int>()
        /** How many pieces were forgotten. */
        private var gone = 0
        /** Up to there it is what was recited before the reader was to say a word again. */
        private var kept = 0

        fun add(piece: P) {
            pieces += piece
            if (pieces.size < 2 * LENGTH) return
            gone += pieces.size - LENGTH
            pieces = ArrayList(pieces.takeLast(LENGTH))
            marks.values.removeAll { it < gone }
        }

        fun mark(word: Int) { marks[word] = gone + pieces.size }

        fun last(count: Int): List<P> = pieces.takeLast(count)

        fun since(): List<P> = pieces.drop(maxOf(0, kept - gone))

        /** From a moment before the first word of verse [ayahId] on. */
        fun from(ayahId: Int): List<P> {
            val first = (marks[ids.firstOf(ayahId)] ?: gone) - gone - BEFORE
            return pieces.subList(first.coerceIn(maxOf(0, pieces.size - LENGTH), pieces.size), pieces.size).toList()
        }

        /** As it was once [word] had been said. */
        fun until(word: Int): Tape<P> {
            val end = (marks[word]?.let { it - gone + AFTER } ?: 0).coerceIn(0, pieces.size)
            val out = Tape<P>()
            out.gone = gone
            out.kept = gone + end
            out.pieces = ArrayList(pieces.subList(0, end))
            out.marks += marks.filterValues { it <= gone + end }
            return out
        }
    }

    private companion object {
        const val PAUSE_MS = 500L
        const val KNOCK_MS = 700L
        /** Without a pause for so long after a knock, the reader reads on. */
        const val READS_ON_MS = 4_000L
        /** That is when they were heard to go on by so many words, and otherwise after so long: they may be ending a long word, or be back already. */
        const val READS_ON = 4
        const val READS_ON_LONG_MS = 6_000L
        /** The most, in tenths of a second, that a new listening is given of it to find them. */
        const val LOOKS = 30
        /** Up to this share of the sounds off, a place is heard clearly. */
        const val CLEAR = 0.12
        /** In tenths of a second: how soon after he ended a voice must be one that was there before, and for how long at the most it is his echo. */
        const val ENDING = 3
        const val ECHO = 7
        /** So many verses before the word's own the reader may go back to. */
        const val BACK_VERSES = 3
        /** In tenths of a second: what is heard of a word before the meter calls it a voice; and the sound kept, 20 to 40 seconds. */
        const val BEGINNING = 4
        const val LENGTH = 200
        /** A word is named a moment after it begins, and ends a moment after that. */
        const val BEFORE = 12
        const val AFTER = 2
        const val NEXT_SURAH = 50
        const val OPENING = 3
        /** The listener places the same slip a word or two aside from one time to the next. */
        const val BESIDE = 2
        /** Up to so many words in a row the listener may miss though they were said. */
        const val MISSES = 3
        /** So near after a word the reader is going on from it. */
        const val PASSED = 40
    }
}
