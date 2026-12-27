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
 * After a knock the voice still ends its word or two. Until it has paused and begins again nothing is listened to ([Waiting]).
 * A reader who does not pause takes themselves to be right: then what they had said is listened to once more ([isSaid]).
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
    /** He has just recited: a voice in the next so many pieces had begun before he ended. */
    private var ending = 0

    /** The first try at a word that went wrong: what was [heard], and whether the listener was [sure] of it then. [told]: the word has been recited to them since. */
    private class Trouble<P>(val due: Int, val sure: Boolean, val told: Boolean = false) {
        var heard: List<P>? = null
    }

    private enum class Verdict { SAID, WRONG, UNCLEAR }

    /** The recitation as it was before a knock, to go back to if the word had been said. */
    private inner class Waiting(val ear: Ear<P>, val take: ReciteTake, val tape: Tape<P>, var since: Long) {
        val pending = ArrayList<P>()
        /** The last of the silence once they have paused, in which the next word begins. */
        val beginning = ArrayDeque<P>()
        var paused = false
        /** What they read on with has been listened to, and was not enough to tell. */
        var unclear = false

        fun heard(due: Int): List<P> = tape.from(startOf(due)) + pending
    }

    /** The next [piece] of sound; [time] is what the meter says with it. Returns what the sheikh does aloud, if anything. */
    suspend fun hear(piece: P, time: Heard.Time): Sheikh.Act? {
        ready()
        if (ending > 0) {
            ending--
            if (time.quietMs == 0L) {
                ending = 0
                take = take.begunAlready()
            }
        }
        val before = take
        val wait = waiting
        if (wait == null) {
            push(listOf(piece))
            step(time)
            intoNextSurah()
        } else {
            if (!wait.paused) wait.pending += piece
            wait.beginning += piece
            if (wait.beginning.size > BEGINNING) wait.beginning.removeFirst()
            step(time)
            // The microphone has heard the knock too.
            if (time.quietMs >= PAUSE_MS && time.ms - wait.since >= KNOCK_MS) wait.paused = true
            else if (wait.paused && time.quietMs == 0L) {
                waiting = null
                wait.ear.close()
                trouble?.let { if (!it.told && it.heard == null) it.heard = wait.heard(it.due) }
                push(wait.beginning)
            } else if (!wait.paused && time.quietMs == 0L && time.ms - wait.since >= READS_ON_MS) return readsOn(wait, time)
        }
        return done(sheikh.hear(before, take, time), time)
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
        for (piece in tape.from(opening)) for (heard in new.hear(piece)) if (heard is Heard.Doubt) old += heard.id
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
                val said = isSaid(act.due)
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
                    else wait.since = time.ms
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
                ending = ENDING
                log.told(act.due, act.words.last)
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
        if (verdict == Verdict.UNCLEAR && !wait.unclear) {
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
     */
    private suspend fun isSaid(due: Int): Boolean {
        val trouble = trouble?.takeIf { isNear(it.due, due) }
        if (trouble?.sure != true && listenAgain(due, tape.from(startOf(due))) == Verdict.SAID) return true
        return trouble?.heard?.let { listenAgain(due, it + tape.since()) } == Verdict.SAID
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
        push(wait.pending)
    }

    /**
     * Whether the word [due] can be let pass, as far as the [pieces] tell when they are listened to on their own: the reader
     * went on from there, and the listener does not hold it to be left out or another. In good recitation it may miss a word,
     * but it seldom insists.
     */
    private suspend fun listenAgain(due: Int, pieces: List<P>): Verdict {
        val ear = listen(startOf(due))
        val held = HashSet<String>()
        var passed = false
        fun note(heard: Heard) {
            when (heard) {
                is Heard.Place -> if (ids.of(heard.to) in due + 1..due + PASSED) passed = true
                is Heard.Doubt ->
                    if (heard.sure && isNear(ids.of(heard.at), due)) held += heard.id else held -= heard.id
                is Heard.Time -> Unit
            }
        }
        try {
            for (piece in pieces) ear.hear(piece).forEach(::note)
            ear.end().forEach(::note)
            return if (held.isNotEmpty()) Verdict.WRONG else if (passed) Verdict.SAID else Verdict.UNCLEAR
        } finally {
            ear.close()
        }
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
            for (heard in ear.hear(piece)) if (heard !is Heard.Doubt || heard.id !in old) step(heard)
        }
    }

    private fun step(heard: Heard) {
        if (heard is Heard.Doubt) {
            log.hear(heard)
            if (heard.sure) held[heard.id] = ids.of(heard.at) else held -= heard.id
        }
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
        const val READS_ON_MS = 3_000L
        /** In tenths of a second: how soon after he ended a voice must be one that had begun before. */
        const val ENDING = 3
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
        /** So near after a word the reader is going on from it. */
        const val PASSED = 40
    }
}
