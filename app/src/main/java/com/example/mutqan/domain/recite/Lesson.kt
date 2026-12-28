package com.example.mutqan.domain.recite

/** One listening of the listener, from a verse on, to pieces of sound of the kind [P]. */
interface Ear<P> {
    /** What it reports on hearing [piece]. */
    suspend fun hear(piece: P): List<Heard>
    /** What it still has to say once nothing more comes. */
    suspend fun end(): List<Heard>
    suspend fun close()
}

/** What a [Lesson] is to know of the pieces of sound. */
interface Pieces<P> {
    fun loud(piece: P): Float
    /** As long as [piece], with nobody in it. */
    fun hush(piece: P): P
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
 *
 * Others nearby are heard too, most of all while the reader pauses, and the listener takes their words for the reader's. So before he
 * acts on a mistake after such a pause it is listened to once more without them ([isNone]). And who says the last words again after a
 * breath may be lost by the listener; then another one looks for them too ([isAfterBreath]).
 */
class Lesson<P>(
    private val ids: WordIds,
    private val sheikh: Sheikh,
    take: ReciteTake,
    private var ear: Ear<P>,
    /** Begins a listening from a verse on, by its id. */
    private val listen: suspend (ayahId: Int) -> Ear<P>,
    private val log: ReciteLog,
    /** Null: that others are heard is not looked into. */
    private val sounds: Pieces<P>? = null
) {
    var take = take
        private set
    /** The surah [ear] listens to, by one of its words. */
    private var surah = 0
    private var tape = Tape()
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
    /** What is listened to is only a trial: nothing of it is noted. */
    private var trial = false
    /** The last place in what a new listening was given of old. */
    private var ready: Heard.Place? = null

    /** The first try at a word that went wrong: what was [heard], and whether the listener was [sure] of it then. [told]: the word has been recited to them since. */
    private class Trouble<P>(val due: Int, val sure: Boolean, val told: Boolean = false) {
        var heard: List<P>? = null
    }

    /** What a listening has come to, to go on from there. */
    private inner class Line {
        val ear = this@Lesson.ear
        val take = this@Lesson.take
        private val tape = this@Lesson.tape
        private val place = this@Lesson.place
        private val surah = this@Lesson.surah
        private val held = HashMap(this@Lesson.held)

        fun goOn() {
            this@Lesson.ear = ear
            this@Lesson.take = take
            this@Lesson.tape = tape
            this@Lesson.place = place
            this@Lesson.surah = surah
            this@Lesson.held.clear()
            this@Lesson.held += held
        }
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
    private inner class Waiting(val ear: Ear<P>, val take: ReciteTake, val tape: Tape, var since: Long) {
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

        fun heard(due: Int): List<P> = tape.fromVerse(startOf(due)) + pending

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
                if (from !in ids.versesBefore(due, BACK_VERSES)..due || !ids.isSameSurah(from, due) || place.off > MISHEARD) continue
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
                return decide(before, time)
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
        return decide(before, time)
    }

    private suspend fun decide(before: ReciteTake, time: Heard.Time): Sheikh.Act? {
        val word = wrongSince(before)
        val well = word != 0 && (isNone(before, word) || isAfterBreath(before, word))
        if (well) {
            log.cleared(word)
            log.follow(take)
        }
        return done(sheikh.hear(if (well) take else before, take, time.copy(quietMs = maxOf(time.quietMs, tape.pausedMs()))), time)
    }

    /** The word where something has just gone wrong since [before], or which was due when the reader went elsewhere; 0 when neither, or when it is not to be looked into. */
    private fun wrongSince(before: ReciteTake): Int {
        if (sounds == null || waiting != null || opening != 0) return 0
        val word = if (take.strays != before.strays || take.moves != before.moves) before.due
            else take.newsSince(before)?.takeIf { it.kind.isSlip }?.firstWordId ?: 0
        val said = ids.before(word)
        return if (word != 0 && said in before.read && ids.isSameSurah(said, word)) word else 0
    }

    /**
     * Whether what has just gone wrong at [word] since [before], or took the reader elsewhere, was no mistake of theirs. Others may
     * have been heard while they paused: without these there is nothing wrong in what was heard since the word before. Then it goes on
     * from there, as if nothing had been.
     */
    private suspend fun isNone(before: ReciteTake, word: Int): Boolean {
        val said = ids.before(word)
        val alone = tape.alone(since = said) ?: return false
        // What they are to say again has to fit as well as it must without this.
        val from = before.backTo(word).let { if (sheikh.place == 0) it.letGo() else it }
        return isWell(from, word, alone.until(said), alone.after(said))
    }

    /**
     * Who stops for breath says the last word or a few again before going on, and there the listener often loses them. So what was
     * heard after the breath is listened to once more as if they had not said these before it, and whether they said [word] then. But
     * not while they are to say a word again: they could be found after that one.
     */
    private suspend fun isAfterBreath(before: ReciteTake, word: Int): Boolean {
        if (sheikh.place != 0) return false
        val last = ids.before(word)
        val breath = tape.breathAfter(last) ?: return false
        var again = last
        repeat(BREATH_WORDS) {
            val said = ids.before(again)
            if (said !in before.read || !ids.isSameSurah(said, word) || !tape.has(said)) return false
            if (isWell(before.backTo(again).letGo(), again, tape.until(said, whole = true), tape.from(breath)) { it.at >= word }) return true
            again = said
        }
        return false
    }

    /**
     * Listens anew: the last of what was recited before is [given], and then come [pieces], with which it goes on from the take [from],
     * where [word] is due. When all is well in these, and it [isEnough], this listening is the one that goes on; otherwise all is as it was.
     */
    private suspend fun isWell(from: ReciteTake, word: Int, given: Tape, pieces: List<P>, isEnough: (ReciteTake) -> Boolean = { true }): Boolean {
        val old = Line()
        var isIt = false
        try {
            trial = true
            take = from
            tape = given
            opening = startOf(word)
            surah = word
            ready(GIVEN)
            push(pieces)
            isIt = take.isWellSince(from) && isEnough(take)
        } finally {
            trial = false
            val other = if (isIt) old.ear else ear
            // Also when the page is closed in the middle of it: the one that goes on is closed with the lesson.
            if (!isIt) {
                opening = 0
                old.goOn()
            }
            if (other !== ear) other.close()
        }
        return isIt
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
        for ((i, heard) in wait.seen.withIndex()) {
            val (one, said) = heard
            tape.add(one)
            // Before they went back they were still reading on: that is not to be taken for the word due.
            if (i + 1 >= wait.turnSeen.backAt) said.forEach(::heard) else said.forEach { if (it is Heard.Doubt) old += it.id }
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
    suspend fun ready() = ready(given = Int.MAX_VALUE)

    /** [given]: so many pieces at the most of what was recited before. */
    private suspend fun ready(given: Int) {
        if (opening == 0) return
        val pieces = tape.fromVerse(opening).takeLast(given)
        ear = listen(opening)
        opening = 0
        ready = null
        for (piece in pieces) for (heard in ear.hear(piece)) when (heard) {
            is Heard.Doubt -> old += heard.id
            is Heard.Place -> ready = heard
            is Heard.Time -> Unit
        }
        ready?.let { take = take.afresh(it) }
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
        if (trouble?.sure != true && listenAgain(due, tape.fromVerse(startOf(due)), through) == Verdict.SAID) return true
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
            if (!trial) log.hear(heard)
            if (heard.sure) held[heard.id] = ids.of(heard.at) else held -= heard.id
        }
        if (heard is Heard.Place) place = heard
        val new = take.hear(heard)
        if (new === take && heard !is Heard.Doubt) return
        // Where the place was only put right, the word had been said before.
        if (new.at != take.at && (heard !is Heard.Place || ids.of(heard.to) == new.at)) tape.mark(new.at)
        take = new
        if (!trial) log.follow(new)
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
    private inner class Tape {
        private var pieces = ArrayList<P>()
        /** How loud each of them is, when that is to be known. */
        private var louds = ArrayList<Float>()
        private val marks = HashMap<Int, Int>()
        /** How many pieces were forgotten. */
        private var gone = 0
        /** Up to there it is what was recited before the reader was to say a word again. */
        private var kept = 0

        fun add(piece: P) {
            pieces += piece
            sounds?.let { louds += it.loud(piece) }
            if (pieces.size < 2 * LENGTH) return
            gone += pieces.size - LENGTH
            pieces = ArrayList(pieces.takeLast(LENGTH))
            louds = ArrayList(louds.takeLast(LENGTH))
            marks.values.removeAll { it < gone }
        }

        /** How many pieces there have been. */
        val size: Int get() = gone + pieces.size

        fun mark(word: Int) { marks[word] = size }

        /** When [word] was reached; the listener may name some words at once, and then these are taken to have been as long as each other. */
        private fun reached(word: Int): Int? = marks[word] ?: run {
            val last = generateSequence(ids.before(word)) { ids.before(it) }.take(MISSES).firstOrNull { it in marks } ?: return null
            val next = generateSequence(ids.after(word)) { ids.after(it) }.take(MISSES).firstOrNull { it in marks } ?: return null
            val from = marks.getValue(last)
            val to = marks.getValue(next)
            if (to < from) null else from + (to - from) * ids.count(last + 1..word) / ids.count(last + 1..next)
        }

        fun has(word: Int): Boolean = reached(word)?.let { it > gone } == true

        fun last(count: Int): List<P> = pieces.takeLast(count)

        fun since(): List<P> = pieces.drop(maxOf(0, kept - gone))

        /** Where the reader began again after the first breath since [word] was heard; null when that is not to be told. */
        fun breathAfter(word: Int): Int? = marks[word]?.let { Nearby.breathIn(louds, since = maxOf(0, it - gone - NAMED)) }?.let { gone + it }

        fun from(piece: Int): List<P> = pieces.drop(piece - gone - 1)

        /** From a moment before the first word of verse [ayahId] on. */
        fun fromVerse(ayahId: Int): List<P> {
            val first = (marks[ids.firstOf(ayahId)] ?: gone) - gone - BEFORE
            return pieces.subList(first.coerceIn(maxOf(0, pieces.size - LENGTH), pieces.size), pieces.size).toList()
        }

        /** As it was once [word] had been said; [whole]: to its end, which is known when the next one was heard too. */
        fun until(word: Int, whole: Boolean = false): Tape {
            val next = if (whole) reached(ids.after(word))?.let { it - gone - NAMED } else null
            val end = maxOf(endOf(if (whole) reached(word) else marks[word]) ?: 0, next ?: 0)
            val out = Tape()
            out.gone = gone
            out.kept = gone + end
            out.pieces = ArrayList(pieces.subList(0, end))
            out.louds = ArrayList(louds.take(end))
            out.marks += marks.filterValues { it <= gone + end }
            return out
        }

        private fun endOf(mark: Int?): Int? = mark?.let { (it - gone + AFTER).coerceIn(0, pieces.size) }

        fun after(word: Int): List<P> = pieces.drop(endOf(marks[word]) ?: 0)

        /** The same with nobody in the pauses of the reader; null when no others were heard there after the word [since]. */
        fun alone(since: Int): Tape? {
            val pauses = Nearby.pausesIn(louds.toFloatArray(), since = endOf(marks[since]) ?: return null) ?: return null
            val out = Tape()
            out.gone = gone
            out.kept = kept
            pieces.zip(pauses.asList()) { piece, isPause -> out.add(if (isPause && sounds != null) sounds.hush(piece) else piece) }
            out.marks += marks
            return out
        }

        /** For how long the reader has paused while others were heard. */
        fun pausedMs(): Long = Nearby.pausesIn(louds.toFloatArray())?.let { pauses -> pauses.reversed().takeWhile { it }.size * PIECE_MS } ?: 0L
    }

    private companion object {
        const val PIECE_MS = 100L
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
        /** And from this share on it is a guess. */
        const val MISHEARD = 0.3
        /** In tenths of a second: how soon after he ended a voice must be one that was there before, and for how long at the most it is his echo. */
        const val ENDING = 3
        const val ECHO = 7
        /** So many verses before the word's own the reader may go back to. */
        const val BACK_VERSES = 3
        /** In tenths of a second: what is heard of a word before the meter calls it a voice; and the sound kept, 20 to 40 seconds. */
        const val BEGINNING = 4
        const val LENGTH = 200
        /** Up to so many words said again after a breath are looked for. */
        const val BREATH_WORDS = 2
        /** So much of what was recited before is enough for a trial to find the place. The whole verse takes seconds. */
        const val GIVEN = 80
        /** A word is named a moment after it begins, and ends a moment after that. */
        const val BEFORE = 12
        const val AFTER = 2
        const val NAMED = 6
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
